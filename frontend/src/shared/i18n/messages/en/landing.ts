import { landing as zhLanding } from "../zh/landing";

type LandingKey = keyof typeof zhLanding;

export const landing: { [K in LandingKey]: string } = {
  "landing.meta.title": "TriageDeck · Alert triage and unified audit",
  "landing.meta.description":
    "TriageDeck puts alert triage, action auditing and AI-assisted analysis into one console, with every action recorded.",

  "landing.nav.features": "Features",
  "landing.nav.stack": "Stack",

  "landing.hero.eyebrow": "Alert triage · unified audit",
  "landing.hero.title": "Turn alerts into an auditable response process",
  "landing.hero.description":
    "Severity triage, one-click clear, end-to-end auditing and AI-assisted Q&A — one console for the whole path from alert storm to recorded action.",
  "landing.hero.cta": "Sign in to the console",
  "landing.hero.ctaHint": "You will be redirected to app.kevivian.com and sign in with Keycloak",

  "landing.features.title": "Features",
  "landing.features.description":
    "Built around triage → response → traceability, with an audit record for every action.",

  "landing.feature.triage.title": "Alert triage",
  "landing.feature.triage.body":
    "Five severity levels from CRITICAL to INFO, filterable by severity, source and time; active alerts refresh automatically.",

  "landing.feature.audit.title": "Unified audit",
  "landing.feature.audit.body":
    "Sign-ins, queries, clears and permission denials are all persisted and searchable by actor, action and outcome.",

  "landing.feature.ai.title": "AI assistance",
  "landing.feature.ai.body":
    "Ask about current alerts in natural language and get a response summary; the assistant is read-only and cannot change state.",

  "landing.feature.weather.title": "Weather alert source",
  "landing.feature.weather.body":
    "Feed weather observations into the same alert model with per-city thresholds that auto-create and auto-expire.",

  "landing.feature.ingress.title": "Multi-channel ingest",
  "landing.feature.ingress.body":
    "Kafka and Redis ingestion with dead-letter queues, switchable through an environment variable.",

  "landing.feature.access.title": "Fine-grained authorization",
  "landing.feature.access.body":
    "Keycloak OIDC + PKCE sign-in, with Casbin policies enforced down to the endpoint action level.",

  "landing.stack.title": "Technology stack",
  "landing.stack.description":
    "A modular monolith: one jar ships the frontend assets, and Docker Compose runs every dependency.",
  "landing.stack.backend": "Backend",
  "landing.stack.messaging": "Messaging and cache",
  "landing.stack.frontend": "Frontend",
  "landing.stack.security": "Auth",
  "landing.stack.ops": "Delivery",

  "landing.stack.chipHint": "Click to see code and a UI preview",
  "landing.stack.detail.dialogAria": "{name} implementation preview",
  "landing.stack.detail.close": "Close",
  "landing.stack.detail.code": "Code snippet",
  "landing.stack.detail.preview": "UI preview",
  "landing.stack.detail.note": "Snippets come from this repository; previews are pure CSS/SVG mockups.",
  "landing.stack.detail.previewAlerts": "Alert table",
  "landing.stack.detail.previewWeather": "Threshold bands and temperature curve",
  "landing.stack.detail.previewFlow": "Alert pipeline",
  "landing.stack.detail.previewSeverity": "Severity",
  "landing.stack.detail.previewSource": "Source",
  "landing.stack.detail.previewLastSeen": "Last seen",
  "landing.stack.detail.previewIngest": "Kafka ingest",
  "landing.stack.detail.previewRule": "Threshold evaluation",
  "landing.stack.detail.previewAlert": "Alert merge",
  "landing.stack.detail.previewAudit": "Audit trail",
  "landing.footer.note": "TriageDeck is an internal system; access is limited to authorized accounts.",
  "landing.footer.rights": "© {year} TriageDeck",
};
