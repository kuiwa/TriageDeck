import { useEffect, useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { investApi, investErrorMessage, type HoldingView, type InstrumentView, type TradeView } from "../api";
import { SymbolSearch } from "../components/SymbolSearch";
import { fmtNum, fmtPct, fmtTime, sideLabel, toneClass } from "../util";

interface Props {
  onOpenSymbol: (symbol: string) => void;
}

type SortKey =
  | "default"
  | "name"
  | "price"
  | "quantity"
  | "avgCost"
  | "marketValue"
  | "pnl"
  | "pnlPct"
  | "realizedPnl"
  | "totalPnl"
  | "totalPnlPct"
  | "dayPnl"
  | "weightPct";

const SORT_OPTIONS: { key: SortKey; label: string; numeric: boolean }[] = [
  { key: "default", label: "默认", numeric: false },
  { key: "name", label: "名称", numeric: false },
  { key: "price", label: "现价", numeric: true },
  { key: "quantity", label: "持仓", numeric: true },
  { key: "avgCost", label: "成本", numeric: true },
  { key: "marketValue", label: "市值", numeric: true },
  { key: "pnl", label: "浮动盈亏", numeric: true },
  { key: "pnlPct", label: "浮动盈亏%", numeric: true },
  { key: "realizedPnl", label: "已实现", numeric: true },
  { key: "totalPnl", label: "总盈亏", numeric: true },
  { key: "totalPnlPct", label: "总盈亏%", numeric: true },
  { key: "dayPnl", label: "今日盈亏", numeric: true },
  { key: "weightPct", label: "仓位", numeric: true },
];

function totalPnlOf(holding: HoldingView): number {
  return holding.pnl + holding.realizedPnl;
}

function totalPnlPctOf(holding: HoldingView): number {
  return holding.costValue > 0 ? (totalPnlOf(holding) / holding.costValue) * 100 : 0;
}

function sortKeyValue(holding: HoldingView, key: SortKey): number | string {
  switch (key) {
    case "name": return holding.name;
    case "price": return holding.price;
    case "quantity": return holding.quantity;
    case "avgCost": return holding.avgCost;
    case "marketValue": return holding.marketValue;
    case "pnl": return holding.pnl;
    case "pnlPct": return holding.pnlPct;
    case "realizedPnl": return holding.realizedPnl;
    case "totalPnl": return totalPnlOf(holding);
    case "totalPnlPct": return totalPnlPctOf(holding);
    case "dayPnl": return holding.dayPnl;
    case "weightPct": return holding.weightPct;
    default: return 0;
  }
}

export function PortfolioPage({ onOpenSymbol }: Props) {
  const queryClient = useQueryClient();
  const [message, setMessage] = useState("");
  const [tradeModal, setTradeModal] = useState<{ symbol: string; side: "BUY" | "SELL" } | null>(null);
  const [dividendModal, setDividendModal] = useState<{ symbol: string; name: string; quantity: number } | null>(null);
  const [sortKey, setSortKey] = useState<SortKey>("default");
  const [sortDir, setSortDir] = useState<"asc" | "desc">("desc");

  const portfolio = useQuery({ queryKey: ["invest", "portfolio"], queryFn: () => investApi.portfolio(), refetchInterval: 15000 });

  const summary = portfolio.data;
  const sortedPositions = (() => {
    const list = [...(summary?.positions ?? [])];
    if (sortKey === "default") return list;
    const option = SORT_OPTIONS.find((item) => item.key === sortKey);
    const direction = sortDir === "asc" ? 1 : -1;
    return list.sort((left, right) => {
      if (option && option.numeric) {
        return ((sortKeyValue(left, sortKey) as number) - (sortKeyValue(right, sortKey) as number)) * direction;
      }
      return String(sortKeyValue(left, sortKey)).localeCompare(String(sortKeyValue(right, sortKey)), "zh-CN") * direction;
    });
  })();
  const changeSort = (key: SortKey) => {
    if (key === "default") {
      setSortKey("default");
      setSortDir("desc");
      return;
    }
    if (sortKey === key) {
      setSortDir((dir) => (dir === "asc" ? "desc" : "asc"));
    } else {
      const option = SORT_OPTIONS.find((item) => item.key === key);
      setSortKey(key);
      setSortDir(option && !option.numeric ? "asc" : "desc");
    }
  };

  const totalPnlAll = (summary?.totalPnl ?? 0) + (summary?.realizedPnl ?? 0);
  const totalPnlAllPct = summary && summary.totalCostValue > 0
    ? (totalPnlAll / summary.totalCostValue) * 100 : 0;
  return (
    <div className="inv-page">
      <section className="inv-kpi-grid">
        <div className="inv-kpi-card inv-kpi-primary">
          <span className="inv-kpi-label">总市值</span>
          <strong className="inv-kpi-value">{fmtNum(summary?.totalMarketValue)}</strong>
          <span className="inv-kpi-sub">持有 {(summary?.positions ?? []).length} 只</span>
        </div>
        <div className="inv-kpi-card">
          <span className="inv-kpi-label">总盈亏（含已实现）</span>
          <strong className={`inv-kpi-value ${toneClass(totalPnlAll)}`}>{fmtNum(totalPnlAll)}</strong>
          <span className={`inv-kpi-sub ${toneClass(totalPnlAllPct)}`}>{fmtPct(totalPnlAllPct)} · 浮动 {fmtNum(summary?.totalPnl)} / 已实现 {fmtNum(summary?.realizedPnl)}</span>
        </div>
        <div className="inv-kpi-card">
          <span className="inv-kpi-label">今日盈亏</span>
          <strong className={`inv-kpi-value ${toneClass(summary?.dayPnl ?? 0)}`}>{fmtNum(summary?.dayPnl)}</strong>
          <span className="inv-kpi-sub">已实现 {fmtNum(summary?.realizedPnl)}</span>
        </div>
        <button type="button" className="inv-kpi-card inv-kpi-click inv-kpi-accent" onClick={() => setTradeModal({ symbol: "", side: "BUY" })}>
          <span className="inv-kpi-label">快捷操作</span>
          <strong className="inv-kpi-value">＋ 添加交易</strong>
          <span className="inv-kpi-sub">买入 / 卖出 / 调整</span>
        </button>
      </section>

      {portfolio.isError && <p className="inv-error">{investErrorMessage(portfolio.error)}</p>}
      {message && <p className="inv-hint">{message}</p>}

      <section className="inv-card">
        <div className="inv-card-head">
          <div><h2>当前持仓</h2><p className="inv-muted inv-small">按任意列排序；点击“交易流水”展开该标的流水记录</p></div>
        </div>
        {(summary?.positions ?? []).length > 1 && (
          <div className="inv-sort-bar" role="group" aria-label="持仓排序">
            <span className="inv-muted inv-small">排序</span>
            {SORT_OPTIONS.map((option) => (
              <button
                key={option.key}
                type="button"
                className={`inv-sort-chip${sortKey === option.key ? " active" : ""}`}
                title={option.numeric ? "点击切换升序/降序" : "点击切换名称顺序"}
                onClick={() => changeSort(option.key)}
              >
                {option.label}
                {sortKey === option.key && option.key !== "default" && (
                  <span className="inv-sort-dir">{sortDir === "asc" ? "↑" : "↓"}</span>
                )}
              </button>
            ))}
          </div>
        )}
        {(summary?.positions ?? []).length === 0 && <div className="inv-empty">暂无持仓，点击右上“添加交易”记录第一笔买入。</div>}
        <div className="inv-holdings">
          {sortedPositions.map((holding) => (
            <HoldingRow
              key={holding.symbol}
              holding={holding}
              onOpenSymbol={onOpenSymbol}
              onTrade={(side) => setTradeModal({ symbol: holding.symbol, side })}
              onDividend={() => setDividendModal({ symbol: holding.symbol, name: holding.name, quantity: holding.quantity })}
              onMessage={setMessage}
            />
          ))}
        </div>
      </section>

      {dividendModal && (
        <DividendModal
          symbol={dividendModal.symbol}
          name={dividendModal.name}
          quantity={dividendModal.quantity}
          onClose={() => setDividendModal(null)}
          onDone={(text) => {
            setMessage(text);
            setDividendModal(null);
            void queryClient.invalidateQueries({ queryKey: ["invest", "portfolio"] });
            void queryClient.invalidateQueries({ queryKey: ["invest", "trades"] });
          }}
        />
      )}

      {tradeModal && (
        <TradeModal
          initialSymbol={tradeModal.symbol}
          initialSide={tradeModal.side}
          holdings={summary?.positions ?? []}
          onClose={() => setTradeModal(null)}
          onDone={(text) => {
            setMessage(text);
            setTradeModal(null);
            void queryClient.invalidateQueries({ queryKey: ["invest", "portfolio"] });
            void queryClient.invalidateQueries({ queryKey: ["invest", "trades"] });
          }}
        />
      )}
    </div>
  );
}

function HoldingRow({ holding, onOpenSymbol, onTrade, onDividend, onMessage }: {
  holding: HoldingView;
  onOpenSymbol: (symbol: string) => void;
  onTrade: (side: "BUY" | "SELL") => void;
  onDividend: () => void;
  onMessage: (message: string) => void;
}) {
  const queryClient = useQueryClient();
  const [expanded, setExpanded] = useState(false);

  const trades = useQuery({
    queryKey: ["invest", "trades", holding.symbol],
    queryFn: () => investApi.trades(holding.symbol),
    enabled: expanded,
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ["invest", "portfolio"] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "trades", holding.symbol] });
  };
  const reverse = useMutation({
    mutationFn: (id: string) => investApi.reverseTrade(id),
    onSuccess: () => { onMessage("已撤销，生成补偿流水"); refresh(); },
    onError: (err) => onMessage(investErrorMessage(err)),
  });
  const remove = useMutation({
    mutationFn: () => investApi.removePosition(holding.symbol),
    onSuccess: () => { onMessage(`已移除持仓 ${holding.symbol}（历史流水保留）`); refresh(); },
    onError: (err) => onMessage(investErrorMessage(err)),
  });

  return (
    <div className="inv-holding-card">
      <div className="inv-holding-top">
        <button type="button" className="inv-link inv-holding-name" onClick={() => onOpenSymbol(holding.symbol)}>
          <strong>{holding.name}</strong><span className="inv-symbol">{holding.symbol}</span>
        </button>
        <div className="inv-holding-price">
          <strong>{fmtNum(holding.price)}</strong>
          <span className={`inv-change-pill ${holding.dayPnl >= 0 ? "up" : "down"}`}>
            {holding.dayPnl >= 0 ? "+" : ""}{fmtNum(holding.dayPnl)}
          </span>
        </div>
      </div>
      <div className="inv-holding-metrics inv-holding-metrics-compact">
        <div><span>持仓</span><strong>{fmtNum(holding.quantity, 2)}</strong></div>
        <div><span>成本</span><strong>{fmtNum(holding.avgCost)}</strong></div>
        <div><span>市值</span><strong>{fmtNum(holding.marketValue)}</strong></div>
        <div><span>浮动盈亏</span><strong className={toneClass(holding.pnl)}>{fmtNum(holding.pnl)}</strong><small className={toneClass(holding.pnlPct)}>{fmtPct(holding.pnlPct)}</small></div>
        <div><span>已实现盈亏</span><strong className={toneClass(holding.realizedPnl)}>{fmtNum(holding.realizedPnl)}</strong></div>
        <div><span>总盈亏</span><strong className={toneClass(holding.pnl + holding.realizedPnl)}>{fmtNum(holding.pnl + holding.realizedPnl)}</strong><small className={toneClass(holding.pnl + holding.realizedPnl)}>{fmtPct(holding.costValue > 0 ? ((holding.pnl + holding.realizedPnl) / holding.costValue) * 100 : 0)}</small></div>
        <div><span>仓位</span><strong>{fmtNum(holding.weightPct, 1)}%</strong></div>
      </div>
      <div className="inv-holding-actions">
        <div className="inv-action-group">
          <button type="button" className="inv-btn inv-btn-buy inv-btn-sm" onClick={() => onTrade("BUY")}>买入</button>
          <button type="button" className="inv-btn inv-btn-sell inv-btn-sm" onClick={() => onTrade("SELL")}>卖出</button>
          <button type="button" className="inv-btn inv-btn-dividend inv-btn-sm" onClick={onDividend}>分红</button>
          <button type="button" className="inv-btn inv-btn-ghost inv-btn-sm" onClick={() => setExpanded((value) => !value)}>
            {expanded ? "收起流水" : "交易流水"}
          </button>
          <button type="button" className="inv-btn inv-btn-ghost inv-btn-sm" disabled={remove.isPending}
            onClick={() => { if (window.confirm(`确认移除持仓 ${holding.symbol}？将生成清仓流水并保留历史。`)) remove.mutate(); }}>移除</button>
        </div>
      </div>
      {expanded && (
        <div className="inv-holding-ledger">
          {trades.isError && <p className="inv-error">{investErrorMessage(trades.error)}</p>}
          {(trades.data ?? []).map((trade: TradeView) => (
            <div key={trade.id} className="inv-trade-row">
              <span className={`inv-side inv-side-${trade.side.toLowerCase()}`}>{sideLabel(trade.side)}</span>
              <div className="inv-trade-main">
                <span className="inv-trade-line">
                  {fmtTime(trade.tradedAt)} · 数量 {fmtNum(trade.quantity, 2)} · 价格 {fmtNum(trade.price)}
                  {trade.fee > 0 ? ` · 费用 ${fmtNum(trade.fee)}` : ""}
                  {trade.reversesTradeId ? " · 撤销补偿" : ""}
                  {trade.note ? ` · ${trade.note}` : ""}
                </span>
              </div>
              {trade.reversed ? (
                <span className="inv-tag">已撤销</span>
              ) : (
                <button type="button" className="inv-btn inv-btn-ghost inv-btn-sm" onClick={() => reverse.mutate(trade.id)}>撤销</button>
              )}
            </div>
          ))}
          {trades.isLoading && <div className="inv-empty inv-empty-sm">加载流水…</div>}
          {!trades.isLoading && (trades.data ?? []).length === 0 && <div className="inv-empty inv-empty-sm">暂无流水</div>}
        </div>
      )}
    </div>
  );
}

function DividendModal({ symbol, name, quantity, onClose, onDone }: {
  symbol: string;
  name: string;
  quantity: number;
  onClose: () => void;
  onDone: (message: string) => void;
}) {
  const [amount, setAmount] = useState("");
  const [tradedDate, setTradedDate] = useState(() => new Date().toLocaleDateString("sv-SE"));
  const [note, setNote] = useState("");
  const [error, setError] = useState("");

  const toTradedAt = (): string | undefined => {
    if (!tradedDate) return undefined;
    const today = new Date().toLocaleDateString("sv-SE");
    const time = tradedDate === today ? new Date().toTimeString().slice(0, 8) : "15:00:00";
    const parsed = new Date(`${tradedDate}T${time}`);
    return Number.isNaN(parsed.getTime()) ? undefined : parsed.toISOString();
  };
  const submit = useMutation({
    mutationFn: () => investApi.addDividend({
      symbol, amount: Number(amount), tradedAt: toTradedAt(), note,
    }),
    onSuccess: (result) => onDone(`已记录 ${result.symbol} 分红 ${fmtNum(Number(amount))} 元`),
    onError: (err) => setError(investErrorMessage(err)),
  });

  return (
    <div className="inv-modal-backdrop" onClick={onClose}>
      <div className="inv-modal" onClick={(event) => event.stopPropagation()}>
        <div className="inv-modal-head">
          <h2>记录分红</h2>
          <button type="button" className="inv-icon-btn" onClick={onClose}>×</button>
        </div>
        <p className="inv-muted inv-small">
          {name}（{symbol}）当前持仓 {fmtNum(quantity, 2)} 份。分红金额计入已实现盈亏，不改变持仓数量与成本价。
        </p>
        <div className="inv-form-grid">
          <label>分红总金额（元）
            <input className="inv-input" type="number" min="0" step="0.01" value={amount}
              autoFocus placeholder="如 50.00" onChange={(event) => setAmount(event.target.value)} />
          </label>
          <label>分红日期
            <input className="inv-input" type="date" value={tradedDate}
              max={new Date().toLocaleDateString("sv-SE")} onChange={(event) => setTradedDate(event.target.value)} />
          </label>
          <label className="inv-span-2">备注
            <input className="inv-input" value={note} placeholder="如 2025 年度现金分红"
              onChange={(event) => setNote(event.target.value)} />
          </label>
        </div>
        {error && <p className="inv-error">{error}</p>}
        <div className="inv-modal-foot">
          <button type="button" className="inv-btn inv-btn-ghost" onClick={onClose}>取消</button>
          <button type="button" className="inv-btn inv-btn-primary" disabled={submit.isPending || !amount || Number(amount) <= 0}
            onClick={() => submit.mutate()}>{submit.isPending ? "提交中…" : "确认"}</button>
        </div>
      </div>
    </div>
  );
}

interface TradeDraft {
  symbol: string;
  side: "BUY" | "SELL";
  quantity: string;
  price: string;
  fee: string;
  note: string;
  tradedDate: string;
}

const TRADE_DRAFT_KEY = "invest.trade.draft.v1";

function readTradeDraft(): TradeDraft | null {
  try {
    const raw = window.localStorage.getItem(TRADE_DRAFT_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<TradeDraft>;
    if (!parsed || typeof parsed !== "object") return null;
    return {
      symbol: typeof parsed.symbol === "string" ? parsed.symbol : "",
      side: parsed.side === "SELL" ? "SELL" : "BUY",
      quantity: typeof parsed.quantity === "string" ? parsed.quantity : "",
      price: typeof parsed.price === "string" ? parsed.price : "",
      fee: typeof parsed.fee === "string" ? parsed.fee : "0",
      note: typeof parsed.note === "string" ? parsed.note : "",
      tradedDate: typeof parsed.tradedDate === "string" && parsed.tradedDate
        ? parsed.tradedDate : new Date().toLocaleDateString("sv-SE"),
    };
  } catch {
    return null;
  }
}

function saveTradeDraft(draft: TradeDraft): void {
  try {
    window.localStorage.setItem(TRADE_DRAFT_KEY, JSON.stringify(draft));
  } catch {
    // 本地存储不可用时忽略
  }
}

function clearTradeDraft(): void {
  try {
    window.localStorage.removeItem(TRADE_DRAFT_KEY);
  } catch {
    // ignore
  }
}

function TradeModal({ initialSymbol, initialSide, holdings, onClose, onDone }: {
  initialSymbol: string;
  initialSide: "BUY" | "SELL";
  holdings: HoldingView[];
  onClose: () => void;
  onDone: (message: string) => void;
}) {
  const [draftRestored] = useState<TradeDraft | null>(() => {
    const draft = readTradeDraft();
    if (!draft) return null;
    if (!initialSymbol) return draft;
    if (!draft.symbol) return null;
    return draft.symbol === initialSymbol || draft.symbol.endsWith(initialSymbol)
      || initialSymbol.endsWith(draft.symbol) ? draft : null;
  });
  const [symbol, setSymbol] = useState(() => {
    if (initialSymbol) return initialSymbol;
    return draftRestored?.symbol ?? "";
  });
  const [side, setSide] = useState<"BUY" | "SELL">(() => {
    if (initialSymbol && initialSide) return initialSide;
    return draftRestored?.side ?? initialSide;
  });
  const [quantity, setQuantity] = useState(() => draftRestored?.quantity ?? "");
  const [price, setPrice] = useState(() => draftRestored?.price ?? "");
  const [fee, setFee] = useState(() => draftRestored?.fee ?? "0");
  const [note, setNote] = useState(() => draftRestored?.note ?? "");
  const [tradedDate, setTradedDate] = useState(() => draftRestored?.tradedDate
    ?? new Date().toLocaleDateString("sv-SE"));
  const [error, setError] = useState("");
  const hydrated = useRef(false);

  useEffect(() => {
    if (!hydrated.current) {
      hydrated.current = true;
      return;
    }
    saveTradeDraft({ symbol, side, quantity, price, fee, note, tradedDate });
  }, [symbol, side, quantity, price, fee, note, tradedDate]);

  const watchlist = useQuery({ queryKey: ["invest", "watchlist"], queryFn: () => investApi.watchlist() });
  const localOptions: InstrumentView[] = (() => {
    const merged = new Map<string, InstrumentView>();
    for (const item of holdings) {
      merged.set(item.symbol, { symbol: item.symbol, name: item.name, type: "STOCK", exchange: "" });
    }
    for (const item of watchlist.data ?? []) {
      if (!merged.has(item.symbol)) {
        merged.set(item.symbol, { symbol: item.symbol, name: item.name, type: item.type, exchange: "" });
      }
    }
    return [...merged.values()];
  })();

  const quote = useQuery({
    queryKey: ["invest", "quote", symbol],
    queryFn: () => investApi.quotes([symbol]),
    enabled: symbol.trim().length >= 6,
  });
  const latestPrice = quote.data?.[0]?.price;
  const holding = holdings.find((item) => item.symbol === symbol.trim() || item.symbol.endsWith(symbol.trim()));

  const lastSymbolRef = useRef(symbol);
  useEffect(() => {
    if (lastSymbolRef.current === symbol) return;
    lastSymbolRef.current = symbol;
    setPrice("");
  }, [symbol]);

  useEffect(() => {
    if (latestPrice && !price) setPrice(String(latestPrice));
  }, [latestPrice, price]);

  const toTradedAt = (): string | undefined => {
    if (!tradedDate) return undefined;
    const today = new Date().toLocaleDateString("sv-SE");
    const time = tradedDate === today
      ? new Date().toTimeString().slice(0, 8)
      : "15:00:00";
    const parsed = new Date(`${tradedDate}T${time}`);
    return Number.isNaN(parsed.getTime()) ? undefined : parsed.toISOString();
  };

  const trade = useMutation({
    mutationFn: () => investApi.addTrade({
      symbol: symbol.trim(), side, quantity: Number(quantity), price: Number(price || 0),
      fee: Number(fee || 0), note, tradedAt: toTradedAt(),
    }),
    onSuccess: (result) => {
      clearTradeDraft();
      onDone(`${sideLabel(result.side)} ${result.symbol} ${fmtNum(result.quantity)} 股已记录`);
    },
    onError: (err) => setError(investErrorMessage(err)),
  });

  const fillRatio = (ratio: number) => {
    if (!holding) return;
    setQuantity(String(Math.floor(holding.quantity * ratio)));
  };

  return (
    <div className="inv-modal-backdrop" onClick={onClose}>
      <div className="inv-modal" onClick={(event) => event.stopPropagation()}>
        <div className="inv-modal-head">
          <h2>记录交易</h2>
          <button type="button" className="inv-icon-btn" onClick={onClose}>×</button>
        </div>
        <div className="inv-segment">
          <button type="button" className={side === "BUY" ? "active buy" : ""} onClick={() => setSide("BUY")}>买入</button>
          <button type="button" className={side === "SELL" ? "active sell" : ""} onClick={() => setSide("SELL")}>卖出</button>
        </div>
        <div className="inv-form-grid">
          <label>股票代码
            <SymbolSearch
              value={symbol}
              onChange={(next) => setSymbol(next)}
              onSelect={(item) => { setSymbol(item.symbol); setPrice(""); }}
              placeholder="从自选选择，或输入代码/名称搜索"
              actionLabel="选择"
              localOptions={localOptions}
              localLabel="我的自选 / 持仓"
            />
          </label>
          <label>数量
            <input className="inv-input" type="number" min="0" value={quantity} onChange={(event) => setQuantity(event.target.value)} />
          </label>
          <label>成交价
            <input className="inv-input" type="number" min="0" step="0.01" value={price} onChange={(event) => setPrice(event.target.value)} />
            {latestPrice && <small className="inv-muted">现价 {fmtNum(latestPrice)}</small>}
          </label>
          <label>{side === "SELL" ? "卖出" : "买入"}日期
            <input className="inv-input" type="date" value={tradedDate} max={new Date().toLocaleDateString("sv-SE")}
              onChange={(event) => setTradedDate(event.target.value)} />
          </label>
          <label>手续费<input className="inv-input" type="number" min="0" step="0.01" value={fee} onChange={(event) => setFee(event.target.value)} /></label>
          <label className="inv-span-2">备注<input className="inv-input" value={note} onChange={(event) => setNote(event.target.value)} /></label>
        </div>
        {side === "SELL" && holding && (
          <div className="inv-quick-row">
            <span className="inv-muted inv-small">可卖 {fmtNum(holding.quantity, 2)}</span>
            <button type="button" className="inv-chip" onClick={() => fillRatio(0.25)}>1/4</button>
            <button type="button" className="inv-chip" onClick={() => fillRatio(0.5)}>半仓</button>
            <button type="button" className="inv-chip" onClick={() => fillRatio(1)}>全部</button>
          </div>
        )}
        {side === "BUY" && holding && (
          <div className="inv-quick-row"><span className="inv-muted inv-small">当前持仓 {fmtNum(holding.quantity, 2)}，本次加仓</span></div>
        )}
        {draftRestored && (
          <p className="inv-hint">已恢复上次未提交的交易草稿（退出时会自动暂存，提交成功后清空）。</p>
        )}
        {error && <p className="inv-error">{error}</p>}
        <div className="inv-modal-foot">
          <button type="button" className="inv-btn inv-btn-ghost" onClick={onClose}>取消（保留草稿）</button>
          <button type="button" className="inv-btn inv-btn-primary" disabled={trade.isPending || !symbol.trim() || !quantity}
            onClick={() => trade.mutate()}>{trade.isPending ? "提交中…" : "确认"}</button>
        </div>
      </div>
    </div>
  );
}
