package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Purchase;
import java.util.Optional;
import java.util.UUID;

public interface PurchaseStore extends FleetStore {
    Optional<Purchase> purchase(UUID batchId);
    void savePurchase(Purchase purchase, String actor);
}
