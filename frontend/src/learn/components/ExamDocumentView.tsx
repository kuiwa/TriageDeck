import { memo, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { createPortal, flushSync } from "react-dom";
import {
  cachedExamAssetUrl,
  examAssetObjectUrl,
  learnApi,
  learnErrorMessage,
  preloadExamDocumentAssets,
  type ExamBlock,
  type ExamDocument,
  type ExamQuestion,
  type ExamSection,
} from "../api";
import { QuestionTextView } from "./QuestionTextView";

type ViewMode = "full" | "kept" | "wrong";

const sourceLabel = (source?: string | null) =>
  source === "MODEL" ? "AI 判定" : source === "MANUAL" ? "手工标注" : source === "OVERRIDE" ? "人工改判" : "";

const statusLabel = (status?: string | null) =>
  status === "WRONG" ? "错题" : status === "CORRECT" ? "正确" : status === "UNSURE" ? "待确认" : "";

export function ExamDocumentView(props: {
  taskId: string;
  document: ExamDocument;
  initialMode?: ViewMode;
  showModeSwitch?: boolean;
  /** 顶部「更多操作」卡片挂载点：显示手写答案 / 编辑内容按钮移入该卡片。 */
  moreActionsHost?: HTMLElement | null;
  /** 当前题集标签是否显示题目视图：隐藏时保持挂载，避免切回时重新加载配图（ADR-0110）。 */
  active?: boolean;
  onDocumentChange?: (document: ExamDocument) => void;
  onError?: (message: string) => void;
  /** 打印根里的题目视图：即使不走 startPrint 也强制图片立即加载（错题集批量打印）。 */
  eagerImages?: boolean;
}) {
  const [mode, setMode] = useState<ViewMode>(props.initialMode ?? "full");
  const active = props.active !== false;

  // 题集标签（整理结果/全部题目/原始页面）切换时不再重建组件，只同步视图模式（ADR-0110）
  useEffect(() => {
    if (props.initialMode) setMode(props.initialMode);
  }, [props.initialMode]);
  const [printing, setPrinting] = useState(false);
  const [printMode, setPrintMode] = useState<ViewMode>("full");
  const [printSelection, setPrintSelection] = useState<string[] | null>(null);
  const printOwnerId = useRef(`exam-print-${Math.random().toString(36).slice(2)}`);
  const [editMode, setEditMode] = useState(false);
  const [cleaned, setCleaned] = useState(true);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [editingBlockId, setEditingBlockId] = useState<string | null>(null);
  const [editBlockText, setEditBlockText] = useState("");
  const [addingAfter, setAddingAfter] = useState<{ containerId: string; afterBlockId: string | null } | null>(null);
  const [addingText, setAddingText] = useState("");

  useEffect(() => {
    const onOtherPrint = (event: Event) => {
      if ((event as CustomEvent<string>).detail !== printOwnerId.current) {
        setPrinting(false);
      }
    };
    const onAfterPrint = () => setPrinting(false);
    window.addEventListener("triagedeck:print-start", onOtherPrint);
    window.addEventListener("afterprint", onAfterPrint);
    return () => {
      window.removeEventListener("triagedeck:print-start", onOtherPrint);
      window.removeEventListener("afterprint", onAfterPrint);
    };
  }, []);

  const pages = useMemo(() => props.document.pages ?? [], [props.document]);
  const removedIds = useMemo(() => new Set(props.document.removedIds ?? []), [props.document]);

  // 提前缓存所有配图 objectURL：打印要求在用户手势内同步调用 window.print()（ADR-0135），
  // 打印根首帧只能同步命中缓存，晚加载的图片会退化成占位文案。
  useEffect(() => {
    void preloadExamDocumentAssets(props.taskId, props.document);
  }, [props.taskId, props.document]);
  const isRemoved = (id: string | null | undefined) => !!id && removedIds.has(id);

  const questionInScope = (question: ExamQuestion, scope: ViewMode) => {
    if (scope === "full") return true;
    if (isRemoved(question.id)) return false;
    return scope === "kept" || question.status === "WRONG";
  };
  const sectionInScope = (section: ExamSection, scope: ViewMode) => {
    if (section.kind === "part") return scope === "full";
    if (scope === "full") return true;
    if (isRemoved(section.id)) return false;
    const questions = section.questions.filter(question => questionInScope(question, scope));
    if (scope === "wrong") return questions.length > 0;
    return questions.length > 0 || (section.questions.length === 0 && section.shared.length > 0);
  };
  const { keptCount, wrongCount } = useMemo(() => {
    let kept = 0;
    let wrong = 0;
    for (const page of pages) {
      for (const section of page.sections) {
        if (section.kind === "part" || removedIds.has(section.id ?? "")) continue;
        const keptQuestions = section.questions.filter(question => !removedIds.has(question.id)).length;
        if (keptQuestions > 0) kept += keptQuestions;
        else if (section.questions.length === 0 && section.shared.length > 0) kept += 1;
        wrong += section.questions.filter(
          question => !removedIds.has(question.id) && question.status === "WRONG",
        ).length;
      }
    }
    return { keptCount: kept, wrongCount: wrong };
  }, [pages, removedIds]);

  const selectableQuestions = useMemo(
    () =>
      pages.flatMap(page =>
        page.sections.flatMap(section =>
          section.kind === "part" || (section.id && removedIds.has(section.id))
            ? []
            : section.questions.filter(question =>
                mode === "wrong"
                  ? !removedIds.has(question.id) && question.status === "WRONG"
                  : !removedIds.has(question.id),
              ),
        ),
      ),
    [pages, mode, removedIds],
  );
  const selectableIds = useMemo(
    () => new Set(selectableQuestions.map(question => question.id)),
    [selectableQuestions],
  );
  const selectedSet = useMemo(
    () => new Set(selectedIds.filter(id => selectableIds.has(id))),
    [selectedIds, selectableIds],
  );
  const allSelected = selectableQuestions.length > 0
    && selectableQuestions.every(question => selectedSet.has(question.id));

  const toggleSelected = (questionId: string, checked: boolean) => {
    setSelectedIds(prev => {
      const next = new Set(prev);
      if (checked) next.add(questionId);
      else next.delete(questionId);
      return [...next].filter(id => selectableIds.has(id));
    });
  };

  const toggleAllSelected = (checked: boolean) => {
    setSelectedIds(checked ? [...selectableIds] : []);
  };

  const toggleEditMode = () => {
    setEditingBlockId(null);
    setAddingAfter(null);
    setAddingText("");
    setEditMode(prev => !prev);
  };

  const toggleRemoved = async (targetId: string, removed: boolean) => {
    if (busyId) return;
    setBusyId(targetId);
    try {
      const next = await learnApi.setExamDocumentRemoved(props.taskId, targetId, removed);
      props.onDocumentChange?.(next);
    } catch (e) {
      props.onError?.(learnErrorMessage(e));
    } finally {
      setBusyId(null);
    }
  };

  const setQuestionStatus = async (
    questionId: string,
    status: "WRONG" | "CORRECT" | "UNSURE" | null,
  ) => {
    if (busyId) return;
    setBusyId(questionId);
    try {
      const next = await learnApi.setExamQuestionStatus(props.taskId, questionId, status);
      props.onDocumentChange?.(next);
    } catch (e) {
      props.onError?.(learnErrorMessage(e));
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
      props.onError?.(learnErrorMessage(e));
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
      props.onError?.(learnErrorMessage(e));
    } finally {
      setBusyId(null);
    }
  };

  const startEditBlock = (block: ExamBlock, text: string) => {
    setEditingBlockId(block.id);
    setEditBlockText(text);
  };

  const setBlockHandwriting = async (blockId: string, restore: boolean) => {
    if (busyId) return;
    setBusyId(blockId);
    try {
      const next = await learnApi.setExamBlockHandwriting(props.taskId, blockId, restore);
      props.onDocumentChange?.(next);
    } catch (e) {
      props.onError?.(learnErrorMessage(e));
    } finally {
      setBusyId(null);
    }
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
      props.onError?.(learnErrorMessage(e));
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
    showCleaned: boolean,
    printable = false,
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
                  <ExamImage
                    taskId={props.taskId}
                    assetId={imageBlock.assetId ?? ""}
                    eager={printable || props.eagerImages === true}
                  />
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
      const displayText = showCleaned ? (block.cleanText ?? block.text) : block.text;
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
              <QuestionTextView text={displayText} />
            </div>
          )}
          {editable && !isEditing && renderBlockActions(block, containerId, displayText)}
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

  const renderBlockActions = (block: ExamBlock, containerId: string, displayText?: string): ReactNode => {
    if (!block.id) return null;
    const isImage = block.kind === "image";
    const busy = busyId === block.id;
    const restored = (props.document.handwritingRestoredIds ?? []).includes(block.id);
    return (
      <div className="exam-block-actions no-print">
        {!isImage && (
          <button
            type="button"
            className="learn-link-button"
            disabled={busy}
            onClick={() => startEditBlock(block, displayText ?? block.text ?? "")}
          >
            编辑
          </button>
        )}
        {!isImage && block.type !== "table" && (block.cleanText != null || restored) && (
          <button
            type="button"
            className="learn-link-button"
            disabled={busy}
            onClick={() => void setBlockHandwriting(block.id!, !restored)}
          >
            {restored ? "隐藏手写" : "保留手写"}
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

  const startPrint = (scope: ViewMode, selection: string[] | null = null) => {
    window.dispatchEvent(new CustomEvent("triagedeck:print-start", { detail: printOwnerId.current }));
    flushSync(() => {
      setPrintMode(scope);
      setPrintSelection(selection);
      setPrinting(true);
    });
    // 移动端浏览器只允许在用户手势调用栈内同步触发打印，延迟到 setTimeout 会丢失用户激活导致点击无反应（ADR-0135）
    try {
      window.print();
    } catch {
      // 某些移动端 WebView 不支持打印时忽略
    }
  };

  const renderQuestion = (
    question: ExamQuestion,
    index: number,
    scope: ViewMode,
    printable: boolean,
    showCleaned: boolean,
  ): ReactNode => {
    const removed = isRemoved(question.id);
    if (removed && (printable || scope !== "full")) return null;
    const selectable = (scope === "kept" || scope === "wrong") && !printable && !removed;
    const source = sourceLabel(question.statusSource);
    const label = statusLabel(question.status);
    return (
      <div
        key={question.id}
        className={`exam-question${removed ? " exam-question-is-removed" : ""}`}
      >
        {!printable && (
          <div className="exam-question-head no-print">
            {selectable && (
              <label className="exam-question-check" title="选择打印">
                <input
                  type="checkbox"
                  checked={selectedSet.has(question.id)}
                  onChange={event => toggleSelected(question.id, event.target.checked)}
                  aria-label={`选择第 ${question.number || index + 1} 题`}
                />
              </label>
            )}
            <span className="exam-question-label">
              {question.number ? `第 ${question.number} 题` : `第 ${index + 1} 题`}
            </span>
            {label && (question.status === "WRONG" || editMode || question.statusSource === "OVERRIDE") && (
              <span className={`exam-question-status exam-status-${(question.status ?? "").toLowerCase()}`}>
                {question.status === "WRONG" ? "错题" : label}
                {source ? ` · ${source}` : ""}
              </span>
            )}
            {removed && <span className="exam-question-removed-tag">已移除</span>}
            {editMode && (
              <>
                <button
                  type="button"
                  className="learn-link-button"
                  disabled={busyId === question.id}
                  onClick={() => void toggleRemoved(question.id, !removed)}
                >
                  {busyId === question.id ? "保存中…" : removed ? "恢复" : "移除"}
                </button>
                {question.status !== "WRONG" && (
                  <button
                    type="button"
                    className="learn-link-button"
                    disabled={busyId === question.id}
                    onClick={() => void setQuestionStatus(question.id, "WRONG")}
                  >
                    标记错题
                  </button>
                )}
                {question.status !== "CORRECT" && (
                  <button
                    type="button"
                    className="learn-link-button"
                    disabled={busyId === question.id}
                    onClick={() => void setQuestionStatus(question.id, "CORRECT")}
                  >
                    标为正确
                  </button>
                )}
                {question.statusSource === "OVERRIDE" && (
                  <button
                    type="button"
                    className="learn-link-button"
                    disabled={busyId === question.id}
                    onClick={() => void setQuestionStatus(question.id, null)}
                  >
                    恢复自动
                  </button>
                )}
              </>
            )}
          </div>
        )}
        {removed ? (
          <div className="exam-question-removed-note">已移除，不显示在全部题目与打印中。</div>
        ) : (
          renderBlocks(question.blocks, "question", question.id, editMode && !printable, removedIds, showCleaned, printable)
        )}
      </div>
    );
  };

  const renderSection = (
    section: ExamSection,
    sectionIndex: number,
    scope: ViewMode,
    printable: boolean,
    selection: Set<string> | null = null,
    showCleaned = false,
  ): ReactNode => {
    const isPart = section.kind === "part";
    const sectionRemoved = isRemoved(section.id);
    if (isPart) {
      if (scope !== "full") return null;
      return (
        <div key={sectionIndex} className="exam-part">
          {section.title && <h3 className="exam-part-title">{section.title}</h3>}
          {section.shared.length > 0 && (
            <div className="exam-materials">
              {renderBlocks(section.shared, "materials", section.id ?? `part-${sectionIndex}`, editMode && !printable, removedIds, showCleaned, printable)}
            </div>
          )}
        </div>
      );
    }
    if (sectionRemoved && (scope !== "full" || printable)) return null;
    let questions = section.questions.filter(question => questionInScope(question, scope));
    if (selection) {
      questions = questions.filter(question => selection.has(question.id));
      if (questions.length === 0) return null;
    }
    if (scope === "kept" && questions.length === 0
      && !(section.questions.length === 0 && section.shared.length > 0)) {
      return null;
    }
    if (scope === "wrong" && questions.length === 0) return null;
    const containerId = section.id ?? `section-${sectionIndex}`;
    return (
      <section key={sectionIndex} className={`exam-section${sectionRemoved ? " exam-section-is-removed" : ""}`}>
        {(section.title || (!printable && section.id && editMode)) && (
          <div className="exam-section-head">
            {section.title && <h4 className="exam-section-title">{section.title}</h4>}
            {sectionRemoved && <span className="exam-question-removed-tag">已移除</span>}
            {!printable && editMode && section.id && (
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
          <div className="exam-question-removed-note">已移除，不显示在全部题目与打印中。</div>
        ) : (
          <>
            {section.shared.length > 0 && (
              <div className="exam-materials">
                {renderBlocks(section.shared, "materials", containerId, editMode && !printable, removedIds, showCleaned, printable)}
              </div>
            )}
            {questions.map((question, questionIndex) =>
              renderQuestion(question, questionIndex, scope, printable, showCleaned),
            )}
          </>
        )}
      </section>
    );
  };

  const renderDocument = (
    scope: ViewMode,
    printable: boolean,
    selection: Set<string> | null = null,
  ): ReactNode => {
    const showCleaned = scope !== "full" && cleaned;
    return (
    <div className="exam-document-content">
      {pages.map(page => {
        const sections = page.sections
          .filter(section => sectionInScope(section, scope))
          .filter(section =>
            !selection || section.questions.some(question => selection.has(question.id)),
          );
        if (scope !== "full" && sections.length === 0) return null;
        return (
          <article key={page.imageId} className="exam-page">
            {scope === "full" && page.decorations.length > 0 && (
              <div className="exam-decorations">
                {renderBlocks(page.decorations, "decoration", page.imageId, false, removedIds, showCleaned, printable)}
              </div>
            )}
            {scope === "full" && renderBlocks(page.intro, "intro", page.imageId, false, removedIds, showCleaned, printable)}
            {sections.map((section, sectionIndex) =>
              renderSection(section, sectionIndex, scope, printable, selection, showCleaned),
            )}
          </article>
        );
      })}
    </div>
    );
  };

  const printContent = () =>
    renderDocument(printMode, true, printSelection ? new Set(printSelection) : null);

  // 视图主体按数据/编辑状态缓存：切换题集标签（active）或不相关状态变化时复用同一元素，
  // React 直接跳过整棵题目树的协调，避免多页多题时卡顿（ADR-0111）。
  const documentBody = useMemo(
    () =>
      pages.length === 0
        ? <p className="empty">还没有可复原的题目内容，请先识别图片。</p>
        : mode === "wrong" && wrongCount === 0
          ? <p className="empty">还没有标记为错题的题目。</p>
          : renderDocument(mode, false),
    // eslint-disable-next-line react-hooks/exhaustive-deps -- renderDocument 闭包依赖下方显式列出的状态与 props
    [
      pages,
      mode,
      wrongCount,
      editMode,
      cleaned,
      selectedIds,
      busyId,
      editingBlockId,
      editBlockText,
      addingAfter,
      addingText,
      props.document,
      props.taskId,
      props.onDocumentChange,
      props.onError,
    ],
  );

  const title = props.showModeSwitch === false
    ? (mode === "wrong" ? `整理结果（${wrongCount} 题）` : `全部题目（${keptCount} 题）`)
    : `原始页面（${pages.length} 页）`;
  const selectableMode = mode === "kept" || mode === "wrong";
  const visibleCount = mode === "wrong" ? wrongCount : keptCount;

  return (
    <section className="learn-exam-document" style={active ? undefined : { display: "none" }}>
      <div className="wrong-book-toolbar no-print">
        <div className="exam-view-controls">
          <h3>{title}</h3>
          {props.showModeSwitch !== false && (
            <div className="exam-view-tabs" role="tablist" aria-label="题目视图">
              <button
                type="button"
                role="tab"
                aria-selected={mode === "full"}
                className={mode === "full" ? "learn-primary" : "learn-secondary"}
                onClick={() => setMode("full")}
              >
                原始页面
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={mode === "kept"}
                className={mode === "kept" ? "learn-primary" : "learn-secondary"}
                onClick={() => setMode("kept")}
              >
                全部题目（{keptCount} 题）
              </button>
            </div>
          )}
        </div>
        <div className="exam-toolbar-actions">
          {selectableMode && (
            <label className="exam-select-all no-print" title="全选/取消全选">
              <input
                type="checkbox"
                checked={allSelected}
                disabled={selectableQuestions.length === 0}
                onChange={event => toggleAllSelected(event.target.checked)}
              />
              全选
            </label>
          )}
          {selectableMode && (
            <button
              className="learn-secondary"
              onClick={() => startPrint(mode, [...selectedSet])}
              disabled={selectedSet.size === 0}
            >
              打印所选（{selectedSet.size} 题）
            </button>
          )}
          <button
            className="learn-secondary"
            onClick={() => startPrint(mode)}
            disabled={pages.length === 0 || visibleCount === 0}
          >
            {mode === "kept"
              ? `打印全部题目（${keptCount} 题）`
              : mode === "wrong" ? `打印整理结果（${wrongCount} 题）` : "打印原始页面"}
          </button>
        </div>
      </div>
      {documentBody}
      {active && props.moreActionsHost && createPortal(
        <div className="annotator-more-actions-body exam-more-actions">
          {selectableMode && (
            <button
              type="button"
              className="learn-secondary"
              aria-pressed={!cleaned}
              title={cleaned ? "显示题目图片上的手写答案" : "隐藏题目图片上的手写答案"}
              onClick={() => setCleaned(prev => !prev)}
            >
              {cleaned ? "显示手写答案" : "隐藏手写答案"}
            </button>
          )}
          <button
            type="button"
            className={editMode ? "learn-primary" : "learn-secondary"}
            onClick={toggleEditMode}
            disabled={pages.length === 0}
          >
            {editMode ? "退出编辑" : "编辑内容"}
          </button>
        </div>,
        props.moreActionsHost,
      )}
      {printing && createPortal(
        <div className="learn-print-root exam-print-root">{printContent()}</div>,
        document.body,
      )}
    </section>
  );
}

const ExamImage = memo(function ExamImage(props: { taskId: string; assetId: string; eager?: boolean }) {
  // 首帧同步命中缓存（打印根新挂载时立即出图），未命中再异步加载
  const [url, setUrl] = useState<string | null>(
    () => cachedExamAssetUrl(props.taskId, props.assetId),
  );
  useEffect(() => {
    if (url) return;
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
  }, [props.taskId, props.assetId, url]);
  if (!url) {
    return <span className="exam-image-placeholder">图片加载中…</span>;
  }
  return (
    <img
      src={url}
      alt="题目配图"
      className="exam-image"
      loading={props.eager ? "eager" : "lazy"}
      decoding={props.eager ? "sync" : "async"}
    />
  );
});
