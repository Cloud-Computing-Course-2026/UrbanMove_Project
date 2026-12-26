package com.urbanmove.fleet.infrastructure;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class DeliveryMonitor {
    private static final Logger LOG = LoggerFactory.getLogger(DeliveryMonitor.class);
    private final JdbcTemplate db;
    private final AmqpAdmin broker;
    private final boolean pilot;
    private final long threshold;
    private volatile long pending;
    private volatile double oldest;
    private volatile int dead = -1;
    private volatile boolean lag;
    private volatile boolean dlqAlert;

    DeliveryMonitor(JdbcTemplate db, AmqpAdmin broker, MeterRegistry meters,
                    @Value("${fleet.events.pilot-queue:false}") boolean pilot,
                    @Value("${fleet.alert-seconds}") long threshold) {
        this.db = db;
        this.broker = broker;
        this.pilot = pilot;
        this.threshold = threshold;
        meters.gauge("fleet.outbox.pending", this, m -> m.pending);
        meters.gauge("fleet.outbox.oldest.seconds", this, m -> m.oldest);
        meters.gauge("fleet.outbox.alert", this, m -> m.lag ? 1 : 0);
        if (pilot) {
            meters.gauge("fleet.pilot.dlq", this, m -> m.dead);
            meters.gauge("fleet.pilot.alert", this, m -> m.dlqAlert ? 1 : 0);
        }
    }

    @Scheduled(fixedDelayString = "${fleet.monitor-ms:5000}")
    void sample() {
        db.query("""
                SELECT count(*), coalesce(extract(epoch from now() - min(created_at)), 0)
                FROM fleet_outbox WHERE sent_at IS NULL
                """, row -> {
            pending = row.getLong(1);
            oldest = Math.max(0, row.getDouble(2));
        });
        lag = transition("outbox", lag, pending > 0 && oldest >= threshold);
        if (pilot) {
            try {
                var info = broker.getQueueInfo("fleet.pilot.dlq");
                dead = info == null ? -1 : info.getMessageCount();
            } catch (org.springframework.amqp.AmqpException unavailable) {
                dead = -1;
            }
            if (dead >= 0) dlqAlert = transition("dlq", dlqAlert, dead > 0);
        }
    }

    private boolean transition(String signal, boolean previous, boolean active) {
        if (active != previous) LOG.warn("fleet.alert signal={} active={}", signal, active);
        return active;
    }
}
