package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.tasks.JwtManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Pruebas de la mejora 1 (seguridad). El repositorio es en memoria y compartido entre tests,
 * así que cada test usa emails distintos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JwtManager jwtManager;
    @Autowired
    private ObjectMapper json;

    @Test
    void publicRegistrationIgnoresRequestedRoleAndAlwaysCreatesUser() throws Exception {
        postJson("/auth/register", null, """
                {"email": "intruso@test.local", "password": "password123", "role": "ADMIN"}
                """).andExpect(status().isCreated());

        String token = login("intruso@test.local", "password123");

        assertThat(jwtManager.validate(token).role()).isEqualTo(Role.USER);
    }

    @Test
    void loginGivesSameErrorWhetherEmailExistsOrNot() throws Exception {
        postJson("/auth/register", null, """
                {"email": "existe@test.local", "password": "password123"}
                """).andExpect(status().isCreated());

        String wrongPassword = postJson("/auth/login", null, """
                {"email": "existe@test.local", "password": "incorrecta"}
                """).andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknownEmail = postJson("/auth/login", null, """
                {"email": "no-existe@test.local", "password": "incorrecta"}
                """).andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();

        assertThat(unknownEmail).isEqualTo(wrongPassword);
    }

    @Test
    void onlyAdminCanCreateUsersWithRole() throws Exception {
        String body = """
                {"email": "tecnico@test.local", "password": "password123", "role": "MAINTENANCE"}
                """;

        // Sin token -> 401
        postJson("/admin/users", null, body).andExpect(status().isUnauthorized());
        // Token manipulado -> 401
        postJson("/admin/users", "no-es-un-jwt", body).andExpect(status().isUnauthorized());

        // Token de USER -> 403
        postJson("/auth/register", null, """
                {"email": "usuario@test.local", "password": "password123"}
                """).andExpect(status().isCreated());
        postJson("/admin/users", login("usuario@test.local", "password123"), body)
                .andExpect(status().isForbidden());

        // Token del admin inicial (creado al arrancar desde la configuración) -> 201
        String adminToken = login("admin@test.local", "test-only-admin-password");
        assertThat(jwtManager.validate(adminToken).role()).isEqualTo(Role.ADMIN);
        postJson("/admin/users", adminToken, body).andExpect(status().isCreated());

        assertThat(jwtManager.validate(login("tecnico@test.local", "password123")).role())
                .isEqualTo(Role.MAINTENANCE);
    }

    @Test
    void refusesToStartWithMissingOrShortJwtSecret() {
        assertThatThrownBy(() -> new JwtManager("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtManager("demasiado-corto")).isInstanceOf(IllegalStateException.class);
    }

    private String login(String email, String password) throws Exception {
        String response = postJson("/auth/login", null,
                json.writeValueAsString(java.util.Map.of("email", email, "password", password)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asText();
    }

    private ResultActions postJson(String path, String bearerToken, String body) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (bearerToken != null) {
            request.header("Authorization", "Bearer " + bearerToken);
        }
        return mvc.perform(request);
    }
}
