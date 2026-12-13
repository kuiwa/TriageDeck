import { useEffect, useMemo, useRef, useState } from "react";
import { learnApi, type Annotation, type Chapter, type Task } from "../api";

/**
 * 在原图上标注错题。
 * - 图片通过带 Bearer 的接口取成 blob 再显示（不暴露静态 URL）。
 * - 框坐标以相对宽高的 0..1 存储，缩放窗口不丢位置。
 * - 在图片上拖拽即可新建标注；点击已有框可编辑/删除。
 */

const ERROR_TYPES = ["计算错误", "概念错误", "审题错误", "书写错误", "其他"];

interface Draft {
  x: number;
  y: number;
  w: number;
  h: number;
}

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
  const [label, setLabel] = useState("");
  const [stem, setStem] = useState("");
  const [errorType, setErrorType] = useState(ERROR_TYPES[0]);
  const [chapterId, setChapterId] = useState("");
  const [chapters, setChapters] = useState<Chapter[]>([]);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const dragStart = useRef<{ x: number; y: number } | null>(null);

  const image = task.images[imageIndex] ?? null;
  const selected = useMemo(
    () => task.annotations.find(annotation => annotation.id === selectedId) ?? null,
    [task.annotations, selectedId],
  );

  useEffect(() => {
    setImageIndex(0);
    setSelectedId(null);
    setDraft(null);
    setLabel("");
    setStem("");
    setChapterId("");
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

  const onPointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!image) return;
    const point = ratio(event.clientX, event.clientY);
    dragStart.current = point;
    setDraft({ x: point.x, y: point.y, w: 0, h: 0 });
    setSelectedId(null);
    (event.target as HTMLElement).setPointerCapture(event.pointerId);
  };

  const onPointerMove = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!dragStart.current) return;
    const start = dragStart.current;
    const point = ratio(event.clientX, event.clientY);
    setDraft({
      x: Math.min(start.x, point.x),
      y: Math.min(start.y, point.y),
      w: Math.abs(point.x - start.x),
      h: Math.abs(point.y - start.y),
    });
  };

  const onPointerUp = () => {
    dragStart.current = null;
    if (draft && (draft.w < 0.01 || draft.h < 0.01)) {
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
        stem: stem.trim(),
        chapterId: chapterId || null,
        knowledgePointId: point,
      });
      setDraft(null);
      setLabel("");
      setStem("");
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  const saveSelected = async () => {
    if (!selected || !label.trim()) return;
    try {
      await learnApi.updateAnnotation(task.id, selected.id, {
        imageId: selected.imageId,
        x: selected.x,
        y: selected.y,
        w: selected.w,
        h: selected.h,
        label: label.trim(),
        errorType,
        stem: stem.trim(),
        chapterId: chapterId || null,
        knowledgePointId: null,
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
    setChapterId(annotation.chapterId ?? "");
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
            }}
          >
            第 {item.ordinal} 张
          </button>
        ))}
      </div>

      <div
        ref={surfaceRef}
        className="annotator-surface"
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={onPointerUp}
      >
        {imageUrl && <img src={imageUrl} alt={`试卷第 ${image?.ordinal} 页`} draggable={false} />}
        {activeImageAnnotations.map(annotation => (
          <div
            key={annotation.id}
            className={annotation.id === selectedId ? "box selected" : "box"}
            style={{
              left: `${annotation.x * 100}%`,
              top: `${annotation.y * 100}%`,
              width: `${annotation.w * 100}%`,
              height: `${annotation.h * 100}%`,
            }}
            onPointerDown={event => {
              event.stopPropagation();
              pick(annotation);
            }}
          >
            <span>{annotation.label}</span>
          </div>
        ))}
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
          </>
        ) : (
          <span className="learn-hint">在图片上拖拽框选错题，然后填写描述。</span>
        )}
      </div>

      {activeImageAnnotations.length > 0 && (
        <ul className="annotator-list">
          {activeImageAnnotations.map(annotation => (
            <li key={annotation.id} className={annotation.id === selectedId ? "active" : ""}>
              <button onClick={() => pick(annotation)}>
                <strong>{annotation.label}</strong>
                <small>
                  {annotation.errorType}
                  {annotation.chapterPath ? ` · ${annotation.chapterPath}` : ""}
                  {annotation.source === "MODEL" ? " · 模型识别" : " · 手工"}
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
