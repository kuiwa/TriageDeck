import type { ReactNode } from "react";
import { useI18n } from "../shared/i18n";
import type { StackPreview } from "./stackDetails";

interface PreviewFrameProps {
  label: string;
  caption: string;
  children: ReactNode;
}

function PreviewFrame({ label, caption, children }: PreviewFrameProps) {
  return (
    <div className="stack-preview">
      <div className="stack-preview-toolbar">
        <span className="stack-preview-pill">{label}</span>
      </div>
      {children}
      <p className="stack-preview-caption">{caption}</p>
    </div>
  );
}

function VirtualThreadsPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.virtualThreads")}
      caption={t("landing.stack.preview.virtualThreads.caption")}
    >
      <ul className="vt-lanes">
        <li>
          <span className="vt-name">carrier</span>
          <span className="vt-dots vt-carrier">
            {Array.from({ length: 6 }, (_, index) => (
              <i key={index} />
            ))}
          </span>
          <b>4</b>
        </li>
        <li>
          <span className="vt-name">virtual</span>
          <span className="vt-dots vt-virtual">
            {Array.from({ length: 18 }, (_, index) => (
              <i key={index} />
            ))}
          </span>
          <b>1024</b>
        </li>
      </ul>
      <div className="vt-foot">
        <span>parked on I/O</span>
        <span>carrier reused</span>
      </div>
    </PreviewFrame>
  );
}

function RequestRoutePreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.requestRoute")}
      caption={t("landing.stack.preview.requestRoute.caption")}
    >
      <div className="route-line">
        <code>GET /api/alerts/active</code>
        <span className="route-code">200</span>
      </div>
      <ol className="route-steps">
        <li>
          <code>@RequirePermission(alert:read)</code>
        </li>
        <li>
          <code>AlertActiveListController</code>
        </li>
        <li>
          <code>alertReadPort.findAll()</code>
        </li>
      </ol>
      <div className="route-foot">
        <code>/actuator/health</code>
        <span className="pv-ok">UP</span>
      </div>
    </PreviewFrame>
  );
}

function JpaMappingPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.jpaMapping")}
      caption={t("landing.stack.preview.jpaMapping.caption")}
    >
      <div className="jpa-flow">
        <div className="jpa-card">
          <strong>AlertEntity</strong>
          <span>@Entity · domain</span>
        </div>
        <span className="jpa-arrow">→</span>
        <div className="jpa-card">
          <strong>AlertRepository</strong>
          <span>JpaRepository</span>
        </div>
      </div>
      <div className="jpa-cols">
        {["id", "fingerprint", "severity", "lastSeenAt"].map((column) => (
          <code key={column}>{column}</code>
        ))}
      </div>
      <div className="jpa-foot">
        <span>entity</span>
        <span className="pv-muted">≠</span>
        <span>api view</span>
      </div>
    </PreviewFrame>
  );
}

function FlywayPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.flyway")}
      caption={t("landing.stack.preview.flyway.caption")}
    >
      <ul className="mig-list">
        <li>
          <span className="mig-v">V1</span>
          <code>__init.sql</code>
          <span className="pv-ok">applied</span>
        </li>
        <li>
          <span className="mig-v">V2</span>
          <code>__weather_observation.sql</code>
          <span className="pv-ok">applied</span>
        </li>
      </ul>
      <div className="mig-foot">
        <code>validate-on-migrate=true</code>
        <span>→ schema V2</span>
      </div>
    </PreviewFrame>
  );
}

function PostgresUpsertPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.postgres")}
      caption={t("landing.stack.preview.postgres.caption")}
    >
      <div className="pg-grid">
        <div className="pg-row pg-head">
          <span>fingerprint</span>
          <span>cnt</span>
          <span>severity</span>
        </div>
        <div className="pg-row">
          <code>db-timeout</code>
          <b>37</b>
          <span className="pv-badge pv-critical">CRITICAL</span>
        </div>
        <div className="pg-row">
          <code>weather:chengdu</code>
          <b>6</b>
          <span className="pv-badge pv-medium">MEDIUM</span>
        </div>
      </div>
      <div className="pg-foot">
        <code>unique(fingerprint)</code>
        <span>→</span>
        <code>ON CONFLICT DO UPDATE</code>
      </div>
    </PreviewFrame>
  );
}

const KAFKA_PARTITIONS = [
  { id: "P0", offset: "12,841", width: "78%" },
  { id: "P1", offset: "12,799", width: "64%" },
  { id: "P2", offset: "12,860", width: "86%" },
];

function KafkaPartitionsPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.kafka")}
      caption={t("landing.stack.preview.kafka.caption")}
    >
      <div className="kafka-head">
        <code>weather.observation</code>
        <span>group · weather-ingest</span>
      </div>
      <div className="kafka-parts">
        {KAFKA_PARTITIONS.map((partition) => (
          <div className="kafka-part" key={partition.id}>
            <span>{partition.id}</span>
            <span className="kafka-bar">
              <i style={{ width: partition.width }} />
            </span>
            <code>{partition.offset}</code>
          </div>
        ))}
      </div>
      <div className="kafka-foot">
        <span>
          lag <b>0</b>
        </span>
        <code>*.dlt</code>
      </div>
    </PreviewFrame>
  );
}

function RedisCachePreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.redis")}
      caption={t("landing.stack.preview.redis.caption")}
    >
      <div className="redis-list">
        <div className="redis-key redis-hit">
          <code>alerts:active:g42:0</code>
          <span>HIT</span>
        </div>
        <div className="redis-key redis-hit">
          <code>alerts:active:g42:20</code>
          <span>HIT</span>
        </div>
        <div className="redis-key redis-miss">
          <code>alerts:active:g42:40</code>
          <span>MISS</span>
        </div>
      </div>
      <div className="redis-foot">
        <span>TTL 30s</span>
        <span>list alert:ingested</span>
      </div>
    </PreviewFrame>
  );
}

function ReactTreePreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.react")}
      caption={t("landing.stack.preview.react.caption")}
    >
      <ul className="pv-tree">
        <li>
          <code>&lt;App /&gt;</code>
          <ul>
            <li>
              <code>&lt;AlertsPage /&gt;</code>
              <ul>
                <li>
                  <code>&lt;AlertTable /&gt;</code>
                </li>
                <li>
                  <code>&lt;SeverityBadge /&gt;</code>
                </li>
              </ul>
            </li>
            <li>
              <code>&lt;AuditPage /&gt;</code>
            </li>
          </ul>
        </li>
      </ul>
    </PreviewFrame>
  );
}

function TypeScriptPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.typescript")}
      caption={t("landing.stack.preview.typescript.caption")}
    >
      <div className="ts-head">
        <code>src/shared/datetime.ts</code>
        <span className="pv-ok">strict</span>
      </div>
      <ul className="ts-list">
        <li>
          <span className="pv-ok">✓</span>
          <span>strictNullChecks</span>
          <code>on</code>
        </li>
        <li>
          <span className="pv-ok">✓</span>
          <span>noImplicitAny</span>
          <code>on</code>
        </li>
        <li>
          <span className="pv-ok">✓</span>
          <span>schema.d.ts</span>
          <code>generated</code>
        </li>
      </ul>
    </PreviewFrame>
  );
}

function ViteBuildPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.vite")}
      caption={t("landing.stack.preview.vite.caption")}
    >
      <div className="vite-list">
        <div className="vite-item">
          <code>index.html</code>
          <span>app · 1.2 MB</span>
        </div>
        <div className="vite-item">
          <code>landing/index.html</code>
          <span>landing · 212 KB</span>
        </div>
      </div>
      <div className="vite-foot">
        <code>/api → :8080</code>
        <span>static → jar</span>
      </div>
    </PreviewFrame>
  );
}

const QUERY_STAGES = ["fetch", "fresh", "stale", "refetch"];

function QueryCachePreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.query")}
      caption={t("landing.stack.preview.query.caption")}
    >
      <div className="tq-key">
        <code>["alerts", "active", "dataset"]</code>
      </div>
      <div className="tq-track">
        {QUERY_STAGES.map((stage) => (
          <span
            key={stage}
            className={stage === "stale" ? "tq-stage tq-stage-active" : "tq-stage"}
          >
            {stage}
          </span>
        ))}
      </div>
      <div className="tq-foot">
        <span>refetchInterval</span>
        <code>30s</code>
      </div>
    </PreviewFrame>
  );
}

function OidcPkcePreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.oidc")}
      caption={t("landing.stack.preview.oidc.caption")}
    >
      <ol className="oidc-list">
        <li>
          <span>SPA → KC</span>
          <code>/authorize?code_challenge</code>
        </li>
        <li>
          <span>KC → SPA</span>
          <code>?code=…</code>
        </li>
        <li>
          <span>SPA → KC</span>
          <code>/token + code_verifier</code>
        </li>
        <li>
          <span>KC → SPA</span>
          <code>access_token (memory)</code>
        </li>
      </ol>
      <div className="oidc-foot">
        <code>automaticSilentRenew: true</code>
      </div>
    </PreviewFrame>
  );
}

function CasbinMatrixPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.casbin")}
      caption={t("landing.stack.preview.casbin.caption")}
    >
      <table className="pv-matrix">
        <thead>
          <tr>
            <th>sub</th>
            <th>obj</th>
            <th>act</th>
            <th>eft</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>admin</td>
            <td>alert</td>
            <td>clear</td>
            <td className="pv-ok">allow</td>
          </tr>
          <tr>
            <td>viewer</td>
            <td>alert</td>
            <td>read</td>
            <td className="pv-ok">allow</td>
          </tr>
          <tr>
            <td>viewer</td>
            <td>alert</td>
            <td>clear</td>
            <td className="pv-deny">deny</td>
          </tr>
        </tbody>
      </table>
      <div className="pv-foot">deny → audit DENIED</div>
    </PreviewFrame>
  );
}

const COMPOSE_SERVICES = [
  { name: "postgres", state: "healthy", tone: "ok" },
  { name: "keycloak", state: "healthy", tone: "ok" },
  { name: "kafka", state: "healthy", tone: "ok" },
  { name: "app", state: "running", tone: "run" },
];

function ComposeStackPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.compose")}
      caption={t("landing.stack.preview.compose.caption")}
    >
      <ul className="compose-list">
        {COMPOSE_SERVICES.map((service) => (
          <li key={service.name}>
            <span className={`pv-dot pv-dot-${service.tone}`} />
            <code>{service.name}</code>
            <span>{service.state}</span>
          </li>
        ))}
      </ul>
      <div className="compose-foot">depends_on · service_healthy</div>
    </PreviewFrame>
  );
}

const CI_STEPS = [
  { label: "checkout", state: "done" },
  { label: "./gradlew build", state: "done" },
  { label: "npm ci && npm run build", state: "done" },
  { label: "docker build", state: "run" },
];

function GithubActionsPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.actions")}
      caption={t("landing.stack.preview.actions.caption")}
    >
      <ol className="ci-list">
        {CI_STEPS.map((step, index) => (
          <li key={step.label} className={`ci-${step.state}`}>
            <span>{index + 1}</span>
            <code>{step.label}</code>
          </li>
        ))}
      </ol>
      <div className="ci-foot">ubuntu-latest · 4m 12s</div>
    </PreviewFrame>
  );
}

function NginxProxyPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.nginx")}
      caption={t("landing.stack.preview.nginx.caption")}
    >
      <div className="nginx-head">
        <code>app.kevivian.com</code>
        <span>443 · TLS</span>
      </div>
      <ul className="nginx-routes">
        <li>
          <code>/api/</code>
          <span>→</span>
          <code>:8080</code>
        </li>
        <li>
          <code>/landing/</code>
          <span>→</span>
          <code>static</code>
        </li>
        <li>
          <code>/</code>
          <span>→</span>
          <code>index.html</code>
        </li>
      </ul>
      <div className="nginx-foot">Let's Encrypt · auto renew</div>
    </PreviewFrame>
  );
}

function GenericPreview() {
  const { t } = useI18n();
  return (
    <PreviewFrame
      label={t("landing.stack.preview.generic")}
      caption={t("landing.stack.preview.generic.caption")}
    >
      <div className="pv-generic">
        <code>build</code>
        <span>→</span>
        <code>runtime</code>
        <span>→</span>
        <code>config</code>
      </div>
    </PreviewFrame>
  );
}

/** 每个技术栈的专属示意图；内容与代码片段呼应，避免所有技术共用同一张告警链路。 */
export function StackPreviewView({ preview }: { preview: StackPreview }) {
  switch (preview) {
    case "virtual-threads":
      return <VirtualThreadsPreview />;
    case "request-route":
      return <RequestRoutePreview />;
    case "jpa-mapping":
      return <JpaMappingPreview />;
    case "flyway":
      return <FlywayPreview />;
    case "postgres-upsert":
      return <PostgresUpsertPreview />;
    case "kafka-partitions":
      return <KafkaPartitionsPreview />;
    case "redis-cache":
      return <RedisCachePreview />;
    case "react-tree":
      return <ReactTreePreview />;
    case "typescript-check":
      return <TypeScriptPreview />;
    case "vite-build":
      return <ViteBuildPreview />;
    case "query-cache":
      return <QueryCachePreview />;
    case "oidc-pkce":
      return <OidcPkcePreview />;
    case "casbin-matrix":
      return <CasbinMatrixPreview />;
    case "compose-stack":
      return <ComposeStackPreview />;
    case "github-actions":
      return <GithubActionsPreview />;
    case "nginx-proxy":
      return <NginxProxyPreview />;
    case "generic":
      return <GenericPreview />;
    default:
      return null;
  }
}
