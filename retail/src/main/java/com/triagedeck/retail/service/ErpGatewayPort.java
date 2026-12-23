package com.triagedeck.retail.service;

import com.triagedeck.retail.domain.RetailRecords;

/** ERP 回传端口：一期由本地模拟适配器实现，二期替换为真实 ERP HTTP 适配器。 */
public interface ErpGatewayPort {

    void deliver(RetailRecords.Outbox outbox);
}
