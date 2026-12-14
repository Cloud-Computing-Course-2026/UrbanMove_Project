package com.urbanmove.profiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanmove.profiles.io.events.UserRegisteredReader;
import com.urbanmove.profiles.tasks.UserRegisteredHandler;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Paso 3: API de perfiles con JWT de Identidad, permisos, validación y baja lógica. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfileApiTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UserRegisteredReader eventReader;
    @Autowired
    private UserRegisteredHandler eventHandler;

    @Test
    void createIsIdempotentAndTakesContactEmailFromToken() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = TestTokens.bearer(userId, "ana@test.local", "USER");

        send(post("/profiles"), token, Map.of("displayName", "Ana"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/profiles/" + userId))
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.contactEmail").value("ana@test.local"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        send(post("/profiles"), token, Map.of("displayName", "Otro nombre"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Ana"));
    }

    /** El caso habitual: el evento crea el perfil vacío antes de que el usuario envíe sus datos. */
    @Test
    void createAfterTheEventFillsOnlyMissingFields() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = TestTokens.bearer(userId, "eva@test.local", "USER");
        eventHandler.handle(eventReader.read(TestEvents.userRegistered(UUID.randomUUID(), userId, "test")));

        send(post("/profiles"), token, Map.of("displayName", "Eva"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Eva"))
                .andExpect(jsonPath("$.contactEmail").value("eva@test.local"))
                .andExpect(jsonPath("$.phone").isEmpty());

        // Otro POST completa lo que falta, pero no pisa lo que ya tiene valor.
        send(post("/profiles"), token, Map.of("displayName", "Otro nombre", "phone", "+34 600 000 000",
                "preferredContactMethod", "PHONE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Eva"))
                .andExpect(jsonPath("$.phone").value("+34 600 000 000"))
                .andExpect(jsonPath("$.preferredContactMethod").value("PHONE"));
    }

    @Test
    void repeatedCreateWritesNothing() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = TestTokens.bearer(userId, "repite@test.local", "USER");
        send(post("/profiles"), token, Map.of("displayName", "Ana")).andExpect(status().isCreated());
        String before = read(userId, token).andReturn().getResponse().getContentAsString();

        send(post("/profiles"), token, Map.of("displayName", "Ana")).andExpect(status().isOk());

        // Incluye updatedAt: si no cambia ningún dato, tampoco cambia la fecha.
        assertThat(read(userId, token).andReturn().getResponse().getContentAsString()).isEqualTo(before);
    }

    @Test
    void createDoesNotModifyADeactivatedProfile() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = TestTokens.bearer(userId, "cerrado@test.local", "USER");
        send(post("/profiles"), token, Map.of()).andExpect(status().isCreated());
        mvc.perform(delete("/profiles/" + userId).header("Authorization", token)).andExpect(status().isNoContent());

        send(post("/profiles"), token, Map.of("displayName", "Vuelvo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEACTIVATED"))
                .andExpect(jsonPath("$.displayName").isEmpty());
    }

    @Test
    void ownProfileMissingGivesAClear404() throws Exception {
        mvc.perform(get("/profiles/me").header("Authorization", TestTokens.bearer(UUID.randomUUID(), "x@test.local", "USER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Perfil aún no creado: créalo con POST /profiles"));
    }

    @Test
    void onlyOwnerOrAdminCanReadAProfile() throws Exception {
        UUID owner = UUID.randomUUID();
        send(post("/profiles"), TestTokens.bearer(owner, "dueno@test.local", "USER"), Map.of()).andExpect(status().isCreated());

        read(owner, TestTokens.bearer(owner, "dueno@test.local", "USER")).andExpect(status().isOk());
        read(owner, TestTokens.bearer(UUID.randomUUID(), "otro@test.local", "USER")).andExpect(status().isForbidden());
        read(owner, TestTokens.bearer(UUID.randomUUID(), "tecnico@test.local", "MAINTENANCE")).andExpect(status().isForbidden());
        read(owner, TestTokens.bearer(UUID.randomUUID(), "admin@test.local", "ADMIN")).andExpect(status().isOk());
        read(UUID.randomUUID(), TestTokens.bearer(UUID.randomUUID(), "admin@test.local", "ADMIN")).andExpect(status().isNotFound());
    }

    @Test
    void withoutValidTokenEverythingIs401() throws Exception {
        UUID userId = UUID.randomUUID();
        mvc.perform(get("/profiles/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        read(userId, "Bearer " + TestTokens.expired(userId)).andExpect(status().isUnauthorized());
        read(userId, "Bearer " + TestTokens.signedWithOtherKey(userId)).andExpect(status().isUnauthorized());
        send(post("/profiles"), null, Map.of("contactEmail", "no-es-email")).andExpect(status().isUnauthorized());
    }

    @Test
    void permissionIsCheckedBeforeBodyValidation() throws Exception {
        UUID owner = UUID.randomUUID();
        String ownerToken = TestTokens.bearer(owner, "valida@test.local", "USER");
        send(post("/profiles"), ownerToken, Map.of()).andExpect(status().isCreated());
        Map<String, String> invalid = Map.of("contactEmail", "no-es-email", "phone", "abc");

        send(put("/profiles/" + owner), TestTokens.bearer(UUID.randomUUID(), "otro@test.local", "USER"), invalid)
                .andExpect(status().isForbidden());
        send(put("/profiles/" + owner), ownerToken, invalid)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("contactEmail")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("phone")));
        send(put("/profiles/" + owner), ownerToken, Map.of("preferredContactMethod", "PALOMA"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void updateReplacesEditableFields() throws Exception {
        UUID owner = UUID.randomUUID();
        String token = TestTokens.bearer(owner, "cambia@test.local", "USER");
        send(post("/profiles"), token, Map.of()).andExpect(status().isCreated());

        send(put("/profiles/" + owner), token, Map.of("displayName", "Nuevo", "phone", "+34 600 000 000",
                "preferredContactMethod", "PUSH", "preferredVehicleType", "SCOOTER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Nuevo"))
                .andExpect(jsonPath("$.preferredContactMethod").value("PUSH"))
                .andExpect(jsonPath("$.preferredVehicleType").value("SCOOTER"));
    }

    @Test
    void deactivationIsLogicalIdempotentAndBlocksUpdates() throws Exception {
        UUID owner = UUID.randomUUID();
        String token = TestTokens.bearer(owner, "baja@test.local", "USER");
        send(post("/profiles"), token, Map.of()).andExpect(status().isCreated());

        mvc.perform(delete("/profiles/" + owner).header("Authorization", token)).andExpect(status().isNoContent());
        mvc.perform(delete("/profiles/" + owner).header("Authorization", token)).andExpect(status().isNoContent());

        String status = jdbc.queryForObject("SELECT status FROM user_profiles WHERE user_id = ?", String.class, owner);
        assertThat(status).isEqualTo("DEACTIVATED"); // la fila sigue ahí
        read(owner, token).andExpect(jsonPath("$.status").value("DEACTIVATED"))
                .andExpect(jsonPath("$.deactivatedAt").isNotEmpty());
        send(put("/profiles/" + owner), token, Map.of("displayName", "Vuelvo")).andExpect(status().isConflict());
    }

    @Test
    void invalidUserIdInPathIsA400() throws Exception {
        read("no-es-uuid", TestTokens.bearer(UUID.randomUUID(), "admin@test.local", "ADMIN"))
                .andExpect(status().isBadRequest());
    }

    private ResultActions read(Object userId, String token) throws Exception {
        return mvc.perform(get("/profiles/" + userId).header("Authorization", token));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Map<String, String> body)
            throws Exception {
        if (token != null) {
            request.header("Authorization", token);
        }
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
}
