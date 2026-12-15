package com.EstoqueFacil.EstoqueFacil.cluster;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Filtro de proteção de quórum e roteamento transparente de escritas para o líder Raft.
 * Bloqueia escritas quando há apenas 1 nó ativo (prevenção de split-brain), encaminha escritas
 * recebidas em seguidores ao líder e dispara replicação semi-síncrona após commits no líder.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ClusterWriteGuardFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ClusterWriteGuardFilter.class);
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final String FORWARDED_HEADER = "X-Cluster-Forwarded";

    private final ClusterProperties properties;
    private final RaftConsensusService raftConsensusService;
    private final QuorumReplicationService quorumReplicationService;
    private final ClusterEventRepository eventRepository;
    private final HttpClient httpClient;

    public ClusterWriteGuardFilter(
            ClusterProperties properties,
            RaftConsensusService raftConsensusService,
            QuorumReplicationService quorumReplicationService,
            ClusterEventRepository eventRepository
    ) {
        this.properties = properties;
        this.raftConsensusService = raftConsensusService;
        this.quorumReplicationService = quorumReplicationService;
        this.eventRepository = eventRepository;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1000, properties.getHttpTimeoutMs())))
                .build();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        if (!properties.isEnabled() || !properties.isQuorumEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        String method = request.getMethod();
        String path = request.getRequestURI();

        if (!MUTATING_METHODS.contains(method) || isExcludedPath(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!raftConsensusService.isQuorumActive()) {
            writeDegradedError(response);
            return;
        }

        if (!raftConsensusService.isLeader() && path.startsWith("/api/")) {
            forwardToLeader(request, response);
            return;
        }

        long seqBefore = eventRepository.getLocalOriginSeq();
        filterChain.doFilter(request, response);

        if (response.getStatus() < 500) {
            quorumReplicationService.replicateAfterWrite(seqBefore);
        }
    }

    private boolean isExcludedPath(String path) {
        return path.startsWith("/internal/")
                || path.startsWith("/actuator/")
                || path.equals("/login")
                || path.equals("/logout")
                || path.equals("/api/auth/login")
                || path.equals("/api/auth/logout")
                || path.equals("/api/cluster/backup/record");
    }

    private void forwardToLeader(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if ("true".equalsIgnoreCase(request.getHeader(FORWARDED_HEADER))) {
            writeUnavailable(response, "LEADER_CHANGED",
                    "O nó encaminhado não é mais o líder atual. Tente novamente.",
                    raftConsensusService.getLeaderUrl());
            return;
        }

        String leaderUrl = raftConsensusService.getLeaderUrl();
        if (leaderUrl == null || leaderUrl.isBlank()) {
            writeUnavailable(response, "LEADER_ELECTION_IN_PROGRESS",
                    "Eleição de líder em andamento no cluster. Tente novamente em instantes.",
                    null);
            return;
        }

        byte[] bodyBytes = request.getInputStream().readAllBytes();
        String query = request.getQueryString();
        String targetUri = leaderUrl + request.getRequestURI() + (query != null && !query.isBlank() ? "?" + query : "");

        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(targetUri))
                    .timeout(Duration.ofMillis(Math.max(4000, properties.getReplicationTimeoutMs() + 2000)))
                    .method(request.getMethod(),
                            bodyBytes.length == 0
                                    ? HttpRequest.BodyPublishers.noBody()
                                    : HttpRequest.BodyPublishers.ofByteArray(bodyBytes))
                    .header(FORWARDED_HEADER, "true");

            copyHeaderIfPresent(request, builder, "Authorization");
            copyHeaderIfPresent(request, builder, "Content-Type");
            copyHeaderIfPresent(request, builder, "Accept");
            copyHeaderIfPresent(request, builder, "Cookie");
            copyHeaderIfPresent(request, builder, "X-Tab-Id");
            copyHeaderIfPresent(request, builder, "X-CSRF-TOKEN");
            copyHeaderIfPresent(request, builder, "X-XSRF-TOKEN");

            HttpResponse<byte[]> leaderResp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            response.setStatus(leaderResp.statusCode());
            response.setHeader("X-Cluster-Handled-By-Leader", leaderUrl);

            leaderResp.headers().firstValue("Content-Type").ifPresent(response::setContentType);
            leaderResp.headers().firstValue("Location").ifPresent(loc -> response.setHeader("Location", loc));
            byte[] respBody = leaderResp.body();
            if (respBody != null && respBody.length > 0) {
                response.getOutputStream().write(respBody);
            }
        } catch (Exception ex) {
            log.warn("Falha ao encaminhar escrita {} {} para líder {}: {}",
                    request.getMethod(), request.getRequestURI(), leaderUrl, ex.getMessage());
            writeUnavailable(response, "LEADER_FORWARD_FAILED",
                    "Falha ao encaminhar escrita para o líder atual (" + leaderUrl + ").",
                    leaderUrl);
        }
    }

    private void copyHeaderIfPresent(HttpServletRequest request, HttpRequest.Builder builder, String name) {
        String value = request.getHeader(name);
        if (value != null && !value.isBlank()) {
            builder.header(name, value);
        }
    }

    private void writeDegradedError(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        String json = String.format(
                "{\"error\":\"CLUSTER_DEGRADED_READ_ONLY\",\"message\":\"Quórum indisponível (%d/%d nós ativos; mínimo exigido: %d). Operação de escrita bloqueada para prevenir split-brain.\",\"activeNodes\":%d,\"quorumRequired\":%d}",
                raftConsensusService.getActiveNodes(),
                properties.getTotalNodes(),
                properties.getQuorumRequired(),
                raftConsensusService.getActiveNodes(),
                properties.getQuorumRequired()
        );
        response.getWriter().write(json);
    }

    private void writeUnavailable(HttpServletResponse response, String code, String message, String leaderUrl) throws IOException {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        if (leaderUrl != null) {
            response.setHeader("X-Cluster-Leader", leaderUrl);
        }
        String safeLeader = leaderUrl == null ? "null" : "\"" + leaderUrl + "\"";
        String json = String.format(
                "{\"error\":\"%s\",\"message\":\"%s\",\"leaderUrl\":%s}",
                code, message.replace("\"", "'"), safeLeader
        );
        response.getWriter().write(json);
    }
}
