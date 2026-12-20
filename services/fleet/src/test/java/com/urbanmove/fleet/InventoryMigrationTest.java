package com.urbanmove.fleet;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "FLEET_TEST_DB_URL", matches = ".+")
class InventoryMigrationTest {
    @Test
    void upgradePreservesExistingAssetsOperationsAndAssignmentExclusion() {
        var source = new DriverManagerDataSource(System.getenv("FLEET_TEST_DB_URL"),
                System.getenv("FLEET_TEST_DB_USER"), System.getenv("FLEET_TEST_DB_PASSWORD"));
        var jdbc = new JdbcTemplate(source);
        String schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE SCHEMA " + schema);
        try {
            Flyway.configure().dataSource(source).schemas(schema).target("1").load().migrate();
            UUID id = UUID.randomUUID(), active = UUID.randomUUID(), released = UUID.randomUUID();
            jdbc.update("INSERT INTO " + schema + ".assets VALUES (?, 'BICYCLE', 'ASSIGNED', 7)", id);
            String insert = "INSERT INTO " + schema + ".assignments VALUES (?, ?, ?, ";
            jdbc.update(insert + "CURRENT_TIMESTAMP)", UUID.randomUUID(), id, released);
            jdbc.update(insert + "NULL)", UUID.randomUUID(), id, active);
            jdbc.update("INSERT INTO " + schema + ".fleet_operations(id,operation_type,status,payload)"
                    + " VALUES (?, 'LEGACY', 'DONE', '{}')", active);

            Flyway.configure().dataSource(source).schemas(schema).target("2").load().migrate();
            assertThat(jdbc.queryForObject("SELECT version FROM " + schema + ".assets WHERE id = ?"
                    + " AND status = 'ASSIGNED' AND model IS NULL AND manufacturer IS NULL AND purchase_date IS NULL",
                    Long.class, id)).isEqualTo(7L);
            assertThat(jdbc.queryForList("SELECT operation_id FROM " + schema
                    + ".assignments ORDER BY released_at NULLS FIRST", UUID.class)).containsExactly(active, released);
            assertThat(jdbc.queryForObject("SELECT id FROM " + schema + ".fleet_operations", UUID.class))
                    .isEqualTo(active);
            assertThatThrownBy(() -> jdbc.update(insert + "NULL)", UUID.randomUUID(), id, UUID.randomUUID()))
                    .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        } finally {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }
}
