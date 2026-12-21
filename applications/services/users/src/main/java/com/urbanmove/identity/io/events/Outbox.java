package com.urbanmove.identity.io.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.identity.tasks.ports.EventPublisher;
import com.urbanmove.identity.model.Role;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Guarda los eventos de dominio en la tabla outbox_events, en la transacción de quien llama.
 * OutboxPublisher los envía después a RabbitMQ (patrón outbox, igual que services/rides).
 */
@Component
public class Outbox implements EventPublisher {
    public static final String SOURCE = "identity";
    public static final int SCHEMA_VERSION = 1;
    public static final String USER_REGISTERED = "UserRegistered";

    /** Sobre común de eventos del equipo (camelCase, como rides). */
    public record DomainEvent(UUID eventId, Instant timestamp, String source, String type,
            int schemaVersion, String correlationId, Object data) { }

    /** data de UserRegistered v1. Sin email (dato personal; el userId basta para los consumidores). */
    public record UserRegisteredData(UUID userId, String role, Instant registeredAt) { }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public Outbox(JdbcTemplate jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** MANDATORY: si no hay transacción abierta, falla. Así es imposible guardar el evento sin el usuario. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publishUserRegistered(UUID userId, Role role, Instant registeredAt) {
        append(USER_REGISTERED, new UserRegisteredData(userId, role.name(), registeredAt));
    }

    private void append(String type, Object data) {
        var event = new DomainEvent(UUID.randomUUID(), clock.instant(), SOURCE, type, SCHEMA_VERSION,
                currentCorrelationId(), data);
        try {
            jdbc.update("""
                    INSERT INTO outbox_events (event_id, event_type, payload, created_at, next_attempt_at, attempts)
                    VALUES (?, ?, ?, ?, ?, 0)
                    """, event.eventId(), type, json.writeValueAsString(event),
                    Timestamp.from(event.timestamp()), Timestamp.from(event.timestamp()));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("No se pudo serializar el evento; se revierte el alta", ex);
        }
    }

    /**
     * Identificador de correlación de la petición en curso (lo pondrá en el MDC el filtro de la mejora 6).
     * Si no lo hay (p. ej. alta del admin al arrancar), se genera uno para poder seguir el flujo igualmente.
     */
    private static String currentCorrelationId() {
        String id = MDC.get("correlationId");
        return id != null ? id : UUID.randomUUID().toString();
    }
}
