package com.urbanmove.reservations.infrastructure.fleet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.reservations.application.FleetAssignments;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class FleetConfiguration {
    @Bean
    FleetAssignments fleetAssignments(ObjectMapper json, Clock clock, MeterRegistry registry,
                                      @Value("${reservations.fleet.url}") String fleetUrl,
                                      @Value("${reservations.identity.url}") String identityUrl,
                                      @Value("${reservations.identity.client-id}") String clientId,
                                      @Value("${reservations.identity.client-secret}") String clientSecret,
                                      @Value("${reservations.http.connect-timeout}") Duration connectTimeout,
                                      @Value("${reservations.http.response-timeout}") Duration responseTimeout) {
        HttpCalls http = new HttpCalls(connectTimeout, responseTimeout);
        ServiceTokens tokens = new ServiceTokens(http, json, clock, identityUrl, clientId, clientSecret);
        return new MeteredFleetAssignments(new FleetV3Assignments(http, tokens, json, fleetUrl), registry);
    }
}
