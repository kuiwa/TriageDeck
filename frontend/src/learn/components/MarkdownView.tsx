/**
 * 极简 Markdown 渲染：支持标题、无序/有序列表、引用、加粗与行内代码。
 *
 * 为什么不用第三方库：AGENTS 不允许新增依赖，而总结内容由我们自己的模板或
 * 受约束的模型输出生成，只需要这几种结构。**不渲染 HTML**，因此没有 XSS 面。
 */
export function MarkdownView({ text }: { text: string }) {
  const lines = text.split(/\r?\n/);
  const blocks: React.ReactNode[] = [];
  let list: { ordered: boolean; items: string[] } = { ordered: false, items: [] };

  const flushList = () => {
    if (list.items.length === 0) return;
    const Tag = list.ordered ? "ol" : "ul";
    blocks.push(
      <Tag key={`list-${blocks.length}`}>
        {list.items.map((item, index) => (
          <li key={index}>{inline(item)}</li>
        ))}
      </Tag>,
    );
    list = { ordered: false, items: [] };
  };

  for (const raw of lines) {
    const line = raw.trimEnd();
    if (line.startsWith("## ")) {
      flushList();
      blocks.push(<h4 key={`h-${blocks.length}`}>{inline(line.slice(3))}</h4>);
    } else if (line.startsWith("# ")) {
      flushList();
      blocks.push(<h3 key={`h-${blocks.length}`}>{inline(line.slice(2))}</h3>);
    } else if (/^\s*[-*]\s+/.test(line)) {
      if (list.ordered && list.items.length > 0) flushList();
      list.ordered = false;
      list.items.push(line.replace(/^\s*[-*]\s+/, ""));
    } else if (/^\s*\d+[.)]\s+/.test(line)) {
      if (!list.ordered && list.items.length > 0) flushList();
      list.ordered = true;
      list.items.push(line.replace(/^\s*\d+[.)]\s+/, ""));
    } else if (line.startsWith("> ")) {
      flushList();
      blocks.push(<blockquote key={`q-${blocks.length}`}>{inline(line.slice(2))}</blockquote>);
    } else if (line.trim() === "") {
      flushList();
    } else {
      flushList();
      blocks.push(<p key={`p-${blocks.length}`}>{inline(line)}</p>);
    }
  }
  flushList();
  return <div className="markdown">{blocks}</div>;
}

function inline(text: string): React.ReactNode {
  const parts = text.split(/(\*\*[^*]+\*\*|`[^`]+`)/g);
  return parts.map((part, index) => {
    if (part.startsWith("**") && part.endsWith("**") && part.length > 4) {
      return <strong key={index}>{part.slice(2, -2)}</strong>;
    }
    if (part.startsWith("`") && part.endsWith("`") && part.length > 2) {
      return <code key={index}>{part.slice(1, -1)}</code>;
    }
    return <span key={index}>{part}</span>;
  });
}
