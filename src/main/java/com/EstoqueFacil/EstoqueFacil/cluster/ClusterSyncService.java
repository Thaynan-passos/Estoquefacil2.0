package com.EstoqueFacil.EstoqueFacil.cluster;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Orquestra a sincronização incremental Peer-to-Peer entre este nó e os demais nós do cluster.
 */
@Service
public class ClusterSyncService {

    private static final Logger log = LoggerFactory.getLogger(ClusterSyncService.class);

    private final ClusterProperties properties;
    private final ClusterEventRepository eventRepository;
    private final RestClient restClient;
    private final AtomicBoolean syncRunning = new AtomicBoolean(false);
    private final Map<String, PeerStatusDto> peerStatuses = new ConcurrentHashMap<>();
    private final ExecutorService syncExecutor;
    private final Object applyLock = new Object();

    public ClusterSyncService(ClusterProperties properties, ClusterEventRepository eventRepository) {
        this.properties = properties;
        this.eventRepository = eventRepository;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getHttpTimeoutMs());
        requestFactory.setReadTimeout(properties.getHttpTimeoutMs());

        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();

        int poolSize = Math.max(2, Math.min(16, Math.max(1, properties.getPeers().size())));
        this.syncExecutor = Executors.newFixedThreadPool(poolSize, r -> {
            Thread t = new Thread(r, "cluster-sync-pull");
            t.setDaemon(true);
            return t;
        });

        for (String peer : properties.getPeers()) {
            peerStatuses.put(peer, new PeerStatusDto(peer, false, null, null, 0L, "Aguardando primeira sincronização"));
        }
    }

    @PreDestroy
    public void shutdown() {
        syncExecutor.shutdownNow();
    }

    /**
     * Executa uma rodada paralela de sincronização com todos os pares configurados sem sobreposição.
     */
    public void syncWithAllPeers() {
        if (!properties.isEnabled() || properties.getPeers().isEmpty()) {
            return;
        }
        if (!syncRunning.compareAndSet(false, true)) {
            return;
        }
        try {
            List<String> peers = properties.getPeers();
            List<Future<?>> futures = new ArrayList<>(peers.size());
            for (String peerUrl : peers) {
                futures.add(syncExecutor.submit(() -> syncWithPeer(peerUrl)));
            }
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception ex) {
                    log.debug("Erro na sincronização paralela de par: {}", ex.getMessage());
                }
            }
        } finally {
            syncRunning.set(false);
        }
    }

    /**
     * Puxa e aplica eventos pendentes de um par específico.
     *
     * @param peerUrl URL base do nó par (ex.: http://192.168.0.12:8080)
     */
    public void syncWithPeer(String peerUrl) {
        PeerStatusDto previousStatus = peerStatuses.get(peerUrl);
        boolean wasOnline = previousStatus != null && previousStatus.online();
        long previousPulled = previousStatus == null ? 0L : previousStatus.totalEventsPulled();
        Instant lastSuccessAt = previousStatus == null ? null : previousStatus.lastSuccessAt();
        Instant attemptAt = Instant.now();

        long pulledInCycle = 0L;

        try {
            for (int round = 0; round < ClusterConstants.MAX_PULL_ROUNDS_PER_CYCLE; round++) {
                Map<Integer, Long> currentCursors = eventRepository.getCurrentCursors();
                String serializedCursors = serializeCursors(currentCursors);

                SyncPullResponse response = restClient.get()
                        .uri(peerUrl + "/internal/sync/events?cursors={cursors}&limit={limit}",
                                serializedCursors, properties.getBatchSize())
                        .header(ClusterConstants.SYNC_HEADER_NAME, properties.getSyncSecret())
                        .retrieve()
                        .body(SyncPullResponse.class);

                if (response == null || response.events() == null || response.events().isEmpty()) {
                    break;
                }

                synchronized (applyLock) {
                    for (SyncEventDto event : response.events()) {
                        eventRepository.applyIncomingEvent(event);
                        pulledInCycle++;
                    }
                }

                if (!response.hasMore()) {
                    break;
                }
            }

            Instant now = Instant.now();
            peerStatuses.put(peerUrl, new PeerStatusDto(
                    peerUrl,
                    true,
                    now,
                    attemptAt,
                    previousPulled + pulledInCycle,
                    null
            ));

            if (!wasOnline) {
                log.info("Conexão restabelecida com o nó par {}.", peerUrl);
            }
            if (pulledInCycle > 0) {
                log.info("Sincronizados {} eventos a partir do nó par {}.", pulledInCycle, peerUrl);
            }
        } catch (Exception ex) {
            String safeError = sanitizeErrorMessage(ex);
            peerStatuses.put(peerUrl, new PeerStatusDto(
                    peerUrl,
                    false,
                    lastSuccessAt,
                    attemptAt,
                    previousPulled + pulledInCycle,
                    safeError
            ));

            if (wasOnline || previousStatus == null || previousStatus.lastAttemptAt() == null) {
                log.warn("Nó par {} indisponível no momento ({}). Operação local segue normalmente.", peerUrl, safeError);
            }
        }
    }

    /**
     * Fornece eventos locais solicitados por outro nó do cluster.
     */
    public SyncPullResponse pullEventsForPeer(Map<Integer, Long> remoteCursors, int requestedLimit) {
        int effectiveLimit = requestedLimit > 0 ? requestedLimit : properties.getBatchSize();
        return eventRepository.findEventsAfterCursors(remoteCursors, effectiveLimit);
    }

    /**
     * Retorna o estado consolidado do cluster visto por este nó.
     */
    public ClusterStatusDto getClusterStatus() {
        List<PeerStatusDto> orderedPeers = new ArrayList<>();
        for (String peer : properties.getPeers()) {
            PeerStatusDto status = peerStatuses.get(peer);
            if (status != null) {
                orderedPeers.add(status);
            }
        }
        return new ClusterStatusDto(
                properties.isEnabled(),
                properties.getNodeId(),
                properties.getTotalNodes(),
                properties.isEnabled() ? eventRepository.getCurrentCursors() : Map.of(),
                properties.isEnabled() ? eventRepository.countConflicts() : 0L,
                orderedPeers
        );
    }

    static String serializeCursors(Map<Integer, Long> cursors) {
        if (cursors == null || cursors.isEmpty()) {
            return "";
        }
        return cursors.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + ":" + entry.getValue())
                .collect(Collectors.joining(","));
    }

    static Map<Integer, Long> parseCursors(String rawCursors) {
        Map<Integer, Long> parsed = new java.util.LinkedHashMap<>();
        if (rawCursors == null || rawCursors.isBlank()) {
            return parsed;
        }
        String[] pairs = rawCursors.split(",");
        for (String pair : pairs) {
            String trimmed = pair.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] parts = trimmed.split(":");
            if (parts.length != 2) {
                throw new IllegalArgumentException("Formato de cursor inválido. Esperado: 'nodeId:seq'.");
            }
            int nodeId = Integer.parseInt(parts[0].trim());
            long seq = Long.parseLong(parts[1].trim());
            if (nodeId < 1 || seq < 0) {
                throw new IllegalArgumentException("Valores de cursor inválidos.");
            }
            parsed.put(nodeId, seq);
        }
        return parsed;
    }

    private String sanitizeErrorMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return message.length() > 180 ? message.substring(0, 180) : message;
    }
}
