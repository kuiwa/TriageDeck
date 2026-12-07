import type { AlertHistoryView, AlertView } from "./api/types";
import type { MessageKey, Translate } from "./i18n";

/**
 * 模拟告警数据（用于 VITE_MOCK_MODE=true 的静态演示/Cloudflare Pages 展示）。
 * 数据结构完全复用 contracts 中的 AlertView / AlertHistoryView，不接任何后端。
 */

type MockAlert = Omit<AlertView, "message"> & { messageKey: MessageKey };

type MockHistoryAlert = Omit<AlertHistoryView, "message" | "clearedReason"> & {
  messageKey: MessageKey;
  clearedReasonKey: MessageKey;
};

const MOCK_ALERTS_BASE: MockAlert[] = [
  {
    id: "11111111-1111-1111-1111-111111111001",
    severity: "CRITICAL",
    source: "payment-gateway",
    type: "transaction_timeout",
    resourceId: "res-pay-001",
    eventCode: "TXN_TIMEOUT",
    messageKey: "mock.alert.paymentTimeout",
    firstSeenAt: "2026-11-27T09:12:00Z",
    lastSeenAt: "2026-11-27T10:45:00Z",
    occurrenceCount: 12,
    fingerprint: "fp:payment-gateway:transaction_timeout:res-pay-001",
  },
  {
    id: "11111111-1111-1111-1111-111111111002",
    severity: "HIGH",
    source: "order-service",
    type: "db_connection_exhausted",
    resourceId: "res-db-primary",
    eventCode: "DB_CONN_EXHAUSTED",
    messageKey: "mock.alert.dbExhausted",
    firstSeenAt: "2026-11-27T08:30:00Z",
    lastSeenAt: "2026-11-27T10:30:00Z",
    occurrenceCount: 7,
    fingerprint: "fp:order-service:db_connection_exhausted:res-db-primary",
  },
  {
    id: "11111111-1111-1111-1111-111111111003",
    severity: "MEDIUM",
    source: "inventory-service",
    type: "stock_low",
    resourceId: "res-sku-998877",
    eventCode: "STOCK_LOW",
    messageKey: "mock.alert.stockLow",
    firstSeenAt: "2026-11-27T07:00:00Z",
    lastSeenAt: "2026-11-27T10:15:00Z",
    occurrenceCount: 3,
    fingerprint: "fp:inventory-service:stock_low:res-sku-998877",
  },
  {
    id: "11111111-1111-1111-1111-111111111004",
    severity: "LOW",
    source: "notification-service",
    type: "email_queue_delayed",
    resourceId: "res-email-queue",
    eventCode: "EMAIL_QUEUE_DELAYED",
    messageKey: "mock.alert.emailQueue",
    firstSeenAt: "2026-11-27T06:00:00Z",
    lastSeenAt: "2026-11-27T10:00:00Z",
    occurrenceCount: 1,
    fingerprint: "fp:notification-service:email_queue_delayed:res-email-queue",
  },
  {
    id: "11111111-1111-1111-1111-111111111005",
    severity: "INFO",
    source: "auth-service",
    type: "scheduled_maintenance",
    resourceId: "res-auth-cluster",
    eventCode: "SCHEDULED_MAINTENANCE",
    messageKey: "mock.alert.maintenance",
    firstSeenAt: "2026-11-27T05:00:00Z",
    lastSeenAt: "2026-11-27T09:00:00Z",
    occurrenceCount: 1,
    fingerprint: "fp:auth-service:scheduled_maintenance:res-auth-cluster",
  },
  {
    id: "11111111-1111-1111-1111-111111111006",
    severity: "CRITICAL",
    source: "gateway",
    type: "upstream_502",
    resourceId: "res-gateway-prod",
    eventCode: "UPSTREAM_502",
    messageKey: "mock.alert.upstream502",
    firstSeenAt: "2026-11-27T10:10:00Z",
    lastSeenAt: "2026-11-27T10:50:00Z",
    occurrenceCount: 23,
    fingerprint: "fp:gateway:upstream_502:res-gateway-prod",
  },
];

const MOCK_HISTORY_ALERTS_BASE: MockHistoryAlert[] = [
  {
    id: "11111111-1111-1111-1111-111111111007",
    severity: "HIGH",
    source: "payment-gateway",
    type: "transaction_timeout",
    resourceId: "res-pay-002",
    eventCode: "TXN_TIMEOUT",
    messageKey: "mock.alert.historyTimeout",
    firstSeenAt: "2026-11-27T08:00:00Z",
    lastSeenAt: "2026-11-27T08:45:00Z",
    occurrenceCount: 5,
    fingerprint: "fp:payment-gateway:transaction_timeout:res-pay-002",
    clearedAt: "2026-11-27T09:00:00Z",
    clearedBy: "admin",
    clearedReasonKey: "mock.alert.historyReason",
    clearMode: "MANUAL",
  },
];

/** 模拟会话身份（mock 模式下显示在顶部与 profile 卡片） */
export const MOCK_WHOAMI = {
  username: "demo-user",
  subject: "demo-subject-001",
  roles: ["viewer"],
  permissions: [{ obj: "alert", act: "read" }],
} as const;

export function buildMockAlerts(t: Translate): AlertView[] {
  return MOCK_ALERTS_BASE.map(({ messageKey, ...rest }) => ({
    ...rest,
    message: t(messageKey),
  }));
}

export function buildMockHistoryAlerts(t: Translate): AlertHistoryView[] {
  return MOCK_HISTORY_ALERTS_BASE.map(({ messageKey, clearedReasonKey, ...rest }) => ({
    ...rest,
    message: t(messageKey),
    clearedReason: t(clearedReasonKey),
  }));
}
