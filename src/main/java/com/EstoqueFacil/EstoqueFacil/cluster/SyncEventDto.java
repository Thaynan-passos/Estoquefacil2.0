package com.EstoqueFacil.EstoqueFacil.cluster;

import java.time.Instant;

/**
 * Evento de alteração replicado entre os nós do cluster.
 */
public record SyncEventDto(
        int originNode,
        long originSeq,
        long txId,
        String tableName,
        String operation,
        String rowKey,
        String rowDataJson,
        Instant occurredAt
) {
}
