package com.triagedeck.security.config;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.triagedeck.platform.audit.AccessDeniedAuditPort;
import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.security.auth.PermissionService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 官网首页是登录前的公开页面：nginx 在根域直接反代 /landing/index.html，
 * 它及其共享的 /assets/* 必须匿名可达，否则首页会变成 401。
 * 同时确认这次放行没有把 API 一起打开。
 */
@SpringBootTest(classes = StaticAssetsSecurityTest.TestApplication.class)
@AutoConfigureMockMvc
class StaticAssetsSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void should_serve_spa_entry_anonymously() throws Exception {
        mockMvc.perform(get("/index.html")).andExpect(status().isOk());
    }

    @Test
    void should_serve_landing_anonymously() throws Exception {
        mockMvc.perform(get("/landing/index.html")).andExpect(status().isOk());
    }

    @Test
    void should_serve_learn_entry_anonymously() throws Exception {
        // learn.<域名> 把 / 反代到 /learn/index.html；这里不放行就是 401（ADR-0037）
        mockMvc.perform(get("/learn/index.html")).andExpect(status().isOk());
    }

    @Test
    void should_serve_shared_assets_anonymously() throws Exception {
        mockMvc.perform(get("/assets/landing-test.js")).andExpect(status().isNotFound());
    }

    @Test
    void should_not_overwrite_asset_cache_control_from_resource_handler() throws Exception {
        mockMvc.perform(get("/assets/theme-test.js"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "public, max-age=31536000, immutable"))
                .andExpect(header().doesNotExist("Pragma"))
                .andExpect(header().doesNotExist("Expires"));
    }

    @Test
    void should_still_require_authentication_for_api() throws Exception {
        mockMvc.perform(get("/api/alerts")).andExpect(status().isUnauthorized());
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import({
            SecurityConfig.class,
            PermissionWebConfig.class,
            TestBeans.class,
            StaticEndpoints.class
    })
    static class TestApplication {
    }

    @TestConfiguration
    static class TestBeans {

        @Bean
        PermissionService permissionService() {
            return mock(PermissionService.class);
        }

        @Bean
        AccessDeniedAuditPort accessDeniedAuditPort() {
            return (actor, obj, act, path, method, clientNet, traceId) -> {
            };
        }

        @Bean
        TraceIds traceIds() {
            return new TraceIds();
        }

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token)
                    .header("alg", "none")
                    .subject("static-assets-test")
                    .issuedAt(Instant.now())
                    .expiresAt(Instant.now().plusSeconds(60))
                    .claim("preferred_username", "static-assets-test")
                    .claim("realm_access", Map.of("roles", List.of("viewer")))
                    .build();
        }
    }

    /** 用普通 controller 模拟静态资源处理器：它没有 @RequirePermission，全靠路径豁免。 */
    @RestController
    static class StaticEndpoints {

        @GetMapping({"/index.html", "/landing/index.html", "/learn/index.html"})
        String page() {
            return "<!doctype html>";
        }

        @GetMapping("/assets/theme-test.js")
        ResponseEntity<String> asset() {
            return ResponseEntity.ok()
                    .header("Cache-Control", "public, max-age=31536000, immutable")
                    .body("console.log('asset');");
        }
    }
}
