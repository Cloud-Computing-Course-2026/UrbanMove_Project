package com.urbanmove.history.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanmove.history.application.RecordUserActivity.Outcome;
import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** Prueba el caso de uso sin Spring ni base de datos, con dobles en memoria de sus puertos. */
class RecordUserActivityTest {
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private final InMemoryEntries entries = new InMemoryEntries();
    private final InMemoryProcessedEvents processedEvents = new InMemoryProcessedEvents();
    private final RecordUserActivity recordUserActivity = new RecordUserActivity(entries, processedEvents,
            new DirectUnitOfWork(), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void recordsTheEntryAndMarksTheEventAsProcessed() {
        UserHistoryEntry entry = accountCreated();

        Outcome outcome = recordUserActivity.record("UserRegistered", entry);

        assertThat(outcome).isEqualTo(Outcome.RECORDED);
        assertThat(entries.saved).containsExactly(entry);
        assertThat(processedEvents.exists(entry.eventId(), RecordUserActivity.PROJECTION)).isTrue();
    }

    @Test
    void aRedeliveredEventIsNotRecordedTwice() {
        UserHistoryEntry entry = accountCreated();
        recordUserActivity.record("UserRegistered", entry);

        Outcome outcome = recordUserActivity.record("UserRegistered", entry);

        assertThat(outcome).isEqualTo(Outcome.DUPLICATE);
        assertThat(entries.saved).hasSize(1);
    }

    @Test
    void anEventProcessedByAnotherProjectionIsStillRecorded() {
        UserHistoryEntry entry = accountCreated();
        processedEvents.record(entry.eventId(), "vehicle-history", "UserRegistered", NOW);

        assertThat(recordUserActivity.record("UserRegistered", entry)).isEqualTo(Outcome.RECORDED);
    }

    private static UserHistoryEntry accountCreated() {
        return new UserHistoryEntry(UUID.randomUUID(), UUID.randomUUID(), ActivityType.ACCOUNT_CREATED, null,
                Instant.parse("2026-12-20T10:00:00Z"));
    }

    private static final class InMemoryEntries implements UserHistoryRepository {
        final List<UserHistoryEntry> saved = new ArrayList<>();

        @Override
        public void save(UserHistoryEntry entry, Instant recordedAt) {
            saved.add(entry);
        }

        @Override
        public List<UserHistoryEntry> findByUser(UUID userId, int offset, int limit) {
            return List.of();
        }

        @Override
        public long countByUser(UUID userId) {
            return 0;
        }
    }

    private static final class InMemoryProcessedEvents implements ProcessedEventRepository {
        private final Set<String> keys = new HashSet<>();

        @Override
        public boolean exists(UUID eventId, String projection) {
            return keys.contains(eventId + "/" + projection);
        }

        @Override
        public void record(UUID eventId, String projection, String eventType, Instant processedAt) {
            if (!keys.add(eventId + "/" + projection)) {
                throw new IllegalStateException("Clave duplicada");
            }
        }
    }

    /** Sin transacción real: en estos tests basta con ejecutar el trabajo. */
    private static final class DirectUnitOfWork implements UnitOfWork {
        @Override
        public <T> T call(Supplier<T> work) {
            return work.get();
        }
    }
}
