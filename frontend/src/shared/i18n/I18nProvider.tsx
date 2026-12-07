import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from "react";
import { formatMessage, type TranslateParams } from "./format";
import {
  applyLocaleToDocument,
  DEFAULT_LOCALE,
  persistLocale,
  type Locale,
} from "./locales";
import { MESSAGES, type MessageKey } from "./messages";

export type Translate = (key: MessageKey, params?: TranslateParams) => string;

interface I18nContextValue {
  locale: Locale;
  setLocale: (next: Locale) => void;
  t: Translate;
}

const I18nContext = createContext<I18nContextValue | null>(null);

interface I18nProviderProps {
  /** 由 initLocale() 在渲染前算好；Provider 不再自己探测，避免首屏闪一次语言。 */
  initialLocale: Locale;
  children: ReactNode;
}

export function I18nProvider({ initialLocale, children }: I18nProviderProps) {
  const [locale, setLocaleState] = useState<Locale>(initialLocale);

  const setLocale = useCallback((next: Locale) => {
    setLocaleState(next);
    persistLocale(next);
    applyLocaleToDocument(next);
  }, []);

  const t = useCallback(
    (key: MessageKey, params?: TranslateParams) => {
      const message =
        MESSAGES[locale][key] ?? MESSAGES[DEFAULT_LOCALE][key] ?? key;
      if (import.meta.env.DEV && !(key in MESSAGES[locale])) {
        console.warn(`[i18n] missing key "${key}" for locale "${locale}"`);
      }
      return params ? formatMessage(message, params) : message;
    },
    [locale],
  );

  const value = useMemo(() => ({ locale, setLocale, t }), [locale, setLocale, t]);

  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}

export function useI18n(): I18nContextValue {
  const context = useContext(I18nContext);
  if (!context) {
    throw new Error("useI18n must be used inside <I18nProvider>");
  }
  return context;
}
