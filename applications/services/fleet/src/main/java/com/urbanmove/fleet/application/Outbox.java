package com.urbanmove.fleet.application;

import java.util.Optional;
import java.util.UUID;

public interface Outbox {
    record Delivery(UUID id, String type, String payload, UUID lease, int attempts) { }

    Optional<Delivery> claim();
    void sent(Delivery delivery);
    void retry(Delivery delivery, long delayMillis);

    interface Transport {
        void publish(Delivery delivery) throws Exception;
    }
}
