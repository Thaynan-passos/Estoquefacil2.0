package com.EstoqueFacil.EstoqueFacil.cluster;

import java.util.Map;

/**
 * Resposta ao heartbeat do líder Raft.
 */
public record RaftHeartbeatResponse(
        long term,
        boolean success,
        int responderId,
        String responderUrl,
        Map<Integer, Long> responderCursors
) {
}
