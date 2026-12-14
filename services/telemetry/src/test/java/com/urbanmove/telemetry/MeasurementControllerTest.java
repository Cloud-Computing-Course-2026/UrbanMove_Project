package com.urbanmove.telemetry;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MeasurementControllerTest {
    @Test
    void retriesCompareThePersistedMillisecondPrecision() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MeasurementController controller = new MeasurementController(mongo);
        Measurement input = new Measurement("one", "vehicle",
            Instant.parse("2026-12-14T10:00:00.123456Z"), 75);
        Measurement persisted = new Measurement("one", "vehicle",
            Instant.parse("2026-12-14T10:00:00.123Z"), 75);
        when(mongo.insert(any(Measurement.class))).thenThrow(new DuplicateKeyException("duplicate"));
        when(mongo.findById("one", Measurement.class)).thenReturn(persisted);
        assertEquals(HttpStatus.OK, controller.create(input).getStatusCode());
    }

    @Test
    void reusedIdWithDifferentMeasurementReturnsConflict() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MeasurementController controller = new MeasurementController(mongo);
        Measurement persisted = new Measurement("one", "vehicle", Instant.EPOCH, 75);
        when(mongo.insert(any(Measurement.class))).thenThrow(new DuplicateKeyException("duplicate"));
        when(mongo.findById("one", Measurement.class)).thenReturn(persisted);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> controller.create(new Measurement("one", "other", Instant.EPOCH, 75)));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }
}
