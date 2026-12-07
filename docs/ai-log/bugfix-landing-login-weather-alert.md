# Bugfix：官网中文登录入口不可达 / 天气采集成功但告警不新增

- 输入：`frontend/src/landing/appLink.ts`、`frontend/src/shared/i18n/locales.ts`、
  `alert/src/main/java/com/triagedeck/alert/weather/WeatherObservationRepository.java`、
  `alert/.../WeatherKafkaConsumerService.java`、`docs/ops/reverse-proxy.md`；
  线上证据：nginx `access.log`、`weather.observation.dlt` 消息头与堆栈、
  `weather_observation` / `alerts_active` 行数。
- 结果：后端测试与前端构建一次通过（`./gradlew :alert:test`、
  `cd frontend && npm run typecheck && npm run build`）
- 人工改动：无

## Bug 1：中文登录按钮指向带 `?lang=` 的地址，浏览器无法访问

- 根因：`buildAppLoginUrl` 无条件附加语言参数，中文（默认语言）也生成
  `https://app.kevivian.com/?lang=zh`。服务器本机对该地址返回 200，但浏览器请求未到达
  nginx（access log 无对应记录），即在入口链路被拦截；同一时刻裸地址 `https://app.kevivian.com/`
  访问正常。控制台目前只有中文，`?lang=zh` 不改变任何行为。
- 修复：默认语言直接使用裸地址，只有非默认语言才附加 `?lang=`（英文入口暂未实现）。
- 注意：这是前端规避，入口层为何拦截带查询参数的请求仍需运维侧确认。

## Bug 2：手动采集返回 `succeeded=2`，活动告警无变化

- 根因：`WeatherObservationRepository.insertIfAbsent` 直接把 `Instant` 作为 JDBC 参数绑定，
  PostgreSQL 无法推断 `timestamptz` 类型：
  `PSQLException: Can't infer the SQL type to use for an instance of java.time.Instant`。
  观测快照事务回滚 → 消息重试后进 `weather.observation.dlt` → 告警评估未执行。
  采集端点的 `succeeded` 只表示 Open-Meteo 抓取与 Kafka 入队成功，不代表消费成功。
- 修复：绑定 `Timestamp.from(...)`；新增 `WeatherObservationRepositoryTest` 锁住参数类型。
- 线上遗留：DLT 中的旧消息不会自动重放，下一次定时采集或再次点击采集即可恢复。
