package com.triagedeck.security.api;

import org.springframework.beans.factory.annotation.Autowired;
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
 * <p>
 * 游客凭据（{@code guest}）同样经此公开下发：它是只读演示账号（realm 角色 {@code viewer}），
 * 与真人账号隔离，密码由部署环境决定。未启用或未配置密码时不下发该字段，官网按钮随之隐藏。
 * <p>
 * 官网地址（{@code homeUrl}）由 {@code APP_HOME_URL} 决定：控制台与官网不同源，
 * 由部署环境下发才能让同一个镜像既在本地栈回落到同源 {@code /landing/index.html}，
 * 又在线上指向根域。为空时不下发，前端自行回退。
 * <p>
 * 学习中心地址（{@code learnUrl}）同理：只有部署环境知道 {@code learn.<域名>}，
 * 留空时官网不显示「学习中心」入口（而不是给一个必然 404 的链接）。
 */
@RestController
public class RuntimeConfigController {

    private final String keycloakIssuerUri;
    private final boolean guestEnabled;
    private final String guestClientId;
    private final String guestUsername;
    private final String guestPassword;
    private final String homeUrl;
    private final String learnUrl;
    private final String retailUrl;
    private final String investUrl;
    private final String buildVersion;

    /** 兼容旧调用方的构造器（未传 investUrl / buildVersion 时不下发）。 */
    public RuntimeConfigController(String keycloakIssuerUri, boolean guestEnabled, String guestClientId,
                                   String guestUsername, String guestPassword, String homeUrl,
                                   String learnUrl, String retailUrl) {
        this(keycloakIssuerUri, guestEnabled, guestClientId, guestUsername, guestPassword, homeUrl,
                learnUrl, retailUrl, "", "");
    }

    /** 兼容仅传 investUrl 的调用方。 */
    public RuntimeConfigController(String keycloakIssuerUri, boolean guestEnabled, String guestClientId,
                                   String guestUsername, String guestPassword, String homeUrl,
                                   String learnUrl, String retailUrl, String investUrl) {
        this(keycloakIssuerUri, guestEnabled, guestClientId, guestUsername, guestPassword, homeUrl,
                learnUrl, retailUrl, investUrl, "");
    }

    @Autowired
    public RuntimeConfigController(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String keycloakIssuerUri,
            @Value("${app.guest.enabled:true}") boolean guestEnabled,
            @Value("${app.guest.client-id:triagedeck-guest}") String guestClientId,
            @Value("${app.guest.username:guest}") String guestUsername,
            @Value("${app.guest.password:}") String guestPassword,
            @Value("${app.home-url:}") String homeUrl,
            @Value("${app.learn.site-url:}") String learnUrl,
            @Value("${app.retail.site-url:}") String retailUrl,
            @Value("${app.invest.site-url:}") String investUrl,
            @Value("${app.build-version:}") String buildVersion) {
        this.keycloakIssuerUri = stripTrailingSlash(keycloakIssuerUri);
        this.guestEnabled = guestEnabled;
        this.guestClientId = guestClientId;
        this.guestUsername = guestUsername;
        this.guestPassword = guestPassword == null ? "" : guestPassword;
        this.homeUrl = homeUrl == null ? "" : stripTrailingSlash(homeUrl.strip());
        this.learnUrl = learnUrl == null ? "" : stripTrailingSlash(learnUrl.strip());
        this.retailUrl = retailUrl == null ? "" : stripTrailingSlash(retailUrl.strip());
        this.investUrl = investUrl == null ? "" : stripTrailingSlash(investUrl.strip());
        this.buildVersion = buildVersion == null ? "" : buildVersion.strip();
    }

    @GetMapping(value = "/runtime-config.js", produces = "application/javascript;charset=UTF-8")
    public ResponseEntity<String> runtimeConfig() {
        StringBuilder body = new StringBuilder("window.__TD_CONFIG__ = ")
                .append("{\"keycloakUrl\":").append(quote(keycloakUrl()));
        if (!homeUrl.isEmpty()) {
            body.append(",\"homeUrl\":").append(quote(homeUrl));
        }
        if (!learnUrl.isEmpty()) {
            body.append(",\"learnUrl\":").append(quote(learnUrl));
        }
        if (!retailUrl.isEmpty()) {
            body.append(",\"retailUrl\":").append(quote(retailUrl));
        }
        if (!investUrl.isEmpty()) {
            body.append(",\"investUrl\":").append(quote(investUrl));
        }
        if (!buildVersion.isEmpty()) {
            body.append(",\"buildVersion\":").append(quote(buildVersion));
        }
        if (guestAvailable()) {
            body.append(",\"guest\":{")
                    .append("\"clientId\":").append(quote(guestClientId)).append(',')
                    .append("\"username\":").append(quote(guestUsername)).append(',')
                    .append("\"password\":").append(quote(guestPassword))
                    .append('}');
        }
        body.append("};\n");
        return ResponseEntity.ok()
                .contentType(MediaType.valueOf("application/javascript;charset=UTF-8"))
                .cacheControl(CacheControl.noStore())
                .body(body.toString());
    }

    /** 只有显式开启且配置了密码才暴露游客入口，避免空密码登录尝试。 */
    private boolean guestAvailable() {
        return guestEnabled && !guestPassword.isBlank()
                && !guestClientId.isBlank() && !guestUsername.isBlank();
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
