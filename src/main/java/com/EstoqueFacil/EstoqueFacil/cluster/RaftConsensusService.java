package com.EstoqueFacil.EstoqueFacil.cluster;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordenador de consenso Raft embutido para eleição automática de líder,
 * detecção de falhas, manutenção de quórum (2/3) e prevenção de split-brain.
 */
@Service
public class RaftConsensusService {

    private static final Logger log = LoggerFactory.getLogger(RaftConsensusService.class);
    private static final int MAX_HISTORY_ENTRIES = 100;

    private final ClusterProperties properties;
    private final ClusterEventRepository eventRepository;
    private final JdbcTemplate jdbcTemplate;
    private final RestClient restClient;
    private final ExecutorService executor;
    private final AtomicBoolean tickRunning = new AtomicBoolean(false);
    private final Deque<ClusterEventLogEntry> failureHistory = new ArrayDeque<>();
    private final Map<String, Boolean> peerReachable = new ConcurrentHashMap<>();

    private int serverPort = 8080;

    private volatile RaftRole role = RaftRole.FOLLOWER;
    private volatile long currentTerm = 0L;
    private volatile Integer votedFor = null;
    private volatile Integer leaderId = null;
    private volatile String leaderUrl = null;
    private volatile Instant lastHeartbeatAt = null;
    private volatile Instant electionDeadlineAt = Instant.now().plusMillis(3000);
    private volatile int activeNodes = 1;
    private volatile boolean quorumActive = false;
    private volatile int consecutiveQuorumFailures = 0;
    private volatile long lastReplicationLagMs = 0L;

    @Autowired
    public RaftConsensusService(
            ClusterProperties properties,
            ClusterEventRepository eventRepository,
            JdbcTemplate jdbcTemplate,
            @Value("${server.port:8080}") int serverPort
    ) {
        this.properties = properties;
        this.eventRepository = eventRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.serverPort = serverPort;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.min(properties.getHttpTimeoutMs(), 1500));
        factory.setReadTimeout(Math.min(properties.getHttpTimeoutMs(), 1500));
        this.restClient = RestClient.builder().requestFactory(factory).build();
        int poolSize = Math.max(4, Math.min(32, properties.getPeers().size() + 2));
        this.executor = Executors.newFixedThreadPool(poolSize, r -> {
            Thread t = new Thread(r, "raft-rpc");
            t.setDaemon(true);
            return t;
        });

        for (String peer : properties.getPeers()) {
            peerReachable.put(peer, false);
        }
    }

    @PostConstruct
    public void init() {
        if (!properties.isEnabled()) {
            this.role = RaftRole.LEADER;
            this.leaderId = properties.getNodeId();
            this.leaderUrl = resolveSelfUrl();
            this.quorumActive = true;
            this.activeNodes = 1;
            return;
        }

        loadPersistedState();
        this.role = RaftRole.FOLLOWER;
        this.quorumActive = !properties.isQuorumEnabled() || properties.getTotalNodes() <= 1;
        this.activeNodes = 1;
        resetElectionDeadline();
        recordEvent("STARTUP", "INFO",
                String.format("%s iniciado em termo %d (quórum exigido: %d/%d).",
                        properties.getNodeName(), currentTerm, properties.getQuorumRequired(), properties.getTotalNodes()));
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    /**
     * Ciclo periódico do protocolo Raft (envio de heartbeats pelo líder ou eleição em seguidores).
     */
    public void tick() {
        if (!properties.isEnabled()) {
            return;
        }
        if (!tickRunning.compareAndSet(false, true)) {
            return;
        }
        try {
            if (eventRepository != null && !eventRepository.isDatabaseHealthy()) {
                if (role == RaftRole.LEADER) {
                    stepDown(currentTerm, null, null, "Líder abdicou devido à indisponibilidade do banco PostgreSQL local.");
                }
                return;
            }
            if (role == RaftRole.LEADER) {
                sendHeartbeats();
            } else {
                Instant now = Instant.now();
                if (now.isAfter(electionDeadlineAt)) {
                    startElection();
                } else if (lastHeartbeatAt != null &&
                        now.isAfter(lastHeartbeatAt.plusMillis(properties.getElectionTimeoutMaxMs()))) {
                    quorumActive = !properties.isQuorumEnabled();
                }
            }
        } finally {
            tickRunning.set(false);
        }
    }

    private void sendHeartbeats() {
        long termSnapshot;
        int selfId = properties.getNodeId();
        String selfUrl = resolveSelfUrl();
        synchronized (this) {
            if (role != RaftRole.LEADER) {
                return;
            }
            termSnapshot = currentTerm;
        }

        List<String> peers = properties.getPeers();
        if (peers.isEmpty()) {
            synchronized (this) {
                activeNodes = 1;
                quorumActive = properties.getQuorumRequired() <= 1;
            }
            return;
        }

        Map<Integer, Long> cursors = safeCursors();
        int currentActiveEstimate = Math.max(1, activeNodes);
        RaftHeartbeatRequest payload = new RaftHeartbeatRequest(
                termSnapshot, selfId, selfUrl, currentActiveEstimate, cursors
        );

        List<CompletableFuture<PeerRpcOutcome<RaftHeartbeatResponse>>> futures = new ArrayList<>();
        for (String peerUrl : peers) {
            futures.add(CompletableFuture.supplyAsync(() -> sendHeartbeatToPeer(peerUrl, payload), executor));
        }

        int acks = 0;
        for (CompletableFuture<PeerRpcOutcome<RaftHeartbeatResponse>> future : futures) {
            try {
                PeerRpcOutcome<RaftHeartbeatResponse> outcome = future.get(
                        Math.max(1000L, properties.getHttpTimeoutMs()), TimeUnit.MILLISECONDS
                );
                boolean wasUp = Boolean.TRUE.equals(peerReachable.get(outcome.peerUrl()));
                if (outcome.response() != null) {
                    RaftHeartbeatResponse resp = outcome.response();
                    if (resp.term() > currentTerm) {
                        stepDown(resp.term(), null, null, "Termo superior " + resp.term() + " detectado em par.");
                        return;
                    }
                    if (resp.success()) {
                        acks++;
                    }
                    peerReachable.put(outcome.peerUrl(), true);
                    if (!wasUp) {
                        recordEvent("RECOVERY", "INFO", "Nó par reconectado: " + outcome.peerUrl());
                    }
                } else {
                    peerReachable.put(outcome.peerUrl(), false);
                    if (wasUp) {
                        recordEvent("NODE_FAILURE", "WARN", "Perda de comunicação com nó par: " + outcome.peerUrl());
                    }
                }
            } catch (Exception ex) {
                // timeout já contabilizado como falha de resposta
            }
        }

        synchronized (this) {
            if (role != RaftRole.LEADER) {
                return;
            }
            this.activeNodes = 1 + acks;
            this.lastHeartbeatAt = Instant.now();

            if (this.activeNodes >= properties.getQuorumRequired()) {
                this.consecutiveQuorumFailures = 0;
                if (!this.quorumActive) {
                    recordEvent("QUORUM_RESTORED", "INFO",
                            "Quórum restabelecido (" + this.activeNodes + "/" + properties.getTotalNodes() + " nós ativos).");
                }
                this.quorumActive = true;
            } else {
                this.consecutiveQuorumFailures++;
                if (this.consecutiveQuorumFailures >= 2) {
                    this.quorumActive = false;
                    this.role = RaftRole.FOLLOWER;
                    this.leaderId = null;
                    this.leaderUrl = null;
                    resetElectionDeadline();
                    recordEvent("QUORUM_LOST", "ERROR",
                            "Líder abdicou por perda de quórum (" + this.activeNodes + "/" + properties.getTotalNodes() + " nós ativos). Modo somente leitura ativado.");
                    log.warn("Líder {} abdicou por perda de quórum ({}/{} nós ativos).",
                            properties.getNodeName(), this.activeNodes, properties.getTotalNodes());
                }
            }
        }
    }

    private void startElection() {
        long electionTerm;
        int selfId = properties.getNodeId();
        String selfUrl = resolveSelfUrl();
        synchronized (this) {
            this.currentTerm++;
            this.role = RaftRole.CANDIDATE;
            this.votedFor = selfId;
            this.leaderId = null;
            this.leaderUrl = null;
            electionTerm = this.currentTerm;
            persistState();
            resetElectionDeadline();
        }

        long localLogSeq = safeTotalLogSeq();
        RaftVoteRequest voteRequest = new RaftVoteRequest(electionTerm, selfId, selfUrl, localLogSeq);

        List<String> peers = properties.getPeers();
        List<CompletableFuture<PeerRpcOutcome<RaftVoteResponse>>> futures = new ArrayList<>();
        for (String peerUrl : peers) {
            futures.add(CompletableFuture.supplyAsync(() -> sendVoteRequestToPeer(peerUrl, voteRequest), executor));
        }

        int votes = 1; // voto próprio
        int reachable = 0;
        for (CompletableFuture<PeerRpcOutcome<RaftVoteResponse>> future : futures) {
            try {
                PeerRpcOutcome<RaftVoteResponse> outcome = future.get(
                        Math.max(1000L, properties.getHttpTimeoutMs()), TimeUnit.MILLISECONDS
                );
                if (outcome.response() != null) {
                    reachable++;
                    peerReachable.put(outcome.peerUrl(), true);
                    RaftVoteResponse resp = outcome.response();
                    if (resp.term() > currentTerm) {
                        stepDown(resp.term(), null, null, "Eleição encerrada por termo superior " + resp.term() + ".");
                        return;
                    }
                    if (resp.voteGranted()) {
                        votes++;
                    }
                } else {
                    peerReachable.put(outcome.peerUrl(), false);
                }
            } catch (Exception ex) {
                // ignorado, par indisponível
            }
        }

        boolean becameLeader = false;
        synchronized (this) {
            this.activeNodes = 1 + reachable;
            if (this.role == RaftRole.CANDIDATE && this.currentTerm == electionTerm) {
                if (votes >= properties.getQuorumRequired()) {
                    this.role = RaftRole.LEADER;
                    this.leaderId = selfId;
                    this.leaderUrl = selfUrl;
                    this.quorumActive = true;
                    this.consecutiveQuorumFailures = 0;
                    this.lastHeartbeatAt = Instant.now();
                    becameLeader = true;
                    recordEvent("LEADER_ELECTED", "INFO",
                            String.format("%s eleito LÍDER no termo %d com %d/%d votos.",
                                    properties.getNodeName(), electionTerm, votes, properties.getTotalNodes()));
                    log.info("{} eleito LÍDER no termo {} com {} votos.",
                            properties.getNodeName(), electionTerm, votes);
                } else {
                    this.role = RaftRole.FOLLOWER;
                    this.quorumActive = !properties.isQuorumEnabled();
                    recordEvent("ELECTION_NO_QUORUM", "WARN",
                            String.format("Eleição no termo %d sem quórum (%d/%d votos necessários: %d). Modo seguro somente leitura.",
                                    electionTerm, votes, properties.getTotalNodes(), properties.getQuorumRequired()));
                }
            }
        }

        if (becameLeader) {
            sendHeartbeats();
        }
    }

    /**
     * Processa solicitação de voto recebida de outro nó candidato.
     */
    public synchronized RaftVoteResponse handleVoteRequest(RaftVoteRequest req) {
        if (req.term() < this.currentTerm) {
            return new RaftVoteResponse(this.currentTerm, false, properties.getNodeId());
        }
        if (req.term() > this.currentTerm) {
            this.currentTerm = req.term();
            this.role = RaftRole.FOLLOWER;
            this.votedFor = null;
            this.leaderId = null;
            this.leaderUrl = null;
            persistState();
        }

        long localLogSeq = safeTotalLogSeq();
        boolean canVote = (this.votedFor == null || this.votedFor == req.candidateId())
                && req.lastLogSeq() >= localLogSeq;

        if (canVote) {
            this.votedFor = req.candidateId();
            persistState();
            resetElectionDeadline();
            return new RaftVoteResponse(this.currentTerm, true, properties.getNodeId());
        }

        return new RaftVoteResponse(this.currentTerm, false, properties.getNodeId());
    }

    /**
     * Processa heartbeat recebido do líder atual.
     */
    public synchronized RaftHeartbeatResponse handleHeartbeat(RaftHeartbeatRequest req) {
        if (req.term() < this.currentTerm) {
            return new RaftHeartbeatResponse(this.currentTerm, false, properties.getNodeId(), resolveSelfUrl(), safeCursors());
        }

        boolean leaderChanged = this.leaderId == null || this.leaderId != req.leaderId() || req.term() > this.currentTerm;
        if (req.term() > this.currentTerm || this.role != RaftRole.FOLLOWER) {
            this.currentTerm = req.term();
            this.role = RaftRole.FOLLOWER;
            this.votedFor = null;
            persistState();
        }

        this.leaderId = req.leaderId();
        this.leaderUrl = req.leaderUrl();
        this.lastHeartbeatAt = Instant.now();
        this.activeNodes = Math.max(2, req.leaderActiveNodes());
        this.quorumActive = !properties.isQuorumEnabled() || this.activeNodes >= properties.getQuorumRequired();
        this.consecutiveQuorumFailures = 0;
        if (req.leaderUrl() != null && !req.leaderUrl().isBlank()) {
            peerReachable.put(req.leaderUrl(), true);
        }
        resetElectionDeadline();

        if (leaderChanged) {
            recordEvent("LEADER_CHANGE", "INFO",
                    String.format("Nó %d reconheceu NODE-%02d como LÍDER no termo %d.",
                            properties.getNodeId(), req.leaderId(), req.term()));
        }

        return new RaftHeartbeatResponse(this.currentTerm, true, properties.getNodeId(), resolveSelfUrl(), safeCursors());
    }

    public synchronized void stepDownIfHigherTerm(long remoteTerm, String reason) {
        if (remoteTerm > this.currentTerm) {
            stepDown(remoteTerm, null, null, reason);
        }
    }

    private synchronized void stepDown(long newTerm, Integer newLeaderId, String newLeaderUrl, String reason) {
        this.currentTerm = newTerm;
        this.role = RaftRole.FOLLOWER;
        this.votedFor = null;
        this.leaderId = newLeaderId;
        this.leaderUrl = newLeaderUrl;
        persistState();
        resetElectionDeadline();
        if (reason != null) {
            recordEvent("STEP_DOWN", "WARN", reason);
        }
    }

    public boolean isLeader() {
        return !properties.isEnabled() || role == RaftRole.LEADER;
    }

    public boolean isQuorumActive() {
        return !properties.isEnabled() || !properties.isQuorumEnabled() || quorumActive;
    }

    public boolean isDegradedReadOnly() {
        return properties.isEnabled() && properties.isQuorumEnabled() && !quorumActive;
    }

    public RaftRole getRole() {
        return role;
    }

    public long getCurrentTerm() {
        return currentTerm;
    }

    public Integer getLeaderId() {
        return leaderId;
    }

    public String getLeaderUrl() {
        return leaderUrl;
    }

    public int getActiveNodes() {
        return activeNodes;
    }

    public long getLastReplicationLagMs() {
        return lastReplicationLagMs;
    }

    public void setLastReplicationLagMs(long lastReplicationLagMs) {
        this.lastReplicationLagMs = Math.max(0L, lastReplicationLagMs);
    }

    public void recordEvent(String category, String severity, String message) {
        synchronized (failureHistory) {
            failureHistory.addFirst(new ClusterEventLogEntry(Instant.now(), category, severity, message));
            while (failureHistory.size() > MAX_HISTORY_ENTRIES) {
                failureHistory.removeLast();
            }
        }
    }

    public RaftStateDto getState() {
        List<ClusterEventLogEntry> historySnapshot;
        synchronized (failureHistory) {
            historySnapshot = new ArrayList<>(failureHistory);
        }
        return new RaftStateDto(
                properties.getNodeId(),
                properties.getNodeName(),
                resolveSelfUrl(),
                role,
                currentTerm,
                leaderId,
                leaderUrl,
                isQuorumActive(),
                isDegradedReadOnly(),
                activeNodes,
                properties.getTotalNodes(),
                properties.getQuorumRequired(),
                lastReplicationLagMs,
                lastHeartbeatAt,
                historySnapshot
        );
    }

    public String resolveSelfUrl() {
        if (properties.getSelfUrl() != null && !properties.getSelfUrl().isBlank()) {
            return properties.getSelfUrl();
        }
        return "http://127.0.0.1:" + serverPort;
    }

    private void resetElectionDeadline() {
        long min = properties.getElectionTimeoutMinMs();
        long max = Math.max(min + 1, properties.getElectionTimeoutMaxMs());
        long timeout = ThreadLocalRandom.current().nextLong(min, max + 1);
        this.electionDeadlineAt = Instant.now().plusMillis(timeout);
    }

    private void loadPersistedState() {
        if (jdbcTemplate == null) {
            return;
        }
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT current_term, voted_for FROM public.cluster_raft_state WHERE node_id = ?",
                    properties.getNodeId()
            );
            if (!rows.isEmpty()) {
                Map<String, Object> row = rows.getFirst();
                Number termNum = (Number) row.get("current_term");
                Number votedNum = (Number) row.get("voted_for");
                this.currentTerm = termNum == null ? 0L : termNum.longValue();
                this.votedFor = votedNum == null ? null : votedNum.intValue();
            } else {
                persistState();
            }
        } catch (Exception ex) {
            log.warn("Não foi possível carregar cluster_raft_state na inicialização: {}", ex.getMessage());
        }
    }

    private void persistState() {
        if (jdbcTemplate == null) {
            return;
        }
        try {
            jdbcTemplate.update(
                    """
                    INSERT INTO public.cluster_raft_state (node_id, current_term, voted_for, updated_at)
                    VALUES (?, ?, ?, clock_timestamp())
                    ON CONFLICT (node_id) DO UPDATE SET
                        current_term = EXCLUDED.current_term,
                        voted_for = EXCLUDED.voted_for,
                        updated_at = EXCLUDED.updated_at
                    """,
                    properties.getNodeId(), currentTerm, votedFor
            );
        } catch (Exception ex) {
            log.debug("Falha ao persistir cluster_raft_state: {}", ex.getMessage());
        }
    }

    private Map<Integer, Long> safeCursors() {
        if (eventRepository == null) {
            return Map.of();
        }
        try {
            return eventRepository.getCurrentCursors();
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private long safeTotalLogSeq() {
        if (eventRepository == null) {
            return 0L;
        }
        try {
            return eventRepository.getTotalLogSeq();
        } catch (Exception ex) {
            return 0L;
        }
    }

    private PeerRpcOutcome<RaftHeartbeatResponse> sendHeartbeatToPeer(String peerUrl, RaftHeartbeatRequest payload) {
        try {
            RaftHeartbeatResponse response = restClient.post()
                    .uri(peerUrl + "/internal/raft/heartbeat")
                    .header(ClusterConstants.SYNC_HEADER_NAME, properties.getSyncSecret())
                    .body(payload)
                    .retrieve()
                    .body(RaftHeartbeatResponse.class);
            return new PeerRpcOutcome<>(peerUrl, response);
        } catch (Exception ex) {
            return new PeerRpcOutcome<>(peerUrl, null);
        }
    }

    private PeerRpcOutcome<RaftVoteResponse> sendVoteRequestToPeer(String peerUrl, RaftVoteRequest payload) {
        try {
            RaftVoteResponse response = restClient.post()
                    .uri(peerUrl + "/internal/raft/vote")
                    .header(ClusterConstants.SYNC_HEADER_NAME, properties.getSyncSecret())
                    .body(payload)
                    .retrieve()
                    .body(RaftVoteResponse.class);
            return new PeerRpcOutcome<>(peerUrl, response);
        } catch (Exception ex) {
            return new PeerRpcOutcome<>(peerUrl, null);
        }
    }

    private record PeerRpcOutcome<T>(String peerUrl, T response) {
    }
}
