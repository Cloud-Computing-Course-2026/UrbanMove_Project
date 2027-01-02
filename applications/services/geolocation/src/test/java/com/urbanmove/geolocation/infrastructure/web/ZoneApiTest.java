package com.urbanmove.geolocation.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

/** La API completa con PostgreSQL real. Cada prueba deshace sus datos al terminar. */
@SpringBootTest(properties = {
        "spring.datasource.url=${GEOLOCATION_TEST_DB_URL}",
        "JWT_SECRET=" + TestTokens.SECRET,
        "JWT_ISSUER=" + TestTokens.ISSUER
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "GEOLOCATION_TEST_DB_URL", matches = ".+")
@Transactional
class ZoneApiTest {
    private static final String ZONES = "/api/v1/geolocation/zones";
    private static final String ZONE = ZONES + "/{zoneId}";
    private static final String STATUS = ZONE + "/status";
    private static final String MEMBERSHIP = ZONE + "/vehicle-membership";
    private static final String SQUARE =
            "{\"type\":\"Polygon\",\"coordinates\":[[[-16,28],[-15,28],[-15,29],[-16,29],[-16,28]]]}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    private final String admin = TestTokens.admin();
    private final String user = TestTokens.user();

    @Test
    void anAdministratorCreatesActivatesEditsAndDeactivatesAZone() throws Exception {
        JsonNode created = body(call("POST", ZONES, null, admin, zone("Triana", true, SQUARE), 201)
                .andExpect(header().string("Location", startsWith(ZONES + "/"))));
        String id = created.get("id").asText();
        assertThat(created.get("active").asBoolean()).isFalse();
        assertThat(created.get("parkingAllowed").asBoolean()).isTrue();
        assertThat(created.get("geofence")).isEqualTo(json.readTree(SQUARE));

        call("GET", ZONE, id, user, null, 404).andExpect(jsonPath("$.code").value("ZONE_NOT_FOUND"));
        call("GET", ZONE, id, admin, null, 200);
        call("GET", ZONES, null, user, null, 200).andExpect(jsonPath("$.items", hasSize(0)));

        for (int attempt = 0; attempt < 2; attempt++) {
            call("PUT", STATUS, id, admin, "{\"active\":true}", 200).andExpect(jsonPath("$.active").value(true));
        }
        call("GET", ZONE, id, user, null, 200).andExpect(jsonPath("$.name").value("Triana"));

        call("PUT", ZONE, id, admin, zone("Vegueta", false, SQUARE), 200)
                .andExpect(jsonPath("$.name").value("Vegueta"))
                .andExpect(jsonPath("$.parkingAllowed").value(false))
                .andExpect(jsonPath("$.active").value(true));

        call("PUT", STATUS, id, admin, "{\"active\":false}", 200);
        call("GET", ZONE, id, user, null, 404);
    }

    @Test
    void listsByNameAndOnlyAdministratorsSeeInactiveZones() throws Exception {
        create("triana");
        activate(create("Vegueta"));
        activate(create("Arenales"));

        call("GET", ZONES, null, user, null, 200).andExpect(jsonPath("$.items[*].name", contains("Arenales", "Vegueta")));
        call("GET", ZONES, null, admin, null, 200).andExpect(jsonPath("$.items", hasSize(2)));
        call("GET", ZONES + "?includeInactive=true", null, admin, null, 200)
                .andExpect(jsonPath("$.items[*].name", contains("Arenales", "triana", "Vegueta")));
        call("GET", ZONES + "?includeInactive=true", null, user, null, 403);
    }

    @Test
    void onlyAdministratorsWriteAndThePermissionIsCheckedBeforeTheBody() throws Exception {
        String id = create("Triana");
        for (String content : List.of(zone("Otra", true, SQUARE), "{mal")) {
            call("POST", ZONES, null, user, content, 403).andExpect(jsonPath("$.code").value("FORBIDDEN"));
            call("PUT", ZONE, id, user, content, 403);
            call("PUT", STATUS, id, user, content, 403);
            call("POST", ZONES, null, null, content, 401).andExpect(header().string("WWW-Authenticate", "Bearer"));
        }
        call("GET", ZONES, null, null, null, 401);
        call("GET", ZONES, null, TestTokens.signed(TestTokens.person("fleet.read")), null, 403);
        assertThat(db.queryForObject("SELECT count(*) FROM zones", Integer.class)).isEqualTo(1);
    }

    /** PostgreSQL anula la transacción tras un error, así que el conflicto es lo último de la prueba. */
    @Test
    void aRepeatedNameIsAConflict() throws Exception {
        create("Triana");
        call("POST", ZONES, null, admin, zone("TRIANA", false, SQUARE), 409)
                .andExpect(jsonPath("$.code").value("ZONE_NAME_TAKEN"));
    }

    @Test
    void aStoredGeofenceThatCannotBeUsedIsNotActivated() throws Exception {
        String id = create("Triana");
        db.update("UPDATE zones SET geofence = '{}'::jsonb WHERE id = ?::uuid", id);
        call("PUT", STATUS, id, admin, "{\"active\":true}", 409)
                .andExpect(jsonPath("$.code").value("UNUSABLE_GEOFENCE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"type\":\"Point\",\"coordinates\":[-15,28]}",
            "{\"type\":\"Polygon\",\"coordinates\":[]}",
            "{\"type\":\"Polygon\",\"coordinates\":[[[-16,28],[-15,28],[-15,29],[-16,29]]]}", // sin cerrar
            "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,1],[1,0],[0,1],[0,0]]]}", // se cruza
            "{\"type\":\"Polygon\",\"coordinates\":[[[28,-190],[28,-15],[29,-15],[28,-190]]]}", // fuera de rango
            "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,0],[1,1],[0,0]]],\"crs\":{}}",
            "\"texto\"", "null"})
    void anInvalidGeofenceIsRejected(String geofence) throws Exception {
        call("POST", ZONES, null, admin, zone("Triana", true, geofence), 400)
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{mal", "[]", "{}", "null",
            "{\"name\":\"A\",\"parkingAllowed\":\"true\",\"geofence\":" + SQUARE + "}",
            "{\"name\":1,\"parkingAllowed\":true,\"geofence\":" + SQUARE + "}",
            "{\"name\":\" \",\"parkingAllowed\":true,\"geofence\":" + SQUARE + "}",
            "{\"name\":\"A\",\"name\":\"B\",\"parkingAllowed\":true,\"geofence\":" + SQUARE + "}",
            "{\"name\":\"A\",\"active\":true,\"parkingAllowed\":true,\"geofence\":" + SQUARE + "}"})
    void anInvalidBodyIsRejected(String content) throws Exception {
        call("POST", ZONES, null, admin, content, 400).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void unknownZonesAndInvalidIdentifiersAreTold() throws Exception {
        String unknown = UUID.randomUUID().toString();
        call("GET", ZONE, unknown, admin, null, 404);
        call("PUT", ZONE, unknown, admin, zone("Triana", true, SQUARE), 404);
        call("PUT", STATUS, unknown, admin, "{\"active\":true}", 404);
        call("GET", ZONE, "no-es-un-uuid", user, null, 400);
        call("PUT", STATUS, unknown, admin, "{\"active\":\"true\"}", 400);
        call("GET", ZONES + "?includeInactive=quizas", null, admin, null, 400);
    }

    @Test
    void keepsAValidCorrelationIdAndReplacesAnInvalidOne() throws Exception {
        String id = UUID.randomUUID().toString();
        mvc.perform(MockMvcRequestBuilders.get(ZONES).header("X-Correlation-ID", id))
                .andExpect(status().isUnauthorized()).andExpect(header().string("X-Correlation-ID", id));
        String replaced = mvc.perform(MockMvcRequestBuilders.get(ZONES).header("X-Correlation-ID", "x"))
                .andReturn().getResponse().getHeader("X-Correlation-ID");
        assertThat(UUID.fromString(replaced)).isNotNull();
    }

    /** La consulta de vehículos sigue siendo solo de Flota (F12), aunque el token valga para Geolocalización. */
    @Test
    void peopleAndRentalsCannotQueryVehicleMembership() throws Exception {
        String id = create("Triana");
        activate(id);
        String permission = "geolocation.membership.read";
        List<String> both = List.of("fleet", "geolocation");
        Map<String, String> denied = Map.of(
                "USER", user,
                "ADMIN", admin,
                "ADMIN con el permiso de Flota", TestTokens.signed(TestTokens.person(TestTokens.ADMIN_SCOPE + " " + permission)),
                "Viajes", TestTokens.rentals(),
                "Viajes con el permiso de Flota", TestTokens.signed(TestTokens.service("rentals", permission, both)));
        for (var caller : denied.entrySet()) {
            assertThat(membership(id, caller.getValue())).as(caller.getKey()).isEqualTo(403);
        }
        assertThat(membership(id, TestTokens.signed(TestTokens.service("fleet", permission, List.of("geolocation")))))
                .as("Flota").isEqualTo(200);
    }

    /** Un servicio nunca gestiona ni consulta el catálogo, aunque su token llevara el permiso. */
    @Test
    void rentalsCannotUseTheCatalog() throws Exception {
        String id = create("Triana");
        String withPermission = TestTokens.signed(TestTokens.service("rentals", TestTokens.ADMIN_SCOPE, List.of("geolocation")));
        for (String token : List.of(TestTokens.rentals(), withPermission)) {
            call("GET", ZONES, null, token, null, 403);
            call("GET", ZONE, id, token, null, 403);
            call("POST", ZONES, null, token, zone("Otra", true, SQUARE), 403);
            call("PUT", ZONE, id, token, zone("Otra", true, SQUARE), 403);
            call("PUT", STATUS, id, token, "{\"active\":true}", 403).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
    }

    private int membership(String id, String token) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(MEMBERSHIP, id).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"vehicleIds\":[]}"))
                .andReturn().getResponse().getStatus();
    }

    private String create(String name) throws Exception {
        return body(call("POST", ZONES, null, admin, zone(name, true, SQUARE), 201)).get("id").asText();
    }

    private void activate(String id) throws Exception {
        call("PUT", STATUS, id, admin, "{\"active\":true}", 200);
    }

    private static String zone(String name, boolean parkingAllowed, String geofence) {
        return "{\"name\":\"%s\",\"parkingAllowed\":%s,\"geofence\":%s}".formatted(name, parkingAllowed, geofence);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Comprueba el código y que la respuesta cumple el contrato. */
    private ResultActions call(String method, String path, String id, String token, String content, int expected)
            throws Exception {
        var request = id == null ? MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
                : MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path, id);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (content != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(content);
        }
        ResultActions result = mvc.perform(request).andExpect(status().is(expected));
        var response = result.andReturn().getResponse();
        ZoneContract.checkResponse(method, path.split("\\?")[0], expected,
                MediaType.parseMediaType(response.getContentType()).toString().split(";")[0], response.getContentAsString());
        return result;
    }
}
