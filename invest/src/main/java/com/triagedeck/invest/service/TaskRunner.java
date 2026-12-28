package com.triagedeck.invest.service;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/** 轻量后台任务（虚拟线程）：用于回补行情等不阻塞请求的工作。 */
@Component
public class TaskRunner {

    private static final Logger log = LoggerFactory.getLogger(TaskRunner.class);
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public void run(String action, Runnable task) {
        executor.submit(() -> {
            try {
                task.run();
            } catch (Exception exception) {
                log.warn("action={} error={}", action, exception.getClass().getSimpleName());
            }
        });
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
