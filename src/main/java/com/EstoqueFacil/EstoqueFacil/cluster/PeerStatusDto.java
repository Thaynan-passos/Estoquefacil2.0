package com.EstoqueFacil.EstoqueFacil.cluster;

import java.time.Instant;

/**
 * Estado operacional de comunicação com um nó par do cluster.
 */
public record PeerStatusDto(
        String peerUrl,
        boolean online,
        Instant lastSuccessAt,
        Instant lastAttemptAt,
        long totalEventsPulled,
        String lastError
) {
}
