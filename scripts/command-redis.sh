# 交互式
docker compose exec redis redis-cli

# 非交互
docker compose exec redis redis-cli LLEN alert:ingested          # 队列里还有几条
docker compose exec redis redis-cli LRANGE alert:ingested 0 -1   # 队列全部内容
docker compose exec redis redis-cli KEYS '*'                     # 所有 key
docker compose exec redis redis-cli KEYS 'alert:ingest:seen:*'   # 短期去重键
docker compose exec redis redis-cli TTL alert:ingest:seen:<hash> # 去重键剩余 TTL
docker compose exec redis redis-cli DBSIZE                       # key 总数
docker compose exec redis redis-cli MONITOR                      # 实时看所有命令（排查用）

# 塞一条测试告警
docker compose exec redis redis-cli RPUSH alert:ingested \
  '{"source":"demo","type":"threshold","resourceId":"dev-1","severity":"HIGH","message":"cpu high","occurredAt":"2026-11-30T10:00:00Z"}'

# 公网部署相关操作见 docs/ops/cloudflare-tunnel.md
#   ./scripts/cloudflare-tunnel.sh token-run      # 起隧道
#   ./scripts/cloudflare-tunnel.sh keycloak-uris  # 补 SPA 公网回跳地址
