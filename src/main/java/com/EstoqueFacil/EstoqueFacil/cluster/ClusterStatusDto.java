package com.EstoqueFacil.EstoqueFacil.cluster;

import java.util.List;
import java.util.Map;

/**
 * Visão consolidada do estado de sincronização do nó atual.
 */
public record ClusterStatusDto(
        boolean enabled,
        int nodeId,
        int totalNodes,
        Map<Integer, Long> cursors,
        long totalConflicts,
        List<PeerStatusDto> peers
) {
}
