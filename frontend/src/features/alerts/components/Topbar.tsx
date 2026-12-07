import React from "react";
import { userManager } from "../../../auth/userManager";
import {
  KEYCLOAK_ACCOUNT_PASSWORD_URL,
  KEYCLOAK_ACCOUNT_PROFILE_URL,
  KEYCLOAK_ADMIN_CONSOLE_URL,
} from "../../../auth/keycloakUrls";

interface TopbarProps {
  whoami: { username: string; roles: readonly string[] } | null;
}

export function Topbar({ whoami }: TopbarProps) {
  return (
    <nav className="topbar" aria-label="主导航">
      <div className="brand-lockup">
        <div className="brand-mark" aria-hidden="true">TD</div>
        <div>
          <h1 className="brand-name">TriageDeck</h1>
          <p className="brand-description">告警分诊台 · 统一审计控制台</p>
        </div>
      </div>
      <div className="account-actions">
        <span className="account-chip">
          <strong>{whoami?.username || "user"}</strong>
          {" · "}
          {whoami?.roles.join(", ") || "viewer"}
        </span>
        <div className="topbar-account-links">
          <a
            className="button button-secondary"
            href={KEYCLOAK_ACCOUNT_PROFILE_URL}
            target="_blank"
            rel="noreferrer"
          >
            Profile
          </a>
          <a
            className="button button-secondary"
            href={KEYCLOAK_ACCOUNT_PASSWORD_URL}
            target="_blank"
            rel="noreferrer"
          >
            Password
          </a>
          <a
            className="button button-secondary"
            href={KEYCLOAK_ADMIN_CONSOLE_URL}
            target="_blank"
            rel="noreferrer"
          >
            Keycloak Admin console
          </a>
        </div>
        <button
          onClick={() => void userManager.signoutRedirect()}
          className="button button-quiet"
        >
          退出
        </button>
      </div>
    </nav>
  );
}