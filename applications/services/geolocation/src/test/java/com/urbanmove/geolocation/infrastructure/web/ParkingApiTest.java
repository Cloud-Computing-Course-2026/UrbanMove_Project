package com.urbanmove.geolocation.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanmove.geolocation.application.ZoneRepository;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

/** La comprobación completa con PostgreSQL real y las zonas de la demo. Cada prueba deshace sus datos al terminar. */
@SpringBootTest(properties = {
        "spring.datasource.url=${GEOLOCATION_TEST_DB_URL}",
        "JWT_SECRET=" + TestTokens.SECRET,
        "JWT_ISSUER=" + TestTokens.ISSUER
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "GEOLOCATION_TEST_DB_URL", matches = ".+")
@Transactional
class ParkingApiTest {
    private static final String TRIANA = "00000000-0000-0000-0000-000000000001";
    private static final String CANTERAS = "00000000-0000-0000-0000-000000000002";
    private static final String RESTRICTED = "00000000-0000-0000-0000-000000000003";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @SpyBean ZoneRepository zones;

    /** Los nombres y los UUID son los de la demo de Viajes (V2__demo_dependencies.sql). */
    @Test
    void theDemoZonesAreOnlyAddedByHandAndCanBeRepeated() throws Exception {
        assertThat(demoZones()).as("el servicio no las crea al arrancar").isEmpty();

        seed();
        db.update("UPDATE zones SET parking_allowed = FALSE WHERE id = ?::uuid", TRIANA);
        seed();

        assertThat(demoZones()).as("repetir no duplica ni deshace cambios").containsExactly(
                TRIANA + " Triana true false", CANTERAS + " Las Canteras true true",
                RESTRICTED + " Zona restringida true false");
    }

    @Test
    void theDemoStopsIfAnotherZoneUsesItsName() {
        db.update("INSERT INTO zones (id, name, geofence) VALUES (gen_random_uuid(), 'TRIANA', '{}'::jsonb)");
        assertThatThrownBy(this::seed).isInstanceOf(DuplicateKeyException.class);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "28.14,  -15.43,  true,  " + CANTERAS + ", null",
            "28.105, -15.415, true,  " + TRIANA + ", null",
            "28.132, -15.442, false, " + RESTRICTED + ", PARKING_NOT_ALLOWED", // dentro también de Las Canteras
            "28.130, -15.445, false, " + RESTRICTED + ", PARKING_NOT_ALLOWED", // esquina de la restringida
            "28.128, -15.45,  true,  " + CANTERAS + ", null", // esquina de Las Canteras
            "28.1279, -15.45, false, null, OUTSIDE_ZONES",
            "-15.43, 28.14,   false, null, OUTSIDE_ZONES"}) // latitud y longitud cambiadas
    void checksAPoint(double latitude, double longitude, boolean allowed, String zone, String reason) throws Exception {
        seed();
        expectDecision(check(point(latitude, longitude), 200), allowed, zone, reason);
    }

    @Test
    void checksAZone() throws Exception {
        seed();
        String unknown = "5d0c7c0e-6f0b-4a53-9c1e-3b1f0a7f2d11";
        expectDecision(check(zone(CANTERAS), 200), true, CANTERAS, null);
        expectDecision(check(zone(RESTRICTED), 200), false, RESTRICTED, "PARKING_NOT_ALLOWED");
        expectDecision(check(zone(unknown), 200), false, unknown, "ZONE_NOT_FOUND");
    }

    @Test
    void aZoneStopsCountingWhenItIsDeactivated() throws Exception {
        seed();
        deactivate(RESTRICTED);
        expectDecision(check(point(28.132, -15.442), 200), true, CANTERAS, null);
        expectDecision(check(zone(RESTRICTED), 200), false, RESTRICTED, "ZONE_INACTIVE");
        deactivate(CANTERAS);
        expectDecision(check(point(28.132, -15.442), 200), false, null, "OUTSIDE_ZONES");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{mal", "[]", "{}", "null", "\"texto\"", "{\"latitude\":28.14}",
            "{\"latitude\":90.1,\"longitude\":0}", "{\"latitude\":0,\"longitude\":-180.1}",
            "{\"latitude\":1e999,\"longitude\":0}", "{\"latitude\":\"28.14\",\"longitude\":-15.43}",
            "{\"latitude\":null,\"longitude\":-15.43}", "{\"latitude\":1,\"latitude\":2,\"longitude\":0}",
            "{\"zoneId\":null}", "{\"zoneId\":\"1-1-1-1-1\"}", "{\"zoneId\":\"Triana\"}", "{\"zoneId\":1}",
            "{\"zoneId\":\"" + CANTERAS + "\",\"latitude\":28.14,\"longitude\":-15.43}"})
    void anInvalidRequestIsRejected(String content) throws Exception {
        check(content, 400).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    /** Lo importante es que no haya un campo allowed: Viajes no puede confundir el fallo con un no. */
    @Test
    void aFailureIsNeitherAYesNorANo() throws Exception {
        seed();
        db.update("UPDATE zones SET geofence = '{}'::jsonb WHERE id = ?::uuid", TRIANA);
        expectNoAnswer(point(28.14, -15.43));

        var down = new DataAccessResourceFailureException("base de datos caída");
        doThrow(down).when(zones).findAll(anyBoolean());
        doThrow(down).when(zones).find(any());
        expectNoAnswer(point(28.14, -15.43));
        expectNoAnswer(zone(CANTERAS));
    }

    @Test
    void onlyRentalsWithItsPermissionCanCheckAndTheTokenIsCheckedBeforeTheBody() throws Exception {
        List<String> geolocation = List.of("geolocation");
        Map<String, String> denied = Map.of(
                "USER", TestTokens.user(),
                "ADMIN", TestTokens.admin(),
                "persona con el permiso de Viajes", TestTokens.signed(TestTokens.person(Caller.CHECK_PARKING)),
                "Viajes sin el permiso", TestTokens.signed(TestTokens.service("rentals", "fleet.start", geolocation)),
                "Flota", TestTokens.signed(TestTokens.service("fleet", "geolocation.membership.read", geolocation)),
                "Flota con el permiso de Viajes", TestTokens.signed(
                        TestTokens.service("fleet", Caller.CHECK_PARKING, geolocation)));
        for (var caller : denied.entrySet()) {
            assertThat(send(caller.getValue(), "{mal").andReturn().getResponse().getStatus())
                    .as(caller.getKey()).isEqualTo(403);
        }
        String otherAudience = TestTokens.signed(
                TestTokens.service("rentals", TestTokens.RENTALS_SCOPE, List.of("fleet")));
        send(otherAudience, "{mal").andExpect(status().isUnauthorized());
        send(null, "{mal").andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
    }

    private void expectDecision(ResultActions result, boolean allowed, String zone, String reason) throws Exception {
        result.andExpect(jsonPath("$.allowed").value(allowed))
                .andExpect(jsonPath("$.zoneId").value(zone))
                .andExpect(jsonPath("$.reason").value(reason));
    }

    private void expectNoAnswer(String content) throws Exception {
        check(content, 503).andExpect(jsonPath("$.code").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.allowed").doesNotExist());
    }

    private void seed() throws Exception {
        db.execute(Files.readString(Path.of("demo/zones.sql")));
    }

    private List<String> demoZones() {
        return db.queryForList("""
                SELECT concat_ws(' ', id, name, active::text, parking_allowed::text) FROM zones
                WHERE id::text LIKE '00000000-0000-0000-0000-%' ORDER BY id""", String.class);
    }

    private void deactivate(String id) {
        db.update("UPDATE zones SET active = FALSE WHERE id = ?::uuid", id);
    }

    private static String point(double latitude, double longitude) {
        return "{\"latitude\":" + latitude + ",\"longitude\":" + longitude + "}";
    }

    private static String zone(String id) {
        return "{\"zoneId\":\"" + id + "\"}";
    }

    private ResultActions send(String token, String content) throws Exception {
        var request = MockMvcRequestBuilders.post(ParkingController.PATH)
                .contentType(MediaType.APPLICATION_JSON).content(content);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(request);
    }

    /** Pregunta como Viajes y comprueba el código y que la respuesta cumple el contrato. */
    private ResultActions check(String content, int expected) throws Exception {
        ResultActions result = send(TestTokens.rentals(), content).andExpect(status().is(expected));
        var response = result.andReturn().getResponse();
        ZoneContract.checkResponse("POST", ParkingController.PATH, expected,
                MediaType.parseMediaType(response.getContentType()).toString().split(";")[0],
                response.getContentAsString(StandardCharsets.UTF_8));
        return result;
    }
}
