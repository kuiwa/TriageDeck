import { console as zhConsole } from "../zh/console";

type ConsoleKey = keyof typeof zhConsole;

export const console: { [K in ConsoleKey]: string } = {
  "console.meta.title": "TriageDeck · Alert triage console",
  "console.nav.aria": "Main navigation",
  "console.brand.description": "Alert triage · unified audit console",
  "console.account.fallbackUser": "user",
  "console.account.fallbackRole": "viewer",
  "console.account.profile": "Profile",
  "console.account.password": "Password",
  "console.account.admin": "Keycloak Admin console",

  "console.tabs.aria": "Alert tabs",
  "console.tabs.active": "Active alerts",
  "console.tabs.history": "Alert history",
  "console.tabs.audit": "Audit timeline",
  "console.tabs.ai": "AI query",
  "console.tabs.ingest": "Report alert",
  "console.tabs.weather": "Weather",
  "console.tabs.guestbook": "Guestbook",

  "console.eyebrow.alerts": "Alert operations",
  "console.eyebrow.live": "Live overview",
  "console.eyebrow.weather": "Weather management",

  "console.overview.title": "Alert overview",
  "console.overview.description": "Monitor and follow up on currently active alerts.",
  "console.overview.mockTitle": "Alert overview (mock data)",
  "console.overview.mockDescription":
    "This is static mock data for demonstration and static hosting; no backend is connected.",

  "console.clear.alreadyCleared": "This alert was already cleared by another user",
  "console.clear.cleared": "Alert cleared",
  "console.clear.mockDisabled": "Clearing is disabled in mock mode",

  "console.detail.loadFailed": "Failed to load details: {message}",

  "console.session.title": "Current session",
  "console.session.caption": "Verified identity and permissions",
  "console.session.mockCaption": "Mock identity (Keycloak not connected)",
  "console.session.username": "Username",
  "console.session.roles": "Roles",
  "console.session.permissions": "Permissions",

  "console.auth.failedTitle": "Sign-in failed",
  "console.auth.failedDescription": "Authentication could not be completed. Please sign in again.",
  "console.auth.retry": "Sign in again",
  "console.auth.connectingTitle": "Connecting to TriageDeck",
  "console.auth.connectingDescription": "Verifying your identity and loading the alert workspace…",
  "console.auth.whoamiFailedTitle": "Identity verification failed",
  "console.auth.whoamiFailedDescription": "Refresh the page or sign in again and retry.",

  "console.severity.title": "Live active alert distribution",
  "console.severity.caption.total": "{total} active alerts · refreshed every 10 seconds",
  "console.severity.caption.unavailable": "Counts are temporarily unavailable; retrying automatically",
  "console.severity.caption.loading": "Loading active alert counts…",
  "console.severity.live": "Live",
};
