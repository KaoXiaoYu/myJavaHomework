# 参与贡献

感谢你愿意改进 OpenLIMS。为了让变更容易审查、验证和回滚，请遵循下面的协作约定。

## 开始之前

1. 阅读 [`README.md`](README.md)、[`模块导览与答辩分工`](项目文档/模块导览与答辩分工.md)、[`DEVLOG.md`](DEVLOG.md) 和相关模块文档及 [使用指南](项目文档/user-guide.md)。
2. 对较大的功能先提交 Issue，说明用户场景、范围、数据变化和权限影响。
3. 不要自行扩展尚未实现的测验、写题或即时聊天业务；这类功能需要先确认产品与安全边界。
4. 安全漏洞不要提交公开 Issue，请阅读 [`SECURITY.md`](SECURITY.md)。

## 本地开发

```bash
# 仓库根：安装工具依赖，启动旧门户（公开页面与未迁移模块，端口 5173）
npm ci
npm run dev:portal
```

另开终端启动后端（JDK 21+ / Maven；默认 MySQL profile，私有配置见 README）：

```bash
mvn -f 后端服务/pom.xml -pl 启动入口 -am package -DskipTests
java -jar 后端服务/启动入口/target/ruoyi-admin.jar
```

若依管理端与业务页面在 `管理后台前端/`，可另开终端执行：

```bash
npm --prefix 管理后台前端 ci
npm run dev:admin       # 5174，路径 /ruoyi/
```

需要 Node.js 22.13+、npm 10+ 和 Java 21。不要给根脚本追加 `-- --host 127.0.0.1`（Windows 会错误转交友端口/项目根参数）；两个 Vite 已配置监听地址。详细步骤及演示账号见 [`README.md`](README.md#快速开始mysql-8-课程演示)；数据库初始化不要把真实密钥写入模板或 Git。

## 分支与提交

- 从最新的 `main` 创建短生命周期分支。
- 推荐分支名：`feat/简短主题`、`fix/简短主题`、`项目文档/简短主题`。
- 一个 Pull Request 聚焦一个问题，避免混入无关格式化或重构。
- 提交信息使用简洁的祈使描述，例如 `修复面试预约并发校验`。
- 不提交 `.env*`、真实业务数据、上传文件、访问令牌、数据库备份或生产日志。

## 代码规范

- 前端使用 ESLint 和 Prettier；不要手工绕过检查。
- 前端按模块修改 `管理后台前端/src/views/openlims/` 或 `门户网站前端/src/`；Vue 组件保持单一职责，页面级请求集中使用对应 `src/api/openlims/` 或 `src/services/` 中的客户端。
- 后端沿现有领域包组织 controller、service、repository、model 和 api，不跨层直接操作数据。
- 权限校验必须在后端完成；前端路由和按钮隐藏只用于交互体验。
- 富文本、外部链接和上传文件必须继续经过服务端白名单或内容校验。
- 已发布的 Flyway 文件不可修改；数据库结构变更必须新增迁移。

## 提交前验证

```bash
npm run check
npm run test:backend
```

`npm run check` 已含门户 ESLint、全仓库 Prettier、门户与管理端生产构建。涉及界面时沿用 `项目配置/appearance.json` 与 `设计规范/openlims/`；在真实前后端上检查 375/768/1024/1440 明暗截图、键盘焦点、44px 控件与减少动态，截图不进入 Git。涉及权限时至少覆盖允许与拒绝两条路径。真实 MySQL 验证、中文目录与并发/审计边界见 [课程指南](项目文档/course-design-guide.md)、[模块导览与答辩分工](项目文档/模块导览与答辩分工.md) 与 [迁移说明](项目文档/若依迁移说明/README.md)。

## 文档与开发日志

- 新增或改变用户可见行为时更新 `README.md` 或相应模块文档。
- 改变环境变量、部署步骤或数据目录时同步更新示例配置和部署手册。
- 每次完成任务后在 `DEVLOG.md` 记录完成内容、验证结果和明确待办。

## Pull Request 检查清单

- [ ] 变更范围清晰，没有夹带无关修改。
- [ ] 没有提交秘密、真实数据或生成产物。
- [ ] 根 `npm run check` 通过（门户 ESLint、Prettier、门户与管理端构建）。
- [ ] 根 `npm run test:backend` 通过，或说明未运行原因。
- [ ] 改动涉及中文目录/路径时同步更新脚本、配置、文档与 `.gitignore`，且未把私有配置/运行日志加入 Git。
- [ ] 新增行为有相应测试或明确的人工验证记录。
- [ ] 数据库变化使用新的 Flyway 迁移。
- [ ] README、模块文档与 DEVLOG 已同步。
