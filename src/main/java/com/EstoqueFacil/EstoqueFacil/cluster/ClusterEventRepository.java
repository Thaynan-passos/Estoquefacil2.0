package com.EstoqueFacil.EstoqueFacil.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Repositório JDBC responsável pela leitura do outbox local, manutenção de cursores
 * e aplicação idempotente de eventos remotos com resolução LWW e isolamento por SAVEPOINT.
 */
@Repository
public class ClusterEventRepository {

    private static final Logger log = LoggerFactory.getLogger(ClusterEventRepository.class);
    private static final Set<String> ALLOWED_OPERATIONS = Set.of(
            ClusterConstants.OPERATION_INSERT,
            ClusterConstants.OPERATION_UPDATE,
            ClusterConstants.OPERATION_DELETE
    );
    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final ClusterProperties properties;
    private final Map<String, TableSyncMetadata> metadataCache = new ConcurrentHashMap<>();

    public ClusterEventRepository(
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager,
            ClusterProperties properties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.properties = properties;
    }

    /**
     * Retorna os maiores sequence numbers já aplicados/originados neste nó por nó de origem.
     */
    public Map<Integer, Long> getCurrentCursors() {
        Map<Integer, Long> cursors = new LinkedHashMap<>();
        jdbcTemplate.query(
                "SELECT origin_node, last_applied_seq FROM public.sync_node_cursor ORDER BY origin_node",
                rs -> {
                    cursors.put(rs.getInt("origin_node"), rs.getLong("last_applied_seq"));
                }
        );
        cursors.putIfAbsent(properties.getNodeId(), 0L);
        return cursors;
    }

    /**
     * Busca eventos locais ainda não recebidos pelo nó solicitante com base em seus cursores.
     */
    public SyncPullResponse findEventsAfterCursors(Map<Integer, Long> remoteCursors, int limit) {
        int safeLimit = Math.min(Math.max(1, limit), ClusterConstants.MAX_BATCH_SIZE);
        Map<Integer, Long> safeRemoteCursors = remoteCursors == null ? Map.of() : remoteCursors;

        StringBuilder sql = new StringBuilder(
                "SELECT origin_node, origin_seq, tx_id, table_name, operation, row_key, row_data::text AS row_data_json, occurred_at " +
                        "FROM public.sync_event "
        );
        List<Object> params = new ArrayList<>();

        if (!safeRemoteCursors.isEmpty()) {
            sql.append("WHERE (");
            List<String> clauses = new ArrayList<>();
            List<Integer> knownNodes = new ArrayList<>();

            for (Map.Entry<Integer, Long> entry : safeRemoteCursors.entrySet()) {
                clauses.add("(origin_node = ? AND origin_seq > ?)");
                params.add(entry.getKey());
                params.add(entry.getValue());
                knownNodes.add(entry.getKey());
            }

            String notInPlaceholders = knownNodes.stream().map(id -> "?").collect(Collectors.joining(", "));
            clauses.add("origin_node NOT IN (" + notInPlaceholders + ")");
            params.addAll(knownNodes);

            sql.append(String.join(" OR ", clauses)).append(") ");
        }

        sql.append("ORDER BY id ASC LIMIT ?");
        params.add(safeLimit + 1);

        List<SyncEventDto> fetched = jdbcTemplate.query(
                sql.toString(),
                (rs, rowNum) -> new SyncEventDto(
                        rs.getInt("origin_node"),
                        rs.getLong("origin_seq"),
                        rs.getLong("tx_id"),
                        rs.getString("table_name"),
                        rs.getString("operation"),
                        rs.getString("row_key"),
                        rs.getString("row_data_json"),
                        rs.getTimestamp("occurred_at").toInstant()
                ),
                params.toArray()
        );

        boolean hasMore = fetched.size() > safeLimit;
        List<SyncEventDto> events = hasMore ? fetched.subList(0, safeLimit) : fetched;

        return new SyncPullResponse(properties.getNodeId(), events, hasMore, getCurrentCursors());
    }

    /**
     * Aplica um evento remoto no banco local garantindo idempotência, LWW e proteção de trigger.
     */
    public SyncApplyResult applyIncomingEvent(SyncEventDto event) {
        validateIncomingEvent(event);
        TableSyncMetadata metadata = getMetadata(event.tableName());

        return transactionTemplate.execute(status -> jdbcTemplate.execute((ConnectionCallback<SyncApplyResult>) conn -> {
            enableSyncApplyingFlag(conn);

            if (isAlreadyRecorded(conn, event.originNode(), event.originSeq())) {
                upsertNodeCursor(conn, event.originNode(), event.originSeq());
                return SyncApplyResult.ALREADY_APPLIED;
            }

            if (isOlderThanCurrentRowVersion(conn, event)) {
                recordConflict(
                        conn,
                        event,
                        ClusterConstants.RESOLUTION_IGNORED_OLDER_LWW,
                        "Evento descartado por política Last-Write-Wins (versão local mais recente)."
                );
                insertSyncEventHistory(conn, event);
                upsertNodeCursor(conn, event.originNode(), event.originSeq());
                return SyncApplyResult.CONFLICT_IGNORED_LWW;
            }

            Savepoint savepoint = conn.setSavepoint("sp_sync_apply");
            try {
                executeRowMutation(conn, metadata, event);
                conn.releaseSavepoint(savepoint);

                upsertRowVersion(conn, event);
                insertSyncEventHistory(conn, event);
                upsertNodeCursor(conn, event.originNode(), event.originSeq());
                return SyncApplyResult.APPLIED;
            } catch (SQLException ex) {
                conn.rollback(savepoint);
                String resolution = SQLSTATE_UNIQUE_VIOLATION.equals(ex.getSQLState())
                        ? ClusterConstants.RESOLUTION_UNIQUE_CONFLICT
                        : ClusterConstants.RESOLUTION_APPLY_ERROR;

                log.warn(
                        "Conflito ao replicar {} na tabela '{}' (chave '{}', origem nó {}, seq {}, SQLState {}): {}",
                        event.operation(), event.tableName(), event.rowKey(),
                        event.originNode(), event.originSeq(), ex.getSQLState(), ex.getMessage()
                );

                recordConflict(conn, event, resolution, "SQLState " + ex.getSQLState() + ": " + ex.getMessage());
                insertSyncEventHistory(conn, event);
                upsertNodeCursor(conn, event.originNode(), event.originSeq());
                return SyncApplyResult.CONFLICT_SKIPPED;
            }
        }));
    }

    /**
     * Retorna a quantidade total de conflitos registrados para auditoria.
     */
    public long countConflicts() {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM public.sync_conflict", Long.class);
        return count == null ? 0L : count;
    }

    /**
     * Retorna o maior sequence originado localmente por este nó.
     */
    public long getLocalOriginSeq() {
        List<Long> rows = jdbcTemplate.query(
                "SELECT last_applied_seq FROM public.sync_node_cursor WHERE origin_node = ?",
                (rs, rowNum) -> rs.getLong("last_applied_seq"),
                properties.getNodeId()
        );
        return rows.isEmpty() ? 0L : rows.getFirst();
    }

    /**
     * Retorna a soma dos cursores de log aplicados neste nó para comparação de atualização em eleições Raft.
     */
    public long getTotalLogSeq() {
        Long sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(last_applied_seq), 0) FROM public.sync_node_cursor",
                Long.class
        );
        return sum == null ? 0L : sum;
    }

    /**
     * Busca eventos originados neste nó após determinado sequence para replicação imediata pelo líder.
     */
    public List<SyncEventDto> findLocalEventsAfter(long afterSeq, int limit) {
        int safeLimit = Math.min(Math.max(1, limit), ClusterConstants.MAX_BATCH_SIZE);
        return jdbcTemplate.query(
                "SELECT origin_node, origin_seq, tx_id, table_name, operation, row_key, row_data::text AS row_data_json, occurred_at " +
                        "FROM public.sync_event WHERE origin_node = ? AND origin_seq > ? ORDER BY origin_seq ASC LIMIT ?",
                (rs, rowNum) -> new SyncEventDto(
                        rs.getInt("origin_node"),
                        rs.getLong("origin_seq"),
                        rs.getLong("tx_id"),
                        rs.getString("table_name"),
                        rs.getString("operation"),
                        rs.getString("row_key"),
                        rs.getString("row_data_json"),
                        rs.getTimestamp("occurred_at").toInstant()
                ),
                properties.getNodeId(),
                afterSeq,
                safeLimit
        );
    }

    /**
     * Verifica rapidamente se o banco de dados local está acessível (timeout rápido para health-check).
     */
    public boolean isDatabaseHealthy() {
        try {
            var future = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
                return one != null && one == 1;
            });
            return Boolean.TRUE.equals(future.get(1200, java.util.concurrent.TimeUnit.MILLISECONDS));
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * Registra uma execução de backup na tabela de auditoria.
     */
    public void recordBackupLog(int nodeId, String backupFile, String backupType, long sizeBytes, String sha256, String status, String details) {
        jdbcTemplate.update(
                """
                INSERT INTO public.cluster_backup_log (node_id, backup_file, backup_type, size_bytes, sha256, status, details)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                nodeId, backupFile, backupType, sizeBytes, sha256, status, details
        );
    }

    /**
     * Lista os registros de backup mais recentes.
     */
    public List<Map<String, Object>> findRecentBackups(int limit) {
        int safeLimit = Math.min(Math.max(1, limit), 50);
        return jdbcTemplate.queryForList(
                """
                SELECT id, node_id, backup_file, backup_type, size_bytes, sha256, status, details, created_at
                FROM public.cluster_backup_log
                ORDER BY created_at DESC, id DESC
                LIMIT ?
                """,
                safeLimit
        );
    }

    /**
     * Remove eventos antigos da {@code sync_event} que já foram aplicados localmente
     * e cuja data de ocorrência é anterior à janela de retenção configurada.
     *
     * <p>Um evento é elegível para expurgo quando:</p>
     * <ol>
     *   <li>Sua {@code occurred_at} é mais antiga que {@code retentionDays} dias.</li>
     *   <li>O nó local já registrou a aplicação até o {@code origin_seq} desse evento
     *       em {@code sync_node_cursor}.</li>
     * </ol>
     *
     * <p>Nota: {@code sync_node_cursor} armazena apenas o cursor do nó local por
     * {@code origin_node}; portanto, a janela {@code retentionDays} define o tempo
     * máximo que um peer pode permanecer offline sem perder eventos no expurgo.</p>
     *
     * @param retentionDays janela mínima de retenção em dias (>= 1)
     * @return quantidade de linhas removidas
     */
    public long purgeOldEvents(int retentionDays) {
        if (retentionDays < 1) {
            throw new IllegalArgumentException("retentionDays deve ser maior ou igual a 1.");
        }
        String sql = """
                DELETE FROM public.sync_event e
                WHERE e.occurred_at < (NOW() - make_interval(days => ?))
                  AND EXISTS (
                      SELECT 1
                      FROM public.sync_node_cursor c
                      WHERE c.origin_node = e.origin_node
                        AND e.origin_seq <= c.last_applied_seq
                  )
                """;
        return jdbcTemplate.update(sql, retentionDays);
    }

    /**
     * Limpa o cache de metadados das tabelas (útil caso haja alteração de esquema em testes).
     */
    public void clearMetadataCache() {
        metadataCache.clear();
    }

    private TableSyncMetadata getMetadata(String tableName) {
        if (metadataCache.isEmpty()) {
            metadataCache.putAll(ClusterTableMetadataLoader.loadDomainTables(jdbcTemplate));
        }
        TableSyncMetadata metadata = metadataCache.get(tableName);
        if (metadata == null) {
            metadataCache.putAll(ClusterTableMetadataLoader.loadDomainTables(jdbcTemplate));
            metadata = metadataCache.get(tableName);
        }
        if (metadata == null) {
            throw new IllegalArgumentException("Tabela não permitida ou inexistente para replicação: " + tableName);
        }
        return metadata;
    }

    private void validateIncomingEvent(SyncEventDto event) {
        if (event == null) {
            throw new IllegalArgumentException("Evento de sincronização não pode ser nulo.");
        }
        if (!ClusterConstants.DOMAIN_TABLES_IN_FK_ORDER.contains(event.tableName())) {
            throw new IllegalArgumentException("Tabela fora da lista branca de replicação: " + event.tableName());
        }
        if (event.operation() == null || !ALLOWED_OPERATIONS.contains(event.operation())) {
            throw new IllegalArgumentException("Operação de sincronização inválida: " + event.operation());
        }
        if (event.rowDataJson() == null || event.rowDataJson().isBlank()) {
            throw new IllegalArgumentException("Payload JSON do evento não pode estar vazio.");
        }
    }

    private void enableSyncApplyingFlag(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT set_config(?, 'true', true)")) {
            ps.setString(1, ClusterConstants.SYNC_APPLYING_SETTING);
            ps.execute();
        }
    }

    private boolean isAlreadyRecorded(Connection conn, int originNode, long originSeq) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM public.sync_event WHERE origin_node = ? AND origin_seq = ?"
        )) {
            ps.setInt(1, originNode);
            ps.setLong(2, originSeq);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private boolean isOlderThanCurrentRowVersion(Connection conn, SyncEventDto event) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT last_occurred_at, last_origin_node FROM public.sync_row_version WHERE table_name = ? AND row_key = ?"
        )) {
            ps.setString(1, event.tableName());
            ps.setString(2, event.rowKey());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return false;
                }
                Instant existingTs = rs.getTimestamp("last_occurred_at").toInstant();
                int existingOrigin = rs.getInt("last_origin_node");
                Instant incomingTs = event.occurredAt();

                return existingTs.isAfter(incomingTs)
                        || (existingTs.equals(incomingTs) && existingOrigin > event.originNode());
            }
        }
    }

    private void executeRowMutation(Connection conn, TableSyncMetadata metadata, SyncEventDto event) throws SQLException {
        String sql = switch (event.operation()) {
            case ClusterConstants.OPERATION_INSERT, ClusterConstants.OPERATION_UPDATE -> buildUpsertSql(metadata);
            case ClusterConstants.OPERATION_DELETE -> buildDeleteSql(metadata);
            default -> throw new IllegalArgumentException("Operação não suportada: " + event.operation());
        };

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, event.rowDataJson());
            ps.executeUpdate();
        }
    }

    private String buildUpsertSql(TableSyncMetadata metadata) {
        String table = metadata.tableName();
        String allCols = String.join(", ", metadata.allColumns());
        String keyCols = String.join(", ", metadata.keyColumns());
        String overridingClause = metadata.hasIdentityColumn() ? "OVERRIDING SYSTEM VALUE " : "";

        if (metadata.nonKeyColumns().isEmpty()) {
            return "INSERT INTO public." + table + " (" + allCols + ") " + overridingClause +
                    "SELECT " + allCols + " FROM jsonb_populate_record(NULL::public." + table + ", CAST(? AS jsonb)) " +
                    "ON CONFLICT (" + keyCols + ") DO NOTHING";
        }

        String updateAssignments = metadata.nonKeyColumns().stream()
                .map(col -> col + " = EXCLUDED." + col)
                .collect(Collectors.joining(", "));

        return "INSERT INTO public." + table + " (" + allCols + ") " + overridingClause +
                "SELECT " + allCols + " FROM jsonb_populate_record(NULL::public." + table + ", CAST(? AS jsonb)) " +
                "ON CONFLICT (" + keyCols + ") DO UPDATE SET " + updateAssignments;
    }

    private String buildDeleteSql(TableSyncMetadata metadata) {
        String table = metadata.tableName();
        String whereClause = metadata.keyColumns().stream()
                .map(col -> "t." + col + " = r." + col)
                .collect(Collectors.joining(" AND "));

        return "DELETE FROM public." + table + " t " +
                "USING jsonb_populate_record(NULL::public." + table + ", CAST(? AS jsonb)) r " +
                "WHERE " + whereClause;
    }

    private void upsertRowVersion(Connection conn, SyncEventDto event) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO public.sync_row_version (table_name, row_key, last_occurred_at, last_origin_node)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (table_name, row_key) DO UPDATE SET
                    last_occurred_at = EXCLUDED.last_occurred_at,
                    last_origin_node = EXCLUDED.last_origin_node
                """)) {
            ps.setString(1, event.tableName());
            ps.setString(2, event.rowKey());
            ps.setTimestamp(3, Timestamp.from(event.occurredAt()));
            ps.setInt(4, event.originNode());
            ps.executeUpdate();
        }
    }

    private void insertSyncEventHistory(Connection conn, SyncEventDto event) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO public.sync_event (
                    origin_node, origin_seq, tx_id, table_name, operation, row_key, row_data, occurred_at
                )
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
                ON CONFLICT (origin_node, origin_seq) DO NOTHING
                """)) {
            ps.setInt(1, event.originNode());
            ps.setLong(2, event.originSeq());
            ps.setLong(3, event.txId());
            ps.setString(4, event.tableName());
            ps.setString(5, event.operation());
            ps.setString(6, event.rowKey());
            ps.setString(7, event.rowDataJson());
            ps.setTimestamp(8, Timestamp.from(event.occurredAt()));
            ps.executeUpdate();
        }
    }

    private void upsertNodeCursor(Connection conn, int originNode, long originSeq) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO public.sync_node_cursor (origin_node, last_applied_seq, updated_at)
                VALUES (?, ?, clock_timestamp())
                ON CONFLICT (origin_node) DO UPDATE SET
                    last_applied_seq = GREATEST(public.sync_node_cursor.last_applied_seq, EXCLUDED.last_applied_seq),
                    updated_at = EXCLUDED.updated_at
                """)) {
            ps.setInt(1, originNode);
            ps.setLong(2, originSeq);
            ps.executeUpdate();
        }
    }

    private void recordConflict(
            Connection conn,
            SyncEventDto event,
            String resolution,
            String details
    ) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO public.sync_conflict (
                    origin_node, origin_seq, table_name, operation, row_key, row_data, resolution, details
                )
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                """)) {
            ps.setInt(1, event.originNode());
            ps.setLong(2, event.originSeq());
            ps.setString(3, event.tableName());
            ps.setString(4, event.operation());
            ps.setString(5, event.rowKey());
            ps.setString(6, event.rowDataJson());
            ps.setString(7, resolution);
            ps.setString(8, details);
            ps.executeUpdate();
        }
    }
}
