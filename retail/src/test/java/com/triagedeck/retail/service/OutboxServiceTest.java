package com.triagedeck.retail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.repo.RetailErpRepository;

import org.junit.jupiter.api.Test;

class OutboxServiceTest {

    private final RetailErpRepository repository = mock(RetailErpRepository.class);
    private final ErpGatewayPort gateway = mock(ErpGatewayPort.class);
    private final OutboxService service = new OutboxService(repository, gateway, new ObjectMapper().findAndRegisterModules(), 50, 5);

    private RetailRecords.Outbox outbox(int retryCount) {
        return new RetailRecords.Outbox(UUID.randomUUID(), "ORDER", UUID.randomUUID(), "ORDER_ALLOCATED",
                "{}", "PENDING", retryCount, null, null, Instant.now(), Instant.now());
    }

    @Test
    void should_mark_sent_when_gateway_succeeds() {
        RetailRecords.Outbox outbox = outbox(0);

        service.deliverOne(outbox);

        verify(gateway).deliver(outbox);
        verify(repository).markSent(outbox.id());
    }

    @Test
    void should_schedule_retry_when_gateway_fails() {
        RetailRecords.Outbox outbox = outbox(0);
        doThrow(new IllegalStateException("boom")).when(gateway).deliver(outbox);

        service.deliverOne(outbox);

        verify(repository).markFailed(eq(outbox.id()), eq(1), eq("boom"), any(Instant.class), eq(false));
        verify(repository, never()).markSent(any());
    }

    @Test
    void should_mark_dead_when_retry_limit_reached() {
        RetailRecords.Outbox outbox = outbox(4);
        doThrow(new IllegalStateException("boom")).when(gateway).deliver(outbox);

        service.deliverOne(outbox);

        verify(repository).markFailed(eq(outbox.id()), eq(5), eq("boom"), eq(null), eq(true));
    }

    @Test
    void should_insert_outbox_in_same_transaction() {
        UUID aggregateId = UUID.randomUUID();

        service.enqueue("ORDER", aggregateId, "ORDER_ALLOCATED", new RetailRecords.Order(
                aggregateId, "JD", UUID.randomUUID(), "EXT-1", "ALLOCATED", null, null, null,
                Instant.now(), Instant.now()));

        verify(repository).insertOutbox(eq(aggregateId), eq("ORDER"), eq("ORDER_ALLOCATED"), any());
    }
}
