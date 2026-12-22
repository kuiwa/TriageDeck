package com.triagedeck.retail.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 解析当前用户的数据范围（retail_user_scope）。
 * 没有范围记录时仅 admin 回退为 ALL，其余角色默认拒绝。
 */
@Service
public class RetailScopeService {

    private final JdbcTemplate jdbc;

    public RetailScopeService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public RetailScope resolve(String userId, List<String> roles) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select scope_type, dealer_id, node_id from retail_user_scope where user_id = ? "
                        + "order by case scope_type when 'ALL' then 0 when 'DEALER' then 1 else 2 end",
                userId);
        if (rows.isEmpty()) {
            if (roles != null && roles.contains("admin")) {
                return new RetailScope(RetailScopeType.ALL, null, null);
            }
            throw new AccessDeniedException("No retail data scope assigned");
        }
        Map<String, Object> row = rows.get(0);
        RetailScopeType type = RetailScopeType.valueOf(String.valueOf(row.get("scope_type")));
        return new RetailScope(type, uuidOrNull(row.get("dealer_id")), uuidOrNull(row.get("node_id")));
    }

    private static UUID uuidOrNull(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        if (value instanceof UUID uuid) {
            return uuid;
        }
        return UUID.fromString(String.valueOf(value));
    }
}
