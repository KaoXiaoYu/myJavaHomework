# OpenLIMS · 若依架构课程设计

OpenLIMS 是面向实验室的设备、耗材与 AI 运维平台。本仓库把原有 OpenLIMS 业务迁入 **RuoYi-Vue 3.9.3 多模块若依架构**：若依负责统一登录、权限、系统管理与监控，`后端服务/业务核心` 承载设备/耗材、借用/维修、AI 助手、知识库、Skill 与工具调用；公开门户保留在 `门户网站前端`，设备与 AI 管理统一进入若依后台。

> 当前分支：`main`。截至 2026-12-27，课程项目已提交并推送到源码仓库 [`KaoXiaoYu/myJavaHomework`](https://github.com/KaoXiaoYu/myJavaHomework) 与 fork [`ehhentai/myJavaHomework`](https://github.com/ehhentai/myJavaHomework)；最新一轮是**中文模块目录整理**，功能与验收基线未变。运行前请阅读[课程设计运行与答辩指南](项目文档/course-design-guide.md)和[模块导览与答辩分工](项目文档/模块导览与答辩分工.md)。

## 已实现的核心能力

| 模块                                     | 能力                                                                                                                                                                          |
| ---------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 设备与耗材（若依菜单）                   | 设备台账、借用申请、维修工单、耗材库存、统计报表（CSV 导出）；新增耗材支持留空自动生成唯一编码，手填去空格转大写并校验重复                                                    |
| AI 助手（若依菜单）                      | SSE 流式会话、历史会话、工具调用卡片、知识库引用、失败/无 Key 降级；支持设备/借用/工单/耗材上下文绑定；支持 `/` 或「预设对话」入口按 6 类检索 29 条预设，未命中按普通消息发送 |
| AI 能力平台（若依菜单，仅教师/核心学生） | 模型配置与测试、12 篇知识库文档与 24 条来源、分段与命中测试、3 份 Skill SOP、工具/知识库/Token 监控                                                                           |
| AI 运行能力                              | `marked` + `DOMPurify` 渲染 Markdown（标题、强调、表格、代码等）；6 个真实业务工具 + `activate_skill`；本地 `embedding_json` 余弦召回与词项降级；未接 pgvector                |
| 旧门户（保留）                           | 公开展示、成员/招新、任务/悬赏、项目团队、竞赛成果、讨论板、站内消息、积分与个人主页；旧设备页与旧 AI 管理页已迁入若依                                                        |

## 中文目录导览（按模块答辩）

```text
浏览器 ── 若依 JWT ──► 后端服务/启动入口:8080 ──► MySQL 8（openlims_course）
  │                       ├─ /login、/system/**、/monitor/**、/getRouters（若依原生）
  │                       └─ /api/v1/**（OpenLIMS：Bearer OpenLIMS 令牌）
  ├─ 管理后台前端:5174/ruoyi/  若依管理端 + OpenLIMS 工作台/三个业务页
  └─ 门户网站前端:5173         公开与未迁移业务页
```

| 路径                                           | 说明                                                                                                              |
| ---------------------------------------------- | ----------------------------------------------------------------------------------------------------------------- |
| `后端服务/启动入口/`                           | 若依启动模块、Spring 配置、MySQL/H2 profile；构建产物 `target/ruoyi-admin.jar`                                    |
| `后端服务/业务核心/`                           | OpenLIMS 业务、AI 能力、JPA、Flyway 业务迁移（`V1`–`V25` 与 H2 对齐迁移）                                         |
| `后端服务/若依框架/`、`若依系统/`、`公共基础/` | 若依基础设施（安全、缓存、数据源、系统与日志模块）                                                                |
| `AI技能预设/`                                  | 3 份 AI Skill SOP 原始 Markdown（源文件；运行时/自定义技能在 `运行数据/ai-skills/`）                              |
| `管理后台前端/`                                | RuoYi-Vue3 管理端；`src/views/openlims/**` 为迁入页面，`src/views/index.vue` 为 OpenLIMS 工作台                   |
| `门户网站前端/`                                | 旧门户（Vue 3 + Three.js）：公开页、成员/招新/任务/项目/消息等未迁移业务                                          |
| `数据库脚本/`                                  | 精简后的若依 MySQL 初始化与 `升级脚本/` 增量 SQL；H2 初始化在 `后端服务/业务核心/src/main/resources/db/ruoyi-h2/` |
| `工程脚本/`                                    | 旧模块冒烟、临时 MySQL 与 `验收脚本/`（从零启动、真实模型验收）                                                   |
| `项目配置/`                                    | `openlims-private.example.yml` 私有配置模板；真实 `openlims-private.yml` 被忽略，禁止提交                         |
| `项目文档/`                                    | 课程指南、模块导览与答辩分工、若依迁移说明、历史设计文档；`README.md` 为文档索引                                  |
| `设计规范/`                                    | 品牌与界面设计存档                                                                                                |
| `运行数据/`                                    | 本地运行产物（H2 文件库、上传文件），已被 Git 忽略                                                                |
| `DEVLOG.md`、`README.md`                       | 开发日志与项目入口说明                                                                                            |

**技术栈**：Java 21（编译目标）、Spring Boot 4.1.2、Maven、MyBatis + PageHelper（若依侧）/ JPA + Flyway（业务侧）、Spring Security、MySQL 8（本机验证 8.0.45，课程演示不需要独立 Redis）；`管理后台前端` 为 Vue 3 + Element Plus + Vite，`门户网站前端` 为 Vue 3 + Three.js。

> 与参考评分项的差异：实际技术栈是 Spring Boot 4 / JDK 21 / Vue 3 + Element Plus / JPA / JSON 向量，不是 Boot 3 / JDK 17 / Vue 2 / ElementUI / pgvector；这是沿用当前仓库依赖的结果，详见[迁移说明](项目文档/若依迁移说明/README.md)。

**已清理的 Fork 冗余**：旧 `backend/`、`ruoyi-quartz`、`ruoyi-generator`、Swagger、Druid 监控页、旧 `deploy/`/Dockerfile/CI、旧门户重复设备与 AI 页面、`promo/`、`.vscode` C++ 配置、`.cph/`、`.openai/`、`code.bin`、`pelican.html` 等。业务定时仍由原 `@Scheduled` 执行。

## 快速开始（MySQL 8 课程演示）

环境：JDK 21+、Maven 3.9+、Node.js 22.13+、npm 10+、MySQL 8。以下命令在仓库根目录执行。

### 1. 建库并导入 SQL

```bash
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS openlims_course CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
mysql -u root -p openlims_course < 数据库脚本/ry_20261117.sql
mysql -u root -p openlims_course < 数据库脚本/升级脚本/20261225_openlims_unified_login.sql
mysql -u root -p openlims_course < 数据库脚本/升级脚本/20261225_openlims_ruoyi_menus.sql
```

- PowerShell 可用 `mysql -u root -p openlims_course -e "source 数据库脚本/ry_20261117.sql"` 逐份导入；仅当从旧库升级时才需要执行 `数据库脚本/升级脚本/20261225_drop_unused_ruoyi.sql`（幂等删除已下线的 Quartz/代码生成/Druid 菜单、演示公告与冗余表）和 `20261225_hide_ruoyi_website_menu.sql`。
- OpenLIMS 业务表由首次启动的 Flyway 自动创建；首次启动还提供从零验收脚本（见下）。

### 2. 私有配置

```bash
cp 项目配置/openlims-private.example.yml 项目配置/openlims-private.yml
```

填写 `openlims.database.*`（库名 `openlims_course`）、数据库账号密码、至少 32 字节的 `jwt.secret` 与演示账号初始密码。AI Key 可在「AI 能力平台 → 模型配置」填写，也可写到 `openlims.ai.deepseek.api-key` 或环境变量。**真实 Key 只放被忽略的私有配置**；切勿提交。默认 profile 为 `mysql`（见 `后端服务/启动入口/src/main/resources/application.yml`），可用 `OPENLIMS_PRIVATE_FILE` 指向其他私有配置。

### 3. 启动

```bash
# 终端一：后端（8080），首次或代码改动后先打包
mvn -f 后端服务/pom.xml -pl 启动入口 -am package -DskipTests
java -jar 后端服务/启动入口/target/ruoyi-admin.jar

# 终端二：安装根工具与若依管理依赖，再启动两个前端
npm ci
npm --prefix 管理后台前端 ci
npm run dev:admin        # 若依管理端 5174，路径 /ruoyi/
npm run dev:portal       # 旧门户 5173（可选）
```

- 根目录已提供统一中文命令；不要再给 `npm run dev:admin` 追加 `-- --host 127.0.0.1`，否则 Windows 下参数会被错误转交（之前踩过坑）。需要同时启动两个前端时开两个终端即可。
- 后端需从仓库根目录启动（私有配置相对路径 `./项目配置/openlims-private.yml`）。首次启动执行 `V1`–`V25`（含 `7.1`、`7.1.1`、`7.1.2`，共 28 个脚本；加基线 0 共 29 条记录）并初始化演示数据。没有 MySQL 时可临时用 `SPRING_PROFILES_ACTIVE=local java -jar 后端服务/启动入口/target/ruoyi-admin.jar`（H2 文件库 `./运行数据/openlims-ruoyi`，非课程验收数据链路）。

入口：

| 入口                           | 地址                                             |
| ------------------------------ | ------------------------------------------------ |
| 若依统一后台 / OpenLIMS 工作台 | `http://127.0.0.1:5174/ruoyi/`、`/ruoyi/index`   |
| 设备与耗材                     | `http://127.0.0.1:5174/ruoyi/openlims/equipment` |
| AI 助手                        | `http://127.0.0.1:5174/ruoyi/openlims/assistant` |
| AI 能力平台                    | `http://127.0.0.1:5174/ruoyi/openlims/platform`  |
| 旧门户                         | `http://127.0.0.1:5173/`，旧后台 `/admin`        |
| 健康检查                       | `http://127.0.0.1:8080/actuator/health`          |

旧门户中的 `/equipment` 与 `/admin/ai` 页面已移除，旧门户的工作台入口、快捷入口与站内消息改为跳转若依对应页面；旧书签请改用上表地址。

### 4. 演示账号（本地演示弱口令，禁止用于生产）

| 入口     | 账号                          | 密码                                                                       | 角色 / 说明                                            |
| -------- | ----------------------------- | -------------------------------------------------------------------------- | ------------------------------------------------------ |
| 若依后台 | `admin`                       | `admin123`                                                                 | 超级管理员；业务映射 `TEACHER`                         |
| 若依后台 | `teacher` / `core`            | `admin123`                                                                 | `TEACHER` / `CORE_STUDENT`：设备耗材、AI 平台、AI 助手 |
| 若依后台 | `member`                      | `admin123`                                                                 | `MEMBER`：设备/耗材业务与 AI 助手，不显示 AI 能力平台  |
| 旧门户   | `teacher` / `core` / `member` | `OpenLIMS-Teacher-2026!` / `OpenLIMS-Core-2026!` / `OpenLIMS-Member-2026!` | 旧门户原登录，密码体系与若依独立                       |

若依验证码 `sys.account.captchaEnabled` 默认/交付为 `true`；自动化验收临时关闭后必须恢复。若依账号按用户名映射到同名业务账号；旧门户游客注册、演示初始化与管理员重置密码保持原行为。

## 验证与验收

```bash
# 门户 ESLint、全仓库 Prettier、门户与若依管理端构建
npm run check

# 后端全量回归（171 项；H2 + 独立测试启动类，不依赖 MySQL/Redis）
npm run test:backend

# 仅重建管理端
npm run build:admin
```

**2026-12-27 目录整理后验证**：

- `npm run test:backend`：**171 项通过**（0 failures / 0 errors / 0 skipped）。
- `npm run check`：门户 ESLint、Prettier、`门户网站前端` 与 `管理后台前端` 生产构建全部通过。
- 从零启动验收：**44/44 PASS**，`run-20261227-000132`（3 份 SQL、Flyway 29 行、4 菜单/11 授权、设备 8/耗材 8/知识库 12 篇 51 段/技能 3、真实若依登录换票、自动编码耗材、结束后删验收库并停进程，主库 `openlims_course` 未改）。首次因 8080 主后端未启动出现过 `43 passed / 1 failed`（run `run-20261226-235913`），启动后端后复验通过；脚本要求 8080 上有主环境后端监听。
- 路径与构建修复后：`npm run build:portal`、`npm run build:admin` 均退出码 0；两个 Vite 开发服务器启动后 `/`、`/ruoyi/`、`/src/config/site.js`、`/api/v1/public/home`、`/dev-api/captchaImage` 均返回 200。
- 本轮只整理目录、脚本引用与文档，未改业务接口或数据库结构；测试数据以 `TEST-SKY-*`、`TEST-ACC-*`、`CON-20261225-*` / `CON-20261227-*` 标识。

**2026-12-25 课程验收基线**（证据保留在本地忽略目录 `.codex-run/acceptance/` 与 `.codex-run/ui-review/`）：后端 `171` 项测试通过；RBAC 菜单/按钮/数据权限/跨角色流转 60/60；直接查库、操作日志、状态机与事务一致性 115 项断言 + 16/16 JUnit；知识库 12 篇文档 24 条可核验来源及下线前后差异；真实 DeepSeek 模型与只读工具调用 16/16；Markdown 浏览器验收 15/15；前端交互 31/31、移动 27/27、对比度检查 0 项低于阈值；AI 助手预设对话单元 29/29、真实后端与真实模型浏览器验收 44/44。

从零启动复验：

```powershell
npm run smoke:from-zero
# 等价于：powershell -NoProfile -ExecutionPolicy Bypass -File 工程脚本\验收脚本\from-zero.ps1
```

脚本参数与前置条件见[从零启动验收说明](工程脚本/验收脚本/from-zero.README.md)：需要 8080 主后端在运行、3306 MySQL 可连、仓库根已有私有配置和已构建的 `后端服务/启动入口/target/ruoyi-admin.jar`，全程不读写主库、不打印密钥。真实模型验收需先在私有配置填写聊天模型 Key，再按课程指南执行 `工程脚本/验收脚本/real-ai-smoke.mjs`；验收会产生临时会话/测试数据，运行前请阅读脚本文档并在验收库使用。

## 已知边界（不要夸大）

- **不是全站迁移**：招新、任务、悬赏、项目、竞赛、积分、基金、讨论、消息、个人主页等仍在旧门户；设备/耗材与 AI 已迁入若依。
- **并发安全未修复**：真实 MySQL 下已复现借用/工单状态机重复执行、重复扣耗材风险；现有事务回滚测试不能替代 InnoDB 并发修复。
- **403 响应形态不统一**：`/api/v1/admin/**` 为 HTTP 403，部分旧业务方法级 `@PreAuthorize` 为 HTTP 200 + body `code=403`；前端需按 body code 处理。
- **审计边界**：旧业务使用 `equipment_operation_logs` 与 `consumable_stock_logs`，不写 `sys_oper_log`；新增耗材暂未写这两类日志。
- **真实 AI 范围**：真实 DeepSeek 已测普通回答、只读设备工具与知识库降级召回；真实向量嵌入未配置，写库建单全链路以本地 Mock 验证为准。
- **生产未闭环**：独立部署、反代、Redis、HTTPS、备份恢复、密钥托管未演练；旧 Docker/Caddy 文件已删除。测试数据标识为 `TEST-SKY-*`、`TEST-ACC-*`、`CON-20261225-*`，不要当真实业务数据。

## 文档

- [课程设计运行与答辩演示指南](项目文档/course-design-guide.md)
- [模块导览与答辩分工](项目文档/模块导览与答辩分工.md)
- [项目文档索引](项目文档/README.md)
- [若依架构迁移说明与验证记录](项目文档/若依迁移说明/README.md)
- [从零启动验收说明](工程脚本/验收脚本/from-zero.README.md)
- [贡献约定](CONTRIBUTING.md)、[安全策略](SECURITY.md)、[开发日志](DEVLOG.md)
