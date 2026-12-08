import { useEffect } from "react";
import { useQuery } from "@tanstack/react-query";
import type { AlertDetailView, AlertHistoryView, AlertView } from "../../../shared/api/types";
import { getAlertDetail, toApiRequestError } from "../../../shared/api/apiClient";
import { apiFetch } from "../../../shared/api/apiFetch";

/**
 * 列表请求只传分页：排序、搜索、severity 与时间窗全部在前端完成（需求 1、3、10）。
 * 查询条件仍保留在类型里，供表格组件用自己的过滤逻辑使用。
 */
export interface AlertsQueryParams {
  page?: number;
  size?: number;
  severity?: string;
  from?: string;
  to?: string;
  keyword?: string;
}

export async function fetchAlerts(
  accessToken: string | null,
  params: AlertsQueryParams = {},
): Promise<{ items: AlertView[]; total: number; page: number; size: number }> {
  const searchParams = new URLSearchParams();
  if (params.page !== undefined) searchParams.set("page", String(params.page));
  if (params.size !== undefined) searchParams.set("size", String(params.size));

  const response = await apiFetch(`/api/alerts/active?${searchParams}`);
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (!response.ok) throw await toApiRequestError(response, "FETCH_ALERTS_FAILED");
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

  const response = await apiFetch(`/api/alerts/${alertId}/clear?${searchParams}`, {
    method: "POST",
  });

  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (response.status === 409) {
    return { success: false, alreadyCleared: true };
  }
  if (!response.ok) throw await toApiRequestError(response, "CLEAR_ALERT_FAILED");

  return { success: true, alreadyCleared: false };
}

export async function fetchHistoryAlerts(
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

  const response = await apiFetch(`/api/alerts/history?${searchParams}`);
  if (response.status === 401) throw await toApiRequestError(response, "UNAUTHORIZED");
  if (!response.ok) throw await toApiRequestError(response, "FETCH_HISTORY_ALERTS_FAILED");
  return response.json();
}

export function useAlertDetail(
  accessToken: string | null,
  id: string | null,
  enabled: boolean = true,
) {
  return useQuery<AlertDetailView>({
    queryKey: ["alerts", "detail", id ?? ""],
    queryFn: async () => {
      if (!id) throw new Error("NO_ALERT_ID");
      return await getAlertDetail(accessToken ?? "", id);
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
 * 当前页超出范围（比如过滤后结果变少）时自动回退到最后一页。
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
