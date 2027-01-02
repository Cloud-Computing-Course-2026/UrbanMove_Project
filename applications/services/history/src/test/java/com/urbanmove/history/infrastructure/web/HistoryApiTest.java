package com.urbanmove.history.infrastructure.web;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanmove.history.application.RecordUserActivity;
import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.RideDetails;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** GET /history/me de extremo a extremo: token, caso de uso y base de datos (H2 en local, PostgreSQL en el CI). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HistoryApiTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    RecordUserActivity recordUserActivity;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void cleanTables() {
        jdbc.update("DELETE FROM user_history_entries");
        jdbc.update("DELETE FROM processed_events");
    }

    @Test
    void withoutATokenItAnswers401() throws Exception {
        mvc.perform(get("/history/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(header().string("Content-Type", "application/problem+json"));
    }

    @Test
    void withATamperedOrExpiredTokenItAnswers401() throws Exception {
        UUID userId = UUID.randomUUID();
        String valid = TestTokens.validFor(userId);
        myHistory(valid.substring(0, valid.length() - 2) + "xx").andExpect(status().isUnauthorized());
        myHistory(TestTokens.expiredFor(userId)).andExpect(status().isUnauthorized());
    }

    @Test
    void withATokenForOtherServicesOrFromAServiceItAnswers401() throws Exception {
        for (String token : TestTokens.withOneWrongClaim(UUID.randomUUID()).values()) {
            myHistory(token).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void anEmptyHistoryIsAnEmptyPage() throws Exception {
        myHistory(TestTokens.validFor(UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void eachUserOnlySeesTheirOwnEntries() throws Exception {
        UUID ana = UUID.randomUUID();
        UUID bruno = UUID.randomUUID();
        UUID anasEvent = record(ana, "2026-12-20T10:00:00Z");
        record(bruno, "2026-12-20T11:00:00Z");

        myHistory(TestTokens.validFor(ana))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].eventId").value(anasEvent.toString()))
                .andExpect(jsonPath("$.items[0].activityType").value("ACCOUNT_CREATED"));
    }

    @Test
    void entriesAreOrderedByWhenTheyHappenedNotByWhenTheyArrived() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID newest = record(userId, "2026-12-20T12:00:00Z");
        UUID oldest = record(userId, "2026-12-20T08:00:00Z"); // llega la última, pero ocurrió la primera
        UUID middle = record(userId, "2026-12-20T10:00:00Z");

        myHistory(TestTokens.validFor(userId))
                .andExpect(jsonPath("$.items[0].eventId").value(newest.toString()))
                .andExpect(jsonPath("$.items[1].eventId").value(middle.toString()))
                .andExpect(jsonPath("$.items[2].eventId").value(oldest.toString()));
    }

    @Test
    void aFinishedRideShowsItsPreliminaryCostAndTheReservationItCameFrom() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID reservation = UUID.randomUUID();
        RideDetails started = RideDetails.started(UUID.randomUUID(), "BICYCLE", reservation, UUID.randomUUID());
        RideDetails finished = started.finished(UUID.randomUUID(), 61, new BigDecimal("0.70"), "EUR");
        String rideId = UUID.randomUUID().toString();
        recordRide(userId, ActivityType.RIDE_FINISHED, rideId, "2026-12-20T10:01:01Z", finished); // llega antes
        recordRide(userId, ActivityType.RIDE_STARTED, rideId, "2026-12-20T10:00:00Z", started);

        myHistory(TestTokens.validFor(userId))
                .andExpect(jsonPath("$.items[*].activityType").value(contains("RIDE_FINISHED", "RIDE_STARTED")))
                .andExpect(jsonPath("$.items[*].referenceId").value(contains(rideId, rideId)))
                .andExpect(jsonPath("$.items[0].ride.vehicleId").value(started.vehicleId().toString()))
                .andExpect(jsonPath("$.items[0].ride.vehicleType").value("BICYCLE"))
                .andExpect(jsonPath("$.items[0].ride.reservationId").value(reservation.toString()))
                .andExpect(jsonPath("$.items[0].ride.originZoneId").value(started.originZoneId().toString()))
                .andExpect(jsonPath("$.items[0].ride.destinationZoneId").value(finished.destinationZoneId().toString()))
                .andExpect(jsonPath("$.items[0].ride.durationSeconds").value(61))
                .andExpect(content().string(containsString("\"preliminaryCost\":0.70,\"currency\":\"EUR\"")))
                .andExpect(jsonPath("$.items[1].ride.reservationId").value(reservation.toString()))
                .andExpect(jsonPath("$.items[1].ride.destinationZoneId").value(nullValue()))
                .andExpect(jsonPath("$.items[1].ride.durationSeconds").value(nullValue()))
                .andExpect(jsonPath("$.items[1].ride.preliminaryCost").value(nullValue()));
    }

    @Test
    void anActivityThatIsNotARideHasNoRideData() throws Exception {
        UUID userId = UUID.randomUUID();
        record(userId, "2026-12-20T10:00:00Z");

        myHistory(TestTokens.validFor(userId)).andExpect(jsonPath("$.items[0].ride").value(nullValue()));
    }

    @Test
    void pagesSplitTheHistory() throws Exception {
        UUID userId = UUID.randomUUID();
        record(userId, "2026-12-20T10:00:00Z");
        record(userId, "2026-12-20T11:00:00Z");
        UUID oldest = record(userId, "2026-12-20T09:00:00Z");
        String token = TestTokens.validFor(userId);

        mvc.perform(get("/history/me").param("page", "0").param("size", "2").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.totalItems").value(3));
        mvc.perform(get("/history/me").param("page", "1").param("size", "2").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].eventId").value(oldest.toString()));
    }

    @Test
    void anInvalidPageAnswers400() throws Exception {
        String token = TestTokens.validFor(UUID.randomUUID());
        for (String[] query : new String[][] {{"size", "0"}, {"size", "101"}, {"page", "-1"}, {"page", "abc"}}) {
            mvc.perform(get("/history/me").param(query[0], query[1]).header("Authorization", "Bearer " + token))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Content-Type", "application/problem+json"));
        }
    }

    private ResultActions myHistory(String token) throws Exception {
        return mvc.perform(get("/history/me").header("Authorization", "Bearer " + token));
    }

    private void recordRide(UUID userId, ActivityType type, String rideId, String occurredAt, RideDetails ride) {
        recordUserActivity.record("Ride",
                new UserHistoryEntry(UUID.randomUUID(), userId, type, rideId, Instant.parse(occurredAt), ride));
    }

    private UUID record(UUID userId, String occurredAt) {
        UUID eventId = UUID.randomUUID();
        recordUserActivity.record("UserRegistered",
                new UserHistoryEntry(eventId, userId, ActivityType.ACCOUNT_CREATED, null, Instant.parse(occurredAt)));
        return eventId;
    }
}
