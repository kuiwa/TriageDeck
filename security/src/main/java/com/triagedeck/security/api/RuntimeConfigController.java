package com.triagedeck.security.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 下发前端运行期配置（{@code /runtime-config.js}）。
 * <p>
 * 为什么要运行期下发：OIDC authority 以前在构建期由 {@code VITE_KEYCLOAK_URL} 注入进 bundle，
 * 换个 Keycloak 端口就得重新 build 前端再重建镜像。改为由后端按 {@code KEYCLOAK_ISSUER_URI}
 * 下发后，同一个镜像可以跑在任意端口组合下。
 * <p>
 * 必须是未鉴权的公开资源：登录前浏览器就要读到它。响应不可缓存，避免改端口后仍拿旧值。
 */
@RestController
public class RuntimeConfigController {

    private final String keycloakIssuerUri;

    public RuntimeConfigController(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String keycloakIssuerUri) {
        this.keycloakIssuerUri = stripTrailingSlash(keycloakIssuerUri);
    }

    @GetMapping(value = "/runtime-config.js", produces = "application/javascript;charset=UTF-8")
    public ResponseEntity<String> runtimeConfig() {
        String body = "window.__TD_CONFIG__ = "
                + "{\"keycloakUrl\":" + quote(keycloakUrl()) + "};\n";
        return ResponseEntity.ok()
                .contentType(MediaType.valueOf("application/javascript;charset=UTF-8"))
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    /** issuer 形如 http://host:port/realms/<realm>，浏览器侧的 Keycloak 根地址取它的前缀。 */
    private String keycloakUrl() {
        int realmIndex = keycloakIssuerUri.lastIndexOf("/realms/");
        return realmIndex > 0 ? keycloakIssuerUri.substring(0, realmIndex) : keycloakIssuerUri;
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    /** 只做 JSON 字符串转义，避免值里出现引号时产出非法 JS。 */
    private static String quote(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2).append('"');
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                default -> sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
