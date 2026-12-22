import { landing as zhLanding } from "../zh/landing";

type LandingKey = keyof typeof zhLanding;

export const landing: { [K in LandingKey]: string } = {
  "landing.meta.title": "TriageDeck · Alert triage and unified audit",
  "landing.meta.description":
    "TriageDeck puts alert triage, action auditing and AI-assisted analysis into one console, with every action recorded.",

  "landing.nav.features": "Features",
  "landing.nav.stack": "Stack",

  "landing.contact.button": "Contact me",
  "landing.contact.title": "Contact me",
  "landing.contact.hint": "Scan the QR code to add me on WeChat; mention TriageDeck.",
  "landing.contact.qrAlt": "WeChat QR code",
  "landing.contact.close": "Close",

  "landing.hero.eyebrow": "Alert triage · unified audit",
  "landing.hero.title": "Turn alerts into an auditable response process",
  "landing.hero.description":
    "Severity triage, one-click clear, end-to-end auditing and AI-assisted Q&A — one console for the whole path from alert storm to recorded action.",
  "landing.hero.cta": "Sign in to the console",
  "landing.hero.ctaHint": "You will be redirected to app.kevivian.com and sign in with Keycloak",
  "landing.hero.guestCta": "Guest login",
  "landing.hero.guestHint": "Enter the console as a read-only guest: alerts, audit and AI Q&A are available, but clearing alerts or changing settings is not.",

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

  "landing.feature.sources.title": "Extensible alert sources",
  "landing.feature.sources.body":
    "Weather is one source today; the same thresholds, triage and audit model can ingest scheduled or real-time feeds such as stock quotes, with thresholds maintained in configuration.",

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
  "landing.stack.detail.preview": "Implementation view",
  "landing.stack.detail.note": "Snippets come from this repository; views are pure CSS/SVG.",

  "landing.stack.preview.virtualThreads": "Virtual thread scheduling",
  "landing.stack.preview.virtualThreads.caption":
    "Each request runs on a virtual thread, freeing carrier threads while blocked on I/O so throughput is not capped by the pool size.",
  "landing.stack.preview.requestRoute": "Request routing and health",
  "landing.stack.preview.requestRoute.caption":
    "Annotations declare permissions, the controller only forwards, and Actuator exposes health for orchestration probes.",
  "landing.stack.preview.jpaMapping": "Entity and repository mapping",
  "landing.stack.preview.jpaMapping.caption":
    "Entities stay in the domain layer and queries compose through repositories, never exposing table shape to the API.",
  "landing.stack.preview.flyway": "Migration timeline",
  "landing.stack.preview.flyway.caption":
    "Migrations are validated and applied in order at startup, so the schema version is traceable with the code.",
  "landing.stack.preview.postgres": "Unique index and atomic upsert",
  "landing.stack.preview.postgres.caption":
    "A unique index plus ON CONFLICT merges alerts in one statement, with no read-then-insert race.",
  "landing.stack.preview.kafka": "Partitions and consumer offsets",
  "landing.stack.preview.kafka.caption":
    "Each topic currently has a single partition (partitions=1) and is consumed in key order; failures keep the offset and route the message to *.dlt. Raise the partition count when parallelism is needed.",
  "landing.stack.preview.redis": "Cache hits and TTL",
  "landing.stack.preview.redis.caption":
    "Active alert pages are cached with a TTL and invalidated by generation as soon as an alert is cleared.",
  "landing.stack.preview.react": "Component tree",
  "landing.stack.preview.react.caption":
    "Components are split by feature, so the alert table and filters are shared by active and history pages.",
  "landing.stack.preview.typescript": "Static type checking",
  "landing.stack.preview.typescript.caption":
    "Strict mode is on, API types are generated from OpenAPI, and any / @ts-ignore are not allowed.",
  "landing.stack.preview.vite": "Dual-entry build output",
  "landing.stack.preview.vite.caption":
    "One build produces the console and landing entries, and static assets ship inside the jar.",
  "landing.stack.preview.query": "Query cache lifecycle",
  "landing.stack.preview.query.caption":
    "TanStack Query owns caching and polling, while search filters run on the client-side dataset.",
  "landing.stack.preview.oidc": "OIDC + PKCE sequence",
  "landing.stack.preview.oidc.caption":
    "Authorization code plus PKCE exchanges the token; the access token stays in memory and silent renew is automatic.",
  "landing.stack.preview.casbin": "Policy matrix",
  "landing.stack.preview.casbin.caption":
    "Roles are checked per endpoint action, and denied requests are audited as well.",
  "landing.stack.preview.compose": "Container health",
  "landing.stack.preview.compose.caption":
    "Compose runs five containers, and healthchecks decide the startup order.",
  "landing.stack.preview.actions": "CI stages",
  "landing.stack.preview.actions.caption":
    "Every push runs backend tests and the frontend build before producing an image.",
  "landing.stack.preview.nginx": "Reverse proxy and TLS",
  "landing.stack.preview.nginx.caption":
    "nginx terminates TLS and routes by path, with automatic Let's Encrypt renewal.",
  "landing.stack.preview.generic": "Generic wiring",
  "landing.stack.preview.generic.caption":
    "Build, runtime and configuration wiring; see the snippet for concrete details.",
  "landing.footer.privacy": "Privacy policy",
  "landing.footer.terms": "Terms of use",
  "landing.footer.minor": "Minor protection",
  "landing.footer.note": "TriageDeck is an internal system; access is limited to authorized accounts.",
  "landing.footer.visits": "Visits: {total} (today: {today})",
  "landing.footer.icp": "蜀ICP备2026078742号-1",
  "landing.footer.rights": "© {year} TriageDeck",
};
