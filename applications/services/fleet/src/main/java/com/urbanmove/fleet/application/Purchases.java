package com.urbanmove.fleet.application;

import com.urbanmove.fleet.application.VehicleHistory.ChangeRecord;
import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.Purchase;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

public final class Purchases {
    private final PurchaseStore store;

    public Purchases(PurchaseStore store) {
        this.store = store;
    }

    public Purchase get(UUID id) {
        return store.purchase(id).orElseThrow(() -> new Failure("NOT_FOUND", "Unknown purchase"));
    }

    public boolean acquire(Purchase purchase, String actor) {
        if (purchase.purchaseDate().isAfter(LocalDate.now(ZoneOffset.UTC))) {
            throw new Failure("INVALID_CONTENT", "Future purchase date");
        }
        return store.atomic(() -> {
            store.lockOperation(purchase.batchId());
            var prior = store.purchase(purchase.batchId());
            if (prior.isPresent()) {
                if (prior.get().equals(purchase)) return false;
                throw new Failure("CONFLICT", "Purchase identifier already used");
            }
            for (var line : purchase.vehicles()) {
                var asset = line.asset(purchase.purchaseDate());
                if (!store.insertIfAbsent(asset)) throw new Failure("CONFLICT", "Vehicle already registered");
                store.append(new ChangeRecord("VehiclePurchased", null, asset, purchase.batchId(), null, actor, null));
            }
            store.savePurchase(purchase, actor);
            return true;
        });
    }
}
