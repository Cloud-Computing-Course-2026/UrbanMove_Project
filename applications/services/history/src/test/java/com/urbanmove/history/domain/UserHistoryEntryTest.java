package com.urbanmove.history.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserHistoryEntryTest {
    private static final Instant OCCURRED_AT = Instant.parse("2026-12-20T10:00:00Z");

    @Test
    void referenceIsOptional() {
        var entry = new UserHistoryEntry(UUID.randomUUID(), UUID.randomUUID(), ActivityType.ACCOUNT_CREATED, null,
                OCCURRED_AT);

        assertThat(entry.referenceId()).isNull();
    }

    @Test
    void requiresEventUserTypeAndInstant() {
        UUID id = UUID.randomUUID();
        assertThatNullPointerException().isThrownBy(
                () -> new UserHistoryEntry(null, id, ActivityType.ACCOUNT_CREATED, null, OCCURRED_AT));
        assertThatNullPointerException().isThrownBy(
                () -> new UserHistoryEntry(id, null, ActivityType.ACCOUNT_CREATED, null, OCCURRED_AT));
        assertThatNullPointerException().isThrownBy(
                () -> new UserHistoryEntry(id, id, null, null, OCCURRED_AT));
        assertThatNullPointerException().isThrownBy(
                () -> new UserHistoryEntry(id, id, ActivityType.ACCOUNT_CREATED, null, null));
    }
}
