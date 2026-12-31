package com.urbanmove.reservations.infrastructure.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanmove.reservations.application.ReservationEvents;
import com.urbanmove.reservations.domain.Reservation;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Guarda el evento ya en su formato final, un CloudEvent según reservation.v1.schema.json. */
@Repository
class JdbcReservationOutbox implements ReservationEvents {
    private static final String SCHEMA = "urn:urbanmove:reservations:reservation:1.0.0";
    private static final Map<Type, String> NAMES = Map.of(
            Type.VEHICLE_RESERVED, "urbanmove.reservations.VehicleReserved.v1",
            Type.RESERVATION_CANCELLED, "urbanmove.reservations.ReservationCancelled.v1",
            Type.RESERVATION_EXPIRED, "urbanmove.reservations.ReservationExpired.v1");

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JdbcReservationOutbox(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void append(Type type, Reservation reservation, Instant occurredAt) {
        UUID eventId = UUID.randomUUID();
        String name = NAMES.get(type);
        jdbc.sql("""
                INSERT INTO reservations_outbox (event_id, reservation_id, version, routing_key, payload)
                VALUES (:eventId, :reservationId, :version, :routingKey, CAST(:payload AS JSONB))""")
                .param("eventId", eventId)
                .param("reservationId", reservation.id())
                .param("version", reservation.version())
                .param("routingKey", name)
                .param("payload", cloudEvent(eventId, name, reservation, occurredAt))
                .update();
    }

    private String cloudEvent(UUID eventId, String name, Reservation reservation, Instant occurredAt) {
        ObjectNode event = json.createObjectNode()
                .put("specversion", "1.0")
                .put("source", "/urbanmove/reservations")
                .put("id", eventId.toString())
                .put("type", name)
                .put("time", occurredAt.toString())
                .put("subject", reservation.id().toString())
                .put("correlationid", reservation.correlationId().toString())
                .put("datacontenttype", "application/json")
                .put("dataschema", SCHEMA);
        event.putObject("data")
                .put("reservationId", reservation.id().toString())
                .put("userId", reservation.userId().toString())
                .put("vehicleId", reservation.vehicleId().toString())
                .put("status", reservation.status().name())
                .put("version", reservation.version())
                .put("expiresAt", reservation.expiresAt().toString());
        return event.toString();
    }
}
