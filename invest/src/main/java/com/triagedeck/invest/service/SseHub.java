package com.triagedeck.invest.service;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 按 owner_id 维护站内通知 SSE 连接；重启后前端自动重连。 */
@Component
public class SseHub {

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);
    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final AtomicLong connectionSeq = new AtomicLong();

    public SseEmitter register(String ownerId) {
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L);
        CopyOnWriteArrayList<SseEmitter> list = emitters.computeIfAbsent(ownerId,
                key -> new CopyOnWriteArrayList<>());
        list.add(emitter);
        long id = connectionSeq.incrementAndGet();
        emitter.onCompletion(() -> remove(ownerId, emitter));
        emitter.onTimeout(() -> remove(ownerId, emitter));
        emitter.onError(error -> remove(ownerId, emitter));
        try {
            emitter.send(SseEmitter.event().name("connected").data("{\"connection\":" + id + "}"));
        } catch (IOException exception) {
            remove(ownerId, emitter);
        }
        return emitter;
    }

    public void send(String ownerId, String event, Object data) {
        List<SseEmitter> list = emitters.get(ownerId);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(event).data(data));
            } catch (Exception exception) {
                remove(ownerId, emitter);
                log.debug("action=invest_sse_dropped owner={}", ownerId);
            }
        }
    }

    private void remove(String ownerId, SseEmitter emitter) {
        List<SseEmitter> list = emitters.get(ownerId);
        if (list != null) {
            list.remove(emitter);
        }
    }
}
