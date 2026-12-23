import { retailUserManager } from "./userManager";
import { ApiRequestError } from "../shared/api/apiError";
import { getCurrentLocale } from "../shared/i18n/locales";

export interface PageView<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}

export interface RetailMe {
  userId: string;
  username: string;
  roles: string[];
  scopeType: string;
  dealerId: string | null;
  nodeId: string | null;
  permissions: { obj: string; act: string }[];
}

export interface Dealer {
  id: string;
  code: string;
  name: string;
  region: string;
  status: string;
}

export interface Node {
  id: string;
  nodeType: string;
  code: string;
  name: string;
  dealerId: string | null;
  region: string;
  status: string;
}

export interface Shop {
  id: string;
  channel: string;
  externalShopId: string;
  name: string;
  authStatus: string;
  owner: string | null;
}

export interface SkuMapping {
  id: string;
  channel: string;
  shopId: string;
  externalSku: string;
  erpSkuCode: string;
  status: string;
}

export interface LocalErpProduct {
  id: string;
  erpSkuCode: string;
  name: string;
  spec: string | null;
  unit: string;
  status: string;
}

export interface OrderLine {
  id: string;
  lineNo: number;
  externalSku: string;
  erpSkuCode: string | null;
  qty: number;
  allocatedNodeId: string | null;
}

export interface Order {
  id: string;
  channel: string;
  shopId: string;
  externalOrderNo: string;
  status: string;
  buyerName: string | null;
  receiverRegion: string | null;
  cancelReason: string | null;
  createdAt: string;
  updatedAt: string;
  lines: OrderLine[];
}

export interface Balance {
  id: string;
  nodeId: string;
  skuCode: string;
  onHand: number;
  reserved: number;
  available: number;
  updatedAt: string;
}

export interface Ledger {
  id: string;
  nodeId: string;
  skuCode: string;
  bizType: string;
  bizNo: string;
  qtyDelta: number;
  onHandAfter: number;
  reservedAfter: number;
  operatorId: string;
  occurredAt: string;
}

export interface Outbound {
  id: string;
  outboundNo: string;
  orderId: string;
  nodeId: string;
  status: string;
  carrier: string | null;
  trackingNo: string | null;
  lines: { id: string; skuCode: string; qty: number }[];
}

export interface Delivery {
  id: string;
  outboundId: string;
  status: string;
  appointmentAt: string | null;
  exceptionType: string | null;
  remark: string | null;
}

export interface Outbox {
  id: string;
  aggregateType: string;
  aggregateId: string;
  eventType: string;
  status: string;
  retryCount: number;
  lastError: string | null;
}

export interface Receipt {
  id: string;
  outboxId: string;
  aggregateType: string;
  aggregateId: string;
  eventType: string;
  payload: string;
  receivedAt: string;
}

export interface DashboardSummary {
  orderTotal: number;
  pendingShipment: number;
  stockOnHand: number;
  stockAvailable: number;
  shortage: { nodeId: string; skuCode: string; available: number }[];
  overdueOrders: { id: string; channel: string; externalOrderNo: string; createdAt: string }[];
  byChannel: { label: string; total: number }[];
  byNode: { nodeId: string; onHand: number; reserved: number; available: number }[];
}

export function retailErrorMessage(error: unknown): string {
  if (error instanceof ApiRequestError) {
    return error.serverMessage?.trim() || error.message;
  }
  if (error instanceof Error) return error.message;
  return String(error);
}

let inflightRenewal: Promise<string | null> | null = null;

function renew(): Promise<string | null> {
  inflightRenewal ??= retailUserManager
    .signinSilent()
    .then((user) => user?.access_token ?? null)
    .catch(() => null)
    .finally(() => {
      inflightRenewal = null;
    });
  return inflightRenewal;
}

async function accessToken(): Promise<string> {
  const user = await retailUserManager.getUser();
  if (user?.access_token && (!user.expires_at || user.expires_at - Date.now() / 1000 > 30)) {
    return user.access_token;
  }
  const renewed = await renew();
  if (!renewed) {
    throw new ApiRequestError("UNAUTHORIZED");
  }
  return renewed;
}

async function retailFetch(path: string, init: RequestInit = {}, retry = true): Promise<Response> {
  const token = await accessToken();
  const headers = new Headers(init.headers);
  headers.set("Authorization", `Bearer ${token}`);
  headers.set("Accept-Language", getCurrentLocale() === "zh" ? "zh-CN" : "en");
  const response = await fetch(path, { ...init, headers });
  if (response.status === 401 && retry) {
    const renewed = await renew();
    if (renewed) {
      const retryHeaders = new Headers(init.headers);
      retryHeaders.set("Authorization", `Bearer ${renewed}`);
      retryHeaders.set("Accept-Language", getCurrentLocale() === "zh" ? "zh-CN" : "en");
      return fetch(path, { ...init, headers: retryHeaders });
    }
  }
  return response;
}

async function json<T>(response: Response, fallbackCode: string): Promise<T> {
  if (!response.ok) {
    let code = fallbackCode;
    let message = "";
    try {
      const body = (await response.json()) as { code?: string; message?: string };
      code = body.code || fallbackCode;
      message = body.message || "";
    } catch {
      // ignore non-json
    }
    throw new ApiRequestError(code, message);
  }
  return response.json() as Promise<T>;
}

function postInit(body?: unknown): RequestInit {
  return {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  };
}

export const retailApi = {
  me: () => retailFetch("/api/retail/me").then((r) => json<RetailMe>(r, "ME_FAILED")),
  dashboard: () =>
    retailFetch("/api/retail/dashboard/summary").then((r) => json<DashboardSummary>(r, "DASHBOARD_FAILED")),
  dealers: () => retailFetch("/api/retail/dealers").then((r) => json<Dealer[]>(r, "DEALERS_FAILED")),
  nodes: () => retailFetch("/api/retail/nodes").then((r) => json<Node[]>(r, "NODES_FAILED")),
  shops: () => retailFetch("/api/retail/shops").then((r) => json<Shop[]>(r, "SHOPS_FAILED")),
  mappings: () => retailFetch("/api/retail/sku-mappings").then((r) => json<SkuMapping[]>(r, "MAPPINGS_FAILED")),
  localProducts: () =>
    retailFetch("/api/retail/local-erp/products").then((r) => json<LocalErpProduct[]>(r, "LOCAL_PRODUCTS_FAILED")),
  createDealer: (body: { code: string; name: string; region: string }) =>
    retailFetch("/api/retail/dealers", postInit(body)).then((r) => json<Dealer>(r, "CREATE_DEALER_FAILED")),
  createNode: (body: { nodeType: string; code: string; name: string; dealerId?: string | null; region: string }) =>
    retailFetch("/api/retail/nodes", postInit(body)).then((r) => json<Node>(r, "CREATE_NODE_FAILED")),
  createShop: (body: { channel: string; externalShopId: string; name: string; authStatus: string; owner?: string }) =>
    retailFetch("/api/retail/shops", postInit(body)).then((r) => json<Shop>(r, "CREATE_SHOP_FAILED")),
  createMapping: (body: { channel: string; shopId: string; externalSku: string; erpSkuCode: string }) =>
    retailFetch("/api/retail/sku-mappings", postInit(body)).then((r) => json<SkuMapping>(r, "CREATE_MAPPING_FAILED")),
  syncProducts: () =>
    retailFetch("/api/retail/erp/mock/sync-products", postInit()).then((r) =>
      json<{ synced: number; created: number; updated: number }>(r, "SYNC_FAILED"),
    ),
  orders: () => retailFetch("/api/retail/orders?size=50").then((r) => json<PageView<Order>>(r, "ORDERS_FAILED")),
  approveOrder: (id: string) =>
    retailFetch(`/api/retail/orders/${id}/approve`, postInit()).then((r) => json<Order>(r, "APPROVE_FAILED")),
  cancelOrder: (id: string) =>
    retailFetch(`/api/retail/orders/${id}/cancel`, postInit({})).then((r) => json<Order>(r, "CANCEL_FAILED")),
  simulateOrder: (body: {
    channel: string;
    shopId: string;
    externalOrderNo?: string;
    lines: { externalSku: string; qty: number }[];
    duplicate?: boolean;
  }) =>
    retailFetch("/api/retail/sim/channel-orders", postInit(body)).then((r) =>
      json<{ order: Order; created: boolean }>(r, "SIM_FAILED"),
    ),
  balances: () => retailFetch("/api/retail/inventory/balances?size=50").then((r) => json<PageView<Balance>>(r, "BALANCES_FAILED")),
  ledger: () => retailFetch("/api/retail/inventory/ledger?size=50").then((r) => json<PageView<Ledger>>(r, "LEDGER_FAILED")),
  inbound: (body: { nodeId: string; skuCode: string; qty: number; bizNo?: string }) =>
    retailFetch("/api/retail/inventory/inbound", postInit(body)).then((r) => json<{ balance: Balance; ledgerId: string }>(r, "INBOUND_FAILED")),
  adjust: (body: { nodeId: string; skuCode: string; qtyDelta: number; remark: string }) =>
    retailFetch("/api/retail/inventory/adjust", postInit(body)).then((r) => json<{ balance: Balance; ledgerId: string }>(r, "ADJUST_FAILED")),
  outbounds: () => retailFetch("/api/retail/outbounds?size=50").then((r) => json<PageView<Outbound>>(r, "OUTBOUNDS_FAILED")),
  advanceOutbound: (id: string, action: string, carrier?: string, trackingNo?: string) =>
    retailFetch(`/api/retail/outbounds/${id}/advance`, postInit({ action, carrier, trackingNo })).then((r) =>
      json<Outbound>(r, "ADVANCE_OUTBOUND_FAILED"),
    ),
  deliveries: () => retailFetch("/api/retail/deliveries?size=50").then((r) => json<PageView<Delivery>>(r, "DELIVERIES_FAILED")),
  advanceDelivery: (id: string, action: string, appointmentAt?: string, exceptionType?: string, remark?: string) =>
    retailFetch(`/api/retail/deliveries/${id}/advance`, postInit({ action, appointmentAt, exceptionType, remark })).then((r) =>
      json<Delivery>(r, "ADVANCE_DELIVERY_FAILED"),
    ),
  outbox: () => retailFetch("/api/retail/erp/outbox?size=50").then((r) => json<PageView<Outbox>>(r, "OUTBOX_FAILED")),
  receipts: () => retailFetch("/api/retail/erp/receipts?size=50").then((r) => json<PageView<Receipt>>(r, "RECEIPTS_FAILED")),
  failNext: (count: number) =>
    retailFetch("/api/retail/sim/erp/fail-next", postInit({ count })).then((r) => json<{ failuresRemaining: number }>(r, "FAIL_NEXT_FAILED")),
};
