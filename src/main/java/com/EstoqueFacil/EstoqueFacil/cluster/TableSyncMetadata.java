package com.EstoqueFacil.EstoqueFacil.cluster;

import java.util.List;

/**
 * Metadados estruturais de uma tabela sincronizada no PostgreSQL.
 */
public record TableSyncMetadata(
        String tableName,
        List<String> allColumns,
        List<String> keyColumns,
        List<String> nonKeyColumns,
        boolean hasIdentityColumn,
        String identitySequenceName
) {
}
