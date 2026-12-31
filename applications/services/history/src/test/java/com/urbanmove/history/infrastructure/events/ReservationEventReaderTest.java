package com.urbanmove.history.infrastructure.events;

import static com.urbanmove.history.infrastructure.events.ReservationContract.CANCELLED;
import static com.urbanmove.history.infrastructure.events.ReservationContract.EXPIRED;
import static com.urbanmove.history.infrastructure.events.ReservationContract.RESERVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanmove.history.domain.ActivityType;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ReservationEventReaderTest {
    private final ReservationEventReader reader = new ReservationEventReader(new ObjectMapper());

    // --- El contrato de Reservas ---

    @ParameterizedTest
    @CsvSource({RESERVED + ",VEHICLE_RESERVED", CANCELLED + ",RESERVATION_CANCELLED", EXPIRED + ",RESERVATION_EXPIRED"})
    void translatesTheExamplesOfTheContract(String type, ActivityType activity) {
        ObjectNode example = ReservationContract.example(type);

        ReadEvent event = read(example);

        assertThat(event.type()).isEqualTo(type);
        assertThat(event.entry().eventId()).hasToString(example.path("id").asText());
        assertThat(event.entry().userId()).hasToString(example.at("/data/userId").asText());
        assertThat(event.entry().activityType()).isEqualTo(activity);
        assertThat(event.entry().referenceId()).isEqualTo(example.at("/data/reservationId").asText());
        // La fecha es la del hecho, no el vencimiento ni la hora de llegada.
        assertThat(event.entry().occurredAt()).isEqualTo(Instant.parse(example.path("time").asText()));
        assertThat(event.correlationId()).isEqualTo(example.path("correlationid").asText());
    }

    @Test
    void consumesExactlyTheEventsThatReservationsPublishes() {
        JsonNode published = ReservationContract.asyncApi().at("/channels/{eventType}/parameters/eventType/schema/enum");

        assertThat(texts(published)).containsExactlyInAnyOrderElementsOf(ReservationEventReader.ACTIVITIES.keySet());
        assertThat(texts(ReservationContract.schema().at("/properties/type/enum")))
                .containsExactlyInAnyOrderElementsOf(ReservationEventReader.ACTIVITIES.keySet());
    }

    /** Si uno de estos campos dejara de ser obligatorio, los ejemplos podrían seguir teniéndolo y ocultar el problema. */
    @Test
    void theContractGuaranteesTheFieldsThatHistoryReads() {
        JsonNode schema = ReservationContract.schema();

        assertThat(texts(schema.path("required"))).contains("specversion", "source", "id", "type", "time", "dataschema",
                "data");
        assertThat(texts(schema.at("/properties/data/required"))).contains("userId", "reservationId");
    }

    // --- Lector tolerante ---

    @Test
    void ignoresNewFieldsAndTheOnesItDoesNotUse() {
        ObjectNode event = ReservationContract.example(RESERVED).put("newattribute", 1)
                .put("dataschema", "urn:urbanmove:reservations:reservation:1.7.0");
        event.remove(List.of("correlationid", "subject", "datacontenttype"));
        event.withObject("/data").put("newField", true).put("status", "OTHER").remove(List.of("vehicleId", "expiresAt", "version"));

        ReadEvent read = read(event);

        assertThat(read.entry().activityType()).isEqualTo(ActivityType.VEHICLE_RESERVED);
        assertThat(read.correlationId()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"urbanmove.reservations.VehicleReserved.v2", "VehicleReserved", ""})
    void anUnsupportedTypeIsInvalid(String type) {
        assertInvalid(event -> event.put("type", type));
    }

    @Test
    void anUnsupportedVersionOrAnotherSourceIsInvalid() {
        assertInvalid(event -> event.put("dataschema", "urn:urbanmove:reservations:reservation:2.0.0"));
        assertInvalid(event -> event.remove("dataschema"));
        assertInvalid(event -> event.put("specversion", "2.0"));
        assertInvalid(event -> event.put("source", "/urbanmove/fleet"));
    }

    @Test
    void aMissingOrMalformedFieldIsInvalid() {
        for (String field : List.of("id", "time", "data")) {
            assertInvalid(event -> event.remove(field));
        }
        for (String field : List.of("userId", "reservationId")) {
            assertInvalid(event -> event.withObject("/data").remove(field));
            assertInvalid(event -> event.withObject("/data").put(field, 1));
        }
        assertInvalid(event -> event.put("time", "ayer"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{esto no es json", "null", "[]", "\"texto\""})
    void whatIsNotAnEventIsInvalid(String body) {
        assertThatThrownBy(() -> reader.read(body.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidEventException.class);
    }

    private void assertInvalid(Consumer<ObjectNode> change) {
        ObjectNode event = ReservationContract.example(RESERVED);
        change.accept(event);
        assertThatThrownBy(() -> read(event)).as(event.toString()).isInstanceOf(InvalidEventException.class);
    }

    private ReadEvent read(ObjectNode event) {
        return reader.read(event.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> texts(JsonNode array) {
        List<String> texts = new ArrayList<>();
        array.forEach(item -> texts.add(item.asText()));
        return texts;
    }
}
