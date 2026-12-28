import { useEffect, useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { investApi, investErrorMessage, type InstrumentView } from "../api";
import { instrumentTypeLabel } from "../util";

interface Props {
  onSelect: (instrument: InstrumentView) => void;
  placeholder?: string;
  value?: string;
  onChange?: (value: string) => void;
  actionLabel?: string;
  className?: string;
  autoFocus?: boolean;
}

/** 股票/指数搜索下拉：输入代码或中文名实时给出匹配选项，支持键盘上下选择与回车确认。 */
export function SymbolSearch({
  onSelect,
  placeholder = "输入代码或名称，如 600519 / 贵州茅台 / 00700 / 沪深300",
  value,
  onChange,
  actionLabel = "添加",
  className = "",
  autoFocus = false,
}: Props) {
  const [query, setQuery] = useState(value ?? "");
  const [debounced, setDebounced] = useState((value ?? "").trim());
  const [open, setOpen] = useState(false);
  const [activeIndex, setActiveIndex] = useState(0);
  const wrapRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (value !== undefined) setQuery(value);
  }, [value]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebounced(query.trim());
      setActiveIndex(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [query]);

  useEffect(() => {
    const onPointerDown = (event: MouseEvent) => {
      if (wrapRef.current && !wrapRef.current.contains(event.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", onPointerDown);
    return () => document.removeEventListener("mousedown", onPointerDown);
  }, []);

  const search = useQuery({
    queryKey: ["invest", "instrument-search", debounced],
    queryFn: () => investApi.searchInstruments(debounced),
    enabled: debounced.length > 0,
    staleTime: 60_000,
  });

  const results = search.data ?? [];
  const showDropdown = open && query.trim().length > 0;

  const updateQuery = (next: string) => {
    setQuery(next);
    onChange?.(next);
    setOpen(true);
  };

  const choose = (item: InstrumentView) => {
    setQuery(item.name);
    onChange?.(item.symbol);
    setOpen(false);
    onSelect(item);
  };

  const onKeyDown = (event: React.KeyboardEvent<HTMLInputElement>) => {
    if (!showDropdown) {
      if (event.key === "ArrowDown" && query.trim()) setOpen(true);
      return;
    }
    if (event.key === "ArrowDown") {
      event.preventDefault();
      setActiveIndex((index) => Math.min(index + 1, Math.max(results.length - 1, 0)));
    } else if (event.key === "ArrowUp") {
      event.preventDefault();
      setActiveIndex((index) => Math.max(index - 1, 0));
    } else if (event.key === "Enter") {
      event.preventDefault();
      if (results.length > 0) {
        choose(results[Math.min(activeIndex, results.length - 1)]);
      }
    } else if (event.key === "Escape") {
      setOpen(false);
    }
  };

  return (
    <div ref={wrapRef} className={`inv-suggest ${className}`}>
      <input
        className="inv-input inv-suggest-input"
        placeholder={placeholder}
        value={query}
        autoFocus={autoFocus}
        autoComplete="off"
        role="combobox"
        aria-expanded={showDropdown}
        aria-autocomplete="list"
        onChange={(event) => updateQuery(event.target.value)}
        onFocus={() => { if (query.trim()) setOpen(true); }}
        onKeyDown={onKeyDown}
      />
      {showDropdown && (
        <div className="inv-suggest-menu" role="listbox">
          {search.isLoading && <div className="inv-suggest-hint">搜索中…</div>}
          {search.isError && (
            <div className="inv-suggest-hint inv-error-text">{investErrorMessage(search.error)}</div>
          )}
          {!search.isLoading && !search.isError && results.length === 0 && (
            <div className="inv-suggest-hint">未找到匹配的股票或指数</div>
          )}
          {results.map((item, index) => (
            <button
              key={item.symbol}
              type="button"
              role="option"
              aria-selected={index === activeIndex}
              className={`inv-suggest-item${index === activeIndex ? " active" : ""}`}
              onMouseEnter={() => setActiveIndex(index)}
              onClick={() => choose(item)}
            >
              <span className="inv-suggest-main">
                <strong>{item.name}</strong>
                <span className="inv-symbol">{item.symbol}</span>
              </span>
              <span className="inv-suggest-meta">
                <span className="inv-tag">{instrumentTypeLabel(item.type, item.name, item.symbol)}</span>
                <span className="inv-suggest-action">{actionLabel}</span>
              </span>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
