package com.urbanmove.geolocation;

import com.urbanmove.geolocation.application.GeofenceRules;
import com.urbanmove.geolocation.application.ParkingCheck;
import com.urbanmove.geolocation.application.ZoneCatalog;
import com.urbanmove.geolocation.application.ZoneRepository;
import java.util.UUID;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class GeolocationApplication {
    @Bean
    ZoneCatalog zoneCatalog(ZoneRepository zones, GeofenceRules geofences) {
        return new ZoneCatalog(zones, geofences, UUID::randomUUID);
    }

    @Bean
    ParkingCheck parkingCheck(ZoneRepository zones, GeofenceRules geofences) {
        return new ParkingCheck(zones, geofences);
    }

    public static void main(String[] args) {
        SpringApplication.run(GeolocationApplication.class, args);
    }
}
