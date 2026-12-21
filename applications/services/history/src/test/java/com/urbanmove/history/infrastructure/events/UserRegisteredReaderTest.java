package com.urbanmove.history.infrastructure.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.history.domain.ActivityType;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserRegisteredReaderTest {
    private final UserRegisteredReader reader = new UserRegisteredReader(new ObjectMapper());

    @Test
    void translatesTheIdentityEnvelopeIntoAnAccountCreatedEntry() {
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        var event = reader.read(TestEvents.userRegistered(eventId, userId, "flujo-1"));

        assertThat(event.entry().eventId()).isEqualTo(eventId);
        assertThat(event.entry().userId()).isEqualTo(userId);
        assertThat(event.entry().activityType()).isEqualTo(ActivityType.ACCOUNT_CREATED);
        // El instante del hecho es registeredAt, no el timestamp del sobre ni la hora de llegada.
        assertThat(event.entry().occurredAt()).isEqualTo(Instant.parse(TestEvents.REGISTERED_AT));
        assertThat(event.correlationId()).isEqualTo("flujo-1");
    }

    @Test
    void ignoresFieldsItDoesNotUse() {
        String body = valid().replace("\"role\":\"USER\"", "\"role\":\"NEW_ROLE\",\"extra\":true");

        var event = reader.read(body.getBytes(StandardCharsets.UTF_8));

        assertThat(event.entry().activityType()).isEqualTo(ActivityType.ACCOUNT_CREATED);
    }

    @Test
    void poisonMessagesAreRejectedAsInvalid() {
        String valid = valid();
        for (String body : new String[] {
                "{esto no es json",
                valid.replace("\"UserRegistered\"", "\"RideStarted\""),
                valid.replace("\"schemaVersion\":1", "\"schemaVersion\":2"),
                valid.replaceFirst("\"userId\":\"[^\"]+\"", "\"userId\":\"no-es-uuid\""),
                valid.replace("\"registeredAt\"", "\"createdAt\""),
                valid.replace("\"eventId\"", "\"id\"")}) {
            assertThatThrownBy(() -> reader.read(body.getBytes(StandardCharsets.UTF_8)))
                    .as(body).isInstanceOf(InvalidEventException.class);
        }
    }

    private static String valid() {
        return new String(TestEvents.userRegistered(UUID.randomUUID(), UUID.randomUUID(), "c"), StandardCharsets.UTF_8);
    }
}
