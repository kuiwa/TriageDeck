import { useEffect, useMemo, useRef, useState } from "react";
import { imageObjectUrl, learnApi, type Annotation, type Chapter, type Task } from "../api";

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
type Filter = "wrong" | "deleted" | "hidden";
type Corner = "nw" | "ne" | "sw" | "se";

interface Draft {
  x: number;
  y: number;
  w: number;
  h: number;
}

const MIN_BOX = 0.01;
const LOW_CONFIDENCE = 0.85;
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
  purpose?: string;
  onChanged: () => Promise<void>;
  onError: (message: string) => void;
}) {
  const { task } = props;
  const [imageIndex, setImageIndex] = useState(0);
  const [imageUrl, setImageUrl] = useState<string | null>(null);
  const [mode, setMode] = useState<Mode>("view");
  const [zoom, setZoom] = useState(1);
  const [filter, setFilter] = useState<Filter>("wrong");
  const [hideImage, setHideImage] = useState(false);
  const [singleBusy, setSingleBusy] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [draft, setDraft] = useState<Draft | null>(null);
  const [pendingById, setPendingById] = useState<Record<string, Draft>>({});
  const [label, setLabel] = useState("");
  const [stem, setStem] = useState("");
  const [errorType, setErrorType] = useState(ERROR_TYPES[0]);
  const [questionType, setQuestionType] = useState(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
  const [chapterId, setChapterId] = useState("");
  const [chapters, setChapters] = useState<Chapter[]>([]);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const viewportRef = useRef<HTMLDivElement>(null);
  const dragStart = useRef<{ x: number; y: number } | null>(null);
  const interaction = useRef<BoxInteraction | null>(null);
  const pendingRef = useRef<Record<string, Draft>>({});
  const panRef = useRef<{
    timer: number | null;
    active: boolean;
    startX: number;
    startY: number;
    scrollLeft: number;
    scrollTop: number;
  }>({ timer: null, active: false, startX: 0, startY: 0, scrollLeft: 0, scrollTop: 0 });

  const image = task.images[imageIndex] ?? null;
  const selected = useMemo(
    () => task.annotations.find(annotation => annotation.id === selectedId) ?? null,
    [task.annotations, selectedId],
  );

  const resetEditingState = () => {
    setSelectedId(null);
    setDraft(null);
    setPendingById({});
    pendingRef.current = {};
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
    let active = true;
    void imageObjectUrl(task.id, image.id)
      .then(url => {
        if (active) setImageUrl(url);
      })
      .catch(e => props.onError(e instanceof Error ? e.message : String(e)));
    const next = task.images[imageIndex + 1];
    if (next) {
      void imageObjectUrl(task.id, next.id).catch(() => undefined);
    }
    return () => {
      active = false;
    };
  }, [task.id, image?.id, task.images, imageIndex]);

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

  const ratio = (clientX: number, clientY: number) => {
    const rect = surfaceRef.current?.getBoundingClientRect();
    if (!rect) return { x: 0, y: 0 };
    return {
      x: Math.min(Math.max((clientX - rect.left) / rect.width, 0), 1),
      y: Math.min(Math.max((clientY - rect.top) / rect.height, 0), 1),
    };
  };

  const updatePending = (id: string, box: Draft | null) => {
    const next = { ...pendingRef.current };
    if (box) {
      next[id] = box;
    } else {
      delete next[id];
    }
    pendingRef.current = next;
    setPendingById(next);
  };

  const clamp = (value: number, min: number, max: number) => Math.min(Math.max(value, min), max);

  const exitEdit = () => {
    setMode("view");
    resetEditingState();
  };

  const onPointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!image) return;
    if (mode !== "edit") {
      // 图片查看模式：左键长按后拖动平移图片（ADR-0069 #124）
      if (panRef.current.timer !== null) window.clearTimeout(panRef.current.timer);
      panRef.current = {
        timer: window.setTimeout(() => {
          panRef.current.active = true;
        }, 250),
        active: false,
        startX: event.clientX,
        startY: event.clientY,
        scrollLeft: viewportRef.current?.scrollLeft ?? 0,
        scrollTop: viewportRef.current?.scrollTop ?? 0,
      };
      return;
    }
    const point = ratio(event.clientX, event.clientY);
    dragStart.current = point;
    setDraft({ x: point.x, y: point.y, w: 0, h: 0 });
    setSelectedId(null);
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
    if (mode !== "edit") {
      const pan = panRef.current;
      if (pan.active && viewportRef.current) {
        viewportRef.current.scrollLeft = pan.scrollLeft - (event.clientX - pan.startX);
        viewportRef.current.scrollTop = pan.scrollTop - (event.clientY - pan.startY);
      }
      return;
    }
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
      updatePending(active.id, box);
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
    if (panRef.current.timer !== null) {
      window.clearTimeout(panRef.current.timer);
      panRef.current.timer = null;
    }
    panRef.current.active = false;
    if (mode !== "edit") return;
    const active = interaction.current;
    interaction.current = null;
    if (active) {
      const edited = pendingRef.current[active.id];
      const annotation = task.annotations.find(item => item.id === active.id);
      if (!edited || !annotation
        || (edited.x === annotation.x && edited.y === annotation.y
          && edited.w === annotation.w && edited.h === annotation.h)) {
        updatePending(active.id, null);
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
      const box = pendingById[selected.id]
        ?? { x: selected.x, y: selected.y, w: selected.w, h: selected.h };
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
      updatePending(selected.id, null);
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

  const removeSelected = async () => {
    if (!selected) return;
    try {
      await learnApi.deleteAnnotation(task.id, selected.id);
      updatePending(selected.id, null);
      setSelectedId(null);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const pick = (annotation: Annotation) => {
    if (mode !== "edit" || annotation.status === "DELETED") return;
    setSelectedId(annotation.id);
    setDraft(null);
    setLabel(annotation.label);
    setStem(annotation.stem ?? "");
    setErrorType(annotation.errorType || ERROR_TYPES[0]);
    setQuestionType(annotation.questionType || "未分类");
    setChapterId(annotation.chapterId ?? "");
    // 选中错题标签后自动滚动到图片中该题的位置（ADR-0069 #124）
    window.requestAnimationFrame(() => {
      const target = surfaceRef.current?.querySelector(
        `[data-annotation-id="${annotation.id}"]`,
      );
      target?.scrollIntoView({ block: "center", inline: "center", behavior: "smooth" });
    });
  };

  const startBoxInteraction = (
    event: React.PointerEvent<HTMLElement>,
    annotation: Annotation,
    kind: "move" | "resize",
    corner?: Corner,
  ) => {
    if (mode !== "edit") return;
    event.stopPropagation();
    const origin = pendingById[annotation.id]
      ?? { x: annotation.x, y: annotation.y, w: annotation.w, h: annotation.h };
    interaction.current = {
      kind,
      id: annotation.id,
      corner,
      start: ratio(event.clientX, event.clientY),
      origin,
    };
    pick(annotation);
    updatePending(annotation.id, origin);
    event.currentTarget.setPointerCapture(event.pointerId);
  };

  if (task.images.length === 0) {
    return <p className="empty">还没有图片，先上传已批改的试卷或作业照片。</p>;
  }

  const activeImageAnnotations = task.annotations.filter(
    annotation => annotation.imageId === image?.id
      && (annotation.status === "WRONG" || annotation.status === "DELETED"),
  );
  const wrongAnnotations = activeImageAnnotations.filter(annotation => annotation.status === "WRONG");
  const deletedAnnotations = activeImageAnnotations.filter(annotation => annotation.status === "DELETED");
  const visibleAnnotations = filter === "hidden" ? []
    : filter === "deleted" ? deletedAnnotations
    : wrongAnnotations;
  const zoomIn = () => setZoom(prev => Math.min(MAX_ZOOM, Number((prev + ZOOM_STEP).toFixed(2))));
  const zoomOut = () => setZoom(prev => Math.max(MIN_ZOOM, Number((prev - ZOOM_STEP).toFixed(2))));

  const analyzeCurrentImage = async () => {
    if (!image || singleBusy) return;
    setSingleBusy(true);
    try {
      await learnApi.analyzeImage(task.id, image.id, props.modelId, props.purpose);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    } finally {
      setSingleBusy(false);
    }
  };

  const formAnchor = draft
    ?? (selected ? (pendingById[selected.id] ?? selected) : null);
  const formStyle: React.CSSProperties | undefined = formAnchor
    ? {
        left: `${Math.min(Math.max(formAnchor.x, 0), 0.52) * 100}%`,
        top: formAnchor.y + formAnchor.h < 0.52
          ? `${(formAnchor.y + formAnchor.h) * 100}%`
          : `${Math.max(0, formAnchor.y - 0.32) * 100}%`,
      }
    : undefined;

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
              setPendingById({});
              pendingRef.current = {};
              interaction.current = null;
              dragStart.current = null;
            }}
          >
            {item.ordinal}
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
            disabled={singleBusy || task.status === "ANALYZING" || !image || image.analyzed}
            onClick={() => void analyzeCurrentImage()}
            title={image?.analyzed ? "该页已识别过" : "只识别当前这一页，不影响其他图片"}
          >
            {singleBusy ? "识别本页中…" : "识别本页"}
          </button>
          <button
            className="learn-secondary"
            onClick={() => setHideImage(prev => !prev)}
            title={hideImage ? "显示图片与标注框" : "隐藏图片区域，保留标注列表与编辑"}
          >
            {hideImage ? "显示图片" : "隐藏图片"}
          </button>
          {mode === "view" ? (
            <>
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
            ["wrong", "只看错题"],
            ["deleted", "只看删除"],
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
        <span className="legend-item legend-model">AI 高置信</span>
        <span className="legend-item legend-low">AI 低置信</span>
        <span className="legend-item legend-manual">手工</span>
        <span className="legend-item legend-deleted">已删除</span>
      </div>

      {mode === "edit" && !draft && !selected && (
        <p className="learn-hint">在图片上拖拽框选错题，或点选已有标记后编辑。</p>
      )}

      {!hideImage && (
        <div className="annotator-viewport" ref={viewportRef}>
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
              const box = pendingById[annotation.id] ?? annotation;
              const selectedBox = annotation.id === selectedId;
              const deleted = annotation.status === "DELETED";
              const lowConfidence = annotation.source === "MODEL" && annotation.confidence < LOW_CONFIDENCE;
              const sourceClass = deleted ? "deleted" : annotation.source === "MODEL" ? "model" : "manual";
              const badge = deleted ? "已删除"
                : annotation.source === "MODEL" ? (lowConfidence ? "AI·待确认" : "AI") : "手工";
              return (
                <div
                  key={annotation.id}
                  data-annotation-id={annotation.id}
                  className={`box ${sourceClass}${selectedBox ? " selected" : ""}${lowConfidence && !deleted ? " low" : ""}`}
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
            {mode === "edit" && (draft || selected) && (
              <div
                className="annotator-form floating"
                style={formStyle}
                onPointerDown={event => event.stopPropagation()}
                onPointerMove={event => event.stopPropagation()}
                onPointerUp={event => event.stopPropagation()}
              >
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
                    {selected.status !== "WRONG" && selected.status !== "DELETED" && (
                      <button className="learn-secondary" onClick={() => void toggleWrong()}>
                        标记为错题
                      </button>
                    )}
                    {selected.status !== "DELETED" && (
                      <button className="learn-danger" onClick={() => void removeSelected()}>
                        删除标注
                      </button>
                    )}
                    <span className="learn-hint">拖动框移动、拖四角手柄缩放；未保存前不会写入。</span>
                  </>
                ) : null}
              </div>
            )}
          </div>
        </div>
      )}

      {activeImageAnnotations.length > 0 && (
        <ul className="annotator-list">
          {activeImageAnnotations.map(annotation => (
            <li
              key={annotation.id}
              className={`${annotation.status === "DELETED" ? "source-deleted" : annotation.source === "MODEL" ? "source-model" : "source-manual"}${annotation.status === "CORRECT" ? " source-correct" : ""}${annotation.id === selectedId ? " active" : ""}`}
            >
              <button
                onClick={() => pick(annotation)}
                disabled={annotation.status === "DELETED"}
                title={annotation.status === "DELETED" ? "已删除的题目不可选择" : undefined}
              >
                <strong>{annotation.label}</strong>
                <small>
                  {annotation.status === "DELETED" ? "已删除（计 FP）" : annotation.status === "CORRECT" ? "正确题" : annotation.status === "UNSURE" ? "待确认" : "错题"}
                  {annotation.errorType ? ` · ${annotation.errorType}` : ""}
                  {annotation.questionType ? ` · ${annotation.questionType}` : ""}
                  {annotation.chapterPath ? ` · ${annotation.chapterPath}` : ""}
                  {annotation.source === "MODEL"
                    ? ` · 自动识别 ${Math.round(annotation.confidence * 100)}%`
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
