package com.EstoqueFacil.EstoqueFacil.cluster;

import java.util.List;
import java.util.Map;

/**
 * Constantes centralizadas da arquitetura de sincronização Multi-Master.
 */
public final class ClusterConstants {

    public static final String SYNC_HEADER_NAME = "X-Cluster-Token";
    public static final String SYNC_APPLYING_SETTING = "app.sync_applying";

    public static final int DEFAULT_TOTAL_NODES = 3;
    public static final long DEFAULT_SYNC_INTERVAL_MS = 3000L;
    public static final int DEFAULT_HTTP_TIMEOUT_MS = 2000;
    public static final int DEFAULT_BATCH_SIZE = 200;
    public static final int MAX_BATCH_SIZE = 1000;
    public static final int MAX_PULL_ROUNDS_PER_CYCLE = 20;

    public static final String SYNC_ORIGIN_SEQUENCE = "sync_origin_seq";
    public static final String SYNC_TRIGGER_FUNCTION = "fn_sync_capture_change";

    public static final String OPERATION_INSERT = "INSERT";
    public static final String OPERATION_UPDATE = "UPDATE";
    public static final String OPERATION_DELETE = "DELETE";

    public static final String RESOLUTION_IGNORED_OLDER_LWW = "IGNORED_OLDER_LWW";
    public static final String RESOLUTION_UNIQUE_CONFLICT = "UNIQUE_CONSTRAINT_CONFLICT";
    public static final String RESOLUTION_APPLY_ERROR = "APPLY_ERROR";

    /**
     * Lista branca de tabelas de domínio em ordem topológica de chaves estrangeiras.
     */
    public static final List<String> DOMAIN_TABLES_IN_FK_ORDER = List.of(
            "endereco",
            "telefone",
            "produto",
            "setor",
            "funcionario",
            "fornecedor",
            "funcionario_telefone",
            "fornecedor_telefone",
            "funcionario_setor",
            "lote",
            "movimentacao",
            "requisicao",
            "requisicao_produto",
            "relatorio",
            "password_reset_token"
    );

    /**
     * Colunas-chave para tabelas de junção sem chave primária declarada pelo Hibernate.
     */
    public static final Map<String, List<String>> JOIN_TABLE_KEY_COLUMNS = Map.of(
            "funcionario_telefone", List.of("fk_id_funcionario", "fk_id_telefone"),
            "fornecedor_telefone", List.of("fk_id_fornecedor", "fk_id_telefone")
    );

    private ClusterConstants() {
    }
}
