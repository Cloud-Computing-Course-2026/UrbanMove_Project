package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.CatalogQuery.Filters;
import com.urbanmove.fleet.application.ZoneSearch;
import com.urbanmove.fleet.domain.Fleet.Failure;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
class ZoneSearchHttp {
    private final ZoneSearch search;
    private final String secret;

    ZoneSearchHttp(ZoneSearch search, @Value("${FLEET_CLIENT_SECRET:}") String secret) {
        this.search = search;
        this.secret = secret;
    }

    @GetMapping("/api/v3/fleet/zones/{zoneId}/available-vehicles")
    @Requires("fleet.read")
    public ResponseEntity<CatalogHttp.Response> available(@PathVariable("zoneId") UUID zone,
            @RequestParam MultiValueMap<String, String> params) {
        if (params.containsKey("status")) throw new Failure("BAD_REQUEST", "Status is fixed for zone search");
        var query = CatalogHttp.parse(params, (filters, cursor) -> decode(zone, filters, cursor));
        var page = search.find(zone, query);
        String next = page.nextAfter() == null ? null : encode(zone, query.filters(), page.nextAfter());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CatalogHttp.Response(page.items(), next));
    }

    // Domain-separated, shared across Fleet replicas. Changing the service secret invalidates old cursors.
    private String encode(UUID zone, Filters filters, UUID last) {
        if (secret.isBlank()) throw new Failure("ZONE_UNAVAILABLE", "Zone search is not configured");
        String context = "fleet:v3:available-by-zone:" + zone + ":" + filters.id() + ":" + filters.vehicleType() + ":" + last;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signature = mac.doFinal(context.getBytes(StandardCharsets.UTF_8));
            byte[] bytes = ByteBuffer.allocate(16 + signature.length).putLong(last.getMostSignificantBits())
                    .putLong(last.getLeastSignificantBits()).put(signature).array();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private UUID decode(UUID zone, Filters filters, String token) {
        if (token.length() != 64) throw new IllegalArgumentException();
        ByteBuffer bytes = ByteBuffer.wrap(Base64.getUrlDecoder().decode(token));
        UUID last = new UUID(bytes.getLong(), bytes.getLong());
        if (!MessageDigest.isEqual(encode(zone, filters, last).getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8))) throw new IllegalArgumentException();
        return last;
    }
}
