import { useQuery } from "@tanstack/react-query";
import { SEVERITY_ORDER, type Severity } from "../../../shared/severity";
import { fetchSeveritySummary } from "../../../shared/api/apiClient";

export interface SeveritySummary {
  /** 每个严重级别的活动告警数量，键顺序见 SEVERITY_ORDER */
  counts: Record<Severity, number>;
  /** 活动告警总数（各级别之和） */
  total: number;
}

/**
 * 当前活动告警按严重级别的数量（顶部实时看板）。
 *
 * 改为单端点 `GET /api/alerts/severity-summary`：一次 SQL GROUP BY 返回全部五个等级
 * 的计数与总数，替代之前按等级并发查 5 次 `#1`。
 * 返回的 `SeveritySummary` 形态与之前完全一致，`SeverityDashboard` 与 `App.tsx` 无需改动。
 * 轮询 10 秒，页面不可见时 TanStack Query 自动停止后台刷新。
 */
export function useSeveritySummary(
  accessToken: string | null,
  enabled: boolean = true,
) {
  return useQuery({
    queryKey: ["alerts", "severity-summary"],
    queryFn: async (): Promise<SeveritySummary> => {
      const summary = await fetchSeveritySummary(accessToken);

      const counts: Record<Severity, number> = {
        CRITICAL: 0,
        HIGH: 0,
        MEDIUM: 0,
        LOW: 0,
        INFO: 0,
      };
      for (const severity of SEVERITY_ORDER) {
        counts[severity] = summary.counts[severity] ?? 0;
      }

      return { counts, total: summary.total };
    },
    enabled: !!accessToken && enabled,
    staleTime: 10_000,
    refetchInterval: 10_000,
    // 刷新期间保留上一次计数，避免数字闪成占位符
    placeholderData: (previousData) => previousData,
  });
}
