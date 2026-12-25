# OpenLIMS × RuoYi 前端迁移接入分析

> 范围：只读盘点当前 Vue3 前端与参考 `ruoyi-ui`，给出保留现有业务界面、后端换成 RuoYi 架构时的前端落地与最小适配清单。**未修改任何业务代码与参考项目，未提交 git**。
> 路径约定：OpenLIMS 相对路径以 `E:\0A胡强\myJavaHomework` 为根；参考项目路径以 `R = E:\0A胡强期末答辩\ruoyi-langchain4j-master\ruoyi-langchain4j-master` 为根。
> 验证边界：`ruoyi-ui` 参考目录**只读**、无 `node_modules`、无 `package-lock.json`，本次**没有执行 `npm install` / `npm run build:prod`**；Node 22 兼容结论为"实测 md4 不可用 + 依赖版本推断 + 需要 spike 验证"，不是构建成功/失败的既成事实。OpenLIMS 前端现状未跑构建（仅静态阅读）。

> **实际落地状态（2026-12-25，后续更新；以 [README.md](./README.md) 为准）**：旧门户仍保留根目录 `src/` 与 `/api/v1/**`；若依管理端最终落在 **`ruoyi-ui/`**，开发地址 `/ruoyi/`（5174），生产 API 前缀 `/prod-api/`。后端已迁为 `ruoyi-admin` + `ruoyi-openlims` 等多模块，本地 H2 + 内存缓存跑通；生产 MySQL/Redis 与 Caddy/Docker 接入仍待办，已提交并推送 GitHub。下文为前期只读分析原文。

---

## 更新（2026-12-25）：官方 RuoYi-Vue3 3.9.3 已获取，管理端接入以新文档为准

官方 **RuoYi-Vue3 3.9.3**（`.upstream/RuoYi-Vue3`，Vue 3.5 + Element Plus 2.14 + Vite 6 + Pinia，49 个视图，无 webpack4/md4 问题）与 RuoYi-Vue 3.9.3 后端已到位。**本文 §1–§4 仍作为旧门户前端契约与接口盘点保留；但"管理端只能用 Vue2 `ruoyi-ui`"的旧结论作废**，管理端实施方案见 [frontend-ruoyi-vue3.md](./frontend-ruoyi-vue3.md)。要点：

- **目录/构建**：把 `.upstream/RuoYi-Vue3` 复制为独立工程 **`admin-ui/`**（不动根 `package.json`、旧 `src/`）；根 `Dockerfile` 增加 `node:22-alpine` 的 `admin-build` stage（`npm ci && npm run build:prod`，需提交 `admin-ui/package-lock.json`），`COPY --from=admin-build /admin/dist /srv/admin`（或 `/srv/admin-ui`）。
- **路径**：`admin-ui/vite.config.js` 的 `base` 改为 `/admin/`（或 `/admin-ui/`）；`.env.production` 的 `VITE_APP_BASE_API` 改为 `/admin-api`；`index.html` favicon 用 `%BASE_URL%favicon.ico`。
- **Caddy（同源、同 Caddy、同 `api:8080`）**：`handle /admin-api/* { uri strip_prefix /admin-api; reverse_proxy api:8080 }` → 后端原生 `/login`、`/captchaImage`、`/getInfo`、`/getRouters`、`/system/**`、`/profile/**`；`handle_path /admin/* { root * /srv/admin; try_files {path} /index.html; file_server }`（SPA fallback；`/admin` 308 到 `/admin/`）；旧门户 `/api/*`、`/actuator/health`、静态兜底不动。**注意 Caddy 的 `handle /admin-api/*` 不会匹配旧 `/api/*`，两者互不冲突。**
- **与旧门户衔接（关键）**：旧门户已有 `/admin` 路由（`src/router/index.js:143-182`，10 个业务管理子页）和 34 处 `/admin` 引用。**若 RuoYi 必须占 `/admin/`**：先把旧门户业务后台整体迁到 `/manage/`（路由 + 34 处引用，约 12 个文件；详见新文档 §5.2），再让 Caddy `/admin/*` 给 RuoYi；否则直接用 `/admin-ui/` 零冲突。**两者不可同时占用 `/admin/`。**
- **登录/token/会话**：管理端走 RuoYi 原生：`/admin/login` → `GET /admin-api/captchaImage`（默认图形验证码）→ `POST /admin-api/login {username,password,code,uuid}` → 顶层 `token` → JS Cookie `Admin-Token` → `Authorization: Bearer <HS512 JWT>`；`getInfo/getRouters` 动态菜单；Redis `login_tokens:<uuid>` 30 分钟滑窗、**无 refresh**。旧门户继续 `/api/v1/auth/*`（HS256 内存 token + HttpOnly `openlims_refresh_token` + refresh）。两套链、两套 token、两套账号（`sys_user` vs `account`）**互相独立**：登录一端不会登录另一端，无 SSO；P1 先独立，P2 再统一身份。
- **前置**：compose 增加 `redis:7-alpine`、`RUOYI_TOKEN_SECRET`、`RUOYI_PROFILE_PATH` 卷；`sys_user/sys_role/sys_menu` 初始化数据与 `admin` 改密；生产关闭/限制 `/druid/**`、`/swagger-ui/**`。后端双认证链已按本文 §3.3 实测通过（`OpenLimsSecurityConfig` @Order(1) 处理 `/api/v1/**`、`/actuator/**`；RuoYi 默认链处理其余路径），本次无需再改。

---

## 0. 结论先行

1. **推荐方案：保留现有 OpenLIMS Vue3 前端（根目录 `src/`、`package.json`、`vite.config.js`、`Dockerfile`、`deploy/Caddyfile` 原样保留）作为唯一业务/门户前端；RuoYi 新后端提供 `/api/v1/**` 业务契约与 `/api/v1/auth/*` 认证兼容层。**
   - 前端 37 个视图、38 个组件、约 200 个 API 调用、SSE 流式 AI、上传、401 静默刷新、路由守卫全部可以零改或近零改动保留；
   - 当前前端是纯静态 SPA + 同源 `/api` 代理，本来就不依赖 RuoYi 的 Thymeleaf、JSP 或 `/getRouters`，把它放进 RuoYi 项目**没有结构性障碍**；
   - 它已经在 `Dockerfile` / `compose.yaml` / `.github/workflows/ci-images.yml` 里独立构建为 `openlims-web` 容器，最小改动是"只换后端镜像与代码，不动 web 链路"。

2. **`ruoyi-ui` 不作为主前端，也不进现有 `package.json`。** 它是 Vue 2.6 + Element UI 2.15 + Vue CLI 4（webpack 4）的 64 个视图 / 316 个源文件的后台套件，只能承接"系统管理/监控/工具"这类若依后台页；若拿它当唯一前端，等于把 37 个 Vue3 业务页面重写成 Vue2，代价不可接受。建议定位为**第二阶段的可选独立后台 SPA（如 `/admin-ui/`）或页面/交互参考**。

3. **认证对接：推荐"后端兼容层保留 `/api/v1/auth/*` 契约"，而不是让 Vue3 前端改接 RuoYi 原生 `/login`、`/getInfo`、`/getRouters`。** 原因：
   - 前端刷新页面靠 **HttpOnly Cookie + `POST /api/v1/auth/refresh`** 恢复会话（`src/services/authApi.js:17-31,538-556`），RuoYi 原生只有 30 分钟滑窗的 Redis 单 JWT（`R/ruoyi-framework/.../TokenService.java:138-160`），**没有 refresh token**；
   - 前端 token 只存内存（`authApi.js:500-505`），不落 localStorage/Cookie；RuoYi 把 token 写进可被 JS 读取的 `Admin-Token` Cookie（`R/ruoyi-ui/src/utils/auth.js:1-15`）；
   - 前端是**静态路由 + 4 个角色字符串**（`TEACHER/CORE_STUDENT/MEMBER/VISITOR`），不消费 `/getRouters` 的动态菜单；接 RuoYi 原生认证仍需改 `authApi.js` 核心安全文件、`AuthView.vue` 加滑块验证码、`router/index.js` 守卫，却换不来任何菜单收益；
   - RuoYi 原生认证**必须有 Redis**（`CaptchaRedisService`、`TokenService`）且验证码默认开启（`SysConfigServiceImpl.selectCaptchaEnabled` 空值默认 `true`），而 OpenLIMS 当前 `compose.yaml` 没有 Redis、登录没有验证码（`src/views/AuthView.vue:17,50`）。兼容层可以按需关闭业务登录的验证码；直接切原生认证会立即打断现有登录页。

4. **RuoYi 原生 `/login`、`/getInfo`、`/getRouters` 不必删除**：保留给后续接入的 `ruoyi-ui` 后台 SPA。但两条认证链要**共享同一套账号身份**（`sys_user` ↔ OpenLIMS `account`，同一 BCrypt 密码），并明确"业务前端用 `/api/v1/auth/*` 无状态 JWT + refresh cookie，管理端用 RuoYi 原生 Redis 会话 + HS512 JWT"的边界；不要试图让一枚 token 同时通过两套过滤器（两套算法、密钥、声明、过期语义都不同）。

5. **分阶段**：P0 契约冻结 + `ruoyi-ui` 构建 spike → P1 业务前端零改动接 RuoYi 兼容后端（含 Redis、认证、API 兼容、联调）→ P2 后台系统管理只读优先接入（操作/登录日志 → 用户/角色/菜单 → 字典/参数/通知 → 定时任务/监控）→ P3 统一账号与后台入口，按收益决定是否上线 `ruoyi-ui` 或只保留 OpenLIMS 自带 `AdminLayout`。

6. **红线**：公开门户（`/`、`/members/:id`、`/competition-results/:id`、`/discussions`）与匿名接口（`/api/v1/public/**`、`GET /api/v1/discussions/**`、`/actuator/health`）不得被 RuoYi 登录重定向或 `getRouters` 菜单取代；`ruoyi-ui` 的 `sys_menu` 只放后台页面，不登记业务前端路由；两张前端产物不混在同一个 `package.json` 里构建。

---

## 1. 当前 OpenLIMS 前端盘点

### 1.1 技术栈与脚本（`package.json`）

| 维度 | 现状 | 证据 |
| --- | --- | --- |
| 运行时 | Node `>=22.13.0`；本机 `v22.15.1` / npm `10.9.2`；`packageManager: npm@10.9.7`；ESM | `package.json:6-10` |
| 框架 | Vue `^3.5.13` + Vue Router `^5.2.0`（`createWebHistory`）；无 Pinia/Vuex，状态用 `reactive` 模块单例 | `package.json:30-31`；`src/router/index.js:1,187`；`src/services/authApi.js:6-11` |
| UI/样式 | 无 Element/Ant 等组件库；Tailwind CSS `^4.3.3`（`@tailwindcss/vite` 仅编译）+ 大量手写 CSS；`@lucide/vue` 图标；`motion` 动效；`three` 3D（首页模型） | `package.json:23-29,36-43` |
| 富文本/内容 | `@tiptap/* 3.31.3`（讨论板等） | `package.json:22-27` |
| 构建 | Vite `^8.0.13` + `@vitejs/plugin-vue ^6.0.2`；ESLint 10 + Prettier | `package.json:13-19,36-43` |
| 脚本 | `dev: node scripts/start-dev.js`（包装 Vite，默认 5173）；`build: vite build`；`lint: eslint . --max-warnings=0`；`check: lint && format:check && build` | `package.json:12-19` |
| 测试 | 前端无单元测试脚本；CI 只跑 `npm run check`（`npm ci` 后） | `.github/workflows/ci-images.yml:14-30` |

### 1.2 构建、代理与部署

- **`vite.config.js`**：`loadEnv(mode, cwd, '')` 读取 `VITE_UI_PRESET`（默认取 `config/appearance.json` 的 `defaultPreset`），在 `transformIndexHtml` 中把 `%LAB_name%/%LAB_description%/%LAB_favicon%/%LAB_shareImage%` 替换为 `config/branding.json` 的值并注入外观 CSS 变量（`vite.config.js:13-51`）；开发服务器 `host 0.0.0.0`、`port 5173`、`strictPort: true`，代理 `/api` 与 `/actuator` 到 `http://127.0.0.1:8080`（`vite.config.js:57-66`）。无自定义 `base`/`outDir`，产物在 `dist/`。
- **`index.html`**：`<html lang="zh-CN">`，标题/描述/分享图用 `%LAB_*%` 品牌占位符；内联脚本在首帧前从 `localStorage['openlims-theme']` 恢复明暗主题（`index.html:2-21`）。`public/` 放 `models/`（three 模型）、`sponsors/`、`logo-variants/`、`og.*` 等静态资源。
- **`Dockerfile`**：`FROM node:22-alpine AS build` → 只复制 `package.json package-lock.json`、`index.html vite.config.js config public src` → `ARG VITE_UI_PRESET` + `npm run build` → `FROM caddy:2.11-alpine`，复制产物到 `/srv`（`Dockerfile:1-16`）。
- **`deploy/Caddyfile`**：`/api/*` → `reverse_proxy api:8080`；`/actuator/health` → `api:8080`；其余静态 + `try_files {path} /index.html` SPA 回退；带 `X-Frame-Options DENY`、HSTS 等安全头；哈希静态资源 immutable、指纹可缓存。**没有 `/prod-api/` 前缀，没有 `/admin` 静态目录。**
- **`compose.yaml`**：`mysql:8.4`（库 `openlims`）、`api`（`OPENLIMS_*` 环境变量、上传卷、`read_only`、`/actuator/health` 健康检查）、`web`（`openlims-web`，80/443，唯一公网入口）、可选 `pgvector`（AI profile）。**无 Redis**（`compose.yaml:10-108`）。
- **`.env.example`**：`VITE_API_BASE_URL` 默认留空（同源由 Vite/Caddy 代理 `/api`）；`VITE_UI_PRESET=general`。
- **CI** `.github/workflows/ci-images.yml`：`test` job 用 Node 22 + `npm ci` + `npm run check`，再 Java 21 跑 `./mvnw -B test`；`images` job 构建 `openlims-web`（`Dockerfile`）与 `openlims-api`（`backend/Dockerfile`），并传 `VITE_UI_PRESET`。
- **`scripts/start-dev.js`**：包装 Vite CLI，读取 `git rev-parse --short HEAD` 打印版本，默认 5173 并检测端口占用。

> 小结：前端是标准静态 SPA，**运行时只认两件事：静态资源可回退到 `index.html`；同源 `/api/*` 能打到后端**。与 RuoYi 结合时，这两条必须原样保留。

### 1.3 路由表与守卫（`src/router/index.js`）

**形态**：`createWebHistory()`；全部路由**静态声明**，业务页面基本懒加载；`scrollBehavior` 同路径保留滚动位置、离开 120ms 后新页回顶（`src/router/index.js:186-195`）；无动态 `addRoute`、无 `getRouters`、无菜单表。

| 域 | 路径（name） | 组件 / 重定向 | `meta` / 允许角色 | 行号 |
| --- | --- | --- | --- | --- |
| 公开门户 | `/`、`/members/:profileId`、`/competition-results/:competitionId`、`/discussions` | `PublicHomeView`、`PublicMemberView`、`PublicCompetitionView`、`DiscussionView` | 无 `meta.roles` → 匿名可进 | `:7-13,112` |
| 认证 | `/login`、`/register`（`login`/`register`） | `AuthView` | `guest: true` | `:14-15` |
| 登录后重定向 | `/today` → `/profile` | redirect | `[TEACHER,CORE_STUDENT,MEMBER]` | `:17-21` |
| 成员/个人 | `/profile`、`/profile/edit` | `ProfileView`、`ProfileEditView` | 同上 | `:23-33` |
| 资料补全 | `/complete-profile` | `ProfileCompletionView` | `['MEMBER']` + `allowIncompleteQualification: true` | `:35-39` |
| 业务（成员+管理员） | `/points`、`/fund`、`/projects`、`/projects/:projectId`、`/tasks`、`/tasks/:assignmentId`、`/tasks/:assignmentId/subtasks/:subtaskId`、`/bounties`、`/bounties/:taskId`、`/equipment`、`/competitions`、`/competitions/new`、`/competitions/:competitionId/edit` | `PointsLeaderboardView`、`FundView`、`ProjectsView`、`ProjectWorkspaceView`、`TasksView`、`TaskDetailView`、`TaskSubtaskView`、`BountyBoardView`、`BountyDetailView`、`EquipmentHubView`、`CompetitionsView`、`CompetitionFormView` | `[TEACHER,CORE_STUDENT,MEMBER]` | `:41-123` |
| 管理/自建 | `/projects/new` | `ProjectCreateView` | `[TEACHER,CORE_STUDENT]` | `:59-63` |
| 访客招新 | `/application`、`/application/subtasks/:subtaskId` | `RecruitmentView`、`OnboardingSubtaskView` | `['VISITOR']` | `:126-136` |
| 消息 | `/inbox` | `InboxView` | `[TEACHER,CORE_STUDENT,MEMBER,VISITOR]` | `:138-142` |
| 管理端（持久化壳） | `/admin` → `AdminLayout`，children：`''`（`admin-overview`）、`members`、`points`、`recruitment`、`tasks`、`tasks/onboarding`→`/admin/tasks?type=onboarding`、`tasks/:taskId/progress`、`bounties`→`/admin/tasks?type=bounty`、`bounties/:taskId/claims`、`achievements`、`homepage`、`ai` | `AdminOverviewView`、`AdminMembersView`、`AdminPointsView`、`AdminRecruitmentView`、`AdminTaskManagementView`、`AdminTaskProgressView`、`AdminBountyClaimsView`、`AdminAchievementsView`、`AdminHomepageView`、`AdminAiPlatformView`、`AdminOnboardingTaskView` | 父路由 `[TEACHER,CORE_STUDENT]` | `:145-181` |
| 兜底 | `/:pathMatch(.*)*` → `/` | redirect | — | `:183` |

**全局守卫**（`src/router/index.js:197-227`）：
1. 每个导航先 `await restoreSession()`（仅首次真正发 `POST /api/v1/auth/refresh`，单飞缓存，`authApi.js:17-31`）；
2. `meta.roles` 且未登录 → `{ path: '/login', query: { redirect: to.fullPath } }`（`:201`）；
3. 已登录但 `role` 不在 `meta.roles` → `VISITOR → /application`，其余 → `/profile`（`:197-205` 附近）；
4. `MEMBER` 访问含 `MEMBER` 的角色路由时，若 `authState.memberQualificationComplete !== true` 则 `await getOwnProfile()`：失败回 `/login?redirect=…`；资料不全强制 `/complete-profile?redirect=…&retry=1`；已完成则放行；在 `/complete-profile` 上已完成会 `safeMemberRedirect(redirect) || '/profile'`（`:206-221`）；
5. `safeMemberRedirect` 只接受以 `/` 开头且非 `//`、非 `/complete-profile` 的站内路径（`:223-227`）；
6. chunk 懒加载失败 `router.onError` 用 `sessionStorage['openlims-route-chunk-recovery']` 防循环地 `location.replace` 重试一次（`:229-246`）。

**关键含义**：
- 客户端授权只认 `authState.account.role` 的 4 个字符串（`src/router/index.js:197-221`）+ `meta.roles`，**不读 `account.permissions`、不读菜单、不调用 `/getInfo` 或 `/getRouters`**。
- `systemAdmin` 只用于"显示后台入口/后台按钮"（`src/components/PortalShell.vue:71`、`src/components/CommandPalette.vue:41`、`src/views/CompetitionsView.vue:84`、`src/views/ProjectsView.vue:61`、`src/views/ProjectWorkspaceView.vue:521`、`src/views/EquipmentHubView.vue:30`）；语义来自 `Role.isSystemAdmin()`（`TEACHER || CORE_STUDENT`，`backend/src/main/java/cn/openlims/platform/identity/model/Role.java:35-37`）。
- `account.permissions`、`memberProfileAvailable`、`recruitmentApplicationAvailable` 在当前 `src/` 中**没有被引用**（grep 仅命中 `systemAdmin`），但属于登录响应 DTO，兼容层仍应原样返回以免后端或未来页面依赖。
- 登录成功默认落点：`safeRedirectPath(route.query.redirect)`，否则 `VISITOR → /application`，其余 `→ /profile`（`src/views/AuthView.vue:48-52`）。
- **所以 RuoYi 侧最关键的兼容点是 `AccountView` 的字段与角色枚举，而不是菜单。**

### 1.4 API 客户端与会话契约（`src/services/authApi.js` 等）

**基础配置**
- `apiBaseUrl = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '')`（`authApi.js:3`）；默认空串 = 同源 `/api/v1/...`。
- 旧的 `sessionStorage['openlims_access_token']` 已弃用并在启动时清除（`authApi.js:4,15,530`）。
- `authState = reactive({ token, account, ready, memberQualificationComplete })`（`authApi.js:6-11`）。

**请求封装**

| 封装 | 行为 | 证据 |
| --- | --- | --- |
| `apiRequest(path, options)` | JSON 请求；默认 `Accept: application/json`、有 body 时 `Content-Type: application/json`；`authenticated !== false` 时带 `Authorization: Bearer <token>`；`optionalAuthentication` 用于公开讨论（未登录不触发 refresh）；经 `fetchWithRefresh` 发出；成功返回 `payload?.data ?? null` | `authApi.js:446-475` |
| `formRequest(path, options)` | `multipart/form-data`（不手写 Content-Type）；其余同上（带 token、401 刷新、解包 `data`、抛 `ApiError`） | `authApi.js:477-498` |
| `getAuthenticatedFile(path)` | 带 `Authorization` 拉取 blob，用于受保护证书/报名附件（`AdminAchievementsView.vue:138`、`CompetitionsView.vue:49`、`CompetitionFormView.vue:125`） | `authApi.js:269-275` |
| `fetchWithRefresh(url, init, authenticated)` | `credentials: 'include'`；先带当前 token 发；HTTP `401` 且需要认证时：若 token 为空或仍等于发出时的 token → `await refreshSession()`（并发单飞）；失败 `clearSession()` 返回原 401；成功后用新 token 重放**一次**；不二次重试 | `authApi.js:558-578` |
| `refreshSession()` | `POST ${apiBaseUrl}/api/v1/auth/refresh`，`credentials:'include'`，无 body、无 Authorization；非 2xx 抛 `登录状态不可恢复`；`sessionEpoch` 防止退出后回写；成功 `setSession(payload.data)` | `authApi.js:538-556` |
| `restoreSession()` | 首次执行 `await refreshSession()`，失败 `clearSession()`，`finally ready = true`；之后直接返回（刷新页面/初次进入的会话恢复） | `authApi.js:17-31` |
| `streamAiChat()` | **裸 `fetch`** `POST /api/v1/ai/chat/stream`，`credentials:'include'`，`Accept: text/event-stream`，带 `Authorization: Bearer`；解析 SSE `event:`/`data:`；**不走 `fetchWithRefresh`，401 不做静默刷新/重试** | `src/services/equipmentAiApi.js:199-234` |
| `login` / `register` / `logout` / `changeOwnPassword` | `POST /api/v1/auth/login`（`{username,password,rememberMe}`）、`POST /api/v1/auth/register`（`{username,password}`，后端隐含 `rememberMe`? 前端只传两项）、`POST /api/v1/auth/logout`（`credentials:'include'`，不带 token）、`PUT /api/v1/auth/password` | `authApi.js:33-64` |
| 错误类 | `ApiError extends Error { fields = {}, status = 0 }` | `authApi.js:580-586` |

**响应包络（与 RuoYi 完全不同）**

| 场景 | OpenLIMS 现状（前端依赖） | RuoYi 参考（默认） |
| --- | --- | --- |
| 成功 | HTTP 2xx；`{ "data": <payload>, "meta": { "apiVersion": "v1", "generatedAt": "..." } }`；`apiRequest` 返回 `payload.data` | HTTP 200；`{ "code": 200, "msg": "操作成功", "data": ... }`（部分接口把 `token`/`user`/`roles`/`permissions` 放在顶层而非 `data`，如 `/login`、`/getInfo`） |
| 失败 | HTTP 4xx/5xx；`{ "message": "...", "fields": {"field": "提示"}, "timestamp": "..." }`；前端按 **HTTP 状态码** 判断成功/401/403，`fields` 用于表单逐字段错误 | HTTP 200 + body `code`（401/500/601/…）；`/login` 失败也是 HTTP 200 + `code`；认证失败 `AuthenticationEntryPointImpl` 用 `ServletUtils.renderString(response, JSON.toJSONString(AjaxResult.error(401, msg)))`，**不设置 HTTP 状态**（`R/ruoyi-framework/.../security/handle/AuthenticationEntryPointImpl.java:25-32`） |
| 业务码 | 无 `code` 字段 | `AjaxResult`：`code/msg/data`（`R/ruoyi-common/.../AjaxResult.java:18-24,41-58`） |
| 401 处理 | `response.status === 401` → 静默 refresh → 重放一次 → 仍失败 `clearSession()`；401 后路由守卫回登录页 | `res.data.code === 401` → `MessageBox.confirm('登录状态已过期…')` → reload 到登录页；HTTP 状态根本不会触发前端刷新逻辑（`R/ruoyi-ui/src/utils/request.js:75-108`） |
| 成功解包 | `payload?.data ?? null` | 返回整个 `res.data`，调用方自行取 `res.data` / `res.rows` / `res.token` |

**CSRF/Cookie**：refresh token 是 `HttpOnly` Cookie，名为 `openlims_refresh_token`，`path=/api/v1/auth`，`SameSite=Lax`，`secure` 由配置决定；`rememberMe` 为真时 `Max-Age=refreshTtl`，否则为会话 Cookie（`backend/src/main/java/cn/openlims/platform/identity/controller/AuthController.java:29,99-109`）。前端 `credentials:'include'` 依赖同源（或正确 CORS+credentials）。

**结论**：现有前端是一套**以 HTTP 状态码 + `{data, meta}` 为契约、以 HttpOnly refresh cookie 为会话续期**的自洽体系，与 RuoYi 默认的 `{code,msg,data}` + Cookie token 不兼容。这是迁移中比"菜单/布局"重要得多的适配面。

### 1.5 页面 / 组件 ↔ 业务模块对应

`src/` 共 115 个文件（assets 4、components 38、composables 6、config 1、router 1、services 13、styles 7、views 37，另有 `App.vue`、`main.js` 及根级样式 `admin.css/portal.css/presets.css/refinement.css/style.css/theme.css`）。`App.vue` 全局挂载 `RouterView` 过渡、`RepositoryFooter`（首页隐藏）、`SubmissionFeedbackModal`、`ConfirmDialog`、`ToastHost`、`CelebrationHost`、`CommandPalette`（`src/App.vue:2-17`）。

| 业务域 | 页面（`src/views/`） | 主要 API 端点族 | 角色 |
| --- | --- | --- | --- |
| 公开门户/展示 | `PublicHomeView`、`PublicMemberView`、`PublicCompetitionView` | `/api/v1/public/home`、`/public/member-profiles*`、`/public/competitions*`、`/public/news`、`/public/project-teams`、`/public/fund/summary`、`/discussions/authors/:id`、`/public/{member-profiles/:id/points}`（`src/services/publicApi.js:6-70,240`） | 匿名（讨论读） |
| 认证/资料 | `AuthView`、`ProfileView`、`ProfileEditView`、`ProfileCompletionView` | `/api/v1/auth/*`、`/member/profile*`（含 qualification、showcase、avatar、points）、`/recruitment/me*` | 按路由 |
| 积分/基金 | `PointsLeaderboardView`、`FundView` | `/points/rules`、`/points/leaderboard?period=`、`/points/preview`、`/member/points`、`/fund*`、`/admin/points/*`、`/admin/overview` | 成员读；`FUND_MANAGE`/管理员写 |
| 项目团队 | `ProjectsView`、`ProjectCreateView`、`ProjectWorkspaceView` | `/projects*`（含 team/cover/member-options）、`/admin/members/*` 选择器 | 成员读，管理员/负责人写 |
| 任务（普通/新手/悬赏） | `TasksView`、`TaskDetailView`、`TaskSubtaskView`、`BountyBoardView`、`BountyDetailView` | `/tasks*`、`/bounties*`（claim/abandon/confirm-received）、`/admin/tasks*`（publish/close/assignments/review/progress/subtasks/audience-preview/onboarding*）、`/admin/bounties*`、`/admin/points/grants`+reversal、`/admin/members/core-students` | 成员/管理员；到期结算由后端定时任务 |
| 设备与 AI | `EquipmentHubView`、`AdminAiPlatformView` | `/api/v1/equipment*`、`/admin/equipment*`（借还/工单/耗材/日志）、`/ai/*`、`/admin/ai/*`（模型、知识库、文档、分段、skills、monitor、sessions、`chat/stream` SSE）（`src/services/equipmentAiApi.js:11-200`） | `EQUIPMENT_ACCESS/AI_USE`；管理员 |
| 竞赛与成果 | `CompetitionsView`、`CompetitionFormView`、`AdminAchievementsView` | `/competitions*`（含 certificate/images/registration/countdown）、`/admin/achievements/*`、`/admin/homepage/*` | 成员读；管理员审核/维护 |
| 讨论板 | `DiscussionView` | `/discussions*`（列表匿名；发帖/回复/点赞/置顶需登录） | `DISCUSSION_ACCESS`；管理员置顶 |
| 招新 | `RecruitmentView`、`OnboardingSubtaskView`、`AdminRecruitmentView`、`AdminOnboardingTaskView` | `/recruitment/me*`、`/recruitment/interviews*`、`/admin/recruitment/*`（阶段/面试/场次/转正/面试官）、`/admin/tasks/onboarding*` | VISITOR 申请；管理员 |
| 消息/通知 | `InboxView`（+ `NotificationCenter` 组件） | `/notifications*`、`/notifications/visibility`、`/admin/notifications/melina-visibility` | 全体登录角色 |
| 后台管理壳 | `AdminLayout` 下的 10 个内容视图（概览、成员、积分、招新、任务管理、任务进度、悬赏履约、成果审核、首页配置、AI 平台） | `/api/v1/admin/**` | `TEACHER/CORE_STUDENT` |
| 通用交互 | `AdminLayout`、`AdminDrawer`、`CommandPalette`、`AiCopilotDrawer`、`InterviewSessionManager`、`TaskSupplementMembers`、`OnboardingTaskPanel`、`SubtaskWorkspace`、`PointsHeatmap`、`HomepageDeadlineConveyor`、`ResearchVisual`、`PortalShell`、`MelinaMascot` 等（38 个组件） | 组合调用上述 API | — |

> 规模说明：`src/services/authApi.js` 单文件 842 行、约 200 个导出封装（认证、成员、积分、项目、竞赛、招新、通知、讨论、任务、悬赏、基金、设备、AI），`equipmentAiApi.js` 另有设备/AI 约 40 个（`authApi.js:96-839`、`equipmentAiApi.js:11-200`）。这就是"业务前端不可能用 ruoyi-ui 重写"的量化依据。

### 1.6 迁移时前端对后端的硬约束（契约清单）

后端换成 RuoYi 后，要让 Vue3 前端"零改/近零改"，以下 9 条必须成立：

1. **路径前缀**：所有 JSON 业务接口仍在 `/api/v1/**`；SSE 仍在 `/api/v1/ai/chat/stream`；健康检查 `/actuator/health`（Caddy 依赖）。RuoYi 的 `/login`、`/getInfo`、`/getRouters`、`/system/**`、`/monitor/**` 是额外路径，**不能通过改 context-path（如 `/prod-api`）来承接 `/api/v1`**——否则 `authApi.js:3`、SSE URL、`AuthController` 的 Cookie `path=/api/v1/auth`、Caddy 路由、`.env` 会连锁变化。
2. **包络**：成功 `HTTP 2xx + {data, meta}`；失败 `HTTP 4xx/5xx + {message, fields, timestamp}`，**401 必须是 HTTP 401**，否则 `fetchWithRefresh` 的静默续期失效（`authApi.js:558-578`）。不要直接复用 `AjaxResult` 的 `{code,msg,data}` 与 HTTP 200 的 401。
3. **`Authorization: Bearer <accessToken>`** 同时用于普通请求与 SSE 裸 fetch；`/api/v1/auth/{login,register,refresh,logout}` 及公开接口不带 token 也能访问。
4. **刷新机制**：`POST /api/v1/auth/refresh` 无 body，凭 `openlims_refresh_token` HttpOnly Cookie（`path=/api/v1/auth`, `SameSite=Lax`, `HttpOnly`, `secure` 按环境）；响应为 `{data:{accessToken, tokenType, expiresAt, account}}` 并轮换 Cookie。前端只在内存保存 access token。
5. **`AccountView` 形状**：`{id, username, role, permissions, systemAdmin, memberProfileAvailable, recruitmentApplicationAvailable, displayName, avatarUrl}`（`backend/.../identity/api/AuthModels.java:45-56`），`role ∈ {TEACHER, CORE_STUDENT, MEMBER, VISITOR}`，`systemAdmin = role ∈ {TEACHER, CORE_STUDENT}`；缺 `systemAdmin` 会导致后台入口消失，缺 `role` 会导致守卫全部重定向。
6. **会话恢复**：刷新页面时先 `POST /api/v1/auth/refresh`；若 RuoYi 后端改用纯内存/Redis token 而不认 refresh cookie，所有受保护页面会立刻掉回 `/login`。
7. **表单错误字段**：`fields` 为 `{字段名: 中文提示}`，`AuthView` 等依赖它做逐字段提示；失败 `message` 为可展示中文。
8. **SSE**：不得在网关做响应缓冲；`text/event-stream` 原样透传；401 需前端另行处理（现无刷新重试）。
9. **上传与受保护文件**：`multipart/form-data` 上传、带 Bearer 的 blob 下载、以及 `avatarUrl`/封面/证书等静态资源 URL 必须继续可达（Caddy 目前只代理 `/api/*` 与 `/actuator/health`）。RuoYi 的 `/profile/**`、`/common/upload` 不是现有前端会用到的路径，需要映射。

---

## 2. 参考 `ruoyi-ui` 盘点

### 2.1 技术栈与规模

| 维度 | 参考 `ruoyi-ui` | 证据 |
| --- | --- | --- |
| 框架 | Vue `2.6.12` + Vue Router `3.4.9` + Vuex `3.6.0` + `@vue/composition-api` | `R/ruoyi-ui/package.json:54,57,59`；`R/ruoyi-ui/src/main.js:1-4` |
| UI | Element UI `2.15.14`（全量 `Vue.use(Element)`）、SCSS 主题 | `package.json:40`；`src/main.js:8-9,79-81` |
| 请求/工具 | axios `0.28.1`、js-cookie `3.0.1`、jsencrypt、nprogress、echarts 5.4、quill 2、sortablejs、screenfull、splitpanes、vue-count-to、vue-cropper、vuedraggable、fuse.js 等 | `package.json:35-59` |
| 构建 | `@vue/cli-service 4.4.6`（webpack 4 体系）+ `sass 1.32.13` + `sass-loader 10.1.1`；`dev: vue-cli-service serve`，`build:prod: vue-cli-service build` | `package.json:7-11,63,68-69` |
| 路由 | `vue-router` history 模式；`constantRoutes`（登录/注册/404/401/首页重定向等）+ `dynamicRoutes`（带 `permissions` 的演示动态路由）+ `getRouters` 返回的异步路由 | `R/ruoyi-ui/src/router/index.js:32,109,222-225` |
| 规模 | `src/views` **64** 个 `.vue`：`ai 14`、`system 16`、`tool 13`、`monitor 9`、`dashboard 5`（纯图表子组件，首页为 `views/index.vue`、`index_v1.vue`）、`error 2`，另有 `login/register/redirect` 等根级 5 个；`src/components` **39** 个 `.vue`；`src/` 共 **316** 文件 | 本次实测统计 |
| 其它 | 全局挂载分页、字典、文件/图片上传、富文本、代码编辑器等 10+ 组件与 `v-hasPermi`/`v-hasRole` 指令、`plugins`（下载、缓存、模态框、Tab 等） | `src/main.js:16-17,25-68` |

**模块清单**（决定接入时哪些后端模块必须保留）：
- `system`（16）：`config`、`dept`、`dict`（index/data）、`menu`、`notice`、`post`、`role`（index/authUser/selectUser）、`user`（index/authRole/profile/index/resetPwd/userAvatar/userInfo）→ 依赖 `ruoyi-system` + `ruoyi-admin` 的 `system/*` 控制器 + `sys_*` 表。
- `monitor`（9）：`cache`（index/list）、`druid`、`job`（index/log）、`logininfor`、`online`、`operlog`、`server` → 依赖 `ruoyi-quartz`（job）、Druid、Redis（online/cache）、Spring Boot Admin/Actuator（server）、`sys_oper_log`/`sys_logininfor`。
- `tool`（12 个文件、3 个页面）：`build`（表单构建器，含 6 个对话框/面板子组件）、`gen`（代码生成，含 5 表单子组件）、`swagger` → 依赖 `ruoyi-generator`、springdoc/Swagger；**开发工具，不建议作为生产菜单暴露**。
- `ai`（14）：`agent`（aiChat/aiFlowChat/difyChat/index）、`agent_flow`、`agent_tool`、`chatLog`、`difyApi`、`knowledgeBase`（index/data）、`mcp`、`model`、`skill` → 依赖 `ruoyi-ai` 与 Python/中间件扩展；**本次若剥离 AI 扩展，这些菜单与 `sys_menu` 数据必须一并去掉**，否则 `getRouters` 下发的 `component` 在 `ruoyi-ui/src/views` 中找不到会白屏。
- `dashboard`（5 个纯 ECharts 组件）+ `views/index.vue`、`index_v1.vue`：若依风格首页，与 OpenLIMS 公共门户品牌/内容完全不同，**不能作为门户首页**。

### 2.2 路由 / 权限 / 菜单来源（与 OpenLIMS 的根本差异）

- **全局守卫** `R/ruoyi-ui/src/permission.js:18-63`：`router.beforeEach` 中 `NProgress.start()`；有 token（Cookie `Admin-Token`）且尚未有角色 → `store.dispatch('GetInfo')` → `store.dispatch('GenerateRoutes')`（内部 `getRouters()`）→ `router.addRoutes(accessRoutes)` → `next({ ...to, replace: true })`；白名单 `['/login','/register','/ai-chat/**','/dify-chat/**','/ai-flow-chat/**']`；无 token 且不在白名单 → `/login?redirect=<fullPath>`；已登录去 `/login` → 重定向 `/`。
- **菜单 = 数据库**：`store/modules/permission.js:33-45` 调 `getRouters()`，把后端 `SysMenu` 树转成路由；`filterAsyncRouter` 把字符串组件名 `Layout`/`ParentView`/`InnerLink` 映射到真实组件，其余 `loadView(route.component)` 动态 `import('@/views/...')`（`:56-74,113`）；侧边栏来自 `sidebarRouters`（`store/getters.js:19`）。
- **按钮级权限**：`v-hasPermi` / `v-hasRole` 指令 + `store.getters.permissions`，来自 `/getInfo` 的 `permissions`/`roles`（`R/ruoyi-framework/.../web/controller/system/SysLoginController.java:73-94`；`R/ruoyi-ui/src/store/modules/user.js:62-79`）。
- **对照**：OpenLIMS 是 `meta.roles` 静态路由 + 服务端 `@PreAuthorize` 方法级校验；`ruoyi-ui` 是"菜单表决定能进哪些页 + 按钮权限串决定能点哪些按钮"。二者不是同一套授权模型。若保留 Vue3 业务前端，**不需要也不应该**把它的 37 个路由写入 `sys_menu`。

### 2.3 请求 / 响应拦截与登录态

- `R/ruoyi-ui/src/utils/request.js:17-20`：axios `baseURL = process.env.VUE_APP_BASE_API`（生产 `/prod-api`，由 nginx 去掉前缀后转发到 `ruoyi-admin:8080/`，`R/nginx.conf` 的 `/prod-api/` 块）；`timeout: 600000`。
- 请求拦截 `:24-30`：`getToken()`（`Cookies.get('Admin-Token')`，`src/utils/auth.js:3-15`）存在且 `!config.headers.isToken` 时加 `Authorization: 'Bearer ' + token`。
- 响应拦截 `:75-108`：以 **业务 `res.data.code || 200`** 为准，不看 HTTP 状态：`401` → 单例 `MessageBox.confirm('登录状态已过期…重新登录')` → `location.reload()`；`500` → `Message.error(msg)` 并 reject；`601` → warning；其它 → `Notification.error`；blob 响应单独处理（`:117-148`）。
- **登录态**：`store/modules/user.js:45-60` `Login` 调 `/login`（`api/login.js:4-20`，`{username,password,code,uuid}`），把 `res.token` 写入 Cookie `Admin-Token`；`GetInfo`（`:62-90`）调 `/getInfo` 取 `user/roles/permissions`，把 `userName/nickName/avatar` 存入 Vuex，并把头像拼成 `${VUE_APP_BASE_API}${avatar}`；`LogOut` 调 `/logout` 并清 token。**token 可被 JS 读取、无 refresh token、无静默续期；30 分钟滑窗由服务端 `TokenService.verifyToken` 决定（剩余不足 20 分钟刷新 Redis 有效期，`TokenService.java:138-160`）**。
- 与 1.4 的差异已列于 1.4 的包络表：**HTTP 状态 vs body.code、`{data}` vs 顶层字段、Bearer + 内存 vs Cookie、refresh cookie vs 无 refresh**。

### 2.4 登录与验证码流程（参考实现，不是 OpenLIMS 现状）

- 登录页 `R/ruoyi-ui/src/views/login.vue`：表单仅 `username/password/rememberMe`；**没有传统图形验证码**，而是 `aj-captcha` 的**滑块拼图**组件 `<Verify :captchaType="'blockPuzzle'" :mode="'pop'" @success="capctchaCheckSuccess">`（`:16-22`）；`handleLogin` 校验表单后 `this.$refs.verify.show()`（`:117-123`）；成功后回调把 `params.captchaVerification` 写入 `loginForm.code`，再 `store.dispatch('Login', loginForm)`（`:89-106`）。登录成功 `$router.push(redirect || '/')`。默认表单直接预填 `admin / admin123`（`:54-56`），`register: false`（`:73`）——这是演示便利，迁移上线前应去掉/调整。
- 验证码 API：`R/ruoyi-ui/src/components/Verifition/api/index.js:6,15` 调 `/captcha/get`、`/captcha/check`（`VerifySlide.vue:332-345` 生成 `captchaVerification`）。
- 后端：`SecurityConfig.java:110-111` 匿名放行 `/login`、`/register`、`/captchaImage`、`/captcha/get`、`/captcha/check` 等；`SysLoginService.java:70-72,112-121` 登录先 `validateCaptcha(username, code, uuid)`：当 `sys.account.captchaEnabled` 开启（缺省 **true**，`SysConfigServiceImpl.selectCaptchaEnabled`）时调用 anji `CaptchaService.verification(captchaVO.setCaptchaVerification(code))`，失败抛 `CaptchaException`；验证码缓存走 Redis（`CaptchaRedisService.java:13-46`，`application.yml` 的 `spring.redis` + `captcha` 配置、`captchaType: math`）。
- 由此可知：**直接把 RuoYi 原生登录暴露给现有 `AuthView.vue` 会失败**（OpenLIMS 登录请求没有 `code/uuid`，且 RuoYi 默认要求验证码）；若走兼容层，应让 `/api/v1/auth/login` 按 OpenLIMS 语义（无验证码或独立风控）校验，而 RuoYi 原生 `/login` 继续给后台 SPA 用（或把 `sys.account.captchaEnabled` 设为 `false` 并接受安全代价）。

### 2.5 构建与运行方式

- `.env.development`：`VUE_APP_BASE_API='/dev-api'`、`VUE_APP_WS_API='ws://127.0.0.1:8080/websocket/message'`；`.env.production`：`'/prod-api'`；`.env.staging`：`'/stage-api'`。`vue.config.js`：`publicPath '/'`、`outputDir 'dist'`、`assetsDir 'static'`、devServer `port 81`、`/dev-api` 代理到后端；含 `CompressionPlugin`、`chainWebpack`（`R/ruoyi-ui/vue.config.js:20-95`）。
- `R/Dockerfile-ui`：`FROM node:22 AS builder` → `COPY ruoyi-ui/` → `npm install --registry=https://registry.npmmirror.com` → `npm run build:prod` → `FROM nginx:latest`，`COPY nginx.conf /etc/nginx/`，`COPY --from=builder /build/dist /ruoyi-ui`，`EXPOSE 80`。
- `R/nginx.conf`：静态根 `/ruoyi-ui` + `try_files $uri $uri/ /index.html`；`/prod-api/` → `http://ruoyi-admin:8080/`（`proxy_buffering off`、300s 超时）；`/v3/api-docs/(.*)` → 后端。**没有 `/api/` 代理，也没有与 OpenLIMS Caddy 共享的路由。**
- 对比：`ruoyi-ui` 是"node:22 构建 + nginx 独立容器、`/prod-api` 前缀、80 端口"；OpenLIMS 是"node:22 构建 + Caddy 独立容器、同源 `/api`、80/443 唯一入口"。两个静态产物可以并存，但需在同一入口上显式分流。

### 2.6 直接作为管理端 UI 的代价评估

| 维度 | 评估 | 依据 |
| --- | --- | --- |
| 能否替代现有业务前端 | **不能**。它只有系统/监控/工具/AI 后台页，没有公开门户、个人主页、任务/积分/基金/项目/竞赛/招新/设备/AI 业务页；OpenLIMS `AdminLayout` 的 10 个业务管理视图（成员、积分、招新、任务、悬赏履约、成果审核、首页配置、AI 平台）在 `ruoyi-ui` 中无对应页 | 2.1 模块清单 vs 1.3/1.5 |
| 页面与代码量 | 64 个 views、39 个 components、316 个 src 文件；其中真正可复用为"系统管理"的约 `system 16 + monitor 9 + tool 13`，`ai 14` 属于被剥离扩展，`dashboard 5` 是纯图表子组件 | 本次实测统计；`R/ruoyi-ui/src/views/*` |
| 依赖与构建 | 30+ 依赖、Vue 2 / Element UI / Vue CLI 4 (webpack 4) / sass 1.32；无 `package-lock.json`、无 `node_modules`，`npm install` 解析不确定；`Dockerfile-ui` 用 `node:22` + `npm install` + `npm run build:prod`，未设 `NODE_OPTIONS` | `R/ruoyi-ui/package.json`；`R/Dockerfile-ui` |
| Node 22 兼容 | **高风险，需 spike**：本机 Node `v22.15.1` 实测 `crypto.createHash('md4')` 抛 `ERR_OSSL_EVP_UNSUPPORTED`；webpack 4 内容哈希依赖 md4，常见表现是 `npm run build:prod` 构建失败，需要 `NODE_OPTIONS=--openssl-legacy-provider`（Node 22 仍可能受旧版 `@vue/cli-service`/babel/eslint 传递依赖影响）或升级到 Vue CLI 5 / 换 Vite 模板。**未实测安装/构建**，不能直接承诺可构建 | 本机 `node -v` 输出 `v22.15.1`；`node -e "crypto.createHash('md4')"` 实测失败；`package.json:63,68-69`；`Dockerfile-ui` |
| 认证/权限模型 | Cookie token + Vuex + `getRouters` 动态菜单 + `v-hasPermi`，与 OpenLIMS 内存 token + refresh cookie + 静态角色路由不兼容；若双端并存需两套登录态（除非做 SSO/共享会话） | 2.2/2.3 |
| 品牌与门户 | 默认带若依 Logo、深色侧栏、`Copyright © 2025-2026 ruoyi-langchain4j` 登录页、`settings.js` 侧栏主题/tagsView；与 `config/branding.json`、`config/appearance.json`、明暗主题、多预设外观体系完全不同 | `views/login.vue:36-38`；`src/settings.js:1-55`；`vite.config.js:13-51` |
| 后端配套 | 系统管理页要求保留 `ruoyi-system`、`ruoyi-quartz`、`ruoyi-generator`、Druid、Actuator、Redis、`/common/upload`、`/profile/**` 静态映射等；剥 AI 易，剥这些"非 AI 核心"会牺牲后台页面本身 | 2.1；`R/nginx.conf`；`R/Dockerfile-ui` |
| 结论 | 适合作为**第二阶段可选独立后台 SPA**（挂在独立路径/子域），或者只借鉴其 `system/*` 页面与交互；**不适合作为唯一前端，也不建议在 P1 同步接入** | — |

---

## 3. 推荐落地方案

### 3.1 方案对比

| 方案 | 做法 | 业务页保留 | 前端改动 | 认证 | 新增基建 | 风险/工期 | 结论 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| A. 整包换 `ruoyi-ui` | 以 Vue2 ruoyi-ui 为唯一前端，重写 37 个业务页 | ❌ 全部重写 | 极大 | RuoYi 原生 | Redis 等 | 极高，不可接受 | 否决 |
| B1. 保留 Vue3 + **后端 `/api/v1` 兼容层**（推荐） | 根目录前端原样；RuoYi 后端保留 OpenLIMS API 契约与 `/api/v1/auth/*` 语义；RuoYi 原生 `/login` 等仅服务未来后台 | ✅ 全保留 | **0 改业务代码**（仅可选微调） | 兼容层：无状态 JWT + refresh cookie；RuoYi 原生：Redis 会话 | Redis（每增加一项后台页面都需要）、compose 加服务 | 中：主要工作量在后端 DTO/权限/包络映射；前端风险集中在角色/字段契约 | **采纳** |
| B2. 保留 Vue3 + **前端改接 RuoYi 原生认证** | `authApi.js` 改调 `/login`、`/getInfo`；token 写 Cookie；`AuthView` 加滑块；`router` 守卫改角色映射 | ✅ | 中高：改核心安全文件 + 登录页 + 验证码 + 测试 | RuoYi 原生（无 refresh、token 落 Cookie） | Redis | 中高：认证回归面大，安全姿态回退，`/getRouters` 仍用不上 | 不推荐首批；仅在"必须全站统一 RuoYi 会话"时考虑 |
| C. 双端并行（Vue3 业务 + `ruoyi-ui` 后台） | 两个 SPA、两套认证；Caddy 分 `/` 与 `/admin-ui/` | ✅ | 0（现有）；新增 `ruoyi-ui` 构建与改造 | 两套登录态 | Redis + nginx/Caddy 改造 + 构建管线 | 中：双端身份/会话不一致；ruoyi-ui 构建风险；维护两套 UI | **P2/P3 可选**，以 B1 为前置；不替代 B1 |

**推荐：B1 为主线，C 作为 P2 的可选增量。** 判断理由：
- 用户硬约束是"把架构换成若依、迁移现有功能"且"尽量保留现有 Vue3 业务界面（115 文件、完整业务页面）"。B1 让 **RuoYi 成为后端架构（认证/权限/MyBatis/菜单/系统管理）与运维体系**，OpenLIMS 前端继续作为面向用户的业务应用——架构替换发生在后端，业务体验零回归。
- 若把 37 个业务页重写成 Vue2（A）或先把认证切到 RuoYi 原生（B2），迁移风险都集中在用户最敏感的登录与业务界面；而收益（"用上若依菜单"）对现有静态路由体系并不成立。
- `ruoyi-ui` 的 64 个后台页在 P1 不是迁移目标；等到 P2 系统管理需求明确时，再决定"接入 ruoyi-ui 独立子应用"还是"在 OpenLIMS Vue3 中实现少量系统管理页"。

### 3.2 建议仓库布局（最小搬迁）

```
myJavaHomework/
├─ src/  public/  index.html  vite.config.js  package.json  package-lock.json   ← 现有 Vue3 前端原样保留（= RuoYi 项目中的前端应用）
├─ config/  deploy/Caddyfile  Dockerfile  compose.yaml  .github/workflows/     ← 现有构建部署链路保留（仅 compose 加 redis 等）
├─ ruoyi-admin/ ruoyi-framework/ ruoyi-system/ ruoyi-common/ ruoyi-quartz/ ...  ← 由参考项目迁入的 RuoYi 多模块（替代 backend/）
├─ ruoyi-admin/src/main/java/com/ruoyi/web/controller/openlims/…              ← 新增：/api/v1/** 业务控制器 + AuthCompatController
└─ ruoyi-ui/ （可选，P2）                                                      ← 仅当决定接入 RuoYi 管理端时放入；否则不引入
```

- **把 OpenLIMS 前端留在根目录**，而不是改名 `ruoyi-ui`：`package.json` 的 `name`、`package-lock.json`、`Dockerfile` 复制路径、CI、`scripts/start-dev.js`、`vite.config.js` 全都不变；"它在 RuoYi 项目中"由仓库根目录 + 部署编排列明即可。若团队要求目录名与 RuoYi 一致而搬到 `ruoyi-ui/`，属于纯路径改动：`Dockerfile:3-8`、`compose.yaml` 的 web build 配置（若启用 build 上下文）、`.github/workflows/ci-images.yml` 的 build context/Dockerfile 路径、`scripts/start-dev.js` 的 `projectRoot`/`viteCli` 相对路径、根 `package.json` 工作目录相关说明需同步；**没有业务收益，建议不搬**。
- **`backend/` 目录替换为 RuoYi 多模块**：`compose.yaml` 的 `api` 构建（`backend/Dockerfile` → RuoYi 的 Dockerfile/多模块 jar）、环境变量从 `OPENLIMS_*` 映射到 RuoYi 的 `spring.datasource.*`/`token.*`/`openlims.*`（或保留 `OPENLIMS_*` 做占位）；MySQL 库名仍 `openlims`，Flyway/迁移策略由后端文档给。前端只依赖 `api` 服务的 `/api/*` 与 `/actuator/health`，对 Java 包结构无感。
- **若同时引入 `ruoyi-ui`**：作为第二个静态产物独立构建，绝不复用根 `package.json`（Vue2 与 Vue3 依赖不可共存）；放 `admin-ui/` 或参考目录 `ruoyi-ui/`，Caddy 单独 `handle_path /admin-ui/*`。

### 3.3 认证对接：三条路径与推荐

#### 路径 1（推荐）：RuoYi 后端新增 `/api/v1/auth/*` 兼容适配器，前端零改动

**目标**：Vue3 前端完全按现有 `authApi.js` 契约工作；RuoYi 原生 `/login`、`/getInfo`、`/getRouters` 仍存在，但只服务于未来的 RuoYi 管理端 SPA。两条链路共享同一 `sys_user` 身份与密码。

```
Vue3 SPA (src/)                          RuoYi 后端
  POST /api/v1/auth/login  ──►  AuthCompatController ──►  OpenlimsAuthService ──► sys_user + 角色
  POST /api/v1/auth/refresh ──►  AuthCompatController ──►  refresh token 持久化/轮换
  GET  /api/v1/auth/me     ──►  AuthCompatController ──►  AccountCompatMapper
  /api/v1/** (业务)        ──►  OpenLIMS 业务控制器（沿用原 Controller/Service 语义迁入 RuoYi）
                                            │
  ruoyi-ui（未来，可选）                    ├─ POST /login      ──► RuoYi 原生 UserDetailsService + Redis 会话
  /prod-api/*              ──►  RuoYi 原生  ├─ GET  /getInfo    ──► roles / permissions
                                            └─ GET  /getRouters  ──► sys_menu 动态路由
```

**最小文件/适配器清单**（后端文件为建议落点；具体包名由后端设计定稿，前端文档只约束契约）：

| # | 文件/适配器 | 改动内容 | 说明 |
| --- | --- | --- | --- |
| 1 | `ruoyi-admin/.../web/controller/openlims/AuthCompatController.java`（新增，`@RequestMapping("/api/v1/auth")`） | `POST /login`、`/register`、`/refresh`、`/logout`；`PUT /password`；`GET /me`。请求/响应 DTO 对齐 `AuthModels`（`backend/.../identity/api/AuthModels.java:17-64`）；成功统一 `{data, meta:{apiVersion,generatedAt}}`（`backend/.../common/api/ApiResponse.java:5-12`）；写/清 `openlims_refresh_token` Cookie（`HttpOnly; Path=/api/v1/auth; SameSite=Lax; Secure 按环境`，`rememberMe` 决定 Max-Age，`AuthController.java:99-109`） | 认证契约的**唯一入口**。可复用/迁移原 `identity` 模块的 `AuthService`、`JwtTokenService`、`RefreshTokenEntity` 逻辑；或在 RuoYi `sys_user` 上重写实现，但**响应形状、Cookie 名/路径、错误 message 必须一致** |
| 2 | `ruoyi-admin/.../web/controller/openlims/GlobalExceptionHandler.java`（迁移/新增） | 输出 `{message, fields, timestamp}` + 正确 HTTP 状态（`backend/.../common/error/GlobalExceptionHandler.java:16-32`）；401 用 HTTP 401，不要返回 200 | 前端 `ApiError.fields/status` 与 401 刷新逻辑依赖此；RuoYi 原生 `AjaxResult` 错误处理器不能接管 `/api/v1/**` |
| 3 | `ruoyi-framework/.../config/SecurityConfig.java`（或拆分 `OpenlimsApiSecurityConfig`） | `securityMatcher("/api/v1/**")` 链：`SessionCreationPolicy.STATELESS`、`oauth2ResourceServer().jwt()`（HS256，`openlims.security.jwt.*`，`backend/.../config/SecurityConfig.java:88-127`）；`permitAll`：`/api/v1/auth/{login,register,refresh,logout}`、`/api/v1/public/**`、`GET /api/v1/discussions/**`、`/actuator/health|info`；`/api/v1/admin/**` 角色 `TEACHER/CORE_STUDENT`；其余 `authenticated()`。另一条 RuoYi 原生链（`/login`、`/getInfo`、`/getRouters`、`/system/**`…）继续用 RuoYi 的 `JwtAuthenticationTokenFilter` + Redis `TokenService` | **关键**：不能让 RuoYi 的 `JwtAuthenticationTokenFilter` 去解析 OpenLIMS HS256 token（它用 HS512 + `login_user_key`，解析失败虽 catch 但会打日志、且 `Authorization` 语义冲突），也不能让 Spring OAuth2 Resource Server 去解析 RuoYi HS512 token。按路径分 Chain（`@Order`）是最清晰边界；最小可行替代是在 RuoYi 链 `permitAll("/api/v1/**")`、让业务链独立处理 |
| 4 | `AccountCompatMapper`（`SysUser` → `AccountView`） | 字段映射见 3.4；`role` 由 `sys_role.role_key` 映射到 4 个枚举；`systemAdmin = role in (TEACHER, CORE_STUDENT)`；`permissions` 返回 OpenLIMS 权限名或 RuoYi 权限串（前端不用，保持非空数组） | 前端路由守卫/后台入口/头像显示全依赖它，是**第一优先级契约测试点** |
| 5 | RuoYi 业务控制器上的授权 | 迁入 RuoYi 的 OpenLIMS 业务控制器不能直接沿用 RuoYi 的 `@PreAuthorize("@ss.hasPermi('system:user:list')")` 权限串（`SysMenuController.java:39` 等）——业务权限语义（`TEACHER/CORE_STUDENT/MEMBER/VISITOR` + `Permission` 枚举，`Role.java:7-60`）需保留：或用 `@PreAuthorize("hasRole('TEACHER') or hasRole('CORE_STUDENT')")`（JWT converter 生成 `ROLE_*` authorities，`backend/.../config/SecurityConfig.java:108-127`），或扩展 `@ss.hasPermi` 读取映射后的权限集 | 若保留原 `@PreAuthorize` 方法级校验，`JwtAuthenticationConverter` 必须产出与规则匹配的 authorities，且 principal 需兼容自定义校验；否则会出现"前端能进但接口 403/500"或反之 |
| 6 | `application.yml` / `sys_config` 初始化 | `sys.account.captchaEnabled=false`（或兼容控制器不校验验证码，保持无验证码登录）；`sys.account.initPasswordModify`/`passwordValidateDays` 若 `/getInfo` 用不到可忽略；`spring.redis` 指向 compose 新 redis；`token.secret` 生产必须换掉默认 `abcdefghijklmnopqrstuvwxyz`（`application.yml:101`） | 兼容层不应调用 anji 验证码校验（OpenLIMS `LoginRequest` 无 `code/uuid`，`AuthModels.java:17-22`），除非前端加验证码（P2+ 可选） |
| 7 | `compose.yaml` + Redis | 新增 `redis:7-alpine`（仅 backend 网络、持久/健康检查、内存上限与日志限额按仓库约定）；`api` 增加 `depends_on`/环境变量；保留 `web` 原样（仅 Caddy 反代 `/api/*`、`/actuator/health`） | **只要保留 RuoYi 原生 `/login`/`/getInfo`/`/getRouters` 或启用任何监控/缓存/定时任务页，Redis 就是硬依赖**（`TokenService.java:59-60,158-159`；`CaptchaRedisService.java:13-46`）。若 P1 完全不走原生认证，仍需评估 RuoYi 框架启动时 Redis 自动配置的健康影响，建议直接加 |
| 8 | 静态资源/上传映射 | RuoYi `ResourcesConfig` 的 `/profile/**` 映射与 OpenLIMS 上传 URL 对齐；若原返回 URL 是 `/api/v1/**` 或 `/uploads/**`，保持其可达（或让 RuoYi 把上传目录挂到同 URL 前缀） | 否则头像/封面/证书在业务页裂图，且 Caddy 目前只代理 `/api/*` |
| 9 | 前端（仅"可选的极小适配"） | 默认 **0 行**。若后端无法完全保留包络：`apiRequest`/`formRequest`/`fetchWithRefresh`/`refreshSession` 4 处解包与 401 判断（约 10-20 行）；若角色枚举必须改：`src/router/index.js:197-221` 的 `meta.roles` 与 `authApi.js:500-505`。**不建议**在 P1 改 `AuthView.vue` 加滑块、不改 `authApi.js` 的会话机制 | 任何前端改动都要跑登录/刷新/角色守卫/资料补全/SSE/上传回归 |

**双链共存的账号与角色映射（建议）**

| RuoYi `sys_role`（建议 `role_key`） | OpenLIMS 兼容 `account.role` | `systemAdmin` | RuoYi 原生 `roles` 返回 | 说明 |
| --- | --- | --- | --- | --- |
| `teacher`（可由 RuoYi 超级管理员 `admin` 兼任） | `TEACHER` | `true` | `['teacher']`（`admin` 另有 `*:*:*`） | 原 `Role.TEACHER` = 管理员 |
| `core_student` | `CORE_STUDENT` | `true` | `['core_student']` | 原 `Role.CORE_STUDENT` = 管理员 |
| `member` | `MEMBER` | `false` | `['member']` | 普通正式成员 |
| `visitor`（或未绑定的申请者账号） | `VISITOR` | `false` | `['visitor']` | 招新申请者 |
| （无） | — | — | RuoYi `admin` 角色 `role_key='admin'` | 建议仅给系统超管；OpenLIMS 兼容层把 `admin` 映射到 `TEACHER` |

- **不要求** `sys_role` 完全复刻 OpenLIMS 的 `Permission` 枚举：业务接口鉴权以 OpenLIMS 原语义为准（角色 → 权限集，`Role.java:7-60`），RuoYi 后台菜单/按钮以 `sys_menu` 的 `perms` 为准，由 `sys_role` 分别配置即可。若需要把 OpenLIMS 权限枚举作为 RuoYi 权限串使用，可约定 `openlims:<permission>` 前缀（例如 `openlims:system_admin`）并在角色授权中配置；**这不是前端要求**，前端只认 `role` 与 `systemAdmin`。
- `sys_user` 与 OpenLIMS `account` 的字段映射见 3.4；`user_name` 对应 `username`（登录名，OpenLIMS 为邮箱规则，`AuthModels.java:24-35`），`nick_name` 对应 `displayName`，`avatar` 对应 `avatarUrl`（若为空前端有默认头像回退）。
- **迁移期**：旧 `account`/`member_profile` 数据要迁到 `sys_user`（或兼容层继续读旧表并关联 `sys_user`）；`refresh_token` 表保留用于 cookie 续期（RuoYi 原生没有）。

#### 路径 2（不推荐首批）：Vue3 前端改接 RuoYi 原生 `/login` + `/getInfo` + `/getRouters`

若组织决定"必须全站统一 RuoYi 原生认证"，最小改动清单与代价：

| 文件 | 需要改什么 |
| --- | --- |
| `src/services/authApi.js` | `login()` 改 `POST /login`，body 加 `code/uuid`（验证码）；读 `res.token` 写 Cookie 或内存；`restoreSession()` 不能再靠 `/refresh`，改为有 token 则 `GET /getInfo`（RuoYi 无 refresh）；`setSession/clearSession` 的 token 存储改 Cookie（`Admin-Token`）或内存 + 刷新用 token 重新 `getInfo`；`logout()` 改 `POST /logout`；`changeOwnPassword` 改 RuoYi 的 `PUT /system/user/profile/updatePwd`；`fetchWithRefresh` 的 401 分支改为处理 `{code:401}`（若后端仍以 HTTP 200 返回）；`ApiError` 的 `fields/status` 需适配 RuoYi 错误串 |
| `src/views/AuthView.vue` | 增加滑块验证码 Vue3 组件（参考 `Verifition`，Vue2/Element 不能直接复用）；表单提交时把 `captchaVerification` 放入 `code`；处理注册开关（RuoYi 默认 `register:false`，`login.vue:73`） |
| `src/router/index.js` | 守卫 `meta.roles` 的字符串映射为 RuoYi `roles`（`teacher/core_student/member/visitor` 或 `admin/common`）；无 refresh，`restoreSession()` 语义改为 `getInfo`；`systemAdmin` 由 `roles.includes('admin')` 或新字段推导；`/getRouters` 与静态 37 路由无法自动融合，只能忽略动态菜单或把 37 条路由也配进 `sys_menu`（不推荐） |
| `src/services/equipmentAiApi.js` | SSE 请求同样改认证方式（若 token 改 Cookie，可能无需 Authorization；仍需处理 401 无刷新）；如走 `/prod-api` 前缀，所有 `${apiBaseUrl}` 与 Cookie path 需联动 |
| `src/components/*`、`src/views/*` | `systemAdmin` 来源变化、头像 URL 拼接（RuoYi 的 `avatar` 是 `/profile/...` 时需拼 `VUE_APP_BASE_API`，`store/modules/user.js:66-69`）；`ApiError.fields` 字段级错误变成 RuoYi 单条 `msg`，表单体验回退 |
| `.env.*` / `deploy/Caddyfile` / 后端 Cookie | 若统一用 `/prod-api`，需改 `VITE_API_BASE_URL` 与 Caddy 路由；若保留 `/api`，则原生 `/login` 与 `/getRouters` 全走 `/api/...` 会与业务路径混淆。刷新会话与 30 分钟过期/滑窗语义需重新设计（RuoYi token 30 分钟、不足 20 分钟刷新 Redis，`TokenService.java:138-160`；无 rememberMe 持久化，前端"记住我"与刷新页保持登录失效） |

**代价**：改 5+ 个核心前端文件 + 登录页验证码 + 认证回归；失去 HttpOnly refresh cookie 防 XSS 的优势（token 落 JS Cookie）；`/getRouters` 仍无法服务静态业务路由；收益仅为"少一个后端兼容控制器"。**因此不推荐作为首批方案**，除非决定同时上线 `ruoyi-ui` 并统一两端为原生认证（届时需单独立项做 SSO/会话统一）。

#### 路径 3：双认证共存（B1 + 管理端）

- 业务前端：`/api/v1/auth/*`（无状态 HS256 JWT + refresh cookie）；
- 管理端（若 P2 接入 `ruoyi-ui`）：`/prod-api/login`、`/getInfo`、`/getRouters`（RuoYi 原生 HS512 + Redis 会话 + 滑块验证码）；
- 身份统一：同一 `sys_user` 行、同一 BCrypt 密码；管理员在两个前端各登录一次（可接受，P3 再考虑 SSO）；
- 边界：Caddy 上 `/api/*` → 业务兼容控制器；`/prod-api/*` → `ruoyi-admin`（剥离前缀），`/admin-ui/*` → 管理端静态资源；两条静态回退互不串。
- 风险：`/api/v1/**` 与原生链的 `Authorization` 解析必须按路径隔离（见 3.3 表 #3）；同一账号两套会话状态（在后台禁用用户后，业务侧 JWT 仍可能在 access TTL 内有效——现有 OpenLIMS 也是无状态 JWT，需按 TTL/禁用缓存策略评估，见风险表）。

### 3.4 契约映射表（兼容层必须保真）

**`AccountView` ← `SysUser`（`R/ruoyi-common/.../entity/SysUser.java` 字段）**

| `AccountView` 字段（`AuthModels.java:45-56`） | 来源/规则 | 前端消费点 | 缺失后果 |
| --- | --- | --- | --- |
| `id` (UUID) | 推荐 `sys_user.user_id` 映射为稳定 UUID，或保留原 `account.id` 并在 `sys_user` 加关联列；只需 JSON 为字符串 | 甚少直接使用（key/通知） | 低 |
| `username` | `sys_user.user_name` | `PortalShell` 显示、个人资料 | 低 |
| `role` | `sys_role.role_key` → `TEACHER/CORE_STUDENT/MEMBER/VISITOR`（3.3 映射表） | **路由守卫 `meta.roles`、登录后落点** | **致命**：全部受保护路由被重定向 `/profile` 或 `/login` |
| `permissions` | OpenLIMS `Permission` 枚举名数组（或保留映射） | 当前 `src/` 未直接使用；兼容保留 | 低（但 API 契约回归） |
| `systemAdmin` | `role ∈ {TEACHER, CORE_STUDENT}`（`Role.java:35-37`） | 后台入口/后台按钮（`PortalShell.vue:71` 等 6 处） | 管理员看不到"后台管理"入口与审核按钮 |
| `memberProfileAvailable` | 是否存在成员档案（原 `service.current` 计算） | 当前 `src/` 未引用 | 低（契约） |
| `recruitmentApplicationAvailable` | 是否存在招新申请 | 当前 `src/` 未引用 | 低（契约） |
| `displayName` | `sys_user.nick_name`（空则 `user_name`） | 顶栏/欢迎语/个人资料 | 显示为空 |
| `avatarUrl` | `sys_user.avatar`；RuoYi 存 `/profile/avatar/...` 时需产出前端可直接 `<img src>` 的 URL（相对同源 `/api/...` 或绝对地址） | 头像（`PortalShell`、`ProfileView` 等） | 裂图/回退默认头像 |

**登录语义对照**

| 行为 | OpenLIMS 兼容层（必须） | RuoYi 原生（后台 SPA 用，可保持） |
| --- | --- | --- |
| 登录请求 | `POST /api/v1/auth/login`，JSON `{username,password,rememberMe}`（`AuthModels.java:17-22`；`AuthView.vue:50`） | `POST /login`，JSON `{username,password,code,uuid}`（`SysLoginController.java:57-66`；`api/login.js:4-20`） |
| 登录响应 | `200 {data:{accessToken,tokenType:"Bearer",expiresAt,account:{...}}, meta}` + `Set-Cookie: openlims_refresh_token` | `200 {code:200,msg:'操作成功',token:'...'}`（token 顶层，`SysLoginController.java:60-65`） |
| 刷新 | `POST /api/v1/auth/refresh`，无 body，凭 HttpOnly Cookie；返回同上并轮换 | 无；靠 30 分钟滑窗 Redis |
| 当前用户 | `GET /api/v1/auth/me` → `{data: AccountView}` | `GET /getInfo` → `{code,user,roles,permissions,isDefaultModifyPwd,isPasswordExpired}`（`SysLoginController.java:73-94`） |
| 登出 | `POST /api/v1/auth/logout`（cookie 凭据）→ `{data:null}`，清 Cookie | `POST /logout`（`LogoutSuccessHandlerImpl` 返回 `{code,msg}`） |
| 改密 | `PUT /api/v1/auth/password`，`{currentPassword,newPassword}` | `PUT /system/user/profile/updatePwd`（RuoYi Profile 页） |
| 未认证响应 | **HTTP 401** + `{message,fields,timestamp}`，触发 `fetchWithRefresh` | HTTP 200 + `{code:401,msg,...}`，触发 MessageBox（`request.js:84-96`） |
| 会话存储 | access token 仅前端内存；refresh token 用原表/轮换；不写 localStorage | Redis `login_tokens:<uuid>`（`TokenService.java:77-80,158-159`），JWT 在 Cookie `Admin-Token` |
| 令牌算法/声明 | HS256、`iss/sub/jti/username/role/authorities/iat/exp`（`JwtTokenService.java:42-55`） | HS512、`login_user_key`/`username` 声明、30 分钟（`TokenService.java:119-130,183-203`；`application.yml:97-103`） |

> **不要混用**：OpenLIMS 业务接口若继续用 `oauth2ResourceServer`，则 `Authorization` 头里只能是 HS256 token；RuoYi 的 `JwtAuthenticationTokenFilter` 若在业务链之前执行，会把它当 HS512 解析并打异常日志（虽被 catch，但污染日志/性能）。用独立的 `SecurityFilterChain` + `securityMatcher("/api/v1/**")` 隔离。

### 3.5 迁移风险清单（前端视角，按影响排序）

| # | 风险 | 触发点/证据 | 影响 | 缓解 |
| --- | --- | --- | --- | --- |
| 1 | `account.role` 映射错误/缺失 | `src/router/index.js:197-221` 只认 4 个枚举；`Role.java:7-23` | 所有业务页 403/重定向、登录后落错页 | 兼容层契约测试：4 个角色逐一登录走守卫；`role_key` 映射表进设计文档；`admin` 账号映射 `TEACHER` |
| 2 | 认证包络不匹配（HTTP 200 的 401 / `{code,msg}`） | `authApi.js:558-578` 依赖 `response.status === 401`；`authApi.js:446-475` 依赖 `{data}`、`{message,fields}`；RuoYi `/login`、`AuthenticationEntryPointImpl` 与 `AjaxResult` 均不同（2.3、1.4 表） | 刷新失效→频繁掉登录；错误提示"请求失败（200）"；表单 `fields` 丢失 | 兼容控制器**不返回 `AjaxResult`**；加 MockMvc/契约测试断言状态码与键名；如必须桥接，前端 `apiRequest` 集中适配 4 处（不计入业务页） |
| 3 | refresh cookie 契约被破坏 | Cookie 名 `openlims_refresh_token`、`Path=/api/v1/auth`、`SameSite=Lax`、`HttpOnly`（`AuthController.java:29,99-106`）；前端 `credentials:'include'`、同源 | 刷新页面掉登录、rememberMe 失效、跨域时 Cookie 不发送 | 后端复用原 Cookie 参数；Caddy 保持同源 `/api`；**不要把 API 挂到 `/prod-api`**（Path 变化）；HTTPS 下 `Secure` 正确；离线/多标签 `sessionEpoch` 逻辑不回归 |
| 4 | Redis 新增依赖与部署偏离 | `TokenService`/`CaptchaRedisService`；现有 `compose.yaml` 无 Redis；`nginx`/Caddy 无此服务 | api 启动失败/登录 500/监控缓存页不可用；`compose` 变更影响运维 | compose 加 `redis:7-alpine` 仅 backend 网络 + 健康检查 + 内存/日志限额；若 P1 不用原生会话也建议先加并验证启动；`token.secret` 从环境注入 |
| 5 | 管理端与业务前端使用不同 token 导致鉴权 403/401 | 两条链同时挂在一个 Spring Security 过滤器链；`TokenService` HS512 `getToken` 取 `Authorization`（`TokenService.java:223-236`）；`SecurityConfig.java:104-124` | 部分接口随机 401、日志报 JWT 解析异常 | 拆 `SecurityFilterChain`（`securityMatcher`），业务链 Resource Server，管理链 RuoYi 原生；互不解析对方 token；集成测试覆盖两类 token |
| 6 | 启用 RuoYi 原生登录后验证码/注册开关打断现有登录 | 默认 `captchaEnabled=true`；`AuthView.vue:17,50` 无验证码；`register` 表单 OpenLIMS 是开放的（`src/router/index.js:14-15`、`AuthView.vue:48-50`），RuoYi 登录页 `register:false`（`login.vue:73`） | 业务用户无法登录/注册；管理员被滑块卡住 | 兼容层 `/api/v1/auth/*` 独立实现（不校验滑块）；`sys.account.captchaEnabled=false` 仅影响原生 `/login`；保留 `/api/v1/auth/register` 等原接口；若开启业务验证码需单独排期 |
| 7 | 前端角色守卫与 RuoYi `v-hasPermi`/菜单双轨不一致 | 业务页用 `meta.roles` + `systemAdmin`；`ruoyi-ui` 用 `getRouters` + `permissions`（2.2） | 同一用户在两端看到的权限不同；业务页被放行但接口 403，或反之 | 明确"业务权限 = OpenLIMS 角色/权限枚举；后台菜单权限 = `sys_role_menu`"，同一 `sys_role` 同时配置角色映射与菜单；提供权限矩阵测试 |
| 8 | 公开门户被后台登录/菜单劫持 | `/`、`/members/:id`、`/competition-results/:id`、`/discussions` 无 `meta.roles`（`router/index.js:7-13,112`）；匿名 API：`/api/v1/public/**`、`GET /api/v1/discussions/**`、`/api/v1/auth/{login,register,refresh,logout}`、`/actuator/health`（`SecurityConfig.java:50-51`） | 未登录首页 302 到 `/login`，SEO/分享链接失效 | 兼容链 `permitAll` 白名单与现有 `SecurityConfig` 对齐；Caddy `/` 永远服务 Vue3 SPA，不重定向；`ruoyi-ui` 仅挂 `/admin-ui/`（其 `permission.js` 重定向只作用于自身 history）；集成测试匿名访问公开路由/接口 |
| 9 | 静态资源/上传路径变化 | `Dockerfile` 产物 `/srv`；Caddy 只代理 `/api/*`、`/actuator/health`；RuoYi `/profile/**`、`/common/upload` 是另一套（`ResourcesConfig`、`R/nginx.conf`） | 头像/封面/证书/首页模型裂图或 401；上传表单 404 | 迁移上传目录并挂到原 URL；`avatarUrl` 输出同源可达地址；对受保护下载保留 Bearer + blob 路径（`authApi.js:269-275`）；Caddy 若增加静态/媒体路由需同步安全头 |
| 10 | SSE 401/缓冲 | `equipmentAiApi.js:199-213` 裸 fetch，无刷新；Caddy/nginx 缓冲会影响流 | AI 对话中断；token 过期后无提示 | 保持 `proxy_buffering off`/Caddy 流式透传；token 过期前刷新（access TTL 足够）或前端后续给 SSE 加刷新重试（P2 小改，非本次必须）；网关超时 ≥300s |
| 11 | `ruoyi-ui` 构建风险（若 P2 引入） | Node 22 实测 `md4` 不可用；`@vue/cli-service 4.4.6`/webpack 4（`R/ruoyi-ui/package.json:63,68-69`）；无 lockfile；`Dockerfile-ui` 用 `node:22` + `npm install` | 管理端无法构建/不可复现 | P0 做 spike：在临时副本上验证 `NODE_OPTIONS=--openssl-legacy-provider npm run build:prod`，或升 Vue CLI 5 / 迁 Vite；生成并提交 lockfile；固定基础镜像；**不要直接改只读参考目录** |
| 12 | 剥离 AI 扩展后 `ruoyi-ui` 的 `ai` 菜单残留 | `views/ai` 14 个；`getRouters` 按 `sys_menu` 下发 `component`，`loadView` 找不到会失败（2.2） | 管理端点击菜单白屏/404 | 剥离时一并清理 `sys_menu` 中 `ai/**` 数据与路由；`views/ai` 不打包（或保留组件但不建菜单）；以"所有 `sys_menu.component` 都能在目标 `views/` 找到"为验收 |
| 13 | 迁移期旧账号/令牌兼容 | 旧 `refresh_token`、旧密码哈希（BCrypt 12，`SecurityConfig.java:59-62`）；RuoYi 默认 BCrypt | 老用户登录失败/被登出 | `sys_user` 密码列兼容原 BCrypt 哈希；保留旧 refresh 表或迁移前强制重登；测试旧账号登录与刷新 |
| 14 | CORS/跨域 | 若两前端不同域，`credentials:'include'` 需要精确 `Access-Control-Allow-Origin` + `Allow-Credentials: true`（不能 `*`）；现有 `compose` 同源无此问题 | 登录/刷新 Cookie 不生效 | 保持同源（Caddy 同域分流）；`OPENLIMS_CORS_ALLOWED_ORIGINS` 不放开为 `*`；不要为管理端另起不同顶级域 |
| 15 | `@PreAuthorize` 对 principal 的假设 | RuoYi 注解 `@ss.hasPermi` 依赖 `SecurityUtils.getLoginUser()` 的 `LoginUser`（`SysMenuController.java:39,96-97` 等），而 `/api/v1/**` 的 JWT principal 需自定义转换 | 迁入的业务控制器方法 403/ClassCastException | 业务控制器权限用 OpenLIMS 语义/自定义 evaluator；或用 `AccountCompatMapper` 构造 `LoginUser` 放进认证上下文；逐模块权限回归 |

### 3.6 分阶段实施建议

**P0 — 契约冻结与验证 spike（0.5–1 天，先做可失败的实验）**
- 把 1.4/1.6 的契约写成自动化契约测试（4 角色登录 → `account` 字段断言 → 刷新页保持登录 → 401 静默刷新 → 权限不足响应形状 → SSE 首包 → 上传/下载）。
- 在**临时副本**验证 `ruoyi-ui` 在 Node 22 下能否 `npm install && npm run build:prod`（先试默认、再试 `NODE_OPTIONS=--openssl-legacy-provider`）；记录是否必须升 Vue CLI 5。结果决定 P2 是"接入 ruoyi-ui"还是"在 Vue3 中实现少量后台页"。
- 定稿 3.3/3.4 的映射表（角色、AccountView、包络、Cookie、错误码）并由前后端共同签字。

**P1 — Vue3 业务前端零改动接 RuoYi 后端（主线，风险最高、优先）**
- 后端：按 3.3 表 #1–#8 落兼容层/业务控制器 + 安全链拆分；compose 加 Redis；`/api/v1/**` 全量回归（以 `api-inventory` 文档为准）。
- 前端：**不改业务页面**；只做部署联调（同源 `/api`、`VITE_API_BASE_URL` 留空、Caddy 不变）。验收：匿名门户/讨论可读；四角色登录/退出/刷新/资料补全/管理员入口；积分、基金、项目、任务、悬赏、设备（含 SSE）、竞赛、招新、通知全链路；上传、受保护下载；错误 `fields` 展示。
- 产出一份"回归清单 + 截图/自动化记录"，不把 build 通过当验收。

**P2 — RuoYi 后台能力按"只读审计 → 基础主数据 → 运维"顺序接入（不碰公开门户与业务页）**
1. **登录日志/操作日志**（`monitor/logininfor`、`monitor/operlog`）：只读审计、与业务页冲突最小、迁移后立刻有价值（谁在何时调用了什么）。
2. **在线用户**（`monitor/online`）：确认 RuoYi 原生会话上线后可用；只读+强退。
3. **系统用户/角色/菜单**（`system/user`、`role`、`menu`）：与 `sys_user`/`sys_role` 映射一起做；先只读核对，再开放编辑；后台菜单只覆盖 `ruoyi-ui` 页面，**不要把业务路由登记进 `sys_menu`**。
4. **字典/参数/通知公告**（`system/dict`、`config`、`notice`）：可承接业务配置/公告；不要与 OpenLIMS 现有公告/首页配置双写。
5. **定时任务/监控/缓存/服务**（`monitor/job`、`server`、`cache`、`druid`）：等业务定时任务（任务到期结算、到期冻结、悬赏结算）迁入 `ruoyi-quartz` 后再启用；Druid/Swagger 生产环境按安全要求关闭或限制内网。
6. **不建议进生产菜单**：`tool/gen`（代码生成器）、`tool/build`（表单构建器）、`tool/swagger`（开发/测试用）；`ai/*` 与剥离的 `ruoyi-ai` 一起移除；`dashboard` 若依首页不作为门户首页。
- 接入形态二选一：① `ruoyi-ui` 独立 SPA 挂 `/admin-ui/`（需改 `publicPath`/`VUE_APP_BASE_API`/Caddy/nginx 路径，且先过 P0 构建 spike）；② 在 Vue3 `AdminLayout` 增加"系统管理"菜单，用 Vue3 重写所需 2–4 个页面（零新构建链、零双登录态，但工作量随页面数增长）。**公开门户 `/`、`/members/:id`、`/competition-results/:id`、`/discussions` 始终走 Vue3 产物，不被后台管理接入影响。**

**P3 — 收敛与统一（可选）**
- 若 P2 证明 `ruoyi-ui` 可稳定构建且系统管理价值高：把两前端的账号统一（同一 `sys_user`、同角色映射）、评估 SSO（例如管理端用原生 token，业务端 `/api/v1` 校验同一会话或短时交换票据），避免"禁用用户在业务端仍可用到 access TTL 过期"的窗口；评估是否下线 OpenLIMS 自带 `AdminLayout` 的部分页面。
- 若业务管理页（成员审核、任务管理、悬赏履约、招新面试等）本身更贴合 OpenLIMS 业务模型：**保留 Vue3 `AdminLayout` 作为业务管理主入口**，`ruoyi-ui` 只承担系统/监控等平台级页面，不追求"全部迁移到若依页面"。

---

## 4. 给决策者的一页纸

- **保留现有 Vue3 前端（根目录 `src/` 等）是明确正确的选择**：115 文件、37 视图、约 240 个 API 封装、SSE、上传、401 刷新、静态角色守卫；重写或换 `ruoyi-ui` 没有任何业务收益。
- **RuoYi 通过后端"兼容层"接入**：保持 `/api/v1/**` 路径、`{data,meta}`/`{message,fields}` 包络、HTTP 401 语义、`Authorization: Bearer`、`openlims_refresh_token` HttpOnly Cookie、`AccountView` 九字段与 4 个角色枚举。这些是"最小适配面"，其余（Java 包名、MyBatis、Flyway、菜单表）前端不关心。
- **`ruoyi-ui` 只作为 P2 可选后台 SPA 或页面参考**：64 views / 316 files / Vue 2 + Element UI + Vue CLI 4；Node 22 下 `md4` 实测不可用，必须先 spike；其 `getRouters`/`v-hasPermi` 体系与现有静态角色路由不兼容，不能当唯一前端。
- **新增 Redis 是 RuoYi 原生认证/监控/定时任务的硬前提**，compose 必须补；`sys.account.captchaEnabled` 默认开启、RuoYi 登录默认无 refresh、401 是 HTTP 200，这三条是切原生认证时最容易踩的坑。
- **可先行的下一步**：P0 的契约测试与 `ruoyi-ui` Node 22 构建 spike；P1 后端兼容层（8 个落点）与四角色端到端回归；P2 按"登录/操作日志 → 在线用户 → 用户/角色/菜单 → 字典/参数/通知 → 定时任务/监控"顺序接入。
