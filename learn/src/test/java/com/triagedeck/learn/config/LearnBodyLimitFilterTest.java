package com.triagedeck.learn.config;

import java.nio.charset.StandardCharsets;

import com.triagedeck.platform.trace.TraceIds;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** 教材导入上限：chunked（无 Content-Length）也必须拦住（ADR-0039）。 */
class LearnBodyLimitFilterTest {

    private final LearnProperties properties = new LearnProperties();

    @Test
    void should_reject_body_over_limit_without_content_length() throws Exception {
        properties.setMaxTextbookBytes(8);
        LearnBodyLimitFilter filter = new LearnBodyLimitFilter(properties, new TraceIds());
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/learn/textbooks/import");
        request.setContentType("application/json");
        request.setContent("0123456789".getBytes(StandardCharsets.UTF_8));
        request.removeHeader("Content-Length");
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] reached = { false };

        filter.doFilter(request, response, (req, res) -> reached[0] = true);

        assertThat(reached[0]).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("VALIDATION_FAILED").contains("traceId");
    }

    @Test
    void should_pass_body_within_limit_and_keep_it_readable() throws Exception {
        properties.setMaxTextbookBytes(1024);
        LearnBodyLimitFilter filter = new LearnBodyLimitFilter(properties, new TraceIds());
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/learn/textbooks/import");
        request.setContentType("application/json");
        request.setContent("{\"textbook\":{}}".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        String[] body = { null };

        filter.doFilter(request, response, (req, res) ->
                body[0] = new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8));

        assertThat(body[0]).isEqualTo("{\"textbook\":{}}");
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void should_ignore_other_paths() throws Exception {
        properties.setMaxTextbookBytes(1);
        LearnBodyLimitFilter filter = new LearnBodyLimitFilter(properties, new TraceIds());
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/learn/tasks");
        request.setContent("0123456789".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] reached = { false };

        filter.doFilter(request, response, (req, res) -> reached[0] = true);

        assertThat(reached[0]).isTrue();
    }
}
