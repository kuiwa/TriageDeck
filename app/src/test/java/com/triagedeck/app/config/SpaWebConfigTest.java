package com.triagedeck.app.config;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.triagedeck.platform.trace.TraceIds;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 官网首页在 static/landing/index.html；子目录不会被 Spring Boot 的欢迎页机制自动解析，
 * 因此 /landing 必须能跳到 index.html（备案期间用 IP:8080/landing 预览时踩过 404）。
 */
@WebMvcTest(useDefaultFilters = false)
@AutoConfigureMockMvc(addFilters = false)
@Import({SpaWebConfig.class, TraceIds.class})
class SpaWebConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void should_redirect_bare_landing_path_to_index() throws Exception {
        mockMvc.perform(get("/landing"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/landing/index.html"));
    }

    @Test
    void should_forward_retail_callback_to_retail_entry() throws Exception {
        mockMvc.perform(get("/retail/callback"))
                .andExpect(status().isOk());
    }

    @Test
    void should_cache_hashed_assets_immutably() throws Exception {
        mockMvc.perform(get("/assets/test-abc123.js"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=31536000")))
                .andExpect(header().string("Cache-Control", containsString("public")))
                .andExpect(header().string("Cache-Control", containsString("immutable")));
    }

    @Test
    void should_revalidate_unhashed_static_resources() throws Exception {
        mockMvc.perform(get("/learn/index.html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-cache")));
    }
}
