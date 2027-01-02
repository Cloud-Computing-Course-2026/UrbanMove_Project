package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.RelocationProposals.Store;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import com.urbanmove.fleet.domain.RelocationProposal;
import com.urbanmove.fleet.domain.RelocationProposal.Demand;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class JdbcRelocationProposals implements Store {
    private static final RowMapper<RelocationProposal> ROW = (rs, row) -> new RelocationProposal(
            rs.getObject("proposal_id", UUID.class), new Demand(rs.getObject("demand_window_id", UUID.class),
            rs.getObject("origin_station_id", UUID.class), rs.getObject("destination_station_id", UUID.class),
            VehicleType.valueOf(rs.getString("vehicle_type"))));

    private final JdbcTemplate db;

    JdbcRelocationProposals(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    @Transactional
    public Outcome insertOnce(RelocationProposal proposal, String actor) {
        Demand demand = proposal.request();
        int inserted = db.update("""
                INSERT INTO relocation_proposals
                    (proposal_id, demand_window_id, origin_station_id, destination_station_id, vehicle_type, submitted_by)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, proposal.proposalId(), demand.demandWindowId(), demand.originStationId(),
                demand.destinationStationId(), demand.vehicleType().name(), actor);
        if (inserted == 1) return Outcome.CREATED;
        // A separate READ COMMITTED statement sees the concurrent winner after the unique check waits.
        return find(proposal.proposalId()).filter(proposal::equals).isPresent() ? Outcome.REPLAY : Outcome.CONFLICT;
    }

    @Override
    public Optional<RelocationProposal> find(UUID id) {
        return db.query("SELECT * FROM relocation_proposals WHERE proposal_id = ?", ROW, id).stream().findFirst();
    }

    @Override
    public List<RelocationProposal> pending(UUID after, int count) {
        String pending = """
                SELECT * FROM relocation_proposals p
                WHERE NOT EXISTS (SELECT 1 FROM relocation_decisions d
                                  WHERE d.proposal_id=p.proposal_id AND d.phase IN ('ACCEPTED','REJECTED'))
                """;
        if (after == null) {
            return db.query(pending + " ORDER BY proposal_id LIMIT ?", ROW, count);
        }
        return db.query(pending + " AND proposal_id > ? ORDER BY proposal_id LIMIT ?",
                ROW, after, count);
    }
}
