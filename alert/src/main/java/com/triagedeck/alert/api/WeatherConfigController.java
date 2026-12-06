package com.triagedeck.alert.api;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.triagedeck.alert.weather.WeatherCollector;
import com.triagedeck.alert.weather.WeatherConfigService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;

/**
 * 天气动态配置与手动拉取管理端点（ADR-0017 §2）：
 * 全部通过 Casbin {@link RequirePermission} 授权，不在代码中判断角色；首期仅 admin 拥有 {@code weather:configure}。
 */
@RestController
@RequestMapping("/api/weather")
public class WeatherConfigController {

    private final WeatherConfigService configService;
    private final WeatherCollector collector;
    private final TraceIds traceIds;

    public WeatherConfigController(WeatherConfigService configService, WeatherCollector collector,
            TraceIds traceIds) {
        this.configService = configService;
        this.collector = collector;
        this.traceIds = traceIds;
    }

    /** 注册或更新一个城市及其可选门限，添加后立即生效。 */
    @PostMapping("/locations")
    @RequirePermission(obj = "weather", act = "configure")
    public ResponseEntity<Object> upsertLocation(@RequestBody UpsertLocationRequest request) {
        configService.upsert(request.location(), request.highThreshold(), request.recoverThreshold());
        return ResponseEntity.ok(Map.of("location", request.location(), "status", "registered"));
    }

    /** 立即对所有已注册城市各执行一次 Open-Meteo 采集并发布 weather.observation。 */
    @PostMapping("/collect")
    @RequirePermission(obj = "weather", act = "configure")
    public ResponseEntity<Object> collectAll() {
        var locations = configService.locations();
        if (locations.isEmpty()) {
            return ResponseEntity.ok(Map.of("message", "no locations registered", "count", 0));
        }
        for (String location : locations) {
            try {
                collector.collectAndPublish(location);
            } catch (Exception e) {
                // 单个城市失败不阻断其他城市，已在 collectAndPublish 内记结构化错误
            }
        }
        return ResponseEntity.ok(Map.of("count", locations.size()));
    }

    public record UpsertLocationRequest(String location, Double highThreshold, Double recoverThreshold) {
    }
}
