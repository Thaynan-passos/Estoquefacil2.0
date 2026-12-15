package com.EstoqueFacil.EstoqueFacil.cluster;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Utilitário compartilhado para inspecionar metadados das tabelas sincronizadas no PostgreSQL.
 */
final class ClusterTableMetadataLoader {

    private ClusterTableMetadataLoader() {
    }

    static Map<String, TableSyncMetadata> loadDomainTables(JdbcTemplate jdbcTemplate) {
        Map<String, TableSyncMetadata> metadataMap = new LinkedHashMap<>();
        for (String tableName : ClusterConstants.DOMAIN_TABLES_IN_FK_ORDER) {
            if (!tableExists(jdbcTemplate, tableName)) {
                continue;
            }
            TableSyncMetadata metadata = loadSingleTable(jdbcTemplate, tableName);
            if (metadata != null) {
                metadataMap.put(tableName, metadata);
            }
        }
        return metadataMap;
    }

    static boolean tableExists(JdbcTemplate jdbcTemplate, String tableName) {
        Boolean exists = jdbcTemplate.queryForObject(
                "SELECT EXISTS (" +
                        "SELECT 1 FROM information_schema.tables " +
                        "WHERE table_schema = 'public' AND table_name = ?" +
                        ")",
                Boolean.class,
                tableName
        );
        return Boolean.TRUE.equals(exists);
    }

    private static TableSyncMetadata loadSingleTable(JdbcTemplate jdbcTemplate, String tableName) {
        List<String> allColumns = new ArrayList<>();
        boolean[] hasIdentity = {false};

        jdbcTemplate.query(
                "SELECT column_name, is_identity " +
                        "FROM information_schema.columns " +
                        "WHERE table_schema = 'public' AND table_name = ? " +
                        "ORDER BY ordinal_position",
                rs -> {
                    allColumns.add(rs.getString("column_name"));
                    if ("YES".equalsIgnoreCase(rs.getString("is_identity"))) {
                        hasIdentity[0] = true;
                    }
                },
                tableName
        );

        if (allColumns.isEmpty()) {
            return null;
        }

        List<String> keyColumns = jdbcTemplate.queryForList(
                "SELECT a.attname " +
                        "FROM pg_index i " +
                        "JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY(i.indkey) " +
                        "WHERE i.indrelid = ('public.' || ?)::regclass AND i.indisprimary " +
                        "ORDER BY array_position(i.indkey, a.attnum)",
                String.class,
                tableName
        );

        if (keyColumns.isEmpty()) {
            List<String> joinKeys = ClusterConstants.JOIN_TABLE_KEY_COLUMNS.get(tableName);
            if (joinKeys == null || joinKeys.isEmpty()) {
                throw new IllegalStateException(
                        "Tabela sincronizada '" + tableName + "' não possui chave primária definida."
                );
            }
            keyColumns = new ArrayList<>(joinKeys);
        }

        List<String> nonKeyColumns = new ArrayList<>();
        for (String col : allColumns) {
            if (!keyColumns.contains(col)) {
                nonKeyColumns.add(col);
            }
        }

        String identitySequenceName = null;
        if (keyColumns.size() == 1) {
            identitySequenceName = jdbcTemplate.queryForObject(
                    "SELECT pg_get_serial_sequence('public.' || ?, ?)",
                    String.class,
                    tableName,
                    keyColumns.getFirst()
            );
        }

        return new TableSyncMetadata(
                tableName,
                List.copyOf(allColumns),
                List.copyOf(keyColumns),
                List.copyOf(nonKeyColumns),
                hasIdentity[0],
                identitySequenceName
        );
    }
}
