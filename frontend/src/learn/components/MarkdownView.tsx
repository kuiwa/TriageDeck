/**
 * 极简 Markdown 渲染：只支持标题、无序列表、加粗与段落。
 *
 * 为什么不用第三方库：AGENTS 不允许新增依赖，而总结内容由我们自己的模板或
 * 受约束的模型输出生成，只需要这几种结构。**不渲染 HTML**，因此没有 XSS 面。
 */
export function MarkdownView({ text }: { text: string }) {
  const lines = text.split(/\r?\n/);
  const blocks: React.ReactNode[] = [];
  let list: string[] = [];

  const flushList = () => {
    if (list.length === 0) return;
    blocks.push(
      <ul key={`ul-${blocks.length}`}>
        {list.map((item, index) => (
          <li key={index}>{inline(item)}</li>
        ))}
      </ul>,
    );
    list = [];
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
      list.push(line.replace(/^\s*[-*]\s+/, ""));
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
  const parts = text.split(/(\*\*[^*]+\*\*)/g);
  return parts.map((part, index) => {
    if (part.startsWith("**") && part.endsWith("**") && part.length > 4) {
      return <strong key={index}>{part.slice(2, -2)}</strong>;
    }
    return <span key={index}>{part}</span>;
  });
}
