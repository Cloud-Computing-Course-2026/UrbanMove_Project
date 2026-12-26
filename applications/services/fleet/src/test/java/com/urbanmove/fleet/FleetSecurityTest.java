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
    static final String ROOT = "/api/v2/fleet/";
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
    final String reservations = service("reservations", "fleet.assign fleet.release");
    final String rides = service("rentals", "fleet.release");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        FleetIntegrationTest.database(registry);
        registry.add("fleet.api-version", () -> "v2");
        registry.add("JWT_SECRET", () -> SECRET);
    }

    @BeforeEach
    void clean() {
        db.execute("TRUNCATE assignments, assets, fleet_operations CASCADE");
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
    void readinessIncludesDatabaseAndSecretsStayOutsidePublicMetrics() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/metrics")).andExpect(status().isNotFound());
    }

    @Test
    void contractDocumentsProtectedEndpoints() throws Exception {
        mvc.perform(get("/openapi-v2.json")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.version").value("2.0.0"))
                .andExpect(jsonPath("$.paths['/api/v2/fleet/vehicles'].get['x-scopes'][0]").value("fleet.read"))
                .andExpect(jsonPath("$.paths['/api/v2/fleet/vehicles'].get.responses['401']").exists());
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
        mvc.perform(get("/api/v1/fleet/vehicles")).andExpect(status().isNotFound());
    }

    @Test
    void everyOperationChecksBeforeParsingOrWriting() throws Exception {
        String order = bike + "/withdrawals/" + UUID.randomUUID();
        for (var request : new MockHttpServletRequestBuilder[] {get(ROOT + "vehicles"), get(bike),
                put(bike), patch(bike), put(bike + "/retirement"), put(order), put(order + "/return"),
                get(bike + "/history"), put(assignment), get(assignment), put(assignment + "/release")}) {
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

    @Test
    void onlyHolderMayReadReplayOrReleaseIncludingAfterTransfer() throws Exception {
        register();
        String body = "{\"vehicleId\":\"" + id + "\"}";
        mvc.perform(as(put(assignment), user("fleet.assign")).content(body)).andExpect(status().isForbidden());
        mvc.perform(as(put(assignment), rides).content(body)).andExpect(status().isForbidden());
        mvc.perform(as(put(assignment), reservations).content(body)).andExpect(status().isCreated());
        mvc.perform(as(put(assignment), reservations).content(body)).andExpect(status().isOk());
        for (String holder : new String[]{null, "service:reservations"}) {
            db.update("UPDATE assignments SET holder=?", holder);
            mvc.perform(as(get(assignment), rides)).andExpect(status().isForbidden());
            mvc.perform(as(put(assignment + "/release"), rides)).andExpect(status().isForbidden());
        }
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_outbox", Integer.class)).isEqualTo(2);
        // F11 transfer fixture, never a public operation to set the owner.
        db.update("UPDATE assignments SET holder='service:rentals'");
        mvc.perform(as(put(assignment), reservations).content(body)).andExpect(status().isForbidden());
        mvc.perform(as(get(assignment), rides)).andExpect(status().isOk());
        mvc.perform(as(put(assignment + "/release"), rides)).andExpect(status().isOk());
        mvc.perform(as(put(assignment + "/release"), reservations)).andExpect(status().isForbidden());
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_outbox", Integer.class)).isEqualTo(3);
    }
}
