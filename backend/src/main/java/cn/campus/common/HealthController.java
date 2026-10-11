package cn.campus.common;

import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final JdbcTemplate jdbc;
    private final ApplicationAvailability availability;
    public HealthController(JdbcTemplate jdbc, ApplicationAvailability availability) { this.jdbc = jdbc; this.availability = availability; }
    @GetMapping("/api/health") ResponseEntity<?> health() {
        if (availability.getReadinessState() != ReadinessState.ACCEPTING_TRAFFIC)
            return ResponseEntity.status(503).body(ApiResponse.of(Map.of("status", "STARTING")));
        jdbc.queryForObject("SELECT 1", Integer.class);
        return ResponseEntity.ok(ApiResponse.of(Map.of("status", "UP", "application", "campus-server")));
    }
}
