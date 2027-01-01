package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.CatalogQuery;
import com.urbanmove.fleet.application.CatalogQuery.Filters;
import com.urbanmove.fleet.domain.Fleet.Vehicle;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ResponseStatusException;

final class CatalogHttp {
    private static final Set<String> PARAMETERS = Set.of("id", "vehicleType", "status", "limit", "cursor");

    private CatalogHttp() { }

    record Response(List<Vehicle> items, String nextCursor) { }

    static CatalogQuery parse(MultiValueMap<String, String> params) {
        return parse(params, CatalogHttp::decode);
    }

    static CatalogQuery parse(MultiValueMap<String, String> params,
                              java.util.function.BiFunction<Filters, String, UUID> decoder) {
        if (!PARAMETERS.containsAll(params.keySet()) ||
                params.values().stream().anyMatch(values -> values.size() != 1 ||
                        values.get(0) == null || values.get(0).isBlank())) {
            throw badRequest();
        }
        try {
            String id = params.getFirst("id");
            String type = params.getFirst("vehicleType");
            String status = params.getFirst("status");
            String size = params.getFirst("limit");
            String cursor = params.getFirst("cursor");
            Filters filters = new Filters(id == null ? null : uuid(id),
                    type == null ? null : VehicleType.valueOf(type),
                    status == null ? null : CatalogQuery.Status.valueOf(status));
            int limit = size == null ? CatalogQuery.DEFAULT_LIMIT : Integer.parseInt(size);
            return new CatalogQuery(filters, cursor == null ? null : decoder.apply(filters, cursor), limit);
        } catch (IllegalArgumentException ex) {
            throw badRequest();
        }
    }

    static Response response(Filters filters, CatalogQuery.Page page) {
        return new Response(page.items(), page.nextAfter() == null ? null : encode(filters, page.nextAfter()));
    }

    private static UUID uuid(String text) {
        UUID id = UUID.fromString(text);
        if (!id.toString().equalsIgnoreCase(text)) throw badRequest();
        return id;
    }

    // A versioned checksum binds the position to the filters, not to the page size.
    // The cursor is not a credential. Every query reapplies the visibility rules.
    private static String encode(Filters filters, UUID last) {
        String key = "fleet:v1:id-asc:" + filters.id() + ":" + filters.vehicleType() + ":" + filters.status() + ":" + last;
        try {
            byte[] checksum = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            byte[] token = ByteBuffer.allocate(2 * Long.BYTES + checksum.length)
                    .putLong(last.getMostSignificantBits()).putLong(last.getLeastSignificantBits())
                    .put(checksum).array();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(token);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static UUID decode(Filters filters, String cursor) {
        if (cursor.length() > 128) throw badRequest();
        ByteBuffer token = ByteBuffer.wrap(Base64.getUrlDecoder().decode(cursor));
        if (token.remaining() < 2 * Long.BYTES) throw badRequest();
        UUID last = new UUID(token.getLong(), token.getLong());
        if (!encode(filters, last).equals(cursor)) throw badRequest();
        return last;
    }

    private static ResponseStatusException badRequest() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid catalog filters, limit or cursor");
    }
}
