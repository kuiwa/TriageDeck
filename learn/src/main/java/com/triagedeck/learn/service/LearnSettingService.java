package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnPromptPresetView;
import com.triagedeck.learn.repo.LearnSettingRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** 学习中心全局设置读写（ADR-0086）：OCR 退化重试次数 0/1/2，缺省 1；多条提示词预设（ADR-0118）。 */
@Service
public class LearnSettingService {

    private static final Logger log = LoggerFactory.getLogger(LearnSettingService.class);

    static final String KEY_OCR_RETRIES = "ocr_retries";
    static final int DEFAULT_OCR_RETRIES = 1;
    static final int MAX_OCR_RETRIES = 2;
    static final String KEY_RECOGNIZE_PROMPT_EXTRA = "recognize_prompt_extra";
    static final String KEY_RECOGNIZE_PROMPT_PRESETS = "recognize_prompt_presets";
    static final String KEY_RECOGNIZE_PROMPT_ACTIVE_ID = "recognize_prompt_active_id";
    static final int MAX_PROMPT_EXTRA_CHARS = 1000;
    static final int MAX_PROMPT_PRESETS = 20;
    static final int MAX_PRESET_NAME_CHARS = 50;
    static final String LEGACY_PRESET_ID = "legacy";
    static final String LEGACY_PRESET_NAME = "默认提示词";

    private final LearnSettingRepository repository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public LearnSettingService(LearnSettingRepository repository) {
        this.repository = repository;
    }

    /** 当前生效的 OCR 重试次数；缺失/非法回退默认值 1。 */
    public int ocrRetries() {
        return repository.findValue(KEY_OCR_RETRIES)
                .map(LearnSettingService::parseRetries)
                .orElse(DEFAULT_OCR_RETRIES);
    }

    /** 当前生效的识别补充提示词（ADR-0101）：活动预设的内容，空表示不追加。 */
    public String recognizePromptExtra() {
        return repository.findValue(KEY_RECOGNIZE_PROMPT_EXTRA)
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .orElse("");
    }

    /** 兼容旧接口：单条提示词写入并清空预设列表，下次读取时合成为一条「默认提示词」。 */
    public String updateRecognizePromptExtra(String extra) {
        String value = extra == null ? "" : extra.strip();
        if (value.length() > MAX_PROMPT_EXTRA_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "recognizePromptExtra too long");
        }
        repository.upsert(KEY_RECOGNIZE_PROMPT_EXTRA, value);
        repository.upsert(KEY_RECOGNIZE_PROMPT_PRESETS, "");
        repository.upsert(KEY_RECOGNIZE_PROMPT_ACTIVE_ID, "");
        log.info("action=learn_setting_updated key={} length={}", KEY_RECOGNIZE_PROMPT_EXTRA, value.length());
        return value;
    }

    /** 提示词预设列表（ADR-0118）；旧数据只有单条时合成为一条「默认提示词」。 */
    public List<LearnPromptPresetView> recognizePromptPresets() {
        List<LearnPromptPresetView> stored = readPresets();
        if (!stored.isEmpty()) {
            return stored;
        }
        String legacy = recognizePromptExtra();
        return legacy.isEmpty()
                ? List.of()
                : List.of(new LearnPromptPresetView(LEGACY_PRESET_ID, LEGACY_PRESET_NAME, legacy));
    }

    /** 当前生效的预设 id；未配置或失效时回退第一条（无预设为空串）。 */
    public String recognizePromptActiveId() {
        List<LearnPromptPresetView> presets = recognizePromptPresets();
        if (presets.isEmpty()) {
            return "";
        }
        String stored = repository.findValue(KEY_RECOGNIZE_PROMPT_ACTIVE_ID)
                .map(String::strip)
                .orElse("");
        boolean matched = presets.stream().anyMatch(preset -> preset.id().equals(stored));
        return matched ? stored : presets.get(0).id();
    }

    /**
     * 保存提示词预设与生效项（ADR-0118）；同时把生效内容同步到 recognize_prompt_extra，
     * 识别逻辑与作业复制（ADR-0117）直接读取该键即可。
     */
    public List<LearnPromptPresetView> updatePromptPresets(List<LearnPromptPresetView> raw, String activeId) {
        if (raw != null && raw.size() > MAX_PROMPT_PRESETS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "too many prompt presets");
        }
        List<LearnPromptPresetView> normalized = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        int index = 0;
        for (LearnPromptPresetView item : raw == null ? List.<LearnPromptPresetView>of() : raw) {
            index++;
            String content = item.content() == null ? "" : item.content().strip();
            if (content.isEmpty()) {
                continue;
            }
            if (content.length() > MAX_PROMPT_EXTRA_CHARS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "recognizePromptExtra too long");
            }
            String name = item.name() == null ? "" : item.name().strip();
            if (name.isEmpty()) {
                name = "提示词 " + index;
            }
            if (name.length() > MAX_PRESET_NAME_CHARS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "prompt preset name too long");
            }
            String id = item.id() == null ? "" : item.id().strip();
            if (id.isEmpty() || id.length() > 64 || !ids.add(id)) {
                id = UUID.randomUUID().toString();
                ids.add(id);
            }
            normalized.add(new LearnPromptPresetView(id, name, content));
        }
        final String effectiveActive;
        if (normalized.isEmpty()) {
            effectiveActive = "";
        } else {
            String candidate = activeId == null ? "" : activeId.strip();
            effectiveActive = normalized.stream().anyMatch(preset -> preset.id().equals(candidate))
                    ? candidate
                    : normalized.get(0).id();
        }
        String activeContent = normalized.stream()
                .filter(preset -> preset.id().equals(effectiveActive))
                .map(LearnPromptPresetView::content)
                .findFirst()
                .orElse("");
        repository.upsert(KEY_RECOGNIZE_PROMPT_PRESETS, writePresets(normalized));
        repository.upsert(KEY_RECOGNIZE_PROMPT_ACTIVE_ID, effectiveActive);
        repository.upsert(KEY_RECOGNIZE_PROMPT_EXTRA, activeContent);
        log.info("action=learn_prompt_presets_updated count={} activeId={} activeLength={}",
                normalized.size(), effectiveActive, activeContent.length());
        return normalized;
    }

    public int updateOcrRetries(int retries) {
        if (retries < 0 || retries > MAX_OCR_RETRIES) {
            throw new IllegalArgumentException("ocrRetries must be 0..2");
        }
        repository.upsert(KEY_OCR_RETRIES, String.valueOf(retries));
        log.info("action=learn_setting_updated key={} value={}", KEY_OCR_RETRIES, retries);
        return retries;
    }

    private List<LearnPromptPresetView> readPresets() {
        String json = repository.findValue(KEY_RECOGNIZE_PROMPT_PRESETS).orElse("");
        if (json.isBlank()) {
            return List.of();
        }
        try {
            List<LearnPromptPresetView> parsed = objectMapper.readValue(json,
                    new TypeReference<List<LearnPromptPresetView>>() { });
            if (parsed == null) {
                return List.of();
            }
            return parsed.stream()
                    .filter(item -> item != null && item.id() != null && !item.id().isBlank()
                            && item.content() != null && !item.content().isBlank())
                    .toList();
        } catch (Exception e) {
            log.warn("action=learn_prompt_presets_unreadable reason={}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    private String writePresets(List<LearnPromptPresetView> presets) {
        try {
            return objectMapper.writeValueAsString(presets);
        } catch (Exception e) {
            throw new IllegalStateException("cannot serialize prompt presets", e);
        }
    }

    private static int parseRetries(String value) {
        try {
            int parsed = Integer.parseInt(value == null ? "" : value.strip());
            return parsed >= 0 && parsed <= MAX_OCR_RETRIES ? parsed : DEFAULT_OCR_RETRIES;
        } catch (NumberFormatException e) {
            return DEFAULT_OCR_RETRIES;
        }
    }
}
