package com.triagedeck.learn.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import com.triagedeck.platform.i18n.Messages;
import com.triagedeck.platform.trace.TraceIds;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 教材导入请求体的硬上限。
 *
 * <p>控制器里的 {@code getContentLengthLong()} 在 {@code Transfer-Encoding: chunked}
 * （客户端流式发送、或中间代理改写）时返回 -1，上限会被完全绕过。这里在过滤层按
 * <b>实际读取的字节数</b>计数：超限立即中断并返回契约 envelope 400（契约 §1.6 的超限语义），
 * 不依赖 Content-Length。</p>
 */
@Component
@Order(10) // 晚于 Spring Security（-100）：未登录先得到 401，不因超大 body 抢先报 400
public class LearnBodyLimitFilter extends OncePerRequestFilter {

    private static final String IMPORT_PATH = "/api/learn/textbooks/import";

    private final LearnProperties properties;
    private final TraceIds traceIds;

    public LearnBodyLimitFilter(LearnProperties properties, TraceIds traceIds) {
        this.properties = properties;
        this.traceIds = traceIds;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !IMPORT_PATH.equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long limit = properties.getMaxTextbookBytes();
        if (request.getContentLengthLong() > limit) {
            reject(response, request);
            return;
        }
        byte[] body;
        try {
            body = readBounded(request.getInputStream(), limit);
        } catch (BodyTooLargeException exception) {
            reject(response, request);
            return;
        }
        filterChain.doFilter(new CachedBodyRequest(request, body), response);
    }

    private void reject(HttpServletResponse response, HttpServletRequest request) throws IOException {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String payload = "{\"code\":\"VALIDATION_FAILED\",\"message\":\""
                + escape(Messages.get(request.getLocale(), "error.http.400"))
                + "\",\"traceId\":\"" + escape(traceIds.current()) + "\"}";
        try (OutputStream out = response.getOutputStream()) {
            out.write(payload.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static byte[] readBounded(InputStream in, long limit) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        long total = 0;
        int read;
        while ((read = in.read(chunk)) != -1) {
            total += read;
            if (total > limit) {
                throw new BodyTooLargeException();
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private static final class BodyTooLargeException extends IOException {
    }

    /** 读入后重新提供请求体：下游（Jackson）只看到符合上限的内容，且长度可知。 */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public jakarta.servlet.ServletInputStream getInputStream() {
            java.io.ByteArrayInputStream source = new java.io.ByteArrayInputStream(body);
            return new jakarta.servlet.ServletInputStream() {
                @Override
                public int read() {
                    return source.read();
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    return source.read(b, off, len);
                }

                @Override
                public boolean isFinished() {
                    return source.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(jakarta.servlet.ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public java.io.BufferedReader getReader() {
            return new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.ByteArrayInputStream(body), StandardCharsets.UTF_8));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
