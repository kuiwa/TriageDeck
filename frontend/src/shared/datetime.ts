/**
 * ISO-8601（UTC，带 Z）→ 浏览器本地时区的 `YYYY-MM-DD HH:mm:ss`。
 *
 * 目的：与 `datetime-local` 过滤输入框语义一致（输入按本地时区解释），
 * 避免「表格显示 UTC、过滤按本地提交」造成的时区错位（把范围内的行看成越界）。
 * 空值返回占位符 `—`；无法解析时原样返回。
 */
export function formatLocalDateTime(iso: string | null | undefined): string {
  if (iso === null || iso === undefined || iso === "") return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} `
    + `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}
