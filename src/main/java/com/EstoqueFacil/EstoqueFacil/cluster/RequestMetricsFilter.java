package com.EstoqueFacil.EstoqueFacil.cluster;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

/**
 * Coleta estatísticas leves de requisições HTTP para o painel de monitoramento.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class RequestMetricsFilter extends OncePerRequestFilter {

    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final LongAdder totalRequests = new LongAdder();
    private final LongAdder readRequests = new LongAdder();
    private final LongAdder writeRequests = new LongAdder();
    private final LongAdder errorResponses = new LongAdder();
    private final LongAdder totalLatencyMs = new LongAdder();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path.startsWith("/internal/") || path.startsWith("/css/") || path.startsWith("/js/")) {
            filterChain.doFilter(request, response);
            return;
        }

        long start = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long elapsed = Math.max(0L, System.currentTimeMillis() - start);
            totalRequests.increment();
            totalLatencyMs.add(elapsed);
            if (WRITE_METHODS.contains(request.getMethod())) {
                writeRequests.increment();
            } else {
                readRequests.increment();
            }
            if (response.getStatus() >= 500) {
                errorResponses.increment();
            }
        }
    }

    public Map<String, Object> snapshot() {
        long total = totalRequests.sum();
        double avgMs = total == 0 ? 0.0 : Math.round((totalLatencyMs.sum() * 100.0) / total) / 100.0;
        return Map.of(
                "totalRequests", total,
                "readRequests", readRequests.sum(),
                "writeRequests", writeRequests.sum(),
                "serverErrors", errorResponses.sum(),
                "avgResponseTimeMs", avgMs
        );
    }
}
