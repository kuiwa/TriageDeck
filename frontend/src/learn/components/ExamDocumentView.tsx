import { useEffect, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { examAssetObjectUrl, type ExamBlock, type ExamDocument } from "../api";
import { QuestionTextView } from "./QuestionTextView";

export function ExamDocumentView(props: { taskId: string; document: ExamDocument }) {
  const [printing, setPrinting] = useState(false);

  useEffect(() => {
    if (!printing) return;
    const finish = () => setPrinting(false);
    window.addEventListener("afterprint", finish);
    const timer = window.setTimeout(() => window.print(), 80);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("afterprint", finish);
    };
  }, [printing]);

  const pages = props.document.pages ?? [];
  const content = () => (
    <div className="exam-document-content">
      {pages.map(page => (
        <article key={page.imageId} className="exam-page">
          {page.decorations.length > 0 && (
            <div className="exam-decorations">
              {renderBlocks(props.taskId, page.decorations, "decoration")}
            </div>
          )}
          {renderBlocks(props.taskId, page.intro, "intro")}
          {page.sections.map((section, sectionIndex) => (
            <section key={sectionIndex} className="exam-section">
              {section.title && <h4 className="exam-section-title">{section.title}</h4>}
              {section.shared.length > 0 && (
                <div className="exam-shared">
                  {renderBlocks(props.taskId, section.shared, "shared")}
                </div>
              )}
              {section.questions.map((question, questionIndex) => (
                <div key={questionIndex} className="exam-question">
                  {renderBlocks(props.taskId, question.blocks, "question")}
                </div>
              ))}
            </section>
          ))}
        </article>
      ))}
    </div>
  );

  return (
    <section className="learn-exam-document">
      <div className="wrong-book-toolbar no-print">
        <h3>完整试卷（{pages.length} 页）</h3>
        <button className="learn-secondary" onClick={() => setPrinting(true)} disabled={pages.length === 0}>
          打印完整试卷
        </button>
      </div>
      {pages.length === 0 ? <p className="empty">还没有可复原的试卷内容，请先识别图片。</p> : content()}
      {printing && createPortal(
        <div className="learn-print-root exam-print-root">{content()}</div>,
        document.body,
      )}
    </section>
  );
}

function renderBlocks(taskId: string, blocks: ExamBlock[], scope: string): ReactNode {
  return blocks.map((block, index) => {
    if (block.kind === "image" && block.assetId) {
      return (
        <figure key={index} className={`exam-block exam-image-block exam-${scope}`}>
          <ExamImage taskId={taskId} assetId={block.assetId} />
        </figure>
      );
    }
    if (block.kind === "decoration") {
      return (
        <div key={index} className="exam-block exam-decoration">
          <QuestionTextView text={block.text} />
        </div>
      );
    }
    const className = `exam-block exam-${scope} exam-kind-${block.kind}`;
    if (block.kind === "table") {
      return (
        <div key={index} className={className}>
          <QuestionTextView text={block.text} />
        </div>
      );
    }
    return (
      <div key={index} className={className}>
        <QuestionTextView text={block.text} />
      </div>
    );
  });
}

function ExamImage(props: { taskId: string; assetId: string }) {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    void examAssetObjectUrl(props.taskId, props.assetId)
      .then(value => {
        if (active) setUrl(value);
      })
      .catch(() => {
        if (active) setUrl(null);
      });
    return () => {
      active = false;
    };
  }, [props.taskId, props.assetId]);
  if (!url) {
    return <span className="exam-image-placeholder">图片加载中…</span>;
  }
  return <img src={url} alt="题目配图" className="exam-image" />;
}
