# OpenLIMS · 若依架构课程设计

OpenLIMS 是面向实验室的设备、耗材与 AI 运维平台。本仓库把原有 OpenLIMS 业务迁入 **RuoYi-Vue 3.9.3 多模块若依架构**：若依负责统一登录、权限、系统管理与监控，`ruoyi-openlims` 承载设备/耗材、借用/维修、AI 助手、知识库、Skill 与工具调用；公开门户保留在根目录旧前端，设备与 AI 管理统一进入若依后台。

> 当前分支：`main`。阶段一/二迁移已提交；本轮 **Fork 冗余清理**（删除旧后端、Quartz/代码生成、旧部署、个人残留等）与 **AI 助手预设对话增强** 已提交并推送到 Fork [`ehhentai/myJavaHomework`](https://github.com/ehhentai/myJavaHomework) 的 `main` 分支，尚未合并到上游 `KaoXiaoYu/myJavaHomework`。运行前请阅读[课程设计运行与答辩指南](docs/course-design-guide.md)。

## 已实现的核心能力

| 模块                                     | 能力                                                                                                                                                                          |
| ---------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 设备与耗材（若依菜单）                   | 设备台账、借用申请、维修工单、耗材库存、统计报表（CSV 导出）；新增耗材支持留空自动生成唯一编码，手填去空格转大写并校验重复                                                    |
| AI 助手（若依菜单）                      | SSE 流式会话、历史会话、工具调用卡片、知识库引用、失败/无 Key 降级；支持设备/借用/工单/耗材上下文绑定；支持 `/` 或「预设对话」入口按 6 类检索 29 条预设，未命中按普通消息发送 |
| AI 能力平台（若依菜单，仅教师/核心学生） | 模型配置与测试、12 篇知识库文档与 24 条来源、分段与命中测试、3 份 Skill SOP、工具/知识库/Token 监控                                                                           |
| AI 运行能力                              | `marked` + `DOMPurify` 渲染 Markdown（标题、强调、表格、代码等）；6 个真实业务工具 + `activate_skill`；本地 `embedding_json` 余弦召回与词项降级；未接 pgvector                |
| 旧门户（保留）                           | 公开展示、成员/招新、任务/悬赏、项目团队、竞赛成果、讨论板、站内消息、积分与个人主页；旧设备页与旧 AI 管理页已迁入若依                                                        |

## 架构与目录

```text
浏览器 ── 若依 JWT ──► ruoyi-admin:8080 ──► MySQL 8（openlims_course）
  │                       ├─ /login、/system/**、/monitor/**、/getRouters（若依原生）
  │                       └─ /api/v1/**（OpenLIMS：Bearer OpenLIMS 令牌）
  ├─ ruoyi-ui:5174/ruoyi/  若依管理端 + OpenLIMS 工作台/三个业务页
  └─ 旧门户:5173           公开与未迁移业务页
```

| 路径                                                 | 说明                                                                                                  |
| ---------------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
| `ruoyi-admin/`                                       | 若依启动模块、Spring 配置、MySQL/H2 profile                                                           |
| `ruoyi-openlims/`                                    | OpenLIMS 业务、AI 能力、JPA、Flyway 业务迁移（`V1`–`V25` + H2 对齐迁移 `V5__drop_unused_ruoyi.sql`）  |
| `ruoyi-framework/`、`ruoyi-system/`、`ruoyi-common/` | 若依基础设施（保留实际使用的安全、缓存、数据源、系统与日志模块）                                      |
| `ruoyi-ui/`                                          | RuoYi-Vue3 3.9.3 管理端；`src/views/openlims/**` 为迁入页面，`src/views/index.vue` 为 OpenLIMS 工作台 |
| `src/`、`public/`                                    | 旧门户静态展示与业务页面                                                                              |
| `sql/`                                               | 精简后的若依 MySQL 初始化、`sql/upgrade/` 升级脚本、H2 初始化                                         |
| `scripts/ruoyi-openlims-acceptance/`                 | RBAC、数据库事务、知识库来源、从零启动与真实模型验收脚本                                              |
| `config/openlims-private.example.yml`                | 私有配置模板；真实 `config/openlims-private.yml` 被忽略，禁止提交                                     |
| `docs/`、`DEVLOG.md`                                 | 课程指南、迁移说明、历史设计与开发日志                                                                |

**技术栈**：Java 21（编译目标）、Spring Boot 4.1.2、Maven、MyBatis + PageHelper（若依侧）/ JPA + Flyway（业务侧）、Spring Security、MySQL 8（本机验证 8.0.45，课程演示不需要独立 Redis）；`ruoyi-ui` 为 Vue 3 + Element Plus + Vite，旧门户为 Vue 3 + Three.js。

> 与参考评分项的差异：实际技术栈是 Spring Boot 4 / JDK 21 / Vue 3 + Element Plus / JPA / JSON 向量，不是 Boot 3 / JDK 17 / Vue 2 / ElementUI / pgvector；这是沿用当前仓库依赖的结果，详见迁移说明。

**本轮已清理的 Fork 冗余**：旧 `backend/`、`ruoyi-quartz`、`ruoyi-generator`、Swagger、Druid 监控页、旧 `deploy/`/Dockerfile/CI、旧门户重复设备与 AI 页面、`promo/`、`.vscode` C++ 配置、`.cph/`、`.openai/`、`code.bin`、`pelican.html` 等。业务定时仍由原 `@Scheduled` 执行。

## 快速开始（MySQL 8 课程演示）

环境：JDK 21+、Maven 3.9+、Node.js 22.13+、npm 10+、MySQL 8。以下命令在仓库根目录执行。

### 1. 建库并导入 SQL

```bash
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS openlims_course CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
mysql -u root -p openlims_course < sql/ry_20261117.sql
mysql -u root -p openlims_course < sql/upgrade/20261225_openlims_unified_login.sql
mysql -u root -p openlims_course < sql/upgrade/20261225_openlims_ruoyi_menus.sql
```

- PowerShell 可用 `Get-Content .\sql\ry_20261117.sql -Raw -Encoding UTF8 | mysql -u root -p --default-character-set=utf8mb4 openlims_course`。
- **已有旧库升级**时再执行 `sql/upgrade/20261225_drop_unused_ruoyi.sql`（幂等删除已下线的 Quartz/代码生成/Druid 菜单、演示公告与冗余表）；旧库如还有“若依官网”菜单，执行 `sql/upgrade/20261225_hide_ruoyi_website_menu.sql`。
- OpenLIMS 业务表由首次启动的 Flyway 自动创建；首次启动还提供从零验收脚本（见下）。

### 2. 私有配置

```bash
cp config/openlims-private.example.yml config/openlims-private.yml
```

填写 `openlims.database.*`（库名 `openlims_course`）、数据库账号密码、至少 32 字节的 `jwt.secret` 与演示账号初始密码。AI Key 可在「AI 能力平台 → 模型配置」填写，也可写到 `openlims.ai.deepseek.api-key` 或环境变量。**真实 Key 只放被忽略的私有配置**；切勿提交。默认 profile 为 `mysql`（见 `ruoyi-admin/src/main/resources/application.yml`），可用 `OPENLIMS_PRIVATE_FILE` 指向其他私有配置。

### 3. 启动

```bash
# 终端一：后端（8080），首次或代码改动后先打包
mvn -pl ruoyi-admin -am package -DskipTests
java -jar ruoyi-admin/target/ruoyi-admin.jar

# 终端二：若依管理端（5174，路径 /ruoyi/）
cd ruoyi-ui
npm ci
npm run dev '--' '--host' '127.0.0.1'

# 终端三（可选）：旧门户（5173）
npm ci
npm run dev '--' '--host' '127.0.0.1'
```

- **Windows PowerShell 5.1 注意**：未加引号的 `--` 会被吞掉，`--host` 丢失后 Vite 会把 `127.0.0.1` 当成项目根目录，页面全部 404。请照上面把 `--`、`--host`、`127.0.0.1` 分别加引号（bash 下等价）。也可以只写 `npm run dev`，此时两个前端的 Vite 配置都会监听所有网卡。

后端需从仓库根目录启动（私有配置相对路径 `./config/openlims-private.yml`）。首次启动执行 `V1`–`V25`（含 `7.1`、`7.1.1`、`7.1.2`，共 28 个脚本；加基线 0 共 29 条记录）并初始化演示数据。没有 MySQL 时可临时用 `SPRING_PROFILES_ACTIVE=local java -jar ruoyi-admin/target/ruoyi-admin.jar`（H2 文件库 `./data/openlims-ruoyi`，非课程验收数据链路）。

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
# 旧门户与根脚本检查（ESLint / Prettier / Vite 构建）
npm run check

# 后端回归（测试使用独立 H2 + 测试专用启动类，不依赖 MySQL/Redis）
mvn -pl ruoyi-openlims -am test

# 若依管理端生产构建（输出 ruoyi-ui/dist）
cd ruoyi-ui && npm run build:prod
```

**2026-12-25 课程验收基线**：后端 `171` 项测试通过；旧门户 `npm run check` 通过；若依前端构建通过。浏览器/接口验收与证据位于本地忽略目录 `.codex-run/acceptance/`：

- RBAC 菜单、按钮、数据权限、跨角色流转：`rbac/REPORT.md`（60/60）。
- 直接查库、关键操作日志、状态机与事务一致性：`db/REPORT.md`（115 项断言 + JUnit `EquipmentTransactionRollbackTests` 16/16）。
- 知识库 12 篇文档 24 条可核验来源、下线前后检索/回答差异：`kb/sources-verification.md`。
- 从零启动（独立库 `openlims_from_zero_acceptance`、端口 18080）：`from-zero/INDEX.md`（清理前连续两遍 45/45；**清理后复验 44/44**，`run-20261225-193322`）。
- 真实 DeepSeek 模型、只读工具调用、知识库降级召回与长回答 Markdown 浏览器验收：16/16、15/15（报告在 `.codex-run/` 根目录）。
- 前端美化后交互 31/31、移动 27/27、明暗对比度 0 项低于阈值：`.codex-run/ui-review/ui-polish/`。
- AI 助手预设对话：29 条预设 / 6 个分类，单元测试 29/29，真实后端与真实 DeepSeek 下浏览器验收 44/44（明暗桌面与 375px 移动、键盘/筛选/点击/无匹配原文发送/刷新持久化/对比度/2 次真实流式请求）：`.codex-run/acceptance/presets/`、`.codex-run/ui-review/ui-presets/`。

**Fork 清理后复验（2026-12-25 晚间）**：`mvn -pl ruoyi-openlims -am test` **171 项通过**；`npm run check`、`ruoyi-ui npm run build:prod` 与后端 `mvn -pl ruoyi-admin -am package -DskipTests` 均退出码 0。主库 `openlims_course` 已备份后应用 `sql/upgrade/20261225_drop_unused_ruoyi.sql`：表 99→84、菜单 88→70、旧公告 3→0、移除候选表 0；空库导入同一套 SQL 并以 `from-zero.ps1` 重启验证 **44/44 PASS**（3 份 SQL、Flyway 29 行、自动编码 `CON-20261225-21850E`、结束后自动删库停进程）。证据：`.codex-run/cleanup-backup/`、`.codex-run/acceptance/from-zero/run-20261225-193322/`、`cleanup-test.log`、`cleanup-root-check3.log`、`cleanup-ui-build.log`。

**AI 助手预设对话增强（2026-12-25 晚）**：新增 29 条预设 / 6 个分类与 `/` 触发、关键词过滤；单元 29/29、真实后端与真实 DeepSeek 浏览器验收 44/44（明暗桌面与 375px 移动、键盘/点击/刷新持久化、0 项对比度不达标、2 次真实流式请求成功）。`ruoyi-ui npm run build:prod`、根 `npm run check` 与 `git diff --check` 通过；仅改若依前端，未改后端接口与数据库。证据：`.codex-run/acceptance/presets/`、`.codex-run/ui-review/ui-presets/`、`.codex-run/presets-ui-build.log`、`.codex-run/presets-root-check.log`。

从零启动复验：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\ruoyi-openlims-acceptance\from-zero.ps1 -RepoRoot (Get-Location).Path
```

真实模型验收需先在私有配置填写聊天模型 Key，再按 [课程指南](docs/course-design-guide.md) 执行 `scripts/ruoyi-openlims-acceptance/real-ai-smoke.mjs`；验收会产生临时会话/测试数据，运行前请阅读脚本文档并在验收库使用。

## 已知边界（不要夸大）

- **不是全站迁移**：招新、任务、悬赏、项目、竞赛、积分、基金、讨论、消息、个人主页等仍在旧门户；设备/耗材与 AI 已迁入若依。
- **并发安全未修复**：真实 MySQL 下已复现借用/工单状态机重复执行、重复扣耗材风险；现有事务回滚测试不能替代 InnoDB 并发修复。
- **403 响应形态不统一**：`/api/v1/admin/**` 为 HTTP 403，部分旧业务方法级 `@PreAuthorize` 为 HTTP 200 + body `code=403`；前端需按 body code 处理。
- **审计边界**：旧业务使用 `equipment_operation_logs` 与 `consumable_stock_logs`，不写 `sys_oper_log`；新增耗材暂未写这两类日志。
- **真实 AI 范围**：真实 DeepSeek 已测普通回答、只读设备工具与知识库降级召回；真实向量嵌入未配置，写库建单全链路以本地 Mock 验证为准。
- **生产未闭环**：独立部署、反代、Redis、HTTPS、备份恢复、密钥托管未演练；旧 Docker/Caddy 文件已删除。测试数据标识为 `TEST-SKY-*`、`TEST-ACC-*`、`CON-20261225-*`，不要当真实业务数据。

## 文档

- [课程设计运行与答辩演示指南](docs/course-design-guide.md)
- [若依架构迁移说明与验证记录](docs/ruoyi-migration/README.md)
- [从零启动验收说明](scripts/ruoyi-openlims-acceptance/from-zero.README.md)
- [贡献约定](CONTRIBUTING.md)、[安全策略](SECURITY.md)、[开发日志](DEVLOG.md)
