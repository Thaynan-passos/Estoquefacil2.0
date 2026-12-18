package com.EstoqueFacil.EstoqueFacil.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Serviço de replicação transacional semi-síncrona por quórum coordenada pelo líder Raft.
 */
@Service
public class QuorumReplicationService {

    private static final Logger log = LoggerFactory.getLogger(QuorumReplicationService.class);

    private final ClusterProperties properties;
    private final ClusterEventRepository eventRepository;
    private final RaftConsensusService raftConsensusService;
    private final RestClient restClient;
    private final ExecutorService executor;

    public QuorumReplicationService(
            ClusterProperties properties,
            ClusterEventRepository eventRepository,
            RaftConsensusService raftConsensusService
    ) {
        this.properties = properties;
        this.eventRepository = eventRepository;
        this.raftConsensusService = raftConsensusService;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getReplicationTimeoutMs());
        factory.setReadTimeout(properties.getReplicationTimeoutMs());
        this.restClient = RestClient.builder().requestFactory(factory).build();
        int poolSize = Math.max(4, Math.min(32, properties.getPeers().size() + 2));
        this.executor = Executors.newFixedThreadPool(poolSize, r -> {
            Thread t = new Thread(r, "quorum-repl");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Replica eventos gerados localmente após uma escrita no líder e aguarda confirmação de quórum.
     *
     * @param seqBeforeWrite último sequence local antes da operação de escrita
     * @return true se a maioria dos nós confirmou ou não houve alterações geradas
     */
    public boolean replicateAfterWrite(long seqBeforeWrite) {
        if (!properties.isEnabled() || !properties.isQuorumEnabled() || properties.getPeers().isEmpty()) {
            return true;
        }

        List<SyncEventDto> newEvents = eventRepository.findLocalEventsAfter(seqBeforeWrite, properties.getBatchSize());
        if (newEvents.isEmpty()) {
            return true;
        }

        long startNanos = System.nanoTime();
        long term = raftConsensusService.getCurrentTerm();
        SyncReplicateRequest request = new SyncReplicateRequest(term, properties.getNodeId(), newEvents);

        List<String> peers = properties.getPeers();
        int requiredFollowerAcks = Math.max(0, properties.getQuorumRequired() - 1);
        if (requiredFollowerAcks == 0) {
            return true;
        }

        ExecutorCompletionService<SyncReplicateResponse> completionService = new ExecutorCompletionService<>(executor);
        List<Future<SyncReplicateResponse>> futures = new ArrayList<>();
        for (String peerUrl : peers) {
            futures.add(completionService.submit(() -> pushToPeer(peerUrl, request)));
        }

        int acks = 0;
        long deadlineNanos = startNanos + TimeUnit.MILLISECONDS.toNanos(properties.getReplicationTimeoutMs());

        for (int i = 0; i < futures.size(); i++) {
            long remainingMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
            try {
                Future<SyncReplicateResponse> completed = completionService.poll(remainingMs, TimeUnit.MILLISECONDS);
                if (completed == null) {
                    break;
                }
                SyncReplicateResponse response = completed.get();
                if (response != null) {
                    if (response.term() > term) {
                        raftConsensusService.stepDownIfHigherTerm(response.term(),
                                "Termo superior recebido durante replicação.");
                        return false;
                    }
                    if (response.accepted()) {
                        acks++;
                        if (acks >= requiredFollowerAcks) {
                            break;
                        }
                    }
                }
            } catch (Exception ex) {
                log.debug("Falha ao aguardar confirmação de replicação: {}", ex.getMessage());
            }
        }

        long lagMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        raftConsensusService.setLastReplicationLagMs(lagMs);

        boolean quorumReached = acks >= requiredFollowerAcks;
        if (!quorumReached) {
            raftConsensusService.recordEvent("REPLICATION_WARN", "WARN",
                    String.format("Replicação semi-síncrona atingiu apenas %d/%d confirmações em %d ms.",
                            acks + 1, properties.getQuorumRequired(), lagMs));
            log.warn("Replicação semi-síncrona sem quórum completo: {}/{} ACKs de seguidores.",
                    acks, requiredFollowerAcks);
        }
        return quorumReached;
    }

    /**
     * Aplica lote de eventos replicados recebidos do líder.
     */
    public SyncReplicateResponse applyReplicatedBatch(SyncReplicateRequest request) {
        long currentTerm = raftConsensusService.getCurrentTerm();
        if (request.term() < currentTerm) {
            return new SyncReplicateResponse(currentTerm, false, properties.getNodeId(), 0, eventRepository.getCurrentCursors());
        }

        int applied = 0;
        if (request.events() != null) {
            for (SyncEventDto event : request.events()) {
                eventRepository.applyIncomingEvent(event);
                applied++;
            }
        }
        return new SyncReplicateResponse(
                Math.max(currentTerm, request.term()),
                true,
                properties.getNodeId(),
                applied,
                eventRepository.getCurrentCursors()
        );
    }

    private SyncReplicateResponse pushToPeer(String peerUrl, SyncReplicateRequest request) {
        try {
            return restClient.post()
                    .uri(peerUrl + "/internal/sync/replicate")
                    .header(ClusterConstants.SYNC_HEADER_NAME, properties.getSyncSecret())
                    .body(request)
                    .retrieve()
                    .body(SyncReplicateResponse.class);
        } catch (Exception ex) {
            return null;
        }
    }
}
