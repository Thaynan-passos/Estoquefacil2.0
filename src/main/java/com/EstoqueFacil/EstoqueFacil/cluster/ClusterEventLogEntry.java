package com.EstoqueFacil.EstoqueFacil.cluster;

import java.time.Instant;

/**
 * Registro cronológico de eventos relevantes de falha, eleição e recuperação do cluster.
 */
public record ClusterEventLogEntry(
        Instant timestamp,
        String category,
        String severity,
        String message
) {
}
