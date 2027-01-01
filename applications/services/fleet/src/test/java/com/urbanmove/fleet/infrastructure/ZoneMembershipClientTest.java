package com.urbanmove.fleet.infrastructure;

import static org.assertj.core.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import com.urbanmove.fleet.domain.Fleet.Failure;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ZoneMembershipClientTest {
    private static final String GRANT = """
            {"access_token":"test-token","token_type":"Bearer","expires_in":900,"scope":"geolocation.membership.read"}
            """;
    private static final String EMPTY = "{\"vehicleIds\":[]}";
    private record Reply(int status, String body) {}
    private record Call(String path, String auth, String body) {}
    private final ConcurrentLinkedQueue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Call> calls = new ConcurrentLinkedQueue<>();
    private final UUID zone = UUID.randomUUID();
    private HttpServer server;
    private ZoneMembershipClient client;
    private String url;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.add(new Call(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                Reply reply = replies.poll();
                if (reply == null) reply = new Reply(400, "{}");
                exchange.getResponseHeaders().set("Content-Type",
                        reply.status() == 200 ? "application/json" : "application/problem+json");
                byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new ZoneMembershipClient("test-secret", url, url);
    }

    @AfterEach
    void stop() { server.stop(0); }

    private long deadline() { return System.nanoTime() + Duration.ofSeconds(5).toNanos(); }

    private void fails(String code) {
        assertThatThrownBy(() -> client.members(zone, List.of(), deadline()))
                .isInstanceOfSatisfying(Failure.class, failure -> assertThat(failure.code()).isEqualTo(code));
    }

    @Test
    void usesFleetCredentialsAndReusesTokenButNeverResults() {
        UUID id = UUID.randomUUID();
        String batch = "{\"vehicleIds\":[\"" + id + "\"]}";
        replies.add(new Reply(200, GRANT));
        replies.add(new Reply(200, batch));
        replies.add(new Reply(200, EMPTY));
        assertThat(client.members(zone, List.of(id), deadline())).containsExactly(id);
        assertThat(client.members(zone, List.of(id), deadline())).isEmpty();
        var membership = new Call("/api/v1/geolocation/zones/" + zone + "/vehicle-membership", "Bearer test-token", batch);
        String basic = Base64.getEncoder().encodeToString("fleet:test-secret".getBytes(StandardCharsets.UTF_8));
        assertThat(calls).containsExactly(new Call("/auth/token", "Basic " + basic, "grant_type=client_credentials"),
                membership, membership);
    }

    @Test
    void distinguishesZoneAbsenceFromAnUnexpected404() {
        replies.add(new Reply(200, GRANT));
        replies.add(new Reply(404, """
                {"type":"about:blank","status":404,"title":"Not Found","detail":"Zone is inactive"}
                """));
        replies.add(new Reply(404, "{}"));
        fails("ZONE_NOT_FOUND");
        fails("ZONE_UNAVAILABLE");
        assertThat(calls).hasSize(3);
    }

    @Test
    void retriesTransientFailureOnceButDoesNotRetryRejectedCredentials() {
        replies.add(new Reply(200, GRANT));
        replies.add(new Reply(503, "{}"));
        replies.add(new Reply(200, EMPTY));
        assertThat(client.members(zone, List.of(), deadline())).isEmpty();
        replies.add(new Reply(401, "{}"));
        fails("ZONE_UNAVAILABLE");
        assertThat(calls).hasSize(4);
        replies.add(new Reply(403, "{}"));
        fails("ZONE_UNAVAILABLE");
        assertThat(calls).hasSize(5);
        assertThat(List.copyOf(calls).get(4).path()).isEqualTo("/auth/token");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "bad", "{\"vehicleIds\":[\"bad\"]}", "{\"vehicleIds\":[],\"other\":1}"})
    void rejectsMalformedMembership(String body) {
        replies.add(new Reply(200, GRANT));
        replies.add(new Reply(200, body));
        fails("ZONE_UNAVAILABLE");
        assertThat(calls).hasSize(2);
    }

    @Test
    void refusesWrongGrantOrMissingConfigurationAndHonoursExpiredDeadline() {
        assertThatThrownBy(() -> client.members(zone, List.of(), System.nanoTime())).isInstanceOf(Failure.class);
        replies.add(new Reply(200, GRANT.replace("geolocation.membership.read", "fleet.read")));
        fails("ZONE_UNAVAILABLE");
        client = new ZoneMembershipClient("", url, url);
        fails("ZONE_UNAVAILABLE");
        assertThat(calls).hasSize(1);
    }
}
