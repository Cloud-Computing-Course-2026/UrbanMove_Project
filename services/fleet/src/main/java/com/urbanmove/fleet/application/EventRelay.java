package com.urbanmove.fleet.application;

import java.util.concurrent.ThreadLocalRandom;

/** Each claim is committed before any network I/O. A lost ack may cause redelivery. */
public final class EventRelay {
    private final Outbox outbox;
    private final Outbox.Transport transport;

    public EventRelay(Outbox outbox, Outbox.Transport transport) {
        this.outbox = outbox;
        this.transport = transport;
    }

    public boolean sendNext() throws Exception {
        var next = outbox.claim();
        if (next.isEmpty()) return false;
        var delivery = next.get();
        try {
            transport.publish(delivery);
        } catch (Exception failure) {
            long cap = Math.min(60_000L, 500L << Math.min(7, delivery.attempts()));
            outbox.retry(delivery, ThreadLocalRandom.current().nextLong(cap / 2, cap + 1));
            throw failure;
        }
        outbox.sent(delivery);
        return true;
    }
}
