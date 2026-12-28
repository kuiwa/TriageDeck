package com.triagedeck.invest.service;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.triagedeck.invest.api.InvestRequests;
import com.triagedeck.invest.api.InvestViews;
import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.repo.SettingsRepository;

@Service
public class SettingsService {

    private final SettingsRepository repository;

    public SettingsService(SettingsRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public InvestViews.AiSettingView getSetting(String ownerId) {
        InvestRecords.AiSetting setting = repository.ensureSetting(ownerId);
        String activeName = "";
        if (setting.activePromptVersionId() != null) {
            activeName = repository.findPrompt(ownerId, setting.activePromptVersionId())
                    .map(p -> "v" + p.versionNo() + " " + p.name()).orElse("");
        }
        if (activeName.isBlank()) {
            List<InvestRecords.PromptVersion> prompts = repository.listPrompts(ownerId);
            if (!prompts.isEmpty()) {
                InvestRecords.PromptVersion latest = prompts.get(0);
                repository.setActivePrompt(ownerId, latest.id());
                setting = repository.ensureSetting(ownerId);
                activeName = "v" + latest.versionNo() + " " + latest.name();
            }
        }
        return toView(setting, activeName);
    }

    @Transactional
    public InvestViews.AiSettingView updateSetting(String ownerId, InvestRequests.AiSettingRequest request) {
        if (request == null) {
            throw InvestException.validation("请求体不能为空");
        }
        InvestRecords.AiSetting current = repository.ensureSetting(ownerId);
        String dailyTime = request.dailySummaryTime() == null ? current.dailySummaryTime()
                : request.dailySummaryTime().trim();
        if (!dailyTime.matches("^([01]\\d|2[0-3]):[0-5]\\d$")) {
            throw InvestException.validation("每日总结时间格式应为 HH:mm");
        }
        int cooldown = request.cooldownSeconds() == null ? current.cooldownSeconds()
                : request.cooldownSeconds();
        if (cooldown < 0 || cooldown > 7 * 24 * 3600) {
            throw InvestException.validation("冷却时间需在 0 到 604800 秒之间");
        }
        String modelId = request.modelId() == null ? current.modelId() : request.modelId().trim();
        InvestRecords.AiSetting updated = repository.updateSetting(ownerId,
                request.enabled() == null ? current.enabled() : request.enabled(),
                request.triggerOnRule() == null ? current.triggerOnRule() : request.triggerOnRule(),
                request.autoIterationReview() == null ? current.autoIterationReview()
                        : request.autoIterationReview(),
                request.dailySummaryEnabled() == null ? current.dailySummaryEnabled()
                        : request.dailySummaryEnabled(),
                dailyTime, cooldown,
                request.notifyEnabled() == null ? current.notifyEnabled() : request.notifyEnabled(),
                modelId);
        return getSetting(ownerId);
    }

    @Transactional
    public List<InvestViews.PromptVersionView> listPrompts(String ownerId) {
        InvestRecords.AiSetting setting = getSettingEntity(ownerId);
        UUID activeId = setting.activePromptVersionId();
        return repository.listPrompts(ownerId).stream()
                .map(p -> toPromptView(p, p.id().equals(activeId))).toList();
    }

    @Transactional
    public InvestViews.PromptVersionView createPrompt(String ownerId, InvestRequests.PromptRequest request) {
        validatePrompt(request);
        InvestRecords.PromptVersion created = repository.insertPrompt(ownerId, request.name().trim(),
                request.systemPrompt().trim(), request.userTemplate().trim(),
                request.note() == null ? "" : request.note().trim());
        return toPromptView(created, false);
    }

    @Transactional
    public InvestViews.PromptVersionView updatePrompt(String ownerId, UUID id,
                                                      InvestRequests.PromptRequest request) {
        validatePrompt(request);
        repository.findPrompt(ownerId, id).orElseThrow(() -> InvestException.notFound("提示词版本不存在"));
        repository.updatePrompt(ownerId, id, request.name().trim(), request.systemPrompt().trim(),
                request.userTemplate().trim(), request.note() == null ? "" : request.note().trim());
        InvestRecords.PromptVersion updated = repository.findPrompt(ownerId, id).orElseThrow();
        return toPromptView(updated, updated.id().equals(getSettingEntity(ownerId).activePromptVersionId()));
    }

    @Transactional
    public void deletePrompt(String ownerId, UUID id) {
        InvestRecords.PromptVersion prompt = repository.findPrompt(ownerId, id)
                .orElseThrow(() -> InvestException.notFound("提示词版本不存在"));
        if (prompt.id().equals(getSettingEntity(ownerId).activePromptVersionId())) {
            throw InvestException.conflict("当前使用中的提示词不能删除，请先切换到其他版本");
        }
        repository.deletePrompt(ownerId, id);
    }

    @Transactional
    public InvestViews.PromptVersionView activatePrompt(String ownerId, UUID id) {
        InvestRecords.PromptVersion prompt = repository.findPrompt(ownerId, id)
                .orElseThrow(() -> InvestException.notFound("提示词版本不存在"));
        repository.setActivePrompt(ownerId, id);
        return toPromptView(prompt, true);
    }

    private InvestRecords.AiSetting getSettingEntity(String ownerId) {
        InvestRecords.AiSetting setting = repository.ensureSetting(ownerId);
        if (setting.activePromptVersionId() == null) {
            List<InvestRecords.PromptVersion> prompts = repository.listPrompts(ownerId);
            if (prompts.isEmpty()) {
                InvestRecords.PromptVersion created = repository.insertPrompt(ownerId, "默认提示词 v1",
                        AdviceService.DEFAULT_SYSTEM_PROMPT, AdviceService.DEFAULT_USER_TEMPLATE,
                        "系统初始化默认版本");
                repository.setActivePrompt(ownerId, created.id());
                return repository.ensureSetting(ownerId);
            }
            repository.setActivePrompt(ownerId, prompts.get(0).id());
            return repository.ensureSetting(ownerId);
        }
        return setting;
    }

    private static void validatePrompt(InvestRequests.PromptRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()
                || request.systemPrompt() == null || request.systemPrompt().isBlank()
                || request.userTemplate() == null || request.userTemplate().isBlank()) {
            throw InvestException.validation("名称、systemPrompt、userTemplate 均不能为空");
        }
        if (request.name().length() > 128 || request.systemPrompt().length() > 8000
                || request.userTemplate().length() > 8000
                || (request.note() != null && request.note().length() > 500)) {
            throw InvestException.validation("提示词字段超过长度限制");
        }
    }

    private static InvestViews.AiSettingView toView(InvestRecords.AiSetting setting, String activeName) {
        return new InvestViews.AiSettingView(setting.enabled(), setting.triggerOnRule(),
                setting.autoIterationReview(), setting.dailySummaryEnabled(), setting.dailySummaryTime(),
                setting.cooldownSeconds(), setting.notifyEnabled(), setting.modelId(),
                setting.activePromptVersionId(), activeName);
    }

    private static InvestViews.PromptVersionView toPromptView(InvestRecords.PromptVersion prompt,
                                                              boolean active) {
        return new InvestViews.PromptVersionView(prompt.id(), prompt.versionNo(), prompt.name(),
                prompt.systemPrompt(), prompt.userTemplate(), prompt.note(), prompt.createdAt(), active);
    }
}
