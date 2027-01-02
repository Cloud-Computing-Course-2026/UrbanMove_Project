package com.urbanmove.reservations.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Qué hace el publicador según lo que conteste el bus, sin base ni broker. */
class PublishReservationEventsTest {
    private final Outbox outbox = new Outbox();

    @Test
    void marksTheEventOnlyAfterTheTransportAcceptsIt() {
        outbox.next = event(1);
        var publish = new PublishReservationEvents(outbox, event -> outbox.steps.add("publish"));

        assertThat(publish.publishNext()).isTrue();

        assertThat(outbox.steps).containsExactly("claim 30", "publish", "sent");
    }

    @Test
    void doesNothingWithoutPendingEvents() {
        var publish = new PublishReservationEvents(outbox, event -> outbox.steps.add("publish"));

        assertThat(publish.publishNext()).isFalse();

        assertThat(outbox.steps).containsExactly("claim 30");
    }

    @ParameterizedTest
    @CsvSource({"1,1", "2,2", "3,4", "4,8", "5,16", "6,32", "7,60", "8,60", "1000000,60"})
    void afterAFailureWaitsLongerEachTimeUpToAMinuteAndNeverGivesUp(int attempt, int seconds) {
        outbox.next = event(attempt);
        var publish = new PublishReservationEvents(outbox, event -> {
            throw new EventNotPublishedException("unavailable");
        });

        assertThatThrownBy(publish::publishNext).isInstanceOf(EventNotPublishedException.class);

        assertThat(outbox.steps).containsExactly("claim 30", "retry " + seconds);
    }

    private static PendingEvent event(int attempts) {
        return new PendingEvent(UUID.randomUUID(), UUID.randomUUID(), "type", "{}", UUID.randomUUID(), attempts);
    }

    private static final class Outbox implements PendingEvents {
        private final List<String> steps = new ArrayList<>();
        private PendingEvent next;

        @Override
        public Optional<PendingEvent> claimNext(Duration claimTime) {
            steps.add("claim " + claimTime.toSeconds());
            return Optional.ofNullable(next);
        }

        @Override
        public boolean markSent(PendingEvent event) {
            return steps.add("sent");
        }

        @Override
        public boolean retryAfter(PendingEvent event, Duration delay) {
            return steps.add("retry " + delay.toSeconds());
        }
    }
}
