package com.urbanmove.geolocation.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanmove.geolocation.domain.VehiclePosition;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** «Solo si es más reciente», con PostgreSQL real. Cada prueba usa un vehículo nuevo y lo borra al terminar. */
@EnabledIfEnvironmentVariable(named = "GEOLOCATION_TEST_DB_URL", matches = ".+")
class JdbcPositionRepositoryTest {
    private static final Instant NOON = Instant.parse("2027-01-02T12:00:00Z");

    private final UUID vehicle = UUID.randomUUID();
    private final DriverManagerDataSource dataSource = new DriverManagerDataSource(
            System.getenv("GEOLOCATION_TEST_DB_URL"), System.getenv("DB_USER"), System.getenv("DB_PASSWORD"));
    private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    private final JdbcPositionRepository positions = new JdbcPositionRepository(jdbc);

    @BeforeEach
    void migrate() {
        Flyway.configure().dataSource(dataSource).load().migrate();
    }

    @AfterEach
    void deletePosition() {
        jdbc.update("DELETE FROM resource_positions WHERE vehicle_id = ?", vehicle);
    }

    @Test
    void onlyAMoreRecentPositionReplacesTheStoredOne() {
        assertThat(positions.saveIfNewer(at(1, NOON))).as("la primera").isTrue();
        assertThat(positions.saveIfNewer(at(1, NOON))).as("repetida").isFalse();
        assertThat(positions.saveIfNewer(at(2, NOON))).as("mismo instante, otro punto").isFalse();
        assertThat(positions.saveIfNewer(at(3, NOON.minusMillis(1)))).as("atrasada").isFalse();
        assertThat(storedLatitude()).isEqualTo(1);

        assertThat(positions.saveIfNewer(at(4, NOON.plusMillis(1)))).as("más reciente").isTrue();
        assertThat(storedLatitude()).isEqualTo(4);
    }

    @Test
    void theMostRecentWinsWhenSeveralArriveAtOnce() throws Exception {
        List<Callable<Boolean>> writes = new ArrayList<>();
        for (int second = 1; second <= 40; second++) {
            VehiclePosition position = at(second, NOON.plusSeconds(second));
            writes.add(() -> positions.saveIfNewer(position));
        }
        Collections.shuffle(writes);
        var pool = Executors.newFixedThreadPool(8);
        try {
            for (var write : pool.invokeAll(writes)) {
                write.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(storedLatitude()).isEqualTo(40);
    }

    private VehiclePosition at(double latitude, Instant observedAt) {
        return new VehiclePosition(vehicle, latitude, 0, observedAt);
    }

    private double storedLatitude() {
        return jdbc.queryForObject("SELECT latitude FROM resource_positions WHERE vehicle_id = ?", Double.class, vehicle);
    }
}
