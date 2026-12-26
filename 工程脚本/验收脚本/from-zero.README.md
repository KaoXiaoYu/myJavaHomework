# OpenLIMS 从零启动可重复验收

`from-zero.ps1` 用**一个可重复执行的命令**证明：在只有空 MySQL 实例、原始初始化 SQL 和已构建 jar 的前提下，OpenLIMS 能从零建库、迁移、启动并通过真实 HTTP 接口完成基本业务闭环；全程不触碰主验收环境（8080 后端 / 3306 MySQL / `openlims_course`；Vite 无需运行）。

## 一键重复运行

在仓库根目录执行：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\工程脚本\验收脚本\from-zero.ps1
```

如需第二套隔离环境（第二个库名/端口，两次运行可错开）：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\工程脚本\验收脚本\from-zero.ps1 -Database openlims_from_zero_acceptance_second -Port 18081
```

默认行为：重建 `openlims_from_zero_acceptance` → 导入 SQL → 在 `18080` 启动独立 jar → 轮询健康并断言数据库/接口 → 创建并核对一条 `TEST-ZERO-...` 耗材 → **停掉自己启动的 java、删除自己创建的验收库** → 输出 `PASS/FAIL` 与证据路径。退出码：`0=PASS`，`1=验收断言失败`，`2=调用/前置条件错误`。

参数：`-Database`（默认 `openlims_from_zero_acceptance`，只接受 `^openlims_from_zero_acceptance(?:_[a-z0-9][a-z0-9_]{0,30})?$`）、`-Port`（默认 `18080`，拒绝 8080/5174/3306/5173/4173/5109/9222/9229/8081/33060 等主/辅助端口）、`-KeepDatabase`（保留验收库，仍停 java）、`-KeepRunning`（连实例一起保留，隐含 KeepDatabase，需按证据目录 `pid.txt` 自行停止）、`-StartupTimeoutSec`（默认 90）、`-HealthPollIntervalMs`（默认 1000）、`-MaxLogBytes`（默认 64 MiB，超限中止）、`-JarPath`、`-EvidenceRoot`。

## 前置条件

- `java` 在 PATH 或 `JAVA_HOME=D:\JDK24`；`mysql.exe` 在 PATH；根目录已有 gitignored 的 `项目配置/openlims-private.yml`（脚本运行时自行解析其中 `database` 段的 `url/username/password`，**不打印、不复制到证据**，也不读取或输出 API Key）。
- jar 已构建：`后端服务/启动入口/target/ruoyi-admin.jar`（本脚本不执行构建；需重建请先走 Lead/发布流程）。
- **8080 上必须有主环境后端在监听**：脚本收尾会断言清理后 8080 仍在监听；若 8080 空闲会得到 `43 passed / 1 failed`（见 `run-20261226-235913`），请先启动主后端再重跑。5174 Vite 不需要运行，3306 MySQL 需可用；脚本只额外占用所选 `-Port`。**不需要 Redis**：新实例未配置 Redis 也能健康启动并完成全部断言（本次实测见下）。
- 脚本含中文路径与提示，保存为 **UTF-8 with BOM**，兼容 Windows PowerShell 5.1+ 与 pwsh 7；任何工作目录均可运行（路径相对仓库根解析）。

## 脚本做了什么

1. **纯校验**（不产生任何副作用）：强校验库名与端口；拒绝主库/系统库及保留端口。
2. **建库**：先只对白名单验收库 `DROP DATABASE IF EXISTS`，再 `CREATE DATABASE ... utf8mb4 COLLATE utf8mb4_unicode_ci`。
3. **导入 SQL**（原文件不改，只读）：依次 `数据库脚本/ry_20261117.sql`、`数据库脚本/升级脚本/20261225_openlims_unified_login.sql`、`数据库脚本/升级脚本/20261225_openlims_ruoyi_menus.sql`，逐文件记录退出码/输出长度/哈希前缀；校验无 ERROR 行且原文件哈希未变。第一份是精简后的若依系统表；后两份是统一登录账号/角色授权与若依侧 OpenLIMS 菜单（从零库必需，否则管理端菜单和教师账号缺失）。SQL 由 `mysql -h 127.0.0.1 -P 3306 -D <验收库>` 执行，原文件中的 `USE`/库名不会指向主库；OpenLIMS 业务表不在 SQL 里，而由 Flyway 启动时迁移。
4. **关闭验收库图形验证码**：仅 `UPDATE <验收库>.sys_config SET config_value='false' WHERE config_key='sys.account.captchaEnabled'` 并复核 `affectedRows=1`，以便脚本可直接调用 `/login`（主库该值不会被本脚本写入）。脚本不读取验证码图片、不 OCR。
5. **独立启动**：`java -jar 后端服务/启动入口/target/ruoyi-admin.jar --server.port=<Port> --spring.profiles.active=mysql --openlims.database.url=<验收库 JDBC> --logging.config=<证据目录 logback-console.xml> --spring.devtools.restart.enabled=false`，`Start-Process` 后台、输出重定向到证据目录 `logs/backend-console.out.log` / `.err.log`。日志走证据目录私有 logback：不写共享 `E:\home\ruoyi\logs`，每条带时间戳，且**有界**（启动/等待期间超过 `-MaxLogBytes` 即中止；停止后日志句柄释放、文件可读/删除）。记录 `pid.txt`、JVM 启动命令行、端口归属。
6. **等待就绪**：每 `HealthPollIntervalMs` 轮询 `GET http://127.0.0.1:<Port>/actuator/health`，并要求日志出现 `Started RuoYiApplication`、Flyway 跑完、种子数据就绪；记录 health UP / Started 日志 / seed ready 三个毫秒级耗时。超时默认 90 s。
7. **数据库断言**：`flyway_schema_history` 共 29 行 = baseline 行（`version=0`，rank 1）+ 28 个版本化迁移（V1–V25，含 7.1/7.1.1/7.1.2），全部 `success=1`、rank 1..29 连续、与磁盘迁移文件集合一致；核心菜单 4 条（实验室开放平台 / 设备与耗材 / AI 助手 / AI 能力平台）、角色授权（teacher 4、core 4、member 3）；种子账号 3（teacher/core/member 各 1，无额外 admin）、设备 8、耗材 8、知识库 1、文档 12（启用 12）、分段 32、AI 技能 3、模型 3。
8. **真实 HTTP 断言**：若依 `/login`（默认演示 `admin/admin123`，公开演示凭据）→ `/api/v1/auth/ruoyi-exchange` 换取 OpenLIMS 令牌（不落盘/不打印）；`/getRouters` 暴露 4 个 OpenLIMS 菜单；`/api/v1/equipment`=8；`/api/v1/equipment/consumables` 创建前 8；`/api/v1/ai/models` 显示 3 个模型且 DeepSeek 为 `apiKeyConfigured=true, isDefault=true, enabled=true`（只做脱敏投影，不调用模型）；`/api/v1/ai/skills`=3；`/api/v1/ai/knowledge-bases` docs=12；`POST /api/v1/admin/equipment/consumables` 传 `itemCode=""` 创建唯一 `TEST-ZERO-<runId>-<rand>` 耗材（qty=2, safetyStock=1, category=acceptance, location=acceptance-temp），断言返回自动编码 `CON-YYYYMMDD-XXXXXX`、DB 中 `lab_consumables` 恰 1 行且 `item_code` 匹配、`consumable_stock_logs` 恰 1 条 `INBOUND` 流水；创建后 API 列表 9 条且包含该编码；设备仍 8、账号仍 3。
9. **清理与保护**：只停自己启动的 PID（核对命令行+端口监听者，先温和停止再兜底 `taskkill /T /F` 自己进程树）；确认端口释放；默认 `DROP DATABASE <验收库>` 并确认消失；只读快照核对主库 Flyway（行数/最大 rank/最大安装时间）未变、主库中 `TEST-ZERO-%` 行数为 0、8080 仍监听、前后主库各表行数差为 0；确认共享日志无自己 PID。
10. **日志断言**：无 `ERROR`/`FATAL` 之外的致命异常堆栈/启动失败标记；对已知良性的若依 `TokenService` JWT 告警单独计数并放行（见下）。输出 `report.json`、`summary.txt`、`checks.tsv` 和全部 SQL/HTTP 摘要证据。

## 实测结果（2026-12-25 至 2026-12-27）

主环境 8080/3306 与 `openlims_course` 全程运行且未被停止/写入（脚本只要求 8080 在监听，不要求 5174 Vite）。清理前两次**连续**完整通过（第二次在同名库、同端口上再次从零重建），Fork 清理后再次通过：

| 运行目录（`.codex-run/acceptance/from-zero/`） | 结果       | 健康 UP             | Started 日志            | seed 就绪 | 总耗时 |
| ---------------------------------------------- | ---------- | ------------------- | ----------------------- | --------- | ------ |
| `run-20261225-165309`                          | PASS 45/45 | 45.6 s（17 次轮询） | 43.1 s（日志 39.483 s） | 46.7 s    | 89.0 s |
| `run-20261225-165458`                          | PASS 45/45 | 45.5 s（17 次轮询） | 43.0 s（日志 41.07 s）  | 46.5 s    | 83.4 s |
| `run-20261225-193322`（清理后）                | PASS 44/44 | 28.7 s（11 次轮询） | 27.4 s（日志 25.892 s） | 29.8 s    | 64.3 s |
| `run-20261227-000132`（中文目录整理后）        | PASS 44/44 | 32.1 s              | 30.2 s                  | 33.1 s    | —      |

自动生成耗材编码分别为 `CON-20261225-4BEA24`、`CON-20261225-B629A5`、`CON-20261225-21850E`；各轮均确认结束后无 18080 监听、无验收库残留、无临时 java 进程。清理后脚本同步移除已下线模块相关检查，共 44 项；导入 **3 份 SQL**（`数据库脚本/ry_20261117.sql` + 两份 20261225 升级脚本），空库冷启动 Started 日志本轮 **25.9 s**（首次清理前约 39–41 s；受机器负载影响），默认等待上限保持 90 s；在较慢机器上可传 `-StartupTimeoutSec 120`。

早期失败尝试（保留在证据目录，均已修复脚本，不是产品缺陷）：`run-20261225-164405`（验证码校验 SQL 在 `only_full_group_by` 下报错）、`run-20261225-164448`（启动成功，但报告的路径/类型问题导致脚本自身报错）、`run-20261225-164641`（从零启动成功，但脚本把交换令牌响应的真实外层结构假设成 `{code:200}`）、`run-20261225-164930`（OpenLIMS `/api/v1/**` 实际是裸 `{data:...}` 包装无 `code` 字段 + 日志中良性 `TokenService` ERROR 未分类）。修复后 165309/165458 连续 PASS。164641 目录内曾出现的临时令牌片段已在证据中脱敏为 `<REDACTED_TEMP_TOKEN>`（该令牌属已删除临时库的账号且不完整，主库不可用；脚本现已保证不再把原始登录/交换响应写入错误信息或证据）。

目录整理轮另有两项环境相关失败/修复记录：`run-20261226-235913` 为 **43 passed / 1 failed**，唯一失败是主环境 8080 无后端监听（`listening=False`）；启动主后端后 `run-20261227-000132` **44/44 PASS**，验收库已删除、18080 已释放、8080 保持监听、主库未改。另一次在 Windows PowerShell 5.1 下直接运行无 BOM 的中文脚本报 exit 2（jar 路径乱码），补 UTF-8 BOM 后解决，脚本断言逻辑未改。

## 发现与风险（未改生产代码）

- **无需 Redis**：`application.yml` 中的 Redis 配置未被本次新实例依赖；空库下实例健康启动、Flyway/种子完成、全部接口通过。若未来引入强制 Redis 依赖，此脚本会失败，应届时在部署文档中显式列为前置。
- **日志噪声（非致命）**：每次携带 OpenLIMS 访问令牌请求 `/api/v1/**`，若依的 JWT 过滤器也会解析同一 `Authorization` 头并记录一条 `ERROR c.r.f.web.service.TokenService - ... JWT signature does not match locally computed signature`（每轮 8 条），随后 OpenLIMS 鉴权成功、接口均 HTTP 200。脚本按已知签名单独计数（`knownBenignTokenServiceSignatureCount`），任何其他 ERROR/FATAL 仍判失败。建议后续在若依 JWT 过滤器中跳过 `/api/v1/**` 或降低该日志级别；本次未改生产代码。
- **主库 `sys.account.captchaEnabled` 由主验收流程并发控制**：本次核对窗口内读到过 `false`（16:58:11）与 `true`（17:00:02），说明主环境正在被其它验收流程操作。从零脚本的验证码 UPDATE 只作用于所选验收库，对主库仅做 SELECT 快照，不会写主库；主库该值仅作观察记录，不参与断言。
- **统一登录与菜单 SQL 是从零必需前置**：仅导入 `ry_20261117.sql` 不足以得到教师账号授权与 OpenLIMS 菜单；脚本已显式纳入 `数据库脚本/升级脚本/20261225_openlims_unified_login.sql`、`数据库脚本/升级脚本/20261225_openlims_ruoyi_menus.sql` 并校验原始文件未改动。部署到新环境时必须一并执行这两份升级脚本。
- 真实模型调用不在本脚本内（不产生 DeepSeek 费用）。它只验证 `/api/v1/ai/models` 显示 DeepSeek 已配置且默认启用；真实 3 次调用请用同目录 `real-ai-smoke.mjs`（Lead 维护，默认指向主环境 8080，需教师凭据与根私有配置；本脚本未调用、未修改它）。

## 证据目录

`.codex-run/acceptance/from-zero/`：

- `run-<timestamp>/report.json`：完整结构化结果（checks/steps/每步耗时/脱敏数据/日志事实/主库保护快照）；`summary.txt`：人读版；`checks.tsv`：逐条 PASS/FAIL；`logs/backend-console.*.log`：新实例日志；`logs/sql/*`：每条 SQL 的输出/错误摘要；`logs/checks-summary.txt`；`logback-console.xml`；`pid.txt`；`instance.json`；`upload/`。
- `negative-validation.txt`：非法库名/保留端口被拒绝的实测记录（均 exit 2、无运行目录/无副作用）。
- `final-environment-check.txt`：两次通过后的只读环境核对（仅主库存在、验收库已删、无 18080 监听、主库无 TEST-ZERO 行、主服务仍在）。

证据不含数据库密码、API Key、完整 JWT 或 OpenLIMS 访问令牌；API 模型投影刻意省略了掩码密钥等字段。脚本运行时会读取根私有配置的数据库凭据，仅用于本机 mysql 客户端与子 JVM。
