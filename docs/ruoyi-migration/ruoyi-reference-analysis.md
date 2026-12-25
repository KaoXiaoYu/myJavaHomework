# RuoYi 参考项目与 OpenLIMS 接入分析

> 状态：收口稿（2026-12-25 13:07，Asia/Shanghai）。工作区正由 Lead 并行施工，凡标「当前已落地」均指 13:04 前后的文件快照，最终以 Lead 复跑为准。
> 范围：只读分析；本文件是唯一写入的业务文档。未修改参考项目、未修改业务代码、未提交 git。

## 0. 结论速览

1. **参考基线已切换**：以官方 **RuoYi-Vue 3.9.3**（`.upstream/RuoYi-Vue`，Spring Boot 4.1.2 / Java 17+ / MyBatis 4.1.0 / Druid 1.2.28）为主线；旧参考 `ruoyi-langchain4j`（Spring Boot 2.5.15 + AI 扩展 + Vue2 UI + Python 服务）只作 AI 扩展与历史对比，**其 ruoyi-ai\*、Python 服务、Vue2 ruoyi-ui 均不迁入**。
2. **目标形态是「混合架构」而非重写**：保留 OpenLIMS 现有 Vue3 前端、`/api/v1/**` 契约、`account`/refresh-token/JPA 业务域（`ruoyi-openlims` 模块，243 个 Java 文件、36 个控制器、48 个 JPA Repository、52 个实体、32 个测试）；RuoYi 核心（`ruoyi-common/framework/system/quartz/generator/admin`）用 MyBatis 承担系统管理/RBAC/代码生成/定时任务。**不建议**把 48 个 JPA Repository 机械改写成 MyBatis，也不建议把 37 个业务 View 重写进 RuoYi-Vue3 管理端。
3. **Redis 是官方 RuoYi 3.9.3 的启动级硬依赖，但已被单点收口**：`SysConfigServiceImpl.init()`（L35-39）与 `SysDictTypeServiceImpl.init()`（L38-42）在 `@PostConstruct` 里写 `RedisCache`，无 Redis 时会启动失败；其余 Redis 使用（登录会话、验证码、密码错误计数、重复提交、限流、在线用户、缓存监控）全部经 `RedisCache`。Lead 已把 `RedisCache` 改成 `openlims.cache.mode=memory|redis` 双模式（默认 memory），本地/单机可零 Redis 启动；多实例部署切 `redis` 并加 Redis 服务。**不推荐嵌入式 Redis**（理由见 §5.4）。
4. **认证必须走「双链共存」**：OpenLIMS 的 `/api/v1/auth/*`（HS256 无状态 JWT + `openlims_refresh_token` HttpOnly Cookie + `oauth2ResourceServer`）与 RuoYi 原生 `/login /captchaImage /getInfo /getRouters /logout`（HS512 + `login_tokens:{uuid}` 服务端会话 + 图形验证码 + `@PreAuthorize("@ss.hasPermi(...)")`）是两套机制。按路径拆两条 `SecurityFilterChain`，**不要**把 OpenLIMS token 交给 RuoYi 的 `JwtAuthenticationTokenFilter`，也不要让 Resource Server 去解析 RuoYi token。
5. **当前根目录尚未完成双链拆分**：`ruoyi-openlims/.../config/SecurityConfig.java` 仍是旧版（含自己的 `SecurityFilterChain`、`@EnableMethodSecurity`、`PasswordEncoder`、`UserDetailsService`、`AuthenticationManager`），与 `ruoyi-framework/.../config/SecurityConfig.java` 同时被扫描 → 存在 2 个 `SecurityFilterChain`（都无 `@Order`、都有 `anyRequest`）、2 个 `UserDetailsService`、2 个 `PasswordEncoder`、2 个 `AuthenticationManager`、2 个 `@RestControllerAdvice`。**这是 P0 必改项**，处理清单见 §5.2。
6. **MyBatis 与 JPA 可以共存于同一 Spring Boot 4.1.2 容器**：两者共用 RuoYi 的 `@Primary dynamicDataSource`（Druid）；`RuoYiApplication` 已加 `scanBasePackages={"com.ruoyi","cn.openlims.platform"}`、`@EntityScan`/`@EnableJpaRepositories("cn.openlims.platform")`、`@EnableScheduling`（L15-18），`@MapperScan("com.ruoyi.**.mapper")` 只在 `ApplicationConfig:16`。无表名冲突（OpenLIMS 67 张业务表无 `sys_/qrtz_/gen_` 前缀；RuoYi 为 20 张系统/生成表 + 11 张 `QRTZ_*`）。**但 RuoYi 启动缓存要求 `sys_config`/`sys_dict_data`/`sys_job`/`QRTZ_*` 表先存在**，且旧 32 个测试的 H2 配置与 RuoYi 启动 Bean 不兼容，须改造（§5.2.4、§5.5）。
7. **RuoYi-Vue3 3.9.3 管理端与 RuoYi-Vue 3.9.3 后端的原生认证接口是匹配的**（逐项见 §3.8），但它**不匹配** OpenLIMS 的 `/api/v1/auth/*`，且与业务 Vue3 SPA 是两个独立前端；若引入，应作为独立静态站点（`/prod-api` 反代去前缀）只服务系统管理，不复用其业务页面。
8. **工作量**（粗估，详见 §7）：P0 双链/Bean/无 Redis 启动 0.5–1 人日（RedisCache、H2、入口已做大半）；首个竖切片 + 契约回归 1–2 人日；身份桥接 2–3 人日；MySQL/Flyway/quartz 1–2 人日；测试改造 1–2 人日；业务全量 MyBatis 化 8–15 人日改写 + 5–10 人日回归（高风险，不建议首批）；接 RuoYi-Vue3 管理端跑通系统管理 1–2 人日。
9. **未实测声明**：本轮没有启动 Spring 上下文、没有连到可用的 MySQL（本机 3306 root 凭据未知），也没有跑新旧测试；`target-compile.log` 只证明 12:58 那次 `mvn -q -DskipTests compile` 无 ERROR。文内所有「运行期结论」均由源码推断并标注「待验证」。

---

## 1. 参考对象、工作区快照与证据口径

### 1.1 参考源

| 参考源 | 路径 | 用途 |
| --- | --- | --- |
| 旧参考（只读） | `E:\0A胡强期末答辩\ruoyi-langchain4j-master\ruoyi-langchain4j-master` | 旧版 RuoYi + AI 扩展；只作对比与 AI 能力参考，**不迁 AI 模块/旧 UI** |
| 官方后端（只读） | `.upstream/RuoYi-Vue`（git HEAD e7e1550，2026-12-11「若依 3.9.3」） | **主线基线**；根目录 `ruoyi-*` 为其副本（已被 Lead 做接入改造） |
| 官方前端（只读） | `.upstream/RuoYi-Vue3`（3.9.3） | 可选管理端；本轮只做认证接口匹配性静态核对 |
| OpenLIMS 旧后端（只读） | `backend/` | `ruoyi-openlims` 的来源（legacy 对照，保留） |
| OpenLIMS 前端 | `src/`（Vue3 + Vite） | 保留不动；契约见 `docs/ruoyi-migration/frontend-integration.md` |
| 构建探针（旧参考副本） | `.ruoyi-probe/` | 旧参考 JDK 21 构建实测，未污染参考目录 |

### 1.2 当前工作区快照（截至 13:04–13:06）

- 根 `pom.xml`：`com.ruoyi:ruoyi:3.9.3`，`<java.version>21</java.version>`（上游是 17，Lead 改为 21），modules：`ruoyi-admin, ruoyi-openlims, ruoyi-framework, ruoyi-system, ruoyi-quartz, ruoyi-generator, ruoyi-common`；`ruoyi-admin/pom.xml` 已依赖 `ruoyi-openlims`。
- `ruoyi-openlims/pom.xml`：parent 为根 pom；依赖 `spring-boot-starter-web`、`ruoyi-framework`、validation、security、oauth2-resource-server、data-jpa、actuator、h2(runtime)、mysql-connector-j(runtime)、`spring-boot-starter-flyway`、`flyway-mysql`、imageio-webp、owasp sanitizer、starter-test、spring-security-test。
- `ruoyi-admin/.../RuoYiApplication.java:15-18`（Lead 已改）：`@SpringBootApplication(scanBasePackages = { "com.ruoyi", "cn.openlims.platform" }, exclude = { DataSourceAutoConfiguration.class })`、`@EntityScan(basePackages = "cn.openlims.platform")`、`@EnableJpaRepositories(basePackages = "cn.openlims.platform")`、`@EnableScheduling`。旧 `cn.openlims.platform.OpenLIMSApplication` 已删除（`ruoyi-openlims` 与 `backend` 的 Java 文件差异仅此一项）。
- `ruoyi-admin/src/main/resources/`：`application.yml`（已改：`ruoyi.name=OpenLIMS`、`spring.profiles.active=${SPRING_PROFILES_ACTIVE:local}`、`spring.config.import: optional:classpath:openlims.yml`、`spring.data.redis`、`token.secret=${RUOYI_TOKEN_SECRET:abcdefghijklmnopqrstuvwxyz}`、`token.expireTime=30` 等）、`application-local.yml`（新建：H2 文件库 + Druid + Flyway `classpath:db/ruoyi-h2` + JPA `ddl-auto: update` + `ruoyi.captchaType: math`）、`application-druid.yml`（上游原样，仍是 MySQL `ry-vue` 示例，**生产前必须改**）、banner/logback/i18n/`mybatis/mybatis-config.xml`。
- `ruoyi-openlims/src/main/resources/`：`openlims.yml`（新建，被 ruoyi-admin 的 application.yml import；含存储目录、CORS、`openlims.security.jwt.*`、refresh-token TTL、bootstrap 初始账号、`management.health.redis.enabled: false`）、旧 `application.yml` 与 `application-prod.yml` 仍在（与 RuoYi 的 `application.yml` 同名，**须确认不再被加载**，否则配置来源二义）、`db/migration/` 28 个 OpenLIMS MySQL 迁移（V1–V25 及子版本）、`db/ruoyi-h2/V1__ruoyi_schema.sql`（64005 B）、`V2__quartz_schema.sql`（11985 B）。
- `sql/`：上游 `ry_20261117.sql`（62768 B）、`quartz.sql`（11985 B）；另 `sql/h2/ry_h2.sql`、`sql/h2/quartz_h2.sql`（Lead 13:00 生成）。
- `ruoyi-common/.../core/redis/RedisCache.java`：**Lead 已改为 memory/redis 双模式**（`openlims.cache.mode`，默认 `memory`；`@Autowired(required=false) RedisTemplate redisTemplate`；`ConcurrentHashMap` + 过期时间）。此文件已不同于 `.upstream`（`SecurityConfig.java`、`TokenService.java`、`JwtAuthenticationTokenFilter.java` 则仍与上游 hash 一致）。
- 构建状态：根 `target-compile.log`（12:58:10，`mvn -q -DskipTests compile`）仅 Maven/JDK 的 `sun.misc.Unsafe` 警告、无 ERROR；7 个模块 `target/classes` 均存在。该次编译早于 13:01 的配置改动，**当前状态需要 Lead 重跑**。

---

## 2. 旧参考项目 `ruoyi-langchain4j` 拆解（历史对比）

> 该参考为「RuoYi-Vue 2.x 时代（Spring Boot 2.5.15）+ AI 扩展」的二开版本；**不作为本次接入基线**。其可复用价值只在 AI 助手/知识库/Dify 的功能参考。

### 2.1 模块与依赖

| 模块 | 性质 | 结论 |
| --- | --- | --- |
| `ruoyi-common` / `ruoyi-framework` / `ruoyi-system` / `ruoyi-quartz` / `ruoyi-generator` / `ruoyi-admin` | 纯 RuoYi 核心（Spring Boot 2.5.15、Java 17、MyBatis + PageHelper、Druid、Redis、Flyway） | 架构可参考，但版本已被官方 3.9.3 全面取代；**不复制旧代码** |
| `ruoyi-ai/ruoyi-ai-core`、`ruoyi-ai-chat`、`ruoyi-ai-dify` | AI 扩展（模型、知识库、Agent、Chat、Dify；含 Lombok、protobuf、pgvector、AI 控制器） | **应剥离**；依赖 Lombok 1.18.24 与 protobuf 插件，在 JDK 21 下还会编译失败（§2.5） |
| `ruoyi-ui` | Vue 2.6.12 + Element UI 2.15.14 + Vue CLI 4（118 个 .vue；`src/utils/auth.js` 用 js-cookie 存 `Admin-Token`；`request.js` 带 `Bearer`、`code===401` 登出） | 不兼容现有 Vue3 前端；**不迁** |
| `doc-parser/`、`agentic/`、`sandbox/`（Docker python-sandbox）、`doc/`、`doc-site/`、`models/`、`skills/` | Python 文档解析（compose 端口 8143）、Agent 服务/沙箱（8142）、资料与模型资产 | 全部属于 AI 扩展侧；**剥离**（OpenLIMS 现有 AI 平台是独立业务，不走这些服务） |

依赖关系（旧参考 pom）：`ruoyi-admin → framework, quartz, generator, ai-core, ai-dify, ai-chat`；`ruoyi-framework → system → common`；`ruoyi-quartz/generator → common`；`ruoyi-ai-core → common, system, framework, ai-dify`；`ruoyi-ai-chat → common, system, framework, ai-core, ai-dify`；`ruoyi-ai-dify → common`。
旧参考 `docker-compose.yml`：redis、mysql:8.0.39、postgres(pgvector, 5432)、agentic-sandbox、ruoyi-admin:8080、ruoyi-ui:80、doc-parser、agentic、数据卷。

### 2.2 旧参考的启动硬依赖与 schema

- 需要 **MySQL 8 + Redis**；AI 扩展另需 PostgreSQL(pgvector) 与 Python 服务（doc-parser/agentic/sandbox）。全部由 compose 编排，在「仅 MySQL 8、无 Redis、无 Docker」的 Windows 本机不可直接启动。
- Flyway `ruoyi-admin/src/main/resources/db/migration/V1__init_database.sql`：**36 张表** = 11 张 `QRTZ_*` + 系统表（sys_dept/user/post/role/menu/user_role/role_menu/role_dept/user_post/oper_log/dict_type/dict_data/config/logininfor/job/job_log/notice）+ `gen_table`/`gen_table_column` + AI 6 表（model/knowledge_base/ai_agent/chat_message/dify_api/dify_session_mapping）。
- V1 种子含 **110 条 `sys_menu`**（4 个一级目录 + 17 个二级菜单 + 按钮 1000–1060 等）、2 个用户（admin / ry，BCrypt `$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2`，即默认 `admin123`）、2 个角色（admin/common）、85 条 `sys_role_menu`、13 条 dict_type、32 条 dict_data、9 条 sys_config、3 条 sys_job、10 条 sys_dept。
- 旧参考认证是 **AJ-Captcha**（`META-INF/services/com.anji.captcha.service.CaptchaCacheService`、`CaptchaRedisService.java`、`/captcha/get`、`/captcha/check`）——与官方 3.9.3 的 `math` 算术验证码 + `RedisCache` 不同，不能照搬旧文档。
- 旧参考 Redis 用途与官方 3.9.3 同类：`login_tokens` 会话（TokenService）、验证码、`sys_config`/`sys_dict` 缓存、限流、重复提交、密码错误计数、在线用户、缓存监控。

### 2.3 旧参考 JDK 21 构建探针（`.ruoyi-probe`，真实执行）

- 环境：无 JDK 17；JDK 21 = `C:\Users\www\.jdks\ms-21.0.11`，另有 JDK 23/24/8；Maven 3.9.11。探针是旧参考副本（根 pom 仅探针内 pin lombok 1.18.38，参考源目录未动）。
- 直接 `mvn -pl ruoyi-common,ruoyi-system,ruoyi-framework,ruoyi-quartz,ruoyi-generator -am -DskipTests compile`（JDK 21）：**5 个核心模块 BUILD SUCCESS**；`ruoyi-ai-dify` 编译失败：`Fatal error compiling: java.lang.NoSuchFieldError: Class com.sun.tools.javac.tree.JCTree$JCImport does not have member field 'com.sun.tools.javac.tree.JCTree qualid'`（Boot 2.5.15 管理的 Lombok 1.18.24 不兼容 JDK 21；只有 `ruoyi-ai-core/chat/dify` 用 Lombok）。
- probe 内把 Lombok pin 到 1.18.38 后：core 5 模块 + `ruoyi-ai-dify` SUCCESS；`ruoyi-ai-core` 失败于 protobuf 插件：`Could not make proto path relative: E:\0A???\myJavaHomework\.ruoyi-probe\ruoyi-ai\ruoyi-ai-core\src\main\proto\agent_flow_service.proto: No such file or directory`（中文/非 ASCII 路径 + 复制未带 proto）；`ruoyi-ai-chat`、`ruoyi-admin` 被跳过。日志：`.ruoyi-probe/build-jdk21.log`、`.ruoyi-probe/build-jdk21-lombok138.log`。
- 未启动旧参考：本机 MySQL 8.0 在 3306，但 root 连接报 `ERROR 1045 (28000): Access denied for user 'root'@'localhost'`（无凭据）；Docker/Redis 未安装。JDK 24 未跑。
- 教训：① 旧 SB 2.5.15 **不要**继续用于新工程（JDK 21 下 AI 模块已证不兼容；官方 3.9.3 已是 Boot 4.1.2）；② PowerShell 下 `mvn -Dmaven.test.skip=true` 会被 `.cmd` 拆参数（`Unknown lifecycle phase ".test.skip=true"`），参数含点号要加引号，或只用 `-DskipTests`；③ 含非 ASCII 路径会坑 protoc 等原生工具。

---

## 3. 官方 RuoYi-Vue 3.9.3 架构（主线）

路径均相对 `.upstream/RuoYi-Vue/`，根目录副本同源（Lead 已改的除外）。

### 3.1 模块与依赖

| 模块 | Java 数 | 职责 | 接入结论 |
| --- | ---: | --- | --- |
| `ruoyi-common` | 110 | 通用工具/常量/注解（`@Anonymous`、`@RateLimiter`、`@RepeatSubmit`、`@DataSource`）、`core.domain`（`SysUser`、`SysRole`、`SysMenu`、`LoginUser`、`AjaxResult`）、`core.redis.RedisCache`、异常 | 保留；唯一改动是 `RedisCache` 增加 memory 模式（Lead 已做） |
| `ruoyi-framework` | 45 | `SecurityConfig`、`JwtAuthenticationTokenFilter`、`TokenService`、`SysLoginService`、`SysPasswordService`、`SysRegisterService`、`UserDetailsServiceImpl`、`DruidConfig`、`RedisConfig`、`MyBatisConfig`、`ResourcesConfig`、`GlobalExceptionHandler`、`ApplicationConfig`（`@MapperScan`） | 保留；**改 `SecurityConfig` 的 Bean/链**（§5.2） |
| `ruoyi-system` | 56 | `sys_user/role/menu/dept/post/dict/config/notice/logininfor/operlog` 的 Service + Mapper + XML | 保留；启动缓存依赖 Redis 与 `sys_config`/`sys_dict_data` 表 |
| `ruoyi-quartz` | 18 | `sys_job`/`sys_job_log` 与 `QRTZ_*` 调度 | 保留，但引入它必须建 `QRTZ_*` 表并跑 `quartz.sql`；首批可先不启用具体任务 |
| `ruoyi-generator` | 13 | 代码生成（`gen_table`/`gen_table_column`） | 保留，P1 可不使用 |
| `ruoyi-admin` | 24 | 启动类 `com.ruoyi.RuoYiApplication`、`web/controller/{common,monitor,system,tool}`（20 个控制器）、`application*.yml` | 保留为**唯一启动入口与配置入口** |
| `ruoyi-openlims`（新增，非上游） | 243 | 从 `backend` 复制的 OpenLIMS 业务：36 控制器、48 JPA Repository、52 实体、旧 `account` 认证/refresh、28 个 Flyway 脚本、32 测试 | 业务全部留在这里；**旧 `config/SecurityConfig.java` 必须拆分** |

依赖图（当前根 pom/Lead 调整后）：

```
ruoyi-admin ──► ruoyi-framework ──► ruoyi-system ──► ruoyi-common
     │              │
     │              ├──► ruoyi-openlims ──► ruoyi-framework (Security/Redis 类型) + Spring Data JPA/Flyway/Security OAuth2
     │              ├──► ruoyi-quartz ──► ruoyi-common
     │              └──► ruoyi-generator ──► ruoyi-common
     └──────────────┴──► (admin 还依赖 quartz、generator、openlims)
```

> 旧参考的 `ruoyi-ai*` 在官方 3.9.3 中**不存在**；AI 相关功能留在 OpenLIMS 自己的 `ai` 包（`AdminAiPlatformView` 等仍由 OpenLIMS 控制器提供），不要引入旧 AI 模块。

### 3.2 技术栈与版本

- Spring Boot **4.1.2**（Spring Framework 7 / Spring Security 7 / Jakarta EE 命名空间 `jakarta.servlet.*`）、Java 17 基线（根 pom 被 Lead 设为 **21**）、Maven 多模块。
- 持久层：MyBatis（`mybatis-spring-boot-starter 4.1.0`）+ PageHelper 4.1.1 + Druid 1.2.28（`druid-spring-boot-4-starter`）；**官方 3.9.3 不带 Flyway**（`spring-boot-starter-flyway`/`flyway-mysql` 是 `ruoyi-openlims/pom.xml` 引入的）。
- 缓存/会话：`spring-boot-starter-data-redis`（Lettuce）由 `ruoyi-common/pom.xml` 引入；`RedisConfig` 用 FastJson2 序列化。
- 其他：jjwt 0.13.0、fastjson2 2.0.66、kaptcha 2.3.3（math/char 验证码）、springdoc 3.2.0、POI 6.0.0、Velocity 2.4.1、OSHI 7.7.3、yauaa 8.3.0、commons-io 2.22.0。
- 官方 RuoYi-Vue3 管理端：Vue3 + Vite + Element Plus 2.14.4 + axios 1.21.1（`.upstream/RuoYi-Vue3/package.json`，version 3.9.3）。

### 3.3 启动硬依赖清单

| 依赖 | 何时需要 | 证据 | 无它时 |
| --- | --- | --- | --- |
| MySQL / 可用的 JDBC 库 | 始终（`SysConfigServiceImpl` 等查库） | `DruidConfig.masterDataSource`；`ruoyi-admin/src/main/resources/application-druid.yml` | H2 可替代（Lead 的 `application-local.yml`）；生产必须 MySQL 8 |
| `sys_*`/`gen_*` 表（20 张）+ 种子 | 启动即需要 `sys_config`、`sys_dict_data`、`sys_job` | §3.4 的 `@PostConstruct`；`ry_20261117.sql` | 启动失败（表不存在）；只建表不灌种子则验证码开关等取不到默认值 |
| `QRTZ_*` 表（11 张） | `ruoyi-quartz` 的 `SysJobServiceImpl.init()`（`@PostConstruct` L37）与调度器 | `sql/quartz.sql`；`ruoyi-admin` 依赖 quartz | 启动失败/调度异常（待实测确认具体异常） |
| Redis | 原生登录会话、验证码、密码错误计数、限流、重复提交、缓存监控；以及启动缓存 | §3.4 | 原版启动失败；Lead 的 memory 模式可解除（§5.4） |
| 上传目录 | `/profile/**` 静态映射与文件接口 | `ResourcesConfig.addResourceHandlers` L30-34；`openlims.yml` 的 storage 目录 | 启动不失败，上传/访问失败 |

### 3.4 Redis 用途精确清单（官方 3.9.3）

统一入口：`com.ruoyi.common.core.redis.RedisCache`（`@Component`，内部 `RedisTemplate`；常量在 `ruoyi-common/.../constant/CacheConstants.java`：`login_tokens:`、`captcha_codes:`、`sys_config:`、`sys_dict:`、`repeat_submit:`、`rate_limit:`、`pwd_err_cnt:`）。

| 用途 | Key / TTL | 代码位置（upstream 行号） | 无 Redis 时影响 |
| --- | --- | --- | --- |
| 原生登录会话 | `login_tokens:{uuid}`；30 分钟滑动（`token.expireTime`），剩余 ≤20 分钟自动续期 | `TokenService.java` L67-97（L79 get）、L104-109（L109 del）、L153-159（L159 set）、L252 key、L264-272 keys/get | 原生 `/login`、`/getInfo`、`/getRouters` 全部 401；OpenLIMS JWT 不受影响 |
| 图形验证码 | `captcha_codes:{uuid}`；`Constants.CAPTCHA_EXPIRATION` 分钟 | `ruoyi-admin/.../common/CaptchaController.java` L58、L78（写）；`SysLoginService.java` L110-125（L115-122 读/删）；`SysRegisterService.java` L105-107 | 无法登录/注册（验证码校验失败） |
| 启动参数缓存 | `sys_config:{key}`；无 TTL | `SysConfigServiceImpl.java` L29-30 字段、L35-39 `@PostConstruct init()`、L172-180 `loadingConfigCache()`（写）、L184-188 clear | **启动失败**（`RedisConnectionFailureException`） |
| 启动字典缓存 | `sys_dict:{dictType}`；无 TTL | `SysDictTypeServiceImpl.java` L38-42 `@PostConstruct init()`、L138-147 `loadingDictCache()`；`DictUtils.java` L33 set、L44 get、L195 delete、L203-204 clear；`SysDictDataServiceImpl.java` L92/109/127 刷新 | **启动失败** |
| 密码错误锁定 | `pwd_err_cnt:{username}`；`user.password.lockTime` 分钟 | `SysPasswordService.java` L41 key、L50 get、L65 set、L81 hasKey、L83 delete | 原生登录密码校验异常（走 RedisCache） |
| 重复提交 | `repeat_submit:{url}{submitKey}`；`@RepeatSubmit.interval()` ms | `SameUrlDataInterceptor.java` L37、L66、L68、L83（拦截器挂在 `/**`，`ResourcesConfig.java:46-49`；但上游控制器**零处** `@RepeatSubmit`，实际不触发） | 无（除非新增注解） |
| 限流 | `rate_limit:{key}` Lua 脚本 | `RateLimiterAspect.java` L13、L33、L38、L59；`RedisConfig.limitScript()`（上游控制器**零处** `@RateLimiter`，不触发） | 无（除非新增注解） |
| 在线用户 | 扫描 `login_tokens:*`、逐个 get、强退删除 | `ruoyi-admin/.../monitor/SysUserOnlineController.java` L45、L49、L80 | 该管理接口不可用 |
| 缓存监控 | 直接 `RedisTemplate`：`connection.info()`/`info("commandstats")`/`dbSize()`/`keys()`/`get`/`delete` | `ruoyi-admin/.../monitor/CacheController.java` L13、L35、L53-55、L84、L92、L101-102、L110、L118-119 | 该接口不可用（**不经 RedisCache，memory 模式须禁用/改造**） |
| 原生 token 查询辅助 | `login_tokens:*` | `TokenService.java` L264-272 | — |

**结论**：内存化只需替换 `RedisCache` 一个 bean（Lead 已做），剩下 `CacheController` 的裸 `RedisTemplate` 是唯一漏点；`RateLimiterAspect`/`SameUrlDataInterceptor` 因为无注解暂不触发，未来若使用需保证走 `RedisCache` 或在 memory 模式下降级。

### 3.5 数据库 schema 与 Flyway

- 官方 3.9.3 **不自带 Flyway**，只有手工 SQL：`sql/ry_20261117.sql`（20 条 `drop table if exists` + 20 张 `create table` + 249 条 `insert into`，无 `use`；sys 18 张 + gen 2 张）与 `sql/quartz.sql`（11 张 `QRTZ_*`，11 条 drop）。
- 种子默认值（`sql/ry_20261117.sql`）：`sys.account.captchaEnabled=true`、`sys.account.registerUser=false`、`sys.account.initPasswordModify=1`、`sys.account.passwordValidateDays=0`、`sys.account.chrtype=0`；管理员 `admin`（user_id=1，BCrypt `$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2`，即 RuoYi 默认密码 `admin123`）、`ry`（id=2）。
- **不能把官方 SQL 原样当 Flyway 迁移**：里面带 `drop table if exists`（会在已有库上删数据）且脚本无版本/幂等保护。推荐做法：拆成 `V26__ruoyi_system_schema.sql`（去 drop，改 `create table if not exists`，附种子用 `insert ignore`/`on duplicate key update` 或拆 `V27__ruoyi_seed.sql`）与 `V28__quartz_schema.sql`，放 `ruoyi-openlims/src/main/resources/db/migration/`，仅在 MySQL profile 的 Flyway 里执行。
- 本地/H2 已由 Lead 建好 `db/ruoyi-h2/V1__ruoyi_schema.sql`、`V2__quartz_schema.sql` 并配 `spring.flyway.locations=classpath:db/ruoyi-h2`；注意 OpenLIMS 的 28 个 MySQL 迁移与 H2 这套是**两套 locations**，不要混在同一 Flyway 历史里（方言/校验和不同）。
- OpenLIMS 原迁移约定：`db/migration` 的 MySQL 脚本已应用（V11/V12 已上线）**禁改**；本地 H2 测试原本 `flyway.enabled=false` + `ddl-auto=create-drop`。新增 RuoYi 表建议走 V26+，不要动旧 V1–V25。

### 3.6 原生认证流程（RuoYi 3.9.3）

```
GET  /captchaImage  (permitAll)
  CaptchaController: configService.selectCaptchaEnabled() → 生成 math/char 码
  → redisCache.setCacheObject("captcha_codes:"+uuid, code, CAPTCHA_EXPIRATION, MINUTES) (L58,L78)
  → AjaxResult{code:200, captchaEnabled, uuid, img(base64)}
POST /login  {username,password,code,uuid}   (permitAll)
  SysLoginController.login (L56-65) → SysLoginService.login
    validateCaptcha (L66, L110-125; 用 memcache 读、删 captcha_codes key；受 sys.account.captchaEnabled 控制)
    loginPreCheck (L68)
    authenticationManager.authenticate (L76) → DaoAuthenticationProvider
      → UserDetailsServiceImpl.loadUserByUsername (L38-59)
          → SysPasswordService.validate（pwd_err_cnt Redis 计数/锁定）
          → createLoginUser: new LoginUser(userId, deptId, user, permissionService.getMenuPermission(user)) (L62-64)
    recordLoginInfo → tokenService.createToken(loginUser) (L99)
       JWT HS512，claims = login_user_key(uuid)+username（无 exp；密钥 = SHA-512(token.secret)，TokenService L183-205）
       LoginUser 存 login_tokens:{uuid}，TTL 30min (L119-129, L159)
  → AjaxResult{code:200, token}
后续请求（原生链）:
  JwtAuthenticationTokenFilter (L24-43) → TokenService.getLoginUser(request)
    读 Authorization（去 "Bearer "）→ 解析 JWT → 从 RedisCache 取 LoginUser → 剩余 ≤20min 续期
    → UsernamePasswordAuthenticationToken(loginUser,null,authorities) 放入 SecurityContext
  SecurityConfig 路径规则 + @EnableMethodSecurity(prePostEnabled, securedEnabled)
    → @PreAuthorize("@ss.hasPermi('system:user:list')") / @Anonymous（PermitAllUrlProperties 收集）
GET  /getInfo   → {user, roles, permissions, pwdChrtype, isDefaultModifyPwd, isPasswordExpired} (SysLoginController L72-94)
GET  /getRouters→ menuService.selectMenuTreeByUserId → buildMenus → AjaxResult.success(data) (L101-107)
POST /logout    → LogoutSuccessHandlerImpl → tokenService.delLoginUser → 删 login_tokens key
POST /unlockscreen → SysIndexController L43-44（Vue3 锁屏用）
```

安全配置：`SecurityConfig`（`ruoyi-framework/.../config/SecurityConfig.java`）L27 `@EnableMethodSecurity(prePostEnabled = true, securedEnabled = true)`；L90 CSRF disabled；L96 `AuthenticationEntryPointImpl`；L98 STATELESS；L101 收集 `@Anonymous`；L103 放行 `/login,/register,/captchaImage`；L105 GET 静态资源与 `/profile/**`；L106 swagger/druid；L108 `anyRequest().authenticated()`；L111 `/logout`；L113 JWT 过滤器；L115-116 CorsFilter；L123-127 `BCryptPasswordEncoder()`（默认强度 10）。`AuthenticationEntryPointImpl` L27-33 返回 `AjaxResult.error(401, ...)` JSON（RuoYi 前端按 body `code` 判断，不是 HTTP 401 语义）。

### 3.7 权限模型

- 表：`sys_user`、`sys_role`、`sys_menu`、`sys_user_role`、`sys_role_menu`（另有 `sys_role_dept`、`sys_user_post`、`sys_post`、`sys_dept` 支撑数据权限/岗位/部门）。
- 角色：`sys_role.role_key`（如 `admin`、`common`）；用户角色集合经 `PermissionService.getRolePermission`；菜单/按钮权限串经 `sys_menu.perms`（`@ss.hasPermi('system:user:list')`，Bean 名 `ss`）；超管 `admin` 通常拥有 `*:*:*`。
- `@Anonymous` 注解 + `PermitAllUrlProperties` 在 `SecurityConfig` L101 动态放行。
- 迁移含义：RuoYi 的菜单/按钮权限与 OpenLIMS 的 `Role` 枚举/`Permission` 枚举**不是一套**。OpenLIMS 继续用自己的 `ROLE_*`/权限串（由 `JwtAuthenticationConverter` 每请求查 `account` 生成）；RuoYi 原生端用 `sys_role`/`sys_menu`。可约定 `openlims:<Permission>` 作为 RuoYi 权限串，但不要强行合并枚举。

### 3.8 RuoYi-Vue3 3.9.3 管理端 与 RuoYi-Vue 3.9.3 后端：认证接口/默认值匹配性

**结论：官方同版本前后端原生认证是配套的、可直接对接**（静态核对，未实际起两端联调）；但**不能直接对接 OpenLIMS 的 `/api/v1/auth/*`**。

| 环节 | RuoYi-Vue3 3.9.3 前端 | RuoYi-Vue 3.9.3 后端 | 匹配 |
| --- | --- | --- | --- |
| 登录 | `src/api/login.js:5-17` POST `/login`，body `{username,password,code,uuid}`；`login.vue:123` `userStore.login`，`user.js:30-31` `setToken(res.token)`（存 JS Cookie `Admin-Token`，`src/utils/auth.js`） | `SysLoginController.java:56-65` `@PostMapping("/login")`，返回 `AjaxResult{code,msg,token}` | ✅ |
| 验证码 | `getCodeImg()` GET `/captchaImage`（`login.js:60-70`）；`login.vue:143-148` 读 `res.captchaEnabled`、`res.img`（拼 `data:image/gif;base64,`）、`res.uuid`；`captchaEnabled` 缺省 true | `CaptchaController`（`ruoyi-admin/.../common/CaptchaController.java`，`/captchaImage`）返回 `AjaxResult{captchaEnabled,uuid,img}`；`sys.account.captchaEnabled=true`（种子） | ✅（`img` 是 base64，前端拼 gif 前缀；`captchaType=math` 由 `ruoyi.captchaType` 配置） |
| 用户信息/路由 | `getInfo()` GET `/getInfo`（`login.js:31-38`）；`getRouters()` GET `/getRouters`（`src/api/menu.js:4-6`）；`user.js:43-53` 读 `res.roles/res.permissions`，为空回落 `['ROLE_DEFAULT']`；`permission.js` 白名单 `['/login','/register']` | `SysLoginController.java:72-94` `/getInfo` 与 L101-107 `/getRouters` | ✅ |
| 退出/锁屏 | `logout()` POST `/logout`（`login.js:51-58`）；`unlockScreen(password)` POST `/unlockscreen`（`login.js:43-49`，`views/lock.vue:84`） | `/logout` → `SecurityConfig` L111 `LogoutSuccessHandlerImpl`；`/unlockscreen` → `SysIndexController.java:43-44 @PostMapping("/unlockscreen")` | ✅（锁屏接口在 `SysIndexController`，不在 `SysLoginController`） |
| Token 携带 | `request.js:30-31` `config.headers['Authorization'] = 'Bearer ' + getToken()`（`isToken:false` 的登录/验证码不带）；`request.js:77-84` 以 body `code===401` 判断登录失效 | `TokenService.getToken` L240-245 读 `Authorization` 去 `Bearer`；`AuthenticationEntryPointImpl` 返回 body `code=401`（HTTP 200 风格） | ✅ |
| 基址 | `.env.development` `VITE_APP_BASE_API='/dev-api'`，`vite.config.js:5,48-53` 代理到 `http://localhost:8080` 并去掉 `/dev-api`；生产 `/prod-api`；开发服务器端口 80（`vite.config.js:45`） | 后端 `server.port=8080`、`context-path=/` | ✅ 需反代剥离 `/dev-api` 或 `/prod-api`：**RuoYi 后端没有 `/prod-api` 前缀** |
| 默认账号/开关 | — | `admin` / `admin123`（种子哈希）；验证码 `true`、注册 `false`、初始密码提醒 `1`、密码有效期 `0`、`chrtype=0` | ✅ 与前端默认行为一致（首次登录有验证码、无注册入口、提醒改初始密码） |

**对 OpenLIMS 的含义**：
- RuoYi-Vue3 的 API 全是 `/login,/getInfo,/getRouters,/captchaImage,/logout,/system/**...`（无 `/api/v1`），与 OpenLIMS SPA 的 `/api/v1/**` 不重叠；因此可以让 RuoYi-Vue3 管理端走 RuoYi 原生链，OpenLIMS SPA 走 OpenLIMS 链，**同一后端两份前端**并存。部署时把 RuoYi-Vue3 构建产物放到独立路径（如 `/admin-ui/`），并把 `/prod-api/*` 反代到后端根路径（去前缀）；CORS/cookie 与业务 SPA 分开配置（RuoYi-Vue3 的 token 在 JS Cookie `Admin-Token`，OpenLIMS 的 refresh token 在 HttpOnly Cookie，二者不冲突）。
- 若只用 OpenLIMS Vue3 + 后端，则**不需要**创建 `/getInfo`、`/getRouters` 的兼容实现，也**不需要**让 OpenLIMS 前端适配 RuoYi 登录；直接保留 `/api/v1/auth/*` 即可。二者同时存在时是「各登录各的」，P1 不做 SSO。
- 风险点：① RuoYi-Vue3 登录默认要验证码（`captchaEnabled=true`），需 RedisCache（memory 模式可用）与 `/captchaImage` 正常；② 默认 `admin123` 仅本地演示，任何非本机环境必须改密码与 `RUOYI_TOKEN_SECRET`；③ 生产 `/prod-api` 反代未配置时前端会打到 404；④ RuoYi-Vue3 与后端版本须同为 3.9.3（上游同 commit 系列），跨版本字段可能漂移。
- 未验证：未启动 RuoYi-Vue3、未真实走 `/captchaImage → /login → /getInfo → /getRouters`。

### 3.9 异常响应与 CORS（两套风格，必须按链隔离）

- RuoYi：`ruoyi-framework/.../web/exception/GlobalExceptionHandler.java` L28 `@RestControllerAdvice`（无 `@Order`、无 `basePackages`），L36 `AccessDeniedException` → `AjaxResult.error(403,...)`；L141 `MethodArgumentNotValidException` 返回 `{code,msg}` 风格；其余 `ServiceException`/`DataAccessException`/`RuntimeException`/`Exception` 都返回 HTTP 200 的 `AjaxResult`。`AuthenticationEntryPointImpl`：body `{code:401}`。
- OpenLIMS：`ruoyi-openlims/.../common/error/GlobalExceptionHandler.java` L13-33 `@RestControllerAdvice`（无 Order、无 basePackages）；`ApiException` → `ResponseEntity.status(exception.getStatus()).body(new ErrorResponse(message,fields,timestamp))`；`MethodArgumentNotValidException` → 400 `{message:"请检查提交内容", fields, timestamp}`。前端 `ApiError` 依赖真实 HTTP 状态与 `fields`。**两者同存时，异常类型重叠的处理器谁先被选中不确定**；必须处理（§5.2.2）。
- OpenLIMS `WebConfig`：`addCorsMappings("/api/v1/**")`（allowedOriginPatterns 来自配置、allowedMethods、allowedHeaders `*`、`allowCredentials(true)`、maxAge 3600），`SecurityConfig` 用 `.cors(cors -> {})`。RuoYi `ResourcesConfig.corsFilter()`：`allowedOriginPattern("*")`、headers/methods `*`、maxAge 1800、映射 `/**`，**没有 `allowCredentials(true)`**，作为安全过滤器只在 RuoYi 链内生效。→ 双链隔离后两者各管各的；不隔离时 RuoYi 的通配 CORS 会与 OpenLIMS 带凭据的 CORS 冲突或丢失 `Access-Control-Allow-Credentials`。
- 安全响应头：RuoYi `SecurityConfig` L92-94 禁用 cacheControl、`frameOptions sameOrigin`（若 OpenLIMS 之前没有此设置，`/api/v1` 响应头会变化，需前端/代理确认无影响）。
- CSRF：两边都 disabled（STATELESS + Bearer）；OpenLIMS refresh 依赖 `SameSite=Lax` + HttpOnly Cookie，保持现状即可。

---

## 4. OpenLIMS 现状与冲突点对照

| 维度 | OpenLIMS（旧 `backend` / `ruoyi-openlims` 现态） | RuoYi 3.9.3 | 共存风险 |
| --- | --- | --- | --- |
| 登录入口 | `/api/v1/auth/login`（无验证码，body `{username,password,rememberMe}`） | `/login`（body `{username,password,code,uuid}`，默认要验证码） | 路径不重叠，可并存；**不要**让 OpenLIMS 前端调原生 `/login` |
| 身份源 | `account` 表（UUID、email 作 username、BCrypt `$2a$12$`、`role` 枚举） | `sys_user`（bigint、`user_name`、BCrypt `$2a$10$`、`sys_role` 多对多） | 两套账号；P1 并行，P2 桥接（§5.3） |
| Token | HS256 无状态 JWT，`iss=openlims-api`，`sub=account uuid`，15 分钟；claims 带 authorities | HS512，仅 `login_user_key`，无 exp；状态在 RedisCache `login_tokens:{uuid}`，30 分钟滑动 | 不可互认：RuoYi `TokenService` 用不同密钥解析 OpenLIMS token 会异常（其 `getLoginUser` 捕获并返回 null，但会刷错误日志）；Resource Server 会拒绝 RuoYi token |
| 刷新/登出 | refresh token 48B 随机串，SHA-256 存 `refresh_tokens` 表，12h/30d 轮换；Cookie `openlims_refresh_token`（HttpOnly；`Path=/api/v1/auth`；SameSite=Lax；remember 才设 Max-Age） | 无 refresh；TTL 续期/滑动；`/logout` 删 Redis key | 保留现有 refresh 机制；RuoYi 原生无 refresh 是预期差异 |
| 认证方式 | `oauth2ResourceServer().jwt()` + 自定义 `JwtAuthenticationConverter`（每请求查 `account` 且 enabled） | `JwtAuthenticationTokenFilter` + `TokenService` + `UsernamePasswordAuthenticationToken(LoginUser)` | 两条链各用各的过滤器；见 §5.2.1 |
| 方法级权限 | `@EnableMethodSecurity` + `@PreAuthorize`（如 `hasRole('TEACHER')` / 权限枚举） | `@EnableMethodSecurity(prePostEnabled, securedEnabled)` + `@PreAuthorize("@ss.hasPermi('...')")` + `@Anonymous` | 保留 RuoYi 的 `@EnableMethodSecurity` 一处即可；OpenLIMS 的角色/权限仍由 JWT converter 生成的 authorities 决定；**OpenLIMS 控制器不要改用 `@ss.hasPermi`** |
| 响应包络 | `{data, meta:{apiVersion:"v1", generatedAt}}`；错误 `{message, fields, timestamp}` + 真实 HTTP 状态（401 不返回 200） | `AjaxResult{code,msg,data}`；错误多为 HTTP 200 + body code | `/api/v1/**` 必须继续 OpenLIMS 风格；原生 `/login` 等保持 RuoYi 风格；异常处理器按包隔离 |
| CORS | `WebConfig` `/api/v1/**` allowCredentials=true | `CorsFilter` `/**` 通配、无 credentials | 必须按链隔离 |
| 控制器扫描 | `cn.openlims.platform`（36 个） | `com.ruoyi.web.controller`（20 个） | 共存无路径冲突（RuoYi 原生为 `/system/**`、`/monitor/**`、`/tool/**`、`/common/**`、`/login` 等；OpenLIMS 全部 `/api/v1/**`；`/captchaImage` 仅 RuoYi） |
| 异常 | OpenLIMS `GlobalExceptionHandler` 无 Order/scope | RuoYi `GlobalExceptionHandler` 无 Order/scope | 见 §5.2.2 |
| 数据源 | 旧 `spring.datasource.*` Hikari/H2；`ruoyi-openlims` 的旧 `application.yml` | Druid `dynamicDataSource`（`@Primary`）+ `spring.datasource.druid.master.*` | 已由 `application-local.yml` 切到 Druid；旧 yml 需清理/改名，避免同名 `application.yml` 抢加载 |
| 数据库迁移 | Flyway `db/migration` V1–V25（MySQL）；测试 H2 `create-drop` | 无 Flyway，手工 `sql/ry_*.sql`、`sql/quartz.sql` | 需把 RuoYi schema 纳入 Flyway（V26+）或一次性导入；H2 用 Lead 的 `db/ruoyi-h2` |
| 业务持久层 | Spring Data JPA（48 Repository、52 实体） | MyBatis Mapper XML（`com.ruoyi.**.mapper`） | 共用 DataSource；事务混合需验证（§5.5） |
| 定时任务 | 旧 `@EnableScheduling` + OpenLIMS 结算调度（`openlims.task.settlement.*`） | Quartz（`sys_job` + `QRTZ_*`） | `@EnableScheduling` 已加到 `RuoYiApplication`；两套调度可并存，避免同任务重复触发 |

### 4.1 当前根目录的具体 Bean 冲突（静态确认）

| Bean/配置 | OpenLIMS 侧（`ruoyi-openlims/.../config/SecurityConfig.java`） | RuoYi 侧 | 现状/后果 |
| --- | --- | --- | --- |
| `SecurityFilterChain` | `securityFilterChain` L43-57：无 `@Order`、无 `securityMatcher`、`anyRequest().authenticated()` | `filterChain` L85-118：无 `@Order`、无 matcher、`anyRequest().authenticated()` | 两条都匹配所有请求，只有排序靠前的一条生效（同 Order 时不确定）→ 原生 `/login` 或 `/api/v1/**` 必有一边全 401/异常 |
| `@EnableMethodSecurity` | `SecurityConfig` L40 | `SecurityConfig` L27 | 重复启用；建议只留 RuoYi 的 |
| `PasswordEncoder` | `passwordEncoder()` = `new BCryptPasswordEncoder(12)` L59-62 | `bCryptPasswordEncoder()` = `new BCryptPasswordEncoder()`（强度 10）L123-127 | 类型 `PasswordEncoder` 有 2 个 bean → `AuthenticationConfiguration` 初始化 `ProviderManager` 时 `NoUniqueBeanDefinitionException`（RuoYi 的 `authenticationManager` bean 创建失败） |
| `UserDetailsService` | lambda bean L64-78 | `UserDetailsServiceImpl`（`@Service` L23） | 2 个 bean → 同上；RuoYi `UserDetailsServiceImpl` 返回 `LoginUser`，OpenLIMS lambda 返回 `User`，**不能合并实现** |
| `AuthenticationManager` | `authenticationManager`（`ProviderManager`）L80-85 | `authenticationManager(AuthenticationConfiguration)` L64-68 | 2 个同类型 bean；`AuthService` 构造参数按名/按类型注入会撞 RuoYi 的（其 principal 是 `LoginUser`，且用户源是 `sys_user`）→ OpenLIMS 登录可能变成查 `sys_user` 或启动报歧义 |
| `GlobalExceptionHandler` | 无 scope/order | 无 scope/order | 异常处理器优先级不确定；OpenLIMS 的 401/400/fields 契约可能被 RuoYi 的 HTTP 200 `AjaxResult` 覆盖 |
| `CorsFilter` | 无（靠 `http.cors` + `WebConfig`） | `corsFilter` bean 挂 RuoYi 链 | 拆链后互不干扰；不拆则冲突 |
| `JwtEncoder/JwtDecoder/SecretKey/JwtAuthenticationConverter` | 4 个 bean | 无同类型（RuoYi 用 jjwt 自己签） | 无冲突，保留 |

---

## 5. 接入 `ruoyi-openlims` 的最小改动清单

> 以「OpenLIMS Vue3 前端零改动、`/api/v1/**` 全保真、RuoYi 原生链可用（供未来 ruoyi-ui）、本地无 Redis 可启动」为验收目标。标 **已落地** 的是 13:04 快照中 Lead 已完成的；标 **TODO** 的是 P0 剩余项。

### 5.1 已落地（Lead，截至 13:04）

| # | 文件 | 改动 | 判断 |
| --- | --- | --- | --- |
| A1 | 根 `pom.xml` | 加 `ruoyi-openlims` 模块；`java.version` 17→**21**；新增 openlims 依赖由子模块管 | 已完成；JDK 21 固定（§6.3） |
| A2 | `ruoyi-admin/pom.xml` | 依赖 `ruoyi-openlims` | 已完成 |
| A3 | `ruoyi-admin/.../RuoYiApplication.java` | `scanBasePackages={"com.ruoyi","cn.openlims.platform"}`、`@EntityScan`/`@EnableJpaRepositories("cn.openlims.platform")`、`@EnableScheduling`；删除 `OpenLIMSApplication` | 已完成（仍建议核对是否还需 `@EnableJpaRepositories` 的 `entityManagerFactoryRef` 等，当前单 DataSource 默认即可） |
| A4 | `ruoyi-admin/src/main/resources/application.yml` | `ruoyi.name=OpenLIMS`、`spring.config.import: optional:classpath:openlims.yml`、`spring.profiles.active=${SPRING_PROFILES_ACTIVE:local}`、`spring.data.redis`、token 配置等 | 已完成；`application-druid.yml` 仍是 MySQL `ry-vue` 示例，**生产 profile 必须处理** |
| A5 | `ruoyi-admin/src/main/resources/application-local.yml`（新） | H2 文件库（`MODE=MySQL;DATABASE_TO_LOWER=TRUE;AUTO_SERVER=TRUE`）经 Druid master；Flyway `classpath:db/ruoyi-h2`；JPA `ddl-auto: update`；`ruoyi.captchaType: math` | 已完成；依赖 `db/ruoyi-h2` 的 V1/V2 + `sql/h2` |
| A6 | `ruoyi-openlims/src/main/resources/openlims.yml`（新） | 搬入 storage、cors、jwt、refresh-token、bootstrap；`management.health.redis.enabled: false`；multipart 20MB/80MB | 已完成；旧 `application.yml`/`application-prod.yml` 仍在，**建议删除或改名 `legacy-*.yml`**，避免与 `ruoyi-admin` 同名配置抢 classpath |
| A7 | `ruoyi-common/.../core/redis/RedisCache.java` | `openlims.cache.mode` 双模式（默认 memory）+ 过期条目；保留 redis 分支 | 已完成（代码层）；**需实测无 Redis 启动**、并处理 `CacheController` 裸 RedisTemplate |
| A8 | `ruoyi-openlims/src/main/resources/db/ruoyi-h2/V1__ruoyi_schema.sql`、`V2__quartz_schema.sql`；`sql/h2/*` | RuoYi 20 表 + 11 张 QRTZ 的 H2 版 | 已完成；内容为 64KB/12KB，是否含完整种子（admin/sys_config/sys_dict/sys_job）需启动验证 |
| A9 | `target-compile.log` | `mvn -q -DskipTests compile` 12:58 无 ERROR，7 模块 `target/classes` | 通过（早于 13:01 改动，需重跑确认） |

### 5.2 P0 必改（否则双链/启动不成立）

#### 5.2.1 认证拆双链（核心）

修改 `ruoyi-openlims/.../config/SecurityConfig.java`（建议改名 `OpenlimsApiSecurityConfig`，或新文件，保留旧类删除）：

```java
@Configuration
public class OpenlimsApiSecurityConfig {
    @Bean
    @Order(1) // 必须比 RuoYi 链先匹配；RuoYi 的 filterChain 保持默认最低优先级
    SecurityFilterChain openlimsApiSecurityFilterChain(HttpSecurity http,
                                                       JwtAuthenticationConverter converter) throws Exception {
        return http
            .securityMatcher("/api/v1/**", "/actuator/health", "/actuator/info") // 只接管业务 API 与健康检查
            .csrf(csrf -> csrf.disable())
            .cors(cors -> {}) // 使用 WebConfig 的 /api/v1/** CORS（allowCredentials=true）
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/api/v1/public/**", "/api/v1/auth/login", "/api/v1/auth/register",
                                 "/api/v1/auth/refresh", "/api/v1/auth/logout",
                                 "/actuator/health", "/actuator/info").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/discussions", "/api/v1/discussions/**").permitAll()
                .requestMatchers("/api/v1/admin/**").hasAnyRole("TEACHER", "CORE_STUDENT")
                .anyRequest().authenticated())
            .oauth2ResourceServer(rs -> rs.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
            .build();
    }
}
```

- **删除** OpenLIMS 类上的 `@EnableMethodSecurity`（RuoYi `SecurityConfig:27` 已启用，覆盖二者）；**删除** `PasswordEncoder`、`UserDetailsService`、`AuthenticationManager` 三个 `@Bean`（见 5.2.2）；保留 `SecretKey`、`JwtEncoder`、`JwtDecoder`、`JwtAuthenticationConverter`。
- RuoYi `SecurityConfig`：`filterChain` 不加 `securityMatcher`（或加 `@Order(2)` 亦可），它只处理不在 `/api/v1/**`、`/actuator/health|info` 的请求；`/login`、`/captchaImage`、`/getInfo`、`/getRouters`、`/system/**`、`/monitor/**`、`/tool/**`、`/common/**` 都落在这里。`/actuator/health|info` 必须放进 OpenLIMS 链的 matcher 并 permitAll（RuoYi 默认没有 actuator 白名单；`openlims.yml` 只暴露 health,info）。
- **双链共存注意点**（源码结论，未起容器实测）：
  1. Spring Security 7 用 `FilterChainProxy` 按 `@Order` 选**第一个匹配**的 `SecurityFilterChain`。未拆前两条链都无 matcher/无 Order，必然一条吞掉全部请求；`@Order(1)` + `securityMatcher` 是确定性的关键。Lead 改 `SecurityConfig` 时不要给 RuoYi 链也加 `@Order(1)`。
  2. 不要跨链复用 token：OpenLIMS 链的 `oauth2ResourceServer` 用 HS256 `NimbusJwtDecoder`，拿 RuoYi 的 HS512 token 会验签失败；RuoYi 的 `JwtAuthenticationTokenFilter` 解析 OpenLIMS token 会抛异常（`TokenService.getLoginUser` 捕获后返回 null，但每次请求会刷错误日志）。拆链后二者互不进入对方过滤器，天然规避。
  3. 两条链都 `STATELESS`；`SecurityContextHolder` 按请求独立，不需要也不应该共享 session。RuoYi 的 `LoginUser` 会话在 RedisCache（或内存），OpenLIMS 的在 JWT + `refresh_tokens` 表。**不要**把 RuoYi 的 `TokenService` 改造成支持 HS256 OpenLIMS token，也不要给 OpenLIMS 加 `JwtAuthenticationTokenFilter`。
  4. `CorsFilter` bean 通过 RuoYi 链的 `addFilterBefore` 只作用于 RuoYi 链；OpenLIMS 链用 `.cors(cors -> {})` + `WebConfig`。不要在两链都加 CORS filter，否则 CORS 头重复/凭据头丢失。
  5. 双链的错误风格不同是预期：`/api/v1/**` 保持 oauth2 的 401/403（plus OpenLIMS `GlobalExceptionHandler` 的 `{message,fields,timestamp}`）；RuoYi 原生链保持 `AuthenticationEntryPointImpl` 的 body `{code:401}` + `AjaxResult`。**不要让 RuoYi 的 `AuthenticationEntryPointImpl` 接管 `/api/v1/**`**。
  6. 方法安全：`@PreAuthorize` 在 OpenLIMS 控制器/服务上继续生效（authorities 来自 JWT converter：`ROLE_TEACHER` 等 + OpenLIMS 权限枚举）；RuoYi 的 `@ss.hasPermi` 只用于 `com.ruoyi` 控制器，不要混用 `@ss`（它查 `sys_menu`）。
  7. `JwtAuthenticationConverter` 每请求查 `account` 并过滤 `enabled`；RuoYi 原生链禁用用户在 `UserDetailsServiceImpl`/`SysPasswordService` 处理；两套状态字段（`account.enabled` vs `sys_user.status/del_flag`）桥接前要分别维护。
  8. 待验证：`@Order(1)` + `securityMatcher` + `.cors()` 在 Spring Security 7 的 CORS 预检（`OPTIONS /api/v1/**`）路径是否按预期放行；启动后需用 `curl -i -X OPTIONS` 实测；当前**未实测**。
- **拆分后的行为**：OpenLIMS Vue3 前端保持 0 改动；RuoYi-Vue3 管理端（若启用）走原生链 `/login`，与 OpenLIMS 互不干扰；两者账号在 P1 各自独立。

#### 5.2.2 消除 Bean 歧义（具体到文件）

1. **`PasswordEncoder`**：删除 OpenLIMS `SecurityConfig.passwordEncoder()`（L59-62）；把 RuoYi `SecurityConfig.bCryptPasswordEncoder()`（L123-127）改为 `return new BCryptPasswordEncoder(12);`（保留 RuoYi 原强度 10 也能校验现存 `$2a$12$` 哈希；改成 12 只是让**新**哈希延续 OpenLIMS 成本策略，一行）。全容器只留 1 个 `PasswordEncoder`/`BCryptPasswordEncoder` bean。
2. **`UserDetailsService`**：删除 OpenLIMS `SecurityConfig.userDetailsService(AccountRepository)` 这个 `@Bean`（L64-78），改成私有方法（如 `private UserDetailsService openlimsUserDetails(AccountRepository accounts)`）或合并到新配置类；RuoYi `UserDetailsServiceImpl`（`@Service`）保持唯一。**不要把 OpenLIMS 的 lambda 改成 `@Primary`**——RuoYi `/login` 需 `authentication.getPrincipal()` 为 `LoginUser`（`SysLoginService.login` 末尾强转），且要用 `sys_user`/`sys_password` 校验。
3. **`AuthenticationManager`**：删除 OpenLIMS `authenticationManager(...)` bean（L80-85）；在 `OpenlimsAuthConfig`（或上述配置类）注册：

```java
@Bean("openlimsAuthenticationManager")
AuthenticationManager openlimsAuthenticationManager(AccountRepository accounts, PasswordEncoder passwordEncoder) {
    UserDetailsService users = username -> { /* 原 L66-77 的 account → User 逻辑 */ };
    DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
    provider.setPasswordEncoder(passwordEncoder); // 唯一 bean = RuoYi 的 bCryptPasswordEncoder
    return new ProviderManager(provider);
}
```

   `AuthService` 构造函数参数改为 `@Qualifier("openlimsAuthenticationManager") AuthenticationManager authenticationManager`（**必须加**；只改名不加 Qualifier 时 Spring 可能按参数名 `authenticationManager` 命中 RuoYi 的 bean，导致 OpenLIMS 登录去查 `sys_user`，或注入歧义）。`AuthService.login` L74-76 只用 `authenticate` 做密码校验、随后用 `AccountRepository` 重查账号（L81-83），所以 OpenLIMS 的 manager 返回 `User` 即可；不需要改 `AuthService` 的其余逻辑。
4. **`@EnableMethodSecurity`**：删 OpenLIMS 类上的（L40），保留 RuoYi `SecurityConfig:27`。
5. **保留**：`SecretKey`、`NimbusJwtEncoder`、`NimbusJwtDecoder`、`JwtAuthenticationConverter`（无冲突；不要让 `JwtAuthenticationConverter` 变成全局 `AuthenticationConverter` 以外的角色）。
6. **检查**：全仓 grep `AuthenticationManager`、`PasswordEncoder`、`UserDetailsService`、`SecurityFilterChain` 的其它注入点（`AuthService`、OpenLIMS 测试里的 `@MockitoBean` 等），确认只有 1 个 `PasswordEncoder`、1 个 RuoYi `UserDetailsService`、2 个 `AuthenticationManager`（其中 OpenLIMS 的用 `@Qualifier`）和 2 条链。

#### 5.2.3 异常处理、CORS 与健康检查

- `ruoyi-openlims/.../common/error/GlobalExceptionHandler.java`：类注解改为 `@RestControllerAdvice(basePackages = "cn.openlims.platform")` 并加 `@Order(Ordered.HIGHEST_PRECEDENCE)`；补 `@ExceptionHandler(AccessDeniedException.class)` → `ResponseEntity.status(403).body(new ErrorResponse("没有权限", Map.of(), Instant.now()))`（否则方法级 403 可能落入 RuoYi 的 HTTP 200 `code=403` 甚至 500）；可再补 `@ExceptionHandler(Exception.class)` → 500 `ErrorResponse` 兜底（避免意外异常被 RuoYi 的 `AjaxResult` 处理器劫持；注意不要把 `AccessDeniedException`/`AuthenticationException` 吞成 500）。RuoYi 的 `GlobalExceptionHandler` 保持不动（服务 `com.ruoyi` 控制器）。
- CORS：见 5.2.1；不额外改 `WebConfig`。若 RuoYi-Vue3 管理端与业务前端不同源，RuoYi 原生链的 CORS 当前 `allowedOriginPattern("*")` 且无 credentials；RuoYi-Vue3 用 `Authorization` 头（不依赖 cookie 跨域），一般够用；生产建议在反代同源部署。
- 健康检查：`openlims.yml` 有 `management.health.redis.enabled: false`；`/actuator/health`、`/actuator/info` 放进 OpenLIMS 链并 permitAll。其余 actuator 未暴露。
- 上传：RuoYi `ResourcesConfig` 把 `/profile/**` 映射到 `ruoyi.profile`（`./data/ruoyi-upload`）；OpenLIMS 的存储目录在 `openlims.storage.*`，且前端可能用 `/api/v1/**` 取文件。需保持 OpenLIMS 文件 URL 可达（不要只依赖 `/profile/**`），并在切生产时核对 `RUOYI_PROFILE_PATH` 与数据卷。前端契约见 `frontend-integration.md` 的静态资源/上传映射节。

#### 5.2.4 测试配置（32 个旧测试的风险，未实测）

`ruoyi-openlims/src/test/resources/application.yml` 仍是旧版：`spring.datasource.url=jdbc:h2:mem:openlims-test`、`spring.jpa.hibernate.ddl-auto=create-drop`、`spring.flyway.enabled=false`；而新主配置已改为 Druid `spring.datasource.druid.master.*`。同时 `SysConfigServiceImpl`/`SysDictTypeServiceImpl`/`SysJobServiceImpl` 的 `@PostConstruct` 会查询 `sys_config`/`sys_dict_data`/`sys_job`/`QRTZ_*`。⇒ 测试上下文即便能配上 datasource，也会因为表不存在而启动失败；且 `ruoyi-openlims/src/test/resources/application.yml` 与 `ruoyi-admin/src/main/resources/application.yml` 同名，classpath 加载谁不确定。**建议**（按优先级）：
1. 把旧 `ruoyi-openlims/src/test/resources/application.yml` 改名为 `application-test.yml` 并显式 `@ActiveProfiles("test")`（或合并到唯一的 test 配置）；测试 profile 里配 Druid H2 master（同 `application-local.yml`）、`openlims.cache.mode: memory`、`task.settlement.enabled: false`、`openlims.security.*`。
2. 给测试上下文建 RuoYi 表：`spring.flyway.enabled=true` + `locations=classpath:db/ruoyi-h2`（V1/V2，确保含 `sys_config`/`sys_dict_data`/`sys_job` 种子）——或改用 `spring.sql.init` 灌 `sql/h2/*.sql`；OpenLIMS 实体继续 `ddl-auto: create-drop`（H2 没有旧 V1–V25 迁移，保持原路径）。
3. 若不想让每个 OpenLIMS 测试都加载 RuoYi 缓存 Bean：用 `@MockitoBean` 替换 `SysConfigServiceImpl`/`SysDictTypeServiceImpl`/`SysJobServiceImpl` 太重；更干净是加测试 profile 的 Flyway；或给这些 init 加 `@ConditionalOnProperty` 开关（改动 RuoYi 源码，不优先）。
4. 在 `mvn test` 通过前，不应把 `target-compile` 当作回归通过。

#### 5.2.5 MySQL 8 生产 profile 与 RuoYi schema

- `application-druid.yml`（上游示例）：`spring.datasource.druid.master.url: jdbc:mysql://localhost:3306/ry-vue?...`、`username: root`、`password: password` —— **不能直接用于 OpenLIMS**。新建 `application-prod.yml`（或 `application-mysql.yml`），把 `spring.datasource.druid.master.*` 指向 OpenLIMS 库（例如 `${OPENLIMS_DATABASE_URL:jdbc:mysql://localhost:3306/openlims?...}`，用户/密码走环境变量），driver `com.mysql.cj.jdbc.Driver`，保留 `spring.datasource.druid.*` 连接池与 wall/stat 配置；`spring.flyway.enabled=true`、`locations=classpath:db/migration`；`spring.jpa.hibernate.ddl-auto=validate`（保持 OpenLIMS 生产约定）；`openlims.cache.mode=${OPENLIMS_CACHE_MODE:memory}`（单机默认；多实例 `redis` + `REDIS_HOST/PORT`）。`mysql-connector-j` 已在 `ruoyi-openlims/pom.xml`（runtime）。
- RuoYi schema：推荐 V26+（§3.5）进入 OpenLIMS Flyway；本地 H2 走 `db/ruoyi-h2`，MySQL 走 `db/migration`，不要混 location。兜底：在全新库手动依次执行 `sql/ry_20261117.sql`、`sql/quartz.sql`（脚本不含 `use`，需先 `USE openlims`；含 `drop table`，仅适合全新库/无数据时）；执行后 `sys_config` 等种子才存在。**未在真实 MySQL 验证**：本机 3306 root 无可用凭据（`ERROR 1045 (28000): Access denied for user 'root'@'localhost'`），本机也无 Redis/Docker。
- 原 OpenLIMS 生产配置 `openlims.security.*`、存储目录、bootstrap 等已由 `openlims.yml` 承载；确保 `OPENLIMS_BOOTSTRAP_ENABLED` 在生产关闭或改密码；`OPENLIMS_JWT_SECRET`/`OPENLIMS_SECURE_COOKIE`/`RUOYI_TOKEN_SECRET` 走密钥管理；`ruoyi.profile` 指向持久卷。

### 5.3 认证兼容策略：保留 / 兼容 / 不兼容

- **保留（0 改动）**：`/api/v1/auth/*` 全部端点与路径；`Authorization: Bearer` HS256 JWT（15min）；refresh token Cookie 名/路径/属性（`openlims_refresh_token`、`Path=/api/v1/auth`、HttpOnly、SameSite=Lax、remember 决定 Max-Age）；`{data,meta}` 成功包络与 `{message,fields,timestamp}` 错误包络（HTTP 状态真实）；`/api/v1/public/**` 与 GET `/api/v1/discussions/**` 匿名；`/actuator/health|info`；`openlims.security.jwt.*`、`openlims.security.refresh-token.*`、`openlims.cors.allowed-origins`。→ 前端 `src/services/authApi.js` 的登录/刷新/恢复会话/登出/改密全部不变；`frontend-integration.md` 的「路径 1」即此方案。
- **兼容层（可选，P2）**：若未来希望 OpenLIMS Vue3 用户也能进 RuoYi-Vue3 管理端（单点登录），再加 `/api/v1/auth/ruoyi-exchange` 或统一身份桥；P1 不做。不要把 RuoYi 原生 `token` 写进 `openlims_refresh_token` Cookie，也不要把 OpenLIMS JWT 发给 RuoYi 原生接口。
- **不兼容（明确不做）**：让 OpenLIMS 前端改调 `/login`（要加验证码 `code/uuid`、放弃 refresh Cookie、改 `Admin-Token` JS Cookie、改 401 处理）；让 RuoYi-Vue3 改调 `/api/v1/auth/login`（其 `request.js` 按 `{code,msg,token}`/`code===401` 判断，且 `permission.js` 依赖 `getInfo/getRouters` 形状）；两者混用 token。
- **身份统一（P2 建议）**：P1 并行两套账号即可（OpenLIMS 的 `account` + RuoYi 种子 `admin`/`ry`）；P2 增加桥接表 `openlims_user_link(account_id uuid PK, user_id bigint UNIQUE)`（或 `account.ruoyi_user_id`）：OpenLIMS `register` 时在同一 `@Transactional` 里创建 `sys_user`（`user_name=username`（邮箱规则）、`nick_name=displayName`、`password` 复用同一 BCrypt 哈希、`status=0`、`del_flag=0`）+ 按角色写 `sys_user_role`；角色/禁用/改密双写；存量回填一次性任务（BCrypt 哈希两边通用）。RuoYi 的 `role_key` 映射建议：`teacher→TEACHER`、`core_student→CORE_STUDENT`、`member→MEMBER`、`visitor→VISITOR`，`admin` 系统超管映射 `TEACHER`；`sys_menu` 权限串独立维护（`openlims:<Permission>` 可选约定）。P3 才考虑以 `sys_user` 为唯一身份（需改 `AuthService`、`JwtAuthenticationConverter`、`BootstrapDataConfig` 等，成本高）。

### 5.4 Redis 降级/替换方案对比与推荐

| 方案 | 做法 | 优点 | 缺点/风险 | 建议 |
| --- | --- | --- | --- | --- |
| **A. 内存 `RedisCache`（Lead 已实现）** | `openlims.cache.mode=memory`（默认）；`RedisCache` 用 `ConcurrentHashMap`+TTL 实现全部方法；RedisTemplate 仅在 redis 模式用 | 零外部依赖、零新进程、Windows 友好；启动缓存/验证码/原生登录/密码计数全可用 | 单进程内会话：重启丢 RuoYi 原生登录态（OpenLIMS 无状态 JWT+refresh 不受影响）；多实例不共享；`CacheController` 裸 RedisTemplate 不可用；未做过期清理线程（惰性过期即可，内存随登录量增长） | **本地/单机默认采用**；生产多实例切 redis |
| B. 外部 Redis（Redis for Windows / Memurai / WSL / compose） | 装 Redis 兼容服务；`openlims.cache.mode=redis`、`spring.data.redis.host/port` | 官方原生行为、支持在线用户/缓存监控/多实例共享 | 需要安装或额外进程；WSL/compose 与「无 Docker」冲突；Windows 原生 Redis 版本旧/需维护 | 生产多实例、需要在线用户/缓存监控时采用；文档里写明 `redis:7-alpine`（若未来有 compose） |
| C. 嵌入式 Redis（`it.ozimov:embedded-redis` / `com.github.codemonstur:embedded-redis`） | 应用启动时拉起捆绑的 `redis-server` 进程 | 对代码透明（走真 Redis） | 上游 2018 年后停更；二进制主要面向 Linux/macOS，Windows 兼容/杀毒/端口冲突风险；会 spawn 外部进程、日志与生命周期不受控（触碰项目「后台进程日志有界、临时实例统一管理」约定）；新 Redis 特性与 Lettuce/JDK21 兼容需实测 | **不推荐**；不如 A 或 B |
| D. 删除/绕过启动缓存 | 让 `SysConfigServiceImpl`/`SysDictTypeServiceImpl` 跳过 init | 不改 RedisCache | 要改 RuoYi 源码多处、丢失配置/字典缓存；仍解决不了原生登录/验证码；不划算 | 不采用 |

**当前 memory 模式收尾项**：① `CacheController` 加 `@ConditionalOnProperty(name="openlims.cache.mode", havingValue="redis")`（或直接不注册）避免 memory 下调用裸 RedisTemplate 报错；② `RateLimiterAspect` 同条件/降级（上游 0 处 `@RateLimiter`，暂不触发）；③ `SameUrlDataInterceptor` 走 RedisCache，memory 可用；④ 实测无 Redis 启动（Lettuce 是懒连接，`RedisTemplate` bean 创建不应连网；但 `RedisConnectionFactory` 健康检查要确认被 `management.health.redis.enabled=false` 关掉）；⑤ 内存模式重启/清理策略在文档注明；⑥ 多实例/水平扩展必须 `redis`。
**附带影响**：内存模式下 RuoYi 原生 token 在重启后失效（用户需重新登录）；OpenLIMS 的 refresh token 在 MySQL，不受影响。

### 5.5 MyBatis 与 JPA 共存细节（结论 + 待验证）

1. **单 DataSource**：RuoYi `DruidConfig` 的 `@Primary dynamicDataSource`（`DynamicDataSource extends AbstractRoutingDataSource`，默认 master）是唯一主 DataSource；`RuoYiApplication` exclude `DataSourceAutoConfiguration`，由 Druid 提供。JPA（Hibernate）、MyBatis `SqlSessionFactory`、Flyway 都拿它；`@DataSource` 切从库只影响 MyBatis 切面（JPA 会走默认 master，若将来用从库需注意）。
2. **扫描边界**（已落地）：`@SpringBootApplication(scanBasePackages={"com.ruoyi","cn.openlims.platform"})`；`@EntityScan("cn.openlims.platform")`、`@EnableJpaRepositories("cn.openlims.platform")`；`@MapperScan("com.ruoyi.**.mapper")`（`ApplicationConfig:16`，只扫 RuoYi Mapper，不会把 JPA 接口当 Mapper）；MyBatis `typeAliasesPackage: com.ruoyi.**.domain`、`mapperLocations: classpath*:mapper/**/*Mapper.xml`。`@EnableScheduling` 已加在 `RuoYiApplication`（OpenLIMS 结算调度与 Quartz 都能起；注意两套调度别重复注册同一任务）。
3. **表与命名**：OpenLIMS 67 张表/实体表名无 `sys_/qrtz_/gen_` 前缀（已核对旧 V1–V25）；RuoYi 20+11 张表无重叠。JPA 实体只扫 `cn.openlims.platform`，MyBatis 域对象在 `com.ruoyi.**.domain` → 无同名类/别名冲突。`PageHelper` 只拦截 MyBatis；JPA 分页仍用 `Pageable`。
4. **事务**：Boot 的 JPA 自动配置提供 `JpaTransactionManager`（名为 `transactionManager`），RuoYi 的 `@Transactional`（MyBatis）默认加入它；`JpaTransactionManager` 通常能自动探测 EMF 的 DataSource 并允许同一事务内混用 JDBC（MyBatis 通过 `DataSourceUtils` 取连接）。**待验证**：写一条集成测试，在同一个 `@Transactional` 服务里同时做 `sys_user` MyBatis 写入与 OpenLIMS JPA 写入，断言回滚一致；若失败，显式 `JpaTransactionManager.setDataSource(dataSource)` 或分离事务管理器（`@Transactional("jpaTransactionManager")` / `@Transactional("transactionManager")`，不要依赖默认）。首批竖切片尽量不跨 ORM 写同一事务。
5. **启动顺序/表**：Flyway 在 JPA EMF 与 `SysConfigServiceImpl` 初始化之前执行（Boot 自动配置顺序一般如此）；H2 local 的 `db/ruoyi-h2` 由 Flyway 建 RuoYi 表，OpenLIMS 表由 JPA `ddl-auto: update` 建。MySQL 生产则 OpenLIMS 表走 `db/migration` V1–V25、RuoYi 走 V26+，JPA `validate`。**待验证**：`SysConfigServiceImpl.init()` 与 Flyway 的先后、以及 `sys_job`/QRTZ 表是否在 `SysJobServiceImpl.init()` 前就绪。
6. **JPA `ddl-auto` 与 MySQL 方言**：`application-local.yml` 的 H2（`MODE=MySQL`）用 `update` 可用；MySQL 生产须 `validate`，不要让 Hibernate 去改 RuoYi 表。Druid 的 `wall`/`stat` 过滤器默认配置需确认不拦截 Hibernate 的 DDL/查询（用 `application-druid.yml` 的标准配置即可）。
7. **数据初始化 Bean**：`BootstrapDataConfig @Order(100)`、`InitialAdminBootstrapConfig`、`DemoContentSeeder @Order(200)`、`AiDataInitializer @Order(220)`、`EquipmentDataInitializer @Order(210)`、`RecruitmentFormInitializer @Order(200)` 仍会运行；它们用 `openlims.security.bootstrap.*`/`openlims.storage.*`，已由 openlims.yml 提供；确认 `DemoContentSeeder` 在生产按配置关闭。
8. **Redis 开关**：`management.health.redis.enabled=false` 只关健康检查，不关 `RedisAutoConfiguration`；memory 模式下 `RedisTemplate`/`RedisConnectionFactory` bean 仍在但不连网（Lettuce 懒连接，待实测）；`CacheController` 的裸用需禁用（§5.4）。

---

## 6. 目标仓库结构、竖切片与验证

### 6.1 推荐/当前结构

当前根目录已经采用「保留原应用 + 新建 RuoYi 多模块 + 业务独立模块」的方案（**不**把原应用整体搬到 `legacy/` 根级替换；`backend/` 保留为只读旧实现对照，迁移完成后归档/删除）：

```
myJavaHomework/
├─ pom.xml                      # 聚合：RuoYi 6 模块 + ruoyi-openlims
├─ ruoyi-admin/                 # 唯一启动入口；application.yml / application-local.yml / (待)application-prod.yml
├─ ruoyi-framework/             # Security/Toke/RedisConfig/DruidConfig/MyBatisConfig/异常（将改 SecurityConfig）
├─ ruoyi-system/                # sys_* MyBatis
├─ ruoyi-quartz/                # QRTZ_* + sys_job
├─ ruoyi-generator/             # gen_table*
├─ ruoyi-common/                # 通用 + RedisCache（已改 memory 模式）
├─ ruoyi-openlims/              # OpenLIMS 业务（243 java/48 JPA repos/52 entities/36 controllers/32 tests）
│  └─ src/main/resources/{openlims.yml, db/migration(OpenLIMS MySQL), db/ruoyi-h2(RuoYi H2)}
├─ sql/                         # 官方 ry_*.sql/quartz.sql + h2/（Lead 生成）
├─ .upstream/                   # 官方 RuoYi-Vue / RuoYi-Vue3 3.9.3 只读参考（不进构建）
├─ backend/                     # OpenLIMS 旧后端（只读对照，legacy）
├─ src/                         # 保留：OpenLIMS Vue3 前端（Vite）
├─ docs/ruoyi-migration/        # 本文件 + frontend-integration.md (+ 后续接入设计/验收)
├─ .ruoyi-probe/                # 旧参考 JDK21 探针副本（可留说明，收尾可删）
└─ (可选) ruoyi-ui/             # 未来：RuoYi-Vue3 管理端独立构建（Vue3+Element Plus；仅系统管理，不含业务页）
```

原则：不把 RuoYi 放进 `legacy/`，不根级替换业务；`ruoyi-openlims` 是唯一业务模块；未来若引入 RuoYi-Vue3，只做系统管理控制台，业务仍走 `src/` Vue3；两前端独立目录/独立构建、独立反代前缀（`/prod-api` 去前缀到后端；业务 SPA 继续 `/api`）。

### 6.2 首批竖切片（按依赖排序，每片可独立验收）

| 切片 | 内容 | 验收（实际执行待 Lead） |
| --- | --- | --- |
| **S0 启动 + 双链** | 完成 §5.2.1–5.2.3；H2 local + memory 缓存 + `db/ruoyi-h2`；不连 MySQL/Redis 起 `RuoYiApplication` | `GET /actuator/health` 200；`GET /captchaImage` 返回 `captchaEnabled/uuid/img`；`POST /login`（admin + 验证码）→ `token`；带 Bearer `GET /getInfo` 返回 admin/roles/permissions；`GET /getRouters` 返回菜单；`POST /api/v1/auth/login`（OpenLIMS 种子账号，无验证码）→ `{data,meta}` + Set-Cookie `openlims_refresh_token`；Bearer 调 `/api/v1/auth/me`；无 token 调原生 `/getInfo` 为 RuoYi 401 风格、无 token 调 `/api/v1/auth/me` 为 HTTP 401 |
| **S1 `/api/v1/**` 业务回归** | 保持旧 `SecurityConfig` 的 permitAll/角色规则在链 1 生效 | `GET /api/v1/public/**`、GET `/api/v1/discussions/**` 匿名 200；`/api/v1/admin/**` 用 MEMBER token → 403、TEACHER/CORE_STUDENT → 200；refresh（Cookie）/logout/改密；错误响应仍 `{message,fields,timestamp}` 且 401 为 HTTP 401；CORS 预检带 `Access-Control-Allow-Credentials: true`；上传/静态资源 URL 可达 |
| **S2 RuoYi 系统管理（MyBatis）** | RuoYi-Vue3 管理端或 curl 走 `/system/user|role|menu|dict|config` + `@PreAuthorize("@ss.hasPermi")`；`sys_user`↔`account` 桥接（P2） | admin 登录后用户/角色/菜单 CRUD 成功；新用户登录原生端；桥接后 OpenLIMS 账号在 `sys_user` 可见/角色一致（若本片含桥接）；`sys_oper_log`/`sys_logininfor` 有记录 |
| **S3 MySQL 生产 profile + Flyway + quartz** | `application-prod.yml`（Druid MySQL）；V26 RuoYi schema/种子 + V28 QRTZ 进 Flyway；`openlims.cache.mode=redis`（若有 Redis）或 memory 单机；密钥/初始密码替换；数据卷/备份 | 空库启动自动建 67 + 20 + 11 张表；重启幂等；`sys_config`/字典/定时任务正常；`/actuator/health` 正常；Flyway 历史含 V1–V28；不修改 V11/V12 |
| **S4 前端端到端 + 可选管理端** | 业务 Vue3 SPA 全流程（登录/刷新/角色守卫/上传/SSE/AI 平台）；可选加 RuoYi-Vue3 管理端（独立静态站点 + `/prod-api` 反代） | 前端回归按 `frontend-integration.md` 的验收清单；两前端同时在线互不干扰；`/admin-ui` 登录/系统管理可用；生产 `/prod-api` 可用 |

### 6.3 构建 / 运行验证命令与 JDK 21/24 评估

环境：无 JDK 17；JDK 21=`C:\Users\www\.jdks\ms-21.0.11`（另有 23/24/8）；Maven 3.9.11；本机 MySQL 8 在 3306（root 凭据未知）；无 Redis/Docker；PowerShell。

```powershell
$env:JAVA_HOME = 'C:\Users\www\.jdks\ms-21.0.11'
mvn -q -DskipTests compile                         # 或 'mvn -q "-DskipTests" compile'（旧教训：-Dmaven.test.skip=true 被 .cmd 拆参）
mvn -pl ruoyi-admin -am -DskipTests package        # 产出 ruoyi-admin/target/ruoyi-admin.jar（boot repackage）
java -jar ruoyi-admin\target\ruoyi-admin.jar --spring.profiles.active=local
# 或：mvn -pl ruoyi-admin spring-boot:run "-Dspring-boot.run.profiles=local"
curl.exe -s http://localhost:8080/actuator/health
curl.exe -s http://localhost:8080/captchaImage
curl.exe -s -X POST http://localhost:8080/api/v1/auth/login -H "Content-Type: application/json" -d '{"username":"...","password":"...","rememberMe":false}'
npm run dev                                         # Vue3 前端（现有根 src/）
mvn test                                            # 先完成 §5.2.4，否则预期失败
```

- **JDK 21**：官方 3.9.3 基线 Java 17+，Lead 已把 `java.version` 设 21；本机用 JDK 21 是正确选择。`target-compile.log`（12:58）显示 JDK 21 下 `mvn -q -DskipTests compile` 无 ERROR；**当前代码（13:01 配置改动后）需重跑确认**。
- **JDK 24**：`java.version=21` 只影响编译 release，运行在 24 上属于「未验证」；Boot 4.1.2/Spring Framework 7 对较新 JDK 一般支持，但 MyBatis/PageHelper/Druid/ByteBuddy/反射类库在 24 上可能有警告或兼容问题；**不建议**用 24，统一钉 JDK 21（可在 README/CI 写 `JAVA_HOME` 要求或 `.mvn/jvm.config` 不必；Maven toolchains 可选）。
- **旧 SB 2.5.15 的 JDK 21/24 风险（探针证据）**：JDK 21 下旧参考核心 5 模块可编译，但 AI 模块因 Lombok 1.18.24 直接 `NoSuchFieldError: JCTree$JCImport.qualid`（升 1.18.38 后 ai-dify 通过、ai-core 又因 protoc 非 ASCII 路径失败）；JDK 24 未跑（风险只会更高）。结论：**新工程不要沿用 SB 2.5.15/旧参考代码**；官方 3.9.3（Boot 4.1.2）是 JDK 21 友好路线。
- 未实测：无 Redis 启动、当前完整 `mvn test`、MySQL 迁移、两端联调。

---

## 7. 工作量评估与折中方案

> 粗估，单位人日（1 人），不含产品/验收等待；已有 Lead 的 RedisCache/H2/入口/配置改造可抵扣 P0 一部分。

| 工作包 | 估算 | 说明 |
| --- | ---: | --- |
| P0 双链拆分 + Bean 冲突 + 异常/CORS/actuator + 无 Redis 启动验证 | 0.5–1 | 主要是 `SecurityConfig` 拆分（§5.2.1–5.2.3）与实测；RedisCache/H2/入口已落地 |
| P1 首竖切片 S0+S1（含 `/api/v1` 契约回归） | 1–2 | curl/接口级回归；前端 0 改动 |
| 测试配置改造（32 测试 + 新上下文） | 1–2 | 取决于 RuoYi 启动 Bean 与 H2 表适配策略 |
| MySQL profile + Flyway V26+（RuoYi 20+11 表+种子）+ quartz | 1–2 | 需真实 MySQL 演练；本机凭据限制会影响验证 |
| 身份桥接（sys_user↔account 双写、角色映射、存量回填、改密/禁用同步） | 2–3 | P2；含回填脚本与测试 |
| 可选：接入 RuoYi-Vue3 管理端（独立构建、`/prod-api` 反代、登录/系统管理跑通） | 1–2 | 只做系统管理控制台；不含业务页面 |
| 可选：把业务全量 MyBatis 化（48 Repository/52 实体/36 控制器/67 表） | 8–15 改写 + 5–10 回归 | 机械改写 + SQL/乐观锁/分页/事务语义差异排查；**不建议首批** |
| 可选：业务页面迁入 RuoYi-Vue3 | 数周 | 37 个业务 View 需重写，UI/交互/契约全变；**不推荐** |

**方案对比**：

| 方案 | 内容 | 评价 |
| --- | --- | --- |
| **A（推荐）混合架构** | 保留 OpenLIMS Vue3 + `/api/v1` 契约 + JPA 业务（`ruoyi-openlims`）；RuoYi 多模块 + MyBatis 系统管理/RBAC/quartz/generator；双链认证；P2 身份桥接；RuoYi-Vue3 仅可选管理端 | 迁移风险最小、前端 0 改动、可渐进；代价是长期存在两套 ORM/两套认证，需要文档与边界纪律；**当前仓库已按此走** |
| B 全量 MyBatis 化 | 把 JPA 业务域全部改 MyBatis Mapper/XML，彻底贴 RuoYi | 工作量大（8–15 人日改写 + 回归），高回归风险（67 表、积分/结算/并发接取等复杂事务），收益仅是「纯血统」；不建议首批，可后续逐域替换 |
| C 复用 RuoYi UI | 业务和管理都进 RuoYi-Vue3；OpenLIMS 前端退役 | 37 个业务页面需重写、OpenLIMS 的产品交互/品牌/权限模型与 RuoYi 不同；代价数周，且 401/刷新/验证码/响应包络全要改；不推荐 |
| D 旧参考 AI 栈整体迁移 | 引入旧 ruoyi-ai* + Python 服务 + pgvector | 旧栈 SB 2.5.15 在 JDK 21 已编译失败；需 MySQL+Redis+Postgres+Python 多服务，与「只有 MySQL 8、无 Redis、无 Docker」冲突；**不采用** |

---

## 8. 未验证风险与后续待办

- [ ] **未实测**：当前代码用 JDK 21 `mvn -q -DskipTests compile` / `package`（Lead 重跑）；未启动 Spring 上下文。
- [ ] **未实测**：无 Redis（`openlims.cache.mode=memory`）+ H2 local 的启动；需确认 Lettuce 不连网、`/actuator/health` 不因 Redis 报 DOWN、`CacheController` 被禁用。
- [ ] **未实测**：双链 `@Order(1)` + `securityMatcher` 的运行时匹配、CORS 预检、异常处理器优先级（按 §5.2 改完后必须用 curl 覆盖 S0/S1 用例）。
- [ ] **未实测**：32 个旧测试在 RuoYi 上下文下的改造（§5.2.4）。
- [ ] **未实测**：MySQL 8 的 Flyway V26+（RuoYi schema/种子/quartz）与 OpenLIMS V1–V25 同库；本机 root 无凭据、无 Redis/Docker。
- [ ] **未实测**：MyBatis 写 + JPA 写同一事务的回滚一致性；`SysJobServiceImpl.init()` 与 Flyway/JPA 初始化顺序。
- [ ] **未实测**：RuoYi-Vue3 3.9.3 实际登录/验证码/getInfo/getRouters（仅静态比对，见 §3.8）。
- [ ] **待清理**：`ruoyi-openlims/src/main/resources/application.yml`、`application-prod.yml` 旧配置与 `ruoyi-admin` 的 `application.yml` 同名；`application-druid.yml` 仍是 `ry-vue` 示例；`.ruoyi-probe/` 保留说明或收尾删除；`target-compile.log` 是否留档。
- [ ] **P2**：`sys_user`↔`account` 桥接与角色映射；`openlims:<Permission>` 约定；密钥/默认密码替换（RuoYi `admin123`、`RUOYI_TOKEN_SECRET` 默认值、`OPENLIMS_JWT_SECRET` 本地值）。
- 与 `docs/ruoyi-migration/frontend-integration.md` 的衔接：该文档 §3.3「路径 1」与本方案一致；其引用的旧参考 `CaptchaRedisService`/AJ-Captcha 细节以本文 §3 的官方 3.9.3 为准（math 验证码 + `CaptchaController` + `RedisCache`）。

---

## 9. 关键文件索引

| 主题 | 文件 |
| --- | --- |
| 官方 SecurityConfig（原生链） | `.upstream/RuoYi-Vue/ruoyi-framework/src/main/java/com/ruoyi/framework/config/SecurityConfig.java` |
| JWT 过滤器 / TokenService | `.../ruoyi-framework/src/main/java/com/ruoyi/framework/security/filter/JwtAuthenticationTokenFilter.java`、`.../web/service/TokenService.java` |
| 登录/密码/用户详情 | `.../ruoyi-framework/src/main/java/com/ruoyi/framework/web/service/{SysLoginService,SysPasswordService,SysRegisterService,UserDetailsServiceImpl}.java` |
| 登录控制器 / 解锁 | `.upstream/RuoYi-Vue/ruoyi-admin/src/main/java/com/ruoyi/web/controller/system/{SysLoginController,SysIndexController}.java` |
| 验证码 | `.upstream/RuoYi-Vue/ruoyi-admin/src/main/java/com/ruoyi/web/controller/common/CaptchaController.java` |
| 启动缓存（Redis 硬依赖） | `.upstream/RuoYi-Vue/ruoyi-system/src/main/java/com/ruoyi/system/service/impl/{SysConfigServiceImpl,SysDictTypeServiceImpl}.java`、`.../ruoyi-common/src/main/java/com/ruoyi/common/utils/DictUtils.java` |
| RedisCache / RedisConfig / 常量 | `.upstream/RuoYi-Vue/ruoyi-common/.../core/redis/RedisCache.java`、`.../ruoyi-framework/.../config/RedisConfig.java`、`.../ruoyi-common/.../constant/CacheConstants.java` |
| 异常 / 入口点 / 资源与 CORS | `.../ruoyi-framework/src/main/java/com/ruoyi/framework/web/exception/GlobalExceptionHandler.java`、`.../security/handle/AuthenticationEntryPointImpl.java`、`.../config/ResourcesConfig.java` |
| 数据源 / MyBatis 扫描 | `.../ruoyi-framework/src/main/java/com/ruoyi/framework/config/{DruidConfig,MyBatisConfig,ApplicationConfig}.java` |
| 当前接入代码（Lead 改） | `ruoyi-admin/.../RuoYiApplication.java`、`ruoyi-admin/src/main/resources/{application.yml,application-local.yml}`、`ruoyi-openlims/src/main/resources/{openlims.yml,db/ruoyi-h2/*}`、`ruoyi-common/.../core/redis/RedisCache.java` |
| OpenLIMS 认证/业务 | `ruoyi-openlims/src/main/java/cn/openlims/platform/{config/SecurityConfig.java,config/WebConfig.java,common/error/GlobalExceptionHandler.java,identity/service/AuthService.java,identity/service/JwtTokenService.java,identity/controller/AuthController.java}` |
| OpenLIMS 契约/迁移 | `docs/ruoyi-migration/frontend-integration.md`、`ruoyi-openlims/src/main/resources/db/migration/`、`ruoyi-openlims/src/test/resources/application.yml` |
| 官方 SQL / 官方前端 | `sql/ry_20261117.sql`、`sql/quartz.sql`；`.upstream/RuoYi-Vue3/src/{api/login.js,api/menu.js,utils/request.js,utils/auth.js,store/modules/user.js,views/login.vue,views/lock.vue,permission.js}`、`vite.config.js`、`.env.*` |
| 旧参考（附录） | 旧 `ruoyi-admin/src/main/resources/db/migration/V1__init_database.sql`、旧 `ruoyi-framework/.../CaptchaRedisService.java`、旧 `docker-compose.yml`；探针 `.ruoyi-probe/build-jdk21*.log` |
