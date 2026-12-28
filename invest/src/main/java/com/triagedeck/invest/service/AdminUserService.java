package com.triagedeck.invest.service;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.triagedeck.invest.api.InvestRequests;
import com.triagedeck.invest.api.InvestViews;
import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.platform.audit.Auditable;

/** 管理员创建/停用/重置 invest 用户；临时密码只在响应中一次性返回，不落库、不写日志。 */
@Service
public class AdminUserService {

    private static final String PASSWORD_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
    private final KeycloakAdminClient keycloakAdminClient;
    private final SecureRandom random = new SecureRandom();

    public AdminUserService(KeycloakAdminClient keycloakAdminClient) {
        this.keycloakAdminClient = keycloakAdminClient;
    }

    public List<InvestViews.AdminUserView> listUsers() {
        return keycloakAdminClient.listUsers().stream().map(AdminUserService::toView).toList();
    }

    @Auditable(action = "INVEST_USER_CREATED", targetType = "INVEST_USER", targetIdParam = "request")
    public InvestViews.AdminCreateUserView createUser(InvestRequests.AdminCreateUserRequest request) {
        if (request == null || request.username() == null || request.username().isBlank()) {
            throw InvestException.validation("用户名不能为空");
        }
        String username = request.username().trim();
        String email = request.email() == null || request.email().isBlank()
                ? username + "@triagedeck.local" : request.email().trim();
        if (!username.matches("[a-zA-Z0-9._-]{3,64}")) {
            throw InvestException.validation("用户名需为 3-64 位字母、数字、点、下划线或连字符");
        }
        String tempPassword = generatePassword();
        String userId = keycloakAdminClient.createUser(username, email, request.displayName(), tempPassword);
        InvestViews.AdminUserView view = new InvestViews.AdminUserView(userId, username, email,
                request.displayName() == null ? username : request.displayName(), true, List.of("invest-user"));
        return new InvestViews.AdminCreateUserView(view, tempPassword);
    }

    @Auditable(action = "INVEST_USER_DISABLED", targetType = "INVEST_USER", targetIdParam = "userId")
    public void disableUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw InvestException.validation("用户 ID 不能为空");
        }
        keycloakAdminClient.disableUser(userId);
    }

    @Auditable(action = "INVEST_USER_PASSWORD_RESET", targetType = "INVEST_USER", targetIdParam = "userId")
    public InvestViews.AdminResetPasswordView resetPassword(String userId) {
        if (userId == null || userId.isBlank()) {
            throw InvestException.validation("用户 ID 不能为空");
        }
        String tempPassword = generatePassword();
        keycloakAdminClient.resetPassword(userId, tempPassword);
        return new InvestViews.AdminResetPasswordView(tempPassword);
    }

    private String generatePassword() {
        StringBuilder builder = new StringBuilder("Td#");
        for (int i = 0; i < 12; i++) {
            builder.append(PASSWORD_CHARS.charAt(random.nextInt(PASSWORD_CHARS.length())));
        }
        builder.append(random.nextInt(10));
        return builder.toString();
    }

    private static InvestViews.AdminUserView toView(Map<String, Object> item) {
        @SuppressWarnings("unchecked")
        List<String> roles = item.get("realmRoles") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList() : List.of();
        return new InvestViews.AdminUserView(String.valueOf(item.getOrDefault("id", "")),
                String.valueOf(item.getOrDefault("username", "")),
                String.valueOf(item.getOrDefault("email", "")),
                String.valueOf(item.getOrDefault("displayName", "")),
                Boolean.TRUE.equals(item.get("enabled")), roles);
    }
}
