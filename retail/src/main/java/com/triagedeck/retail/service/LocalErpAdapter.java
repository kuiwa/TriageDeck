package com.triagedeck.retail.service;

import java.util.concurrent.atomic.AtomicInteger;

import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.repo.RetailErpRepository;

import org.springframework.stereotype.Component;

/**
 * 本地 ERP 模拟适配器：把 outbox 投递写进 retail_local_erp_receipt。
 * failNext 用于演示/测试重试与 DEAD（重启自动清零）。
 */
@Component
public class LocalErpAdapter implements ErpGatewayPort {

    private final RetailErpRepository repository;
    private final AtomicInteger failNext = new AtomicInteger();

    public LocalErpAdapter(RetailErpRepository repository) {
        this.repository = repository;
    }

    public void failNext(int count) {
        failNext.set(Math.max(0, count));
    }

    public int failuresRemaining() {
        return failNext.get();
    }

    @Override
    public void deliver(RetailRecords.Outbox outbox) {
        if (failNext.getAndUpdate(value -> value > 0 ? value - 1 : 0) > 0) {
            throw new IllegalStateException("simulated ERP delivery failure");
        }
        repository.insertReceipt(outbox.id(), outbox.aggregateType(), outbox.aggregateId(),
                outbox.eventType(), outbox.payload());
    }
}
