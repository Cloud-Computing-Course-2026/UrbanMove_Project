package com.urbanmove.history.application;

import com.urbanmove.history.domain.UserHistoryEntry;
import java.util.List;

/** Una página del historial de un usuario. */
public record UserHistoryPage(List<UserHistoryEntry> entries, int page, int size, long totalEntries) {
    public UserHistoryPage {
        entries = List.copyOf(entries);
    }
}
