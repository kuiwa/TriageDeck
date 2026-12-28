import { learnUserManager, recoverLearnSession } from "./userManager";
import { ApiRequestError } from "../shared/api/apiError";

/**
 * 错题整理的接口封装。
 *
 * 认证复用控制台的 `triagedeck-spa` OIDC 客户端（同一 realm），但用 learn 自己的
 * UserManager 与回调地址（`/learn/callback`），见 `userManager.ts`。
 * 401 时用 refresh token 续期后重试一次，避免用户停在页面上被 token 过期打断。
 */

/**
 * 错题整理错误文案（ADR-0122）：优先展示后端返回的 serverMessage（具体原因），
 * 没有时退回错误码/异常文本，避免界面只显示 VALIDATION_FAILED 这类代码。
 */
export function learnErrorMessage(error: unknown): string {
  if (error instanceof ApiRequestError) {
    const serverMessage = error.serverMessage?.trim();
    if (serverMessage) return serverMessage;
    return error.message;
  }
  if (error instanceof Error) return error.message;
  return String(error);
}

let inflightRenewal: Promise<string | null> | null = null;

/** 并发请求共享同一次续期，避免多路 401 触发多次 signinSilent。 */
function renew(): Promise<string | null> {
  inflightRenewal ??= learnUserManager
    .signinSilent()
    .then(user => user?.access_token ?? null)
    .catch(() => null)
    .finally(() => {
      inflightRenewal = null;
    });
  return inflightRenewal;
}

async function accessToken(): Promise<string> {
  const user = await learnUserManager.getUser();
  if (user?.access_token && (!user.expires_at || user.expires_at - Date.now() / 1000 > 30)) {
    return user.access_token;
  }
  const renewed = await renew();
  if (!renewed) {
    // refresh token 失效（空闲超时/在别处登出）：自动重新登录一次，而不是停在报错页（ADR-0120）
    void recoverLearnSession().catch(() => undefined);
    throw new ApiRequestError("UNAUTHORIZED");
  }
  return renewed;
}

async function learnFetch(path: string, init: RequestInit = {}, retry = true): Promise<Response> {
  const token = await accessToken();
  const headers = new Headers(init.headers);
  headers.set("Authorization", `Bearer ${token}`);
  const response = await fetch(path, { ...init, headers });
  if (response.status === 401 && retry) {
    const renewed = await renew();
    if (renewed) {
      const retryHeaders = new Headers(init.headers);
      retryHeaders.set("Authorization", `Bearer ${renewed}`);
      return fetch(path, { ...init, headers: retryHeaders });
    }
    void recoverLearnSession().catch(() => undefined);
  }
  return response;
}

async function json<T>(response: Response, fallbackCode: string): Promise<T> {
  if (!response.ok) {
    // 413 由 nginx 直接返回 HTML 错误页，读不到契约 envelope，这里给出可读文案
    if (response.status === 413) {
      throw new ApiRequestError("PAYLOAD_TOO_LARGE", "文件过大，请压缩或拆分后重试");
    }
    let code = fallbackCode;
    let message = "";
    try {
      const body = (await response.json()) as { code?: string; message?: string };
      code = body.code || fallbackCode;
      message = body.message || "";
    } catch {
      // 非 JSON 错误体：保留 fallback code
    }
    throw new ApiRequestError(code, message);
  }
  return response.json() as Promise<T>;
}

function jsonInit(method: string, body: unknown): RequestInit {
  return {
    method,
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  };
}

export interface Profile {
  userId: string;
  displayName: string;
  role: string;
  configured: boolean;
}

export interface Grade {
  id: string;
  grade: string;
  subject: string;
  publisher: string;
  edition: string;
  effective: boolean;
  textbookMissing?: boolean;
}

export interface LinkedChild {
  childId: string;
  childName: string;
  gradeId: string;
  grade: string;
  subject: string;
  publisher: string;
  edition: string;
}

export interface Child {
  id: string;
  name: string;
  createdAt: string;
  grades: Grade[];
}

export interface KnowledgePoint {
  id: string;
  code: string;
  name: string;
  description: string;
}

export interface Chapter {
  id: string;
  parentId: string | null;
  ordinal: number;
  title: string;
  path: string;
  /** 本章切片总字数（ADR-0045 §4）：用来确认正文确实入库。 */
  charCount: number;
  /** 首个切片的前 120 字。 */
  preview: string;
  /** 本章完整正文（ADR-0076）。 */
  content: string;
  pageFrom: number | null;
  pageTo: number | null;
  knowledgePoints: KnowledgePoint[];
}

export interface Textbook {
  id: string;
  subject: string;
  grade: string;
  publisher: string;
  edition: string;
  title: string;
  source: string;
  chapterCount: number;
  knowledgePointCount: number;
  chunkCount: number;
}

export interface TextbookOption {
  id: string;
  subject: string;
  grade: string;
  publisher: string;
  edition: string;
  title: string;
}

export interface TextbookDetail {
  id: string;
  subject: string;
  grade: string;
  publisher: string;
  edition: string;
  title: string;
  source: string;
  chapters: Chapter[];
}

/** 教材导入草稿：解析 docx/pdf 或导出得到，结构可直接回传导入接口。 */
export interface TextbookDraft {
  textbook: {
    subject: string;
    grade: string;
    publisher: string;
    edition: string;
    title: string;
  };
  chapters: DraftChapter[];
  warnings: string[];
  stats?: TextbookDraftStats | null;
}

export interface TextbookDraftStats {
  chapters: number;
  knowledgePoints: number;
  charCount: number;
  sourceChars: number;
  droppedToc: number;
  droppedFront: number;
  droppedAuthors: number;
  demoted: number;
  demotedToBody: number;
}

export interface DraftChapter {
  title: string;
  code?: string;
  description?: string;
  content?: string;
  children?: DraftChapter[];
  knowledgePoints?: { code: string; name: string; description?: string }[];
  pageFrom?: number | null;
  pageTo?: number | null;
}

export interface LearnCapabilities {
  canCurate: boolean;
  canConfigure: boolean;
}

export interface PromptPreset {
  id: string;
  name: string;
  content: string;
}

export interface LearnSettings {
  ocrRetries: number;
  /** 当前生效的识别补充提示词（ADR-0101/ADR-0118，仅追加到视觉模型错题判定）。 */
  recognizePromptExtra: string;
  /** 当前生效的提示词预设 id（ADR-0118）。 */
  recognizePromptActiveId: string;
  /** 多条可选提示词预设（ADR-0118）。 */
  recognizePromptPresets: PromptPreset[];
}

/** 教材解析任务（ADR-0041）：大文件在后台解析，前端轮询进度。 */
export type TextbookJobStatus = "PENDING" | "PARSING" | "READY" | "FAILED";

export interface TextbookJob {
  id: string;
  fileName: string;
  byteSize: number;
  status: TextbookJobStatus;
  progress: number;
  message: string;
  /** 非空表示本次还上传了校对参考 Markdown。 */
  referenceName: string;
  createdAt: string;
  updatedAt: string;
}

export interface TextbookJobDetail extends TextbookJob {
  draft: TextbookDraft | null;
}

export interface TaskImage {
  id: string;
  ordinal: number;
  fileName: string;
  contentType: string;
  byteSize: number;
  analyzed: boolean;
}

export type TaskStatus = "PENDING" | "ANALYZING" | "ANALYZED" | "SUMMARIZED" | "FAILED";

export interface Annotation {
  id: string;
  imageId: string;
  x: number;
  y: number;
  w: number;
  h: number;
  label: string;
  errorType: string;
  questionType: string;
  status: "WRONG" | "CORRECT" | "UNSURE" | "DELETED";
  stem: string;
  chapterId: string | null;
  chapterPath: string | null;
  knowledgePointId: string | null;
  knowledgePointName: string | null;
  confidence: number;
  source: "MODEL" | "MANUAL";
  autoStatus?: "WRONG" | "CORRECT" | null;
  /** 完整题目原文（OCR 题块，含选项；ADR-0062） */
  questionText?: string;
  /** 题目修改版本（ADR-0074 #142） */
  editedQuestionText?: string;
  /** 当前生效版本：ORIGINAL / EDITED */
  activeVersion?: "ORIGINAL" | "EDITED";
  /** 被合并到的主题目 id；非空表示该题已并入其他题 */
  mergedInto?: string | null;
  /** 题集自定义排序 */
  sortOrder?: number | null;
  /** 标记框是否被手动调整过（ADR-0078 #149） */
  boxEdited?: boolean;
}

export interface BoxRecognizeItem {
  annotationId: string;
  success: boolean;
  questionText: string;
  message: string;
}

export interface BoxRecognizeView {
  items: BoxRecognizeItem[];
}

export interface Task {
  id: string;
  childId: string;
  gradeId: string | null;
  grade: string;
  subject: string;
  publisher: string;
  edition: string;
  title: string;
  unitNo: number | null;
  unitLabel: string;
  examDate: string | null;
  status: TaskStatus;
  progress: number;
  imageCount: number;
  analysisCount: number;
  canReanalyze: boolean;
  deprecated: boolean;
  errorMessage: string;
  /** 任务备注（ADR-0113）。 */
  note: string;
  /** 识别时实际使用的提示词快照（ADR-0119），未识别为空串。 */
  recognizePromptUsed: string;
  createdAt: string;
  updatedAt: string;
  images: TaskImage[];
  annotations: Annotation[];
  hasSummary: boolean;
  /** 列表摘要里返回的错题数（详情里可由 annotations 计算）。 */
  wrongCount?: number;
  /** 是否已加载完整详情（列表摘要为 false，选择后再拉详情）。 */
  detailed?: boolean;
  stats?: TaskStats;
}

export interface TaskStatusView {
  id: string;
  status: TaskStatus;
  progress: number;
  errorMessage: string;
  updatedAt: string;
}

export interface TaskStats {
  tp: number;
  fn: number;
  fp: number;
  total: number;
  recall: number;
  precision: number;
  accuracy: number;
}

export interface DiagnosticsBox {
  x: number;
  y: number;
  w: number;
  h: number;
  text: string;
  type?: string;
}

export interface ExamBlock {
  id: string;
  kind: string;
  type: string;
  text: string;
  x: number;
  y: number;
  w: number;
  h: number;
  assetId: string | null;
  originalText?: string | null;
  inline?: boolean;
  /** 读取时派生的去手写文本（ADR-0095），与 text 不同时才存在。 */
  cleanText?: string | null;
}

export interface ExamQuestion {
  id: string;
  number: string;
  blocks: ExamBlock[];
  pageOrdinal?: number;
  /** 错题判定（读取时派生）：WRONG / CORRECT / UNSURE 或 null。 */
  status?: string | null;
  /** 判定来源：OVERRIDE 人工改判 / MODEL AI 判定 / MANUAL 手工标注。 */
  statusSource?: string | null;
}

export interface ExamSection {
  id: string | null;
  title: string;
  kind: "part" | "section" | string;
  partTitle: string;
  pageStart: number;
  pageEnd: number;
  shared: ExamBlock[];
  questions: ExamQuestion[];
}

export interface ExamPage {
  imageId: string;
  ordinal: number;
  fileName: string;
  decorations: ExamBlock[];
  intro: ExamBlock[];
  sections: ExamSection[];
}

export interface ExamDocument {
  version: number;
  pages: ExamPage[];
  /** 已移除的题目/块 ID，只影响展示与打印（ADR-0085）。 */
  removedIds: string[];
  /** 人工改判的题目状态覆盖层（ADR-0091）。 */
  statusOverrides?: { questionId: string; status: string; updatedAt: string }[];
  /** 去手写模式下保留原文的块 ID（ADR-0095）。 */
  handwritingRestoredIds?: string[];
}

export interface ImageDiagnostics {
  imageId: string;
  ordinal: number;
  fileName: string;
  pipelineNote: string;
  markerCount: number;
  ocrBlockCount: number;
  droppedCount: number;
  ocrGroupCount: number;
  candidateCount: number;
  ocrBlocks: DiagnosticsBox[];
  rawText: string;
}

export interface LearnUnit {
  unitNo: number;
  label: string;
}

export interface ModelOption {
  id: string;
  label: string;
  textModel: string;
  visionModel: string;
}

export interface LearnModels {
  defaultModelId: string;
  items: ModelOption[];
}

export interface TaskSummary {
  id: string;
  childId: string;
  gradeId: string | null;
  grade: string;
  subject: string;
  title: string;
  status: TaskStatus;
  progress: number;
  imageCount: number;
  annotationCount: number;
  wrongCount: number;
  examDate: string | null;
  deprecated: boolean;
  hasSummary: boolean;
  createdAt: string;
}

export interface Page<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}

export interface Summary {
  taskId: string;
  content: string;
  degraded: boolean;
  model: string;
  createdAt: string;
}

export interface StageReportTask {
  id: string;
  title: string;
  examDate: string | null;
}

export interface StageReport {
  id: string;
  childId: string;
  from: string;
  to: string;
  taskCount: number;
  tasks: StageReportTask[];
  content: string;
  degraded: boolean;
  createdAt: string;
}

export const learnApi = {
  profile: () => learnFetch("/api/learn/profile").then(r => json<Profile>(r, "PROFILE_FAILED")),
  saveProfile: (displayName: string, role: string) =>
    learnFetch("/api/learn/profile", jsonInit("PUT", { displayName, role })).then(r =>
      json<Profile>(r, "PROFILE_FAILED"),
    ),

  children: () => learnFetch("/api/learn/children").then(r => json<Child[]>(r, "CHILDREN_FAILED")),
  addChild: (name: string) =>
    learnFetch("/api/learn/children", jsonInit("POST", { name })).then(r => json<Child>(r, "CHILD_FAILED")),
  deleteChild: (childId: string) =>
    learnFetch(`/api/learn/children/${childId}`, { method: "DELETE" }).then(r =>
      r.ok ? undefined : json<never>(r, "CHILD_FAILED"),
    ),
  addGrade: (childId: string, body: Omit<Grade, "id" | "effective"> & { effective: boolean }) =>
    learnFetch(`/api/learn/children/${childId}/grades`, jsonInit("POST", body)).then(r =>
      json<Grade>(r, "GRADE_FAILED"),
    ),
  updateGrade: (
    childId: string,
    gradeId: string,
    body: Omit<Grade, "id" | "effective" | "textbookMissing"> & { effective?: boolean },
  ) =>
    learnFetch(`/api/learn/children/${childId}/grades/${gradeId}`, jsonInit("PUT", body)).then(r =>
      json<Grade>(r, "GRADE_FAILED"),
    ),
  markEffective: (childId: string, gradeId: string) =>
    learnFetch(`/api/learn/children/${childId}/grades/${gradeId}/effective`, { method: "POST" }).then(r =>
      json<Grade>(r, "GRADE_FAILED"),
    ),
  unmarkEffective: (childId: string, gradeId: string) =>
    learnFetch(`/api/learn/children/${childId}/grades/${gradeId}/effective`, { method: "DELETE" }).then(r =>
      json<Grade>(r, "GRADE_FAILED"),
    ),
  gradeImpact: (childId: string, gradeId: string) =>
    learnFetch(`/api/learn/children/${childId}/grades/${gradeId}/impact`).then(r =>
      json<{ taskCount: number; reportCount: number }>(r, "GRADE_FAILED"),
    ),
  deleteGrade: (childId: string, gradeId: string) =>
    learnFetch(`/api/learn/children/${childId}/grades/${gradeId}`, { method: "DELETE" }).then(r =>
      r.ok ? undefined : json<never>(r, "GRADE_FAILED"),
    ),

  textbooks: (subject = "", grade = "") =>
    learnFetch(`/api/learn/textbooks?subject=${encodeURIComponent(subject)}&grade=${encodeURIComponent(grade)}`)
      .then(r => json<Textbook[]>(r, "TEXTBOOK_FAILED")),
  /** 成员档案选年级用的教材基础选项（普通用户可读；完整知识库仅 admin）。 */
  textbookOptions: () =>
    learnFetch("/api/learn/textbook-options").then(r => json<TextbookOption[]>(r, "TEXTBOOK_FAILED")),
  textbook: (id: string) =>
    learnFetch(`/api/learn/textbooks/${id}`).then(r => json<TextbookDetail>(r, "TEXTBOOK_FAILED")),

  /** 当前用户能否管理教材（导入/导出/删除）；隐藏只是体验，服务端仍以 Casbin 为准。 */
  capabilities: () =>
    learnFetch("/api/learn/capabilities").then(r => json<LearnCapabilities>(r, "CAPABILITIES_FAILED")),

  /** 错题整理全局设置（ADR-0086，权限 learn:configure）。 */
  settings: () =>
    learnFetch("/api/learn/settings").then(r => json<LearnSettings>(r, "SETTINGS_FAILED")),

  updateSettings: (body: {
    ocrRetries: number;
    recognizePromptPresets?: PromptPreset[];
    recognizePromptActiveId?: string;
    recognizePromptExtra?: string;
  }) =>
    learnFetch("/api/learn/settings", jsonInit("PUT", body)).then(r =>
      json<LearnSettings>(r, "SETTINGS_FAILED"),
    ),

  /** 建教材解析任务（202）：文件先落盘，解析在后台，前端按任务查进度。 */
  createTextbookJob: (file: File) => {
    const form = new FormData();
    form.append("file", file);
    return learnFetch("/api/learn/textbook-jobs", { method: "POST", body: form }).then(r =>
      json<TextbookJob>(r, "JOB_FAILED"),
    );
  },

  textbookJob: (id: string) =>
    learnFetch(`/api/learn/textbook-jobs/${id}`).then(r => json<TextbookJobDetail>(r, "JOB_FAILED")),

  textbookJobs: (limit = 20) =>
    learnFetch(`/api/learn/textbook-jobs?limit=${limit}`).then(r => json<TextbookJob[]>(r, "JOB_FAILED")),

  deleteTextbookJob: (id: string) =>
    learnFetch(`/api/learn/textbook-jobs/${id}`, { method: "DELETE" }).then(r =>
      r.ok ? undefined : json<never>(r, "JOB_FAILED"),
    ),

  exportTextbook: (id: string) =>
    learnFetch(`/api/learn/textbooks/${id}/export`).then(r => json<TextbookDraft>(r, "EXPORT_FAILED")),

  importTextbook: (body: { textbook: TextbookDraft["textbook"]; chapters: DraftChapter[] }) =>
    learnFetch("/api/learn/textbooks/import", jsonInit("POST", body)).then(r =>
      json<TextbookDetail>(r, "IMPORT_FAILED"),
    ),

  textbookLinkedChildren: (id: string) =>
    learnFetch(`/api/learn/textbooks/${id}/linked-children`).then(r =>
      json<LinkedChild[]>(r, "TEXTBOOK_FAILED"),
    ),

  deleteTextbook: (id: string, force = false) =>
    learnFetch(`/api/learn/textbooks/${id}?force=${force}`, { method: "DELETE" }).then(r =>
      r.ok ? undefined : json<never>(r, "TEXTBOOK_FAILED"),
    ),

  tasks: (childId?: string, page = 0, size = 20) => {
    const params = new URLSearchParams({ page: String(page), size: String(size) });
    if (childId) params.set("childId", childId);
    return learnFetch(`/api/learn/tasks?${params.toString()}`).then(r =>
      json<Page<TaskSummary>>(r, "TASKS_FAILED"),
    );
  },
  createTask: (
    childId: string,
    gradeId: string | null,
    title: string,
    unitNo: number | null,
    unitLabel: string,
    examDate: string,
  ) =>
    learnFetch("/api/learn/tasks", jsonInit("POST", { childId, gradeId, title, unitNo, unitLabel, examDate })).then(r =>
      json<Task>(r, "TASK_FAILED"),
    ),
  taskChapters: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/chapters`).then(r => json<Chapter[]>(r, "CHAPTERS_FAILED")),
  units: (gradeId: string) =>
    learnFetch(`/api/learn/tasks/units?gradeId=${encodeURIComponent(gradeId)}`).then(r =>
      json<LearnUnit[]>(r, "UNITS_FAILED"),
    ),
  models: () => learnFetch("/api/learn/models").then(r => json<LearnModels>(r, "MODELS_FAILED")),
  task: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}`).then(r => json<Task>(r, "TASK_FAILED")),
  /** 识别轮询用的轻量状态（ADR-0107）。 */
  taskStatus: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/status`).then(r => json<TaskStatusView>(r, "TASK_FAILED")),
  updateTaskNote: (taskId: string, note: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/note`, jsonInit("PUT", { note })).then(r =>
      json<Task>(r, "TASK_FAILED"),
    ),
  updateTask: (
    taskId: string,
    body: {
      title?: string;
      gradeId?: string | null;
      unitNo?: number | null;
      unitLabel?: string;
      examDate?: string | null;
    },
  ) =>
    learnFetch(`/api/learn/tasks/${taskId}`, jsonInit("PATCH", body)).then(r =>
      json<Task>(r, "TASK_FAILED"),
    ),
  renameTask: (taskId: string, title: string) =>
    learnFetch(`/api/learn/tasks/${taskId}`, jsonInit("PATCH", { title })).then(r =>
      json<Task>(r, "TASK_FAILED"),
    ),
  copyTask: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/copy`, { method: "POST" }).then(r =>
      json<Task>(r, "TASK_FAILED"),
    ),
  /** 按当前任务教材/单元重新关联未挂章节的错题（ADR-0058 #95）。 */
  reassociateTask: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/reassociate`, { method: "POST" }).then(r =>
      json<Task>(r, "TASK_FAILED"),
    ),
  /** 废弃/恢复任务（ADR-0061 #104）。 */
  deprecateTask: (taskId: string, deprecated = true) =>
    learnFetch(`/api/learn/tasks/${taskId}/deprecate?deprecated=${deprecated}`, { method: "POST" }).then(r =>
      json<Task>(r, "TASK_FAILED"),
    ),
  deleteTask: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}`, { method: "DELETE" }).then(r =>
      r.ok ? undefined : json<never>(r, "TASK_FAILED"),
    ),
  analyze: (taskId: string, modelId?: string, purpose?: string) => {
    const params = new URLSearchParams();
    if (modelId) params.set("modelId", modelId);
    if (purpose) params.set("purpose", purpose);
    return learnFetch(`/api/learn/tasks/${taskId}/analyze?${params.toString()}`, { method: "POST" }).then(r =>
      json<Task>(r, "TASK_FAILED"),
    );
  },
  /** 单张图片识别（每页只能识别一次，ADR-0069 #122）。 */
  /** 识别前拖动图片页码排序（ADR-0093 / 任务 172）：仅未识别任务可用，顺序即识别顺序。 */
  reorderImages: (taskId: string, imageIds: string[]) =>
    learnFetch(`/api/learn/tasks/${taskId}/images/order`, jsonInit("PATCH", { imageIds })).then(r =>
      json<Task>(r, "IMAGE_ORDER_FAILED"),
    ),
  deleteImage: (taskId: string, imageId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/images/${imageId}`, { method: "DELETE" }).then(r =>
      r.ok ? undefined : json<never>(r, "IMAGE_DELETE_FAILED"),
    ),
  analyzeImage: (
    taskId: string,
    imageId: string,
    modelId?: string,
    purpose?: string,
  ) => {
    const params = new URLSearchParams();
    if (modelId) params.set("modelId", modelId);
    if (purpose) params.set("purpose", purpose);
    return learnFetch(
      `/api/learn/tasks/${taskId}/images/${imageId}/analyze?${params.toString()}`,
      { method: "POST" },
    ).then(r => json<Task>(r, "TASK_FAILED"));
  },
  /** 单图识别诊断（ADR-0054 #80）：OCR 原始文本、各阶段数量与坐标框。 */
  imageDiagnostics: (taskId: string, imageId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/images/${imageId}/diagnostics`).then(r =>
      json<ImageDiagnostics>(r, "DIAGNOSTICS_FAILED"),
    ),

  /** 结构化原始页面（ADR-0082 / 任务 159）。 */
  examDocument: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/document`).then(r =>
      json<ExamDocument>(r, "EXAM_DOCUMENT_FAILED"),
    ),

  /** 全部题目移除/恢复题目或块（ADR-0085），返回更新后的结构化题目图片。 */
  setExamDocumentRemoved: (taskId: string, targetId: string, removed: boolean) =>
    learnFetch(
      `/api/learn/tasks/${taskId}/document/removed`,
      jsonInit("PUT", { targetId, removed }),
    ).then(r => json<ExamDocument>(r, "EXAM_DOCUMENT_FAILED")),
  /** 编辑结构化题目图片单个内容块（文字/图片并排/移动/还原，ADR-0089）。 */
  updateExamDocumentBlock: (
    taskId: string,
    blockId: string,
    body: { text?: string; inline?: boolean; move?: "up" | "down"; restore?: boolean },
  ) =>
    learnFetch(
      `/api/learn/tasks/${taskId}/document/blocks/${blockId}`,
      jsonInit("PATCH", body),
    ).then(r => json<ExamDocument>(r, "EXAM_DOCUMENT_FAILED")),
  /** 人工改判小题错题状态（WRONG/CORRECT/UNSURE，null 恢复自动；ADR-0091）。 */
  setExamQuestionStatus: (taskId: string, questionId: string, status: "WRONG" | "CORRECT" | "UNSURE" | null) =>
    learnFetch(
      `/api/learn/tasks/${taskId}/document/question-status`,
      jsonInit("PUT", { questionId, status }),
    ).then(r => json<ExamDocument>(r, "EXAM_DOCUMENT_FAILED")),
  /** 去手写单块保留原文/重新清洗（ADR-0095）。 */
  setExamBlockHandwriting: (taskId: string, blockId: string, restore: boolean) =>
    learnFetch(
      `/api/learn/tasks/${taskId}/document/handwriting`,
      jsonInit("PUT", { blockId, restore }),
    ).then(r => json<ExamDocument>(r, "EXAM_DOCUMENT_FAILED")),
  /** 向大题资料或小题追加文字块（ADR-0089）。 */
  addExamDocumentBlock: (
    taskId: string,
    body: { containerId: string; afterBlockId?: string | null; text: string },
  ) =>
    learnFetch(`/api/learn/tasks/${taskId}/document/blocks`, jsonInit("POST", body)).then(r =>
      json<ExamDocument>(r, "EXAM_DOCUMENT_FAILED"),
    ),

  examAssetBlob: async (taskId: string, assetId: string): Promise<Blob> => {
    const response = await learnFetch(`/api/learn/tasks/${taskId}/assets/${assetId}`);
    if (!response.ok) throw new ApiRequestError("ASSET_FAILED", `HTTP ${response.status}`);
    return response.blob();
  },

  /** 图片必须带 Bearer，所以先取 blob 再转 objectURL（ADR-0056 #88 预览 + 缓存）。 */
  imageBlob: async (taskId: string, imageId: string, variant = "preview"): Promise<Blob> => {
    const response = await learnFetch(
      `/api/learn/tasks/${taskId}/images/${imageId}?variant=${encodeURIComponent(variant)}`,
    );
    if (!response.ok) throw new ApiRequestError("IMAGE_FAILED", `HTTP ${response.status}`);
    return response.blob();
  },

  addAnnotation: (
    taskId: string,
    body: {
      imageId: string;
      x: number;
      y: number;
      w: number;
      h: number;
      label: string;
      errorType: string;
      questionType?: string;
      status?: "WRONG" | "CORRECT" | "UNSURE" | "DELETED";
      stem?: string;
      chapterId: string | null;
      knowledgePointId: string | null;
    },
  ) =>
    learnFetch(`/api/learn/tasks/${taskId}/annotations`, jsonInit("POST", body)).then(r =>
      json<Annotation>(r, "ANNOTATION_FAILED"),
    ),
  updateAnnotation: (
    taskId: string,
    annotationId: string,
    body: {
      imageId: string;
      x: number;
      y: number;
      w: number;
      h: number;
      label: string;
      errorType: string;
      questionType?: string;
      status?: "WRONG" | "CORRECT" | "UNSURE" | "DELETED";
      stem?: string;
      chapterId: string | null;
      knowledgePointId: string | null;
    },
  ) =>
    learnFetch(`/api/learn/tasks/${taskId}/annotations/${annotationId}`, jsonInit("PATCH", body)).then(r =>
      json<Annotation>(r, "ANNOTATION_FAILED"),
    ),
  deleteAnnotation: (taskId: string, annotationId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/annotations/${annotationId}`, { method: "DELETE" }).then(r =>
      r.ok ? undefined : json<never>(r, "ANNOTATION_FAILED"),
    ),
  /** 保存题目修改版本/切换原始或修改版本（ADR-0074 #142）。 */
  updateQuestion: (
    taskId: string,
    annotationId: string,
    body: { questionText?: string; activeVersion?: "ORIGINAL" | "EDITED" },
  ) =>
    learnFetch(`/api/learn/tasks/${taskId}/annotations/${annotationId}/question`, jsonInit("PATCH", body)).then(r =>
      json<Annotation>(r, "ANNOTATION_FAILED"),
    ),
  /** 多题合并为一题，合并后的新题写入首题修改版本并入库（ADR-0074 #142）。 */
  /** 单框重新识别：只用 OCR，把当前框识别出的题目全文写入修改版本（ADR-0078 #149）。 */
  recognizeBox: (taskId: string, annotationId: string, box?: { x: number; y: number; w: number; h: number }, purpose?: string) => {
    const query = purpose ? `?purpose=${encodeURIComponent(purpose)}` : "";
    return learnFetch(
      `/api/learn/tasks/${taskId}/annotations/${annotationId}/recognize-box${query}`,
      jsonInit("POST", box ?? {}),
    ).then(r => json<Annotation>(r, "RECOGNIZE_FAILED"));
  },

  /** 批量重新识别：多个框拼成一张图一次 OCR（单次最多 8 个，ADR-0078 #149）。 */
  recognizeBoxes: (taskId: string, annotationIds: string[], purpose?: string) => {
    const query = purpose ? `?purpose=${encodeURIComponent(purpose)}` : "";
    return learnFetch(
      `/api/learn/tasks/${taskId}/annotations/recognize-boxes${query}`,
      jsonInit("POST", { annotationIds }),
    ).then(r => json<BoxRecognizeView>(r, "RECOGNIZE_FAILED"));
  },

  mergeQuestions: (taskId: string, annotationIds: string[]) =>
    learnFetch(`/api/learn/tasks/${taskId}/annotations/merge`, jsonInit("POST", { annotationIds })).then(r =>
      json<Task>(r, "ANNOTATION_FAILED"),
    ),
  /** 题集拖拽排序（ADR-0074 #142）。 */
  reorderQuestions: (taskId: string, annotationIds: string[]) =>
    learnFetch(`/api/learn/tasks/${taskId}/annotations/order`, jsonInit("PATCH", { annotationIds })).then(r =>
      json<Task>(r, "ANNOTATION_FAILED"),
    ),

  summary: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/summary`).then(r => json<Summary>(r, "SUMMARY_FAILED")),
  generateSummary: (taskId: string, modelId?: string) => {
    const query = modelId ? `?modelId=${encodeURIComponent(modelId)}` : "";
    return learnFetch(`/api/learn/tasks/${taskId}/summary${query}`, { method: "POST" }).then(r =>
      json<Summary>(r, "SUMMARY_FAILED"),
    );
  },

  deleteSummary: (taskId: string) =>
    learnFetch(`/api/learn/tasks/${taskId}/summary`, { method: "DELETE" }).then(r =>
      r.ok ? undefined : json<never>(r, "SUMMARY_FAILED"),
    ),
  stageReports: (childId?: string, page = 0, size = 20) => {
    const params = new URLSearchParams({ page: String(page), size: String(size) });
    if (childId) params.set("childId", childId);
    return learnFetch(`/api/learn/stage-reports?${params.toString()}`).then(r =>
      json<Page<StageReport>>(r, "REPORTS_FAILED"),
    );
  },
  createStageReport: (
    body: { childId: string; from?: string; to?: string; taskIds: string[] },
    modelId?: string,
  ) => {
    const query = modelId ? `?modelId=${encodeURIComponent(modelId)}` : "";
    return learnFetch(`/api/learn/stage-reports${query}`, jsonInit("POST", body)).then(r =>
      json<StageReport>(r, "REPORTS_FAILED"),
    );
  },

  /**
   * 上传图片用 XHR 才能拿到进度（fetch 没有上传进度事件）。
   * 失败时统一转成 ApiRequestError，调用方只处理一种错误类型。
   */
  uploadImage: (
    taskId: string,
    file: File,
    onProgress: (percent: number) => void,
    token: string,
  ) =>
    new Promise<TaskImage>((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      xhr.open("POST", `/api/learn/tasks/${taskId}/images`);
      xhr.setRequestHeader("Authorization", `Bearer ${token}`);
      xhr.upload.onprogress = event => {
        if (event.lengthComputable) onProgress(Math.round((event.loaded / event.total) * 100));
      };
      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) {
          resolve(JSON.parse(xhr.responseText) as TaskImage);
        } else {
          let detail = `上传失败（HTTP ${xhr.status}）`;
          try {
            const parsed = JSON.parse(xhr.responseText) as { message?: string; code?: string };
            if (parsed.message) detail = parsed.message;
          } catch {
            // 保留默认提示
          }
          reject(new ApiRequestError("UPLOAD_FAILED", detail));
        }
      };
      xhr.onerror = () => reject(new ApiRequestError("UPLOAD_FAILED", "网络错误，上传失败"));
      const form = new FormData();
      form.append("file", file);
      xhr.send(form);
    }),
};

const imageUrlCache = new Map<string, Promise<string>>();

/** 预览图 objectURL 缓存（ADR-0056 #88）：同一图片只拉一次，切换页/刷新不重复请求。 */
export function imageObjectUrl(taskId: string, imageId: string, variant = "preview"): Promise<string> {
  const key = `${taskId}:${imageId}:${variant}`;
  let cached = imageUrlCache.get(key);
  if (!cached) {
    cached = learnApi.imageBlob(taskId, imageId, variant).then(blob => URL.createObjectURL(blob));
    cached.catch(() => imageUrlCache.delete(key));
    imageUrlCache.set(key, cached);
  }
  return cached;
}

const assetUrlCache = new Map<string, Promise<string>>();
const assetResolvedUrlCache = new Map<string, string>();

/**
 * 同步读取已解析的题目配图 objectURL。
 * 打印必须在用户手势调用栈内同步调用 window.print()（ADR-0135），而打印根是新挂载的树，
 * 只有同步命中缓存才能让首帧就渲染出 <img>，否则只打印出「图片加载中…」占位。
 */
export function cachedExamAssetUrl(taskId: string, assetId: string): string | null {
  return assetResolvedUrlCache.get(`${taskId}:${assetId}`) ?? null;
}

export function examAssetObjectUrl(taskId: string, assetId: string): Promise<string> {
  const key = `${taskId}:${assetId}`;
  const resolved = assetResolvedUrlCache.get(key);
  if (resolved) return Promise.resolve(resolved);
  let cached = assetUrlCache.get(key);
  if (!cached) {
    cached = learnApi.examAssetBlob(taskId, assetId).then(blob => {
      const url = URL.createObjectURL(blob);
      assetResolvedUrlCache.set(key, url);
      return url;
    });
    cached.catch(() => assetUrlCache.delete(key));
    assetUrlCache.set(key, cached);
  }
  return cached;
}

/** 收集 ExamDocument 中所有图片块的 assetId（页面装饰、导语、共享材料、题目块）。 */
export function collectExamAssetIds(document: ExamDocument): string[] {
  const ids = new Set<string>();
  const addBlocks = (blocks: ExamBlock[] | undefined) => {
    for (const block of blocks ?? []) {
      if (block.kind === "image" && block.assetId) ids.add(block.assetId);
    }
  };
  for (const page of document.pages ?? []) {
    addBlocks(page.decorations);
    addBlocks(page.intro);
    for (const section of page.sections ?? []) {
      addBlocks(section.shared);
      for (const question of section.questions ?? []) addBlocks(question.blocks);
    }
  }
  return [...ids];
}

export async function preloadExamDocumentAssets(taskId: string, document: ExamDocument): Promise<void> {
  const ids = collectExamAssetIds(document);
  if (ids.length === 0) return;
  await Promise.all(
    ids.map(assetId => examAssetObjectUrl(taskId, assetId).catch(() => "")),
  );
}

export async function currentToken(): Promise<string> {
  return accessToken();
}

export { ApiRequestError };
