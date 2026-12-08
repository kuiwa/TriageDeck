// Auto-generated from docs/api/openapi.yaml via:
//   npx openapi-typescript ../docs/api/openapi.yaml -o src/shared/api/types.ts
// 此文件由 openapi-typescript 生成，不要手动编辑接口字段

export interface AlertView {
  id: string;
  severity: string;
  source: string;
  type: string;
  resourceId: string;
  eventCode: string;
  message: string;
  firstSeenAt: string;
  lastSeenAt: string;
  occurrenceCount: number;
  fingerprint: string;
}

export interface AlertHistoryView extends AlertView {
  clearedAt: string;
  clearedBy: string;
  clearedReason?: string | null;
  clearMode: string;
}

export interface AlertPageView {
  items: AlertView[];
  total: number;
  page: number;
  size: number;
}

export interface AlertSeveritySummaryView {
  /** 每个严重级别的活动告警数量，键见 SEVERITY_ORDER；缺省等级补 0 */
  counts: Record<string, number>;
  /** 各等级之和 */
  total: number;
}

export interface WhoAmI {
  username: string;
  subject: string;
  roles: string[];
  permissions: Array<{ obj: string; act: string }>;
}

export interface ApiError {
  code: string;
  message: string;
  traceId: string;
}

export type AuditAction = "LOGIN" | "LOGOUT" | "LOGIN_FAILED" | "ALERT_CLEARED" | "ACCESS_DENIED";
export type Outcome = "SUCCESS" | "DENIED" | "FAILED";
export type ActorType = "USER" | "SYSTEM" | "SERVICE";
export type TargetType = "ALERT" | "AUTH" | "ENDPOINT";

export interface AuditEventView {
  id: string;
  occurredAt: string;
  actor: string;
  actorType: ActorType;
  action: AuditAction;
  targetType: TargetType;
  targetId?: string | null;
  outcome: Outcome;
  source: string;
  clientNet?: string | null;
  traceId?: string | null;
  detail: Record<string, unknown>;
}

export interface AuditEventPage {
  items: AuditEventView[];
  total: number;
  page: number;
  size: number;
  eventsCollected: boolean;
  eventsDisabled: boolean;
  collectorLastRunAt?: string | null;
}

export interface AuditQueryParams {
  from: string;
  to?: string;
  actor?: string;
  action?: AuditAction[];
  outcome?: Outcome[];
  page?: number;
  size?: number;
}

export interface AiFilter {
  scope?: string | null;
  from?: string | null;
  to?: string | null;
  severities: string[];
  sources: string[];
  keyword?: string | null;
  clearedBy?: string | null;
}

export interface AiQueryItem {
  id: string;
  severity: string;
  source: string;
  type: string;
  resourceId: string;
  eventCode: string;
  message: string;
  firstSeenAt: string;
  lastSeenAt: string;
  occurrenceCount: number;
  fingerprint: string;
  clearedAt?: string | null;
  clearedBy?: string | null;
  clearedReason?: string | null;
  clearMode?: string | null;
}

export interface AiQueryResponse {
  filter: AiFilter;
  items: AiQueryItem[];
  total: number;
  page: number;
  size: number;
  explanation: string;
  droppedFields: string[];
}

export interface IngestRequest {
  source: string;
  type: string;
  resourceId: string;
  eventCode?: string;
  severity: string;
  message: string;
  occurredAt: string;
  payload?: Record<string, unknown>;
}

export interface IngestResult {
  id: string;
  created: boolean;
  occurrenceCount: number;
  severity: string;
  lastSeenAt: string;
}

export interface BriefingItem {
  text: string;
  confidence: number;
  priority?: string;
  evidenceEventIds: string[];
}

export interface Briefing {
  impact: BriefingItem[];
  hypotheses: BriefingItem[];
  actions: BriefingItem[];
  summary?: string;
}

export interface BriefingDonePayload {
  briefing: Briefing;
  degraded: boolean;
  model: string;
  promptVersion: string;
}

export interface MergeFields {
  source: string;
  type: string;
  resourceId: string;
  eventCode: string;
}

export interface ClearedInfo {
  clearedAt: string;
  clearedBy: string;
  clearedReason?: string | null;
  clearMode: string;
}

/** 级别 → 门限值；温度允许负值。 */
export type WeatherThresholdSeries = Record<string, number>;

export interface WeatherThresholdPolicy {
  temperature: {
    high: WeatherThresholdSeries;
    low: WeatherThresholdSeries;
  };
  precipitation: {
    high: WeatherThresholdSeries;
  };
}

/** v2 门限文档：默认值 + 城市覆盖 + 每个已注册城市的生效门限。 */
export interface WeatherRulesView {
  version: number;
  defaults: WeatherThresholdPolicy;
  cities: Record<string, WeatherThresholdPolicy>;
  effective: Record<string, WeatherThresholdPolicy>;
}

export interface WeatherRulesUpdateRequest {
  version: number;
  defaults: WeatherThresholdPolicy;
  cities: Record<string, WeatherThresholdPolicy>;
}

export interface WeatherLocationView {
  location: string;
  latitude?: number | null;
  longitude?: number | null;
}

export interface WeatherLocationList {
  locations: WeatherLocationView[];
  persisted: boolean;
}

export interface WeatherObservationPoint {
  observedAt: string;
  temperatureC?: number | null;
  precipitationMm?: number | null;
  severity: string;
}

export interface WeatherObservationSeries {
  locationKey: string;
  date: string;
  points: WeatherObservationPoint[];
}

export interface AlertEventView {
  id: string;
  occurredAt: string;
  severity: string;
  message: string;
  ingress: string;
}

export interface AlertDetailView {
  id: string;
  status: string;
  severity: string;
  source: string;
  type: string;
  resourceId: string;
  eventCode: string;
  message: string;
  firstSeenAt: string;
  lastSeenAt: string;
  occurrenceCount: number;
  fingerprint: string;
  mergeFields: MergeFields;
  mergeRule: string;
  latestPayload: unknown;
  events: AlertEventView[];
  cleared: ClearedInfo | null;
}