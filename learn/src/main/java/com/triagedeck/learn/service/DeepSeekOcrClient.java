package com.triagedeck.learn.service;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.config.LearnProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * DeepSeek OCR 客户端（ADR-0050 §0.2）：{@code POST /v1/tools/ocr}。
 *
 * <p>用 {@code java.net.http} 手动拼 multipart，不引入 SDK；按页返回文本与 0–1000 坐标标记。
 * 未配置 {@code LEARN_OCR_API_KEY} 且服务商不是 DeepSeek 时整体禁用，调用方自动跳过。</p>
 */
@Component
public class DeepSeekOcrClient {

    private static final Logger log = LoggerFactory.getLogger(DeepSeekOcrClient.class);

    public record Result(List<OcrMarkupParser.Block> blocks, String plainText, String rawText,
                         int pageCount, int markerCount, int droppedCount) {
        public Result(List<OcrMarkupParser.Block> blocks, String plainText) {
            this(blocks, plainText, plainText == null ? "" : plainText,
                    plainText == null || plainText.isBlank() ? 0 : 1,
                    blocks == null ? 0 : blocks.size(), 0);
        }

        static final Result EMPTY = new Result(List.of(), "", "", 0, 0, 0);

        public boolean hasText() {
            return !plainText.isBlank();
        }
    }

    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final String endpoint;
    private final String apiKey;
    private final String purpose;
    private final Duration timeout;
    private final HttpClient httpClient;

    @Autowired
    public DeepSeekOcrClient(LearnProperties properties,
                             ObjectMapper objectMapper,
                             @Value("${app.ai.base-url:}") String aiBaseUrl,
                             @Value("${app.ai.api-key:}") String aiApiKey) {
        LearnProperties.Ocr ocr = properties.getOcr();
        this.objectMapper = objectMapper;
        this.enabled = ocr.isEnabled();
        String baseUrl = ocr.getBaseUrl() == null ? "" : ocr.getBaseUrl().trim();
        this.endpoint = endpointOf(baseUrl);
        this.apiKey = resolveKey(ocr.getApiKey(), aiBaseUrl, aiApiKey);
        this.purpose = ocr.getPurpose() == null || ocr.getPurpose().isBlank()
                ? "rich_layout_recognition" : ocr.getPurpose().trim();
        this.timeout = ocr.getTimeout() == null ? Duration.ofSeconds(180) : ocr.getTimeout();
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    }

    /** 显式配置优先；为空且当前 AI 服务商是 DeepSeek（服务器默认）时复用 AI_API_KEY。 */
    private static String resolveKey(String ocrKey, String aiBaseUrl, String aiApiKey) {
        String explicit = ocrKey == null ? "" : ocrKey.trim();
        if (!explicit.isEmpty()) {
            return explicit;
        }
        String base = aiBaseUrl == null ? "" : aiBaseUrl.toLowerCase(Locale.ROOT);
        String legacy = aiApiKey == null ? "" : aiApiKey.trim();
        if (base.contains("api.deepseek.com") && !legacy.isEmpty()) {
            return legacy;
        }
        return "";
    }

    private static String endpointOf(String baseUrl) {
        String base = baseUrl == null ? "" : baseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.isEmpty()) {
            return "";
        }
        return base.endsWith("/v1") ? base + "/tools/ocr" : base + "/v1/tools/ocr";
    }

    public boolean isConfigured() {
        return enabled && !endpoint.isEmpty() && !apiKey.isEmpty();
    }

    public Optional<Result> recognize(byte[] image, String contentType, String fileName) {
        return recognize(image, contentType, fileName, purpose);
    }

    /** 按调用方指定的 purpose 识别：支持 rich_layout_recognition / text_recognition 对比（ADR-0069 #123）。 */
    public Optional<Result> recognize(byte[] image, String contentType, String fileName,
                                      String requestedPurpose) {
        if (!isConfigured() || image == null || image.length == 0) {
            return Optional.empty();
        }
        String mime = contentType == null ? "image/jpeg" : contentType.toLowerCase(Locale.ROOT);
        String name = fileName == null || fileName.isBlank() ? "page" + extensionOf(mime) : fileName;
        String effectivePurpose = requestedPurpose == null || requestedPurpose.isBlank()
                ? purpose : requestedPurpose.trim();
        try {
            String boundary = "----TriagedeckOCR" + UUID.randomUUID().toString().replace("-", "");
            byte[] body = multipart(boundary, mime, name, image, effectivePurpose);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                log.warn("action=learn_ocr_non_2xx status={} bodyLength={}",
                        response.statusCode(), response.body() == null ? 0 : response.body().length());
                return Optional.empty();
            }
            return parseResponse(response.body());
        } catch (Exception e) {
            log.warn("action=learn_ocr_failed reason={}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private byte[] multipart(String boundary, String mime, String fileName, byte[] image,
                             String effectivePurpose)
            throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeText(out, "--" + boundary + "\r\n");
        writeText(out, "Content-Disposition: form-data; name=\"purpose\"\r\n\r\n");
        writeText(out, effectivePurpose + "\r\n");
        writeText(out, "--" + boundary + "\r\n");
        writeText(out, "Content-Disposition: form-data; name=\"file\"; filename=\""
                + safeName(fileName) + "\"\r\n");
        writeText(out, "Content-Type: " + mime + "\r\n\r\n");
        out.write(image);
        writeText(out, "\r\n--" + boundary + "--\r\n");
        return out.toByteArray();
    }

    private static void writeText(ByteArrayOutputStream out, String text) throws java.io.IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String safeName(String name) {
        return name.replaceAll("[\\r\\n\"\\\\]", "_");
    }

    private static String extensionOf(String mime) {
        return switch (mime) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> ".jpg";
        };
    }

    Optional<Result> parseResponse(String body) throws java.io.IOException {
        if (body == null || body.isBlank()) {
            return Optional.empty();
        }
        String trimmed = body.strip();
        if (!trimmed.startsWith("{")) {
            int start = trimmed.indexOf('{');
            if (start < 0) {
                return Optional.empty();
            }
            trimmed = trimmed.substring(start);
        }
        JsonNode root = objectMapper.readTree(trimmed);
        if (root.has("error")) {
            log.warn("action=learn_ocr_error code={}", root.path("error").path("code").asText(""));
            return Optional.empty();
        }
        JsonNode pages = root.path("pages");
        StringBuilder text = new StringBuilder();
        int pageCount = 0;
        if (pages.isArray()) {
            for (JsonNode page : pages) {
                pageCount++;
                String pageText = page.path("text").asText("");
                if (!pageText.isBlank()) {
                    if (!text.isEmpty()) {
                        text.append('\n');
                    }
                    text.append(pageText);
                }
            }
        }
        if (text.isEmpty()) {
            log.info("action=learn_ocr_empty_response pages={}", pageCount);
            return Optional.of(new Result(List.of(), "", "", pageCount, 0, 0));
        }
        OcrMarkupParser.Parsed parsed = OcrMarkupParser.parse(text.toString());
        log.info("action=learn_ocr_response pages={} rawLength={} markers={} blocks={} dropped={}",
                pageCount, text.length(), parsed.markerCount(), parsed.blocks().size(),
                parsed.droppedCount());
        return Optional.of(new Result(parsed.blocks(), parsed.plainText(), text.toString(),
                pageCount, parsed.markerCount(), parsed.droppedCount()));
    }
}
