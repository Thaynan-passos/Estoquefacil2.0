package com.EstoqueFacil.EstoqueFacil.cluster;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Indicador de saúde do nó no cluster distribuído com consenso Raft e quórum.
 */
@Component("clusterSync")
public class ClusterSyncHealthIndicator implements HealthIndicator {

    private final ClusterSyncService syncService;
    private final RaftConsensusService raftConsensusService;

    public ClusterSyncHealthIndicator(ClusterSyncService syncService) {
        this(syncService, null);
    }

    @Autowired
    public ClusterSyncHealthIndicator(ClusterSyncService syncService, RaftConsensusService raftConsensusService) {
        this.syncService = syncService;
        this.raftConsensusService = raftConsensusService;
    }

    @Override
    public Health health() {
        ClusterStatusDto status = syncService.getClusterStatus();
        if (!status.enabled()) {
            return Health.up()
                    .withDetail("mode", "SINGLE_NODE")
                    .build();
        }

        long onlinePeers = status.peers().stream().filter(PeerStatusDto::online).count();
        int totalPeers = status.peers().size();

        String mode;
        if (raftConsensusService != null) {
            mode = raftConsensusService.isQuorumActive()
                    ? (onlinePeers == totalPeers ? "QUORUM_FULL_HEALTHY" : "QUORUM_HEALTHY")
                    : "DEGRADED_READ_ONLY";
        } else {
            mode = (totalPeers == 0 || onlinePeers == totalPeers) ? "MESH_HEALTHY" : "DEGRADED_STANDALONE";
        }

        Health.Builder builder = Health.up()
                .withDetail("mode", mode)
                .withDetail("nodeId", status.nodeId())
                .withDetail("totalNodes", status.totalNodes())
                .withDetail("onlinePeers", onlinePeers)
                .withDetail("totalPeers", totalPeers)
                .withDetail("conflicts", status.totalConflicts());

        if (raftConsensusService != null) {
            RaftStateDto raft = raftConsensusService.getState();
            builder.withDetail("role", raft.role().name())
                    .withDetail("term", raft.currentTerm())
                    .withDetail("leaderId", raft.leaderId() == null ? "NONE" : raft.leaderId())
                    .withDetail("quorumActive", raft.quorumActive())
                    .withDetail("degradedReadOnly", raft.degradedReadOnly())
                    .withDetail("activeNodes", raft.activeNodes());
        }
        return builder.build();
    }
}
