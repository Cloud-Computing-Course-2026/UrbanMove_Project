package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Pruebas de la mejora 6a: validación, errores ProblemDetail, correlation ID y Actuator. */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability // en tests Spring Boot desactiva por defecto la exportación de métricas
@ActiveProfiles("test")
class ApiTest {

    private static final String UUID_REGEX = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    @Test
    void invalidRegistrationReturnsProblemDetailWithFieldErrorsAndNoPasswordEcho() throws Exception {
        post("/auth/register", Map.of("email", "no-es-un-email", "password", "corta"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")))
                .andExpect(content().string(not(containsString("corta")))); // nunca se devuelve el valor
    }

    @Test
    void missingFieldsAreA400NotA500() throws Exception {
        post("/auth/register", Map.of()).andExpect(status().isBadRequest());
        post("/auth/login", Map.of("email", "alguien@test.local")).andExpect(status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{esto no es json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Petición inválida: el cuerpo no es un JSON válido"));
    }

    @Test
    void passwordOver72BytesIsRejectedCleanly() throws Exception {
        String accented = "ñ".repeat(40); // 40 caracteres pero 80 bytes en UTF-8
        post("/auth/register", Map.of("email", "bytes@test.local", "password", accented))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La contraseña no puede superar 72 bytes"));
        post("/auth/login", Map.of("email", "bytes@test.local", "password", accented))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registerReturnsCreatedUserWithoutPasswordHash() throws Exception {
        post("/auth/register", Map.of("email", "creado@test.local", "password", "password123"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(matchesPattern(UUID_REGEX)))
                .andExpect(jsonPath("$.email").value("creado@test.local"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(content().string(not(containsString("$2")))); // ningún hash BCrypt
    }

    @Test
    void correlationIdIsEchoedPutInErrorsAndPropagatedToTheEvent() throws Exception {
        String correlationId = "flujo-registro-123";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/auth/register")
                        .header("X-Correlation-ID", correlationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", "correlado@test.local", "password", "password123"))))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Correlation-ID", correlationId));

        String payload = jdbc.queryForObject(
                "SELECT payload FROM outbox_events WHERE payload LIKE ?", String.class, "%" + correlationId + "%");
        assertThat(json.readTree(payload).get("correlationId").asText()).isEqualTo(correlationId);

        // Un error lleva el mismo correlationId en la cabecera y en el cuerpo.
        mvc.perform(get("/auth/verify").header("X-Correlation-ID", "flujo-error-456"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Correlation-ID", "flujo-error-456"))
                .andExpect(jsonPath("$.correlationId").value("flujo-error-456"));
    }

    @Test
    void springErrorsKeepTheirStatusInsteadOfBecoming500() throws Exception {
        mvc.perform(get("/no-existe").header("X-Correlation-ID", "ruta-404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.correlationId").value("ruta-404"));
        mvc.perform(get("/auth/login")).andExpect(status().isMethodNotAllowed());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/auth/login")
                        .contentType(MediaType.TEXT_PLAIN).content("hola"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void invalidCorrelationIdIsReplacedByAGeneratedOne() throws Exception {
        mvc.perform(get("/auth/verify").header("X-Correlation-ID", "<script>malo</script>"))
                .andExpect(header().string("X-Correlation-ID", matchesPattern(UUID_REGEX)));
    }

    @Test
    void actuatorExposesHealthAndBusinessMetrics() throws Exception {
        post("/auth/register", Map.of("email", "metricas@test.local", "password", "password123"))
                .andExpect(status().isCreated());
        post("/auth/login", Map.of("email", "metricas@test.local", "password", "incorrecta"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("identity_registrations_total{result=\"created\"}")))
                .andExpect(content().string(containsString("identity_logins_total{result=\"failure\"}")))
                .andExpect(content().string(containsString("identity_outbox_pending")));
    }

    @Test
    void openApiContractIsServed() throws Exception {
        mvc.perform(get("/openapi.yaml"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/admin/users")));
    }

    private ResultActions post(String path, Map<String, String> body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
}
