package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.AssignmentControl;
import com.urbanmove.fleet.domain.AssignmentControl.*;
import java.util.Optional;
import java.util.UUID;

/** All calls participate in the enclosing FleetStore transaction. */
public interface HandoffStore {
    record ReleaseReceipt(Expected expected, long resultVersion) { }

    AssignmentControl load(UUID operation);
    void record(Decision change, String actor);
    Optional<ReleaseReceipt> releaseReceipt(String actor, UUID key);
    void recordRelease(String actor, UUID key, Expected expected, Release release);
}
