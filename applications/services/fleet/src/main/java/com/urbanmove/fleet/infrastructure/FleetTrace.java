package com.urbanmove.fleet.infrastructure;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class FleetTrace extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(FleetTrace.class);
    private static final String KEY = "fleetRequestId";

    static UUID currentOr(UUID fallback) {
        String id = MDC.get(KEY);
        return id == null ? fallback : UUID.fromString(id);
    }

    static void enqueued(UUID requestId, UUID eventId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                LOG.info("fleet.committed requestId={} eventId={}", requestId, eventId);
            }
        });
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String id = UUID.randomUUID().toString();
        response.setHeader("X-Correlation-Id", id);
        try (var ignored = MDC.putCloseable(KEY, id)) {
            chain.doFilter(request, response);
        }
    }
}
