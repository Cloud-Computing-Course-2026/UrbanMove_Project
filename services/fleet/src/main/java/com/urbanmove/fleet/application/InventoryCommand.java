package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.Change;
import java.util.UUID;

/** The target and the expected snapshot are both part of the retry identity. */
public record InventoryCommand(String actor, UUID key, UUID vehicleId, UUID expectedId,
                               long expectedVersion, Change change) { }
