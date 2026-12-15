package com.EstoqueFacil.EstoqueFacil.cluster;

import java.util.List;
import java.util.Map;

/**
 * Resposta de pull incremental de eventos de sincronização de um nó par.
 */
public record SyncPullResponse(
        int responderNodeId,
        List<SyncEventDto> events,
        boolean hasMore,
        Map<Integer, Long> responderCursors
) {
}
