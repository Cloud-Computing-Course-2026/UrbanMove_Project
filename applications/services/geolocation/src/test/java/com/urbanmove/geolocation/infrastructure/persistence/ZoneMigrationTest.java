package com.urbanmove.geolocation.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.geolocation.application.ZoneNameTakenException;
import com.urbanmove.geolocation.domain.Zone;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Migración desde la V2 y nombre único, con PostgreSQL real. Cada prueba usa un esquema propio y lo borra al terminar. */
@EnabledIfEnvironmentVariable(named = "GEOLOCATION_TEST_DB_URL", matches = ".+")
class ZoneMigrationTest {
    private static final String SQUARE = "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,0],[1,1],[0,0]]]}";

    private final String schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
    private final DriverManagerDataSource dataSource = dataSource();
    private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);

    @BeforeEach
    void startFromV2() {
        flyway("2").migrate();
    }

    @AfterEach
    void dropSchema() {
        jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }

    @Test
    void existingZonesKeepTheirDataAndDoNotAllowParking() {
        UUID id = insert("Triana", true);

        flyway("3").migrate();

        assertThat(new JdbcZoneRepository(jdbc).find(id)).hasValueSatisfying(zone -> {
            assertThat(zone.name()).isEqualTo("Triana");
            assertThat(zone.active()).isTrue();
            assertThat(zone.parkingAllowed()).isFalse();
        });
    }

    @Test
    void repeatedNamesStopTheMigrationWithoutChangingAnything() {
        UUID first = insert("Triana", true);
        UUID second = insert(" TRIANA ", false);
        insert("Vegueta", true);
        List<Map<String, Object>> before = contents();

        assertThatThrownBy(() -> flyway("3").migrate()).isInstanceOf(FlywayException.class)
                .hasMessageContaining("V3 detenida: hay zonas con el mismo nombre")
                .hasMessageContaining(first.toString()).hasMessageContaining(second.toString())
                .hasMessageNotContaining("Vegueta");
        assertThat(contents()).isEqualTo(before);

        // Una persona corrige el nombre y la migración continúa.
        jdbc.update("UPDATE zones SET name = 'Triana norte' WHERE id = ?", second);
        flyway("3").migrate();
        assertThat(contents()).hasSize(3);
    }

    @Test
    void theNameIsUniqueIgnoringCaseAndAlsoWhenEditing() {
        flyway("3").migrate();
        JdbcZoneRepository zones = new JdbcZoneRepository(jdbc);
        zones.insert(Zone.draft(UUID.randomUUID(), "Triana", true, SQUARE));
        Zone other = zones.insert(Zone.draft(UUID.randomUUID(), "Vegueta", true, SQUARE));

        assertThatThrownBy(() -> zones.insert(Zone.draft(UUID.randomUUID(), "TRIANA", true, SQUARE)))
                .isInstanceOf(ZoneNameTakenException.class);
        assertThatThrownBy(() -> zones.updateDetails(other.edited("triana", true, SQUARE)))
                .isInstanceOf(ZoneNameTakenException.class);
        assertThat(zones.updateDetails(other.edited("VEGUETA", true, SQUARE))).isPresent();
    }

    private UUID insert(String name, boolean active) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO zones (id, name, geofence, active) VALUES (?, ?, ?::jsonb, ?)", id, name, SQUARE, active);
        return id;
    }

    private List<Map<String, Object>> contents() {
        return jdbc.queryForList("SELECT * FROM zones ORDER BY id").stream()
                .map(row -> Map.<String, Object>of("columns", row.keySet().toString(), "row", row.toString())).toList();
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(dataSource).schemas(schema).target(target).load();
    }

    private DriverManagerDataSource dataSource() {
        String url = System.getenv().getOrDefault("GEOLOCATION_TEST_DB_URL", "");
        return new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema,
                System.getenv("DB_USER"), System.getenv("DB_PASSWORD"));
    }
}
