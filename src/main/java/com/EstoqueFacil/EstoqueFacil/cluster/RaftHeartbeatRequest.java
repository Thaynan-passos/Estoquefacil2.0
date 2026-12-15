package com.EstoqueFacil.EstoqueFacil.cluster;

import java.util.Map;

/**
 * Heartbeat periódico enviado pelo líder Raft para manter autoridade e propagar visão de quórum.
 */
public record RaftHeartbeatRequest(
        long term,
        int leaderId,
        String leaderUrl,
        int leaderActiveNodes,
        Map<Integer, Long> leaderCursors
) {
}
