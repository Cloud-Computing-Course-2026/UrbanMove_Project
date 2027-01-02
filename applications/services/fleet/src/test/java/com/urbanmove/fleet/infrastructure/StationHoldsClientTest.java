package com.urbanmove.fleet.infrastructure;

import com.sun.net.httpserver.HttpServer;
import com.urbanmove.fleet.application.StationHolds.Hold;
import com.urbanmove.fleet.domain.Fleet.Failure;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;

class StationHoldsClientTest {
    private static final String TOKEN = """
            {"access_token":"sample","token_type":"Bearer","expires_in":900,"scope":"stations.relocation.manage"}
            """;
    private record Reply(int status, String body) {}
    private record Call(String path, String auth, String body) {}
    private final ConcurrentLinkedQueue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Call> calls = new ConcurrentLinkedQueue<>();
    private final Hold hold = new Hold(randomUUID(), randomUUID(), randomUUID(), randomUUID(), randomUUID());
    private HttpServer server;
    private StationHoldsClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.add(new Call(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                var reply = replies.remove();
                exchange.getResponseHeaders().set("Content-Type",
                        reply.status() < 400 ? "application/json" : "application/problem+json");
                byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new StationHoldsClient("test-only", url, url);
        replies.add(new Reply(200, TOKEN));
    }

    @AfterEach
    void stop() { server.stop(0); }

    private String receipt(UUID id, boolean held) {
        return receipt(id, held ? "PREPARE" : "ABORT_PREPARATION", hold.originStationId(), held);
    }

    private String receipt(UUID id, String action, UUID station, boolean held) {
        return """
                {"action":"%s","orderId":"%s","vehicleId":"%s","originStationId":"%s","destinationStationId":"%s",
                 "stationId":"%s","evidenceId":"%s","preparationId":"%s","stationVersion":1,"destinationVersion":2,
                 "destinationHeld":%s,"observedAt":"2026-01-01T10:00:00Z","issuedAt":"2026-01-01T10:01:00Z"}
                """.formatted(action, hold.orderId(), hold.vehicleId(), hold.originStationId(),
                hold.destinationStationId(), station, id, hold.evidenceId(), held);
    }

    private Reply current(String receipt) {
        return new Reply(200, "{\"current\":true,\"receipt\":" + receipt + "}");
    }

    @Test
    void startRechecksTheCurrentPreparationWithoutWriting() {
        String proof = receipt(hold.evidenceId(), true);
        replies.add(current(proof));
        client.verify(hold);
        calls.remove();
        var call = calls.remove();
        assertThat(call.path()).endsWith("/evidence/" + hold.evidenceId());
        assertThat(call.body()).isEmpty();
        replies.add(current(proof.replace(hold.vehicleId().toString(), randomUUID().toString())));
        assertThatThrownBy(() -> client.verify(hold)).isInstanceOfSatisfying(Failure.class,
                failure -> assertThat(failure.code()).isEqualTo("STATIONS_UNAVAILABLE"));
    }

    @ParameterizedTest
    @CsvSource({"AUTHORIZE_DEPARTURE,true,true", "STOP_DEPARTURE,true,true", "STOP_DEPARTURE,false,false",
            "SETTLE_ORIGIN,true,false", "SETTLE_DESTINATION,false,false",
            "SETTLE_OBSERVED,true,false", "SETTLE_OBSERVED,false,false"})
    void verifiesMovementAndItsReplay(String action, boolean origin, boolean held) {
        UUID intent = randomUUID();
        UUID endpoint = origin ? hold.originStationId() : hold.destinationStationId();
        String proof = receipt(intent, action, endpoint, held);
        for (int status : new int[]{201, 200}) {
            replies.add(new Reply(status, proof));
            replies.add(current(proof));
            assertThat(client.move(hold, intent, action)).isEqualTo(endpoint);
        }
        calls.remove();
        var put = calls.remove();
        assertThat(put.path()).endsWith("/intents/" + intent);
        assertThat(put.body()).contains(action, "\"preparationId\":\"" + hold.evidenceId() + "\"");
        var get = calls.remove();
        assertThat(get.path()).endsWith("/evidence/" + intent);
        assertThat(calls).containsExactly(put, get);
    }

    @ParameterizedTest
    @CsvSource({"409,CONFLICT", "422,INVALID_CONTENT", "503,STATIONS_UNAVAILABLE", "404,STATIONS_UNAVAILABLE"})
    void classifiesStationRefusals(int status, String code) {
        replies.add(new Reply(status, "{\"status\":" + status + "}"));
        assertThatThrownBy(() -> client.move(hold, randomUUID(), "SETTLE_ORIGIN"))
                .isInstanceOfSatisfying(Failure.class, failure -> assertThat(failure.code()).isEqualTo(code));
    }

    @ParameterizedTest
    @CsvSource({"endpoint,INVALID_CONTENT", "stale,STATIONS_UNAVAILABLE", "wrongHold,STATIONS_UNAVAILABLE",
            "held,STATIONS_UNAVAILABLE", "superseded,STATIONS_UNAVAILABLE"})
    void rejectsUnverifiedClosure(String scenario, String code) {
        UUID id = randomUUID();
        String proof = receipt(id, "SETTLE_DESTINATION",
                scenario.equals("endpoint") ? hold.originStationId() : hold.destinationStationId(),
                scenario.equals("held"));
        if (scenario.equals("wrongHold")) proof = proof.replace(hold.evidenceId().toString(), randomUUID().toString());
        replies.add(new Reply(201, proof));
        replies.add(switch (scenario) {
            case "stale" -> new Reply(200, "{\"current\":false,\"receipt\":" + proof + "}");
            case "superseded" -> current(proof.replace(id.toString(), randomUUID().toString()));
            default -> current(proof);
        });
        assertThatThrownBy(() -> client.move(hold, id, "SETTLE_DESTINATION"))
                .isInstanceOfSatisfying(Failure.class, failure -> assertThat(failure.code()).isEqualTo(code));
    }

    @Test
    void refreshesOnceVerifiesCurrentProofAndUsesSeparateAbortId() {
        String proof = receipt(hold.evidenceId(), true);
        UUID abort = randomUUID();
        replies.add(new Reply(401, "{}"));
        replies.add(new Reply(200, TOKEN));
        replies.add(new Reply(200, proof));
        replies.add(new Reply(200, "{\"current\":true,\"receipt\":" + proof + "}"));
        replies.add(new Reply(201, receipt(abort, false)));
        client.prepare(hold);
        client.abort(hold, abort);
        var grant = calls.remove();
        assertThat(grant.auth()).isEqualTo("Basic " + Base64.getEncoder().encodeToString(
                "fleet_relocation:test-only".getBytes(StandardCharsets.UTF_8)));
        var first = calls.remove();
        assertThat(first.auth()).isEqualTo("Bearer sample");
        assertThat(calls.remove()).isEqualTo(grant);
        assertThat(calls.remove()).isEqualTo(first);
        assertThat(calls.remove().path()).endsWith("/evidence/" + hold.evidenceId());
        var compensation = calls.remove();
        assertThat(compensation.path()).endsWith("/intents/" + abort);
        assertThat(compensation.body()).contains("ABORT_PREPARATION", hold.evidenceId().toString());
        assertThat(calls).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"expired", "wrongVehicle", "missing", "unknown"})
    void unverifiableOutcomeCannotAuthorizeAnAssignment(String scenario) {
        String proof = receipt(hold.evidenceId(), true);
        replies.add(new Reply(201, proof));
        replies.add(switch (scenario) {
            case "expired" -> new Reply(200, "{\"current\":false,\"receipt\":" + proof + "}");
            case "wrongVehicle" -> new Reply(200, "{\"current\":true,\"receipt\":"
                    + proof.replace(hold.vehicleId().toString(), randomUUID().toString()) + "}");
            case "missing" -> new Reply(404, "{\"status\":404}");
            default -> new Reply(503, "{}");
        });
        assertThatThrownBy(() -> client.prepare(hold)).isInstanceOfSatisfying(Failure.class,
                failure -> assertThat(failure.code()).isEqualTo("STATIONS_UNAVAILABLE"));
        assertThat(replies).isEmpty();
    }

    @Test
    void refusesToSendIdentityCredentialsToStationsOnGrantMismatch() {
        replies.clear();
        replies.add(new Reply(200, TOKEN.replace("stations.relocation.manage", "fleet.relocation.propose")));
        assertThatThrownBy(() -> client.prepare(hold)).isInstanceOf(Failure.class);
        assertThat(calls).hasSize(1);
        assertThat(calls.remove().path()).isEqualTo("/auth/token");
    }
}
