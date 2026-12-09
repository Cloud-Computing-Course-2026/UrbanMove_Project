package com.urbanmove.profiles;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Base transversal copiada de identity: errores ProblemDetail, correlation ID y Actuator. */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability // en tests Spring Boot desactiva por defecto la exportación de métricas
@ActiveProfiles("test")
class ApiTest {

    private static final String UUID_REGEX = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Autowired
    private MockMvc mvc;

    @Test
    void unknownRouteIsA404ProblemDetailWithCorrelationId() throws Exception {
        mvc.perform(get("/no-existe").header("X-Correlation-ID", "perfiles-404"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("X-Correlation-ID", "perfiles-404"))
                .andExpect(jsonPath("$.correlationId").value("perfiles-404"));
    }

    @Test
    void invalidCorrelationIdIsReplacedByAGeneratedOne() throws Exception {
        mvc.perform(get("/actuator/health").header("X-Correlation-ID", "<script>malo</script>"))
                .andExpect(header().string("X-Correlation-ID", matchesPattern(UUID_REGEX)));
    }

    @Test
    void openApiContractAndBusinessMetricsAreExposed() throws Exception {
        mvc.perform(get("/openapi.yaml"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/profiles/{userId}")));
        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("profiles_events_consumed_total{result=\"rejected\"}")));
    }

    @Test
    void healthIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
    }
}
