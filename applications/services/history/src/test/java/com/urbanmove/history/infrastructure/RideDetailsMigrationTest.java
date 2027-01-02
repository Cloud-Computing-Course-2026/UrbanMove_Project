package com.urbanmove.history.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.RideDetails;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ActiveProfiles;

/** La V2 sobre una base que ya tenía historial: H2 en local, PostgreSQL en el CI. Usa un esquema propio. */
@SpringBootTest
@ActiveProfiles("test")
class RideDetailsMigrationTest {
    private static final String SCHEMA = "ride_details_migration";
    private static final Instant OCCURRED_AT = Instant.parse("2026-12-20T10:00:00Z");

    @Autowired
    DataSource dataSource;

    @Test
    void theEntriesFromBeforeTheMigrationAreStillRead() throws SQLException {
        UUID userId = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID reserved = UUID.randomUUID();
        String reservation = UUID.randomUUID().toString();
        migrateTo("1");
        try (Connection connection = dataSource.getConnection()) {
            String previousSchema = connection.getSchema();
            connection.setSchema(SCHEMA);
            try {
                JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                insertWithV1(jdbc, account, userId, "ACCOUNT_CREATED", null, OCCURRED_AT);
                insertWithV1(jdbc, reserved, userId, "VEHICLE_RESERVED", reservation, OCCURRED_AT.plusSeconds(60));

                migrateTo("2");

                var repository = new JdbcUserHistoryRepository(jdbc);
                var oldEntries = new UserHistoryEntry[] {
                    new UserHistoryEntry(reserved, userId, ActivityType.VEHICLE_RESERVED, reservation,
                            OCCURRED_AT.plusSeconds(60)),
                    new UserHistoryEntry(account, userId, ActivityType.ACCOUNT_CREATED, null, OCCURRED_AT)};
                assertThat(repository.findByUser(userId, 0, 10)).containsExactly(oldEntries);

                // Y conviven con un viaje nuevo.
                var ride = new UserHistoryEntry(UUID.randomUUID(), userId, ActivityType.RIDE_STARTED, "ride",
                        OCCURRED_AT.plusSeconds(120),
                        RideDetails.started(UUID.randomUUID(), "SCOOTER", UUID.fromString(reservation), UUID.randomUUID()));
                repository.save(ride, OCCURRED_AT);
                assertThat(repository.findByUser(userId, 0, 10)).containsExactly(ride, oldEntries[0], oldEntries[1]);
            } finally {
                connection.setSchema(previousSchema);
            }
        } finally {
            new JdbcTemplate(dataSource).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
        }
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").schemas(SCHEMA).target(version)
                .load().migrate();
    }

    private static void insertWithV1(JdbcTemplate jdbc, UUID eventId, UUID userId, String type, String reference,
                                     Instant occurredAt) {
        jdbc.update("""
                INSERT INTO user_history_entries
                    (event_id, user_id, activity_type, reference_id, occurred_at, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?)""", eventId, userId, type, reference, occurredAt.atOffset(ZoneOffset.UTC),
                occurredAt.atOffset(ZoneOffset.UTC));
    }
}
