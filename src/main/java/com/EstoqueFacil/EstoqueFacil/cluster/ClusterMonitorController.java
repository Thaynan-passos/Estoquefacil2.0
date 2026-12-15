package com.EstoqueFacil.EstoqueFacil.cluster;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Endpoints públicos de saúde para balanceamento do frontend e painel administrativo de monitoramento.
 */
@RestController
@RequestMapping("/api/cluster")
public class ClusterMonitorController {

    private final ClusterProperties properties;
    private final ClusterSyncService syncService;
    private final RaftConsensusService raftConsensusService;
    private final ClusterEventRepository eventRepository;
    private final RequestMetricsFilter metricsFilter;

    public ClusterMonitorController(
            ClusterProperties properties,
            ClusterSyncService syncService,
            RaftConsensusService raftConsensusService,
            ClusterEventRepository eventRepository,
            RequestMetricsFilter metricsFilter
    ) {
        this.properties = properties;
        this.syncService = syncService;
        this.raftConsensusService = raftConsensusService;
        this.eventRepository = eventRepository;
        this.metricsFilter = metricsFilter;
    }

    /**
     * Endpoint leve consumido pelo balanceador de carga do frontend e scripts de saúde.
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        boolean dbHealthy = eventRepository.isDatabaseHealthy();
        RaftStateDto raft = raftConsensusService.getState();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", dbHealthy ? "UP" : "DB_DOWN");
        body.put("dbHealthy", dbHealthy);
        body.put("clusterEnabled", properties.isEnabled());
        body.put("nodeId", raft.nodeId());
        body.put("nodeName", raft.nodeName());
        body.put("selfUrl", raft.selfUrl());
        body.put("role", raft.role().name());
        body.put("currentTerm", raft.currentTerm());
        body.put("leaderId", raft.leaderId());
        body.put("leaderUrl", raft.leaderUrl());
        body.put("quorumActive", raft.quorumActive());
        body.put("degradedReadOnly", raft.degradedReadOnly());
        body.put("activeNodes", raft.activeNodes());
        body.put("totalNodes", raft.totalNodes());
        body.put("quorumRequired", raft.quorumRequired());
        body.put("lastReplicationLagMs", raft.lastReplicationLagMs());
        body.put("timestamp", Instant.now().toString());

        HttpStatus status = dbHealthy ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(body);
    }

    /**
     * Telemetria completa para o Dashboard Administrativo (restrito a GERENTE).
     */
    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Object>> metrics() {
        boolean dbHealthy = eventRepository.isDatabaseHealthy();
        RaftStateDto raft = raftConsensusService.getState();
        ClusterStatusDto syncStatus = syncService.getClusterStatus();
        List<Map<String, Object>> backups = dbHealthy ? eventRepository.findRecentBackups(10) : List.of();

        Map<String, Object> system = collectSystemResources();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("dbHealthy", dbHealthy);
        body.put("raft", raft);
        body.put("sync", syncStatus);
        body.put("requests", metricsFilter.snapshot());
        body.put("system", system);
        body.put("backups", backups);
        body.put("lastSuccessfulBackup", backups.stream()
                .filter(b -> "SUCCESS".equals(b.get("status")))
                .findFirst()
                .orElse(null));

        return ResponseEntity.ok(body);
    }

    @GetMapping("/backups")
    public ResponseEntity<List<Map<String, Object>>> listBackups() {
        return ResponseEntity.ok(eventRepository.findRecentBackups(20));
    }

    /**
     * Registra metadados de backup executado pelos scripts portáteis (autenticado via token do cluster ou GERENTE).
     */
    @PostMapping("/backup/record")
    public ResponseEntity<Map<String, Object>> recordBackup(
            @RequestHeader(value = ClusterConstants.SYNC_HEADER_NAME, required = false) String clusterToken,
            @RequestBody Map<String, Object> payload
    ) {
        if (clusterToken != null && !clusterToken.isBlank()) {
            String configured = properties.getSyncSecret();
            if (configured == null || configured.isBlank()
                    || !MessageDigest.isEqual(configured.getBytes(StandardCharsets.UTF_8),
                    clusterToken.getBytes(StandardCharsets.UTF_8))) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("error", "Token de cluster inválido."));
            }
        }

        String backupFile = String.valueOf(payload.getOrDefault("backupFile", "unknown"));
        String backupType = String.valueOf(payload.getOrDefault("backupType", "FULL"));
        long sizeBytes = payload.get("sizeBytes") instanceof Number n ? n.longValue() : 0L;
        String sha256 = payload.get("sha256") == null ? null : String.valueOf(payload.get("sha256"));
        String status = String.valueOf(payload.getOrDefault("status", "SUCCESS"));
        String details = payload.get("details") == null ? null : String.valueOf(payload.get("details"));

        eventRepository.recordBackupLog(properties.getNodeId(), backupFile, backupType, sizeBytes, sha256, status, details);
        return ResponseEntity.ok(Map.of("recorded", true, "nodeId", properties.getNodeId()));
    }

    private Map<String, Object> collectSystemResources() {
        Runtime rt = Runtime.getRuntime();
        long jvmMaxMb = rt.maxMemory() / (1024 * 1024);
        long jvmUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);

        OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
        double loadAvg = os.getSystemLoadAverage();
        int cpus = os.getAvailableProcessors();

        long osTotalRamMb = -1;
        long osFreeRamMb = -1;
        double processCpuPct = -1;
        if (os instanceof com.sun.management.OperatingSystemMXBean sunOs) {
            osTotalRamMb = sunOs.getTotalMemorySize() / (1024 * 1024);
            osFreeRamMb = sunOs.getFreeMemorySize() / (1024 * 1024);
            double cpuLoad = sunOs.getCpuLoad();
            if (cpuLoad >= 0) {
                processCpuPct = Math.round(cpuLoad * 1000.0) / 10.0;
            }
        }

        File cwd = new File(".");
        long diskFreeMb = cwd.getUsableSpace() / (1024 * 1024);
        long diskTotalMb = cwd.getTotalSpace() / (1024 * 1024);

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("availableProcessors", cpus);
        map.put("systemLoadAverage", loadAvg);
        map.put("systemCpuPercent", processCpuPct);
        map.put("jvmUsedMemoryMb", jvmUsedMb);
        map.put("jvmMaxMemoryMb", jvmMaxMb);
        map.put("osTotalMemoryMb", osTotalRamMb);
        map.put("osFreeMemoryMb", osFreeRamMb);
        map.put("diskFreeMb", diskFreeMb);
        map.put("diskTotalMb", diskTotalMb);
        return map;
    }
}
