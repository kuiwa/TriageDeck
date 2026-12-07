# Bugfix：`weather:configure` 授权恒为 403

- 输入：`security/src/main/java/com/triagedeck/security/auth/PermissionService.java`、`security/src/main/resources/casbin/policy.csv`、`docs/02b-contract.md §5`、`alert/.../WeatherConfigController.java`
- 结果：一次通过（`./gradlew :security:test :alert:test`、`./gradlew build`、`npm run typecheck` 均通过）
- 人工改动：无

## 根因

`PermissionService.ACTIONS` 是 obj/act 白名单，`isAllowed()` 先判断 `ACTIONS.containsKey(obj)`。
天气功能上线时只往 `policy.csv` 加 `p, admin, weather, configure`，未同步 Java 白名单，
导致策略行永不参与求值、admin 恒被拒。

## 变更

- `PermissionService.ACTIONS` 增加 `"weather" -> ["configure"]`
- `PermissionServiceTest` 增 `should_allow_weather_configure_only_for_admin`、`should_reject_unknown_weather_action`
- `docs/02b-contract.md §5.3` 补 `p, admin, weather, configure` 及白名单注意事项
- `docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts` 的 `_perm/check` 枚举补 `weather` / `configure`
