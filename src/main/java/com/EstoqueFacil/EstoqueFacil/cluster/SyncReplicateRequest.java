package com.EstoqueFacil.EstoqueFacil.cluster;

import java.util.List;

/**
 * Lote de eventos enviado pelo líder Raft para replicação semi-síncrona por quórum.
 */
public record SyncReplicateRequest(
        long term,
        int leaderId,
        List<SyncEventDto> events
) {
}
