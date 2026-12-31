package com.urbanmove.fleet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.application.FleetService;
import com.urbanmove.fleet.application.FleetStore;
import com.urbanmove.fleet.application.InventoryCommand;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import static com.urbanmove.fleet.FleetTestRequests.*;
import static com.urbanmove.fleet.domain.AssignmentControl.RESERVATIONS;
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
    @Autowired ObjectMapper json;
    private static final String CATALOG = "/api/v3/fleet/vehicles";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", () -> SECRET);
        registry.add("JWT_ISSUER", () -> "urbanmove-local");
        registry.add("fleet.events.enabled", () -> "false");
        registry.add("spring.datasource.url", () -> System.getenv("FLEET_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("FLEET_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("FLEET_TEST_DB_PASSWORD"));
    }

    @BeforeEach
    void clean() { jdbc.execute("TRUNCATE assignments, assets, fleet_operations CASCADE"); }

    @Test
    void legacyApiDoesNotExposePurchases() throws Exception {
        for (String version : new String[]{"v1", "v2"}) {
            mvc.perform(get("/api/" + version + "/fleet/purchases/" + UUID.randomUUID()))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void emptyCatalogAndMissingIdReturnEmptyPages() throws Exception {
        mvc.perform(get(CATALOG))
                .andExpect(status().isOk()).andExpect(content().json("{\"items\":[],\"nextCursor\":null}", true));
        vehicle();
        mvc.perform(get(CATALOG).param("id", UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void searchCombinesIdTypeAndCurrentAssignmentStatus() throws Exception {
        UUID bicycle = vehicle();
        UUID scooter = UUID.randomUUID();
        fleet.register(scooter, VehicleType.SCOOTER);
        UUID operation = UUID.randomUUID();
        fleet.claim(operation, bicycle);

        mvc.perform(get(CATALOG).param("id", bicycle.toString()).param("vehicleType", "BICYCLE")
                        .param("status", "ASSIGNED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(bicycle.toString()))
                .andExpect(jsonPath("$.items[0].version").value(1))
                .andExpect(jsonPath("$.items[0].status").value("ASSIGNED"));
        mvc.perform(get(CATALOG).param("id", scooter.toString()).param("vehicleType", "BICYCLE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(CATALOG).param("vehicleType", "BICYCLE").param("status", "AVAILABLE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(CATALOG).param("status", "AVAILABLE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].vehicleType").value("SCOOTER"));
        fleet.release(operation);
        mvc.perform(get(CATALOG).param("status", "ASSIGNED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void cursorUsesDatabaseUuidOrderAndPreservesFiltersAcrossPages() throws Exception {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID middle = UUID.fromString("80000000-0000-0000-0000-000000000000");
        UUID last = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
        for (UUID id : List.of(last, first, middle)) fleet.register(id, VehicleType.BICYCLE);
        fleet.register(UUID.fromString("11111111-0000-0000-0000-000000000001"), VehicleType.SCOOTER);

        var page = firstPage();
        assertThat(page.at("/items/0/id").asText()).isEqualTo(first.toString());
        String cursor = page.get("nextCursor").asText();
        var next = get(CATALOG).param("cursor", cursor).param("limit", "2").param("vehicleType", "BICYCLE");
        for (int repeat = 0; repeat < 2; repeat++) {
            mvc.perform(next).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.items[0].id").value(middle.toString()))
                    .andExpect(jsonPath("$.items[1].id").value(last.toString()))
                    .andExpect(jsonPath("$.nextCursor").value(org.hamcrest.Matchers.nullValue()));
        }
    }

    private com.fasterxml.jackson.databind.JsonNode firstPage() throws Exception {
        var result = mvc.perform(get(CATALOG).param("vehicleType", "BICYCLE").param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty()).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    @Test
    void invalidOrMismatchedCursorReturnsBadRequest() throws Exception {
        vehicle();
        vehicle();
        String cursor = firstPage().get("nextCursor").asText();
        mvc.perform(get(CATALOG).param("cursor", cursor)).andExpect(status().isBadRequest());
        mvc.perform(get(CATALOG).param("cursor", cursor).param("vehicleType", "SCOOTER"))
                .andExpect(status().isBadRequest());
        int end = cursor.length() - 1;
        String altered = cursor.substring(0, end) + (cursor.charAt(end) == 'A' ? "B" : "A");
        mvc.perform(get(CATALOG).param("cursor", altered).param("vehicleType", "BICYCLE"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsInvalidFiltersDuplicateParametersAndOutOfRangeLimits() throws Exception {
        for (String value : List.of("", "0", "-1", "101", "1.5", "2147483648")) {
            mvc.perform(get(CATALOG).param("limit", value)).andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        }
        for (String param : List.of("id", "status", "vehicleType", "cursor", "unknown")) {
            mvc.perform(get(CATALOG).param(param, "invalid!")).andExpect(status().isBadRequest());
        }
        mvc.perform(get(CATALOG).param("id", "1-1-1-1-1")).andExpect(status().isBadRequest());
        mvc.perform(get(CATALOG).param("limit", "1", "2")).andExpect(status().isBadRequest());
        mvc.perform(get(CATALOG).param("status", "RETIRED")).andExpect(status().isBadRequest());
        mvc.perform(get(CATALOG).param("cursor", "a".repeat(129))).andExpect(status().isBadRequest());
        mvc.perform(get(CATALOG).param("cursor", "AAAA")).andExpect(status().isBadRequest());
    }

    @Test
    void defaultPageIsBoundedAndRetiredAssetsStayHidden() throws Exception {
        jdbc.update("""
                INSERT INTO assets (id, vehicle_type, status)
                SELECT md5(i::text)::uuid, 'SCOOTER', 'AVAILABLE' FROM generate_series(1,26) i
                """);
        UUID retired = vehicle();
        jdbc.update("UPDATE assets SET status = 'RETIRED' WHERE id = ?", retired);
        mvc.perform(get(CATALOG)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(25)).andExpect(jsonPath("$.nextCursor").isNotEmpty());
        mvc.perform(get(CATALOG).param("limit", "100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(26));
        mvc.perform(get(CATALOG).param("id", retired.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    UUID vehicle() {
        UUID id = UUID.randomUUID();
        fleet.register(id, VehicleType.BICYCLE);
        return id;
    }

    @Test
    void httpLifecycleAndRetries() throws Exception {
        UUID vehicle = UUID.randomUUID(), op = UUID.randomUUID();
        String path = "/api/v3/fleet/vehicles/" + vehicle;
        mvc.perform(put(path).contentType(APPLICATION_JSON).content("{\"vehicleType\":\"BICYCLE\"}"))
                .andExpect(status().isCreated()).andExpect(header().string("Location", path));
        mvc.perform(put(path).contentType(APPLICATION_JSON).content("{\"vehicleType\":\"BICYCLE\"}"))
                .andExpect(status().isOk());
        String assignment = "/api/v3/fleet/assignments/" + op;
        String body = "{\"vehicleId\":\"" + vehicle + "\"}";
        String initial = mvc.perform(put(assignment).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(header().exists("ETag")).andReturn().getResponse().getHeader("ETag");
        UUID key = UUID.randomUUID();
        mvc.perform(put(assignment).contentType(APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mvc.perform(get(path)).andExpect(jsonPath("$.status").value("ASSIGNED")).andExpect(jsonPath("$.version").value(1));
        mvc.perform(release(op, initial, key)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"));
        mvc.perform(release(op, initial, key)).andExpect(status().isOk());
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
        String vehicles = "/api/v3/fleet/vehicles/";
        mvc.perform(get(vehicles + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get(vehicles + "invalid")).andExpect(status().isBadRequest());
        mvc.perform(put(vehicles + UUID.randomUUID()).contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(vehicles + UUID.randomUUID()).contentType(APPLICATION_JSON).content("{\"vehicleType\":\"CAR\"}"))
                .andExpect(status().isBadRequest());
        UUID missing = UUID.randomUUID();
        String op = "/api/v3/fleet/assignments/" + missing;
        mvc.perform(put(op).contentType(APPLICATION_JSON).content("{}" )).andExpect(status().isBadRequest());
        mvc.perform(put(op).contentType(APPLICATION_JSON).content("{\"vehicleId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(release(missing, "\"assignment-" + missing + "-0\"", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get(op)).andExpect(status().isNotFound());
    }

    @Test
    void conflictsAreReportedWithoutChangingData() throws Exception {
        UUID vehicle = vehicle(), other = vehicle(), op = UUID.randomUUID();
        fleet.claim(op, vehicle, RESERVATIONS);
        mvc.perform(put("/api/v3/fleet/vehicles/" + vehicle).contentType(APPLICATION_JSON).content("{\"vehicleType\":\"SCOOTER\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/v3/fleet/assignments/" + op).contentType(APPLICATION_JSON).content("{\"vehicleId\":\"" + other + "\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/v3/fleet/assignments/" + UUID.randomUUID()).contentType(APPLICATION_JSON).content("{\"vehicleId\":\"" + vehicle + "\"}"))
                .andExpect(status().isConflict());
        assertThat(fleet.vehicle(other).status()).isEqualTo("AVAILABLE");
    }

    private static final String MODEL = "{\"model\":\"City\"}";
    private static final String REASON = "{\"reason\":\"Frame damage\"}";

    private String tag(UUID id) throws Exception {
        return mvc.perform(get(CATALOG + "/" + id)).andExpect(status().isOk())
                .andExpect(header().exists("ETag")).andReturn().getResponse().getHeader("ETag");
    }

    private MockHttpServletRequestBuilder change(UUID id, String tag, UUID key, String body, boolean retire) {
        String path = CATALOG + "/" + id;
        return (retire ? put(path + "/retirement") : patch(path)).contentType(APPLICATION_JSON)
                .header("If-Match", tag).header("Idempotency-Key", key.toString()).content(body);
    }

    @Test
    void partialEditNoOpAndDurableReplayAfterLaterWrites(@Autowired FleetStore store) throws Exception {
        UUID id = vehicle(), key = UUID.randomUUID();
        String original = tag(id);
        var first = mvc.perform(change(id, original, key,
                        "{\"manufacturer\":\" ACME \",\"model\":\"City\",\"purchaseDate\":\"2020-03-01\"}", false))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.manufacturer").value("ACME")).andReturn().getResponse();
        String next = tag(id);
        assertThat(next).isEqualTo(first.getHeader("ETag")).isNotEqualTo(original);
        mvc.perform(change(id, next, UUID.randomUUID(), MODEL, false))
                .andExpect(status().isOk()).andExpect(header().string("ETag", next));
        mvc.perform(change(id, next, UUID.randomUUID(), "{\"model\":\"Road\"}", false))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.purchaseDate").value("2020-03-01"));
        mvc.perform(change(id, original, key,
                        "{\"model\":\"City\",\"purchaseDate\":\"2020-03-01\",\"manufacturer\":\"ACME\"}", false))
                .andExpect(status().isOk()).andExpect(header().string("ETag", next))
                .andExpect(content().string(first.getContentAsString()));
        Vehicle replay = new FleetService(store).changeInventory(new InventoryCommand("user:" + ADMIN, key, id, id, 0,
                new Edit("City", "ACME", java.time.LocalDate.of(2020, 3, 1))));
        assertThat(replay.version()).isOne();
        assertThat(fleet.vehicle(id).model()).isEqualTo("Road");
        mvc.perform(get(CATALOG)).andExpect(jsonPath("$.items[0].manufacturer").value("ACME"));
    }

    @Test
    void keyBindsActorTargetActionBodyAndVersion() throws Exception {
        UUID id = vehicle(), other = vehicle(), key = UUID.randomUUID();
        String initial = tag(id);
        mvc.perform(change(id, initial, key, MODEL, false)).andExpect(status().isOk());
        mvc.perform(change(id, initial, key, REASON, true)).andExpect(status().isConflict());
        mvc.perform(change(id, initial, key, "{\"model\":\"Other\"}", false)).andExpect(status().isConflict());
        mvc.perform(change(id, tag(id), key, MODEL, false)).andExpect(status().isConflict());
        mvc.perform(change(other, tag(other), key, MODEL, false)).andExpect(status().isConflict());
        mvc.perform(patchAs(CATALOG + "/" + other, UUID.randomUUID().toString()).contentType(APPLICATION_JSON)
                .header("If-Match", tag(other)).header("Idempotency-Key", key.toString()).content(MODEL))
                .andExpect(status().isOk());
        mvc.perform(change(id, initial, UUID.randomUUID(), MODEL, false))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.code").value("STALE_VERSION"));
        mvc.perform(change(id, tag(other), UUID.randomUUID(), MODEL, false)).andExpect(status().isPreconditionFailed());
        mvc.perform(change(UUID.randomUUID(), initial, UUID.randomUUID(), MODEL, false)).andExpect(status().isNotFound());
    }

    @Test
    void invalidFieldsHeadersAndContentDoNotConsumeKey() throws Exception {
        UUID id = vehicle(), key = UUID.randomUUID();
        String etag = tag(id);
        mvc.perform(patch(CATALOG + "/" + id).contentType(APPLICATION_JSON).content(MODEL))
                .andExpect(status().is(428)).andExpect(jsonPath("$.correlationId").exists());
        mvc.perform(patch(CATALOG + "/" + id).header("If-Match", etag).contentType(APPLICATION_JSON).content(MODEL))
                .andExpect(status().isBadRequest());
        mvc.perform(change(id, "W/" + etag, key, MODEL, false)).andExpect(status().isBadRequest());
        for (String body : List.of("{}", "[]", "{\"id\":\"x\"}", "{\"vehicleType\":\"SCOOTER\"}",
                "{\"version\":2}", "{\"status\":\"AVAILABLE\"}", "{\"model\":null}",
                "{\"manufacturer\":45}", "{\"purchaseDate\":\"2024-02-31\"}")) {
            mvc.perform(change(id, etag, key, body, false)).andExpect(status().isBadRequest());
        }
        for (String body : List.of("{\"model\":\"   \"}", "{\"manufacturer\":\"" + "x".repeat(121) + "\"}",
                "{\"purchaseDate\":\"2999-01-01\"}")) {
            mvc.perform(change(id, etag, key, body, false)).andExpect(status().is(422));
        }
        mvc.perform(change(id, etag, key, "{}", true)).andExpect(status().isBadRequest());
        mvc.perform(change(id, etag, key, "{\"reason\":\"\"}", true)).andExpect(status().is(422));
        mvc.perform(change(id, etag, key, MODEL, false)).andExpect(status().isOk());
    }

    @Test
    void competingEditsAndConcurrentRetriesSerialize() throws Exception {
        UUID id = vehicle(), key = UUID.randomUUID();
        String initial = tag(id);
        Callable<Integer> same = () -> mvc.perform(change(id, initial, key, MODEL, false))
                .andReturn().getResponse().getStatus();
        assertThat(parallel(same, same)).containsExactly(200, 200);
        assertThat(fleet.vehicle(id).version()).isOne();
        String next = tag(id);
        var results = parallel(
                () -> mvc.perform(change(id, next, UUID.randomUUID(), "{\"model\":\"A\"}", false))
                        .andReturn().getResponse().getStatus(),
                () -> mvc.perform(change(id, next, UUID.randomUUID(), "{\"model\":\"B\"}", false))
                        .andReturn().getResponse().getStatus());
        assertThat(results).containsExactlyInAnyOrder(200, 412);
        assertThat(fleet.vehicle(id).version()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory_changes", Integer.class)).isEqualTo(2);
    }

    @Test
    void retirementPreservesHistoryAndCannotBeUndone() throws Exception {
        UUID id = vehicle(), op = UUID.randomUUID(), key = UUID.randomUUID();
        fleet.claim(op, id);
        mvc.perform(change(id, tag(id), key, REASON, true)).andExpect(status().isConflict());
        mvc.perform(change(id, tag(id), key, MODEL, false)).andExpect(status().isConflict());
        fleet.release(op);
        String initial = tag(id);
        for (int retry = 0; retry < 2; retry++) {
            mvc.perform(change(id, initial, key, REASON, true)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("RETIRED")).andExpect(jsonPath("$.version").value(3));
        }
        assertThat(fleet.register(id, VehicleType.BICYCLE).value().status()).isEqualTo("RETIRED");
        assertThat(fleet.assignment(op).released()).isTrue();
        assertThatThrownBy(() -> fleet.claim(UUID.randomUUID(), id)).isInstanceOf(Failure.class);
        mvc.perform(change(id, tag(id), UUID.randomUUID(), REASON, true)).andExpect(status().isConflict());
        mvc.perform(get(CATALOG)).andExpect(jsonPath("$.items").isEmpty());
        assertThat(jdbc.queryForObject("SELECT request_body->>'reason' FROM inventory_changes", String.class))
                .isEqualTo("Frame damage");
    }

    @Test
    void localActivityBlocksRetirementUntilMatchingTechnicalClosure() throws Exception {
        UUID id = vehicle(), order = UUID.randomUUID(), key = UUID.randomUUID();
        String etag = tag(id);
        jdbc.update("UPDATE assets SET transfer_id = ? WHERE id = ?", UUID.randomUUID(), id);
        mvc.perform(change(id, etag, key, REASON, true)).andExpect(status().isConflict());
        jdbc.update("UPDATE assets SET transfer_id = NULL, work_order_id = ? WHERE id = ?", order, id);
        mvc.perform(change(id, etag, key, REASON, true)).andExpect(status().isConflict());
        jdbc.update("UPDATE assets SET status = 'WITHDRAWN' WHERE id = ?", id);
        String body = "{\"reason\":\"Damage\",\"workOrderId\":\"" + order + "\"}";
        mvc.perform(change(id, etag, key, body, true)).andExpect(status().isConflict());
        jdbc.update("UPDATE assets SET retirement_clearance = ? WHERE id = ?", order, id);
        mvc.perform(change(id, etag, key, REASON, true)).andExpect(status().isConflict());
        mvc.perform(change(id, etag, key, body, true)).andExpect(status().isOk());
    }

    @Test
    void failedReceiptInsertRollsBackAssetAndAllowsRetry() {
        UUID id = vehicle();
        var command = new InventoryCommand("local", UUID.randomUUID(), id, id, 0, new Edit("City", null, null));
        jdbc.execute("ALTER TABLE inventory_changes ADD CONSTRAINT injected_failure CHECK (false) NOT VALID");
        try {
            assertThatThrownBy(() -> fleet.changeInventory(command))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        } finally {
            jdbc.execute("ALTER TABLE inventory_changes DROP CONSTRAINT injected_failure");
        }
        assertThat(fleet.vehicle(id).version()).isZero();
        assertThat(fleet.changeInventory(command).version()).isOne();
    }

    @Test
    void assignmentAndRetirementCannotBothWin() throws Exception {
        UUID id = vehicle(), op = UUID.randomUUID();
        String etag = tag(id);
        var results = parallel(
                () -> mvc.perform(change(id, etag, UUID.randomUUID(), REASON, true))
                        .andReturn().getResponse().getStatus(),
                () -> mvc.perform(put("/api/v3/fleet/assignments/" + op).contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("vehicleId", id))))
                        .andReturn().getResponse().getStatus());
        if (results.get(0) == 200) {
            assertThat(results.get(1)).isEqualTo(409);
            assertThat(fleet.vehicle(id).status()).isEqualTo("RETIRED");
        } else {
            assertThat(results).containsExactly(412, 201);
            assertThat(fleet.vehicle(id).status()).isEqualTo("ASSIGNED");
        }
        assertThat(fleet.vehicle(id).version()).isOne();
    }

    private MockHttpServletRequestBuilder order(UUID id, UUID work, UUID key, String etag, boolean returning) {
        String path = CATALOG + "/" + id + "/withdrawals/" + work;
        var request = put(returning ? path + "/return" : path)
                .header("If-Match", etag).header("Idempotency-Key", key.toString());
        return returning ? request : request.contentType(APPLICATION_JSON).content(REASON);
    }

    @Test
    void currentOrderOnlyAndClosedOrderCannotBeReused() throws Exception {
        UUID id = vehicle(), work = UUID.randomUUID(), next = UUID.randomUUID(), key = UUID.randomUUID();
        mvc.perform(order(id, work, key, tag(id), false))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.pendingWithdrawal").value(false))
                .andExpect(jsonPath("$.reason").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT request_body->>'reason' FROM inventory_changes WHERE actor = ?",
                String.class, "user:" + WORKSHOP)).isEqualTo("Frame damage");
        assertThatThrownBy(() -> fleet.claim(UUID.randomUUID(), id)).isInstanceOf(Failure.class);
        String withdrawn = tag(id);
        mvc.perform(order(id, next, UUID.randomUUID(), withdrawn, false)).andExpect(status().isConflict());
        mvc.perform(order(id, next, UUID.randomUUID(), withdrawn, true)).andExpect(status().isConflict());
        UUID close = UUID.randomUUID();
        mvc.perform(order(id, work, close, withdrawn, true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AVAILABLE"));
        mvc.perform(order(id, work, UUID.randomUUID(), tag(id), false)).andExpect(status().isConflict());
        mvc.perform(order(id, next, UUID.randomUUID(), tag(id), false)).andExpect(status().isOk());
        mvc.perform(order(id, work, close, withdrawn, true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        mvc.perform(order(id, work, UUID.randomUUID(), tag(id), true)).andExpect(status().isConflict());
        assertThat(fleet.vehicle(id).status()).isEqualTo("WITHDRAWN");
        assertThat(fleet.vehicle(id).version()).isEqualTo(3);
    }

    @Test
    void deferredWithdrawalReplaysOriginalResponseEvenAfterRelease() throws Exception {
        UUID id = vehicle(), op = UUID.randomUUID(), work = UUID.randomUUID(), key = UUID.randomUUID();
        fleet.claim(op, id);
        String initial = tag(id);
        var response = mvc.perform(order(id, work, key, initial, false))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("ASSIGNED"))
                .andExpect(jsonPath("$.pendingWithdrawal").value(true)).andReturn().getResponse();
        assertThat(fleet.assignment(op).released()).isFalse();
        mvc.perform(get(CATALOG)).andExpect(jsonPath("$.items[0].pendingWithdrawal").value(true));
        mvc.perform(order(id, work, UUID.randomUUID(), tag(id), true)).andExpect(status().isConflict());
        mvc.perform(order(id, work, key, initial, false).content("{\"reason\":\"Other\"}"))
                .andExpect(status().isConflict());
        mvc.perform(order(id, UUID.randomUUID(), key, initial, false)).andExpect(status().isConflict());
        // Fail even an intermediate UPDATE to AVAILABLE within the release transaction.
        jdbc.execute("ALTER TABLE assets ADD CONSTRAINT no_window CHECK (status <> 'AVAILABLE') NOT VALID");
        try {
            fleet.release(op);
            fleet.release(op);
        } finally {
            jdbc.execute("ALTER TABLE assets DROP CONSTRAINT no_window");
        }
        mvc.perform(order(id, work, key, initial, false)).andExpect(status().isAccepted())
                .andExpect(content().string(response.getContentAsString()))
                .andExpect(header().string("ETag", response.getHeader("ETag")));
        mvc.perform(get(CATALOG + "/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.version").value(3)).andExpect(jsonPath("$.pendingWithdrawal").value(false));
        mvc.perform(order(id, work, UUID.randomUUID(), tag(id), true)).andExpect(status().isOk());
        UUID later = UUID.randomUUID();
        fleet.claim(later, id);
        fleet.release(op);
        assertThat(fleet.assignment(later).released()).isFalse();
        assertThat(fleet.vehicle(id).status()).isEqualTo("ASSIGNED");
    }

    @Test
    void invalidOrderRequestsAndTerminalRetirement() throws Exception {
        UUID id = vehicle(), work = UUID.randomUUID(), key = UUID.randomUUID();
        String initial = tag(id);
        for (String invalid : List.of("{}", "{\"reason\":null}", "{\"reason\":\"x\",\"status\":\"AVAILABLE\"}")) {
            mvc.perform(order(id, work, key, initial, false).content(invalid)).andExpect(status().isBadRequest());
        }
        mvc.perform(order(id, work, key, initial, false).content("{\"reason\":\" \"}")).andExpect(status().is(422));
        mvc.perform(order(id, work, key, initial, true).contentType(APPLICATION_JSON).content(REASON))
                .andExpect(status().isBadRequest());
        mvc.perform(change(id, initial, UUID.randomUUID(), REASON, true)).andExpect(status().isOk());
        mvc.perform(order(id, work, key, initial, false)).andExpect(status().isPreconditionFailed());
        mvc.perform(order(id, work, key, tag(id), false)).andExpect(status().isConflict());
        mvc.perform(order(id, work, key, tag(id), true)).andExpect(status().isConflict());
    }

    @Test
    void sameOrderCannotWithdrawTwoVehiclesConcurrently() throws Exception {
        UUID a = vehicle(), b = vehicle(), work = UUID.randomUUID();
        String first = tag(a), second = tag(b);
        var results = parallel(
                () -> mvc.perform(order(a, work, UUID.randomUUID(), first, false)).andReturn().getResponse().getStatus(),
                () -> mvc.perform(order(b, work, UUID.randomUUID(), second, false)).andReturn().getResponse().getStatus());
        assertThat(results).containsExactlyInAnyOrder(200, 409);
        assertThat(fleet.vehicle(a).version() + fleet.vehicle(b).version()).isOne();
    }

    @Test
    void pendingWithdrawalPreventsReassignmentRacingRelease() throws Exception {
        UUID id = vehicle(), op = UUID.randomUUID(), next = UUID.randomUUID(), key = UUID.randomUUID();
        fleet.claim(op, id, RESERVATIONS);
        String controlTag = mvc.perform(get("/api/v3/fleet/assignments/" + op)).andExpect(status().isOk())
                .andExpect(header().exists("ETag")).andReturn().getResponse().getHeader("ETag");
        UUID work = UUID.randomUUID();
        String initial = tag(id);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(order(id, work, key, initial, false))
                    .andExpect(status().isAccepted()).andExpect(jsonPath("$.version").value(2));
        }
        var claim = put("/api/v3/fleet/assignments/" + next).contentType(APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("vehicleId", id)));
        var results = parallel(
                () -> mvc.perform(release(op, controlTag, UUID.randomUUID())).andReturn().getResponse().getStatus(),
                () -> mvc.perform(claim).andReturn().getResponse().getStatus());
        assertThat(results).containsExactly(200, 409);
        assertThat(fleet.vehicle(id).status()).isEqualTo("WITHDRAWN");
        assertThat(fleet.vehicle(id).version()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignments WHERE released_at IS NULL", Integer.class))
                .isZero();
    }

    @Test
    void releaseRacingWithdrawalNeedsAtMostOneFreshPrecondition() throws Exception {
        UUID id = vehicle(), work = UUID.randomUUID(), op = UUID.randomUUID(), key = UUID.randomUUID();
        fleet.claim(op, id, RESERVATIONS);
        String controlTag = mvc.perform(get("/api/v3/fleet/assignments/" + op)).andExpect(status().isOk())
                .andExpect(header().exists("ETag")).andReturn().getResponse().getHeader("ETag");
        String initial = tag(id);
        var results = parallel(
                () -> mvc.perform(order(id, work, key, initial, false)).andReturn().getResponse().getStatus(),
                () -> mvc.perform(release(op, controlTag, UUID.randomUUID())).andReturn().getResponse().getStatus());
        assertThat(results.get(1)).isEqualTo(200);
        if (results.get(0) == 412) {
            mvc.perform(order(id, work, key, tag(id), false)).andExpect(status().isOk());
        } else {
            assertThat(results.get(0)).isEqualTo(202);
        }
        assertThat(fleet.vehicle(id).status()).isEqualTo("WITHDRAWN");
        assertThat(fleet.vehicle(id).version()).isEqualTo(3);
        assertThat(fleet.assignment(op, RESERVATIONS).released()).isTrue();
    }

    @Test
    void withdrawalCompetesWithClaimAndRetirement() throws Exception {
        for (boolean retire : List.of(false, true)) {
            UUID id = vehicle(), work = UUID.randomUUID();
            String etag = tag(id);
            var competing = retire ? change(id, etag, UUID.randomUUID(), REASON, true)
                    : put("/api/v3/fleet/assignments/" + UUID.randomUUID()).contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("vehicleId", id)));
            var results = parallel(
                    () -> mvc.perform(order(id, work, UUID.randomUUID(), etag, false)).andReturn().getResponse().getStatus(),
                    () -> mvc.perform(competing).andReturn().getResponse().getStatus());
            if (results.get(0) == 200) {
                assertThat(results.get(1)).isEqualTo(retire ? 412 : 409);
                assertThat(fleet.vehicle(id).status()).isEqualTo("WITHDRAWN");
            } else {
                assertThat(results).containsExactly(412, retire ? 200 : 201);
                assertThat(fleet.vehicle(id).status()).isEqualTo(retire ? "RETIRED" : "ASSIGNED");
            }
            assertThat(fleet.vehicle(id).version()).isOne();
        }
    }

    @Test
    void failureRecordingWithdrawalRollsBackOrderAndAsset() {
        UUID id = vehicle(), work = UUID.randomUUID();
        var command = new InventoryCommand("local", UUID.randomUUID(), id, id, 0, new Withdrawal(work, "Damage"));
        jdbc.execute("ALTER TABLE inventory_changes ADD CONSTRAINT reject_withdrawal CHECK (false) NOT VALID");
        try {
            assertThatThrownBy(() -> fleet.changeInventory(command))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        } finally {
            jdbc.execute("ALTER TABLE inventory_changes DROP CONSTRAINT reject_withdrawal");
        }
        assertThat(fleet.vehicle(id).version()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM withdrawal_orders", Integer.class)).isZero();
        assertThat(fleet.changeInventory(command).status()).isEqualTo("WITHDRAWN");
    }

    @Test
    void historyIsBoundToVehicleAndContainsOnlyEffectiveChanges() throws Exception {
        UUID id = vehicle(), other = vehicle(), key = UUID.randomUUID();
        fleet.register(id, VehicleType.BICYCLE);
        String etag = tag(id);
        mvc.perform(change(id, etag, key, MODEL, false)).andExpect(status().isOk());
        mvc.perform(change(id, etag, key, MODEL, false)).andExpect(status().isOk());
        mvc.perform(change(id, tag(id), UUID.randomUUID(), MODEL, false)).andExpect(status().isOk());
        mvc.perform(change(id, tag(id), UUID.randomUUID(), REASON, true)).andExpect(status().isOk());
        String path = CATALOG + "/" + id + "/history";
        String first = mvc.perform(get(path).param("limit", "2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].operation").value("VehicleRegistered"))
                .andExpect(jsonPath("$.items[1].operation").value("VehicleUpdated"))
                .andReturn().getResponse().getContentAsString();
        String cursor = json.readTree(first).get("nextCursor").asText();
        mvc.perform(get(path).param("cursor", cursor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].version").value(2))
                .andExpect(jsonPath("$.items[0].previousStatus").value("AVAILABLE"))
                .andExpect(jsonPath("$.items[0].status").value("RETIRED"))
                .andExpect(jsonPath("$.items[0].actor").doesNotExist())
                .andExpect(jsonPath("$.items[0].reason").doesNotExist())
                .andExpect(jsonPath("$.nextCursor").isEmpty());
        mvc.perform(get(CATALOG + "/" + other + "/history").param("cursor", cursor)).andExpect(status().isBadRequest());
        mvc.perform(get(CATALOG + "/" + UUID.randomUUID() + "/history")).andExpect(status().isNotFound());
        mvc.perform(get(path).param("cursor", "broken")).andExpect(status().isBadRequest());
        mvc.perform(get(path).param("limit", "101")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fleet_outbox WHERE vehicle_id=?", Integer.class, id))
                .isEqualTo(3);
    }

    @Test
    void outboxFailureRollsBackAssignmentHistoryAndVersion() {
        UUID id = vehicle(), op = UUID.randomUUID();
        jdbc.execute("ALTER TABLE fleet_outbox ADD CONSTRAINT injected_failure CHECK (false) NOT VALID");
        try {
            assertThatThrownBy(() -> fleet.claim(op, id))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        } finally {
            jdbc.execute("ALTER TABLE fleet_outbox DROP CONSTRAINT injected_failure");
        }
        assertThat(fleet.vehicle(id).version()).isZero();
        assertThat(fleet.history(id, -1, 25)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assignments", Integer.class)).isZero();
        assertThat(fleet.claim(op, id).created()).isTrue();
    }

    @Test
    void allVehicleEventsMatchV1AndKeepAuditDataPrivate() throws Exception {
        UUID id = vehicle(), op = UUID.randomUUID(), work = UUID.randomUUID(), second = UUID.randomUUID();
        mvc.perform(change(id, tag(id), UUID.randomUUID(), MODEL, false)).andExpect(status().isOk());
        fleet.claim(op, id);
        fleet.claim(op, id);
        mvc.perform(order(id, work, UUID.randomUUID(), tag(id), false)).andExpect(status().isAccepted());
        fleet.release(op);
        fleet.release(op);
        mvc.perform(order(id, work, UUID.randomUUID(), tag(id), true)).andExpect(status().isOk());
        mvc.perform(order(id, second, UUID.randomUUID(), tag(id), false)).andExpect(status().isOk());
        mvc.perform(order(id, second, UUID.randomUUID(), tag(id), true)).andExpect(status().isOk());
        mvc.perform(change(id, tag(id), UUID.randomUUID(), REASON, true)).andExpect(status().isOk());

        var schema = PilotConsumer.schema();
        var rows = jdbc.queryForList("SELECT payload::text FROM fleet_outbox ORDER BY version", String.class);
        assertThat(rows).hasSize(9);
        var history = fleet.history(id, -1, 25);
        assertThat(history).hasSize(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            var event = json.readTree(rows.get(i));
            assertThat(schema.validate(event)).isEmpty();
            assertThat(event.get("type").asText()).isEqualTo("urbanmove.fleet." + history.get(i).operation() + ".v1");
            assertThat(event.at("/data/version").asInt()).isEqualTo(i);
            assertThat(rows.get(i)).doesNotContain("Frame damage", "actor", "reason");
        }
        var released = json.readTree(rows.get(4));
        assertThat(released.get("type").asText()).isEqualTo("urbanmove.fleet.VehicleReleased.v1");
        assertThat(released.at("/data/status").asText()).isEqualTo("WITHDRAWN");
        assertThat(released.at("/data/workOrderId").asText()).isEqualTo(work.toString());
        assertThat(jdbc.queryForObject("SELECT reason FROM vehicle_history WHERE version=8", String.class))
                .isEqualTo("Frame damage");
    }

    @Test
    void expiredLeaseCanBeRecoveredButStaleWorkerCannotConfirm(
            @Autowired com.urbanmove.fleet.application.Outbox outbox) throws Exception {
        vehicle();
        var claims = parallel(outbox::claim, outbox::claim);
        var active = claims.stream().flatMap(java.util.Optional::stream).toList();
        assertThat(active).hasSize(1);
        var old = active.get(0);
        jdbc.update("UPDATE fleet_outbox SET available_at=now()");
        var next = outbox.claim().orElseThrow();
        assertThat(next.id()).isEqualTo(old.id());
        assertThat(next.lease()).isNotEqualTo(old.lease());
        outbox.sent(old);
        outbox.retry(old, 0);
        assertThat(outbox.claim()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT sent_at IS NULL FROM fleet_outbox", Boolean.class)).isTrue();
        outbox.sent(next);
        assertThat(jdbc.queryForObject("SELECT sent_at IS NOT NULL FROM fleet_outbox", Boolean.class)).isTrue();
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
