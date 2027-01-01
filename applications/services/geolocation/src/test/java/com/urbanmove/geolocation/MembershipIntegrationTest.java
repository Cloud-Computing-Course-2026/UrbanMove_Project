package com.urbanmove.geolocation;

import static java.util.UUID.randomUUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "spring.datasource.url=${GEOLOCATION_TEST_DB_URL}",
        "JWT_SECRET=" + MembershipIntegrationTest.SECRET,
        "JWT_ISSUER=urbanmove-test",
        "GEOLOCATION_POSITION_MAX_AGE_SECONDS=120"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "GEOLOCATION_TEST_DB_URL", matches = ".+")
@Transactional
class MembershipIntegrationTest {
    static final String SECRET = "test-only-membership-signing-key-0123456789";
    private static final String PATH = "/api/v1/geolocation/zones/{zoneId}/vehicle-membership";
    private static final String SCOPE = "geolocation.membership.read";
    private static final String EMPTY = "{\"vehicleIds\":[]}";
    private static final String POLYGON = """
            {"type":"Polygon","coordinates":[[[-16,28],[-15,28],[-15,29],[-16,29],[-16,28]]]}
            """;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private final UUID zone = randomUUID();

    @BeforeEach
    void insertZone() {
        db.update("INSERT INTO zones(id,name,geofence,active) VALUES (?, ?, ?::jsonb, true)",
                zone, "F12 test", POLYGON);
    }

    private UUID position(double longitude, long ageSeconds) {
        UUID id = randomUUID();
        db.update("INSERT INTO resource_positions(vehicle_id,latitude,longitude,observed_at) VALUES (?,28.5,?,?)",
                id, longitude, Timestamp.from(Instant.now().minusSeconds(ageSeconds)));
        return id;
    }

    private String bearer(String audience, String scope) {
        Instant now = Instant.now();
        return "Bearer " + Jwts.builder().issuer("urbanmove-test").subject("fleet")
                .audience().add(audience).and().claim("subject_type", "service").claim("scope", scope)
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(900)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256).compact();
    }

    private ResultActions query(Object id, String body) throws Exception {
        return mvc.perform(post(PATH, id).header("Authorization", bearer("geolocation", SCOPE))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String batch(List<UUID> ids) throws Exception {
        return json.writeValueAsString(Map.of("vehicleIds", ids));
    }

    private void problem(ResultActions result, int expected) throws Exception {
        result.andExpect(status().is(expected))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(expected))
                .andExpect(jsonPath("$.type").isString())
                .andExpect(jsonPath("$.title").isString())
                .andExpect(jsonPath("$.detail").isString());
    }

    @Test
    void onlyFreshCandidatesInsideOrOnTheBoundaryAppearInInputOrder() throws Exception {
        UUID inside = position(-15.5, 15);
        UUID edge = position(-16, 5);
        UUID outside = position(-14, 5);
        UUID stale = position(-15.5, 121);
        UUID future = position(-15.5, -300);
        position(-15.5, 5);
        query(zone, batch(List.of(stale, edge, outside, randomUUID(), future, inside)))
                .andExpect(status().isOk()).andExpect(content().json(batch(List.of(edge, inside)), true));
        query(zone, batch(List.of(inside, edge)))
                .andExpect(status().isOk()).andExpect(content().json(batch(List.of(inside, edge)), true));
    }

    @Test
    void emptyBatchStillChecksZoneAndGeometry() throws Exception {
        query(zone, EMPTY).andExpect(status().isOk()).andExpect(content().json(EMPTY, true));
        problem(query(randomUUID(), EMPTY), 404);
        db.update("UPDATE zones SET geofence='{}'::jsonb WHERE id=?", zone);
        problem(query(zone, EMPTY), 503);
        db.update("UPDATE zones SET active=false WHERE id=?", zone);
        problem(query(zone, EMPTY), 404);
    }

    @Test
    void batchSizeAndUniquenessAreEnforced() throws Exception {
        List<UUID> ids = Stream.generate(UUID::randomUUID).limit(101).toList();
        query(zone, batch(ids.subList(0, 100))).andExpect(status().isOk()).andExpect(content().json(EMPTY, true));
        problem(query(zone, batch(ids)), 400);
        problem(query(zone, batch(List.of(ids.get(0), ids.get(0)))), 400);
        problem(query("not-a-uuid", EMPTY), 400);
        problem(query(zone, EMPTY + EMPTY), 400);
        problem(query(zone, "{\"vehicleIds\":[],\"vehicleIds\":[]}"), 400);
        for (String invalid : List.of("{}", "{\"vehicleIds\":[null]}", "{\"vehicleIds\":[\"bad\"]}",
                "{\"vehicleIds\":[],\"maxAge\":999}")) {
            problem(query(zone, invalid), 400);
        }
    }

    @Test
    void membershipRequiresTheGeolocationAudienceAndPermission() throws Exception {
        problem(mvc.perform(post(PATH, zone).contentType(MediaType.APPLICATION_JSON).content(EMPTY)), 401);
        problem(mvc.perform(post(PATH, zone).header("Authorization", bearer("fleet", SCOPE))
                .contentType(MediaType.APPLICATION_JSON).content(EMPTY)), 401);
        problem(mvc.perform(post(PATH, zone).header("Authorization", bearer("geolocation", "fleet.read"))
                .contentType(MediaType.APPLICATION_JSON).content(EMPTY)), 403);
    }
}
