import { useEffect, useMemo, useRef, useState } from "react";
import { learnApi, type Annotation, type Chapter, type Task } from "../api";

/**
 * 在原图上标注错题。
 * - 图片通过带 Bearer 的接口取成 blob 再显示（不暴露静态 URL）。
 * - 框坐标以相对宽高的 0..1 存储，缩放窗口不丢位置。
 * - 在图片上拖拽即可新建标注；点击已有框可编辑/删除。
 */

const ERROR_TYPES = ["计算错误", "概念错误", "审题错误", "书写错误", "其他"];
const QUESTION_TYPES = ["选择", "填空", "计算", "解答", "阅读", "写作", "听力", "实验", "其他", "未分类"];

interface Draft {
  x: number;
  y: number;
  w: number;
  h: number;
}

const MIN_BOX = 0.01;
const LOW_CONFIDENCE = 0.75;

type BoxInteraction = {
  kind: "move" | "resize";
  id: string;
  start: { x: number; y: number };
  origin: Draft;
};

export function AnnotationCanvas(props: {
  task: Task;
  onChanged: () => Promise<void>;
  onError: (message: string) => void;
}) {
  const { task } = props;
  const [imageIndex, setImageIndex] = useState(0);
  const [imageUrl, setImageUrl] = useState<string | null>(null);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [draft, setDraft] = useState<Draft | null>(null);
  const [editing, setEditing] = useState<{ id: string; box: Draft } | null>(null);
  const [label, setLabel] = useState("");
  const [stem, setStem] = useState("");
  const [errorType, setErrorType] = useState(ERROR_TYPES[0]);
  const [questionType, setQuestionType] = useState(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
  const [chapterId, setChapterId] = useState("");
  const [chapters, setChapters] = useState<Chapter[]>([]);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const dragStart = useRef<{ x: number; y: number } | null>(null);
  const interaction = useRef<BoxInteraction | null>(null);
  const editingRef = useRef<{ id: string; box: Draft } | null>(null);

  const image = task.images[imageIndex] ?? null;
  const selected = useMemo(
    () => task.annotations.find(annotation => annotation.id === selectedId) ?? null,
    [task.annotations, selectedId],
  );

  useEffect(() => {
    setImageIndex(0);
    setSelectedId(null);
    setDraft(null);
    setEditing(null);
    editingRef.current = null;
    interaction.current = null;
    setLabel("");
    setStem("");
    setChapterId("");
    setErrorType(ERROR_TYPES[0]);
    setQuestionType(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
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

  // 章节候选：取当前学科/年级的教材，展平成下拉项
  useEffect(() => {
    let active = true;
    void (async () => {
      try {
        const books = await learnApi.textbooks();
        const details = await Promise.all(books.map(book => learnApi.textbook(book.id)));
        if (!active) return;
        setChapters(details.flatMap(detail => detail.chapters));
      } catch {
        // 教材不可用时仍可标注，只是不能关联章节
      }
    })();
    return () => {
      active = false;
    };
  }, []);

  const ratio = (clientX: number, clientY: number) => {
    const rect = surfaceRef.current?.getBoundingClientRect();
    if (!rect) return { x: 0, y: 0 };
    return {
      x: Math.min(Math.max((clientX - rect.left) / rect.width, 0), 1),
      y: Math.min(Math.max((clientY - rect.top) / rect.height, 0), 1),
    };
  };

  const updateEditing = (value: { id: string; box: Draft } | null) => {
    editingRef.current = value;
    setEditing(value);
  };

  const clamp = (value: number, min: number, max: number) => Math.min(Math.max(value, min), max);

  // 拖动/缩放已有框后立即保存几何；文本与归属不变，避免把知识点冲掉。
  const persistBox = async (id: string, box: Draft) => {
    const annotation = task.annotations.find(item => item.id === id);
    if (!annotation) return;
    if (
      annotation.x === box.x &&
      annotation.y === box.y &&
      annotation.w === box.w &&
      annotation.h === box.h
    ) {
      return;
    }
    try {
      await learnApi.updateAnnotation(task.id, annotation.id, {
        imageId: annotation.imageId,
        x: box.x,
        y: box.y,
        w: box.w,
        h: box.h,
        label: annotation.label,
        errorType: annotation.errorType,
        questionType: annotation.questionType,
        stem: annotation.stem ?? "",
        chapterId: annotation.chapterId,
        knowledgePointId: annotation.knowledgePointId,
      });
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const onPointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!image) return;
    const point = ratio(event.clientX, event.clientY);
    dragStart.current = point;
    setDraft({ x: point.x, y: point.y, w: 0, h: 0 });
    setSelectedId(null);
    updateEditing(null);
    event.currentTarget.setPointerCapture(event.pointerId);
  };

  const onPointerMove = (event: React.PointerEvent<HTMLDivElement>) => {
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
        box = {
          x: active.origin.x,
          y: active.origin.y,
          w: clamp(active.origin.w + point.x - active.start.x, MIN_BOX, 1 - active.origin.x),
          h: clamp(active.origin.h + point.y - active.start.y, MIN_BOX, 1 - active.origin.y),
        };
      }
      updateEditing({ id: active.id, box });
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
    const active = interaction.current;
    interaction.current = null;
    if (active) {
      const edited = editingRef.current;
      updateEditing(null);
      if (edited && edited.id === active.id) {
        void persistBox(edited.id, edited.box);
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
      const keepKnowledgePoint = chapterId === (selected.chapterId ?? "");
      await learnApi.updateAnnotation(task.id, selected.id, {
        imageId: selected.imageId,
        x: selected.x,
        y: selected.y,
        w: selected.w,
        h: selected.h,
        label: label.trim(),
        errorType,
        questionType,
        stem: stem.trim(),
        chapterId: chapterId || null,
        knowledgePointId: keepKnowledgePoint ? selected.knowledgePointId : null,
      });
      setSelectedId(null);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const removeSelected = async () => {
    if (!selected) return;
    try {
      await learnApi.deleteAnnotation(task.id, selected.id);
      setSelectedId(null);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const pick = (annotation: Annotation) => {
    setSelectedId(annotation.id);
    setDraft(null);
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
  ) => {
    event.stopPropagation();
    const origin = { x: annotation.x, y: annotation.y, w: annotation.w, h: annotation.h };
    interaction.current = {
      kind,
      id: annotation.id,
      start: ratio(event.clientX, event.clientY),
      origin,
    };
    pick(annotation);
    updateEditing({ id: annotation.id, box: origin });
    event.currentTarget.setPointerCapture(event.pointerId);
  };

  if (task.images.length === 0) {
    return <p className="empty">还没有图片，先上传已批改的试卷或作业照片。</p>;
  }

  const activeImageAnnotations = task.annotations.filter(annotation => annotation.imageId === image?.id);

  return (
    <div className="annotator">
      <div className="annotator-tabs">
        {task.images.map((item, index) => (
          <button
            key={item.id}
            className={index === imageIndex ? "active" : ""}
            onClick={() => {
              setImageIndex(index);
              setSelectedId(null);
              setDraft(null);
              updateEditing(null);
              interaction.current = null;
              dragStart.current = null;
            }}
          >
            第 {item.ordinal} 张
          </button>
        ))}
      </div>

      <div className="annotator-legend">
        <span className="legend-item legend-model">AI 标注</span>
        <span className="legend-item legend-low">待确认</span>
        <span className="legend-item legend-manual">手工</span>
      </div>

      <div
        ref={surfaceRef}
        className="annotator-surface"
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={onPointerUp}
      >
        {imageUrl && <img src={imageUrl} alt={`试卷第 ${image?.ordinal} 页`} draggable={false} />}
        {activeImageAnnotations.map(annotation => {
          const box = editing?.id === annotation.id ? editing.box : annotation;
          const selectedBox = annotation.id === selectedId;
          const lowConfidence = annotation.source === "MODEL" && annotation.confidence < LOW_CONFIDENCE;
          const sourceClass = annotation.source === "MODEL" ? "model" : "manual";
          return (
            <div
              key={annotation.id}
              className={`box ${sourceClass}${selectedBox ? " selected" : ""}${lowConfidence ? " low" : ""}`}
              style={{
                left: `${box.x * 100}%`,
                top: `${box.y * 100}%`,
                width: `${box.w * 100}%`,
                height: `${box.h * 100}%`,
              }}
              onPointerDown={event => startBoxInteraction(event, annotation, "move")}
            >
              <span>{annotation.label}</span>
              <em className="box-badge">
                {annotation.source === "MODEL" ? (lowConfidence ? "AI·待确认" : "AI") : "手工"}
              </em>
              {selectedBox && (
                <i
                  className="box-handle"
                  onPointerDown={event => startBoxInteraction(event, annotation, "resize")}
                />
              )}
            </div>
          );
        })}
        {draft && (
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
      </div>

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
            <button className="learn-danger" onClick={() => void removeSelected()}>
              删除标注
            </button>
            <span className="learn-hint">可直接拖动框移动，拖右下角手柄缩放。</span>
          </>
        ) : (
          <span className="learn-hint">在图片上拖拽框选错题，然后填写描述。</span>
        )}
      </div>

      {activeImageAnnotations.length > 0 && (
        <ul className="annotator-list">
          {activeImageAnnotations.map(annotation => (
            <li
              key={annotation.id}
              className={`${annotation.source === "MODEL" ? "source-model" : "source-manual"}${annotation.id === selectedId ? " active" : ""}`}
            >
              <button onClick={() => pick(annotation)}>
                <strong>{annotation.label}</strong>
                <small>
                  {annotation.errorType}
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
