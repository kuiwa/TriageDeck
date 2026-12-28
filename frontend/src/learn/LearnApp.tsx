import { startTransition, useEffect, useMemo, useRef, useState, type ReactNode, Fragment } from "react";
import { createPortal, flushSync } from "react-dom";
import { Modal } from "../shared/components/Modal";
import { LegalDialog } from "../shared/legal/LegalDialog";
import type { LegalDocId } from "../shared/legal/legalDocs";
import {
  learnUserManager,
  LEARN_CALLBACK_PATH,
  completeLearnSigninCallback,
  signinWithLocaleLearn,
  signoutLearn,
} from "./userManager";
import {
  learnApi,
  learnErrorMessage,
  preloadExamDocumentAssets,
  currentToken,
  type Annotation,
  type Child,
  type Grade,
  type DraftChapter,
  type Task,
  type TaskImage,
  type Textbook,
  type TextbookOption,
  type TextbookDraft,
  type TextbookJob,
  type TextbookDraftStats,
  type LearnUnit,
  type StageReport,
  type ExamDocument,
  type TaskSummary,
  type LearnSettings,
  type PromptPreset,
} from "./api";
import { AnnotationCanvas } from "./components/AnnotationCanvas";
import { MarkdownView } from "./components/MarkdownView";
import { ExamDocumentView } from "./components/ExamDocumentView";

type View = "tasks" | "textbooks" | "settings";

const STATUS_LABEL: Record<string, string> = {
  PENDING: "待分析",
  ANALYZING: "识别中",
  ANALYZED: "已标注",
  SUMMARIZED: "已总结",
  FAILED: "失败",
};

/** 年级下拉的排序：常见叫法优先，其它按中文排序排在后面（ADR-0044）。 */
const GRADE_ORDER = ["一年级", "二年级", "三年级", "四年级", "五年级", "六年级",
  "七年级", "八年级", "九年级", "高一", "高二", "高三"];

function distinctValues(values: string[]): string[] {
  return Array.from(new Set(values));
}

/** 注册只填邮箱与密码（ADR-0139）：没有名/姓时用邮箱前缀作为默认昵称。 */
function profileDisplayName(profile: Record<string, unknown>): string {
  const read = (key: string) =>
    typeof profile[key] === "string" ? (profile[key] as string).trim() : "";
  const given = read("given_name");
  const full = read("name");
  const preferred = read("preferred_username");
  const email = read("email");
  const withoutDomain = (value: string) =>
    value.includes("@") ? value.slice(0, value.indexOf("@")) : value;
  return given || full || withoutDomain(preferred) || withoutDomain(email) || preferred || email;
}

const SUBJECT_ORDER = ["语文", "数学", "英语", "物理", "化学", "生物", "历史", "地理", "道德与法治", "科学"];

function sortSubjects(values: string[]): string[] {
  const rank = (value: string) => {
    const index = SUBJECT_ORDER.indexOf(value);
    return index < 0 ? SUBJECT_ORDER.length : index;
  };
  return [...values].sort((a, b) => rank(a) - rank(b) || a.localeCompare(b, "zh"));
}

/** 年级去掉末尾「上/下」得到基础年级（ADR-0067 #111）。 */
function baseGrade(value: string): string {
  return value.length > 1 && (value.endsWith("上") || value.endsWith("下"))
    ? value.slice(0, -1)
    : value;
}

/** 教材年级与成员所选年级的兼容匹配：七年级上/下 ↔ 七年级（ADR-0067）。 */
function matchesGrade(bookGrade: string, selected: string): boolean {
  if (bookGrade === selected) return true;
  const bookBase = baseGrade(bookGrade);
  const selectedBase = baseGrade(selected);
  return bookBase === selectedBase;
}

/** 知识库年级展开为「上/下」学期选项；已经是带学期写法或旧数据原样保留。 */
function semesterGradeOptions(kbGrades: string[]): string[] {
  const values: string[] = [];
  for (const grade of kbGrades) {
    if (grade.endsWith("上") || grade.endsWith("下")) {
      values.push(grade);
    } else {
      values.push(`${grade}上`, `${grade}下`);
    }
  }
  return sortGrades(Array.from(new Set(values)));
}

function semesterRank(value: string): number {
  if (value.endsWith("上")) return 0;
  if (value.endsWith("下")) return 1;
  return 2;
}

function wrongCountOf(task: Task): number {
  if (typeof task.wrongCount === "number") return task.wrongCount;
  return task.annotations.filter(annotation => annotation.status === "WRONG" && !annotation.mergedInto).length;
}

function summaryToTask(item: TaskSummary): Task {
  return {
    id: item.id,
    childId: item.childId,
    gradeId: item.gradeId ?? null,
    grade: item.grade ?? "",
    subject: item.subject ?? "",
    publisher: "",
    edition: "",
    title: item.title,
    unitNo: null,
    unitLabel: "",
    examDate: item.examDate ?? null,
    status: item.status,
    progress: item.progress,
    imageCount: item.imageCount,
    analysisCount: item.status === "PENDING" || item.status === "FAILED" ? 0 : 1,
    canReanalyze: false,
    deprecated: item.deprecated ?? false,
    errorMessage: "",
    note: "",
    recognizePromptUsed: "",
    createdAt: item.createdAt,
    updatedAt: item.createdAt,
    images: [],
    annotations: [],
    hasSummary: item.hasSummary,
    wrongCount: item.wrongCount,
    detailed: false,
  };
}

function copyText(text: string) {
  void navigator.clipboard?.writeText(text).catch(() => undefined);
}

/**
 * 把首屏非必需的请求推迟到首屏绘制后的空闲时段（ADR-0108）。
 * 返回取消函数；不支持 requestIdleCallback 的环境退回 setTimeout(0)。
 */
function runWhenIdle(task: () => void, timeoutMs = 800): () => void {
  if (typeof window.requestIdleCallback === "function") {
    const id = window.requestIdleCallback(() => task(), { timeout: timeoutMs });
    return () => window.cancelIdleCallback(id);
  }
  const timer = window.setTimeout(task, 0);
  return () => window.clearTimeout(timer);
}

/**
 * 可见时按固定间隔轮询，页面隐藏时暂停、回到前台立即查一次；
 * 连续失败按 2 倍退避（上限 6 倍间隔）；poll 返回 false 时停止（ADR-0107）。
 */
function useAdaptivePolling(enabled: boolean, poll: () => Promise<boolean>, intervalMs: number) {
  const pollRef = useRef(poll);
  pollRef.current = poll;
  useEffect(() => {
    if (!enabled) return;
    let disposed = false;
    let timer: number | undefined;
    let failures = 0;

    function schedule(delay: number) {
      if (disposed || document.hidden) return;
      timer = window.setTimeout(() => void tick(), delay);
    }

    async function tick() {
      timer = undefined;
      if (disposed || document.hidden) return;
      let keepGoing = true;
      try {
        keepGoing = await pollRef.current();
        failures = 0;
      } catch {
        failures += 1;
      }
      if (disposed || !keepGoing) return;
      schedule(Math.min(intervalMs * 2 ** failures, intervalMs * 6));
    }

    const onVisibility = () => {
      if (document.hidden) {
        window.clearTimeout(timer);
        timer = undefined;
      } else if (timer === undefined) {
        void tick();
      }
    };
    document.addEventListener("visibilitychange", onVisibility);
    schedule(intervalMs);
    return () => {
      disposed = true;
      window.clearTimeout(timer);
      document.removeEventListener("visibilitychange", onVisibility);
    };
  }, [enabled, intervalMs]);
}

function IdLine(props: { label: string; value: string }) {
  return (
    <span className="learn-id" title={props.value}>
      <span>{props.label}</span>
      <code>{props.value}</code>
      <button type="button" className="learn-link" onClick={() => copyText(props.value)}>
        复制
      </button>
    </span>
  );
}

function Section(props: {
  title: string;
  subtitle?: string;
  defaultOpen?: boolean;
  storageKey?: string;
  className?: string;
  actions?: ReactNode;
  children: ReactNode;
}) {
  const [open, setOpen] = useState<boolean>(() => {
    if (!props.storageKey) return props.defaultOpen ?? true;
    const saved = window.localStorage.getItem(props.storageKey);
    return saved === null ? (props.defaultOpen ?? true) : saved === "true";
  });
  const toggle = () => {
    setOpen(prev => {
      const next = !prev;
      if (props.storageKey) window.localStorage.setItem(props.storageKey, String(next));
      return next;
    });
  };
  return (
    <section className={`learn-card learn-section ${props.className ?? ""}`}>
      <div className="learn-section-head">
        <button type="button" className="learn-section-toggle" aria-expanded={open} onClick={toggle}>
          <span className="learn-chevron">{open ? "▾" : "▸"}</span>
          <h2>{props.title}</h2>
        </button>
        {props.actions}
      </div>
      {open && props.subtitle && <p className="learn-hint">{props.subtitle}</p>}
      {open && <div className="learn-section-body">{props.children}</div>}
    </section>
  );
}

const SUBJECT_COLORS: Record<string, string> = {
  "语文": "#ca8a04",
  "数学": "#2563eb",
  "英语": "#7c3aed",
  "物理": "#0891b2",
  "化学": "#d97706",
  "生物": "#16a34a",
  "历史": "#b45309",
  "地理": "#0d9488",
  "政治": "#be123c",
  "道德与法治": "#be123c",
};

function subjectColor(subject: string): string {
  const key = subject.trim();
  if (SUBJECT_COLORS[key]) return SUBJECT_COLORS[key];
  for (const [name, color] of Object.entries(SUBJECT_COLORS)) {
    if (key.includes(name)) return color;
  }
  let hash = 0;
  for (let i = 0; i < key.length; i++) {
    hash = (hash * 31 + key.charCodeAt(i)) >>> 0;
  }
  const palette = Object.values(SUBJECT_COLORS);
  return palette[hash % palette.length];
}

const STUDENT_COLORS = [
  "#6366f1",
  "#ec4899",
  "#0b7285",
  "#9a3412",
  "#4d7c0f",
  "#9333ea",
  "#475569",
];

function studentColor(value: string): string {
  const key = value.trim();
  let hash = 0;
  for (let i = 0; i < key.length; i++) {
    hash = (hash * 31 + key.charCodeAt(i)) >>> 0;
  }
  return STUDENT_COLORS[hash % STUDENT_COLORS.length];
}

function sortGrades(values: string[]): string[] {
  const rank = (value: string) => {
    const base = baseGrade(value);
    const index = GRADE_ORDER.indexOf(base);
    return index < 0 ? GRADE_ORDER.length : index;
  };
  return [...values].sort(
    (a, b) => rank(a) - rank(b) || semesterRank(a) - semesterRank(b) || a.localeCompare(b, "zh"),
  );
}

export function LearnApp() {
  const [ready, setReady] = useState(false);
  const [anonymous, setAnonymous] = useState(false);
  const [authError, setAuthError] = useState(false);
  const [actorName, setActorName] = useState("");
  const [firstName, setFirstName] = useState("");
  const [canCurate, setCanCurate] = useState(false);
  const [canConfigure, setCanConfigure] = useState(false);
  const [view, setView] = useState<View>("tasks");
  const [children, setChildren] = useState<Child[]>([]);
  const [childrenLoaded, setChildrenLoaded] = useState(false);
  const [activeChildId, setActiveChildId] = useState<string | null>(null);
  const [historyVisible, setHistoryVisible] = useState(false);
  const [stageSubjectFilter, setStageSubjectFilter] = useState("all");
  const [tasks, setTasks] = useState<Task[]>([]);
  const [activeTaskId, setActiveTaskId] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [legalDoc, setLegalDoc] = useState<LegalDocId | null>(null);
  const modelId = "";
  const [ocrPurpose, setOcrPurpose] = useState<string>(
    () => window.localStorage.getItem("triagedeck.learn.ocrPurpose") || "rich_layout_recognition",
  );

  useEffect(() => {
    let active = true;
    (async () => {
      if (window.location.pathname === LEARN_CALLBACK_PATH) {
        await completeLearnSigninCallback();
      }
      const user = await learnUserManager.getUser();
      if (!user || user.expired) {
        if (active) setAnonymous(true);
        return;
      }
      if (!active) return;
      const profile = user.profile as Record<string, unknown>;
      setActorName(profileDisplayName(profile));
      const given = profile.given_name;
      setFirstName(typeof given === "string" && given.trim() ? given.trim() : "");
      setReady(true);
    })().catch(() => {
      if (active) setAuthError(true);
    });
    return () => {
      active = false;
    };
  }, []);

  // 管理区显隐：后端按 Casbin 判定，前端只负责体验（ADR-0039）；不阻塞首屏，空闲后再查（ADR-0108）
  useEffect(() => {
    if (!ready) return;
    let active = true;
    const cancel = runWhenIdle(() => {
      void learnApi
        .capabilities()
        .then(result => {
          if (!active) return;
          setCanCurate(result.canCurate);
          setCanConfigure(result.canConfigure);
        })
        .catch(() => {
          if (!active) return;
          setCanCurate(false);
          setCanConfigure(false);
        });
    });
    return () => {
      active = false;
      cancel();
    };
  }, [ready]);

  const refreshChildren = async () => {
    const list = await learnApi.children();
    setChildren(list);
    setActiveChildId(prev => prev ?? list[0]?.id ?? null);
    setChildrenLoaded(true);
    return list;
  };

  const refreshTasks = async (childId: string | null) => {
    const page = await learnApi.tasks(childId ?? undefined, 0, 50);
    setTasks(page.items.map(summaryToTask));
  };

  useEffect(() => {
    if (!ready) return;
    void refreshChildren().catch(e => setError(learnErrorMessage(e)));
  }, [ready]);

  // 任务列表首屏不展示（需先选档案标签），等 children 就绪后再在空闲时加载（ADR-0108）
  useEffect(() => {
    if (!ready || !childrenLoaded) return;
    let active = true;
    const cancel = runWhenIdle(() => {
      void learnApi
        .tasks(activeChildId ?? undefined, 0, 50)
        .then(page => {
          if (active) setTasks(page.items.map(summaryToTask));
        })
        .catch(e => {
          if (active) setError(learnErrorMessage(e));
        });
    });
    return () => {
      active = false;
      cancel();
    };
  }, [ready, childrenLoaded, activeChildId]);

  // 列表只加载摘要；选中任务后再按需请求一次完整详情
  useEffect(() => {
    if (!ready || !activeTaskId) return;
    const summary = tasks.find(task => task.id === activeTaskId);
    if (!summary || summary.detailed !== false) return;
    let active = true;
    void learnApi
      .task(activeTaskId)
      .then(fresh => {
        if (!active) return;
        const withDetail = { ...fresh, detailed: true };
        setTasks(prev => prev.map(t => (t.id === fresh.id ? withDetail : t)));
      })
      .catch(e => {
        if (active) setError(learnErrorMessage(e));
      });
    return () => {
      active = false;
    };
  }, [ready, activeTaskId, tasks]);

  const activeTask = useMemo(
    () => tasks.find(task => task.id === activeTaskId) ?? null,
    [tasks, activeTaskId],
  );

  if (authError) {
    return (
      <div className="learn-auth">
        <h1>登录失败</h1>
        <p>登录状态已失效或登录回调校验未通过，请重新登录；若仍失败，请返回官网重新进入错题整理。</p>
        <button className="learn-primary" onClick={() => void signinWithLocaleLearn("login")}>
          重新登录
        </button>
      </div>
    );
  }
  if (anonymous) {
    return (
      <div className="learn-gate">
        <div className="learn-gate-card">
          <span className="learn-brand-mark">整</span>
          <h1>错题整理</h1>
          <p>上传题目图片（含手写批注），整理题目并按教材章节归档。</p>
          <p className="learn-gate-hint">注册仅需邮箱和密码。</p>
          <div className="learn-gate-actions">
            <button className="learn-primary" onClick={() => void signinWithLocaleLearn("login")}>
              登录
            </button>
            <button className="learn-secondary" onClick={() => void signinWithLocaleLearn("register")}>
              注册新账号
            </button>
          </div>
          <a className="learn-home" href={window.__TD_CONFIG__?.homeUrl || "/landing/index.html"}>
            返回首页
          </a>
          <div className="learn-legal-links">
            <button type="button" className="learn-legal-link" onClick={() => setLegalDoc("privacy")}>
              隐私政策
            </button>
            <button type="button" className="learn-legal-link" onClick={() => setLegalDoc("terms")}>
              用户协议
            </button>
            <button type="button" className="learn-legal-link" onClick={() => setLegalDoc("minor")}>
              未成年人保护规则
            </button>
          </div>
          <a className="learn-icp" href="https://beian.miit.gov.cn/" target="_blank" rel="noreferrer">
            蜀ICP备2026078742号-1
          </a>
        </div>
        {legalDoc && <LegalDialog initialDoc={legalDoc} onClose={() => setLegalDoc(null)} />}
      </div>
    );
  }
  if (!ready) {
    return <div className="learn-auth">正在登录…</div>;
  }

  const accountLabel = actorName || firstName || "已登录";

  return (
    <div className="learn">
      <header className="learn-header">
        <div className="learn-brand">
          <span className="learn-brand-mark">整</span>
          <span>错题整理</span>
        </div>
        <nav className="learn-nav">
          <button className={view === "tasks" ? "active" : ""} onClick={() => setView("tasks")}>
            成员档案
          </button>
          {canCurate && (
            <button className={view === "textbooks" ? "active" : ""} onClick={() => setView("textbooks")}>
              教材目录库
            </button>
          )}
          {canConfigure && (
            <button className={view === "settings" ? "active" : ""} onClick={() => setView("settings")}>
              设置
            </button>
          )}
        </nav>
        <div className="learn-account">
          <span className="learn-user" title={actorName || accountLabel}>
            {accountLabel}
          </span>
          <button className="learn-link-button" onClick={() => void signoutLearn()}>
            退出登录
          </button>
        </div>
        <a className="learn-home" href={window.__TD_CONFIG__?.homeUrl || "/landing/index.html"}>
          返回首页
        </a>
      </header>

      {error && (
        <div className="learn-error" role="alert">
          {error}
          <button onClick={() => setError("")}>关闭</button>
        </div>
      )}

      {view === "textbooks" && canCurate && <TextbookPanel canCurate={canCurate} onError={setError} />}

      {view === "settings" && canConfigure && <SettingsPanel onError={setError} />}

      {view === "tasks" && (
        <TasksPanel
          key={activeChildId ?? "no-child"}
          children={children}
          onProfileChanged={async () => {
            await refreshChildren();
            await refreshTasks(activeChildId);
          }}
          activeChildId={activeChildId}
          onSelectChild={setActiveChildId}
          historyVisible={historyVisible}
          onHistoryVisibleChange={setHistoryVisible}
          stageSubjectFilter={stageSubjectFilter}
          onStageSubjectFilterChange={setStageSubjectFilter}
          modelId={modelId}
          ocrPurpose={ocrPurpose}
          onOcrPurposeChange={value => {
            setOcrPurpose(value);
            window.localStorage.setItem("triagedeck.learn.ocrPurpose", value);
          }}
          tasks={tasks}
          activeTask={activeTask}
          canConfigure={canConfigure}
          onSelectTask={setActiveTaskId}
          onTaskStatus={(taskId, patch) =>
            setTasks(prev => prev.map(t => (t.id === taskId ? { ...t, ...patch } : t)))
          }
          onReload={async (childId, taskId) => {
            const targetId = taskId ?? activeTaskId;
            if (!targetId) {
              await refreshTasks(childId);
              return;
            }
            const fresh = await learnApi.task(targetId).catch(() => null);
            if (fresh) {
              const withDetail = { ...fresh, detailed: true };
              setTasks(prev => {
                if (prev.some(t => t.id === fresh.id)) {
                  return prev.map(t => (t.id === fresh.id ? withDetail : t));
                }
                return [withDetail, ...prev];
              });
              if (taskId) {
                const page = await learnApi.tasks(childId ?? undefined, 0, 50).catch(() => null);
                if (page) {
                  setTasks(prev => {
                    const byId = new Map(prev.map(t => [t.id, t]));
                    const merged: Task[] = [];
                    for (const item of page.items) {
                      const existing = byId.get(item.id);
                      merged.push(existing ?? summaryToTask(item));
                    }
                    return merged;
                  });
                }
              }
            } else {
              await refreshTasks(childId);
            }
          }}
          onError={setError}
        />
      )}
      <footer className="learn-footer">
        <div className="learn-legal-links">
          <button type="button" className="learn-legal-link" onClick={() => setLegalDoc("privacy")}>
            隐私政策
          </button>
          <button type="button" className="learn-legal-link" onClick={() => setLegalDoc("terms")}>
            用户协议
          </button>
          <button type="button" className="learn-legal-link" onClick={() => setLegalDoc("minor")}>
            未成年人保护规则
          </button>
        </div>
        <a className="learn-icp" href="https://beian.miit.gov.cn/" target="_blank" rel="noreferrer">
          蜀ICP备2026078742号-1
        </a>
      </footer>
      {legalDoc && <LegalDialog initialDoc={legalDoc} onClose={() => setLegalDoc(null)} />}
    </div>
  );
}

function ProfileSection(props: {
  children: Child[];
  activeChildId: string | null;
  onSelectChild: (id: string | null) => void;
  historyVisible: boolean;
  onHistoryVisibleChange: (visible: boolean) => void;
  onStageSubjectFilterChange: (subject: string) => void;
  selectedGrade: { childId: string; gradeId: string } | null;
  onSelectGrade: (grade: { childId: string; gradeId: string } | null) => void;
  onChanged: () => Promise<void>;
  onError: (message: string) => void;
}) {
  const [childName, setChildName] = useState("");
  const [addOpen, setAddOpen] = useState(false);
  const [gradeDraft, setGradeDraft] = useState<
    Record<string, { grade: string; subject: string; publisher: string; edition: string }>
  >({});
  const [editingGrade, setEditingGrade] = useState<{ childId: string; gradeId: string } | null>(null);
  const [gradeModalChildId, setGradeModalChildId] = useState<string | null>(null);
  const [textbooks, setTextbooks] = useState<TextbookOption[]>([]);
  const [textbooksLoading, setTextbooksLoading] = useState(false);
  const textbooksRequested = useRef(false);
  const [expandedChildId, setExpandedChildId] = useState<string | null>(
    () => props.activeChildId ?? null,
  );
  const [deleteTarget, setDeleteTarget] = useState<{
    child: Child;
    taskCount: number;
    reportCount: number;
    checked: boolean;
  } | null>(null);
  const [deleteGradeTarget, setDeleteGradeTarget] = useState<{
    child: Child;
    grade: Grade;
    taskCount: number;
    reportCount: number;
    checked: boolean;
  } | null>(null);

  // 教材基础选项只在打开「添加/编辑年级/教材」弹窗时按需加载，首屏成员档案不请求（ADR-0108）
  const ensureTextbookOptions = () => {
    if (textbooksRequested.current) return;
    textbooksRequested.current = true;
    setTextbooksLoading(true);
    void learnApi
      .textbookOptions()
      .then(setTextbooks)
      .catch(() => {
        textbooksRequested.current = false;
      })
      .finally(() => setTextbooksLoading(false));
  };

  useEffect(() => {
    setExpandedChildId(prev => {
      if (prev && props.children.some(child => child.id === prev)) return prev;
      return props.activeChildId ?? props.children[0]?.id ?? null;
    });
  }, [props.children, props.activeChildId]);

  const kbGrades = sortGrades(distinctValues(textbooks.map(book => book.grade)));
  const kbSemesterGrades = semesterGradeOptions(kbGrades);

  const gradeOptions = (draft: { grade: string; subject: string; publisher: string; edition: string }) => {
    const ofGrade = textbooks.filter(book => matchesGrade(book.grade, draft.grade));
    const subjects = sortSubjects(distinctValues(ofGrade.map(book => book.subject)));
    const ofSubject = ofGrade.filter(book => book.subject === draft.subject);
    const publishers = distinctValues(ofSubject.map(book => book.publisher));
    const ofPublisher = ofSubject.filter(book => book.publisher === draft.publisher);
    const editions = distinctValues(ofPublisher.map(book => book.edition));
    return { subjects, publishers, editions };
  };

  const autoFillDraft = (
    input: { grade: string; subject: string; publisher: string; edition: string },
    allGradeValues: string[],
  ) => {
    const next = { ...input };
    if (!allGradeValues.includes(next.grade)) {
      next.grade = allGradeValues.length === 1 ? allGradeValues[0] : "";
    }
    const afterGrade = gradeOptions(next);
    if (!afterGrade.subjects.includes(next.subject)) {
      next.subject = afterGrade.subjects.length === 1 ? afterGrade.subjects[0] : "";
    }
    const afterSubject = gradeOptions(next);
    if (!afterSubject.publishers.includes(next.publisher)) {
      next.publisher = afterSubject.publishers.length === 1 ? afterSubject.publishers[0] : "";
    }
    const afterPublisher = gradeOptions(next);
    if (!afterPublisher.editions.includes(next.edition)) {
      next.edition = afterPublisher.editions.length === 1 ? afterPublisher.editions[0] : "";
    }
    return next;
  };

  const expandedChild = props.children.find(child => child.id === expandedChildId) ?? null;

  const openDeleteChild = async (child: Child) => {
    try {
      const [taskPage, reportPage] = await Promise.all([
        learnApi.tasks(child.id, 0, 1),
        learnApi.stageReports(child.id, 0, 1),
      ]);
      setDeleteTarget({
        child,
        taskCount: taskPage.total ?? taskPage.items.length,
        reportCount: reportPage.total ?? reportPage.items.length,
        checked: false,
      });
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };

  const confirmDeleteChild = async () => {
    if (!deleteTarget || !deleteTarget.checked) return;
    const { child, taskCount, reportCount } = deleteTarget;
    if (
      !window.confirm(
        `再次确认：删除档案「${child.name}」将同时删除其下 ${taskCount} 个任务和 ${reportCount} 条阶段汇总，且无法恢复。确定删除？`,
      )
    ) {
      return;
    }
    try {
      await learnApi.deleteChild(child.id);
      setDeleteTarget(null);
      setExpandedChildId(null);
      await props.onChanged();
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };

  const openDeleteGrade = async (child: Child, gradeId: string) => {
    const grade = child.grades.find(g => g.id === gradeId);
    if (!grade) return;
    try {
      const impact = await learnApi.gradeImpact(child.id, gradeId);
      setDeleteGradeTarget({
        child,
        grade,
        taskCount: impact.taskCount,
        reportCount: impact.reportCount,
        checked: false,
      });
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };

  const confirmDeleteGrade = async () => {
    if (!deleteGradeTarget || !deleteGradeTarget.checked) return;
    const { child, grade, taskCount, reportCount } = deleteGradeTarget;
    if (
      !window.confirm(
        `再次确认：删除「${grade.subject} · ${grade.grade}」将同时删除其下 ${taskCount} 个任务和 ${reportCount} 条阶段汇总，且无法恢复。确定删除？`,
      )
    ) {
      return;
    }
    try {
      await learnApi.deleteGrade(child.id, grade.id);
      setDeleteGradeTarget(null);
      props.onSelectGrade(null);
      await props.onChanged();
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };

  const openAddGrade = (child: Child) => {
    ensureTextbookOptions();
    const allGradeValues = sortGrades(
      distinctValues([...kbSemesterGrades, ...child.grades.map(g => g.grade)]),
    );
    setEditingGrade(null);
    setGradeDraft({
      ...gradeDraft,
      [child.id]: autoFillDraft(
        { grade: "", subject: "", publisher: "", edition: "" },
        allGradeValues,
      ),
    });
    setGradeModalChildId(child.id);
  };

  const run = async (action: () => Promise<unknown>) => {
    try {
      await action();
      await props.onChanged();
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };

  return (
    <>
      <section className="learn-card">
        <div className="learn-card-head">
          <h2>成员</h2>
          <div className="learn-head-actions">
            <button type="button" className="learn-primary" onClick={() => setAddOpen(true)}>
              添加成员
            </button>
            <button
              type="button"
              className="learn-danger"
              disabled={!expandedChild}
              onClick={() => expandedChild && void openDeleteChild(expandedChild)}
            >
              删除档案
            </button>
          </div>
        </div>
        <div className="learn-subject-tiles" role="group" aria-label="选择成员">
          {props.children.map(child => {
            const expanded = expandedChildId === child.id;
            return (
              <button
                key={child.id}
                type="button"
                className={`learn-subject-tile learn-student-tile${expanded || child.id === props.activeChildId ? " active" : ""}`}
                style={{ borderLeftColor: studentColor(child.id || child.name) }}
                aria-expanded={expanded || child.id === props.activeChildId}
                onClick={() => {
                  if (child.id === props.activeChildId) {
                    const next = expandedChildId === child.id ? null : child.id;
                    setExpandedChildId(next);
                    props.onSelectGrade(null);
                    props.onHistoryVisibleChange(false);
                    return;
                  }
                  props.onSelectChild(child.id);
                  props.onStageSubjectFilterChange("all");
                  props.onSelectGrade(null);
                  props.onHistoryVisibleChange(false);
                  setExpandedChildId(child.id);
                }}
              >
                <strong>{child.name}</strong>
              </button>
            );
          })}
        </div>
        {props.children.length === 0 && <p className="empty">还没有成员档案。</p>}
      </section>
      {props.children.some(child => child.id === expandedChildId) && (
      <section className="learn-card">
        <div className="learn-card-head">
          <h2>档案</h2>
          <div className="learn-head-actions">
            <button
              type="button"
              className="learn-secondary learn-summary-ready"
              disabled={!expandedChild}
              onClick={() => expandedChild && openAddGrade(expandedChild)}
            >
              添加档案
            </button>
            <button
              type="button"
              className="learn-secondary"
              disabled={!expandedChild || !props.selectedGrade || props.selectedGrade.childId !== expandedChild.id}
              onClick={() => {
                if (!expandedChild || !props.selectedGrade) return;
                const grade = expandedChild.grades.find(g => g.id === props.selectedGrade!.gradeId);
                if (!grade) return;
                setGradeDraft({
                  ...gradeDraft,
                  [expandedChild.id]: {
                    grade: grade.grade,
                    subject: grade.subject,
                    publisher: grade.publisher,
                    edition: grade.edition,
                  },
                });
                setEditingGrade({ childId: expandedChild.id, gradeId: grade.id });
                ensureTextbookOptions();
                setGradeModalChildId(expandedChild.id);
              }}
            >
              编辑
            </button>
          </div>
        </div>
        {props.children.filter(child => child.id === expandedChildId).map(child => {
          const effectiveList = child.grades.filter(grade => grade.effective);
          return (
            <div key={child.id} className="learn-grade-section">
              {effectiveList.length === 0 && (
                <p className="learn-warn">该成员还没有添加年级 / 教材。</p>
              )}
              <ul className="learn-grade-tags">
                  {child.grades.map(grade => (
                    <li
                      key={grade.id}
                      className={`learn-grade-tag clickable${grade.effective ? " active" : ""}${props.selectedGrade?.gradeId === grade.id ? " selected" : ""}`}
                      style={{ borderLeftColor: subjectColor(grade.subject) }}
                      role="button"
                      tabIndex={0}
                      title="点击查看该教材关联的任务和汇总"
                      aria-pressed={props.selectedGrade?.gradeId === grade.id}
                      onClick={() => {
                        const same = props.selectedGrade?.gradeId === grade.id;
                        props.onSelectGrade(same ? null : { childId: child.id, gradeId: grade.id });
                        props.onHistoryVisibleChange(!same);
                      }}
                      onKeyDown={event => {
                        if (event.key === "Enter" || event.key === " ") {
                          event.preventDefault();
                          const same = props.selectedGrade?.gradeId === grade.id;
                          props.onSelectGrade(same ? null : { childId: child.id, gradeId: grade.id });
                          props.onHistoryVisibleChange(!same);
                        }
                      }}
                    >
                      <div className="learn-grade-tag-head">
                        <strong>{grade.subject} · {grade.grade}</strong>
                        {grade.textbookMissing && (
                          <span className="learn-status status-failed">教材失效</span>
                        )}
                      </div>
                      <small>
                        {grade.publisher || "未标注出版社"}
                        {grade.edition ? ` · ${grade.edition}` : ""}
                      </small>
                    </li>
                  ))}
                </ul>
              {child.grades.length === 0 && <p className="empty">还没有年级，先添加一个。</p>}
            </div>
          );
        })}
      </section>
      )}
      {addOpen && (
        <Modal
          title="添加成员"
          ariaLabel="添加成员"
          closeLabel="关闭"
          onClose={() => setAddOpen(false)}
          overlayClassName="learn-dialog-overlay"
          dialogClassName="learn-dialog"
          headerClassName="learn-dialog-header"
        >
          <div className="learn-form learn-dialog-body">
            <label>
              成员姓名
              <input
                autoFocus
                value={childName}
                onChange={e => setChildName(e.target.value)}
                placeholder="例如：小明"
              />
            </label>
            <div className="learn-dialog-actions">
              <button
                type="button"
                className="learn-primary"
                disabled={!childName.trim()}
                onClick={() => {
                  void run(async () => {
                    await learnApi.addChild(childName.trim());
                    setChildName("");
                    setAddOpen(false);
                  });
                }}
              >
                添加成员
              </button>
            </div>
          </div>
        </Modal>
      )}
      {deleteTarget && (
        <Modal
          title="删除档案"
          ariaLabel="删除档案"
          closeLabel="关闭"
          onClose={() => setDeleteTarget(null)}
          overlayClassName="learn-dialog-overlay"
          dialogClassName="learn-dialog"
          headerClassName="learn-dialog-header"
        >
          <div className="learn-dialog-body">
            <p className="learn-warn">
              删除档案「{deleteTarget.child.name}」将同时删除其下 {deleteTarget.taskCount} 个任务和{" "}
              {deleteTarget.reportCount} 条阶段汇总，以及所有图片、标注与总结，且无法恢复。
            </p>
            <label className="learn-stats-toggle">
              <input
                type="checkbox"
                checked={deleteTarget.checked}
                onChange={e => setDeleteTarget({ ...deleteTarget, checked: e.target.checked })}
              />
              <span>我已了解将删除 {deleteTarget.taskCount} 个任务和 {deleteTarget.reportCount} 条阶段汇总，且无法恢复</span>
            </label>
            <div className="learn-dialog-actions">
              <button type="button" className="learn-secondary" onClick={() => setDeleteTarget(null)}>
                取消
              </button>
              <button
                type="button"
                className="learn-danger"
                disabled={!deleteTarget.checked}
                onClick={() => void confirmDeleteChild()}
              >
                确认删除
              </button>
            </div>
          </div>
        </Modal>
      )}
      {deleteGradeTarget && (
        <Modal
          title="删除年级 / 教材"
          ariaLabel="删除年级 / 教材"
          closeLabel="关闭"
          onClose={() => setDeleteGradeTarget(null)}
          overlayClassName="learn-dialog-overlay"
          dialogClassName="learn-dialog"
          headerClassName="learn-dialog-header"
        >
          <div className="learn-dialog-body">
            <p className="learn-warn">
              删除「{deleteGradeTarget.grade.subject} · {deleteGradeTarget.grade.grade}」将同时删除其下{" "}
              {deleteGradeTarget.taskCount} 个任务和 {deleteGradeTarget.reportCount} 条阶段汇总，以及所有图片、标注与总结，且无法恢复。
            </p>
            <label className="learn-stats-toggle">
              <input
                type="checkbox"
                checked={deleteGradeTarget.checked}
                onChange={e => setDeleteGradeTarget({ ...deleteGradeTarget, checked: e.target.checked })}
              />
              <span>
                我已了解将删除 {deleteGradeTarget.taskCount} 个任务和 {deleteGradeTarget.reportCount} 条阶段汇总，且无法恢复
              </span>
            </label>
            <div className="learn-dialog-actions">
              <button type="button" className="learn-secondary" onClick={() => setDeleteGradeTarget(null)}>
                取消
              </button>
              <button
                type="button"
                className="learn-danger"
                disabled={!deleteGradeTarget.checked}
                onClick={() => void confirmDeleteGrade()}
              >
                确认删除
              </button>
            </div>
          </div>
        </Modal>
      )}
      {gradeModalChildId && (() => {
        const child = props.children.find(c => c.id === gradeModalChildId);
        if (!child) return null;
        const draft = gradeDraft[child.id] ?? { grade: "", subject: "", publisher: "", edition: "" };
        const { subjects, publishers, editions } = gradeOptions(draft);
        const ready =
          draft.grade !== "" &&
          subjects.includes(draft.subject) &&
          publishers.includes(draft.publisher) &&
          editions.includes(draft.edition);
        const effectiveList = child.grades.filter(grade => grade.effective);
        const allGradeValues = sortGrades(
          distinctValues([...kbSemesterGrades, ...child.grades.map(g => g.grade)]),
        );
        const editingThisChild = editingGrade?.childId === child.id ? editingGrade.gradeId : null;
        return (
          <Modal
            title={editingThisChild ? "修改教材绑定" : "添加年级 / 教材"}
            ariaLabel={editingThisChild ? "修改教材绑定" : "添加年级 / 教材"}
            closeLabel="关闭"
            onClose={() => {
              setGradeModalChildId(null);
              setEditingGrade(null);
            }}
            overlayClassName="learn-dialog-overlay"
            dialogClassName="learn-dialog learn-dialog-wide"
            headerClassName="learn-dialog-header"
          >
            <div className="learn-form learn-dialog-body">
              <label>
                年级
                <select
                  value={draft.grade}
                  disabled={allGradeValues.length === 0}
                  onChange={e =>
                    setGradeDraft({
                      ...gradeDraft,
                      [child.id]: autoFillDraft(
                        { grade: e.target.value, subject: "", publisher: "", edition: "" },
                        allGradeValues,
                      ),
                    })
                  }
                >
                  <option value="">年级（含上/下）</option>
                  {allGradeValues.map(grade => (
                    <option key={grade} value={grade}>
                      {grade}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                学科
                <select
                  value={draft.subject}
                  disabled={!draft.grade}
                  onChange={e =>
                    setGradeDraft({
                      ...gradeDraft,
                      [child.id]: autoFillDraft(
                        { ...draft, subject: e.target.value, publisher: "", edition: "" },
                        allGradeValues,
                      ),
                    })
                  }
                >
                  <option value="">学科</option>
                  {subjects.map(subject => (
                    <option key={subject} value={subject}>
                      {subject}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                出版社
                <select
                  value={draft.publisher}
                  disabled={!subjects.includes(draft.subject)}
                  onChange={e =>
                    setGradeDraft({
                      ...gradeDraft,
                      [child.id]: autoFillDraft(
                        { ...draft, publisher: e.target.value, edition: "" },
                        allGradeValues,
                      ),
                    })
                  }
                >
                  {!publishers.includes("") && <option value="">出版社</option>}
                  {publishers.map(publisher => (
                    <option key={publisher} value={publisher}>
                      {publisher || "未标注出版社"}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                版本
                <select
                  value={draft.edition}
                  disabled={!publishers.includes(draft.publisher)}
                  onChange={e =>
                    setGradeDraft({
                      ...gradeDraft,
                      [child.id]: { ...draft, edition: e.target.value },
                    })
                  }
                >
                  {!editions.includes("") && <option value="">版本</option>}
                  {editions.map(edition => (
                    <option key={edition} value={edition}>
                      {edition || "未标注版本"}
                    </option>
                  ))}
                </select>
              </label>
              {effectiveList.length === 0 && (
                <p className="learn-warn">该成员还没有添加年级 / 教材。</p>
              )}
              {textbooksLoading && <p className="learn-hint">正在加载教材选项…</p>}
              {!textbooksLoading && textbooks.length === 0 && (
                <p className="learn-warn">知识库还没有教材，请先让管理员在「教材目录库」导入后再添加年级。</p>
              )}
              <div className="learn-dialog-actions">
                {editingThisChild && (
                  <button
                    type="button"
                    className="learn-danger"
                    onClick={() => {
                      setGradeModalChildId(null);
                      setEditingGrade(null);
                      void openDeleteGrade(child, editingThisChild);
                    }}
                  >
                    删除
                  </button>
                )}
                <button
                  type="button"
                  className="learn-secondary"
                  onClick={() => {
                    setGradeModalChildId(null);
                    setEditingGrade(null);
                  }}
                >
                  取消
                </button>
                <button
                  type="button"
                  className="learn-primary"
                  disabled={!ready}
                  onClick={() =>
                    void run(async () => {
                      if (editingThisChild) {
                        await learnApi.updateGrade(child.id, editingThisChild, {
                          grade: draft.grade,
                          subject: draft.subject,
                          publisher: draft.publisher,
                          edition: draft.edition,
                        });
                        setEditingGrade(null);
                      } else {
                        await learnApi.addGrade(child.id, {
                          grade: draft.grade,
                          subject: draft.subject,
                          publisher: draft.publisher,
                          edition: draft.edition,
                          effective: true,
                        });
                      }
                      setGradeDraft({
                        ...gradeDraft,
                        [child.id]: { grade: draft.grade, subject: draft.subject, publisher: "", edition: "" },
                      });
                      setGradeModalChildId(null);
                    })
                  }
                >
                  {editingThisChild ? "保存修改" : "添加年级"}
                </button>
              </div>
            </div>
          </Modal>
        );
      })()}
    </>
  );
}

function TasksPanel(props: {
  children: Child[];
  onProfileChanged: () => Promise<void>;
  activeChildId: string | null;
  onSelectChild: (id: string | null) => void;
  historyVisible: boolean;
  onHistoryVisibleChange: (visible: boolean) => void;
  stageSubjectFilter: string;
  onStageSubjectFilterChange: (subject: string) => void;
  modelId: string;
  ocrPurpose: string;
  onOcrPurposeChange: (value: string) => void;
  tasks: Task[];
  activeTask: Task | null;
  /** 是否可管理设置（learn:configure）：控制任务专用识别提示词入口显隐（ADR-0117）。 */
  canConfigure: boolean;
  onSelectTask: (id: string | null) => void;
  onTaskStatus: (taskId: string, patch: Partial<Pick<Task, "status" | "progress" | "errorMessage">>) => void;
  onReload: (childId: string | null, taskId?: string) => Promise<void>;
  onError: (message: string) => void;
}) {
  const [title, setTitle] = useState("");
  const [newTaskOpen, setNewTaskOpen] = useState(false);
  const [moreActionsHost, setMoreActionsHost] = useState<HTMLDivElement | null>(null);
  const [showStats, setShowStats] = useState<boolean>(
    () => window.localStorage.getItem("triagedeck.learn.showStats") === "true",
  );
  const [stageModalOpen, setStageModalOpen] = useState(false);
  const [stageReports, setStageReports] = useState<StageReport[]>([]);
  const [activeReport, setActiveReport] = useState<StageReport | null>(null);
  const [reportPrint, setReportPrint] = useState<
    | { kind: "stage"; report: StageReport }
    | {
        kind: "wrong";
        report: StageReport;
        docs: { taskId: string; title: string; document: ExamDocument }[];
      }
    | null
  >(null);
  const [wrongBookLoading, setWrongBookLoading] = useState(false);
  const [subjectFilter, setSubjectFilter] = useState("");
  const [selectedGrade, setSelectedGrade] = useState<{ childId: string; gradeId: string } | null>(null);
  const [uploadPercent, setUploadPercent] = useState<number | null>(null);
  const [examDocument, setExamDocument] = useState<ExamDocument | null>(null);
  const [examTab, setExamTab] = useState<"images" | "wrong" | "kept" | "full">("images");
  // 题目视图首次打开后保持挂载（隐藏），切换标签不再重新加载配图与重新解析（ADR-0110）
  const [examDocTaskId, setExamDocTaskId] = useState<string | null>(null);
  const [summary, setSummary] = useState<{ taskId: string; content: string } | null>(null);
  const [editingMeta, setEditingMeta] = useState(false);
  const [metaGradeId, setMetaGradeId] = useState("");
  const [metaUnitChoice, setMetaUnitChoice] = useState("");
  const [metaCustomUnit, setMetaCustomUnit] = useState("");
  const [metaExamDate, setMetaExamDate] = useState("");
  const [metaUnits, setMetaUnits] = useState<LearnUnit[]>([]);
  const [editingTitle, setEditingTitle] = useState(false);
  const [titleDraft, setTitleDraft] = useState("");
  const [uploadHint, setUploadHint] = useState("");

  const child = props.children.find(c => c.id === props.activeChildId) ?? null;
  const effectiveGrade = child?.grades.find(g => g.effective) ?? null;
  const initialGrade = effectiveGrade ?? child?.grades[0] ?? null;
  const [pickGrade, setPickGrade] = useState(initialGrade?.grade ?? "");
  const [pickSubject, setPickSubject] = useState(initialGrade?.subject ?? "");
  const [pickPublisher, setPickPublisher] = useState(initialGrade?.publisher ?? "");
  const [pickEdition, setPickEdition] = useState(initialGrade?.edition ?? "");
  const [unitChoice, setUnitChoice] = useState("");
  const [customUnit, setCustomUnit] = useState("");
  const [units, setUnits] = useState<LearnUnit[]>([]);
  const today = new Date();
  const todayText = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, "0")}-${String(today.getDate()).padStart(2, "0")}`;
  const [examDate, setExamDate] = useState(todayText);

  const resetNewTaskForm = () => {
    const base = effectiveGrade ?? child?.grades[0] ?? null;
    applyPick({
      grade: base?.grade ?? "",
      subject: base?.subject ?? "",
      publisher: base?.publisher ?? "",
      edition: base?.edition ?? "",
    });
    setUnitChoice("");
    setCustomUnit("");
    setTitle("");
    setExamDate(todayText);
  };

  const allGrades = child?.grades ?? [];
  const gradeValues = sortGrades(distinctValues(allGrades.map(g => g.grade)));
  const subjectValues = distinctValues(allGrades.filter(g => g.grade === pickGrade).map(g => g.subject));
  const publisherValues = distinctValues(
    allGrades.filter(g => g.grade === pickGrade && g.subject === pickSubject).map(g => g.publisher),
  );
  const editionValues = distinctValues(
    allGrades
      .filter(g => g.grade === pickGrade && g.subject === pickSubject && g.publisher === pickPublisher)
      .map(g => g.edition),
  );
  const chosenGrade =
    allGrades.find(
      g =>
        g.grade === pickGrade &&
        g.subject === pickSubject &&
        g.publisher === pickPublisher &&
        g.edition === pickEdition,
    ) ?? null;

  const cascadePick = (input: { grade: string; subject: string; publisher: string; edition: string }) => {
    const next = { ...input };
    if (!gradeValues.includes(next.grade)) {
      next.grade = gradeValues.length === 1 ? gradeValues[0] : "";
    }
    const subjects = distinctValues(allGrades.filter(g => g.grade === next.grade).map(g => g.subject));
    if (!subjects.includes(next.subject)) {
      next.subject = subjects.length === 1 ? subjects[0] : "";
    }
    const publishers = distinctValues(
      allGrades.filter(g => g.grade === next.grade && g.subject === next.subject).map(g => g.publisher),
    );
    if (!publishers.includes(next.publisher)) {
      next.publisher = publishers.length === 1 ? publishers[0] : "";
    }
    const editions = distinctValues(
      allGrades
        .filter(g => g.grade === next.grade && g.subject === next.subject && g.publisher === next.publisher)
        .map(g => g.edition),
    );
    if (!editions.includes(next.edition)) {
      next.edition = editions.length === 1 ? editions[0] : "";
    }
    return next;
  };

  const applyPick = (input: { grade: string; subject: string; publisher: string; edition: string }) => {
    const next = cascadePick(input);
    setPickGrade(next.grade);
    setPickSubject(next.subject);
    setPickPublisher(next.publisher);
    setPickEdition(next.edition);
  };

  const refreshStageReports = async (childId: string | null) => {
    if (!childId) {
      setStageReports([]);
      return;
    }
    try {
      const page = await learnApi.stageReports(childId, 0, 50);
      setStageReports(page.items);
    } catch {
      setStageReports([]);
    }
  };

  // 阶段汇总只在选中档案标签后才展示，首屏空闲时再加载（ADR-0108）
  useEffect(() => {
    const childId = props.activeChildId;
    if (!childId) {
      setStageReports([]);
      setActiveReport(null);
      return;
    }
    let active = true;
    const cancel = runWhenIdle(() => {
      void learnApi
        .stageReports(childId, 0, 50)
        .then(page => {
          if (!active) return;
          setStageReports(page.items);
        })
        .catch(() => {
          if (active) setStageReports([]);
        });
    });
    return () => {
      active = false;
      cancel();
    };
  }, [props.activeChildId]);

  useEffect(() => {
    setUnitChoice("");
    setCustomUnit("");
    if (!newTaskOpen || !chosenGrade) {
      setUnits([]);
      return;
    }
    let active = true;
    void learnApi
      .units(chosenGrade.id)
      .then(list => {
        if (active) setUnits(list);
      })
      .catch(() => {
        if (active) setUnits([]);
      });
    return () => {
      active = false;
    };
  }, [chosenGrade?.id, newTaskOpen]);

  const run = async (action: () => Promise<unknown>, taskId?: string) => {
    try {
      await action();
      await props.onReload(props.activeChildId, taskId);
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };

  useEffect(() => {
    if (!editingMeta || !metaGradeId) {
      setMetaUnits([]);
      return;
    }
    let active = true;
    void learnApi
      .units(metaGradeId)
      .then(list => {
        if (active) setMetaUnits(list);
      })
      .catch(() => {
        if (active) setMetaUnits([]);
      });
    return () => {
      active = false;
    };
  }, [editingMeta, metaGradeId]);

  const openMetaEditor = () => {
    const task = props.activeTask;
    if (!task) return;
    setMetaGradeId(
      task.gradeId ?? child?.grades.find(g => g.effective)?.id ?? child?.grades[0]?.id ?? "",
    );
    if (task.unitNo !== null) {
      setMetaUnitChoice(String(task.unitNo));
      setMetaCustomUnit("");
    } else if (task.unitLabel === "期中") {
      setMetaUnitChoice("midterm");
      setMetaCustomUnit("");
    } else if (task.unitLabel === "期末") {
      setMetaUnitChoice("final");
      setMetaCustomUnit("");
    } else if (task.unitLabel) {
      setMetaUnitChoice("custom");
      setMetaCustomUnit(task.unitLabel);
    } else {
      setMetaUnitChoice("unknown");
      setMetaCustomUnit("");
    }
    setMetaExamDate(task.examDate ?? todayText);
    setEditingMeta(true);
  };

  const saveMeta = async () => {
    const task = props.activeTask;
    if (!task) return;
    if (!metaUnitChoice || (metaUnitChoice === "custom" && !metaCustomUnit.trim())) {
      props.onError("请选择单元");
      return;
    }
    let unitNo: number | null = null;
    let unitLabel = "";
    if (metaUnitChoice === "midterm") {
      unitLabel = "期中";
    } else if (metaUnitChoice === "final") {
      unitLabel = "期末";
    } else if (metaUnitChoice === "custom") {
      unitLabel = metaCustomUnit.trim();
    } else if (metaUnitChoice !== "unknown") {
      unitNo = Number(metaUnitChoice);
    }
    await run(async () => {
      await learnApi.updateTask(task.id, {
        gradeId: metaGradeId || null,
        unitNo,
        unitLabel,
        examDate: metaExamDate || null,
      });
      setEditingMeta(false);
    }, task.id);
  };

  const startTitleEdit = () => {
    if (!props.activeTask) return;
    setTitleDraft(props.activeTask.title);
    setEditingTitle(true);
  };

  const saveTitle = async () => {
    const task = props.activeTask;
    if (!task) return;
    const next = titleDraft.trim();
    setEditingTitle(false);
    if (!next || next === task.title) return;
    await run(() => learnApi.updateTask(task.id, { title: next }), task.id);
  };

  useEffect(() => {
    let active = true;
    setSummary(null);
    setEditingMeta(false);
    setEditingTitle(false);
    const task = props.activeTask;
    if (task?.hasSummary) {
      void learnApi
        .summary(task.id)
        .then(s => {
          if (active) setSummary({ taskId: task.id, content: s.content });
        })
        .catch(() => undefined);
    }
    return () => {
      active = false;
    };
  }, [props.activeTask?.id, props.activeTask?.hasSummary]);

  // 只要列表里还有识别中的任务就轮询（不依赖任务详情是否打开，ADR-0112）：
  // 退出详情后任务卡片上的进度条仍会刷新，完成后卡片状态与错题数随之更新。
  useAdaptivePolling(
    props.tasks.some(task => task.status === "ANALYZING"),
    async () => {
      const pending = props.tasks.filter(task => task.status === "ANALYZING");
      if (pending.length === 0) return false;
      let stillAnalyzing = false;
      let firstError: unknown = null;
      const completed: string[] = [];
      await Promise.all(
        pending.map(async task => {
          try {
            const snapshot = await learnApi.taskStatus(task.id);
            props.onTaskStatus(task.id, {
              status: snapshot.status,
              progress: snapshot.progress,
              errorMessage: snapshot.errorMessage,
            });
            if (snapshot.status === "ANALYZING") stillAnalyzing = true;
            else completed.push(task.id);
          } catch (e) {
            firstError = e;
          }
        }),
      );
      for (const taskId of completed) {
        await props.onReload(props.activeChildId, taskId).catch(() => undefined);
      }
      if (completed.length === 0 && !stillAnalyzing && firstError) throw firstError;
      return stillAnalyzing;
    },
    2000,
  );

  const MAX_IMAGES_PER_TASK = 14;

  const upload = async (files: FileList | File[] | null) => {
    if (!files || !props.activeTask) return;
    const selected = Array.from(files);
    const existing = Math.max(props.activeTask.imageCount ?? 0, props.activeTask.images.length);
    const remaining = Math.max(0, MAX_IMAGES_PER_TASK - existing);
    if (remaining === 0) {
      props.onError(`每个任务最多上传 ${MAX_IMAGES_PER_TASK} 张图片，当前已有 ${existing} 张`);
      return;
    }
    if (selected.length > remaining) {
      props.onError(
        `每个任务最多上传 ${MAX_IMAGES_PER_TASK} 张图片，当前已有 ${existing} 张，本次仅上传前 ${remaining} 张`,
      );
    }
    const token = await currentToken();
    setUploadPercent(0);
    const hints: string[] = [];
    try {
      for (const file of selected.slice(0, remaining)) {
        const hint = await checkImageSize(file);
        if (hint) hints.push(hint);
        await learnApi.uploadImage(props.activeTask.id, file, setUploadPercent, token);
      }
      setUploadHint(hints.join("；"));
      await props.onReload(props.activeChildId);
    } catch (e) {
      props.onError(learnErrorMessage(e));
    } finally {
      setUploadPercent(null);
    }
  };

  const allImagesAnalyzed =
    !!props.activeTask &&
    props.activeTask.images.length > 0 &&
    props.activeTask.images.every(item => item.analyzed);
  const unanalyzedCount = props.activeTask
    ? props.activeTask.images.filter(item => !item.analyzed).length
    : 0;
  const subjectTabs = sortSubjects(
    distinctValues(props.tasks.map(task => task.subject).filter(value => value.trim() !== "")),
  );
  const gradeFilter = selectedGrade?.gradeId ?? "";
  const visibleTasks = [...props.tasks]
    .sort((a, b) => Number(a.deprecated) - Number(b.deprecated))
    .filter(task => !gradeFilter || task.gradeId === gradeFilter)
    .filter(task => subjectFilter === "" || subjectFilter === "all" || (task.subject || "") === subjectFilter);
  const taskGradeById = new Map(props.tasks.map(task => [task.id, task.gradeId ?? ""]));
  const gradeReports = gradeFilter
    ? stageReports.filter(report =>
        (report.tasks ?? []).some(task => taskGradeById.get(task.id) === gradeFilter),
      )
    : [];
  const undoSummary = async () => {
    if (!props.activeTask) return;
    if (!window.confirm("撤销总结后该任务的标注与图片将恢复可编辑，确定撤销？")) return;
    try {
      await learnApi.deleteSummary(props.activeTask.id);
      setSummary(null);
      await props.onReload(props.activeChildId);
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };

  useEffect(() => {
    const onOtherPrint = (event: Event) => {
      if ((event as CustomEvent<string>).detail !== "stage-report-print") {
        setReportPrint(null);
      }
    };
    const onAfterPrint = () => setReportPrint(null);
    window.addEventListener("triagedeck:print-start", onOtherPrint);
    window.addEventListener("afterprint", onAfterPrint);
    return () => {
      window.removeEventListener("triagedeck:print-start", onOtherPrint);
      window.removeEventListener("afterprint", onAfterPrint);
    };
  }, []);

  const beginStagePrint = () => {
    window.dispatchEvent(new CustomEvent("triagedeck:print-start", { detail: "stage-report-print" }));
  };

  const triggerPrint = () => {
    try {
      window.print();
    } catch {
      // 某些移动端 WebView 不支持打印时忽略
    }
  };

  const printStageReport = (report: StageReport) => {
    beginStagePrint();
    flushSync(() => {
      setReportPrint({ kind: "stage", report });
    });
    // 必须在点击手势调用栈内同步调用 window.print()，移动端才不会忽略（ADR-0135）
    triggerPrint();
  };

  const printReportWrongBook = async (report: StageReport) => {
    if (wrongBookLoading) return;
    setWrongBookLoading(true);
    try {
      const taskList = report.tasks ?? [];
      const results = await Promise.all(
        taskList.map(async task => {
          try {
            const document = await learnApi.examDocument(task.id);
            return { taskId: task.id, title: task.title, document };
          } catch {
            return null;
          }
        }),
      );
      const docs = results.filter((item): item is { taskId: string; title: string; document: ExamDocument } => item !== null);
      if (docs.length === 0) {
        props.onError("没有可打印的整理结果内容");
        return;
      }
      // 打印根是新挂载的树，先等所有任务配图的 objectURL 进入缓存，
      // 否则 flushSync 后同步 window.print() 时只剩「图片加载中…」占位（ADR-0135 约束同步触发）。
      await Promise.all(docs.map(doc => preloadExamDocumentAssets(doc.taskId, doc.document)));
      beginStagePrint();
      flushSync(() => {
        setReportPrint({ kind: "wrong", report, docs });
      });
      triggerPrint();
    } catch (e) {
      props.onError(learnErrorMessage(e));
    } finally {
      setWrongBookLoading(false);
    }
  };

  const removeTask = async () => {
    const task = props.activeTask;
    if (!task || !task.deprecated) return;
    if (!window.confirm(`彻底删除任务「${task.title}」？图片、标注与总结都会删除且无法恢复。`)) return;
    try {
      await learnApi.deleteTask(task.id);
      props.onSelectTask(null);
      await props.onReload(props.activeChildId);
    } catch (e) {
      props.onError(learnErrorMessage(e));
    }
  };
  // 切换任务时若当前仍在题目图片标签（非图片），直接允许挂载该任务的题目视图
  useEffect(() => {
    if (props.activeTask && examTab !== "images") {
      setExamDocTaskId(props.activeTask.id);
    }
  }, [props.activeTask?.id]);

  useEffect(() => {
    if (!props.activeTask || props.activeTask.detailed === false) {
      setExamDocument(null);
      return;
    }
    let active = true;
    void learnApi
      .examDocument(props.activeTask.id)
      .then(document => {
        if (active) setExamDocument(document);
      })
      .catch(() => {
        if (active) setExamDocument(null);
      });
    return () => {
      active = false;
    };
  }, [props.activeTask?.id, props.activeTask?.status, props.activeTask?.detailed, props.activeTask?.updatedAt]);

  const imageOrdinal = (imageId: string) =>
    props.activeTask?.images.find(item => item.id === imageId)?.ordinal ?? 0;
  const allBook = (props.activeTask?.annotations ?? [])
    .filter(annotation => annotation.status !== "DELETED" && !annotation.mergedInto)
    .sort((a, b) => {
      if (a.sortOrder != null && b.sortOrder != null) return a.sortOrder - b.sortOrder;
      if (a.sortOrder != null) return -1;
      if (b.sortOrder != null) return 1;
      return imageOrdinal(a.imageId) - imageOrdinal(b.imageId) || a.y - b.y || a.x - b.x;
    });

  return (
    <main className="learn-main">
      <ProfileSection
        children={props.children}
        activeChildId={props.activeChildId}
        onSelectChild={props.onSelectChild}
        historyVisible={props.historyVisible}
        onHistoryVisibleChange={props.onHistoryVisibleChange}
        onStageSubjectFilterChange={props.onStageSubjectFilterChange}
        selectedGrade={selectedGrade}
        onSelectGrade={setSelectedGrade}
        onChanged={props.onProfileChanged}
        onError={props.onError}
      />

      {selectedGrade && (
      <section className="learn-card learn-history-panel">
        <div className="learn-card-head">
          <h2>任务</h2>
          <div className="learn-head-actions">
            <button
              className="learn-primary"
              disabled={!child}
              onClick={() => {
                resetNewTaskForm();
                setNewTaskOpen(true);
              }}
            >
              添加任务
            </button>
          </div>
        </div>
        {props.children.length === 0 && <span className="empty">先在「成员档案」里添加成员。</span>}
        {child && !effectiveGrade && <p className="learn-warn">该成员还没有生效年级，请先在「成员档案」里设置。</p>}

      {props.historyVisible && selectedGrade && (
      <>
        <ul className="learn-history-list">
          {visibleTasks.map(task => (
            <li
              key={task.id}
              className={`${task.id === props.activeTask?.id ? "active " : ""}${task.deprecated ? "deprecated" : ""}`}
              style={task.subject ? { borderLeftColor: subjectColor(task.subject) } : undefined}
              onClick={() => props.onSelectTask(task.id)}
            >
              <div className="learn-task-line">
                <strong>{task.title}</strong>
                <span className="learn-task-tags">
                  {task.subject && <span className="learn-subject-tag">{task.subject}</span>}
                  {task.deprecated && <span className="learn-deprecated-tag">已废弃</span>}
                  <span className={`learn-status status-${task.status.toLowerCase()}`}>
                    {STATUS_LABEL[task.status] ?? task.status}
                  </span>
                </span>
              </div>
              <small>
                {task.examDate ?? "未填写"} · {task.imageCount} 张图 · {wrongCountOf(task)} 道错题
              </small>
              {task.status === "ANALYZING" && (
                <div className="learn-progress">
                  <div style={{ width: `${task.progress}%` }} />
                </div>
              )}
            </li>
          ))}
          {gradeReports.length === 0 && visibleTasks.length === 0 && (
            <li className="empty">该年级 / 教材下还没有任务和阶段汇总。</li>
          )}
        </ul>
      </>
      )}
      {props.historyVisible && !selectedGrade && (
      <>
        <div className="learn-subject-tiles" role="group" aria-label="按学科筛选">
          <button
            type="button"
            className={`learn-subject-tile learn-all-tile${subjectFilter === "all" ? " active" : ""}`}
            style={{ borderLeftColor: "#64748b" }}
            aria-pressed={subjectFilter === "all"}
            title={subjectFilter === "all" ? "再次点击取消筛选" : "显示全部学科任务"}
            onClick={() => {
              setSubjectFilter(prev => (prev === "all" ? "" : "all"));
              props.onStageSubjectFilterChange("all");
            }}
          >
            <strong>全部</strong>
            <small>
              {props.tasks.length} 个任务
              {subjectFilter === "all" ? " · 已筛选" : ""}
            </small>
          </button>
          {subjectTabs.map(subject => (
            <Fragment key={`subject-pair-${subject}`}>
              <button
                type="button"
                className={`learn-subject-tile${subjectFilter === subject ? " active" : ""}`}
                style={{ borderLeftColor: subjectColor(subject) }}
                aria-pressed={subjectFilter === subject}
                title={subjectFilter === subject ? "再次点击取消学科筛选" : `只看${subject}任务`}
                onClick={() => {
                  setSubjectFilter(prev => (prev === subject ? "" : subject));
                  props.onStageSubjectFilterChange("all");
                }}
              >
                <strong>{subject}</strong>
                <small>
                  {props.tasks.filter(task => (task.subject || "") === subject).length} 个任务
                  {subjectFilter === subject ? " · 已筛选" : ""}
                </small>
              </button>
              <button
                type="button"
                className={`learn-subject-tile learn-summary-tile${props.stageSubjectFilter === subject ? " active" : ""}`}
                style={{ borderLeftColor: subjectColor(subject) }}
                aria-pressed={props.stageSubjectFilter === subject}
                title={
                  props.stageSubjectFilter === subject
                    ? "再次点击取消阶段汇总筛选"
                    : `只看${subject}阶段汇总`
                }
                onClick={() => {
                  props.onStageSubjectFilterChange(
                    props.stageSubjectFilter === subject ? "all" : subject,
                  );
                  setSubjectFilter("");
                }}
              >
                <strong>{subject}汇总</strong>
                <small>
                  {props.stageSubjectFilter === subject ? "已筛选" : "按学科筛选阶段汇总"}
                </small>
              </button>
            </Fragment>
          ))}
        </div>
        {props.stageSubjectFilter !== "all" && (
          <ul className="learn-history-list learn-report-list">
            {stageReports
              .filter(report => {
                const subjectById = new Map(props.tasks.map(task => [task.id, task.subject || ""]));
                return (report.tasks ?? []).some(task => subjectById.get(task.id) === props.stageSubjectFilter);
              })
              .map(report => (
                <li
                  key={report.id}
                  style={{ borderLeftColor: subjectColor(props.stageSubjectFilter) }}
                  onClick={() => setActiveReport(report)}
                >
                  <div className="learn-task-line">
                    <strong>{report.from} ~ {report.to}</strong>
                    <span className="learn-status">{report.taskCount} 个任务</span>
                  </div>
                  <small>
                    {report.tasks?.length
                      ? report.tasks.map(t => t.title).join("、")
                      : `${report.taskCount} 个任务`}
                  </small>
                  <small>{new Date(report.createdAt).toLocaleString()}</small>
                </li>
              ))}
            {stageReports.filter(report => {
              const subjectById = new Map(props.tasks.map(task => [task.id, task.subject || ""]));
              return (report.tasks ?? []).some(task => subjectById.get(task.id) === props.stageSubjectFilter);
            }).length === 0 && (
              <li className="empty">「{props.stageSubjectFilter}」下还没有阶段汇总记录。</li>
            )}
          </ul>
        )}
        {props.stageSubjectFilter === "all" && subjectFilter !== "" && (
        <ul className="learn-history-list">
          {visibleTasks.map(task => (
            <li
              key={task.id}
              className={`${task.id === props.activeTask?.id ? "active " : ""}${task.deprecated ? "deprecated" : ""}`}
              style={task.subject ? { borderLeftColor: subjectColor(task.subject) } : undefined}
              onClick={() => props.onSelectTask(task.id)}
            >
              <div className="learn-task-line">
                <strong>{task.title}</strong>
                <span className="learn-task-tags">
                  {task.subject && <span className="learn-subject-tag">{task.subject}</span>}
                  {task.deprecated && <span className="learn-deprecated-tag">已废弃</span>}
                  <span className={`learn-status status-${task.status.toLowerCase()}`}>
                    {STATUS_LABEL[task.status] ?? task.status}
                  </span>
                </span>
              </div>
              <small>
                {task.examDate ?? "未填写"} · {task.imageCount} 张图 · {wrongCountOf(task)} 道错题
              </small>
              {task.status === "ANALYZING" && (
                <div className="learn-progress">
                  <div style={{ width: `${task.progress}%` }} />
                </div>
              )}
            </li>
          ))}
          {props.tasks.length === 0 && <li className="empty">还没有任务记录。</li>}
          {props.tasks.length > 0 && visibleTasks.length === 0 && <li className="empty">没有匹配的任务。</li>}
        </ul>
        )}
      </>
      )}
      </section>
      )}
      {selectedGrade && props.historyVisible && (
        <section className="learn-card learn-summary-panel">
          <div className="learn-card-head">
            <h2>汇总</h2>
            <div className="learn-head-actions">
              <button
                type="button"
                className="learn-secondary learn-summary-ready"
                disabled={!child}
                onClick={() => setStageModalOpen(true)}
              >
                生成汇总
              </button>
            </div>
          </div>
          <ul className="learn-history-list learn-report-list">
            {gradeReports.map(report => (
              <li
                key={report.id}
                style={{ borderLeftColor: subjectColor(child?.grades.find(g => g.id === selectedGrade.gradeId)?.subject ?? "") }}
                onClick={() => setActiveReport(report)}
              >
                <div className="learn-task-line">
                  <strong>{report.from} ~ {report.to}</strong>
                  <span className="learn-status">{report.taskCount} 个任务</span>
                </div>
                <small>
                  {report.tasks?.length
                    ? report.tasks.map(t => t.title).join("、")
                    : `${report.taskCount} 个任务`}
                </small>
                <small>{new Date(report.createdAt).toLocaleString()}</small>
              </li>
            ))}
            {gradeReports.length === 0 && (
              <li className="empty">该年级 / 教材下还没有阶段汇总。</li>
            )}
          </ul>
        </section>
      )}

      {props.activeTask && props.activeTask.detailed !== false && (
        <div className="learn-drawer-backdrop" onClick={() => props.onSelectTask(null)}>
          <aside className="learn-drawer" onClick={event => event.stopPropagation()}>
            <div className="learn-drawer-topbar">
              <span>任务详情</span>
              <button className="learn-secondary" onClick={() => props.onSelectTask(null)}>
                关闭
              </button>
            </div>
            <>
              <div className="learn-detail-head">
                {editingTitle ? (
                  <input
                    className="learn-title-input"
                    autoFocus
                    value={titleDraft}
                    maxLength={200}
                    onChange={e => setTitleDraft(e.target.value)}
                    onBlur={() => void saveTitle()}
                    onKeyDown={e => {
                      if (e.key === "Enter") {
                        e.currentTarget.blur();
                      } else if (e.key === "Escape") {
                        setEditingTitle(false);
                      }
                    }}
                  />
                ) : (
                  <h2
                    className="learn-editable-title"
                    title="双击编辑任务名"
                    onDoubleClick={startTitleEdit}
                  >
                    {props.activeTask.title}
                  </h2>
                )}
                <div className="learn-actions">
                  <button
                    className="learn-primary"
                    disabled={
                      props.activeTask.imageCount === 0 ||
                      props.activeTask.status === "ANALYZING" ||
                      !props.activeTask.canReanalyze
                    }
                    onClick={() =>
                      run(() =>
                        learnApi.analyze(
                          props.activeTask!.id,
                          props.modelId,
                          props.ocrPurpose,
                        ),
                      )
                    }
                  >
                    {props.activeTask.canReanalyze ? "识别题目" : "已识别"}
                  </button>
                  <button
                    className="learn-primary"
                    disabled={
                      props.activeTask.hasSummary ||
                      props.activeTask.status === "ANALYZING" ||
                      !allImagesAnalyzed ||
                      (props.activeTask.status !== "ANALYZED" && props.activeTask.status !== "SUMMARIZED")
                    }
                    title={!allImagesAnalyzed ? "还有页面尚未识别" : undefined}
                    onClick={() =>
                      run(async () => {
                        const taskId = props.activeTask!.id;
                        const result = await learnApi.generateSummary(taskId, props.modelId);
                        setSummary({ taskId, content: result.content });
                      })
                    }
                  >
                    {props.activeTask.hasSummary ? "已生成总结" : "生成总结"}
                  </button>
                  <label className="learn-upload">
                    上传图片
                    <input
                      type="file"
                      accept="image/jpeg,image/png,image/webp"
                      multiple
                      onChange={e => {
                        const files = e.target.files ? Array.from(e.target.files) : null;
                        e.target.value = "";
                        void upload(files);
                      }}
                    />
                  </label>
                  <label className="learn-purpose-select" title="OCR 返回格式；用于对比两种解析结果">
                    <span>OCR 模式</span>
                    <select
                      value={props.ocrPurpose}
                      onChange={e => props.onOcrPurposeChange(e.target.value)}
                    >
                      <option value="rich_layout_recognition">富版面（带坐标）</option>
                      <option value="text_recognition">纯文本</option>
                    </select>
                  </label>
                </div>
              </div>
              <details className="learn-more-actions">
                <summary>更多操作</summary>
                <div className="learn-more-actions-body">
                  <div className="learn-more-actions-row">
                  <button className="learn-secondary" onClick={openMetaEditor}>
                    编辑信息
                  </button>
                  <button
                    className="learn-secondary"
                    title="按当前教材与单元重新关联未挂章节的错题"
                    onClick={() =>
                      void run(() => learnApi.reassociateTask(props.activeTask!.id), props.activeTask!.id)
                    }
                  >
                    重新关联教材
                  </button>
                  <button
                    className="learn-secondary"
                    disabled={props.activeTask.status === "ANALYZING"}
                    onClick={() =>
                      void (async () => {
                        try {
                          const copied = await learnApi.copyTask(props.activeTask!.id);
                          await props.onReload(props.activeChildId, copied.id);
                          props.onSelectTask(copied.id);
                        } catch (e) {
                          props.onError(learnErrorMessage(e));
                        }
                      })()
                    }
                  >
                    复制任务
                  </button>
                  <button
                    className="learn-secondary"
                    onClick={() =>
                      void run(
                        () => learnApi.deprecateTask(props.activeTask!.id, !props.activeTask!.deprecated),
                        props.activeTask!.id,
                      )
                    }
                  >
                    {props.activeTask.deprecated ? "恢复任务" : "废弃任务"}
                  </button>
                  {props.activeTask.deprecated && (
                    <button className="learn-danger" onClick={() => void removeTask()}>
                      彻底删除任务
                    </button>
                  )}
                  <div ref={setMoreActionsHost} className="learn-more-actions-extra" />
                  </div>
                  {props.activeTask.stats && (
                    <div className="learn-stats">
                      <label className="learn-stats-toggle">
                        <input
                          type="checkbox"
                          checked={showStats}
                          onChange={e => {
                            setShowStats(e.target.checked);
                            window.localStorage.setItem("triagedeck.learn.showStats", String(e.target.checked));
                          }}
                        />
                        <span>识别统计</span>
                      </label>
                      {showStats && (
                        <div className="learn-stats-grid" title="按最终人工结果统计">
                          <span>TP {props.activeTask.stats.tp}</span>
                          <span>FN {props.activeTask.stats.fn}</span>
                          <span>FP {props.activeTask.stats.fp}</span>
                          <span>Total {props.activeTask.stats.total}</span>
                          <span>Recall {Math.round(props.activeTask.stats.recall * 100)}%</span>
                          <span>Precision {Math.round(props.activeTask.stats.precision * 100)}%</span>
                          <span>Accuracy {Math.round(props.activeTask.stats.accuracy * 100)}%</span>
                        </div>
                      )}
                    </div>
                  )}
                </div>
              </details>
              {props.canConfigure
                && (props.activeTask.recognizePromptUsed || props.activeTask.analysisCount > 0) && (
                <p className="learn-task-note learn-task-prompt-note">
                  <span className="learn-task-note-label">识别提示词：</span>
                  {props.activeTask.recognizePromptUsed || "（未使用提示词）"}
                </p>
              )}
              {props.activeTask.status === "ANALYZING" && (
                <div className="learn-analysis-progress">
                  <span>识别中 {props.activeTask.progress}%</span>
                  <div className="learn-progress">
                    <div style={{ width: `${Math.max(2, props.activeTask.progress)}%` }} />
                  </div>
                </div>
              )}
              {props.activeTask.errorMessage && <p className="learn-warn">{props.activeTask.errorMessage}</p>}
              {!allImagesAnalyzed && unanalyzedCount > 0 && (
                <p className="learn-warn">还有 {unanalyzedCount} 页尚未识别，全部识别后才能生成总结。</p>
              )}
              {uploadPercent !== null && (
                <div className="learn-progress">
                  <div style={{ width: `${uploadPercent}%` }} />
                </div>
              )}
              {uploadHint && <p className="learn-warn">{uploadHint}</p>}
              <div className="learn-subject-tiles exam-tab-tiles" role="group" aria-label="题集视图">
                {([
                  { key: "images" as const, label: "图片" },
                  { key: "wrong" as const, label: "整理结果" },
                  { key: "kept" as const, label: "全部题目" },
                  { key: "full" as const, label: "原始页面" },
                ]).map(tab => (
                  <button
                    key={tab.key}
                    type="button"
                    className={`learn-subject-tile exam-tab-tile${examTab === tab.key ? " active" : ""}`}
                    aria-pressed={examTab === tab.key}
                    onClick={() => {
                      // 多页多题时切换标签涉及整棵题目树，放入 transition 让点击反馈不被长渲染阻塞（ADR-0111）
                      startTransition(() => {
                        setExamTab(tab.key);
                        if (tab.key !== "images" && props.activeTask) {
                          setExamDocTaskId(props.activeTask.id);
                        }
                      });
                    }}
                  >
                    <strong>{tab.label}</strong>
                    <small>{examTab === tab.key ? "当前显示" : "点击切换"}</small>
                  </button>
                ))}
              </div>
              {summary && summary.taskId === props.activeTask.id && (
                <div className="learn-summary">
                  <div className="learn-card-head">
                    <h3>总结</h3>
                    <button type="button" className="learn-secondary" onClick={() => void undoSummary()}>
                      撤销总结
                    </button>
                  </div>
                  <MarkdownView text={summary.content} />
                </div>
              )}
              {/* 图片页与题目图片页都常驻挂载、用 CSS 切换显示：切换标签不重新加载图片（ADR-0110） */}
              <AnnotationCanvas
                task={props.activeTask}
                modelId={props.modelId}
                purpose={props.ocrPurpose}
                moreActionsHost={moreActionsHost}
                locked={props.activeTask.status === "SUMMARIZED"}
                active={examTab === "images"}
                onChanged={() => props.onReload(props.activeChildId)}
                onError={props.onError}
              />
              {examDocument && examDocTaskId === props.activeTask.id && (
                <ExamDocumentView
                  key={props.activeTask.id}
                  taskId={props.activeTask.id}
                  document={examDocument}
                  initialMode={examTab === "images" ? undefined : examTab}
                  showModeSwitch={false}
                  moreActionsHost={moreActionsHost}
                  active={examTab !== "images"}
                  onDocumentChange={setExamDocument}
                  onError={props.onError}
                />
              )}
              {examTab !== "images" && !examDocument && (
                <p className="empty">
                  {examTab === "full" ? "正在加载题目内容…" : "还没有可复原的题目内容，请先识别图片。"}
                </p>
              )}
            </>
            </aside>
        </div>
      )}

      {editingMeta && (
        <Modal
          title="编辑信息"
          ariaLabel="编辑信息"
          closeLabel="关闭"
          onClose={() => setEditingMeta(false)}
          overlayClassName="learn-dialog-overlay"
          dialogClassName="learn-dialog"
          headerClassName="learn-dialog-header"
        >
          <div className="learn-form vertical learn-dialog-body">
            <label>
              教材/学科
              <select value={metaGradeId} onChange={e => {
                setMetaGradeId(e.target.value);
                setMetaUnitChoice("unknown");
                setMetaCustomUnit("");
              }}>
                {(child?.grades ?? []).map(grade => (
                  <option key={grade.id} value={grade.id}>
                    {grade.grade} · {grade.subject} · {grade.publisher} {grade.edition}
                  </option>
                ))}
              </select>
            </label>
            <label>
              单元
              <select value={metaUnitChoice} onChange={e => setMetaUnitChoice(e.target.value)}>
                <option value="unknown">未知</option>
                {metaUnits.map(unit => (
                  <option key={unit.unitNo} value={String(unit.unitNo)}>
                    {unit.label}
                  </option>
                ))}
                <option value="midterm">期中</option>
                <option value="final">期末</option>
                <option value="custom">自定义</option>
              </select>
            </label>
            {metaUnitChoice === "custom" && (
              <label>
                自定义单元
                <input
                  value={metaCustomUnit}
                  maxLength={32}
                  onChange={e => setMetaCustomUnit(e.target.value)}
                />
              </label>
            )}
            <label>
              记录日期
              <input
                type="date"
                value={metaExamDate}
                onChange={e => setMetaExamDate(e.target.value)}
              />
            </label>
            <div className="learn-dialog-actions">
              <button
                type="button"
                className="learn-primary"
                disabled={!metaGradeId
                  || !metaUnitChoice
                  || (metaUnitChoice === "custom" && !metaCustomUnit.trim())}
                onClick={() => void saveMeta()}
              >
                保存信息
              </button>
              <button type="button" className="learn-secondary" onClick={() => setEditingMeta(false)}>
                取消
              </button>
            </div>
          </div>
        </Modal>
      )}

      {activeReport && (
        <Modal
          title={`阶段汇总 ${activeReport.from} ~ ${activeReport.to}`}
          ariaLabel="阶段汇总详情"
          closeLabel="关闭"
          onClose={() => setActiveReport(null)}
          overlayClassName="learn-dialog-overlay"
          dialogClassName="learn-dialog learn-dialog-wide"
          headerClassName="learn-dialog-header"
        >
          <div className="learn-dialog-body">
            <div className="stage-report-meta">
              <IdLine label="汇总 ID" value={activeReport.id} />
              <span>时间窗口：{activeReport.from} ~ {activeReport.to}</span>
              <span>
                包含任务（{activeReport.taskCount}）：
                {activeReport.tasks?.length
                  ? activeReport.tasks
                      .map(t => `${t.title}${t.examDate ? `（${t.examDate}）` : ""}`)
                      .join("、")
                  : `${activeReport.taskCount} 个任务`}
              </span>
              <span>生成时间：{new Date(activeReport.createdAt).toLocaleString()}</span>
            </div>
            <MarkdownView text={activeReport.content} />
            <div className="learn-dialog-actions stage-report-print-actions">
              <button
                type="button"
                className="learn-secondary"
                onClick={() => printStageReport(activeReport)}
              >
                打印阶段总结
              </button>
              <button
                type="button"
                className="learn-secondary"
                disabled={wrongBookLoading}
                onClick={() => void printReportWrongBook(activeReport)}
              >
                {wrongBookLoading ? "加载整理结果…" : "打印整理结果"}
              </button>
            </div>
          </div>
        </Modal>
      )}

      {reportPrint && createPortal(
        <div className="learn-print-root exam-print-root">
          {reportPrint.kind === "stage" ? (
            <div className="stage-print-content">
              <h2>{`阶段汇总 ${reportPrint.report.from} ~ ${reportPrint.report.to}`}</h2>
              <div className="stage-report-meta">
                <span>时间窗口：{reportPrint.report.from} ~ {reportPrint.report.to}</span>
                <span>
                  包含任务（{reportPrint.report.taskCount}）：
                  {reportPrint.report.tasks?.length
                    ? reportPrint.report.tasks
                        .map(t => `${t.title}${t.examDate ? `（${t.examDate}）` : ""}`)
                        .join("、")
                    : `${reportPrint.report.taskCount} 个任务`}
                </span>
                <span>生成时间：{new Date(reportPrint.report.createdAt).toLocaleString()}</span>
              </div>
              <MarkdownView text={reportPrint.report.content} />
            </div>
          ) : (
            <div className="wrong-book">
              <h2>{`整理结果（${reportPrint.report.from} ~ ${reportPrint.report.to}）`}</h2>
              {reportPrint.docs.map(doc => (
                <div key={doc.taskId} className="stage-wrong-task">
                  <h3>{doc.title}</h3>
                  <ExamDocumentView
                    taskId={doc.taskId}
                    document={doc.document}
                    initialMode="wrong"
                    showModeSwitch={false}
                    eagerImages
                    onError={props.onError}
                  />
                </div>
              ))}
            </div>
          )}
        </div>,
        document.body,
      )}

      {stageModalOpen && child && (
        <StageReportDialog
          childId={child.id}
          tasks={selectedGrade ? props.tasks.filter(t => t.gradeId === selectedGrade.gradeId) : props.tasks}
          subjectFilter={selectedGrade ? "all" : subjectFilter}
          modelId={props.modelId}
          onError={props.onError}
          onGenerated={async () => {
            await props.onReload(props.activeChildId);
            await refreshStageReports(props.activeChildId);
          }}
          onClose={() => setStageModalOpen(false)}
        />
      )}

      {newTaskOpen && (
        <Modal
          title="添加任务"
          ariaLabel="添加任务"
          closeLabel="关闭"
          onClose={() => setNewTaskOpen(false)}
          overlayClassName="learn-dialog-overlay"
          dialogClassName="learn-dialog learn-dialog-wide"
          headerClassName="learn-dialog-header"
        >
          <div className="learn-dialog-body">
            <div className="learn-form vertical">
          <p className="learn-hint">
            {chosenGrade
              ? `当前学科：${chosenGrade.grade} · ${chosenGrade.subject} · ${chosenGrade.publisher || "未标注出版社"}${chosenGrade.edition ? ` · ${chosenGrade.edition}` : ""}`
              : "当前成员还没有可用的学科年级，请先在「成员」中「添加档案」。"}
          </p>
          <label>
            单元
            <select value={unitChoice} onChange={e => setUnitChoice(e.target.value)}>
              <option value="">请选择单元</option>
              {units.map(unit => (
                <option key={`${unit.unitNo}-${unit.label}`} value={String(unit.unitNo)}>
                  {unit.label}
                </option>
              ))}
              <option value="midterm">期中</option>
              <option value="final">期末</option>
              <option value="custom">自定义</option>
              <option value="unknown">未知（未标注）</option>
            </select>
          </label>
          {unitChoice === "custom" && (
            <label>
              自定义单元/范围
              <input
                value={customUnit}
                maxLength={32}
                onChange={e => setCustomUnit(e.target.value)}
                placeholder="例如：期中整理 或 专题三"
              />
            </label>
          )}
          <label>
            记录日期
            <input type="date" value={examDate} max={todayText} onChange={e => setExamDate(e.target.value)} />
          </label>
          <label>
            任务名称
            <input value={title} onChange={e => setTitle(e.target.value)} placeholder="例如：第三单元" />
          </label>
          <button
            className="learn-primary"
            disabled={!child || !chosenGrade || unitChoice === ""
              || (unitChoice === "custom" && !customUnit.trim())}
            onClick={() =>
              run(async () => {
                if (!child || !chosenGrade) return;
                let unitNo: number | null = null;
                let unitLabel = "";
                if (unitChoice === "midterm") {
                  unitLabel = "期中";
                } else if (unitChoice === "final") {
                  unitLabel = "期末";
                } else if (unitChoice === "custom") {
                  unitLabel = customUnit.trim();
                } else if (unitChoice !== "unknown") {
                  unitNo = Number(unitChoice);
                }
                const task = await learnApi.createTask(child.id, chosenGrade.id, title.trim(), unitNo, unitLabel, examDate);
                await props.onReload(child.id, task.id);
                props.onSelectTask(task.id);
                setNewTaskOpen(false);
                setTitle("");
                setUnitChoice("");
                setCustomUnit("");
              })
            }
          >
            创建任务
          </button>
        </div>
        {units.length === 0 && chosenGrade && (
          <p className="learn-hint">该教材没有解析出单元，可先选「未知」。</p>
        )}
        {child && !effectiveGrade && (
          <p className="learn-warn">该成员还没有生效年级，请先在「成员档案」里设置。</p>
        )}
          </div>
        </Modal>
      )}
    </main>
  );
}

const STAGE_WINDOW_KEY = "triagedeck.learn.stageWindow";

function readStageWindow(): { from: string; to: string } {
  try {
    const raw = window.localStorage.getItem(STAGE_WINDOW_KEY);
    if (!raw) return { from: "", to: "" };
    const parsed = JSON.parse(raw) as { from?: unknown; to?: unknown };
    return {
      from: typeof parsed.from === "string" ? parsed.from : "",
      to: typeof parsed.to === "string" ? parsed.to : "",
    };
  } catch {
    return { from: "", to: "" };
  }
}

function saveStageWindow(from: string, to: string) {
  try {
    window.localStorage.setItem(STAGE_WINDOW_KEY, JSON.stringify({ from, to }));
  } catch {
    // 忽略本地存储不可用
  }
}

/** 生成汇总弹窗：成员档案页触发，生成后回到阶段汇总页查看。 */
function StageReportDialog(props: {
  childId: string;
  tasks: Task[];
  subjectFilter: string;
  modelId: string;
  onError: (message: string) => void;
  onGenerated: () => Promise<void> | void;
  onClose: () => void;
}) {
  const [stageFrom, setStageFrom] = useState(() => readStageWindow().from);
  const [stageTo, setStageTo] = useState(() => readStageWindow().to);
  const [selected, setSelected] = useState<string[]>([]);
  const [generating, setGenerating] = useState(false);
  const [progressText, setProgressText] = useState("");

  useEffect(() => {
    saveStageWindow(stageFrom, stageTo);
  }, [stageFrom, stageTo]);

  const isRecognized = (task: Task) =>
    task.status === "ANALYZED" || task.status === "SUMMARIZED";
  const isSummarized = (task: Task) =>
    task.status === "SUMMARIZED" || task.hasSummary;

  const listedTasks = props.tasks.filter(
    task =>
      !task.deprecated &&
      (props.subjectFilter === "all" || (task.subject || "") === props.subjectFilter),
  );

  const taskDate = (task: Task) => task.examDate ?? task.createdAt.slice(0, 10);
  const inWindow = (task: Task) => {
    const date = taskDate(task);
    if (stageFrom && date < stageFrom) return false;
    if (stageTo && date > stageTo) return false;
    return true;
  };
  const hasWindow = !!stageFrom || !!stageTo;
  const shownTasks = hasWindow ? listedTasks.filter(inWindow) : listedTasks;

  useEffect(() => {
    if (!hasWindow) return;
    setSelected(listedTasks.filter(task => isRecognized(task) && inWindow(task)).map(task => task.id));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stageFrom, stageTo]);

  const targetTasks = selected.length > 0
    ? listedTasks.filter(task => selected.includes(task.id) && isRecognized(task))
    : stageFrom || stageTo
      ? listedTasks.filter(task => isRecognized(task) && inWindow(task))
      : [];
  const pendingSummaries = targetTasks.filter(task => !isSummarized(task));
  const canGenerate = targetTasks.length > 0;

  const toggleTask = (taskId: string, checked: boolean) => {
    setSelected(prev => (checked ? [...prev, taskId] : prev.filter(id => id !== taskId)));
  };

  const generate = async () => {
    if (!canGenerate || generating) return;
    setGenerating(true);
    try {
      const ids = targetTasks.map(task => task.id);
      for (let i = 0; i < pendingSummaries.length; i++) {
        const task = pendingSummaries[i];
        setProgressText(`正在生成单份总结（${i + 1}/${pendingSummaries.length}）…`);
        await learnApi.generateSummary(task.id, props.modelId);
      }
      setProgressText("正在生成汇总…");
      await learnApi.createStageReport(
        {
          childId: props.childId,
          from: selected.length === 0 ? stageFrom || undefined : undefined,
          to: selected.length === 0 ? stageTo || undefined : undefined,
          taskIds: ids,
        },
        props.modelId,
      );
      saveStageWindow(stageFrom, stageTo);
      await props.onGenerated();
      props.onClose();
    } catch (e) {
      props.onError(learnErrorMessage(e));
    } finally {
      setGenerating(false);
      setProgressText("");
    }
  };

  const statusBadge = (task: Task) => {
    if (!isRecognized(task)) {
      return <span className="learn-status">{task.status === "ANALYZING" ? "识别中" : "未识别"}</span>;
    }
    if (isSummarized(task)) {
      return <span className="learn-status status-analyzed">已总结</span>;
    }
    return <span className="learn-status status-pending">已识别</span>;
  };

  return (
    <Modal
      title="生成汇总"
      ariaLabel="生成汇总"
      closeLabel="关闭"
      onClose={props.onClose}
      overlayClassName="learn-dialog-overlay"
      dialogClassName="learn-dialog learn-dialog-wide"
      headerClassName="learn-dialog-header"
    >
      <div className="learn-dialog-body">
        <div className="stage-window-row">
          <input
            type="date"
            value={stageFrom}
            aria-label="开始日期"
            onChange={e => setStageFrom(e.target.value)}
          />
          <span className="stage-window-sep">-</span>
          <input
            type="date"
            value={stageTo}
            aria-label="结束日期"
            onChange={e => setStageTo(e.target.value)}
          />
        </div>
        <ul className="learn-selectable stage-task-list">
          {shownTasks.map(t => {
            const recognized = isRecognized(t);
            return (
              <li key={t.id}>
                <label className={recognized ? "" : "stage-task-disabled"}>
                  <input
                    type="checkbox"
                    disabled={!recognized || generating}
                    checked={recognized && selected.includes(t.id)}
                    onChange={e => toggleTask(t.id, e.target.checked)}
                  />
                  <span>
                    {t.title}（{t.examDate ?? new Date(t.createdAt).toLocaleDateString()}）
                  </span>
                  {statusBadge(t)}
                </label>
              </li>
            );
          })}
        </ul>
        {shownTasks.length === 0 && (
          <p className="empty">
            {hasWindow
              ? "该时间窗口内没有记录时间匹配的任务。"
              : props.subjectFilter === "all"
                ? "该档案 / 教材下还没有任务。"
                : `「${props.subjectFilter}」下还没有任务。`}
          </p>
        )}
        <div className="learn-dialog-actions">
          <button
            type="button"
            className="learn-primary"
            disabled={!canGenerate || generating}
            onClick={() => void generate()}
          >
            {generating ? progressText || "生成中…" : "生成汇总"}
          </button>
        </div>
      </div>
    </Modal>
  );
}

/** 上传前检查分辨率与宽高比，只提示不拦截。 */
async function checkImageSize(file: File): Promise<string | null> {
  try {
    const bitmap = await createImageBitmap(file);
    const width = bitmap.width;
    const height = bitmap.height;
    bitmap.close();
    const longest = Math.max(width, height);
    const ratio = longest / Math.max(1, Math.min(width, height));
    if (longest < 1200) {
      return `${file.name} 分辨率偏低（${width}×${height}）`;
    }
    if (ratio > 3) {
      return `${file.name} 是长截图（${width}×${height}），建议一页一张`;
    }
  } catch {
    // 无法读取尺寸时不影响上传
  }
  return null;
}

/** 把 JSON 文本解析成导入结构；只做最小校验，字段级限制仍由服务端负责。 */
function parseDraft(text: string): { textbook: TextbookDraft["textbook"]; chapters: DraftChapter[] } {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    throw new Error("JSON 格式有误，请检查逗号与括号");
  }
  if (typeof parsed !== "object" || parsed === null) {
    throw new Error("JSON 顶层必须是对象 { textbook, chapters }");
  }
  const record = parsed as Record<string, unknown>;
  const meta = record.textbook;
  if (typeof meta !== "object" || meta === null) {
    throw new Error("缺少 textbook 字段");
  }
  if (!Array.isArray(record.chapters) || record.chapters.length === 0) {
    throw new Error("chapters 必须是非空数组");
  }
  const fields = meta as Record<string, unknown>;
  const readField = (key: string) => (typeof fields[key] === "string" ? (fields[key] as string) : "");
  return {
    textbook: {
      subject: readField("subject"),
      grade: readField("grade"),
      publisher: readField("publisher"),
      edition: readField("edition"),
      title: readField("title"),
    },
    chapters: record.chapters as DraftChapter[],
  };
}

function downloadJson(fileName: string, data: unknown) {
  downloadText(fileName, JSON.stringify(data, null, 2), "application/json");
}

function downloadText(fileName: string, text: string, type = "text/markdown;charset=utf-8") {
  const blob = new Blob([text], { type });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = fileName;
  link.click();
  URL.revokeObjectURL(url);
}

const MAX_DOCUMENT_MB = 100;

/** 导入教材元数据下拉（ADR-0076）：小学一年级上～九年级下，语数英，常见出版社 + 自定义。 */
const TEXTBOOK_GRADES = GRADE_ORDER.slice(0, 9).flatMap(grade => [`${grade}上`, `${grade}下`]);
const TEXTBOOK_SUBJECTS = ["语文", "数学", "英语"];
const TEXTBOOK_PUBLISHERS = [
  "人民教育出版社",
  "北京师范大学出版社",
  "华东师范大学出版社",
  "江苏凤凰教育出版社",
  "上海教育出版社",
  "浙江教育出版社",
  "外语教学与研究出版社",
  "译林出版社",
  "青岛出版社",
  "河北教育出版社",
];
const CUSTOM_PUBLISHER = "__custom__";

const JOB_STATUS_LABEL: Record<string, string> = {
  PENDING: "排队中",
  PARSING: "解析中",
  READY: "草稿就绪",
  FAILED: "解析失败",
};

function formatBytes(bytes: number): string {
  return `${(bytes / (1024 * 1024)).toFixed(1)}MB`;
}

const PROMPT_EXTRA_EXAMPLES: { title: string; text: string }[] = [
  {
    title: "排除红笔手写/批注干扰",
    text: "红色笔迹、红色批注、红色下划线、红圈内手写的汉字或数字不要当作题目内容，也不要作为错题描述的一部分。只根据批注痕迹（红叉、半勾、扣分、圈出、批注）判定错题，不要把作答者自己的红笔演算/草稿算作批注。",
  },
  {
    title: "区分印刷内容与手写内容",
    text: "印刷体题干、选项、题号是题目内容；手写体答案、草稿、圈画不作为题目内容，但题号旁手写选项字母可作为作答痕迹参考。题号前括号内的手写答案（如 (B) 11.）不要作为题干文字，题号仍从数字开始。",
  },
  {
    title: "不把答案行当题",
    text: "卷末或题组后的答案行/答案表（如 6. B 8. A 9. D）不是错题，不要为它们生成错题框。",
  },
  {
    title: "忽略无关区域",
    text: "忽略页眉、页脚、页码、装订线、封面标题、单位/姓名/考号等区域，不在这里生成错题框；忽略图片、二维码、logo、印章、签名。",
  },
  {
    title: "严格错题判定",
    text: "只有明确红叉、扣分或批注为错才标为错题；仅打勾、全对、无批注痕迹的题不要标为错题，空题未作答不算错题，除非有批注标记。",
  },
  {
    title: "错因判断优先级",
    text: "错因优先按“计算错误 > 审题错误 > 概念错误 > 书写错误 > 其他”的顺序判断；无法判断选“其他”。",
  },
  {
    title: "一题一框",
    text: "同一道题包含多个小问时，只生成一个框住整题，不要把同一题的小问拆成多个错题框；不要把相邻两道题合并成一个框。",
  },
  {
    title: "题干只抄印刷文字",
    text: "stem 只抄写题干与选项印刷文字，不抄批注和手写答案；看不清时留空。",
  },
  {
    title: "模糊批注降置信度",
    text: "批注痕迹模糊、只有半勾或只能看到部分区域时，confidence 不超过 0.5。",
  },
];

function newPresetId(): string {
  const cryptoObj = globalThis.crypto as { randomUUID?: () => string } | undefined;
  if (cryptoObj?.randomUUID) return cryptoObj.randomUUID();
  return `p-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

function SettingsPanel(props: { onError: (message: string) => void }) {
  const [retries, setRetries] = useState(1);
  const [presets, setPresets] = useState<PromptPreset[]>([]);
  const [activeId, setActiveId] = useState("");
  const [selectedId, setSelectedId] = useState("");
  const [loaded, setLoaded] = useState(false);
  const [savingRetries, setSavingRetries] = useState(false);
  const [savingPrompt, setSavingPrompt] = useState(false);
  const [saved, setSaved] = useState<"" | "retries" | "prompt">("");

  const applySettings = (value: LearnSettings) => {
    const list = value.recognizePromptPresets ?? [];
    const nextActive = value.recognizePromptActiveId || list[0]?.id || "";
    setRetries(value.ocrRetries);
    setPresets(list);
    setActiveId(nextActive);
    setSelectedId(prev => (list.some(item => item.id === prev) ? prev : nextActive));
  };

  useEffect(() => {
    let active = true;
    void learnApi
      .settings()
      .then(value => {
        if (!active) return;
        applySettings(value);
        setLoaded(true);
      })
      .catch(e => {
        if (!active) return;
        setLoaded(true);
        props.onError(learnErrorMessage(e));
      });
    return () => {
      active = false;
    };
  }, []);

  const saveRetries = async () => {
    setSavingRetries(true);
    setSaved("");
    try {
      const value = await learnApi.updateSettings({
        ocrRetries: retries,
        recognizePromptPresets: presets,
        recognizePromptActiveId: activeId,
      });
      applySettings(value);
      setSaved("retries");
    } catch (e) {
      props.onError(learnErrorMessage(e));
    } finally {
      setSavingRetries(false);
    }
  };

  const savePrompt = async () => {
    setSavingPrompt(true);
    setSaved("");
    try {
      const value = await learnApi.updateSettings({
        ocrRetries: retries,
        recognizePromptPresets: presets,
        recognizePromptActiveId: activeId,
      });
      applySettings(value);
      setSaved("prompt");
    } catch (e) {
      props.onError(learnErrorMessage(e));
    } finally {
      setSavingPrompt(false);
    }
  };

  // 「设为生效」立即持久化生效项，避免只改本地状态、忘记点保存导致识别仍用旧提示词（ADR-0118 修订）
  const activatePreset = async (presetId: string) => {
    setSavingPrompt(true);
    setSaved("");
    try {
      const value = await learnApi.updateSettings({
        ocrRetries: retries,
        recognizePromptPresets: presets,
        recognizePromptActiveId: presetId,
      });
      applySettings(value);
      setSaved("prompt");
    } catch (e) {
      props.onError(learnErrorMessage(e));
    } finally {
      setSavingPrompt(false);
    }
  };

  const selected = presets.find(item => item.id === selectedId) ?? null;

  const updateSelected = (patch: Partial<PromptPreset>) => {
    if (!selected) return;
    setPresets(prev => prev.map(item => (item.id === selected.id ? { ...item, ...patch } : item)));
    setSaved("");
  };

  const addPreset = (content = "") => {
    const id = newPresetId();
    const next: PromptPreset = {
      id,
      name: `提示词 ${presets.length + 1}`,
      content,
    };
    setPresets(prev => [...prev, next]);
    setSelectedId(id);
    if (!activeId) setActiveId(id);
    setSaved("");
  };

  const removePreset = () => {
    if (!selected) return;
    const remaining = presets.filter(item => item.id !== selected.id);
    const nextActive = activeId === selected.id ? (remaining[0]?.id ?? "") : activeId;
    setPresets(remaining);
    setActiveId(nextActive);
    setSelectedId(remaining.some(item => item.id === nextActive) ? nextActive : (remaining[0]?.id ?? ""));
    setSaved("");
  };

  const appendExample = (text: string) => {
    if (!selected) {
      addPreset(text);
      return;
    }
    const base = selected.content.trim();
    if (base.includes(text)) return;
    const next = base ? `${base}\n${text}` : text;
    updateSelected({ content: next.slice(0, 1000) });
  };

  return (
    <>
      <section className="learn-card learn-settings">
        <h2>全局设置</h2>
        <p className="learn-settings-hint">
          OCR 识别结果异常（截断、重复循环、大量丢弃块）时自动重试的次数，对所有用户生效。
        </p>
        <div className="learn-settings-row">
          <label htmlFor="learn-ocr-retries">OCR 退化重试次数</label>
          <select
            id="learn-ocr-retries"
            value={retries}
            disabled={!loaded || savingRetries}
            onChange={e => {
              setRetries(Number(e.target.value));
              setSaved("");
            }}
          >
            <option value={0}>0（不重试）</option>
            <option value={1}>1（默认）</option>
            <option value={2}>2</option>
          </select>
          <button
            className="learn-primary"
            disabled={!loaded || savingRetries}
            onClick={() => void saveRetries()}
          >
            {savingRetries ? "保存中…" : "保存"}
          </button>
        </div>
        {saved === "retries" && <p className="learn-settings-msg">已保存，对所有用户生效（下次识别起）。</p>}
      </section>

      <section className="learn-card learn-settings">
        <h2>识别补充提示词</h2>
        <p className="learn-settings-hint">
          可保存多条提示词预设，并选择其中一条生效（标记「生效中」）；点击「设为生效」立即保存并对后续识别生效，
          编辑名称/内容后需点「保存」。仅追加到视觉模型的错题判定提示词（不修改 OCR 原文与题目结构）。
          每条最多 1000 字，只写识别判断规则，不要写输出格式。
        </p>
        <div className="learn-prompt-presets" role="tablist" aria-label="提示词预设">
          {presets.map(preset => (
            <button
              key={preset.id}
              type="button"
              role="tab"
              aria-selected={preset.id === selectedId}
              className={`learn-prompt-preset-tile${preset.id === selectedId ? " active" : ""}${preset.id === activeId ? " enabled" : ""}`}
              onClick={() => setSelectedId(preset.id)}
            >
              <strong>{preset.name || "未命名"}</strong>
              <small>{preset.id === activeId ? "生效中" : "点击编辑"}</small>
            </button>
          ))}
          <button
            type="button"
            className="learn-prompt-preset-tile learn-prompt-preset-add"
            disabled={!loaded || presets.length >= 20}
            title="新增一条提示词预设"
            onClick={() => addPreset()}
          >
            <strong>＋ 新增提示词</strong>
            <small>{presets.length} / 20</small>
          </button>
        </div>
        {presets.length === 0 && (
          <p className="learn-settings-hint">还没有提示词预设，点击「新增提示词」创建第一条。</p>
        )}
        {selected && (
          <>
            <div className="learn-prompt-preset-bar">
              <input
                className="learn-prompt-preset-name"
                value={selected.name}
                maxLength={50}
                aria-label="提示词名称"
                placeholder="提示词名称"
                onChange={e => updateSelected({ name: e.target.value })}
              />
              <div className="learn-actions">
                <button
                  type="button"
                  className="learn-secondary"
                  disabled={selected.id === activeId || savingPrompt}
                  title="选中的提示词作为当前生效项，立即保存生效"
                  onClick={() => void activatePreset(selected.id)}
                >
                  {selected.id === activeId ? "已生效" : savingPrompt ? "保存中…" : "设为生效"}
                </button>
                <button
                  type="button"
                  className="learn-danger"
                  disabled={savingPrompt}
                  onClick={() => removePreset()}
                >
                  删除
                </button>
              </div>
            </div>
            <textarea
              className="learn-prompt-extra"
              value={selected.content}
              maxLength={1000}
              rows={6}
              disabled={!loaded}
              placeholder="例如：不要识别红色手写汉字；忽略页眉页脚；答案行不算错题……"
              onChange={e => updateSelected({ content: e.target.value })}
            />
            <div className="learn-prompt-extra-bar">
              <span className="learn-settings-hint">{selected.content.length} / 1000</span>
              <div className="learn-actions">
                <button
                  type="button"
                  className="learn-secondary"
                  disabled={!loaded || savingPrompt}
                  onClick={() => updateSelected({ content: "" })}
                >
                  清空
                </button>
                <button
                  type="button"
                  className="learn-primary"
                  disabled={!loaded || savingPrompt}
                  onClick={() => void savePrompt()}
                >
                  {savingPrompt ? "保存中…" : "保存"}
                </button>
              </div>
            </div>
          </>
        )}
        {saved === "prompt" && <p className="learn-settings-msg">已保存，对所有用户生效（下次识别起）。</p>}
        <div className="learn-prompt-examples">
          <h3>常见示例（点击「添加」写入当前选中的提示词，可继续编辑）</h3>
          <ul>
            {PROMPT_EXTRA_EXAMPLES.map(example => (
              <li key={example.title}>
                <div>
                  <strong>{example.title}</strong>
                  <p>{example.text}</p>
                </div>
                <button
                  type="button"
                  className="learn-link-button"
                  disabled={!loaded}
                  onClick={() => appendExample(example.text)}
                >
                  添加
                </button>
              </li>
            ))}
          </ul>
        </div>
      </section>
    </>
  );
}

function TextbookPanel(props: {
  canCurate: boolean;
  onError: (message: string) => void;
}) {
  const [textbooks, setTextbooks] = useState<Awaited<ReturnType<typeof learnApi.textbooks>>>([]);
  const [detail, setDetail] = useState<Awaited<ReturnType<typeof learnApi.textbook>> | null>(null);
  const [draftText, setDraftText] = useState("");
  const [warnings, setWarnings] = useState<string[]>([]);
  const [stats, setStats] = useState<TextbookDraftStats | null>(null);
  const [busy, setBusy] = useState(false);
  const [job, setJob] = useState<TextbookJob | null>(null);
  const [jobs, setJobs] = useState<TextbookJob[]>([]);
  const [pendingFile, setPendingFile] = useState<File | null>(null);
  const [metaGrade, setMetaGrade] = useState("");
  const [metaSubject, setMetaSubject] = useState("");
  const [metaPublisher, setMetaPublisher] = useState(TEXTBOOK_PUBLISHERS[0]);
  const [metaPublisherCustom, setMetaPublisherCustom] = useState("");
  const [metaEdition, setMetaEdition] = useState("");
  const [importOpen, setImportOpen] = useState(false);

  const publisherValue = metaPublisher === CUSTOM_PUBLISHER ? metaPublisherCustom.trim() : metaPublisher;
  const generatedTitle =
    metaGrade && metaSubject && publisherValue
      ? `${metaGrade}${metaSubject}（${publisherValue}${metaEdition.trim() ? `·${metaEdition.trim()}` : ""}）`
      : "";

  const applyDraftMeta = (meta: TextbookDraft["textbook"]) => {
    if (!metaGrade && TEXTBOOK_GRADES.includes(meta.grade)) setMetaGrade(meta.grade);
    if (!metaSubject && TEXTBOOK_SUBJECTS.includes(meta.subject)) setMetaSubject(meta.subject);
    if (metaPublisher === TEXTBOOK_PUBLISHERS[0] && meta.publisher) {
      if (TEXTBOOK_PUBLISHERS.includes(meta.publisher)) {
        setMetaPublisher(meta.publisher);
      } else {
        setMetaPublisher(CUSTOM_PUBLISHER);
        setMetaPublisherCustom(meta.publisher);
      }
    }
    if (!metaEdition && meta.edition) setMetaEdition(meta.edition);
  };

  const reload = () =>
    learnApi.textbooks().then(setTextbooks).catch(e => props.onError(learnErrorMessage(e)));

  const reloadJobs = () =>
    learnApi.textbookJobs(5).then(setJobs).catch(() => undefined);

  useEffect(() => {
    void reload();
    void reloadJobs();
  }, []);

  // 后台解析：PENDING/PARSING 时轮询，READY 自动填入草稿，FAILED 保留原因（ADR-0041/ADR-0107）
  useAdaptivePolling(
    job !== null && (job.status === "PENDING" || job.status === "PARSING"),
    async () => {
      if (!job) return false;
      const currentStatus = job.status;
      try {
        const next = await learnApi.textbookJob(job.id);
        setJob(next);
        // 列表只显示状态，状态一变就刷新，避免与上方任务卡片不一致（ADR-0043）
        if (next.status !== currentStatus) {
          void reloadJobs();
        }
        if (next.status === "READY" && next.draft) {
          setDraftText(
            JSON.stringify({ textbook: next.draft.textbook, chapters: next.draft.chapters }, null, 2),
          );
          setWarnings(next.draft.warnings ?? []);
          setStats(next.draft.stats ?? null);
          applyDraftMeta(next.draft.textbook);
        }
        return next.status === "PENDING" || next.status === "PARSING";
      } catch (e) {
        props.onError(learnErrorMessage(e));
        setJob(null);
        return false;
      }
    },
    1500,
  );

  const fail = (e: unknown) => props.onError(learnErrorMessage(e));

  const startParse = async (file: File) => {
    if (!/\.(json|docx|pdf)$/i.test(file.name)) {
      props.onError("主文件只支持 .json / .docx / .pdf");
      return;
    }
    if (file.size > MAX_DOCUMENT_MB * 1024 * 1024) {
      props.onError(`文件 ${formatBytes(file.size)} 超过 ${MAX_DOCUMENT_MB}MB 上限，请压缩或拆分后重试`);
      return;
    }
    try {
      setWarnings([]);
      setDraftText("");
      setStats(null);
      const created = await learnApi.createTextbookJob(file);
      setPendingFile(file);
      setJob(created);
      await reloadJobs();
    } catch (e) {
      fail(e);
    }
  };

  // 所有主文件都走后台解析：JSON 由服务端按 MinerU 结构识别，得到带 stats 的草稿。
  // 手工编辑仍用下方草稿文本框（导出 → 修改 → 导入）。
  const pickFile = async (file: File | undefined) => {
    if (!file) return;
    if (!metaGrade || !metaSubject || !publisherValue) {
      props.onError("请先选择年级、学科与出版社");
      return;
    }
    await startParse(file);
  };

  const retryParse = () => {
    if (pendingFile) void startParse(pendingFile);
  };

  // 历史任务回看：READY 的草稿直接填回编辑器，不重新解析、不改数据
  const openJob = async (item: TextbookJob) => {
    try {
      const detail = await learnApi.textbookJob(item.id);
      setJob(detail);
      setPendingFile(null);
      setDraftText(
        detail.draft
          ? JSON.stringify({ textbook: detail.draft.textbook, chapters: detail.draft.chapters }, null, 2)
          : "",
      );
      setWarnings(detail.draft?.warnings ?? []);
      setStats(detail.draft?.stats ?? null);
      if (detail.draft) applyDraftMeta(detail.draft.textbook);
    } catch (e) {
      fail(e);
    }
  };

  const removeJob = async (item: TextbookJob) => {
    if (!window.confirm(`删除任务「${item.fileName}」？已导入的教材不受影响。`)) return;
    try {
      await learnApi.deleteTextbookJob(item.id);
      if (job?.id === item.id) setJob(null);
      await reloadJobs();
    } catch (e) {
      fail(e);
    }
  };

  const submitDraft = async () => {
    if (!metaGrade || !metaSubject || !publisherValue) {
      props.onError("请选择年级、学科与出版社");
      return;
    }
    try {
      setBusy(true);
      const payload = parseDraft(draftText);
      const saved = await learnApi.importTextbook({
        textbook: {
          ...payload.textbook,
          subject: metaSubject,
          grade: metaGrade,
          publisher: publisherValue,
          edition: metaEdition.trim(),
          title: generatedTitle,
        },
        chapters: payload.chapters,
      });
      setDetail(saved);
      setDraftText("");
      setWarnings([]);
      setStats(null);
      await reload();
    } catch (e) {
      fail(e);
    } finally {
      setBusy(false);
    }
  };

  const exportBook = async () => {
    if (!detail) return;
    try {
      const draft = await learnApi.exportTextbook(detail.id);
      downloadJson(`${draft.textbook.title || detail.title}.json`, {
        textbook: draft.textbook,
        chapters: draft.chapters,
      });
    } catch (e) {
      fail(e);
    }
  };

  const removeBook = async () => {
    if (!detail) return;
    let force = false;
    try {
      const linked = await learnApi.textbookLinkedChildren(detail.id);
      if (linked.length > 0) {
        const names = Array.from(
          new Set(linked.map(item => `${item.childName}（${item.subject} · ${item.grade}）`)),
        ).join("、");
        const ok = window.confirm(
          `有 ${linked.length} 个成员档案正在使用《${detail.title}》\n${names}\n\n删除后这些档案的对应教材将失效，需要重新选择教材或删除对应年级。确定删除？`,
        );
        if (!ok) return;
        force = true;
      } else if (!window.confirm(`确定删除《${detail.title}》？已有任务与标注不受影响。`)) {
        return;
      }
      await learnApi.deleteTextbook(detail.id, force);
      setDetail(null);
      await reload();
    } catch (e) {
      fail(e);
    }
  };

  const parsing = job !== null && (job.status === "PENDING" || job.status === "PARSING");

  return (
    <main className="learn-main">
      <section className="learn-card">
        <div className="learn-subject-tiles" role="group" aria-label="教材目录库">
          {props.canCurate && (
            <button
              type="button"
              className={`learn-subject-tile learn-import-tile${importOpen ? " active" : ""}`}
              aria-expanded={importOpen}
              onClick={() => setImportOpen(prev => !prev)}
            >
              <strong>导入 / 更新教材</strong>
              <small>{importOpen ? "点击收起导入表单" : "JSON / docx / pdf"}</small>
            </button>
          )}
          {textbooks.map(book => (
            <button
              key={book.id}
              type="button"
              className={`learn-subject-tile${detail?.id === book.id ? " active" : ""}`}
              style={{ borderLeftColor: subjectColor(book.subject) }}
              title={`${book.subject} · ${book.grade} · ${book.publisher || "未标注出版社"}`}
              onClick={() => void learnApi.textbook(book.id).then(setDetail).catch(fail)}
            >
              <strong>{book.title}</strong>
              <small>
                {book.subject} · {book.grade} · {book.publisher || "未标注出版社"}
              </small>
              <small>
                {book.chapterCount} 章 / {book.knowledgePointCount} 个知识点 ·{" "}
                {book.source === "BUILTIN" ? "内置示例" : "已导入"}
              </small>
            </button>
          ))}
        </div>
        {textbooks.length === 0 && <span className="empty">还没有教材。</span>}
      </section>

      {props.canCurate && importOpen && (
        <Section
          title="导入 / 更新教材"
          defaultOpen
          storageKey="triagedeck.learn.section.importTextbook"
        >
          <p className="learn-hint">
            主文件用 MinerU 导出的 JSON（或 .docx / .pdf，≤{MAX_DOCUMENT_MB}MB）：会先建解析任务，
            进度可在下方查看，解析完成后再确认导入。JSON / docx / pdf 都是确定性规则解析，不调用大模型，
            所以几秒内完成；只有扫描版 PDF（没有文字层）会用视觉模型逐页 OCR，约数秒一页。
            学科与年级必须与成员在「档案信息」里的年级写法完全一致，否则错题归档匹配不到。
          </p>
          <div className="learn-form">
            <label>
              年级
              <select value={metaGrade} onChange={e => setMetaGrade(e.target.value)}>
                <option value="">请选择年级</option>
                {TEXTBOOK_GRADES.map(grade => (
                  <option key={grade} value={grade}>
                    {grade}
                  </option>
                ))}
              </select>
            </label>
            <label>
              学科
              <select value={metaSubject} onChange={e => setMetaSubject(e.target.value)}>
                <option value="">请选择学科</option>
                {TEXTBOOK_SUBJECTS.map(subject => (
                  <option key={subject} value={subject}>
                    {subject}
                  </option>
                ))}
              </select>
            </label>
            <label>
              出版社
              <select value={metaPublisher} onChange={e => setMetaPublisher(e.target.value)}>
                {TEXTBOOK_PUBLISHERS.map(publisher => (
                  <option key={publisher} value={publisher}>
                    {publisher}
                  </option>
                ))}
                <option value={CUSTOM_PUBLISHER}>自定义</option>
              </select>
            </label>
            {metaPublisher === CUSTOM_PUBLISHER && (
              <label>
                自定义出版社
                <input
                  value={metaPublisherCustom}
                  maxLength={64}
                  onChange={e => setMetaPublisherCustom(e.target.value)}
                  placeholder="请输入出版社"
                />
              </label>
            )}
            <label>
              版本
              <input
                value={metaEdition}
                maxLength={32}
                onChange={e => setMetaEdition(e.target.value)}
                placeholder="例如：2024版 / 上册"
              />
            </label>
            <label>
              标题（自动生成）
              <input value={generatedTitle} readOnly placeholder="选择年级、学科与出版社后自动生成" />
            </label>
            {(!metaGrade || !metaSubject || !publisherValue) && (
              <p className="learn-hint">请先完整选择年级、学科与出版社，再选择主文件。</p>
            )}
            <label>
              主文件（JSON / docx / pdf）
              <input
                type="file"
                accept=".json,.docx,.pdf"
                disabled={busy || parsing || !metaGrade || !metaSubject || !publisherValue}
                onChange={e => void pickFile(e.target.files?.[0])}
              />
            </label>
          </div>

          {job && (
            <div className="learn-job">
              <div className="learn-job-head">
                <strong>{job.fileName}</strong>
                <small>{formatBytes(job.byteSize)}</small>
              </div>
              <div className="learn-job-state">
                {JOB_STATUS_LABEL[job.status] ?? job.status}
                {parsing && ` ${job.progress}%`}
              </div>
              {parsing && (
                <div className="learn-progress">
                  <div style={{ width: `${job.progress}%` }} />
                </div>
              )}
              {job.status === "FAILED" && (
                <>
                  <p className="learn-error">{job.message || "解析失败"}</p>
                  {pendingFile && (
                    <button className="learn-secondary" onClick={retryParse}>
                      重试
                    </button>
                  )}
                </>
              )}
            </div>
          )}

          {jobs.length > 0 && (
            <ul className="learn-jobs">
              {jobs.map(item => (
                <li key={item.id}>
                  <span>
                    {item.fileName} · {formatBytes(item.byteSize)} ·{" "}
                    {JOB_STATUS_LABEL[item.status] ?? item.status}
                    {item.status === "FAILED" && item.message ? `（${item.message}）` : ""}
                  </span>
                  {item.status === "READY" && (
                    <button className="learn-link" onClick={() => void openJob(item)}>
                      查看草稿
                    </button>
                  )}
                  <button className="learn-link" onClick={() => void removeJob(item)}>
                    删除
                  </button>
                </li>
              ))}
            </ul>
          )}

          {warnings.length > 0 && (
            <ul className="learn-warn-list">
              {warnings.map(warning => (
                <li key={warning}>{warning}</li>
              ))}
            </ul>
          )}
          {stats && (
            <ul className="learn-warn-list">
              <li>
                识别结果：{stats.chapters} 章 / {stats.knowledgePoints} 个知识点 / 正文 {stats.charCount} 字
                （原始 {stats.sourceChars} 字）
              </li>
              <li>
                已跳过：目录 {stats.droppedToc} 块 · 前置页 {stats.droppedFront} 块 · 作者行{" "}
                {stats.droppedAuthors} 行 · 并入正文的伪标题 {stats.demotedToBody} 个 · 无法判定层级{" "}
                {stats.demoted} 个
              </li>
            </ul>
          )}
          <textarea
            className="learn-json"
            value={draftText}
            spellCheck={false}
            placeholder='{"textbook": {"subject": "数学", "grade": "三年级上", "title": "…"}, "chapters": [...]}'
            onChange={e => setDraftText(e.target.value)}
          />
          <div className="learn-actions">
            <button className="learn-primary" disabled={busy || !draftText.trim()} onClick={() => void submitDraft()}>
              {busy ? "处理中…" : "导入"}
            </button>
            <button className="learn-secondary" disabled={busy} onClick={() => setDraftText("")}>
              清空
            </button>
          </div>
        </Section>
      )}

      {detail && (
        <Section
          title={`${detail.title} · ${detail.chapters.length} 章`}
          defaultOpen
          storageKey="triagedeck.learn.section.textbookDetail"
          actions={props.canCurate ? (
            <div className="learn-actions">
              <button className="learn-secondary" onClick={() => void exportBook()}>
                导出 JSON
              </button>
              <button className="learn-danger" onClick={() => void removeBook()}>
                删除教材
              </button>
            </div>
          ) : undefined}
        >
          <ul className="learn-chapters">
            {detail.chapters.map(chapter => (
              <li key={chapter.id} className={chapter.parentId ? "child" : ""}>
                <span>
                  {chapter.path}
                  {chapter.pageFrom ? `（第 ${chapter.pageFrom}${chapter.pageTo && chapter.pageTo !== chapter.pageFrom ? `–${chapter.pageTo}` : ""} 页）` : ""}
                </span>
                {chapter.charCount > 0 && <small>{chapter.charCount} 字</small>}
                {chapter.knowledgePoints.length > 0 && (
                  <small>
                    知识点：
                    {chapter.knowledgePoints.map(p => (
                      <span key={p.id}>{p.name}</span>
                    ))}
                  </small>
                )}
                {(chapter.content || chapter.preview) && (
                  <p className="learn-chapter-content">{chapter.content || chapter.preview}</p>
                )}
              </li>
            ))}
          </ul>
        </Section>
      )}
    </main>
  );
}

export type { Annotation, TaskImage };
