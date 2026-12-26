# 项目文档索引

> 第一次打开项目，建议按以下顺序阅读：**根目录 [README](../README.md) → 本文 → [模块导览与答辩分工](模块导览与答辩分工.md) → [课程设计运行与答辩指南](course-design-guide.md)**。

## 入口与答辩

- [模块导览与答辩分工](模块导览与答辩分工.md)：中文目录对应哪 6 个模块、每个模块的入口/关键文件/数据表/演示闭环/答辩问答。
- [课程设计运行与答辩指南](course-design-guide.md)：环境准备、从零启动、演示账号、评分点对照、全量验收步骤与结果。
- [若依迁移说明与验证记录](若依迁移说明/README.md)：架构迁移设计、统一登录桥接、权限映射、测试与验收证据索引。
- [用户使用指南](user-guide.md)：面向使用者的操作说明。

## 数据库、部署与验收

- [从零启动验收说明](../工程脚本/验收脚本/from-zero.README.md)：`from-zero.ps1` 的参数、断言、证据目录与已知日志噪声。
- [开发日志](../DEVLOG.md) / [历史开发日志归档](devlog-archive.md)：每次施工的内容、验证与遗留事项；**答辩前看最新条目即可**。
- [参与贡献](../CONTRIBUTING.md)、[安全策略](../SECURITY.md)。

## 业务模块规则与设计

### 任务与悬赏

- [任务模块需求](task-module-requirements.md) / [任务模块设计](task-module-design.md)
- [到期结算需求](task-settlement-requirements.md) / [到期结算设计](task-settlement-design.md)
- [悬赏任务需求](bounty-task-requirements.md) / [悬赏任务设计](bounty-task-design.md)

### 招新、积分、门户与展示

- [招新表单需求](recruitment-form-requirements.md) / [招新表单设计](recruitment-form-design.md)
- [积分关联需求](points-linkage-requirements.md) / [积分关联设计](points-linkage-design.md)
- [实验室看板扩展需求](lab-dashboard-expansion-requirements.md) / [实验室看板扩展设计](lab-dashboard-expansion-design.md)
- [导航、个人主页与任务设计](navigation-profile-task-design.md) / [对应需求](navigation-profile-task-requirements.md)
- [通知吉祥物设置](notification-mascot-settings.md)
- [界面刷新设计](ui-refresh-design.md)
- [开源适配说明](open-source-adaptation.md) / [开源验收说明](open-source-verification.md)

### 视觉与配置

- 设计规范：[设计规范/openlims/MASTER.md](../设计规范/openlims/MASTER.md) 及 `设计规范/openlims/pages/` 下的页面规范。
- 运行配置：[项目配置/openlims-private.example.yml](../项目配置/openlims-private.example.yml)（模板，真实配置被忽略）；外观和品牌配置也在 `项目配置/`。

## 说明

- 业务功能的最新运行方式与验收数字以根目录 [README](../README.md) 的“验证与验收”和 [DEVLOG](../DEVLOG.md) 最新条目为准。
- 已发布的 Flyway 迁移脚本属于历史记录，不随文档目录调整而改名或改内容；文档中的旧路径若出现在迁移注释中，以当前实际目录为准。
