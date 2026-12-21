import { Fragment, memo, useMemo, type ReactNode } from "react";

/**
 * 题目文本渲染（ADR-0082 / 任务 159）：普通文本保持换行；OCR 返回的 <table> HTML
 * 用 DOMParser 提取结构后以 React 元素渲染为真实表格，不使用 dangerouslySetInnerHTML。
 *
 * 题目列表很长时每个渲染周期都要重跑正则与 DOMParser，成本很高；
 * 这里按 text 缓存解析结果，并用 memo 在 props 不变时跳过重渲染（ADR-0111）。
 */
export const QuestionTextView = memo(function QuestionTextView(props: { text: string; className?: string }) {
  const text = props.text ?? "";
  const content = useMemo(() => renderText(text), [text]);
  return <div className={`question-text ${props.className ?? ""}`}>{content}</div>;
});

function renderText(text: string): ReactNode {
  if (!/<table[\s>]/i.test(text)) {
    return text;
  }
  const segments = text.split(/(<table[\s\S]*?<\/table>)/gi);
  return segments.map((segment, index) => {
    if (/^<table[\s>]/i.test(segment) && /<\/table>$/i.test(segment)) {
      const table = renderTable(segment);
      if (table) {
        return (
          <div key={index} className="question-table-wrap">
            {table}
          </div>
        );
      }
    }
    if (!segment) return null;
    return <Fragment key={index}>{segment}</Fragment>;
  });
}

function renderTable(html: string): ReactNode | null {
  try {
    const doc = new DOMParser().parseFromString(html, "text/html");
    const table = doc.querySelector("table");
    if (!table) return null;
    const rows = Array.from(table.querySelectorAll("tr"));
    if (rows.length === 0) return null;
    return (
      <table className="question-table">
        <tbody>
          {rows.map((row, rowIndex) => {
            const cells = Array.from(row.children).filter(
              child => child.tagName === "TD" || child.tagName === "TH",
            );
            if (cells.length === 0) return null;
            return (
              <tr key={rowIndex}>
                {cells.map((cell, cellIndex) => {
                  const colSpan = positiveInt(cell.getAttribute("colspan"));
                  const rowSpan = positiveInt(cell.getAttribute("rowspan"));
                  const content = cellContent(cell);
                  const common = {
                    colSpan: colSpan ?? undefined,
                    rowSpan: rowSpan ?? undefined,
                  };
                  return cell.tagName === "TH" ? (
                    <th key={cellIndex} {...common}>
                      {content}
                    </th>
                  ) : (
                    <td key={cellIndex} {...common}>
                      {content}
                    </td>
                  );
                })}
              </tr>
            );
          })}
        </tbody>
      </table>
    );
  } catch {
    return null;
  }
}

function cellContent(cell: Element): ReactNode {
  const pieces: ReactNode[] = [];
  cell.childNodes.forEach((node, index) => {
    if (node.nodeType === Node.TEXT_NODE) {
      const value = node.textContent ?? "";
      if (value) pieces.push(<Fragment key={index}>{value}</Fragment>);
      return;
    }
    if (node.nodeType === Node.ELEMENT_NODE) {
      const element = node as Element;
      if (element.tagName === "BR") {
        pieces.push(<br key={index} />);
        return;
      }
      const text = element.textContent ?? "";
      if (text) pieces.push(<Fragment key={index}>{text}</Fragment>);
    }
  });
  return pieces.length > 0 ? pieces : cell.textContent ?? "";
}

function positiveInt(value: string | null): number | null {
  if (!value) return null;
  const parsed = Number.parseInt(value, 10);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
}
