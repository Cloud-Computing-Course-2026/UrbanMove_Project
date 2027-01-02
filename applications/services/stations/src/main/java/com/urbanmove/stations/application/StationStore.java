package com.urbanmove.stations.application;

import com.urbanmove.stations.domain.Relocation.*;
import java.util.UUID;
import java.util.function.Supplier;

public interface StationStore {
    // Execute atomically, serialize by operation, vehicle and order across replicas.
    <T> T transact(UUID operationId, UUID vehicleId, UUID orderId, Supplier<T> work);
    // Lock both rows in stable order before reading station counts.
    void lockStations(UUID first, UUID second);
    Station station(UUID id);
    void save(Station station);
    int dockedCount(UUID stationId);
    // Missing lookups return null. Keep terminal transfers for receipt verification.
    Transfer byOrder(UUID orderId);
    Transfer active(UUID vehicleId);
    Receipt receipt(UUID evidenceId);
    Evidence evidence(UUID orderId, UUID evidenceId);
    Observation latest(UUID vehicleId);
    Observation observation(UUID movementId);
    void save(Transfer transfer);
    void insert(Receipt receipt);
    void insert(Observation observation);
}
