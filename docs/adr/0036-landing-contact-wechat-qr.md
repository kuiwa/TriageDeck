# ADR-0036 官网 Contact me 按钮与微信二维码弹层

- 状态：已实施（仓库侧；二维码先用占位图）
- 日期：2026-12-10
- 影响：官网首页（`frontend/src/landing/**`）；共享 `Modal` 组件；`landing.css`；i18n
- 依赖：ADR-0024（域名为主入口）、ADR-0033（根域静态资源白名单）

## 评审结论（2026-12-10）

- 位置：**官网头部 + 页脚**，控制台本期不加。
- 二维码：**先用占位图**落地并保留替换说明，拿到真实图片后直接替换文件。

## 背景

任务 #33 要求：增加一个「Contact me」按钮，点击后弹窗显示微信二维码。

当前约束：

- 官网首页由 `frontend/landing/index.html` 这个独立入口构建，静态资源经 Vite 输出到 `/assets/`；
  根域与控制台都已反代 `/assets/**`，新增图片**不需要改 nginx**。
- 已有弹层 `StackDetailDialog`，自己实现了遮罩点击关闭、`Escape` 关闭、焦点移到关闭按钮、
  锁定 `body` 滚动。再加一个弹层会产生第二份相同行为（AGENTS §2.3：同一行为出现两处必须抽取）。
- 微信二维码属于**公开联系人信息**，会被放在公网首页；仓库是公开仓库，图片一旦提交会进入历史。

## 决策

### 1. 放置位置：官网首页（头部 + 页脚），本期不进控制台

- 头部 `landing-header-actions` 增加次级按钮「联系我 / Contact me」，与「登录」「语言切换」并列。
- 页脚增加同文案的文本按钮，方便滚动到底部的人找到。
- 两个入口打开同一个弹层；不做锚点跳转，避免移动端布局挤压。
- 控制台顶栏暂不加入：控制台已有「返回首页 / 账号 / 退出」等入口，再加会拥挤；
  需要时在后续任务复用同一个 `ContactDialog`。

### 2. 抽取共享 `Modal`，两个弹层共用

新增 `frontend/src/shared/components/Modal.tsx`，统一以下行为：

- 遮罩点击关闭、`Escape` 关闭；
- 打开时焦点移到关闭按钮，关闭后恢复原焦点；
- 打开时锁定 `body` 滚动，关闭时恢复；
- `role="dialog"`、`aria-modal="true"`、`aria-label`；
- 通过 `overlayClassName` / `dialogClassName` 保留各弹层原有样式类，不改视觉。

`StackDetailDialog` 改为使用 `Modal`，删除重复的 effect；`ContactDialog` 直接复用。
这是本任务内**消除重复**的抽取，不是顺手重构：没有 `Modal` 就会出现第二份 15 行相同逻辑。

### 3. 二维码资源

- 路径：`frontend/src/landing/assets/wechat-qr.svg`（占位）→ 实施时替换为真实二维码图片
  `wechat-qr.png`（建议正方形 ≥ 430×430，微信个人码标准尺寸附近即可）。
- 通过 `import qr from "./assets/wechat-qr.png"` 交给 Vite 处理，输出带哈希的 `/assets/*`，
  两个域名都能直接加载，不需要新增 nginx location。
- 图片 `alt` 文案走 i18n；弹层内提供一句说明（如「扫码添加微信，备注 TriageDeck」）。
- **需要人工提供真实二维码**：仓库里只放占位图，避免误把示例图当真实联系方式发布。
  图片本身是公网可见的公开信息，不包含密钥或令牌；不要把含敏感参数的临时二维码放进来。
- 不把二维码做成运行期配置（`runtime-config.js`）：它几乎不变，没必要为此扩大配置面；
  若后续需要不发版换图，再单独评估。

### 4. 交互与可访问性

- 按钮：`type="button"`、`aria-haspopup="dialog"`、`aria-expanded`。
- 弹层：标题 + 二维码 + 说明 + 关闭按钮；移动端宽度 `min(90vw, 360px)`，图片 `max-width: 100%`。
- 关闭方式：关闭按钮、`Escape`、点击遮罩；不做「点击二维码跳转」。
- 不引入新依赖、不引入图片压缩工具；静态资源由 Vite 原样输出。

## 契约 / 代码改动清单

| 文件 | 改动 |
|---|---|
| `frontend/src/shared/components/Modal.tsx` | 新增共享弹层（行为从 `StackDetailDialog` 抽取） |
| `frontend/src/landing/StackDetailDialog.tsx` | 改用 `Modal`，删除重复的 effect |
| `frontend/src/landing/ContactDialog.tsx` | 新增微信二维码弹层 |
| `frontend/src/landing/assets/wechat-qr.png` | 真实二维码（人工提供；未提供前用占位图） |
| `frontend/src/landing/LandingApp.tsx` | 头部/页脚按钮与弹层状态 |
| `frontend/src/landing/landing.css` | 按钮、弹层与响应式样式 |
| `frontend/src/shared/i18n/messages/{zh,en}/landing.ts` | 按钮、标题、说明、图片 alt 文案 |
| `docs/00-index.md` | ADR 索引范围更新 |

**无**后端、DDL、API 契约、Casbin、nginx 改动。

## 测试计划

1. `cd frontend && npm run typecheck`：新增 key 在中英文两侧同时存在（漏译会编译失败）。
2. `cd frontend && npm run build`：两入口构建通过，产物中含二维码与哈希资源。
3. 浏览器手工验收：
   - 桌面与窄屏（≤480px）头部/页脚按钮都可见且不挤压登录按钮；
   - 点击打开弹层，图片完整显示；`Escape`、遮罩点击、关闭按钮都能关闭；
   - 打开时 `Tab` 焦点在关闭按钮，关闭后回到触发按钮；背景不可滚动；
   - 断网时图片失败不阻塞弹层（显示 alt 文本）。
4. 回归：技术栈详情弹层（`StackDetailDialog`）仍可正常打开/关闭，样式无变化。

## 替代方案

- **每个弹层各写一套 effect**：实现最快，但产生两份相同行为，违反 AGENTS §2.3，拒绝。
- **把二维码放进 `runtime-config.js` 下发 URL**：可不发版换图，但增加配置键与部署约定；
  二维码几乎不变，本期不做，保留为后续选项。
- **用内联 base64**：不产生额外请求，但会把图片塞进 JS bundle、增大首屏体积，拒绝。
- **外链第三方图床**：依赖外部可用性、可能被防盗链，且把联系方式交给第三方，拒绝。
- **把入口放控制台顶栏**：控制台入口已较多，且需求语境是官网；本期只做官网，后续可复用组件。

## 后果

- 正面：官网多一个明确的联系入口；两个弹层共享同一套可访问性行为；无后端与部署改动。
- 负面：换二维码需要重新构建/部署；需要人工提供真实图片；抽取 `Modal` 会触碰既有弹层（有回归风险，
  已列入测试计划）。
- 未处理：控制台内的联系入口；二维码动态替换；点击放大/保存图片。

## 提交记录

- commit-id：`36ec2cd3e38e267ef401c89366c253721ea0b497`
- 提交信息：`T31-33(site,landing): 官网访问计数、留言板与联系二维码 [ai-generated]`
