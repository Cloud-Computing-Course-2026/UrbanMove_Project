package com.urbanmove.stations;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import com.urbanmove.stations.application.Relocations;
import com.urbanmove.stations.application.StationStore;
import java.time.Clock;

@SpringBootApplication
public class StationsApplication {
    @Bean
    Relocations relocations(StationStore store) {
        return new Relocations(store, Clock.systemUTC());
    }

    public static void main(String[] args) {
        SpringApplication.run(StationsApplication.class, args);
    }
}
