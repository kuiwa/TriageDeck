package com.triagedeck.invest.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.triagedeck.invest.service.NotificationService;
import com.triagedeck.invest.service.SseHub;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

@RestController
@RequestMapping("/api/invest")
public class NotificationController {

    private final NotificationService notificationService;
    private final SseHub sseHub;

    public NotificationController(NotificationService notificationService, SseHub sseHub) {
        this.notificationService = notificationService;
        this.sseHub = sseHub;
    }

    @GetMapping("/notifications")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.NotificationListView list(@AuthenticationPrincipal CurrentActor actor,
                                                 @RequestParam(value = "limit", defaultValue = "100") int limit) {
        return notificationService.list(actor.subject(), limit);
    }

    @PostMapping("/notifications/{id}/read")
    @RequirePermission(obj = "invest", act = "write")
    public void markRead(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        notificationService.markRead(actor.subject(), id);
    }

    @PostMapping("/notifications/read-all")
    @RequirePermission(obj = "invest", act = "write")
    public int markAllRead(@AuthenticationPrincipal CurrentActor actor) {
        return notificationService.markAllRead(actor.subject());
    }

    /** 返回 SseEmitter 必须是直接返回值（不能用 ResponseEntity 包装），否则会被当普通对象序列化。 */
    @GetMapping("/notifications/stream")
    @RequirePermission(obj = "invest", act = "read")
    public SseEmitter stream(@AuthenticationPrincipal CurrentActor actor) {
        return sseHub.register(actor.subject());
    }

    @GetMapping("/notify-channels")
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.NotifyChannelView> listChannels(@AuthenticationPrincipal CurrentActor actor) {
        return notificationService.listChannels(actor.subject());
    }

    @PostMapping("/notify-channels")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.NotifyChannelView createChannel(@AuthenticationPrincipal CurrentActor actor,
                                                       @RequestBody InvestRequests.NotifyChannelRequest request) {
        return notificationService.createChannel(actor.subject(), request);
    }

    @PatchMapping("/notify-channels/{id}")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.NotifyChannelView updateChannel(@AuthenticationPrincipal CurrentActor actor,
                                                       @PathVariable UUID id,
                                                       @RequestBody InvestRequests.NotifyChannelRequest request) {
        return notificationService.updateChannel(actor.subject(), id, request);
    }

    @DeleteMapping("/notify-channels/{id}")
    @RequirePermission(obj = "invest", act = "write")
    public void deleteChannel(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        notificationService.deleteChannel(actor.subject(), id);
    }

    @PostMapping("/notify-channels/{id}/test")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.WebhookTestView testChannel(@AuthenticationPrincipal CurrentActor actor,
                                                   @PathVariable UUID id) {
        return notificationService.testChannel(actor.subject(), id);
    }
}
