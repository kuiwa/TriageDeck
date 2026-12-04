package com.triagedeck.security.config;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(classes = MetricsSecurityTest.TestApplication.class)
@AutoConfigureMockMvc
class MetricsSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void should_require_authentication_for_metrics() throws Exception {
        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void should_reject_non_admin_for_metrics() throws Exception {
        mockMvc.perform(get("/actuator/metrics/triagedeck.alert.cache")
                        .header("Authorization", "Bearer viewer-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void should_allow_admin_for_metrics_without_permission_annotation() throws Exception {
        mockMvc.perform(get("/actuator/metrics/triagedeck.alert.cache")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk());
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import({
            SecurityConfig.class,
            PermissionWebConfig.class,
            TestBeans.class,
            MetricsEndpoint.class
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
                    .subject("metrics-test")
                    .issuedAt(Instant.now())
                    .expiresAt(Instant.now().plusSeconds(60))
                    .claim("preferred_username", "metrics-test")
                    .claim("realm_access", Map.of(
                            "roles", List.of(token.equals("admin-token") ? "admin" : "viewer")))
                    .build();
        }
    }

    @RestController
    static class MetricsEndpoint {

        @GetMapping({"/actuator/metrics", "/actuator/metrics/triagedeck.alert.cache"})
        String metrics() {
            return "metrics";
        }
    }
}
