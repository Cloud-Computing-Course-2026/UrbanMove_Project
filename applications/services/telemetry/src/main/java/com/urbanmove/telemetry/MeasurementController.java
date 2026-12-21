package com.urbanmove.telemetry;

import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/telemetry/measurements")
public class MeasurementController {
    private final MongoTemplate mongo;

    public MeasurementController(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @PostMapping
    public ResponseEntity<Measurement> create(@Valid @RequestBody Measurement measurement) {
        // BSON stores timestamps to millisecond precision; normalize retry comparisons.
        Measurement normalized = new Measurement(measurement.id(), measurement.vehicleId(),
            measurement.observedAt().truncatedTo(java.time.temporal.ChronoUnit.MILLIS), measurement.batteryPercent());
        try {
            mongo.insert(normalized);
            return ResponseEntity.created(URI.create("/api/v1/telemetry/measurements/"
                + normalized.id())).body(normalized);
        } catch (DuplicateKeyException duplicate) {
            Measurement existing = mongo.findById(normalized.id(), Measurement.class);
            if (!normalized.equals(existing)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Measurement id already used");
            }
            return ResponseEntity.ok(existing);
        }
    }

    @GetMapping("/{id}")
    public Measurement get(@PathVariable("id") String id) {
        Measurement measurement = mongo.findById(id, Measurement.class);
        if (measurement == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Measurement not found");
        }
        return measurement;
    }
}
