package com.triagedeck.alert.api;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.triagedeck.alert.weather.WeatherCollector;
import com.triagedeck.alert.weather.WeatherConfigService;
import com.triagedeck.alert.weather.WeatherRuleService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;

/**
 * 天气动态配置与手动拉取管理端点（ADR-0017 §2、ADR-0021）：
 * 全部通过 Casbin {@link RequirePermission} 授权，不在代码中判断角色；首期仅 admin 拥有 {@code weather:configure}。
 */
@RestController
@RequestMapping("/api/weather")
public class WeatherConfigController {

    private final WeatherConfigService configService;
    private final WeatherCollector collector;
    private final WeatherRuleService ruleService;
    private final TraceIds traceIds;

    public WeatherConfigController(WeatherConfigService configService, WeatherCollector collector,
            WeatherRuleService ruleService, TraceIds traceIds) {
        this.configService = configService;
        this.collector = collector;
        this.ruleService = ruleService;
        this.traceIds = traceIds;
    }

    /** 注册一个城市，可显式提供坐标；添加后立即生效并持久化注册表。 */
    @PostMapping("/locations")
    @RequirePermission(obj = "weather", act = "configure")
    public ResponseEntity<Object> upsertLocation(@RequestBody UpsertLocationRequest request) {
        if (request.latitude() == null && request.longitude() == null) {
            configService.upsert(request.location());
        } else {
            configService.upsert(request.location(), request.latitude(), request.longitude());
        }
        return ResponseEntity.ok(Map.of("location", request.location(), "status", "registered"));
    }

    /** 已注册城市列表；注册表为空时回退静态配置的城市（坐标为 null，表示用配置默认值）。 */
    @GetMapping("/locations")
    @RequirePermission(obj = "weather", act = "configure")
    public ResponseEntity<Object> listLocations() {
        List<WeatherConfigService.LocationRegistration> registered = configService.registrations();
        if (!registered.isEmpty()) {
            return ResponseEntity.ok(Map.of("locations", registered, "persisted", true));
        }
        List<WeatherConfigService.LocationRegistration> fallback = configuredFallback();
        return ResponseEntity.ok(Map.of("locations", fallback, "persisted", false));
    }

    /** 删除城市：停止后续采集，保留已有告警直至每日过期任务清理。 */
    @DeleteMapping("/locations/{location}")
    @RequirePermission(obj = "weather", act = "configure")
    public ResponseEntity<Object> removeLocation(@PathVariable String location) {
        if (!configService.remove(location)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(Map.of("location", location, "status", "removed"));
    }

    /** 立即对所有已注册城市各执行一次 Open-Meteo 采集并发布 weather.observation。 */
    @PostMapping("/collect")
    @RequirePermission(obj = "weather", act = "configure")
    public ResponseEntity<Object> collectAll() {
        WeatherCollector.CollectOutcome outcome = collector.collectAllNow();
        if (outcome.count() == 0) {
            return ResponseEntity.ok(Map.of(
                    "message", "no locations registered",
                    "count", 0,
                    "succeeded", 0,
                    "failed", 0,
                    "failures", List.of()));
        }
        return ResponseEntity.ok(Map.of(
                "count", outcome.count(),
                "succeeded", outcome.succeeded(),
                "failed", outcome.failures().size(),
                "failures", outcome.failures()));
    }

    /** 查询当前天气门限文档（默认值 + 城市覆盖 + 每个城市的生效门限）。 */
    @GetMapping("/rules")
    @RequirePermission(obj = "weather", act = "configure")
    public ResponseEntity<Object> getRules() {
        ObjectNode document = ruleService.documentJson();
        document.set("effective", ruleService.effectiveJson(locationsForEffective()));
        return ResponseEntity.ok(document);
    }

    /** 更新天气门限配置（v2 或旧扁平格式），热更新立即生效，无需重启。 */
    @PutMapping("/rules")
    @RequirePermission(obj = "weather", act = "configure")
    public ResponseEntity<Object> updateRules(@RequestBody JsonNode newRules) {
        ObjectNode result = ruleService.updateThresholds(newRules);
        result.set("effective", ruleService.effectiveJson(locationsForEffective()));
        return ResponseEntity.ok(result);
    }

    private Set<String> locationsForEffective() {
        Set<String> cities = new LinkedHashSet<>(configService.locations());
        if (cities.isEmpty()) {
            configuredFallback().forEach(entry -> cities.add(entry.location()));
        }
        return cities;
    }

    private List<WeatherConfigService.LocationRegistration> configuredFallback() {
        return configService.fallbackRegistrations();
    }

    public record UpsertLocationRequest(String location, Double latitude, Double longitude) {
        /** 兼容仅传 location 的旧请求体。 */
        public UpsertLocationRequest(String location) {
            this(location, null, null);
        }
    }
}
