package com.urbanmove.history.infrastructure.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.yaml.snakeyaml.Yaml;

/** Lee el contrato del módulo de Reservas, no una copia: si cambia de forma incompatible, estas pruebas fallan. */
final class ReservationContract {
    static final String RESERVED = "urbanmove.reservations.VehicleReserved.v1";
    static final String CANCELLED = "urbanmove.reservations.ReservationCancelled.v1";
    static final String EXPIRED = "urbanmove.reservations.ReservationExpired.v1";
    static final ObjectMapper JSON = new ObjectMapper();
    private static final Path CONTRACTS = Path.of("../reservations/src/main/resources/static");

    private ReservationContract() {
    }

    static JsonNode asyncApi() {
        return JSON.valueToTree(new Yaml().<Object>load(read("asyncapi.yaml")));
    }

    static JsonNode schema() {
        try {
            return JSON.readTree(read("reservation.v1.schema.json"));
        } catch (IOException malformed) {
            throw new UncheckedIOException(malformed);
        }
    }

    static JsonNode examples() {
        return asyncApi().path("channels").path("{eventType}").at("/subscribe/message/examples");
    }

    /** El ejemplo del contrato, tal cual. */
    static ObjectNode example(String type) {
        for (JsonNode example : examples()) {
            if (example.at("/payload/type").asText().equals(type)) {
                return example.path("payload").deepCopy();
            }
        }
        throw new AssertionError("El contrato de Reservas no tiene un ejemplo de " + type);
    }

    /** El ejemplo del contrato con otro identificador, usuario y fecha, para no mezclar unas pruebas con otras. */
    static ObjectNode event(String type, UUID userId, UUID reservationId, String time) {
        ObjectNode event = example(type).put("id", UUID.randomUUID().toString()).put("time", time)
                .put("subject", reservationId.toString());
        event.withObject("/data").put("userId", userId.toString()).put("reservationId", reservationId.toString());
        return event;
    }

    private static String read(String file) {
        try {
            return Files.readString(CONTRACTS.resolve(file));
        } catch (IOException missing) {
            throw new UncheckedIOException(missing);
        }
    }
}
