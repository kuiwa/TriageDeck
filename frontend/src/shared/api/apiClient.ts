import type { components } from "./schema";
import type {
  AiQueryResponse,
  AlertDetailView,
  AlertSeveritySummaryView,
  AuditEventPage,
  AuditQueryParams,
  BriefingDonePayload,
  IngestRequest,
  IngestResult,
  WeatherLocationList,
  WeatherObservationSeries,
  WeatherRulesUpdateRequest,
  WeatherRulesView,
} from "./types";
import { ApiRequestError } from "./apiError";
import { apiFetch } from "./apiFetch";

/** 读取后端 `{code,message,traceId}`；非 JSON 时回退到调用方给的 code。 */
export async function toApiRequestError(
  response: Response,
  fallbackCode: string,
): Promise<ApiRequestError> {
  try {
    const body = (await response.json()) as { code?: string; message?: string };
    return new ApiRequestError(body.code || fallbackCode, body.message);
  } catch {
    return new ApiRequestError(fallbackCode);
  }
}

/** 手动采集结果，直接取自 openapi 生成类型（含逐城市失败原因）。 */
export type WeatherCollectResult = components["schemas"]["WeatherCollectResponse"];

/** 官网访问计数（今日/累计）。 */
export type SiteVisitView = components["schemas"]["SiteVisitView"];

/** 留言板返回结构，直接取自 openapi 生成类型。 */
export type GuestbookMessageView = components["schemas"]["GuestbookMessageView"];
export type GuestbookMessagePage = components["schemas"]["GuestbookMessagePage"];

export interface WhoAmI {
  username: string;
  subject: string;
  roles: string[];
  permissions: Array<{ obj: string; act: string }>;
}

export async function getWhoami(): Promise<WhoAmI> {
  const response = await apiFetch("/api/whoami");
  if (response.status === 401) {
    throw await toApiRequestError(response, "UNAUTHORIZED");
  }
  if (!response.ok) {
    throw await toApiRequestError(response, "WHOAMI_FAILED");
  }
  return response.json() as Promise<WhoAmI>;
}

export async function getAlertDetail(
  id: string
): Promise<AlertDetailView> {
  const response = await apiFetch(`/api/alerts/${id}`);
  if (response.status === 401) {
    throw await toApiRequestError(response, "UNAUTHORIZED");
  }
  if (response.status === 404) {
    throw await toApiRequestError(response, "ALERT_NOT_FOUND");
  }
  if (!response.ok) {
    throw await toApiRequestError(response, "FETCH_ALERT_DETAIL_FAILED");
  }
  return response.json() as Promise<AlertDetailView>;
}

export async function fetchSeveritySummary(): Promise<AlertSeveritySummaryView> {
  const response = await apiFetch(`/api/alerts/severity-summary`);
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (!response.ok) throw await toApiRequestError(response, "FETCH_SEVERITY_SUMMARY_FAILED");
  return response.json() as Promise<AlertSeveritySummaryView>;
}

export async function getAuditEvents(
  params: AuditQueryParams
): Promise<AuditEventPage> {
  const searchParams = new URLSearchParams();
  searchParams.set("from", toIsoUtc(params.from));
  if (params.to) searchParams.set("to", toIsoUtc(params.to));
  if (params.actor) searchParams.set("actor", params.actor);
  if (params.action?.length) {
    params.action.forEach((a) => searchParams.append("action", a));
  }
  if (params.outcome?.length) {
    params.outcome.forEach((o) => searchParams.append("outcome", o));
  }
  if (params.page !== undefined) searchParams.set("page", String(params.page));
  if (params.size !== undefined) searchParams.set("size", String(params.size));

  const response = await apiFetch(`/api/audit/events?${searchParams}`);
  if (response.status === 401) {
    throw await toApiRequestError(response, "UNAUTHORIZED");
  }
  if (!response.ok) {
    throw await toApiRequestError(response, "FETCH_AUDIT_EVENTS_FAILED");
  }
  return response.json() as Promise<AuditEventPage>;
}

export async function exportAuditEvents(
  params: AuditQueryParams
): Promise<void> {
  const searchParams = new URLSearchParams();
  searchParams.set("from", toIsoUtc(params.from));
  if (params.to) searchParams.set("to", toIsoUtc(params.to));
  if (params.actor) searchParams.set("actor", params.actor);
  if (params.action?.length) {
    params.action.forEach((a) => searchParams.append("action", a));
  }
  if (params.outcome?.length) {
    params.outcome.forEach((o) => searchParams.append("outcome", o));
  }
  searchParams.set("format", "csv");

  const response = await apiFetch(`/api/audit/events/export?${searchParams}`);

  if (response.status === 401) {
    throw await toApiRequestError(response, "UNAUTHORIZED");
  }
  if (response.status === 422) {
    throw await toApiRequestError(response, "EXPORT_TOO_LARGE");
  }
  if (!response.ok) {
    throw await toApiRequestError(response, "EXPORT_AUDIT_FAILED");
  }

  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  const disposition = response.headers.get("Content-Disposition") || "";
  const match = disposition.match(/filename="?([^";]+)"?/);
  a.download = match ? match[1] : "audit.csv";
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}

export async function aiQuery(
  question: string,
  limit?: number
): Promise<AiQueryResponse> {
  const response = await apiFetch("/api/ai/query", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ question, limit }),
  });

  if (response.status === 401) {
    throw await toApiRequestError(response, "UNAUTHORIZED");
  }
  if (response.status === 400) {
    throw await toApiRequestError(response, "VALIDATION_FAILED");
  }
  if (response.status === 422) {
    throw await toApiRequestError(response, "AI_UNPARSEABLE");
  }
  if (response.status === 503) {
    throw await toApiRequestError(response, "AI_UNAVAILABLE");
  }
  if (!response.ok) {
    throw await toApiRequestError(response, "AI_QUERY_FAILED");
  }
  return response.json() as Promise<AiQueryResponse>;
}

export async function ingestAlert(
  request: IngestRequest
): Promise<IngestResult> {
  const response = await apiFetch("/api/alerts/ingest", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(request),
  });

  if (response.status === 401) {
    throw await toApiRequestError(response, "UNAUTHORIZED");
  }
  if (response.status === 403) {
    throw await toApiRequestError(response, "ACCESS_DENIED");
  }
  if (response.status === 400) {
    throw await toApiRequestError(response, "VALIDATION_FAILED");
  }
  if (!response.ok) {
    throw await toApiRequestError(response, "INGEST_ALERT_FAILED");
  }
  return response.json() as Promise<IngestResult>;
}

/**
 * 告警简报（SSE over POST）。EventSource 不支持 POST/自定义 header，
 * 故用 fetch + ReadableStream 解析 text/event-stream。
 */
export async function streamBriefing(
  alertId: string,
  handlers: {
    onDelta: (text: string) => void;
    onDone: (payload: BriefingDonePayload) => void;
  }
): Promise<void> {
  const response = await apiFetch(`/api/ai/briefing/${alertId}`, {
    method: "POST",
    headers: { Accept: "text/event-stream" },
  });

  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (response.status === 404) throw await toApiRequestError(response, "ALERT_NOT_FOUND");
  if (response.status === 503) throw await toApiRequestError(response, "AI_UNAVAILABLE");
  if (!response.ok) {
    throw await toApiRequestError(response, "BRIEFING_FAILED");
  }
  if (!response.body) {
    throw new ApiRequestError("BRIEFING_FAILED");
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });

    let idx: number;
    while ((idx = buffer.indexOf("\n\n")) >= 0) {
      const frame = buffer.slice(0, idx);
      buffer = buffer.slice(idx + 2);
      const parsed = parseSseFrame(frame);
      if (parsed.event === "delta" && parsed.data) {
        try {
          const obj = JSON.parse(parsed.data) as { text?: string };
          if (obj.text) handlers.onDelta(obj.text);
        } catch {
          // 忽略非 JSON delta
        }
      } else if (parsed.event === "done" && parsed.data) {
        try {
          handlers.onDone(JSON.parse(parsed.data) as BriefingDonePayload);
        } catch {
          // 忽略非法 done
        }
      }
    }
  }
}

function parseSseFrame(frame: string): { event?: string; data?: string } {
  let event: string | undefined;
  const dataLines: string[] = [];
  for (const line of frame.split("\n")) {
    if (line.startsWith("event:")) {
      event = line.slice(6).trim();
    } else if (line.startsWith("data:")) {
      dataLines.push(line.slice(5).trim());
    }
  }
  return { event, data: dataLines.length > 0 ? dataLines.join("\n") : undefined };
}

/**
 * datetime-local 值（如 2026-11-21T05:54，按本地时区解释）→ ISO-8601 UTC（带 Z）。
 * 已是 ISO 字符串时也会被规范化；解析失败则原样返回。
 */
function toIsoUtc(value: string): string {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toISOString();
}

/** 天气端点错误：后端 message 已按 Accept-Language 本地化，直接带出。 */
async function weatherRequestError(
  response: Response,
  fallbackCode: string,
): Promise<ApiRequestError> {
  return toApiRequestError(response, fallbackCode);
}

export async function fetchWeatherRules(): Promise<WeatherRulesView> {
  const response = await apiFetch(`/api/weather/rules`);
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (!response.ok) throw await weatherRequestError(response, "FETCH_WEATHER_RULES_FAILED");
  return response.json() as Promise<WeatherRulesView>;
}

export async function updateWeatherRules(
  rules: WeatherRulesUpdateRequest
): Promise<WeatherRulesView> {
  const response = await apiFetch(`/api/weather/rules`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(rules),
  });
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (!response.ok) throw await weatherRequestError(response, "UPDATE_WEATHER_RULES_FAILED");
  return response.json() as Promise<WeatherRulesView>;
}

export async function fetchWeatherLocations(): Promise<WeatherLocationList> {
  const response = await apiFetch(`/api/weather/locations`);
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (!response.ok) throw await toApiRequestError(response, "FETCH_WEATHER_LOCATIONS_FAILED");
  return response.json() as Promise<WeatherLocationList>;
}

export interface WeatherLocationRequest {
  location: string;
  latitude?: number;
  longitude?: number;
}

export async function addWeatherLocation(
  request: WeatherLocationRequest,
): Promise<{ location: string; status: string }> {
  const response = await apiFetch(`/api/weather/locations`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(request),
  });
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (!response.ok) throw await toApiRequestError(response, "ADD_WEATHER_LOCATION_FAILED");
  return response.json();
}

export async function removeWeatherLocation(location: string): Promise<void> {
  const response = await apiFetch(`/api/weather/locations/${encodeURIComponent(location)}`, {
    method: "DELETE",
  });
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (response.status === 404) throw await toApiRequestError(response, "LOCATION_NOT_FOUND");
  if (!response.ok) throw await toApiRequestError(response, "REMOVE_WEATHER_LOCATION_FAILED");
}

export async function fetchWeatherObservations(
  locationKey: string,
  date: string,
): Promise<WeatherObservationSeries> {
  const searchParams = new URLSearchParams({ locationKey, date });
  const response = await apiFetch(`/api/weather/observations?${searchParams}`);
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (!response.ok) throw await toApiRequestError(response, "FETCH_WEATHER_OBSERVATIONS_FAILED");
  return response.json() as Promise<WeatherObservationSeries>;
}

export async function collectWeather(): Promise<WeatherCollectResult> {
  const response = await apiFetch(`/api/weather/collect`, { method: "POST" });
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (!response.ok) throw await weatherRequestError(response, "COLLECT_WEATHER_FAILED");
  return response.json() as Promise<WeatherCollectResult>;
}

/** 官网访问 +1；匿名接口，不携带 token，失败由调用方静默处理。 */
export async function recordSiteVisit(): Promise<SiteVisitView> {
  const response = await apiFetch(
    "/api/site/visits",
    { method: "POST" },
    { auth: false, retryOn401: false },
  );
  if (!response.ok) throw await toApiRequestError(response, "RECORD_SITE_VISIT_FAILED");
  return response.json() as Promise<SiteVisitView>;
}

/** 提交留言；作者由后端从 JWT 取。 */
export async function postGuestbookMessage(content: string): Promise<GuestbookMessageView> {
  const response = await apiFetch("/api/guestbook/messages", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ content }),
  });
  if (response.status === 400) throw await toApiRequestError(response, "VALIDATION_FAILED");
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (response.status === 429) throw await toApiRequestError(response, "RATE_LIMITED");
  if (!response.ok) throw await toApiRequestError(response, "POST_GUESTBOOK_FAILED");
  return response.json() as Promise<GuestbookMessageView>;
}

/** 管理员分页查看留言。 */
export async function getGuestbookMessages(
  page: number,
  size: number,
): Promise<GuestbookMessagePage> {
  const searchParams = new URLSearchParams({
    page: String(page),
    size: String(size),
  });
  const response = await apiFetch(`/api/guestbook/messages?${searchParams}`);
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 403) throw await toApiRequestError(response, "ACCESS_DENIED");
  if (!response.ok) throw await toApiRequestError(response, "FETCH_GUESTBOOK_FAILED");
  return response.json() as Promise<GuestbookMessagePage>;
}
