package com.urbanmove.reservations.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Servidor HTTP que hace de Flota v3 y de Identidad. Se comporta como dice el contrato de Flota salvo cuando la prueba
 * pide un fallo, y anota cada petición con su respuesta para compararlas con el OpenAPI.
 */
public final class SimulatedServices implements AutoCloseable {
    public static final String CLIENT_ID = "reservations";
    public static final String CLIENT_SECRET = "secreto-de-prueba";
    private static final String ASSIGNMENTS = "/api/v3/fleet/assignments/";
    private static final ObjectMapper JSON = new ObjectMapper();

    /** @param status -1 si no se llegó a responder */
    public record Call(String method, String path, Map<String, String> headers, String body, int status, String etag,
                String responseBody) {
        public boolean isToken() {
            return path.equals("/auth/token");
        }

        public boolean isClaim() {
            return method.equals("PUT") && !isRelease();
        }

        public boolean isRelease() {
            return path.endsWith("/release");
        }

        public UUID operationId() {
            return UUID.fromString(path.substring(ASSIGNMENTS.length()).replace("/release", ""));
        }
    }

    /** Lo que ocurre con la siguiente petición a Flota en lugar de lo normal. */
    private record Fault(boolean processed, int status, Runnable before, Runnable after, boolean lost) {
    }

    private record Answer(int status, String etag, String body) {
    }

    private static final class Assignment {
        private final UUID vehicleId;
        private int controlVersion;
        private String releasedWith;

        private Assignment(UUID vehicleId) {
            this.vehicleId = vehicleId;
        }
    }

    private final HttpServer server;
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final Map<UUID, Assignment> assignments = new HashMap<>();
    private final Set<UUID> unknownVehicles = ConcurrentHashMap.newKeySet();
    private final Set<String> validTokens = ConcurrentHashMap.newKeySet();
    private final Queue<Fault> faults = new ConcurrentLinkedQueue<>();
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private volatile int permanentStatus;
    private volatile Answer tokenAnswer;

    public SimulatedServices() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        server.setExecutor(threads);
        server.createContext("/", this::handle);
        server.start();
    }

    public String url() {
        return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    /** Los tokens ya emitidos siguen valiendo, porque el servicio los conserva entre pruebas. */
    public void reset() {
        synchronized (assignments) {
            assignments.clear();
        }
        unknownVehicles.clear();
        faults.clear();
        calls.clear();
        permanentStatus = 0;
        tokenAnswer = null;
    }

    // --- Lo que prepara la prueba ---

    /** Responde ese código sin hacer la operación. */
    public void nextAnswers(int status) {
        faults.add(new Fault(false, status, null, null, false));
    }

    /** Hace la operación y corta la conexión sin responder. */
    public void nextAnswerIsLost() {
        faults.add(new Fault(true, 0, null, null, true));
    }

    /** Hace la operación normal, con algo que ocurre antes de atenderla. */
    public void beforeNext(Runnable action) {
        faults.add(new Fault(true, 0, action, null, false));
    }

    /** Hace la operación, y algo ocurre antes de que llegue la respuesta. */
    public void beforeNextAnswerArrives(Runnable action) {
        faults.add(new Fault(true, 0, null, action, false));
    }

    /** Todas las peticiones a Flota reciben ese código, hasta que se ponga 0. */
    public void always(int status) {
        permanentStatus = status;
    }

    public void vehicleDoesNotExist(UUID vehicleId) {
        unknownVehicles.add(vehicleId);
    }

    public void vehicleTakenByAnotherOperation(UUID vehicleId) {
        synchronized (assignments) {
            assignments.put(UUID.randomUUID(), new Assignment(vehicleId));
        }
    }

    public void rejectIssuedTokens() {
        validTokens.clear();
    }

    public void identityAnswers(int status, String body) {
        tokenAnswer = new Answer(status, null, body);
    }

    // --- Lo que comprueba la prueba ---

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    public List<Call> fleetCalls() {
        return calls.stream().filter(call -> !call.isToken()).toList();
    }

    public List<Call> claims() {
        return fleetCalls().stream().filter(Call::isClaim).toList();
    }

    public List<Call> releases() {
        return fleetCalls().stream().filter(Call::isRelease).toList();
    }

    public long tokenRequests() {
        return calls.stream().filter(Call::isToken).count();
    }

    public boolean isVehicleTaken(UUID vehicleId) {
        synchronized (assignments) {
            return isTaken(vehicleId);
        }
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }

    // --- Servidor ---

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        exchange.getRequestHeaders().forEach((name, values) -> headers.put(name, String.join(",", values)));

        Fault fault = path.startsWith(ASSIGNMENTS) ? faults.poll() : null;
        if (fault != null && fault.before() != null) {
            fault.before().run();
        }
        Answer answer = path.equals("/auth/token") ? token(headers)
                : permanentStatus != 0 ? problem(permanentStatus)
                : fault != null && !fault.processed() ? problem(fault.status())
                : fleet(method, path, headers, body);
        if (fault != null && fault.after() != null) {
            fault.after().run();
        }
        boolean lost = fault != null && fault.lost();
        calls.add(new Call(method, path, headers, body, lost ? -1 : answer.status(), answer.etag(), answer.body()));
        if (!lost) {
            respond(exchange, answer);
        }
        exchange.close();
    }

    private static void respond(HttpExchange exchange, Answer answer) throws IOException {
        byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type",
                answer.status() < 300 ? "application/json" : "application/problem+json");
        if (answer.etag() != null) {
            exchange.getResponseHeaders().set("ETag", answer.etag());
        }
        exchange.sendResponseHeaders(answer.status(), bytes.length == 0 ? -1 : bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private Answer token(Map<String, String> headers) {
        if (tokenAnswer != null) {
            return tokenAnswer;
        }
        String credentials = Base64.getEncoder()
                .encodeToString((CLIENT_ID + ":" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8));
        if (!("Basic " + credentials).equals(headers.get("Authorization"))) {
            return problem(401);
        }
        String token = "token-de-prueba-" + UUID.randomUUID();
        validTokens.add(token);
        return new Answer(200, null, JSON.createObjectNode().put("access_token", token).put("token_type", "Bearer")
                .put("expires_in", 900).put("scope", "fleet.assign fleet.release fleet.handoff").toString());
    }

    private Answer fleet(String method, String path, Map<String, String> headers, String body) throws IOException {
        String authorization = headers.getOrDefault("Authorization", "");
        if (!validTokens.contains(authorization.replace("Bearer ", ""))) {
            return problem(401);
        }
        boolean release = path.endsWith("/release");
        UUID operationId = UUID.fromString(path.substring(ASSIGNMENTS.length()).replace("/release", ""));
        synchronized (assignments) {
            if (release) {
                return release(operationId, headers.get("If-Match"), headers.get("Idempotency-Key"));
            }
            return method.equals("GET") ? current(operationId)
                    : claim(operationId, UUID.fromString(JSON.readTree(body).path("vehicleId").asText()));
        }
    }

    private Answer claim(UUID operationId, UUID vehicleId) {
        Assignment existing = assignments.get(operationId);
        if (existing != null) {
            return existing.vehicleId.equals(vehicleId) ? control(200, operationId, existing) : problem(409);
        }
        if (unknownVehicles.contains(vehicleId)) {
            return problem(404);
        }
        if (isTaken(vehicleId)) {
            return problem(409);
        }
        Assignment created = new Assignment(vehicleId);
        assignments.put(operationId, created);
        return control(201, operationId, created);
    }

    private Answer current(UUID operationId) {
        Assignment existing = assignments.get(operationId);
        return existing == null ? problem(404) : control(200, operationId, existing);
    }

    private Answer release(UUID operationId, String ifMatch, String key) {
        Assignment existing = assignments.get(operationId);
        if (existing == null) {
            return problem(404);
        }
        if (ifMatch == null) {
            return problem(428);
        }
        String intent = key + ifMatch;
        if (intent.equals(existing.releasedWith)) {
            return control(200, operationId, existing);
        }
        if (!ifMatch.equals(etag(operationId, existing))) {
            return problem(412);
        }
        if (existing.releasedWith == null) {
            existing.releasedWith = intent;
            existing.controlVersion++;
        }
        return control(200, operationId, existing);
    }

    private boolean isTaken(UUID vehicleId) {
        return new ArrayList<>(assignments.values()).stream()
                .anyMatch(other -> other.vehicleId.equals(vehicleId) && other.releasedWith == null);
    }

    private static String etag(UUID operationId, Assignment assignment) {
        return "\"assignment-" + operationId + "-" + assignment.controlVersion + "\"";
    }

    private static Answer control(int status, UUID operationId, Assignment assignment) {
        ObjectNode body = JSON.createObjectNode().put("operationId", operationId.toString())
                .put("vehicleId", assignment.vehicleId.toString())
                .put("status", assignment.releasedWith == null ? "ACTIVE" : "RELEASED")
                .put("holder", "service:reservations").put("controlVersion", assignment.controlVersion);
        if (assignment.releasedWith != null) {
            body.put("releasedAt", "2026-12-31T10:00:00Z");
        }
        return new Answer(status, etag(operationId, assignment), body.toString());
    }

    private static Answer problem(int status) {
        return new Answer(status, null, JSON.createObjectNode().put("type", "about:blank").put("title", "Error")
                .put("status", status).put("detail", "Respuesta simulada").toString());
    }
}
