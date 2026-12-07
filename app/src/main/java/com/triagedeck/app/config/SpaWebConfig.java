package com.triagedeck.app.config;

import org.springframework.context.annotation.Configuration;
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

        // 官网首页（static/landing/index.html）。Spring Boot 的欢迎页只解析根路径，
        // 子目录 /landing/ 不会自动落到 index.html，这里显式补上，方便分享 /landing 链接。
        registry.addViewController("/landing").setViewName("redirect:/landing/index.html");
        registry.addViewController("/landing/").setViewName("forward:/landing/index.html");
    }
}
