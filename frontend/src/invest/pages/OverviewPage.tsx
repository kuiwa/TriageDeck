import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { investApi, investErrorMessage } from "../api";
import type { TabKey } from "../InvestApp";
import { SymbolSearch } from "../components/SymbolSearch";
import { actionLabel, fmtNum, fmtPct, fmtTime, toneClass } from "../util";

interface Props {
  onOpenSymbol: (symbol: string) => void;
  onNavigate: (tab: TabKey) => void;
}

export function OverviewPage({ onOpenSymbol, onNavigate }: Props) {
  const queryClient = useQueryClient();
  const [message, setMessage] = useState("");

  const portfolio = useQuery({ queryKey: ["invest", "portfolio"], queryFn: () => investApi.portfolio(), refetchInterval: 15000 });
  const watchlist = useQuery({ queryKey: ["invest", "watchlist"], queryFn: () => investApi.watchlist(), refetchInterval: 15000 });
  const advice = useQuery({ queryKey: ["invest", "advice", "recent"], queryFn: () => investApi.advice(), refetchInterval: 30000 });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ["invest", "watchlist"] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "portfolio"] });
  };
  const addWatch = useMutation({
    mutationFn: (payload: { symbol: string; name?: string; type?: string }) =>
      investApi.addWatch(payload.symbol, payload.name, payload.type),
    onSuccess: () => { setMessage("已添加到自选"); invalidate(); },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const removeWatch = useMutation({
    mutationFn: (id: string) => investApi.deleteWatch(id),
    onSuccess: () => { setMessage("已移除自选"); invalidate(); },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const syncHistory = useMutation({
    mutationFn: (symbol: string) => investApi.syncHistory(symbol),
    onSuccess: (result) => setMessage(`${result.symbol} 历史数据同步中，稍后自动完成`),
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  const summary = portfolio.data;
  const totalPnlAll = (summary?.totalPnl ?? 0) + (summary?.realizedPnl ?? 0);
  const totalPnlAllPct = summary && summary.totalCostValue > 0
    ? (totalPnlAll / summary.totalCostValue) * 100 : 0;
  const recentAdvice = (advice.data ?? []).slice(0, 3);

  return (
    <div className="inv-page">
      <section className="inv-kpi-grid">
        <div className="inv-kpi-card inv-kpi-primary">
          <span className="inv-kpi-label">总市值</span>
          <strong className="inv-kpi-value">{fmtNum(summary?.totalMarketValue)}</strong>
          <span className="inv-kpi-sub">成本 {fmtNum(summary?.totalCostValue)}</span>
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
        <button type="button" className="inv-kpi-card inv-kpi-click" onClick={() => onNavigate("advice")}>
          <span className="inv-kpi-label">最新建议</span>
          <strong className="inv-kpi-value">{recentAdvice.length}</strong>
          <span className="inv-kpi-sub">查看决策复盘 →</span>
        </button>
      </section>

      <section className="inv-card inv-watch-section">
        <div className="inv-card-head">
          <div>
            <h2>自选行情</h2>
            <p className="inv-muted inv-small">实时行情可能延迟，仅作参考</p>
          </div>
          <SymbolSearch
            className="inv-search-row"
            actionLabel="+ 添加自选"
            onSelect={(item) => addWatch.mutate({ symbol: item.symbol, name: item.name, type: item.type })}
          />
        </div>

        {message && <p className="inv-hint">{message}</p>}

        <div className="inv-watch-grid">
          {(watchlist.data ?? []).map((item) => {
            const quote = item.quote;
            const change = quote?.changePct ?? 0;
            return (
              <div key={item.id} className="inv-watch-card">
                <button type="button" className="inv-watch-main" onClick={() => onOpenSymbol(item.symbol)}>
                  <div className="inv-watch-name">
                    <strong>{item.name}</strong>
                    <span className="inv-symbol">{item.symbol}</span>
                  </div>
                  <div className="inv-watch-price">
                    <strong>{quote ? fmtNum(quote.price) : "--"}</strong>
                    <span className={`inv-change-pill ${change >= 0 ? "up" : "down"}`}>{fmtPct(quote?.changePct)}</span>
                  </div>
                  <div className="inv-watch-meta">
                    <span>今开 {fmtNum(quote?.open)}</span>
                    <span>最高 {fmtNum(quote?.high)}</span>
                    <span>最低 {fmtNum(quote?.low)}</span>
                    {quote?.stale && <span className="inv-stale">数据可能延迟</span>}
                  </div>
                </button>
                <button type="button" className="inv-sync-btn" title="重新同步近 10 年历史数据"
                  onClick={() => syncHistory.mutate(item.symbol)}>同步历史</button>
                <button type="button" className="inv-icon-btn" title="移除自选" onClick={() => removeWatch.mutate(item.id)}>×</button>
              </div>
            );
          })}
          {(watchlist.data ?? []).length === 0 && (
            <div className="inv-empty">还没有自选，搜索并添加一只股票或宽基指数开始吧。</div>
          )}
        </div>
      </section>

      <div className="inv-two-col">
        <section className="inv-card">
          <div className="inv-card-head"><h2>持仓速览</h2><button type="button" className="inv-link" onClick={() => onNavigate("portfolio")}>管理持仓 →</button></div>
          {(summary?.positions ?? []).slice(0, 5).map((position) => (
            <button key={position.symbol} type="button" className="inv-list-row" onClick={() => onOpenSymbol(position.symbol)}>
              <span><strong>{position.name}</strong><small>{position.symbol}</small></span>
              <span className="inv-right">
                <strong>{fmtNum(position.marketValue)}</strong>
                <small className={toneClass(position.pnl)}>{fmtPct(position.pnlPct)}</small>
              </span>
            </button>
          ))}
          {(summary?.positions ?? []).length === 0 && <div className="inv-empty inv-empty-sm">暂无持仓</div>}
        </section>

        <section className="inv-card">
          <div className="inv-card-head"><h2>最近建议</h2><button type="button" className="inv-link" onClick={() => onNavigate("advice")}>全部建议 →</button></div>
          {recentAdvice.map((item) => (
            <div key={item.id} className="inv-advice-row">
              <span className={`inv-action inv-action-${item.action.toLowerCase()}`}>{actionLabel(item.action)}</span>
              <div className="inv-advice-body">
                <strong>{item.symbol} · {fmtTime(item.createdAt)}</strong>
                <p>{item.summary}</p>
              </div>
            </div>
          ))}
          {recentAdvice.length === 0 && <div className="inv-empty inv-empty-sm">暂无建议，可在“建议复盘”页手动触发一次分析。</div>}
        </section>
      </div>
    </div>
  );
}
