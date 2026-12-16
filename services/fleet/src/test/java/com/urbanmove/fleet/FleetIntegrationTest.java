package com.urbanmove.fleet;

import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.domain.Fleet.*;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

/** Use a disposable PostgreSQL database: these tests clear Flota's tables. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "FLEET_TEST_DB_URL", matches = ".+")
class FleetIntegrationTest {
    @Autowired FleetOperations fleet;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("FLEET_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("FLEET_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("FLEET_TEST_DB_PASSWORD"));
    }

    @BeforeEach
    void clean() { jdbc.execute("TRUNCATE assignments, assets, fleet_operations CASCADE"); }

    UUID vehicle() {
        UUID id = UUID.randomUUID();
        fleet.register(id, VehicleType.BICYCLE);
        return id;
    }

    @Test
    void httpLifecycleAndRetries() throws Exception {
        UUID vehicle = UUID.randomUUID(), op = UUID.randomUUID();
        String path = "/api/v1/fleet/vehicles/" + vehicle;
        mvc.perform(put(path).contentType(APPLICATION_JSON).content("{\"vehicleType\":\"BICYCLE\"}"))
                .andExpect(status().isCreated()).andExpect(header().string("Location", path));
        mvc.perform(put(path).contentType(APPLICATION_JSON).content("{\"vehicleType\":\"BICYCLE\"}"))
                .andExpect(status().isOk());
        String assignment = "/api/v1/fleet/assignments/" + op;
        String body = "{\"vehicleId\":\"" + vehicle + "\"}";
        mvc.perform(put(assignment).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(put(assignment).contentType(APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mvc.perform(get(path)).andExpect(jsonPath("$.status").value("ASSIGNED")).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put(assignment + "/release")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"));
        mvc.perform(put(assignment + "/release")).andExpect(status().isOk());
        mvc.perform(put(assignment).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"));
        mvc.perform(get(assignment)).andExpect(jsonPath("$.releasedAt").isNotEmpty());
        mvc.perform(get(path)).andExpect(jsonPath("$.status").value("AVAILABLE")).andExpect(jsonPath("$.version").value(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignments", Integer.class)).isEqualTo(1);
    }

    @Test
    void concurrentClaimsHaveExactlyOneWinner() throws Exception {
        UUID vehicle = vehicle();
        List<Boolean> results = parallel(() -> {
            try { return fleet.claim(UUID.randomUUID(), vehicle).created(); }
            catch (Failure e) { assertThat(e.code()).isEqualTo("CONFLICT"); return false; }
        }, () -> {
            try { return fleet.claim(UUID.randomUUID(), vehicle).created(); }
            catch (Failure e) { assertThat(e.code()).isEqualTo("CONFLICT"); return false; }
        });
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignments WHERE released_at IS NULL", Integer.class)).isEqualTo(1);
    }

    @Test
    void concurrentIdenticalRequestsCommitOnce() throws Exception {
        UUID vehicle = vehicle(), op = UUID.randomUUID();
        assertThat(parallel(() -> fleet.claim(op, vehicle).created(), () -> fleet.claim(op, vehicle).created()))
                .containsExactlyInAnyOrder(true, false);
        assertThat(fleet.vehicle(vehicle).version()).isEqualTo(1);
    }

    @Test
    void conflictingConcurrentPayloadsCommitOnlyOneVehicle() throws Exception {
        UUID first = vehicle(), second = vehicle(), op = UUID.randomUUID();
        Callable<Boolean> a = () -> {
            try { fleet.claim(op, first); return true; } catch (Failure e) { return false; }
        };
        Callable<Boolean> b = () -> {
            try { fleet.claim(op, second); return true; } catch (Failure e) { return false; }
        };
        assertThat(parallel(a, b)).containsExactlyInAnyOrder(true, false);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assets WHERE status = 'ASSIGNED'", Integer.class)).isEqualTo(1);
    }

    @Test
    void concurrentReleasesAreIdempotent() throws Exception {
        UUID vehicle = vehicle(), op = UUID.randomUUID();
        fleet.claim(op, vehicle);
        var releases = parallel(() -> fleet.release(op), () -> fleet.release(op));
        assertThat(releases.get(0)).isEqualTo(releases.get(1));
        assertThat(fleet.vehicle(vehicle).version()).isEqualTo(2);
    }

    @Test
    void staleReleaseCannotFreeNewAssignment() {
        UUID vehicle = vehicle(), old = UUID.randomUUID(), current = UUID.randomUUID();
        fleet.claim(old, vehicle);
        fleet.release(old);
        fleet.claim(current, vehicle);
        fleet.release(old);
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("ASSIGNED");
        assertThat(fleet.assignment(current).status()).isEqualTo("ACTIVE");
    }

    @Test
    void failedClaimRollsBackAndCanBeRetried() {
        UUID vehicle = vehicle(), op = UUID.randomUUID();
        jdbc.execute("ALTER TABLE assets ADD CONSTRAINT injected_failure CHECK (status <> 'ASSIGNED') NOT VALID");
        try { assertThatThrownBy(() -> fleet.claim(op, vehicle)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class); }
        finally { jdbc.execute("ALTER TABLE assets DROP CONSTRAINT injected_failure"); }
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("AVAILABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignments", Integer.class)).isZero();
        assertThat(fleet.claim(op, vehicle).created()).isTrue();
    }

    @Test
    void failedReleaseRollsBackAndCanBeRetried() {
        UUID vehicle = vehicle(), op = UUID.randomUUID();
        fleet.claim(op, vehicle);
        jdbc.execute("ALTER TABLE assets ADD CONSTRAINT injected_failure CHECK (status <> 'AVAILABLE') NOT VALID");
        try { assertThatThrownBy(() -> fleet.release(op)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class); }
        finally { jdbc.execute("ALTER TABLE assets DROP CONSTRAINT injected_failure"); }
        assertThat(fleet.assignment(op).releasedAt()).isNull();
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("ASSIGNED");
        assertThat(fleet.release(op).releasedAt()).isNotNull();
    }

    @Test
    void invalidRequestsAndMissingResources() throws Exception {
        String vehicles = "/api/v1/fleet/vehicles/";
        mvc.perform(get(vehicles + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get(vehicles + "invalid")).andExpect(status().isBadRequest());
        mvc.perform(put(vehicles + UUID.randomUUID()).contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(vehicles + UUID.randomUUID()).contentType(APPLICATION_JSON).content("{\"vehicleType\":\"CAR\"}"))
                .andExpect(status().isBadRequest());
        String op = "/api/v1/fleet/assignments/" + UUID.randomUUID();
        mvc.perform(put(op).contentType(APPLICATION_JSON).content("{}" )).andExpect(status().isBadRequest());
        mvc.perform(put(op).contentType(APPLICATION_JSON).content("{\"vehicleId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(put(op + "/release")).andExpect(status().isNotFound());
        mvc.perform(get(op)).andExpect(status().isNotFound());
    }

    @Test
    void conflictsAreReportedWithoutChangingData() throws Exception {
        UUID vehicle = vehicle(), other = vehicle(), op = UUID.randomUUID();
        fleet.claim(op, vehicle);
        mvc.perform(put("/api/v1/fleet/vehicles/" + vehicle).contentType(APPLICATION_JSON).content("{\"vehicleType\":\"SCOOTER\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/v1/fleet/assignments/" + op).contentType(APPLICATION_JSON).content("{\"vehicleId\":\"" + other + "\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/v1/fleet/assignments/" + UUID.randomUUID()).contentType(APPLICATION_JSON).content("{\"vehicleId\":\"" + vehicle + "\"}"))
                .andExpect(status().isConflict());
        assertThat(fleet.vehicle(other).status()).isEqualTo("AVAILABLE");
    }

    private <T> List<T> parallel(Callable<T> first, Callable<T> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<T> a = executor.submit(() -> { start.await(); return first.call(); });
            Future<T> b = executor.submit(() -> { start.await(); return second.call(); });
            start.countDown();
            return List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        } finally { executor.shutdownNow(); }
    }
}
