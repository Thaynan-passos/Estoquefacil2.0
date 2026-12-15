package com.EstoqueFacil.EstoqueFacil.security;

import com.EstoqueFacil.EstoqueFacil.cluster.ClusterConstants;
import com.EstoqueFacil.EstoqueFacil.cluster.ClusterProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Optional;

/**
 * Filtro stateless para autenticar requisições da API REST via Bearer JWT
 * (e aceitar X-Cluster-Token exclusivamente no registro de backups por scripts).
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtTokenService jwtTokenService;
    private final ClusterProperties clusterProperties;

    public JwtAuthFilter(JwtTokenService jwtTokenService, ClusterProperties clusterProperties) {
        this.jwtTokenService = jwtTokenService;
        this.clusterProperties = clusterProperties;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7).trim();
            Optional<JwtClaims> claimsOpt = jwtTokenService.validateAndParse(token);
            if (claimsOpt.isPresent()) {
                JwtClaims claims = claimsOpt.get();
                UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                        claims.cpf(),
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + claims.cargo()))
                );
                auth.setDetails(claims);
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        } else if ("/api/cluster/backup/record".equals(request.getRequestURI())) {
            String clusterToken = request.getHeader(ClusterConstants.SYNC_HEADER_NAME);
            String configured = clusterProperties.getSyncSecret();
            if (clusterToken != null && !clusterToken.isBlank()
                    && configured != null && !configured.isBlank()
                    && MessageDigest.isEqual(
                    configured.getBytes(StandardCharsets.UTF_8),
                    clusterToken.getBytes(StandardCharsets.UTF_8))) {
                UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                        "cluster-backup-script",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_CLUSTER_PEER"))
                );
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        }

        filterChain.doFilter(request, response);
    }
}
