package com.urbanmove.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = IdentityServiceApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UsersProfilesIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    @Test
    void anIdentityTokenCanCreateAndReadItsProfileInUsers() throws Exception {
        String email = "sync-" + UUID.randomUUID() + "@test.local";
        String credentials = json.writeValueAsString(Map.of("email", email, "password", "Sync-Password-123!"));
        mvc.perform(post("/auth/register").contentType("application/json").content(credentials))
                .andExpect(status().isCreated());
        String response = mvc.perform(post("/auth/login").contentType("application/json").content(credentials))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode tokens = json.readTree(response);
        String bearer = "Bearer " + tokens.get("accessToken").asText();
        mvc.perform(post("/profiles").header("Authorization", bearer)
                        .contentType("application/json").content("{\"displayName\":\"Sync user\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.displayName").value("Sync user"));
        mvc.perform(get("/profiles/me").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.contactEmail").value(email));
    }
}
