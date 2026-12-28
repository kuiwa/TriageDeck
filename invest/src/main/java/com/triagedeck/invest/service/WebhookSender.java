package com.triagedeck.invest.service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class WebhookSender {

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    public WebhookSender(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public SendResult send(String channelType, String endpoint, String secret, String title, String body) {
        try {
            return switch (channelType) {
                case "DINGTALK" -> sendDingTalk(endpoint, secret, title + "\n" + body);
                case "WECOM" -> sendWeCom(endpoint, title + "\n" + body);
                case "SERVERCHAN" -> sendServerChan(endpoint, title, body);
                default -> new SendResult(false, "不支持的渠道类型");
            };
        } catch (Exception exception) {
            return new SendResult(false, exception.getClass().getSimpleName() + ": "
                    + (exception.getMessage() == null ? "" : truncate(exception.getMessage(), 200)));
        }
    }

    private SendResult sendDingTalk(String endpoint, String secret, String text) throws Exception {
        String url = endpoint;
        if (secret != null && !secret.isBlank()) {
            long timestamp = System.currentTimeMillis();
            String stringToSign = timestamp + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signBytes = mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8));
            String sign = URLEncoder.encode(Base64.getEncoder().encodeToString(signBytes), StandardCharsets.UTF_8);
            url = url + (url.contains("?") ? "&" : "?") + "timestamp=" + timestamp + "&sign=" + sign;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("msgtype", "text");
        payload.put("text", Map.of("content", text));
        return postJson(url, objectMapper.writeValueAsString(payload));
    }

    private SendResult sendWeCom(String endpoint, String text) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("msgtype", "text");
        payload.put("text", Map.of("content", text));
        return postJson(endpoint, objectMapper.writeValueAsString(payload));
    }

    private SendResult sendServerChan(String endpoint, String title, String body) throws Exception {
        if (endpoint.startsWith("sctp")) {
            endpoint = "https://" + endpoint;
        }
        if (!endpoint.startsWith("http")) {
            endpoint = "https://sctapi.ftqq.com/" + endpoint + ".send";
        }
        String form = "title=" + URLEncoder.encode(truncate(title, 100), StandardCharsets.UTF_8)
                + "&desp=" + URLEncoder.encode(body, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        boolean ok = response.statusCode() >= 200 && response.statusCode() < 300;
        return new SendResult(ok, ok ? "OK" : "HTTP " + response.statusCode());
    }

    private SendResult postJson(String url, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json;charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        boolean ok = response.statusCode() >= 200 && response.statusCode() < 300;
        return new SendResult(ok, ok ? "OK" : "HTTP " + response.statusCode());
    }

    private static String truncate(String value, int max) {
        return value.length() > max ? value.substring(0, max) : value;
    }

    public record SendResult(boolean ok, String message) {
    }
}
