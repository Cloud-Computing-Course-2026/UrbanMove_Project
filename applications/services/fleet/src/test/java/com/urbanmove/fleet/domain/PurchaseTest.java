package com.urbanmove.fleet.domain;

import static org.assertj.core.api.Assertions.*;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PurchaseTest {
    private final UUID batch = UUID.randomUUID();
    private final LocalDate date = LocalDate.of(2024, 4, 12);
    private final Purchase.Line bike = new Purchase.Line(UUID.randomUUID(), VehicleType.BICYCLE, " City ", "A", 101);
    private final Purchase.Line scooter = new Purchase.Line(UUID.randomUUID(), VehicleType.SCOOTER, "S", "B", 199);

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
