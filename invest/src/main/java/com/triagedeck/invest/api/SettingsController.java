package com.triagedeck.invest.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.service.AdviceService;
import com.triagedeck.invest.service.SettingsService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

@RestController
@RequestMapping("/api/invest")
public class SettingsController {

    private final SettingsService settingsService;
    private final AdviceService adviceService;

    public SettingsController(SettingsService settingsService, AdviceService adviceService) {
        this.settingsService = settingsService;
        this.adviceService = adviceService;
    }

    @PostMapping("/prompt-versions/preview")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.PromptPreviewView previewPrompt(@AuthenticationPrincipal CurrentActor actor,
                                                       @RequestBody InvestRequests.PromptPreviewRequest request) {
        return adviceService.previewPrompt(actor.subject(), request);
    }

    @GetMapping("/ai-setting")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.AiSettingView getSetting(@AuthenticationPrincipal CurrentActor actor) {
        return settingsService.getSetting(actor.subject());
    }

    @PutMapping("/ai-setting")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.AiSettingView updateSetting(@AuthenticationPrincipal CurrentActor actor,
                                                   @RequestBody InvestRequests.AiSettingRequest request) {
        return settingsService.updateSetting(actor.subject(), request);
    }

    @GetMapping("/prompt-versions")
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.PromptVersionView> listPrompts(@AuthenticationPrincipal CurrentActor actor) {
        return settingsService.listPrompts(actor.subject());
    }

    @PostMapping("/prompt-versions")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.PromptVersionView createPrompt(@AuthenticationPrincipal CurrentActor actor,
                                                      @RequestBody InvestRequests.PromptRequest request) {
        return settingsService.createPrompt(actor.subject(), request);
    }

    @PatchMapping("/prompt-versions/{id}")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.PromptVersionView updatePrompt(@AuthenticationPrincipal CurrentActor actor,
                                                      @PathVariable UUID id,
                                                      @RequestBody InvestRequests.PromptRequest request) {
        return settingsService.updatePrompt(actor.subject(), id, request);
    }

    @DeleteMapping("/prompt-versions/{id}")
    @RequirePermission(obj = "invest", act = "write")
    public void deletePrompt(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        settingsService.deletePrompt(actor.subject(), id);
    }

    @PostMapping("/prompt-versions/{id}/activate")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.PromptVersionView activatePrompt(@AuthenticationPrincipal CurrentActor actor,
                                                        @PathVariable UUID id) {
        return settingsService.activatePrompt(actor.subject(), id);
    }
}
