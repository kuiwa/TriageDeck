package com.triagedeck.security.config;

import com.fasterxml.jackson.databind.ObjectMapper;

import com.triagedeck.platform.audit.AccessDeniedAuditPort;
import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.security.auth.JwtRoleConverter;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    public JwtRoleConverter jwtRoleConverter() {
        return new JwtRoleConverter();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtRoleConverter jwtRoleConverter,
            ObjectMapper objectMapper,
            AccessDeniedAuditPort accessDeniedAuditPort,
            TraceIds traceIds) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/actuator/metrics", "/actuator/metrics/**").hasRole("admin")
                        // 前端静态资源与 SPA 入口（docs/02-design.md §3：静态资源不鉴权）
                        // /landing/**：官网首页（根域 kevivian.com 直接反代到这里），登录前必须可见
                        .requestMatchers("/", "/index.html", "/assets/**", "/favicon.ico", "/callback")
                        .permitAll()
                        .requestMatchers("/landing/**").permitAll()
                        // 学习中心入口（static/learn/index.html 与其 SPA 资源，ADR-0037）。
                        // nginx 在 learn.<域名> 把 / 反代成 /learn/index.html，不放行这里首页会是 401。
                        // 只放行静态入口，接口仍在 /api/learn/** 且要求 Bearer。
                        .requestMatchers("/learn/**").permitAll()
                        // 零售入口（static/retail/index.html 与其 SPA 资源）
                        .requestMatchers("/retail/**").permitAll()
                        // 投资助手入口（static/invest/index.html 与其 SPA 资源，ADR-0143）
                        .requestMatchers("/invest/**").permitAll()
                        // 前端运行期配置：登录前就要读，必须公开
                        .requestMatchers("/runtime-config.js").permitAll()
                        // 官网访问计数：匿名上报与读取，无权限语义（ADR-0034）
                        .requestMatchers("/api/site/visits").permitAll()
                        .requestMatchers("/api/whoami", "/api/_perm/check").authenticated()
                        .requestMatchers("/api/guestbook/**").authenticated()
                        .requestMatchers("/api/learn/**").authenticated()
                        .requestMatchers("/api/alerts/**").authenticated()
                        .requestMatchers("/api/audit/**").authenticated()
                        .requestMatchers("/api/ai/**").authenticated()
                        .requestMatchers("/api/retail/**").authenticated()
                        .requestMatchers("/api/invest/**").authenticated()
                        .requestMatchers("/error").permitAll()
                        // 未匹配的路径交给 MVC 返回契约 NOT_FOUND；未标注 @RequirePermission 的 handler 仍由拦截器默认拒绝
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtRoleConverter))
                        .authenticationEntryPoint(new JsonAuthenticationEntryPoint(objectMapper))
                        .accessDeniedHandler(
                                new JsonAccessDeniedHandler(objectMapper, accessDeniedAuditPort, traceIds)));
        return http.build();
    }
}
