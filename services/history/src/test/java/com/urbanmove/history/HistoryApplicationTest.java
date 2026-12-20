package com.urbanmove.history;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class HistoryApplicationTest {
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void migrationsCreateTheHistoryTables() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_history_entries", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM processed_events", Integer.class)).isZero();
    }
}
