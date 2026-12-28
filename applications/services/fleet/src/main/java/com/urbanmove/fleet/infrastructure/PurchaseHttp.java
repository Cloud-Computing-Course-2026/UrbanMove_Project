package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.urbanmove.fleet.application.Purchases;
import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import com.urbanmove.fleet.domain.Purchase;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name = "fleet.api-version", havingValue = "v2", matchIfMissing = true)
@RequestMapping("/api/v2/fleet/purchases")
final class PurchaseHttp {
    private final Purchases purchases;

    PurchaseHttp(Purchases purchases) {
        this.purchases = purchases;
    }

    record Receipt(UUID batchId, String supplier, LocalDate purchaseDate, String currency,
                   List<Purchase.Line> vehicles, long totalCostMinor) {
        Receipt(Purchase p) {
            this(p.batchId(), p.supplier(), p.purchaseDate(), p.currency(), p.vehicles(), p.totalCostMinor());
        }
    }

    @GetMapping("/{batchId}")
    @Requires("fleet.purchase")
    Receipt get(@PathVariable("batchId") String batchId) {
        return new Receipt(purchases.get(identifier(batchId)));
    }

    @PutMapping("/{batchId}")
    @Requires("fleet.purchase")
    ResponseEntity<Receipt> put(@PathVariable("batchId") String batchId, @RequestBody JsonNode body,
                                @RequestAttribute("fleetCaller") FleetAccess.Caller caller) {
        Purchase purchase = parse(identifier(batchId), body);
        var receipt = new Receipt(purchase);
        if (!purchases.acquire(purchase, caller.actor())) return ResponseEntity.ok(receipt);
        return ResponseEntity.created(URI.create("/api/v2/fleet/purchases/" + batchId)).body(receipt);
    }

    private static Purchase parse(UUID batchId, JsonNode body) {
        var items = body.path("vehicles");
        if (!body.isObject() || body.size() != 4 || !items.isArray() || items.size() > Purchase.MAX_LINES) {
            throw invalid();
        }
        try {
            var lines = new ArrayList<Purchase.Line>();
            for (var item : items) {
                var cost = item.path("unitCostMinor");
                if (!item.isObject() || item.size() != 5 || !cost.isIntegralNumber() || !cost.canConvertToLong()) {
                    throw invalid();
                }
                String id = field(item, "vehicleId");
                lines.add(new Purchase.Line(identifier(id), VehicleType.valueOf(field(item, "vehicleType")),
                        field(item, "model"), field(item, "manufacturer"), cost.longValue()));
            }
            String date = field(body, "purchaseDate");
            if (date.length() != 10) throw invalid();
            return new Purchase(batchId, field(body, "supplier"), LocalDate.parse(date),
                    field(body, "currency"), lines);
        } catch (IllegalArgumentException | DateTimeParseException malformed) {
            throw invalid();
        }
    }

    private static UUID identifier(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value)) throw invalid();
            return id;
        } catch (IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private static String field(JsonNode body, String name) {
        if (!body.path(name).isTextual()) throw invalid();
        return body.get(name).textValue();
    }

    private static Failure invalid() {
        return new Failure("BAD_REQUEST", "Invalid purchase fields");
    }
}
