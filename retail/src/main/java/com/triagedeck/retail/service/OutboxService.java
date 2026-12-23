package com.triagedeck.retail.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.retail.api.ErpViews;
import com.triagedeck.retail.api.PageView;
import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.repo.RetailErpRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OutboxService {

    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);

    private final RetailErpRepository repository;
    private final ErpGatewayPort gateway;
    private final ObjectMapper objectMapper;
    private final int retryBatch;
    private final int maxRetry;

    public OutboxService(RetailErpRepository repository, ErpGatewayPort gateway, ObjectMapper objectMapper,
                         @Value("${app.retail.outbox.retry-batch:50}") int retryBatch,
                         @Value("${app.retail.outbox.max-retry:5}") int maxRetry) {
        this.repository = repository;
        this.gateway = gateway;
        this.objectMapper = objectMapper;
        this.retryBatch = retryBatch;
        this.maxRetry = maxRetry;
    }

    /** 同事务入队：业务变更回滚时 outbox 一起回滚。 */
    @Transactional
    public void enqueue(String aggregateType, java.util.UUID aggregateId, String eventType, Object payload) {
        repository.insertOutbox(aggregateId, aggregateType, eventType, toJson(payload));
    }

    @Transactional(readOnly = true)
    public PageView<ErpViews.OutboxView> outbox(int page, int size) {
        return new PageView<>(
                repository.findOutbox(size, page * size).stream().map(ErpViews.OutboxView::from).toList(),
                repository.countOutbox(), page, size);
    }

    @Transactional(readOnly = true)
    public PageView<ErpViews.ReceiptView> receipts(int page, int size) {
        return new PageView<>(
                repository.findReceipts(size, page * size).stream().map(ErpViews.ReceiptView::from).toList(),
                repository.countReceipts(), page, size);
    }

    @Scheduled(fixedDelayString = "${app.retail.outbox.poll-interval:10000}")
    public void poll() {
        for (RetailRecords.Outbox outbox : repository.findDeliverable(retryBatch)) {
            deliverOne(outbox);
        }
    }

    @Transactional
    public void deliverOne(RetailRecords.Outbox outbox) {
        try {
            gateway.deliver(outbox);
            repository.markSent(outbox.id());
        } catch (RuntimeException failure) {
            int retryCount = outbox.retryCount() + 1;
            boolean dead = retryCount >= maxRetry;
            Instant nextRetryAt = dead ? null : Instant.now().plus(retryCount, ChronoUnit.MINUTES);
            int updated = repository.markFailed(outbox.id(), retryCount, failure.getMessage(), nextRetryAt, dead);
            if (updated == 1) {
                log.info("action=retail_outbox_failed outboxId={} eventType={} retryCount={} dead={}",
                        outbox.id(), outbox.eventType(), retryCount, dead);
            }
        }
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("outbox payload serialization failed", exception);
        }
    }
}
