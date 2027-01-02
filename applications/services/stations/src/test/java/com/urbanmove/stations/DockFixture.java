package com.urbanmove.stations;

import com.urbanmove.stations.application.Relocations;
import com.urbanmove.stations.domain.Relocation.Kind;
import com.urbanmove.stations.domain.Relocation.Observation;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.springframework.boot.SpringApplication;

/** Test-only sensor input. Acknowledge each observation after Stations commits it. */
public final class DockFixture {
    public static void main(String[] args) throws Exception {
        try (var context = SpringApplication.run(StationsApplication.class, args);
             var input = new BufferedReader(new InputStreamReader(System.in))) {
            var service = context.getBean(Relocations.class);
            for (String line; (line = input.readLine()) != null;) {
                String[] fields = line.split(" ");
                UUID movement = UUID.fromString(fields[0]);
                service.observe(new Observation(movement, UUID.fromString(fields[1]), UUID.fromString(fields[2]),
                        UUID.fromString(fields[3]), Kind.valueOf(fields[4]), Long.parseLong(fields[5]), Instant.now()));
                Files.createFile(Path.of(System.getenv("DOCK_ACK_DIR"), movement.toString()));
            }
        }
    }
}
