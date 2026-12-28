package com.triagedeck.app.config;

import java.time.Duration;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * OIDC 授权码登录的 redirect_uri 是 /callback，该路径不存在对应静态文件，
 * 因此 forward 到 SPA 入口 index.html，由前端 oidc-client-ts 完成 code 兑换。
 */
@Configuration
public class SpaWebConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/callback").setViewName("forward:/index.html");

        // 学习中心（learn.<域名>）用独立的回调路径，避免与控制台的 /callback 抢同一个 SPA：
        // 两个子域同源时都叫 /callback 会 forward 到控制台 index.html（ADR-0037）。
        registry.addViewController("/learn/callback").setViewName("forward:/learn/index.html");
        registry.addViewController("/retail/callback").setViewName("forward:/retail/index.html");
        registry.addViewController("/invest/callback").setViewName("forward:/invest/index.html");

        // 官网首页（static/landing/index.html）。Spring Boot 的欢迎页只解析根路径，
        // 子目录 /landing/ 不会自动落到 index.html，这里显式补上，方便分享 /landing 链接。
        registry.addViewController("/landing").setViewName("redirect:/landing/index.html");
        registry.addViewController("/landing/").setViewName("forward:/landing/index.html");
    }

    /**
     * Vite 产物文件名带内容 hash，内容变化必然换名，可以放心让浏览器缓存一年且不再校验。
     * 入口 HTML 不能长缓存（否则发版后仍指向旧 hash），由 spring.web.resources 的默认 no-cache 处理。
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**")
                .addResourceLocations("classpath:/static/assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
    }
}
