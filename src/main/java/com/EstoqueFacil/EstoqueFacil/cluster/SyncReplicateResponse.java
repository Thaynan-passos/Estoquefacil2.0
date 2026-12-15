package com.EstoqueFacil.EstoqueFacil.cluster;

import java.util.Map;

/**
 * Confirmação de aplicação de lote replicado em um seguidor.
 */
public record SyncReplicateResponse(
        long term,
        boolean accepted,
        int nodeId,
        int appliedCount,
        Map<Integer, Long> cursors
) {
}
