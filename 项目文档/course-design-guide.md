# OpenLIMS 课程设计运行与答辩演示指南（若依架构版）

> 对应《企业级应用开发》课程设计：在 OpenLIMS 原有实验室平台基础上，保留 **设备借用与维修管理 4 大模块 + 报表** 和 **AI 智能体三件套（知识库 RAG、Skill SOP、Function Calling、嵌入式业务融合）**，并把管理端迁到若依（RuoYi-Vue 3.9.3）前后端分离架构、数据链路切到 MySQL 8。
>
> 本指南与 [若依架构迁移说明](若依迁移说明/README.md)、[模块导览与答辩分工](模块导览与答辩分工.md)、[根 README](../README.md) 同步更新于 2026-12-27。阶段一/二已由仓库所有者提交；Fork 冗余清理、AI 助手预设增强与中文模块目录整理均已提交并推送到源码仓库 `KaoXiaoYu/myJavaHomework` 与 Fork `ehhentai/myJavaHomework` 的 `main` 分支，**尚未部署上线**，不要把它当作已上线状态。

## 1. 先看结论：现在到底是什么形态

| 入口                           | 启动方式                       | 地址                           | 用途                                                                                                                 |
| ------------------------------ | ------------------------------ | ------------------------------ | -------------------------------------------------------------------------------------------------------------------- |
| **若依管理端（推荐答辩入口）** | `管理后台前端/`，Vite          | `http://127.0.0.1:5174/ruoyi/` | 若依登录、系统管理/日志与服务器监控、OpenLIMS 工作台，以及“实验室开放平台”三菜单（设备与耗材、AI 助手、AI 能力平台） |
| 旧门户（保留）                 | `门户网站前端/src/`，Vite      | `http://127.0.0.1:5173`        | 未迁入若依的原有模块、旧 `/admin` 管理页；以及 `/api/v1/**` 对照入口                                                 |
| 后端（唯一）                   | `后端服务/启动入口`，端口 8080 | `http://127.0.0.1:8080`        | `/login`、`/system/**`、`/monitor/**` 走若依；`/api/v1/**` 走原 OpenLIMS 业务                                        |

```text
学生浏览器 ──若依 JWT──► 后端服务/启动入口:8080 ──► MySQL 8（openlims_course）
   │                        │
   │  /ruoyi/openlims/*     ├─ /api/v1/auth/ruoyi-exchange（若依令牌换 OpenLIMS 令牌）
   └─ 管理后台前端:5174         └─ /api/v1/**（业务、AI、RAG、工具）
```

- 旧 `backend/`、旧 `deploy/` 与 Docker/Caddy 部署文件已删除；`ruoyi-quartz`、`ruoyi-generator` 与 Swagger、Druid 监控页也已移除。当前仅保留若依课程演示路径。
- **中文模块目录**：`后端服务/`（启动入口、业务核心、若依框架、若依系统、公共基础、AI技能预设）、`管理后台前端/`、`门户网站前端/`、`数据库脚本/`、`工程脚本/验收脚本/`、`项目配置/`、`项目文档/`、`设计规范/`、`运行数据/`。按人分工讲解见[模块导览与答辩分工](模块导览与答辩分工.md)。
- **当前不依赖 Redis**：课程 `mysql` profile 使用内存式令牌缓存/本地缓存即可。
- **当前默认数据库是 MySQL 8，不再是 H2**：`application.yml` 的默认 profile 为 `mysql`；H2 本地 profile 仅作为无 MySQL 时的备选，不代表课程验收数据链路。

## 2. 环境准备

- **JDK 21 或更高**（本机实际用 JDK 24 编译/运行，项目编译目标为 21）
- **Maven 3.9+**
- **Node.js 22.13+ 与 npm 10+**
- **MySQL 8.0+**：本机验证版本 **8.0.45**，库名固定 `openlims_course`（普通 MySQL 即可，不需要 `pgvector` 扩展）
- AI 模型 API Key：本机已通过被忽略的 `项目配置/openlims-private.yml` → `openlims.ai.deepseek.api-key` 写入真实 DeepSeek Key（聊天模型默认 `deepseek-flash`），实测通过；换机器时需自行填写。未配置时可演示“无 Key 降级提示/RAG 降级检索”，真实自然语言回答与工具调用需要配置聊天模型 Key（DeepSeek 或通义千问 DashScope，任选其一）。本机未配置 DashScope 向量 Key，RAG 走词项降级。

## 3. 从零启动（按顺序）

以下命令在项目根目录执行（Windows PowerShell 示例，其它终端等价）。私有配置文件已被 Git 忽略，不要把真实密码/密钥写入示例模板或文档。

### 第 1 步：建库并导入若依与增量 SQL

```sql
CREATE DATABASE openlims_course DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
```

```powershell
# 示例：-p 会交互式提示输入 MySQL root 密码
& 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe' -u root -p openlims_course -e "source 数据库脚本/ry_20261117.sql"
& 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe' -u root -p openlims_course -e "source 数据库脚本/升级脚本/20261225_openlims_unified_login.sql"
& 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe' -u root -p openlims_course -e "source 数据库脚本/升级脚本/20261225_openlims_ruoyi_menus.sql"
```

说明：`source` 是 mysql 客户端命令，需从项目根目录启动客户端（或写绝对路径）。只有你用旧版 `ry_*.sql` 导过含“若依官网”菜单的库时，才需要再执行 `数据库脚本/升级脚本/20261225_hide_ruoyi_website_menu.sql`；旧库还需执行 `数据库脚本/升级脚本/20261225_drop_unused_ruoyi.sql` 删除已下线的 Quartz/代码生成/Druid 菜单、冗余表与演示公告。OpenLIMS 业务表**不需要手工导入**，首次启动后端由 Flyway 自动执行 `V1`–`V25`（含 `7.1`、`7.1.1`、`7.1.2`）共 28 个业务迁移。

### 第 2 步：准备私有配置

```powershell
Copy-Item 项目配置\openlims-private.example.yml 项目配置\openlims-private.yml
```

编辑 `项目配置/openlims-private.yml`：填 MySQL 地址/库名/账号密码；`jwt.secret` 换成 32 字节以上随机串；按需填写 `deepseek.api-key` / `dashscope.api-key`，或在启动后到“AI 能力平台 → 模型配置”填写。`spring.flyway.baseline-version: 0` 已在 `application-mysql.yml` 中配好，首次启动会把空业务库基线到 0 再执行全部业务迁移；如需通过环境变量覆盖数据库连接，使用 Spring 标准变量或直接改该私有文件。

> 演示初始密码在 `application.yml` 中给 `bootstrap` 账号提供了默认值（与旧门户不同的弱口令展示值）。答辩前可在私有配置里改掉；本指南第 4 节列出本机当前的演示口令。**真实提交/部署前务必替换。**

### 第 3 步：启动后端（MySQL profile）

```powershell
mvn -f 后端服务/pom.xml -pl 启动入口 -am package -DskipTests
java -jar 后端服务\启动入口\target\ruoyi-admin.jar
```

- 若本机有多个 JDK，先设置 `JAVA_HOME` 指向 JDK 21+，例如 `$env:JAVA_HOME='C:\Program Files\Java\jdk-21'`。
- 看到 `Started RuoYiApplication` 后访问 `http://127.0.0.1:8080/actuator/health` 应为 `200`。首次启动会执行 Flyway；本机库迁移结果为 **29 条成功记录**（基线 0 + 28 个业务迁移）。Fork 清理后主库共 **84 张表**（旧库的 99 张中已在备份后通过 `20261225_drop_unused_ruoyi.sql` 移除 15 张 Quartz/代码生成表；全新库同样为 84 张）。
- 想用 H2 备选时显式设 `$env:SPRING_PROFILES_ACTIVE='local'` 后启动，数据落在 `./运行数据/openlims-ruoyi`；**答辩默认不要用它**。

### 第 4 步：启动若依管理端（答辩主入口）

```powershell
Set-Location 管理后台前端
npm ci
npm run dev
```

也可回到仓库根目录用统一命令 `npm ci` 后执行 `npm run dev:admin`。访问 **`http://127.0.0.1:5174/ruoyi/`**。`管理后台前端` 已把 Vite base 配成 `/ruoyi/`，业务页面在“**实验室开放平台**”父菜单下：

- 设备与耗材：`/ruoyi/openlims/equipment`
- AI 助手：`/ruoyi/openlims/assistant`
- AI 能力平台：`/ruoyi/openlims/platform`（仅教师/核心成员可见）

### 第 5 步：启动旧门户（只在答辩需要展示未迁移旧模块时启动）

```powershell
# 回到项目根目录
npm ci
npm run dev:portal
```

> 根 `package.json` 已封装 `dev:portal` / `dev:admin`；不要再追加 `-- --host 127.0.0.1`，Windows 下参数会被错误转交（曾导致端口互换、页面 404）。

访问 `http://127.0.0.1:5173`。旧门户的登录页/旧账号密码体系仍保留；如果只是演示设备与 AI，不必启动旧门户。

## 4. 演示账号与登录关系（重要）

| 账号      | 若依后台密码（`/ruoyi/login`，**答辩用**） | 若依角色              | 旧门户密码（5173，仅旧入口）   | OpenLIMS 业务角色     |
| --------- | ------------------------------------------ | --------------------- | ------------------------------ | --------------------- |
| `admin`   | `admin123`                                 | 超级管理员            | 无旧业务账号（换票时按需创建） | `TEACHER`（换票映射） |
| `teacher` | `admin123`                                 | `teacher`（角色 100） | `OpenLIMS-Teacher-2026!`       | `TEACHER`             |
| `core`    | `admin123`                                 | `core`（角色 101）    | `OpenLIMS-Core-2026!`          | `CORE_STUDENT`        |
| `member`  | `admin123`                                 | `member`（角色 102）  | `OpenLIMS-Member-2026!`        | `MEMBER`              |

- **若依后台入口统一用表格第二列密码**；旧门户 `/api/v1/auth/login` 仍只认原 OpenLIMS 密码（已实测：`teacher/admin123` 在旧入口返回 401，原密码返回 200）。两套密码独立，但同名账号通过 `/api/v1/auth/ruoyi-exchange` 映射到同一条业务 `account`。
- 若依登录页验证码：首次进入是算式验证码，按提示作答即可；自动化 E2E 时曾临时在 `sys_config` 将 `captchaEnabled` 置为 `false`，数据库**已恢复为 `true`**，但旧后端进程的配置缓存不会随 SQL 更新自动失效，因此收尾专门重启了后端并实测 `/captchaImage` 返回 `captchaEnabled=true` 与 3888 字节验证码图片。如果你手动改过该配置，请用管理端“参数设置”保存或重启后端使缓存生效；演示前可在 `http://127.0.0.1:8080/captchaImage` 确认返回 `captchaEnabled:true`。
- 权限边界：`admin` / `teacher` / `core` 可见设备、AI 助手、AI 能力平台；`member` **看不到 AI 能力平台**，设备页面仅能提交申请/报修并看自己的借用与工单，直接调用管理接口应返回 403。其他未映射角色（如仅 `common`）换票返回 403。

## 5. 核心功能速览（答辩讲什么）

### 5.1 设备借用与维修管理（若依菜单“实验室开放平台 → 设备与耗材”）

页面共 5 个页签，数据全部来自 MySQL 8 真实业务表：

1. **设备台账**：资产编号、型号、类别、库位、状态（在库可借 / 借出中 / 维修中 / 已报废）、新增/编辑/报废、操作留痕。
2. **借用申请**：`SUBMITTED → APPROVED → BORROWED → RETURNED`；支持异常归还转报修；普通成员只看本人申请，设备详情中的近期借用/报修也只向普通成员展示本人记录（管理员可见全部）。
3. **维修工单**：`PENDING_REVIEW → OPEN → IN_PROGRESS → RESOLVED → CLOSED`；智能体代建默认进入 `PENDING_REVIEW`；维修领用耗材自动扣减库存；留痕可查。
4. **耗材库存**：新增耗材时编码留空由后端按 `CON-yyyyMMdd-XXXXXX` 自动生成唯一编码（页面占位提示与后端规则一致；手填仍校验必填、格式与重复）；安全库存预警、入库/出库/维修领用流水、库存不足防护。
5. **统计报表**：设备状态分布、工单完成率、分类统计、低库存预警与 CSV 导出。

### 5.2 AI 智能体三件套（独立包 `cn.openlims.platform.ai`）

1. **知识库 RAG**：预置 **12 份**实验室规程/手册（`后端服务/业务核心/src/main/resources/kb-seed/*.md`），支持 `.md/.txt/.docx/.pdf` 上传解析、分段、命中测试、单文档启用/下线；真实模型回答引用来源与片段。本仓库未接 pgvector：向量存 `embedding_json`（LONGTEXT），本地余弦召回；未配置向量 Key 时使用关键词/降级检索。本机未配置 DashScope 向量 Key，真实 DeepSeek 问答已验证词项降级仍能召回《锂聚合物电池（LiPo）充放电与防爆存储规范》2 条并引用。
2. **Skill SOP**：`AI技能预设/` 3 份（`equipment-fault-triage.md`、`equipment-borrow-review.md`、`consumable-restock-audit.md`），运行时通过 `<available_skills>` + `activate_skill` 按需加载。
3. **Function Calling 工具**：6 个真实读写业务库的工具——`query_equipment_status`、`get_equipment_detail`、`query_consumable_inventory`、`create_maintenance_ticket`、`create_borrow_request`、`query_my_equipment_requests`——外加 `activate_skill`；每次调用写入审计日志，在“AI 能力平台 → 监控”可查调用量、成功率、Token、工具与知识库命中。
4. **业务页面融合**：设备/借用/工单/耗材页内嵌“AI 运维助手”抽屉（`AiCopilotPanel`），按 `(businessType, businessId)` 绑定会话，SSE 流式回答、工具执行卡片、引用折叠、失败与未配置 Key 降级；通用会话在“AI 助手”菜单。
5. **回答渲染**：AI 助手流式与历史消息统一经 `marked` 渲染、`DOMPurify` 净化，正确显示标题、强调、列表、代码、引用与表格；未闭合的代码块、加粗与表格在流式阶段先稳定再渲染，回答完成后不再出现 Markdown 原文。
6. **预设对话**：AI 助手输入框支持 `/` 快捷入口，页脚「预设对话」与欢迎区「浏览 29 个预设对话」也可打开；内置 29 条、6 个分类（设备运维、故障报修、借用流转、耗材库存、数据洞察、知识规则），无关键词时默认展示 6 条推荐，继续输入关键词按标题、提示词、分类、描述与英文关键词筛选。`↑/↓`、`Tab`/`Shift+Tab` 调整高亮，`Enter` 发送高亮项，`Esc` 关闭；0 条匹配时 `Enter` 按普通消息发送，点击任一项立即发送。

### 5.3 若依架构部分（答辩“架构改造”讲什么）

- 后端按若依多模块拆分：`后端服务/启动入口`（启动与配置）、`后端服务/若依框架`（安全/缓存/数据源）、`后端服务/若依系统`（若依系统域）、`后端服务/公共基础`（通用工具），新增 `后端服务/业务核心` 承载原 OpenLIMS 业务（原 36 个 Controller、235 个 `/api/v1/**` 接口保留）。未使用的 Quartz 定时任务管理、代码生成、Swagger、Druid 监控与旧 `backend/` 已清理；业务定时仍由 `@Scheduled` 执行。
- 前端管理端换为 `管理后台前端`（Vue 3 + Element Plus + Vite），业务页面按若依动态路由接入，`/index` 为 OpenLIMS 工作台；`门户网站前端/src/` 保留未迁移模块与公开页面，旧设备/AI 页面已移除并统一跳转若依。
- 统一登录不是合并密码表：若依登录成功后，`管理后台前端/src/api/openlims/request.js` 自动调 `/api/v1/auth/ruoyi-exchange` 换 OpenLIMS 业务令牌；后端按若依角色映射 `TEACHER / CORE_STUDENT / MEMBER`，再由原业务 `@PreAuthorize` 与数据范围规则校验。
- 数据层：MySQL 8 + 精简后的 `数据库脚本/ry_20261117.sql` + 增量升级脚本 + Flyway 28 个业务迁移（H2 兼容迁移新增 `V5__drop_unused_ruoyi.sql`，不改写已应用脚本）；不再保留原 `backend/` 的独立启动。生产环境的独立部署、反代与 Redis 缓存**未在本轮实机演练**，课程演示不声称已生产上线。

## 6. 答辩现场 3 项抽验（新入口版）

> 现场务必用若依后台 `http://127.0.0.1:5174/ruoyi/` 登录；本机已用真实 DeepSeek Key 实测普通对话、只读工具 `query_equipment_status` 与知识库问答（16/16，见第 7 节）。以下①③可直接用该 Key 演示；②的“真实写库建单”全链路目前仅在本地 Mock 中实测通过，尚未用真实模型现场建单，真实模型是否调用写工具取决于模型能力与提示词执行，建议答辩前用同一 Key 彩排一次。

### 抽验 ① 数据敏感性（改数据后回答/工具结果随之变化）

1. 管理员进入“实验室开放平台 → 设备与耗材 → 设备台账”，新增一台设备（或到“耗材库存”把某耗材调到低于安全库存）。
2. 在通用“AI 助手”选择已启用模型，或点击该设备行/耗材区的“AI 运维助手”，提问：“查询当前低库存耗材”或“查询我刚新增的设备状态”。
3. 观察对话中的工具调用卡片（如 `query_equipment_status` / `query_consumable_inventory`）返回最新数据库记录，回答与刚改的数据一致；刷新页面/重开历史会话可复现。无 Key 时至少可展示工具没被伪造调用、页面提示去配置。

### 抽验 ② 真实写库（智能体建单，管理员在工单页可见）

1. 在“设备与耗材 → 设备台账”选择一台在库设备，点击“AI 运维助手”/“向 AI 助手咨询此设备”，输入：“这台设备开机报错且异响，请按故障初判 SOP 分析并帮我创建高优先级维修工单”。
2. 预期智能体调用 `activate_skill(equipment-fault-triage)`、查询设备（`get_equipment_detail` 或 `query_equipment_status`）、再调用 `create_maintenance_ticket`；若模型只回答不调工具，换用工具调用能力稳定的模型或明确说“请调用工具创建维修工单”。
3. 切到“设备与耗材 → 维修工单”页签刷新，立即看到带“AI 代建”标识、状态为“待确认（PENDING_REVIEW）”的新工单；管理员点“确认受理”进入后续流程。本轮 Mock E2E 实际验证的是 `query_equipment_status → activate_skill → create_maintenance_ticket`，工具真实落库、审计操作者为当前登录账号，工单从 1 张变为 2 张。真实 DeepSeek Key 已实测只读 `query_equipment_status` 工具调用成功；写库建单链路请按本步骤用真实 Key 彩排。

### 抽验 ③ 知识库有效性（下线文档后命中/引用消失）

1. 管理员在“AI 能力平台 → 知识库”确认《锂聚合物电池（LiPo）充放电与防爆存储规范》为启用状态；在“AI 助手”提问：“4S 锂电池最大充电倍率、充电上限和超过 48 小时的存储电压分别是多少？”
2. 预期回答引用该文档并展示召回片段；可同时在知识库“命中测试”用关键词查询确认命中。
3. 在“AI 能力平台 → 知识库”临时下线该文档，再到“命中测试”/新会话重问：该文档应立即退出召回。**注意**：真实大模型可能凭预训练知识仍答对参数，验收看“引用来源/召回片段是否消失、监控里知识库命中是否变化”，不要只凭文本像不像拒答；若模型未配 Key，只能验证命中测试与降级检索，不验证生成质量。本机真实 DeepSeek 问答已实测：召回《锂聚合物电池（LiPo）充放电与防爆存储规范》2 条（词项降级分数 0.26/0.16），回答引用该文档并给出 1C、4.20V/芯、3.80–3.85V/芯等参数。

## 7. 已验证证据与复验命令

详细记录见 [若依架构迁移说明](若依迁移说明/README.md) 第 5 节；下表为午间迁移轮结果，傍晚课程验收整改以 7.1 为准，目录整理后的最新回归以 7.4 为准。**2026-12-27 目录整理时，历史运行日志已统一归档到 `.codex-run/local-logs/`（下表保留当时日志名供追溯）；Markdown 截图、只读工具与知识库命中日志等本地忽略证据仍保留在 `.codex-run/`。**

| 验证                                   | 结果                                                                                                                                                                                                                                                                                                               | 日志/产物                                                                                                    |
| -------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------ |
| 后端单元/接口测试                      | **151 项，0 失败/0 错误/0 跳过**                                                                                                                                                                                                                                                                                   | `test-full2.log`（`mvn -f 后端服务/pom.xml -pl 业务核心 -am test`）                                          |
| 后端打包与 MySQL 启动                  | `BUILD SUCCESS`；`/actuator/health` 200；Flyway 29 条成功                                                                                                                                                                                                                                                          | `run-mysql.log`                                                                                              |
| 若依管理端生产构建                     | 退出码 0                                                                                                                                                                                                                                                                                                           | `ui-build-final.log`                                                                                         |
| 旧门户静态检查/构建                    | 退出码 0（本轮未改旧门户页面）                                                                                                                                                                                                                                                                                     | 运行 `npm run check` 可复验                                                                                  |
| 浏览器 E2E（真实 MySQL）               | **46/46 通过**：三菜单、设备 5 页签、AI 平台 4 页签、无 Key 降级、四宽度无横向溢出、成员 403/菜单隐藏/数据隔离                                                                                                                                                                                                     | `.codex-run/ui-review/后端服务/业务核心-e2e.{json,log}`、`后端服务/业务核心-e2e-*.png`                       |
| AI 全链路（本地 OpenAI 兼容 Mock）     | **16/16 通过**：换票→临时模型→SSE 多轮工具调用→真实工单落库→消息/轨迹/Token/监控持久化→无 Key 向量不阻断 RAG                                                                                                                                                                                                       | `.codex-run/ui-review/后端服务/业务核心-ai-e2e.{json,log}`、`.codex-run/ai-e2e-sse.log`                      |
| 真实 DeepSeek 外部调用（本机私有 Key） | **16/16 通过**：模型连通（455ms，回复 OK）；普通 SSE；同会话真实工具调用 `query_equipment_status`（8 台＝可用 6＋借出 1＋维修 1＋报废 0）；知识库词项降级召回 2 条并引用《锂聚合物电池（LiPo）充放电与防爆存储规范》；监控 3 次成功/100%、19,140 prompt/844 completion token、工具 1 次、知识库 2 次、平均 1,478ms | `.codex-run/real-ai-smoke-report.json`、`.codex-run/real-ai-smoke.log`、`.codex-run/real-ai-smoke-*.sse.log` |

- 复验命令（后端需已启动在 8080，管理端 Vite 在 5174）：`node .codex-run/后端服务/业务核心-e2e.mjs`。**注意：E2E 会创建并清理 `EQ-E2E-*` 设备、临时模型/AI 会话/工单等测试数据；脚本按设计负责清理，但不要在正在人工答辩的库上随意重跑，先阅读脚本与清理结果。** AI mock 全链路还需按脚本注释启动本地 mock 服务（19090 端口）；本轮已执行过，不要求答辩现场复跑。真实 DeepSeek 复验：后端在 8080 且私有配置含有效 Key 时运行 `node .codex-run/real-ai-smoke.mjs`，会真实调用 3 次模型并创建 2 个测试会话，脚本末尾输出 `SESSIONS_TO_CLEAN`；需按 `UUID_TO_BIN` 清理会话/消息/工具/知识库命中并复核基线。**该脚本不在版本库，密钥与脚本输出均不留入 Git。**
- 清理后本机库基线：8 台设备、2 条借用申请、1 张演示工单、3 个模型、0 条审计、0 个 AI 会话/消息/工具/知识库命中；`sys_config.captchaEnabled=true`。真实 DeepSeek 测试同样已清理后复核；“真实 DeepSeek”只会创建/删除两条测试会话，不改设备、借用、工单与模型配置。**E2E 脚本会临时新增设备/工单/模型等测试数据，清理后的最终基线以迁移说明第 5 节为准。**
- 本轮截图目检受环境限制：`read_image` 的视觉引擎不可用，验收以浏览器 DOM、布局溢出、交互、接口断言为准，没有把自动截图冒充人工视觉验收；答辩前建议教师/同学在演示机浏览器目视一遍。

### 7.1 课程验收整改与补充证据（2026-12-25 傍晚）

| 验证                               | 结果                                                                                                                                                                                                                                                                                                                                                                        | 证据                                                                                              |
| ---------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- |
| 耗材编码规则                       | 留空/仅空格提交由后端生成唯一 `CON-yyyyMMdd-XXXXXX`；手填去空格转大写并校验重复；3 项接口测试覆盖自动编码、手填重复/大小写与唯一性；全量后端测试 **171 项，0 失败/0 错误/0 跳过**                                                                                                                                                                                           | `ConsumableCodeApiTests.java`、`test-final4.log`                                                  |
| 流式 Markdown                      | `marked` + `DOMPurify`；真实 DeepSeek 长回答 3718 字、二级标题 7、加粗 31、表格 14 行；流式阶段已出现 `h2/strong` DOM，完成后 `rawH2/rawStrong/rawPipeRows=0`，刷新重开保持渲染，1440/390 无页面级横向溢出；浏览器验收 **15/15**                                                                                                                                            | `.codex-run/ui-review/markdown-*.png`、`.codex-run/markdown-ui-acceptance-report.json`            |
| 前端交互与内容增强                 | AI 助手工作台：真实会话统计、搜索/筛选/键盘导航、移动端抽屉、可折叠右侧工作台、7 个工具与权限提示；桌面交互 31/31、移动 27/27、主题动效 10/10、明暗各 38 项对比度检查 0 不达标、无 console error；生产构建退出码 0                                                                                                                                                          | `.codex-run/ui-review/ui-polish/`                                                                 |
| 角色菜单/按钮/数据权限与跨角色流转 | RBAC 报告 60/60：admin/teacher/core 各 4 菜单，member 仅设备+AI 助手（直开 AI 平台 404）；member 调管理接口 403 空 body，成员数据仅见本人（传 `all=true` 仍 0 条他人）；成员借用→教师审批→核心领用→教师归还、成员报修→核心开始→教师验收→管理员关闭全链路落库。成员读取设备详情会看到他人近期借用/报修的过度披露已由本轮修复并补测试（成员仅见本人 1 条，管理员见全部 2 条） | `.codex-run/acceptance/rbac/REPORT.md`、`ui/`、`数据库脚本/`、`EquipmentApiTests.java`            |
| 数据库、日志、状态机与事务         | DB 脚本 115 项断言 PASS；新增 JUnit 16/16 验证日志/流水/通知写入失败时事务真实回滚；审计写入 `equipment_operation_logs`（9 条）与库存流水，旧业务未使用 `@Log` 故 `sys_oper_log=0`；真实 MySQL 并发复现重叠 CHECKOUT/RETURN/START/RESOLVE/CLOSE 与耗材双扣、借用中报修归还后的状态错位（见第 8 节待修项）                                                                   | `.codex-run/acceptance/db/REPORT.md`、`EquipmentTransactionRollbackTests.java`、`test-final4.log` |
| 知识库来源与下线对比               | 12 份种子文档补 24 条可核验公开来源（21 份不同资料，逐份文末“参考来源”）；总段数 32→51，原文档 id 与 32 段保留；真实 DeepSeek 问答：启用时命中 doc08 四段并答出 7 日/14 日/超期 3 日规则，下线后检索 0 命中且该规则答不出（技能旁路仍能答 7/14 天，不作为 KB 证据），恢复后重新命中                                                                                         | `.codex-run/acceptance/kb/sources-verification.md`、`apply-sources-report.json`                   |
| 从零启动                           | 清理前连续两遍 **45/45 PASS**；清理后复验 **44/44 PASS**（独立库 `openlims_from_zero_acceptance`、18080 端口、结束后自动删库停进程）。脚本导入 3 份 SQL，Flyway 29 行、4 菜单/角色授权、设备 8/耗材 8/知识库 12 篇 51 段/技能 3、真实若依登录换票与 27 路由、自动编码创建耗材（`CON-20261225-21850E`）                                                                      | `.codex-run/acceptance/from-zero/INDEX.md`、`run-20261225-165309/165458`、`run-20261225-193322`   |
| 真实模型调用                       | `工程脚本/验收脚本/real-ai-smoke.mjs` 16/16（模型连通 965ms、普通 SSE 1120ms、只读 `query_equipment_status`、无向量 Key 词项降级召回 2 条、监控 5 次成功/4 次工具/6 次知识库命中）；本轮 17:47 另用真实 DeepSeek 完成 Markdown 长回答验收                                                                                                                                   | `.codex-run/real-ai-smoke-report.json`、`.codex-run/markdown-ui-acceptance-report.json`           |
| 旧门户回归                         | `npm run check`（ESLint、Prettier、Vite 构建）通过；`.mjs` 验收脚本纳入 ESLint Node 全局；清理后再次通过                                                                                                                                                                                                                                                                    | `cleanup-root-check3.log`、`eslint.config.js`、`.prettierignore`                                  |

> 复验提示：真实模型与浏览器脚本依赖本机私有 Key、8080/5174 服务，并会产生测试记录；本轮 `TEST-SKY-*`、`TEST-ACC-*`、`TEST-KB-*` 与 RBAC/DB 明细均按测试数据辨识（清单见 `DEVLOG.md` 及各报告），未在未备份的库上盲目清理。

### 7.2 Fork 冗余清理后复验（2026-12-25 晚间）

| 验证           | 结果                                                                                                                                                                                                                                                                                         | 证据                                                                                     |
| -------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------- |
| 后端回归与打包 | `mvn -f 后端服务/pom.xml -pl 业务核心 -am test`：**171 项，0 失败/0 错误/0 跳过**；`mvn -f 后端服务/pom.xml -pl 启动入口 -am package -DskipTests` 退出码 0；清理后的 jar 在 8080 启动，健康检查 `UP`                                                                                         | `cleanup-test.log`、`cleanup-package.log`、`run-backend.log`                             |
| 前端与根检查   | `npm run check` 退出码 0；`管理后台前端 npm run build:prod` 退出码 0                                                                                                                                                                                                                         | `cleanup-root-check3.log`、`cleanup-ui-build.log`（均已归档到 `.codex-run/local-logs/`） |
| 主库清理升级   | 备份 `.codex-run/cleanup-backup/openlims_course-before-cleanup-20261225.sql` 后应用 `数据库脚本/升级脚本/20261225_drop_unused_ruoyi.sql`：99→84 张表、菜单 88→70、旧公告 3→0、Quartz/生成器/Druid 菜单与表 0 残留；再次执行幂等。全新库导入 `ry` + 两份升级 SQL 后同样验证通过               | 备份文件、`.codex-run/acceptance/from-zero/run-20261225-193322/`                         |
| 从零启动复验   | `from-zero.ps1` **44/44 PASS**（`run-20261225-193322`）：3 份 SQL、Flyway 29 行、4 菜单/11 授权、设备 8/耗材 8/知识库 12 篇 51 段/技能 3/模型 3；创建自动编码耗材并查库后自动清理；主库 Flyway/计数不变、8080 保持监听。健康 UP 28.7 s，Started 日志 27.4 s，seed 就绪 29.8 s，总耗时 64.3 s | `.codex-run/acceptance/from-zero/run-20261225-193322/summary.txt`、`report.json`         |
| 清理边界       | 清理改动只涉及删除冗余模块、旧入口跳转、首页工作台与文档；未重新调用真实 DeepSeek，也未在清理后重跑完整浏览器 E2E（沿用 7.1 的清理前证据）。清理后接口/认证/菜单/构建与从零启动已验证                                                                                                        | 本表、`DEVLOG.md`                                                                        |

### 7.3 AI 助手预设对话增强（2026-12-25 晚）

用户提出（m05926）希望 AI 助手有更多预设对话：输入 `/` 先展示一部分，继续输入关键词再筛选相关项，没有匹配的输入仍按原有方式发送。本轮只改 `管理后台前端` 前端（新增 `管理后台前端/src/views/openlims/utils/aiPresets.js`，增强 `管理后台前端/src/views/openlims/components/AiCopilotPanel.vue`），未改后端接口、数据库或 AI 调用链。

- **交互**：空输入框键入 `/` 打开浮层（无关键词默认展示 6 条推荐，也可切到「全部」查看 29 条）；继续输入关键词筛选标题、提示词、分类、描述与英文关键词。`↑/↓` 或 `Tab`/`Shift+Tab` 移动高亮，`Enter` 发送高亮项，`Esc` 关闭。筛选 0 条时按 `Enter` 会把当前输入按普通消息发送（如 `/低库存zzz`）；输入框已有普通文字时点击页脚按钮或欢迎区入口会提示先清空，避免把已有草稿替换为 `/`。

| 验证               | 结果                                                                                                                                                                                                                                                                                                                                                                                                                                                   | 证据                                                                                                                             |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------- |
| 预设数据与单元测试 | 29 条预设 / 6 个分类 / 6 条推荐；`filterSlashPresets` 覆盖空关键词默认推荐、标题/提示词/描述/分类/英文关键词、大小写与空白、不命中；`node --check` 通过；单元断言 **29/29**                                                                                                                                                                                                                                                                            | `.codex-run/acceptance/presets/unit-report.json`、`unit.mjs`                                                                     |
| 浏览器与真实模型   | 真实 MySQL 后端 + 真实 DeepSeek：**44/44 passed**。`/` 打开 6 条推荐、分类切换与「故障维修」7 条列表滚动、关键词过滤、0 命中原文发送、Tab/Shift+Tab/Esc/Enter、点击发送、页脚与欢迎区入口、输入 `/` 后已有文字提示、刷新持久化、明暗切换、375px 无横向溢出、触控目标 ≥44px、无 console/runtime 错误、2 次真实 AI 流式请求 HTTP 200。浅色桌面/移动最小对比度 5.54、深色桌面 10.54，0 项低于 4.5；ARIA `combobox`/`aria-expanded`/active descendant 通过 | `.codex-run/acceptance/presets/browser-run.log`、`browser-report.json`、`.codex-run/ui-review/ui-presets/preset-*.png`           |
| 构建与风格检查     | `管理后台前端 npm run build:prod` 退出码 0；根 `npm run check` 与 `git diff --check` 通过；`impeccable detect` 退出码 0，仅 3 条旧样式 warning（`side-tab` ×2、`bounce-easing` ×1），非本轮新增                                                                                                                                                                                                                                                        | `.codex-run/presets-ui-build.log`、`.codex-run/presets-root-check.log`、`.codex-run/ui-review/ui-presets/impeccable-detect.json` |

> 验收脚本会用真实模型产生新的 AI 会话。本轮产生的 5 个测试会话及关联消息、工具调用、知识库命中已在核验后清理（清理前相关表备份在 `.codex-run/cleanup-backup/ai-before-preset-cleanup-20261225.sql`），未改动此前人工验收留下的 `TEST-SKY-*`、`TEST-ACC-*` 等数据。

### 7.4 中文模块目录整理后复验（2026-12-26 晚—12-27 凌晨）

本轮把顶层与后端子模块改为中文目录，并批量修复 Maven 模块、Spring 配置导入、资源扫描、脚本、前端引用和文档路径；**未改业务接口、数据库结构与 AI 调用链**。完整移动前后路径对照、命令变更见 [若依架构迁移说明](若依迁移说明/README.md) 与 `DEVLOG.md`。

| 验证               | 结果                                                                                                                                                                                                                                                                                                   | 证据                                                                                       |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------ |
| 后端全量回归       | `npm run test:backend`（即 `mvn -f 后端服务/pom.xml test`）：**171 项，0 失败 / 0 错误 / 0 跳过**，`BUILD SUCCESS`；期间修复一次 POM 误改与 `AiEnums` 换行损坏后复验通过                                                                                                                               | `.codex-run/layout-backend-test2.log`                                                      |
| 门户与管理端构建   | `npm run build:portal`、`npm run build:admin` 均退出码 0；修复门户 `src/config/site.js` 对 `项目配置/branding.json` 的相对路径后通过                                                                                                                                                                   | `.codex-run/layout-build-portal3.log`、`layout-build-admin.log`                            |
| 根检查             | `npm run check` 退出码 0：门户 ESLint、全仓库 Prettier、门户构建、管理端构建全部通过                                                                                                                                                                                                                   | `.codex-run/layout-root-check-final.log`                                                   |
| 从零启动复验       | **44/44 PASS**，`run-20261227-000132`：3 份 SQL、Flyway 29 行、4 菜单/11 授权、设备 8 / 耗材 8 / 知识库 12 篇 51 段 / 技能 3、真实若依登录换票、自动编码耗材、清理验收库并停止实例；主库 `openlims_course` 未改、8080 保持监听。首次因 8080 主后端未启动为 43/1（`run-20261226-235913`，已保留并说明） | `.codex-run/layout-from-zero3.log`、`.codex-run/acceptance/from-zero/run-20261227-000132/` |
| 真实服务双前端冒烟 | 后端 8080 健康 `UP`；门户 5173 `/`、若依管理端 5174 `/ruoyi/`、`/src/config/site.js`、`/api/v1/public/home`、`/dev-api/captchaImage` 均返回 200；验证完成后已停止本次启动的 8080 后端与两个 Vite 实例                                                                                                  | `.codex-run/layout-portal-dev2.log`、`layout-admin-dev2.log`                               |
| 脚本与密钥卫生     | `.gitignore` 新增忽略 `项目配置/openlims-private*.yml`（保留 `.example`）、`运行数据/`、`*.log`、`.codex-run/`；真实私有配置与 MySQL 密码/API Key 未入库；`from-zero.ps1` 保存为 UTF-8 with BOM，兼容 Windows PowerShell 5.1 中文路径                                                                  | `.gitignore`、`工程脚本/验收脚本/from-zero.ps1`                                            |

> 说明：本轮只重新执行了构建、后端测试、从零启动与 HTTP 冒烟；没有重新调用真实 DeepSeek 或重跑完整浏览器 E2E，AI 相关证据沿用 7.1—7.3 的 2026-12-25 记录（功能代码未改）。

## 8. 已知边界（答辩时主动说明，避免过度承诺）

1. **不是全站迁移完成**：招新、任务、悬赏、项目、竞赛、积分、基金、讨论、站内消息、个人主页及旧 `/admin` 其他管理页仍在旧门户实现；本轮打通并验证的是“若依管理后台 + 设备/耗材 + AI 助手/平台”核心链路。旧门户入口仍可用，不删旧功能。
2. **AI 真实调用范围**：本机已配置真实 DeepSeek Key 并完成 16/16 实测（普通 SSE 对话、只读 `query_equipment_status` 工具调用、知识库词项降级召回问答）；未配置 DashScope 向量 Key，RAG 未走真实向量嵌入；“真实模型创建工单/借用申请”等写库工具仍以本地 Mock 全链路验证为准，尚未用真实模型现场建单；限流、计费、其它厂商和多模型工具调用稳定性未覆盖。更换机器/Key 后需按第 3 节重新配置并复验。未配置聊天 Key 时页面仍明确提示“尚未配置 API Key”，不会伪造回答。
3. **技术栈与课程参考评分标准的差异**：本项目实际为 **Java 21 / Spring Boot 4.1.2 / MyBatis 4.1.0 + JPA / Vue 3 + Element Plus / MySQL 8 + LONGTEXT JSON 向量**；参考评分标准里的 Spring Boot 3/JDK 17/Vue2/ElementUI、MySQL+pgvector 并未逐项照搬。这是沿用仓库当前依赖与既有 AI 实现；若老师按旧技术栈硬性扣分，需要先与老师确认，应如实说明，而不能在答辩中谎称用了 pgvector。
4. **生产未闭环**：独立部署、`/ruoyi/` 静态托管与 `/prod-api/` 反代、Redis 缓存、HTTPS、备份恢复、密钥托管未在本轮演练；旧 Caddy/Docker 文件已删除，不能把本地课程演示配置当生产方案。
5. **Git 状态**：阶段一/二成果已由仓库所有者提交；Fork 冗余清理、AI 助手预设增强与中文模块目录整理已 commit 并 push 到源码仓库 `KaoXiaoYu/myJavaHomework` 与 Fork `ehhentai/myJavaHomework` 的 `main` 分支；尚未部署上线。后续改动提交前请审阅 `git status` / `git diff`。
6. **并发状态机缺陷（真实 MySQL 已复现，待修）**：`EquipmentService` 的借用/工单状态校验基于加锁前读出的实体，加锁后未重读，也无 `@Version`/条件更新。并发双请求下出现重复 CHECKOUT、RETURN、START、RESOLVE、CLOSE，RESOLVE 会重复扣减耗材，并可能生成重复工单或重复通知；审批双请求是安全的（一个 200、一个 409）。H2 事务回滚测试不能替代 InnoDB 并发修复与回归，修复前不要把本模块表述为“并发安全”。
7. **403 响应形态不统一（待修）**：`/api/v1/admin/**` 对无权限成员是 HTTP 403 空 body；而旧业务方法级 `@PreAuthorize`（如 `AI_USE`、`EQUIPMENT_MANAGE` 方法调用）走全局异常处理返回 HTTP 200 + body `code=403`。前端应按 body `code` 处理，不能只看 HTTP 状态；是否统一为 HTTP 403 需评估对旧门户的影响后再改。
8. **审计与日志边界**：旧 OpenLIMS 业务没有使用若依 `@Log`，`sys_oper_log` 不记录这些操作，设备域留痕在 `equipment_operation_logs`（无 actor id/IP/结果/前后值），库存调整只写库存流水；新增耗材（含自动编码且初始 `quantity=0`）目前既无操作日志也无库存流水。日志表/索引与保留策略未做生产级设计；“关键操作日志”验收应查 `equipment_operation_logs` 与 `consumable_stock_logs`，不能只查 `sys_oper_log`。

## 9. 关键目录与文档

| 路径                                           | 说明                                                                                                                     |
| ---------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------ |
| `后端服务/启动入口/`                           | 若依启动模块与本轮 MySQL/H2 配置                                                                                         |
| `后端服务/业务核心/`                           | 原 OpenLIMS 业务（Controller/Service/JPA/Flyway `db/migration`/`kb-seed`）                                               |
| `后端服务/若依框架/`、`若依系统/`、`公共基础/` | 若依基础设施、系统域与通用工具                                                                                           |
| `AI技能预设/`                                  | 3 份 Skill SOP 原始 Markdown（源码资源；运行时/自定义技能放 `运行数据/ai-skills/`）                                      |
| `管理后台前端/`                                | 若依 Vue 3 管理端 + 迁入的 `views/openlims/**` 页面与 API 封装                                                           |
| `门户网站前端/src/`                            | 旧门户（公开页面、成员/任务/招新等未迁移模块）                                                                           |
| `数据库脚本/`                                  | 若依 MySQL 初始化脚本与 `数据库脚本/升级脚本/` 增量脚本；H2 初始化在 `后端服务/业务核心/src/main/resources/db/ruoyi-h2/` |
| `工程脚本/验收脚本/`                           | `from-zero.ps1`、`real-ai-smoke.mjs` 及从零验收说明                                                                      |
| `项目配置/openlims-private.example.yml`        | 私有配置模板；真实配置 `openlims-private.yml` 不入库                                                                     |
| `项目文档/模块导览与答辩分工.md`               | 按模块的入口、源码、数据表、演示路径与答辩分工                                                                           |
| `项目文档/若依迁移说明/README.md`              | 阶段一/二迁移实况、目录对照、验证记录与限制                                                                              |
| `项目文档/course-design-guide.md`              | 本指南                                                                                                                   |
| `DEVLOG.md`、根 `README.md`                    | 开发日志与快速开始                                                                                                       |

> 最后提醒：这份指南里的“已验证”指 2026-12-25 至 2026-12-27 本机 MySQL 8 课程库与日志所示结果；更换机器/数据库/Key 后请按第 3 节重跑启动并至少复核 `/actuator/health`、若依登录与一条 AI 查询。
