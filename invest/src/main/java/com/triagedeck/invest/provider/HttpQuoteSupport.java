package com.triagedeck.invest.provider;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.JsonNode;

abstract class HttpQuoteSupport {

    protected final RestTemplate restTemplate;

    protected HttpQuoteSupport(Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        this.restTemplate = new RestTemplate(factory);
    }

    protected String getUtf8(String url) {
        return restTemplate.getForObject(url, String.class);
    }

    /** 传入已编码好的 URI，避免 RestTemplate 对 % 二次编码。 */
    protected String getUtf8(java.net.URI uri) {
        return restTemplate.getForObject(uri, String.class);
    }

    protected byte[] getBytes(String url, String referer) {
        HttpHeaders headers = new HttpHeaders();
        if (referer != null) {
            headers.set("Referer", referer);
            headers.set("User-Agent", "Mozilla/5.0");
        }
        ResponseEntity<byte[]> response = restTemplate.exchange(
                url, HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
        return response.getBody();
    }

    protected static String decodeGbk(byte[] bytes) {
        if (bytes == null) {
            return "";
        }
        return new String(bytes, Charset.forName("GBK"));
    }

    protected static BigDecimal decimal(JsonNode node, String field) {
        if (node == null || !node.has(field)) {
            return BigDecimal.ZERO;
        }
        String raw = node.get(field).asText("");
        return parseDecimal(raw);
    }

    protected static BigDecimal parseDecimal(String raw) {
        if (raw == null) {
            return BigDecimal.ZERO;
        }
        String value = raw.trim();
        if (value.isEmpty() || "-".equals(value) || "null".equalsIgnoreCase(value)) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException exception) {
            return BigDecimal.ZERO;
        }
    }

    protected static BigDecimal changePct(BigDecimal price, BigDecimal prevClose) {
        if (prevClose == null || prevClose.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return price.subtract(prevClose)
                .multiply(BigDecimal.valueOf(100))
                .divide(prevClose, 4, java.math.RoundingMode.HALF_UP);
    }

    protected static String utf8(String value) {
        return value == null ? "" : value;
    }

    protected static String encodeQuery(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
