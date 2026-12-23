package com.triagedeck.retail.domain;

public final class RetailEnums {

    private RetailEnums() {
    }

    public enum NodeType {
        FACTORY_WAREHOUSE,
        DEALER_STORE
    }

    public enum Channel {
        JD,
        TMALL,
        DOUYIN
    }

    public enum AuthStatus {
        AUTHORIZED,
        UNAUTHORIZED
    }

    public enum EntityStatus {
        ACTIVE,
        DISABLED
    }
}
