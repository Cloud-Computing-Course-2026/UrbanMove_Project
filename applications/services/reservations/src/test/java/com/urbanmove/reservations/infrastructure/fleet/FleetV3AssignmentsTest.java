package com.urbanmove.reservations.infrastructure.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.reservations.application.FleetAnswer;
import com.urbanmove.reservations.application.FleetAnswer.Kind;
import com.urbanmove.reservations.support.MutableClock;
import com.urbanmove.reservations.support.OpenApiContract;
import com.urbanmove.reservations.support.SimulatedServices;
import com.urbanmove.reservations.support.SimulatedServices.Call;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Traducción entre Flota v3 y el puerto, y token de servicio. Cada llamada se compara con el OpenAPI. */
@ExtendWith(OutputCaptureExtension.class)
class FleetV3AssignmentsTest {
    private static final Duration GENEROUS = Duration.ofSeconds(5);
    private static final String SOME_TAG = "\"assignment-" + UUID.randomUUID() + "-0\"";

    private final SimulatedServices services = new SimulatedServices();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
    private final FleetV3Assignments fleet = client(services.url(), SimulatedServices.CLIENT_SECRET, GENEROUS);
    private final UUID operationId = UUID.randomUUID();
    private final UUID vehicleId = UUID.randomUUID();

    @AfterEach
    void everyCallFollowsTheContract() {
        services.close();
        OpenApiContract.checkAll(services.calls());
    }

    @Test
    void claimsFindsAndReleasesWithTheSameTag() {
        FleetAnswer assigned = fleet.claim(operationId, vehicleId);

        assertThat(assigned.kind()).isEqualTo(Kind.ASSIGNED);
        assertThat(fleet.claim(operationId, vehicleId)).isEqualTo(assigned);
        assertThat(fleet.find(operationId)).isEqualTo(assigned);
        UUID key = UUID.randomUUID();
        assertThat(fleet.release(operationId, assigned.controlTag(), key).kind()).isEqualTo(Kind.RELEASED);
        assertThat(fleet.release(operationId, assigned.controlTag(), key).kind()).isEqualTo(Kind.RELEASED);

        assertThat(services.claims()).extracting(Call::status).containsExactly(201, 200);
        assertThat(services.releases()).allSatisfy(release -> {
            assertThat(release.headers()).containsEntry("If-Match", assigned.controlTag())
                    .containsEntry("Idempotency-Key", key.toString());
        });
        assertThat(fleet.find(operationId).kind()).isEqualTo(Kind.RELEASED);
    }

    @ParameterizedTest
    @CsvSource({"400,UNEXPECTED", "403,UNEXPECTED", "404,NOT_FOUND", "409,VEHICLE_UNAVAILABLE", "503,NO_ANSWER"})
    void translatesTheAnswerToAClaim(int status, Kind expected) {
        services.nextAnswers(status);
        assertThat(fleet.claim(operationId, vehicleId).kind()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"400,UNEXPECTED", "403,UNEXPECTED", "404,NOT_FOUND", "503,NO_ANSWER"})
    void translatesTheAnswerToAQuery(int status, Kind expected) {
        services.nextAnswers(status);
        assertThat(fleet.find(operationId).kind()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"400,UNEXPECTED", "403,UNEXPECTED", "404,NOT_FOUND", "409,UNEXPECTED", "412,UNEXPECTED",
            "428,UNEXPECTED", "503,NO_ANSWER"})
    void translatesTheAnswerToARelease(int status, Kind expected) {
        services.nextAnswers(status);
        assertThat(fleet.release(operationId, SOME_TAG, UUID.randomUUID()).kind()).isEqualTo(expected);
    }

    @Test
    void aLostAnswerIsNotAFailureOfTheOperation() {
        services.nextAnswerIsLost();

        assertThat(fleet.claim(operationId, vehicleId).kind()).isEqualTo(Kind.NO_ANSWER);
        assertThat(services.isVehicleTaken(vehicleId)).isTrue();
        assertThat(fleet.claim(operationId, vehicleId).kind()).isEqualTo(Kind.ASSIGNED);
    }

    @Test
    void doesNotWaitForeverForASlowAnswer() {
        FleetV3Assignments impatient = client(services.url(), SimulatedServices.CLIENT_SECRET, Duration.ofMillis(400));
        assertThat(impatient.find(operationId).kind()).isEqualTo(Kind.NOT_FOUND); // Deja el token en memoria.
        CountDownLatch answered = new CountDownLatch(1);
        CountDownLatch handled = new CountDownLatch(1);
        services.beforeNextAnswerArrives(() -> {
            await(answered);
            handled.countDown();
        });

        assertThat(impatient.claim(operationId, vehicleId).kind()).isEqualTo(Kind.NO_ANSWER);
        answered.countDown();
        await(handled);
    }

    @Test
    void withoutConnectionThereIsNoAnswer() throws Exception {
        int freePort;
        try (ServerSocket socket = new ServerSocket(0)) {
            freePort = socket.getLocalPort();
        }
        ServiceTokens tokens = tokens(services.url(), SimulatedServices.CLIENT_SECRET, GENEROUS);
        var disconnected = new FleetV3Assignments(http(GENEROUS), tokens, new ObjectMapper(), "http://127.0.0.1:" + freePort);

        assertThat(disconnected.claim(operationId, vehicleId).kind()).isEqualTo(Kind.NO_ANSWER);
    }

    @Test
    void theTokenIsReusedUntilShortlyBeforeItExpires() {
        fleet.find(operationId);
        clock.advance(Duration.ofSeconds(839));
        fleet.find(operationId);
        assertThat(services.tokenRequests()).isEqualTo(1);

        clock.advance(Duration.ofSeconds(1)); // Faltan 60 s para que caduque.
        fleet.find(operationId);
        assertThat(services.tokenRequests()).isEqualTo(2);
    }

    @Test
    void aRejectedTokenIsRenewedOnce() {
        fleet.find(operationId);
        services.rejectIssuedTokens();

        assertThat(fleet.claim(operationId, vehicleId).kind()).isEqualTo(Kind.ASSIGNED);
        assertThat(services.claims()).extracting(Call::status).containsExactly(401, 201);
        assertThat(services.tokenRequests()).isEqualTo(2);
    }

    @Test
    void ifTheNewTokenIsAlsoRejectedItIsTreatedAsNoAnswer() {
        services.nextAnswers(401);
        services.nextAnswers(401);

        assertThat(fleet.claim(operationId, vehicleId).kind()).isEqualTo(Kind.NO_ANSWER);
        assertThat(services.claims()).hasSize(2);
    }

    @Test
    void wrongCredentialsDoNotReachFleet() {
        FleetV3Assignments wrong = client(services.url(), "otro-secreto", GENEROUS);

        assertThat(wrong.claim(operationId, vehicleId).kind()).isEqualTo(Kind.NO_ANSWER);
        assertThat(services.fleetCalls()).isEmpty();
    }

    @Test
    void withoutConfigurationItAnswersInsteadOfFailing() {
        assertThat(client("", "", GENEROUS).claim(operationId, vehicleId).kind()).isEqualTo(Kind.NO_ANSWER);
        assertThat(client(services.url(), "", GENEROUS).claim(operationId, vehicleId).kind()).isEqualTo(Kind.NO_ANSWER);
        assertThat(services.calls()).isEmpty();
    }

    @Test
    void neitherTheTokenNorTheSecretAreLogged(CapturedOutput output) {
        fleet.find(operationId);
        for (int status : new int[]{400, 401, 403, 503}) {
            services.nextAnswers(status);
            fleet.claim(operationId, vehicleId);
        }
        services.rejectIssuedTokens();
        services.nextAnswerIsLost();
        fleet.claim(operationId, vehicleId);
        client(services.url(), "otro-secreto", GENEROUS).claim(operationId, vehicleId);

        assertThat(output).contains("HTTP 403").contains("Identidad responde 401")
                .doesNotContain("token-de-prueba").doesNotContain(SimulatedServices.CLIENT_SECRET)
                .doesNotContain("otro-secreto").doesNotContain("Bearer ").doesNotContain("Basic ");
    }

    private FleetV3Assignments client(String url, String secret, Duration responseTimeout) {
        return new FleetV3Assignments(http(responseTimeout), tokens(url, secret, responseTimeout), new ObjectMapper(), url);
    }

    private ServiceTokens tokens(String url, String secret, Duration responseTimeout) {
        return new ServiceTokens(http(responseTimeout), new ObjectMapper(), clock, url, SimulatedServices.CLIENT_ID, secret);
    }

    private static HttpCalls http(Duration responseTimeout) {
        return new HttpCalls(Duration.ofSeconds(1), responseTimeout);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupted) {
            throw new IllegalStateException(interrupted);
        }
    }
}
