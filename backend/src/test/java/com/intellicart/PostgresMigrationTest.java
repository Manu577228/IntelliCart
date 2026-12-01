package com.intellicart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class PostgresMigrationTest {
    @Container
    static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void migratesIdempotentlyAndRejectsCrossHouseholdInventoryReferences() throws Exception {
        var flyway = Flyway.configure().dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword()).load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(6);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        try (var connection = DriverManager.getConnection(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword());
             var statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO households (id, name) VALUES
                    ('10000000-0000-4000-8000-000000000001', 'First household'),
                    ('10000000-0000-4000-8000-000000000002', 'Second household');
                INSERT INTO pantry_items (id, household_id, ingredient, unit, quantity)
                    VALUES ('20000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', 'Rice', 'G', 500);
                """);
            assertThatThrownBy(() -> statement.executeUpdate("""
                INSERT INTO inventory_movements (id, household_id, pantry_item_id, delta, reason)
                    VALUES ('30000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000002',
                        '20000000-0000-4000-8000-000000000001', -100, 'CONSUMED');
                """)).isInstanceOfSatisfying(SQLException.class, failure -> assertThat(failure.getSQLState()).isEqualTo("23503"));
        }
    }
}
