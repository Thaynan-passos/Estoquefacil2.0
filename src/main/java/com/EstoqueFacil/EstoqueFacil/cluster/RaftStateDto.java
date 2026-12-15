package com.EstoqueFacil.EstoqueFacil.cluster;

import java.time.Instant;
import java.util.List;

/**
 * Estado consolidado do consenso Raft e do quórum neste nó.
 */
public record RaftStateDto(
        int nodeId,
        String nodeName,
        String selfUrl,
        RaftRole role,
        long currentTerm,
        Integer leaderId,
        String leaderUrl,
        boolean quorumActive,
        boolean degradedReadOnly,
        int activeNodes,
        int totalNodes,
        int quorumRequired,
        long lastReplicationLagMs,
        Instant lastHeartbeatAt,
        List<ClusterEventLogEntry> failureHistory
) {
}
