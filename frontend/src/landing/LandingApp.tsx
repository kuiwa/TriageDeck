import { useEffect, useState } from "react";
import { useI18n, type MessageKey } from "../shared/i18n";
import { LanguageSwitcher } from "../shared/components/LanguageSwitcher";
import { recordSiteVisit, type SiteVisitView } from "../shared/api/apiClient";
import { buildAppLoginUrl, buildGuestLoginUrl, guestLoginAvailable } from "./appLink";
import { learnEntryHref } from "../auth/runtimeConfig";
import { ContactDialog } from "./ContactDialog";
import { StackDetailDialog } from "./StackDetailDialog";
import { stackDetailOf } from "./stackDetails";
import { LegalDialog } from "../shared/legal/LegalDialog";
import type { LegalDocId } from "../shared/legal/legalDocs";

// StrictMode 下 effect 会执行两次；一次页面加载只上报一次，刷新才算新访问。
let visitRecorded = false;

const FEATURES: ReadonlyArray<{ title: MessageKey; body: MessageKey }> = [
  { title: "landing.feature.triage.title", body: "landing.feature.triage.body" },
  { title: "landing.feature.audit.title", body: "landing.feature.audit.body" },
  { title: "landing.feature.ai.title", body: "landing.feature.ai.body" },
  { title: "landing.feature.weather.title", body: "landing.feature.weather.body" },
  { title: "landing.feature.sources.title", body: "landing.feature.sources.body" },
  { title: "landing.feature.ingress.title", body: "landing.feature.ingress.body" },
  { title: "landing.feature.access.title", body: "landing.feature.access.body" },
];

/** 技术名称是专有名词，不翻译；只有分组标题走消息表。 */
const STACK: ReadonlyArray<{ label: MessageKey; items: readonly string[] }> = [
  {
    label: "landing.stack.backend",
    items: ["Java 21", "Spring Boot 3.5", "Spring Data JPA", "Flyway", "PostgreSQL 16"],
  },
  { label: "landing.stack.messaging", items: ["Apache Kafka (KRaft)", "Redis 7"] },
  { label: "landing.stack.frontend", items: ["React 19", "TypeScript", "Vite", "TanStack Query"] },
  { label: "landing.stack.security", items: ["Keycloak 26 · OIDC + PKCE", "Casbin"] },
  { label: "landing.stack.ops", items: ["Docker Compose", "GitHub Actions", "nginx + Let's Encrypt"] },
];

export function LandingApp() {
  const { locale, t } = useI18n();
  const loginUrl = buildAppLoginUrl(locale);
  const guestUrl = buildGuestLoginUrl(locale);
  const guestAvailable = guestLoginAvailable();
  const learnHref = learnEntryHref();
  const learnAvailable = learnHref !== "";
  const [activeStack, setActiveStack] = useState<string | null>(null);
  const [contactOpen, setContactOpen] = useState(false);
  const [legalDoc, setLegalDoc] = useState<LegalDocId | null>(null);
  const [visits, setVisits] = useState<SiteVisitView | null>(null);

  useEffect(() => {
    document.title = t("landing.meta.title");
    const description = document.querySelector('meta[name="description"]');
    if (description) description.setAttribute("content", t("landing.meta.description"));
  }, [locale, t]);

  useEffect(() => {
    if (visitRecorded) return;
    visitRecorded = true;
    // 计数失败不影响首页展示，静默忽略。
    recordSiteVisit().then(setVisits).catch(() => undefined);
  }, []);

  return (
    <div className="landing">
      <header className="landing-header">
        <a className="landing-brand" href="#top">
          <span className="landing-brand-mark" aria-hidden="true">
            TD
          </span>
          <span className="landing-brand-name">TriageDeck</span>
        </a>

        <nav className="landing-nav" aria-label={t("landing.nav.features")}>
          <a href="#features">{t("landing.nav.features")}</a>
          <a href="#stack">{t("landing.nav.stack")}</a>
        </nav>

        <div className="landing-header-actions">
          <LanguageSwitcher className="landing-lang" />
          <button
            type="button"
            className="landing-button landing-button-secondary"
            onClick={() => setContactOpen(true)}
            aria-haspopup="dialog"
          >
            {t("landing.contact.button")}
          </button>
          {learnAvailable && (
            <a className="landing-button landing-button-secondary" href={learnHref}>
              错题整理
            </a>
          )}
          <a className="landing-button landing-button-primary" href={loginUrl}>
            {t("common.action.login")}
          </a>
        </div>
      </header>

      <main id="top">
        <section className="landing-hero">
          <p className="landing-eyebrow">{t("landing.hero.eyebrow")}</p>
          <h1>{t("landing.hero.title")}</h1>
          <p className="landing-lead">{t("landing.hero.description")}</p>
          <div className="landing-hero-actions">
            <a className="landing-button landing-button-primary landing-button-large" href={loginUrl}>
              {t("landing.hero.cta")}
            </a>
            {guestAvailable && (
              <a
                className="landing-button landing-button-large landing-button-guest"
                href={guestUrl}
                title={t("landing.hero.guestHint")}
              >
                {t("landing.hero.guestCta")}
              </a>
            )}
          </div>
          <p className="landing-hint">{t("landing.hero.ctaHint")}</p>
          {learnAvailable && (
            <p className="landing-hint">
              面向家长与教师的错题整理辅助工具已上线：上传题目图片（含手写批注），整理题目并按教材章节归档。
              <a className="landing-inline-link" href={learnHref}>去看看 →</a>
            </p>
          )}
        </section>

        <section id="features" className="landing-section">
          <header className="landing-section-head">
            <h2>{t("landing.features.title")}</h2>
            <p>{t("landing.features.description")}</p>
          </header>
          <ul className="landing-grid">
            {FEATURES.map((feature) => (
              <li key={feature.title} className="landing-card">
                <h3>{t(feature.title)}</h3>
                <p>{t(feature.body)}</p>
              </li>
            ))}
          </ul>
        </section>

        <section id="stack" className="landing-section landing-section-muted">
          <header className="landing-section-head">
            <h2>{t("landing.stack.title")}</h2>
            <p>{t("landing.stack.description")}</p>
          </header>
          <dl className="landing-stack">
            {STACK.map((group) => (
              <div key={group.label} className="landing-stack-group">
                <dt>{t(group.label)}</dt>
                <dd>
                  <ul>
                    {group.items.map((item) => (
                      <li key={item}>
                        <button
                          type="button"
                          className="landing-stack-chip"
                          aria-haspopup="dialog"
                          aria-expanded={activeStack === item}
                          onClick={() => setActiveStack(item)}
                        >
                          {item}
                        </button>
                      </li>
                    ))}
                  </ul>
                </dd>
              </div>
            ))}
          </dl>
        </section>
      </main>

      {activeStack !== null && (
        <StackDetailDialog
          name={activeStack}
          detail={stackDetailOf(activeStack)}
          onClose={() => setActiveStack(null)}
        />
      )}

      {contactOpen && <ContactDialog onClose={() => setContactOpen(false)} />}
      {legalDoc && <LegalDialog initialDoc={legalDoc} onClose={() => setLegalDoc(null)} />}

      <footer className="landing-footer">
        <p>{t("landing.footer.note")}</p>
        <div className="landing-footer-meta">
          {visits && (
            <span>{t("landing.footer.visits", { total: visits.total, today: visits.today })}</span>
          )}
          <button
            type="button"
            className="landing-footer-link"
            onClick={() => setContactOpen(true)}
            aria-haspopup="dialog"
          >
            {t("landing.contact.button")}
          </button>
          <button
            type="button"
            className="landing-footer-link"
            onClick={() => setLegalDoc("privacy")}
            aria-haspopup="dialog"
          >
            {t("landing.footer.privacy")}
          </button>
          <button
            type="button"
            className="landing-footer-link"
            onClick={() => setLegalDoc("terms")}
            aria-haspopup="dialog"
          >
            {t("landing.footer.terms")}
          </button>
          <button
            type="button"
            className="landing-footer-link"
            onClick={() => setLegalDoc("minor")}
            aria-haspopup="dialog"
          >
            {t("landing.footer.minor")}
          </button>
          <span>{t("landing.footer.rights", { year: new Date().getFullYear() })}</span>
          <a
            className="landing-footer-icp"
            href="https://beian.miit.gov.cn/"
            target="_blank"
            rel="noreferrer"
          >
            {t("landing.footer.icp")}
          </a>
        </div>
      </footer>
    </div>
  );
}
