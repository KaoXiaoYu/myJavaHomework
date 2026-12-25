# RuoYi-Vue3 后台管理端接入方案（保留旧门户为业务端）

> 更新背景：官方 **RuoYi-Vue3 3.9.3**（`.upstream/RuoYi-Vue3`，Vue 3 + Element Plus + Vite 6 + Pinia）与官方 **RuoYi-Vue 3.9.3** 后端已获取。本文替代 `frontend-integration.md` 中"`ruoyi-ui`（Vue2/Element UI/Vue CLI 4）"的推荐部分；旧文仍作为**旧门户的 API 契约**和 Vue2 参考盘点保留。
> 目标：**旧门户（根目录 `src/`，Vue3 业务端）原样保留；RuoYi-Vue3 作为独立的 `/admin-ui/` 后台管理端接入**；后端为 RuoYi 多模块，`/api/v1/**` 继续服务旧门户，`/admin-api/**` 经 Caddy 去前缀后服务 RuoYi 原生 `/login`、`/getInfo`、`/getRouters`、`/system/**`、`/monitor/**`。
> 路径约定：`R3 = .upstream/RuoYi-Vue3`，`RB = .upstream/RuoYi-Vue`；根路径相对 `E:\0A胡强\myJavaHomework`。**本次只写文档，未改业务代码、未复制 `admin-ui/`、未安装依赖、未构建、未提交 git。** 文中 `npm run build:prod` 等为待执行步骤，未声称已通过。

> **实际落地状态（2026-12-25，后续更新；与下文方案原文有差异，以 [README.md](./README.md) 为准）**：管理端目录实际为 **`ruoyi-ui/`**（不是 `admin-ui/`），Vite `base` 为 **`/ruoyi/`**、开发端口 5174、生产 API 前缀 `/prod-api/`；旧门户 `/admin` 侧栏增加入口。后端业务在 `ruoyi-openlims/`，本地采用 H2 文件库 + 内存缓存；**Caddy/Docker 路由与 MySQL/Redis 生产链路尚未接入**，已提交并推送 GitHub。下文“只写文档、未复制未构建”等表述为当时方案背景，已被本次实施更新。

---

## 0. 结论先行

1. **接入方式：新增独立前端工程 `admin-ui/`（源 = `.upstream/RuoYi-Vue3` 3.9.3），与旧门户根 `src/` 并存；同一 Caddy、同一 `api:8080` 后端、同源部署。**
   - 旧门户继续占 `/`、`/api/*`、`/actuator/health`，以及业务后台 `/admin`（`AdminLayout`，旧门户自带业务管理页）；
   - RuoYi-Vue3 挂 **`/admin-ui/`**：Vite `base: '/admin-ui/'`，`VITE_APP_BASE_API='/admin-api'`；Caddy `handle_path /admin-ui/*` 提供静态 SPA，`handle /admin-api/*` 去前缀反代到 `api:8080`；
   - 根 `package.json`、`src/`、`vite.config.js`、旧 `Dockerfile` 的构建阶段**均不改**；只扩 `Dockerfile`（增加 admin 构建 stage 并 copy 到 Caddy `/srv/admin-ui`）、`deploy/Caddyfile`（加两条路由）、`compose.yaml`（加 Redis 与上传卷/环境变量）。

2. **不要把 RuoYi-Vue3 直接挂 `/admin/`**：旧门户已有 `/admin` 父路由及 10 个业务管理子页（`src/router/index.js:143-182`），全站 34 处 `/admin` 引用（`AdminLayout.vue:39-46`、`CommandPalette.vue:43-50`、`PortalShell.vue:71` 等）。`/admin/` 会被 RuoYi 静态 SPA 抢占，旧门户"后台管理"全部被遮蔽。
   - **默认推荐 `/admin-ui/`**：零业务代码改动、零链接回归；
   - **若必须 `/admin/`**：先把旧门户业务后台整体从 `/admin` 迁到 `/manage`（改路由 + 34 处引用，见 §5.2），RuoYi 才可占用 `/admin/`；这是后端/前端第二阶段动作，不建议和本次接入同批做。

3. **登录/会话：两套认证各走各的，不做共享 token。**
   - 旧门户：`POST /api/v1/auth/login`，HS256 JWT 仅存内存 + HttpOnly `openlims_refresh_token` Cookie（`Path=/api/v1/auth`），刷新走 `POST /api/v1/auth/refresh`；`/api/*` 由 `OpenLimsSecurityConfig`（`@Order(1)`，`securityMatcher("/api/v1/**","/actuator/**")`）处理（`ruoyi-openlims/src/main/java/cn/openlims/platform/config/OpenLimsSecurityConfig.java:35-51`）。
   - 管理端：`POST /admin-api/login` → 去前缀 → RuoYi `POST /login`，JSON `{username,password,code,uuid}`，返回顶层 `token`；前端把 token 写入 **JS 可读 Cookie `Admin-Token`**（`R3/src/utils/auth.js:3,9-11`），后续请求带 `Authorization: Bearer <token>`；RuoYi JWT 为 **HS512**，Redis `login_tokens:<uuid>` 30 分钟滑窗，**无 refresh token**。
   - 两套 token 的算法、密钥、Redis key、Cookie 名、过期策略完全不同，**不得互发**：旧门户永不读 `Admin-Token`，管理端永不读 `openlims_refresh_token`；Caddy 的 `/admin-api` 去前缀与 `OpenLimsSecurityConfig` 的 `/api/v1/**` 匹配互不重叠，天然隔离。**代价：同一自然人两端需分别登录（无 SSO）。**

4. **必须补的基础设施：Redis 与 `sys_*` 管理员账号。** RuoYi 登录验证码 `captcha_codes:<uuid>` 与 token 会话 `login_tokens:<uuid>` 都在 Redis（`RB/ruoyi-framework/.../web/service/TokenService.java:77-78,153-159`；`RB/ruoyi-admin/.../common/CaptchaController.java:58,78`）；当前 `compose.yaml` 没有 Redis。管理端账号来自 `sys_user`（RuoYi SQL 初始 `admin/admin123`），与旧门户的 OpenLIMS `account`（`ruoyi-openlims` 的 `AuthService`/`AuthController`）是两套表，P1 先独立，P2 再做身份统一。

5. **最小改动面**：`admin-ui/` 内 4 个必改文件（`vite.config.js`、`.env.production`、`index.html` favicon、可选 `.env.development`）+ 可选安全项（`auth.js` Cookie path、`login.vue` 去掉预填凭据、`index.vue` 首页）；根仓库 3 个文件（`Dockerfile`、`deploy/Caddyfile`、`compose.yaml`）+ 新增 `admin-ui/`。旧门户不改一行代码。

6. **分阶段**：P0 复制 + 配置 + 构建 spike（验证 Node 22 下 `npm ci && npm run build:prod`、base 产物）→ P1 登录/验证码/getInfo/getRouters/系统管理只读页跑通（`/admin-ui/`，旧门户回归）→ P2 写操作、监控、菜单裁剪、账号映射/统一 → P3 如有强需求再执行 `/admin/` 路径迁移与 SSO。

---

## 1. 参考 RuoYi-Vue3 3.9.3 盘点

### 1.1 技术栈与规模

| 维度 | 事实 | 证据（`R3 = .upstream/RuoYi-Vue3`） |
| --- | --- | --- |
| 版本 | `ruoyi` 3.9.3，`type: module` | `R3/package.json:2-5` |
| 框架 | Vue `3.5.46`、Vue Router `4.6.5`、Pinia `3.0.4`、Element Plus `2.14.4` | `R3/package.json` |
| 构建 | Vite `6.4.6` + `@vitejs/plugin-vue 5.2.4` + `sass-embedded 1.100.0`；`build:prod = vite build`、`build:stage = vite build --mode staging` | `R3/package.json` |
| 其它依赖 | axios `1.21.1`、js-cookie `3.0.8`、echarts `6.1.0`、jsencrypt `3.3.2`、nprogress、vue-quill、vuedraggable、vite-plugin-compression、unplugin-auto-import 等 | `R3/package.json` |
| 规模 | `src` **267** 文件；`src/views` **49** 个 `.vue`：`system` 14、`monitor` 12、`tool` 12、`dashboard/index` + `login/register/lock` 等；`src/api` **19** 个文件；**无 AI 模块**、无 Vue2 的 `tool/build` 之外旧依赖 | 实测统计；`R3/src/views/**`、`R3/src/api/**` |
| 锁文件/构建脚本 | **无 `package-lock.json`**（`.gitignore` 忽略 lockfile）、无 `node_modules`、**无自带 Dockerfile / nginx.conf** | `R3/.gitignore`；目录清单 |
| Node 22 | 预期可构建（Vite 6 + Vue 3，无 webpack4/md4 问题）；**未实测**，须 P0 执行 `npm install` 生成 lockfile、`npm run build:prod` 验证 | — |

**视图清单**（决定后台能点到哪些页）：`system/{user,role,menu,dept,post,dict,config,notice,profile}`、`monitor/{online,job,job(log),server,cache,druid,operlog,logininfor}`、`tool/{gen,swagger,build}`（`R3/src/views/tool/build` 实际存在，49 个统计里已含）；根级 `views/index.vue` 是 RuoYi 欢迎首页（71 KB，含官网/QQ 群外链，如 `R3/src/views/index.vue:78,91`），`lock.vue` 锁屏页、`login.vue`、`register.vue`。原生登录默认 `register: false`（`R3/src/views/login.vue:100`）。

### 1.2 路由、守卫与菜单来源

- **路由**：`R3/src/router/index.js:170` `history: createWebHistory(import.meta.env.BASE_URL)`——**已原生支持子路径**，只要 Vite `base` 配成 `/admin-ui/`，所有路由自动变成 `/admin-ui/login`、`/admin-ui/index`、`/admin-ui/system/user`，**路由文件零改动**。
- 常量路由：`/redirect`、`/login`、`/register`、`/401`、`/:pathMatch(.*)*`（404）、`''`（Layout，redirect `/index`）、`/lock`、`/user/profile/:activeTab?`；动态路由（带 `permissions`）：`/system/user-auth/role/:userId`、`/system/role-auth/user/:roleId`、`/system/dict-data/index/:dictId`、`/monitor/job-log/index/:jobId`、`/tool/gen-edit/index/:tableId`（`R3/src/router/index.js` 全文）。
- **守卫**（`R3/src/permission.js`）：`whiteList = ['/login','/register']`（`:15`）；有 `getToken()` 时，`roles.length === 0` → `await useUserStore().getInfo()`（`:45`）→ `await usePermissionStore().generateRoutes()`（`:48`）→ `router.addRoute`（`:51`）→ 重新导航；无 token 且不在白名单 → `return /login?redirect=${to.fullPath}`（`:70`，app 内部路径，不含 base）。
- **菜单 = 数据库**：`R3/src/store/modules/permission.js` 的 `generateRoutes()` 调 `getRouters()`，用 `import.meta.glob('./../../views/**/*.vue')` 按 `component` 字符串（如 `system/user/index`）匹配 `views/` 下的 `.vue`；`Layout`/`ParentView`/`InnerLink` 特殊映射；`res.data` 是路由数组。**因此 `sys_menu` 的 `path`/`component` 不应带 `/admin-ui/` 前缀**，保持 RuoYi 原生 `system`、`system/user/index` 即可。
- `getInfo` 返回字段（`RB/ruoyi-admin/src/main/java/com/ruoyi/web/controller/system/SysLoginController.java:72-93`）：`user`（含 `userId/userName/nickName/avatar`）、`roles`、`permissions`、`pwdChrtype`、`isDefaultModifyPwd`、`isPasswordExpired`；`R3/src/store/modules/user.js` 用 `user.userId`、`userName`、`nickName`、`avatar` 并拼接头像：`avatar = VITE_APP_BASE_API + avatar`（非 http 时）——所以 `VITE_APP_BASE_API` 必须能访问到后端 `/profile/**`。
- 按钮级权限：`v-hasPermi`/`v-hasRole` 来自 `getInfo` 的 `permissions/roles`；与旧门户 `meta.roles` 无关。

### 1.3 请求、token 与登录/验证码（与旧门户对照的关键）

| 维度 | RuoYi-Vue3 3.9.3（管理端） | 旧门户（现状） |
| --- | --- | --- |
| API base | `VITE_APP_BASE_API`：开发 `/dev-api`、生产 `/prod-api`（`R3/.env.development`、`R3/.env.production:8`） | 默认空串，同源 `/api/v1/...`（`src/services/authApi.js:3`） |
| token 存储 | Cookie **`Admin-Token`**（`R3/src/utils/auth.js:3`，`Cookies.set` 无 options，默认 path `/`；JS 可读） | 仅内存（`authApi.js`）；refresh token 为 HttpOnly Cookie `openlims_refresh_token` Path `/api/v1/auth` |
| 请求头 | `Authorization: 'Bearer ' + getToken()`（`R3/src/utils/request.js:30-31`），`isToken:false` 的请求（login/captcha）不带 | `Authorization: Bearer <memory token>`（`authApi.js:446-475`） |
| 响应成功判定 | **HTTP 200 + body `code`**：`const code = res.data.code \|\| 200`（`R3/src/utils/request.js:77`）；成功 `resolve(res.data)`（`:107`） | HTTP 2xx + `{data,meta}`，`response.status` 判 401（`authApi.js:558-578`） |
| 401 行为 | body `code === 401` → `ElMessageBox.confirm('登录状态已过期...')` → `logOut()` → `location.href = import.meta.env.BASE_URL + 'index'`（`R3/src/utils/request.js:84-93`）；**HTTP 200**，由 `AuthenticationEntryPointImpl` 输出 `AjaxResult.error(401,msg)`（`RB/ruoyi-framework/.../security/handle/AuthenticationEntryPointImpl.java:30-32`） | HTTP 401 → `POST /api/v1/auth/refresh` → 重放一次；失败清会话回登录页 |
| 刷新 | **无 refresh token**；30 分钟滑窗：每次校验剩余 ≤20 分钟就刷新 Redis TTL（`RB/ruoyi-framework/.../web/service/TokenService.java:57,138-159`） | `POST /api/v1/auth/refresh`，HttpOnly Cookie 轮换 |
| 登录接口 | `POST /login`，body `{username,password,code,uuid}`（`R3/src/api/login.js:4-20`）；返回 `{code:200,msg:'操作成功',token}`（`SysLoginController.java:56-64`，**token 在顶层**） | `POST /api/v1/auth/login`，body `{username,password,rememberMe}`；返回 `{data:{accessToken, tokenType, expiresAt, account}}` + Set-Cookie |
| 验证码 | `GET /captchaImage`（`R3/src/api/login.js:57-66`）→ `{code:200, captchaEnabled, uuid, img(base64 gif)}`；登录输入图形计算结果 `code`；默认开启（`RB/sql/ry_20261117.sql:552` 为 `sys.account.captchaEnabled='true'`；`SysConfigServiceImpl.selectCaptchaEnabled` 空值默认 `true`）；关闭后前端自动隐藏验证码字段（`R3/src/views/login.vue:143-150`） | 无验证码 |
| 其他认证 | `GET /getInfo`、`GET /getRouters`（`R3/src/api/login.js:27-35`、`R3/src/api/menu.js:4-9`）；`POST /logout`；锁屏 `POST /unlockscreen`（`R3/src/api/login.js:43-49`；后端 `SysIndexController.java:43-44`） | `/api/v1/auth/me`、`/logout`、`/password` |
| 登录页默认值 | `loginForm` 预填 `admin / admin123`（`R3/src/views/login.vue:81-87`）；`rememberMe` 把用户名、jsencrypt 加密后的密码、rememberMe 写入 JS Cookie 30 天（`:112-121`） | 无预填 |
| 头像/上传 | `getInfo` 头像拼 `VITE_APP_BASE_API + avatar`；资源 `/profile/**` 映射 `file:${ruoyi.profile}/`（`RB/ruoyi-framework/.../config/ResourcesConfig.java:30-34`）；上传 `POST /common/upload` 返回 `/profile/upload/...` | `/api/v1/...` 上传/受保护 blob |

**结论**：RuoYi-Vue3 是"`{code,msg,data}` + body 401 + JS Cookie token + 无 refresh"体系；旧门户是"HTTP 状态 + `{data,meta}` + 内存 token + HttpOnly refresh"体系。**它们可以共用一个后端，但绝不能共用一套 token/拦截器/会话。**

### 1.4 构建与部署基线（RuoYi-Vue3 侧）

- `R3/vite.config.js:18`：`base: VITE_APP_ENV === 'production' ? '/' : '/'`——**目前写死 `/`**，必须改为 `/admin-ui/`（或用环境变量注入）。
- `R3/vite.config.js:55-57`：开发端口 `80`、`host: true`、`open: true`；`:62-75` 代理 `/dev-api` → `http://localhost:8080` 并 `rewrite` 去掉 `/dev-api`；另有 `^/v3/api-docs/(.*)` → 后端。
- 构建输出：`dist/`，entry/chunk 在 `static/js/[name]-[hash].js`，资产在 `static/[ext]/[name]-[hash].[ext]`（`:29-43`）；`VITE_BUILD_COMPRESS=gzip` 时 `vite-plugin-compression` 额外产出 `.gz` 文件，原文件保留（`R3/vite/plugins/compression.js`）。
- `R3/index.html`：`<link rel="icon" href="/favicon.ico">`、`<title>%VITE_APP_TITLE%</title>`、`<script type="module" src="/src/main.js">`、加载动画、IE 跳 `/html/ie.html`；`public/` 仅 `favicon.ico`。
- **无 Dockerfile/nginx.conf**：部署需自建——本方案把它并入现有 `web` 镜像（Node 22 构建 → 复制到 Caddy `/srv/admin-ui`），无需新增容器。

---

## 2. 推荐接入拓扑

### 2.1 结论与理由

**推荐：同源、同 Caddy、同 `api:8080`，RuoYi-Vue3 独立挂 `/admin-ui/`，API 走 `/admin-api/`。**

```
                      浏览器（同源 https://<OPENLIMS_SITE_ADDRESS>）
        ┌───────────────────────────────┬─────────────────────────────────────┐
        │ 旧门户（OpenLIMS Vue3）         │ RuoYi-Vue3 管理后台                   │
        │ /  /login  /admin  /profile ... │ /admin-ui/  /admin-ui/login  /admin-ui/system/user
        └──────────────┬────────────────┴──────────────────┬──────────────────┘
                       │ fetch /api/v1/*（Bearer HS256，    │ axios /admin-api/*（Bearer HS512，
                       │ 内存 token + HttpOnly refresh）    │ Admin-Token Cookie）
                       ▼                                    ▼
                 ┌──────────────────────────── Caddy (web:80/443) ─────────────────────────────┐
                 │ /api/*            → reverse_proxy api:8080（不去前缀）                        │
                 │ /actuator/health  → reverse_proxy api:8080                                    │
                 │ /admin-api/*      → uri strip_prefix /admin-api → reverse_proxy api:8080     │
                 │ /admin-ui/*       → 静态 /srv/admin-ui（SPA fallback /index.html）           │
                 │ 其他              → 静态 /srv（旧门户，SPA fallback）                         │
                 └──────────────────────────────────────┬──────────────────────────────────────┘
                                                        ▼
                 api:8080（RuoYi Boot 多模块 + ruoyi-openlims）
                 ├─ @Order(1) OpenLimsSecurityConfig: /api/v1/**、/actuator/** → HS256 JWT、/api/v1/auth/*
                 └─ RuoYi 默认链: /login /captchaImage /getInfo /getRouters /system/** /monitor/** /profile/**
                         ├─ Redis: captcha_codes:<uuid>、login_tokens:<uuid>（30min 滑窗）
                         └─ MySQL/H2: sys_user/sys_role/sys_menu/... + OpenLIMS account 表（P1 独立）
```

**理由**
1. RuoYi-Vue3 是完整的后台 SPA，只依赖同源 `/admin-api` 与自身静态路径；同源同 Caddy 不新增端口/域名/证书/跨域，现有 Caddy 已有 `encode zstd gzip` 与安全头。
2. `/admin-api` 去前缀后，`/login`、`/getInfo`、`/getRouters`、`/system/**`、`/monitor/**`、`/profile/**` 全部原样落到 RuoYi 默认链——**不需要为管理端改任何接口路径或 `VITE_APP_BASE_API` 之外的协议**。同时不与旧门户 `/api/*` 冲突（前缀 `/api/` 不匹配 `/admin-api/`）。
3. `admin-ui/` 独立成工程：旧门户 `package.json` 保持 Vue3+Vite8+Tailwind+TipTap；管理端是 Vue3+Vite6+Element Plus——**依赖树不合并**，各升各的，互不污染 lockfile/构建。
4. 后端已把 OpenLIMS 兼容层放在 `ruoyi-openlims` 的 `OpenLimsSecurityConfig`（`@Order(1)`，仅匹配 `/api/v1/**` 和 `/actuator/**`），RuoYi 默认 `SecurityConfig` 处理其余路径。**该结构天然支持本文双前端方案，无需再拆过滤器链**。

### 2.2 为什么不是"用 `/admin/`"：旧门户路由冲突（重要）

旧门户已占用 `/admin`：
- `src/router/index.js:143-182`：`path: '/admin'`，`component: AdminLayout`，`meta.roles: ['TEACHER','CORE_STUDENT']`，子路由 `''`（总览）、`members`、`points`、`recruitment`、`tasks`、`tasks/onboarding`（redirect 到 `/admin/tasks?type=onboarding`，`:155-158`）、`tasks/:taskId/progress`、`bounties`（redirect 到 `/admin/tasks?type=bounty`，`:164-168`）、`bounties/:taskId/claims`、`achievements`、`homepage`、`ai`。
- 全 `src/` 共 **34 处 `/admin` 引用**：`src/router/index.js:145,157,167`；`src/components/AdminLayout.vue:39-46,66-67`；`src/components/CommandPalette.vue:43-50`；`src/components/PortalShell.vue:71`；`src/views/CompetitionsView.vue:84`；`src/views/AdminTaskManagementView.vue:24`；`src/views/AdminTasksView.vue:451`；`src/views/AdminTaskProgressView.vue:142`；`src/views/AdminHomepageView.vue:739,1097,1110,1250,1258`；`src/views/AdminRecruitmentView.vue:779`；`src/views/AdminBountiesView.vue:695`；`src/views/AdminBountyClaimsView.vue:180`。
- Caddy 的 `/admin/*` 一旦交给 RuoYi SPA，旧门户 `/admin/members` 等再也不会到达 Vue3 业务路由；旧门户顶栏"后台管理"、命令面板、审核后的返回链接全部落到 RuoYi 404。
- 反过来说，旧门户的业务管理页（成员管理、积分、招新、任务、悬赏履约、成果审核、首页编辑、AI 平台）在 RuoYi-Vue3 中**没有对应页面**；它们仍是旧门户的一部分，必须保留。**所以后台管理端与旧门户业务后台是两类页面，不能共用 `/admin`。**

**两选一**：
| 方案 | RuoYi 基路径 | 旧门户业务后台 | 旧门户改动 | 适用 |
| --- | --- | --- | --- | --- |
| **A（推荐）** | `/admin-ui/` | 保持 `/admin` | **0 行** | 尽快上线管理端、零回归 |
| B（仅强需求） | `/admin/` | 改 `/manage/`（或 `/workspace/`） | 路由 + 34 处链接，约 12 个文件 | 必须占用 `/admin` 品牌路径，且接受旧链接迁移/重定向 |

> 若业务希望统一入口：可在旧门户 `AdminLayout` 顶栏把"系统管理"指向 `/admin-ui/`（新标签或同窗），但这是 P2 的 UX 决策，**不是接入前置**。

---

## 3. 可执行改造清单

> 以下改动均**尚未执行**；是 P0/P1 的施工清单。除 `admin-ui/` 与根部署文件外，不改旧门户业务代码。

### 3.1 第一步：复制独立前端工程

```powershell
# 在仓库根执行；先确认 .upstream/RuoYi-Vue3 是干净的 3.9.3 基线
Copy-Item -Recurse .upstream\RuoYi-Vue3 admin-ui
Remove-Item -Recurse -Force admin-ui\.git -ErrorAction SilentlyContinue
Remove-Item -Recurse -Force admin-ui\node_modules,admin-ui\dist -ErrorAction SilentlyContinue
# 生成并提交 lockfile（上游 .gitignore 忽略它，需要改成允许跟踪）
cd admin-ui
npm install --registry=https://registry.npmmirror.com   # Node 22；首次生成 package-lock.json
npm run build:prod                                       # 验证基线；产物 admin-ui/dist
```

- **不要**把 RuoYi-Vue3 的依赖合进根 `package.json`，也不要给根 `src/` 加 Element Plus/别名；两个工程各自 `npm ci`。
- `admin-ui/.gitignore` 当前忽略 `package-lock.json`、`yarn.lock`；提交 lockfile 前删除该行（或 `git add -f admin-ui/package-lock.json`）。`node_modules/`、`dist/` 保持忽略。
- 根 `.dockerignore` 需排除 `.upstream`、`admin-ui/node_modules`、`admin-ui/dist`、`.git`，避免 Docker 上下文带入无关大文件（当前 `.dockerignore` 154 字节，需按实际内容核对）。

### 3.2 `admin-ui/` 最小改动（必改 4 项 + 可选 5 项）

| # | 文件 | 现状 | 改为 | 原因/证据 |
| --- | --- | --- | --- | --- |
| 必 1 | `admin-ui/vite.config.js:18` | `base: VITE_APP_ENV === 'production' ? '/' : '/'` | `base: '/admin-ui/'`（或从 env 读 `VITE_APP_BASE_PATH`，默认 `/admin-ui/`） | 产物引用 `/admin-ui/static/...`；`import.meta.env.BASE_URL` → `/admin-ui/`，`R3/src/router/index.js:170` 与 `R3/src/utils/request.js:90` 自动在 `/admin-ui/` 下工作 |
| 必 2 | `admin-ui/.env.production:2,8` | `VITE_APP_TITLE = 若依管理系统`；`VITE_APP_BASE_API = '/prod-api'` | `VITE_APP_TITLE = OpenLIMS 管理后台`（可选）；**`VITE_APP_BASE_API = '/admin-api'`** | axios `baseURL`（`R3/src/utils/request.js:16`）与头像拼接（`R3/src/store/modules/user.js`）统一走 `/admin-api` |
| 必 3 | `admin-ui/index.html` favicon | `<link rel="icon" href="/favicon.ico">` | `<link rel="icon" href="%BASE_URL%favicon.ico">` | 避免子路径下 favicon 404（Vite build 后应输出 `/admin-ui/favicon.ico`；若已自动加 base，此改动仍等价） |
| 必 4 | `admin-ui/.env.development` + `vite.config.js:55-75` | `VITE_APP_BASE_API='/dev-api'`；server.port 80、open true；proxy `/dev-api`、`^/v3/api-docs/` | 开发环境可保持 `/dev-api` 并沿用现有 proxy（推荐）或统一 `/admin-api`；若保持 `/dev-api`，**无需改 proxy**；只把 `server.port` 改为 `5174`（避免与旧门户 5173 冲突，`src` 默认 5173）、`open: false` 可选。如统一 `/admin-api`，则 proxy key 改 `/admin-api` 且 rewrite 同规则 | 开发期热更新直达 `http://localhost:5174/admin-ui/`；Vite 代理保证同源，无 CORS。**生产只认 `.env.production` 的 `/admin-api`** |
| 可 1 | `admin-ui/src/utils/auth.js:9-15` | `Cookies.set(TokenKey, token)` / `Cookies.remove(TokenKey)`（默认 path `/`） | 若希望隔离：`Cookies.set(TokenKey, token, { path: '/admin-ui/' })`、`Cookies.remove(TokenKey, { path: '/admin-ui/' })`（`getToken` 不变） | 把 `Admin-Token` 限定在 `/admin-ui/` 路径，旧门户所在 `/` 路径的 JS 读不到它，降低 XSS 横向风险。**注意**：路径必须与最终 base 一致；若仓库里已有旧的 `/` 同名 cookie，先 `Cookies.remove(TokenKey)` 一次；如采用 `/admin/` 方案则改为 `path: '/admin/'`。JS Cookie 仍非 HttpOnly（RuoYi 设计使然） |
| 可 2 | `admin-ui/src/views/login.vue:81-87` | 预填 `username:"admin", password:"admin123"` | 生产改为空串 `username:"", password:""`；`rememberMe` 可保留但不建议；`register` 保持 false | 避免生产暴露默认凭据；`RB/sql` 初始 admin/admin123 上线后必须改密 |
| 可 3 | `admin-ui/src/views/login.vue:112-121` | rememberMe 把密码 jsencrypt 后存 JS Cookie 30 天 | 生产可禁用/移除；或仅存用户名 | 避免可逆/可重放的凭据落 Cookie；非本次必需 |
| 可 4 | `admin-ui/src/views/index.vue` | RuoYi 欢迎首页（含官网/QQ 外链） | 换成 OpenLIMS 管理后台欢迎页，或登录后 `redirect: '/system/user'`（改 `R3/src/router/index.js` / `sys_menu`） | 避免把 RuoYi 官网当管理首页；非必须，P2 品牌打磨 |
| 可 5 | `admin-ui/src/settings.js` | `footerVisible:false`、`footerContent:'Copyright © 2018-2026 RuoYi. All Rights Reserved.'`；`R3/src/views/login.vue:75` 引用 footerContent | 可改 `footerContent: 'OpenLIMS 管理后台'` 或 `footerVisible:false` | 品牌统一，非功能必需；标题/Logo 在 `src/assets/logo/`、`settings.sidebarLogo` |

**无需改动的文件（确认）**：
- `admin-ui/src/router/index.js`：`createWebHistory(import.meta.env.BASE_URL)` 已用 base（`:170`）；所有静态/动态路由保持 app 内路径。
- `admin-ui/src/permission.js`：守卫使用 `getToken()`、`/login?redirect=...`，Vue Router 自动拼 base；无需改。
- `admin-ui/src/api/login.js`、`api/menu.js`、`utils/request.js`：`baseURL`、`Authorization`、`getInfo/getRouters` 都按现有相对路径工作；`request.js:90` 已用 `BASE_URL + 'index'`，在 `/admin-ui/` 下会跳 `/admin-ui/index`。
- `admin-ui/src/store/modules/permission.js`：`import.meta.glob` 与 `res.data` 匹配，无需改。
- **旧门户 `src/**`、根 `package.json`、根 `vite.config.js`、根 `index.html`：0 改动**（`/admin` 冲突在方案 A 下不存在）。

**已知上游健壮性点（建议 P2 顺手修，不是接入阻塞）**：
- `admin-ui/src/utils/request.js:84-93`：401 分支先 `useUserStore().logOut()` 再 `location.href`；若 `/logout` 自身失败（token 已失效等），`logOut()` reject，跳转可能不执行。可在 confirm 后直接 `removeToken(); location.href = import.meta.env.BASE_URL + 'login'`，或 `.catch(() => {})` 后再跳。实际是否触发需联调验证。
- `request.js:18` 超时 10s：对导出/大文件下载偏短（`download` 可能有独立超时需求），按需调整。
- `Admin-Token` 是 JS 可读 Cookie：必须配 CSP/避免 XSS；旧门户的 `openlims_refresh_token` 是 HttpOnly，安全性更高，这也是本方案不把旧门户迁到 RuoYi 原生认证的原因之一。

### 3.3 根 `Dockerfile`：增加 admin 构建阶段并复制进 Caddy 镜像

现有 `Dockerfile`（16 行）构建旧门户 `dist` 到 `/srv`。建议改为（保留原步骤，仅加 `admin-build` stage 与一行 COPY）：

```dockerfile
FROM node:22-alpine AS build
WORKDIR /workspace
COPY package.json package-lock.json ./
RUN npm ci
COPY index.html vite.config.js ./
COPY config ./config
COPY public ./public
COPY src ./src
ARG VITE_UI_PRESET
RUN VITE_UI_PRESET="$VITE_UI_PRESET" npm run build

# --- 新增：RuoYi-Vue3 后台管理端 ---
FROM node:22-alpine AS admin-build
WORKDIR /admin
COPY admin-ui/package.json admin-ui/package-lock.json ./
RUN npm ci
COPY admin-ui/ ./
RUN npm run build:prod

FROM caddy:2.11-alpine
COPY LICENSE /usr/share/licenses/openlims/LICENSE
COPY deploy/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /workspace/dist /srv
COPY --from=admin-build /admin/dist /srv/admin-ui
EXPOSE 80 443
```

- `admin-build` 使用与旧门户相同的 `node:22-alpine`；RuoYi-Vue3 要求 Node 22 兼容（Vite 6），构建前需提交 `admin-ui/package-lock.json` 以支持 `npm ci`；若暂不提交 lockfile，则 `RUN npm install --registry=https://registry.npmmirror.com`（但应尽快提交 lockfile 保证可复现）。
- 两个前端各自有独立 `npm ci` 缓存层：`package.json`/lockfile 未变时不会重复安装；`COPY admin-ui/ ./` 时通过 `.dockerignore` 排除 `admin-ui/node_modules`、`admin-ui/dist`、`admin-ui/.git`。
- 产物落在 `/srv/admin-ui`，与旧门户 `/srv` 配对；Caddy 静态目录在镜像内只读，`read_only: true` 仍成立。
- 若团队暂不想改 `web` 镜像：可另建 `admin-ui/Dockerfile`（node:22 构建 + `nginx:alpine` 提供 `/admin-ui/`，挂在 `backend` 网络），Caddy 改为 `handle /admin-ui/* { reverse_proxy admin:80 }`。**不推荐**：多一个容器、要处理 nginx 的 base alias/fallback 与 `/admin-api` 归属；当前同镜像方案更简单。
- 如 CI（`.github/workflows/ci-images.yml`）构建 `openlims-web`，需保证 `admin-ui/` 在其 Docker build context 内（仓库根），并加一条 `cd admin-ui && npm ci && npm run build:prod` 的独立校验 job；旧门户 `npm run check` 不受影响。

### 3.4 根 `deploy/Caddyfile`：追加 `/admin-api` 与 `/admin-ui`（保持旧路由不变）

现有路由见 `deploy/Caddyfile:19-35`（`handle /api/*`、`handle /actuator/health`、兜底静态）。在 `handle /actuator/health { ... }` 之后、兜底 `handle { ... }` 之前加入：

```caddyfile
    redir /admin-ui /admin-ui/ 308

    handle /admin-api/* {
        uri strip_prefix /admin-api
        reverse_proxy api:8080
    }

    handle_path /admin-ui/* {
        root * /srv/admin-ui
        try_files {path} /index.html
        @adminShell path / /index.html
        header @adminShell Cache-Control "no-cache, no-store, must-revalidate"
        @adminAssets path /static/* /assets/*
        header @adminAssets Cache-Control "public, max-age=31536000, immutable"
        file_server
    }
```

要点：
- `handle_path /admin-ui/*` 会剥掉 `/admin-ui` 前缀；`root * /srv/admin-ui`；深链 `/admin-ui/system/user` 找不到文件时回退 `/index.html`（`try_files {path} /index.html`），由 Vue Router 在 base 内解析。**不要在 `handle_path` 里再 `try_files /admin-ui/index.html`**（前缀已剥，会 404）。
- `handle /admin-api/*` 用 `uri strip_prefix /admin-api`，将 `/admin-api/login` 变成后端 `/login`、`/admin-api/profile/avatar/...` 变成 `/profile/avatar/...`、`/admin-api/system/user/list` 变成 `/system/user/list`。
- 已有 `handle /api/*` 只匹配 `/api/...`，不会匹配 `/admin-api/...`；两条 `handle` 互斥且都在兜底 `handle` 之前。`redir /admin-ui /admin-ui/ 308` 放在 site 内（Caddy 指令顺序中 `redir` 先于 `handle` 执行）。
- 全局 `encode zstd gzip` 已覆盖 admin 静态资源；`VITE_BUILD_COMPRESS=gzip` 产生的 `.gz` 文件为冗余但无害。若要用预压缩，在 `file_server` 里加 `precompressed gzip` 并验证（可选，非必需）。
- 全局安全头 `X-Frame-Options DENY` 对 Element Plus 管理端无碍（不使用 iframe）；若后台需要 iframe 内嵌（一般不需要），需单独放开。
- 静态缓存：旧规则 `@hashedAssets path /assets/*` 只覆盖旧门户；RuoYi-Vue3 用 `/admin-ui/static/*`，上面已加 `immutable`；`index.html` 用 `no-cache`，避免发版后旧壳引用旧 hash。

**若采用 `/admin/` 方案**（见 §5.2）：把上面 `/admin-ui` 全部替换为 `/admin`、`/srv/admin-ui` 可保留为内部目录名、Vite `base` 改 `'/admin/'`、Cookie path 改 `'/admin/'`；旧门户业务后台路径先改为 `/manage`。**切勿在未迁移旧 `/admin` 路由时配置 `/admin/*` → RuoYi。**

### 3.5 根 `compose.yaml`：Redis、上传卷、环境变量

现有 `compose.yaml` 只有 `mysql`、`api`、`web`（+可选 `pgvector`），**没有 Redis**。RuoYi 登录/验证码/会话/监控都依赖 Redis（官方 `application.yml:71-93` `spring.data.redis`；`TokenService.java:77-78,153-159`；`CaptchaController.java:58,78`）。

建议增量（P1 必须；生产 profile）：

```yaml
  redis:
    image: redis:7-alpine
    restart: unless-stopped
    command: ['redis-server', '--appendonly', 'no', '--maxmemory', '128mb', '--maxmemory-policy', 'allkeys-lru']
    healthcheck:
      test: ['CMD', 'redis-cli', 'ping']
      interval: 10s
      timeout: 3s
      retries: 10
    mem_limit: 64m
    logging: *default-logging
    networks: [backend]
```

- `api.environment` 增加：`REDIS_HOST: redis`、`REDIS_PORT: 6379`、`RUOYI_TOKEN_SECRET: ${RUOYI_TOKEN_SECRET}`（≥强随机，勿用默认 `abcdefghijklmnopqrstuvwxyz`，见 `RB/ruoyi-admin/src/main/resources/application.yml:100`）、`RUOYI_PROFILE_PATH: /data/ruoyi-upload`（与根 `application.yml:10` 的 `${RUOYI_PROFILE_PATH:./data/ruoyi-upload}` 对齐）；`depends_on` 加 `redis: condition: service_healthy`。
- `api.volumes` 增加 RuoYi 上传目录：`${OPENLIMS_DATA_ROOT:-/srv/openlims/data}/ruoyi-upload:/data/ruoyi-upload`（旧门户上传卷 `/var/lib/openlims/uploads` 保留不动）。若希望后台头像/上传与旧门户上传共享同一卷，可把 `RUOYI_PROFILE_PATH` 指向同一个挂载点下的子目录，但要确认 `/profile/**` 暴露范围与旧门户上传目录不混（避免把旧业务附件经 `/profile/**` 全量公开）。
- `web` 若从本仓库构建（而非 ghcr 预构建）：在 CI 构建并推送 `openlims-web` 新镜像；`web` 本身无需新增端口/网络。`web` 只要 `depends_on api healthy`，Redis 是 api 内部依赖，不影响 web 启动顺序。
- 如果 P1 初期不接 RuoYi 原生登录、仅用旧门户，Redis 可暂不启用；**一旦启用 `/admin-ui/` 管理端（登录/验证码/token），Redis 必须就绪**。当前根 `application-local.yml` 是 H2 + 内存缓存的本地方案，不能替代生产 Redis 的结论；以生产 profile 配置为准。

### 3.6 后端配置/数据前置（管理端可用所需）

| 项 | 要求 | 证据/说明 |
| --- | --- | --- |
| `sys_*` 表与初始数据 | 执行 `RB/sql/ry_20261117.sql`（+ `quartz.sql`，若启用定时任务）；至少存在 `sys_user`（默认 `admin/admin123`）、`sys_role`、`sys_menu`、`sys_role_menu`、`sys_config` | `RB/sql/ry_20261117.sql:552-553`；`SysLoginController.java:72-106` |
| 管理员密码/密钥 | 首次登录后立即改 `admin` 密码；`RUOYI_TOKEN_SECRET` 用高强度随机；Druid 控制台 `ruoyi/123456` 与 `/druid/**`、`/swagger-ui/**` 生产必须限制/关闭 | `RB/ruoyi-admin/src/main/resources/application-druid.yml:44-51`；`RB/ruoyi-admin/src/main/resources/application.yml:119-131`；`RB/ruoyi-framework/.../config/SecurityConfig.java:103-106` |
| `sys_config` | `sys.account.captchaEnabled` 保持 `true`（默认）→ 管理端登录显示图形验证码；若设 `false`，`/captchaImage` 返回 `captchaEnabled:false`，前端自动隐藏验证码字段，可作内网应急降级 | `RB/sql/ry_20261117.sql:552`；`CaptchaController.java:49-51`；`R3/src/views/login.vue:143-150` |
| `sys_menu` | 管理端菜单保持 RuoYi 原生 `path`/`component`；`若依官网`（id=4，外链）与演示/工具菜单（`tool/*`）生产可按需隐藏或删除；`tool/build`、`tool/gen`、`tool/swagger` 若保留需确认对应 view 存在（R3 有 `tool/build`、`tool/gen`、`tool/swagger`） | `RB/sql/ry_20261117.sql:162-165,182-184`；`R3/src/views/tool/**` |
| `sys_role` 与 OpenLIMS 角色 | P1：后台权限由 `sys_role`/`sys_role_menu` 决定，`admin` 默认全量；业务角色 `TEACHER/CORE_STUDENT`（旧门户 `meta.roles`）**不会自动**获得管理端权限。若要让业务管理员进后台，在 `sys_user` 建/映射账号并授予对应 `sys_role` 菜单。P2 再统一身份 | `SysLoginController.java:78-80`；旧门户 `Role.java` 与 `OpenLimsSecurityConfig.java:46` |
| `/profile/**` | `ruoyi.profile` 指向可写卷；Caddy `/admin-api/profile/**` 去前缀后可访问；`ResourcesConfig.java:30-34` 映射文件；注意它是 `permitAll` 静态资源 | `RB/ruoyi-framework/.../config/ResourcesConfig.java:30-34`；`SecurityConfig.java:105` |
| Redis 不可用时的表现 | `/captchaImage` 500、`/login` 失败、`/getInfo` 401（`login_tokens:<uuid>` 取不到）；先查 Redis 连通性与 `REDIS_HOST/PORT` | `TokenService.java:77-78`；`CaptchaController.java:58,78` |
| CORS | 同源部署无需改；RuoYi 默认 `CorsFilter` 允许 `*`（无 allowCredentials）；若未来管理端独立子域，需改为白名单并保留 `Authorization` 头；不要依赖 `*` + credentials | `RB/ruoyi-framework/.../config/ResourcesConfig.java:54-70` |

---

## 4. 管理端登录与会话流程（逐步）

### 4.1 URL 与接口映射（经 Caddy 去前缀）

| 浏览器请求 | Caddy 处理后到 `api:8080` | 后端处理器 / 结果 |
| --- | --- | --- |
| `GET /admin-ui/`、`/admin-ui/login`、`/admin-ui/system/user` | 静态 `/srv/admin-ui/index.html`（SPA fallback） | Vue Router `BASE_URL=/admin-ui/` 解析到 `/`、`/login`、`/system/user` |
| `GET /admin-ui/static/js/index-*.js`、`/admin-ui/favicon.ico` | 静态文件 | 200；缺失资源回退 index，需核对构建产物 |
| `GET /admin-api/captchaImage` | `GET /captchaImage` | `CaptchaController.java:45-80`：`{code:200, captchaEnabled, uuid, img}`；`img` 为 base64 gif |
| `POST /admin-api/login` | `POST /login` | `SysLoginController.java:56-64`：`{code:200, msg:'操作成功', token:'<JWT>'}` |
| `GET /admin-api/getInfo`（Bearer） | `GET /getInfo` | `{code:200, user:{...}, roles:[...], permissions:[...], pwdChrtype, isDefaultModifyPwd, isPasswordExpired}` |
| `GET /admin-api/getRouters`（Bearer） | `GET /getRouters` | `{code:200, data:[...菜单路由...]}` → `generateRoutes()` 动态 addRoute |
| `POST /admin-api/logout`（Bearer） | `POST /logout` | `LogoutSuccessHandlerImpl` 删除 Redis `login_tokens:<uuid>`，`{code:200, msg:'退出成功'}` |
| `GET /admin-api/profile/...` | `GET /profile/...` | `ResourcesConfig.java:30-34` 映射 `file:${ruoyi.profile}/`；头像/上传文件 |
| `GET /admin-api/system/user/list` 等 | `/system/...`、`/monitor/...`、`/tool/...` | RuoYi 默认链，`@PreAuthorize`/`LoginUser` 校验；需 `getInfo` 的 permission |
| `GET /admin-api/monitor/server` | `/monitor/server` | RuoYi `ServerController`（不是 `/actuator`；`OpenLimsSecurityConfig` 只匹配 `/api/v1/**`、`/actuator/**`，不影响 `/monitor/**`） |
| `GET /admin-api/druid/**`、`/admin-api/swagger-ui/**` | `/druid/**`、`/swagger-ui/**` | 默认 `permitAll`（安全风险，生产限制/关闭） |

> **注意**：`/admin-api` 前缀只在 Caddy 层剥离；直接访问后端 `:8080` 时仍是 `/login`、`/getInfo` 等原生路径。不要配置 `server.servlet.context-path=/admin-api`，也不要改 RuoYi 控制器路径，否则 `/api/v1` 旧门户会连带受影响。

### 4.2 首次进入 → 登录 → 动态菜单（时序）

1. 浏览器打开 `https://<host>/admin-ui/` → Caddy 返回 `admin-ui/index.html`；Vue 以 `BASE_URL=/admin-ui/` 启动；Router 匹配 `/` → redirect `/index`；无 `Admin-Token` → 守卫重定向 `/admin-ui/login?redirect=/index`（`R3/src/permission.js:21-70`）。
2. `login.vue` `onMounted`（`getCode()`，`:164`）→ `GET /admin-api/captchaImage`（`isToken:false`，不带 Authorization）；后端 `CaptchaController` 生成数学题，验证码答案存 Redis `captcha_codes:<uuid>`（`:58,78`），返回 `uuid`、`img`（base64 gif）与 `captchaEnabled`；前端设置 `codeUrl` 与 `loginForm.uuid`（`R3/src/views/login.vue:143-150`）。
3. 用户输入账号/密码/验证码 → `handleLogin` → `userStore.login(loginForm)` → `POST /admin-api/login` body `{username,password,code,uuid}`（`R3/src/api/login.js:4-20`）→ 去前缀 `/login` → `SysLoginService.login` 校验验证码（`validateCaptcha`：Redis `captcha_codes:<uuid>`；空/过期/错误分别抛 `CaptchaExpireException`/`CaptchaException`）→ `AuthenticationManager` → `UserDetailsServiceImpl` 查 `sys_user` → `TokenService.createToken`：JWT HS512，claims `login_user_key=<uuid>`；Redis `login_tokens:<uuid>` 存 `LoginUser`，`expireTime=30min`（`TokenService.java:122-127,153-159`）→ 返回 `{code:200,msg:'操作成功',token}`。
4. 前端 `setToken(res.token)` 写 `Admin-Token` Cookie（`R3/src/store/modules/user.js` login action）→ `router.push({ path: redirect || '/' })`（`R3/src/views/login.vue:123-131`，router 自动加 base）。
5. 守卫：`getToken()` 有值，`roles.length===0` → `getInfo()` → `GET /admin-api/getInfo` 带 `Authorization: Bearer <JWT>` → `TokenService.getLoginUser` 解析 JWT 得 uuid → Redis `login_tokens:<uuid>` → `LoginUser`；`PermissionService` 计算 roles/permissions；返回 user/roles/permissions 等；`getInfo` 时若权限变化会刷新 token TTL（`SysLoginController.java:81-85`）。
6. `generateRoutes()` → `GET /admin-api/getRouters` → `menuService.selectMenuTreeByUserId` + `buildMenus` → `res.data` 路由数组；前端按 `component` 字符串匹配 `views/**` 动态注册；侧边栏来自 `sidebarRouters`。
7. 进入 `/admin-ui/index` 或目标路由；后续业务请求全部走 `/admin-api/**`，带 `Authorization: Bearer <Admin-Token>`。

**退出**：`userStore.logOut()` → `POST /admin-api/logout`（带 Bearer）→ 后端删 Redis key、清 SecurityContext；前端清空 `token/roles/permissions` 并 `removeToken()`（`R3/src/store/modules/user.js` logOut）。

**会话过期（无 refresh）**：任意请求 body `code=401` → `request.js:84-93` 弹确认框 → `logOut()` → `location.href = BASE_URL + 'index'`（即 `/admin-ui/index`）；随后守卫无 token 再跳 `/admin-ui/login?redirect=...`。Token 30 分钟滑窗：每次请求剩余 ≤20 分钟则续 Redis TTL（`TokenService.java:138-159`），长时间无操作会过期。**不存在 `/refresh` 接口**；不要给管理端配置旧门户的 refresh 流程。

**验证码关闭**：若运维把 `sys_config.sys.account.captchaEnabled` 设为 `false`，`/captchaImage` 返回 `captchaEnabled:false` 且无 `img/uuid`；`login.vue` 自动隐藏验证码行（`v-if`）并跳过校验；`SysLoginService.validateCaptcha` 也跳过。前端无需改代码。**默认保持开启**。

---

## 5. `/admin/` 基路径专题

### 5.1 方案 A（推荐）：`/admin-ui/`

- RuoYi-Vue3 `base: '/admin-ui/'`，Caddy `handle_path /admin-ui/*`；API `/admin-api/*`；Cookie 可选 `path: '/admin-ui/'`。
- 旧门户 `/admin` 业务后台、`/members` 等所有旧路由**原样**；旧门户的 `/api/*` 原样；无需改任何 `src/` 文件。
- 入口：旧门户顶栏"后台管理"（`src/components/PortalShell.vue:71`）仍进旧门户 `/admin` 业务后台；系统管理员要进 RuoYi 后台，可直接访问 `/admin-ui/`（P2 可把"系统管理"链接加进 `AdminLayout.vue` 菜单，指向 `/admin-ui/`，一处新增）。
- 链接与书签：`/admin-ui/system/user` 可直接分享/刷新（Caddy fallback）；退出、401 跳转都在 `/admin-ui/` 内（`request.js:90`、router base）。

### 5.2 方案 B（仅当必须 `/admin/`）：旧门户业务后台迁至 `/manage/`

**前置条件**：确认业务方接受旧门户 **所有 `/admin` URL 变更**（书签、公告、外部链接会失效，可做 301 重定向）。步骤：

1. `src/router/index.js:143-182`：`path: '/admin'` → `'/manage'`；子路由 `tasks/onboarding` 的 redirect（`:157`）`/admin/tasks` → `/manage/tasks`；`bounties` 的 redirect（`:167`）`/admin/tasks` → `/manage/tasks`；其余子路由相对路径不变。
2. 更新 34 处引用（按 grep 结果全量替换 `/admin` → `/manage`；建议用 `grep -n "['\"\`]/admin" src` 复核）：
   - `src/components/AdminLayout.vue:39-46`（8 个菜单项 `to`）、`:66-67`（`route.path.startsWith('/admin/bounties/')` → `/manage/...`）；
   - `src/components/CommandPalette.vue:43-50`（8 个快捷项）；
   - `src/components/PortalShell.vue:71`（后台管理入口）；
   - `src/views/CompetitionsView.vue:84`；`src/views/AdminTaskManagementView.vue:24`；`src/views/AdminTasksView.vue:451`；`src/views/AdminTaskProgressView.vue:142`；`src/views/AdminHomepageView.vue:739,1097,1110,1250,1258`；`src/views/AdminRecruitmentView.vue:779`；`src/views/AdminBountiesView.vue:695`；`src/views/AdminBountyClaimsView.vue:180`；
   - 另需全仓搜索 `'/admin`、`"/admin`、`` `/admin``、`to="/admin` 以及可能的 `router.push('/admin...')`、`window.open('/admin...')`（当前 34 处为静态 grep；动态拼接 URL 需人工复核）；旧门户 `PortalShell` 等显示逻辑。
3. 旧门户 `AdminLayout`、`CommandPalette` 中用户可见文案"后台管理"可保留，路径改 `/manage`；`src/router/index.js:183` 兜底仍 `/:pathMatch(.*)* → /`。
4. 旧链接兼容（可选）：在 Caddy 对旧 `/admin` 精确路径做 301 → `/manage/...` 映射，或在旧门户添加重定向路由。**不能做通配 `/admin/*` 重定向**——那样 RuoYi 的 `/admin/*` 无法访问；只能枚举旧业务路径（`/admin/members`、`/admin/points`、`/admin/recruitment`、`/admin/tasks*`、`/admin/bounties*`、`/admin/achievements`、`/admin/homepage`、`/admin/ai`）在 Caddy 中优先 `redir` 到 `/manage/...`；RuoYi 自身路由（`/admin/index`、`/admin/system/*`、`/admin/monitor/*` 等）走 `/admin/*` 静态。此映射易漏，**是方案 B 的主要风险**，再次说明方案 A 更稳。
5. 验收：旧门户 `CommandPalette`、`AdminLayout`、各详情页"返回"链接、`AdminHomepageView` 内链全部指向 `/manage/...`；`/manage` 下 10 个子页可访问；`/admin-ui` 仍可用（若保留 `/admin-ui` 作为备用），最终 `/admin/` 返回 RuoYi SPA，`/admin/login` 为 RuoYi 登录页、`/admin/system/user` 可刷新。
6. 完成上述后，Caddy 把 `/admin-ui` 替换为 `/admin`；`admin-ui/vite.config.js` base 改 `'/admin/'`；`admin-ui/src/utils/auth.js` Cookie path 若启用改 `'/admin/'`；`admin-ui/.env` 无需变（API 仍 `/admin-api`，或可按需改 `/admin-api` 保持）；`docs`/README 更新入口 URL。

> **S级建议**：除非验收明确要求"RuoYi 后台必须位于 `/admin/`"，否则直接采用方案 A；`/admin/` 迁移可以后置为独立小批（旧门户 34 处 + Caddy 精确重定向 + 回归），不与管理端首次上线耦合。

---

## 6. 与旧门户的会话关系

### 6.1 关系矩阵

| 维度 | 旧门户（业务端） | RuoYi-Vue3 管理端 |
| --- | --- | --- |
| 入口 | `/`、`/login`、`/admin`、`/profile` 等 | `/admin-ui/`、`/admin-ui/login` 等（方案 B：`/admin/`） |
| 登录接口 | `POST /api/v1/auth/login`（`AuthController.java:42-47`） | `POST /admin-api/login` → 去前缀 `POST /login`（`SysLoginController.java:56-64`） |
| 凭据来源 | OpenLIMS `account`（`AuthService`；`ruoyi-openlims` 的 `AccountEntity`） | RuoYi `sys_user`（`UserDetailsServiceImpl`；`sys_role`/`sys_menu` 授权） |
| 密码哈希 | BCrypt（旧 `account.password_hash` 迁移保留） | BCrypt（`sys_user.password`；`RB/.../SecurityConfig.java:123-127` 是 BCryptPasswordEncoder） |
| access token | HS256 JWT，**仅内存**（`authApi.js`） | HS512 JWT，**`Admin-Token` Cookie**（JS 可读；默认 path `/`；可选改 `/admin-ui/`） |
| refresh token | **有**：HttpOnly `openlims_refresh_token`，Path `/api/v1/auth`，`SameSite=Lax`、`Secure` 按环境；`POST /api/v1/auth/refresh` 轮换 | **无**：30 分钟 Redis TTL 滑窗（≤20min 续期）；过期需重新登录 |
| 服务端会话 | `refresh_token` 表（DB） | Redis `login_tokens:<uuid>`（`TokenService.java:77-78,153-159`） |
| 验证码 | 无 | 默认有图形验证码（`/captchaImage`；`sys.account.captchaEnabled=true`），可配置关闭 |
| 请求头 | `Authorization: Bearer <memory HS256>`；SSE 裸 fetch 同 | `Authorization: Bearer <Admin-Token HS512>`；`isToken:false` 的 login/captcha 不带 |
| API 路径 | `/api/v1/**`（Caddy `/api/*` 不去前缀） | `/admin-api/**` → Caddy 去前缀 → `/login`、`/getInfo`、`/getRouters`、`/system/**`、`/monitor/**`、`/profile/**` 等 |
| 后端安全链 | `OpenLimsSecurityConfig` `@Order(1)`，`securityMatcher("/api/v1/**","/actuator/**")`，`oauth2ResourceServer().jwt()` HS256（`OpenLimsSecurityConfig.java:35-50,53-71`） | RuoYi 默认 `SecurityConfig`（`RB/.../SecurityConfig.java:85-118`）：`JwtAuthenticationTokenFilter` 解析 HS512、Redis session；permitAll `/login`、`/captchaImage`、`/profile/**` 等 |
| 前端路由/权限 | 静态路由 + `meta.roles`（`TEACHER/CORE_STUDENT/MEMBER/VISITOR`）+ `systemAdmin` | 动态 `getRouters` 菜单 + `v-hasPermi/v-hasRole`；`roles` 来自 `sys_role.role_key` |
| 401 处理 | HTTP 401 → silent refresh → 重放一次 → 失败回 `/login` | body `code=401`（HTTP 200）→ confirm → logout → `/admin-ui/index` → `/admin-ui/login` |
| 登出 | `POST /api/v1/auth/logout`，清 refresh Cookie | `POST /admin-api/logout`，删 Redis key，清 `Admin-Token` |
| 同源 Cookie | `openlims_refresh_token`（HttpOnly，Path `/api/v1/auth`） | `Admin-Token`（JS 可读，默认 Path `/`；可选 `/admin-ui/`） |

### 6.2 结论与边界

- **两套会话互相独立**：在旧门户登录不会让 `/admin-ui/` 免登录，反之亦然；退出任一端不影响另一端。**这是 P1 有意的边界**，不是缺陷；同一自然人若同时是业务用户与系统管理员，需要分别登录。
- **没有跨 token 混用**：旧门户 `authApi.js` 只读内存变量中的 token，不读 `Admin-Token`；RuoYi-Vue3 `request.js` 只读 `Admin-Token`，不读 `openlims_refresh_token`（后者 HttpOnly，JS 也读不到）。同源同浏览器下两个 Cookie 共存，名字不冲突（`Admin-Token` vs `openlims_refresh_token`）；路径也不冲突（后者仅 `/api/v1/auth`）。
- **后端链隔离**：管理端请求去前缀后是 `/login`、`/getInfo` 等，不匹配 `/api/v1/**`，落 RuoYi 默认链；旧门户请求始终 `/api/v1/**`，落 `@Order(1)` OpenLIMS 链。**不要把 RuoYi 管理端接口挂到 `/api/v1/admin-ui` 或 `/api/v1/...` 下**，否则会被 OpenLIMS 资源服务器链当 HS256 token 校验；也不要把旧门户的 token 发给 `/admin-api/**`。
- **旧门户不受管理端登录影响**：管理端设置 `Admin-Token`（即使默认 path `/`）只会被送往后端的所有请求携带为 Cookie，但 RuoYi 后端 `TokenService.getToken` 只读 `Authorization` 头（`TokenService.java:240-248`），不读 Cookie；即使 Cookie 被送到 `/api/v1/**`，OpenLIMS 链也不读 Cookie（只读 Bearer）。所以不会"旧门户带着 admin cookie 被顶掉"或反之。**前提**：不要把旧门户改成从 Cookie 读 token。
- **身份统一（P2，可选）**：
  - 现状：管理端 `sys_user`（`admin` 等）与旧门户 `account` 是两套数据；旧门户的 `TEACHER/CORE_STUDENT` 不会自动出现在 RuoYi `sys_user`/`sys_role`，也不能登录 `/admin-ui/`。业务用户能登录旧门户但进不了管理端；RuoYi `admin` 能登录管理端，但如果没有 `account` 行，未必能登录旧门户/调用 `/api/v1/admin/**`（旧门户 `account` 的 `role` 决定）。
  - P1 建议：**先把管理端作为独立运维控制台**，只给少数系统管理员发 `sys_user`（`admin`）；旧门户业务管理员继续用旧门户 `/admin` 业务后台。这样无需迁数据即可上线，零回归。
  - P2 若要求"一个账号两端通用"：优先做**账号映射**（`sys_user` 增加 `openlims_account_id`，或把 `account` 迁为 `sys_user` 并保留 `role` 映射），两套认证仍独立但同一凭据/同一禁用状态；登录状态仍各建各的，或做短时交换票据（旧门户 token 调受保护接口换 admin token，反之亦然），**不要**让两套 token 用同一过滤器/密钥。
  - 旧门户角色 → RuoYi `sys_role` 建议：`TEACHER`→`teacher`（或 `admin`）、`CORE_STUDENT`→`core_student`、`MEMBER`→`member`、`VISITOR`→`visitor`；`sys_role_menu` 只授系统管理所需菜单。注意 RuoYi 的 `/getInfo` `roles` 返回 `role_key`（如 `admin`、`common`），`v-hasRole` 用同一字符串；与旧门户枚举大小写不同，不要直接混用 `meta.roles`。
- **CORS**：同源不需要。若管理端独立子域（`admin.example.com`）：`Admin-Token` 是 JS 读的 Cookie（admin 域自己的），API 调用带 `Authorization`，RuoYi `CorsFilter` 已 `allowedOriginPattern("*")`、允许 `Authorization` 头，理论可用；但需把 `VITE_APP_BASE_API` 配成绝对 URL 并确认 `avatar` 拼接（`VITE_APP_BASE_API + user.avatar`）成为合法 URL；同时 `VITE_APP_BASE_API` 不能再以 `/` 开头相对路径。**首选同源**，避免 CORS 配置与第三方 Cookie 问题。

---

## 7. 与当前工作区后端的衔接（已落地部分与待办）

工作区当前已存在：根 `pom.xml`、`ruoyi-admin/common/framework/generator/quartz/system`、`ruoyi-openlims`（迁移的 OpenLIMS 模块）、`sql/`；`ruoyi-openlims/src/main/java/cn/openlims/platform/config/OpenLimsSecurityConfig.java` 已用 `@Order(1)` 的 `SecurityFilterChain` 接管 `/api/v1/**`、`/actuator/**`，并保留 `@RequestMapping("/api/v1/auth")` 的 `AuthController`（Cookie `openlims_refresh_token` path `/api/v1/auth`）。RuoYi 原生 `SysLoginController`、`SecurityConfig`、`TokenService`、`CaptchaController` 均已随多模块迁入；根 `ruoyi-admin/src/main/resources/application.yml` 已参数化 `RUOYI_PROFILE_PATH`、`REDIS_HOST/PORT`、`RUOYI_TOKEN_SECRET`、`expireTime 30`（`application.yml:10,79-81,104-106`）；`application-local.yml` 提供 H2 + 内存缓存的本地方案。

**因此管理端接入前只需确认/完成**（多数已经由后端同事完成）：
1. 生产 profile 下 Redis 可达（compose 加 `redis`）；`/captchaImage` 返回正常；`/login` 能拿到 token；`/getInfo`、`/getRouters` 返回 200 code。
2. `sys_user`/`sys_role`/`sys_menu`/`sys_role_menu` 等初始化 SQL 在目标库执行；`admin` 初始密码已修改；管理员权限菜单按需裁剪（隐藏 `若依官网`、开发工具等）。
3. `RUOYI_TOKEN_SECRET` 强随机；`RUOYI_PROFILE_PATH` 映射到持久卷；`/druid/**`、`/swagger-ui/**`、`/v3/api-docs/**` 生产限制/关闭；`application.yml` 的 `springdoc`、`druid` 配置按安全基线处理。
4. 管理端 Caddy `/admin-api/*` 去前缀反代到 `api:8080`；确认 `/admin-api/profile/**` 能取到头像/上传文件；`/admin-api` 不会与 `/api/*` 冲突。
5. 旧门户回归：`OpenLimsSecurityConfig` 仍 `@Order(1)` 匹配 `/api/v1/**`、`/actuator/**`；RuoYi 的 `SecurityConfig` 的 `permitAll` 名单（`/login`、`/register`、`/captchaImage`、GET `/profile/**` 等）不会误放行旧业务 API；`/actuator/health` 仍由 OpenLIMS 链放行（Caddy 健康检查用）。
6. 若采用 `application-local.yml`（H2/内存）做本地验收：管理端 token/captcha 的 Redis 行为可能与生产不同；以生产 profile + Redis 的验收为准，至少用 stg/prod 配置跑一次登录流程。

**后端侧无需为管理端做的事**：不改 `/login`、`/getInfo`、`/getRouters`、`/system/**` 的 URL/响应包络；不改 `OpenLimsSecurityConfig` 的匹配范围（除非要合并身份，见 §6.2）；不把管理端路径塞进 `/api/v1/**`。

**旧门户后端（ruoyi-openlims）无需改动**；它的 `AuthController` 继续服务 `/api/v1/auth/*`，与 RuoYi `AuthController`（无，`SysLoginController` 负责 `/login`）不冲突。若后续把旧门户 `AccountEntity` 映射到 `sys_user`，只改 `ruoyi-openlims` 的 `AuthService`/`UserDetails`，前端契约保持不变。

---

## 8. 分阶段实施与验收

### P0 — 复制、配置、构建 spike（0.5–1 天）
- 复制 `.upstream/RuoYi-Vue3` → `admin-ui/`（排除 `.git`/`node_modules`/`dist`）；根 `.dockerignore` 加排除项。
- 改 §3.2 必改 4 项；`npm install` 生成 `admin-ui/package-lock.json`；`npm run build:prod`。
- **构建验收**：Node 22 下成功；`admin-ui/dist/index.html` 中脚本/样式路径均以 `/admin-ui/` 开头、favicon 为 `/admin-ui/favicon.ico`；`dist/static/js/index-*.js` 存在；无 `/src/main.js` 残留；`grep -R '"/prod-api"\|"/dev-api"' dist` 不命中（生产 base 已替换为 `/admin-api`）。
- 如果构建因 Node/依赖失败：记录错误，先修构建（升级/降级对应包），不要动旧门户依赖；这是 P0 的 go/no-go。

### P1 — 管理端只读接入 + 旧门户回归（1–2 天，依赖后端 Redis/DB 就绪）
- 根 `Dockerfile` 加 `admin-build`；`deploy/Caddyfile` 加 §3.4；`compose.yaml` 加 Redis/卷/env；构建并部署。
- **Caddy/静态验收**：
  - `curl -I https://host/admin-ui/` 200，`content-type: text/html`；`/admin-ui` 308 → `/admin-ui/`；
  - `curl -I https://host/admin-ui/login`、`/admin-ui/system/user` 均 200 HTML（SPA fallback）；
  - `/admin-ui/static/js/<hash>.js` 200，`cache-control` 含 immutable；`/admin-ui/favicon.ico` 200；
  - `/admin-api/captchaImage` 200 + JSON `code:200`、`captchaEnabled`、`uuid`、`img`；直接 `curl http://api:8080/captchaImage`（绕过 Caddy）同结果，确认去前缀。
- **登录/会话验收**（浏览器 network + Redis）：
  - 打开 `/admin-ui/` → 重定向 `/admin-ui/login?redirect=/index`；验证码图显示并能刷新；
  - 正确验证码 + `admin` 登录 → `POST /admin-api/login` 200 `{code:200,token}`；`document.cookie` 出现 `Admin-Token`；`GET /admin-api/getInfo` 200 且 `roles` 含 `admin`；`GET /admin-api/getRouters` 200 返回菜单；跳 `/admin-ui/index`；
  - 错误验证码/密码：提示错误、停留在 `/admin-ui/login`；验证码刷新；`sys_config` 关闭验证码后刷新页面看不到验证码输入框且能登录（可选）；
  - 刷新任意 `/admin-ui/system/...` 深链（F5）仍停留且菜单正常；新开标签直接访问 `/admin-ui/system/user` 会先跳登录，登录后回到 `/admin-ui/system/user`；
  - 点击退出 → `POST /admin-api/logout` 200；`Admin-Token` 清除；直接访问 `/admin-ui/index` 被守卫送回 `/admin-ui/login`；Redis `login_tokens:<uuid>` 被删；
  - 模拟过期（`redis-cli DEL login_tokens:<uuid>` 或等待）：下一次请求 body `code=401` → 提示并在 `/admin-ui/login` 下，不跳到旧门户 `/login`/`/index`。
- **页面验收（只读）**：`/admin-ui/system/user`、`/admin-ui/system/role`、`/admin-ui/system/menu`、`/admin-ui/monitor/logininfor`、`/admin-ui/monitor/operlog` 列表加载；头像 `/admin-api/profile/...` 200；字典加载（`useDict` → `/admin-api/system/dict/data/type/...`）；分页；导出（如 `download` 走 `/admin-api/system/...` blob）。
- **旧门户回归（必须全过）**：匿名访问 `/`、`/members/:id`、`/competition-results/:id`、`/discussions` 正常；旧 `/login` 登录/刷新页面保持登录/退出；`/api/v1/auth/refresh` Cookie 仍为 HttpOnly + Path `/api/v1/auth`；旧 `/admin` 业务后台 10 个页面与 34 处链接全部正常（方案 A 下应零改动）；`/api/v1/public/**` 匿名 200；`/actuator/health` 200；`/api/v1/admin/**` 对旧门户 `TEACHER/CORE_STUDENT` 仍可用、对 `MEMBER` 403（`OpenLimsSecurityConfig.java:44-47` 未变）。
- **跨会话边界验收**：登录 admin 后在同浏览器新开旧门户：旧门户不会因 `Admin-Token` 自动登录（"两套会话独立"）；旧门户正常用自己账号登录后，两侧同时在线、各调各的 API 均 200；旧门户退出不影响管理端，管理端退出不影响旧门户；检查浏览器请求头：`/api/v1/**` 只带旧门户 Bearer，`/admin-api/**` 只带 HS512 token，无两者串用。

### P2 — 写操作、监控、菜单裁剪、账号统一（按需，1–3 天）
- 写操作抽检：新增/编辑用户、角色授权、菜单管理（注意不要误改 `sys_menu` 导致菜单/业务路由异常；管理端菜单与旧门户静态路由无关）、参数配置、通知公告、文件上传（`/admin-api/common/upload` → `/profile/upload/...` 可访问）；操作日志与登录日志随之产生。
- 监控/工具：在线用户（依赖 Redis）、缓存（依赖 Redis）、服务监控（`/monitor/server`）；Druid、Swagger、代码生成、表单构建等**按安全要求不暴露生产**（Caddy 限制 `/admin-api/druid/*`、`/admin-api/swagger-ui/*`、`/admin-api/v3/api-docs/*` 或后端关闭配置；`/admin-api` 是统一入口时也可在 Caddy 加 `respond 403` 规则）。
- 菜单裁剪：`sys_menu` 移除"若依官网"外链（id 4）与不需要的演示/工具菜单；首页 `views/index.vue` 替换/重定向；`settings.footerContent`/Logo/标题品牌化；`login.vue` 默认凭据清空、`rememberMe` 禁用。
- 账号统一（可选，需后端参与）：映射 `account` ↔ `sys_user`；给业务管理员分配 `sys_role` 与其菜单；如要真正 SSO，设计短时票据/统一认证，不共享 token 过滤器。
- 若要直接启用 `ruoyi-ui`（Vue2）作为旧后台——**不推荐**；本方案已确认 RuoYi-Vue3（Vue3）是官方当前管理端，Node 22 兼容性、依赖与语言栈均优于 `.ruoyi-probe` 中旧 Vue2 ruoyi-ui，详见旧文与 §1。

### P3 — 可选：`/admin/` 路径迁移与统一入口
- 仅当产品明确要求 RuoYi 后台占 `/admin/`：按 §5.2 完成旧门户 `/admin`→`/manage`（34 处 + 路由 + 可选 Caddy 精确 301 + 全量回归），再把 Caddy/Vite/Cookie path 从 `/admin-ui/` 切换到 `/admin/`。**单独批次、单独验收，不与 P1 混做。**

---

## 9. 风险与待确认

| # | 风险/未知 | 影响 | 缓解/待确认 |
| --- | --- | --- | --- |
| 1 | `/admin/` 强需求与旧门户 `/admin` 冲突 | 旧业务后台被 RuoYi 遮蔽 | 默认 `/admin-ui/`；要 `/admin/` 必须先做 §5.2 的 34 处迁移；**请产品/lead 确认最终 URL** |
| 2 | RuoYi 登录默认需验证码，旧门户用户无验证码习惯 | 管理员登录多一步；体验/自动化测试需处理 | 默认保持开启；仅在受控内网可 `sys.account.captchaEnabled=false`；自动化测试先取 `/admin-api/captchaImage` 或用测试环境关闭验证码（不要生产关） |
| 3 | Redis 缺失/不可用 | `/captchaImage`、`/login`、`/getInfo`、在线用户、缓存监控全失败 | compose 加 `redis:7-alpine` 健康检查；`api` 依赖它；上线前 `redis-cli ping`；`REDIS_HOST=redis` |
| 4 | `admin-ui` 无 lockfile、未实测 Node 22 构建 | 构建失败/不可复现 | P0 立即 `npm install` 生成并提交 lockfile、`npm run build:prod`；失败则锁定并升/降相关包；不影响旧门户构建 |
| 5 | `Admin-Token` JS 可读、rememberMe 密码入 Cookie、默认 `admin/admin123` | XSS/默认凭据风险 | 改密、清预填、生产禁用 rememberMe、CSP；可选 Cookie path `/admin-ui/`；不要把管理端暴露给不必要的人 |
| 6 | 两套账号表导致"同一人两边不一致" | 管理员需分别登录，旧门户业务管理员进不了后台 | P1 接受独立；P2 映射/统一；文档明确 `sys_role` 与旧 `Role` 独立，**不要**把 `TEACHER/CORE_STUDENT` 当作 RuoYi 角色直接判权限 |
| 7 | `Admin-Token` 默认 path `/` 与旧门户同源 | 旧门户 JS 可读 admin token（理论 XSS 横向） | 可选把 `auth.js` Cookie path 收敛到 `/admin-ui/`（并清理旧 `/` 同名 cookie）；旧门户保持不读 `Admin-Token`；两套 refresh/token 不交叉 |
| 8 | RuoYi 默认放行 `/druid/**`、`/swagger-ui/**`、`/v3/api-docs/**`，Druid 默认口令 | 生产信息泄露/后台暴露 | 生产关闭 springdoc、Druid 或 Caddy 对 `/admin-api/druid/*`、`/admin-api/swagger-ui/*`、`/admin-api/v3/api-docs/*` 返 403；改 Druid 口令；`/profile/**` 注意上传文件公开范围 |
| 9 | 401 处理上游在 `/logout` 失败时可能不跳转（`request.js:84-93`） | token 过期后卡在页面 | 联调验证；按 §3.2 的补丁处理（`.catch(() => {})` 后跳 `/admin-ui/login`） |
| 10 | Caddy `handle_path` 配置错误（写成 `/admin-ui/index.html` fallback、漏 `redir`、路径冲突） | 深链 404/静态 404 | 按 §3.4 模板；用 `curl -I` 验 `/admin-ui/`、`/admin-ui/login`、`/admin-ui/static/js/*`；不要用 `/admin/*` 兜底旧 SPA 抢路由 |
| 11 | 旧门户回归被管理端改造波及 | 公开门户/业务页面异常 | 旧门户 0 改动；`OpenLimsSecurityConfig` 仍 `@Order(1)`；`/api/*`/`/actuator/health` Caddy 规则不动；按 P1 清单回归匿名页/旧登录/旧 `/admin`/旧 API |
| 12 | `sys_menu` 误把旧门户业务路由登记进去，或删除 `getRouters` 需要的菜单 | 管理端 404/白屏；业务路由不受 `sys_menu` 影响（旧门户静态路由） | 管理端菜单只服务 `admin-ui` 视图（`system/*`、`monitor/*`、`tool/*`）；**不要把旧门户 `/admin` 业务页写进 `sys_menu`**；验收每个菜单 component 在 `admin-ui/src/views` 中存在；`若依官网` 等外链/演示菜单按需关闭 |
| 13 | 上传/头像路径不一致 | 后台头像/上传裂图 | `VITE_APP_BASE_API=/admin-api`；Caddy 去前缀 → `/profile/**`；`ruoyi.profile` 持久卷；核对 `getInfo.avatar` 与原 `/api/v1` 上传目录隔离；文件上传组件实际请求 `/admin-api/common/upload` |
| 14 | 方案 B 的旧链接失效/漏改 | 用户书签 404、admin 页面内链错误 | 若走 B：全仓 grep `/admin` 复核 34 处 + 动态拼接；可选 Caddy 精确 301；列入回归；**建议延后 B** |
| 15 | 当前工作区后端以 H2/内存 local profile 演示，生产 Redis/MySQL 配置未验证 | 本地能登录、生产管理端登录失败 | 明确以生产 profile（MySQL + Redis）验收；`application-local.yml` 仅本地；上线前 `curl /admin-api/captchaImage`、登录、`getInfo`、`getRouters` 四项实机验证 |

**待确认（写进开工前 checklist）**：① 管理端基路径用 `/admin-ui/`（默认）还是必须 `/admin/`？② 管理端是否只给系统管理员用（P1 独立账号），还是要求业务管理员用旧门户账号直接进（需 P2 统一身份）？③ 生产是否保留验证码（默认保留）、是否允许管理端暴露公网/需 IP 白名单？④ 管理端是否需要 `monitor/job` 定时任务、`tool/gen` 等开发工具？⑤ `ruoyi.profile` 上传卷与旧门户上传卷是否共享？

---

## 10. 一页纸（给 lead）

- **推荐**：`admin-ui/` 独立工程（RuoYi-Vue3 3.9.3，Vue3+ElementPlus+Vite6，49 视图），挂 **`/admin-ui/`**，API **`/admin-api/`**（Caddy 去前缀 → RuoYi `/login`、`/getInfo`、`/getRouters`、`/system/**`、`/profile/**`）；旧门户 `/`、`/api/*`、旧 `/admin` 业务后台**原样保留**；同 Caddy、同 `api:8080`、同源。
- **为什么不是 `/admin/`**：旧门户 `src/router/index.js:143-182` 的 `/admin`（AdminLayout 10 个子页）+ 34 处链接会被 RuoYi 抢占；除非先迁 `/admin`→`/manage`（约 12 文件），否则必须用 `/admin-ui/`。若要求 `/admin/`，按 §5.2 单批迁移，不与 P1 耦合。
- **改动清单**：`admin-ui/` 内必改 `vite.config.js`（base `/admin-ui/`）、`.env.production`（`VITE_APP_BASE_API='/admin-api'`）、`index.html` favicon、开发端口/proxy；根 `Dockerfile` 加 `admin-build` stage 复制 `/srv/admin-ui`；`deploy/Caddyfile` 加 `/admin-api/*` strip 反代 + `/admin-ui/*` 静态 fallback；`compose.yaml` 加 `redis:7-alpine`、`RUOYI_TOKEN_SECRET`、`RUOYI_PROFILE_PATH` 卷。旧门户 `src/`、根 `package.json` 零改动。
- **登录/token**：`/admin-ui/` → `/admin-ui/login` → `GET /admin-api/captchaImage`（图形验证码，默认开）→ `POST /admin-api/login {username,password,code,uuid}` → 顶层 `token` → `Admin-Token` JS Cookie（`R3/src/utils/auth.js:3,9-11`，默认 path `/`，可选 `/admin-ui/`）→ `Authorization: Bearer <HS512 JWT>`；`getInfo` 得 `user/roles/permissions`；`getRouters` 得菜单；Redis `login_tokens:<uuid>` 30min 滑窗、无 refresh；过期 body `code=401`（HTTP 200）→ 提示 → `/admin-ui/index`。
- **与旧门户关系**：两套完全独立会话/后端链：旧门户 `/api/v1/auth/*`（HS256、内存 token、HttpOnly `openlims_refresh_token` Path `/api/v1/auth`、refresh）；管理端 `/admin-api/*` → RuoYi 原生（HS512、`Admin-Token`、Redis、无 refresh）。Cookie 名/路径不冲突，token 互不混用；**登录一端不会登录另一端（无 SSO）**；`sys_user` 与 `account` 是两套账号，P1 独立、P2 再做映射/统一。旧门户公开页与业务页不受影响。
- **前置**：P0 复制 + Node 22 构建 spike（`npm ci && npm run build:prod`、检查 dist 路径）；P1 后端 Redis/sys_* 初始数据 + Caddy/Docker + 登录/五页只读 + 旧门户回归；P2 写操作、监控、菜单裁剪、账号统一/安全加固；P3 才做 `/admin/` 迁移。
- **风险重点**：`/admin/` 路由冲突、Redis 依赖、验证码、默认 admin 密码/默认 token secret、Druid/Swagger 暴露、`Admin-Token` JS 可读、`sys_menu` 与旧门户静态路由别混、方案 B 的 34 处链接回归。
