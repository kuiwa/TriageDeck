import { useEffect, useState } from "react";
import type { User } from "oidc-client-ts";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  RETAIL_CALLBACK_PATH,
  completeRetailSigninCallback,
  retailUserManager,
  signinRetail,
  signoutRetail,
} from "./userManager";
import {
  retailApi,
  retailErrorMessage,
  type DashboardSummary,
  type Delivery,
  type Order,
  type Outbound,
} from "./api";

type Tab = "dashboard" | "orders" | "inventory" | "fulfillment" | "erp" | "master";

const TABS: { key: Tab; label: string }[] = [
  { key: "dashboard", label: "总部看板" },
  { key: "orders", label: "订单中心" },
  { key: "inventory", label: "库存中心" },
  { key: "fulfillment", label: "履约" },
  { key: "erp", label: "ERP 回传" },
  { key: "master", label: "主数据" },
];

function isCallbackPath(): boolean {
  return window.location.pathname === RETAIL_CALLBACK_PATH;
}

export function RetailApp() {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [tab, setTab] = useState<Tab>("dashboard");

  useEffect(() => {
    let active = true;
    const load = async () => {
      try {
        if (isCallbackPath()) {
          await completeRetailSigninCallback();
        }
        const current = await retailUserManager.getUser();
        if (active) setUser(current);
      } catch (err) {
        if (active) setError(err instanceof Error ? err.message : "登录失败");
      } finally {
        if (active) setLoading(false);
      }
    };
    void load();
    const onLoaded = retailUserManager.events.addUserLoaded((loaded) => setUser(loaded));
    const onUnloaded = retailUserManager.events.addUserUnloaded(() => setUser(null));
    return () => {
      active = false;
      onLoaded();
      onUnloaded();
    };
  }, []);

  if (loading) return <main className="retail-shell"><p>加载中…</p></main>;
  if (!user) {
    return (
      <main className="retail-shell">
        <h1>零售平台</h1>
        <p>家具全渠道销售及库存协同（个人学习模块）</p>
        {error && <p className="retail-error" role="alert">{error}</p>}
        <button type="button" className="retail-tab active" onClick={() => void signinRetail()}>登录</button>
      </main>
    );
  }
  return <RetailWorkspace user={user} tab={tab} setTab={setTab} />;
}

function RetailWorkspace({ user, tab, setTab }: { user: User; tab: Tab; setTab: (tab: Tab) => void }) {
  const me = useQuery({ queryKey: ["retail", "me"], queryFn: () => retailApi.me() });
  return (
    <main className="retail-shell">
      <header className="retail-header">
        <div>
          <h1>零售平台</h1>
          <p className="retail-muted">
            {user.profile.preferred_username ?? user.profile.sub}
            {me.data ? ` · 范围 ${me.data.scopeType}` : ""}
          </p>
        </div>
        <button type="button" className="retail-tab" onClick={() => void signoutRetail()}>退出</button>
      </header>
      <nav className="retail-tabs">
        {TABS.map((item) => (
          <button key={item.key} type="button"
            className={`retail-tab${tab === item.key ? " active" : ""}`}
            onClick={() => setTab(item.key)}>
            {item.label}
          </button>
        ))}
      </nav>
      {me.isError && <p className="retail-error">{retailErrorMessage(me.error)}</p>}
      {tab === "dashboard" && <DashboardPanel />}
      {tab === "orders" && <OrdersPanel />}
      {tab === "inventory" && <InventoryPanel />}
      {tab === "fulfillment" && <FulfillmentPanel />}
      {tab === "erp" && <ErpPanel />}
      {tab === "master" && <MasterPanel />}
    </main>
  );
}

function DashboardPanel() {
  const summary = useQuery({ queryKey: ["retail", "dashboard"], queryFn: () => retailApi.dashboard() });
  if (summary.isLoading) return <p>加载中…</p>;
  if (summary.isError) return <p className="retail-error">{retailErrorMessage(summary.error)}</p>;
  if (!summary.data) return <p>加载中…</p>;
  const data: DashboardSummary = summary.data;
  return (
    <>
      <div className="retail-grid">
        <Stat label="订单总数" value={data.orderTotal} />
        <Stat label="待发货" value={data.pendingShipment} />
        <Stat label="库存总量" value={data.stockOnHand} />
        <Stat label="可用库存" value={data.stockAvailable} />
      </div>
      <div className="retail-card" style={{ marginTop: 16 }}>
        <h3>按渠道</h3>
        <table className="retail-table"><thead><tr><th>渠道</th><th>订单数</th></tr></thead>
          <tbody>{data.byChannel.map((c) => <tr key={c.label}><td>{c.label}</td><td>{c.total}</td></tr>)}</tbody>
        </table>
      </div>
      <div className="retail-card">
        <h3>缺货提示</h3>
        {data.shortage.length === 0 ? <p className="retail-muted">暂无</p> : (
          <table className="retail-table"><thead><tr><th>节点</th><th>SKU</th><th>可用</th></tr></thead>
            <tbody>{data.shortage.map((s) => <tr key={`${s.nodeId}-${s.skuCode}`}><td>{s.nodeId}</td><td>{s.skuCode}</td><td>{s.available}</td></tr>)}</tbody>
          </table>
        )}
      </div>
    </>
  );
}

function Stat({ label, value }: { label: string; value: number }) {
  return <div className="retail-stat"><span className="retail-muted">{label}</span><strong>{value}</strong></div>;
}

function OrdersPanel() {
  const queryClient = useQueryClient();
  const orders = useQuery({ queryKey: ["retail", "orders"], queryFn: () => retailApi.orders() });
  const shops = useQuery({ queryKey: ["retail", "shops"], queryFn: () => retailApi.shops() });
  const [channel, setChannel] = useState("JD");
  const [shopId, setShopId] = useState("");
  const [externalSku, setExternalSku] = useState("");
  const [qty, setQty] = useState(1);
  const [duplicate, setDuplicate] = useState(false);
  const [message, setMessage] = useState("");

  const simulate = useMutation({
    mutationFn: () => retailApi.simulateOrder({
      channel, shopId, lines: [{ externalSku, qty }], duplicate,
    }),
    onSuccess: (res) => {
      setMessage(res.created ? "已创建订单" : "重复订单，返回已存在订单（幂等）");
      void queryClient.invalidateQueries({ queryKey: ["retail", "orders"] });
    },
    onError: (err) => setMessage(retailErrorMessage(err)),
  });
  const approve = useMutation({
    mutationFn: (id: string) => retailApi.approveOrder(id),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: ["retail", "orders"] }),
    onError: (err) => setMessage(retailErrorMessage(err)),
  });
  const cancel = useMutation({
    mutationFn: (id: string) => retailApi.cancelOrder(id),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: ["retail", "orders"] }),
    onError: (err) => setMessage(retailErrorMessage(err)),
  });

  return (
    <>
      <div className="retail-card">
        <h3>模拟下单</h3>
        <div className="retail-row">
          <select value={channel} onChange={(e) => setChannel(e.target.value)}>
            <option value="JD">京东</option><option value="TMALL">天猫</option><option value="DOUYIN">抖音</option>
          </select>
          <select value={shopId} onChange={(e) => setShopId(e.target.value)}>
            <option value="">选择网店</option>
            {(shops.data ?? []).map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
          <input placeholder="外部 SKU" value={externalSku} onChange={(e) => setExternalSku(e.target.value)} />
          <input type="number" min={1} value={qty} onChange={(e) => setQty(Number(e.target.value))} style={{ width: 80 }} />
          <label><input type="checkbox" checked={duplicate} onChange={(e) => setDuplicate(e.target.checked)} /> 重复提交</label>
          <button type="button" className="retail-tab active" disabled={!shopId || !externalSku}
            onClick={() => simulate.mutate()}>提交订单</button>
        </div>
        {message && <p className="retail-muted">{message}</p>}
      </div>
      <div className="retail-card">
        <h3>订单列表</h3>
        {orders.isError && <p className="retail-error">{retailErrorMessage(orders.error)}</p>}
        <table className="retail-table">
          <thead><tr><th>外部单号</th><th>渠道</th><th>状态</th><th>买家</th><th>行</th><th>操作</th></tr></thead>
          <tbody>
            {(orders.data?.items ?? []).map((o: Order) => (
              <tr key={o.id}>
                <td>{o.externalOrderNo}</td><td>{o.channel}</td><td>{o.status}</td><td>{o.buyerName ?? "-"}</td>
                <td>{o.lines.map((l) => `${l.externalSku}×${l.qty}`).join(", ")}</td>
                <td className="retail-actions">
                  {o.status === "PENDING_REVIEW" && (
                    <button type="button" onClick={() => approve.mutate(o.id)}>审核</button>
                  )}
                  {(o.status === "PENDING_REVIEW" || o.status === "ALLOCATED") && (
                    <button type="button" onClick={() => cancel.mutate(o.id)}>取消</button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}

function InventoryPanel() {
  const queryClient = useQueryClient();
  const balances = useQuery({ queryKey: ["retail", "balances"], queryFn: () => retailApi.balances() });
  const ledger = useQuery({ queryKey: ["retail", "ledger"], queryFn: () => retailApi.ledger() });
  const nodes = useQuery({ queryKey: ["retail", "nodes"], queryFn: () => retailApi.nodes() });
  const [nodeId, setNodeId] = useState("");
  const [skuCode, setSkuCode] = useState("");
  const [qty, setQty] = useState(10);
  const [error, setError] = useState("");

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ["retail", "balances"] });
    void queryClient.invalidateQueries({ queryKey: ["retail", "ledger"] });
  };
  const inbound = useMutation({
    mutationFn: () => retailApi.inbound({ nodeId, skuCode, qty }),
    onSuccess: () => { setError(""); refresh(); },
    onError: (err) => setError(retailErrorMessage(err)),
  });
  const adjust = useMutation({
    mutationFn: () => retailApi.adjust({ nodeId, skuCode, qtyDelta: qty, remark: "盘点" }),
    onSuccess: () => { setError(""); refresh(); },
    onError: (err) => setError(retailErrorMessage(err)),
  });

  return (
    <>
      <div className="retail-card">
        <h3>库存操作</h3>
        <div className="retail-row">
          <select value={nodeId} onChange={(e) => setNodeId(e.target.value)}>
            <option value="">选择节点</option>
            {(nodes.data ?? []).map((n) => <option key={n.id} value={n.id}>{n.name}</option>)}
          </select>
          <input placeholder="SKU" value={skuCode} onChange={(e) => setSkuCode(e.target.value)} />
          <input type="number" value={qty} onChange={(e) => setQty(Number(e.target.value))} style={{ width: 80 }} />
          <button type="button" disabled={!nodeId || !skuCode} onClick={() => inbound.mutate()}>入库</button>
          <button type="button" disabled={!nodeId || !skuCode} onClick={() => adjust.mutate()}>调整</button>
        </div>
        {error && <p className="retail-error">{error}</p>}
      </div>
      <div className="retail-card">
        <h3>库存余额</h3>
        <table className="retail-table">
          <thead><tr><th>节点</th><th>SKU</th><th>现有</th><th>锁定</th><th>可用</th></tr></thead>
          <tbody>{(balances.data?.items ?? []).map((b) => (
            <tr key={b.id}><td>{b.nodeId}</td><td>{b.skuCode}</td><td>{b.onHand}</td><td>{b.reserved}</td><td>{b.available}</td></tr>
          ))}</tbody>
        </table>
      </div>
      <div className="retail-card">
        <h3>库存流水</h3>
        <table className="retail-table">
          <thead><tr><th>时间</th><th>节点</th><th>SKU</th><th>类型</th><th>变化</th><th>操作人</th></tr></thead>
          <tbody>{(ledger.data?.items ?? []).map((l) => (
            <tr key={l.id}><td>{l.occurredAt}</td><td>{l.nodeId}</td><td>{l.skuCode}</td><td>{l.bizType}</td><td>{l.qtyDelta}</td><td>{l.operatorId}</td></tr>
          ))}</tbody>
        </table>
      </div>
    </>
  );
}

function FulfillmentPanel() {
  const queryClient = useQueryClient();
  const outbounds = useQuery({ queryKey: ["retail", "outbounds"], queryFn: () => retailApi.outbounds() });
  const deliveries = useQuery({ queryKey: ["retail", "deliveries"], queryFn: () => retailApi.deliveries() });
  const [error, setError] = useState("");
  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ["retail", "outbounds"] });
    void queryClient.invalidateQueries({ queryKey: ["retail", "deliveries"] });
  };
  const advanceOutbound = useMutation({
    mutationFn: ({ id, action }: { id: string; action: string }) => retailApi.advanceOutbound(id, action),
    onSuccess: refresh, onError: (err) => setError(retailErrorMessage(err)),
  });
  const advanceDelivery = useMutation({
    mutationFn: ({ id, action }: { id: string; action: string }) => retailApi.advanceDelivery(id, action),
    onSuccess: refresh, onError: (err) => setError(retailErrorMessage(err)),
  });
  const nextOutboundAction = (o: Outbound) =>
    o.status === "CREATED" ? "PICK" : o.status === "PICKING" ? "PACK" : o.status === "PACKED" ? "SHIP" : "";
  const nextDeliveryAction = (d: Delivery) =>
    d.status === "PENDING_APPOINTMENT" ? "APPOINT"
      : d.status === "APPOINTED" || d.status === "EXCEPTION" ? "DELIVER"
      : d.status === "DELIVERING" ? "INSTALL" : d.status === "INSTALLING" ? "SIGN" : "";

  return (
    <>
      {error && <p className="retail-error">{error}</p>}
      <div className="retail-card">
        <h3>出库任务</h3>
        <table className="retail-table">
          <thead><tr><th>出库单</th><th>订单</th><th>节点</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>{(outbounds.data?.items ?? []).map((o) => (
            <tr key={o.id}><td>{o.outboundNo}</td><td>{o.orderId}</td><td>{o.nodeId}</td><td>{o.status}</td>
              <td>{nextOutboundAction(o) && (
                <button type="button" onClick={() => advanceOutbound.mutate({ id: o.id, action: nextOutboundAction(o) })}>
                  {nextOutboundAction(o)}
                </button>
              )}</td></tr>
          ))}</tbody>
        </table>
      </div>
      <div className="retail-card">
        <h3>配送安装</h3>
        <table className="retail-table">
          <thead><tr><th>配送单</th><th>出库单</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>{(deliveries.data?.items ?? []).map((d) => (
            <tr key={d.id}><td>{d.id}</td><td>{d.outboundId}</td><td>{d.status}</td>
              <td>{nextDeliveryAction(d) && (
                <button type="button" onClick={() => advanceDelivery.mutate({ id: d.id, action: nextDeliveryAction(d) })}>
                  {nextDeliveryAction(d)}
                </button>
              )}</td></tr>
          ))}</tbody>
        </table>
      </div>
    </>
  );
}

function ErpPanel() {
  const queryClient = useQueryClient();
  const outbox = useQuery({ queryKey: ["retail", "outbox"], queryFn: () => retailApi.outbox() });
  const receipts = useQuery({ queryKey: ["retail", "receipts"], queryFn: () => retailApi.receipts() });
  const [message, setMessage] = useState("");
  const failNext = useMutation({
    mutationFn: () => retailApi.failNext(1),
    onSuccess: (res) => setMessage(`已注入失败，剩余 ${res.failuresRemaining}`),
    onError: (err) => setMessage(retailErrorMessage(err)),
  });
  const sync = useMutation({
    mutationFn: () => retailApi.syncProducts(),
    onSuccess: (res) => setMessage(`同步完成：共 ${res.synced}，新增 ${res.created}，更新 ${res.updated}`),
    onError: (err) => setMessage(retailErrorMessage(err)),
  });
  return (
    <>
      <div className="retail-card">
        <div className="retail-row">
          <button type="button" onClick={() => sync.mutate()}>同步 ERP 商品</button>
          <button type="button" onClick={() => failNext.mutate()}>注入下一次投递失败</button>
          <button type="button" onClick={() => {
            void queryClient.invalidateQueries({ queryKey: ["retail", "outbox"] });
            void queryClient.invalidateQueries({ queryKey: ["retail", "receipts"] });
          }}>刷新</button>
          {message && <span className="retail-muted">{message}</span>}
        </div>
      </div>
      <div className="retail-card">
        <h3>Outbox</h3>
        <table className="retail-table">
          <thead><tr><th>事件</th><th>聚合</th><th>状态</th><th>重试</th><th>错误</th></tr></thead>
          <tbody>{(outbox.data?.items ?? []).map((o) => (
            <tr key={o.id}><td>{o.eventType}</td><td>{o.aggregateType}:{o.aggregateId}</td><td>{o.status}</td><td>{o.retryCount}</td><td>{o.lastError ?? "-"}</td></tr>
          ))}</tbody>
        </table>
      </div>
      <div className="retail-card">
        <h3>ERP 回执</h3>
        <table className="retail-table">
          <thead><tr><th>时间</th><th>事件</th><th>聚合</th></tr></thead>
          <tbody>{(receipts.data?.items ?? []).map((r) => (
            <tr key={r.id}><td>{r.receivedAt}</td><td>{r.eventType}</td><td>{r.aggregateType}:{r.aggregateId}</td></tr>
          ))}</tbody>
        </table>
      </div>
    </>
  );
}

function MasterPanel() {
  const dealers = useQuery({ queryKey: ["retail", "dealers"], queryFn: () => retailApi.dealers() });
  const nodes = useQuery({ queryKey: ["retail", "nodes"], queryFn: () => retailApi.nodes() });
  const shops = useQuery({ queryKey: ["retail", "shops"], queryFn: () => retailApi.shops() });
  const mappings = useQuery({ queryKey: ["retail", "mappings"], queryFn: () => retailApi.mappings() });
  const localProducts = useQuery({ queryKey: ["retail", "localProducts"], queryFn: () => retailApi.localProducts() });
  return (
    <>
      <div className="retail-card">
        <h3>经销商</h3>
        <table className="retail-table"><thead><tr><th>编码</th><th>名称</th><th>区域</th><th>状态</th></tr></thead>
          <tbody>{(dealers.data ?? []).map((d) => <tr key={d.id}><td>{d.code}</td><td>{d.name}</td><td>{d.region}</td><td>{d.status}</td></tr>)}</tbody>
        </table>
      </div>
      <div className="retail-card">
        <h3>库存节点</h3>
        <table className="retail-table"><thead><tr><th>类型</th><th>编码</th><th>名称</th><th>区域</th><th>状态</th></tr></thead>
          <tbody>{(nodes.data ?? []).map((n) => <tr key={n.id}><td>{n.nodeType}</td><td>{n.code}</td><td>{n.name}</td><td>{n.region}</td><td>{n.status}</td></tr>)}</tbody>
        </table>
      </div>
      <div className="retail-card">
        <h3>网店</h3>
        <table className="retail-table"><thead><tr><th>渠道</th><th>店铺</th><th>外部ID</th><th>授权</th></tr></thead>
          <tbody>{(shops.data ?? []).map((s) => <tr key={s.id}><td>{s.channel}</td><td>{s.name}</td><td>{s.externalShopId}</td><td>{s.authStatus}</td></tr>)}</tbody>
        </table>
      </div>
      <div className="retail-card">
        <h3>SKU 映射</h3>
        <table className="retail-table"><thead><tr><th>渠道</th><th>外部 SKU</th><th>ERP SKU</th><th>状态</th></tr></thead>
          <tbody>{(mappings.data ?? []).map((m) => <tr key={m.id}><td>{m.channel}</td><td>{m.externalSku}</td><td>{m.erpSkuCode}</td><td>{m.status}</td></tr>)}</tbody>
        </table>
      </div>
      <div className="retail-card">
        <h3>本地 ERP 商品</h3>
        <table className="retail-table"><thead><tr><th>ERP SKU</th><th>名称</th><th>规格</th><th>单位</th></tr></thead>
          <tbody>{(localProducts.data ?? []).map((p) => <tr key={p.id}><td>{p.erpSkuCode}</td><td>{p.name}</td><td>{p.spec ?? "-"}</td><td>{p.unit}</td></tr>)}</tbody>
        </table>
      </div>
    </>
  );
}
