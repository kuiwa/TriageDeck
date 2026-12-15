import { useEffect, useMemo, useState } from "react";
import {
  learnUserManager,
  LEARN_CALLBACK_PATH,
  signinWithLocaleLearn,
  signoutLearn,
} from "./userManager";
import {
  learnApi,
  currentToken,
  type Annotation,
  type Child,
  type DraftChapter,
  type Task,
  type TaskImage,
  type Textbook,
  type TextbookDraft,
  type TextbookJob,
  type TextbookDraftStats,
  type ModelOption,
  type LearnUnit,
  type StageReport,
} from "./api";
import { AnnotationCanvas } from "./components/AnnotationCanvas";
import { MarkdownView } from "./components/MarkdownView";

type View = "tasks" | "stages" | "profile" | "textbooks";

const ROLES = [
  { value: "PARENT", label: "家长" },
  { value: "TEACHER", label: "老师" },
  { value: "STUDENT", label: "学生" },
];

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

function sortGrades(values: string[]): string[] {
  const rank = (value: string) => {
    const index = GRADE_ORDER.indexOf(value);
    return index < 0 ? GRADE_ORDER.length : index;
  };
  return [...values].sort((a, b) => rank(a) - rank(b) || a.localeCompare(b, "zh"));
}

export function LearnApp() {
  const [ready, setReady] = useState(false);
  const [anonymous, setAnonymous] = useState(false);
  const [authError, setAuthError] = useState(false);
  const [actorName, setActorName] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [canCurate, setCanCurate] = useState(false);
  const [view, setView] = useState<View>("tasks");
  const [children, setChildren] = useState<Child[]>([]);
  const [activeChildId, setActiveChildId] = useState<string | null>(null);
  const [tasks, setTasks] = useState<Task[]>([]);
  const [activeTaskId, setActiveTaskId] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [models, setModels] = useState<ModelOption[]>([]);
  const [modelId, setModelId] = useState("");
  const [useModel, setUseModel] = useState<boolean>(
    () => window.localStorage.getItem("triagedeck.learn.useModel") !== "false",
  );
  const [useRedInk, setUseRedInk] = useState<boolean>(
    () => window.localStorage.getItem("triagedeck.learn.useRedInk") !== "false",
  );

  useEffect(() => {
    let active = true;
    (async () => {
      if (window.location.pathname === LEARN_CALLBACK_PATH) {
        await learnUserManager.signinRedirectCallback();
        // 处理完授权码就回到干净 URL，避免刷新时重放 code
        window.history.replaceState({}, "", "/");
      }
      const user = await learnUserManager.getUser();
      if (!user || user.expired) {
        if (active) setAnonymous(true);
        return;
      }
      if (!active) return;
      setActorName(user.profile.preferred_username || user.profile.name || user.profile.email || "");
      setReady(true);
    })().catch(() => {
      if (active) setAuthError(true);
    });
    return () => {
      active = false;
    };
  }, []);

  // 管理区显隐：后端按 Casbin 判定，前端只负责体验（ADR-0039）
  useEffect(() => {
    if (!ready) return;
    void learnApi
      .capabilities()
      .then(result => setCanCurate(result.canCurate))
      .catch(() => setCanCurate(false));
  }, [ready]);

  // 可选模型（ADR-0050 §0.4）：只存 modelId，不存任何密钥
  useEffect(() => {
    if (!ready) return;
    void learnApi
      .models()
      .then(result => {
        setModels(result.items);
        const saved = window.localStorage.getItem("triagedeck.learn.model");
        const valid = saved && result.items.some(item => item.id === saved) ? saved : "";
        setModelId(valid || result.defaultModelId || result.items[0]?.id || "");
      })
      .catch(() => {
        setModels([]);
        setModelId("");
      });
  }, [ready]);

  // 档案昵称比 Keycloak 用户名更贴近使用者，有就优先显示
  useEffect(() => {
    if (!ready) return;
    void learnApi
      .profile()
      .then(profile => setDisplayName(profile.configured ? profile.displayName : ""))
      .catch(() => undefined);
  }, [ready]);

  const refreshChildren = async () => {
    const list = await learnApi.children();
    setChildren(list);
    setActiveChildId(prev => prev ?? list[0]?.id ?? null);
    return list;
  };

  const refreshTasks = async (childId: string | null) => {
    const page = await learnApi.tasks(childId ?? undefined, 0, 50);
    const details = await Promise.all(page.items.map(item => learnApi.task(item.id)));
    setTasks(details);
  };

  useEffect(() => {
    if (!ready) return;
    void refreshChildren().catch(e => setError(String(e)));
  }, [ready]);

  useEffect(() => {
    if (!ready) return;
    void refreshTasks(activeChildId).catch(e => setError(String(e)));
  }, [ready, activeChildId]);

  const activeTask = useMemo(
    () => tasks.find(task => task.id === activeTaskId) ?? null,
    [tasks, activeTaskId],
  );

  if (authError) {
    return (
      <div className="learn-auth">
        <h1>登录失败</h1>
        <p>请返回官网重新进入学习中心，或检查账号是否已获得 learner 角色。</p>
      </div>
    );
  }
  if (anonymous) {
    return (
      <div className="learn-gate">
        <div className="learn-gate-card">
          <span className="learn-brand-mark">学</span>
          <h1>学习中心</h1>
          <p>拍照上传已批改的试卷，自动识别错题并定位到教材章节，按周汇总薄弱点。</p>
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
        </div>
      </div>
    );
  }
  if (!ready) {
    return <div className="learn-auth">正在登录…</div>;
  }

  const accountLabel = displayName || actorName || "已登录";

  return (
    <div className="learn">
      <header className="learn-header">
        <div className="learn-brand">
          <span className="learn-brand-mark">学</span>
          <span>学习中心</span>
        </div>
        <nav className="learn-nav">
          <button className={view === "tasks" ? "active" : ""} onClick={() => setView("tasks")}>
            作业与错题
          </button>
          <button className={view === "textbooks" ? "active" : ""} onClick={() => setView("textbooks")}>
            教材知识库
          </button>
          <button className={view === "stages" ? "active" : ""} onClick={() => setView("stages")}>
            阶段汇总
          </button>
          <button className={view === "profile" ? "active" : ""} onClick={() => setView("profile")}>
            我的档案
          </button>
        </nav>
        <label className="learn-model-toggle">
          <input
            type="checkbox"
            checked={useModel}
            onChange={e => {
              setUseModel(e.target.checked);
              window.localStorage.setItem("triagedeck.learn.useModel", String(e.target.checked));
            }}
          />
          <span>识别调用大模型</span>
        </label>
        <label className="learn-model-toggle">
          <input
            type="checkbox"
            checked={useRedInk}
            onChange={e => {
              setUseRedInk(e.target.checked);
              window.localStorage.setItem("triagedeck.learn.useRedInk", String(e.target.checked));
            }}
          />
          <span>红迹兜底</span>
        </label>
        {models.length > 0 && (
          <label className="learn-model-select">
            <span>模型</span>
            <select
              value={modelId}
              onChange={e => {
                setModelId(e.target.value);
                window.localStorage.setItem("triagedeck.learn.model", e.target.value);
              }}
            >
              {models.map(item => (
                <option key={item.id} value={item.id}>
                  {item.label}
                </option>
              ))}
            </select>
          </label>
        )}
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

      {view === "profile" && (
        <ProfilePanel
          children={children}
          onChanged={async () => {
            await refreshChildren();
            await refreshTasks(activeChildId);
          }}
          onError={setError}
        />
      )}

      {view === "textbooks" && <TextbookPanel canCurate={canCurate} onError={setError} />}

      {view === "stages" && (
        <StageReportPanel
          children={children}
          activeChildId={activeChildId}
          tasks={tasks}
          modelId={modelId}
          onError={setError}
        />
      )}

      {view === "tasks" && (
        <TasksPanel
          key={activeChildId ?? "no-child"}
          children={children}
          activeChildId={activeChildId}
          onSelectChild={setActiveChildId}
          modelId={modelId}
          useModel={useModel}
          useRedInk={useRedInk}
          tasks={tasks}
          activeTask={activeTask}
          onSelectTask={setActiveTaskId}
          onReload={async (childId, taskId) => {
            const targetId = taskId ?? activeTaskId;
            if (!targetId) {
              await refreshTasks(childId);
              return;
            }
            const fresh = await learnApi.task(targetId).catch(() => null);
            if (fresh) {
              setTasks(prev => {
                if (prev.some(t => t.id === fresh.id)) {
                  return prev.map(t => (t.id === fresh.id ? fresh : t));
                }
                return [fresh, ...prev];
              });
              if (taskId) {
                const page = await learnApi.tasks(childId ?? undefined, 0, 50).catch(() => null);
                if (page) {
                  setTasks(prev => {
                    const byId = new Map(prev.map(t => [t.id, t]));
                    const merged: Task[] = [];
                    for (const item of page.items) {
                      const existing = byId.get(item.id);
                      merged.push(existing ?? {
                        id: item.id, childId: item.childId, gradeId: null,
                        grade: "", subject: "", publisher: "", edition: "", title: item.title,
                        unitNo: null, unitLabel: "", examDate: null, status: item.status,
                        progress: item.progress, imageCount: item.imageCount, analysisCount: 0,
                        canReanalyze: false, deprecated: false, errorMessage: "", createdAt: item.createdAt,
                        updatedAt: item.createdAt, images: [], annotations: [],
                        hasSummary: item.hasSummary,
                      });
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
    </div>
  );
}

function ProfilePanel(props: {
  children: Child[];
  onChanged: () => Promise<void>;
  onError: (message: string) => void;
}) {
  const [displayName, setDisplayName] = useState("");
  const [role, setRole] = useState("PARENT");
  const [childName, setChildName] = useState("");
  const [gradeDraft, setGradeDraft] = useState<Record<string, { grade: string; subject: string; publisher: string; edition: string }>>({});
  const [profile, setProfile] = useState<{ displayName: string; role: string; configured: boolean } | null>(null);
  const [textbooks, setTextbooks] = useState<Textbook[]>([]);

  useEffect(() => {
    void learnApi.profile().then(p => {
      setProfile(p);
      if (p.configured) {
        setDisplayName(p.displayName);
        setRole(p.role);
      }
    }).catch(() => undefined);
  }, []);

  // 年级/学科/出版社/版本只能从知识库已有教材里选，避免写法不一致导致错题定位匹配不到（ADR-0044）
  useEffect(() => {
    void learnApi.textbooks().then(setTextbooks).catch(() => undefined);
  }, []);

  const kbGrades = sortGrades(distinctValues(textbooks.map(book => book.grade)));

  const gradeOptions = (draft: { grade: string; subject: string; publisher: string; edition: string }) => {
    const ofGrade = textbooks.filter(book => book.grade === draft.grade);
    const subjects = distinctValues(ofGrade.map(book => book.subject));
    const ofSubject = ofGrade.filter(book => book.subject === draft.subject);
    const publishers = distinctValues(ofSubject.map(book => book.publisher));
    const ofPublisher = ofSubject.filter(book => book.publisher === draft.publisher);
    const editions = distinctValues(ofPublisher.map(book => book.edition));
    return { subjects, publishers, editions };
  };

  const run = async (action: () => Promise<unknown>) => {
    try {
      await action();
      await props.onChanged();
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    }
  };

  return (
    <main className="learn-main">
      <section className="learn-card">
        <h2>我的档案</h2>
        <p className="learn-hint">
          {profile?.configured ? "可以随时修改昵称与身份。" : "首次使用请先填写昵称与身份，便于生成合适的建议。"}
        </p>
        <div className="learn-form">
          <label>
            昵称
            <input value={displayName} onChange={e => setDisplayName(e.target.value)} placeholder="例如：小明妈妈" />
          </label>
          <label>
            身份
            <select value={role} onChange={e => setRole(e.target.value)}>
              {ROLES.map(item => (
                <option key={item.value} value={item.value}>
                  {item.label}
                </option>
              ))}
            </select>
          </label>
          <button
            className="learn-primary"
            disabled={!displayName.trim()}
            onClick={() => run(() => learnApi.saveProfile(displayName.trim(), role))}
          >
            保存档案
          </button>
        </div>
      </section>

      <section className="learn-card">
        <h2>孩子与年级</h2>
        <p className="learn-hint">
          一个账号可以添加多个孩子；一个孩子可以有多个年级，但同一时刻只有一个生效。
          年级、学科、出版社、版本只能从知识库已有教材中选择（写法不一致会导致错题定位匹配不到）。
        </p>
        <div className="learn-form">
          <label>
            孩子昵称
            <input value={childName} onChange={e => setChildName(e.target.value)} placeholder="例如：小明" />
          </label>
          <button
            className="learn-primary"
            disabled={!childName.trim()}
            onClick={() =>
              run(async () => {
                await learnApi.addChild(childName.trim());
                setChildName("");
              })
            }
          >
            添加孩子
          </button>
        </div>

        <div className="learn-children">
          {props.children.map(child => {
            const draft = gradeDraft[child.id] ?? { grade: "", subject: "", publisher: "", edition: "" };
            const { subjects, publishers, editions } = gradeOptions(draft);
            const ready =
              draft.grade !== "" &&
              subjects.includes(draft.subject) &&
              publishers.includes(draft.publisher) &&
              editions.includes(draft.edition);
            return (
              <div key={child.id} className="learn-child">
                <div className="learn-child-head">
                  <strong>{child.name}</strong>
                  <button
                    className="learn-danger"
                    onClick={() => run(() => learnApi.deleteChild(child.id))}
                    title="删除孩子及其所有作业记录"
                  >
                    删除
                  </button>
                </div>
                <ul className="learn-grades">
                  {child.grades.map(grade => (
                    <li key={grade.id} className={grade.effective ? "effective" : ""}>
                      <span>
                        {grade.grade} · {grade.subject}
                        {grade.publisher ? ` · ${grade.publisher}` : ""}
                        {grade.edition ? ` · ${grade.edition}` : ""}
                      </span>
                      {grade.effective ? (
                        <em>生效中</em>
                      ) : (
                        <button onClick={() => run(() => learnApi.markEffective(child.id, grade.id))}>设为生效</button>
                      )}
                      <button className="learn-danger" onClick={() => run(() => learnApi.deleteGrade(child.id, grade.id))}>
                        删除
                      </button>
                    </li>
                  ))}
                  {child.grades.length === 0 && <li className="empty">还没有年级，先添加一个。</li>}
                </ul>
                <div className="learn-form compact">
                  <select
                    value={draft.grade}
                    disabled={kbGrades.length === 0}
                    onChange={e =>
                      setGradeDraft({
                        ...gradeDraft,
                        [child.id]: { grade: e.target.value, subject: "", publisher: "", edition: "" },
                      })
                    }
                  >
                    <option value="">年级</option>
                    {kbGrades.map(grade => (
                      <option key={grade} value={grade}>
                        {grade}
                      </option>
                    ))}
                  </select>
                  <select
                    value={draft.subject}
                    disabled={!draft.grade}
                    onChange={e =>
                      setGradeDraft({
                        ...gradeDraft,
                        [child.id]: { ...draft, subject: e.target.value, publisher: "", edition: "" },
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
                  <select
                    value={draft.publisher}
                    disabled={!subjects.includes(draft.subject)}
                    onChange={e =>
                      setGradeDraft({ ...gradeDraft, [child.id]: { ...draft, publisher: e.target.value, edition: "" } })
                    }
                  >
                    {!publishers.includes("") && <option value="">出版社</option>}
                    {publishers.map(publisher => (
                      <option key={publisher} value={publisher}>
                        {publisher || "未标注出版社"}
                      </option>
                    ))}
                  </select>
                  <select
                    value={draft.edition}
                    disabled={!publishers.includes(draft.publisher)}
                    onChange={e =>
                      setGradeDraft({ ...gradeDraft, [child.id]: { ...draft, edition: e.target.value } })
                    }
                  >
                    {!editions.includes("") && <option value="">版本</option>}
                    {editions.map(edition => (
                      <option key={edition} value={edition}>
                        {edition || "未标注版本"}
                      </option>
                    ))}
                  </select>
                  <button
                    disabled={!ready}
                    onClick={() =>
                      run(async () => {
                        await learnApi.addGrade(child.id, {
                          grade: draft.grade,
                          subject: draft.subject,
                          publisher: draft.publisher,
                          edition: draft.edition,
                          effective: child.grades.length === 0,
                        });
                        setGradeDraft({
                          ...gradeDraft,
                          [child.id]: { grade: draft.grade, subject: draft.subject, publisher: "", edition: "" },
                        });
                      })
                    }
                  >
                    添加年级
                  </button>
                </div>
                {kbGrades.length === 0 && (
                  <p className="learn-warn">知识库还没有教材，请先让管理员在「教材知识库」导入后再添加年级。</p>
                )}
              </div>
            );
          })}
          {props.children.length === 0 && <p className="empty">还没有孩子档案。</p>}
        </div>
      </section>
    </main>
  );
}

function TasksPanel(props: {
  children: Child[];
  activeChildId: string | null;
  onSelectChild: (id: string | null) => void;
  modelId: string;
  useModel: boolean;
  useRedInk: boolean;
  tasks: Task[];
  activeTask: Task | null;
  onSelectTask: (id: string | null) => void;
  onReload: (childId: string | null, taskId?: string) => Promise<void>;
  onError: (message: string) => void;
}) {
  const [title, setTitle] = useState("");
  const [taskFilter, setTaskFilter] = useState("");
  const [showWrongBook, setShowWrongBook] = useState(false);
  const [uploadPercent, setUploadPercent] = useState<number | null>(null);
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
  const [showStats, setShowStats] = useState<boolean>(
    () => window.localStorage.getItem("triagedeck.learn.showStats") !== "false",
  );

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

  useEffect(() => {
    setUnitChoice("");
    setCustomUnit("");
    if (!chosenGrade) {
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
  }, [chosenGrade?.id]);

  const run = async (action: () => Promise<unknown>, taskId?: string) => {
    try {
      await action();
      await props.onReload(props.activeChildId, taskId);
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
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
    setMetaGradeId(task.gradeId ?? child?.grades.find(g => g.effective)?.id ?? "");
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
    setShowWrongBook(false);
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

  useEffect(() => {
    const task = props.activeTask;
    if (!task || (task.status !== "ANALYZING" && task.status !== "PENDING")) return;
    const timer = window.setInterval(() => {
      void props.onReload(props.activeChildId);
    }, 2000);
    return () => window.clearInterval(timer);
  }, [props.activeTask?.status, props.activeTask?.id, props.activeChildId]);

  const upload = async (files: FileList | null) => {
    if (!files || !props.activeTask) return;
    const token = await currentToken();
    setUploadPercent(0);
    const hints: string[] = [];
    try {
      for (const file of Array.from(files)) {
        const hint = await checkImageSize(file);
        if (hint) hints.push(hint);
        await learnApi.uploadImage(props.activeTask.id, file, setUploadPercent, token);
      }
      setUploadHint(hints.join("；"));
      await props.onReload(props.activeChildId);
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    } finally {
      setUploadPercent(null);
    }
  };

  const stats = props.activeTask?.stats ?? null;
  const keyword = taskFilter.trim().toLowerCase();
  const filteredTasks = [...props.tasks]
    .sort((a, b) => Number(a.deprecated) - Number(b.deprecated))
    .filter(task => {
      if (!keyword) return true;
      const haystack = [
        task.title,
        task.examDate ?? "",
        task.unitLabel,
        task.unitNo !== null ? `单元 ${task.unitNo}` : "",
        STATUS_LABEL[task.status] ?? task.status,
        task.deprecated ? "已废弃" : "",
      ].join(" ").toLowerCase();
      return haystack.includes(keyword);
    });
  const imageOrdinal = (imageId: string) =>
    props.activeTask?.images.find(item => item.id === imageId)?.ordinal ?? 0;
  const wrongBook = (props.activeTask?.annotations ?? [])
    .filter(annotation => annotation.status === "WRONG")
    .sort((a, b) =>
      imageOrdinal(a.imageId) - imageOrdinal(b.imageId) || a.y - b.y || a.x - b.x);

  return (
    <main className="learn-main">
      <section className="learn-card">
        <h2>选择孩子</h2>
        <div className="learn-chips">
          {props.children.map(c => (
            <button
              key={c.id}
              className={c.id === props.activeChildId ? "chip active" : "chip"}
              onClick={() => props.onSelectChild(c.id)}
            >
              {c.name}
              {c.grades.find(g => g.effective) ? ` · ${c.grades.find(g => g.effective)!.grade}` : ""}
            </button>
          ))}
          {props.children.length === 0 && <span className="empty">先在「我的档案」里添加孩子。</span>}
        </div>
        {child && !effectiveGrade && <p className="learn-warn">该孩子还没有生效年级，请先在「我的档案」里设置。</p>}
      </section>

      <section className="learn-card">
        <h2>新建作业任务</h2>
        <p className="learn-hint">年级、学科、出版社、版本从孩子档案里选择，单元必须选；选择后错题会优先按该单元定位。</p>
        <div className="learn-form">
          <label>
            年级
            <select
              value={pickGrade}
              onChange={e => {
                const nextGrade = e.target.value;
                const nextSubjects = distinctValues(
                  allGrades.filter(g => g.grade === nextGrade).map(g => g.subject),
                );
                const nextSubject = nextSubjects.includes(pickSubject) ? pickSubject : (nextSubjects[0] ?? "");
                const nextPublishers = distinctValues(
                  allGrades.filter(g => g.grade === nextGrade && g.subject === nextSubject).map(g => g.publisher),
                );
                const nextPublisher = nextPublishers.includes(pickPublisher) ? pickPublisher : (nextPublishers[0] ?? "");
                const nextEditions = distinctValues(
                  allGrades
                    .filter(g => g.grade === nextGrade && g.subject === nextSubject && g.publisher === nextPublisher)
                    .map(g => g.edition),
                );
                const nextEdition = nextEditions.includes(pickEdition) ? pickEdition : (nextEditions[0] ?? "");
                setPickGrade(nextGrade);
                setPickSubject(nextSubject);
                setPickPublisher(nextPublisher);
                setPickEdition(nextEdition);
              }}
            >
              {gradeValues.map(value => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </select>
          </label>
          <label>
            学科
            <select
              value={pickSubject}
              disabled={!gradeValues.includes(pickGrade)}
              onChange={e => {
                const nextSubject = e.target.value;
                const nextPublishers = distinctValues(
                  allGrades.filter(g => g.grade === pickGrade && g.subject === nextSubject).map(g => g.publisher),
                );
                const nextPublisher = nextPublishers.includes(pickPublisher) ? pickPublisher : (nextPublishers[0] ?? "");
                const nextEditions = distinctValues(
                  allGrades
                    .filter(g => g.grade === pickGrade && g.subject === nextSubject && g.publisher === nextPublisher)
                    .map(g => g.edition),
                );
                setPickSubject(nextSubject);
                setPickPublisher(nextPublisher);
                setPickEdition(nextEditions[0] ?? "");
              }}
            >
              {subjectValues.map(value => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </select>
          </label>
          <label>
            出版社
            <select
              value={pickPublisher}
              disabled={!subjectValues.includes(pickSubject)}
              onChange={e => {
                const nextPublisher = e.target.value;
                const nextEditions = distinctValues(
                  allGrades
                    .filter(g => g.grade === pickGrade && g.subject === pickSubject && g.publisher === nextPublisher)
                    .map(g => g.edition),
                );
                setPickPublisher(nextPublisher);
                setPickEdition(nextEditions[0] ?? "");
              }}
            >
              {publisherValues.map(value => (
                <option key={value} value={value}>
                  {value || "未标注出版社"}
                </option>
              ))}
            </select>
          </label>
          <label>
            版本
            <select
              value={pickEdition}
              disabled={!publisherValues.includes(pickPublisher)}
              onChange={e => setPickEdition(e.target.value)}
            >
              {editionValues.map(value => (
                <option key={value} value={value}>
                  {value || "未标注版本"}
                </option>
              ))}
            </select>
          </label>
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
              <option value="unknown">未知（试卷没写）</option>
            </select>
          </label>
          {unitChoice === "custom" && (
            <label>
              自定义单元/范围
              <input
                value={customUnit}
                maxLength={32}
                onChange={e => setCustomUnit(e.target.value)}
                placeholder="例如：期中复习 或 专题三"
              />
            </label>
          )}
          <label>
            做题日期
            <input type="date" value={examDate} max={todayText} onChange={e => setExamDate(e.target.value)} />
          </label>
          <label>
            任务名称
            <input value={title} onChange={e => setTitle(e.target.value)} placeholder="例如：第三单元测验" />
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
        {child && !effectiveGrade && <p className="learn-warn">该孩子还没有生效年级，请先在「我的档案」里设置。</p>}
      </section>

      <div className="learn-split">
        <section className="learn-card learn-list">
          <h2>历史作业</h2>
          <input
            className="learn-task-filter"
            value={taskFilter}
            onChange={e => setTaskFilter(e.target.value)}
            placeholder="按关键字过滤历史作业"
          />
          <ul>
            {filteredTasks.map(task => (
              <li
                key={task.id}
                className={`${task.id === props.activeTask?.id ? "active " : ""}${task.deprecated ? "deprecated" : ""}`}
                onClick={() => props.onSelectTask(task.id)}
              >
                <div className="learn-task-line">
                  <strong>{task.title}</strong>
                  <span className="learn-task-tags">
                    {task.deprecated && <span className="learn-deprecated-tag">已废弃</span>}
                    <span className={`learn-status status-${task.status.toLowerCase()}`}>
                      {STATUS_LABEL[task.status] ?? task.status}
                    </span>
                  </span>
                </div>
                <small>
                  做题日期：{task.examDate ?? "未设置"} · {new Date(task.createdAt).toLocaleString()} · {task.imageCount} 张图 · {task.annotations.length} 处标注
                </small>
                {task.status === "ANALYZING" && (
                  <div className="learn-progress">
                    <div style={{ width: `${task.progress}%` }} />
                  </div>
                )}
              </li>
            ))}
            {props.tasks.length === 0 && <li className="empty">还没有作业记录。</li>}
            {props.tasks.length > 0 && filteredTasks.length === 0 && <li className="empty">没有匹配的作业。</li>}
          </ul>
        </section>

        <section className="learn-card learn-detail">
          {!props.activeTask && <p className="empty">从左侧选择一次作业，或先创建任务。</p>}
          {props.activeTask && (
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
                <button className="learn-link-button" onClick={openMetaEditor}>
                  编辑信息
                </button>
                <button
                  className="learn-link-button"
                  title="按当前教材与单元重新关联未挂章节的错题"
                  onClick={() =>
                    void run(() => learnApi.reassociateTask(props.activeTask!.id), props.activeTask!.id)
                  }
                >
                  重新关联教材
                </button>
                <button
                  className="learn-link-button"
                  onClick={() =>
                    void run(
                      () => learnApi.deprecateTask(props.activeTask!.id, !props.activeTask!.deprecated),
                      props.activeTask!.id,
                    )
                  }
                >
                  {props.activeTask.deprecated ? "恢复任务" : "废弃任务"}
                </button>
                <button
                  className="learn-link-button"
                  onClick={() => setShowWrongBook(prev => !prev)}
                >
                  {showWrongBook ? "收起错题集" : "错题集"}
                </button>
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
                          props.useModel,
                          props.useRedInk,
                        ),
                      )
                    }
                  >
                    {props.activeTask.analysisCount === 0 ? "识别错题" : "重新识别"}
                  </button>
                  <button
                    className="learn-primary"
                    disabled={
                      props.activeTask.hasSummary ||
                      props.activeTask.status === "ANALYZING" ||
                      (props.activeTask.status !== "ANALYZED" && props.activeTask.status !== "SUMMARIZED")
                    }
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
                          props.onError(e instanceof Error ? e.message : String(e));
                        }
                      })()
                    }
                  >
                    复制任务
                  </button>
                  <label className="learn-upload">
                    上传图片
                    <input type="file" accept="image/jpeg,image/png,image/webp" multiple onChange={e => void upload(e.target.files)} />
                  </label>
                </div>
              </div>
              <div className="learn-task-meta">
                <span>学科：{props.activeTask.subject || "未设置"}</span>
                <span>年级：{props.activeTask.grade || "未设置"}</span>
                <span>
                  教材：{props.activeTask.publisher || "未设置"} {props.activeTask.edition}
                </span>
                <span>
                  单元：
                  {props.activeTask.unitNo !== null
                    ? `单元 ${props.activeTask.unitNo}`
                    : props.activeTask.unitLabel || "未知"}
                </span>
                <span>做题日期：{props.activeTask.examDate ?? "未设置"}</span>
              </div>
              {editingMeta && (
                <div className="learn-meta-editor">
                  <label>
                    教材/学科
                    <select value={metaGradeId} onChange={e => {
                      setMetaGradeId(e.target.value);
                      setMetaUnitChoice("");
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
                    做题日期
                    <input
                      type="date"
                      value={metaExamDate}
                      onChange={e => setMetaExamDate(e.target.value)}
                    />
                  </label>
                  <div className="learn-meta-actions">
                    <button
                      className="learn-primary"
                      disabled={!metaGradeId
                        || (metaUnitChoice === "custom" && !metaCustomUnit.trim())}
                      onClick={() => void saveMeta()}
                    >
                      保存信息
                    </button>
                    <button className="learn-secondary" onClick={() => setEditingMeta(false)}>
                      取消
                    </button>
                  </div>
                </div>
              )}
              {(props.activeTask.status === "ANALYZING" || props.activeTask.status === "PENDING") && (
                <div className="learn-analysis-progress">
                  <span>
                    {props.activeTask.status === "ANALYZING" ? "识别中" : "排队中"} {props.activeTask.progress}%
                  </span>
                  <div className="learn-progress">
                    <div style={{ width: `${Math.max(2, props.activeTask.progress)}%` }} />
                  </div>
                </div>
              )}
              {props.activeTask.errorMessage && <p className="learn-warn">{props.activeTask.errorMessage}</p>}
              <p className="learn-hint">建议每页单独拍照，一页一张；长边至少 1200px。一张图片包含多页可能导致识别率降低；识别后可继续追加图片。</p>
              {stats && (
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
                    <div className="learn-stats-grid">
                      <span>TP {stats.tp}</span>
                      <span>FN {stats.fn}</span>
                      <span>FP {stats.fp}</span>
                      <span>Total {stats.total}</span>
                      <span>Recall {Math.round(stats.recall * 100)}%</span>
                      <span>Precision {Math.round(stats.precision * 100)}%</span>
                      <span>Accuracy {Math.round(stats.accuracy * 100)}%</span>
                    </div>
                  )}
                </div>
              )}
              {uploadPercent !== null && (
                <div className="learn-progress">
                  <div style={{ width: `${uploadPercent}%` }} />
                </div>
              )}
              {uploadHint && <p className="learn-warn">{uploadHint}</p>}
              <AnnotationCanvas
                task={props.activeTask}
                modelId={props.modelId}
                useModel={props.useModel}
                useRedInk={props.useRedInk}
                onChanged={() => props.onReload(props.activeChildId)}
                onError={props.onError}
              />
              {summary && summary.taskId === props.activeTask.id && (
                <div className="learn-summary">
                  <h3>总结</h3>
                  <MarkdownView text={summary.content} />
                </div>
              )}
              {showWrongBook && (
                <section className="wrong-book">
                  <div className="wrong-book-toolbar no-print">
                    <h3>错题集</h3>
                    <button className="learn-primary" onClick={() => window.print()}>
                      打印错题集
                    </button>
                  </div>
                  <div className="wrong-book-header">
                    <h2>{props.activeTask.title} · 错题集</h2>
                    <p>
                      学科：{props.activeTask.subject || "未设置"} · 年级：{props.activeTask.grade || "未设置"}
                      {" · "}做题日期：{props.activeTask.examDate ?? "未设置"} · 共 {wrongBook.length} 题
                    </p>
                  </div>
                  {wrongBook.length === 0 ? (
                    <p className="empty">还没有标记为错题的题目。</p>
                  ) : (
                    <ol className="wrong-book-list">
                      {wrongBook.map((annotation, index) => (
                        <li key={annotation.id}>
                          <div className="wrong-book-question">
                            <strong>第 {index + 1} 题</strong>
                            {annotation.questionType && <span>{annotation.questionType}</span>}
                            {annotation.chapterPath && <span>{annotation.chapterPath}</span>}
                          </div>
                          <p className="wrong-book-stem">{annotation.stem || annotation.label}</p>
                          <div className="wrong-book-space" aria-hidden="true" />
                        </li>
                      ))}
                    </ol>
                  )}
                </section>
              )}
            </>
          )}
        </section>
      </div>

    </main>
  );
}

/** 阶段汇总独立标签页（ADR-0058 #96 / ADR-0061 #99 #100）。 */
function StageReportPanel(props: {
  children: Child[];
  activeChildId: string | null;
  tasks: Task[];
  modelId: string;
  onError: (message: string) => void;
}) {
  const [stageFrom, setStageFrom] = useState("");
  const [stageTo, setStageTo] = useState("");
  const [selected, setSelected] = useState<string[]>([]);
  const [reports, setReports] = useState<StageReport[]>([]);
  const [activeReport, setActiveReport] = useState<StageReport | null>(null);
  const [generating, setGenerating] = useState(false);
  const child = props.children.find(c => c.id === props.activeChildId) ?? null;

  useEffect(() => {
    if (!child) {
      setReports([]);
      setActiveReport(null);
      return;
    }
    let active = true;
    void learnApi
      .stageReports(child.id, 0, 50)
      .then(page => {
        if (!active) return;
        setReports(page.items);
        setActiveReport(prev => {
          if (prev && page.items.some(item => item.id === prev.id)) return prev;
          return page.items[0] ?? null;
        });
      })
      .catch(e => props.onError(e instanceof Error ? e.message : String(e)));
    return () => {
      active = false;
    };
  }, [child?.id]);

  const canGenerate = !!child && (selected.length > 0 || (!!stageFrom && !!stageTo));

  const generate = async () => {
    if (!child || !canGenerate || generating) return;
    setGenerating(true);
    try {
      const report = await learnApi.createStageReport(
        {
          childId: child.id,
          from: stageFrom || undefined,
          to: stageTo || undefined,
          taskIds: selected,
        },
        props.modelId,
      );
      setActiveReport(report);
      setReports(prev => [report, ...prev.filter(item => item.id !== report.id)]);
    } catch (e) {
      props.onError(e instanceof Error ? e.message : String(e));
    } finally {
      setGenerating(false);
    }
  };

  return (
    <main className="learn-main">
      <section className="learn-card">
        <h2>阶段汇总</h2>
        <p className="learn-hint">选择时间窗口（或勾选下面的作业），汇总这段时间的进步与重复错误。</p>
        <div className="learn-form">
          <label>
            从
            <input type="date" value={stageFrom} onChange={e => setStageFrom(e.target.value)} />
          </label>
          <label>
            到
            <input type="date" value={stageTo} onChange={e => setStageTo(e.target.value)} />
          </label>
          <button
            className="learn-primary"
            disabled={!canGenerate || generating}
            onClick={() => void generate()}
          >
            {generating ? "生成中…" : "生成阶段汇总"}
          </button>
        </div>
        <ul className="learn-selectable">
          {props.tasks
            .filter(t => !t.deprecated && (t.status === "ANALYZED" || t.status === "SUMMARIZED"))
            .map(t => (
              <li key={t.id}>
                <label>
                  <input
                    type="checkbox"
                    checked={selected.includes(t.id)}
                    onChange={e =>
                      setSelected(prev => (e.target.checked ? [...prev, t.id] : prev.filter(id => id !== t.id)))
                    }
                  />
                  {t.title}（{t.examDate ?? new Date(t.createdAt).toLocaleDateString()}）
                </label>
              </li>
            ))}
        </ul>
      </section>

      <div className="learn-split">
        <section className="learn-card learn-list">
          <h2>历史阶段汇总</h2>
          <ul>
            {reports.map(report => (
              <li
                key={report.id}
                className={activeReport?.id === report.id ? "active" : ""}
                onClick={() => setActiveReport(report)}
              >
                <div className="learn-task-line">
                  <strong>{report.from} ~ {report.to}</strong>
                  <span className="learn-status">{report.taskCount} 次作业</span>
                </div>
                <small>
                  {report.tasks?.length
                    ? report.tasks.map(t => t.title).join("、")
                    : `${report.taskCount} 个任务`}
                </small>
                <small>{new Date(report.createdAt).toLocaleString()}</small>
              </li>
            ))}
            {reports.length === 0 && <li className="empty">还没有阶段汇总记录。</li>}
          </ul>
        </section>

        <section className="learn-card learn-detail">
          {!activeReport && <p className="empty">生成或选择一条阶段汇总查看结果。</p>}
          {activeReport && (
            <>
              <div className="stage-report-meta">
                <span>时间窗口：{activeReport.from} ~ {activeReport.to}</span>
                <span>
                  包含作业（{activeReport.taskCount}）：
                  {activeReport.tasks?.length
                    ? activeReport.tasks
                        .map(t => `${t.title}${t.examDate ? `（${t.examDate}）` : ""}`)
                        .join("、")
                    : `${activeReport.taskCount} 个任务`}
                </span>
                <span>生成时间：{new Date(activeReport.createdAt).toLocaleString()}</span>
              </div>
              <MarkdownView text={activeReport.content} />
            </>
          )}
        </section>
      </div>
    </main>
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

const JOB_STATUS_LABEL: Record<string, string> = {
  PENDING: "排队中",
  PARSING: "解析中",
  READY: "草稿就绪",
  FAILED: "解析失败",
};

function formatBytes(bytes: number): string {
  return `${(bytes / (1024 * 1024)).toFixed(1)}MB`;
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
  const [referenceFile, setReferenceFile] = useState<File | null>(null);
  const [referenceText, setReferenceText] = useState("");

  const reload = () =>
    learnApi.textbooks().then(setTextbooks).catch(e => props.onError(String(e)));

  const reloadJobs = () =>
    learnApi.textbookJobs(5).then(setJobs).catch(() => undefined);

  useEffect(() => {
    void reload();
    void reloadJobs();
  }, []);

  // 后台解析：PENDING/PARSING 时轮询，READY 自动填入草稿，FAILED 保留原因（ADR-0041）
  useEffect(() => {
    if (!job || (job.status !== "PENDING" && job.status !== "PARSING")) return;
    const currentStatus = job.status;
    const timer = window.setInterval(() => {
      void learnApi
        .textbookJob(job.id)
        .then(next => {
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
            if (next.referenceName) {
              void learnApi
                .textbookJobReference(next.id)
                .then(setReferenceText)
                .catch(() => undefined);
            }
          }
        })
        .catch(e => {
          props.onError(e instanceof Error ? e.message : String(e));
          setJob(null);
        });
    }, 1500);
    return () => window.clearInterval(timer);
  }, [job?.id, job?.status]);

  const fail = (e: unknown) => props.onError(e instanceof Error ? e.message : String(e));

  const startParse = async (file: File) => {
    if (!/\.(json|docx|pdf)$/i.test(file.name)) {
      props.onError("主文件只支持 .json / .docx / .pdf；Markdown 请放在「校对参考」里");
      return;
    }
    if (referenceFile && !referenceFile.name.toLowerCase().endsWith(".md")) {
      props.onError("校对参考只支持 .md");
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
      setReferenceText("");
      const created = await learnApi.createTextbookJob(file, referenceFile);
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
      setReferenceText("");
      if (detail.referenceName) {
        void learnApi.textbookJobReference(detail.id).then(setReferenceText).catch(() => undefined);
      }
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
    try {
      setBusy(true);
      const payload = parseDraft(draftText);
      const saved = await learnApi.importTextbook(payload);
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
    if (!detail || !window.confirm(`确定删除《${detail.title}》？已有任务与标注不受影响。`)) return;
    try {
      await learnApi.deleteTextbook(detail.id);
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
        <h2>教材知识库</h2>
        <p className="learn-hint">
          仓库自带的是自编示例教材；真实教材由管理员导入已获授权的内容。错题定位会在这些章节与知识点里检索。
        </p>
        <ul className="learn-textbooks">
          {textbooks.map(book => (
            <li key={book.id}>
              <button onClick={() => void learnApi.textbook(book.id).then(setDetail).catch(fail)}>
                <strong>{book.title}</strong>
                <span>
                  {book.subject} · {book.grade} · {book.publisher || "未标注出版社"}
                </span>
                <small>
                  {book.chapterCount} 章 / {book.knowledgePointCount} 个知识点 / {book.chunkCount} 条切片 ·{" "}
                  {book.source === "BUILTIN" ? "内置示例" : "已导入"}
                </small>
              </button>
            </li>
          ))}
          {textbooks.length === 0 && <li className="empty">还没有教材。</li>}
        </ul>
      </section>

      {props.canCurate && (
        <section className="learn-card">
          <h2>导入 / 更新教材</h2>
          <p className="learn-hint">
            主文件用 MinerU 导出的 JSON（或 .docx / .pdf，≤{MAX_DOCUMENT_MB}MB）：会先建解析任务，
            进度可在下方查看，解析完成后再确认导入。JSON / docx / pdf 都是确定性规则解析，不调用大模型，
            所以几秒内完成；只有扫描版 PDF（没有文字层）会用视觉模型逐页 OCR，约数秒一页。
            可选上传 MinerU 导出的 .md 作为「校对参考」：只用于预览与标题集合比对，不参与入库。
            学科与年级必须与孩子在「我的档案」里的年级写法完全一致，否则错题定位匹配不到。
          </p>
          <div className="learn-form">
            <label>
              主文件（JSON / docx / pdf）
              <input
                type="file"
                accept=".json,.docx,.pdf"
                disabled={busy || parsing}
                onChange={e => void pickFile(e.target.files?.[0])}
              />
            </label>
            <label>
              校对参考（可选 .md）
              <input
                type="file"
                accept=".md"
                disabled={busy || parsing}
                onChange={e => setReferenceFile(e.target.files?.[0] ?? null)}
              />
            </label>
          </div>

          {job && (
            <div className="learn-job">
              <div className="learn-job-head">
                <strong>{job.fileName}</strong>
                <small>
                  {formatBytes(job.byteSize)}
                  {job.referenceName ? ` · 参考 ${job.referenceName}` : ""}
                </small>
              </div>
              <div className="learn-job-state">
                {JOB_STATUS_LABEL[job.status] ?? job.status}
                {parsing && ` ${job.progress}%`}
              </div>
              {job.status === "READY" && !job.referenceName && (
                <p className="learn-hint">
                  本次未上传校对参考（.md）；如需核对 JSON 与 MD 是否同源，请重传主文件并同时选择 .md。
                </p>
              )}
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
          {referenceText && (
            <details className="learn-reference">
              <summary>校对参考 Markdown（仅预览前 2 万字）</summary>
              <button
                className="learn-link"
                onClick={() => downloadText(job?.referenceName || "reference.md", referenceText)}
              >
                下载 .md
              </button>
              <MarkdownView text={referenceText.slice(0, 20000)} />
            </details>
          )}
          <textarea
            className="learn-json"
            value={draftText}
            spellCheck={false}
            placeholder='{"textbook": {"subject": "数学", "grade": "三年级", "title": "…"}, "chapters": [...]}'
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
        </section>
      )}

      {detail && (
        <section className="learn-card">
          <div className="learn-detail-head">
            <h2>
              {detail.title} · {detail.chapters.length} 章
            </h2>
            {props.canCurate && (
              <div className="learn-actions">
                <button className="learn-secondary" onClick={() => void exportBook()}>
                  导出 JSON
                </button>
                {detail.source !== "BUILTIN" && (
                  <button className="learn-danger" onClick={() => void removeBook()}>
                    删除教材
                  </button>
                )}
              </div>
            )}
          </div>
          <ul className="learn-chapters">
            {detail.chapters.map(chapter => (
              <li key={chapter.id} className={chapter.parentId ? "child" : ""}>
                <span>
                  {chapter.path}
                  {chapter.pageFrom ? `（第 ${chapter.pageFrom}${chapter.pageTo && chapter.pageTo !== chapter.pageFrom ? `–${chapter.pageTo}` : ""} 页）` : ""}
                </span>
                {chapter.charCount > 0 && (
                  <small>
                    {chapter.charCount} 字{chapter.preview ? ` · ${chapter.preview}` : ""}
                  </small>
                )}
                {chapter.knowledgePoints.length > 0 && (
                  <small>知识点：{chapter.knowledgePoints.map(p => p.name).join("、")}</small>
                )}
              </li>
            ))}
          </ul>
        </section>
      )}
    </main>
  );
}

export type { Annotation, TaskImage };
