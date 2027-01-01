package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** POST /auth/token: cada servicio obtiene su propio token y no le sirve para pasar por una persona. */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability // como en ApiTest: activa las métricas de Prometheus
@ActiveProfiles("test")
class ServiceTokenTest {
    // Los mismos valores que application-test.properties: no son secretos reales.
    private static final String RESERVATIONS_SECRET = "test-only-reservations-client-secret-0123456789";
    private static final String FLEET_SECRET = "test-only-fleet-client-secret-0123456789";
    private static final String RENTALS_SECRET = "test-only-rentals-client-secret-0123456789";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;

    @ParameterizedTest
    @CsvSource({
            "reservations, " + RESERVATIONS_SECRET + ", fleet, fleet.assign fleet.release fleet.handoff",
            "rentals, " + RENTALS_SECRET + ", fleet, fleet.release fleet.start",
            "fleet, " + FLEET_SECRET + ", geolocation, geolocation.membership.read"})
    void eachServiceGetsItsOwnTokenWithoutPersonalData(String id, String secret, String audience, String scope) throws Exception {
        JsonNode response = json.readTree(requestToken(basic(id, secret))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString());

        assertThat(response.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("access_token", "token_type", "expires_in", "scope");
        assertThat(response.get("token_type").asText()).isEqualTo("Bearer");
        assertThat(response.get("expires_in").asLong()).isEqualTo(900);
        assertThat(response.get("scope").asText()).isEqualTo(scope);

        JsonNode claims = json.readTree(
                Base64.getUrlDecoder().decode(response.get("access_token").asText().split("\\.")[1]));
        long issuedAt = claims.get("iat").asLong();
        assertThat(claims).isEqualTo(json.readTree("""
                {"iss": "urbanmove-test", "aud": ["%s"], "sub": "%s", "subject_type": "service", "scope": "%s",
                 "iat": %d, "exp": %d}
                """.formatted(audience, id, scope, issuedAt, issuedAt + 900)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/auth/verify", "/profiles/me"})
    void serviceTokenIsNotValidAsAPerson(String path) throws Exception {
        mvc.perform(get(path).header("Authorization", "Bearer " + reservationsToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void serviceTokenCannotCreateUsers() throws Exception {
        mvc.perform(post("/admin/users").header("Authorization", "Bearer " + reservationsToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void fleetCannotChooseAnotherAudienceOrScope() throws Exception {
        var result = mvc.perform(post("/auth/token").header("Authorization", basic("fleet", FLEET_SECRET))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials")
                        .param("audience", "fleet").param("scope", "fleet.assign"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("geolocation.membership.read"))
                .andReturn().getResponse();
        String token = json.readTree(result.getContentAsString()).get("access_token").asText();
        JsonNode claims = json.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        assertThat(claims.get("aud")).isEqualTo(json.readTree("[\"geolocation\"]"));
        assertThat(claims.get("scope").asText()).isEqualTo("geolocation.membership.read");
        mvc.perform(get("/auth/verify").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anyWrongCredentialGetsTheSame401() throws Exception {
        for (String authorization : new String[] {
                null,
                basic("reservations", "secreto-incorrecto"),
                basic("reservations", RENTALS_SECRET), // el secreto de otro servicio
                basic("desconocido", RESERVATIONS_SECRET),
                basic("fleet", RESERVATIONS_SECRET),
                basic("rentals", FLEET_SECRET),
                basic("reservations", ""),
                "Basic " + encode("sin-separador"),
                "Basic no es base64",
                "Bearer " + RESERVATIONS_SECRET}) {
            requestToken(authorization)
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", startsWith("Basic")))
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value("Credenciales de servicio inválidas"));
        }
    }

    @Test
    void onlyClientCredentialsGrantIsAccepted() throws Exception {
        String authorization = basic("reservations", RESERVATIONS_SECRET);
        mvc.perform(post("/auth/token").header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/auth/token").header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "password"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("grant_type debe ser client_credentials"));
    }

    @Test
    void countsIssuedAndRejectedTokens() throws Exception {
        reservationsToken();
        requestToken(basic("reservations", "secreto-incorrecto")).andExpect(status().isUnauthorized());

        mvc.perform(get("/actuator/prometheus"))
                .andExpect(content().string(containsString("identity_service_tokens_total{result=\"success\"}")))
                .andExpect(content().string(containsString("identity_service_tokens_total{result=\"failure\"}")));
    }

    private String reservationsToken() throws Exception {
        return json.readTree(requestToken(basic("reservations", RESERVATIONS_SECRET))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("access_token").asText();
    }

    private ResultActions requestToken(String authorization) throws Exception {
        var request = post("/auth/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "client_credentials");
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mvc.perform(request);
    }

    private static String basic(String id, String secret) {
        return "Basic " + encode(id + ":" + secret);
    }

    private static String encode(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
