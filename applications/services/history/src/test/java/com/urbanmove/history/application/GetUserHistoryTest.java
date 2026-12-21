package com.urbanmove.history.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.history.domain.UserHistoryEntry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GetUserHistoryTest {
    private final RecordingEntries entries = new RecordingEntries();
    private final GetUserHistory getUserHistory = new GetUserHistory(entries);

    @Test
    void translatesThePageIntoAnOffset() {
        UUID userId = UUID.randomUUID();

        UserHistoryPage page = getUserHistory.forUser(userId, 2, 10);

        assertThat(entries.requestedUser).isEqualTo(userId);
        assertThat(entries.requestedOffset).isEqualTo(20);
        assertThat(entries.requestedLimit).isEqualTo(10);
        assertThat(page.totalEntries()).isEqualTo(7);
    }

    @Test
    void rejectsPagesOutOfRange() {
        UUID userId = UUID.randomUUID();
        for (int[] request : new int[][] {{-1, 20}, {0, 0}, {0, GetUserHistory.MAX_PAGE_SIZE + 1}}) {
            assertThatThrownBy(() -> getUserHistory.forUser(userId, request[0], request[1]))
                    .isInstanceOf(InvalidPageRequestException.class);
        }
    }

    private static final class RecordingEntries implements UserHistoryRepository {
        UUID requestedUser;
        int requestedOffset;
        int requestedLimit;

        @Override
        public void save(UserHistoryEntry entry, Instant recordedAt) {
        }

        @Override
        public List<UserHistoryEntry> findByUser(UUID userId, int offset, int limit) {
            requestedUser = userId;
            requestedOffset = offset;
            requestedLimit = limit;
            return List.of();
        }

        @Override
        public long countByUser(UUID userId) {
            return 7;
        }
    }
}
