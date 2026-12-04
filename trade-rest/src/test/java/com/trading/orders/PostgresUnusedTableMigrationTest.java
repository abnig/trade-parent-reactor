package com.trading.orders;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import com.trading.support.PostgresTestDatabase;

class PostgresUnusedTableMigrationTest {
    private JdbcTemplate jdbc;
    private DataSource source;
    private String schema;

    @BeforeEach
    void setupV15() throws Exception {
        DriverManagerDataSource database = PostgresTestDatabase.dataSource("order_test");
        schema = "retired_tables_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(database).execute("CREATE SCHEMA " + schema);
        Properties properties = new Properties();
        properties.setProperty("currentSchema", schema);
        database.setConnectionProperties(properties);
        source = database;
        jdbc = new JdbcTemplate(source);
        for (String file : List.of("V2__spring_batch_schema.sql", "V3__application_schema.sql",
                "V5__create_app_user.sql", "V6__portfolio_ownership.sql",
                "V7__password_recovery.sql", "V8__user_profile_hint.sql")) {
            jdbc.execute(new ClassPathResource("db/migration/" + file)
                    .getContentAsString(StandardCharsets.UTF_8));
        }
        // V4's independent chat DDL only: pgvector is unrelated to this cleanup.
        String aiSchema = new ClassPathResource("db/migration/V4__spring_ai_schema.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        jdbc.execute(aiSchema.substring(0, aiSchema.indexOf(';') + 1));
        migration("15").migrate();
    }

    private Flyway migration(String target) {
        return Flyway.configure().dataSource(source).defaultSchema(schema)
                .locations("classpath:db/migration").baselineOnMigrate(true)
                .baselineVersion("8").target(target).load();
    }

    @AfterEach
    void cleanup() {
        if (jdbc != null) jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    private boolean exists(String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT to_regclass(?) IS NOT NULL", Boolean.class, schema + "." + table));
    }

    @Test
    void dropsOnlyRetiredTablesAndPreservesFrameworkAndApplicationTables() {
        jdbc.update("""
                INSERT INTO spring_ai_chat_memory (conversation_id, content, type, "timestamp", sequence_id)
                VALUES ('synthetic', 'retained framework memory', 'USER', CURRENT_TIMESTAMP, 1)
                """);
        Flyway flyway = migration("16");
        assertEquals(1, flyway.migrate().migrationsExecuted);
        flyway.validate();
        assertEquals(0, flyway.migrate().migrationsExecuted);
        for (String table : List.of("coin_import_file", "coin_import_file_fund", "coin_import_period",
                "coin_import_row", "coin_order_identity", "mutual_fund_order")) {
            assertFalse(exists(table), table);
        }
        for (String table : List.of("flyway_schema_history", "spring_ai_chat_memory", "ledger_balances", "ledger_records",
                "mutual_fund", "mutual_fund_broker_account", "mutual_fund_txn", "mutual_fund_value",
                "password_reset_token", "recovery_answer", "recovery_challenge", "recovery_rate_limit",
                "roles", "trade_records", "user_details", "user_roles", "users", "batch_job_instance")) {
            assertTrue(exists(table), table);
        }
        assertEquals("retained framework memory", jdbc.queryForObject("""
                SELECT content FROM spring_ai_chat_memory
                WHERE conversation_id = 'synthetic' AND sequence_id = 1
                """, String.class));
    }

    @Test
    void nonemptyTableAbortsWithoutDroppingAnyRetiredTable() {
        Long accountId = jdbc.queryForObject("""
                INSERT INTO mutual_fund_broker_account (broker_name, account_id)
                VALUES ('Synthetic broker', 'synthetic-account') RETURNING broker_account_id
                """, Long.class);
        Long fundId = jdbc.queryForObject("""
                INSERT INTO mutual_fund (broker_account_id, mutual_fund_name)
                VALUES (?, 'Synthetic fund') RETURNING mutual_fund_id
                """, Long.class, accountId);
        Long orderId = jdbc.queryForObject("""
                INSERT INTO mutual_fund_order (mutual_fund_id)
                VALUES (?) RETURNING mutual_fund_order_id
                """, Long.class, fundId);
        FlywayException failure = assertThrows(FlywayException.class, () -> migration("16").migrate());
        assertTrue(failure.getMessage().contains("V16 refuses to drop nonempty table"));
        assertTrue(failure.getMessage().contains("mutual_fund_order"));
        assertTrue(exists("coin_order_identity"));
        assertTrue(exists("coin_import_file"));
        assertTrue(exists("mutual_fund_order"));
        assertEquals(orderId, jdbc.queryForObject("SELECT mutual_fund_order_id FROM mutual_fund_order", Long.class));
        assertEquals("15", migration("15").info().current().getVersion().getVersion());
    }

    @Test
    void unexpectedDependencyRollsBackEarlierDrops() {
        jdbc.execute("CREATE VIEW external_order_report AS SELECT * FROM mutual_fund_order");
        assertThrows(FlywayException.class, () -> migration("16").migrate());
        assertTrue(exists("coin_order_identity"));
        assertTrue(exists("coin_import_file"));
        assertTrue(exists("mutual_fund_order"));
        assertTrue(exists("external_order_report"));
    }
}
