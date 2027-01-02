package com.urbanmove.fleet;

import com.urbanmove.fleet.application.PurchaseStore;
import com.urbanmove.fleet.application.Purchases;
import com.urbanmove.fleet.application.RelocationProposals;
import com.urbanmove.fleet.application.RelocationDecisions;
import com.urbanmove.fleet.application.StationHolds;
import com.urbanmove.fleet.application.RelocationCommands;
import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.application.FleetService;
import com.urbanmove.fleet.application.FleetStore;
import com.urbanmove.fleet.application.HandoffStore;
import com.urbanmove.fleet.application.Handoffs;
import com.urbanmove.fleet.application.ZoneMembership;
import com.urbanmove.fleet.application.ZoneSearch;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class FleetApplication {
    @Bean
    RelocationCommands relocationCommands(RelocationCommands.Store store, FleetStore fleet,
                                          RelocationDecisions.Store decisions, StationHolds stations) {
        return new RelocationCommands(store, fleet, decisions, stations);
    }

    @Bean
    RelocationDecisions relocationDecisions(RelocationDecisions.Store store, FleetStore fleet,
                                            StationHolds stations, RelocationProposals proposals) {
        return new RelocationDecisions(store, fleet, stations, proposals);
    }

    @Bean
    RelocationProposals relocationProposals(RelocationProposals.Store store) {
        return new RelocationProposals(store);
    }

    @Bean
    ZoneSearch zoneSearch(FleetOperations fleet,
            ZoneMembership membership,
            @Value("${FLEET_ZONE_TIMEOUT_MS:5000}") long timeoutMs) {
        return new ZoneSearch(fleet, membership, System::nanoTime,
                Duration.ofMillis(timeoutMs));
    }

    @Bean
    Handoffs handoffs(FleetStore store, HandoffStore controls, FleetOperations operations) {
        return new Handoffs(store, controls, operations);
    }

    @Bean
    FleetOperations fleetOperations(FleetStore store) {
        return new FleetService(store);
    }

    @Bean
    Purchases purchases(PurchaseStore store) {
        return new Purchases(store);
    }

    public static void main(String[] args) {
        SpringApplication.run(FleetApplication.class, args);
    }
}
