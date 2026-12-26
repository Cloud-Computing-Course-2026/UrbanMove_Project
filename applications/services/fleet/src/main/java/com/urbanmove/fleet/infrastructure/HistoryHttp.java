package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.application.VehicleHistory.Entry;
import com.urbanmove.fleet.domain.Fleet.Failure;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
public class HistoryHttp {
    public record Page(List<Entry> items, String nextCursor) { }
    private final FleetOperations fleet;

    public HistoryHttp(FleetOperations fleet) { this.fleet = fleet; }

    @GetMapping("/api/${fleet.api-version:v2}/fleet/vehicles/{id}/history")
    @Requires("fleet.audit")
    public Page history(@PathVariable("id") UUID id, @RequestParam MultiValueMap<String, String> params) {
        if (!Set.of("limit", "cursor").containsAll(params.keySet())
                || params.values().stream().anyMatch(values -> values.size() != 1)) throw invalid();
        int limit;
        long after = -1;
        try {
            limit = params.containsKey("limit") ? Integer.parseInt(params.getFirst("limit")) : 25;
            if (params.containsKey("cursor")) {
                String cursor = params.getFirst("cursor");
                if (cursor.length() > 128) throw invalid();
                String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
                after = Long.parseLong(raw.substring(raw.lastIndexOf(':') + 1));
                if (after < 0 || !encode(id, after).equals(cursor)) throw invalid();
            }
        } catch (IllegalArgumentException ex) {
            throw invalid();
        }
        var entries = fleet.history(id, after, limit);
        if (entries.size() <= limit) return new Page(entries, null);
        return new Page(entries.subList(0, limit), encode(id, entries.get(limit - 1).version()));
    }

    private static String encode(UUID id, long version) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((id + ":" + version).getBytes(StandardCharsets.US_ASCII));
    }

    private static Failure invalid() { return new Failure("BAD_REQUEST", "Invalid history query"); }
}
