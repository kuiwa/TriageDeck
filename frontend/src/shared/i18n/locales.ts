/**
 * 语言枚举与生命周期（决议顺序：URL → 本地偏好 → 浏览器 → 默认）。
 *
 * 新增语言只需在 SUPPORTED_LOCALES 里加一项并补一个 messages/<locale>/ 目录，
 * 其余组件代码不用改。
 */

export const SUPPORTED_LOCALES = ["zh", "en"] as const;

export type Locale = (typeof SUPPORTED_LOCALES)[number];

export const DEFAULT_LOCALE: Locale = "zh";

/** 与落地页跨域共享的字段名；落地页用 ?lang= 把选择带给 app（localStorage 不跨域）。 */
export const LOCALE_QUERY_PARAM = "lang";

export const LOCALE_STORAGE_KEY = "td.locale";

/** 当前生效语言。供非 React 模块（如 apiClient）读取 Accept-Language。 */
let activeLocale: Locale = DEFAULT_LOCALE;

export function getCurrentLocale(): Locale {
  return activeLocale;
}

/** 语言切换器上的显示名，用各自语言书写，不翻译。 */
export const LOCALE_LABELS: Record<Locale, string> = {
  zh: "中文",
  en: "English",
};

/** 接受 zh / zh-CN / en / en-US 之类，未知返回 null。 */
export function normalizeLocale(value: string | null | undefined): Locale | null {
  if (!value) return null;
  const base = value.trim().toLowerCase().split("-")[0];
  return SUPPORTED_LOCALES.find((locale) => locale === base) ?? null;
}

export function isLocale(value: string): value is Locale {
  return SUPPORTED_LOCALES.some((locale) => locale === value);
}

/** localStorage 在隐私模式/被禁用时会抛异常，读写都要兜住。 */
export function readStoredLocale(): Locale | null {
  try {
    return normalizeLocale(window.localStorage.getItem(LOCALE_STORAGE_KEY));
  } catch {
    return null;
  }
}

export function persistLocale(locale: Locale): void {
  try {
    window.localStorage.setItem(LOCALE_STORAGE_KEY, locale);
  } catch {
    // 存不下就只在本次会话生效
  }
}

export function detectBrowserLocale(): Locale | null {
  const candidates = [...(window.navigator.languages ?? []), window.navigator.language];
  for (const candidate of candidates) {
    const normalized = normalizeLocale(candidate);
    if (normalized) return normalized;
  }
  return null;
}

export function applyLocaleToDocument(locale: Locale): void {
  activeLocale = locale;
  document.documentElement.lang = locale === "zh" ? "zh-CN" : "en";
}

/**
 * 在渲染前确定初始语言，并把 URL 上的 ?lang= 变成持久偏好后从地址栏移除
 * （保留其它查询参数，避免刷新时覆盖用户后来的手动切换）。
 */
export function initLocale(): Locale {
  const url = new URL(window.location.href);
  const fromQuery = normalizeLocale(url.searchParams.get(LOCALE_QUERY_PARAM));

  let locale: Locale;
  if (fromQuery) {
    persistLocale(fromQuery);
    url.searchParams.delete(LOCALE_QUERY_PARAM);
    const search = url.searchParams.toString();
    window.history.replaceState({}, "", `${url.pathname}${search ? `?${search}` : ""}${url.hash}`);
    locale = fromQuery;
  } else {
    locale = readStoredLocale() ?? detectBrowserLocale() ?? DEFAULT_LOCALE;
  }

  applyLocaleToDocument(locale);
  return locale;
}
