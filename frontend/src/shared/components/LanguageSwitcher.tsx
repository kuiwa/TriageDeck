import {
  LOCALE_LABELS,
  SUPPORTED_LOCALES,
  useI18n,
} from "../i18n";

interface LanguageSwitcherProps {
  className?: string;
}

/**
 * 语言切换按钮组。落地页沿用 `landing-lang` 样式；控制台传 `lang-switch`。
 */
export function LanguageSwitcher({ className = "lang-switch" }: LanguageSwitcherProps) {
  const { locale, setLocale, t } = useI18n();

  return (
    <div className={className} role="group" aria-label={t("common.language.switch")}>
      {SUPPORTED_LOCALES.map((item) => (
        <button
          key={item}
          type="button"
          className={item === locale ? "is-active" : undefined}
          aria-pressed={item === locale}
          aria-label={t("common.language.switchTo", { language: LOCALE_LABELS[item] })}
          onClick={() => setLocale(item)}
        >
          {LOCALE_LABELS[item]}
        </button>
      ))}
    </div>
  );
}
