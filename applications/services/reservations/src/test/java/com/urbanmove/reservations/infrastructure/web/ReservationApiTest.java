package com.urbanmove.reservations.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.reservations.infrastructure.persistence.TestDatabase;
import com.urbanmove.reservations.support.MutableClock;
import com.urbanmove.reservations.support.OpenApiContract;
import com.urbanmove.reservations.support.SimulatedServices;
import com.urbanmove.reservations.support.TestTokens;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** La API con PostgreSQL real y Flota simulada. Cada respuesta se compara con el OpenAPI de Reservas. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class ReservationApiTest {
    private static final String PATH = "/api/v1/reservations";
    private static final Instant START = Instant.parse("2026-12-31T10:00:00Z");
    private static final SimulatedServices SERVICES = new SimulatedServices();
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    MockMvc mvc;
    @Autowired
    MutableClock clock;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    MeterRegistry metrics;

    private final UUID user = UUID.randomUUID();
    private final UUID vehicle = UUID.randomUUID();

    private record Reply(int status, JsonNode body, MockHttpServletResponse response) {
        String code() {
            return body.path("code").asText();
        }

        String reservationId() {
            return body.path("id").asText();
        }
    }

    @TestConfiguration
    static class ControlledTime {
        @Bean
        @Primary
        MutableClock controlledClock() {
            return new MutableClock(START);
        }
    }

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        TestDatabase.configure(registry);
        registry.add("reservations.fleet.url", SERVICES::url);
        registry.add("reservations.identity.url", SERVICES::url);
        registry.add("reservations.identity.client-secret", () -> SimulatedServices.CLIENT_SECRET);
    }

    @BeforeEach
    void startClean() {
        jdbc.execute("TRUNCATE reservations CASCADE");
        SERVICES.reset();
        clock.set(START);
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    @Test
    void reservesConfirmsAndCancels() throws Exception {
        UUID key = UUID.randomUUID();
        Reply created = reserve(user, vehicle, key);
        String location = PATH + "/" + created.reservationId();

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.response().getHeader("Location")).isEqualTo(location);
        assertThat(created.body()).isEqualTo(JSON.createObjectNode().put("id", created.reservationId())
                .put("vehicleId", vehicle.toString()).put("status", "PENDING").put("vehicleAssigned", true)
                .putNull("cancellationReason").put("createdAt", "2026-12-31T10:00:00Z")
                .put("expiresAt", "2026-12-31T10:15:00Z"));
        Reply repeated = reserve(user, vehicle, key);
        assertThat(repeated.status()).isEqualTo(200);
        assertThat(repeated.body()).isEqualTo(created.body());
        assertThat(send(user, get(location)).body()).isEqualTo(created.body());

        Reply confirmed = send(user, post(location + "/confirm"));
        assertThat(confirmed.body().path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(send(user, post(location + "/confirm")).body()).isEqualTo(confirmed.body());
        Reply cancelled = send(user, post(location + "/cancel"));
        assertThat(cancelled.status()).isEqualTo(200);
        assertThat(cancelled.body().path("cancellationReason").asText()).isEqualTo("USER_REQUESTED");
        assertThat(cancelled.body().path("vehicleAssigned").asBoolean()).isFalse();
        assertProblem(send(user, post(location + "/confirm")), 409, "INVALID_TRANSITION");
    }

    @Test
    void theActiveReservationIsTheOwnOneAndOnlyUntilItExpires() throws Exception {
        assertProblem(send(user, get(PATH + "/active")), 404, "NO_ACTIVE_RESERVATION");
        Reply created = reserve(user, vehicle, UUID.randomUUID());

        assertThat(send(user, get(PATH + "/active")).body()).isEqualTo(created.body());
        assertProblem(send(UUID.randomUUID(), get(PATH + "/active")), 404, "NO_ACTIVE_RESERVATION");
        send(user, post(PATH + "/" + created.reservationId() + "/confirm"));
        assertThat(send(user, get(PATH + "/active")).body().path("status").asText()).isEqualTo("CONFIRMED");

        clock.advance(Duration.ofMinutes(15));
        assertProblem(send(user, get(PATH + "/active")), 404, "NO_ACTIVE_RESERVATION");
        // Nadie la ha caducado todavía en la base, pero el usuario ya la ve caducada.
        Reply due = send(user, get(PATH + "/" + created.reservationId()));
        assertThat(due.body().path("status").asText()).isEqualTo("EXPIRED");
        assertThat(due.body().path("vehicleAssigned").asBoolean()).isFalse();
    }

    @Test
    void confirmingLateIsRejected() throws Exception {
        String reservation = PATH + "/" + reserve(user, vehicle, UUID.randomUUID()).reservationId();
        clock.advance(Duration.ofMinutes(15));

        assertProblem(send(user, post(reservation + "/confirm")), 409, "RESERVATION_EXPIRED");
        assertProblem(send(user, post(reservation + "/cancel")), 409, "RESERVATION_EXPIRED");
    }

    @Test
    void aReservationOfAnotherUserLooksLikeAMissingOne() throws Exception {
        String foreign = PATH + "/" + reserve(UUID.randomUUID(), vehicle, UUID.randomUUID()).reservationId();

        for (String reservation : new String[]{foreign, PATH + "/" + UUID.randomUUID()}) {
            assertProblem(send(user, get(reservation)), 404, "RESERVATION_NOT_FOUND");
            assertProblem(send(user, post(reservation + "/confirm")), 404, "RESERVATION_NOT_FOUND");
            assertProblem(send(user, post(reservation + "/cancel")), 404, "RESERVATION_NOT_FOUND");
        }
    }

    @Test
    void theUserInTheBodyIsIgnored() throws Exception {
        UUID victim = UUID.randomUUID();
        Reply created = send(user, creation(UUID.randomUUID().toString(),
                "{\"vehicleId\":\"" + vehicle + "\",\"userId\":\"" + victim + "\"}"));

        assertThat(created.status()).isEqualTo(201);
        assertThat(send(victim, get(PATH + "/active")).status()).isEqualTo(404);
        assertThat(send(user, get(PATH + "/active")).status()).isEqualTo(200);
    }

    @Test
    void explainsWhyItCannotReserve() throws Exception {
        UUID key = UUID.randomUUID();
        reserve(user, vehicle, key);
        assertProblem(reserve(user, UUID.randomUUID(), key), 409, "IDEMPOTENCY_KEY_REUSED");
        assertProblem(reserve(user, UUID.randomUUID(), UUID.randomUUID()), 409, "ACTIVE_RESERVATION_EXISTS");
        assertProblem(reserve(UUID.randomUUID(), vehicle, UUID.randomUUID()), 409, "VEHICLE_UNAVAILABLE");

        UUID taken = UUID.randomUUID();
        SERVICES.vehicleTakenByAnotherOperation(taken);
        assertProblem(reserve(UUID.randomUUID(), taken, UUID.randomUUID()), 409, "VEHICLE_UNAVAILABLE");
        UUID unknown = UUID.randomUUID();
        SERVICES.vehicleDoesNotExist(unknown);
        assertProblem(reserve(UUID.randomUUID(), unknown, UUID.randomUUID()), 404, "VEHICLE_NOT_FOUND");
    }

    @Test
    void whenFleetDoesNotAnswerTheReservationIsAccepted() throws Exception {
        SERVICES.nextAnswers(503);

        Reply accepted = reserve(user, vehicle, UUID.randomUUID());

        String location = PATH + "/" + accepted.reservationId();
        assertThat(accepted.status()).isEqualTo(202);
        assertThat(accepted.response().getHeader("Location")).isEqualTo(location);
        assertThat(accepted.body().path("vehicleAssigned").asBoolean()).isFalse();
        assertProblem(send(user, post(location + "/confirm")), 409, "ASSIGNMENT_PENDING");
    }

    @Test
    void anUnexpectedAnswerFromFleetIsNotConclusiveForTheUser() throws Exception {
        SERVICES.nextAnswers(403);

        Reply accepted = reserve(user, vehicle, UUID.randomUUID());

        assertThat(accepted.status()).isEqualTo(202);
        assertThat(accepted.body().path("cancellationReason").asText()).isEqualTo("FLEET_UNAVAILABLE");
    }

    @Test
    void withoutAValidTokenItAnswers401BeforeLookingAtTheRequest() throws Exception {
        Map<String, String> tokens = new java.util.HashMap<>(TestTokens.withOneWrongClaim(user));
        tokens.put("caducado", TestTokens.expiredFor(user));
        tokens.put("otra firma", TestTokens.signedWithAnotherKey(user));
        for (Map.Entry<String, String> token : tokens.entrySet()) {
            Reply reply = perform(get(PATH + "/active").header("Authorization", "Bearer " + token.getValue()));
            assertProblem(reply, 401, "UNAUTHORIZED");
        }
        String reservation = PATH + "/no-es-uuid";
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{get(PATH + "/active"),
                get(reservation), post(reservation + "/confirm"), post(reservation + "/cancel"), creation(null, "{")}) {
            Reply reply = perform(request);
            assertProblem(reply, 401, "UNAUTHORIZED");
            assertThat(reply.response().getHeader("WWW-Authenticate")).isEqualTo("Bearer");
        }
    }

    @Test
    void malformedRequestsAnswer400() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = "{\"vehicleId\":\"" + vehicle + "\"}";
        assertProblem(send(user, creation(null, body)), 400, "BAD_REQUEST");
        assertProblem(send(user, creation("1-1-1-1-1", body)), 400, "BAD_REQUEST");
        for (String malformed : new String[]{"", "{", "{}", "[]", "{\"vehicleId\":null}", "{\"vehicleId\":\"BIKE-001\"}"}) {
            assertProblem(send(user, creation(key, malformed)), 400, "BAD_REQUEST");
        }
        assertProblem(send(user, get(PATH + "/no-es-uuid")), 400, "BAD_REQUEST");
        assertThat(SERVICES.calls()).isEmpty();
    }

    @Test
    void otherErrorsAreAlsoProblems() throws Exception {
        Reply wrongMethod = perform(get(PATH));
        assertThat(wrongMethod.status()).isEqualTo(405);
        assertThat(wrongMethod.code()).isEqualTo("METHOD_NOT_ALLOWED");
        Reply unknownPath = perform(get("/reservations/" + UUID.randomUUID()));
        assertThat(unknownPath.status()).isEqualTo(404);
        assertThat(unknownPath.code()).isEqualTo("NOT_FOUND");
        Reply expiry = perform(post("/api/v1/internal/reservations/expire-timed-out"));
        assertThat(expiry.status()).isEqualTo(501);
        assertThat(expiry.response().getContentType()).isEqualTo("application/problem+json");
    }

    @Test
    void theCorrelationIdReachesTheEventAndTheResponse() throws Exception {
        String id = UUID.randomUUID().toString();
        Reply created = send(user, creation(UUID.randomUUID().toString(), "{\"vehicleId\":\"" + vehicle + "\"}")
                .header("X-Correlation-ID", id));

        assertThat(created.response().getHeader("X-Correlation-ID")).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT payload ->> 'correlationid' FROM reservations_outbox", String.class))
                .isEqualTo(id);
        String replaced = perform(get(PATH + "/active").header("X-Correlation-ID", "texto cualquiera")).response()
                .getHeader("X-Correlation-ID");
        assertThat(UUID.fromString(replaced)).isNotNull();
    }

    @Test
    void metricsShowWhatIsPending() throws Exception {
        double before = metrics.counter("reservations.fleet.calls", "operation", "claim", "result", "no_answer").count();
        SERVICES.nextAnswers(503);
        reserve(user, vehicle, UUID.randomUUID());
        reserve(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        assertThat(metrics.get("reservations.assignments").tag("phase", "requested").gauge().value()).isEqualTo(1);
        assertThat(metrics.get("reservations.outbox.pending").gauge().value()).isEqualTo(1);
        assertThat(metrics.get("reservations.fleet.calls").tags("operation", "claim", "result", "no_answer").counter()
                .count()).isEqualTo(before + 1);
    }

    @Test
    void logsHaveNeitherTokensNorTheUser(CapturedOutput output) throws Exception {
        Reply created = reserve(user, vehicle, UUID.randomUUID());
        send(user, post(PATH + "/" + created.reservationId() + "/cancel"));
        perform(get(PATH + "/active").header("Authorization", "Bearer " + TestTokens.expiredFor(user)));

        assertThat(output).contains("http_request method=POST path=" + PATH + " status=201")
                .doesNotContain(user.toString()).doesNotContain("eyJ").doesNotContain("token-de-prueba")
                .doesNotContain(SimulatedServices.CLIENT_SECRET).doesNotContain(TestTokens.SECRET);
    }

    private Reply reserve(UUID userId, UUID vehicleId, UUID key) throws Exception {
        return send(userId, creation(key.toString(), "{\"vehicleId\":\"" + vehicleId + "\"}"));
    }

    private static MockHttpServletRequestBuilder creation(String key, String body) {
        var request = post(PATH).contentType(MediaType.APPLICATION_JSON).content(body);
        return key == null ? request : request.header("Idempotency-Key", key);
    }

    /** Petición autenticada. La respuesta debe estar en el contrato. */
    private Reply send(UUID userId, MockHttpServletRequestBuilder request) throws Exception {
        Reply reply = perform(request.header("Authorization", "Bearer " + TestTokens.validFor(userId)));
        checkContract(reply);
        return reply;
    }

    private Reply perform(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse[] response = new MockHttpServletResponse[1];
        String[] sent = new String[2];
        mvc.perform(request).andDo(result -> {
            response[0] = result.getResponse();
            sent[0] = result.getRequest().getMethod();
            sent[1] = result.getRequest().getRequestURI();
        });
        lastRequest = sent;
        String body = response[0].getContentAsString(StandardCharsets.UTF_8);
        return new Reply(response[0].getStatus(), JSON.readTree(body), response[0]);
    }

    private String[] lastRequest;

    private void checkContract(Reply reply) {
        String mediaType = reply.response().getContentType();
        OpenApiContract.RESERVATIONS.checkResponse(lastRequest[0], lastRequest[1], reply.status(), mediaType,
                reply.body().toString());
    }

    private void assertProblem(Reply reply, int status, String code) {
        assertThat(reply.status()).isEqualTo(status);
        assertThat(reply.code()).isEqualTo(code);
        assertThat(reply.response().getContentType()).isEqualTo("application/problem+json");
        checkContract(reply);
    }
}
