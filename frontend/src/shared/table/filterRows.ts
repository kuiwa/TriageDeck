/**
 * 前端列表过滤工具（需求：搜索框不调用后端，输入即过滤）。
 * 关键字对一行里的所有标量字段做不区分大小写的模糊匹配。
 */

function isScalar(value: unknown): value is string | number | boolean {
  return typeof value === "string" || typeof value === "number" || typeof value === "boolean";
}

/** 收集一行里参与搜索的文本：对象展开一层，跳过 null/undefined。 */
export function rowSearchText(
  row: object,
  extra: readonly (string | number | null | undefined)[] = [],
): string {
  const parts: string[] = [];
  for (const value of Object.values(row)) {
    if (isScalar(value)) {
      parts.push(String(value));
    } else if (value && typeof value === "object" && !Array.isArray(value)) {
      for (const nested of Object.values(value)) {
        if (isScalar(nested)) parts.push(String(nested));
      }
    }
  }
  for (const value of extra) {
    if (value !== null && value !== undefined && value !== "") {
      parts.push(String(value));
    }
  }
  return parts.join("\u0000").toLowerCase();
}

export function matchesKeyword(text: string, keyword: string): boolean {
  const needle = keyword.trim().toLowerCase();
  return needle === "" || text.includes(needle);
}

/** datetime-local（本地时区）→ 毫秒；空值返回 null，非法输入按空处理。 */
export function localInputToMillis(value: string | undefined): number | null {
  if (!value) return null;
  const millis = new Date(value).getTime();
  return Number.isNaN(millis) ? null : millis;
}

export function isoToMillis(value: string | null | undefined): number | null {
  if (!value) return null;
  const millis = new Date(value).getTime();
  return Number.isNaN(millis) ? null : millis;
}

/** 闭区间时间窗判断；from/to 为空表示不限。 */
export function withinRange(
  iso: string | null | undefined,
  from: string | undefined,
  to: string | undefined,
): boolean {
  const value = isoToMillis(iso);
  if (value === null) return true;
  const fromMillis = localInputToMillis(from);
  const toMillis = localInputToMillis(to);
  if (fromMillis !== null && value < fromMillis) return false;
  if (toMillis !== null && value > toMillis) return false;
  return true;
}
