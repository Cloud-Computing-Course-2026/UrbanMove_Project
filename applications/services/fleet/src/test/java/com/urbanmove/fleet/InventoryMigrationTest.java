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
    void upgradeReservesLegacyOrdersAndPreservesEarlierReceipts() {
        var source = new DriverManagerDataSource(System.getenv("FLEET_TEST_DB_URL"),
                System.getenv("FLEET_TEST_DB_USER"), System.getenv("FLEET_TEST_DB_PASSWORD"));
        var jdbc = new JdbcTemplate(source);
        String schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE SCHEMA " + schema);
        try {
            Flyway.configure().dataSource(source).schemas(schema).target("2").load().migrate();
            UUID id = UUID.randomUUID(), work = UUID.randomUUID(), key = UUID.randomUUID();
            jdbc.update("INSERT INTO " + schema + ".assets(id, vehicle_type, status, version, work_order_id)"
                    + " VALUES (?, 'BICYCLE', 'WITHDRAWN', 3, ?)", id, work);
            jdbc.update("INSERT INTO " + schema + ".inventory_changes"
                    + " (actor, request_key, vehicle_id, action, expected_version, request_body, result)"
                    + " VALUES ('local', ?, ?, 'EDIT', 2, '{}', jsonb_build_object('version', 3))", key, id);

            Flyway.configure().dataSource(source).schemas(schema).target("3").load().migrate();
            assertThat(jdbc.queryForObject("SELECT vehicle_id FROM " + schema
                    + ".withdrawal_orders WHERE work_order_id = ?", UUID.class, work)).isEqualTo(id);
            assertThat(jdbc.queryForObject("SELECT result->>'version' FROM " + schema
                    + ".inventory_changes WHERE request_key = ?", String.class, key)).isEqualTo("3");
            assertThatThrownBy(() -> jdbc.update("INSERT INTO " + schema
                    + ".withdrawal_orders VALUES (?, ?)", work, id))
                    .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
            Flyway.configure().dataSource(source).schemas(schema).target("4").load().migrate();
            Flyway.configure().dataSource(source).schemas(schema).target("5").load().migrate();
            Flyway.configure().dataSource(source).schemas(schema).target("8").load().migrate();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".fleet_purchases", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".fleet_purchase_items", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT version FROM " + schema + ".assets WHERE id=?", Long.class, id))
                    .isEqualTo(3L);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema
                    + ".assignments WHERE holder IS NOT NULL", Integer.class)).isZero();
            Flyway.configure().dataSource(source).schemas(schema).target("10").load().migrate();
            assertThat(jdbc.queryForObject("SELECT operation FROM " + schema
                    + ".vehicle_history WHERE vehicle_id = ?", String.class, id)).isEqualTo("BASELINE");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".fleet_outbox", Integer.class)).isZero();
        } finally {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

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
            Flyway.configure().dataSource(source).schemas(schema).target("4").load().migrate();
            Flyway.configure().dataSource(source).schemas(schema).target("5").load().migrate();
            Flyway.configure().dataSource(source).schemas(schema).target("8").load().migrate();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".fleet_purchases", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".fleet_purchase_items", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT version FROM " + schema + ".assets WHERE id=?", Long.class, id))
                    .isEqualTo(7L);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema
                    + ".assignments WHERE holder IS NOT NULL", Integer.class)).isZero();
            Flyway.configure().dataSource(source).schemas(schema).target("10").load().migrate();
            assertThat(jdbc.queryForList("SELECT control_version FROM " + schema
                    + ".assignments WHERE holder IS NULL ORDER BY released_at NULLS FIRST", Long.class))
                    .containsExactly(0L, 1L);
            assertThat(jdbc.queryForObject("SELECT operation FROM " + schema
                    + ".vehicle_history WHERE vehicle_id = ?", String.class, id)).isEqualTo("BASELINE");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".fleet_outbox", Integer.class)).isZero();
        } finally {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }
}
