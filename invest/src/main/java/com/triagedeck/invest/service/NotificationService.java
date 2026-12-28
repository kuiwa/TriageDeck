package com.triagedeck.invest.service;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.invest.api.InvestRequests;
import com.triagedeck.invest.api.InvestViews;
import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.repo.NotificationRepository;
import com.triagedeck.invest.repo.SettingsRepository;

@Service
public class NotificationService {

    public static final String DISCLAIMER = "AI 辅助分析，不构成投资建议，投资决策由本人负责。";

    private final NotificationRepository repository;
    private final SettingsRepository settingsRepository;
    private final NotifyCrypto crypto;
    private final WebhookSender webhookSender;
    private final SseHub sseHub;
    private final ObjectMapper objectMapper;

    public NotificationService(NotificationRepository repository, SettingsRepository settingsRepository,
                               NotifyCrypto crypto, WebhookSender webhookSender, SseHub sseHub,
                               ObjectMapper objectMapper) {
        this.repository = repository;
        this.settingsRepository = settingsRepository;
        this.crypto = crypto;
        this.webhookSender = webhookSender;
        this.sseHub = sseHub;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public InvestViews.NotificationListView list(String ownerId, int limit) {
        List<InvestViews.NotificationView> items = repository.list(ownerId,
                        Math.min(Math.max(limit, 1), 200)).stream()
                .map(this::toView).toList();
        return new InvestViews.NotificationListView(repository.unreadCount(ownerId), items);
    }

    @Transactional
    public void markRead(String ownerId, UUID id) {
        if (repository.markRead(ownerId, id) == 0) {
            throw InvestException.notFound("通知不存在或已读");
        }
    }

    @Transactional
    public int markAllRead(String ownerId) {
        return repository.markAllRead(ownerId);
    }

    /** 建议生成后派发：站内通知 + SSE + 已启用的 Webhook 渠道（Webhook 失败不影响站内）。 */
    public void dispatchAdvice(String ownerId, UUID adviceId, String title, String body) {
        String fullBody = body + "\n\n" + DISCLAIMER;
        InvestRecords.Notification inApp = repository.insert(ownerId, adviceId, "IN_APP", title,
                fullBody, "SENT", 0, null);
        sseHub.send(ownerId, "notification", toView(inApp));
        var setting = settingsRepository.findSetting(ownerId);
        if (setting.isPresent() && !setting.get().notifyEnabled()) {
            return;
        }
        for (InvestRecords.NotifyChannel channel : repository.listEnabledChannels(ownerId)) {
            sendToChannel(ownerId, adviceId, channel, title, fullBody);
        }
    }

    private void sendToChannel(String ownerId, UUID adviceId, InvestRecords.NotifyChannel channel,
                               String title, String body) {
        String endpoint;
        String secret;
        try {
            endpoint = crypto.decrypt(channel.endpointCipher());
            secret = crypto.decrypt(channel.secretCipher());
        } catch (Exception exception) {
            repository.insert(ownerId, adviceId, channel.channelType(), title, body, "FAILED", 0,
                    "渠道配置无法解密");
            return;
        }
        WebhookSender.SendResult result = new WebhookSender.SendResult(false, "未发送");
        int retryCount = 0;
        for (int attempt = 1; attempt <= 2; attempt++) {
            result = webhookSender.send(channel.channelType(), endpoint, secret, title, body);
            if (result.ok()) {
                retryCount = attempt - 1;
                break;
            }
            retryCount = attempt;
        }
        repository.insert(ownerId, adviceId, channel.channelType(), title, body,
                result.ok() ? "SENT" : "FAILED", retryCount,
                result.ok() ? null : truncate(result.message()));
    }

    @Transactional
    public InvestViews.NotifyChannelView createChannel(String ownerId, InvestRequests.NotifyChannelRequest req) {
        if (req == null || req.channelType() == null || req.endpoint() == null || req.endpoint().isBlank()) {
            throw InvestException.validation("渠道类型与地址不能为空");
        }
        String type = req.channelType().trim().toUpperCase();
        if (!List.of("DINGTALK", "WECOM", "SERVERCHAN").contains(type)) {
            throw InvestException.validation("渠道类型仅支持 DINGTALK / WECOM / SERVERCHAN");
        }
        if (!req.endpoint().trim().startsWith("http")) {
            throw InvestException.validation("渠道地址必须是 http(s) URL");
        }
        InvestRecords.NotifyChannel channel = repository.insertChannel(ownerId, type,
                req.name() == null || req.name().isBlank() ? type : req.name().trim(),
                crypto.encrypt(req.endpoint().trim()), crypto.encrypt(req.secret()));
        return toChannelView(channel);
    }

    @Transactional(readOnly = true)
    public List<InvestViews.NotifyChannelView> listChannels(String ownerId) {
        return repository.listChannels(ownerId).stream().map(this::toChannelView).toList();
    }

    @Transactional
    public InvestViews.NotifyChannelView updateChannel(String ownerId, UUID id,
                                                       InvestRequests.NotifyChannelRequest req) {
        repository.findChannel(ownerId, id).orElseThrow(() -> InvestException.notFound("渠道不存在"));
        String endpointCipher = req.endpoint() == null || req.endpoint().isBlank() ? null
                : crypto.encrypt(req.endpoint().trim());
        String secretCipher = req.secret() == null || req.secret().isBlank() ? null
                : crypto.encrypt(req.secret().trim());
        repository.updateChannel(ownerId, id, req.name(), endpointCipher, secretCipher, req.enabled());
        return toChannelView(repository.findChannel(ownerId, id).orElseThrow());
    }

    @Transactional
    public void deleteChannel(String ownerId, UUID id) {
        if (repository.deleteChannel(ownerId, id) == 0) {
            throw InvestException.notFound("渠道不存在");
        }
    }

    public InvestViews.WebhookTestView testChannel(String ownerId, UUID id) {
        InvestRecords.NotifyChannel channel = repository.findChannel(ownerId, id)
                .orElseThrow(() -> InvestException.notFound("渠道不存在"));
        WebhookSender.SendResult result = webhookSender.send(channel.channelType(),
                crypto.decrypt(channel.endpointCipher()), crypto.decrypt(channel.secretCipher()),
                "投资助手测试消息", "这是一条来自投资助手的测试通知。" + DISCLAIMER);
        return new InvestViews.WebhookTestView(result.ok(), result.message());
    }

    private InvestViews.NotificationView toView(InvestRecords.Notification item) {
        return new InvestViews.NotificationView(item.id(), item.adviceId(), item.channel(), item.title(),
                item.body(), item.status(), item.readAt(), item.retryCount(), item.lastError(),
                item.createdAt());
    }

    private InvestViews.NotifyChannelView toChannelView(InvestRecords.NotifyChannel channel) {
        String masked;
        try {
            masked = maskEndpoint(crypto.decrypt(channel.endpointCipher()));
        } catch (Exception exception) {
            masked = "******";
        }
        return new InvestViews.NotifyChannelView(channel.id(), channel.channelType(), channel.name(),
                masked, channel.secretCipher() != null && !channel.secretCipher().isBlank(),
                channel.enabled(), channel.createdAt());
    }

    static String maskEndpoint(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return "";
        }
        try {
            URI uri = URI.create(endpoint);
            String host = uri.getHost() == null ? "***" : uri.getHost();
            String query = uri.getQuery() == null ? "" : "?***";
            return uri.getScheme() + "://" + host + "/***" + query;
        } catch (Exception exception) {
            return "******";
        }
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
