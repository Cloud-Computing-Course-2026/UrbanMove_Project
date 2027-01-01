package com.urbanmove.fleet.application;

import java.util.List;
import java.util.UUID;

/** Return the ordered subset before the absolute System.nanoTime deadline. */
public interface ZoneMembership {
    List<UUID> members(UUID zone, List<UUID> candidates, long deadlineNanos);
}
