import { useMemo, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { investApi, investErrorMessage } from "../api";
import { KLineChart, type ChartMarker } from "../components/KLineChart";
import { SymbolSearch } from "../components/SymbolSearch";
import { actionLabel, fmtNum, fmtPct, fmtTime, sideLabel, toneClass } from "../util";

interface Props {
  symbol: string;
  onSelectSymbol: (symbol: string) => void;
}

function dateAgo(days: number): string {
  const date = new Date(Date.now() - days * 86400000);
  return date.toISOString().slice(0, 10);
}

export function MarketPage({ symbol, onSelectSymbol }: Props) {
  const [input, setInput] = useState(symbol);
  const [period, setPeriod] = useState<"daily" | "minute1" | "minute5">("daily");

  const quote = useQuery({
    queryKey: ["invest", "quotes", symbol],
    queryFn: () => investApi.quotes([symbol]),
    enabled: !!symbol,
    refetchInterval: 10000,
  });
  const history = useQuery({
    queryKey: ["invest", "history", symbol, period],
    queryFn: () => {
      if (period === "daily") {
        return investApi.history(symbol, "daily", dateAgo(365), dateAgo(-1));
      }
      const from = new Date(Date.now() - 4 * 86400000).toISOString();
      return investApi.history(symbol, period, from);
    },
    enabled: !!symbol,
  });
  const trades = useQuery({ queryKey: ["invest", "trades", symbol], queryFn: () => investApi.trades(symbol) });
  const advices = useQuery({ queryKey: ["invest", "advice", symbol], queryFn: () => investApi.advice(symbol) });

  const markers = useMemo<ChartMarker[]>(() => {
    const result: ChartMarker[] = [];
    for (const trade of trades.data ?? []) {
      result.push({
        id: `trade-${trade.id}`,
        label: trade.side === "BUY" ? "B" : trade.side === "SELL" ? "S" : "调",
        time: trade.tradedAt,
        price: trade.price,
        tone: trade.side === "BUY" ? "buy" : trade.side === "SELL" ? "sell" : "adjust",
      });
    }
    for (const advice of advices.data ?? []) {
      if (advice.action === "HOLD" || advice.action === "WATCH") continue;
      result.push({
        id: `advice-${advice.id}`,
        label: advice.action === "BUY" ? "买" : advice.action === "SELL" ? "卖" : "避",
        time: advice.createdAt,
        price: advice.triggerPrice,
        tone: "advice",
      });
    }
    return result;
  }, [trades.data, advices.data]);

  const q = quote.data?.[0];
  return (
    <div className="inv-page">
      <section className="inv-card">
        <div className="inv-card-head inv-market-head">
          <div className="inv-symbol-search">
            <SymbolSearch
              value={input}
              onChange={setInput}
              onSelect={(item) => { setInput(item.symbol); onSelectSymbol(item.symbol); }}
              placeholder="输入代码或名称，如 sh000001 / 600519 / 00700 / 人工智能ETF"
              actionLabel="查看"
            />
            <button type="button" className="inv-btn inv-btn-primary" onClick={() => onSelectSymbol(input.trim())}>查看</button>
          </div>
          <div className="inv-segment inv-segment-sm">
            <button type="button" className={period === "daily" ? "active" : ""} onClick={() => setPeriod("daily")}>日 K</button>
            <button type="button" className={period === "minute1" ? "active" : ""} onClick={() => setPeriod("minute1")}>分时</button>
            <button type="button" className={period === "minute5" ? "active" : ""} onClick={() => setPeriod("minute5")}>5 分</button>
          </div>
        </div>

        {q && (
          <div className="inv-quote-banner">
            <div>
              <h2>{q.name} <span className="inv-symbol">{q.symbol}</span></h2>
              <div className={`inv-quote-price ${toneClass(q.changePct)}`}>
                {fmtNum(q.price)} <span>{fmtPct(q.changePct)}</span>
                <small>{q.change >= 0 ? "+" : ""}{fmtNum(q.change)}</small>
              </div>
            </div>
            <div className="inv-quote-stats">
              <div><span>今开</span><strong>{fmtNum(q.open)}</strong></div>
              <div><span>昨收</span><strong>{fmtNum(q.prevClose)}</strong></div>
              <div><span>最高</span><strong>{fmtNum(q.high)}</strong></div>
              <div><span>最低</span><strong>{fmtNum(q.low)}</strong></div>
              <div><span>成交额</span><strong>{fmtNum(q.amount / 100000000, 2)} 亿</strong></div>
              <div><span>行情时间</span><strong>{fmtTime(q.quoteTime)}</strong></div>
            </div>
            <div className="inv-quote-flags">
              <span className="inv-tag">来源 {q.source}</span>
              {q.stale && <span className="inv-tag inv-tag-warn">数据可能延迟</span>}
            </div>
          </div>
        )}

        {history.isError && <p className="inv-error">{investErrorMessage(history.error)}</p>}
        {history.isLoading ? <div className="inv-loading">加载历史行情…</div> : (
          <KLineChart bars={history.data?.bars ?? []} markers={markers} />
        )}
        <div className="inv-marker-legend">
          <span><i className="inv-legend-dot buy" />B 买入</span>
          <span><i className="inv-legend-dot sell" />S 卖出</span>
          <span><i className="inv-legend-dot adjust" />调 调整</span>
          <span><i className="inv-legend-dot advice" /><strong>{markers.filter((m) => m.tone === "advice").length}</strong> 处 AI 建议标记</span>
          <span className="inv-muted inv-small">K 线为前复权日线；分时保留 30 天</span>
        </div>
      </section>

      <div className="inv-two-col">
        <section className="inv-card">
          <div className="inv-card-head"><h2>我的交易点</h2></div>
          {(trades.data ?? []).slice(0, 8).map((trade) => (
            <div key={trade.id} className="inv-list-row">
              <span>
                <strong>{sideLabel(trade.side)} · {fmtNum(trade.quantity, 2)}</strong>
                <small>{fmtTime(trade.tradedAt)} · 价格 {fmtNum(trade.price)}</small>
              </span>
              <span className="inv-right"><small>{trade.reversed ? "已撤销" : trade.note || "--"}</small></span>
            </div>
          ))}
          {(trades.data ?? []).length === 0 && <div className="inv-empty inv-empty-sm">该标的暂无交易流水</div>}
        </section>
        <section className="inv-card">
          <div className="inv-card-head"><h2>AI 建议标记</h2></div>
          {(advices.data ?? []).slice(0, 8).map((advice) => (
            <div key={advice.id} className="inv-list-row">
              <span>
                <strong><span className={`inv-action inv-action-${advice.action.toLowerCase()}`}>{actionLabel(advice.action)}</span> {fmtTime(advice.createdAt)}</strong>
                <small>{advice.summary}</small>
              </span>
              <span className="inv-right"><small>置信 {fmtNum(advice.confidence, 2)}</small></span>
            </div>
          ))}
          {(advices.data ?? []).length === 0 && <div className="inv-empty inv-empty-sm">该标的暂无 AI 建议</div>}
        </section>
      </div>
    </div>
  );
}
