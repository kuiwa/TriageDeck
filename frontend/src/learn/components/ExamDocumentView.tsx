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
  const [editingBlockId, setEditingBlockId] = useState<string | null>(null);
  const [editBlockText, setEditBlockText] = useState("");
  const [addingAfter, setAddingAfter] = useState<{ containerId: string; afterBlockId: string | null } | null>(null);
  const [addingText, setAddingText] = useState("");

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
    && !isRemoved(section.id)
    && (section.questions.some(question => !isRemoved(question.id))
      || (section.questions.length === 0 && section.shared.length > 0));
  const keptCount = pages.reduce(
    (total, page) =>
      total +
      page.sections.reduce((sectionTotal, section) => {
        if (section.kind === "part" || isRemoved(section.id)) return sectionTotal;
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

  const updateBlock = async (
    blockId: string,
    body: { text?: string; inline?: boolean; move?: "up" | "down"; restore?: boolean },
  ) => {
    if (busyId) return;
    setBusyId(blockId);
    try {
      const next = await learnApi.updateExamDocumentBlock(props.taskId, blockId, body);
      props.onDocumentChange?.(next);
    } catch (e) {
      props.onError?.(e instanceof Error ? e.message : String(e));
    } finally {
      setBusyId(null);
    }
  };

  const addBlock = async (containerId: string, afterBlockId: string | null) => {
    const text = addingText.trim();
    if (!text) {
      props.onError?.("请输入要添加的文字");
      return;
    }
    setBusyId(containerId);
    try {
      const next = await learnApi.addExamDocumentBlock(props.taskId, {
        containerId,
        afterBlockId,
        text,
      });
      props.onDocumentChange?.(next);
      setAddingAfter(null);
      setAddingText("");
    } catch (e) {
      props.onError?.(e instanceof Error ? e.message : String(e));
    } finally {
      setBusyId(null);
    }
  };

  const startEditBlock = (block: ExamBlock) => {
    setEditingBlockId(block.id);
    setEditBlockText(block.text ?? "");
  };

  const saveEditBlock = async (block: ExamBlock) => {
    if (busyId) return;
    setBusyId(block.id);
    try {
      const next = await learnApi.updateExamDocumentBlock(props.taskId, block.id, {
        text: editBlockText,
      });
      props.onDocumentChange?.(next);
      setEditingBlockId(null);
    } catch (e) {
      props.onError?.(e instanceof Error ? e.message : String(e));
    } finally {
      setBusyId(null);
    }
  };

  const renderBlocks = (
    blocks: ExamBlock[],
    scope: string,
    containerId: string,
    editable: boolean,
    removedFilter: Set<string>,
  ): ReactNode => {
    const visible = blocks.filter(block => !block.id || !removedFilter.has(block.id));
    const items: ReactNode[] = [];
    let i = 0;
    while (i < visible.length) {
      const block = visible[i];
      if (block.kind === "image" && block.assetId) {
        const row: ExamBlock[] = [block];
        while (i + 1 < visible.length
          && visible[i + 1].kind === "image"
          && visible[i + 1].assetId
          && visible[i + 1].inline) {
          row.push(visible[i + 1]);
          i++;
        }
        items.push(
          <div key={block.id ?? i} className={`exam-image-row${row.length > 1 ? " exam-image-row-inline" : ""}`}>
            {row.map(imageBlock => (
              <div key={imageBlock.id} className="exam-block-wrap">
                <figure className={`exam-block exam-image-block exam-${scope}`}>
                  <ExamImage taskId={props.taskId} assetId={imageBlock.assetId ?? ""} />
                </figure>
                {editable && renderBlockActions(imageBlock, containerId)}
              </div>
            ))}
          </div>,
        );
        i++;
        continue;
      }
      const className = `exam-block exam-${scope} exam-kind-${block.kind}${block.kind === "decoration" ? " exam-decoration" : ""}`;
      const isEditing = editable && editingBlockId === block.id;
      items.push(
        <div key={block.id ?? i} className="exam-block-wrap">
          {isEditing ? (
            <div className="exam-block-edit no-print">
              <textarea
                value={editBlockText}
                rows={Math.min(6, Math.max(2, editBlockText.split("\n").length + 1))}
                onChange={event => setEditBlockText(event.target.value)}
                aria-label="编辑内容块文字"
              />
              <div className="exam-block-actions">
                <button
                  type="button"
                  className="learn-primary"
                  disabled={busyId === block.id}
                  onClick={() => void saveEditBlock(block)}
                >
                  {busyId === block.id ? "保存中…" : "保存"}
                </button>
                <button type="button" className="learn-secondary" onClick={() => setEditingBlockId(null)}>
                  取消
                </button>
              </div>
            </div>
          ) : (
            <div className={className}>
              <QuestionTextView text={block.text} />
            </div>
          )}
          {editable && !isEditing && renderBlockActions(block, containerId)}
        </div>,
      );
      i++;
    }
    return (
      <>
        {items}
        {editable && (
          <div className="exam-block-add no-print">
            {addingAfter && addingAfter.containerId === containerId ? (
              <div className="exam-block-edit">
                <textarea
                  value={addingText}
                  rows={2}
                  onChange={event => setAddingText(event.target.value)}
                  placeholder={addingAfter.afterBlockId ? "在这条内容后添加文字" : "在末尾添加文字"}
                  aria-label="添加文字块"
                />
                <div className="exam-block-actions">
                  <button
                    type="button"
                    className="learn-primary"
                    disabled={busyId === containerId}
                    onClick={() => void addBlock(containerId, addingAfter.afterBlockId)}
                  >
                    {busyId === containerId ? "保存中…" : "添加"}
                  </button>
                  <button
                    type="button"
                    className="learn-secondary"
                    onClick={() => {
                      setAddingAfter(null);
                      setAddingText("");
                    }}
                  >
                    取消
                  </button>
                </div>
              </div>
            ) : (
              <button
                type="button"
                className="learn-link-button"
                onClick={() => {
                  setAddingAfter({ containerId, afterBlockId: null });
                  setAddingText("");
                }}
              >
                ＋ 添加文字
              </button>
            )}
          </div>
        )}
      </>
    );
  };

  const renderBlockActions = (block: ExamBlock, containerId: string): ReactNode => {
    if (!block.id) return null;
    const isImage = block.kind === "image";
    const busy = busyId === block.id;
    return (
      <div className="exam-block-actions no-print">
        {!isImage && (
          <button
            type="button"
            className="learn-link-button"
            disabled={busy}
            onClick={() => startEditBlock(block)}
          >
            编辑
          </button>
        )}
        {!isImage && block.originalText != null && (
          <button
            type="button"
            className="learn-link-button"
            disabled={busy}
            onClick={() => void updateBlock(block.id!, { restore: true })}
          >
            还原原文
          </button>
        )}
        {isImage && (
          <button
            type="button"
            className="learn-link-button"
            disabled={busy}
            onClick={() => void updateBlock(block.id!, { inline: !block.inline })}
          >
            {block.inline ? "取消并排" : "与上图并排"}
          </button>
        )}
        <button
          type="button"
          className="learn-link-button"
          disabled={busy}
          onClick={() => void updateBlock(block.id!, { move: "up" })}
        >
          上移
        </button>
        <button
          type="button"
          className="learn-link-button"
          disabled={busy}
          onClick={() => void updateBlock(block.id!, { move: "down" })}
        >
          下移
        </button>
        <button
          type="button"
          className="learn-link-button"
          disabled={busy}
          onClick={() => {
            setAddingAfter({ containerId, afterBlockId: block.id! });
            setAddingText("");
          }}
        >
          添加文字
        </button>
      </div>
    );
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
          renderBlocks(question.blocks, "question", question.id, !printable, removedIds)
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
    const sectionRemoved = isRemoved(section.id);
    if (isPart) {
      if (scope === "kept") return null;
      return (
        <div key={sectionIndex} className="exam-part">
          {section.title && <h3 className="exam-part-title">{section.title}</h3>}
          {section.shared.length > 0 && (
            <div className="exam-materials">
              {renderBlocks(section.shared, "materials", section.id ?? `part-${sectionIndex}`, !printable, removedIds)}
            </div>
          )}
        </div>
      );
    }
    if (sectionRemoved && (scope === "kept" || printable)) return null;
    const questions = scope === "kept"
      ? section.questions.filter(question => !isRemoved(question.id))
      : section.questions;
    if (scope === "kept" && questions.length === 0 && !sectionHasKeptContent(section)) {
      return null;
    }
    const containerId = section.id ?? `section-${sectionIndex}`;
    return (
      <section key={sectionIndex} className={`exam-section${sectionRemoved ? " exam-section-is-removed" : ""}`}>
        {(section.title || (!printable && section.id)) && (
          <div className="exam-section-head">
            {section.title && <h4 className="exam-section-title">{section.title}</h4>}
            {sectionRemoved && <span className="exam-question-removed-tag">已移除</span>}
            {!printable && section.id && (
              <button
                type="button"
                className="learn-link-button no-print"
                disabled={busyId === section.id}
                onClick={() => void toggleRemoved(section.id!, !sectionRemoved)}
              >
                {busyId === section.id ? "保存中…" : sectionRemoved ? "恢复" : "移除"}
              </button>
            )}
          </div>
        )}
        {sectionRemoved ? (
          <div className="exam-question-removed-note">已移除，不显示在全题集与打印中。</div>
        ) : (
          <>
            {section.shared.length > 0 && (
              <div className="exam-materials">
                {renderBlocks(section.shared, "materials", containerId, !printable, removedIds)}
              </div>
            )}
            {questions.map((question, questionIndex) =>
              renderQuestion(question, questionIndex, scope, printable),
            )}
          </>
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
                {renderBlocks(page.decorations, "decoration", page.imageId, false, removedIds)}
              </div>
            )}
            {scope === "full" && renderBlocks(page.intro, "intro", page.imageId, false, removedIds)}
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
