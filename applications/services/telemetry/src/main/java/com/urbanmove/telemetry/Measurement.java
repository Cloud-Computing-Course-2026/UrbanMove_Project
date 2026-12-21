package com.urbanmove.telemetry;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("measurements")
public record Measurement(
    @Id @NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{1,128}") String id,
    @NotBlank String vehicleId,
    @NotNull Instant observedAt,
    @NotNull @Min(0) @Max(100) Integer batteryPercent) {
}
