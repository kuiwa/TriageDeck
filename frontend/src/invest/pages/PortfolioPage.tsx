import { useEffect, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { investApi, investErrorMessage, type HoldingView, type TradeView } from "../api";
import { SymbolSearch } from "../components/SymbolSearch";
import { fmtNum, fmtPct, fmtTime, sideLabel, toneClass } from "../util";

interface Props {
  onOpenSymbol: (symbol: string) => void;
}

export function PortfolioPage({ onOpenSymbol }: Props) {
  const queryClient = useQueryClient();
  const [message, setMessage] = useState("");
  const [tradeModal, setTradeModal] = useState<{ symbol: string; side: "BUY" | "SELL" } | null>(null);

  const portfolio = useQuery({ queryKey: ["invest", "portfolio"], queryFn: () => investApi.portfolio(), refetchInterval: 15000 });
  const trades = useQuery({ queryKey: ["invest", "trades", "all"], queryFn: () => investApi.trades() });

  const reverse = useMutation({
    mutationFn: (id: string) => investApi.reverseTrade(id),
    onSuccess: () => {
      setMessage("已撤销，生成补偿流水");
      void queryClient.invalidateQueries({ queryKey: ["invest", "portfolio"] });
      void queryClient.invalidateQueries({ queryKey: ["invest", "trades"] });
    },
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  const summary = portfolio.data;
  return (
    <div className="inv-page">
      <section className="inv-kpi-grid">
        <div className="inv-kpi-card inv-kpi-primary">
          <span className="inv-kpi-label">总市值</span>
          <strong className="inv-kpi-value">{fmtNum(summary?.totalMarketValue)}</strong>
          <span className="inv-kpi-sub">持有 {(summary?.positions ?? []).length} 只</span>
        </div>
        <div className="inv-kpi-card">
          <span className="inv-kpi-label">浮动盈亏</span>
          <strong className={`inv-kpi-value ${toneClass(summary?.totalPnl ?? 0)}`}>{fmtNum(summary?.totalPnl)}</strong>
          <span className={`inv-kpi-sub ${toneClass(summary?.totalPnlPct ?? 0)}`}>{fmtPct(summary?.totalPnlPct)}</span>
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
          <div><h2>当前持仓</h2><p className="inv-muted inv-small">可直接修改数量（生成 ADJUST 流水），或买卖记录新流水</p></div>
        </div>
        {(summary?.positions ?? []).length === 0 && <div className="inv-empty">暂无持仓，点击右上“添加交易”记录第一笔买入。</div>}
        <div className="inv-holdings">
          {(summary?.positions ?? []).map((holding) => (
            <HoldingRow
              key={holding.symbol}
              holding={holding}
              onOpenSymbol={onOpenSymbol}
              onTrade={(side) => setTradeModal({ symbol: holding.symbol, side })}
              onMessage={setMessage}
            />
          ))}
        </div>
      </section>

      <section className="inv-card">
        <div className="inv-card-head"><h2>交易流水</h2><span className="inv-muted inv-small">账本只增不删，撤销生成反向补偿流水</span></div>
        {trades.isError && <p className="inv-error">{investErrorMessage(trades.error)}</p>}
        <div className="inv-trade-list">
          {(trades.data ?? []).map((trade: TradeView) => (
            <div key={trade.id} className="inv-trade-row">
              <span className={`inv-side inv-side-${trade.side.toLowerCase()}`}>{sideLabel(trade.side)}</span>
              <div className="inv-trade-main">
                <strong>{trade.symbol}</strong>
                <span className="inv-muted inv-small">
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
          {(trades.data ?? []).length === 0 && <div className="inv-empty inv-empty-sm">暂无流水</div>}
        </div>
      </section>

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

function HoldingRow({ holding, onOpenSymbol, onTrade, onMessage }: {
  holding: HoldingView;
  onOpenSymbol: (symbol: string) => void;
  onTrade: (side: "BUY" | "SELL") => void;
  onMessage: (message: string) => void;
}) {
  const queryClient = useQueryClient();
  const [target, setTarget] = useState(String(holding.quantity));

  useEffect(() => {
    setTarget(String(holding.quantity));
  }, [holding.quantity]);

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ["invest", "portfolio"] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "trades"] });
  };
  const adjust = useMutation({
    mutationFn: (targetQuantity: number) => investApi.adjustPosition({ symbol: holding.symbol, targetQuantity }),
    onSuccess: () => { onMessage(`已调整 ${holding.symbol} 持仓数量`); refresh(); },
    onError: (err) => onMessage(investErrorMessage(err)),
  });
  const remove = useMutation({
    mutationFn: () => investApi.removePosition(holding.symbol),
    onSuccess: () => { onMessage(`已移除持仓 ${holding.symbol}（历史流水保留）`); refresh(); },
    onError: (err) => onMessage(investErrorMessage(err)),
  });

  const saveTarget = () => {
    const next = Number(target);
    if (!Number.isFinite(next) || next < 0) {
      onMessage("请输入不小于 0 的数量");
      return;
    }
    adjust.mutate(next);
  };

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
      <div className="inv-holding-metrics">
        <div><span>持仓</span><strong>{fmtNum(holding.quantity, 2)}</strong></div>
        <div><span>成本</span><strong>{fmtNum(holding.avgCost)}</strong></div>
        <div><span>市值</span><strong>{fmtNum(holding.marketValue)}</strong></div>
        <div><span>浮盈亏</span><strong className={toneClass(holding.pnl)}>{fmtNum(holding.pnl)}</strong><small className={toneClass(holding.pnlPct)}>{fmtPct(holding.pnlPct)}</small></div>
        <div><span>仓位</span><strong>{fmtNum(holding.weightPct, 1)}%</strong></div>
      </div>
      <div className="inv-holding-actions">
        <div className="inv-stepper">
          <button type="button" className="inv-step-btn" onClick={() => adjust.mutate(Math.max(0, holding.quantity - 100))}>−100</button>
          <input className="inv-input inv-input-sm" value={target} onChange={(event) => setTarget(event.target.value)} aria-label="持仓数量" />
          <button type="button" className="inv-step-btn" onClick={() => adjust.mutate(holding.quantity + 100)}>+100</button>
          <button type="button" className="inv-btn inv-btn-sm" onClick={saveTarget}>保存数量</button>
        </div>
        <div className="inv-action-group">
          <button type="button" className="inv-btn inv-btn-buy inv-btn-sm" onClick={() => onTrade("BUY")}>买入</button>
          <button type="button" className="inv-btn inv-btn-sell inv-btn-sm" onClick={() => onTrade("SELL")}>卖出</button>
          <button type="button" className="inv-btn inv-btn-ghost inv-btn-sm" disabled={remove.isPending}
            onClick={() => { if (window.confirm(`确认移除持仓 ${holding.symbol}？将生成清仓流水并保留历史。`)) remove.mutate(); }}>移除</button>
        </div>
      </div>
    </div>
  );
}

function TradeModal({ initialSymbol, initialSide, holdings, onClose, onDone }: {
  initialSymbol: string;
  initialSide: "BUY" | "SELL";
  holdings: HoldingView[];
  onClose: () => void;
  onDone: (message: string) => void;
}) {
  const [symbol, setSymbol] = useState(initialSymbol);
  const [side, setSide] = useState<"BUY" | "SELL">(initialSide);
  const [quantity, setQuantity] = useState("");
  const [price, setPrice] = useState("");
  const [fee, setFee] = useState("0");
  const [note, setNote] = useState("");
  const [tradedDate, setTradedDate] = useState(() => new Date().toLocaleDateString("sv-SE"));
  const [error, setError] = useState("");

  const quote = useQuery({
    queryKey: ["invest", "quote", symbol],
    queryFn: () => investApi.quotes([symbol]),
    enabled: symbol.trim().length >= 6,
  });
  const latestPrice = quote.data?.[0]?.price;
  const holding = holdings.find((item) => item.symbol === symbol.trim() || item.symbol.endsWith(symbol.trim()));

  useEffect(() => {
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
    onSuccess: (result) => onDone(`${sideLabel(result.side)} ${result.symbol} ${fmtNum(result.quantity)} 股已记录`),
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
              onSelect={(item) => setSymbol(item.symbol)}
              placeholder="输入代码或名称，如 600519 / 00700 / 贵州茅台"
              actionLabel="选择"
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
        {error && <p className="inv-error">{error}</p>}
        <div className="inv-modal-foot">
          <button type="button" className="inv-btn inv-btn-ghost" onClick={onClose}>取消</button>
          <button type="button" className="inv-btn inv-btn-primary" disabled={trade.isPending || !symbol.trim() || !quantity}
            onClick={() => trade.mutate()}>{trade.isPending ? "提交中…" : "确认"}</button>
        </div>
      </div>
    </div>
  );
}
