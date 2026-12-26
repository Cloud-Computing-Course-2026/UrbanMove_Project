package com.urbanmove.identity.observability;

import com.urbanmove.identity.tasks.ports.AuthenticationMetrics;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Métricas de negocio del servicio, expuestas en /actuator/prometheus:
 * - identity_registrations_total{result=created|duplicate}
 * - identity_logins_total{result=success|failure}   (un pico de failure puede indicar un ataque de fuerza bruta)
 * - identity_token_refreshes_total{result=success|failure|reuse}  (reuse = posible robo de token)
 * - identity_service_tokens_total{result=success|failure}  (tokens pedidos por otros servicios)
 * - identity_outbox_pending                          (eventos aún no enviados: si crece, el broker no responde)
 */
@Component
public class IdentityMetrics implements AuthenticationMetrics {
    private final MeterRegistry registry;

    public IdentityMetrics(MeterRegistry registry, JdbcTemplate jdbc) {
        this.registry = registry;
        Gauge.builder("identity.outbox.pending", jdbc,
                db -> db.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL", Long.class))
                .description("Eventos pendientes de enviar al broker")
                .register(registry);
    }

    @Override
    public void registration(String result) {
        registry.counter("identity.registrations", "result", result).increment();
    }

    @Override
    public void login(String result) {
        registry.counter("identity.logins", "result", result).increment();
    }

    @Override
    public void tokenRefresh(String result) {
        registry.counter("identity.token.refreshes", "result", result).increment();
    }

    @Override
    public void serviceToken(String result) {
        registry.counter("identity.service.tokens", "result", result).increment();
    }

    public void eventPublication(String result) {
        registry.counter("identity.events", "result", result).increment();
    }
}
