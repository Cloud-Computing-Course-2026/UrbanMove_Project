package com.urbanmove.analytics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class MartsController {
    private static final List<String> MARTS = List.of("mobility", "economy", "maintenance");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public MartsController(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @GetMapping("/api/v1/analytics/marts")
    public Map<String, List<String>> list() {
        return Map.of("marts", MARTS);
    }

    @GetMapping("/api/v1/analytics/marts/{mart}")
    public JsonNode get(@PathVariable("mart") String mart) throws JsonProcessingException {
        if (!MARTS.contains(mart)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown mart");
        }
        List<String> snapshots = jdbc.queryForList(
            "SELECT jsonb_build_object('generation', s.generation, 'mart', s.mart, 'data', s.payload)::text "
                + "FROM analytics.mart_snapshots s JOIN analytics.active_generation a "
                + "ON a.generation = s.generation WHERE a.id = 1 AND s.mart = ?",
            String.class, mart);
        if (snapshots.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "No published snapshot");
        }
        return json.readTree(snapshots.get(0));
    }
}
