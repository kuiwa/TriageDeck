import { useEffect, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import {
  examAssetObjectUrl,
  learnApi,
  type ExamBlock,
  type ExamDocument,
  type ExamQuestion,
  type ExamSection,
} from "../api";
import { QuestionTextView } from "./QuestionTextView";

type ViewMode = "full" | "kept";

export function ExamDocumentView(props: {
  taskId: string;
  document: ExamDocument;
  initialMode?: ViewMode;
  showModeSwitch?: boolean;
  onDocumentChange?: (document: ExamDocument) => void;
  onError?: (message: string) => void;
}) {
  const [mode, setMode] = useState<ViewMode>(props.initialMode ?? "full");
  const [printing, setPrinting] = useState(false);
  const [printMode, setPrintMode] = useState<ViewMode>("full");
  const [busyId, setBusyId] = useState<string | null>(null);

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
  const removedIds = new Set(props.document.removedIds ?? []);
  const isRemoved = (id: string | null | undefined) => !!id && removedIds.has(id);
  const sectionHasKeptContent = (section: ExamSection) =>
    section.kind !== "part"
    && (section.questions.some(question => !isRemoved(question.id))
      || (section.questions.length === 0 && section.shared.length > 0));
  const keptCount = pages.reduce(
    (total, page) =>
      total +
      page.sections.reduce((sectionTotal, section) => {
        const keptQuestions = section.questions.filter(question => !isRemoved(question.id)).length;
        if (keptQuestions > 0) return sectionTotal + keptQuestions;
        return sectionHasKeptContent(section) ? sectionTotal + 1 : sectionTotal;
      }, 0),
    0,
  );

  const toggleRemoved = async (targetId: string, removed: boolean) => {
    if (busyId) return;
    setBusyId(targetId);
    try {
      const next = await learnApi.setExamDocumentRemoved(props.taskId, targetId, removed);
      props.onDocumentChange?.(next);
    } catch (e) {
      props.onError?.(e instanceof Error ? e.message : String(e));
    } finally {
      setBusyId(null);
    }
  };

  const startPrint = (scope: ViewMode) => {
    setPrintMode(scope);
    setPrinting(true);
  };

  const renderQuestion = (
    question: ExamQuestion,
    index: number,
    scope: ViewMode,
    printable: boolean,
  ): ReactNode => {
    const removed = isRemoved(question.id);
    if (removed && (printable || scope === "kept")) return null;
    return (
      <div
        key={question.id}
        className={`exam-question${removed ? " exam-question-is-removed" : ""}`}
      >
        {!printable && (
          <div className="exam-question-head no-print">
            <span className="exam-question-label">
              {question.number ? `第 ${question.number} 题` : `第 ${index + 1} 题`}
            </span>
            {removed && <span className="exam-question-removed-tag">已移除</span>}
            <button
              type="button"
              className="learn-link-button"
              disabled={busyId === question.id}
              onClick={() => void toggleRemoved(question.id, !removed)}
            >
              {busyId === question.id ? "保存中…" : removed ? "恢复" : "移除"}
            </button>
          </div>
        )}
        {removed ? (
          <div className="exam-question-removed-note">已移除，不显示在全题集与打印中。</div>
        ) : (
          renderBlocks(props.taskId, question.blocks, "question", removedIds)
        )}
      </div>
    );
  };

  const renderSection = (
    section: ExamSection,
    sectionIndex: number,
    scope: ViewMode,
    printable: boolean,
  ): ReactNode => {
    const isPart = section.kind === "part";
    const questions = scope === "kept"
      ? section.questions.filter(question => !isRemoved(question.id))
      : section.questions;
    if (isPart) {
      if (scope === "kept") return null;
      return (
        <div key={sectionIndex} className="exam-part">
          {section.title && <h3 className="exam-part-title">{section.title}</h3>}
          {section.shared.length > 0 && (
            <div className="exam-materials">
              {renderBlocks(props.taskId, section.shared, "materials", removedIds)}
            </div>
          )}
        </div>
      );
    }
    if (scope === "kept" && questions.length === 0 && !sectionHasKeptContent(section)) {
      return null;
    }
    return (
      <section key={sectionIndex} className="exam-section">
        {section.title && <h4 className="exam-section-title">{section.title}</h4>}
        {section.shared.length > 0 && (
          <div className="exam-materials">
            {renderBlocks(props.taskId, section.shared, "materials", removedIds)}
          </div>
        )}
        {questions.map((question, questionIndex) =>
          renderQuestion(question, questionIndex, scope, printable),
        )}
      </section>
    );
  };

  const renderDocument = (scope: ViewMode, printable: boolean): ReactNode => (
    <div className="exam-document-content">
      {pages.map(page => {
        const sections = scope === "kept"
          ? page.sections.filter(section => sectionHasKeptContent(section))
          : page.sections;
        if (scope === "kept" && sections.length === 0) return null;
        return (
          <article key={page.imageId} className="exam-page">
            {scope === "full" && page.decorations.length > 0 && (
              <div className="exam-decorations">
                {renderBlocks(props.taskId, page.decorations, "decoration", removedIds)}
              </div>
            )}
            {scope === "full" && renderBlocks(props.taskId, page.intro, "intro", removedIds)}
            {sections.map((section, sectionIndex) =>
              renderSection(section, sectionIndex, scope, printable),
            )}
          </article>
        );
      })}
    </div>
  );

  const printContent = () => renderDocument(printMode, true);

  return (
    <section className="learn-exam-document">
      <div className="wrong-book-toolbar no-print">
        <div className="exam-view-controls">
          <h3>{props.showModeSwitch === false ? `全题集（${keptCount} 题）` : `完整试卷（${pages.length} 页）`}</h3>
          {props.showModeSwitch !== false && (
            <div className="exam-view-tabs" role="tablist" aria-label="试卷视图">
              <button
                type="button"
                role="tab"
                aria-selected={mode === "full"}
                className={mode === "full" ? "learn-primary" : "learn-secondary"}
                onClick={() => setMode("full")}
              >
                完整试卷
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={mode === "kept"}
                className={mode === "kept" ? "learn-primary" : "learn-secondary"}
                onClick={() => setMode("kept")}
              >
                全题集（{keptCount} 题）
              </button>
            </div>
          )}
        </div>
        <button
          className="learn-secondary"
          onClick={() => startPrint(mode)}
          disabled={pages.length === 0 || keptCount === 0}
        >
          {mode === "kept" ? `打印全题集（${keptCount} 题）` : "打印完整试卷"}
        </button>
      </div>
      {pages.length === 0
        ? <p className="empty">还没有可复原的试卷内容，请先识别图片。</p>
        : renderDocument(mode, false)}
      {printing && createPortal(
        <div className="learn-print-root exam-print-root">{printContent()}</div>,
        document.body,
      )}
    </section>
  );
}

function renderBlocks(
  taskId: string,
  blocks: ExamBlock[],
  scope: string,
  removedIds: Set<string>,
): ReactNode {
  return blocks
    .filter(block => !block.id || !removedIds.has(block.id))
    .map((block, index) => {
      if (block.kind === "image" && block.assetId) {
        return (
          <figure key={block.id ?? index} className={`exam-block exam-image-block exam-${scope}`}>
            <ExamImage taskId={taskId} assetId={block.assetId} />
          </figure>
        );
      }
      if (block.kind === "decoration") {
        return (
          <div key={block.id ?? index} className="exam-block exam-decoration">
            <QuestionTextView text={block.text} />
          </div>
        );
      }
      const className = `exam-block exam-${scope} exam-kind-${block.kind}`;
      if (block.kind === "table") {
        return (
          <div key={block.id ?? index} className={className}>
            <QuestionTextView text={block.text} />
          </div>
        );
      }
      return (
        <div key={block.id ?? index} className={className}>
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
