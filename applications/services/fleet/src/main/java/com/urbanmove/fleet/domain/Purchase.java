package com.urbanmove.fleet.domain;

import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.Fleet.Vehicle;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

/** Immutable receipt. Amounts are integer minor units of a single currency. */
public record Purchase(UUID batchId, String supplier, LocalDate purchaseDate, String currency,
                       List<Line> vehicles) {
    public static final int MAX_LINES = 500;

    public Purchase {
        supplier = text(supplier);
        if (batchId == null || purchaseDate == null || purchaseDate.getYear() < 1
                || currency == null || vehicles == null || vehicles.isEmpty() || vehicles.size() > MAX_LINES
                || vehicles.stream().anyMatch(java.util.Objects::isNull)) throw invalid();
        try {
            if (Currency.getInstance(currency).getDefaultFractionDigits() < 0) throw invalid();
        } catch (IllegalArgumentException ex) {
            throw invalid();
        }
        // Canonical order for equality and for concurrent asset inserts.
        vehicles = vehicles.stream().sorted(Comparator.comparing(Line::vehicleId)).toList();
        if (vehicles.stream().map(Line::vehicleId).distinct().count() != vehicles.size()) throw invalid();
    }

    public long totalCostMinor() {
        return vehicles.stream().mapToLong(Line::unitCostMinor).sum();
    }

    public record Line(UUID vehicleId, VehicleType vehicleType, String model, String manufacturer,
                       long unitCostMinor) {
        public Line {
            if (vehicleId == null || vehicleType == null || unitCostMinor < 1
                    || unitCostMinor > 1_000_000_000_000L) throw invalid();
            model = text(model);
            manufacturer = text(manufacturer);
        }

        public Vehicle asset(LocalDate date) {
            return new Vehicle(vehicleId, vehicleType, "AVAILABLE", 0, model, manufacturer, date);
        }
    }

    private static String text(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 120
                || value.chars().anyMatch(Character::isISOControl)) throw invalid();
        return value.strip();
    }

    private static Failure invalid() {
        return new Failure("INVALID_CONTENT", "Invalid purchase or duplicate vehicle");
    }
}
