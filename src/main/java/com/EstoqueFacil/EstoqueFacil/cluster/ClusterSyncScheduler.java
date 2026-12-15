package com.EstoqueFacil.EstoqueFacil.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Agenda ciclos periódicos de consenso Raft, sincronização de recuperação e expurgo.
 */
@Component
public class ClusterSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(ClusterSyncScheduler.class);

    private final ClusterProperties properties;
    private final ClusterSyncService syncService;
    private final ClusterEventRepository eventRepository;
    private final RaftConsensusService raftConsensusService;

    public ClusterSyncScheduler(
            ClusterProperties properties,
            ClusterSyncService syncService,
            ClusterEventRepository eventRepository
    ) {
        this(properties, syncService, eventRepository, null);
    }

    @Autowired
    public ClusterSyncScheduler(
            ClusterProperties properties,
            ClusterSyncService syncService,
            ClusterEventRepository eventRepository,
            RaftConsensusService raftConsensusService
    ) {
        this.properties = properties;
        this.syncService = syncService;
        this.eventRepository = eventRepository;
        this.raftConsensusService = raftConsensusService;
    }

    @Scheduled(
            fixedDelayString = "${cluster.heartbeat-interval-ms:1000}",
            initialDelay = 1000
    )
    public void runRaftTick() {
        if (!properties.isEnabled() || raftConsensusService == null) {
            return;
        }
        raftConsensusService.tick();
    }

    @Scheduled(
            fixedDelayString = "${cluster.sync-interval-ms:3000}",
            initialDelayString = "${cluster.sync-interval-ms:3000}"
    )
    public void runSyncCycle() {
        if (!properties.isEnabled()) {
            return;
        }
        syncService.syncWithAllPeers();
    }

    /**
     * Expurga eventos antigos da sync_event que já foram propagados a todos os nós.
     * Intervalo configurável via {@code cluster.purge-interval-ms} (padrão: 1 hora).
     */
    @Scheduled(
            fixedDelayString = "${cluster.purge-interval-ms:3600000}",
            initialDelayString = "${cluster.purge-interval-ms:3600000}"
    )
    public void runPurgeCycle() {
        if (!properties.isEnabled() || !properties.isPurgeEnabled()) {
            return;
        }
        int retentionDays = properties.getPurgeRetentionDays();
        long deleted = eventRepository.purgeOldEvents(retentionDays);
        if (deleted > 0) {
            log.info("Expurgo sync_event: {} eventos removidos (retenção: {} dias).", deleted, retentionDays);
        }
    }
}
