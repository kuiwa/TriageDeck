package com.triagedeck.retail.repo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

/**
 * 零售 Flyway V26–V28 在真实 Postgres 上的迁移与约束回归：
 * 表结构能建出来、唯一/检查约束确实生效（不是只写了注释）。
 */
class RetailMigrationIT {

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "docker is required for RetailMigrationIT");
        PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16"));
        postgres.start();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void should_create_all_retail_tables() {
        List<String> tables = jdbc.queryForList(
                "select table_name from information_schema.tables "
                        + "where table_schema = 'public' and table_name like 'retail_%'",
                String.class);

        assertThat(tables).contains(
                "retail_dealer", "retail_inventory_node", "retail_channel_shop", "retail_user_scope",
                "retail_product", "retail_sku_mapping",
                "retail_order", "retail_order_line", "retail_inventory_balance",
                "retail_inventory_ledger", "retail_stock_reservation",
                "retail_outbound", "retail_outbound_line", "retail_delivery_install",
                "retail_erp_outbox", "retail_integration_inbox",
                "retail_local_erp_product", "retail_local_erp_receipt");
    }

    @Test
    void should_reject_negative_or_over_reserved_balance() {
        UUID nodeId = insertFactoryNode("WH-BAL");

        assertThatThrownBy(() -> jdbc.update(
                "insert into retail_inventory_balance (id, node_id, sku_code, on_hand, reserved) "
                        + "values (?, ?, ?, ?, ?)",
                UUID.randomUUID(), nodeId, "SKU-1", 5, 6))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "insert into retail_inventory_balance (id, node_id, sku_code, on_hand, reserved) "
                        + "values (?, ?, ?, ?, ?)",
                UUID.randomUUID(), nodeId, "SKU-2", -1, 0))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_enforce_order_idempotency_unique_key() {
        UUID shopId = insertShop("JD", "JD-SHOP-1");

        jdbc.update("insert into retail_order (id, channel, shop_id, external_order_no, status) "
                + "values (?, 'JD', ?, 'EXT-1', 'PENDING_REVIEW')", UUID.randomUUID(), shopId);

        assertThatThrownBy(() -> jdbc.update(
                "insert into retail_order (id, channel, shop_id, external_order_no, status) "
                        + "values (?, 'JD', ?, 'EXT-1', 'PENDING_REVIEW')",
                UUID.randomUUID(), shopId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_enforce_user_scope_shape() {
        UUID dealerId = insertDealer("D-SCOPE");

        jdbc.update("insert into retail_user_scope (id, user_id, scope_type, dealer_id) "
                + "values (?, 'u-ok', 'DEALER', ?)", UUID.randomUUID(), dealerId);

        assertThatThrownBy(() -> jdbc.update(
                "insert into retail_user_scope (id, user_id, scope_type) values (?, 'u-bad', 'DEALER')",
                UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "insert into retail_user_scope (id, user_id, scope_type, dealer_id) "
                        + "values (?, 'u-bad2', 'ALL', ?)", UUID.randomUUID(), dealerId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_enforce_outbox_unique_aggregate_event() {
        UUID aggregateId = UUID.randomUUID();
        jdbc.update("insert into retail_erp_outbox "
                + "(id, aggregate_type, aggregate_id, event_type, payload, status) "
                + "values (?, 'ORDER', ?, 'ORDER_ALLOCATED', '{}'::jsonb, 'PENDING')",
                UUID.randomUUID(), aggregateId);

        assertThatThrownBy(() -> jdbc.update("insert into retail_erp_outbox "
                + "(id, aggregate_type, aggregate_id, event_type, payload, status) "
                + "values (?, 'ORDER', ?, 'ORDER_ALLOCATED', '{}'::jsonb, 'PENDING')",
                UUID.randomUUID(), aggregateId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void should_accept_retail_audit_action_after_v29() {
        jdbc.update("insert into audit_event "
                + "(id, occurred_at, actor, actor_type, action, target_type, target_id, outcome, source, trace_id) "
                + "values (?, now(), 'admin', 'USER', 'RETAIL_MASTER_CHANGED', 'RETAIL_MASTER', 'd-1', 'SUCCESS', 'APP', 't-1')",
                UUID.randomUUID());

        assertThatThrownBy(() -> jdbc.update("insert into audit_event "
                + "(id, occurred_at, actor, actor_type, action, target_type, target_id, outcome, source, trace_id) "
                + "values (?, now(), 'admin', 'USER', 'NOT_A_REAL_ACTION', 'RETAIL_MASTER', 'd-1', 'SUCCESS', 'APP', 't-1')",
                UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID insertFactoryNode(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into retail_inventory_node "
                + "(id, node_type, code, name, region, status) values (?, 'FACTORY_WAREHOUSE', ?, ?, '成都', 'ACTIVE')",
                id, code, code);
        return id;
    }

    private UUID insertDealer(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into retail_dealer (id, code, name, region, status) values (?, ?, ?, '成都', 'ACTIVE')",
                id, code, code);
        return id;
    }

    private UUID insertShop(String channel, String externalShopId) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into retail_channel_shop "
                + "(id, channel, external_shop_id, name, auth_status) values (?, ?, ?, ?, 'AUTHORIZED')",
                id, channel, externalShopId, externalShopId);
        return id;
    }
}
