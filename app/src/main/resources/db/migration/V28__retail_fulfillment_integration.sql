create table retail_outbound (
    id uuid primary key,
    outbound_no varchar(64) not null unique,
    order_id uuid not null references retail_order (id),
    node_id uuid not null references retail_inventory_node (id),
    status varchar(16) not null check (status in ('CREATED', 'PICKING', 'PACKED', 'SHIPPED', 'CANCELLED')),
    carrier varchar(64) null,
    tracking_no varchar(128) null,
    shipped_at timestamptz null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index idx_retail_outbound_order on retail_outbound (order_id);
create index idx_retail_outbound_status_created on retail_outbound (status, created_at);

create table retail_outbound_line (
    id uuid primary key,
    outbound_id uuid not null references retail_outbound (id),
    order_line_id uuid not null references retail_order_line (id),
    sku_code varchar(64) not null,
    qty int not null check (qty > 0),
    constraint uq_retail_outbound_line unique (outbound_id, order_line_id)
);

create table retail_delivery_install (
    id uuid primary key,
    outbound_id uuid not null unique references retail_outbound (id),
    status varchar(24) not null check (status in ('PENDING_APPOINTMENT', 'APPOINTED', 'DELIVERING', 'INSTALLING', 'SIGNED', 'EXCEPTION')),
    appointment_at timestamptz null,
    delivered_at timestamptz null,
    installed_at timestamptz null,
    signed_at timestamptz null,
    exception_type varchar(32) null,
    remark varchar(255) null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table retail_erp_outbox (
    id uuid primary key,
    aggregate_type varchar(32) not null,
    aggregate_id uuid not null,
    event_type varchar(32) not null,
    payload jsonb not null,
    status varchar(16) not null check (status in ('PENDING', 'SENT', 'RETRY', 'DEAD')),
    retry_count int not null default 0,
    next_retry_at timestamptz null,
    last_error varchar(512) null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_retail_erp_outbox unique (aggregate_type, aggregate_id, event_type)
);
create index idx_retail_erp_outbox_status_next on retail_erp_outbox (status, next_retry_at);

create table retail_integration_inbox (
    id uuid primary key,
    source varchar(16) not null check (source in ('CHANNEL', 'ERP')),
    idempotency_key varchar(128) not null,
    payload jsonb not null,
    status varchar(16) not null check (status in ('RECEIVED', 'PROCESSED', 'FAILED')),
    received_at timestamptz not null default now(),
    processed_at timestamptz null,
    constraint uq_retail_integration_inbox unique (source, idempotency_key)
);

create table retail_local_erp_product (
    id uuid primary key,
    erp_sku_code varchar(64) not null unique,
    name varchar(128) not null,
    spec varchar(128) null,
    unit varchar(16) not null,
    status varchar(16) not null check (status in ('ACTIVE', 'DISABLED')),
    updated_at timestamptz not null default now()
);

create table retail_local_erp_receipt (
    id uuid primary key,
    outbox_id uuid not null references retail_erp_outbox (id),
    aggregate_type varchar(32) not null,
    aggregate_id uuid not null,
    event_type varchar(32) not null,
    payload jsonb not null,
    received_at timestamptz not null default now()
);
create index idx_retail_local_erp_receipt_agg on retail_local_erp_receipt (aggregate_type, aggregate_id);
