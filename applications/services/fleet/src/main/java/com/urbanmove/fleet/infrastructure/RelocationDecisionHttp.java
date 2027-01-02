package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.urbanmove.fleet.application.RelocationDecisions;
import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.RelocationDecision;
import com.urbanmove.fleet.domain.RelocationDecision.Order;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v3/fleet")
final class RelocationDecisionHttp {
    private static final Pattern TAG = Pattern.compile("\"proposal-([0-9a-f-]{36})-([1-9][0-9]*)\"");
    private final RelocationDecisions decisions;
    private final ObjectReader reader;

    RelocationDecisionHttp(RelocationDecisions decisions, ObjectMapper json) {
        this.decisions = decisions;
        reader = json.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Receipt(UUID proposalId, String state, int version, Order order, String reason) {}

    @ExceptionHandler({org.springframework.dao.DataAccessException.class,
            org.springframework.transaction.TransactionException.class})
    ResponseEntity<org.springframework.http.ProblemDetail> uncertain() {
        return ResponseEntity.status(503).header("Retry-After", "1")
                .body(org.springframework.http.ProblemDetail.forStatusAndDetail(
                        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "Retry the same decision"));
    }

    @GetMapping("/relocation-orders/{orderId}")
    @Requires("fleet.relocate")
    ResponseEntity<Order> get(@PathVariable("orderId") UUID id) {
        var order = decisions.order(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .eTag("\"order-" + id + "-" + order.version() + "\"").body(order);
    }

    @PutMapping(path = "/relocation-proposals/{proposalId}/decision", consumes = "application/json")
    @Requires("fleet.relocate")
    ResponseEntity<Receipt> decide(@PathVariable("proposalId") UUID id, @RequestBody byte[] body,
                                    @RequestAttribute("fleetCaller") FleetAccess.Caller caller,
                                    HttpServletRequest request) {
        var tags = Collections.list(request.getHeaders("If-Match"));
        if (tags.isEmpty()) throw new Failure("PRECONDITION_REQUIRED", "If-Match required");
        var tag = TAG.matcher(tags.get(0));
        if (tags.size() != 1 || !tag.matches()) throw invalid();
        long expected;
        try {
            expected = Long.parseLong(tag.group(2));
        } catch (NumberFormatException malformed) {
            throw invalid();
        }
        var decision = parse(id, UUID.fromString(caller.actor().substring("user:".length())), body);
        var result = decisions.decide(decision, AssignmentHttp.uuid(tag.group(1)), expected);
        var receipt = new Receipt(id, result.value().phase().name(), 2,
                decision.reason() == null ? decisions.originalOrder(decision) : null, decision.reason());
        return ResponseEntity.status(result.created() ? 201 : 200).body(receipt);
    }

    private RelocationDecision parse(UUID id, UUID actor, byte[] bytes) {
        try {
            JsonNode body = reader.readValue(bytes);
            String action = body.path("decision").textValue();
            if ("REJECT".equals(action) && body.size() == 2 && body.path("reason").isTextual()) {
                return new RelocationDecision(id, actor, null, null, null, body.get("reason").textValue());
            }
            JsonNode version = body.path("vehicleVersion");
            if (!"ACCEPT".equals(action) || body.size() != 5 || !version.isIntegralNumber()
                    || !version.canConvertToLong()) throw invalid();
            if (!actor.equals(AssignmentHttp.uuid(body.path("responsibleId").textValue()))) {
                throw new Failure("FORBIDDEN", "Only the responsible operator may accept");
            }
            return new RelocationDecision(id, actor, AssignmentHttp.uuid(body.path("vehicleId").textValue()),
                    version.longValue(), AssignmentHttp.uuid(body.path("evidenceId").textValue()), null);
        } catch (IOException malformed) {
            throw invalid();
        }
    }

    private static Failure invalid() { return new Failure("BAD_REQUEST", "Invalid decision or proposal ETag"); }
}
