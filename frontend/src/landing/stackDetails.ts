/** 官网技术栈点击后的代码片段与界面预览（内容取自本仓库实现）。 */

export type StackPreview =
  | "virtual-threads"
  | "request-route"
  | "jpa-mapping"
  | "flyway"
  | "postgres-upsert"
  | "kafka-partitions"
  | "redis-cache"
  | "react-tree"
  | "typescript-check"
  | "vite-build"
  | "query-cache"
  | "oidc-pkce"
  | "casbin-matrix"
  | "compose-stack"
  | "github-actions"
  | "nginx-proxy"
  | "generic";

export interface StackDetail {
  language: string;
  preview: StackPreview;
  snippet: string;
}

const ALERT_TABLE = `<table className="alert-table">
  <thead>
    <tr><th>级别</th><th>来源</th><th>最近发生</th></tr>
  </thead>
  <tbody>
    {rows.map((alert) => (
      <tr key={alert.fingerprint}>
        <td><SeverityBadge value={alert.severity} /></td>
        <td>{alert.source}</td>
        <td>{formatLocalDateTime(alert.lastSeenAt)}</td>
      </tr>
    ))}
  </tbody>
</table>`;

const THRESHOLDS = `private static Hit classify(Double value, Map<Severity, Double> thresholds,
        Direction direction) {
    Severity matched = Severity.INFO;
    for (Severity severity : ORDERED) {
        Double threshold = thresholds.get(severity);
        if (threshold == null) continue;
        boolean hit = direction == Direction.HIGH
                ? value >= threshold
                : value <= threshold;
        if (hit) matched = severity;
    }
    return new Hit(matched, direction);
}`;

const KAFKA_PIPELINE = `@KafkaListener(topics = "\${app.kafka.topics.weather-observation}")
public void onObservation(String payload) {
    WeatherObservationMessage msg = parse(payload);
    if (!obsRepo.insertIfAbsent(msg.collectionId(), ...)) {
        return; // 幂等：同一采集轮次不重复入库
    }
    evaluate(msg);
}`;

export const STACK_DETAILS: Record<string, StackDetail> = {
  "Java 21": {
    language: "java",
    preview: "virtual-threads",
    snippet: `@Service
public class AlertIngestService {
    @Transactional
    public AlertIngestResult ingest(AlertIngestCommand cmd, Ingress ingress) {
        return repository.upsert(cmd, ingress); // 单语句 upsert，靠唯一索引去重
    }
}`,
  },
  "Spring Boot 3.5": {
    language: "java",
    preview: "request-route",
    snippet: `@RestController
public class AlertActiveListController {
    @GetMapping("/api/alerts/active")
    @RequirePermission(obj = "alert", act = "read")
    public ResponseEntity<Object> active(@RequestParam(defaultValue = "0") int page) {
        return ResponseEntity.ok(alertReadPort.findAll(filter, page, 20));
    }
}`,
  },
  "Spring Data JPA": {
    language: "java",
    preview: "jpa-mapping",
    snippet: `@Component
@ConfigurationProperties(prefix = "app.weather")
public class WeatherProperties {
    private List<String> locations = List.of("chengdu", "beijing");
    private String registryFile = "file:./weather/weather-registry.json";
}`,
  },
  Flyway: {
    language: "sql",
    preview: "flyway",
    snippet: `-- V2__weather_observation.sql
create table if not exists weather_observation (
    id            uuid primary key,
    collection_id varchar(128) not null,
    location_key  varchar(128) not null,
    observed_at   timestamptz not null,
    payload       jsonb not null default '{}'
);
create unique index uq_weather_observation_collection_id
    on weather_observation (collection_id);`,
  },
  "PostgreSQL 16": {
    language: "sql",
    preview: "postgres-upsert",
    snippet: `insert into alerts_active (id, fingerprint, severity, message, ...)
values (:id, :fingerprint, :severity, :message, ...)
on conflict (fingerprint) do update set
  occurrence_count = alerts_active.occurrence_count + 1,
  last_seen_at = greatest(alerts_active.last_seen_at, excluded.last_seen_at),
  severity = case when excluded.severity_rank > alerts_active.severity_rank
                  then excluded.severity else alerts_active.severity end`,
  },
  "Apache Kafka (KRaft)": { language: "java", preview: "kafka-partitions", snippet: KAFKA_PIPELINE },
  "Redis 7": {
    language: "java",
    preview: "redis-cache",
    snippet: `String key = activePageKey(generation, query, page, size);
String json = redis.opsForValue().get(key);
if (json == null) return PageLookup.miss(generation);
return PageLookup.hit(generation, objectMapper.readValue(json, AlertSlice.class));`,
  },
  "React 19": { language: "tsx", preview: "react-tree", snippet: ALERT_TABLE },
  TypeScript: {
    language: "ts",
    preview: "typescript-check",
    snippet: `export function withinRange(iso: string | null | undefined,
    from: string | undefined, to: string | undefined): boolean {
  const value = isoToMillis(iso);
  if (value === null) return true;
  const fromMs = localInputToMillis(from);
  const toMs = localInputToMillis(to);
  if (fromMs !== null && value < fromMs) return false;
  if (toMs !== null && value > toMs) return false;
  return true;
}`,
  },
  Vite: {
    language: "ts",
    preview: "vite-build",
    snippet: `export default defineConfig({
  build: {
    rollupOptions: {
      input: { main: "index.html", landing: "landing/index.html" }
    }
  }
});`,
  },
  "TanStack Query": {
    language: "ts",
    preview: "query-cache",
    snippet: `export function useActiveAlertDataset(accessToken: string | null,
    enabled: boolean, pollWhileActive: boolean) {
  return useQuery({
    queryKey: ["alerts", "active", "dataset"],
    queryFn: () => fetchAllPages((page) =>
      fetchAlerts(accessToken, { page, size: 100 })),
    refetchInterval: pollWhileActive ? 30_000 : false,
  });
}`,
  },
  "Keycloak 26 · OIDC + PKCE": {
    language: "ts",
    preview: "oidc-pkce",
    snippet: `export const userManager = new UserManager({
  authority: \`\${keycloakBaseUrl()}/realms/triagedeck\`,
  client_id: "triagedeck-spa",
  response_type: "code",
  scope: "openid profile email",
  userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
  automaticSilentRenew: true,
});`,
  },
  Casbin: {
    language: "java",
    preview: "casbin-matrix",
    snippet: `@Override
public boolean hasPermission(String subject, String obj, String act) {
    Enforcer enforcer = enforcer();
    return enforcer.enforce(subject, obj, act);
}`,
  },
  "Docker Compose": {
    language: "yaml",
    preview: "compose-stack",
    snippet: `services:
  app:
    build: .
    depends_on:
      postgres: { condition: service_healthy }
      keycloak: { condition: service_started }
      redis: { condition: service_healthy }
  postgres:
    image: postgres:16-alpine
  keycloak:
    image: quay.io/keycloak/keycloak:26.0
  redis:
    image: redis:7-alpine`,
  },
  "GitHub Actions": {
    language: "yaml",
    preview: "github-actions",
    snippet: `jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - run: ./gradlew build
      - run: cd frontend && npm ci && npm run build`,
  },
  "nginx + Let's Encrypt": {
    language: "conf",
    preview: "nginx-proxy",
    snippet: `server {
    listen 443 ssl;
    server_name app.kevivian.com;
    location /api/ { proxy_pass http://127.0.0.1:8080; }
    location / { proxy_pass http://127.0.0.1:8080; }
}`,
  },
};

export function stackDetailOf(item: string): StackDetail {
  return STACK_DETAILS[item] ?? {
    language: "text",
    preview: "generic",
    snippet: `${item} is wired into TriageDeck's build and runtime configuration.`,
  };
}
