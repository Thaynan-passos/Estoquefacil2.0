package com.EstoqueFacil.EstoqueFacil.cluster;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Propriedades de configuração do nó no cluster Multi-Master.
 */
@ConfigurationProperties(prefix = "cluster")
public class ClusterProperties {

    private boolean enabled = false;
    private int nodeId = 1;
    private String nodeName = "";
    private String selfUrl = "";
    private int totalNodes = ClusterConstants.DEFAULT_TOTAL_NODES;
    private List<String> peers = new ArrayList<>();
    private String syncSecret = "";
    private long syncIntervalMs = ClusterConstants.DEFAULT_SYNC_INTERVAL_MS;
    private int httpTimeoutMs = ClusterConstants.DEFAULT_HTTP_TIMEOUT_MS;
    private int batchSize = ClusterConstants.DEFAULT_BATCH_SIZE;
    private boolean seedEnabled = true;
    private boolean purgeEnabled = true;
    private int purgeRetentionDays = 30;
    private long purgeIntervalMs = 3_600_000L; // 1 hora
    private boolean quorumEnabled = true;
    private long heartbeatIntervalMs = 1000L;
    private long electionTimeoutMinMs = 2500L;
    private long electionTimeoutMaxMs = 4500L;
    private int replicationTimeoutMs = 3000;
    private String backupDir = "./backups";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getNodeId() {
        return nodeId;
    }

    public void setNodeId(int nodeId) {
        this.nodeId = nodeId;
    }

    public String getNodeName() {
        if (nodeName == null || nodeName.isBlank()) {
            return String.format("NODE-%02d", nodeId);
        }
        return nodeName.trim();
    }

    public void setNodeName(String nodeName) {
        this.nodeName = nodeName == null ? "" : nodeName.trim();
    }

    public String getSelfUrl() {
        return selfUrl;
    }

    public void setSelfUrl(String selfUrl) {
        if (selfUrl == null) {
            this.selfUrl = "";
            return;
        }
        String trimmed = selfUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        this.selfUrl = trimmed;
    }

    public int getTotalNodes() {
        return totalNodes;
    }

    public void setTotalNodes(int totalNodes) {
        this.totalNodes = totalNodes;
    }

    public List<String> getPeers() {
        return peers;
    }

    public void setPeers(List<String> peers) {
        if (peers == null) {
            this.peers = new ArrayList<>();
            return;
        }
        List<String> normalized = new ArrayList<>();
        for (String peer : peers) {
            if (peer == null) {
                continue;
            }
            String trimmed = peer.trim();
            while (trimmed.endsWith("/")) {
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            }
            if (!trimmed.isEmpty()) {
                normalized.add(trimmed);
            }
        }
        this.peers = normalized;
    }

    public String getSyncSecret() {
        return syncSecret;
    }

    public void setSyncSecret(String syncSecret) {
        this.syncSecret = syncSecret == null ? "" : syncSecret.trim();
    }

    public long getSyncIntervalMs() {
        return syncIntervalMs;
    }

    public void setSyncIntervalMs(long syncIntervalMs) {
        this.syncIntervalMs = syncIntervalMs;
    }

    public int getHttpTimeoutMs() {
        return httpTimeoutMs;
    }

    public void setHttpTimeoutMs(int httpTimeoutMs) {
        this.httpTimeoutMs = httpTimeoutMs;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public boolean isSeedEnabled() {
        return seedEnabled;
    }

    public void setSeedEnabled(boolean seedEnabled) {
        this.seedEnabled = seedEnabled;
    }

    public boolean isPurgeEnabled() {
        return purgeEnabled;
    }

    public void setPurgeEnabled(boolean purgeEnabled) {
        this.purgeEnabled = purgeEnabled;
    }

    public int getPurgeRetentionDays() {
        return purgeRetentionDays;
    }

    public void setPurgeRetentionDays(int purgeRetentionDays) {
        this.purgeRetentionDays = purgeRetentionDays;
    }

    public long getPurgeIntervalMs() {
        return purgeIntervalMs;
    }

    public void setPurgeIntervalMs(long purgeIntervalMs) {
        this.purgeIntervalMs = purgeIntervalMs;
    }

    public boolean isQuorumEnabled() {
        return quorumEnabled;
    }

    public void setQuorumEnabled(boolean quorumEnabled) {
        this.quorumEnabled = quorumEnabled;
    }

    public long getHeartbeatIntervalMs() {
        return heartbeatIntervalMs;
    }

    public void setHeartbeatIntervalMs(long heartbeatIntervalMs) {
        this.heartbeatIntervalMs = heartbeatIntervalMs;
    }

    public long getElectionTimeoutMinMs() {
        return electionTimeoutMinMs;
    }

    public void setElectionTimeoutMinMs(long electionTimeoutMinMs) {
        this.electionTimeoutMinMs = electionTimeoutMinMs;
    }

    public long getElectionTimeoutMaxMs() {
        return electionTimeoutMaxMs;
    }

    public void setElectionTimeoutMaxMs(long electionTimeoutMaxMs) {
        this.electionTimeoutMaxMs = electionTimeoutMaxMs;
    }

    public int getReplicationTimeoutMs() {
        return replicationTimeoutMs;
    }

    public void setReplicationTimeoutMs(int replicationTimeoutMs) {
        this.replicationTimeoutMs = replicationTimeoutMs;
    }

    public String getBackupDir() {
        return backupDir;
    }

    public void setBackupDir(String backupDir) {
        this.backupDir = (backupDir == null || backupDir.isBlank()) ? "./backups" : backupDir.trim();
    }

    public int getQuorumRequired() {
        if (!enabled || !quorumEnabled) {
            return 1;
        }
        return (totalNodes / 2) + 1;
    }

    /**
     * Valida os parâmetros obrigatórios quando o modo cluster está ativo.
     */
    public void validate() {
        if (!enabled) {
            return;
        }
        if (totalNodes < 1) {
            throw new IllegalStateException("Configuração inválida do cluster: totalNodes deve ser maior ou igual a 1.");
        }
        if (nodeId < 1 || nodeId > totalNodes) {
            throw new IllegalStateException(
                    "Configuração inválida do cluster: nodeId (" + nodeId + ") deve estar entre 1 e " + totalNodes + "."
            );
        }
        if (syncSecret == null || syncSecret.isBlank()) {
            throw new IllegalStateException(
                    "Configuração inválida do cluster: CLUSTER_SYNC_SECRET deve ser definido quando CLUSTER_ENABLED=true."
            );
        }
        if (batchSize < 1 || batchSize > ClusterConstants.MAX_BATCH_SIZE) {
            throw new IllegalStateException(
                    "Configuração inválida do cluster: batchSize deve estar entre 1 e " + ClusterConstants.MAX_BATCH_SIZE + "."
            );
        }
        if (httpTimeoutMs < 100) {
            throw new IllegalStateException("Configuração inválida do cluster: httpTimeoutMs deve ser maior ou igual a 100 ms.");
        }
        if (syncIntervalMs < 200) {
            throw new IllegalStateException("Configuração inválida do cluster: syncIntervalMs deve ser maior ou igual a 200 ms.");
        }
        if (purgeRetentionDays < 1) {
            throw new IllegalStateException("Configuração inválida do cluster: purgeRetentionDays deve ser maior ou igual a 1.");
        }
        if (purgeIntervalMs < 60_000L) {
            throw new IllegalStateException("Configuração inválida do cluster: purgeIntervalMs deve ser maior ou igual a 60000 ms (1 minuto).");
        }
        if (heartbeatIntervalMs < 200) {
            throw new IllegalStateException("Configuração inválida do cluster: heartbeatIntervalMs deve ser maior ou igual a 200 ms.");
        }
        if (electionTimeoutMinMs <= heartbeatIntervalMs || electionTimeoutMaxMs < electionTimeoutMinMs) {
            throw new IllegalStateException("Configuração inválida do cluster: janela de eleição deve ser maior que heartbeatIntervalMs.");
        }
        if (replicationTimeoutMs < 200) {
            throw new IllegalStateException("Configuração inválida do cluster: replicationTimeoutMs deve ser maior ou igual a 200 ms.");
        }
    }
}
