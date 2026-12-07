package com.triagedeck.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.ai.AiGateway;
import com.triagedeck.ai.domain.Briefing;
import com.triagedeck.ai.domain.BriefingItem;
import com.triagedeck.alert.api.AlertView;
import com.triagedeck.alert.api.port.AlertReadPort;
import com.triagedeck.platform.i18n.Messages;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class AiBriefingService {

    private static final long TIMEOUT_MS = 120_000L;

    private final AlertReadPort alertReadPort;
    private final ObjectMapper objectMapper;
    private final AiGateway aiGateway;

    public AiBriefingService(AlertReadPort alertReadPort, ObjectMapper objectMapper,
                             AiGateway aiGateway) {
        this.alertReadPort = alertReadPort;
        this.objectMapper = objectMapper;
        this.aiGateway = aiGateway;
    }

    /**
     * 告警简报 SSE。事件遵循 openapi #8：
     * delta {"text":".."} 逐段输出；done {"briefing":..,"degraded":..,"model":..,"promptVersion":..}。
     * 仅读告警，不调用任何写服务。
     */
    @Transactional(readOnly = true)
    public SseEmitter briefingSse(UUID alertId) {
        Locale locale = LocaleContextHolder.getLocale();
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);

        AlertView alert = alertReadPort.findById(alertId);
        if (alert == null) {
            emitter.completeWithError(new IllegalArgumentException("Alert not found: " + alertId));
            return emitter;
        }

        try {
            Optional<String> modelJson = aiGateway.toBriefingJson(alert, locale);
            Briefing briefing = null;
            boolean degraded = true;
            if (modelJson.isPresent()) {
                try {
                    briefing = objectMapper.readValue(modelJson.get(), Briefing.class);
                    degraded = false;
                } catch (Exception parseError) {
                    briefing = null;
                }
            }
            if (briefing == null) {
                briefing = buildBriefing(alert, locale);
                degraded = true;
            }

            String streamSource = briefing.summary() != null && !briefing.summary().isBlank()
                    ? briefing.summary()
                    : joinItemText(briefing);
            for (String chunk : splitSummary(streamSource)) {
                emitter.send(SseEmitter.event()
                        .name("delta")
                        .data(objectMapper.writeValueAsString(Map.of("text", chunk))));
            }
            emitter.send(SseEmitter.event()
                    .name("done")
                    .data(objectMapper.writeValueAsString(Map.of(
                            "briefing", briefing,
                            "degraded", degraded,
                            "model", degraded ? "mock" : aiGateway.modelName(),
                            "promptVersion", "briefing-v1"))));
            emitter.complete();
        } catch (Exception e) {
            emitter.completeWithError(e);
        }
        return emitter;
    }

    private String joinItemText(Briefing briefing) {
        StringBuilder sb = new StringBuilder();
        for (BriefingItem item : briefing.impact()) sb.append(item.text()).append(' ');
        for (BriefingItem item : briefing.hypotheses()) sb.append(item.text()).append(' ');
        for (BriefingItem item : briefing.actions()) sb.append(item.text()).append(' ');
        return sb.toString().trim();
    }

    private Briefing buildBriefing(AlertView alert, Locale locale) {
        String impactText = Messages.get(locale, "ai.briefing.impact",
                alert.severity(), alert.source(), alert.resourceId(),
                alert.lastSeenAt(), alert.occurrenceCount());
        String hypothesisText = Messages.get(locale, "ai.briefing.hypothesis", alert.message());
        String actionText = Messages.get(locale, "ai.briefing.action",
                alert.source(), alert.resourceId());

        BriefingItem impact = new BriefingItem(impactText, 0.6, "HIGH", List.of());
        BriefingItem hypothesis = new BriefingItem(hypothesisText, 0.4, "MEDIUM", List.of());
        BriefingItem action = new BriefingItem(actionText, 0.5, "MEDIUM", List.of());
        String summary = impactText + " " + Messages.get(locale, "ai.briefing.summary", actionText);
        return new Briefing(List.of(impact), List.of(hypothesis), List.of(action), summary);
    }

    private List<String> splitSummary(String summary) {
        List<String> chunks = new ArrayList<>();
        int step = 24;
        for (int i = 0; i < summary.length(); i += step) {
            chunks.add(summary.substring(i, Math.min(summary.length(), i + step)));
        }
        return chunks;
    }
}