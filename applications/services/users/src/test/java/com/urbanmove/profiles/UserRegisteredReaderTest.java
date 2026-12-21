package com.urbanmove.profiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.profiles.io.events.UserRegisteredReader;
import com.urbanmove.profiles.model.InvalidEventException;
import com.urbanmove.profiles.model.Role;
import com.urbanmove.profiles.model.UserRegisteredEvent;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Paso 4: lectura del sobre común y rechazo definitivo de mensajes envenenados. */
class UserRegisteredReaderTest {

    private final UserRegisteredReader reader = new UserRegisteredReader(new ObjectMapper());

    @Test
    void readsTheCommonEnvelopeFromIdentity() {
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        UserRegisteredEvent event = reader.read(TestEvents.userRegistered(eventId, userId, "flujo-1"));

        assertThat(event.eventId()).isEqualTo(eventId);
        assertThat(event.userId()).isEqualTo(userId);
        assertThat(event.role()).isEqualTo(Role.USER);
        assertThat(event.correlationId()).isEqualTo("flujo-1");
    }

    @Test
    void poisonMessagesAreRejectedAsInvalid() {
        String valid = new String(TestEvents.userRegistered(UUID.randomUUID(), UUID.randomUUID(), "c"),
                StandardCharsets.UTF_8);
        for (String body : new String[] {
                "{esto no es json",
                valid.replace("\"UserRegistered\"", "\"RideStarted\""),
                valid.replace("\"schemaVersion\":1", "\"schemaVersion\":2"),
                valid.replaceFirst("\"userId\":\"[^\"]+\"", "\"userId\":\"no-es-uuid\""),
                valid.replace("\"role\":\"USER\"", "\"role\":\"SUPERUSER\""),
                valid.replace("\"eventId\"", "\"id\"")}) {
            assertThatThrownBy(() -> reader.read(body.getBytes(StandardCharsets.UTF_8)))
                    .isInstanceOf(InvalidEventException.class);
        }
    }
}
