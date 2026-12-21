package com.triagedeck.learn.api;

import java.util.List;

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
        return view();
    }

    @PutMapping
    @RequirePermission(obj = "learn", act = "configure")
    public LearnSettingView update(@Valid @RequestBody LearnSettingUpdateRequest request) {
        if (request.ocrRetries() != null) {
            service.updateOcrRetries(request.ocrRetries());
        }
        if (request.recognizePromptPresets() != null) {
            List<LearnPromptPresetView> presets = request.recognizePromptPresets().stream()
                    .map(item -> new LearnPromptPresetView(item.id(), item.name(), item.content()))
                    .toList();
            service.updatePromptPresets(presets, request.recognizePromptActiveId());
        } else if (request.recognizePromptExtra() != null) {
            service.updateRecognizePromptExtra(request.recognizePromptExtra());
        }
        return view();
    }

    private LearnSettingView view() {
        return new LearnSettingView(service.ocrRetries(), service.recognizePromptExtra(),
                service.recognizePromptActiveId(), service.recognizePromptPresets());
    }
}
