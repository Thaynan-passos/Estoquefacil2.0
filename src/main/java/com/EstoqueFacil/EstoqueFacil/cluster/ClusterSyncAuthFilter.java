package com.EstoqueFacil.EstoqueFacil.cluster;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Filtro stateless para autenticar requisições internas de sincronização entre nós do cluster.
 */
public class ClusterSyncAuthFilter extends OncePerRequestFilter {

    private final ClusterProperties properties;

    public ClusterSyncAuthFilter(ClusterProperties properties) {
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        if (!properties.isEnabled()) {
            writeJsonError(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                    "{\"erro\":\"Sincronização de cluster desabilitada neste nó.\"}");
            return;
        }

        String configuredSecret = properties.getSyncSecret();
        String providedToken = request.getHeader(ClusterConstants.SYNC_HEADER_NAME);

        if (configuredSecret == null || configuredSecret.isBlank() || providedToken == null
                || !constantTimeEquals(configuredSecret, providedToken)) {
            writeJsonError(response, HttpServletResponse.SC_UNAUTHORIZED,
                    "{\"erro\":\"Token de sincronização do cluster inválido ou ausente.\"}");
            return;
        }

        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                "cluster-peer",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_CLUSTER_PEER"))
        );
        SecurityContextHolder.getContext().setAuthentication(authentication);

        try {
            filterChain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private boolean constantTimeEquals(String expected, String actual) {
        byte[] expectedBytes = expected.getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = actual.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, actualBytes);
    }

    private void writeJsonError(HttpServletResponse response, int status, String body) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(body);
    }
}
