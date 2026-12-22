import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { createPortal, flushSync } from "react-dom";
import { imageObjectUrl, learnApi, learnErrorMessage, type Annotation, type Chapter, type Task, type TaskImage } from "../api";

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

/**
 * 章节列表按「任务 + 教材绑定」缓存：切换题集标签会卸载/重建本组件，
 * 没有缓存时每次切回图片页都会重复请求 /tasks/{id}/chapters（ADR-0109）。
 * 修改任务教材/年级后绑定字段变化，缓存键随之变化，会重新请求。
 */
const chaptersCache = new Map<string, Chapter[]>();
const chaptersInFlight = new Map<string, Promise<Chapter[]>>();

function chaptersCacheKey(task: Task): string {
  return `${task.id}:${task.gradeId ?? ""}:${task.grade}:${task.subject}:${task.publisher}:${task.edition}`;
}

function loadTaskChapters(task: Task): Promise<Chapter[]> {
  const key = chaptersCacheKey(task);
  const cached = chaptersCache.get(key);
  if (cached) return Promise.resolve(cached);
  let pending = chaptersInFlight.get(key);
  if (!pending) {
    pending = learnApi
      .taskChapters(task.id)
      .then(list => {
        chaptersCache.set(key, list);
        return list;
      })
      .finally(() => chaptersInFlight.delete(key));
    chaptersInFlight.set(key, pending);
  }
  return pending;
}

const MIN_BOX = 0.01;
const LOW_CONFIDENCE = 0.85;
const MIN_ZOOM = 1;
const MAX_ZOOM = 3;
const ZOOM_STEP = 0.25;

/** 错题按整份作业的阅读顺序排序：页码 → y → x（ADR-0128）。 */
function orderErrors(annotations: Annotation[], images: TaskImage[]): Annotation[] {
  const pageOrder = new Map(images.map((item, index) => [item.id, index]));
  return annotations
    .filter(annotation => annotation.status === "WRONG" && !annotation.mergedInto
      && pageOrder.has(annotation.imageId))
    .sort((a, b) => {
      const pageDiff = (pageOrder.get(a.imageId) ?? 0) - (pageOrder.get(b.imageId) ?? 0);
      if (pageDiff !== 0) return pageDiff;
      if (a.y !== b.y) return a.y - b.y;
      return a.x - b.x;
    });
}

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
  /** 当前题集标签是否显示图片视图：隐藏时保持挂载，避免切回时重新加载图片（ADR-0110）。 */
  active?: boolean;
  onChanged: () => Promise<void>;
  onError: (message: string) => void;
}) {
  const { task } = props;
  const [imageIndex, setImageIndex] = useState(0);
  const [imageUrl, setImageUrl] = useState<string | null>(null);
  const [imageUrlId, setImageUrlId] = useState<string | null>(null);
  const [imageLoadTick, setImageLoadTick] = useState(0);
  const [revealTick, setRevealTick] = useState(0);
  const [zoom, setZoom] = useState(1);
  const [hideImage, setHideImage] = useState(false);
  const [hideMarkers, setHideMarkers] = useState(false);
  const [hidePage, setHidePage] = useState(false);
  const [drawMode, setDrawMode] = useState(false);
  const [isDrawing, setIsDrawing] = useState(false);
  const [singleBusy, setSingleBusy] = useState(false);
  const [recognizing, setRecognizing] = useState(false);
  const [navBusy, setNavBusy] = useState(false);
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
  const [popoverPos, setPopoverPos] = useState<{ left: number; top: number } | null>(null);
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
  const pendingRevealRef = useRef<string | null>(null);
  const pendingRevealOuterRef = useRef(true);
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
  const zoomRef = useRef(1);
  const pinchRef = useRef<{
    startDistance: number;
    startZoom: number;
    lastMid: { x: number; y: number };
  } | null>(null);
  const panRef = useRef<{
    active: boolean;
    moved: boolean;
    pointerId: number;
    pointerType: string;
    targetBoxId: string | null;
    startX: number;
    startY: number;
    scrollLeft: number;
    scrollTop: number;
  }>({
    active: false,
    moved: false,
    pointerId: -1,
    pointerType: "",
    targetBoxId: null,
    startX: 0,
    startY: 0,
    scrollLeft: 0,
    scrollTop: 0,
  });

  const image = task.images[imageIndex] ?? null;

  useEffect(() => {
    zoomRef.current = zoom;
  }, [zoom]);

  useEffect(() => {
    if (task.images.length > 0 && imageIndex >= task.images.length) {
      setImageIndex(task.images.length - 1);
    }
  }, [task.images.length, imageIndex]);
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
    setPopoverPos(null);
    setFormDragging(false);
    setNavBusy(false);
  };

  useEffect(() => {
    setZoom(1);
    setImageIndex(0);
    setHideMarkers(false);
    setHidePage(false);
    setDrawMode(false);
    setIsDrawing(false);
    setRecognizing(false);
    setBatchRecognizing(false);
    pendingRevealRef.current = null;
    resetEditingState();
  }, [task.id]);
  useEffect(() => {
    if (props.locked) {
      setDrawMode(false);
      setIsDrawing(false);
      setSelectedId(null);
      setDraft(null);
      setPendingById({});
      pendingRef.current = {};
    }
  }, [props.locked]);


  useEffect(() => {
    if (!image) {
      setImageUrl(null);
      setImageUrlId(null);
      return;
    }
    let active = true;
    void imageObjectUrl(task.id, image.id)
      .then(url => {
        if (active) {
          setImageUrl(url);
          setImageUrlId(image.id);
        }
      })
      .catch(e => props.onError(learnErrorMessage(e)));
    const next = task.images[imageIndex + 1];
    if (next) {
      void imageObjectUrl(task.id, next.id).catch(() => undefined);
    }
    return () => {
      active = false;
    };
  }, [task.id, image?.id, task.images, imageIndex]);

  // 只列出当前任务绑定教材的章节（ADR-0052 #68b）；按任务+教材绑定缓存，切回图片页不重复请求（ADR-0109）
  const chaptersKey = chaptersCacheKey(task);
  useEffect(() => {
    let active = true;
    void loadTaskChapters(task)
      .then(list => {
        if (active) setChapters(list);
      })
      .catch(() => {
        if (active) setChapters([]);
      });
    return () => {
      active = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps -- task 对象每次渲染都会变，只按绑定键重查
  }, [chaptersKey]);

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

  const beginPan = (
    event: React.PointerEvent<HTMLElement>,
    targetBoxId: string | null,
  ) => {
    panRef.current = {
      active: true,
      moved: false,
      pointerId: event.pointerId,
      pointerType: event.pointerType || "mouse",
      targetBoxId,
      startX: event.clientX,
      startY: event.clientY,
      scrollLeft: viewportRef.current?.scrollLeft ?? 0,
      scrollTop: viewportRef.current?.scrollTop ?? 0,
    };
    try {
      event.currentTarget.setPointerCapture(event.pointerId);
    } catch {
      // 不支持 pointer capture 时仍按普通拖动处理
    }
  };

  const onPointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!image || props.locked) return;
    if (event.pointerType === "touch" && !event.isPrimary) return;
    if (event.button !== undefined && event.button !== 0) return;
    if (selected || draft) {
      // 点击面板与标注框之外区域退出编辑
      return;
    }
    if (drawMode) {
      const start = ratio(event.clientX, event.clientY);
      dragStart.current = start;
      setIsDrawing(true);
      setDraft({ x: start.x, y: start.y, w: 0, h: 0 });
      event.currentTarget.setPointerCapture(event.pointerId);
      return;
    }
    beginPan(event, null);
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
    if (pinchRef.current) return;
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
    const pan = panRef.current;
    if (pan.active) {
      const dx = event.clientX - pan.startX;
      const dy = event.clientY - pan.startY;
      if (!pan.moved && Math.hypot(dx, dy) < 6) return;
      pan.moved = true;
      if (viewportRef.current) {
        viewportRef.current.scrollLeft = pan.scrollLeft - dx;
        viewportRef.current.scrollTop = pan.scrollTop - dy;
      }
      return;
    }
    if (!drawMode) return;
    const start = dragStart.current;
    if (!start) return;
    setDraft({
      x: Math.min(start.x, point.x),
      y: Math.min(start.y, point.y),
      w: Math.abs(point.x - start.x),
      h: Math.abs(point.y - start.y),
    });
  };

  const onPointerUp = (event: React.PointerEvent<HTMLDivElement>) => {
    if (pinchRef.current) return;
    const pan = panRef.current;
    panRef.current = { ...pan, active: false, moved: false, targetBoxId: null };
    const activeInteraction = interaction.current;
    interaction.current = null;
    if (activeInteraction) {
      const edited = pendingRef.current[activeInteraction.id];
      const annotation = task.annotations.find(item => item.id === activeInteraction.id);
      if (!edited || !annotation
        || (edited.x === annotation.x && edited.y === annotation.y
          && edited.w === annotation.w && edited.h === annotation.h)) {
        updatePending(activeInteraction.id, null);
      }
      return;
    }
    if (pan.active) {
      if (!pan.moved && pan.targetBoxId) {
        const annotation = task.annotations.find(item => item.id === pan.targetBoxId);
        if (annotation) pick(annotation, false);
      }
      return;
    }
    if (drawMode) {
      setIsDrawing(false);
      const start = dragStart.current;
      dragStart.current = null;
      // 用抬起位置计算最终框（pointermove 的 state 可能尚未提交），并保留它以便自动打开编辑框
      const point = start ? ratio(event.clientX, event.clientY) : null;
      const box = start && point
        ? {
            x: Math.min(start.x, point.x),
            y: Math.min(start.y, point.y),
            w: Math.abs(point.x - start.x),
            h: Math.abs(point.y - start.y),
          }
        : draft;
      if (box && box.w >= MIN_BOX && box.h >= MIN_BOX) {
        setDraft(box);
      } else {
        setDraft(null);
      }
    }
  };

  const onPointerCancel = () => {
    const pan = panRef.current;
    panRef.current = { ...pan, active: false, moved: false, targetBoxId: null };
    interaction.current = null;
    if (pinchRef.current) return;
    if (drawMode) {
      setIsDrawing(false);
      dragStart.current = null;
      setDraft(null);
    }
  };

  const onBoxPointerDown = (
    event: React.PointerEvent<HTMLDivElement>,
    annotation: Annotation,
  ) => {
    if (props.locked) return;
    if (event.pointerType === "touch" && !event.isPrimary) return;
    if (event.pointerType === "mouse" && event.button !== 0) return;
    if (drawMode) return;
    event.stopPropagation();
    // 鼠标拖动框体直接移动；触摸端仅在选中后拖动框体移动标注，未选中时拖动平移图片、轻点选中
    if (event.pointerType === "mouse" || annotation.id === selectedId) {
      startBoxInteraction(event, annotation, "move");
      return;
    }
    beginPan(event, annotation.id);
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
      setDrawMode(false);
      setIsDrawing(false);
      setLabel("");
      setStem("");
      setQuestionType(QUESTION_TYPES[QUESTION_TYPES.length - 1]);
      setFormOffset({ x: 0, y: 0 });
      await props.onChanged();
      return true;
    } catch (e) {
      props.onError(learnErrorMessage(e));
      return false;
    }
  };

  const saveSelected = async (jumpToNext = false): Promise<boolean> => {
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
      setFormOffset({ x: 0, y: 0 });
      const becameCorrect = selected.status === "WRONG" && status === "CORRECT";
      const nextError = becameCorrect
        ? (() => {
            const list = orderErrors(task.annotations, task.images);
            const index = list.findIndex(annotation => annotation.id === selected.id);
            return index >= 0 ? list[index + 1] ?? null : null;
          })()
        : null;
      await props.onChanged();
      if (jumpToNext && becameCorrect && nextError) {
        openErrorAnnotation(nextError);
      } else {
        setSelectedId(null);
      }
      return true;
    } catch (e) {
      props.onError(learnErrorMessage(e));
      return false;
    }
  };

  const saveCurrent = async (jumpToNext = false): Promise<boolean> => {
    if (draft) return saveDraft();
    if (selected) return saveSelected(jumpToNext);
    return true;
  };

  const pick = (annotation: Annotation, scroll = true, scrollOuter = true) => {
    if (annotation.status === "DELETED") return;
    setSelectedId(annotation.id);
    setDraft(null);
    setFormOffset({ x: 0, y: 0 });
    restoreFields(annotation);
    if (!scroll) return;
    pendingRevealOuterRef.current = scrollOuter;
    pendingRevealRef.current = annotation.id;
    setRevealTick(tick => tick + 1);
  };

  /**
   * 把目标标注滚动到图片视口内并完整可见（ADR-0132）：
   * 1) 先滚动外层抽屉，让图片视图整体位于吸顶栏下方；
   * 2) 再滚动内层视口，使错题框（含上方标签与手柄）完整显示；
   *    当图片视图高度足够容纳错题框 + 编辑浮层时，把框贴近底部、上方留给编辑框。
   * 图片未加载完成时返回 false，由 img onLoad 后重新触发。
   */
  const scrollAnnotationIntoView = (annotationId: string, scrollOuter: boolean): boolean => {
    const viewport = viewportRef.current;
    const surface = surfaceRef.current;
    const target = surface?.querySelector<HTMLElement>(`[data-annotation-id="${annotationId}"]`);
    const img = surface?.querySelector("img");
    if (!viewport || !surface || !target || !img
      || !img.complete || img.naturalWidth === 0) {
      return false;
    }
    const viewportH = viewport.clientHeight;
    const viewportW = viewport.clientWidth;
    if (viewportH <= 0 || viewportW <= 0) return false;

    if (scrollOuter) {
      const drawer = viewport.closest<HTMLElement>(".learn-drawer");
      if (drawer) {
        const topbar = drawer.querySelector<HTMLElement>(".learn-drawer-topbar");
        const sticky = (topbar?.getBoundingClientRect().height ?? 0) + 4;
        const viewportTopInDrawer = viewport.getBoundingClientRect().top
          - drawer.getBoundingClientRect().top + drawer.scrollTop;
        const desired = Math.max(0, viewportTopInDrawer - sticky);
        if (Math.abs(drawer.scrollTop - desired) > 1) {
          drawer.scrollTo({ top: desired, behavior: "auto" });
        }
      } else {
        const header = document.querySelector<HTMLElement>(".learn-header");
        const sticky = (header?.getBoundingClientRect().height ?? 0) + 4;
        const viewportTop = viewport.getBoundingClientRect().top + window.scrollY;
        const desired = Math.max(0, viewportTop - sticky);
        if (Math.abs(window.scrollY - desired) > 1) {
          window.scrollTo({ top: desired, behavior: "auto" });
        }
      }
    }

    const surfaceRect = surface.getBoundingClientRect();
    const boxRect = target.getBoundingClientRect();
    const boxLeft = boxRect.left - surfaceRect.left + viewport.scrollLeft;
    const boxTop = boxRect.top - surfaceRect.top + viewport.scrollTop;
    const boxW = target.offsetWidth || boxRect.width;
    const boxH = target.offsetHeight || boxRect.height;
    const labelSpace = 30;
    const handleSpace = 14;
    const formH = formRef.current?.offsetHeight ?? 0;
    let desiredBoxTop: number;
    if (formH > 0 && formH + boxH + labelSpace + handleSpace + 24 <= viewportH) {
      desiredBoxTop = viewportH - boxH - handleSpace - 12;
    } else {
      desiredBoxTop = (viewportH - boxH) / 2 + labelSpace / 2 - 3;
    }
    const maxScrollTop = Math.max(0, surface.offsetHeight - viewportH);
    const maxScrollLeft = Math.max(0, surface.offsetWidth - viewportW);
    const nextScrollTop = clamp(boxTop - desiredBoxTop, 0, maxScrollTop);
    const nextScrollLeft = clamp(boxLeft - (viewportW - boxW) / 2, 0, maxScrollLeft);
    viewport.scrollTo({ left: nextScrollLeft, top: nextScrollTop, behavior: "auto" });
    return true;
  };

  const scrollPageTabsToTop = () => {
    const tabs = tabsRef.current;
    if (!tabs) return;
    const drawer = tabs.closest<HTMLElement>(".learn-drawer");
    if (drawer) {
      const topbarHeight = drawer.querySelector<HTMLElement>(".learn-drawer-topbar")
        ?.getBoundingClientRect().height ?? 0;
      const target = tabs.getBoundingClientRect().top - drawer.getBoundingClientRect().top
        + drawer.scrollTop - topbarHeight - 8;
      drawer.scrollTo({ top: Math.max(0, target), behavior: "smooth" });
      return;
    }
    const headerHeight = document.querySelector<HTMLElement>(".learn-header")
      ?.getBoundingClientRect().height ?? 0;
    const target = tabs.getBoundingClientRect().top + window.scrollY - headerHeight - 8;
    window.scrollTo({ top: Math.max(0, target), behavior: "smooth" });
  };

  const openErrorAnnotation = (target: Annotation) => {
    const targetIndex = task.images.findIndex(item => item.id === target.imageId);
    if (targetIndex < 0) return;
    if (targetIndex !== imageIndex) {
      setImageIndex(targetIndex);
      setZoom(1);
      setDraft(null);
      setPendingById({});
      pendingRef.current = {};
      interaction.current = null;
      dragStart.current = null;
      setFormOffset({ x: 0, y: 0 });
    }
    setHidePage(false);
    setHideImage(false);
    setHideMarkers(false);
    pick(target);
  };

  const jumpToError = async (target: Annotation) => {
    if (!selected || navBusy) return;
    setNavBusy(true);
    try {
      if (isDirty) {
        const shouldSave = window.confirm("当前修改未保存，是否保存？");
        if (shouldSave) {
          if (!(await saveCurrent())) return;
        } else {
          discardDirty();
        }
      }
      openErrorAnnotation(target);
    } finally {
      setNavBusy(false);
    }
  };

  const startBoxInteraction = (
    event: React.PointerEvent<HTMLElement>,
    annotation: Annotation,
    kind: "move" | "resize",
    corner?: Corner,
  ) => {
    if (props.locked) return;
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

  const onFormHandlePointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    event.stopPropagation();
    const pointerId = event.pointerId;
    const drag = formDragRef.current;
    drag.active = true;
    setFormDragging(true);
    drag.startX = event.clientX;
    drag.startY = event.clientY;
    drag.originX = formOffset.x;
    drag.originY = formOffset.y;
    drag.pointerId = pointerId;
    try {
      formRef.current?.setPointerCapture(pointerId);
    } catch {
      // 不支持 pointer capture 时仍按普通拖动处理
    }
    formDragCleanupRef.current?.();
    const onMove = (moveEvent: PointerEvent) => {
      if (moveEvent.pointerId !== pointerId) return;
      moveEvent.preventDefault();
      const formRect = formRef.current?.getBoundingClientRect();
      const baseLeft = popoverPos?.left ?? 0;
      const baseTop = popoverPos?.top ?? 0;
      let nextX = drag.originX + moveEvent.clientX - drag.startX;
      let nextY = drag.originY + moveEvent.clientY - drag.startY;
      if (formRect) {
        const margin = 8;
        const minX = margin - baseLeft;
        const maxX = window.innerWidth - formRect.width - margin - baseLeft;
        const minY = margin - baseTop;
        const maxY = window.innerHeight - formRect.height - margin - baseTop;
        nextX = Math.min(Math.max(nextX, minX), Math.max(minX, maxX));
        nextY = Math.min(Math.max(nextY, minY), Math.max(minY, maxY));
      }
      setFormOffset({ x: nextX, y: nextY });
    };
    const finish = () => {
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("pointerup", finish);
      window.removeEventListener("pointercancel", finish);
      if (formDragCleanupRef.current === finish) formDragCleanupRef.current = null;
      drag.active = false;
      setFormDragging(false);
    };
    window.addEventListener("pointermove", onMove, { passive: false });
    window.addEventListener("pointerup", finish);
    window.addEventListener("pointercancel", finish);
    formDragCleanupRef.current = finish;
  };

  const closeEditor = () => {
    stopFormDragSession();
    resetEditingState();
    setDrawMode(false);
    setIsDrawing(false);
  };

  const closeEditorWithConfirm = () => {
    if (!draft && !selected) return;
    if (isDirty) {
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

  useEffect(() => {
    const handlePointerDown = (event: PointerEvent) => {
      if (!draft && !selected) return;
      const target = event.target;
      if (target instanceof Node && formRef.current?.contains(target)) return;
      if (target instanceof Element && target.closest(".learn-print-root")) return;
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
        void (async () => {
          if (shouldSave) {
            if (await saveCurrent()) closeEditor();
          } else {
            discardDirty();
            closeEditor();
          }
        })();
      } else {
        closeEditor();
      }
    };
    document.addEventListener("pointerdown", handlePointerDown, true);
    return () => document.removeEventListener("pointerdown", handlePointerDown, true);
  });

  const recognizeSelected = async () => {
    if (!selected || recognizing) return;
    const previous = selected;
    const box = pendingById[selected.id]
      ?? { x: selected.x, y: selected.y, w: selected.w, h: selected.h };
    setRecognizing(true);
    try {
      const recognized = await learnApi.recognizeBox(task.id, selected.id, box, props.purpose);
      updatePending(selected.id, null);
      // 重新识别后自动回填编辑框（ADR-0124）：用户没填的题干/题型用返回值补上，已手动改过的保留
      const previousStatus =
        previous.status === "CORRECT" || previous.status === "UNSURE" ? previous.status : "WRONG";
      const recognizedStatus =
        recognized.status === "CORRECT" || recognized.status === "UNSURE" ? recognized.status : "WRONG";
      setLabel(prev => (prev === previous.label ? recognized.label : prev));
      setErrorType(prev => (prev === (previous.errorType || ERROR_TYPES[0])
        ? (recognized.errorType || prev) : prev));
      setStatus(prev => (prev === previousStatus ? recognizedStatus : prev));
      setChapterId(prev => (prev === (previous.chapterId ?? "") ? (recognized.chapterId ?? "") : prev));
      setQuestionType(prev => {
        const unchanged = prev === (previous.questionType || "未分类");
        if (!prev || prev === "未分类" || unchanged) {
          const next = recognized.questionType || "未分类";
          return next;
        }
        return prev;
      });
      setStem(prev => {
        if (prev.trim() && prev !== (previous.stem ?? "")) return prev;
        if (prev.trim()) return prev;
        const recognizedText =
          (recognized.stem || recognized.editedQuestionText || recognized.questionText || "").trim();
        return recognizedText ? recognizedText.slice(0, 500) : prev;
      });
      await props.onChanged();
    } catch (e) {
      props.onError(learnErrorMessage(e));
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

  // 移动端两指缩放：只在图片区域、两指同时触摸时拦截默认手势（ADR-0131）
  useEffect(() => {
    const surface = surfaceRef.current;
    if (!surface || !image || hidePage || hideImage) return;
    pinchRef.current = null;

    const midpoint = (a: Touch, b: Touch) => ({
      x: (a.clientX + b.clientX) / 2,
      y: (a.clientY + b.clientY) / 2,
    });

    const onTouchStart = (event: TouchEvent) => {
      if (event.touches.length !== 2) return;
      event.preventDefault();
      const active = interaction.current;
      if (active) {
        interaction.current = null;
        updatePending(active.id, null);
      }
      panRef.current = { ...panRef.current, active: false, moved: false, targetBoxId: null };
      if (drawMode) {
        setIsDrawing(false);
        dragStart.current = null;
        setDraft(null);
      }
      const a = event.touches.item(0);
      const b = event.touches.item(1);
      if (!a || !b) return;
      pinchRef.current = {
        startDistance: Math.max(Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY), 1),
        startZoom: zoomRef.current,
        lastMid: midpoint(a, b),
      };
    };

    const onTouchMove = (event: TouchEvent) => {
      const pinch = pinchRef.current;
      if (!pinch || event.touches.length !== 2) return;
      event.preventDefault();
      const a = event.touches.item(0);
      const b = event.touches.item(1);
      if (!a || !b) return;
      const mid = midpoint(a, b);
      const distance = Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY);
      const nextZoom = Number(
        clamp(pinch.startZoom * (distance / pinch.startDistance), MIN_ZOOM, MAX_ZOOM).toFixed(3),
      );
      const viewport = viewportRef.current;
      if (viewport) {
        const rect = viewport.getBoundingClientRect();
        const currentZoom = zoomRef.current;
        const scale = nextZoom / currentZoom;
        const targetLeft = (viewport.scrollLeft + (pinch.lastMid.x - rect.left)) * scale
          - (mid.x - rect.left);
        const targetTop = (viewport.scrollTop + (pinch.lastMid.y - rect.top)) * scale
          - (mid.y - rect.top);
        if (Math.abs(nextZoom - currentZoom) > 0.0005) {
          zoomRef.current = nextZoom;
          flushSync(() => setZoom(nextZoom));
        }
        viewport.scrollLeft = Math.max(0, targetLeft);
        viewport.scrollTop = Math.max(0, targetTop);
      }
      pinch.lastMid = mid;
    };

    const onTouchEnd = (event: TouchEvent) => {
      if (event.touches.length < 2) {
        pinchRef.current = null;
      }
    };

    const preventNativeGesture = (event: Event) => {
      event.preventDefault();
    };

    surface.addEventListener("touchstart", onTouchStart, { passive: false });
    surface.addEventListener("touchmove", onTouchMove, { passive: false });
    surface.addEventListener("touchend", onTouchEnd);
    surface.addEventListener("touchcancel", onTouchEnd);
    surface.addEventListener("gesturestart", preventNativeGesture);
    surface.addEventListener("gesturechange", preventNativeGesture);
    return () => {
      pinchRef.current = null;
      surface.removeEventListener("touchstart", onTouchStart);
      surface.removeEventListener("touchmove", onTouchMove);
      surface.removeEventListener("touchend", onTouchEnd);
      surface.removeEventListener("touchcancel", onTouchEnd);
      surface.removeEventListener("gesturestart", preventNativeGesture);
      surface.removeEventListener("gesturechange", preventNativeGesture);
    };
  }, [image?.id, hidePage, hideImage, drawMode]);

  // 选中跳转后等待目标图片加载完成再滚动定位（ADR-0132）
  useEffect(() => {
    const id = pendingRevealRef.current;
    if (!id || !image || imageUrlId !== image.id) return;
    const surface = surfaceRef.current;
    const img = surface?.querySelector("img");
    if (!img || !img.complete || img.naturalWidth === 0) return;
    const raf = requestAnimationFrame(() => {
      if (pendingRevealRef.current !== id) return;
      if (scrollAnnotationIntoView(id, pendingRevealOuterRef.current)) pendingRevealRef.current = null;
    });
    return () => cancelAnimationFrame(raf);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [revealTick, imageLoadTick, selectedId, imageIndex, imageUrl, imageUrlId,
    hidePage, hideImage, hideMarkers, zoom, image?.id]);

  if (task.images.length === 0) {
    return <p className="empty">还没有图片，先上传已批改的试卷或作业照片。</p>;
  }

  const activeImageAnnotations = task.annotations.filter(
    annotation => annotation.imageId === image?.id && annotation.status === "WRONG",
  );
  const visibleAnnotations = hideMarkers ? [] : activeImageAnnotations;
  const orderedErrors = orderErrors(task.annotations, task.images);
  const selectedErrorIndex = selected
    ? orderedErrors.findIndex(annotation => annotation.id === selected.id)
    : -1;
  const prevError = selectedErrorIndex > 0 ? orderedErrors[selectedErrorIndex - 1] : null;
  const nextError = selectedErrorIndex >= 0 && selectedErrorIndex < orderedErrors.length - 1
    ? orderedErrors[selectedErrorIndex + 1]
    : null;
  const editedBoxAnnotations = task.annotations.filter(
    annotation => annotation.boxEdited && annotation.imageId === image?.id
      && annotation.status !== "DELETED" && !annotation.mergedInto,
  );
  const zoomIn = () => setZoom(prev => Math.min(MAX_ZOOM, Number((prev + ZOOM_STEP).toFixed(2))));
  const zoomOut = () => setZoom(prev => Math.max(MIN_ZOOM, Number((prev - ZOOM_STEP).toFixed(2))));

  const deleteCurrentImage = async () => {
    if (!image || props.locked || task.status === "ANALYZING") return;
    const message = `删除第 ${image.ordinal} 页图片？该页的错题、全题与试卷内容会一并删除，且无法恢复。`;
    if (!window.confirm(message)) return;
    try {
      await learnApi.deleteImage(task.id, image.id);
      setSelectedId(null);
      setDraft(null);
      setPendingById({});
      pendingRef.current = {};
      interaction.current = null;
      dragStart.current = null;
      await props.onChanged();
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };

  const analyzeCurrentImage = async () => {
    if (!image || singleBusy) return;
    setSingleBusy(true);
    try {
      await learnApi.analyzeImage(task.id, image.id, props.modelId, props.purpose);
      await props.onChanged();
    } catch (e) {
      props.onError(learnErrorMessage(e));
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
      props.onError(learnErrorMessage(e));
    } finally {
      setBatchRecognizing(false);
    }
  };

  const formAnchor = draft
    ?? (selected ? (pendingById[selected.id] ?? selected) : null);
  const formOpen = !!formAnchor && !props.locked && !isDrawing;
  const formStyle: React.CSSProperties = popoverPos
    ? {
        left: `${popoverPos.left}px`,
        top: `${popoverPos.top}px`,
        transform: `translate(${formOffset.x}px, ${formOffset.y}px)`,
      }
    : { left: 0, top: 0, visibility: "hidden" };

  useLayoutEffect(() => {
    if (!formAnchor) {
      setPopoverPos(null);
      setFormOffset({ x: 0, y: 0 });
      return;
    }
    const compute = () => {
      const form = formRef.current;
      const surface = surfaceRef.current;
      if (!form || !surface) return;
      const rect = surface.getBoundingClientRect();
      const fw = form.offsetWidth;
      const ax = rect.left + formAnchor.x * rect.width;
      const ay = rect.top + formAnchor.y * rect.height;
      const margin = 8;
      const drawer = surface.closest<HTMLElement>(".learn-drawer");
      const stickyBottom = drawer
        ? drawer.querySelector<HTMLElement>(".learn-drawer-topbar")?.getBoundingClientRect().bottom ?? 0
        : document.querySelector<HTMLElement>(".learn-header")?.getBoundingClientRect().bottom ?? 0;
      // 移动端软键盘会缩小 visualViewport（window.innerHeight 在 iOS 上不变），
      // 编辑浮层必须限制在可见视口内，否则输入时会被键盘推出屏幕（ADR-0136）
      const vv = window.visualViewport;
      const viewTop = vv?.offsetTop ?? 0;
      const viewLeft = vv?.offsetLeft ?? 0;
      const viewWidth = vv?.width ?? window.innerWidth;
      const viewHeight = vv?.height ?? window.innerHeight;
      const viewBottom = viewTop + viewHeight;
      const viewRight = viewLeft + viewWidth;
      const safeTop = Math.max(viewTop + margin, Math.min(stickyBottom + margin, viewBottom - 80));
      const safeBottom = viewBottom - margin;
      const availableHeight = Math.max(80, safeBottom - safeTop);
      if (form.offsetHeight > availableHeight) {
        form.style.maxHeight = `${availableHeight}px`;
      } else if (form.style.maxHeight) {
        form.style.maxHeight = "";
      }
      const fh = form.offsetHeight;
      const safeLeft = viewLeft + margin;
      const left = Math.min(Math.max(ax, safeLeft), Math.max(safeLeft, viewRight - fw - margin));
      let top = ay - fh - 8;
      if (top < safeTop) {
        const below = ay + formAnchor.h * rect.height + 8;
        top = below + fh <= safeBottom ? below : Math.max(safeTop, safeBottom - fh);
      }
      if (top + fh > safeBottom) {
        top = Math.max(safeTop, safeBottom - fh);
      }
      if (top < safeTop) top = safeTop;
      setPopoverPos(prev =>
        prev && Math.abs(prev.left - left) < 0.5 && Math.abs(prev.top - top) < 0.5
          ? prev
          : { left, top },
      );
      const active = document.activeElement;
      if (active instanceof HTMLElement && form.contains(active)) {
        const formRect = form.getBoundingClientRect();
        const activeRect = active.getBoundingClientRect();
        if (activeRect.bottom > formRect.bottom - 4) {
          form.scrollTop += activeRect.bottom - formRect.bottom + 8;
        } else if (activeRect.top < formRect.top + 4) {
          form.scrollTop -= formRect.top - activeRect.top + 8;
        }
      }
    };
    const recomputeSoon = () => {
      compute();
      window.setTimeout(compute, 120);
      window.setTimeout(compute, 320);
    };
    compute();
    const raf = requestAnimationFrame(compute);
    const viewport = viewportRef.current;
    const drawer = tabsRef.current?.closest<HTMLElement>(".learn-drawer")
      ?? viewport?.closest<HTMLElement>(".learn-drawer");
    const observer = typeof ResizeObserver !== "undefined"
      ? new ResizeObserver(compute)
      : null;
    if (observer && formRef.current) observer.observe(formRef.current);
    const formEl = formRef.current;
    const onFocusIn = () => {
      setFormOffset({ x: 0, y: 0 });
      recomputeSoon();
    };
    const onFocusOut = () => {
      window.setTimeout(compute, 120);
      window.setTimeout(compute, 320);
    };
    formEl?.addEventListener("focusin", onFocusIn);
    formEl?.addEventListener("focusout", onFocusOut);
    window.addEventListener("resize", compute);
    window.addEventListener("scroll", compute, { passive: true });
    window.visualViewport?.addEventListener("resize", compute);
    window.visualViewport?.addEventListener("scroll", compute);
    drawer?.addEventListener("scroll", compute, { passive: true });
    viewport?.addEventListener("scroll", compute, { passive: true });
    return () => {
      cancelAnimationFrame(raf);
      observer?.disconnect();
      formEl?.removeEventListener("focusin", onFocusIn);
      formEl?.removeEventListener("focusout", onFocusOut);
      window.removeEventListener("resize", compute);
      window.removeEventListener("scroll", compute);
      window.visualViewport?.removeEventListener("resize", compute);
      window.visualViewport?.removeEventListener("scroll", compute);
      drawer?.removeEventListener("scroll", compute);
      viewport?.removeEventListener("scroll", compute);
      if (formEl) formEl.style.maxHeight = "";
    };
    // formOpen 必须参与依赖：拖动结束时 isDrawing 才变为 false，此前 formRef 不存在、位置没有计算（ADR-0113）
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [formOpen, selectedId, draft?.x, draft?.y, draft?.w, draft?.h, zoom, imageIndex,
    imageUrl, imageUrlId, imageLoadTick, hidePage, hideImage]);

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
      props.onError(learnErrorMessage(e));
    }
  };

  const active = props.active !== false;

  return (
    <div className="annotator" style={active ? undefined : { display: "none" }}>
      <div
        ref={tabsRef}
        className={`annotator-tabs${canReorderImages ? " annotator-tabs-reorderable" : ""}`}
      >
        <button
          type="button"
          className={`annotator-mode-toggle${drawMode ? " active" : ""}`}
          aria-pressed={drawMode}
          disabled={props.locked}
          title={
            props.locked
              ? "已生成总结，标注与图片已锁定；如需修改请先撤销总结"
              : drawMode
                ? "当前拖动图片会绘制新标注框，点击取消"
                : "在图片上拖动绘制新的标注框"
          }
          onClick={() => {
            if (props.locked) {
              props.onError("已生成总结，标注与图片已锁定；如需修改请先撤销总结");
              return;
            }
            if (drawMode) {
              setDrawMode(false);
              setDraft(null);
              dragStart.current = null;
            } else {
              closeEditor();
              setDrawMode(true);
            }
          }}
        >
          {props.locked ? "已锁定" : drawMode ? "取消新增" : "新增标注"}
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
                const nextHidden = !hidePage;
                setHidePage(nextHidden);
                if (!nextHidden) window.requestAnimationFrame(scrollPageTabsToTop);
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
              window.requestAnimationFrame(scrollPageTabsToTop);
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

      {active && props.moreActionsHost && createPortal(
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
            disabled={props.locked || task.status === "ANALYZING" || !image}
            title={
              props.locked
                ? "已生成总结，标注与图片已锁定；如需删除请先撤销总结"
                : task.status === "ANALYZING"
                  ? "识别中不能删除图片"
                  : "删除当前页图片，以及该页识别出的错题、全题与试卷内容"
            }
            onClick={() => void deleteCurrentImage()}
          >
            删除当前图片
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
              <button onClick={() => pick(annotation, true, false)}>
                <strong>{annotation.label}</strong>
              </button>
            </li>
          ))}
        </ul>
      )}

      {!hidePage && !hideImage && (
        <div className="annotator-viewport" ref={viewportRef}>
          <div
            ref={surfaceRef}
            className={`annotator-surface ${drawMode ? "editing" : "viewing"}`}
            style={{ width: `${zoom * 100}%` }}
            onPointerDown={onPointerDown}
            onPointerMove={onPointerMove}
            onPointerUp={onPointerUp}
            onPointerCancel={onPointerCancel}
            onContextMenu={event => event.preventDefault()}
          >
            {imageUrl && (
              <img
                src={imageUrl}
                alt={`试卷第 ${image?.ordinal} 页`}
                draggable={false}
                onLoad={() => setImageLoadTick(tick => tick + 1)}
                onContextMenu={event => event.preventDefault()}
              />
            )}
            {visibleAnnotations.map(annotation => {
              const box = pendingById[annotation.id] ?? annotation;
              const selectedBox = annotation.id === selectedId;
              const lowConfidence = annotation.source === "MODEL" && annotation.confidence < LOW_CONFIDENCE;
              const sourceClass = annotation.source === "MODEL" ? "model" : "manual";
              const confidenceText = typeof annotation.confidence === "number"
                ? annotation.confidence.toFixed(2)
                : "";
              const badge = annotation.source === "MODEL"
                ? `${lowConfidence ? "AI 低置信" : "AI 高置信"} ${confidenceText}`.trim()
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
                  onPointerDown={event => onBoxPointerDown(event, annotation)}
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
          </div>
        </div>
      )}


      {active && formOpen && createPortal(
        <div
          ref={formRef}
          className={`annotator-form-popover${formDragging ? " dragging" : ""}`}
          style={formStyle}
          onPointerDown={event => event.stopPropagation()}
          onContextMenu={event => event.preventDefault()}
        >
          <div className="annotator-form-topbar">
            <div
              className="annotator-form-handle"
              title="拖动编辑面板"
              onPointerDown={onFormHandlePointerDown}
            >
              <span aria-hidden="true">⋮⋮</span>
              <span>拖动</span>
            </div>
            <div className="annotator-form-topbar-right">
              {selected && (prevError || nextError) && (
                <div className="annotator-form-nav">
                  {prevError && (
                    <button
                      type="button"
                      disabled={navBusy}
                      onClick={() => void jumpToError(prevError)}
                    >
                      上一个
                    </button>
                  )}
                  {nextError && (
                    <button
                      type="button"
                      disabled={navBusy}
                      onClick={() => void jumpToError(nextError)}
                    >
                      下一个
                    </button>
                  )}
                </div>
              )}
              <button
                type="button"
                className="annotator-form-close"
                onClick={() => closeEditorWithConfirm()}
              >
                关闭
              </button>
            </div>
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
            题干（可选）
            <textarea
              ref={stemRef}
              value={stem}
              onChange={e => setStem(e.target.value)}
              rows={1}
              maxLength={500}
              placeholder="抄写题目原文，便于教材匹配"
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
              {(selected.source === "MANUAL" || selected.boxEdited || boxChanged) && (
                <button
                  type="button"
                  className="learn-secondary"
                  disabled={recognizing}
                  onClick={() => void recognizeSelected()}
                >
                  {recognizing ? "识别中…" : "重新识别"}
                </button>
              )}
              <button className="learn-primary" onClick={() => void saveSelected(true)}>
                保存修改
              </button>
            </div>
          ) : null}
        </div>,
        document.body,
      )}

    </div>
  );
}
