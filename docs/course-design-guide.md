# OpenLIMS 课程设计运行与答辩演示指南

> 本指南对应《企业级应用开发》课程设计改造（保留 OpenLIMS 全部原有实验室平台能力，新增 **实验室设备借用与维修管理 4 大模块** 与 **AI 智能体三件套：知识库 RAG + Skill SOP + Function Calling + 嵌入式业务融合**）。

## 1. 从零快速启动

### 前置环境

- **JDK 21**（例如 Microsoft OpenJDK 21 / Temurin 21）
- **Node.js 20+** 与 **npm**
- **大模型 API Key**（任选其一，或同时配置）：
  - DeepSeek：`DEEPSEEK_API_KEY`（默认接口 `https://api.deepseek.com/v1`，模型 `deepseek-chat`）
  - 通义千问 DashScope：`DASHSCOPE_API_KEY`（默认接口 `https://dashscope.aliyuncs.com/compatible-mode/v1`，对话模型 `qwen-plus`，向量模型 `text-embedding-v3`）

### 一键启动命令

```bash
# 1. 启动后端（本地默认使用 H2 零依赖启动，自动初始化演示账号、8台设备、8种耗材、12份知识库与3份技能）
cd backend
export DEEPSEEK_API_KEY="你的DeepSeek密钥"      # 可选，也可启动后在后台「AI 智能体 -> 模型配置」填写
export DASHSCOPE_API_KEY="你的通义千问密钥"     # 可选
./mvnw spring-boot:run

# 2. 新开终端启动前端（根目录）
npm ci
npm run dev -- --host 127.0.0.1
```

访问地址：`http://127.0.0.1:5173`

演示账号：

- 系统管理员（教师）：`teacher` / `OpenLIMS-Teacher-2026!`
- 系统管理员（核心学生）：`core` / `OpenLIMS-Core-2026!`
- 普通成员：`member` / `OpenLIMS-Member-2026!`

### 生产 / MySQL + pgvector 启动

- 建表 SQL 位于 `backend/src/main/resources/db/migration/V1__*.sql` 至 `V25__ai_agent_platform.sql`（其中设备与耗材为 `V24`，AI 平台为 `V25`）。
- 使用 Docker Compose 启动含 `pgvector` 向量库的环境：
  ```bash
  docker compose --profile ai-pgvector up -d
  ```

---

## 2. 新增核心功能与模块

### 业务系统（4 大模块 + 报表）

1. **设备台账**（`/equipment`）：资产编号、型号、类别、库位、状态（在库可借 / 借出中 / 维修中 / 已报废）、新增与报废、操作留痕。
2. **借用申请与审批**：`SUBMITTED -> APPROVED -> BORROWED -> RETURNED`（支持完好归还与异常归还自动转报修单），悲观锁防并发超借，普通成员仅看本人申请。
3. **维修工单**：`PENDING_REVIEW（待确认，智能体代建默认进入）-> OPEN -> IN_PROGRESS -> RESOLVED（支持领用耗材自动扣减库存）-> CLOSED`。
4. **耗材库存与出入库**：安全库存低库存预警、入库/出库/维修领用流水、悲观锁防负库存。
5. **统计报表**：状态分布、工单完成率、分类条形图、低库存预警及 CSV 导出。

### 智能体三件套（独立包 `cn.openlims.platform.ai`）

1. **知识库（RAG）**：预置 12 份实验室真实规程与手册（`backend/src/main/resources/kb-seed/*.md`），支持 `.md/.txt/.docx/.pdf` 上传即解析入库、语义分段、命中测试、**单文档启用/下线开关**，回答附带引用来源与原文片段。
2. **技能（Skill）**：`skills/` 目录下 3 份领域 SOP（`equipment-fault-triage.md`、`equipment-borrow-review.md`、`consumable-restock-audit.md`），运行时通过 `<available_skills>` + `activate_skill` 按需真实加载。
3. **工具（Function Calling）**：6 个真实读写业务库的业务工具（`query_equipment_status`、`get_equipment_detail`、`query_consumable_inventory`、`create_maintenance_ticket`、`create_borrow_request`、`query_my_equipment_requests`）+ `activate_skill`，全量写入审计日志并在「后台管理 -> AI 智能体 -> 调用监控看板」可查。
4. **业务页面深度融合**：嵌入式 `AiCopilotDrawer` 集成于设备/借用/维修/耗材页面，会话绑定 `(businessType, businessId)`，支持 SSE 流式打字机渲染、工具执行卡片、引用折叠面板与超时/未配置 Key 兜底降级。

---

## 3. 答辩现场 3 项抽验演示剧本

1. **抽验 ① 数据敏感性（新增/修改数据后回答立变）**
   - 在 `/equipment` 新增一台设备（或将某耗材库存调整为低于安全库存）；
   - 打开「AI 运维助手」提问“查询当前低库存耗材”或“查询刚新增的设备状态”，观察工具调用卡片返回最新数据库记录且回答同步变化。
2. **抽验 ② 真实写库（智能体建单落库可见）**
   - 在某台设备卡片上点击「问 AI」，输入：“这台设备开机报错且异响，请按故障初判 SOP 分析并帮我创建高优先级维修工单”；
   - 观察智能体依次调用 `activate_skill(equipment-fault-triage)`、`get_equipment_detail`、`create_maintenance_ticket`；
   - 切换到「维修工单」页签，立即看到带 `AI 代建` 标签、状态为 `待确认` 的新工单，管理员点击「确认受理」完成审批闭环。
3. **抽验 ③ 知识库有效性（下线文档后回答变差/拒答）**
   - 提问：“4S 锂电池最大充电倍率、充电上限和超过 48 小时的存储电压分别是多少？”——回答准确引用《锂聚合物电池（LiPo）充放电与防爆存储规范》并展示召回片段；
   - 进入「后台管理 -> AI 智能体 -> 知识库管理」，点击该文档右侧「临时下线」；
   - 在「命中测试」或对话中再次提问，确认该文档立即退出召回、系统提示未查到对应规程。
