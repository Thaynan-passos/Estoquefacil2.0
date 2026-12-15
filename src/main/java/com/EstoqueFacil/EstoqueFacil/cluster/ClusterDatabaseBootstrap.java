package com.EstoqueFacil.EstoqueFacil.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Prepara o PostgreSQL local para sincronização Multi-Master na inicialização da aplicação:
 * cria tabelas de outbox/cursores/conflitos, particiona sequences por nó e instala triggers de captura.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ClusterDatabaseBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ClusterDatabaseBootstrap.class);

    private final JdbcTemplate jdbcTemplate;
    private final ClusterProperties properties;

    public ClusterDatabaseBootstrap(JdbcTemplate jdbcTemplate, ClusterProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        initialize(jdbcTemplate, properties);
    }

    /**
     * Executa toda a preparação do banco de forma idempotente.
     *
     * @param jdbcTemplate template JDBC conectado ao banco do nó
     * @param properties   configurações do nó no cluster
     */
    public void initialize(JdbcTemplate jdbcTemplate, ClusterProperties properties) {
        if (!properties.isEnabled()) {
            log.info("Modo cluster Multi-Master desativado (CLUSTER_ENABLED=false). Executando em modo local único.");
            return;
        }

        properties.validate();

        log.info("Inicializando infraestrutura Multi-Master no PostgreSQL para o nó {} de {} (peers configurados: {}).",
                properties.getNodeId(), properties.getTotalNodes(), properties.getPeers().size());

        createSyncControlStructures(jdbcTemplate);
        createTriggerFunction(jdbcTemplate);

        Map<String, TableSyncMetadata> tables = ClusterTableMetadataLoader.loadDomainTables(jdbcTemplate);
        for (TableSyncMetadata metadata : tables.values()) {
            ensureJoinTableUniqueConstraint(jdbcTemplate, metadata);
            partitionSequenceIfPresent(jdbcTemplate, metadata, properties.getNodeId(), properties.getTotalNodes());
            installTableTrigger(jdbcTemplate, metadata, properties.getNodeId());
        }

        backfillExistingRowsIfEmpty(jdbcTemplate, properties, tables);

        log.info("Infraestrutura Multi-Master inicializada com sucesso para {} tabelas de domínio.", tables.size());
    }

    private void createSyncControlStructures(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.execute(
                "CREATE SEQUENCE IF NOT EXISTS public." + ClusterConstants.SYNC_ORIGIN_SEQUENCE + " START 1 INCREMENT 1"
        );

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.sync_event (
                    id BIGSERIAL PRIMARY KEY,
                    origin_node INTEGER NOT NULL,
                    origin_seq BIGINT NOT NULL,
                    tx_id BIGINT NOT NULL,
                    table_name VARCHAR(64) NOT NULL,
                    operation VARCHAR(10) NOT NULL,
                    row_key VARCHAR(255) NOT NULL,
                    row_data JSONB NOT NULL,
                    occurred_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                    CONSTRAINT uq_sync_event_origin UNIQUE (origin_node, origin_seq)
                )
                """);

        jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_sync_event_origin_seq ON public.sync_event (origin_node, origin_seq)"
        );

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.sync_node_cursor (
                    origin_node INTEGER PRIMARY KEY,
                    last_applied_seq BIGINT NOT NULL DEFAULT 0,
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.sync_row_version (
                    table_name VARCHAR(64) NOT NULL,
                    row_key VARCHAR(255) NOT NULL,
                    last_occurred_at TIMESTAMPTZ NOT NULL,
                    last_origin_node INTEGER NOT NULL,
                    PRIMARY KEY (table_name, row_key)
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.sync_conflict (
                    id BIGSERIAL PRIMARY KEY,
                    origin_node INTEGER NOT NULL,
                    origin_seq BIGINT NOT NULL,
                    table_name VARCHAR(64) NOT NULL,
                    operation VARCHAR(10) NOT NULL,
                    row_key VARCHAR(255) NOT NULL,
                    row_data JSONB NOT NULL,
                    resolution VARCHAR(64) NOT NULL,
                    details TEXT,
                    detected_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.cluster_raft_state (
                    node_id INTEGER PRIMARY KEY,
                    current_term BIGINT NOT NULL DEFAULT 0,
                    voted_for INTEGER,
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.cluster_backup_log (
                    id BIGSERIAL PRIMARY KEY,
                    node_id INTEGER NOT NULL,
                    backup_file VARCHAR(255) NOT NULL,
                    backup_type VARCHAR(32) NOT NULL,
                    size_bytes BIGINT NOT NULL DEFAULT 0,
                    sha256 VARCHAR(64),
                    status VARCHAR(32) NOT NULL,
                    details TEXT,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
                )
                """);
    }

    private void createTriggerFunction(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION public.fn_sync_capture_change()
                RETURNS trigger AS $$
                DECLARE
                    v_key_cols TEXT[];
                    v_node_id INTEGER;
                    v_payload JSONB;
                    v_col TEXT;
                    v_row_key TEXT := '';
                    v_seq BIGINT;
                    v_ts TIMESTAMPTZ := clock_timestamp();
                BEGIN
                    IF current_setting('app.sync_applying', true) = 'true' THEN
                        RETURN COALESCE(NEW, OLD);
                    END IF;

                    v_key_cols := string_to_array(TG_ARGV[0], ',');
                    v_node_id := TG_ARGV[1]::integer;
                    v_payload := CASE WHEN TG_OP = 'DELETE' THEN to_jsonb(OLD) ELSE to_jsonb(NEW) END;

                    FOREACH v_col IN ARRAY v_key_cols LOOP
                        IF v_row_key <> '' THEN
                            v_row_key := v_row_key || '|';
                        END IF;
                        v_row_key := v_row_key || v_col || '=' || COALESCE(v_payload ->> v_col, '');
                    END LOOP;

                    v_seq := nextval('public.sync_origin_seq');

                    INSERT INTO public.sync_event (
                        origin_node, origin_seq, tx_id, table_name, operation, row_key, row_data, occurred_at
                    ) VALUES (
                        v_node_id, v_seq, txid_current(), TG_TABLE_NAME, TG_OP, v_row_key, v_payload, v_ts
                    );

                    INSERT INTO public.sync_row_version (
                        table_name, row_key, last_occurred_at, last_origin_node
                    ) VALUES (
                        TG_TABLE_NAME, v_row_key, v_ts, v_node_id
                    )
                    ON CONFLICT (table_name, row_key) DO UPDATE SET
                        last_occurred_at = EXCLUDED.last_occurred_at,
                        last_origin_node = EXCLUDED.last_origin_node;

                    INSERT INTO public.sync_node_cursor (
                        origin_node, last_applied_seq, updated_at
                    ) VALUES (
                        v_node_id, v_seq, v_ts
                    )
                    ON CONFLICT (origin_node) DO UPDATE SET
                        last_applied_seq = GREATEST(public.sync_node_cursor.last_applied_seq, EXCLUDED.last_applied_seq),
                        updated_at = EXCLUDED.updated_at;

                    RETURN COALESCE(NEW, OLD);
                END;
                $$ LANGUAGE plpgsql;
                """);
    }

    private void ensureJoinTableUniqueConstraint(JdbcTemplate jdbcTemplate, TableSyncMetadata metadata) {
        List<String> joinCols = ClusterConstants.JOIN_TABLE_KEY_COLUMNS.get(metadata.tableName());
        if (joinCols == null || joinCols.size() != 2) {
            return;
        }
        String col1 = joinCols.get(0);
        String col2 = joinCols.get(1);
        String table = metadata.tableName();

        // Remove eventuais duplicatas antigas antes de criar o índice único necessário para ON CONFLICT
        jdbcTemplate.execute(
                "DELETE FROM public." + table + " a USING public." + table + " b " +
                        "WHERE a.ctid < b.ctid AND a." + col1 + " = b." + col1 + " AND a." + col2 + " = b." + col2
        );
        jdbcTemplate.execute(
                "CREATE UNIQUE INDEX IF NOT EXISTS uq_" + table + "_pair ON public." + table + " (" + col1 + ", " + col2 + ")"
        );
    }

    private void partitionSequenceIfPresent(
            JdbcTemplate jdbcTemplate,
            TableSyncMetadata metadata,
            int nodeId,
            int totalNodes
    ) {
        String sequenceName = metadata.identitySequenceName();
        if (sequenceName == null || sequenceName.isBlank() || metadata.keyColumns().size() != 1) {
            return;
        }

        String pkCol = metadata.keyColumns().getFirst();
        Long maxId = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(" + pkCol + "), 0) FROM public." + metadata.tableName(),
                Long.class
        );
        long safeMaxId = maxId == null ? 0L : maxId;
        long nextVal = computeNextSequenceValue(safeMaxId, nodeId, totalNodes);

        jdbcTemplate.execute(
                "ALTER SEQUENCE " + sequenceName + " INCREMENT BY " + totalNodes + " RESTART WITH " + nextVal
        );
    }

    static long computeNextSequenceValue(long maxId, int nodeId, int totalNodes) {
        long base = Math.max(maxId + 1L, nodeId);
        long remainder = Math.floorMod(base - nodeId, totalNodes);
        return remainder == 0L ? base : base + (totalNodes - remainder);
    }

    private void installTableTrigger(JdbcTemplate jdbcTemplate, TableSyncMetadata metadata, int nodeId) {
        String table = metadata.tableName();
        String keyColsCsv = String.join(",", metadata.keyColumns());
        String triggerName = "trg_sync_" + table;

        jdbcTemplate.execute("DROP TRIGGER IF EXISTS " + triggerName + " ON public." + table);
        jdbcTemplate.execute(
                "CREATE TRIGGER " + triggerName +
                        " AFTER INSERT OR UPDATE OR DELETE ON public." + table +
                        " FOR EACH ROW EXECUTE FUNCTION public." + ClusterConstants.SYNC_TRIGGER_FUNCTION +
                        "('" + keyColsCsv + "', '" + nodeId + "')"
        );
    }

    private void backfillExistingRowsIfEmpty(
            JdbcTemplate jdbcTemplate,
            ClusterProperties properties,
            Map<String, TableSyncMetadata> tables
    ) {
        if (!properties.isSeedEnabled()) {
            return;
        }
        Long existingEvents = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM public.sync_event", Long.class);
        if (existingEvents != null && existingEvents > 0L) {
            return;
        }

        int nodeId = properties.getNodeId();
        int capturedCount = 0;

        for (TableSyncMetadata metadata : tables.values()) {
            String rowKeyExpr = buildSqlRowKeyExpression(metadata.keyColumns());
            String sql = """
                    WITH rows_to_backfill AS (
                        SELECT %s AS row_key, to_jsonb(t) AS row_data
                        FROM public.%s t
                    ),
                    numbered AS (
                        SELECT
                            row_key,
                            row_data,
                            nextval('public.%s') AS seq,
                            clock_timestamp() AS ts
                        FROM rows_to_backfill
                    ),
                    inserted_events AS (
                        INSERT INTO public.sync_event (
                            origin_node, origin_seq, tx_id, table_name, operation, row_key, row_data, occurred_at
                        )
                        SELECT ?, seq, txid_current(), ?, 'INSERT', row_key, row_data, ts
                        FROM numbered
                        RETURNING row_key, occurred_at, origin_seq
                    ),
                    upserted_versions AS (
                        INSERT INTO public.sync_row_version (
                            table_name, row_key, last_occurred_at, last_origin_node
                        )
                        SELECT ?, row_key, occurred_at, ?
                        FROM inserted_events
                        ON CONFLICT (table_name, row_key) DO NOTHING
                    )
                    SELECT COALESCE(MAX(origin_seq), 0), COUNT(*) FROM inserted_events
                    """.formatted(rowKeyExpr, metadata.tableName(), ClusterConstants.SYNC_ORIGIN_SEQUENCE);

            Map<String, Object> result = jdbcTemplate.queryForMap(sql, nodeId, metadata.tableName(), metadata.tableName(), nodeId);
            long maxSeq = ((Number) result.get("coalesce")).longValue();
            int count = ((Number) result.get("count")).intValue();

            if (count > 0) {
                capturedCount += count;
                jdbcTemplate.update(
                        """
                        INSERT INTO public.sync_node_cursor (origin_node, last_applied_seq, updated_at)
                        VALUES (?, ?, clock_timestamp())
                        ON CONFLICT (origin_node) DO UPDATE SET
                            last_applied_seq = GREATEST(public.sync_node_cursor.last_applied_seq, EXCLUDED.last_applied_seq),
                            updated_at = EXCLUDED.updated_at
                        """,
                        nodeId, maxSeq
                );
            }
        }

        if (capturedCount > 0) {
            log.info("Snapshot inicial gerado para {} registros pré-existentes no nó {}.", capturedCount, nodeId);
        }
    }

    private String buildSqlRowKeyExpression(List<String> keyColumns) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keyColumns.size(); i++) {
            String col = keyColumns.get(i);
            if (i > 0) {
                sb.append(" || '|' || ");
            }
            sb.append("'").append(col).append("=' || COALESCE(t.").append(col).append("::text, '')");
        }
        return sb.toString();
    }
}
