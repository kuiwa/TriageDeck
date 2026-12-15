import { useEffect, useMemo, useRef, useState } from "react";
import { learnApi, type Annotation, type Chapter, type ImageDiagnostics, type Task } from "../api";

/**
 * 在原图上查看/标注错题（ADR-0051 / ADR-0052）。
 * - 默认查看模式（可缩放查看），点「编辑标注」才进入编辑；「退出编辑」丢弃未保存改动。
 * - 框坐标以相对宽高的 0..1 存储；拖动/缩放只是本地预览，点「保存修改」才提交。
 * - 四角均可拖拽缩放；未选中任何标记时不显示错题编辑框。
 * - 可按 全部 / 只看错误 / 只看正确 / 隐藏标记 筛选，隐藏后可看原图。
 */

const ERROR_TYPES = ["计算错误", "概念错误", "审题错误", "书写错误", "其他"];
const QUESTION_TYPES = ["选择", "填空", "计算", "解答", "阅读", "写作", "听力", "实验", "其他", "未分类"];

type Mode = "view" | "edit";
type Filter = "all" | "wrong" | "correct" | "hidden";
type Corner = "nw" | "ne" | "sw" | "se";

interface Draft {
  x: number;
  y: number;
  w: number;
  h: number;
}

const MIN_BOX = 0.01;
const LOW_CONFIDENCE = 0.75;
const MIN_ZOOM = 1;
const MAX_ZOOM = 3;
const ZOOM_STEP = 0.25;

type BoxInteraction = {
  kind: "move" | "resize";
  id: string;
  corner?: Corner;
  start: { x: number; y: number };
  origin: Draft;
};

export function AnnotationCanvas(props: {
  task: Task;
  modelId?: string;
  useModel?: boolean;
  useRedInk?: boolean;
  onChanged: () => Promise<void>;
  onError: (message: string) => void;
}) {
  const { task } = props;
  const [imageIndex, setImageIndex] = useState(0);
  const [imageUrl, setImageUrl] = useState<string | null>(null);
  const [mode, setMode] = useState<Mode>("view");
  const [zoom, setZoom] = useState(1);
  const [filter, setFilter] = useState<Filter>("all");
  const [showOcrBoxes, setShowOcrBoxes] = useState(false);
  const [showRedClusters, setShowRedClusters] = useState(false);
  const [showDiagnostics, setShowDiagnostics] = useState(false);
  const [diagnostics, setDiagnostics] = useState<ImageDiagnostics | null>(null);
  const [diagnosticsError, setDiagnosticsError] = useState("");
  const [singleBusy, setSingleBusy] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [draft, setDraft] = useState<Draft | null>(null);
  const [pending, setPending] = useState<{ id: string; box: Draft } | null>(null);
  const [label, setLabel] = useState("");
  const [stem, setStem] = useState("");
  const [errorType, setErrorType] = useState(ERROR_TYPES[0]);
  const [questionType, setQuestionType] = useState(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
  const [chapterId, setChapterId] = useState("");
  const [chapters, setChapters] = useState<Chapter[]>([]);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const dragStart = useRef<{ x: number; y: number } | null>(null);
  const interaction = useRef<BoxInteraction | null>(null);
  const pendingRef = useRef<{ id: string; box: Draft } | null>(null);

  const image = task.images[imageIndex] ?? null;
  const selected = useMemo(
    () => task.annotations.find(annotation => annotation.id === selectedId) ?? null,
    [task.annotations, selectedId],
  );

  const resetEditingState = () => {
    setSelectedId(null);
    setDraft(null);
    setPending(null);
    pendingRef.current = null;
    interaction.current = null;
    dragStart.current = null;
    setLabel("");
    setStem("");
    setErrorType(ERROR_TYPES[0]);
    setQuestionType(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
    setChapterId("");
  };

  useEffect(() => {
    setMode("view");
    setZoom(1);
    setImageIndex(0);
    resetEditingState();
  }, [task.id]);

  useEffect(() => {
    if (!image) {
      setImageUrl(null);
      return;
    }
    let revoked: string | null = null;
    let active = true;
    void learnApi
      .imageBlob(task.id, image.id)
      .then(blob => {
        if (!active) return;
        revoked = URL.createObjectURL(blob);
        setImageUrl(revoked);
      })
      .catch(e => props.onError(e instanceof Error ? e.message : String(e)));
    return () => {
      active = false;
      if (revoked) URL.revokeObjectURL(revoked);
    };
  }, [task.id, image?.id]);

  // 只列出当前任务绑定教材的章节（ADR-0052 #68b）
  useEffect(() => {
    let active = true;
    void learnApi
      .taskChapters(task.id)
      .then(list => {
        if (active) setChapters(list);
      })
      .catch(() => {
        if (active) setChapters([]);
      });
    return () => {
      active = false;
    };
  }, [task.id]);

  // 诊断数据（ADR-0054 #80）：随图片与任务更新时间刷新
  useEffect(() => {
    if (!image) {
      setDiagnostics(null);
      return;
    }
    let active = true;
    setDiagnosticsError("");
    void learnApi
      .imageDiagnostics(task.id, image.id)
      .then(result => {
        if (active) setDiagnostics(result);
      })
      .catch(() => {
        if (active) {
          setDiagnostics(null);
          setDiagnosticsError("诊断数据不可用（重新识别后生成）");
        }
      });
    return () => {
      active = false;
    };
  }, [task.id, image?.id, task.updatedAt, task.annotations.length]);

  const ratio = (clientX: number, clientY: number) => {
    const rect = surfaceRef.current?.getBoundingClientRect();
    if (!rect) return { x: 0, y: 0 };
    return {
      x: Math.min(Math.max((clientX - rect.left) / rect.width, 0), 1),
      y: Math.min(Math.max((clientY - rect.top) / rect.height, 0), 1),
    };
  };

  const updatePending = (value: { id: string; box: Draft } | null) => {
    pendingRef.current = value;
    setPending(value);
  };

  const clamp = (value: number, min: number, max: number) => Math.min(Math.max(value, min), max);

  const exitEdit = () => {
    setMode("view");
    resetEditingState();
  };

  const onPointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!image || mode !== "edit") return;
    const point = ratio(event.clientX, event.clientY);
    dragStart.current = point;
    setDraft({ x: point.x, y: point.y, w: 0, h: 0 });
    setSelectedId(null);
    updatePending(null);
    event.currentTarget.setPointerCapture(event.pointerId);
  };

  const resizeBox = (active: BoxInteraction, point: { x: number; y: number }): Draft => {
    const o = active.origin;
    let x1 = o.x;
    let y1 = o.y;
    let x2 = o.x + o.w;
    let y2 = o.y + o.h;
    const dx = point.x - active.start.x;
    const dy = point.y - active.start.y;
    const corner = active.corner ?? "se";
    if (corner === "nw" || corner === "sw") x1 = clamp(o.x + dx, 0, x2 - MIN_BOX);
    if (corner === "ne" || corner === "se") x2 = clamp(o.x + o.w + dx, x1 + MIN_BOX, 1);
    if (corner === "nw" || corner === "ne") y1 = clamp(o.y + dy, 0, y2 - MIN_BOX);
    if (corner === "sw" || corner === "se") y2 = clamp(o.y + o.h + dy, y1 + MIN_BOX, 1);
    return { x: x1, y: y1, w: x2 - x1, h: y2 - y1 };
  };

  const onPointerMove = (event: React.PointerEvent<HTMLDivElement>) => {
    if (mode !== "edit") return;
    const active = interaction.current;
    const point = ratio(event.clientX, event.clientY);
    if (active) {
      let box: Draft;
      if (active.kind === "move") {
        box = {
          x: clamp(active.origin.x + point.x - active.start.x, 0, 1 - active.origin.w),
          y: clamp(active.origin.y + point.y - active.start.y, 0, 1 - active.origin.h),
          w: active.origin.w,
          h: active.origin.h,
        };
      } else {
        box = resizeBox(active, point);
      }
      updatePending({ id: active.id, box });
      return;
    }
    const start = dragStart.current;
    if (!start) return;
    setDraft({
      x: Math.min(start.x, point.x),
      y: Math.min(start.y, point.y),
      w: Math.abs(point.x - start.x),
      h: Math.abs(point.y - start.y),
    });
  };

  const onPointerUp = () => {
    if (mode !== "edit") return;
    const active = interaction.current;
    interaction.current = null;
    if (active) {
      const edited = pendingRef.current;
      const annotation = task.annotations.find(item => item.id === active.id);
      if (!edited || !annotation
        || (edited.box.x === annotation.x && edited.box.y === annotation.y
          && edited.box.w === annotation.w && edited.box.h === annotation.h)) {
        updatePending(null);
      }
      return;
    }
    dragStart.current = null;
    if (draft && (draft.w < MIN_BOX || draft.h < MIN_BOX)) {
      setDraft(null);
    }
  };

  const saveDraft = async () => {
    if (!image || !draft || !label.trim()) {
      props.onError("请先框选区域并填写错题描述");
      return;
    }
    try {
      const point = chapters.find(chapter => chapter.id === chapterId)?.knowledgePoints[0]?.id ?? null;
      await learnApi.addAnnotation(task.id, {
        imageId: image.id,
        x: draft.x,
        y: draft.y,
        w: draft.w,
        h: draft.h,
        label: label.trim(),
        errorType,
        questionType,
        status: "WRONG",
        stem: stem.trim(),
        chapterId: chapterId || null,
        knowledgePointId: point,
      });
      setDraft(null);
      setLabel("");
      setStem("");
      setQuestionType(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const saveSelected = async () => {
    if (!selected || !label.trim()) return;
    try {
      const box = pending && pending.id === selected.id
        ? pending.box
        : { x: selected.x, y: selected.y, w: selected.w, h: selected.h };
      const keepKnowledgePoint = chapterId === (selected.chapterId ?? "");
      await learnApi.updateAnnotation(task.id, selected.id, {
        imageId: selected.imageId,
        x: box.x,
        y: box.y,
        w: box.w,
        h: box.h,
        label: label.trim(),
        errorType,
        questionType,
        status: selected.status,
        stem: stem.trim(),
        chapterId: chapterId || null,
        knowledgePointId: keepKnowledgePoint ? selected.knowledgePointId : null,
      });
      updatePending(null);
      setSelectedId(null);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const toggleWrong = async () => {
    if (!selected) return;
    const nextStatus: "WRONG" | "CORRECT" = selected.status === "WRONG" ? "CORRECT" : "WRONG";
    const nextLabel = nextStatus === "WRONG" && selected.label === "题目" ? "错题" : selected.label;
    try {
      await learnApi.updateAnnotation(task.id, selected.id, {
        imageId: selected.imageId,
        x: selected.x,
        y: selected.y,
        w: selected.w,
        h: selected.h,
        label: nextLabel,
        errorType: selected.errorType,
        questionType: selected.questionType,
        status: nextStatus,
        stem: selected.stem ?? "",
        chapterId: selected.chapterId,
        knowledgePointId: selected.knowledgePointId,
      });
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const undoPending = () => {
    updatePending(null);
  };

  const removeSelected = async () => {
    if (!selected) return;
    try {
      await learnApi.deleteAnnotation(task.id, selected.id);
      updatePending(null);
      setSelectedId(null);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const pick = (annotation: Annotation) => {
    if (mode !== "edit") return;
    setSelectedId(annotation.id);
    setDraft(null);
    updatePending(null);
    setLabel(annotation.label);
    setStem(annotation.stem ?? "");
    setErrorType(annotation.errorType || ERROR_TYPES[0]);
    setQuestionType(annotation.questionType || "未分类");
    setChapterId(annotation.chapterId ?? "");
  };

  const startBoxInteraction = (
    event: React.PointerEvent<HTMLElement>,
    annotation: Annotation,
    kind: "move" | "resize",
    corner?: Corner,
  ) => {
    if (mode !== "edit") return;
    event.stopPropagation();
    const origin = { x: annotation.x, y: annotation.y, w: annotation.w, h: annotation.h };
    interaction.current = {
      kind,
      id: annotation.id,
      corner,
      start: ratio(event.clientX, event.clientY),
      origin,
    };
    pick(annotation);
    updatePending({ id: annotation.id, box: origin });
    event.currentTarget.setPointerCapture(event.pointerId);
  };

  if (task.images.length === 0) {
    return <p className="empty">还没有图片，先上传已批改的试卷或作业照片。</p>;
  }

  const activeImageAnnotations = task.annotations.filter(annotation => annotation.imageId === image?.id);
  const visibleAnnotations = activeImageAnnotations.filter(annotation => {
    if (filter === "hidden") return false;
    if (filter === "all") return true;
    if (filter === "wrong") return annotation.status !== "CORRECT";
    return annotation.status === "CORRECT";
  });
  const zoomIn = () => setZoom(prev => Math.min(MAX_ZOOM, Number((prev + ZOOM_STEP).toFixed(2))));
  const zoomOut = () => setZoom(prev => Math.max(MIN_ZOOM, Number((prev - ZOOM_STEP).toFixed(2))));

  const analyzeCurrentImage = async () => {
    if (!image || singleBusy) return;
    setSingleBusy(true);
    try {
      await learnApi.analyzeImage(
        task.id,
        image.id,
        props.modelId,
        props.useModel ?? true,
        props.useRedInk ?? true,
      );
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    } finally {
      setSingleBusy(false);
    }
  };

  return (
    <div className="annotator">
      <div className="annotator-tabs">
        {task.images.map((item, index) => (
          <button
            key={item.id}
            className={index === imageIndex ? "active" : ""}
            onClick={() => {
              setImageIndex(index);
              setZoom(1);
              setSelectedId(null);
              setDraft(null);
              updatePending(null);
              interaction.current = null;
              dragStart.current = null;
            }}
          >
            第 {item.ordinal} 张
            {(() => {
              const count = task.annotations.filter(
                annotation => annotation.imageId === item.id && annotation.status === "WRONG",
              ).length;
              return count > 0 ? ` · 错 ${count}` : "";
            })()}
          </button>
        ))}
      </div>

      <div className="annotator-toolbar">
        <div className="annotator-zoom">
          <button onClick={zoomOut} disabled={zoom <= MIN_ZOOM} title="缩小">
            －
          </button>
          <span>{Math.round(zoom * 100)}%</span>
          <button onClick={zoomIn} disabled={zoom >= MAX_ZOOM} title="放大">
            ＋
          </button>
          <button onClick={() => setZoom(1)} disabled={zoom === 1}>
            适应宽度
          </button>
        </div>
        <div className="annotator-mode">
          <button
            className="learn-secondary"
            disabled={singleBusy || task.status === "ANALYZING"}
            onClick={() => void analyzeCurrentImage()}
            title="只重新识别当前这一张图片，不影响其他图片"
          >
            {singleBusy ? "识别本张中…" : "识别本张"}
          </button>
          {mode === "view" ? (
            <>
              <span className="learn-hint">查看模式：可缩放查看题目，点「编辑标注」修改框与描述。</span>
              <button className="learn-primary" onClick={() => setMode("edit")}>
                编辑标注
              </button>
            </>
          ) : (
            <>
              <span className="learn-hint">编辑模式：拖拽新建/移动/四角缩放框，保存后才会生效。</span>
              <button className="learn-secondary" onClick={exitEdit}>
                退出编辑
              </button>
            </>
          )}
        </div>
      </div>

      <div className="annotator-filters">
        {(
          [
            ["all", "全部"],
            ["wrong", "只看错误"],
            ["correct", "只看正确"],
            ["hidden", "隐藏标记"],
          ] as [Filter, string][]
        ).map(([value, text]) => (
          <button
            key={value}
            className={filter === value ? "active" : ""}
            onClick={() => setFilter(value)}
          >
            {text}
          </button>
        ))}
      </div>

      <div className="annotator-legend">
        <span className="legend-item legend-model">AI 标注</span>
        <span className="legend-item legend-low">待确认</span>
        <span className="legend-item legend-manual">手工</span>
        <span className="legend-item legend-correct">正确题</span>
      </div>

      <div className="annotator-debug">
        <label>
          <input
            type="checkbox"
            checked={showOcrBoxes}
            onChange={e => setShowOcrBoxes(e.target.checked)}
          />
          <span>显示 OCR 框</span>
        </label>
        <label>
          <input
            type="checkbox"
            checked={showRedClusters}
            onChange={e => setShowRedClusters(e.target.checked)}
          />
          <span>显示红迹</span>
        </label>
        <label>
          <input
            type="checkbox"
            checked={showDiagnostics}
            onChange={e => setShowDiagnostics(e.target.checked)}
          />
          <span>显示识别诊断</span>
        </label>
        {diagnosticsError && <span className="learn-hint">{diagnosticsError}</span>}
      </div>

      <div className="annotator-viewport">
        <div
          ref={surfaceRef}
          className={`annotator-surface ${mode === "edit" ? "editing" : "viewing"}`}
          style={{ width: `${zoom * 100}%` }}
          onPointerDown={onPointerDown}
          onPointerMove={onPointerMove}
          onPointerUp={onPointerUp}
          onPointerCancel={onPointerUp}
        >
          {imageUrl && <img src={imageUrl} alt={`试卷第 ${image?.ordinal} 页`} draggable={false} />}
          {visibleAnnotations.map(annotation => {
            const box = pending?.id === annotation.id ? pending.box : annotation;
            const selectedBox = annotation.id === selectedId;
            const lowConfidence = annotation.source === "MODEL" && annotation.confidence < LOW_CONFIDENCE;
            const sourceClass = annotation.source === "MODEL" ? "model" : "manual";
            const statusClass = annotation.status === "CORRECT" ? " correct"
              : annotation.status === "UNSURE" ? " unsure" : "";
            const badge = annotation.status === "CORRECT"
              ? "正确"
              : annotation.source === "MODEL" ? (lowConfidence ? "AI·待确认" : "AI") : "手工";
            return (
              <div
                key={annotation.id}
                className={`box ${sourceClass}${statusClass}${selectedBox ? " selected" : ""}${lowConfidence ? " low" : ""}`}
                style={{
                  left: `${box.x * 100}%`,
                  top: `${box.y * 100}%`,
                  width: `${box.w * 100}%`,
                  height: `${box.h * 100}%`,
                }}
                onPointerDown={event => startBoxInteraction(event, annotation, "move")}
              >
                <span>{annotation.label}</span>
                <em className="box-badge">{badge}</em>
                {selectedBox && mode === "edit" && (
                  <>
                    {(["nw", "ne", "sw", "se"] as Corner[]).map(corner => (
                      <i
                        key={corner}
                        className={`box-handle ${corner}`}
                        onPointerDown={event => startBoxInteraction(event, annotation, "resize", corner)}
                      />
                    ))}
                  </>
                )}
              </div>
            );
          })}
          {draft && mode === "edit" && (
            <div
              className="box draft"
              style={{
                left: `${draft.x * 100}%`,
                top: `${draft.y * 100}%`,
                width: `${draft.w * 100}%`,
                height: `${draft.h * 100}%`,
              }}
            />
          )}
          {showOcrBoxes &&
            diagnostics?.ocrBlocks.map((box, index) => (
              <div
                key={`ocr-${index}`}
                className="diag-box ocr"
                style={{
                  left: `${box.x * 100}%`,
                  top: `${box.y * 100}%`,
                  width: `${box.w * 100}%`,
                  height: `${box.h * 100}%`,
                }}
              >
                <span>{box.text}</span>
              </div>
            ))}
          {showRedClusters &&
            diagnostics?.redClusters.map((box, index) => (
              <div
                key={`red-${index}`}
                className="diag-box red"
                style={{
                  left: `${box.x * 100}%`,
                  top: `${box.y * 100}%`,
                  width: `${box.w * 100}%`,
                  height: `${box.h * 100}%`,
                }}
              />
            ))}
        </div>
      </div>

      {showDiagnostics && diagnostics && (
        <div className="annotator-diagnostics">
          <div className="diagnostics-grid">
            <span>OCR 标记 {diagnostics.markerCount}</span>
            <span>OCR 块 {diagnostics.ocrBlockCount}</span>
            <span>解析/分组丢弃 {diagnostics.droppedCount}</span>
            <span>题块 {diagnostics.ocrGroupCount}</span>
            <span>候选 {diagnostics.candidateCount}</span>
            <span>红迹簇 {diagnostics.redClusterCount}</span>
          </div>
          {diagnostics.pipelineNote && (
            <p className="learn-hint">诊断备注：{diagnostics.pipelineNote}</p>
          )}
          <details>
            <summary>OCR 原始文本（前 2000 字）</summary>
            <pre className="diagnostics-raw">{diagnostics.rawText.slice(0, 2000) || "（空）"}</pre>
          </details>
        </div>
      )}

      {mode === "edit" && (draft || selected) && (
        <div className="annotator-form">
          <label>
            错题描述
            <input
              value={label}
              onChange={e => setLabel(e.target.value)}
              placeholder="例如：3.5×4 的小数点位置错误"
            />
          </label>
          <label>
            题干（可选，参与教材匹配）
            <textarea
              value={stem}
              onChange={e => setStem(e.target.value)}
              rows={2}
              maxLength={500}
              placeholder="抄写题目原文，比「第3题错了」更容易定位到章节"
            />
          </label>
          <label>
            错因
            <select value={errorType} onChange={e => setErrorType(e.target.value)}>
              {ERROR_TYPES.map(type => (
                <option key={type} value={type}>
                  {type}
                </option>
              ))}
            </select>
          </label>
          <label>
            题型
            <select value={questionType} onChange={e => setQuestionType(e.target.value)}>
              {QUESTION_TYPES.map(type => (
                <option key={type} value={type}>
                  {type}
                </option>
              ))}
            </select>
          </label>
          <label>
            对应章节
            <select value={chapterId} onChange={e => setChapterId(e.target.value)}>
              <option value="">不关联</option>
              {chapters.map(chapter => (
                <option key={chapter.id} value={chapter.id}>
                  {chapter.path}
                </option>
              ))}
            </select>
          </label>
          {draft ? (
            <button className="learn-primary" onClick={() => void saveDraft()}>
              保存新标注
            </button>
          ) : selected ? (
            <>
              <button className="learn-primary" onClick={() => void saveSelected()}>
                保存修改
              </button>
              <button className="learn-secondary" onClick={() => void toggleWrong()}>
                {selected.status === "WRONG" ? "标记为正确" : "标记为错题"}
              </button>
              {pending && pending.id === selected.id && (
                <button className="learn-secondary" onClick={undoPending}>
                  撤销框调整
                </button>
              )}
              <button className="learn-danger" onClick={() => void removeSelected()}>
                删除标注
              </button>
              <span className="learn-hint">拖动框移动、拖四角手柄缩放；未保存前不会写入。</span>
            </>
          ) : null}
        </div>
      )}

      {mode === "edit" && !draft && !selected && (
        <p className="learn-hint">在图片上拖拽框选错题，或点选已有标记后编辑。</p>
      )}

      {activeImageAnnotations.length > 0 && (
        <ul className="annotator-list">
          {activeImageAnnotations.map(annotation => (
            <li
              key={annotation.id}
              className={`${annotation.source === "MODEL" ? "source-model" : "source-manual"}${annotation.status === "CORRECT" ? " source-correct" : ""}${annotation.id === selectedId ? " active" : ""}`}
            >
              <button onClick={() => pick(annotation)}>
                <strong>{annotation.label}</strong>
                <small>
                  {annotation.status === "CORRECT" ? "正确题" : annotation.status === "UNSURE" ? "待确认" : "错题"}
                  {annotation.errorType ? ` · ${annotation.errorType}` : ""}
                  {annotation.questionType ? ` · ${annotation.questionType}` : ""}
                  {annotation.chapterPath ? ` · ${annotation.chapterPath}` : ""}
                  {annotation.source === "MODEL"
                    ? ` · 模型识别 ${Math.round(annotation.confidence * 100)}%`
                    : " · 手工"}
                  {annotation.knowledgePointName ? ` · ${annotation.knowledgePointName}` : ""}
                  {annotation.stem ? " · 含题干" : ""}
                </small>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
