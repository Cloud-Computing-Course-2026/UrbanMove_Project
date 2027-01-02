package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.urbanmove.fleet.application.RelocationProposals;
import com.urbanmove.fleet.application.RelocationDecisions;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import com.urbanmove.fleet.domain.RelocationProposal;
import com.urbanmove.fleet.domain.RelocationProposal.Demand;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v3/fleet/relocation-proposals")
final class RelocationProposalHttp {
    private final RelocationProposals proposals;
    private final ObjectReader reader;
    private final RelocationDecisions decisions;

    RelocationProposalHttp(RelocationProposals proposals, ObjectMapper mapper, RelocationDecisions decisions) {
        this.decisions = decisions;
        this.proposals = proposals;
        this.reader = mapper.readerFor(JsonNode.class)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Receipt(UUID proposalId, String state, int version, Demand request, String reason) {
        Receipt(RelocationProposal proposal) {
            this(proposal.proposalId(), "PENDING", 1, proposal.request(), null);
        }
    }

    record Page(List<Receipt> items, UUID nextAfter) {}

    @PutMapping(path = "/{proposalId}", consumes = "application/json")
    @Requires("fleet.relocation.propose")
    ResponseEntity<Receipt> submit(@PathVariable("proposalId") UUID id, @RequestBody byte[] body,
                                   @RequestAttribute("fleetCaller") FleetAccess.Caller caller) {
        var proposal = new RelocationProposal(id, parse(body));
        boolean created = proposals.submit(proposal, caller.actor());
        var receipt = new Receipt(proposal);
        if (!created) return ResponseEntity.ok(receipt);
        return ResponseEntity.created(URI.create("/api/v3/fleet/relocation-proposals/" + id)).body(receipt);
    }

    @GetMapping("/{proposalId}")
    @Requires("fleet.relocate")
    ResponseEntity<Receipt> get(@PathVariable("proposalId") UUID id) {
        var proposal = proposals.get(id);
        var decision = decisions.decision(id);
        var receipt = decision == null ? new Receipt(proposal)
                : new Receipt(id, decision.phase().name(), 2, proposal.request(), decision.decision().reason());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .eTag("\"proposal-" + id + "-" + receipt.version() + "\"").body(receipt);
    }

    @GetMapping
    @Requires("fleet.relocate")
    Page list(@RequestParam MultiValueMap<String, String> params) {
        if (!Set.of("limit", "after").containsAll(params.keySet())
                || params.values().stream().anyMatch(values -> values.size() != 1)) throw invalid();
        UUID after = params.containsKey("after") ? AssignmentHttp.uuid(params.getFirst("after")) : null;
        try {
            int limit = params.containsKey("limit") ? Integer.parseInt(params.getFirst("limit")) : 25;
            var page = proposals.pending(after, limit);
            return new Page(page.items().stream().map(Receipt::new).toList(), page.nextAfter());
        } catch (NumberFormatException malformed) {
            throw invalid();
        }
    }

    private Demand parse(byte[] body) {
        try {
            JsonNode node = reader.readValue(body);
            if (!node.isObject() || node.size() != 4 || !node.path("vehicleType").isTextual()) throw invalid();
            return new Demand(AssignmentHttp.uuid(node.path("demandWindowId").textValue()),
                    AssignmentHttp.uuid(node.path("originStationId").textValue()),
                    AssignmentHttp.uuid(node.path("destinationStationId").textValue()),
                    VehicleType.valueOf(node.get("vehicleType").textValue()));
        } catch (IOException | IllegalArgumentException malformed) {
            throw invalid();
        }
    }

    private static Failure invalid() {
        return new Failure("BAD_REQUEST", "Invalid relocation proposal or query");
    }
}
