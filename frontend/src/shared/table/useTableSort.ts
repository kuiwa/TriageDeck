import { useCallback, useMemo, useState } from "react";

export type SortDirection = "asc" | "desc";

export interface SortState<K extends string> {
  key: K;
  direction: SortDirection;
}

export type SortValue = string | number | null | undefined;

/**
 * 表格排序状态。默认列与方向由调用方给出（告警列表默认按最近发生时间倒序）。
 * 再次点击同一列切换升/降序；点击新列从升序开始。
 */
export function useTableSort<K extends string>(defaultKey: K, defaultDirection: SortDirection) {
  const [sort, setSort] = useState<SortState<K>>({ key: defaultKey, direction: defaultDirection });

  const toggle = useCallback((key: K) => {
    setSort((prev) =>
      prev.key === key
        ? { key, direction: prev.direction === "asc" ? "desc" : "asc" }
        : { key, direction: "asc" },
    );
  }, []);

  return { sort, toggle };
}

function compareValues(a: SortValue, b: SortValue): number {
  const aEmpty = a === null || a === undefined || a === "";
  const bEmpty = b === null || b === undefined || b === "";
  if (aEmpty && bEmpty) return 0;
  if (aEmpty) return 1;
  if (bEmpty) return -1;
  if (typeof a === "number" && typeof b === "number") {
    return a - b;
  }
  return String(a).localeCompare(String(b), undefined, { numeric: true, sensitivity: "base" });
}

/** 按访问器取值排序，返回新数组；空值始终排在末尾。 */
export function sortRows<T, K extends string>(
  rows: readonly T[],
  sort: SortState<K>,
  accessors: Record<K, (row: T) => SortValue>,
): T[] {
  const accessor = accessors[sort.key];
  const factor = sort.direction === "asc" ? 1 : -1;
  return [...rows].sort((a, b) => {
    const av = accessor(a);
    const bv = accessor(b);
    const aEmpty = av === null || av === undefined || av === "";
    const bEmpty = bv === null || bv === undefined || bv === "";
    // 空值不参与方向翻转，永远沉底
    if (aEmpty || bEmpty) {
      return compareValues(av, bv);
    }
    return compareValues(av, bv) * factor;
  });
}

/** 便于表格组件复用：把排序状态映射成 aria-sort 值。 */
export function ariaSort<K extends string>(
  sort: SortState<K>,
  key: K,
): "ascending" | "descending" | "none" {
  if (sort.key !== key) return "none";
  return sort.direction === "asc" ? "ascending" : "descending";
}

/** 供组件在渲染期缓存排序结果。 */
export function useSortedRows<T, K extends string>(
  rows: readonly T[],
  sort: SortState<K>,
  accessors: Record<K, (row: T) => SortValue>,
): T[] {
  return useMemo(() => sortRows(rows, sort, accessors), [rows, sort, accessors]);
}
