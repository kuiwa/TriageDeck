package com.triagedeck.invest.repo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.triagedeck.invest.domain.InvestRecords;

@Repository
public class NotificationRepository extends InvestRepoSupport {

    private final JdbcTemplate jdbc;

    public NotificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public InvestRecords.Notification insert(String ownerId, UUID adviceId, String channel, String title,
                                             String body, String status, int retryCount, String lastError) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into invest_notification (id, owner_id, advice_id, channel, title, body, status, "
                        + "retry_count, last_error) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, ownerId, adviceId, channel, title, body, status, retryCount, lastError);
        return find(ownerId, id).orElseThrow();
    }

    public Optional<InvestRecords.Notification> find(String ownerId, UUID id) {
        return jdbc.query("select * from invest_notification where owner_id = ? and id = ?",
                (rs, n) -> mapNotification(rs), ownerId, id).stream().findFirst();
    }

    public List<InvestRecords.Notification> list(String ownerId, int limit) {
        return jdbc.query("select * from invest_notification where owner_id = ? order by created_at desc limit ?",
                (rs, n) -> mapNotification(rs), ownerId, limit);
    }

    public int unreadCount(String ownerId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from invest_notification where owner_id = ? and read_at is null "
                        + "and channel in ('IN_APP','BROWSER')", Integer.class, ownerId);
        return count == null ? 0 : count;
    }

    public int markRead(String ownerId, UUID id) {
        return jdbc.update("update invest_notification set read_at = now() "
                + "where owner_id = ? and id = ? and read_at is null", ownerId, id);
    }

    public int markAllRead(String ownerId) {
        return jdbc.update("update invest_notification set read_at = now() "
                + "where owner_id = ? and read_at is null and channel in ('IN_APP','BROWSER')", ownerId);
    }

    public InvestRecords.NotifyChannel insertChannel(String ownerId, String type, String name,
                                                     String endpointCipher, String secretCipher) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into invest_notify_channel (id, owner_id, channel_type, name, endpoint_cipher, "
                        + "secret_cipher, enabled) values (?, ?, ?, ?, ?, ?, true)",
                id, ownerId, type, name, endpointCipher, secretCipher);
        return findChannel(ownerId, id).orElseThrow();
    }

    public Optional<InvestRecords.NotifyChannel> findChannel(String ownerId, UUID id) {
        return jdbc.query("select * from invest_notify_channel where owner_id = ? and id = ?",
                (rs, n) -> mapChannel(rs), ownerId, id).stream().findFirst();
    }

    public List<InvestRecords.NotifyChannel> listChannels(String ownerId) {
        return jdbc.query("select * from invest_notify_channel where owner_id = ? order by created_at",
                (rs, n) -> mapChannel(rs), ownerId);
    }

    public List<InvestRecords.NotifyChannel> listEnabledChannels(String ownerId) {
        return jdbc.query("select * from invest_notify_channel where owner_id = ? and enabled = true",
                (rs, n) -> mapChannel(rs), ownerId);
    }

    public int updateChannel(String ownerId, UUID id, String name, String endpointCipher, String secretCipher,
                             Boolean enabled) {
        return jdbc.update("update invest_notify_channel set name = coalesce(?, name), "
                        + "endpoint_cipher = coalesce(?, endpoint_cipher), "
                        + "secret_cipher = coalesce(?, secret_cipher), enabled = coalesce(?, enabled), "
                        + "updated_at = now() where owner_id = ? and id = ?",
                name, endpointCipher, secretCipher, enabled, ownerId, id);
    }

    public int deleteChannel(String ownerId, UUID id) {
        return jdbc.update("delete from invest_notify_channel where owner_id = ? and id = ?", ownerId, id);
    }

    private InvestRecords.Notification mapNotification(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.Notification(uuid(rs, "id"), rs.getString("owner_id"),
                uuid(rs, "advice_id"), rs.getString("channel"), rs.getString("title"),
                rs.getString("body"), rs.getString("status"), instant(rs, "read_at"),
                rs.getInt("retry_count"), rs.getString("last_error"), instant(rs, "created_at"));
    }

    private InvestRecords.NotifyChannel mapChannel(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.NotifyChannel(uuid(rs, "id"), rs.getString("owner_id"),
                rs.getString("channel_type"), rs.getString("name"), rs.getString("endpoint_cipher"),
                rs.getString("secret_cipher"), rs.getBoolean("enabled"), instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }
}
