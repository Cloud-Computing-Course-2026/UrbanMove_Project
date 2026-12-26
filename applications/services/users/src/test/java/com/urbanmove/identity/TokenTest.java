package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.identity.model.AuthenticatedUser;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.io.JwtManager;
import com.urbanmove.profiles.TestTokens;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Pruebas de la mejora 3: el token identifica al usuario por su userId (UUID) en sub. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TokenTest {

    private static final String UUID_REGEX = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JwtManager jwtManager;
    @Autowired
    private ObjectMapper json;

    @Test
    void tokenCarriesUserIdAsSubjectPlusEmailAndRole() throws Exception {
        register("token@test.local");
        String token = login("token@test.local");

        // Leemos el payload tal cual viaja (base64url) para comprobar el contrato del token.
        JsonNode payload = json.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        assertThat(payload.get("sub").asText()).matches(UUID_REGEX);
        assertThat(payload.get("email").asText()).isEqualTo("token@test.local");
        assertThat(payload.get("role").asText()).isEqualTo("USER");

        AuthenticatedUser user = jwtManager.validate(token);
        assertThat(user.userId().toString()).isEqualTo(payload.get("sub").asText());
        assertThat(user.email()).isEqualTo("token@test.local");
        assertThat(user.role()).isEqualTo(Role.USER);
    }

    @Test
    void userIdIsStableAcrossLogins() throws Exception {
        register("estable@test.local");

        assertThat(jwtManager.validate(login("estable@test.local")).userId())
                .isEqualTo(jwtManager.validate(login("estable@test.local")).userId());
    }

    @Test
    void verifyReturnsUserIdEmailAndRoleAsJson() throws Exception {
        register("verify@test.local");
        String token = login("verify@test.local");
        String userId = jwtManager.validate(token).userId().toString();

        mvc.perform(get("/auth/verify").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(jsonPath("$.email").value("verify@test.local"))
                .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    void rejectsOldFormatTokenWithEmailAsSubject() throws Exception {
        // Todo correcto salvo el formato anterior de sub (el email): ya no es válido.
        verify(TestTokens.withSubject("antiguo@test.local")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTokensWithAWrongIssuerAudienceOrSubjectType() throws Exception {
        UUID userId = UUID.randomUUID();
        // Control: el mismo token sin cambios sí vale, luego cada rechazo se debe al claim cambiado.
        verify(TestTokens.token(userId, "ana@test.local", "USER")).andExpect(status().isOk());

        for (String token : TestTokens.withOneWrongClaim(userId).values()) {
            verify(token).andExpect(status().isUnauthorized());
        }
    }

    private ResultActions verify(String token) throws Exception {
        return mvc.perform(get("/auth/verify").header("Authorization", "Bearer " + token));
    }

    private void register(String email) throws Exception {
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", "password123"))))
                .andExpect(status().isCreated());
    }

    private String login(String email) throws Exception {
        String response = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", "password123"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("accessToken").asText();
    }
}
