package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.tasks.IdentityTask;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Pruebas de la mejora 4: persistencia en users_auth (Flyway) con UNIQUE(email) y 409 en duplicados. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PersistenceTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private IdentityTask identityTask;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    @Test
    void duplicateEmailReturns409() throws Exception {
        register("duplicado@test.local").andExpect(status().isCreated());
        register("duplicado@test.local").andExpect(status().isConflict());
    }

    @Test
    void emailIsNormalizedSoCaseAndSpacesDoNotCreateAnotherAccount() throws Exception {
        register("  Mixto@Test.Local ").andExpect(status().isCreated());
        register("mixto@test.local").andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT email FROM users_auth WHERE email = ?", String.class, "mixto@test.local"))
                .isEqualTo("mixto@test.local");
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", "MIXTO@test.local", "password", "password123"))))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentRegistrationsOfSameEmailCreateExactlyOneUser() throws Exception {
        int attempts = 8;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            results.add(pool.submit(() -> {
                start.await(); // todas las altas salen a la vez
                try {
                    identityTask.register("carrera@test.local", "password123");
                    return true;
                } catch (UserAlreadyExistsException e) {
                    return false;
                }
            }));
        }
        start.countDown();

        int created = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                created++;
            }
        }
        pool.shutdown();

        assertThat(created).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users_auth WHERE email = ?", Integer.class, "carrera@test.local"))
                .isEqualTo(1);
    }

    @Test
    void storesOnlyTheBcryptHashNeverThePassword() throws Exception {
        register("hash@test.local").andExpect(status().isCreated());

        String stored = jdbc.queryForObject("SELECT password_hash FROM users_auth WHERE email = ?", String.class,
                "hash@test.local");
        assertThat(stored).startsWith("$2").isNotEqualTo("password123");
    }

    private ResultActions register(String email) throws Exception {
        return mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", "password123"))));
    }
}
