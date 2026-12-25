# OpenLIMS

OpenLIMS（Open Laboratory Information Management System）是面向实验室的公开展示、成员成长和科研协作管理平台。它把官网、个人主页、招新、项目、竞赛、讨论、通知、任务、悬赏、积分和基金放在同一套账号与权限体系中。本项目沿用已有业务实现，适合高校、科研团队和学生创新实验室。

项目仓库：[YESlab-UAVtech/OpenLIMS](https://github.com/YESlab-UAVtech/OpenLIMS)。项目代码采用 [MIT](LICENSE)；第三方资源仍按各自许可分发。

> **架构迁移状态（2026-12-25，阶段二）**：后端为若依 RuoYi-Vue 3.9.3 多模块架构（启动入口 `ruoyi-admin`，原业务在 `ruoyi-openlims`）；课程演示库已切换为独立 MySQL 8 数据库 `openlims_course`，启动时由 Flyway 以基线 0 执行既有 `V1`–`V25` 业务迁移。若依后台已支持统一登录并自动换取 OpenLIMS 令牌，教师、核心成员、普通成员按角色看到不同菜单；**设备与耗材、AI 助手、AI 能力平台** 已迁入 `ruoyi-ui/` 的“实验室开放平台”（`/ruoyi/openlims/**`），旧门户与其余业务管理页继续保留。**本轮尚未提交或推送 GitHub**；当前状态、边界与验证见[若依迁移说明](docs/ruoyi-migration/README.md)。

## 已实现的模块

> 下表“入口”保留旧门户路径；若依统一后台已提供设备与耗材、AI 助手、AI 能力平台三个页面，入口见[本地启动](#本地启动mysql-8-课程演示当前默认)。其余业务模块仍从旧门户进入。

| 模块               | 入口                                                                               | 用途                                                                                                                          |
| ------------------ | ---------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| 公开官网           | `/`                                                                                | 简介、研究方向、项目、成员、成果、新闻、伙伴、3D 模型轮播、真实积分预览、基金摘要与日程                                       |
| 主页内容编辑       | `/admin/homepage`                                                                  | 文案、栏目开关、精选与排序、伙伴 Logo、外链、GLB 上传与轮播                                                                   |
| 公开成员与成果     | `/members/:profileId`、`/competition-results/:competitionId`                       | 安全的公开资料、项目和已审核获奖成果                                                                                          |
| 账号与权限         | `/login`、`/register`、个人页密码表单                                              | 教师、核心学生、成员、游客；JWT、刷新轮换、注销、改密与管理员重置                                                             |
| 成员管理与个人主页 | `/admin/members`、`/profile`、`/profile/edit`、`/complete-profile`                 | 角色、状态、档案、标签、头像、富文本、展示顺序、积分热力图与个人日程                                                          |
| 招新与面试         | `/application`、`/admin/recruitment`                                               | 报名、初筛、场次预约、叫号、评价、技能测试、共享新手任务与直接转正                                                            |
| 项目团队           | `/projects`、`/projects/new`、`/projects/:projectId`                               | 负责人、导师、团队成员、项目管理员、主图、进度和公开展示                                                                      |
| 竞赛、成果与新闻   | `/competitions`、`/admin/achievements`                                             | 团队参赛登记、私有报名截图、完赛结果、证书/图集审核与外部新闻引用                                                             |
| 讨论               | `/discussions`                                                                     | 公开阅读、成员发帖/回复/点赞、公告、置顶及内容管理                                                                            |
| 通知               | `/inbox`、通知中心                                                                 | 业务系统消息、已读状态与按账号配置吉祥物；没有成员私信                                                                        |
| 普通与新手任务     | `/tasks`、`/admin/tasks`、`/admin/tasks/onboarding`                                | 分配、子任务、提交、审核、普通任务按人补发、新手延期与转正                                                                    |
| 悬赏与奖金         | `/bounties`、`/admin/bounties`                                                     | 自主接取、名额、先完成先得奖金、顺延与线下发放/本人领取台账                                                                   |
| 积分               | `/points`、`/admin/points`、个人页                                                 | 库内项目/获奖竞赛关联发放、限额、账本、冲正、榜单与到期任务结算                                                               |
| 实验室基金         | `/fund`、首页摘要                                                                  | 单个人民币账户的期初、收支、余额、撤销和审计记录                                                                              |
| 设备与耗材管理     | `/equipment`（旧）、`/ruoyi/openlims/equipment`（若依）                            | 设备台账、借用申请与审批、维修工单、耗材库存出入库（编码可留空自动生成）、低库存预警、统计报表与 CSV 导出                     |
| AI 智能体平台      | `/ruoyi/openlims/platform`、`/ruoyi/openlims/assistant`（若依）、`/admin/ai`（旧） | DeepSeek/通义千问配置、12 份知识库 RAG（单文档启停/上传解析）、3 份 Skill SOP、真实写库工具与监控；回答支持流式 Markdown 渲染 |

逐个模块的角色、操作流程和限制见[使用指南](docs/user-guide.md)。测验、写题、项目即时聊天和竞赛批量导入没有实现；相关权限与历史字段保留，不把预留项作为可用功能。

## 技术栈与结构

- 旧门户前端（根目录 `src/`）：Vue 3、Vue Router、Vite 8、Tiptap、Three.js、Lucide SVG、ESLint/Prettier。
- 若依管理端（`ruoyi-ui/`）：RuoYi-Vue3 3.9.3，Vue 3.5、Element Plus 2.14、Vite 6、Pinia、marked + DOMPurify（AI 回答流式与历史消息的安全 Markdown 渲染）；开发端口 5174、基础路径 `/ruoyi/`。
- 后端：RuoYi-Vue 3.9.3 多模块（`ruoyi-admin`、`ruoyi-openlims`、`ruoyi-framework`、`ruoyi-system`、`ruoyi-quartz`、`ruoyi-generator`、`ruoyi-common`），Java 21、Spring Boot 4.1.2；若依侧 MyBatis + PageHelper，OpenLIMS 业务侧保留 Spring Security、JPA、Bean Validation、HTML 白名单清理与上传校验。
- 数据库（当前默认）：独立 **MySQL 8** 库 `openlims_course`，`mysql` profile 读取私有配置 `config/openlims-private.yml`；若依系统表由 `sql/ry_20261117.sql`、`sql/quartz.sql` 与 `sql/upgrade/*` 初始化，业务表由 Flyway 在空库上以基线 0 执行既有 `V1`–`V25`（共 28 个脚本）。当前课程演示不需要 Redis。旧 H2 `local` profile 保留作无 MySQL 备选；旧 `backend/` 仅作对照与回滚。
- 生产部署仍未闭环：Caddy/Docker 的 `/ruoyi/` 静态托管与 `/prod-api/` 反代、Redis 模式、生产密钥与备份恢复尚未在本轮演练；当前成果定位为本地 MySQL 8 课程演示环境，详见[若依迁移说明](docs/ruoyi-migration/README.md)。
- 访问认证：若依后台 `/login` 使用 `sys_user` 账号与 RuoYi JWT，登录后前端经 `POST /api/v1/auth/ruoyi-exchange` 换取 OpenLIMS 15 分钟 JWT（HttpOnly 刷新 Cookie 不变），设备与 AI 页面继续走 `/api/v1/**`。角色映射为 `admin`/`teacher` → `TEACHER`、`core` → `CORE_STUDENT`、`member` → `MEMBER`；旧门户原登录方式保留，两套密码不互通。

```text
config/               # 共享品牌与可配置外观
src/                  # 旧门户真实页面、组件、路由和 API 客户端
ruoyi-ui/             # RuoYi-Vue3 3.9.3 管理端（开发 /ruoyi/，5174）
ruoyi-admin/          # 当前后端启动入口、application*.yml、若依 Web 控制器
ruoyi-openlims/       # 原 OpenLIMS 业务：36 Controller / 34 Service / 测试 / 旧迁移
ruoyi-framework/      # 若依安全、JWT、拦截器与数据源基础设施
ruoyi-system/         # 若依 RBAC、字典、参数、通知、日志
ruoyi-quartz/         # 若依定时任务
ruoyi-generator/      # 若依代码生成
ruoyi-common/         # 公共工具、注解与统一响应
public/               # Logo、分享图、内置模型及第三方许可
backend/              # 旧单体后端（回滚参考，本轮不推荐启动）
skills/               # 领域 SOP 技能文档（启动自动同步至 AI 技能库）
scripts/              # 业务冒烟、受控临时 MySQL
deploy/               # Caddy、环境示例、部署/备份/引导脚本（若依路由待接入）
docs/                 # 操作手册、需求、设计、迁移记录与验证
design-system/        # 当前设计规则
sql/                  # 若依 MySQL / H2 初始化脚本
```

旧门户本地 Vite 把 `/api`、`/actuator` 转发到 8080；若依管理端 Vite 把 `/dev-api` 转发到 8080，`base` 为 `/ruoyi/`。生产 Caddy 的若依路由尚未接入，旧门户的 SPA、HTTPS 和 API 代理配置保持不变。数据库、上传、备份和环境密钥均不进入 Git（`config/openlims-private.yml` 已被忽略）。

## 本地启动（MySQL 8 课程演示，当前默认）

需要 JDK 21+、Maven、Node.js 22.13+、npm 10+、MySQL 8（本轮实测 8.0.45）。当前课程演示模式不依赖 Redis。以下命令在仓库根目录执行，MySQL 客户端使用你自己的账号/密码。

### 1. 初始化独立数据库

只创建课程演示库 `openlims_course`，不要指向实验室已有业务库。先导入若依系统表、再执行登录与菜单升级脚本；OpenLIMS 业务表在第一次启动后端时由 Flyway 自动创建。

```bash
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS openlims_course CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
mysql -u root -p openlims_course < sql/ry_20261117.sql
mysql -u root -p openlims_course < sql/quartz.sql
mysql -u root -p openlims_course < sql/upgrade/20261225_openlims_unified_login.sql
mysql -u root -p openlims_course < sql/upgrade/20261225_openlims_ruoyi_menus.sql
# 仅旧库已导入过若依系统表且仍显示“若依官网”菜单时执行；新库无需：
# mysql -u root -p openlims_course < sql/upgrade/20261225_hide_ruoyi_website_menu.sql
```

PowerShell 若不支持 `<` 重定向，可改用 `Get-Content .\sql\ry_20261117.sql -Raw -Encoding UTF8 | mysql -u root -p --default-character-set=utf8mb4 openlims_course`，或使用 `mysql ... -e "source ..."`。

### 2. 私有配置

```bash
cp config/openlims-private.example.yml config/openlims-private.yml
```

填写 `openlims.database.url`（默认指向 `jdbc:mysql://127.0.0.1:3306/openlims_course?...`）、用户名/密码、至少 32 字节的 JWT 密钥与演示账号初始密码。AI Key 可稍后在「AI 能力平台 → 模型配置」填写，也可写入 `openlims.ai.deepseek.api-key` 或环境变量。**本机已把真实 DeepSeek Key 写入该被忽略的 `openlims-private.yml` 并完成真实调用实测（见[课程指南第 7 节](docs/course-design-guide.md)），密钥不会进入 Git。** `config/openlims-private.yml` 已被 `.gitignore` 忽略，**切勿提交**；可用环境变量 `OPENLIMS_PRIVATE_FILE` 指向其他私有配置。默认 `SPRING_PROFILES_ACTIVE=mysql`（见 `ruoyi-admin/src/main/resources/application.yml`）。

### 3. 启动后端与前端

```bash
# 终端一：后端（8080）；首次或代码改动后先打包
mvn -pl ruoyi-admin -am package -DskipTests
java -jar ruoyi-admin/target/ruoyi-admin.jar
```

```bash
# 终端二：若依统一后台（5174，路径 /ruoyi/）
cd ruoyi-ui
npm ci
npm run dev -- --host 127.0.0.1
```

```bash
# 终端三（可选）：旧门户（5173），其余旧业务管理页仍在这里
npm ci
npm run dev -- --host 127.0.0.1
```

后端必须从仓库根目录启动（私有配置相对路径为 `./config/openlims-private.yml`，上传目录与 H2 文件库也在 `./data/` 下）。首次启动会由 Flyway 自动执行业务迁移 `V1`–`V25`（含 `7.1`、`7.1.1`、`7.1.2`，共 28 个脚本；加基线 0 共 29 条记录），并初始化演示数据。旧 `backend/` 仅作回滚对照，不再是推荐运行入口；无 MySQL 时可临时使用 `SPRING_PROFILES_ACTIVE=local java -jar ...`（H2 文件库 `./data/openlims-ruoyi`，非本轮 MySQL 验证路径）。

访问入口：

| 入口                     | 地址                                             |
| ------------------------ | ------------------------------------------------ |
| 若依统一后台             | `http://127.0.0.1:5174/ruoyi/`                   |
| └ 设备与耗材             | `http://127.0.0.1:5174/ruoyi/openlims/equipment` |
| └ AI 助手                | `http://127.0.0.1:5174/ruoyi/openlims/assistant` |
| └ AI 能力平台            | `http://127.0.0.1:5174/ruoyi/openlims/platform`  |
| 旧门户（保留）           | `http://127.0.0.1:5173/`，后台 `/admin`          |
| 旧门户设备页 / AI 管理页 | `http://127.0.0.1:5173/equipment`、`/admin/ai`   |
| 若依 Swagger             | `http://127.0.0.1:8080/swagger-ui/index.html`    |
| 健康检查                 | `http://127.0.0.1:8080/actuator/health`          |

若依后台与旧门户演示账号（本地演示密码，请勿用于生产）：

| 入口     | 账号      | 密码                     | 角色 / 说明                                                  |
| -------- | --------- | ------------------------ | ------------------------------------------------------------ |
| 若依后台 | `admin`   | `admin123`               | RuoYi 超级管理员；换取 OpenLIMS 令牌后映射 `TEACHER`         |
| 若依后台 | `teacher` | `admin123`               | 映射 `TEACHER`，可管理设备/耗材、AI 平台、AI 助手            |
| 若依后台 | `core`    | `admin123`               | 映射 `CORE_STUDENT`，管理权限同教师                          |
| 若依后台 | `member`  | `admin123`               | 映射 `MEMBER`，仅设备/耗材业务与 AI 助手，不显示 AI 能力平台 |
| 旧门户   | `teacher` | `OpenLIMS-Teacher-2026!` | 教师在旧门户登录（旧登录密码不变）                           |
| 旧门户   | `core`    | `OpenLIMS-Core-2026!`    | 核心学生在旧门户登录                                         |
| 旧门户   | `member`  | `OpenLIMS-Member-2026!`  | 普通成员在旧门户登录                                         |

若依后台验证码开关 `sys.account.captchaEnabled` 为数据库配置，本轮交付已恢复为 `true`（登录页显示数学验证码）；自动化脚本临时关闭后必须恢复。若依账号与旧门户账号按用户名对应，旧门户原登录方式的密码未同步；若依新增的用户名首次换取 OpenLIMS 令牌时会自动创建同名业务账号。旧门户游客注册、演示数据初始化与管理员重置密码（固定值 `OpenLIMS521`，首次登录后应立即改密）保持原有行为。

## 品牌与外观配置

名称和图片路径只改 [`config/branding.json`](config/branding.json)：`name`、`displayName`、`fullName`、`description`、`logo`、`logoOnDark`、`favicon`、`shareImage`、`repositoryUrl`。替换 Logo 时把文件放到 `public/`，同时提供深色底版本；默认 SVG 字标内的文字需要随图片本身修改。前端、HTML 元数据和 Java 默认内容共享该配置，修改后重建前后端。源码身份优先于历史 CMS 名称，其他主页文案和内容仍从主页编辑维护，既有数据不被批量改写。

[`config/appearance.json`](config/appearance.json) 提供四套共用真实业务页面的外观：

| 配置值            | 适合场景                 | 风格                         |
| ----------------- | ------------------------ | ---------------------------- |
| `general`（默认） | 通用科研团队             | 蓝灰、系统无衬线、均衡圆角   |
| `academic`        | 基础研究、人文及学术机构 | 靛蓝纸面、衬线标题、细线分区 |
| `engineering`     | 计算机、机器人及工程团队 | 青蓝、等宽标题、网格与直角   |
| `life-science`    | 生命科学、环境及交叉研究 | 森林绿、柔和表面与较大圆角   |

修改 `defaultPreset`，或复制 `.env.example` 为 `.env.local` 设置 `VITE_UI_PRESET=academic`。环境变量优先，非法配置会明确报错。每套可独立修改 `light`、`dark` 语义颜色、`fontBody`、`fontHeading`、`radius`；修改后重启 Vite/重新构建。亮暗切换仍按浏览器保存。无外部字体服务依赖，科研领域文字/模型可由主页编辑自行调整。

CI 构建通过仓库变量 `OPENLIMS_UI_PRESET` 选择外观，默认 `general`；本地 Docker 构建可传 `--build-arg VITE_UI_PRESET=engineering`。这是构建时配置，生产环境文件修改不能改变已有镜像。

## 检查、测试与生产部署

```bash
# 旧门户前端：ESLint、全仓 Prettier 格式检查与 Vite 生产构建
npm run check

# 若依管理端：生产构建（产物 ruoyi-ui/dist，base 为 /ruoyi/）
cd ruoyi-ui && npm run build:prod

# 后端：全量 171 项自动化测试（在仓库根目录执行）
mvn -pl ruoyi-openlims -am test

# 后端：打包（跳过重复测试）
mvn -pl ruoyi-admin -am package -DskipTests
```

`npm run check` 包含旧门户的 lint、全仓格式检查和生产构建；`mvn -pl ruoyi-openlims -am test` 运行 171 项后端测试。AI 模型配置（DeepSeek / 通义千问）、设备全流程手工测试及答辩 3 项现场抽验步骤见[课程设计运行与答辩指南](docs/course-design-guide.md)。本地验收脚本（`.codex-run/`，不进入版本库）会真实创建设备/工单/会话等数据，只能用于隔离演示环境，运行后需按迁移说明清理。本轮在本地私有配置写入真实 DeepSeek Key 后完成外部实测：**普通 SSE 对话、只读设备查询工具调用、知识库词项降级召回问答共 16/16 通过**；同时保留本地 Mock 全链路（含写库建单）验证，具体结果与边界见课程指南第 7、8 节。旧后端仍可使用 `cd backend && ./mvnw package`。

**课程验收整改与补充证据（2026-12-25 傍晚）**：耗材新增支持“留空自动生成唯一编码”，AI 助手流式与历史回答支持 Markdown（标题、强调、表格）；修复成员查询设备详情时越权看到他人近期借用/报修记录的问题。最终回归：后端 **171 项全过**、若依管理端生产构建通过、根 `npm run check` 退出码 0。RBAC 60 项、数据库/日志/事务 115 项断言+16 项 JUnit、知识库 12 篇真实来源与下线前后对比、从零启动两遍 45/45、真实 DeepSeek Markdown 浏览器验收 15/15、UI 交互/移动/对比度与真实模型 smoke 16/16 的证据索引见[课程指南 7.1 节](docs/course-design-guide.md)与[验收证据索引](.codex-run/acceptance/INDEX.md)；测试数据（`TEST-SKY-*`、`TEST-ACC-*` 等）及尚未修复的真实 MySQL 并发/403 响应形态边界见课程指南第 8 节。**不声称已完成并发加固或已提交/推送 GitHub。**

[正式部署手册](docs/production-deployment.md) 描述既有 `backend/` 的生产方案，包含环境要求、Fork 发布、初始管理员、Ubuntu 引导/手动部署、升级、备份恢复及排错。**若依架构的生产部署（`/ruoyi/` 静态托管、`/prod-api/` 去前缀反代、MySQL 8 + Redis、旧业务迁移演练）尚未在本轮接入**，上线前需按[若依迁移说明](docs/ruoyi-migration/README.md)的待办补齐验证。生产不使用 H2/演示密码，也不使用 `npm run preview`。

**既有数据库升级限制：** 上传前已取回官方仓库历史，恢复上轮仅改过变量名的 V20 原件，全部历史迁移与远端基线逐字节一致。历史 SQL 内部旧变量名为兼容性例外保留，不作为产品品牌。升级前仍必须核对实际已部署提交与 `flyway_schema_history`，有差异停止部署。禁止改 checksum 或执行 `repair` 掩盖问题。H2 测试不覆盖 MySQL SQL；新增结构一律使用更高版本迁移，预生产 MySQL 8.4 演练和备份恢复仍是上线前必要步骤。

## 文档与参与贡献

- [模块使用指南](docs/user-guide.md)、[品牌与外观技术方案](docs/open-source-adaptation.md)
- [若依架构迁移说明](docs/ruoyi-migration/README.md)、[接口盘点](docs/ruoyi-migration/api-inventory.md)
- [部署、初始化、升级与恢复](docs/production-deployment.md)
- [后端启动](backend/README.md)、[API 模块边界](backend/docs/module-boundaries.md)、[角色权限](backend/docs/access-control.md)
- [验证结果与限制](docs/open-source-verification.md)、[开发日志](DEVLOG.md)
- [贡献指南](CONTRIBUTING.md)、[安全策略](SECURITY.md)

项目代码采用 MIT。`public/models/` 中模型的来源、修改说明及 Apache-2.0/BSD-3-Clause 许可必须继续保留，不能用 MIT 替代第三方许可。第三方依赖和实验室自行上传的内容同样不被本项目许可证重新授权。
