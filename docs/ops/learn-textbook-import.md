# 学习中心教材导入（管理员）

> 面向 **admin**。普通用户（`learner`）只能上传自己任务里的试卷照片，看不到本页任何入口。
> 实现背景见 ADR-0037（学习中心）与 ADR-0039（导入界面、docx/pdf 解析、请求体加固）。

## 1. 界面操作（推荐）

1. 用 admin 账号登录 `https://learn.kevivian.com/`。
2. 打开「教材知识库」→ 下方出现「导入 / 更新教材」区。
3. 选择文件：
   - `.docx` / `.pdf`（≤100MB）：先建**解析任务**，界面显示进度条；解析完成（`READY`）后
     草稿自动填进下方文本框，同时列出注意事项；失败则显示原因，可点「重试」。
     大文件在后台解析，不必停留在页面上；「最近任务」列出最近几次上传的**状态**
     （当前只支持单文件上传，进度只在上方任务卡片上显示一条，见 ADR-0043）；
   - `.json`：直接填入文本框（用于回传上次导出的内容）。
4. **校对本节最关键**：把 `textbook.subject`、`textbook.grade` 改成与孩子年级
   完全一致的写法（见 §4），补全 `title`，检查章节层级与知识点。
5. 点「导入」。成功后右侧/下方显示章节树；同名教材（键见 §3）会被整本替换。
6. 需要修改已导入的教材：点开该教材 → 「导出 JSON」→ 本地编辑 → 重新导入 → 删除旧版自动完成。
7. 删除：仅 `已导入`（`source=UPLOADED`）的教材有「删除教材」按钮；内置示例不可删。

## 2. curl 兜底（界面不可用时）

```bash
# 1) 取 token：admin 登录 learn 后，DevTools → Network 任选 /api/learn/... 请求，
#    复制 Authorization: Bearer xxx（默认有效期 5 分钟）
TOKEN=...

# 2) 导入（JSON）
curl -sS -X POST https://learn.kevivian.com/api/learn/textbooks/import \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  --data-binary @textbook.json

# 3) 建解析任务（202），再用返回的 id 轮询；READY 时 draft 就是草稿
JOB=$(curl -sS -X POST https://learn.kevivian.com/api/learn/textbook-jobs \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@三年级数学.docx" | python3 -c 'import json,sys;print(json.load(sys.stdin)["id"])')
while :; do
  BODY=$(curl -sS https://learn.kevivian.com/api/learn/textbook-jobs/$JOB -H "Authorization: Bearer $TOKEN")
  STATUS=$(printf '%s' "$BODY" | python3 -c 'import json,sys;print(json.load(sys.stdin)["status"])')
  echo "status=$STATUS"
  [ "$STATUS" = READY ] || [ "$STATUS" = FAILED ] && break
  sleep 2
done
printf '%s' "$BODY" | python3 -c 'import json,sys;d=json.load(sys.stdin);print(json.dumps(d["draft"],ensure_ascii=False,indent=2))' > draft.json

# 4) 导出（与导入同构）
curl -sS https://learn.kevivian.com/api/learn/textbooks/<id>/export \
  -H "Authorization: Bearer $TOKEN" -o exported.json

# 5) 删除
curl -sS -X DELETE https://learn.kevivian.com/api/learn/textbooks/<id> \
  -H "Authorization: Bearer $TOKEN"
```

`triagedeck-spa` 关闭了 direct grant，不能拿用户名密码换 token；需要脚本化时可用
`triagedeck-guest` 客户端（`directAccessGrantsEnabled=true`）的 password grant。

## 3. 请求体与限制

```json
{
  "textbook": { "subject": "数学", "grade": "三年级", "publisher": "人教版", "edition": "2024", "title": "三年级数学上册" },
  "chapters": [{
    "title": "第一单元 小数乘法",
    "description": "可选，≤1000 字",
    "content": "章节原文/讲解，≤20000 字（入库按 2000 字切片段）",
    "knowledgePoints": [{ "code": "M3-1-1", "name": "小数乘整数", "description": "…" }],
    "children": []
  }]
}
```

| 项 | 限制 |
|---|---|
| 请求体 | ≤8MB（`LEARN_MAX_TEXTBOOK_BYTES`）；按实际读取字节计数，chunked 也无法绕过 |
| `subject` / `grade` / `title` | 必填；≤32 / ≤16 / ≤200 |
| `publisher` / `edition` | 可选；≤64 / ≤32 |
| `chapters` | 至少 1 个，可递归 `children` |
| 章节 `title` / `description` / `content` | ≤200 / ≤1000 / ≤20000 |
| 章节路径 | 服务端自动拼「A / B / C」，≤500 |
| 知识点 `code` / `name` / `description` | 必填 ≤64、必填 ≤200、≤1000 |
| 知识点 `code` 重复（同章节） | **后者覆盖**，不报错 |
| `.docx` / `.pdf` 上传 | 单文件 ≤100MB（`LEARN_MAX_DOCUMENT_BYTES`）；nginx learn 站点 120m |
| `.docx` / `.pdf` 解析 | pdf ≤1500 页（`LEARN_MAX_PARSE_PAGES`）；docx 正文 ≤800 万字（`LEARN_MAX_PARSE_TEXT_CHARS`） |
| 扫描页 OCR | 单本 ≤300 页（`LEARN_MAX_OCR_PAGES`）；`LEARN_OCR_DPI`（150）、`LEARN_OCR_CONCURRENCY`（3）；需配置 `AI_VISION_MODEL` |

幂等键：`(subject, grade, publisher, edition)`。同键的 `UPLOADED` 教材整本替换；
同键的 `BUILTIN`（内置示例）不可覆盖、不可删除。

## 4. 最容易踩的坑：学科 / 年级必须一字不差

错题定位的召回是按**精确等值**过滤：

```sql
where (:subject = '' or t.subject = :subject)
  and (:grade   = '' or t.grade   = :grade)
```

而分析时传入的 `subject`/`grade` 来自「孩子当前生效年级」（家长在「我的档案」里**从下拉里选**，
下拉的取值就是知识库已有教材的去重组合，见 ADR-0044；ADR-0044 之前是手填，容易写错）。
所以教材的 `subject`/`grade` 必须与孩子那条记录**完全一致**（空格、全角/半角、「3年级」vs「三年级」都算不同）。
导入教材后建议顺手在「我的档案」里确认下拉里能选到这本书的组合；选不到说明导入时
`textbook.subject`/`grade` 写成了别的写法。

自检 SQL（在生产库只读执行）：

```sql
-- 孩子年级写法
select c.name, g.grade, g.subject, g.publisher, g.edition, g.effective
from learn_child_grade g join learn_child c on c.id = g.child_id
where g.effective order by c.name;

-- 教材写法
select subject, grade, publisher, edition, title, source from learn_textbook order by subject, grade;
```

两边对不上时，召回为空 → 标注拿不到章节 → 总结降级为模板。`publisher`/`edition` 不参与召回，只用于幂等键。

## 5. 解析质量说明

- `.docx`：用段落样式（Heading1/2）判定层级，最可靠；没有样式时退回「第X单元 / 1.1」编号识别；
  两者都没有则整本作为「全文」单章，并在 `warnings` 里提示。
- `.pdf`：只能按字号与编号启发式判断，误差明显。
- **扫描版 PDF**（只有图片、没有文字层）：按页判断，只有「可提取文字 <20 字且含位图」的页
  才交给视觉模型逐页 OCR（ADR-0042），其余页仍按字号启发式解析，最后按页序合并。
  - 单本 OCR 页数超过 `LEARN_MAX_OCR_PAGES`（默认 300）→ `FAILED`，提示拆分。
  - 未配置 `AI_VISION_MODEL` → `FAILED`，提示管理员配置后重试。
  - 识别失败的单页会写进 `warnings`（「第 N 页 OCR 失败，请人工补录」）；全部失败才整体 `FAILED`。
  - 模型只做文字与标题层级识别，结果是**草稿**；公式、表格、手写体可能漏识别，请核对后再导入。
  - 页面图片会发送给配置的模型服务商（当前 DeepSeek）；教材只能由管理员上传，请勿上传未授权内容。
- 解析永远只是**草稿**：确认后再导入，避免错误结构污染检索语料。
- 原文件在解析结束（成功或失败）后立即删除，草稿存在数据库里；任务可在界面删除。

## 6. 常见错误

| 现象 | 原因 / 处理 |
|---|---|
| 上传瞬间 `413` | 请求没到应用：nginx `client_max_body_size` 太小时会直接返回 HTML 错误页。learn 站点应为 `120m`（ADR-0041），改完 `nginx -t && systemctl reload nginx` |
| 400 `VALIDATION_FAILED` | 必填缺失、超长、超 8MB、文件超 100MB、非 docx/pdf |
| 任务 `FAILED`「PDF 共 N 页，超过 1500 页」 | 拆分 PDF 后分别上传 |
| 任务 `FAILED`「没有可提取的文字」 | 已由 ADR-0042 取代：扫描页会自动 OCR；仍失败时看下一条 |
| 任务 `FAILED`「需要视觉模型 OCR」 | 服务端没配 `AI_VISION_MODEL`：在 `.env` 写服务商支持的图片模型（DeepSeek 官方 `deepseek-flash`，SiliconFlow `deepseek-ai/DeepSeek-V4.1-Flash`）后重启 app |
| 改完 `.env` 后接口变 404 / 缺新端点 | 重建 app 时漏了 `-f`：必须 `docker compose -f compose.server.yml up -d --no-deps app`，否则会按 `docker-compose.yml` 在服务器本地 build |
| 任务 `FAILED`「超过单本 300 页上限」 | 扫描页太多：拆分 PDF，或调大 `LEARN_MAX_OCR_PAGES` 后重试 |
| 任务 `READY` 但 `warnings` 有「第 N 页 OCR 失败」 | 该页模型没返回可用文字：在草稿里手工补录 |
| 扫描版解析很慢 | 约 2–5 秒/页，300 页约 5–8 分钟（3 并发）；进度条会持续更新 |
| 任务 `FAILED`「文档解析失败，可能是文件损坏或已加密」 | 解除密码、重新导出后再传 |
| 任务一直 `PARSING` | 大文件解析需要时间；服务重启会把超过 30 分钟的任务置 `FAILED` |
| 401 | token 过期（默认 5 分钟）或未带 Bearer |
| 403 | 当前账号不是 admin（缺 `learn:curate`） |
| 导入后错题定位不到章节 | §4 的学科/年级不一致，或该教材 `content` 太短/太笼统 |
