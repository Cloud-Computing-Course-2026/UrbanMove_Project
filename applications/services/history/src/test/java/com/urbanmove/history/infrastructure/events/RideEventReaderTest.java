package com.urbanmove.history.infrastructure.events;

import static com.urbanmove.history.infrastructure.events.RideContract.FINISHED;
import static com.urbanmove.history.infrastructure.events.RideContract.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.RideDetails;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RideEventReaderTest {
    private static final UUID USER = UUID.randomUUID();
    private static final UUID RIDE = UUID.randomUUID();
    private static final UUID VEHICLE = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID ORIGIN = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID DESTINATION = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private final RideEventReader reader = new RideEventReader(new ObjectMapper());

    // --- El contrato de Viajes ---

    @Test
    void theEventsOfTheseTestsFollowTheContractOfRides() {
        assertThat(RideContract.violations(RideContract.started(USER, RIDE))).isEmpty();
        assertThat(RideContract.violations(RideContract.finished(USER, RIDE))).isEmpty();
        // El validador detecta un evento incorrecto: un fin sin coste.
        ObjectNode withoutCost = RideContract.finished(USER, RIDE);
        withoutCost.withObject("/data").putNull("preliminaryCost");
        assertThat(RideContract.violations(withoutCost)).isNotEmpty();
    }

    @Test
    void consumesExactlyTheEventsThatRidesPublishes() {
        JsonNode properties = RideContract.schema().path("properties");

        assertThat(texts(properties.at("/type/enum")))
                .containsExactlyInAnyOrderElementsOf(RideEventReader.ACTIVITIES.keySet());
        assertThat(properties.at("/source/const").asText()).isEqualTo(RideEventReader.SOURCE);
        assertThat(properties.at("/schemaVersion/const").asInt()).isEqualTo(RideEventReader.SUPPORTED_SCHEMA_VERSION);
    }

    @Test
    void theContractGuaranteesTheFieldsThatHistoryReads() {
        JsonNode schema = RideContract.schema();

        assertThat(texts(schema.path("required"))).contains("eventId", "source", "type", "schemaVersion", "data");
        assertThat(texts(schema.at("/properties/data/required"))).contains("id", "userId", "vehicleId", "vehicleType",
                "reservationId", "originZoneId", "destinationZoneId", "startedAt", "finishedAt", "durationSeconds",
                "preliminaryCost", "currency");
    }

    // --- Traducción ---

    @Test
    void aStartedRideHasItsVehicleAndOrigin() {
        ObjectNode event = RideContract.started(USER, RIDE);

        ReadEvent read = read(event);

        assertThat(read.type()).isEqualTo(STARTED);
        assertThat(read.correlationId()).isEqualTo("ride-test");
        assertThat(read.entry().eventId()).hasToString(event.path("eventId").asText());
        assertThat(read.entry().userId()).isEqualTo(USER);
        assertThat(read.entry().activityType()).isEqualTo(ActivityType.RIDE_STARTED);
        assertThat(read.entry().referenceId()).isEqualTo(RIDE.toString());
        // La fecha es la del inicio, no la de creación del evento.
        assertThat(read.entry().occurredAt()).isEqualTo(Instant.parse("2026-12-30T10:00:00.123456Z"));
        assertThat(read.entry().ride()).isEqualTo(RideDetails.started(VEHICLE, "BICYCLE", null, ORIGIN));
    }

    @Test
    void aFinishedRideAddsDestinationDurationAndPreliminaryCost() {
        ReadEvent read = read(RideContract.finished(USER, RIDE));

        assertThat(read.type()).isEqualTo(FINISHED);
        assertThat(read.entry().activityType()).isEqualTo(ActivityType.RIDE_FINISHED);
        assertThat(read.entry().referenceId()).isEqualTo(RIDE.toString());
        assertThat(read.entry().occurredAt()).isEqualTo(Instant.parse("2026-12-30T10:01:01.123456Z"));
        assertThat(read.entry().ride()).isEqualTo(RideDetails.started(VEHICLE, "BICYCLE", null, ORIGIN)
                .finished(DESTINATION, 61, new BigDecimal("0.70"), "EUR"));
    }

    @Test
    void theReservationIsKeptWhenThereIsOne() {
        UUID reservation = UUID.randomUUID();
        for (ObjectNode event : List.of(RideContract.started(USER, RIDE), RideContract.finished(USER, RIDE))) {
            event.withObject("/data").put("reservationId", reservation.toString());

            assertThat(read(event).entry().ride().reservationId()).isEqualTo(reservation);
        }
    }

    // --- Lector tolerante ---

    @Test
    void ignoresNewFieldsAndTheOnesItDoesNotUse() {
        ObjectNode event = RideContract.started(USER, RIDE).put("newField", 1);
        event.remove(List.of("timestamp", "correlationId"));
        event.withObject("/data").put("distanceMeters", 900).put("vehicleType", "CARGO_BIKE")
                .remove(List.of("status", "unlockFee", "pricePerMinute"));

        ReadEvent read = read(event);

        assertThat(read.entry().ride().vehicleType()).isEqualTo("CARGO_BIKE");
        assertThat(read.correlationId()).isNull();
    }

    @Test
    void anotherTypeSourceOrVersionIsInvalid() {
        assertInvalid(STARTED, event -> event.put("type", "RidePaused"));
        assertInvalid(STARTED, event -> event.remove("type"));
        assertInvalid(STARTED, event -> event.put("source", "identity"));
        assertInvalid(STARTED, event -> event.put("schemaVersion", 2));
        assertInvalid(STARTED, event -> event.remove("schemaVersion"));
    }

    @Test
    void aMissingOrMalformedFieldIsInvalid() {
        for (String type : List.of(STARTED, FINISHED)) {
            assertInvalid(type, event -> event.remove("eventId"));
            assertInvalid(type, event -> event.remove("data"));
            for (String field : List.of("id", "userId", "vehicleId", "vehicleType", "originZoneId")) {
                assertInvalid(type, event -> event.withObject("/data").remove(field));
                assertInvalid(type, event -> event.withObject("/data").put(field, 1));
            }
            assertInvalid(type, event -> event.withObject("/data").put("reservationId", "no-es-un-uuid"));
            assertInvalid(type, event -> event.withObject("/data").put("vehicleType", " "));
        }
        assertInvalid(STARTED, event -> event.withObject("/data").put("startedAt", "ayer"));
    }

    @Test
    void aFinishedRideWithoutItsResultIsInvalid() {
        for (String field : List.of("finishedAt", "destinationZoneId", "durationSeconds", "preliminaryCost", "currency")) {
            assertInvalid(FINISHED, event -> event.withObject("/data").putNull(field));
            assertInvalid(FINISHED, event -> event.withObject("/data").remove(field));
        }
        assertInvalid(FINISHED, event -> event.withObject("/data").put("durationSeconds", -1));
        assertInvalid(FINISHED, event -> event.withObject("/data").put("durationSeconds", 1.5));
        assertInvalid(FINISHED, event -> event.withObject("/data").put("preliminaryCost", -0.70));
        // No se redondea: un coste con más de dos decimales no es el que se enseñaría.
        assertInvalid(FINISHED, event -> event.withObject("/data").put("preliminaryCost", 0.705));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{esto no es json", "null", "[]", "\"texto\""})
    void whatIsNotAnEventIsInvalid(String body) {
        assertThatThrownBy(() -> reader.read(body.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidEventException.class);
    }

    private void assertInvalid(String type, Consumer<ObjectNode> change) {
        ObjectNode event = type.equals(STARTED) ? RideContract.started(USER, RIDE) : RideContract.finished(USER, RIDE);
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
