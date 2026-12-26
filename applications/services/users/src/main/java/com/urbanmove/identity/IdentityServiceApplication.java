package com.urbanmove.identity;

import com.urbanmove.identity.tasks.ServiceTokenTask;
import com.urbanmove.identity.tasks.ports.AccessTokens;
import com.urbanmove.identity.tasks.ports.AuthenticationMetrics;
import com.urbanmove.identity.tasks.ports.ServiceCredentials;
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

    /** Se crea aquí y no con @Service: así el caso de uso no depende de Spring (ADR-16). */
    @Bean
    ServiceTokenTask serviceTokenTask(ServiceCredentials credentials, AccessTokens accessTokens,
                                      AuthenticationMetrics metrics) {
        return new ServiceTokenTask(credentials, accessTokens, metrics);
    }
}
