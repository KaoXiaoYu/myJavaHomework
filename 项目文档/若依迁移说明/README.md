# OpenLIMS 若依架构迁移说明（阶段二）

> 更新：2026-12-27。本文件记录**第一阶段（若依多模块骨架）**、**第二阶段（MySQL 8、统一登录、业务页面迁入）**、**第三阶段（Fork 冗余清理与 AI 助手预设增强）**与**第四阶段（中文模块目录整理）**的实际落地状态，以本文件与根 [README](../../README.md) 为准。历史盘点/方案文档已随旧后端与未使用模块一并移除；原始过程保留在 `DEVLOG.md` 中。**上述成果均已提交并推送到源码仓库 [`KaoXiaoYu/myJavaHomework`](https://github.com/KaoXiaoYu/myJavaHomework) 与 Fork [`ehhentai/myJavaHomework`](https://github.com/ehhentai/myJavaHomework) 的 `main` 分支，尚未部署上线。**

## 1. 当前形态

```text
                         ┌─ 若依后台统一入口（管理后台前端/，Vue 3.5 + Element Plus）
                         │   http://127.0.0.1:5174/ruoyi/
                         │   ├─ 系统管理 / 日志与服务器监控（RuoYi 原生）
                         │   └─ 实验室开放平台（自定义菜单 2000–2003）
                         │       ├─ 设备与耗材   /ruoyi/openlims/equipment
                         │       ├─ AI 助手      /ruoyi/openlims/assistant
                         │       └─ AI 能力平台  /ruoyi/openlims/platform
                         │
浏览器 ── 若依 JWT ───────► 后端服务/启动入口（8080）
                         │   ├─ /login、/getInfo、/getRouters、/system/**、/monitor/**（RuoYi 原生）
                         │   └─ /api/v1/**（OpenLIMS 业务，Bearer OpenLIMS 令牌）
                         │        ▲
                         │        │ 前端自动 POST /api/v1/auth/ruoyi-exchange 换取
                         │        │
                         └─ 旧门户（门户网站前端/，Vue 3）── http://127.0.0.1:5173 ── /api/v1/**
                              保留公开展示、成员、任务、招新等原有页面与 /admin 旧后台
```

- **后端**：RuoYi-Vue 3.9.3 多模块（`后端服务/启动入口` 启动；`后端服务/业务核心` 承载原业务；`后端服务/若依框架`、`后端服务/若依系统`、`后端服务/公共基础` 为若依基础设施），Java 21、Spring Boot 4.1.2、Maven。原 36 个 Controller、235 个 `/api/v1/**` 接口与全部旧业务域保持。
- **若依管理端**：`管理后台前端/`（RuoYi-Vue3 3.9.3），Vite `base` 为 `/ruoyi/`、开发端口 5174；保留系统管理、日志与服务器监控、三个 OpenLIMS 业务页面，以及重新设计的 OpenLIMS 工作台首页。
- **旧门户**：`门户网站前端/src/` 保留公开展示、成员、任务、招新、消息等页面；旧设备页与旧 AI 管理页已移除，统一进入若依管理端。
- **已移除的冗余**：旧 `backend/`、`ruoyi-quartz`、`ruoyi-generator`、旧 `deploy/`、旧 Docker/CI、Swagger、Druid 监控页、`promo/`、`.vscode` C++ 配置、`.cph/`、`.openai/`、`code.bin`、`pelican.html` 等。若依定时任务改由原业务 `@Scheduled` 承担，代码生成与 Quartz 管理不再提供。

## 2. 统一登录、令牌交换与权限

1. 浏览器在 `/ruoyi/login` 用 `sys_user` 账号登录，拿到 RuoYi JWT。
2. 访问“实验室开放平台”页面时，`管理后台前端/src/api/openlims/request.js` 调用 `POST /api/v1/auth/ruoyi-exchange`（带 RuoYi `Authorization: Bearer …`），后端 `AuthController` 校验若依登录用户后，由 `AuthService.exchangeFromRuoYi` 找到/自动创建同名 `account`，返回 OpenLIMS accessToken；前端存入 `sessionStorage['openlims:auth']`。
3. 业务接口继续走 `/api/v1/**` 的 `OpenLimsSecurityConfig`（OpenLIMS JWT、`@PreAuthorize`、凭据实时查库）；若依原生接口仍由 `SecurityConfig` 守卫。两套安全过滤链按 `@Order(1)` / `@Order(2)` 分流。
4. 角色映射集中在 `AuthService#mapRuoYiRole`：

| RuoYi 角色 / 用户 | OpenLIMS 角色 | 可见若依菜单 | 业务能力 |
| --- | --- | --- | --- |
| `admin`（超级管理员）/ `teacher` | `TEACHER` | 2000、2001、2002、2003 | 设备/耗材管理、AI 能力平台、AI 助手 |
| `core` | `CORE_STUDENT` | 2000、2001、2002、2003 | 同教师 |
| `member` | `MEMBER` | 2000、2001、2002 | 仅设备/借用/工单/耗材业务与 AI 助手；不显示 AI 能力平台 |
| 其他未映射角色，如 `common` | 拒绝 | — | 换取 OpenLIMS 令牌返回 403 |

5. 菜单由 `数据库脚本/升级脚本/20261225_openlims_ruoyi_menus.sql` 写入 `sys_menu`（2000 父菜单 + 2001 设备与耗材 + 2002 AI 助手 + 2003 AI 能力平台）及 `sys_role_menu`；`admin` 由若依超级管理员机制自动拥有全部菜单。页面内按钮/数据权限仍由 OpenLIMS 业务接口与 `account.role` 决定，不把若依按钮权限字符串当作业务授权依据。
6. `数据库脚本/升级脚本/20261225_openlims_unified_login.sql` 幂等创建 `sys_role` 100/101/102 与 `sys_user` 100/101/102（teacher/core/member，演示密码 `admin123`）。**旧门户原登录保留**：旧账号密码仍是原 `OpenLIMS-*-2026!` 演示值；若依密码与旧门户密码相互独立，同一自然人按用户名对应到同一个业务账号。

## 3. MySQL 8 数据链路（本轮已实机验证）

- 课程演示库为独立 **MySQL 8.0.45 数据库 `openlims_course`**，不是实验室既有库。连接串、账号密码、JWT 密钥与演示初始密码在 `项目配置/openlims-private.yml`（模板 `项目配置/openlims-private.example.yml`，私有文件已 git 忽略，禁止提交）。
- 默认 profile 为 `mysql`（`application.yml` 的 `SPRING_PROFILES_ACTIVE` 默认值；`application-mysql.yml` 指向私有配置）。当前课程模式不依赖 Redis 服务。
- 初始化顺序：`数据库脚本/ry_20261117.sql` → `数据库脚本/升级脚本/20261225_openlims_unified_login.sql` → `数据库脚本/升级脚本/20261225_openlims_ruoyi_menus.sql`；旧库若还带“若依官网”菜单再执行 `数据库脚本/升级脚本/20261225_hide_ruoyi_website_menu.sql`，并执行 `数据库脚本/升级脚本/20261225_drop_unused_ruoyi.sql` 清理已下线的 Quartz/代码生成/Druid 菜单、演示公告与冗余表。
- 首次启动后端由 Flyway 处理 OpenLIMS 业务迁移：`baseline-on-migrate: true`、`baseline-version: 0`，随后执行 `db/migration` 的 `V1`–`V25`（含 `7.1`、`7.1.1`、`7.1.2`，共 28 个脚本），随后由 JPA 校验映射；Hibernate `ddl-auto: none`，不会偷偷改表。本轮实际库 `flyway_schema_history` 共 29 条（基线 0 + 28 个业务迁移），全部 `success=1`；`openlims_course` 清理前 99 张表、执行 `20261225_drop_unused_ruoyi.sql` 后 84 张表（菜单 88→70）。
- 原 H2 本地 profile（`application-local.yml`，文件库 `./运行数据/openlims-ruoyi`）与 H2 兼容函数/日期方言适配仍保留作无 MySQL 的备选；**本轮不把 H2 结果当作 MySQL 迁移已通过的依据**，课程交付以 MySQL 8 实测为准。
- 启动与账号说明见根 [README](../../README.md)；本轮没有改任何已应用的历史业务迁移脚本。基础 `数据库脚本/ry_20261117.sql` 已去除 Quartz/代码生成表、相关菜单与演示公告，旧库通过 `数据库脚本/升级脚本/20261225_drop_unused_ruoyi.sql` 幂等补齐；H2 以新增 `V5__drop_unused_ruoyi.sql` 对齐，不改写已应用的 `V1`–`V4`。

## 4. 迁入若依的业务页面

| 页面 | 路由 | 功能与数据来源 |
| --- | --- | --- |
| 设备与耗材 | `/ruoyi/openlims/equipment` | 五个页签：设备台账、借用申请、维修工单、耗材库存、统计报表。管理员可新增/编辑/报废设备、审批借用/归还、受理/维修/验收工单、维护耗材与出入库、看统计并导出 CSV；成员仅见本人借用/工单并可提交申请/报修，管理按钮隐藏，后端仍强制 403 校验 |
| AI 助手 | `/ruoyi/openlims/assistant` | 通用会话：选择已启用模型、新建/切换历史会话（按当前账号隔离）、SSE 流式回答、引用片段与工具执行卡片、失败/无 Key 降级提示；可携带 `EQUIPMENT`、`BORROWING`、`MAINTENANCE`、`CONSUMABLE` 业务上下文 |
| AI 能力平台 | `/ruoyi/openlims/platform` | 四个页签：模型配置（新增/编辑/启停/设默认/测试连接，API Key 只显示是否已配置）、知识库（12 篇种子文档；文档启停、Markdown 录入、`.md/.txt/.docx/.pdf` 上传解析、分段查看、命中测试）、技能（3 份 SOP 的增改删）、监控（调用量、成功率、耗时、Token、工具调用明细与知识库命中明细） |
| 设备页内嵌助手 | 设备/借用/工单/耗材页的“AI 运维助手”抽屉 | 复用 `AiCopilotPanel.vue`，按 `(businessType, businessId)` 绑定上下文会话；查询工具读到当前库内数据，建单工具写入真实维修工单（默认待审核），操作后页面自动刷新 |

- 前端 API 与认证封装：`管理后台前端/src/api/openlims/request.js`、`equipment.js`、`ai.js`；页面：`管理后台前端/src/views/openlims/{equipment,ai/assistant,ai/platform}/index.vue`、`components/AiCopilotPanel.vue`、`utils/dict.js`。
- 后端补充：`OpenLimsSecurityConfig` 放行统一登录换票入口并按业务接口鉴权；`AuthController`/`AuthService` 增加 RuoYi 令牌交换与角色映射；`AiToolExecutor` 把工具执行绑定到当前登录账号的安全上下文，工具写库审计记录真实操作者；AI 模型密钥读取补充私有配置与数据库回退（`AiModelCredentials`、`OpenAiCompatibleClient` 等）。`AiPlatformApiTests` 覆盖 AI 平台接口、RAG/技能/工具真实写库以及角色隔离。
- AI 仍为本仓库原有能力（OpenAI 兼容 HTTP 客户端 + 本地 `embedding_json` 余弦召回/降级检索、6 个业务工具 + `activate_skill`），不是引入参考项目 `ruoyi-langchain4j` 或 pgvector。

## 5. 本轮验证记录（2026-12-25）

> 下表为午间迁移轮结果；傍晚课程验收整改见 5.1，Fork 清理与预设增强见 5.2，目录整理后的最新回归见 5.3。目录整理后被移动的历史日志位于 `.codex-run/local-logs/`，旧日志名保留用于追溯。

| 项 | 结果 |
| --- | --- |
| 后端自动化 | `mvn -f 后端服务/pom.xml -pl 业务核心 -am test`：**151 项，0 失败 / 0 错误 / 0 跳过**（`test-full2.log`，`BUILD SUCCESS`） |
| 后端打包 | `mvn -f 后端服务/pom.xml -pl 启动入口 -am package -DskipTests`：BUILD SUCCESS；以 MySQL profile 启动成功，健康检查 200 |
| MySQL 8 实机 | 8.0.45、`openlims_course`；Flyway 29 条成功（基线 0 + `V1`–`V25`）；若依登录/菜单/设备与 AI 接口正常 |
| 若依管理端构建 | `cd 管理后台前端 && npm run build:prod` 退出码 0（`ui-build-final.log`） |
| 旧门户检查 | 根目录 `npm run check` 退出码 0（ESLint、Prettier、Vite 构建；本轮未改旧门户业务页） |
| 浏览器 E2E（真实 MySQL 后端） | `.codex-run/后端服务/业务核心-e2e.mjs`：**46/46 通过**；管理员三菜单、设备 5 页签、新增设备、AI 平台四页签、AI 助手无 Key 降级、1440/1024/768/375 四宽度无横向溢出、成员权限/菜单隐藏/接口 403、成员数据可见性。截图与报告在 `.codex-run/ui-review/后端服务/业务核心-e2e-*.{png,json,log}` |
| AI 全链路（本地 OpenAI 兼容 Mock） | `.codex-run/后端服务/业务核心-ai-e2e.mjs`：**16/16 通过**；管理员若依登录→换票→临时模型配置→SSE 多轮工具调用 `query_equipment_status`→`activate_skill`→`create_maintenance_ticket`→真实工单落库（待审核）→消息/工具轨迹/Token 持久化→监控计数→无 Key 向量模型不阻断 RAG（降级召回 2 条）。事件日志 `.codex-run/ai-e2e-sse.log`、报告 `.codex-run/ui-review/后端服务/业务核心-ai-e2e.{log,json}` |
| 真实 DeepSeek 外部调用（本机私有 Key） | `.codex-run/real-ai-smoke.mjs`：**16/16 通过**；密钥仅写入被 `.gitignore` 忽略的 `项目配置/openlims-private.yml`，未进入仓库。Model 连通 455ms 回复 `OK`；普通 SSE 回答、消息持久化 Token 4263/93、866ms；同会话真实工具调用 `query_equipment_status` 成功（设备 8＝可用 6＋借出 1＋维修 1＋报废 0），Token 10319/224、1386ms；新会话知识库问答经无向量 Key 的词项降级召回《锂聚合物电池（LiPo）充放电与防爆存储规范》2 条（0.26/0.16）并引用 1C、4.20V/芯、3.80–3.85V/芯，Token 4558/527、2182ms；监控 3 次成功/100%、19,140 prompt/844 completion token、工具 1 次、知识库 2 次、平均 1,478ms。报告 `.codex-run/real-ai-smoke-report.json`、日志 `.codex-run/real-ai-smoke*.log` |
| 真实 AI 测试清理 | 两轮共 4 个真实测试会话按 `binary(16)` 主键用 `UUID_TO_BIN` 清理会话/消息/工具调用/知识库命中；复核 `ai_chat_sessions=0`、`ai_chat_messages=0`、`ai_tool_invocations=0`、`ai_kb_invocations=0`；真实测试只调用只读工具，复核 8 台设备、2 条借用、1 张工单、3 个模型不变，`equipment_operation_logs=0`；密钥仍保存在被忽略的私有配置中 |
| 清理与安全回归 | 自动化创建的临时模型、AI 会话/消息/工具调用/知识库命中、AI 工单及 3 台 `EQ-E2E-*` 设备与审计均已清理，`sys.account.captchaEnabled` 已恢复 `true`；清理后基线：8 台设备、2 条借用申请、1 张演示工单、3 个模型、0 审计、0 AI 会话/消息、12 篇知识库、3 份技能；换票后访问管理员接口对 `member` 返回 403。**收尾复核 `/captchaImage` 时发现旧后端进程的配置缓存仍为 `captchaEnabled=false`（数据库已是 `true`）；重启后端重新加载配置后接口返回 `captchaEnabled=true`、32 位 uuid 与 3888 字节验证码图片，以重启后结果为准** |

说明：截图目检受环境限制——`read_image` 的视觉引擎不可用（vision engine failed），因此页面验收以 CDP/Playwright 风格 DOM、布局溢出、交互和接口断言为主，未把自动截图当作人工视觉签字。

### 5.1 课程验收整改与补充验收（2026-12-25 傍晚）

- **已修复并回归**：耗材新增编码规则（留空由后端生成唯一编码、手填去空格转大写并校验重复、占位提示与后端规则统一）；AI 助手流式与历史回答统一用 `marked` 渲染 + `DOMPurify` 净化（标题、强调、表格等），流式未闭合语法先稳定再渲染；成员读取设备详情时 `recentBorrows`/`recentTickets` 不再返回他人记录（仅管理员可见全部）。
- **自动化回归**：`mvn -f 后端服务/pom.xml -pl 业务核心 -am test` **171 项，0 失败/0 错误/0 跳过**（`test-final4.log`）；`管理后台前端 npm run build:prod` 退出码 0（`ui-build-final2.log`）；根 `npm run check` 通过（`root-check-final.log`，`.mjs` 验收脚本已纳入 ESLint Node 全局）。
- **补充验收证据**：RBAC 菜单/按钮/数据范围/跨角色流转 60/60（`.codex-run/acceptance/rbac/REPORT.md`、`ui/`、`数据库脚本/`）；数据库日志与事务 115 项断言 + JUnit 16/16（`.codex-run/acceptance/db/REPORT.md`、`EquipmentTransactionRollbackTests.java`）；知识库 12 篇补 24 条可核验公开来源（21 份资料，段数 32→51）及下线前后检索/回答差异（`.codex-run/acceptance/kb/sources-verification.md`）；从零启动连续两遍 45/45（`.codex-run/acceptance/from-zero/INDEX.md`，独立库 `openlims_from_zero_acceptance`、18080）；真实 DeepSeek 长回答 Markdown 浏览器验收 15/15（`.codex-run/markdown-ui-acceptance-report.json`）；前端 polish 交互 31/31、移动 27/27、明暗对比度 0 不达标（`.codex-run/ui-review/ui-polish/`）；真实模型 smoke 16/16（`.codex-run/real-ai-smoke-report.json`）。
- **本轮新发现、尚未修复（已写入课程指南第 8 节与 DB 报告）**：真实 MySQL 并发下借用/工单状态机可重复执行（重复 CHECKOUT/RETURN/START/RESOLVE/CLOSE、RESOLVE 双扣耗材、借用中报修归还后状态错位）；旧业务方法级权限拒绝返回 HTTP 200 + body `code=403`，与 `/api/v1/admin/**` 的 HTTP 403 不一致。`sys_oper_log=0` 是因为旧业务未使用 `@Log`，设备域审计在 `equipment_operation_logs`（且新增耗材无操作日志/库存流水）。**不要把本模块表述为并发安全或已统一 HTTP 403。**
- **测试数据**：`TEST-SKY-*`（人工验收）、`TEST-ACC-*`（RBAC/DB/知识库验收）、`TEST-KB-*` 会话、`CON-20261225-*` 自动编码耗材与 RBAC/DB 新增记录均按测试数据辨识，详见各报告与 `DEVLOG.md`；本轮未在未备份的库上盲目清理。

### 5.2 Fork 冗余清理后复验（2026-12-25 晚间）

- **清理范围**：旧 `backend/`、`ruoyi-quartz`、`ruoyi-generator`、Swagger、Druid 监控页、旧 `deploy/`/Dockerfile/CI、`promo/` 等个人与旧构建残留、旧门户重复设备/AI 页和旧菜单/路由；旧门户入口与站内消息改为跳转若依对应页面；新增若依首页工作台与清理升级 SQL（`数据库脚本/升级脚本/20261225_drop_unused_ruoyi.sql`、H2 `V5__drop_unused_ruoyi.sql`）。
- **回归**：后端 `mvn -f 后端服务/pom.xml -pl 业务核心 -am test` **171 项通过**，`mvn -f 后端服务/pom.xml -pl 启动入口 -am package -DskipTests`、根 `npm run check`、`管理后台前端 npm run build:prod` 均退出码 0；主库备份后应用清理升级：99→84 张表、菜单 88→70、旧公告 3→0，旧模块表/菜单 0 残留；全新库 + 升级脚本在临时库及 `from-zero.ps1` 中均验证，清理后从零验收 **44/44 PASS**（`run-20261225-193322`，3 份 SQL、Flyway 29 行、设备 8/耗材 8/知识库 12 篇 51 段/技能 3）。
- **AI 助手预设对话增强（2026-12-25 晚）**：新增 29 条预设 / 6 个分类与 `/` 浮层、关键词过滤，仅改 `管理后台前端` 前端；单元 29/29、真实 MySQL 后端与真实 DeepSeek 的浏览器验收 **44/44**（2 次真实流式请求、明暗与移动 0 项对比度不达标、无 console error）；`管理后台前端 npm run build:prod`、根 `npm run check` 通过；本轮仍未 `git add/commit/push`。
- **边界**：清理完成时未重跑完整 E2E 与真实 DeepSeek 调用，沿用 5.1 的清理前证据；其后新增预设对话时已用真实后端与真实 DeepSeek 重跑 2 次流式请求及 44/44 浏览器检查，但不替代此前的 RBAC/DB/知识库全量验收。清理后的接口认证、菜单、从零启动、后端测试、前端与旧门户构建已复验。

### 5.3 中文模块目录整理后复验（2026-12-26 晚—12-27 凌晨）

本轮只做目录与路径治理，不改业务逻辑、数据库结构与 AI 调用链。模块目录对照：

| 目录 | 模块职责 | 答辩分工 |
| --- | --- | --- |
| `后端服务/启动入口/` | Spring Boot 启动、配置、日志、打包；原 `ruoyi-admin` | 若依底座与启动部署 |
| `后端服务/业务核心/` | 设备/耗材、借用/维修、AI、知识库、JPA、Flyway；原 `ruoyi-openlims` | 设备耗材组、AI 组 |
| `后端服务/若依框架/`、`若依系统/`、`公共基础/` | 若依安全/缓存/数据源、系统域、通用工具；原 `ruoyi-framework`、`ruoyi-system`、`ruoyi-common` | 若依底座组 |
| `AI技能预设/` | 3 份 Skill SOP（源码资源，原 `skills`） | AI 组 |
| `管理后台前端/` | 若依 Vue 3 管理端、工作台与三个 OpenLIMS 页面；原 `ruoyi-ui` | 前端与 AI 交互组 |
| `门户网站前端/` | 旧门户公开页与未迁移模块；原 `src`、`public`、根前端配置 | 门户/成员/任务组 |
| `数据库脚本/`、`工程脚本/`、`项目配置/`、`项目文档/`、`设计规范/`、`运行数据/` | 数据库、验收与工程、私有配置模板、文档、设计存档、本地运行态（忽略） | 架构与工程化组 |

- **构建与测试**：`npm run test:backend` → **171 项通过**；`npm run build:portal`、`npm run build:admin`、`npm run check` 退出码 0。修复了门户 `src/config/site.js` 对 `项目配置/branding.json` 的相对路径，修复了路径批量替换中损伤的 Maven POM 与 `AiEnums.java` 换行。
- **从零启动**：**44/44 PASS**，`run-20261227-000132`（3 份 SQL、Flyway 29 行、4 菜单/11 授权、设备 8/耗材 8/知识库 12 篇 51 段/技能 3、真实若依登录换票、自动编码耗材，清理验收库并停实例）。首次因 8080 主后端未启动为 43/1（`run-20261226-235913`，已保留并说明）；主后端启动后复验通过。主库仍为 84 表、Flyway 29 行，未改。
- **双前端 HTTP 冒烟**：主后端 8080 `UP`；门户 5173、若依 5174 `/ruoyi/` 与 `site.js`、`/api/v1/public/home`、`/dev-api/captchaImage` 均 200。验证后已停本次启动的 8080 后端与 Vite 实例。
- **证据**：`.codex-run/layout-backend-test2.log`、`.codex-run/layout-build-portal3.log`、`.codex-run/layout-build-admin.log`、`.codex-run/layout-root-check-final.log`、`.codex-run/layout-from-zero3.log`、`.codex-run/acceptance/from-zero/run-20261227-000132/`。本轮未重新调用真实 DeepSeek 或重跑完整浏览器 E2E，AI 证据沿用 5.1—5.2。

## 6. 已知限制与下一步

1. **不是全站迁移完成**：招新、任务、悬赏、项目、竞赛、积分、基金、讨论、站内消息、个人主页等旧门户页面与旧 `/admin` 管理页仍保留原实现；E2E 已验证的是“管理后台 + 设备/耗材 + AI 助手/平台”的课程核心链路。
2. **生产部署未闭环**：旧 Docker/Caddy 部署与 CI 工作流已随旧后端一并移除；独立的 `/ruoyi/` 静态托管、`/prod-api/` 反代、Redis 缓存模式、HTTPS、备份恢复与密钥托管仍需另行配置和演练，不能把本地课程演示配置当生产上线方案。
3. **AI 真实调用范围**：本机已配置真实 DeepSeek Key 并完成 16/16 实测（普通 SSE 对话、只读 `query_equipment_status` 工具调用、知识库词项降级召回问答）；未配置 DashScope 向量 Key，RAG 未走真实向量嵌入；“真实模型创建工单/借用申请”等写库工具仍以本地 Mock 全链路验证为准，尚未用真实模型现场建单；限流、计费、其它厂商和多模型工具调用稳定性未覆盖。更换机器/Key 后需按[课程指南](../course-design-guide.md)第 3 节重新配置并复验。未配聊天 Key 时界面会明确显示“尚未配置 API Key”。
4. **技术栈与课程参考评分项存在差异**：实际为 Java 21 / Spring Boot 4.1.2 / MyBatis 4.1.0 + JPA / Vue 3 + Element Plus / MySQL 8 + JSON 向量（`embedding_json`），而不是 Boot 3/JDK 17/Vue2/ElementUI 或 MySQL + pgvector；这是沿用本仓库当前依赖与原有 AI 实现的结果，若课程硬性要求旧技术栈或 pgvector，需要先与教师确认，不能谎称已完成。
5. **双入口过渡**：若依后台统一登录已做令牌交换与角色映射，但旧门户登录密码体系仍独立，其余业务管理页仍在旧门户；后续可按模块继续迁入，并补生产路由。
6. **测试产物与本地运行态**：`.codex-run/`、`运行数据/`、`target/`、`node_modules/` 均为本地产物，不进入 Git；验收期间启动的后端/Vite/Edge 在收尾时关闭（见 `DEVLOG.md`）。
7. **提交状态**：阶段一/二成果已由仓库所有者提交；冗余清理、AI 助手预设增强与中文目录整理已按用户要求提交并推送到源码仓库 `KaoXiaoYu/myJavaHomework` 与 Fork `ehhentai/myJavaHomework` 的 `main` 分支，尚未部署上线。后续改动仍应先审阅 `git status` / `git diff` 并重跑验证。

## 7. 关联文档

- [根 README 的本地启动与演示账号](../../README.md)
- [课程设计运行与答辩指南](../course-design-guide.md)
- [模块导览与答辩分工](../模块导览与答辩分工.md)
- [开发日志](../../DEVLOG.md)
