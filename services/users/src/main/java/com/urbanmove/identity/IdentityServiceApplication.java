package com.urbanmove.identity;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ComponentScan(basePackages = {"com.urbanmove.identity", "com.urbanmove.profiles"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                pattern = "com[.]urbanmove[.]profiles[.](ProfilesServiceApplication|observability[.]CorrelationFilter)"))
@EnableScheduling // necesario para OutboxPublisher (@Scheduled)
public class IdentityServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(IdentityServiceApplication.class, args);
    }

    /** Reloj inyectable (UTC): permite controlar el tiempo en los tests de reintentos. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
