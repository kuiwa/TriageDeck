import { useMemo, useState } from "react";
import type { BarView } from "../api";
import { fmtNum } from "../util";

export interface ChartMarker {
  id: string;
  label: string;
  time: string;
  price: number;
  tone: "buy" | "sell" | "adjust" | "advice";
}

interface Props {
  bars: BarView[];
  markers: ChartMarker[];
  height?: number;
}

function movingAverage(bars: BarView[], windowSize: number): (number | null)[] {
  return bars.map((_, index) => {
    if (index + 1 < windowSize) return null;
    let sum = 0;
    for (let i = index - windowSize + 1; i <= index; i++) sum += bars[i].close;
    return sum / windowSize;
  });
}

function markerIndex(bars: BarView[], time: string): number {
  if (bars.length === 0) return -1;
  const direct = bars.findIndex((bar) => bar.time === time || time.startsWith(bar.time));
  if (direct >= 0) return direct;
  const day = time.slice(0, 10);
  let found = -1;
  bars.forEach((bar, index) => {
    if (bar.time.slice(0, 10) <= day) found = index;
  });
  return found;
}

export function KLineChart({ bars, markers, height = 420 }: Props) {
  const [hover, setHover] = useState<number | null>(null);
  const width = 980;
  const priceHeight = height - 90;
  const volumeTop = priceHeight + 20;

  const shape = useMemo(() => {
    if (bars.length === 0) return null;
    const lows = bars.map((b) => b.low);
    const highs = bars.map((b) => b.high);
    const min = Math.min(...lows);
    const max = Math.max(...highs);
    const padding = (max - min) * 0.08 || 1;
    const yMin = min - padding;
    const yMax = max + padding;
    const maxVolume = Math.max(...bars.map((b) => b.volume), 1);
    const step = width / bars.length;
    const bodyWidth = Math.max(2, Math.min(12, step * 0.62));
    const y = (price: number) => (yMax - price) / (yMax - yMin) * (priceHeight - 20) + 10;
    const x = (index: number) => index * step + step / 2;
    const ma5 = movingAverage(bars, 5);
    const ma10 = movingAverage(bars, 10);
    const ma20 = movingAverage(bars, 20);
    const markerPositions = markers.map((marker) => {
      const index = markerIndex(bars, marker.time);
      if (index < 0) return null;
      return { marker, x: x(index), y: y(marker.price || bars[index].close) };
    }).filter((item): item is { marker: ChartMarker; x: number; y: number } => item !== null);
    const pathOf = (values: (number | null)[]) => {
      let path = "";
      values.forEach((value, index) => {
        if (value === null) return;
        path += `${path ? "L" : "M"}${x(index).toFixed(1)},${y(value).toFixed(1)} `;
      });
      return path;
    };
    return { y, x, yMin, yMax, step, bodyWidth, maxVolume, ma5, ma10, ma20, markerPositions, pathOf };
  }, [bars, markers, priceHeight]);

  if (!shape) {
    return <div className="inv-chart-empty">暂无历史行情数据</div>;
  }

  const hoverBar = hover !== null ? bars[hover] : null;
  const ticks = [0, 0.25, 0.5, 0.75, 1].map((ratio) => shape.yMax - (shape.yMax - shape.yMin) * ratio);

  return (
    <div className="inv-chart-wrap">
      <svg
        className="inv-chart"
        viewBox={`0 0 ${width} ${height}`}
        preserveAspectRatio="none"
        role="img"
        aria-label="K 线图"
        onMouseLeave={() => setHover(null)}
        onMouseMove={(event) => {
          const rect = event.currentTarget.getBoundingClientRect();
          const relative = (event.clientX - rect.left) / rect.width;
          const index = Math.min(bars.length - 1, Math.max(0, Math.round(relative * bars.length - 0.5)));
          setHover(index);
        }}
      >
        {ticks.map((tick) => (
          <g key={tick}>
            <line x1={0} x2={width} y1={shape.y(tick)} y2={shape.y(tick)} className="inv-chart-grid" />
            <text x={width - 6} y={shape.y(tick) - 4} textAnchor="end" className="inv-chart-axis">{fmtNum(tick)}</text>
          </g>
        ))}
        <line x1={0} x2={width} y1={volumeTop - 6} y2={volumeTop - 6} className="inv-chart-grid" />
        {bars.map((bar, index) => {
          const up = bar.close >= bar.open;
          const colorClass = up ? "inv-candle-up" : "inv-candle-down";
          const cx = shape.x(index);
          const bodyTop = shape.y(Math.max(bar.open, bar.close));
          const bodyBottom = shape.y(Math.min(bar.open, bar.close));
          const bodyHeight = Math.max(1, bodyBottom - bodyTop);
          const volumeHeight = (bar.volume / shape.maxVolume) * 56;
          return (
            <g key={`${bar.time}-${index}`}>
              <line x1={cx} x2={cx} y1={shape.y(bar.high)} y2={shape.y(bar.low)} className={`inv-wick ${colorClass}`} />
              <rect x={cx - shape.bodyWidth / 2} y={bodyTop} width={shape.bodyWidth}
                height={bodyHeight} className={`inv-body ${colorClass}`} />
              <rect x={cx - shape.bodyWidth / 2} y={volumeTop + 64 - volumeHeight}
                width={shape.bodyWidth} height={Math.max(1, volumeHeight)}
                className={`inv-volume ${colorClass}`} />
            </g>
          );
        })}
        <path d={shape.pathOf(shape.ma5)} className="inv-ma inv-ma5" />
        <path d={shape.pathOf(shape.ma10)} className="inv-ma inv-ma10" />
        <path d={shape.pathOf(shape.ma20)} className="inv-ma inv-ma20" />
        {shape.markerPositions.map(({ marker, x, y }) => (
          <g key={marker.id}>
            <circle cx={x} cy={Math.max(12, Math.min(priceHeight - 6, y))} r={9} className={`inv-marker inv-marker-${marker.tone}`} />
            <text x={x} y={Math.max(12, Math.min(priceHeight - 6, y)) + 3.5} textAnchor="middle"
              className="inv-marker-text">{marker.label.slice(0, 1)}</text>
          </g>
        ))}
        {hoverBar && hover !== null && (
          <line x1={shape.x(hover)} x2={shape.x(hover)} y1={0} y2={height} className="inv-crosshair" />
        )}
      </svg>
      <div className="inv-chart-legend">
        <span><i className="inv-dot inv-ma5-bg" />MA5</span>
        <span><i className="inv-dot inv-ma10-bg" />MA10</span>
        <span><i className="inv-dot inv-ma20-bg" />MA20</span>
        <span className="inv-up">红涨</span>
        <span className="inv-down">绿跌</span>
        {hoverBar && (
          <span className="inv-chart-readout">
            {hoverBar.time.slice(0, 16)} 开 {fmtNum(hoverBar.open)} 高 {fmtNum(hoverBar.high)}
            低 {fmtNum(hoverBar.low)} 收 {fmtNum(hoverBar.close)} 量 {fmtNum(hoverBar.volume, 0)}
          </span>
        )}
      </div>
    </div>
  );
}
