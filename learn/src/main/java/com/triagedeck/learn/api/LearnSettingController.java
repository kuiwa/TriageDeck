package com.triagedeck.learn.api;

import com.triagedeck.learn.service.LearnSettingService;
import com.triagedeck.platform.security.RequirePermission;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** 学习中心全局设置（ADR-0086）：权限 learn:configure 由 Casbin 分配。 */
@RestController
@RequestMapping("/api/learn/settings")
public class LearnSettingController {

    private final LearnSettingService service;

    public LearnSettingController(LearnSettingService service) {
        this.service = service;
    }

    @GetMapping
    @RequirePermission(obj = "learn", act = "configure")
    public LearnSettingView get() {
        return new LearnSettingView(service.ocrRetries(), service.recognizePromptExtra());
    }

    @PutMapping
    @RequirePermission(obj = "learn", act = "configure")
    public LearnSettingView update(@Valid @RequestBody LearnSettingUpdateRequest request) {
        int retries = request.ocrRetries() == null
                ? service.ocrRetries() : service.updateOcrRetries(request.ocrRetries());
        String extra = request.recognizePromptExtra() == null
                ? service.recognizePromptExtra()
                : service.updateRecognizePromptExtra(request.recognizePromptExtra());
        return new LearnSettingView(retries, extra);
    }
}
