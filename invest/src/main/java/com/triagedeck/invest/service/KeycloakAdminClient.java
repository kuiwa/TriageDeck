package com.triagedeck.invest.service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.domain.InvestException;

/** 最小权限服务账号调用 Keycloak Admin REST（仅 manage-users/view-users）。前端不直连 Keycloak Admin API。 */
@Component
public class KeycloakAdminClient {

    private static final Logger log = LoggerFactory.getLogger(KeycloakAdminClient.class);

    private final InvestProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    public KeycloakAdminClient(InvestProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public boolean isConfigured() {
        return properties.getKeycloak().getClientSecret() != null
                && !properties.getKeycloak().getClientSecret().isBlank();
    }

    public List<Map<String, Object>> listUsers() {
        String token = token();
        HttpResponse<String> response = get(base() + "/admin/realms/" + encode(realm())
                + "/users?max=100&briefRepresentation=false", token);
        if (response.statusCode() != 200) {
            throw InvestException.keycloak("读取用户列表失败: HTTP " + response.statusCode());
        }
        try {
            JsonNode users = objectMapper.readTree(response.body());
            List<Map<String, Object>> result = new ArrayList<>();
            if (users.isArray()) {
                for (JsonNode user : users) {
                    String id = user.path("id").asText("");
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", id);
                    item.put("username", user.path("username").asText(""));
                    item.put("email", user.path("email").asText(""));
                    String first = user.path("firstName").asText("");
                    String last = user.path("lastName").asText("");
                    item.put("displayName", (first + " " + last).trim());
                    item.put("enabled", user.path("enabled").asBoolean(false));
                    item.put("realmRoles", realmRoles(id, token));
                    result.add(item);
                }
            }
            return result;
        } catch (InvestException exception) {
            throw exception;
        } catch (Exception exception) {
            throw InvestException.keycloak("解析用户列表失败");
        }
    }

    private List<String> realmRoles(String userId, String token) {
        List<String> roles = new ArrayList<>();
        if (userId == null || userId.isBlank()) {
            return roles;
        }
        try {
            HttpResponse<String> response = get(base() + "/admin/realms/" + encode(realm())
                    + "/users/" + encode(userId) + "/role-mappings/realm", token);
            if (response.statusCode() != 200) {
                return roles;
            }
            JsonNode array = objectMapper.readTree(response.body());
            if (array.isArray()) {
                for (JsonNode role : array) {
                    roles.add(role.path("name").asText(""));
                }
            }
        } catch (Exception exception) {
            log.debug("action=invest_kc_roles_failed userId={}", userId);
        }
        return roles;
    }

    public String createUser(String username, String email, String displayName, String temporaryPassword) {
        String token = token();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("email", email);
        body.put("enabled", true);
        body.put("firstName", displayName == null || displayName.isBlank() ? username : displayName);
        body.put("lastName", "");
        body.put("emailVerified", true);
        body.put("requiredActions", List.of("UPDATE_PASSWORD"));
        body.put("credentials", List.of(Map.of("type", "password", "value", temporaryPassword,
                "temporary", true)));
        HttpResponse<String> response = send("POST", base() + "/admin/realms/" + encode(realm())
                + "/users", token, toJson(body));
        if (response.statusCode() != 201 && response.statusCode() != 204) {
            throw InvestException.keycloak("创建用户失败: HTTP " + response.statusCode()
                    + "（用户名可能已存在）");
        }
        String userId = response.headers().firstValue("Location").orElse("")
                .replaceAll(".*/users/", "");
        if (userId.isBlank() || !userId.matches("[0-9a-fA-F-]+")) {
            userId = findUserId(username, token);
        }
        if (userId == null || userId.isBlank()) {
            throw InvestException.keycloak("创建用户成功但未找到用户 ID");
        }
        assignRealmRole(userId, token, "invest-user");
        return userId;
    }

    public void disableUser(String userId) {
        String token = token();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enabled", false);
        HttpResponse<String> response = send("PUT", base() + "/admin/realms/" + encode(realm())
                + "/users/" + encode(userId), token, toJson(body));
        if (response.statusCode() != 204 && response.statusCode() != 200) {
            throw InvestException.keycloak("停用用户失败: HTTP " + response.statusCode());
        }
    }

    public void resetPassword(String userId, String temporaryPassword) {
        String token = token();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "password");
        body.put("value", temporaryPassword);
        body.put("temporary", true);
        HttpResponse<String> response = send("PUT", base() + "/admin/realms/" + encode(realm())
                + "/users/" + encode(userId) + "/reset-password", token, toJson(body));
        if (response.statusCode() != 204 && response.statusCode() != 200) {
            throw InvestException.keycloak("重置密码失败: HTTP " + response.statusCode());
        }
    }

    private void assignRealmRole(String userId, String token, String roleName) {
        try {
            HttpResponse<String> roleResponse = get(base() + "/admin/realms/" + encode(realm())
                    + "/roles/" + encode(roleName), token);
            if (roleResponse.statusCode() != 200) {
                throw new IllegalStateException("role not found: " + roleName);
            }
            JsonNode role = objectMapper.readTree(roleResponse.body());
            Map<String, Object> mapping = new LinkedHashMap<>();
            mapping.put("id", role.path("id").asText());
            mapping.put("name", role.path("name").asText(roleName));
            HttpResponse<String> response = send("POST", base() + "/admin/realms/" + encode(realm())
                    + "/users/" + encode(userId) + "/role-mappings/realm", token,
                    toJson(List.of(mapping)));
            if (response.statusCode() != 204 && response.statusCode() != 200) {
                throw new IllegalStateException("assign role failed: HTTP " + response.statusCode());
            }
        } catch (InvestException exception) {
            throw exception;
        } catch (Exception exception) {
            throw InvestException.keycloak("分配 invest-user 角色失败，请确认 realm 角色已初始化");
        }
    }

    private String findUserId(String username, String token) {
        try {
            HttpResponse<String> response = get(base() + "/admin/realms/" + encode(realm())
                    + "/users?username=" + encode(username) + "&exact=true", token);
            if (response.statusCode() != 200) {
                return null;
            }
            JsonNode array = objectMapper.readTree(response.body());
            return array.isArray() && !array.isEmpty() ? array.get(0).path("id").asText(null) : null;
        } catch (Exception exception) {
            return null;
        }
    }

    private String token() {
        if (!isConfigured()) {
            throw InvestException.keycloak("未配置 invest provisioner 服务账号，请联系管理员初始化 Keycloak 角色");
        }
        try {
            String form = "grant_type=client_credentials"
                    + "&client_id=" + encode(properties.getKeycloak().getClientId())
                    + "&client_secret=" + encode(properties.getKeycloak().getClientSecret());
            HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "/realms/"
                            + encode(realm()) + "/protocol/openid-connect/token"))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw InvestException.keycloak("获取服务账号令牌失败: HTTP " + response.statusCode());
            }
            String token = objectMapper.readTree(response.body()).path("access_token").asText("");
            if (token.isBlank()) {
                throw InvestException.keycloak("Keycloak 未返回 access_token");
            }
            return token;
        } catch (InvestException exception) {
            throw exception;
        } catch (Exception exception) {
            throw InvestException.keycloak("连接 Keycloak Admin API 失败");
        }
    }

    private HttpResponse<String> get(String url, String token) {
        return send("GET", url, token, null);
    }

    private HttpResponse<String> send(String method, String url, String token, String body) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json");
            if (body == null) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            }
            return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception exception) {
            throw InvestException.keycloak("连接 Keycloak Admin API 失败");
        }
    }

    private String base() {
        String value = properties.getKeycloak().getBaseUrl();
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private String realm() {
        return properties.getKeycloak().getRealm();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
