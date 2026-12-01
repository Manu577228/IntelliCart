package com.intellicart;

import java.sql.SQLException;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HealthController {
    private final ObjectProvider<DataSource> dataSource;

    HealthController(ObjectProvider<DataSource> dataSource) {
        this.dataSource = dataSource;
    }

    @GetMapping({"/health", "/actuator/health"})
    ResponseEntity<Map<String, String>> health() {
        DataSource database = dataSource.getIfAvailable();
        if (database == null) {
            return ResponseEntity.ok(Map.of("status", "UP"));
        }
        try (var connection = database.getConnection()) {
            if (connection.isValid(1)) {
                return ResponseEntity.ok(Map.of("status", "UP"));
            }
        } catch (SQLException ignored) {
            // The health response exposes no connection details.
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("status", "DOWN"));
    }
}
