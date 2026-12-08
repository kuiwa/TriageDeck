import React from "react";
import { userManager } from "../../../auth/userManager";
import { isGuestSession, signOutGuest } from "../../../auth/guestLogin";
import {
  KEYCLOAK_ACCOUNT_PASSWORD_URL,
  KEYCLOAK_ACCOUNT_PROFILE_URL,
  KEYCLOAK_ADMIN_CONSOLE_URL,
} from "../../../auth/keycloakUrls";
import { buildHomeUrl } from "../../../shared/homeLink";
import { useI18n } from "../../../shared/i18n";
import { LanguageSwitcher } from "../../../shared/components/LanguageSwitcher";

interface TopbarProps {
  whoami: { username: string; roles: readonly string[] } | null;
}

export function Topbar({ whoami }: TopbarProps) {
  const { t } = useI18n();

  return (
    <nav className="topbar" aria-label={t("console.nav.aria")}>
      <div className="brand-lockup">
        <div className="brand-mark" aria-hidden="true">TD</div>
        <div>
          <h1 className="brand-name">TriageDeck</h1>
          <p className="brand-description">{t("console.brand.description")}</p>
        </div>
      </div>
      <div className="account-actions">
        <a className="button button-secondary" href={buildHomeUrl()}>
          {t("common.action.home")}
        </a>
        <LanguageSwitcher />
        <span className="account-chip">
          <strong>{whoami?.username || t("console.account.fallbackUser")}</strong>
          {" · "}
          {whoami?.roles.join(", ") || t("console.account.fallbackRole")}
        </span>
        <div className="topbar-account-links">
          <a
            className="button button-secondary"
            href={KEYCLOAK_ACCOUNT_PROFILE_URL}
            target="_blank"
            rel="noreferrer"
          >
            {t("console.account.profile")}
          </a>
          <a
            className="button button-secondary"
            href={KEYCLOAK_ACCOUNT_PASSWORD_URL}
            target="_blank"
            rel="noreferrer"
          >
            {t("console.account.password")}
          </a>
          <a
            className="button button-secondary"
            href={KEYCLOAK_ADMIN_CONSOLE_URL}
            target="_blank"
            rel="noreferrer"
          >
            {t("console.account.admin")}
          </a>
        </div>
        <button
          onClick={() => void (isGuestSession() ? signOutGuest() : userManager.signoutRedirect())}
          className="button button-quiet"
        >
          {t("common.action.logout")}
        </button>
      </div>
    </nav>
  );
}