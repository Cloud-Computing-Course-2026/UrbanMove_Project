package com.urbanmove.fleet;

import static java.util.UUID.randomUUID;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.urbanmove.fleet.application.*;
import com.urbanmove.fleet.domain.Fleet;
import org.springframework.boot.test.mock.mockito.MockBean;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "FLEET_TEST_DB_URL", matches = ".+")
class RelocationProposalTest {
    private static final String SECRET = randomUUID().toString();
    private static final String PATH = "/api/v3/fleet/relocation-proposals";
    private static final String PROPOSE = "fleet.relocation.propose";
    private static final String READ = "fleet.relocate";
    private static final String ORIGIN = "00000000-0000-4000-8000-000000000003";
    private static final String DESTINATION = "00000000-0000-4000-8000-000000000004";
    private static final String DEMAND = """
            {"demandWindowId":"24f38e05-9b93-5c27-a1c3-2eccfc61b729",
             "originStationId":"%s","destinationStationId":"%s","vehicleType":"BICYCLE"}
            """.formatted(ORIGIN, DESTINATION).strip();
    private final UUID id = UUID.fromString("c15b9e96-9751-5dd1-a4bd-880a5c53ffdc");
    private final String producer = token("relocation_proposal", "service", PROPOSE, null);
    private final UUID operator = randomUUID();
    private final UUID vehicle = randomUUID();
    private final UUID evidence = randomUUID();
    private final String admin = token(operator.toString(), "user", READ, "ADMIN");

    @MockBean StationHolds stations;
    @Autowired FleetOperations fleet;
    @Autowired RelocationDecisions decisions;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        FleetIntegrationTest.database(registry);
        registry.add("fleet.api-version", () -> "v3");
        registry.add("JWT_SECRET", () -> SECRET);
    }

    @BeforeEach
    void clean() {
        db.execute("TRUNCATE relocation_proposals CASCADE");
    }

    @Test
    void submissionIsIdempotentByProposalIdAndUniqueByDemandKey() throws Exception {
        var first = mvc.perform(submit(id, DEMAND)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.proposalId").value(id.toString()))
                .andExpect(jsonPath("$.state").value("PENDING"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.request.originStationId").value(ORIGIN))
                .andExpect(jsonPath("$.request.destinationStationId").value(DESTINATION))
                .andExpect(jsonPath("$.request.vehicleType").value("BICYCLE"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(submit(id, DEMAND)).andExpect(status().isOk()).andExpect(content().json(first, true));
        mvc.perform(submit(id, DEMAND.replace("BICYCLE", "SCOOTER"))).andExpect(status().isConflict());
        mvc.perform(submit(randomUUID(), DEMAND)).andExpect(status().isConflict());
        mvc.perform(read(PATH + "/" + id)).andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"proposal-" + id + "-1\""))
                .andExpect(content().json(first, true));
        mvc.perform(read(PATH + "/" + randomUUID())).andExpect(status().isNotFound());
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void concurrentSubmissionsCommitOnlyOneProposal() throws Exception {
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> send = () -> {
            start.await(10, SECONDS);
            return mvc.perform(submit(id, DEMAND)).andExpect(jsonPath("$.proposalId").value(id.toString()))
                    .andReturn().getResponse().getStatus();
        };
        try {
            var first = pool.submit(send);
            var second = pool.submit(send);
            assertThat(List.of(first.get(15, SECONDS), second.get(15, SECONDS)))
                    .containsExactlyInAnyOrder(201, 200);
            assertThat(count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void cursorIsExclusiveInPostgresUuidOrderAndNullOnTheLastFullPage() throws Exception {
        UUID earlier = UUID.fromString("00000000-0000-4000-8000-000000000001");
        mvc.perform(submit(id, DEMAND)).andExpect(status().isCreated());
        mvc.perform(submit(earlier, DEMAND.replace("BICYCLE", "SCOOTER"))).andExpect(status().isCreated());
        mvc.perform(read(PATH).param("limit", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].proposalId").value(earlier.toString()))
                .andExpect(jsonPath("$.nextAfter").value(earlier.toString()));
        mvc.perform(read(PATH).param("limit", "1").param("after", earlier.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].proposalId").value(id.toString()))
                .andExpect(jsonPath("$.nextAfter").value(nullValue()));
        mvc.perform(read(PATH).param("after", id.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.nextAfter").value(nullValue()));
    }

    @Test
    void onlyTheProposalClientCanWriteAndOnlyAnAuthorizedAdminCanRead() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(put(PATH + "/" + id).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        String demandToken = token("relocation_demand", "service", "analytics.relocation.read", null, "analytics");
        mvc.perform(put(PATH + "/" + id).header("Authorization", demandToken)
                .contentType("application/json").content(DEMAND)).andExpect(status().isUnauthorized());
        for (String jwt : List.of(admin, token("relocation_demand", "service", PROPOSE, null),
                token("fleet_relocation", "service", PROPOSE, null),
                token("reservations", "service", PROPOSE, null),
                token("relocation_proposal", "service", READ, null),
                token(randomUUID().toString(), "user", PROPOSE, "ADMIN"))) {
            mvc.perform(put(PATH + "/" + id).header("Authorization", jwt).contentType("application/json")
                    .content(DEMAND)).andExpect(status().isForbidden());
        }
        assertThat(count()).isZero();
        mvc.perform(submit(id, DEMAND)).andExpect(status().isCreated());
        for (String jwt : List.of(producer, token("relocation_proposal", "service", READ, null),
                token(randomUUID().toString(), "user", READ, "USER"),
                token(randomUUID().toString(), "user", "fleet.read", "ADMIN"))) {
            mvc.perform(get(PATH).header("Authorization", jwt)).andExpect(status().isForbidden());
            mvc.perform(get(PATH + "/" + id).header("Authorization", jwt)).andExpect(status().isForbidden());
        }
        mvc.perform(put(PATH + "/" + id).header("Authorization", admin).contentType("application/json")
                .content(DEMAND)).andExpect(status().isForbidden());
    }

    @Test
    void invalidInputNeverWritesAProposal() throws Exception {
        for (String body : List.of("{}", "{", DEMAND.replace("BICYCLE", "CAR"),
                DEMAND.replace(ORIGIN, "not-a-uuid"), DEMAND.replace("}", ",\"state\":\"ACCEPTED\"}"))) {
            mvc.perform(submit(id, body)).andExpect(status().isBadRequest());
        }
        mvc.perform(submit(id, DEMAND.replace(DESTINATION, ORIGIN))).andExpect(status().isUnprocessableEntity());
        mvc.perform(read(PATH + "/not-a-uuid")).andExpect(status().isBadRequest());
        mvc.perform(read(PATH).param("after", "not-a-uuid")).andExpect(status().isBadRequest());
        for (String limit : List.of("0", "101", "abc")) {
            mvc.perform(read(PATH).param("limit", limit)).andExpect(status().isBadRequest());
        }
        assertThat(count()).isZero();
    }

    private String accept() {
        return """
                {"decision":"ACCEPT","vehicleId":"%s","vehicleVersion":0,"responsibleId":"%s","evidenceId":"%s"}
                """.formatted(vehicle, operator, evidence);
    }

    private MockHttpServletRequestBuilder decision(String body) {
        return put(PATH + "/" + id + "/decision").header("Authorization", admin)
                .header("If-Match", "\"proposal-" + id + "-1\"").contentType("application/json").content(body);
    }

    private void pending() throws Exception {
        mvc.perform(submit(id, DEMAND)).andExpect(status().isCreated());
        fleet.register(vehicle, Fleet.VehicleType.BICYCLE);
    }

    @Test
    void rejectionIsFinalAndNeverTouchesStations() throws Exception {
        pending();
        String reject = "{\"decision\":\"REJECT\",\"reason\":\"Route closed\"}";
        mvc.perform(decision(reject)).andExpect(status().isCreated()).andExpect(jsonPath("$.reason").value("Route closed"))
                .andExpect(jsonPath("$.order").doesNotExist());
        mvc.perform(decision(reject)).andExpect(status().isOk());
        mvc.perform(decision(accept())).andExpect(status().isConflict());
        mvc.perform(read(PATH + "/" + id)).andExpect(header().string("ETag", "\"proposal-" + id + "-2\""))
                .andExpect(jsonPath("$.state").value("REJECTED")).andExpect(jsonPath("$.reason").value("Route closed"));
        mvc.perform(read(PATH)).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(read("/api/v3/fleet/relocation-orders/" + id)).andExpect(status().isNotFound());
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("AVAILABLE");
        verifyNoInteractions(stations);
    }

    @Test
    void acceptedOrderHasOneAssignmentAndTwoIndependentEvents() throws Exception {
        pending();
        String receipt = mvc.perform(decision(accept())).andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("ACCEPTED")).andExpect(jsonPath("$.order.state").value("RESERVED"))
                .andExpect(jsonPath("$.order.vehicleVersion").value(1)).andExpect(jsonPath("$.order.orderId").value(id.toString()))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(decision(accept())).andExpect(status().isOk()).andExpect(content().json(receipt, true));
        mvc.perform(submit(id, DEMAND)).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PENDING"));
        mvc.perform(read(PATH + "/" + id)).andExpect(jsonPath("$.state").value("ACCEPTED"));
        mvc.perform(read(PATH)).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(read("/api/v3/fleet/relocation-orders/" + id)).andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"order-" + id + "-1\""))
                .andExpect(jsonPath("$.responsibleId").value(operator.toString()));
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("ASSIGNED");
        assertThat(db.queryForObject("SELECT transfer_id FROM assets WHERE id=?", UUID.class, vehicle)).isEqualTo(id);
        assertThat(db.queryForObject("SELECT holder FROM assignments WHERE vehicle_id=?", String.class, vehicle))
                .isEqualTo("service:fleet");
        assertThatThrownBy(() -> fleet.claim(randomUUID(), vehicle, "service:reservations")).isInstanceOf(Fleet.Failure.class);
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_outbox WHERE vehicle_id=? AND version=1",
                Integer.class, vehicle)).isOne();
        String event = db.queryForObject("SELECT payload::text FROM fleet_outbox WHERE relocation_order_id=?", String.class, id);
        assertThat(event).contains("RelocationOrderCreated", vehicle.toString()).doesNotContain(operator.toString());
        verify(stations).prepare(any());
        verifyNoMoreInteractions(stations);
    }

    @Test
    void invalidDecisionNeverHoldsCapacity() throws Exception {
        pending();
        mvc.perform(put(PATH + "/" + id + "/decision").header("Authorization", admin)
                .contentType("application/json").content(accept())).andExpect(status().isPreconditionRequired());
        mvc.perform(decision(accept().replace(operator.toString(), randomUUID().toString()))).andExpect(status().isForbidden());
        mvc.perform(decision(accept().replace(":0,", ":3,"))).andExpect(status().isPreconditionFailed());
        mvc.perform(decision("{\"decision\":\"REJECT\",\"reason\":\"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(decision(accept()).header("If-Match", "*")).andExpect(status().isBadRequest());
        verifyNoInteractions(stations);
    }

    @Test
    void unknownPreparationOutcomeSurvivesRetryWithTheSameEvidence() throws Exception {
        pending();
        doThrow(new Fleet.Failure("STATIONS_UNAVAILABLE", "timeout")).doNothing().when(stations).prepare(any());
        mvc.perform(decision(accept())).andExpect(status().isServiceUnavailable());
        mvc.perform(decision(accept().replace(evidence.toString(), randomUUID().toString()))).andExpect(status().isConflict());
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("AVAILABLE");
        db.update("UPDATE relocation_decisions SET changed_at=now()-interval '2 minutes' WHERE proposal_id=?", id);
        decisions.due().forEach(decisions::recover);
        mvc.perform(decision(accept())).andExpect(status().isOk());
        verify(stations, times(2)).prepare(new StationHolds.Hold(id, vehicle, UUID.fromString(ORIGIN),
                UUID.fromString(DESTINATION), evidence));
        verifyNoMoreInteractions(stations);
    }

    @Test
    void reservationWinningDuringStationCallForcesCompensationWithoutReleasingReservation() throws Exception {
        pending();
        UUID claim = randomUUID();
        doAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager
                    .isActualTransactionActive()).isFalse();
            fleet.claim(claim, vehicle, "service:reservations");
            return null;
        }).when(stations).prepare(any());
        doThrow(new Fleet.Failure("STATIONS_UNAVAILABLE", "timeout")).doNothing().when(stations).abort(any(), any());
        mvc.perform(decision(accept())).andExpect(status().isServiceUnavailable());
        mvc.perform(decision(accept())).andExpect(status().isPreconditionFailed());
        var ids = org.mockito.ArgumentCaptor.forClass(UUID.class);
        verify(stations, times(2)).abort(any(), ids.capture());
        assertThat(ids.getAllValues()).containsOnly(ids.getValue());
        verify(stations).prepare(any());
        assertThat(fleet.assignment(claim, "service:reservations").released()).isFalse();
        mvc.perform(read(PATH + "/" + id)).andExpect(jsonPath("$.state").value("PENDING"));
        mvc.perform(read("/api/v3/fleet/relocation-orders/" + id)).andExpect(status().isNotFound());
    }

    @Test
    void concurrentDuplicateCannotStartAnotherStationCallOrReplaceTheDecision() throws Exception {
        pending();
        var entered = new java.util.concurrent.CountDownLatch(1);
        var proceed = new java.util.concurrent.CountDownLatch(1);
        var pool = Executors.newSingleThreadExecutor();
        doAnswer(call -> {
            entered.countDown();
            assertThat(proceed.await(15, SECONDS)).isTrue();
            return null;
        }).when(stations).prepare(any());
        try {
            var first = pool.submit(() -> mvc.perform(decision(accept())).andReturn().getResponse().getStatus());
            assertThat(entered.await(10, SECONDS)).isTrue();
            mvc.perform(decision(accept())).andExpect(status().isServiceUnavailable());
            mvc.perform(decision(accept().replace(evidence.toString(), randomUUID().toString())))
                    .andExpect(status().isConflict());
            proceed.countDown();
            assertThat(first.get(15, SECONDS)).isEqualTo(201);
            mvc.perform(decision(accept())).andExpect(status().isOk());
            verify(stations).prepare(any());
        } finally {
            proceed.countDown();
            pool.shutdownNow();
        }
    }

    private int count() {
        return db.queryForObject("SELECT count(*) FROM relocation_proposals", Integer.class);
    }

    private MockHttpServletRequestBuilder submit(UUID proposal, String body) {
        return put(PATH + "/" + proposal).header("Authorization", producer)
                .contentType("application/json").content(body);
    }

    private MockHttpServletRequestBuilder read(String path) {
        return get(path).header("Authorization", admin);
    }

    private static String token(String subject, String type, String scope, String role) {
        return token(subject, type, scope, role, "fleet");
    }

    private static String token(String subject, String type, String scope, String role, String audience) {
        var builder = Jwts.builder().issuer("urbanmove-local").audience().add(audience).and()
                .subject(subject).claim("subject_type", type).claim("scope", scope)
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(900)));
        if (role != null) builder.claim("role", role);
        return "Bearer " + builder.signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)),
                Jwts.SIG.HS256).compact();
    }
}
