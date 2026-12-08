import { useQuery } from "@tanstack/react-query";
import type { AlertHistoryView, AlertView } from "../../../shared/api/types";
import { fetchAlerts, fetchHistoryAlerts } from "./useAlerts";

/** 每页拉取条数（后端上限 100）。 */
const FETCH_PAGE_SIZE = 100;
/** 全量拉取的页数上限，防止历史数据过大把浏览器拖死。 */
const MAX_PAGES = 50;

interface Page<T> {
  items: T[];
  total: number;
}

export interface AlertDataset<T> {
  items: T[];
  total: number;
  /** 超过页数上限时为 true，UI 需提示只覆盖部分数据。 */
  truncated: boolean;
}

async function fetchAllPages<T>(fetchPage: (page: number) => Promise<Page<T>>): Promise<AlertDataset<T>> {
  const items: T[] = [];
  let total = 0;
  for (let page = 0; page < MAX_PAGES; page += 1) {
    const result = await fetchPage(page);
    total = result.total;
    items.push(...result.items);
    if (result.items.length === 0 || items.length >= total) {
      break;
    }
  }
  return { items, total, truncated: items.length < total };
}

/**
 * 活动告警全量数据集：排序/过滤/分页都在前端完成（需求 1、3、10）。
 * 新数据随轮询替换整份数据集，页面会基于新数据重新过滤。
 */
export function useActiveAlertDataset(
  accessToken: string | null,
  enabled: boolean,
  pollWhileActive: boolean,
) {
  return useQuery<AlertDataset<AlertView>>({
    queryKey: ["alerts", "active", "dataset"],
    queryFn: () =>
      fetchAllPages((page) => fetchAlerts(accessToken, { page, size: FETCH_PAGE_SIZE })),
    enabled: !!accessToken && enabled,
    staleTime: 10_000,
    refetchInterval: pollWhileActive ? 30_000 : false,
  });
}

/** 历史告警全量数据集，语义同活动告警。 */
export function useHistoryAlertDataset(
  accessToken: string | null,
  enabled: boolean,
  pollWhileActive: boolean,
) {
  return useQuery<AlertDataset<AlertHistoryView>>({
    queryKey: ["alerts", "history", "dataset"],
    queryFn: () =>
      fetchAllPages((page) => fetchHistoryAlerts(accessToken, { page, size: FETCH_PAGE_SIZE })),
    enabled: !!accessToken && enabled,
    staleTime: 10_000,
    refetchInterval: pollWhileActive ? 30_000 : false,
  });
}
