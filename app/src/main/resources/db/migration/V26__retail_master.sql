create table retail_dealer (
    id uuid primary key,
    code varchar(32) not null unique,
    name varchar(128) not null,
    region varchar(64) not null,
    status varchar(16) not null check (status in ('ACTIVE', 'DISABLED')),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table retail_inventory_node (
    id uuid primary key,
    node_type varchar(24) not null check (node_type in ('FACTORY_WAREHOUSE', 'DEALER_STORE')),
    code varchar(32) not null,
    name varchar(128) not null,
    dealer_id uuid null references retail_dealer (id),
    region varchar(64) not null,
    status varchar(16) not null check (status in ('ACTIVE', 'DISABLED')),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_retail_inventory_node unique (node_type, code)
);

create table retail_channel_shop (
    id uuid primary key,
    channel varchar(16) not null check (channel in ('JD', 'TMALL', 'DOUYIN')),
    external_shop_id varchar(64) not null,
    name varchar(128) not null,
    auth_status varchar(16) not null check (auth_status in ('AUTHORIZED', 'UNAUTHORIZED')),
    owner varchar(128) null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_retail_channel_shop unique (channel, external_shop_id)
);

create table retail_user_scope (
    id uuid primary key,
    user_id varchar(255) not null,
    scope_type varchar(16) not null check (scope_type in ('ALL', 'DEALER', 'NODE')),
    dealer_id uuid null references retail_dealer (id),
    node_id uuid null references retail_inventory_node (id),
    created_at timestamptz not null default now(),
    constraint ck_retail_user_scope check (
        (scope_type = 'ALL' and dealer_id is null and node_id is null)
        or (scope_type = 'DEALER' and dealer_id is not null and node_id is null)
        or (scope_type = 'NODE' and dealer_id is null and node_id is not null)
    ),
    constraint uq_retail_user_scope unique nulls not distinct (user_id, scope_type, dealer_id, node_id)
);
