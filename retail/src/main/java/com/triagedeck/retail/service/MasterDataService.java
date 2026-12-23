package com.triagedeck.retail.service;

import java.util.List;
import java.util.UUID;

import com.triagedeck.platform.audit.Auditable;
import com.triagedeck.retail.api.MasterDataRequests;
import com.triagedeck.retail.domain.MasterRecords;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.repo.RetailMasterRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MasterDataService {

    private final RetailMasterRepository repository;
    private final RetailScopeService scopeService;

    public MasterDataService(RetailMasterRepository repository, RetailScopeService scopeService) {
        this.repository = repository;
        this.scopeService = scopeService;
    }

    @Transactional(readOnly = true)
    public List<MasterRecords.Dealer> listDealers(String userId, List<String> roles) {
        requireScope(userId, roles);
        return repository.listDealers();
    }

    @Transactional
    @Auditable(action = "RETAIL_MASTER_CHANGED", targetType = "RETAIL_MASTER", targetIdParam = "request")
    public MasterRecords.Dealer createDealer(String userId, List<String> roles, MasterDataRequests.DealerRequest request) {
        requireAllScope(userId, roles);
        UUID id = UUID.randomUUID();
        repository.insertDealer(id, request.code(), request.name(), request.region());
        return repository.findDealer(id)
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "经销商不存在", HttpStatus.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public List<MasterRecords.InventoryNode> listNodes(String userId, List<String> roles) {
        requireScope(userId, roles);
        return repository.listNodes();
    }

    @Transactional
    @Auditable(action = "RETAIL_MASTER_CHANGED", targetType = "RETAIL_MASTER", targetIdParam = "request")
    public MasterRecords.InventoryNode createNode(String userId, List<String> roles, MasterDataRequests.NodeRequest request) {
        requireAllScope(userId, roles);
        if (request.nodeType() == com.triagedeck.retail.domain.RetailEnums.NodeType.DEALER_STORE
                && request.dealerId() == null) {
            throw new RetailException("RETAIL_VALIDATION_FAILED", "经销商店面必须指定 dealerId", HttpStatus.BAD_REQUEST);
        }
        if (request.dealerId() != null && !repository.dealerExists(request.dealerId())) {
            throw new RetailException("RETAIL_NOT_FOUND", "经销商不存在", HttpStatus.NOT_FOUND);
        }
        UUID id = UUID.randomUUID();
        repository.insertNode(id, request.nodeType().name(), request.code(), request.name(),
                request.dealerId(), request.region());
        return repository.findNode(id)
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "节点不存在", HttpStatus.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public List<MasterRecords.ChannelShop> listShops(String userId, List<String> roles) {
        requireScope(userId, roles);
        return repository.listShops();
    }

    @Transactional
    @Auditable(action = "RETAIL_MASTER_CHANGED", targetType = "RETAIL_MASTER", targetIdParam = "request")
    public MasterRecords.ChannelShop createShop(String userId, List<String> roles, MasterDataRequests.ShopRequest request) {
        requireAllScope(userId, roles);
        UUID id = UUID.randomUUID();
        repository.insertShop(id, request.channel().name(), request.externalShopId(), request.name(),
                request.authStatus().name(), request.owner());
        return repository.findShop(id)
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "网店不存在", HttpStatus.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public List<MasterRecords.SkuMapping> listMappings(String userId, List<String> roles) {
        requireScope(userId, roles);
        return repository.listMappings();
    }

    @Transactional
    @Auditable(action = "RETAIL_MAPPING_CHANGED", targetType = "RETAIL_MAPPING", targetIdParam = "request")
    public MasterRecords.SkuMapping createMapping(String userId, List<String> roles, MasterDataRequests.SkuMappingRequest request) {
        requireAllScope(userId, roles);
        if (!repository.shopExists(request.shopId())) {
            throw new RetailException("RETAIL_NOT_FOUND", "网店不存在", HttpStatus.NOT_FOUND);
        }
        if (!repository.productExists(request.erpSkuCode())) {
            throw new RetailException("RETAIL_NOT_FOUND", "ERP 商品不存在", HttpStatus.NOT_FOUND);
        }
        UUID id = UUID.randomUUID();
        repository.insertMapping(id, request.channel().name(), request.shopId(), request.externalSku(), request.erpSkuCode());
        return repository.findMapping(id)
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "映射不存在", HttpStatus.NOT_FOUND));
    }

    private void requireScope(String userId, List<String> roles) {
        scopeService.resolve(userId, roles);
    }

    private void requireAllScope(String userId, List<String> roles) {
        RetailScope scope = scopeService.resolve(userId, roles);
        if (scope.scopeType() != RetailScopeType.ALL) {
            throw new RetailException("RETAIL_DATA_SCOPE_FORBIDDEN", "当前数据范围不允许该操作", HttpStatus.FORBIDDEN);
        }
    }
}
