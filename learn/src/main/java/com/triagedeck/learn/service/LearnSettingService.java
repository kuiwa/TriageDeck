package com.triagedeck.learn.service;

import com.triagedeck.learn.repo.LearnSettingRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 学习中心全局设置读写（ADR-0086）：OCR 退化重试次数 0/1/2，缺省 1。 */
@Service
public class LearnSettingService {

    private static final Logger log = LoggerFactory.getLogger(LearnSettingService.class);

    static final String KEY_OCR_RETRIES = "ocr_retries";
    static final int DEFAULT_OCR_RETRIES = 1;
    static final int MAX_OCR_RETRIES = 2;
    static final String KEY_RECOGNIZE_PROMPT_EXTRA = "recognize_prompt_extra";
    static final int MAX_PROMPT_EXTRA_CHARS = 1000;

    private final LearnSettingRepository repository;

    public LearnSettingService(LearnSettingRepository repository) {
        this.repository = repository;
    }

    /** 当前生效的 OCR 重试次数；缺失/非法回退默认值 1。 */
    public int ocrRetries() {
        return repository.findValue(KEY_OCR_RETRIES)
                .map(LearnSettingService::parseRetries)
                .orElse(DEFAULT_OCR_RETRIES);
    }

    /** 识别补充提示词（ADR-0101）：仅追加到视觉模型错题判定提示词，空表示不追加。 */
    public String recognizePromptExtra() {
        return repository.findValue(KEY_RECOGNIZE_PROMPT_EXTRA)
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .orElse("");
    }

    public String updateRecognizePromptExtra(String extra) {
        String value = extra == null ? "" : extra.strip();
        if (value.length() > MAX_PROMPT_EXTRA_CHARS) {
            throw new IllegalArgumentException("recognizePromptExtra too long");
        }
        repository.upsert(KEY_RECOGNIZE_PROMPT_EXTRA, value);
        log.info("action=learn_setting_updated key={} length={}", KEY_RECOGNIZE_PROMPT_EXTRA, value.length());
        return value;
    }

    public int updateOcrRetries(int retries) {
        if (retries < 0 || retries > MAX_OCR_RETRIES) {
            throw new IllegalArgumentException("ocrRetries must be 0..2");
        }
        repository.upsert(KEY_OCR_RETRIES, String.valueOf(retries));
        log.info("action=learn_setting_updated key={} value={}", KEY_OCR_RETRIES, retries);
        return retries;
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
