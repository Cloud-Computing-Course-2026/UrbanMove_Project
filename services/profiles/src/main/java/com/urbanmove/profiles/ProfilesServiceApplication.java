package com.urbanmove.profiles;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class ProfilesServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(ProfilesServiceApplication.class, args);
    }

    /** Reloj inyectable (UTC): permite controlar el tiempo en los tests (caducidad de tokens, fechas de baja). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
