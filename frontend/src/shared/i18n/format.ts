/**
 * 只做 {name} 形式的位置无关插值，不做复数/日期格式化：
 * - 复数靠文案自己分 key，避免引入复数规则表；
 * - 日期/数字用 Intl.*，不进本文件。
 * 缺失的参数保留原样 {name}，让漏传在页面上可见，而不是静默变成空串。
 */
export type TranslateParams = Record<string, string | number>;

export function formatMessage(template: string, params: TranslateParams): string {
  return template.replace(/\{(\w+)\}/g, (match, name: string) => {
    const value = params[name];
    return value === undefined ? match : String(value);
  });
}
