package com.urbanmove.fleet;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "FLEET_TEST_DB_URL", matches = ".+")
class FleetSecurityTest {
    static final String SECRET = UUID.randomUUID().toString();
    static final String ROOT = "/api/v3/fleet/";
    static final String USER = UUID.randomUUID().toString();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    final UUID id = UUID.randomUUID();
    final UUID op = UUID.randomUUID();
    final String bike = ROOT + "vehicles/" + id;
    final String assignment = ROOT + "assignments/" + op;
    final String admin = user("fleet.read fleet.inventory fleet.audit");
    final String reader = user("fleet.read");
    final String technician = user("fleet.read fleet.maintenance");
    final String reservations = service("reservations", "fleet.assign fleet.release fleet.handoff");
    final String rides = service("rentals", "fleet.release fleet.start");
    final UUID handoffId = UUID.randomUUID(), openingId = UUID.randomUUID();
    final String handoff = assignment + "/handoffs/" + handoffId;
    final String claimBody = "{\"vehicleId\":\"" + id + "\"}";
    final String preparation = """
            {"reservationId":"%s","rideId":"%s","openingOperationId":"%s"}
            """.formatted(UUID.randomUUID(), UUID.randomUUID(), openingId).strip();
    final String completion = "{\"openingOperationId\":\"" + openingId + "\",\"outcome\":\"OPENED\"}";
    final String abort = completion.replace("OPENED", "NOT_OPENED_FINAL");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        FleetIntegrationTest.database(registry);
        registry.add("fleet.api-version", () -> "v3");
        registry.add("JWT_SECRET", () -> SECRET);
    }

    @BeforeEach
    void clean() {
        db.execute("TRUNCATE fleet_purchases, assignments, assets, fleet_operations CASCADE");
    }

    String token(String id, String type, String scopes, String issuer, String audience, int ttl, String key) {
        var builder = Jwts.builder().issuer(issuer).subject(id).audience().add(audience).and()
                .claim("subject_type", type).claim("scope", scopes).issuedAt(new Date());
        if (ttl != 0) builder.expiration(Date.from(Instant.now().plusSeconds(ttl)));
        return "Bearer " + builder.signWith(Keys.hmacShaKeyFor(key.getBytes()), Jwts.SIG.HS256).compact();
    }

    String user(String permissions) {
        return token(USER, "user", permissions, "urbanmove-local", "fleet", 900, SECRET);
    }

    String service(String name, String permissions) {
        return token(name, "service", permissions, "urbanmove-local", "fleet", 900, SECRET);
    }

    MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String jwt) {
        return request.header("Authorization", jwt).contentType("application/json");
    }

    void register() throws Exception {
        mvc.perform(as(put(bike), admin).content("{\"vehicleType\":\"BICYCLE\"}"))
                .andExpect(status().isCreated()).andExpect(header().string("Location", bike));
    }

    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request, String jwt, int version) {
        return as(request, jwt).header("If-Match", "\"" + id + ":" + version + "\"")
                .header("Idempotency-Key", UUID.randomUUID());
    }

    @Test
    void zoneSearchAuthenticatesBeforeValidatingParameters() throws Exception {
        String path = ROOT + "zones/" + id + "/available-vehicles";
        mvc.perform(get(path).param("status", "AVAILABLE")).andExpect(status().isUnauthorized());
        mvc.perform(as(get(path).param("status", "AVAILABLE"), reservations)).andExpect(status().isForbidden());
        mvc.perform(as(get(path).param("status", "AVAILABLE"), reader)).andExpect(status().isBadRequest());
        mvc.perform(as(get(ROOT + "zones/1-1-1-1-1/available-vehicles"), reader)).andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAbbreviatedPathIdentifiersBeforeLookingUpResources() throws Exception {
        mvc.perform(as(get(ROOT + "assignments/1-1-1-1-1"), reservations)).andExpect(status().isBadRequest());
        mvc.perform(as(get(assignment + "/handoffs/1-1-1-1-1"), rides)).andExpect(status().isBadRequest());
        mvc.perform(as(get(ROOT + "vehicles/1-1-1-1-1"), reader)).andExpect(status().isBadRequest());
    }

    @Test
    void readinessIncludesDatabaseAndSecretsStayOutsidePublicMetrics() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/metrics")).andExpect(status().isNotFound());
    }

    @Test
    void contractDocumentsProtectedEndpoints() throws Exception {
        var response = mvc.perform(get("/openapi-v3.json")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.version").value("3.4.0"))
                .andExpect(jsonPath("$['x-status']").value("implemented"))
                .andExpect(jsonPath("$.paths['/api/v3/fleet/purchases/{batchId}'].put['x-scopes'][0]").value("fleet.purchase"))
                .andExpect(jsonPath("$.components.schemas.PurchaseReceipt.properties.vehicles.maxItems").value(500))
                .andExpect(jsonPath("$.paths['/api/v3/fleet/vehicles'].get['x-scopes'][0]").value("fleet.read"))
                .andExpect(jsonPath("$.paths['/api/v3/fleet/vehicles'].get.responses['401']").exists())
                .andExpect(jsonPath("$.paths['/api/v3/fleet/zones/{zoneId}/available-vehicles'].get['x-scopes'][0]")
                        .value("fleet.read"))
                .andReturn().getResponse();
        var paths = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.getContentAsByteArray()).get("paths");
        assertThat(paths.findValuesAsText("operationId")).hasSize(24).doesNotHaveDuplicates();
        for (var entry : paths.properties()) {
            assertThat(entry.getKey()).startsWith(ROOT);
            for (var operation : entry.getValue()) {
                if (!operation.has("operationId")) continue;
                assertThat(operation.path("x-scopes").isEmpty()).isFalse();
                assertThat(operation.path("responses").has("401")).isTrue();
                assertThat(operation.path("responses").has("403")).isTrue();
            }
        }
        mvc.perform(get("/openapi-v2.json")).andExpect(status().isNotFound());
    }

    @Test
    void rejectsWrongEnvironmentAudienceSignatureAndMissingOrExpiredCredentials() throws Exception {
        for (String invalid : new String[] {"Bearer garbage",
                token(USER, "user", "fleet.read", "urbanmove-aws", "fleet", 900, SECRET),
                token(USER, "user", "fleet.read", "urbanmove-local", "users", 900, SECRET),
                token(USER, "user", "fleet.read", "urbanmove-local", "fleet", 900, UUID.randomUUID().toString()),
                token(USER, null, "fleet.read", "urbanmove-local", "fleet", 900, SECRET),
                token(USER, "user", "fleet.read", "urbanmove-local", "fleet", -60, SECRET),
                token(USER, "user", "fleet.read", "urbanmove-local", "fleet", 0, SECRET)}) {
            mvc.perform(as(get(bike), invalid)).andExpect(status().isUnauthorized());
        }
        for (String legacy : new String[]{"/api/v1/fleet/", "/api/v2/fleet/"}) {
            mvc.perform(as(get(legacy + "vehicles"), reader)).andExpect(status().isNotFound());
            mvc.perform(as(put(legacy + "assignments/" + op + "/release"), reservations))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void everyOperationChecksBeforeParsingOrWriting() throws Exception {
        String order = bike + "/withdrawals/" + UUID.randomUUID();
        for (var request : new MockHttpServletRequestBuilder[] {get(ROOT + "vehicles"), get(bike),
                put(bike), patch(bike), put(bike + "/retirement"), put(order), put(order + "/return"),
                get(bike + "/history"), put(assignment), get(assignment), put(assignment + "/release"),
                get(handoff), put(handoff), put(handoff + "/completion"), put(handoff + "/abort"),
                put(ROOT + "purchases/" + op), get(ROOT + "purchases/" + op)}) {
            mvc.perform(request).andExpect(status().isUnauthorized());
            mvc.perform(as(request, user("unrelated"))).andExpect(status().isForbidden());
        }
        assertThat(db.queryForObject("SELECT count(*) FROM assets", Integer.class)).isZero();
    }

    @Test
    void inventoryMaintenanceAndAuditAreIndependent() throws Exception {
        register();
        mvc.perform(as(get(ROOT + "vehicles"), reader)).andExpect(status().isOk());
        mvc.perform(as(get(bike), reader)).andExpect(status().isOk());
        var edit = write(patch(bike), admin, 0).content("{\"model\":\"A\"}");
        mvc.perform(edit).andExpect(status().isOk());
        mvc.perform(patch(bike)
                .header("Authorization", reader).header("If-Match", "\"" + id + ":0\"")
                .header("Idempotency-Key", db.queryForObject("SELECT request_key FROM inventory_changes", UUID.class))
                .contentType("application/json").content("{\"model\":\"A\"}")).andExpect(status().isForbidden());
        String order = bike + "/withdrawals/" + UUID.randomUUID();
        mvc.perform(write(put(order), admin, 1).content("{\"reason\":\"test\"}")).andExpect(status().isForbidden());
        mvc.perform(write(put(order), technician, 1).content("{\"reason\":\"test\"}")).andExpect(status().isOk());
        mvc.perform(write(put(order + "/return"), technician, 2)).andExpect(status().isOk());
        mvc.perform(write(put(bike + "/retirement"), admin, 3).content("{\"reason\":\"old\"}"))
                .andExpect(status().isOk());
        mvc.perform(as(get(bike), reader)).andExpect(status().isForbidden());
        mvc.perform(as(get(bike), admin)).andExpect(status().isOk());
        mvc.perform(as(get(bike + "/history"), reader)).andExpect(status().isForbidden());
        mvc.perform(as(get(bike + "/history"), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(5)).andExpect(jsonPath("$.items[0].actor").doesNotExist());
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_outbox", Integer.class)).isEqualTo(5);
    }

    String tag(int version) {
        return "\"assignment-" + op + "-" + version + "\"";
    }

    MockHttpServletRequestBuilder release(String actor, int version, UUID key) {
        return as(put(assignment + "/release"), actor)
                .header("If-Match", tag(version)).header("Idempotency-Key", key);
    }

    MockHttpServletRequestBuilder prepare() {
        return as(put(handoff), reservations).header("If-Match", tag(0)).content(preparation);
    }

    MockHttpServletRequestBuilder resolve(String action, String body) {
        return as(put(handoff + "/" + action), rides).header("If-Match", tag(1)).content(body);
    }

    void claim() throws Exception {
        register();
        mvc.perform(as(put(assignment), reservations).content(claimBody))
                .andExpect(status().isCreated()).andExpect(header().string("ETag", tag(0)))
                .andExpect(jsonPath("$.holder").value("service:reservations"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.releasedAt").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.handoffId").doesNotHaveJsonPath());
    }

    @Test
    void unreconciledLegacyAssignmentIsInaccessible() throws Exception {
        claim();
        db.update("UPDATE assignments SET holder=NULL WHERE operation_id=?", op);
        for (String actor : new String[]{rides, reservations}) {
            mvc.perform(as(get(assignment), actor)).andExpect(status().isForbidden());
            mvc.perform(release(actor, 0, UUID.randomUUID())).andExpect(status().isForbidden());
        }
        mvc.perform(prepare()).andExpect(status().isForbidden());
    }

    @Test
    void onlyHolderMayReadReplayOrReleaseIncludingAfterTransfer() throws Exception {
        claim();
        mvc.perform(as(put(assignment), user("fleet.assign")).content(claimBody)).andExpect(status().isForbidden());
        mvc.perform(as(put(assignment), rides).content(claimBody)).andExpect(status().isForbidden());
        mvc.perform(as(put(assignment), reservations).content(claimBody)).andExpect(status().isOk());
        mvc.perform(as(get(assignment), rides)).andExpect(status().isForbidden());
        mvc.perform(release(rides, 0, UUID.randomUUID())).andExpect(status().isForbidden());
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_outbox", Integer.class)).isEqualTo(2);

        var prepared = mvc.perform(prepare()).andExpect(status().isCreated())
                .andExpect(header().string("Location", handoff)).andExpect(header().string("ETag", tag(1)))
                .andExpect(jsonPath("$.phase").value("PREPARED"))
                .andExpect(jsonPath("$.openingOperationId").value(openingId.toString()))
                .andExpect(jsonPath("$.handoffId").value(handoffId.toString()))
                .andExpect(jsonPath("$.recordedAt").isString())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(as(get(handoff), rides)).andExpect(status().isOk()).andExpect(content().json(prepared, true));
        mvc.perform(release(reservations, 1, UUID.randomUUID())).andExpect(status().isConflict());
        var transferred = mvc.perform(resolve("completion", completion)).andExpect(status().isOk())
                .andExpect(header().string("ETag", tag(2))).andExpect(jsonPath("$.phase").value("TRANSFERRED"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(as(put(assignment), reservations).content(claimBody)).andExpect(status().isForbidden());
        mvc.perform(as(get(assignment), reservations)).andExpect(status().isForbidden());
        mvc.perform(release(reservations, 1, UUID.randomUUID())).andExpect(status().isForbidden());
        mvc.perform(as(get(assignment), rides)).andExpect(status().isOk())
                .andExpect(header().string("ETag", tag(2))).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.operationId").value(op.toString()))
                .andExpect(jsonPath("$.vehicleId").value(id.toString()))
                .andExpect(jsonPath("$.holder").value("service:rentals"))
                .andExpect(jsonPath("$.handoffPhase").value("TRANSFERRED"));
        mvc.perform(as(get(bike), reader)).andExpect(jsonPath("$.status").value("ASSIGNED"));
        var key = UUID.randomUUID();
        var released = mvc.perform(release(rides, 2, key)).andExpect(status().isOk())
                .andExpect(header().string("ETag", tag(3))).andExpect(jsonPath("$.releasedAt").isString())
                .andExpect(jsonPath("$.status").value("RELEASED")).andReturn().getResponse().getContentAsString();
        mvc.perform(release(rides, 2, key)).andExpect(status().isOk()).andExpect(content().json(released, true));
        mvc.perform(release(rides, 3, key)).andExpect(status().isConflict());
        mvc.perform(release(reservations, 3, UUID.randomUUID())).andExpect(status().isForbidden());
        mvc.perform(prepare()).andExpect(status().isCreated()).andExpect(header().string("ETag", tag(1)))
                .andExpect(content().json(prepared, true));
        mvc.perform(resolve("completion", completion)).andExpect(status().isOk())
                .andExpect(header().string("ETag", tag(2))).andExpect(content().json(transferred, true));
        mvc.perform(as(get(handoff), reservations)).andExpect(status().isOk()).andExpect(content().json(transferred, true));
        mvc.perform(resolve("abort", abort)).andExpect(status().isConflict());
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_outbox", Integer.class)).isEqualTo(5);
    }

    @Test
    void definitiveAbortKeepsTheVehicleOccupiedUntilVersionCheckedRelease() throws Exception {
        claim();
        mvc.perform(prepare()).andExpect(status().isCreated());
        mvc.perform(resolve("abort", abort)).andExpect(status().isOk()).andExpect(header().string("ETag", tag(2)))
                .andExpect(jsonPath("$.phase").value("ABORTED"));
        mvc.perform(as(get(bike), reader)).andExpect(jsonPath("$.status").value("ASSIGNED"));
        mvc.perform(resolve("completion", completion)).andExpect(status().isConflict());
        mvc.perform(release(reservations, 1, UUID.randomUUID())).andExpect(status().isPreconditionFailed());
        mvc.perform(release(reservations, 2, UUID.randomUUID())).andExpect(status().isOk());
        mvc.perform(as(put(assignment), reservations).content(claimBody)).andExpect(status().isOk())
                .andExpect(header().string("ETag", tag(3))).andExpect(jsonPath("$.status").value("RELEASED"));
        mvc.perform(as(get(bike), reader)).andExpect(jsonPath("$.status").value("AVAILABLE"));
    }

    @Test
    void handoffScopesAreRestrictedToTheirServiceAndRecheckedOnReplay() throws Exception {
        claim();
        mvc.perform(prepare()).andExpect(status().isCreated());
        for (String actor : new String[]{service("reservations", "fleet.assign fleet.release"),
                service("rentals", "fleet.handoff"), user("fleet.handoff fleet.start")}) {
            mvc.perform(as(put(handoff), actor).header("If-Match", tag(0)).content(preparation))
                    .andExpect(status().isForbidden());
            mvc.perform(as(get(handoff), actor)).andExpect(status().isForbidden());
        }
        mvc.perform(resolve("completion", completion)).andExpect(status().isOk());
        for (String actor : new String[]{service("rentals", "fleet.release"),
                service("reservations", "fleet.start"), user("fleet.start")}) {
            mvc.perform(as(put(handoff + "/completion"), actor).header("If-Match", tag(1)).content(completion))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void invalidPreconditionsAndUntrustedOutcomesCannotOpenOrRelease() throws Exception {
        claim();
        mvc.perform(as(put(handoff), reservations).content(preparation)).andExpect(status().is(428));
        for (String invalid : new String[]{"*", "W/" + tag(0), tag(0) + "," + tag(1), "\"" + id + ":0\""}) {
            mvc.perform(as(put(handoff), reservations).header("If-Match", invalid).content(preparation))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(prepare().header("If-Match", tag(0))).andExpect(status().isBadRequest());
        mvc.perform(as(put(handoff), reservations).header("If-Match", tag(1)).content(preparation))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(prepare().content(preparation.replace("}", ",\"holder\":\"service:rentals\"}")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(put(assignment + "/release"), reservations).header("If-Match", tag(0)))
                .andExpect(status().isBadRequest());
        mvc.perform(release(reservations, 0, UUID.randomUUID()).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(prepare()).andExpect(status().isCreated());
        mvc.perform(resolve("completion", abort)).andExpect(status().isBadRequest());
        mvc.perform(resolve("abort", completion)).andExpect(status().isBadRequest());
        mvc.perform(resolve("abort", abort.replace("NOT_OPENED_FINAL", "TIMEOUT"))).andExpect(status().isBadRequest());
        mvc.perform(resolve("completion", completion.replace(openingId.toString(), UUID.randomUUID().toString())))
                .andExpect(status().isConflict());
        mvc.perform(as(get(handoff), rides)).andExpect(status().isOk()).andExpect(jsonPath("$.phase").value("PREPARED"));
    }

    private final String purchases = ROOT + "purchases/" + op;
    private final String buyer = user("fleet.purchase");

    private String batch(UUID first, UUID second) {
        return """
                {"supplier":"Proveedor","currency":"EUR","purchaseDate":"2024-01-02","vehicles":[
                {"vehicleId":"%s","vehicleType":"BICYCLE","model":"X","manufacturer":"A","unitCostMinor":1999},
                {"vehicleId":"%s","vehicleType":"SCOOTER","model":"Y","manufacturer":"B","unitCostMinor":2001}]}
                """.formatted(first, second);
    }

    @Test
    void purchaseRegistersExactlyOneInitialSnapshotPerAsset() throws Exception {
        var request = batch(id, UUID.randomUUID());
        mvc.perform(as(get(purchases), buyer)).andExpect(status().isNotFound());
        mvc.perform(as(put(purchases), buyer).content(request))
                .andExpect(status().isCreated()).andExpect(header().string("Location", purchases))
                .andExpect(jsonPath("$.totalCostMinor").value(4000));
        mvc.perform(as(get(bike), reader)).andExpect(status().isOk())
                .andExpect(jsonPath("$.purchaseDate").value("2024-01-02"))
                .andExpect(jsonPath("$.unitCostMinor").doesNotExist());
        mvc.perform(as(put(purchases), admin).content(request)).andExpect(status().isForbidden());
        mvc.perform(as(get(purchases), service("reservations", "fleet.purchase"))).andExpect(status().isForbidden());
        mvc.perform(as(put(purchases), buyer).content(request.replace("1999", "2000")))
                .andExpect(status().isConflict());
        db.update("UPDATE assets SET model = 'updated'");
        mvc.perform(as(get(purchases), buyer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles[*].model", org.hamcrest.Matchers.containsInAnyOrder("X", "Y")));
        mvc.perform(as(put(purchases), buyer).content(request)).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT count(*) FROM vehicle_history WHERE operation='VehiclePurchased' AND version=0 AND operation_id=?",
                Integer.class, op)).isEqualTo(2);
        var events = db.queryForList("SELECT payload::text FROM fleet_outbox", String.class);
        assertThat(events).hasSize(2).doesNotHaveDuplicates();
        var validator = com.networknt.schema.JsonSchemaFactory.getInstance(com.networknt.schema.SpecVersion.VersionFlag.V7)
                .getSchema(getClass().getResourceAsStream("/static/purchase.v2.schema.json"));
        for (String event : events) {
            var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(event);
            assertThat(validator.validate(node)).isEmpty();
            assertThat(node.at("/data/batchId").asText()).isEqualTo(op.toString());
            assertThat(event).doesNotContain("unitCostMinor", "Proveedor", "VehicleRegistered");
        }
    }

    @Test
    void invalidPurchaseAndLateCollisionLeaveNoPartialEffects() throws Exception {
        var body = batch(new UUID(0, 1), id);
        for (var invalid : new String[]{batch(id, id), body.replace("EUR", "ZZZ"),
                body.replace("1999", "0"), body.replace("2024", "2999")}) {
            mvc.perform(as(put(purchases), buyer).content(invalid)).andExpect(status().isUnprocessableEntity());
        }
        for (var invalid : new String[]{body.replace("1999", "1.5"), body.replace("1999", "null"),
                body.replace("1999", "1999,\"extra\":true")}) {
            mvc.perform(as(put(purchases), buyer).content(invalid)).andExpect(status().isBadRequest());
        }
        register();
        UUID first = new UUID(Long.MIN_VALUE, Long.MIN_VALUE);
        mvc.perform(as(put(purchases), buyer).content(batch(first, id))).andExpect(status().isConflict());
        mvc.perform(as(get(purchases), buyer)).andExpect(status().isNotFound());
        for (String table : new String[]{"assets", "vehicle_history", "fleet_outbox"}) {
            assertThat(db.queryForObject("SELECT count(*) FROM " + table, Integer.class)).isOne();
        }
    }

    @Test
    void failedReceiptRollsBackAssetsHistoryAndEventsAndCanBeRetried() throws Exception {
        String body = batch(id, UUID.randomUUID());
        db.execute("ALTER TABLE fleet_purchase_items ADD CONSTRAINT injected_purchase_failure CHECK(false) NOT VALID");
        try {
            assertThatThrownBy(() -> mvc.perform(as(put(purchases), buyer).content(body)))
                    .hasCauseInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        } finally {
            db.execute("ALTER TABLE fleet_purchase_items DROP CONSTRAINT injected_purchase_failure");
        }
        for (String table : new String[]{"fleet_purchases", "fleet_purchase_items", "assets", "vehicle_history", "fleet_outbox"}) {
            assertThat(db.queryForObject("SELECT count(*) FROM " + table, Integer.class)).isZero();
        }
        mvc.perform(as(put(purchases), buyer).content(body)).andExpect(status().isCreated());
    }

    @Test
    void concurrentPurchasesSerializeAndNeverShareAnAsset() throws Exception {
        for (boolean same : new boolean[]{true, false}) {
            var body = batch(UUID.randomUUID(), UUID.randomUUID());
            String url = ROOT + "purchases/" + UUID.randomUUID();
            var gate = new java.util.concurrent.CyclicBarrier(2);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var results = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
                for (String target : new String[]{url, same ? url : purchases}) {
                    results.add(pool.submit(() -> {
                        gate.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        return mvc.perform(as(put(target), buyer).content(body)).andReturn().getResponse().getStatus();
                    }));
                }
                var codes = new java.util.ArrayList<Integer>();
                for (var result : results) codes.add(result.get(15, java.util.concurrent.TimeUnit.SECONDS));
                assertThat(codes).containsExactlyInAnyOrder(201, same ? 200 : 409);
            } finally {
                pool.shutdownNow();
            }
        }
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_purchase_items", Integer.class)).isEqualTo(4);
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_outbox", Integer.class)).isEqualTo(4);
    }
}
