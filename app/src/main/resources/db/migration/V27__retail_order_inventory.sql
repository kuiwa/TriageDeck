create table retail_product (
    id uuid primary key,
    erp_sku_code varchar(64) not null unique,
    name varchar(128) not null,
    spec varchar(128) null,
    unit varchar(16) not null,
    status varchar(16) not null check (status in ('ACTIVE', 'DISABLED')),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table retail_sku_mapping (
    id uuid primary key,
    channel varchar(16) not null check (channel in ('JD', 'TMALL', 'DOUYIN')),
    shop_id uuid not null references retail_channel_shop (id),
    external_sku varchar(64) not null,
    erp_sku_code varchar(64) not null,
    status varchar(16) not null check (status in ('ACTIVE', 'DISABLED')),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_retail_sku_mapping unique (channel, shop_id, external_sku)
);
create index idx_retail_sku_mapping_shop_status on retail_sku_mapping (channel, shop_id, status);

create table retail_order (
    id uuid primary key,
    channel varchar(16) not null check (channel in ('JD', 'TMALL', 'DOUYIN')),
    shop_id uuid not null references retail_channel_shop (id),
    external_order_no varchar(64) not null,
    status varchar(24) not null check (status in ('PENDING_REVIEW', 'ALLOCATED', 'FULFILLING', 'COMPLETED', 'CANCELLED')),
    buyer_name varchar(64) null,
    receiver_region varchar(64) null,
    cancel_reason varchar(255) null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_retail_order unique (channel, shop_id, external_order_no)
);
create index idx_retail_order_status_created on retail_order (status, created_at);
create index idx_retail_order_shop_created on retail_order (shop_id, created_at);

create table retail_order_line (
    id uuid primary key,
    order_id uuid not null references retail_order (id),
    line_no int not null,
    external_sku varchar(64) not null,
    erp_sku_code varchar(64) null,
    qty int not null check (qty > 0),
    allocated_node_id uuid null references retail_inventory_node (id),
    created_at timestamptz not null default now(),
    constraint uq_retail_order_line unique (order_id, line_no)
);

create table retail_inventory_balance (
    id uuid primary key,
    node_id uuid not null references retail_inventory_node (id),
    sku_code varchar(64) not null,
    on_hand int not null check (on_hand >= 0),
    reserved int not null check (reserved >= 0),
    updated_at timestamptz not null default now(),
    constraint uq_retail_inventory_balance unique (node_id, sku_code),
    constraint ck_retail_inventory_balance check (reserved <= on_hand)
);

create table retail_inventory_ledger (
    id uuid primary key,
    node_id uuid not null references retail_inventory_node (id),
    sku_code varchar(64) not null,
    biz_type varchar(16) not null check (biz_type in ('INBOUND', 'OUTBOUND', 'ADJUST', 'RESERVE', 'RELEASE', 'CONSUME')),
    biz_no varchar(64) not null,
    qty_delta int not null,
    on_hand_after int not null,
    reserved_after int not null,
    operator_id varchar(255) not null,
    occurred_at timestamptz not null default now(),
    trace_id varchar(64) null
);
create index idx_retail_inventory_ledger_node_sku_time on retail_inventory_ledger (node_id, sku_code, occurred_at desc);
create index idx_retail_inventory_ledger_biz_no on retail_inventory_ledger (biz_no);

create table retail_stock_reservation (
    id uuid primary key,
    order_id uuid not null references retail_order (id),
    order_line_id uuid not null references retail_order_line (id),
    node_id uuid not null references retail_inventory_node (id),
    sku_code varchar(64) not null,
    qty int not null check (qty > 0),
    status varchar(16) not null check (status in ('RESERVED', 'RELEASED', 'CONSUMED')),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_retail_stock_reservation unique (order_id, order_line_id, node_id, sku_code)
);
create index idx_retail_stock_reservation_order_status on retail_stock_reservation (order_id, status);
