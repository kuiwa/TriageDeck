package com.triagedeck.invest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

class InvestMigrationIT {

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "docker is required for InvestMigrationIT");
        PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16"));
        postgres.start();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void should_create_all_invest_tables() {
        List<String> tables = jdbc.queryForList(
                "select table_name from information_schema.tables "
                        + "where table_schema = 'public' and table_name like 'invest_%'", String.class);
        assertThat(tables).contains(
                "invest_watchlist", "invest_trade", "invest_position", "invest_alert_rule",
                "invest_ai_setting", "invest_prompt_version", "invest_advice", "invest_advice_eval",
                "invest_iteration", "invest_iteration_proposal", "invest_quote_daily",
                "invest_quote_minute", "invest_notification", "invest_notify_channel",
                "invest_quote_daily_raw", "invest_quote_indicator", "invest_valuation_daily",
                "invest_history_sync");
    }

    @Test
    void should_enforce_watchlist_and_trade_constraints() {
        jdbc.update("insert into invest_watchlist (id, owner_id, symbol, name, type) "
                + "values (?, 'u1', 'sh600000', '浦发银行', 'STOCK')", UUID.randomUUID());
        assertThatThrownBy(() -> jdbc.update(
                "insert into invest_watchlist (id, owner_id, symbol, name, type) "
                        + "values (?, 'u1', 'sh600000', '重复', 'STOCK')", UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "insert into invest_trade (id, owner_id, symbol, side, quantity, price, traded_at) "
                        + "values (?, 'u1', 'sh600000', 'BUY', ?, 10, now())",
                UUID.randomUUID(), new BigDecimal("0")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_accept_invest_audit_action() {
        jdbc.update("insert into audit_event (id, occurred_at, actor, actor_type, action, target_type, "
                + "target_id, outcome, source) values (?, now(), 'admin', 'USER', 'INVEST_USER_CREATED', "
                + "'INVEST_USER', 'u-1', 'SUCCESS', 'APP')", UUID.randomUUID());
    }

    @Test
    void should_upsert_quote_daily_idempotently() {
        jdbc.update("insert into invest_quote_daily (symbol, trade_date, open, high, low, close, prev_close) "
                + "values ('sh600000', '2026-12-01', 10, 11, 9, 10.5, 10)");
        jdbc.update("insert into invest_quote_daily (symbol, trade_date, open, high, low, close, prev_close) "
                + "values ('sh600000', '2026-12-01', 10, 11, 9, 10.8, 10) "
                + "on conflict (symbol, trade_date) do update set close = excluded.close");
        assertThat(jdbc.queryForObject(
                "select close from invest_quote_daily where symbol = 'sh600000' and trade_date = '2026-12-01'",
                BigDecimal.class)).isEqualByComparingTo("10.8");
    }
}
