import { useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { imageObjectUrl, learnApi, type Annotation, type Chapter, type Task, type TaskImage } from "../api";

/**
 * 在原图上查看/标注错题（ADR-0051 / ADR-0052）。
 * - 默认查看模式（可缩放查看），点「编辑标注」才进入编辑；「退出编辑」丢弃未保存改动。
 * - 框坐标以相对宽高的 0..1 存储；拖动/缩放只是本地预览，点「保存修改」才提交。
 * - 四角均可拖拽缩放；未选中任何标记时不显示错题编辑框。
 * - 可按 全部 / 只看错误 / 只看正确 / 隐藏标记 筛选，隐藏后可看原图。
 */

const ERROR_TYPES = ["计算错误", "概念错误", "审题错误", "书写错误", "其他"];
const QUESTION_TYPES = ["选择", "填空", "计算", "解答", "阅读", "写作", "听力", "实验", "其他", "未分类"];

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
  /** 顶部「更多操作」卡片里的挂载点：图片缩放/隐藏等按钮合并到该卡片（ADR-0076）。 */
  moreActionsHost: HTMLElement | null;
  /** 已生成总结的作业：标注与图片编辑被锁定，需先撤销总结（ADR-0100）。 */
  locked?: boolean;
  onChanged: () => Promise<void>;
  onError: (message: string) => void;
}) {
  const { task } = props;
  const [imageIndex, setImageIndex] = useState(0);
  const [imageUrl, setImageUrl] = useState<string | null>(null);
  const [zoom, setZoom] = useState(1);
  const [hideImage, setHideImage] = useState(false);
  const [hideMarkers, setHideMarkers] = useState(false);
  const [hidePage, setHidePage] = useState(false);
  const [editMode, setEditMode] = useState(false);
  const [singleBusy, setSingleBusy] = useState(false);
  const [recognizing, setRecognizing] = useState(false);
  const [batchRecognizing, setBatchRecognizing] = useState(false);
  const [dragTab, setDragTab] = useState<{ id: string; overIndex: number } | null>(null);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [draft, setDraft] = useState<Draft | null>(null);
  const [pendingById, setPendingById] = useState<Record<string, Draft>>({});
  const [label, setLabel] = useState("");
  const [stem, setStem] = useState("");
  const [errorType, setErrorType] = useState(ERROR_TYPES[0]);
  const [status, setStatus] = useState<"WRONG" | "CORRECT" | "UNSURE">("WRONG");
  const [questionType, setQuestionType] = useState(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
  const [chapterId, setChapterId] = useState("");
  const [chapters, setChapters] = useState<Chapter[]>([]);
  const [formOffset, setFormOffset] = useState({ x: 0, y: 0 });
  const [formBase, setFormBase] = useState<{ left: number; top: number } | undefined>(undefined);
  const [formDragging, setFormDragging] = useState(false);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const tabsRef = useRef<HTMLDivElement>(null);
  const tabDragRef = useRef<{
    id: string;
    startX: number;
    startY: number;
    index: number;
    moved: boolean;
    pointerId: number;
  } | null>(null);
  const suppressTabClickRef = useRef(false);
  const viewportRef = useRef<HTMLDivElement>(null);
  const formRef = useRef<HTMLDivElement>(null);
  const stemRef = useRef<HTMLTextAreaElement>(null);
  const dragStart = useRef<{ x: number; y: number } | null>(null);
  const interaction = useRef<BoxInteraction | null>(null);
  const pendingRef = useRef<Record<string, Draft>>({});
  const formDragRef = useRef<{
    timer: number | null;
    active: boolean;
    startX: number;
    startY: number;
    originX: number;
    originY: number;
    pointerId: number;
  }>({ timer: null, active: false, startX: 0, startY: 0, originX: 0, originY: 0, pointerId: -1 });
  const formDragCleanupRef = useRef<(() => void) | null>(null);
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
    setStatus("WRONG");
    setQuestionType(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
    setChapterId("");
    setFormOffset({ x: 0, y: 0 });
    setFormDragging(false);
  };

  useEffect(() => {
    setZoom(1);
    setImageIndex(0);
    setHideMarkers(false);
    setHidePage(false);
    setEditMode(false);
    setRecognizing(false);
    setBatchRecognizing(false);
    resetEditingState();
  }, [task.id]);
  useEffect(() => {
    if (props.locked) {
      setEditMode(false);
      setSelectedId(null);
      setDraft(null);
      setPendingById({});
      pendingRef.current = {};
    }
  }, [props.locked]);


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

  const restoreFields = (annotation: Annotation) => {
    setLabel(annotation.label);
    setStem(annotation.stem ?? "");
    setErrorType(annotation.errorType || ERROR_TYPES[0]);
    setStatus(annotation.status === "CORRECT" || annotation.status === "UNSURE" ? annotation.status : "WRONG");
    setQuestionType(annotation.questionType || "未分类");
    setChapterId(annotation.chapterId ?? "");
  };

  const boxChanged = selected
    ? (() => {
        const pending = pendingById[selected.id];
        return !!pending && (pending.x !== selected.x || pending.y !== selected.y
          || pending.w !== selected.w || pending.h !== selected.h);
      })()
    : false;
  const fieldsChanged = selected
    ? label !== selected.label
      || stem !== (selected.stem ?? "")
      || errorType !== (selected.errorType || ERROR_TYPES[0])
      || status !== (selected.status === "CORRECT" || selected.status === "UNSURE" ? selected.status : "WRONG")
      || questionType !== (selected.questionType || "未分类")
      || chapterId !== (selected.chapterId ?? "")
    : false;
  const isDirty = draft !== null || boxChanged || fieldsChanged;

  const discardDirty = () => {
    if (draft) {
      setDraft(null);
      if (!selected) {
        setLabel("");
        setStem("");
        setErrorType(ERROR_TYPES[0]);
        setStatus("WRONG");
        setQuestionType(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
        setChapterId("");
      }
    }
    if (selected) {
      updatePending(selected.id, null);
      restoreFields(selected);
    }
  };

  const onPointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!image || !editMode || props.locked) return;
    if (event.button !== undefined && event.button !== 0) return;
    if (isDirty) {
      event.preventDefault();
      const shouldSave = window.confirm("当前修改未保存，是否保存？");
      void (async () => {
        if (shouldSave) {
          await saveCurrent();
        } else {
          discardDirty();
        }
      })();
      return;
    }
    if (panRef.current.timer !== null) window.clearTimeout(panRef.current.timer);
    panRef.current = {
      timer: window.setTimeout(() => {
        panRef.current.active = true;
        dragStart.current = null;
        setDraft(null);
      }, 250),
      active: false,
      startX: event.clientX,
      startY: event.clientY,
      scrollLeft: viewportRef.current?.scrollLeft ?? 0,
      scrollTop: viewportRef.current?.scrollTop ?? 0,
    };
    dragStart.current = ratio(event.clientX, event.clientY);
    setDraft(null);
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
    if (!editMode) return;
    const pan = panRef.current;
    if (pan.active) {
      if (viewportRef.current) {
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
    const movedEnough = Math.abs(event.clientX - pan.startX) > 4
      || Math.abs(event.clientY - pan.startY) > 4;
    if (!movedEnough) return;
    if (pan.timer !== null) {
      window.clearTimeout(pan.timer);
      pan.timer = null;
    }
    if (!draft) {
      setSelectedId(null);
      setLabel("");
      setStem("");
      setErrorType(ERROR_TYPES[0]);
      setStatus("WRONG");
      setQuestionType(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
      setChapterId("");
      setFormOffset({ x: 0, y: 0 });
    }
    setDraft({
      x: Math.min(start.x, point.x),
      y: Math.min(start.y, point.y),
      w: Math.abs(point.x - start.x),
      h: Math.abs(point.y - start.y),
    });
  };

  const onPointerUp = () => {
    if (!editMode) {
      panRef.current.active = false;
      if (panRef.current.timer !== null) {
        window.clearTimeout(panRef.current.timer);
        panRef.current.timer = null;
      }
      return;
    }
    if (panRef.current.timer !== null) {
      window.clearTimeout(panRef.current.timer);
      panRef.current.timer = null;
    }
    panRef.current.active = false;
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

  const saveDraft = async (): Promise<boolean> => {
    if (!image || !draft || !label.trim()) {
      props.onError("请先框选区域并填写错题描述");
      return false;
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
        status,
        stem: stem.trim(),
        chapterId: chapterId || null,
        knowledgePointId: point,
      });
      setDraft(null);
      setLabel("");
      setStem("");
      setQuestionType(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
      setFormOffset({ x: 0, y: 0 });
      await props.onChanged();
      return true;
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
      return false;
    }
  };

  const saveSelected = async (): Promise<boolean> => {
    if (!selected || !label.trim()) {
      props.onError("请填写错题描述");
      return false;
    }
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
        status,
        stem: stem.trim(),
        chapterId: chapterId || null,
        knowledgePointId: keepKnowledgePoint ? selected.knowledgePointId : null,
      });
      updatePending(selected.id, null);
      setSelectedId(null);
      setFormOffset({ x: 0, y: 0 });
      await props.onChanged();
      return true;
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
      return false;
    }
  };

  const saveCurrent = async (): Promise<boolean> => {
    if (draft) return saveDraft();
    if (selected) return saveSelected();
    return true;
  };

  const scrollFormIntoView = () => {
    const viewport = viewportRef.current;
    const form = formRef.current;
    if (!viewport || !form) return;
    const vp = viewport.getBoundingClientRect();
    const rect = form.getBoundingClientRect();
    const margin = 8;
    let deltaY = 0;
    let deltaX = 0;
    if (rect.top < vp.top + margin) {
      deltaY = rect.top - (vp.top + margin);
    } else if (rect.bottom > vp.bottom - margin) {
      deltaY = rect.bottom - (vp.bottom - margin);
    }
    if (deltaY < 0 && rect.height > vp.height - margin * 2) {
      deltaY = rect.top - (vp.top + margin);
    }
    if (rect.left < vp.left + margin) {
      deltaX = rect.left - (vp.left + margin);
    } else if (rect.right > vp.right - margin) {
      deltaX = rect.right - (vp.right - margin);
    }
    if (deltaX !== 0 || deltaY !== 0) {
      viewport.scrollLeft += deltaX;
      viewport.scrollTop += deltaY;
    }
  };

  const pick = (annotation: Annotation, scroll = true) => {
    if (annotation.status === "DELETED") return;
    if (!props.locked) setEditMode(true);
    setSelectedId(annotation.id);
    setDraft(null);
    setFormOffset({ x: 0, y: 0 });
    restoreFields(annotation);
    if (!scroll) return;
    // 选中错题标签后滚动到图片中该题，并保证编辑框完整显示在视口内
    window.requestAnimationFrame(() => {
      const viewport = viewportRef.current;
      const target = surfaceRef.current?.querySelector(
        `[data-annotation-id="${annotation.id}"]`,
      );
      if (viewport && target) {
        const vp = viewport.getBoundingClientRect();
        const boxRect = target.getBoundingClientRect();
        const visible = boxRect.top >= vp.top && boxRect.bottom <= vp.bottom
          && boxRect.left >= vp.left && boxRect.right <= vp.right;
        if (!visible) {
          target.scrollIntoView({ block: "center", inline: "center" });
        }
      }
      window.requestAnimationFrame(scrollFormIntoView);
    });
  };

  const startBoxInteraction = (
    event: React.PointerEvent<HTMLElement>,
    annotation: Annotation,
    kind: "move" | "resize",
    corner?: Corner,
  ) => {
    if (!editMode || props.locked) return;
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
    pick(annotation, false);
    updatePending(annotation.id, origin);
    event.currentTarget.setPointerCapture(event.pointerId);
  };

  const stopFormDragSession = () => {
    const drag = formDragRef.current;
    if (drag.timer !== null) {
      window.clearTimeout(drag.timer);
      drag.timer = null;
    }
    if (drag.active) {
      drag.active = false;
      setFormDragging(false);
    }
    formDragCleanupRef.current?.();
    formDragCleanupRef.current = null;
  };

  const onFormPointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    const target = event.target as HTMLElement;
    if (target.closest("button, a, option")) return;
    if (formDragRef.current.timer !== null) window.clearTimeout(formDragRef.current.timer);
    formDragCleanupRef.current?.();
    const formEl = formRef.current;
    const pointerId = event.pointerId;
    const drag = formDragRef.current;
    drag.active = false;
    drag.startX = event.clientX;
    drag.startY = event.clientY;
    drag.originX = formOffset.x;
    drag.originY = formOffset.y;
    drag.pointerId = pointerId;
    drag.timer = window.setTimeout(() => {
      drag.timer = null;
      drag.active = true;
      setFormDragging(true);
      try {
        formEl?.setPointerCapture(pointerId);
      } catch {
        // 浏览器不支持 pointer capture 时仍按普通拖动处理
      }
    }, 350);

    const onMove = (moveEvent: PointerEvent) => {
      if (moveEvent.pointerId !== pointerId) return;
      if (!drag.active) {
        if (Math.abs(moveEvent.clientX - drag.startX) > 8 || Math.abs(moveEvent.clientY - drag.startY) > 8) {
          if (drag.timer !== null) {
            window.clearTimeout(drag.timer);
            drag.timer = null;
          }
        }
        return;
      }
      moveEvent.preventDefault();
      const surfaceEl = surfaceRef.current;
      const formRect = formRef.current?.getBoundingClientRect();
      const surfaceRect = surfaceEl?.getBoundingClientRect();
      let nextX = drag.originX + moveEvent.clientX - drag.startX;
      let nextY = drag.originY + moveEvent.clientY - drag.startY;
      if (surfaceRect && formRect && formEl) {
        const baseLeft = formBase?.left ?? (formRect.left - surfaceRect.left);
        const baseTop = formBase?.top ?? (formRect.top - surfaceRect.top);
        const margin = 8;
        const maxX = surfaceRect.width - formRect.width - margin - baseLeft;
        const maxY = surfaceRect.height - formRect.height - margin - baseTop;
        nextX = Math.min(Math.max(nextX, -baseLeft + margin), Math.max(-baseLeft + margin, maxX));
        nextY = Math.min(Math.max(nextY, -baseTop + margin), Math.max(-baseTop + margin, maxY));
      }
      setFormOffset({ x: nextX, y: nextY });
    };
    const finish = () => {
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("pointerup", finish);
      window.removeEventListener("pointercancel", finish);
      if (formDragCleanupRef.current === finish) formDragCleanupRef.current = null;
      if (drag.timer !== null) {
        window.clearTimeout(drag.timer);
        drag.timer = null;
      }
      if (drag.active) {
        drag.active = false;
        setFormDragging(false);
      }
    };
    window.addEventListener("pointermove", onMove, { passive: false });
    window.addEventListener("pointerup", finish);
    window.addEventListener("pointercancel", finish);
    formDragCleanupRef.current = finish;
  };

  const closeEditor = () => {
    stopFormDragSession();
    resetEditingState();
  };

  const switchEditMode = (next: boolean) => {
    if (next && props.locked) {
      props.onError("已生成总结，标注与图片已锁定；如需修改请先撤销总结");
      return;
    }
    if (next === editMode) return;
    if (!next && isDirty) {
      const shouldSave = window.confirm("当前修改未保存，是否保存？");
      void (async () => {
        if (shouldSave) {
          const saved = await saveCurrent();
          if (saved) {
            closeEditor();
            setEditMode(false);
          }
        } else {
          discardDirty();
          closeEditor();
          setEditMode(false);
        }
      })();
      return;
    }
    if (!next) closeEditor();
    setEditMode(next);
  };

  useEffect(() => {
    const handlePointerDown = (event: PointerEvent) => {
      if (!draft && !selected) return;
      const target = event.target;
      if (target instanceof Node && formRef.current?.contains(target)) return;
      // 标记框及其缩放手柄由自身的 pointerdown 处理拖拽/缩放，不能当作“点击编辑框外”而关闭编辑框
      const boxEl = target instanceof Element ? target.closest(".box[data-annotation-id]") : null;
      if (boxEl && !draft) {
        const boxId = boxEl.getAttribute("data-annotation-id");
        if (boxId === selectedId) return;
        if (!isDirty) return;
      }
      if (isDirty) {
        event.preventDefault();
        event.stopPropagation();
        const shouldSave = window.confirm("当前修改未保存，是否保存？");
        if (shouldSave) {
          void saveCurrent().then(saved => {
            if (saved) closeEditor();
          });
        } else {
          discardDirty();
          closeEditor();
        }
        return;
      }
      closeEditor();
    };
    document.addEventListener("pointerdown", handlePointerDown, true);
    return () => document.removeEventListener("pointerdown", handlePointerDown, true);
  });

  const recognizeSelected = async () => {
    if (!selected || recognizing) return;
    const box = pendingById[selected.id]
      ?? { x: selected.x, y: selected.y, w: selected.w, h: selected.h };
    setRecognizing(true);
    try {
      await learnApi.recognizeBox(task.id, selected.id, box, props.purpose);
      updatePending(selected.id, null);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    } finally {
      setRecognizing(false);
    }
  };

  useEffect(() => {
    const el = stemRef.current;
    if (!el) return;
    el.style.height = "auto";
    el.style.height = `${Math.max(el.scrollHeight, 44)}px`;
  }, [stem, selectedId, draft]);

  useEffect(() => stopFormDragSession, []);

  if (task.images.length === 0) {
    return <p className="empty">还没有图片，先上传已批改的试卷或作业照片。</p>;
  }

  const activeImageAnnotations = task.annotations.filter(
    annotation => annotation.imageId === image?.id && annotation.status === "WRONG",
  );
  const visibleAnnotations = hideMarkers ? [] : activeImageAnnotations;
  const editedBoxAnnotations = task.annotations.filter(
    annotation => annotation.boxEdited && annotation.imageId === image?.id
      && annotation.status !== "DELETED" && !annotation.mergedInto,
  );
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

  const recognizeEditedBoxes = async () => {
    if (editedBoxAnnotations.length === 0 || batchRecognizing) return;
    setBatchRecognizing(true);
    try {
      const ids = editedBoxAnnotations.map(annotation => annotation.id);
      let failedCount = 0;
      for (let i = 0; i < ids.length; i += 8) {
        const result = await learnApi.recognizeBoxes(task.id, ids.slice(i, i + 8), props.purpose);
        failedCount += result.items.filter(item => !item.success).length;
      }
      await props.onChanged();
      if (failedCount > 0) {
        props.onError(`有 ${failedCount} 个框未能识别文字，请手动修改题目`);
      }
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    } finally {
      setBatchRecognizing(false);
    }
  };

  const formAnchor = draft
    ?? (selected ? (pendingById[selected.id] ?? selected) : null);
  const formStyle: React.CSSProperties | undefined = formBase
    ? {
        left: `${formBase.left}px`,
        top: `${formBase.top}px`,
        transform: `translate(${formOffset.x}px, ${formOffset.y}px)`,
      }
    : formAnchor
      ? { left: `${Math.min(Math.max(formAnchor.x, 0), 0.52) * 100}%`, top: `${formAnchor.y + formAnchor.h < 0.52 ? (formAnchor.y + formAnchor.h) * 100 : Math.max(0, formAnchor.y - 0.32) * 100}%` }
      : undefined;

  useEffect(() => {
    if (!formAnchor) {
      setFormBase(undefined);
      setFormOffset({ x: 0, y: 0 });
      return;
    }
    const surface = surfaceRef.current;
    const formEl = formRef.current;
    if (!surface || !formEl) return;
    const surfaceRect = surface.getBoundingClientRect();
    const formRect = formEl.getBoundingClientRect();
    const gap = 8;
    const margin = 8;
    const surfaceW = surfaceRect.width;
    const surfaceH = surfaceRect.height;
    const formW = formRect.width;
    const formH = formRect.height;
    const anchorLeft = formAnchor.x * surfaceW;
    const anchorTop = formAnchor.y * surfaceH;
    const anchorW = formAnchor.w * surfaceW;
    const anchorH = formAnchor.h * surfaceH;
    let left = anchorLeft + anchorW + gap;
    let top = anchorTop;
    if (left + formW > surfaceW - margin) {
      const leftSide = anchorLeft - formW - gap;
      if (leftSide >= margin) {
        left = leftSide;
      } else {
        left = anchorLeft;
        top = anchorTop + anchorH + gap;
        if (top + formH > surfaceH - margin) {
          top = anchorTop - formH - gap;
        }
      }
    }
    left = Math.min(Math.max(left, margin), Math.max(margin, surfaceW - formW - margin));
    top = Math.min(Math.max(top, margin), Math.max(margin, surfaceH - formH - margin));
    setFormBase({ left, top });
    setFormOffset({ x: 0, y: 0 });
    window.requestAnimationFrame(scrollFormIntoView);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft?.x, draft?.y, draft?.w, draft?.h, selectedId, hidePage, hideImage]);

  const canReorderImages = task.images.length > 1
    && task.status !== "ANALYZING"
    && task.images.every(item => !item.analyzed);

  const startTabDrag = (event: React.PointerEvent<HTMLButtonElement>, item: TaskImage, index: number) => {
    if (!canReorderImages) return;
    if (event.pointerType === "mouse" && event.button !== 0) return;
    tabDragRef.current = {
      id: item.id,
      startX: event.clientX,
      startY: event.clientY,
      index,
      moved: false,
      pointerId: event.pointerId,
    };
    event.currentTarget.setPointerCapture(event.pointerId);
  };

  const moveTabDrag = (event: React.PointerEvent<HTMLButtonElement>) => {
    const drag = tabDragRef.current;
    if (!drag || drag.pointerId !== event.pointerId) return;
    if (!drag.moved && Math.hypot(event.clientX - drag.startX, event.clientY - drag.startY) < 8) {
      return;
    }
    drag.moved = true;
    let overIndex = drag.index;
    const buttons = tabsRef.current?.querySelectorAll<HTMLElement>("[data-tab-index]");
    buttons?.forEach((element, idx) => {
      const rect = element.getBoundingClientRect();
      if (event.clientX >= rect.left && event.clientX <= rect.right) {
        overIndex = idx;
      }
    });
    setDragTab({ id: drag.id, overIndex });
  };

  const endTabDrag = async (event: React.PointerEvent<HTMLButtonElement>) => {
    const drag = tabDragRef.current;
    if (!drag || drag.pointerId !== event.pointerId) return;
    tabDragRef.current = null;
    if (event.currentTarget.hasPointerCapture?.(event.pointerId)) {
      event.currentTarget.releasePointerCapture(event.pointerId);
    }
    if (!drag.moved) {
      setDragTab(null);
      return;
    }
    const overIndex = dragTab?.overIndex ?? drag.index;
    setDragTab(null);
    suppressTabClickRef.current = true;
    window.setTimeout(() => {
      suppressTabClickRef.current = false;
    }, 0);
    if (overIndex === drag.index || overIndex < 0 || overIndex >= task.images.length) return;
    const orderedIds = task.images.map(item => item.id);
    const [moved] = orderedIds.splice(drag.index, 1);
    orderedIds.splice(overIndex, 0, moved);
    try {
      await learnApi.reorderImages(task.id, orderedIds);
      setImageIndex(overIndex);
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  return (
    <div className="annotator">
      <div
        ref={tabsRef}
        className={`annotator-tabs${canReorderImages ? " annotator-tabs-reorderable" : ""}`}
      >
        <button
          type="button"
          className={`annotator-mode-toggle${editMode ? " active" : ""}`}
          aria-pressed={editMode}
          disabled={props.locked}
          title={
            props.locked
              ? "已生成总结，标注与图片已锁定；如需修改请先撤销总结"
              : editMode
                ? "当前可框选、拖动、缩放、编辑标注，点击切回浏览"
                : "当前为浏览模式，不会误触标注，点击进入编辑标注"
          }
          onClick={() => switchEditMode(!editMode)}
        >
          {props.locked ? "已锁定" : editMode ? "完成编辑" : "编辑标注"}
        </button>
        {task.images.map((item, index) => (
          <button
            key={item.id}
            data-tab-index={index}
            className={
              `${index === imageIndex ? "active" : ""}`
              + `${dragTab?.id === item.id ? " dragging" : ""}`
              + `${dragTab && dragTab.id !== item.id && dragTab.overIndex === index ? " drop-target" : ""}`
            }
            title={
              canReorderImages
                ? `第 ${item.ordinal} 页：拖动调整识别顺序，点击切换`
                : index === imageIndex ? "点击显示/隐藏图片与错题标签" : `切换到第 ${item.ordinal} 页`
            }
            onPointerDown={event => startTabDrag(event, item, index)}
            onPointerMove={moveTabDrag}
            onPointerUp={event => void endTabDrag(event)}
            onPointerCancel={event => void endTabDrag(event)}
            onClick={() => {
              if (suppressTabClickRef.current) {
                suppressTabClickRef.current = false;
                return;
              }
              if (index === imageIndex) {
                setHidePage(prev => !prev);
                return;
              }
              setImageIndex(index);
              setZoom(1);
              setHidePage(false);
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
        {canReorderImages && (
          <span className="annotator-tabs-hint no-print">拖动页码调整识别顺序</span>
        )}
      </div>

      {props.locked && (
        <p className="learn-warn">已生成总结，标注与图片已锁定；如需修改请先撤销总结。</p>
      )}

      {props.moreActionsHost && createPortal(
        <div className="annotator-more-actions-body">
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
            disabled={batchRecognizing || editedBoxAnnotations.length === 0}
            onClick={() => void recognizeEditedBoxes()}
            title="把手动调整过大小的标记框拼成一张图，一次 OCR 重新识别题目文字"
          >
            {batchRecognizing ? "重新识别中…" : `重新识别手动修改框（${editedBoxAnnotations.length}）`}
          </button>
          <button
            className="learn-secondary"
            onClick={() => setHideImage(prev => !prev)}
            title={hideImage ? "显示图片与标注框" : "隐藏图片区域，保留标注列表与编辑"}
          >
            {hideImage ? "显示图片" : "隐藏图片"}
          </button>
          <button
            className="learn-secondary"
            onClick={() => setHideMarkers(prev => !prev)}
          >
            {hideMarkers ? "显示标记" : "隐藏标记"}
          </button>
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
        </div>,
        props.moreActionsHost,
      )}

      {!hidePage && activeImageAnnotations.length > 0 && (
        <ul className="annotator-list">
          {activeImageAnnotations.map(annotation => (
            <li
              key={annotation.id}
              className={`${annotation.source === "MODEL" ? "source-model" : "source-manual"}${annotation.id === selectedId ? " active" : ""}`}
            >
              <button onClick={() => pick(annotation)}>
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

      {!hidePage && !hideImage && (
        <div className="annotator-viewport" ref={viewportRef}>
          <div
            ref={surfaceRef}
            className={`annotator-surface ${editMode ? "editing" : "viewing"}`}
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
              const lowConfidence = annotation.source === "MODEL" && annotation.confidence < LOW_CONFIDENCE;
              const sourceClass = annotation.source === "MODEL" ? "model" : "manual";
              const badge = annotation.source === "MODEL"
                ? (lowConfidence ? "AI 低置信" : "AI 高置信")
                : "手工";
              return (
                <div
                  key={annotation.id}
                  data-annotation-id={annotation.id}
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
                  <em className="box-badge">{badge}</em>
                  {selectedBox && (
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
            {editMode && (draft || selected) && (
              <div
                ref={formRef}
                className={`annotator-form floating${formDragging ? " dragging" : ""}`}
                style={formStyle}
                onPointerDown={event => {
                  event.stopPropagation();
                  onFormPointerDown(event);
                }}
                onContextMenu={event => event.preventDefault()}
              >
                <div className="annotator-form-handle" title="长按拖动编辑框">
                  <span aria-hidden="true">⋮⋮</span>
                  <span>长按拖动</span>
                </div>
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
                    ref={stemRef}
                    value={stem}
                    onChange={e => setStem(e.target.value)}
                    rows={1}
                    maxLength={500}
                    placeholder="抄写题目原文，比「第3题错了」更容易定位到章节"
                  />
                </label>
                <div className="annotator-form-row">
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
                </div>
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
                  <div className="annotator-form-actions">
                    <button className="learn-primary" onClick={() => void saveDraft()}>
                      保存新标注
                    </button>
                  </div>
                ) : selected ? (
                  <div className="annotator-form-actions">
                    <div className="annotator-status-toggle" role="group" aria-label="错题标记切换">
                      <button
                        type="button"
                        className={status === "WRONG" ? "active" : ""}
                        aria-pressed={status === "WRONG"}
                        onClick={() => setStatus("WRONG")}
                      >
                        错题
                      </button>
                      <button
                        type="button"
                        className={status === "CORRECT" ? "active" : ""}
                        aria-pressed={status === "CORRECT"}
                        onClick={() => setStatus("CORRECT")}
                      >
                        正确
                      </button>
                    </div>
                    {(selected.boxEdited || boxChanged) && (
                      <button
                        type="button"
                        className="learn-secondary"
                        disabled={recognizing}
                        onClick={() => void recognizeSelected()}
                      >
                        {recognizing ? "识别中…" : "重新识别此框"}
                      </button>
                    )}
                    <button className="learn-primary" onClick={() => void saveSelected()}>
                      保存修改
                    </button>
                  </div>
                ) : null}
              </div>
            )}
          </div>
        </div>
      )}


    </div>
  );
}
