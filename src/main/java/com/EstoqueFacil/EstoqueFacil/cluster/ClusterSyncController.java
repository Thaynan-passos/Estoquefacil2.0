package com.EstoqueFacil.EstoqueFacil.cluster;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Endpoints HTTP de sincronização interna, consenso Raft e consulta de status do cluster.
 */
@RestController
public class ClusterSyncController {

    private final ClusterProperties properties;
    private final ClusterSyncService syncService;
    private final RaftConsensusService raftConsensusService;
    private final QuorumReplicationService quorumReplicationService;

    @Autowired
    public ClusterSyncController(
            ClusterProperties properties,
            ClusterSyncService syncService,
            RaftConsensusService raftConsensusService,
            QuorumReplicationService quorumReplicationService
    ) {
        this.properties = properties;
        this.syncService = syncService;
        this.raftConsensusService = raftConsensusService;
        this.quorumReplicationService = quorumReplicationService;
    }

    @GetMapping("/internal/sync/ping")
    public ResponseEntity<Map<String, Object>> ping() {
        return ResponseEntity.ok(Map.of(
                "status", "OK",
                "nodeId", properties.getNodeId(),
                "nodeName", properties.getNodeName(),
                "totalNodes", properties.getTotalNodes(),
                "role", raftConsensusService.getRole().name(),
                "term", raftConsensusService.getCurrentTerm()
        ));
    }

    @GetMapping("/internal/sync/events")
    public ResponseEntity<SyncPullResponse> pullEvents(
            @RequestParam(name = "cursors", required = false) String rawCursors,
            @RequestParam(name = "limit", defaultValue = "200") int limit
    ) {
        Map<Integer, Long> parsedCursors = ClusterSyncService.parseCursors(rawCursors);
        SyncPullResponse response = syncService.pullEventsForPeer(parsedCursors, limit);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/internal/sync/replicate")
    public ResponseEntity<SyncReplicateResponse> replicateBatch(@RequestBody SyncReplicateRequest request) {
        return ResponseEntity.ok(quorumReplicationService.applyReplicatedBatch(request));
    }

    @PostMapping("/internal/raft/vote")
    public ResponseEntity<RaftVoteResponse> requestVote(@RequestBody RaftVoteRequest request) {
        return ResponseEntity.ok(raftConsensusService.handleVoteRequest(request));
    }

    @PostMapping("/internal/raft/heartbeat")
    public ResponseEntity<RaftHeartbeatResponse> heartbeat(@RequestBody RaftHeartbeatRequest request) {
        return ResponseEntity.ok(raftConsensusService.handleHeartbeat(request));
    }

    @GetMapping("/api/cluster/status")
    public ResponseEntity<ClusterStatusDto> status() {
        return ResponseEntity.ok(syncService.getClusterStatus());
    }
}
