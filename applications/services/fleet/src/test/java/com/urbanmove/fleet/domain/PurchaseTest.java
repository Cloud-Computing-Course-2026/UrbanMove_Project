package com.urbanmove.fleet.domain;

import static org.assertj.core.api.Assertions.*;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PurchaseTest {
    private final UUID batch = UUID.randomUUID();
    private final LocalDate date = LocalDate.of(2024, 4, 12);
    private final Purchase.Line bike = new Purchase.Line(UUID.randomUUID(), VehicleType.BICYCLE, " City ", "A", 101);
    private final Purchase.Line scooter = new Purchase.Line(UUID.randomUUID(), VehicleType.SCOOTER, "S", "B", 199);

    private static void invalid(ThrowingCallable operation) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(Fleet.Failure.class,
                failure -> assertThat(failure.code()).isEqualTo("INVALID_CONTENT"));
    }

    @Test
    void acceptsFiveHundredDistinctVehiclesAtMaximumCostButRejectsOneMore() {
        var lines = IntStream.rangeClosed(1, 501)
                .mapToObj(i -> new Purchase.Line(new UUID(0, i), VehicleType.BICYCLE, "City", "A", 1_000_000_000_000L))
                .toList();
        var purchase = new Purchase(batch, "A", date, "EUR", lines.subList(0, 500));
        assertThat(purchase.totalCostMinor()).isEqualTo(500_000_000_000_000L);
        invalid(() -> new Purchase(batch, "A", date, "EUR", lines));
    }

    @Test
    void rejectsMissingBatchInvalidDateAndIncompleteVehicleLists() {
        invalid(() -> new Purchase(null, "A", date, "EUR", List.of(bike)));
        invalid(() -> new Purchase(batch, "A", null, "EUR", List.of(bike)));
        invalid(() -> new Purchase(batch, "A", date.withYear(0), "EUR", List.of(bike)));
        invalid(() -> new Purchase(batch, "A", date, "EUR", null));
        invalid(() -> new Purchase(batch, "A", date, "EUR", List.of()));
        invalid(() -> new Purchase(batch, "A", date, "EUR", Arrays.asList(bike, null)));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"XXX", "invalid"})
    void rejectsMissingUnknownAndPseudoCurrencies(String currency) {
        invalid(() -> new Purchase(batch, "A", date, currency, List.of(bike)));
    }

    @Test
    void requiresVehicleIdentityTypeAndPositiveCost() {
        invalid(() -> new Purchase.Line(null, VehicleType.BICYCLE, "City", "A", 1));
        invalid(() -> new Purchase.Line(bike.vehicleId(), null, "City", "A", 1));
        invalid(() -> new Purchase.Line(bike.vehicleId(), VehicleType.BICYCLE, "City", "A", 0));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"  ", "A\tB"})
    void rejectsMissingBlankAndControlCharacterSupplierNames(String supplier) {
        invalid(() -> new Purchase(batch, supplier, date, "EUR", List.of(bike)));
    }

    @Test
    void supplierLengthLimitAppliesAfterTrimming() {
        String supplier = "S".repeat(120);
        var purchase = new Purchase(batch, " " + supplier + " ", date, "EUR", List.of(bike));
        assertThat(purchase.supplier()).isEqualTo(supplier);
        invalid(() -> new Purchase(batch, supplier + "X", date, "EUR", List.of(bike)));
    }

    @Test
    void lineOrderAndWhitespaceDoNotChangeTheReceipt() {
        var purchase = new Purchase(batch, "Supplier", date, "EUR", List.of(bike, scooter));
        assertThat(purchase).isEqualTo(new Purchase(batch, " Supplier ", date, "EUR", List.of(scooter, bike)));
        assertThat(purchase.totalCostMinor()).isEqualTo(300);
        assertThat(bike.asset(date).model()).isEqualTo("City");
        assertThatThrownBy(() -> purchase.vehicles().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsDuplicateAssetsAndUnboundedCosts() {
        assertThatThrownBy(() -> new Purchase(batch, "A", date, "EUR", List.of(bike, bike)))
                .isInstanceOf(Fleet.Failure.class);
        assertThatThrownBy(() -> new Purchase.Line(batch, VehicleType.BICYCLE, "X", "A", Long.MAX_VALUE))
                .isInstanceOf(Fleet.Failure.class);
    }
}
