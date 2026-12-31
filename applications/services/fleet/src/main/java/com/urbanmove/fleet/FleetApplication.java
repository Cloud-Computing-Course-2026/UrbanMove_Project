package com.urbanmove.fleet;

import com.urbanmove.fleet.application.PurchaseStore;
import com.urbanmove.fleet.application.Purchases;
import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.application.FleetService;
import com.urbanmove.fleet.application.FleetStore;
import com.urbanmove.fleet.application.HandoffStore;
import com.urbanmove.fleet.application.Handoffs;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class FleetApplication {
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
