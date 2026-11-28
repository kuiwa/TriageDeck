import { useEffect } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  AlertDetailView,
  AlertHistoryView,
  AlertView,
} from "../../../shared/api/types";
import { getAlertDetail } from "../../../shared/api/apiClient";

export interface AlertsQueryParams {
  page?: number;
  size?: number;
  severity?: string;
  source?: string;
  keyword?: string;
  clearedBy?: string;
  from?: string;
  to?: string;
}

/**
 * datetime-local 值（如 2026-11-26T21:38，按本地时区解释）→ ISO-8601 UTC（带 Z）。
 * 已是 ISO 字符串时也会被规范化；解析失败则原样返回。
 */
function toIsoUtc(value: string): string {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toISOString();
}

/**
 * 活动告警 API 契约（§3 #1）仅支持：severity / source / from / to / page / size。
 * keyword / clearedBy 仅用于历史告警，不得发送到活动告警端点，防止跨标签污染。
 */
export async function fetchAlerts(
  accessToken: string | null,
  params: AlertsQueryParams = {},
): Promise<{ items: AlertView[]; total: number; page: number; size: number }> {
  const searchParams = new URLSearchParams();
  if (params.page !== undefined) searchParams.set("page", String(params.page));
  if (params.size !== undefined) searchParams.set("size", String(params.size));
  if (params.severity) searchParams.set("severity", params.severity);
  if (params.source) searchParams.set("source", params.source);
  if (params.from) searchParams.set("from", toIsoUtc(params.from));
  if (params.to) searchParams.set("to", toIsoUtc(params.to));

  const response = await fetch(`/api/alerts/active?${searchParams}`, {
    headers: accessToken ? { Authorization: `Bearer ${accessToken}` } : {},
  });

  if (response.status === 401) throw new Error("UNAUTHORIZED");
  if (!response.ok) throw new Error("FETCH_ALERTS_FAILED");

  return response.json();
}

export interface ClearAlertResult {
  success: boolean;
  alreadyCleared: boolean;
}

export async function clearAlert(
  accessToken: string,
  alertId: string,
  reason?: string | null,
): Promise<ClearAlertResult> {
  const searchParams = new URLSearchParams();
  if (reason) searchParams.set("reason", reason);

  const response = await fetch(`/api/alerts/${alertId}/clear?${searchParams}`, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
    },
  });

  if (response.status === 401) throw new Error("UNAUTHORIZED");
  if (response.status === 409) {
    return { success: false, alreadyCleared: true };
  }
  if (!response.ok) throw new Error("CLEAR_ALERT_FAILED");

  return { success: true, alreadyCleared: false };
}

async function fetchHistoryAlerts(
  accessToken: string | null,
  params: AlertsQueryParams = {},
): Promise<{
  items: AlertHistoryView[];
  total: number;
  page: number;
  size: number;
}> {
  const searchParams = new URLSearchParams();
  if (params.page !== undefined) searchParams.set("page", String(params.page));
  if (params.size !== undefined) searchParams.set("size", String(params.size));
  if (params.severity) searchParams.set("severity", params.severity);
  if (params.source) searchParams.set("source", params.source);
  if (params.keyword) searchParams.set("keyword", params.keyword);
  if (params.clearedBy) searchParams.set("clearedBy", params.clearedBy);
  if (params.from) searchParams.set("from", toIsoUtc(params.from));
  if (params.to) searchParams.set("to", toIsoUtc(params.to));

  const response = await fetch(`/api/alerts/history?${searchParams}`, {
    headers: accessToken ? { Authorization: `Bearer ${accessToken}` } : {},
  });

  if (response.status === 401) throw new Error("UNAUTHORIZED");
  if (!response.ok) throw new Error("FETCH_HISTORY_ALERTS_FAILED");

  return response.json();
}

export function useAlerts(
  accessToken: string | null,
  params: AlertsQueryParams = {},
  onUnauthorized?: () => Promise<string | null>,
  enabled: boolean = true,
  pollWhileActive: boolean = enabled,
) {
  return useQuery({
    queryKey: ["alerts", "active", params],
    queryFn: async () => {
      try {
        return await fetchAlerts(accessToken, params);
      } catch (error) {
        if (error instanceof Error && error.message === "UNAUTHORIZED" && onUnauthorized) {
          const newToken = await onUnauthorized();
          if (newToken) {
            return await fetchAlerts(newToken, params);
          }
        }
        throw error;
      }
    },
    enabled: !!accessToken && enabled,
    staleTime: 10_000,
    refetchInterval: pollWhileActive ? 30_000 : false,
    // 翻页时保留上一页数据，避免表格在请求期间闪成空表
    placeholderData: (previousData) => previousData,
  });
}

export function useHistoryAlerts(
  accessToken: string | null,
  params: AlertsQueryParams = {},
  onUnauthorized?: () => Promise<string | null>,
  enabled: boolean = true,
  pollWhileActive: boolean = enabled,
) {
  const queryClient = useQueryClient();

  return useQuery({
    queryKey: ["alerts", "history", params],
    queryFn: async () => {
      try {
        return await fetchHistoryAlerts(accessToken, params);
      } catch (error) {
        if (error instanceof Error && error.message === "UNAUTHORIZED" && onUnauthorized) {
          const newToken = await onUnauthorized();
          if (newToken) {
            return await fetchHistoryAlerts(newToken, params);
          }
        }
        throw error;
      }
    },
    enabled: !!accessToken && enabled,
    staleTime: 10_000,
    refetchInterval: pollWhileActive ? 30_000 : false,
    // 翻页时保留上一页数据，避免表格在请求期间闪成空表
    placeholderData: (previousData) => previousData,
  });
}

export function useAlertDetail(
  accessToken: string | null,
  id: string | null,
  enabled: boolean = true
) {
  return useQuery<AlertDetailView>({
    queryKey: ["alerts", "detail", id ?? ""],
    queryFn: async () => {
      if (!id) throw new Error("NO_ALERT_ID");
      if (!accessToken) throw new Error("NO_TOKEN");
      return await getAlertDetail(accessToken, id);
    },
    enabled: !!accessToken && enabled && !!id,
    staleTime: 10_000,
  });
}

interface PagedData {
  total: number;
  size: number;
}

/**
 * 当前页超出范围（比如清除了最后一页的最后一条告警）时自动回退到最后一页。
 */
export function usePageClamp(
  page: number,
  setPage: (page: number) => void,
  data: PagedData | undefined,
) {
  useEffect(() => {
    if (!data || page === 0) return;
    const lastPage = Math.max(0, Math.ceil(data.total / Math.max(1, data.size)) - 1);
    if (page > lastPage) {
      setPage(lastPage);
    }
  }, [page, data, setPage]);
}
