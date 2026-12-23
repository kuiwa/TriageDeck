package com.triagedeck.retail.service;

import java.util.List;

import com.triagedeck.platform.audit.Auditable;
import com.triagedeck.retail.api.MasterDataViews;
import com.triagedeck.retail.domain.MasterRecords;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.repo.RetailMasterRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 本地 ERP 商品目录 -> retail_product 的同步。
 * 一期使用本地镜像表（LocalErpAdapter），二期真实 ERP 适配器替换数据来源。
 */
@Service
public class ProductSyncService {

    private final RetailMasterRepository repository;
    private final RetailScopeService scopeService;

    public ProductSyncService(RetailMasterRepository repository, RetailScopeService scopeService) {
        this.repository = repository;
        this.scopeService = scopeService;
    }

    @Transactional(readOnly = true)
    public List<MasterRecords.LocalErpProduct> listLocalProducts(String userId, List<String> roles) {
        requireAllScope(userId, roles);
        return repository.listLocalErpProducts();
    }

    @Transactional
    @Auditable(action = "RETAIL_ERP_SYNC", targetType = "RETAIL_ERP", targetIdParam = "userId")
    public MasterDataViews.SyncProductsResponse syncProducts(String userId, List<String> roles) {
        requireAllScope(userId, roles);
        List<MasterRecords.LocalErpProduct> products = repository.listLocalErpProducts();
        int created = 0;
        int updated = 0;
        for (MasterRecords.LocalErpProduct product : products) {
            boolean exists = repository.productExists(product.erpSkuCode());
            repository.syncProduct(product);
            if (exists) {
                updated++;
            } else {
                created++;
            }
        }
        return new MasterDataViews.SyncProductsResponse(products.size(), created, updated);
    }

    private void requireAllScope(String userId, List<String> roles) {
        RetailScope scope = scopeService.resolve(userId, roles);
        if (scope.scopeType() != RetailScopeType.ALL) {
            throw new RetailException("RETAIL_DATA_SCOPE_FORBIDDEN", "当前数据范围不允许该操作", HttpStatus.FORBIDDEN);
        }
    }
}
