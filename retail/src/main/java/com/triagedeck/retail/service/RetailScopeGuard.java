package com.triagedeck.retail.service;

import java.util.List;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 数据范围解析 + 节点可见性判断，所有 retail 服务共用。 */
@Component
public class RetailScopeGuard {

    private final RetailScopeService scopeService;
    private final JdbcTemplate jdbc;

    public RetailScopeGuard(RetailScopeService scopeService, JdbcTemplate jdbc) {
        this.scopeService = scopeService;
        this.jdbc = jdbc;
    }

    public RetailScope resolve(String userId, List<String> roles) {
        return scopeService.resolve(userId, roles);
    }

    public boolean isAll(RetailScope scope) {
        return scope.scopeType() == RetailScopeType.ALL;
    }

    /** DEALER 范围返回绑定经销商下的所有节点；NODE 返回该节点；ALL 返回 null 表示不过滤。 */
    public List<UUID> visibleNodeIds(RetailScope scope) {
        if (scope.scopeType() == RetailScopeType.ALL) {
            return null;
        }
        if (scope.scopeType() == RetailScopeType.NODE) {
            return List.of(scope.nodeId());
        }
        return jdbc.queryForList(
                "select id from retail_inventory_node where dealer_id = ?", UUID.class, scope.dealerId());
    }

    public boolean canSeeNode(RetailScope scope, UUID nodeId) {
        List<UUID> visible = visibleNodeIds(scope);
        return visible == null || visible.contains(nodeId);
    }

    public void requireCanSeeNode(RetailScope scope, UUID nodeId) {
        if (!canSeeNode(scope, nodeId)) {
            throw new RetailException("RETAIL_DATA_SCOPE_FORBIDDEN", "无权访问该节点数据", HttpStatus.FORBIDDEN);
        }
    }

    public RetailException forbidden(String message) {
        return new RetailException("RETAIL_DATA_SCOPE_FORBIDDEN", message, HttpStatus.FORBIDDEN);
    }
}
