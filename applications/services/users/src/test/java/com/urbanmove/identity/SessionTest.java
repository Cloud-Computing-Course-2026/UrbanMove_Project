package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Mejora 7: refresh token con rotación, detección de reutilización y logout. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SessionTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void loginReturnsShortLivedAccessTokenAndRefreshToken() throws Exception {
        JsonNode session = login("sesion@test.local");

        assertThat(session.get("tokenType").asText()).isEqualTo("Bearer");
        assertThat(session.get("expiresIn").asLong()).isEqualTo(900); // 15 minutos
        assertThat(session.get("refreshToken").asText()).hasSize(43); // 32 bytes en Base64 URL
    }

    @Test
    void refreshTokenIsStoredOnlyAsHash() throws Exception {
        String refreshToken = login("session-token-hash@test.local").get("refreshToken").asText();

        Integer withRawToken = jdbc.queryForObject(
                "SELECT COUNT(*) FROM refresh_tokens WHERE token_hash = ?", Integer.class, refreshToken);
        assertThat(withRawToken).isZero();
    }

    @Test
    void refreshRotatesTokenAndOldOneStopsWorking() throws Exception {
        String first = login("rotacion@test.local").get("refreshToken").asText();

        JsonNode renewed = refresh(first).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString().transform(this::readJson);
        String second = renewed.get("refreshToken").asText();
        assertThat(second).isNotEqualTo(first);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/auth/verify")
                .header("Authorization", "Bearer " + renewed.get("accessToken").asText()))
                .andExpect(jsonPath("$.email").value("rotacion@test.local"));

        refresh(first).andExpect(status().isUnauthorized());
    }

    @Test
    void reusingARotatedTokenRevokesEverySessionOfTheUser() throws Exception {
        String stolen = login("robo@test.local").get("refreshToken").asText();
        String otherDevice = login("robo@test.local").get("refreshToken").asText();
        String current = refresh(stolen).andReturn().getResponse().getContentAsString()
                .transform(this::readJson).get("refreshToken").asText();

        refresh(stolen).andExpect(status().isUnauthorized()); // el token rotado vuelve a aparecer

        refresh(current).andExpect(status().isUnauthorized());
        refresh(otherDevice).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredRefreshTokenIsRejected() throws Exception {
        String refreshToken = login("caducado@test.local").get("refreshToken").asText();
        jdbc.update("""
                UPDATE refresh_tokens SET expires_at = expires_at - INTERVAL '30' DAY
                WHERE user_id = (SELECT id FROM users_auth WHERE email = ?)
                """, "caducado@test.local");

        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesRefreshTokenAndIsIdempotent() throws Exception {
        String refreshToken = login("salir@test.local").get("refreshToken").asText();

        postJson("/auth/logout", Map.of("refreshToken", refreshToken)).andExpect(status().isNoContent());
        postJson("/auth/logout", Map.of("refreshToken", refreshToken)).andExpect(status().isNoContent());
        postJson("/auth/logout", Map.of("refreshToken", "desconocido")).andExpect(status().isNoContent());

        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutDoesNotTriggerReuseDetection() throws Exception {
        String closed = login("dos-moviles@test.local").get("refreshToken").asText();
        String stillOpen = login("dos-moviles@test.local").get("refreshToken").asText();

        postJson("/auth/logout", Map.of("refreshToken", closed)).andExpect(status().isNoContent());
        refresh(closed).andExpect(status().isUnauthorized());

        refresh(stillOpen).andExpect(status().isOk()); // la otra sesión sigue viva
    }

    @Test
    void missingRefreshTokenIsA400() throws Exception {
        postJson("/auth/refresh", Map.of()).andExpect(status().isBadRequest());
        postJson("/auth/logout", Map.of()).andExpect(status().isBadRequest());
    }

    private JsonNode login(String email) throws Exception {
        postJson("/auth/register", Map.of("email", email, "password", "password123"));
        return readJson(postJson("/auth/login", Map.of("email", email, "password", "password123"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return postJson("/auth/refresh", Map.of("refreshToken", refreshToken));
    }

    private ResultActions postJson(String path, Map<String, String> body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode readJson(String body) {
        try {
            return json.readTree(body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
