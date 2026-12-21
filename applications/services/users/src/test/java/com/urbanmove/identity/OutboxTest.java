package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.identity.tasks.ports.EventPublisher;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.tasks.IdentityTask;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;

/** Pruebas de la mejora 5: UserRegistered se guarda en la outbox, con el sobre común y en la misma transacción. */
@SpringBootTest
@ActiveProfiles("test")
class OutboxTest {

    @Autowired
    private IdentityTask identityTask;
    @Autowired
    private EventPublisher eventPublisher;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    @Test
    void registrationWritesUserRegisteredWithCommonEnvelopeAndWithoutEmail() throws Exception {
        identityTask.register("evento@test.local", "password123");
        UUID userId = jdbc.queryForObject("SELECT id FROM users_auth WHERE email = ?", UUID.class, "evento@test.local");

        String payload = jdbc.queryForObject(
                "SELECT payload FROM outbox_events WHERE event_type = 'UserRegistered' AND payload LIKE ?",
                String.class, "%" + userId + "%");
        JsonNode event = json.readTree(payload);

        assertThat(fieldNames(event))
                .containsExactlyInAnyOrder("eventId", "timestamp", "source", "type", "schemaVersion", "correlationId", "data");
        assertThat(event.get("source").asText()).isEqualTo("identity");
        assertThat(event.get("type").asText()).isEqualTo("UserRegistered");
        assertThat(event.get("schemaVersion").asInt()).isEqualTo(1);
        assertThat(event.get("correlationId").asText()).isNotBlank();
        assertThat(UUID.fromString(event.get("eventId").asText())).isNotNull();
        assertThat(Instant.parse(event.get("timestamp").asText())).isNotNull();

        JsonNode data = event.get("data");
        assertThat(fieldNames(data)).containsExactlyInAnyOrder("userId", "role", "registeredAt");
        assertThat(data.get("userId").asText()).isEqualTo(userId.toString());
        assertThat(data.get("role").asText()).isEqualTo("USER");
        assertThat(payload).doesNotContain("evento@test.local"); // sin email: dato personal
    }

    @Test
    void failedRegistrationLeavesNoOrphanEvent() {
        identityTask.register("atomico@test.local", "password123");
        long eventsBefore = countEvents();

        assertThatThrownBy(() -> identityTask.register("atomico@test.local", "password123"))
                .isInstanceOf(UserAlreadyExistsException.class);

        assertThat(countEvents()).isEqualTo(eventsBefore);
    }

    @Test
    void eventCannotBeWrittenOutsideATransaction() {
        assertThatThrownBy(() -> eventPublisher.publishUserRegistered(UUID.randomUUID(), Role.USER, Instant.now()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private long countEvents() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Long.class);
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
