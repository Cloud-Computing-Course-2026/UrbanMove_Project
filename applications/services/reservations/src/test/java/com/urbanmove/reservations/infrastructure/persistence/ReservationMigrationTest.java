package com.urbanmove.reservations.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Migración desde la V1. Cada prueba usa un esquema propio y lo borra al terminar. */
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class ReservationMigrationTest {
    private final String schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
    private final JdbcTemplate jdbc = new JdbcTemplate(dataSource());

    @AfterEach
    void dropSchema() {
        jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }

    @Test
    void upgradesAnEmptyV1AndKeepsTheOldVehiclesTable() {
        flyway("1").migrate();

        flyway("latest").migrate();

        assertThat(appliedVersions()).containsExactly("1", "2", "3");
        assertThat(count("vehicles")).isEqualTo(6);
        assertThat(count("reservations")).isZero();
        assertThat(count("fleet_assignments")).isZero();
        assertThat(count("reservations_outbox")).isZero();
    }

    @Test
    void upgradesAnOldVolumeWithTheV1TablesButWithoutFlywayHistory() throws Exception {
        String v1 = new ClassPathResource("db/migration/V1__reservations.sql").getContentAsString(StandardCharsets.UTF_8);
        jdbc.execute("CREATE SCHEMA " + schema);
        jdbc.execute("SET search_path TO " + schema + "; " + v1);

        flyway("latest").migrate();

        assertThat(appliedVersions()).containsExactly("0", "1", "2", "3");
        assertThat(count("vehicles")).isEqualTo(6);
    }

    @Test
    void stopsWithAClearMessageAndWithoutTouchingTheRowsIfThereAreReservations() {
        flyway("1").migrate();
        jdbc.update("INSERT INTO " + schema + ".reservations (user_id, resource_id, status, created_at, expires_at) "
                + "VALUES ('manual', 'BIKE-001', 'PENDING', now(), now() + interval '15 minutes')");

        assertThatThrownBy(() -> flyway("latest").migrate()).isInstanceOf(FlywayException.class)
                .hasMessageContaining("V2 detenida: la tabla reservations tiene filas")
                .hasMessageContaining("Haz una copia");

        assertThat(appliedVersions()).containsExactly("1");
        assertThat(jdbc.queryForObject("SELECT resource_id FROM " + schema + ".reservations", String.class))
                .isEqualTo("BIKE-001");
    }

    /** Misma configuración que application.yml. */
    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(TestDatabase.url(), TestDatabase.user(), TestDatabase.password())
                .schemas(schema).baselineOnMigrate(true).baselineVersion("0").target(target).load();
    }

    private List<String> appliedVersions() {
        return jdbc.queryForList("SELECT version FROM " + schema + ".flyway_schema_history "
                + "WHERE success AND version IS NOT NULL ORDER BY installed_rank", String.class);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + schema + "." + table, Integer.class);
    }

    private static DriverManagerDataSource dataSource() {
        return new DriverManagerDataSource(TestDatabase.url(), TestDatabase.user(), TestDatabase.password());
    }
}
