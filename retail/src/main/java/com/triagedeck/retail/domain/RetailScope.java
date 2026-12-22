package com.triagedeck.retail.domain;

import java.util.UUID;

public record RetailScope(RetailScopeType scopeType, UUID dealerId, UUID nodeId) {
}
