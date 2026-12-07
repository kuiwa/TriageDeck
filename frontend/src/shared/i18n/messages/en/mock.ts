import { mock as zhMock } from "../zh/mock";

type MockKey = keyof typeof zhMock;

export const mock: { [K in MockKey]: string } = {
  "mock.alert.paymentTimeout":
    "Payment gateway transaction timed out; no upstream response within 30s",
  "mock.alert.dbExhausted":
    "Order service database connection pool exhausted; active connections reached the limit",
  "mock.alert.stockLow": "SKU-998877 inventory is below the safety threshold; replenishment recommended",
  "mock.alert.emailQueue": "Email queue processing delayed; 150 messages backlogged",
  "mock.alert.maintenance": "Auth cluster planned maintenance window; expected to last 30 minutes",
  "mock.alert.upstream502": "Gateway upstream returned 502 Bad Gateway; failure rate 12%",
  "mock.alert.historyTimeout": "Payment gateway transaction timed out (cleared)",
  "mock.alert.historyReason": "Resolved; service recovered",
};
