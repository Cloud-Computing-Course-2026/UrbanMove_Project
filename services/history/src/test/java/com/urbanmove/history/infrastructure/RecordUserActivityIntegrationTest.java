package com.urbanmove.history.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.history.application.ProcessedEventRepository;
import com.urbanmove.history.application.RecordUserActivity;
import com.urbanmove.history.application.RecordUserActivity.Outcome;
import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** El caso de uso con sus adaptadores reales: H2 en local, PostgreSQL en el CI (TEST_DB_URL). */
@SpringBootTest
@ActiveProfiles("test")
class RecordUserActivityIntegrationTest {
    private static final Instant OCCURRED_AT = Instant.parse("2026-12-20T10:00:00Z");

    @Autowired
    RecordUserActivity recordUserActivity;
    @Autowired
    ProcessedEventRepository processedEvents;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void cleanTables() {
        jdbc.update("DELETE FROM user_history_entries");
        jdbc.update("DELETE FROM processed_events");
    }

    @Test
    void storesTheEntryWithTheInstantOfTheFact() {
        UserHistoryEntry entry = accountCreated(UUID.randomUUID());

        recordUserActivity.record("UserRegistered", entry);

        var row = jdbc.queryForMap("SELECT * FROM user_history_entries WHERE event_id = ?", entry.eventId());
        assertThat(row.get("user_id")).isEqualTo(entry.userId());
        assertThat(row.get("activity_type")).isEqualTo("ACCOUNT_CREATED");
        assertThat(jdbc.queryForObject("SELECT occurred_at FROM user_history_entries", OffsetDateTime.class)
                .toInstant()).isEqualTo(OCCURRED_AT);
    }

    @Test
    void aRedeliveryLeavesASingleEntry() {
        UserHistoryEntry entry = accountCreated(UUID.randomUUID());

        assertThat(recordUserActivity.record("UserRegistered", entry)).isEqualTo(Outcome.RECORDED);
        assertThat(recordUserActivity.record("UserRegistered", entry)).isEqualTo(Outcome.DUPLICATE);

        assertThat(count("user_history_entries")).isEqualTo(1);
        assertThat(count("processed_events")).isEqualTo(1);
    }

    @Test
    void ifTheEntryCannotBeSavedTheEventIsNotMarkedAsProcessed() {
        UserHistoryEntry entry = accountCreated(UUID.randomUUID());
        // Fila previa con el mismo event_id: el INSERT de la entrada fallará dentro de la unidad de trabajo.
        jdbc.update("""
                INSERT INTO user_history_entries (event_id, user_id, activity_type, occurred_at, recorded_at)
                VALUES (?, ?, 'ACCOUNT_CREATED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)""",
                entry.eventId(), entry.userId());

        assertThatThrownBy(() -> recordUserActivity.record("UserRegistered", entry))
                .isInstanceOf(DuplicateKeyException.class);

        // Se deshizo todo: el evento podrá reintentarse.
        assertThat(count("processed_events")).isZero();
    }

    @Test
    void theDatabaseRejectsMarkingTheSameEventTwiceForAProjection() {
        UUID eventId = UUID.randomUUID();
        processedEvents.record(eventId, RecordUserActivity.PROJECTION, "UserRegistered", OCCURRED_AT);

        assertThatThrownBy(() -> processedEvents.record(eventId, RecordUserActivity.PROJECTION, "UserRegistered",
                OCCURRED_AT)).isInstanceOf(DuplicateKeyException.class);
    }

    private static UserHistoryEntry accountCreated(UUID eventId) {
        return new UserHistoryEntry(eventId, UUID.randomUUID(), ActivityType.ACCOUNT_CREATED, null, OCCURRED_AT);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
