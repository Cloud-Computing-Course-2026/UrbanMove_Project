package com.urbanmove.fleet.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.ResultSet;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

class DeliveryMonitorTest {
    @Test
    void lagAndQuarantineFireAndRecoverWithoutIdLabels() throws Exception {
        JdbcTemplate db = mock(JdbcTemplate.class);
        ResultSet row = mock(ResultSet.class);
        doAnswer(call -> {
            call.getArgument(1, RowCallbackHandler.class).processRow(row);
            return null;
        }).when(db).query(anyString(), any(RowCallbackHandler.class));
        when(row.getLong(1)).thenReturn(1L, 1L, 0L);
        when(row.getDouble(2)).thenReturn(10d, 60d, 0d);
        AmqpAdmin broker = mock(AmqpAdmin.class);
        when(broker.getQueueInfo("fleet.pilot.dlq")).thenReturn(
                new QueueInformation("fleet.pilot.dlq", 0, 0),
                new QueueInformation("fleet.pilot.dlq", 1, 0),
                new QueueInformation("fleet.pilot.dlq", 0, 0));
        var meters = new SimpleMeterRegistry();
        var monitor = new DeliveryMonitor(db, broker, meters, true, 60);
        for (int expected : new int[]{0, 1, 0}) {
            monitor.sample();
            assertThat(meters.get("fleet.outbox.alert").gauge().value()).isEqualTo(expected);
            assertThat(meters.get("fleet.pilot.alert").gauge().value()).isEqualTo(expected);
        }
        meters.getMeters().forEach(m -> assertThat(m.getId().getTags()).isEmpty());
    }
}
