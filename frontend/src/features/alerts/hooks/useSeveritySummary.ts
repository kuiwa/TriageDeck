import { useEffect, useState } from "react";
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
 * 单端点 `GET /api/alerts/severity-summary`：一次 SQL GROUP BY 返回全部五个等级的计数与总数，
 * 替代之前按等级并发查 5 次 `#1`。
 *
 * 页面可见性控制：标签页切至后台或窗口最小化时（`document.visibilityState !== "visible"`），
 * `enabled` 为 false，不发起初始请求也停止 10 秒轮询；切回可见后自动重新获取，避免在用户
 * 不可见时白白消耗接口与轮询开销。
 */
export function useSeveritySummary(
  accessToken: string | null,
  enabled: boolean = true,
) {
  const [isVisible, setIsVisible] = useState(() => {
    if (typeof document === "undefined") return true;
    return document.visibilityState === "visible";
  });

  useEffect(() => {
    if (typeof document === "undefined") return;
    const onVisibilityChange = () => {
      setIsVisible(document.visibilityState === "visible");
    };
    document.addEventListener("visibilitychange", onVisibilityChange);
    return () => {
      document.removeEventListener("visibilitychange", onVisibilityChange);
    };
  }, []);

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
    enabled: !!accessToken && enabled && isVisible,
    staleTime: 10_000,
    refetchInterval: 10_000,
    // 页面在后台标签页时不轮询，避免用户不可见时仍持续访问接口
    refetchIntervalInBackground: false,
    // 刷新期间保留上一次计数，避免数字闪成占位符
    placeholderData: (previousData) => previousData,
  });
}
