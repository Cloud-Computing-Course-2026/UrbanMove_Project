package com.urbanmove.stations;

import static com.urbanmove.stations.domain.Relocation.Action.*;
import static com.urbanmove.stations.domain.Relocation.Kind.*;
import static java.util.UUID.randomUUID;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.urbanmove.stations.application.Relocations;
import com.urbanmove.stations.domain.Relocation.*;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@EnabledIfEnvironmentVariable(named = "STATIONS_TEST_URL", matches = ".+")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "stations.jwt.secret=" + RelocationPostgresTest.KEY, "stations.jwt.issuer=test",
        "spring.datasource.url=${STATIONS_TEST_URL}",
        "spring.datasource.username=${STATIONS_TEST_USER}",
        "spring.datasource.password=${STATIONS_TEST_PASSWORD}"
})
class RelocationPostgresTest {
    static final String KEY = "synthetic-stations-postgres-test-0123456789";
    @Autowired private MockMvc mvc;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcTemplate db;
    @Autowired private Relocations service;

    private final UUID origin = randomUUID();
    private final UUID destination = randomUUID();
    private final UUID vehicle = randomUUID();
    private final UUID order = randomUUID();
    private final UUID preparation = randomUUID();
    private final Instant start = Instant.ofEpochMilli(System.currentTimeMillis() - 10_000);

    @BeforeEach
    void setUp() {
        station(origin, 1);
        station(destination, 0);
        service.observe(movement(BASELINE, origin, 1));
    }

    @Test
    void authorizedHttpReceiptSurvivesReplayAndCanBeVerified() throws Exception {
        String header = "Bearer " + Jwts.builder().issuer("test").subject("fleet_relocation")
                .audience().add("stations").and().claim("subject_type", "service")
                .claim("scope", "stations.relocation.manage").expiration(Date.from(Instant.now().plusSeconds(120)))
                .signWith(Keys.hmacShaKeyFor(KEY.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256).compact();
        String path = "/api/v1/stations/relocations/" + order;
        String body = """
                {"action":"PREPARE","vehicleId":"%s","originStationId":"%s","destinationStationId":"%s"}
                """.formatted(vehicle, origin, destination);
        for (int code : new int[]{201, 200}) {
            mvc.perform(put(path + "/intents/" + preparation).header("Authorization", header)
                    .contentType("application/json").content(body))
                    .andExpect(status().is(code)).andExpect(jsonPath("$.destinationHeld").value(true));
        }
        mvc.perform(get(path + "/evidence/" + preparation).header("Authorization", header))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.current").value(true))
                .andExpect(jsonPath("$.receipt.vehicleId").value(vehicle.toString()));
        counts(destination, 0, 1);
    }

    @Test
    void rollbackLeavesNeitherReceiptNorHold() {
        transactions.executeWithoutResult(tx -> {
            apply(PREPARE, preparation);
            counts(destination, 0, 1);
            tx.setRollbackOnly();
        });
        counts(destination, 0, 0);
        rejects(Fault.MISSING, () -> service.get(order, preparation));
        assertThat(apply(PREPARE, preparation).created()).isTrue();
    }

    @Test
    void countersAloneCannotProveDockingAndObservationGapsCannotMoveVehicles() {
        UUID other = randomUUID();
        rejects(Fault.UNAVAILABLE, () -> service.apply(order, preparation,
                new Intent(PREPARE, other, origin, destination, null)));
        rejects(Fault.CONFLICT, () -> service.observe(new Observation(randomUUID(), other, origin,
                null, BASELINE, 1, start)));
        apply(PREPARE, preparation);
        apply(AUTHORIZE_DEPARTURE, randomUUID());
        rejects(Fault.CONFLICT, () -> service.observe(movement(DEPARTURE, origin, 3)));
        rejects(Fault.INVALID, () -> service.observe(new Observation(randomUUID(), vehicle, origin,
                preparation, DEPARTURE, 2, start.plusSeconds(2))));
        rejects(Fault.CONFLICT, () -> service.observe(new Observation(randomUUID(), vehicle, origin,
                randomUUID(), DEPARTURE, 2, start.plusSeconds(2))));
        counts(origin, 1, 0);
        counts(destination, 0, 1);
    }

    @Test
    void replayAfterSettlementReturnsTheOriginalProofWithoutMovingTwice() {
        Result first = apply(PREPARE, preparation);
        assertThat(first.created()).isTrue();
        assertThat(first.receipt().destinationHeld()).isTrue();
        assertThat(service.get(order, preparation)).isEqualTo(new Evidence(true, first.receipt()));
        assertThat(apply(PREPARE, preparation)).isEqualTo(new Result(false, first.receipt()));
        counts(destination, 0, 1);
        apply(AUTHORIZE_DEPARTURE, randomUUID());
        Observation departure = movement(DEPARTURE, origin, 2);
        service.observe(departure);
        assertThatThrownBy(() -> apply(SETTLE_DESTINATION, randomUUID())).isInstanceOf(Failure.class);
        counts(origin, 0, 0);
        counts(destination, 0, 1);
        Observation arrival = movement(ARRIVAL, destination, 3);
        service.observe(arrival);
        counts(destination, 1, 0);
        UUID closingId = randomUUID();
        Result closing = apply(SETTLE_DESTINATION, closingId);
        assertThat(closing.receipt().stationId()).isEqualTo(destination);
        assertThat(closing.receipt().destinationHeld()).isFalse();
        service.observe(departure);
        service.observe(arrival);
        assertThat(apply(SETTLE_DESTINATION, closingId)).isEqualTo(new Result(false, closing.receipt()));
        assertThat(apply(PREPARE, preparation)).isEqualTo(new Result(false, first.receipt()));
        assertThat(service.get(order, preparation)).isEqualTo(new Evidence(false, first.receipt()));
        assertThat(service.get(order, closingId)).isEqualTo(new Evidence(true, closing.receipt()));
        counts(origin, 0, 0);
        counts(destination, 1, 0);
    }

    @Test
    void stoppingBeforeDeparturePreventsLateAuthorizationAndPreservesTheHold() {
        apply(PREPARE, preparation);
        UUID authorization = randomUUID();
        apply(AUTHORIZE_DEPARTURE, authorization);
        apply(STOP_DEPARTURE, randomUUID());
        assertThat(apply(AUTHORIZE_DEPARTURE, authorization).created()).isFalse();
        assertThatThrownBy(() -> apply(AUTHORIZE_DEPARTURE, randomUUID())).isInstanceOf(Failure.class);
        assertThatThrownBy(() -> service.observe(movement(DEPARTURE, origin, 2))).isInstanceOf(Failure.class);
        counts(destination, 0, 1);
        assertThat(apply(SETTLE_OBSERVED, randomUUID()).receipt().stationId()).isEqualTo(origin);
        counts(origin, 1, 0);
        counts(destination, 0, 0);
    }

    @Test
    void reconciliationWaitsForPhysicalDockingAfterDeparture() {
        apply(PREPARE, preparation);
        apply(AUTHORIZE_DEPARTURE, randomUUID());
        service.observe(movement(DEPARTURE, origin, 2));
        apply(STOP_DEPARTURE, randomUUID());
        assertThatThrownBy(() -> apply(SETTLE_OBSERVED, randomUUID())).isInstanceOf(Failure.class);
        counts(destination, 0, 1);
        service.observe(movement(ARRIVAL, destination, 3));
        assertThat(apply(SETTLE_OBSERVED, randomUUID()).receipt().stationId()).isEqualTo(destination);
        counts(origin, 0, 0);
        counts(destination, 1, 0);
    }

    @Test
    void cancellationAfterReturnReleasesOnlyTheUnusedSlot() {
        apply(PREPARE, preparation);
        apply(AUTHORIZE_DEPARTURE, randomUUID());
        service.observe(movement(DEPARTURE, origin, 2));
        service.observe(movement(ARRIVAL, origin, 3));
        assertThatThrownBy(() -> apply(SETTLE_DESTINATION, randomUUID())).isInstanceOf(Failure.class);
        assertThat(apply(SETTLE_ORIGIN, randomUUID()).receipt().stationId()).isEqualTo(origin);
        counts(origin, 1, 0);
        counts(destination, 0, 0);
    }

    @Test
    void abortedFenceCannotReleaseAReplacementHold() {
        apply(PREPARE, preparation);
        UUID abort = randomUUID();
        apply(ABORT_PREPARATION, abort);
        counts(destination, 0, 0);
        UUID replacement = randomUUID();
        apply(PREPARE, replacement);
        assertThat(apply(ABORT_PREPARATION, abort).created()).isFalse();
        assertThatThrownBy(() -> apply(ABORT_PREPARATION, randomUUID())).isInstanceOf(Failure.class);
        assertThat(service.get(order, preparation).current()).isFalse();
        assertThat(service.get(order, replacement).current()).isTrue();
        counts(destination, 0, 1);
    }

    @Test
    void intentAndEvidenceAreBoundToOneOrderVehicleAndRoute() {
        rejects(Fault.INVALID, () -> service.apply(order, randomUUID(),
                new Intent(PREPARE, vehicle, origin, origin, null)));
        apply(PREPARE, preparation);
        rejects(Fault.CONFLICT, () -> service.apply(order, preparation,
                new Intent(PREPARE, randomUUID(), origin, destination, null)));
        rejects(Fault.CONFLICT, () -> service.apply(randomUUID(), preparation,
                new Intent(PREPARE, vehicle, origin, destination, null)));
        rejects(Fault.MISSING, () -> service.get(randomUUID(), preparation));
        rejects(Fault.CONFLICT, () -> apply(PREPARE, randomUUID()));
        counts(destination, 0, 1);
    }

    @Test
    void missingResourcesLeaveNoHoldOrReceipt() {
        rejects(Fault.MISSING, () -> apply(AUTHORIZE_DEPARTURE, randomUUID()));
        rejects(Fault.MISSING, () -> service.apply(order, preparation,
                new Intent(PREPARE, vehicle, origin, randomUUID(), null)));
        rejects(Fault.MISSING, () -> service.apply(order, preparation,
                new Intent(PREPARE, vehicle, randomUUID(), destination, null)));
        rejects(Fault.MISSING, () -> service.get(order, preparation));
        counts(destination, 0, 0);
        assertThat(apply(PREPARE, preparation).created()).isTrue();
    }

    @Test
    void replayCannotChangeActionRouteOrPreparation() {
        apply(PREPARE, preparation);
        UUID id = randomUUID();
        Result authorized = apply(AUTHORIZE_DEPARTURE, id);
        rejects(Fault.CONFLICT, () -> apply(STOP_DEPARTURE, id));
        rejects(Fault.CONFLICT, () -> service.apply(order, id,
                new Intent(AUTHORIZE_DEPARTURE, vehicle, randomUUID(), destination, preparation)));
        rejects(Fault.CONFLICT, () -> service.apply(order, id,
                new Intent(AUTHORIZE_DEPARTURE, vehicle, origin, randomUUID(), preparation)));
        rejects(Fault.CONFLICT, () -> service.apply(order, id,
                new Intent(AUTHORIZE_DEPARTURE, vehicle, origin, destination, randomUUID())));
        assertThat(service.get(order, id)).isEqualTo(new Evidence(true, authorized.receipt()));
        counts(destination, 0, 1);
    }

    @Test
    void newCommandsCannotRedirectTheFenceOrClaimTheVehicleForAnotherOrder() {
        UUID alternative = randomUUID();
        station(alternative, 0);
        apply(PREPARE, preparation);
        rejects(Fault.CONFLICT, () -> service.apply(randomUUID(), randomUUID(),
                new Intent(PREPARE, vehicle, origin, alternative, null)));
        rejects(Fault.INVALID, () -> service.apply(order, randomUUID(),
                new Intent(SETTLE_ORIGIN, randomUUID(), origin, destination, preparation)));
        rejects(Fault.INVALID, () -> service.apply(order, randomUUID(),
                new Intent(SETTLE_ORIGIN, vehicle, alternative, destination, preparation)));
        rejects(Fault.INVALID, () -> service.apply(order, randomUUID(),
                new Intent(SETTLE_ORIGIN, vehicle, origin, alternative, preparation)));
        assertThat(service.get(order, preparation).current()).isTrue();
        counts(destination, 0, 1);
        counts(alternative, 0, 0);
    }

    @Test
    void abortedPreparationCannotAuthorizeMovementsOrProduceSettlementProof() {
        apply(PREPARE, preparation);
        rejects(Fault.CONFLICT, () -> apply(SETTLE_OBSERVED, randomUUID()));
        apply(ABORT_PREPARATION, randomUUID());
        rejects(Fault.CONFLICT, () -> apply(AUTHORIZE_DEPARTURE, randomUUID()));
        rejects(Fault.CONFLICT, () -> apply(SETTLE_ORIGIN, randomUUID()));
        rejects(Fault.CONFLICT, () -> service.observe(movement(DEPARTURE, origin, 2)));
        counts(origin, 1, 0);
        counts(destination, 0, 0);
    }

    @Test
    void observationsRequireABaselineAndMonotonicTimeEvenWithTheNextVersion() {
        UUID unknown = randomUUID();
        rejects(Fault.CONFLICT, () -> service.observe(new Observation(randomUUID(), unknown, origin,
                preparation, DEPARTURE, 1, start)));
        rejects(Fault.CONFLICT, () -> service.observe(new Observation(randomUUID(), unknown, origin,
                null, BASELINE, 2, start)));
        apply(PREPARE, preparation);
        apply(AUTHORIZE_DEPARTURE, randomUUID());
        rejects(Fault.CONFLICT, () -> apply(ABORT_PREPARATION, randomUUID()));
        Observation departure = movement(DEPARTURE, origin, 2);
        service.observe(departure);
        rejects(Fault.CONFLICT, () -> service.observe(new Observation(departure.movementId(), vehicle,
                destination, preparation, ARRIVAL, 3, departure.observedAt())));
        rejects(Fault.CONFLICT, () -> service.observe(new Observation(randomUUID(), vehicle,
                destination, preparation, ARRIVAL, 3, departure.observedAt().minusMillis(1))));
        counts(destination, 0, 1);
        counts(origin, 0, 0);
        service.observe(movement(ARRIVAL, destination, 3));
        counts(destination, 1, 0);
    }

    @Test
    void onlyOneIndependentTransactionCanHoldTheLastSlot() throws Exception {
        UUID otherOrigin = randomUUID();
        UUID otherVehicle = randomUUID();
        station(otherOrigin, 1);
        service.observe(new Observation(randomUUID(), otherVehicle, otherOrigin, null, BASELINE, 1, start));
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> compete(barrier, vehicle, origin));
            var second = pool.submit(() -> compete(barrier, otherVehicle, otherOrigin));
            assertThat(first.get(15, SECONDS)).isNotEqualTo(second.get(15, SECONDS));
            counts(destination, 0, 1);
            counts(origin, 1, 0);
            counts(otherOrigin, 1, 0);
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean compete(CyclicBarrier barrier, UUID contender, UUID from) throws Exception {
        barrier.await(10, SECONDS);
        try {
            Result result = service.apply(randomUUID(), randomUUID(),
                    new Intent(PREPARE, contender, from, destination, null));
            assertThat(result.created()).isTrue();
            return true;
        } catch (Failure failure) {
            assertThat(failure.fault).isEqualTo(Fault.CONFLICT);
            return false;
        }
    }

    private static void rejects(Fault expected, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(Failure.class,
                failure -> assertThat(failure.fault).isEqualTo(expected));
    }

    private void station(UUID id, int occupied) {
        db.update("INSERT INTO stations(id, name, capacity, occupied) VALUES (?, ?, 1, ?)",
                id, "Test " + id, occupied);
    }

    private void counts(UUID id, int occupied, int held) {
        assertThat(db.queryForMap("SELECT occupied, held FROM stations WHERE id = ?", id))
                .containsEntry("occupied", occupied).containsEntry("held", held);
    }

    private Result apply(Action action, UUID id) {
        return service.apply(order, id, new Intent(action, vehicle, origin, destination,
                action == PREPARE ? null : preparation));
    }

    private Observation movement(Kind kind, UUID station, long version) {
        return new Observation(randomUUID(), vehicle, station, kind == BASELINE ? null : preparation,
                kind, version, kind == BASELINE ? start : Instant.now());
    }
}
