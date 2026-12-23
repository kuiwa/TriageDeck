package com.triagedeck.retail.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.retail.domain.MasterRecords;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RetailMasterRepository {

    private final JdbcTemplate jdbc;

    public RetailMasterRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<MasterRecords.Dealer> listDealers() {
        return jdbc.query("select id, code, name, region, status, created_at, updated_at "
                + "from retail_dealer order by created_at, id", (rs, n) -> new MasterRecords.Dealer(
                        uuid(rs, "id"), rs.getString("code"), rs.getString("name"),
                        rs.getString("region"), rs.getString("status"),
                        instant(rs, "created_at"), instant(rs, "updated_at")));
    }

    public java.util.Optional<MasterRecords.Dealer> findDealer(UUID id) {
        return jdbc.query("select id, code, name, region, status, created_at, updated_at "
                        + "from retail_dealer where id = ?",
                (rs, n) -> new MasterRecords.Dealer(
                        uuid(rs, "id"), rs.getString("code"), rs.getString("name"),
                        rs.getString("region"), rs.getString("status"),
                        instant(rs, "created_at"), instant(rs, "updated_at")), id)
                .stream().findFirst();
    }

    public UUID insertDealer(UUID id, String code, String name, String region) {
        jdbc.update("insert into retail_dealer (id, code, name, region, status) "
                + "values (?, ?, ?, ?, 'ACTIVE')", id, code, name, region);
        return id;
    }

    public List<MasterRecords.InventoryNode> listNodes() {
        return jdbc.query("select id, node_type, code, name, dealer_id, region, status, created_at, updated_at "
                + "from retail_inventory_node order by created_at, id", (rs, n) -> new MasterRecords.InventoryNode(
                        uuid(rs, "id"), rs.getString("node_type"), rs.getString("code"), rs.getString("name"),
                        nullableUuid(rs, "dealer_id"), rs.getString("region"), rs.getString("status"),
                        instant(rs, "created_at"), instant(rs, "updated_at")));
    }

    public java.util.Optional<MasterRecords.InventoryNode> findNode(UUID id) {
        return jdbc.query("select id, node_type, code, name, dealer_id, region, status, created_at, updated_at "
                        + "from retail_inventory_node where id = ?",
                (rs, n) -> new MasterRecords.InventoryNode(
                        uuid(rs, "id"), rs.getString("node_type"), rs.getString("code"), rs.getString("name"),
                        nullableUuid(rs, "dealer_id"), rs.getString("region"), rs.getString("status"),
                        instant(rs, "created_at"), instant(rs, "updated_at")), id)
                .stream().findFirst();
    }

    public UUID insertNode(UUID id, String nodeType, String code, String name, UUID dealerId, String region) {
        jdbc.update("insert into retail_inventory_node "
                + "(id, node_type, code, name, dealer_id, region, status) values (?, ?, ?, ?, ?, ?, 'ACTIVE')",
                id, nodeType, code, name, dealerId, region);
        return id;
    }

    public boolean dealerExists(UUID dealerId) {
        Integer count = jdbc.queryForObject("select count(*) from retail_dealer where id = ?", Integer.class, dealerId);
        return count != null && count > 0;
    }

    public List<MasterRecords.ChannelShop> listShops() {
        return jdbc.query("select id, channel, external_shop_id, name, auth_status, owner, created_at, updated_at "
                + "from retail_channel_shop order by created_at, id", (rs, n) -> new MasterRecords.ChannelShop(
                        uuid(rs, "id"), rs.getString("channel"), rs.getString("external_shop_id"),
                        rs.getString("name"), rs.getString("auth_status"), rs.getString("owner"),
                        instant(rs, "created_at"), instant(rs, "updated_at")));
    }

    public java.util.Optional<MasterRecords.ChannelShop> findShop(UUID id) {
        return jdbc.query("select id, channel, external_shop_id, name, auth_status, owner, created_at, updated_at "
                        + "from retail_channel_shop where id = ?",
                (rs, n) -> new MasterRecords.ChannelShop(
                        uuid(rs, "id"), rs.getString("channel"), rs.getString("external_shop_id"),
                        rs.getString("name"), rs.getString("auth_status"), rs.getString("owner"),
                        instant(rs, "created_at"), instant(rs, "updated_at")), id)
                .stream().findFirst();
    }

    public UUID insertShop(UUID id, String channel, String externalShopId, String name, String authStatus, String owner) {
        jdbc.update("insert into retail_channel_shop "
                + "(id, channel, external_shop_id, name, auth_status, owner) values (?, ?, ?, ?, ?, ?)",
                id, channel, externalShopId, name, authStatus, owner);
        return id;
    }

    public boolean shopExists(UUID shopId) {
        Integer count = jdbc.queryForObject("select count(*) from retail_channel_shop where id = ?", Integer.class, shopId);
        return count != null && count > 0;
    }

    public List<MasterRecords.SkuMapping> listMappings() {
        return jdbc.query("select id, channel, shop_id, external_sku, erp_sku_code, status, created_at, updated_at "
                + "from retail_sku_mapping order by created_at, id", (rs, n) -> new MasterRecords.SkuMapping(
                        uuid(rs, "id"), rs.getString("channel"), uuid(rs, "shop_id"),
                        rs.getString("external_sku"), rs.getString("erp_sku_code"), rs.getString("status"),
                        instant(rs, "created_at"), instant(rs, "updated_at")));
    }

    public java.util.Optional<MasterRecords.SkuMapping> findMapping(UUID id) {
        return jdbc.query("select id, channel, shop_id, external_sku, erp_sku_code, status, created_at, updated_at "
                        + "from retail_sku_mapping where id = ?",
                (rs, n) -> new MasterRecords.SkuMapping(
                        uuid(rs, "id"), rs.getString("channel"), uuid(rs, "shop_id"),
                        rs.getString("external_sku"), rs.getString("erp_sku_code"), rs.getString("status"),
                        instant(rs, "created_at"), instant(rs, "updated_at")), id)
                .stream().findFirst();
    }

    public UUID insertMapping(UUID id, String channel, UUID shopId, String externalSku, String erpSkuCode) {
        jdbc.update("insert into retail_sku_mapping "
                + "(id, channel, shop_id, external_sku, erp_sku_code, status) values (?, ?, ?, ?, ?, 'ACTIVE')",
                id, channel, shopId, externalSku, erpSkuCode);
        return id;
    }

    public boolean productExists(String erpSkuCode) {
        Integer count = jdbc.queryForObject(
                "select count(*) from retail_product where erp_sku_code = ?", Integer.class, erpSkuCode);
        return count != null && count > 0;
    }

    public List<MasterRecords.LocalErpProduct> listLocalErpProducts() {
        return jdbc.query("select id, erp_sku_code, name, spec, unit, status, updated_at "
                + "from retail_local_erp_product order by erp_sku_code",
                (rs, n) -> new MasterRecords.LocalErpProduct(
                        uuid(rs, "id"), rs.getString("erp_sku_code"), rs.getString("name"),
                        rs.getString("spec"), rs.getString("unit"), rs.getString("status"),
                        instant(rs, "updated_at")));
    }

    /** 本地 ERP 商品 -> retail_product 的幂等同步（insert on conflict update）。 */
    public void syncProduct(MasterRecords.LocalErpProduct product) {
        jdbc.update("insert into retail_product "
                + "(id, erp_sku_code, name, spec, unit, status, created_at, updated_at) "
                + "values (?, ?, ?, ?, ?, ?, now(), now()) "
                + "on conflict (erp_sku_code) do update set "
                + "name = excluded.name, spec = excluded.spec, unit = excluded.unit, "
                + "status = excluded.status, updated_at = now()",
                UUID.randomUUID(), product.erpSkuCode(), product.name(), product.spec(),
                product.unit(), product.status());
    }

    public Optional<MasterRecords.Product> findProduct(String erpSkuCode) {
        List<MasterRecords.Product> rows = jdbc.query(
                "select id, erp_sku_code, name, spec, unit, status, created_at, updated_at "
                        + "from retail_product where erp_sku_code = ?",
                (rs, n) -> new MasterRecords.Product(
                        uuid(rs, "id"), rs.getString("erp_sku_code"), rs.getString("name"),
                        rs.getString("spec"), rs.getString("unit"), rs.getString("status"),
                        instant(rs, "created_at"), instant(rs, "updated_at")),
                erpSkuCode);
        return rows.stream().findFirst();
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static UUID nullableUuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
