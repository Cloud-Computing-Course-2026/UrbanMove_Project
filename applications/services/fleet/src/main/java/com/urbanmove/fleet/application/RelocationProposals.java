package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.RelocationProposal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class RelocationProposals {
    public interface Store {
        enum Outcome { CREATED, REPLAY, CONFLICT }
        Outcome insertOnce(RelocationProposal proposal, String actor);
        Optional<RelocationProposal> find(UUID id);
        List<RelocationProposal> pending(UUID after, int count);
    }

    public record Page(List<RelocationProposal> items, UUID nextAfter) {}

    private final Store store;

    public RelocationProposals(Store store) {
        this.store = store;
    }

    public boolean submit(RelocationProposal proposal, String actor) {
        return switch (store.insertOnce(proposal, actor)) {
            case CREATED -> true;
            case REPLAY -> false;
            case CONFLICT -> throw new Failure("CONFLICT", "Proposal ID or demand route already used");
        };
    }

    public RelocationProposal get(UUID id) {
        return store.find(id).orElseThrow(() -> new Failure("NOT_FOUND", "Unknown relocation proposal"));
    }

    public Page pending(UUID after, int limit) {
        if (limit < 1 || limit > 100) throw new Failure("BAD_REQUEST", "Limit must be between 1 and 100");
        var rows = store.pending(after, limit + 1);
        if (rows.size() <= limit) return new Page(rows, null);
        return new Page(rows.subList(0, limit), rows.get(limit - 1).proposalId());
    }
}
