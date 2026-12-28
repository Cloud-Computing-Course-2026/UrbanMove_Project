package com.urbanmove.fleet;

import com.urbanmove.fleet.application.PurchaseStore;
import com.urbanmove.fleet.application.Purchases;
import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.application.FleetService;
import com.urbanmove.fleet.application.FleetStore;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class FleetApplication {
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
