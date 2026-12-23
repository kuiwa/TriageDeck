#!/usr/bin/env bash
# 幂等写入零售演示数据（个人学习用途）：工厂仓、经销商与店面、网店、本地 ERP 商品、SKU 映射、初始库存，
# 并把 Keycloak 演示账号（retail-operator / retail-warehouse / dealer-a / dealer-b / admin）绑定到数据范围。
# 前置：已执行过 scripts/sync-keycloak-client.sh（或 keycloak-init）创建零售演示账号。
# 用法：./scripts/seed-retail-demo.sh                         # 本地栈
#       TD_COMPOSE=server ./scripts/seed-retail-demo.sh       # 服务器栈
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

compose_args=(-f docker-compose.yml)
if [[ "${TD_COMPOSE:-}" == "server" ]]; then
  compose_args+=(-f compose.server.yml)
fi

psql_td() {
  docker compose "${compose_args[@]}" exec -T postgres psql -U triagedeck -d triagedeck "$@"
}

kc_sub() {
  local username="$1"
  docker compose "${compose_args[@]}" exec -T postgres psql -U triagedeck -d keycloak -At \
    -c "select ue.id from user_entity ue join realm r on r.id = ue.realm_id where r.name = 'triagedeck' and (ue.username = '$username' or ue.email = '$username@triagedeck.local') limit 1" \
    | tr -d '[:space:]'
}

psql_td -v ON_ERROR_STOP=1 <<'SQL'
insert into retail_dealer (id, code, name, region, status) values
  ('11111111-1111-1111-1111-111111111111', 'D-EAST', '华东经销商', '华东', 'ACTIVE'),
  ('22222222-2222-2222-2222-222222222222', 'D-SOUTH', '华南经销商', '华南', 'ACTIVE')
on conflict (code) do nothing;

insert into retail_inventory_node (id, node_type, code, name, dealer_id, region, status) values
  ('aaaaaaa1-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'FACTORY_WAREHOUSE', 'WH-SC', '成都工厂仓', null, '成都', 'ACTIVE'),
  ('bbbbbbb1-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'DEALER_STORE', 'ST-EAST', '华东旗舰店', '11111111-1111-1111-1111-111111111111', '华东', 'ACTIVE'),
  ('bbbbbbb2-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'DEALER_STORE', 'ST-SOUTH', '华南旗舰店', '22222222-2222-2222-2222-222222222222', '华南', 'ACTIVE')
on conflict (node_type, code) do nothing;

insert into retail_channel_shop (id, channel, external_shop_id, name, auth_status) values
  ('ccccccc1-cccc-cccc-cccc-cccccccccccc', 'JD', 'JD-SHOP-01', '京东旗舰店', 'AUTHORIZED'),
  ('ccccccc2-cccc-cccc-cccc-cccccccccccc', 'TMALL', 'TMALL-SHOP-01', '天猫旗舰店', 'AUTHORIZED'),
  ('ccccccc3-cccc-cccc-cccc-cccccccccccc', 'DOUYIN', 'DY-SHOP-01', '抖音小店', 'AUTHORIZED')
on conflict (channel, external_shop_id) do nothing;

insert into retail_local_erp_product (id, erp_sku_code, name, spec, unit, status) values
  ('ddddddd1-dddd-dddd-dddd-dddddddddddd', 'ERP-SOFA-001', '三人位布艺沙发', '2.2m', '张', 'ACTIVE'),
  ('ddddddd2-dddd-dddd-dddd-dddddddddddd', 'ERP-TABLE-001', '实木餐桌', '1.6m', '张', 'ACTIVE'),
  ('ddddddd3-dddd-dddd-dddd-dddddddddddd', 'ERP-BED-001', '双人床', '1.8m', '张', 'ACTIVE'),
  ('ddddddd4-dddd-dddd-dddd-dddddddddddd', 'ERP-CHAIR-001', '实木餐椅', '标准', '把', 'ACTIVE'),
  ('ddddddd5-dddd-dddd-dddd-dddddddddddd', 'ERP-CAB-001', '四门衣柜', '2.0m', '组', 'ACTIVE')
on conflict (erp_sku_code) do nothing;

insert into retail_product (id, erp_sku_code, name, spec, unit, status)
select id, erp_sku_code, name, spec, unit, status from retail_local_erp_product
on conflict (erp_sku_code) do nothing;

insert into retail_sku_mapping (id, channel, shop_id, external_sku, erp_sku_code, status)
select gen_random_uuid(), s.channel, s.id, s.channel || '-' || p.erp_sku_code, p.erp_sku_code, 'ACTIVE'
from retail_channel_shop s cross join retail_local_erp_product p
where s.external_shop_id in ('JD-SHOP-01', 'TMALL-SHOP-01', 'DY-SHOP-01')
on conflict (channel, shop_id, external_sku) do nothing;

insert into retail_inventory_balance (id, node_id, sku_code, on_hand, reserved)
select gen_random_uuid(), n.id, p.erp_sku_code, 100, 0
from retail_inventory_node n cross join retail_local_erp_product p
where n.code = 'WH-SC'
on conflict (node_id, sku_code) do nothing;
SQL

bind_scope() {
  local username="$1" scope_type="$2" dealer_id="$3" node_id="$4"
  local uid
  uid="$(kc_sub "$username")"
  if [[ -z "$uid" ]]; then
    echo "[scope] skip $username: keycloak user not found (run sync-keycloak-client.sh first)" >&2
    return 0
  fi
  psql_td -v ON_ERROR_STOP=1 -q \
    -v uid="$uid" -v scope="$scope_type" -v dealer_id="${dealer_id:-}" -v node_id="${node_id:-}" \
    -c "insert into retail_user_scope (id, user_id, scope_type, dealer_id, node_id)
        values (gen_random_uuid(), :'uid', :'scope',
                nullif(:'dealer_id', '')::uuid, nullif(:'node_id', '')::uuid)
        on conflict (user_id, scope_type, dealer_id, node_id) do nothing" >/dev/null
  echo "[scope] $username -> $scope_type"
}

bind_scope admin ALL "" ""
bind_scope retail-operator ALL "" ""
bind_scope retail-warehouse NODE "" "aaaaaaa1-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
bind_scope dealer-a DEALER "11111111-1111-1111-1111-111111111111" ""
bind_scope dealer-b DEALER "22222222-2222-2222-2222-222222222222" ""

echo "retail demo data + user scopes seeded (idempotent)"
