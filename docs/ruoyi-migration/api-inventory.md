# OpenLIMS → RuoYi 迁移 · 接口与机制现状盘点（As-Is API Inventory）

> **盘点日期**：2026-12-25　**范围**：`backend/src/main/java` 全部 `*Controller.java`、`service`、`config`、`repository`、`src/main/resources`（`application*.yml`、`db/migration`）、前端 `src/**`（仅调用契约，不改代码）。**方法**：脚本解析 36 个 Controller 的方法级注解并逐行对照 `SecurityConfig` 与 Service 层 `@PreAuthorize`，共解析 **235** 个 HTTP 接口；235/235 权限已归类。**不改任何业务代码**；本文件是迁移设计输入，不是施工方案。
>

## 0. 摘要：迁移前必须知道的十件事

1. **规模**：36 个 Controller、**235 个 HTTP 接口**、15 个业务模块、34 个 Service、256 个 Java record（模型/视图）、29 个 Flyway 脚本（**67 张业务表**）。M4 招新（36）、M5 任务悬赏（41）、M13 设备（24）、M14 AI（26）四个模块占 127 个接口（54%），建议排在认证/公开门户/成员/通知之后分切片交付。
2. **权限是"三层叠加"，不是 Controller 注解一层**：① `SecurityConfig` 的 URL 规则（`/api/v1/public/**`、登录/注册/刷新/登出、`GET /api/v1/discussions/**` 匿名；`/api/v1/admin/**` 需 `ROLE_TEACHER` 或 `ROLE_CORE_STUDENT`；其余需登录）；② 方法级 `@PreAuthorize`，**大多数写在 Service 方法上而不是 Controller 上**；③ 方法内部的角色/成员档案校验（如 VISITOR 不可看积分榜/个人日程/基金明细）。**60 个接口没有方法级权限**：其中 31 个是真公开 + 2 个首页上传（源码有 `CONTENT_MANAGE`，脚本按字符串解析漏配）+ 15 个仅靠 `/api/v1/admin/**` 的 URL 门 + 12 个登录后由 Service 内检查。RuoYi 改造时若只看 Controller 注解或只配菜单权限，会出现**越权或误拦**；必须做"有效权限矩阵"回归。详见 §1.2、§2.1、§4.4。
3. **认证是与 RuoYi 默认差别最大、也最先要决策的地方**：现状是自研 **HS256 JWT access token（15 分钟，只放前端内存）+ 不透明 refresh token（HttpOnly cookie，DB 只存 SHA-256，轮换、可撤销，12h / rememberMe 30d）+ BCrypt(12)**；Security 是 `oauth2ResourceServer`，每个请求按 subject 回查 `accounts.enabled` 并把 `ROLE_*` 与角色硬编码权限写入 authorities。RuoYi 默认是"登录后发 token、Redis 存 LoginUser、`@PreAuthorize("@ss.hasPermi('x')")` + `sys_menu` 驱动"。**要么保留现有 JWT/refresh 流程做适配（对前端零改动，推荐先行），要么连前端 authApi 一起重写**——不能只换后端登录接口。角色只有 4 个（TEACHER / CORE_STUDENT / MEMBER / VISITOR），权限 22 个（含 3 个只预留不实现的 `QUIZ_MANAGE`/`QUIZ_PARTICIPATE`/`QUESTION_WRITE`），当前不是数据库驱动。
4. **响应契约不是 RuoYi 的 `AjaxResult`**：成功为 `{ "data": ..., "meta": { "apiVersion", "generatedAt" } }`；失败为 `{ "message", "fields": {...}, "timestamp" }` 且依赖真实 HTTP 状态码（400 校验、401 刷新重试、403 无权限、409 业务冲突）。前端把 `data` 拆出后直接用；`401` 时**自动 refresh 并重试原请求一次**（并发去重），这套逻辑与 RuoYi 的 `{code, msg, data}` + HTTP 200 约定完全不兼容。保留 `/api/v1/**` 老契约 + RuoYi 提供底座，是风险最小的路线；若要换新响应格式，前端 `authApi.js`/`equipmentAiApi.js`/`publicApi.js` 需同步改造。
5. **数据库是 MySQL 8 强绑定、且"只能追加不能重写"**：29 个脚本里大量 `ENUM`、`BINARY(16)` + `UUID_TO_BIN`、`INSERT IGNORE`、`NOW(6)`/`UTC_TIMESTAMP(6)`、`information_schema` 探测 + `SET @变量` + `PREPARE/EXECUTE` 动态 DDL、`UPDATE ... JOIN`、临时表。**Flyway 只在 prod 开，测试用 H2 且关闭 Flyway，所以迁移脚本没有自动化测试覆盖**。`V11`/`V12` 已上线不可改（AGENTS 约定），任何结构变更走 V26+。**有数据回填/种子的是 `V5`、`V7_1`、`V7_1_2`、`V9`、`V12`、`V14`、`V16`、`V21`**（共 8 个），详见 §3；`V17`/`V18`/`V20`/`V22` 只是加列/加表，不回填。
6. **数据初始化分两层，不能只迁表**：SQL 层有 `fund_accounts('LAB')` 期初账户、Melina 四角色默认可见性、V16 悬赏履约回填；Java 层有 6 个 `ApplicationRunner`：`RecruitmentFormInitializer`（报名表单初始配置）、`EquipmentDataInitializer`（设备/耗材演示数据）、`AiDataInitializer`（模型模板、知识库与 `kb-seed/*.md`、`skills/*.md`）、`InitialAdminBootstrapConfig`（首个管理员）、`BootstrapDataConfig`/`DemoContentSeeder`（仅开发/演示）。前三个**带业务语义，必须迁**；后三个要么关掉、要么改写为 RuoYi 初始化命令。详见 §2.3。
7. **上传文件不在数据库**：6 个 Storage Service 把文件写到磁盘目录（prod：`/var/lib/openlims/uploads/{sponsors,homepage-models,achievements,projects,members,recruitment}`），DB 只存随机文件名与元数据；上传限额 20MB/文件、80MB/请求；包含图片（含 WebP，`imageio-webp`）、PDF、Word、GLB 模型、Markdown、CSV。**必须保留磁盘文件与 URL 可访问性**；RuoYi 的 `sys_file`/本地文件服务不能直接替代现有下载/展示路径。详见 §2.2。
8. **两个定时任务与强一致账本，是回归高发区**：`TaskSettlementScheduler`（每小时 `:05`，`Asia/Shanghai`）到期结算任务积分——只给结算那一刻 `APPROVED` 的对象发、任务级 `points_settled_at` 条件更新认领、每人来源编号唯一幂等；`InterviewRetentionScheduler`（每小时 `:17`，UTC）清理过期面试。基金账本用 `TransactionTemplate` + 账户行悲观锁 + `requestKey` 幂等；全项目 10 个 Repository 用 `@Lock(PESSIMISTIC_WRITE)`（任务、悬赏、基金、招新表单、面试、成员档案、项目、竞赛、设备、耗材等）。**H2 的锁行为不能替代 InnoDB 验证**；迁到 RuoYi/MyBatis 后必须保留 `SELECT ... FOR UPDATE` 等锁语义，Quartz 任务要保留时区与幂等。详见 §2.2。
9. **AI 模块（26 接口）技术栈最独立、最难"RuoYi 化"**：知识库上传解析/分块/检索/引用、skill 同步、模型配置（DeepSeek/通义千问/OpenAI 兼容）、外部 `HttpClient` 调用、embedding、工具调用日志；流式回答是 **POST + `Authorization: Bearer` 的 SSE**（`SseEmitter`，非 EventSource、不自动重连），RuoYi 的 token 过滤器/异步线程/响应包装都可能截断它。建议最后迁、保持独立 `AiAgentService` 内核，只换外围鉴权与存储。详见 §2.1 M14。
10. **"停用但保留"是口径红线**：`RecruitmentStage.PROBATION`、`MemberStatus.CANDIDATE/PAUSED/EXITED` 在枚举与 DB ENUM 中保留仅供读取/反序列化，流程上已停用；新手任务的大任务共享、驳回后 24h 重交、悬赏线下履约台账等是已上线业务语义。**不要借迁移做"清理"**；另外对外字段名、枚举常量名（如 `STANDARD`、`OFFICIAL`）、日期格式是前端依赖契约，不能顺手改名。详见 §4。

---

## 1. 接口盘点（36 个 Controller / 235 个接口）

### 1.1 模块分布

| 模块 | 接口数 | 包含的 Controller（接口数） |
|---|---:|---|
| M1 认证与会话 | 6 | Auth (6) |
| M2 公开门户与主页 CMS | 26 | PublicShowcase (7)、PublicAchievement (6)、PublicMemberProfile (4)、PublicProjectTeam (3)、AdminHomepage (2)、HomepageModel (2)、SponsorLogo (2) |
| M3 成员档案与成员管理 | 14 | MemberProfile (7)、AdminMember (7) |
| M4 招新 / 报名表单 / 面试 / 新手任务 | 36 | Recruitment (7)、RecruitmentForm (1)、InterviewSchedule (3)、AdminRecruitment (8)、AdminRecruitmentForm (4)、AdminInterviewSchedule (9)、OnboardingTask (4) |
| M5 任务与悬赏 | 41 | Task (6)、Bounty (4)、AdminTask (20)、AdminBounty (11) |
| M6 积分 | 8 | Point (4)、AdminPoint (4) |
| M7 项目团队 | 8 | ProjectTeam (8) |
| M8 竞赛 / 成果 / 新闻 | 19 | Competition (14)、AdminAchievement (5) |
| M9 讨论板 | 12 | Discussion (12) |
| M10 站内通知与 Melina 可见性 | 6 | Notification (4)、AdminNotification (2) |
| M11 全局 / 个人日程 | 2 | Deadline (2) |
| M12 实验室基金 | 6 | Fund (6) |
| M13 设备与耗材 | 24 | Equipment (10)、AdminEquipment (14) |
| M14 AI 智能体 | 26 | AiChat (8)、AdminAi (18) |
| M15 管理概览 | 1 | AdminOverview (1) |
| **合计** | **235** | **36 个 Controller** |

> 约 35 个 Controller 的预估与实测 36 个一致（`AdminOverview`、`Deadline` 等小控制器容易被漏数）；接口数 235，多于预估 170，原因是设备/AI/基金/招新表单等后期模块体量大。

### 1.2 全部接口明细

**列说明**：
- **权限（实际生效）** 已合并"方法级注解 + URL 规则 + Service 内校验"。`登录即可` = `authenticated()`；`登录+成员档案` = 登录后 Service 要求 `accounts` 有对应 `member_profiles` 且非 VISITOR（VISITOR 调用返回 403）；`/admin/** 角色门` = 无方法级注解、仅 `hasAnyRole('TEACHER','CORE_STUDENT')`。
- `公开` = `permitAll()`。`@PreAuthorize("hasAuthority('X')")` 简写为 `X`；`hasRole('TEACHER')` 记为 `角色 TEACHER`。标注「*"源码有，脚本按字符串解析漏配"*」的两处见 §4.4。
- 请求要点中 `Body: X` 为 `@RequestBody`，`Query: X` 为查询参数/`@RequestParam`，`Path: X` 为路径变量，`Cookie: refreshToken` 为 HttpOnly 刷新令牌；`Multipart: file, ...` 为 `multipart/form-data`；`SSE` 为 `text/event-stream`。枚举/基础类型参数已注明。
- 响应列写的是**响应体 `data` 字段**的模型；`Void` 为 HTTP 204/空；`Binary` 为二进制流；具体字段见附录 A。

### M1 认证与会话（6 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `POST /api/v1/auth/login` | `login` | 公开（permitAll） | Body: LoginRequest | AuthResponse（Set-Cookie） |
| `POST /api/v1/auth/register` | `register` | 公开（permitAll） | Body: RegisterRequest | AuthResponse（Set-Cookie） |
| `POST /api/v1/auth/refresh` | `refresh` | 公开（permitAll） | Cookie: refreshToken: String | AuthResponse（Set-Cookie） |
| `POST /api/v1/auth/logout` | `logout` | 公开（permitAll） | Cookie: refreshToken: String | Void（Set-Cookie） |
| `PUT /api/v1/auth/password` | `changePassword` | 登录即可 | Body: ChangePasswordRequest | Void |
| `GET /api/v1/auth/me` | `me` | 登录即可 | — | AccountView |

### M2 公开门户与主页 CMS（26 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/public/home` | `home` | 公开（permitAll） | — | Home |
| `GET /api/v1/public/projects` | `projects` | 公开（permitAll） | — | List<Project> |
| `GET /api/v1/public/projects/{slug}` | `project` | 公开（permitAll） | Path: slug: String | Project |
| `GET /api/v1/public/members` | `members` | 公开（permitAll） | — | List<Member> |
| `GET /api/v1/public/members/{slug}` | `member` | 公开（permitAll） | Path: slug: String | Member |
| `GET /api/v1/public/rankings` | `rankings` | 公开（permitAll） | Query: board: String | List<RankingEntry> |
| `GET /api/v1/public/updates` | `updates` | 公开（permitAll） | — | List<Update> |
| `GET /api/v1/public/competitions` | `competitions` | 公开（permitAll） | — | List<PublicCompetitionView> |
| `GET /api/v1/public/competitions/countdown` | `countdown` | 公开（permitAll） | — | CompetitionCountdownView |
| `GET /api/v1/public/competitions/{id}` | `competition` | 公开（permitAll） | Path: id: UUID | PublicCompetitionView |
| `GET /api/v1/public/competitions/{id}/certificate` | `certificate` | 公开（permitAll） | Path: id: UUID | 文件流（Resource） |
| `GET /api/v1/public/competitions/{competitionId}/images/{imageId}` | `image` | 公开（permitAll） | Path: competitionId: UUID, imageId: UUID | 文件流（Resource） |
| `GET /api/v1/public/news` | `news` | 公开（permitAll） | — | List<NewsView> |
| `GET /api/v1/public/member-profiles` | `profiles` | 公开（permitAll） | — | List<PublicProfileView> |
| `GET /api/v1/public/member-profiles/{profileId}` | `profile` | 公开（permitAll） | Path: profileId: UUID | PublicProfileView |
| `GET /api/v1/public/member-profiles/{profileId}/points` | `points` | 公开（permitAll） | Path: profileId: UUID | PublicPointSummary |
| `GET /api/v1/public/member-profiles/{profileId}/avatar` | `avatar` | 公开（permitAll） | Path: profileId: UUID | 文件流（Resource） |
| `GET /api/v1/public/project-teams` | `projects` | 公开（permitAll） | — | List<PublicProjectView> |
| `GET /api/v1/public/project-teams/{projectId}` | `project` | 公开（permitAll） | Path: projectId: UUID | PublicProjectView |
| `GET /api/v1/public/project-teams/{projectId}/cover` | `cover` | 公开（permitAll） | Path: projectId: UUID | 文件流（Resource） |
| `GET /api/v1/admin/homepage` | `content` | CONTENT_MANAGE | — | HomepageAdminView |
| `PUT /api/v1/admin/homepage` | `update` | CONTENT_MANAGE | Body: HomepageContent | HomepageAdminView |
| `POST /api/v1/admin/homepage/models` | `upload` | CONTENT_MANAGE | Multipart: model: MultipartFile | ModelView |
| `GET /api/v1/public/homepage/models/{id}` | `model` | 公开（permitAll） | Path: id: UUID | 文件流（Resource） |
| `POST /api/v1/admin/homepage/sponsors/logo` | `upload` | CONTENT_MANAGE | Multipart: logo: MultipartFile | LogoView |
| `GET /api/v1/public/sponsors/logos/{id}` | `image` | 公开（permitAll） | Path: id: UUID | 文件流（Resource） |

### M3 成员档案与成员管理（14 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/member/profile` | `profile` | PROFILE_SELF_EDIT | — | ProfileView |
| `PUT /api/v1/member/profile` | `update` | PROFILE_SELF_EDIT | Body: UpdateProfileRequest | ProfileView |
| `PUT /api/v1/member/profile/qualification` | `completeQualification` | PROFILE_SELF_EDIT | Body: CompleteQualificationRequest | ProfileView |
| `GET /api/v1/member/profile/showcase` | `showcase` | PROFILE_SELF_EDIT | — | ShowcaseSettings |
| `PUT /api/v1/member/profile/showcase` | `updateShowcase` | PROFILE_SELF_EDIT | Body: UpdateShowcaseRequest | ShowcaseSettings |
| `PUT /api/v1/member/profile/avatar` | `replaceAvatar` | PROFILE_SELF_EDIT | Multipart: avatar: MultipartFile | ProfileView |
| `DELETE /api/v1/member/profile/avatar` | `deleteAvatar` | PROFILE_SELF_EDIT | — | ProfileView |
| `GET /api/v1/admin/members` | `members` | MEMBER_MANAGE | — | List<ProfileView> |
| `POST /api/v1/admin/members/core-students` | `createCoreStudent` | MEMBER_MANAGE | Body: CreateCoreStudentRequest | ProfileView |
| `GET /api/v1/admin/members/{profileId}` | `member` | MEMBER_MANAGE | Path: profileId: UUID | ProfileView |
| `PUT /api/v1/admin/members/{profileId}` | `update` | MEMBER_MANAGE | Body: UpdateMemberRequest；Path: profileId: UUID | ProfileView |
| `PUT /api/v1/admin/members/{profileId}/password` | `resetPassword` | MEMBER_MANAGE | Path: profileId: UUID | Void |
| `PUT /api/v1/admin/members/{profileId}/avatar` | `replaceAvatar` | MEMBER_MANAGE | Multipart: avatar: MultipartFile；Path: profileId: UUID | ProfileView |
| `DELETE /api/v1/admin/members/{profileId}/avatar` | `deleteAvatar` | MEMBER_MANAGE | Path: profileId: UUID | ProfileView |

### M4 招新 / 报名表单 / 面试 / 新手任务（36 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/recruitment/me` | `mine` | RECRUITMENT_SELF_VIEW 或 角色 MEMBER | — | ApplicationView |
| `GET /api/v1/recruitment/me/questions` | `questions` | RECRUITMENT_SELF_VIEW | — | List<TechnicalQuestionView> |
| `PUT /api/v1/recruitment/me` | `save` | RECRUITMENT_SELF_EDIT | Body: ApplicationRequest | ApplicationView |
| `PUT /api/v1/recruitment/me/qualification` | `saveOwnQualification` | RECRUITMENT_SELF_EDIT | Body: QualificationRequest | ApplicationView |
| `POST /api/v1/recruitment/me/portfolio-images` | `uploadPortfolio` | RECRUITMENT_SELF_EDIT | Multipart: images: List<MultipartFile> | ApplicationView |
| `DELETE /api/v1/recruitment/me/portfolio-images/{imageId}` | `deletePortfolio` | RECRUITMENT_SELF_EDIT | Path: imageId: UUID | ApplicationView |
| `GET /api/v1/recruitment/applications/{applicationId}/portfolio-images/{imageId}` | `portfolioImage` | 登录即可 | Path: applicationId: UUID, imageId: UUID | 文件流（Resource） |
| `GET /api/v1/recruitment/me/form` | `form` | RECRUITMENT_SELF_VIEW | — | ApplicantView |
| `GET /api/v1/recruitment/interviews` | `schedule` | RECRUITMENT_SELF_VIEW | — | ApplicantScheduleView |
| `POST /api/v1/recruitment/interviews/sessions/{sessionId}/book` | `book` | RECRUITMENT_SELF_VIEW | Path: sessionId: UUID | ApplicantScheduleView |
| `DELETE /api/v1/recruitment/interviews/booking` | `cancel` | RECRUITMENT_SELF_VIEW | — | ApplicantScheduleView |
| `GET /api/v1/admin/recruitment/applications` | `applications` | RECRUITMENT_MANAGE | — | List<ApplicationView> |
| `GET /api/v1/admin/recruitment/interviewers` | `interviewers` | RECRUITMENT_MANAGE | — | List<InterviewerView> |
| `PATCH /api/v1/admin/recruitment/applications/{applicationId}/stage` | `changeStage` | RECRUITMENT_MANAGE | Body: StageChangeRequest；Path: applicationId: UUID | ApplicationView |
| `PUT /api/v1/admin/recruitment/applications/{applicationId}/interview` | `interview` | RECRUITMENT_MANAGE | Body: InterviewRequest；Path: applicationId: UUID | ApplicationView |
| `PATCH /api/v1/admin/recruitment/applications/{applicationId}/interview-decision` | `resolveInterviewDecision` | RECRUITMENT_MANAGE | Body: InterviewDecisionResolutionRequest；Path: applicationId: UUID | ApplicationView |
| `PATCH /api/v1/admin/recruitment/applications/{applicationId}/interview-result-pending` | `setInterviewResultPending` | RECRUITMENT_MANAGE | Body: InterviewResultPendingRequest；Path: applicationId: UUID | ApplicationView |
| `PUT /api/v1/admin/recruitment/applications/{applicationId}/password` | `resetPassword` | RECRUITMENT_MANAGE | Path: applicationId: UUID | Void |
| `POST /api/v1/admin/recruitment/applications/{applicationId}/convert` | `convert` | RECRUITMENT_MANAGE + MEMBER_MANAGE | Body: ConvertMemberRequest；Path: applicationId: UUID | ApplicationView |
| `GET /api/v1/admin/recruitment/form` | `form` | RECRUITMENT_MANAGE | — | AdminView |
| `PUT /api/v1/admin/recruitment/form/draft` | `save` | RECRUITMENT_MANAGE | Body: DraftRequest | AdminView |
| `POST /api/v1/admin/recruitment/form/publish` | `publish` | RECRUITMENT_MANAGE | Body: PublishRequest | PublishedVersion |
| `GET /api/v1/admin/recruitment/form/versions/{versionId}` | `version` | RECRUITMENT_MANAGE | Path: versionId: UUID | PublishedVersion |
| `GET /api/v1/admin/recruitment/interview-sessions` | `list` | RECRUITMENT_MANAGE | — | List<AdminSessionView> |
| `POST /api/v1/admin/recruitment/interview-sessions` | `create` | RECRUITMENT_MANAGE | Body: SessionRequest | AdminSessionView |
| `PUT /api/v1/admin/recruitment/interview-sessions/{sessionId}` | `update` | RECRUITMENT_MANAGE | Body: SessionRequest；Path: sessionId: UUID | AdminSessionView |
| `DELETE /api/v1/admin/recruitment/interview-sessions/{sessionId}` | `cancel` | RECRUITMENT_MANAGE | Path: sessionId: UUID | Void |
| `POST /api/v1/admin/recruitment/interview-sessions/{sessionId}/call-next` | `callNext` | RECRUITMENT_MANAGE | Path: sessionId: UUID | AdminSessionView |
| `POST /api/v1/admin/recruitment/interview-sessions/{sessionId}/bookings/{bookingId}/start` | `start` | RECRUITMENT_MANAGE | Path: sessionId: UUID, bookingId: UUID | AdminSessionView |
| `POST /api/v1/admin/recruitment/interview-sessions/{sessionId}/bookings/{bookingId}/no-show` | `noShow` | RECRUITMENT_MANAGE | Path: sessionId: UUID, bookingId: UUID | AdminSessionView |
| `POST /api/v1/admin/recruitment/interview-sessions/{sessionId}/bookings/{bookingId}/complete` | `complete` | RECRUITMENT_MANAGE | Body: InterviewResultRequest；Path: sessionId: UUID, bookingId: UUID | AdminSessionView |
| `POST /api/v1/admin/recruitment/interview-sessions/{sessionId}/end-early` | `endEarly` | RECRUITMENT_MANAGE | Path: sessionId: UUID | AdminSessionView |
| `GET /api/v1/recruitment/me/onboarding-task` | `mine` | RECRUITMENT_SELF_VIEW | — | OnboardingTaskView |
| `GET /api/v1/recruitment/me/onboarding-task/subtasks/{subtaskId}` | `subtask` | RECRUITMENT_SELF_VIEW | Path: subtaskId: UUID | SubtaskDetailView |
| `POST /api/v1/recruitment/me/onboarding-task/subtasks/{subtaskId}/submission` | `submitSubtask` | RECRUITMENT_SELF_EDIT | Body: SubtaskSubmissionRequest；Path: subtaskId: UUID | OnboardingTaskView |
| `POST /api/v1/recruitment/me/onboarding-task/submission` | `submit` | RECRUITMENT_SELF_EDIT 或 角色 MEMBER | Body: SubmitTaskRequest | OnboardingTaskView |

### M5 任务与悬赏（41 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/tasks` | `mine` | 角色 TEACHER/CORE_STUDENT/MEMBER | — | List<MyTaskView> |
| `GET /api/v1/tasks/{assignmentId}` | `detail` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: assignmentId: UUID | MyTaskDetailView |
| `GET /api/v1/tasks/{assignmentId}/subtasks/{subtaskId}` | `subtask` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: assignmentId: UUID, subtaskId: UUID | SubtaskDetailView |
| `POST /api/v1/tasks/{assignmentId}/subtasks/{subtaskId}/submission` | `submitSubtask` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: SubtaskSubmissionRequest；Path: assignmentId: UUID, subtaskId: UUID | MyTaskDetailView |
| `POST /api/v1/tasks/{assignmentId}/submission` | `submit` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: SubmitTaskRequest；Path: assignmentId: UUID | MyTaskDetailView |
| `POST /api/v1/tasks/{assignmentId}/bounty-prize/confirm-received` | `confirmBountyPrizeReceived` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: assignmentId: UUID | MyTaskDetailView |
| `GET /api/v1/bounties` | `board` | 登录 + 成员档案（服务 requireOwnProfile；无独立权限） | — | List<BountyBoardItemView> |
| `GET /api/v1/bounties/{taskId}` | `detail` | 登录 + 成员档案（服务 requireOwnProfile；无独立权限） | Path: taskId: UUID | BountyDetailView |
| `POST /api/v1/bounties/{taskId}/claim` | `claim` | 登录 + 成员档案（服务 requireOwnProfile；无独立权限） | Path: taskId: UUID | BountyClaimResult |
| `POST /api/v1/bounties/{taskId}/abandon` | `abandon` | 登录 + 成员档案（服务 requireOwnProfile；无独立权限） | Path: taskId: UUID | BountyAbandonResult |
| `GET /api/v1/admin/tasks/onboarding` | `onboardingTask` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | — | OnboardingTaskAdminView |
| `PUT /api/v1/admin/tasks/onboarding` | `saveOnboardingTask` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Body: SaveOnboardingTaskRequest | SaveOnboardingTaskResult |
| `GET /api/v1/admin/tasks/onboarding-overview` | `onboardingOverview` | TASK_MANAGE | — | OnboardingOverviewView |
| `POST /api/v1/admin/tasks/onboarding-tasks/backfill` | `backfill` | TASK_MANAGE | — | BackfillResult |
| `PUT /api/v1/admin/tasks/onboarding-assignments/{assignmentId}/due-date` | `extendOnboardingDueDate` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Body: ExtendOnboardingDueDateRequest；Path: assignmentId: UUID | DueDateExtensionView |
| `GET /api/v1/admin/tasks` | `list` | TASK_MANAGE | Query: status: TaskStatus, keyword: String | List<TaskSummaryView> |
| `POST /api/v1/admin/tasks` | `create` | TASK_MANAGE | Body: CreateTaskRequest | TaskView |
| `GET /api/v1/admin/tasks/{taskId}` | `task` | TASK_MANAGE | Path: taskId: UUID | TaskView |
| `PUT /api/v1/admin/tasks/{taskId}` | `update` | TASK_MANAGE | Body: CreateTaskRequest；Path: taskId: UUID | TaskView |
| `GET /api/v1/admin/tasks/member-options` | `memberOptions` | TASK_MANAGE | — | List<MemberOptionView> |
| `POST /api/v1/admin/tasks/audience-preview` | `previewAudience` | TASK_MANAGE | Body: AudienceRequest | AudiencePreviewView |
| `POST /api/v1/admin/tasks/{taskId}/publish` | `publish` | TASK_MANAGE | Path: taskId: UUID | TaskView |
| `POST /api/v1/admin/tasks/{taskId}/close` | `close` | TASK_MANAGE | Path: taskId: UUID | TaskView |
| `DELETE /api/v1/admin/tasks/{taskId}` | `delete` | TASK_MANAGE | Path: taskId: UUID | Void |
| `POST /api/v1/admin/tasks/{taskId}/assignments` | `supplement` | TASK_MANAGE | Body: AudienceRequest；Path: taskId: UUID | TaskView |
| `DELETE /api/v1/admin/tasks/{taskId}/assignments/{assignmentId}` | `removeAssignment` | TASK_MANAGE | Path: taskId: UUID, assignmentId: UUID | TaskView |
| `GET /api/v1/admin/tasks/{taskId}/subtasks/{subtaskId}` | `subtask` | TASK_MANAGE | Path: taskId: UUID, subtaskId: UUID | SubtaskDetailView |
| `GET /api/v1/admin/tasks/{taskId}/assignments/{assignmentId}/subtasks` | `assignmentSubtasks` | TASK_MANAGE | Path: taskId: UUID, assignmentId: UUID | List<SubtaskSubmissionView> |
| `GET /api/v1/admin/tasks/{taskId}/progress` | `progress` | TASK_MANAGE | Path: taskId: UUID | TaskProgressView |
| `PUT /api/v1/admin/tasks/{taskId}/assignments/{assignmentId}/review` | `review` | TASK_MANAGE | Body: ReviewRequest；Path: taskId: UUID, assignmentId: UUID | ReviewResultView |
| `GET /api/v1/admin/bounties` | `list` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | — | List<BountySummaryView> |
| `POST /api/v1/admin/bounties` | `create` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Body: CreateBountyRequest | TaskView |
| `GET /api/v1/admin/bounties/{taskId}` | `task` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Path: taskId: UUID | TaskView |
| `PUT /api/v1/admin/bounties/{taskId}` | `update` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Body: CreateBountyRequest；Path: taskId: UUID | TaskView |
| `POST /api/v1/admin/bounties/{taskId}/publish` | `publish` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Path: taskId: UUID | TaskView |
| `POST /api/v1/admin/bounties/{taskId}/close` | `close` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Path: taskId: UUID | TaskView |
| `DELETE /api/v1/admin/bounties/{taskId}` | `delete` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Path: taskId: UUID | Void |
| `GET /api/v1/admin/bounties/{taskId}/claims` | `claims` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Path: taskId: UUID | BountyClaimsView |
| `POST /api/v1/admin/bounties/{taskId}/claims/{assignmentId}/revoke` | `revoke` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Body: BountyRevokeRequest；Path: taskId: UUID, assignmentId: UUID | BountyClaimRowView |
| `POST /api/v1/admin/bounties/{taskId}/claims/{assignmentId}/prize-fulfillment/issue` | `issuePrize` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Path: taskId: UUID, assignmentId: UUID | BountyClaimRowView |
| `DELETE /api/v1/admin/bounties/{taskId}/claims/{assignmentId}` | `removeClaim` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | Path: taskId: UUID, assignmentId: UUID | BountyClaimsView |

### M6 积分（8 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/member/points` | `ownPoints` | 登录即可 | — | MemberSummary |
| `GET /api/v1/points/leaderboard` | `leaderboard` | 角色 TEACHER/CORE_STUDENT/MEMBER | Query: period: LeaderboardPeriod | LeaderboardView |
| `GET /api/v1/points/preview` | `memberPreview` | 角色 TEACHER/CORE_STUDENT/MEMBER | Query: period: LeaderboardPeriod, page: int | PreviewPage |
| `GET /api/v1/points/rules` | `rules` | 登录即可 | — | List<RuleView> |
| `POST /api/v1/admin/points/grants` | `grant` | POINTS_MANAGE | Body: ManualGrantRequest | GrantView |
| `GET /api/v1/admin/points/sources` | `sources` | POINTS_MANAGE | — | SourceOptions |
| `POST /api/v1/admin/points/grants/{grantId}/reversal` | `reverse` | POINTS_MANAGE | Body: ReversalRequest；Path: grantId: UUID | GrantView |
| `GET /api/v1/admin/points/grants` | `grants` | POINTS_MANAGE | — | List<GrantView> |

### M7 项目团队（8 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/projects` | `projects` | 角色 TEACHER/CORE_STUDENT/MEMBER | — | List<ProjectView> |
| `GET /api/v1/projects/member-options` | `memberOptions` | 角色 TEACHER/CORE_STUDENT/MEMBER | — | List<MemberSummary> |
| `POST /api/v1/projects` | `create` | PROJECT_MANAGE | Body: CreateProjectRequest | ProjectView |
| `GET /api/v1/projects/{projectId}` | `project` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: projectId: UUID | ProjectView |
| `PUT /api/v1/projects/{projectId}` | `update` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: UpdateProjectRequest；Path: projectId: UUID | ProjectView |
| `PUT /api/v1/projects/{projectId}/team` | `updateTeam` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: UpdateTeamRequest；Path: projectId: UUID | ProjectView |
| `PUT /api/v1/projects/{projectId}/cover` | `replaceCover` | 角色 TEACHER/CORE_STUDENT/MEMBER | Multipart: cover: MultipartFile；Path: projectId: UUID | ProjectView |
| `GET /api/v1/projects/{projectId}/cover` | `cover` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: projectId: UUID | 文件流（Resource） |

### M8 竞赛 / 成果 / 新闻（19 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/competitions` | `list` | 角色 TEACHER/CORE_STUDENT/MEMBER | — | List<CompetitionView> |
| `GET /api/v1/competitions/countdown` | `countdown` | 角色 TEACHER/CORE_STUDENT/MEMBER | — | CompetitionCountdownView |
| `GET /api/v1/competitions/member-options` | `memberOptions` | 角色 TEACHER/CORE_STUDENT/MEMBER | — | List<MemberOption> |
| `GET /api/v1/competitions/project-options` | `projectOptions` | 角色 TEACHER/CORE_STUDENT/MEMBER | — | List<ProjectOption> |
| `GET /api/v1/competitions/{id}` | `get` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: id: UUID | CompetitionView |
| `POST /api/v1/competitions` | `create` | 角色 TEACHER/CORE_STUDENT/MEMBER | Multipart: data: CompetitionUpsertRequest, certificate: MultipartFile, images: List<MultipartFile>, registration: MultipartFile | CompetitionView |
| `PUT /api/v1/competitions/{id}` | `update` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: CompetitionUpsertRequest；Path: id: UUID | CompetitionView |
| `PUT /api/v1/competitions/{id}/certificate` | `certificate` | 角色 TEACHER/CORE_STUDENT/MEMBER | Multipart: certificate: MultipartFile；Path: id: UUID | CompetitionView |
| `PUT /api/v1/competitions/{id}/images` | `images` | 角色 TEACHER/CORE_STUDENT/MEMBER | Multipart: images: List<MultipartFile>；Path: id: UUID；Query: descriptions: List<String> | CompetitionView |
| `PUT /api/v1/competitions/{id}/registration` | `replaceRegistration` | 角色 TEACHER/CORE_STUDENT/MEMBER | Multipart: registration: MultipartFile；Path: id: UUID | CompetitionView |
| `GET /api/v1/competitions/{id}/registration` | `registration` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: id: UUID | 文件流（Resource） |
| `GET /api/v1/competitions/{id}/certificate` | `certificateFile` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: id: UUID | 文件流（Resource） |
| `GET /api/v1/competitions/{competitionId}/images/{imageId}` | `image` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: competitionId: UUID, imageId: UUID | 文件流（Resource） |
| `DELETE /api/v1/competitions/{competitionId}/images/{imageId}` | `deleteImage` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: competitionId: UUID, imageId: UUID | CompetitionView |
| `PATCH /api/v1/admin/achievements/competitions/{id}/review` | `review` | ACHIEVEMENT_MANAGE | Body: ReviewRequest；Path: id: UUID | CompetitionView |
| `PATCH /api/v1/admin/achievements/competitions/{id}/display` | `display` | ACHIEVEMENT_MANAGE | Body: DisplayRequest；Path: id: UUID | CompetitionView |
| `GET /api/v1/admin/achievements/news` | `news` | CONTENT_MANAGE | — | List<NewsView> |
| `POST /api/v1/admin/achievements/news` | `createNews` | CONTENT_MANAGE | Body: NewsRequest | NewsView |
| `PUT /api/v1/admin/achievements/news/{id}` | `updateNews` | CONTENT_MANAGE | Body: NewsRequest；Path: id: UUID | NewsView |

### M9 讨论板（12 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/discussions` | `list` | 公开（GET permitAll；已登录时附带个性化字段） | Query: sort: SortMode | List<PostView> |
| `GET /api/v1/discussions/page` | `page` | 公开（GET permitAll；已登录时附带个性化字段） | Query: sort: SortMode, page: int, size: int, q: String | PostPage |
| `GET /api/v1/discussions/authors/{profileId}` | `contributions` | 公开（GET permitAll；已登录时附带个性化字段） | Path: profileId: UUID | List<ContributionView> |
| `POST /api/v1/discussions` | `create` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: PostRequest | PostView |
| `PUT /api/v1/discussions/{postId}` | `update` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: PostRequest；Path: postId: UUID | PostView |
| `DELETE /api/v1/discussions/{postId}` | `delete` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: postId: UUID | Void |
| `PATCH /api/v1/discussions/{postId}/like` | `like` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: postId: UUID | PostView |
| `PATCH /api/v1/discussions/{postId}/pin` | `pin` | 角色 TEACHER/CORE_STUDENT | Path: postId: UUID | PostView |
| `POST /api/v1/discussions/{postId}/replies` | `reply` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: ReplyRequest；Path: postId: UUID | PostView |
| `PUT /api/v1/discussions/replies/{replyId}` | `updateReply` | 角色 TEACHER/CORE_STUDENT/MEMBER | Body: ReplyRequest；Path: replyId: UUID | PostView |
| `DELETE /api/v1/discussions/replies/{replyId}` | `deleteReply` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: replyId: UUID | PostView |
| `PATCH /api/v1/discussions/replies/{replyId}/like` | `likeReply` | 角色 TEACHER/CORE_STUDENT/MEMBER | Path: replyId: UUID | PostView |

### M10 站内通知与 Melina 可见性（6 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/notifications/visibility` | `visibility` | 登录即可 | — | VisibilityView |
| `GET /api/v1/notifications` | `inbox` | 登录即可 | — | InboxView |
| `PATCH /api/v1/notifications/{notificationId}/read` | `markRead` | 登录即可 | Path: notificationId: UUID | InboxView |
| `PATCH /api/v1/notifications/read-all` | `markAllRead` | 登录即可 | — | InboxView |
| `GET /api/v1/admin/notifications/melina-visibility` | `getVisibility` | 角色 TEACHER | — | AdminVisibilityView |
| `PUT /api/v1/admin/notifications/melina-visibility` | `updateVisibility` | 角色 TEACHER | Body: AdminVisibilityRequest | AdminVisibilityView |

### M11 全局 / 个人日程（2 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/public/deadlines` | `publicDeadlines` | 公开（permitAll） | Query: type: SourceType, page: int, pageSize: int, homepageWindow: boolean | DeadlinePage |
| `GET /api/v1/me/deadlines` | `ownDeadlines` | 登录 + 成员档案（服务校验非 VISITOR，无独立权限） | Query: type: SourceType, page: int, pageSize: int | DeadlinePage |

### M12 实验室基金（6 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/public/fund/summary` | `publicSummary` | 公开（permitAll） | — | Summary |
| `GET /api/v1/fund` | `summary` | 登录成员（服务校验非 VISITOR；无独立权限） | — | Summary |
| `GET /api/v1/fund/entries` | `entries` | 登录成员（服务校验非 VISITOR；无独立权限） | Query: type: FundEntryType, from: LocalDate, to: LocalDate, page: int, pageSize: int | EntryPage |
| `POST /api/v1/fund/initialize` | `initialize` | 登录 + FUND_MANAGE（服务内校验） | Body: EntryRequest | EntryView |
| `POST /api/v1/fund/entries` | `create` | 登录 + FUND_MANAGE（服务内校验） | Body: EntryRequest | EntryView |
| `POST /api/v1/fund/entries/{id}/reverse` | `reverse` | 登录 + FUND_MANAGE（服务内校验） | Body: ReverseRequest；Path: id: UUID | EntryView |

### M13 设备与耗材（24 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/equipment` | `list` | EQUIPMENT_ACCESS | Query: keyword: String, status: EquipmentStatus, category: EquipmentCategory | List<EquipmentView> |
| `GET /api/v1/equipment/{equipmentId}` | `detail` | EQUIPMENT_ACCESS | Path: equipmentId: UUID | EquipmentDetailView |
| `GET /api/v1/equipment/stats` | `stats` | EQUIPMENT_ACCESS | — | StatsView |
| `GET /api/v1/equipment/borrows` | `borrows` | EQUIPMENT_ACCESS | Query: all: boolean | List<BorrowView> |
| `POST /api/v1/equipment/borrows` | `createBorrow` | EQUIPMENT_ACCESS | Body: BorrowCreateRequest | BorrowView |
| `POST /api/v1/equipment/borrows/{borrowId}/cancel` | `cancelBorrow` | EQUIPMENT_ACCESS | Path: borrowId: UUID | BorrowView |
| `GET /api/v1/equipment/tickets` | `tickets` | EQUIPMENT_ACCESS | Query: all: boolean | List<MaintenanceView> |
| `POST /api/v1/equipment/tickets` | `createTicket` | EQUIPMENT_ACCESS | Body: MaintenanceCreateRequest | MaintenanceView |
| `GET /api/v1/equipment/consumables` | `consumables` | EQUIPMENT_ACCESS | Query: keyword: String, lowStockOnly: boolean | List<ConsumableView> |
| `GET /api/v1/equipment/consumables/logs` | `stockLogs` | EQUIPMENT_ACCESS | Query: consumableId: UUID | List<StockLogView> |
| `POST /api/v1/admin/equipment` | `create` | EQUIPMENT_MANAGE | Body: EquipmentRequest | EquipmentView |
| `PUT /api/v1/admin/equipment/{equipmentId}` | `update` | EQUIPMENT_MANAGE | Body: EquipmentRequest；Path: equipmentId: UUID | EquipmentView |
| `POST /api/v1/admin/equipment/{equipmentId}/scrap` | `scrap` | EQUIPMENT_MANAGE | Body: Map<String, String>；Path: equipmentId: UUID | EquipmentView |
| `POST /api/v1/admin/equipment/borrows/{borrowId}/review` | `reviewBorrow` | EQUIPMENT_MANAGE | Body: BorrowReviewRequest；Path: borrowId: UUID | BorrowView |
| `POST /api/v1/admin/equipment/borrows/{borrowId}/checkout` | `checkoutBorrow` | EQUIPMENT_MANAGE | Path: borrowId: UUID | BorrowView |
| `POST /api/v1/admin/equipment/borrows/{borrowId}/return` | `returnBorrow` | EQUIPMENT_MANAGE | Body: BorrowReturnRequest；Path: borrowId: UUID | BorrowView |
| `POST /api/v1/admin/equipment/tickets/{ticketId}/review` | `reviewTicket` | EQUIPMENT_MANAGE | Body: MaintenanceReviewRequest；Path: ticketId: UUID | MaintenanceView |
| `POST /api/v1/admin/equipment/tickets/{ticketId}/start` | `startTicket` | EQUIPMENT_MANAGE | Path: ticketId: UUID；Query: assigneeUsername: String | MaintenanceView |
| `POST /api/v1/admin/equipment/tickets/{ticketId}/resolve` | `resolveTicket` | EQUIPMENT_MANAGE | Body: MaintenanceResolveRequest；Path: ticketId: UUID | MaintenanceView |
| `POST /api/v1/admin/equipment/tickets/{ticketId}/close` | `closeTicket` | EQUIPMENT_MANAGE | Body: MaintenanceCloseRequest；Path: ticketId: UUID | MaintenanceView |
| `POST /api/v1/admin/equipment/consumables` | `createConsumable` | EQUIPMENT_MANAGE | Body: ConsumableRequest | ConsumableView |
| `PUT /api/v1/admin/equipment/consumables/{consumableId}` | `updateConsumable` | EQUIPMENT_MANAGE | Body: ConsumableRequest；Path: consumableId: UUID | ConsumableView |
| `POST /api/v1/admin/equipment/consumables/{consumableId}/adjust` | `adjustStock` | EQUIPMENT_MANAGE | Body: ConsumableStockAdjustRequest；Path: consumableId: UUID | ConsumableView |
| `GET /api/v1/admin/equipment/logs` | `logs` | EQUIPMENT_MANAGE | — | List<OperationLogView> |

### M14 AI 智能体（26 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/ai/models` | `models` | AI_USE | — | List<ModelConfigView> |
| `GET /api/v1/ai/skills` | `skills` | AI_USE | — | List<SkillView> |
| `GET /api/v1/ai/knowledge-bases` | `knowledgeBases` | AI_USE | — | List<KnowledgeBaseView> |
| `POST /api/v1/ai/knowledge-bases/search` | `searchKb` | AI_USE | Body: KbSearchRequest | List<RetrievedChunk> |
| `GET /api/v1/ai/sessions` | `sessions` | AI_USE | — | List<ChatSessionView> |
| `POST /api/v1/ai/sessions/bind` | `bindSession` | AI_USE | Query: businessType: BusinessContextType, businessId: String, businessLabel: String | ChatSessionView |
| `GET /api/v1/ai/sessions/{sessionId}/messages` | `messages` | AI_USE | Path: sessionId: UUID | List<ChatMessageView> |
| `POST /api/v1/ai/chat/stream` | `streamChat` | AI_USE | Body: ChatStreamRequest | SSE 流（text/event-stream） |
| `GET /api/v1/admin/ai/models` | `listModels` | AI_USE | — | List<ModelConfigView> |
| `POST /api/v1/admin/ai/models` | `createModel` | AI_MANAGE | Body: ModelConfigRequest | ModelConfigView |
| `PUT /api/v1/admin/ai/models/{modelId}` | `updateModel` | AI_MANAGE | Body: ModelConfigRequest；Path: modelId: UUID | ModelConfigView |
| `POST /api/v1/admin/ai/models/{modelId}/default` | `setDefaultModel` | AI_MANAGE | Path: modelId: UUID | ModelConfigView |
| `POST /api/v1/admin/ai/models/{modelId}/test` | `testModel` | AI_MANAGE | Path: modelId: UUID | ModelTestResult |
| `GET /api/v1/admin/ai/knowledge-bases` | `listKnowledgeBases` | AI_USE | — | List<KnowledgeBaseView> |
| `POST /api/v1/admin/ai/knowledge-bases` | `createKnowledgeBase` | AI_MANAGE | Body: KnowledgeBaseRequest | KnowledgeBaseView |
| `GET /api/v1/admin/ai/knowledge-bases/{kbId}/documents` | `listDocuments` | AI_USE | Path: kbId: UUID | List<KbDocumentView> |
| `GET /api/v1/admin/ai/documents/{documentId}/segments` | `listSegments` | AI_MANAGE | Path: documentId: UUID | List<KbSegmentView> |
| `POST /api/v1/admin/ai/knowledge-bases/{kbId}/documents` | `addDocument` | AI_MANAGE | Body: KbDocumentCreateRequest；Path: kbId: UUID | KbDocumentView |
| `POST /api/v1/admin/ai/knowledge-bases/{kbId}/documents/upload` | `uploadDocument` | AI_MANAGE | Multipart: file: MultipartFile；Path: kbId: UUID；Query: title: String | KbDocumentView |
| `PATCH /api/v1/admin/ai/documents/{documentId}/enabled` | `toggleDocumentEnabled` | AI_MANAGE | Body: Map<String, Boolean>；Path: documentId: UUID | KbDocumentView |
| `DELETE /api/v1/admin/ai/documents/{documentId}` | `deleteDocument` | AI_MANAGE | Path: documentId: UUID | Void |
| `GET /api/v1/admin/ai/skills` | `listSkills` | AI_USE | — | List<SkillView> |
| `POST /api/v1/admin/ai/skills` | `createSkill` | AI_MANAGE | Body: SkillRequest | SkillView |
| `PUT /api/v1/admin/ai/skills/{skillId}` | `updateSkill` | AI_MANAGE | Body: SkillRequest；Path: skillId: UUID | SkillView |
| `DELETE /api/v1/admin/ai/skills/{skillId}` | `deleteSkill` | AI_MANAGE | Path: skillId: UUID | Void |
| `GET /api/v1/admin/ai/monitor` | `monitor` | AI_MANAGE | — | AiMonitorView |

### M15 管理概览（1 个接口）

| HTTP 方法 + 完整路径 | Controller 方法 | 权限（方法级；实际生效） | 请求要点 | 响应 data 模型 |
|---|---|---|---|---|
| `GET /api/v1/admin/overview` | `overview` | 角色 TEACHER/CORE_STUDENT（仅 /api/v1/admin/** URL 门，无独立权限） | — | OverviewView |

---

> 表中权限为**有效口径**：解析脚本逐 Controller 方法匹配"方法级注解 → 同类其他重载 → `SecurityConfig` 的 permitAll / 登录 / `/api/v1/admin/**` 角色门 → Service 方法 `@PreAuthorize` → 方法内显式校验"，再做人工复核；源码级权限标注见 §4.4。所有 Controller 都位于 `backend/src/main/java/cn/openlims/platform/` 的 `*.controller` 包（子包 `admin`、`publicsite`、`ai` 等），所有路径以 `/api/v1` 为前缀。

---

## 2. 业务模块、核心 Service 与关键机制

### 2.1 模块 → 核心 Service → 关键依赖 / 机制 → 迁移注意

| 模块 | 核心 Service（`@Transactional` 方法数） | 关键依赖 / 机制 | 迁移注意（RuoYi 视角） |
|---|---|---|---|
| **M1 认证与会话** | `identity.AuthService`、`identity.JwtTokenService` | `SecurityFilterChain` + `oauth2ResourceServer`（HS256）；BCrypt(12)；access JWT 15m（claims：sub 账号 UUID、role、iss=openlims-api）；refresh token 仅存 HttpOnly cookie、库内 SHA-256 + 轮换 + `@Lock` 锁；rememberMe 12h/30d；`changePassword`/`resetPassword`（默认 `OpenLIMS521`）撤销该账号全部 refresh；每次请求按 subject 回查账号并检查 `enabled`，authorities = `ROLE_<Role>` + `role.permissions()` | **最高优先级决策**：RuoYi 默认 token/Redis/LoginUser 与现有 JWT+refresh cookie 不兼容。推荐保留现有认证协议与前端 `authApi.js`，用 RuoYi 的 `UserDetailsService`、`PasswordEncoder` 与 `@PreAuthorize` 做适配层；若改用 RuoYi token，必须连带改前端会话管理与 401 处理。BCrypt 哈希两栈兼容，账号无需重置密码。 |
| **M2 公开门户与主页 CMS** | `publicsite.PublicShowcaseService`、`publicsite.cms.HomepageContentService`、`HomepageModelStorageService`、`SponsorLogoStorageService` | 匿名只读聚合首页/项目/成员/排行榜/动态；`homepage_content` 用 LONGTEXT 存整页 JSON（`HomepageContentView` 校验后写入）；`HomepageModelController` 上传 GLB 模型 + `GET .../model` 返回二进制；`SponsorLogoController` 上传 logo + `GET .../image` 返回图片；写操作 `CONTENT_MANAGE`；无缓存层，直接查多表 | 公开接口全部 `permitAll`，是**无需登录即可验收**的切片；二进制响应不要被 RuoYi 的统一 JSON 包装；上传目录/URL 保持可访问；CMS 的整页 JSON 不要拆成 RuoYi 代码生成 CRUD。 |
| **M3 成员档案与成员管理** | `member.MemberProfileService`（17）、`MemberAvatarStorageService` | 档案、头像上传/读取、展示设置（精选项目/竞赛）、转正后首次补全、管理端创建核心学生账号/改资料；成员状态仅 `TRIAL`/`OFFICIAL` 可选；`@Lock` 成员档案；与 `accounts`、`recruitment_applications` 强关联；`PROFILE_SELF_EDIT`/`MEMBER_MANAGE` | 与 RuoYi `sys_user` 职责重叠：**建议保留 `accounts`/`member_profiles` 业务表**，仅在其上桥接 `sys_user`（或自定义 `UserDetailsService` 读 `accounts`），不要把档案字段硬塞进 `sys_user` 后再改所有查询。 |
| **M4 招新 / 表单 / 面试 / 新手任务** | `recruitment.RecruitmentService`（17）、`InterviewScheduleService`（12）、`InterviewRetentionService`、`RecruitmentPortfolioStorageService`、`recruitment.form.RecruitmentFormService`、`task.OnboardingTaskService`、`OnboardingTaskIssuerService`、`TaskOnboardingGate`、`TaskService` | 主流程 `SIGNUP → SCREENING → INTERVIEW → SKILL_TEST → FORMAL_MEMBER`；面试场次/面试官/预约/叫号状态机 + 行锁；表单草稿/发布版本/附件上传/提交（V23）；新手任务是**全实验室共享的一个大任务**，管理员增删子任务即时生效，驳回后 24h 重交窗口，到期可按人延长截止（唯一解锁动作），转正调 `RecruitmentService.convertApplicantToMember`；VISITOR 走 `RECRUITMENT_SELF_VIEW/EDIT`；`InterviewRetentionScheduler` 清理过期场次 | **跨域耦合最重**：招新与任务/积分/通知/成员档案/文件全部交叉。RuoYi 侧建议保留 `RecruitmentService` 为业务内核、Controller 薄封装；注意 VISITOR 角色（公开注册自动成为 VISITOR 账号）；不要改阶段枚举与已停用的 PROBATION。 |
| **M5 任务与悬赏** | `task.TaskService`（27）、`BountyService`（16）、`TaskSettlementService`、`TaskSettlementScheduler`、`OnboardingTaskService`、`TaskOnboardingGate` | 三类任务 `ONBOARDING/STANDARD/BOUNTY`；状态 `DRAFT/PUBLISHED/CLOSED`，领取 `PENDING/SUBMITTED/APPROVED/REJECTED/ABANDONED`；新手任务转正、标准任务按等级条件/指定个人发放、子任务进度、统一审核；悬赏自主接取（人数上限/不限）、**最先完成 m 人获奖、驳回顺延**、线下履约 `待发放→已发放→已领取`（成员确认）；`TaskRepository` 悲观锁；结算只发 `APPROVED`，任务级 `points_settled_at` 条件更新认领 + 每人来源编号唯一幂等；`@Scheduled(cron="0 5 * * * *", zone="Asia/Shanghai")`；调 `PointService`、`NotificationService` | 并发与结算是最易回归点（H2 不能验证 InnoDB 行锁；V11–V16 已上线）。RuoYi 若用 Quartz：保时区、保留"服务层幂等 + 条件更新"，不要把结算做成 Quartz 独占；MyBatis 改写时保留 `FOR UPDATE`/`@Lock` 等价。 |
| **M6 积分** | `points.PointService`（10） | `point_grants`（发放/撤销，含来源类型与来源编号、`request_key`/`request_fingerprint` 幂等，竞赛/项目来源外键）+ `point_entries`（账本分录）；手工发放/撤销；`ownSummary`、`publicSummary`、`publicRankings`、`dailyPoints`、`leaderboard(period=TOTAL/DAY/WEEK/MONTH/YEAR)`；来源 `STANDARD/BOUNTY/ONBOARDING/COMPETITION/PROJECT`；`PointEntryRepository` 含原生 SQL | 被任务结算/竞赛/项目写入；公开榜无需登录；账本不可简单改 CRUD，幂等键与唯一约束必须保留；原生聚合 SQL 迁 MyBatis 时逐个核对口径。 |
| **M7 项目团队** | `project.ProjectTeamService`（11）、`ProjectCoverStorageService` | 团队/成员/阶段目标/所需技能/管理员/封面、项目截止日期（进入日程）；`@Lock` 项目团队；公开项目接口；`PROJECT_MANAGE` 管理、成员可建/改自己的团队 | 与日程、公开门户、积分来源（`project_id`）联动；封面文件迁移。 |
| **M8 竞赛 / 成果 / 新闻** | `achievement.AchievementService`（27）、`AchievementFileStorageService`、`CompetitionRepository`（`@Lock`） | 竞赛、竞赛图片、参赛者、报名附件、证书、新闻（外部引用）、审核/展示；`COMPETITION` 来源进入日程/积分；公开成果接口；`ACHIEVEMENT_MANAGE` 审核、成员可报名/维护自己的竞赛、`CONTENT_MANAGE` 管新闻 | 文件类型多（图片/PDF/证书）、聚合写多；保留 `AchievementService` 内核；公开接口属 M2 但依赖本模块表。 |
| **M9 讨论板** | `discussion.DiscussionService`（12） | 帖子/回复/点赞/公告/置顶/内容编号/作者贡献；`GET` 讨论允许匿名（带可选认证），写操作需 `TEACHER/CORE_STUDENT/MEMBER` 或 `DISCUSSION_ACCESS` 等；`@Lock` 不多但有事务写 | 公开读 + 可选 Bearer 的接口要允许匿名通过，且登录时能拿到身份；RuoYi 过滤器要支持 `permitAll` 下的可选认证。 |
| **M10 站内通知与 Melina 可见性** | `notification.NotificationService`（7）、`MelinaVisibilityService`（4） | 站内通知，被招新/任务/悬赏/成果/积分等模块内部调用；Melina（通知吉祥物）按角色/账号的可见性（`melina_role_visibility` / `melina_account_visibility`）与偏好（V19）；分页/未读数等 | RuoYi 的 `sys_notice` 是公告，不等于本项目站内通知；保留 `notifications*` 表与服务；通知是多个切片的公共依赖，**服务内核要早于各业务切片落地**。 |
| **M11 全局 / 个人日程** | `deadline.DeadlineService` | 聚合任务（新手/标准/悬赏）、竞赛、项目截止日期为公开倒计时 `publicDeadlines` 与个人 `ownDeadlines`（成员）；来源类型 `SourceType` | 纯读聚合、跨表；个人日程非成员 403；注意时区/截止时间口径与前端展示。 |
| **M12 实验室基金** | `fund.FundService` | `fund_accounts`（单账户 `LAB`）+ `fund_entries`；初始化/收入/支出/冲正（`OPENING/INCOME/EXPENSE/REVERSAL`）；`TransactionTemplate.execute` + 账户悲观锁 + `requestKey` 重放 + 请求指纹；余额不足/重复冲正/已撤销等 409；`FUND_MANAGE` 记账，普通成员可看摘要/明细（VISITOR 403） | 强一致账本，RuoYi 无对应；MyBatis 化时保住事务边界与锁顺序（先锁账户再读）；期初 `LAB` 账户行必须保留。 |
| **M13 设备与耗材** | `equipment.EquipmentService`（27）、`EquipmentDataInitializer` | 设备台账、借用申请→审批→领用→归还（完好/异常转维修）、维修工单、耗材台账/出入库/低库存、设备操作日志与库存流水；`@Lock` 设备/耗材；`EQUIPMENT_ACCESS` 借用/查看、`EQUIPMENT_MANAGE` 管理；AI 工具可查询设备/借用/维修/耗材（`BusinessContextType`）；启动时按 `count()==0` 写入演示设备/耗材 | 状态机与库存流水复杂（27 个事务方法）；与 AI 工具调用、通知、用户档案交叉；**演示种子不能带入生产**（应改为可选/迁移脚本或配置开关）。 |
| **M14 AI 智能体** | `ai.AiAgentService`、`AiKnowledgeService`（11）、`AiSkillService`（7）、`DocumentParserService`、`OpenAiCompatibleClient`、`AiDataInitializer` | 模型配置（`DEEPSEEK/QWEN/OPENAI_COMPATIBLE`，LLM/EMBEDDING）、知识库/文档上传解析/分块/检索/引用、skills 同步/启停、会话/消息、tool invocations、kb_invocations；原生 `java.net.http.HttpClient`（connectTimeout 15s）调用 `{baseUrl}/chat/completions`（tools/tool_choice=auto）；流式为 POST `/api/v1/ai/chat/stream` + `SseEmitter`，按片段输出；文档解析自研（Markdown/TXT/CSV/docx 的 zip+xml、基础 PDF 文本）；启动 seed 模型模板、知识库与 `kb-seed/*.md`、`skills/*.md` | **不建议套 RuoYi 代码生成**；保留 AI 内核包，仅在外围接 RuoYi 鉴权/菜单；注意 SSE 与 Bearer、异步线程 SecurityContext、响应包装截断、超时/取消；外部 API key 走配置/密文，不入库到代码；`AI_USE`/`AI_MANAGE` 权限。 |
| **M15 管理概览** | `administration.AdminOverviewService` | 聚合 7 项待办计数（报名初筛、面试、新手任务审核、任务审核、悬赏履约、成果审核等，`OverviewItem{key,label,hint,count,href}`、`OverviewView{totalPending,generatedAt}`）；跨表 `count`；仅 `/admin/**` 角色门 | 放最后：依赖各业务域状态口径一致；统计 SQL 迁 MyBatis 后逐项对数。 |

> 规模提示：`AchievementService`/`TaskService`/`EquipmentService` 各约 27 个事务方法，`RecruitmentService` 17、`MemberProfileService` 17、`BountyService` 16、`DiscussionService` 12、`InterviewScheduleService` 12、`ProjectTeamService` 11、`AiKnowledgeService` 11、`PointService` 10；Service 内部还常调用其他 Service（`TaskService`↔`OnboardingTaskService`、`TaskSettlementService`→`PointService`、`RecruitmentService`→`MemberProfileService`/`OnboardingTaskIssuerService`、`AiAgentService`→设备/耗材/借用查询），**Service 不是彼此独立的 CRUD，迁移应按"领域内核 + 薄 Controller"拆，而不是按表生成**。

### 2.2 跨模块机制清单

| 机制 | 现状（证据） | RuoYi 迁移提示 |
|---|---|---|
| **事务与悲观锁** | `@Lock(LockModeType.PESSIMISTIC_WRITE)` 出现在 10 个 Spring Data Repository：`TaskRepository`、`MemberProfileRepository`、`RefreshTokenRepository`、`RecruitmentFormConfigRepository`、`InterviewSessionRepository`、`ProjectTeamRepository`、`CompetitionRepository`、`FundAccountRepository`、`EquipmentRepository`、`ConsumableRepository`；另有 `@Query(nativeQuery=true)`/`JdbcTemplate` 聚合与批量更新（任务、积分、基金、概览等）；`TaskSettlementService` 用条件 UPDATE 认领任务结算。 | RuoYi 默认 MyBatis + `@Transactional`。**锁语义不会自动跟随**：把 `@Lock` 方法改写为 `SELECT ... FOR UPDATE`（或保留 JPA 混用），并保证"锁—读—判断—写"在同一事务；`@Transactional` 自调用失效、异步/调度线程需单独开事务。**必须用 MySQL 8/InnoDB 做并发验收**（接取、结算、顺延、基金记账、面试叫号）。 |
| **认证与会话** | 见 M1。access JWT 15m 仅存前端内存；refresh cookie `HttpOnly`（prod `Secure`；dev 非安全）；DB `refresh_tokens` 存哈希、轮换、可撤销；刷新用 `@Lock` 防并发重放；`logout` 仅靠 cookie；`rememberMe` 控制 12h/30d；无 Redis。 | 若沿用现有 token：RuoYi 侧提供 `JwtAuthenticationFilter` 等价物或自定义 `ResourceServer` 配置，`/api/v1/auth/{login,register,refresh,logout}` 必须 `permitAll`。若切 RuoYi token：需重写 `authApi.js`、401 刷新、cookie 失效逻辑与 `logout`；不要把"access 存内存"误改成 localStorage（XSS 面）。`SameSite`/CORS `credentials` 与本地端口需核对。 |
| **RBAC 与权限字符串** | 4 角色硬编码权限集（见附录 B.1）；22 个权限字符串；`@PreAuthorize` 多数在 Service；`/api/v1/admin/**` URL 门覆盖整个 admin 包（`TEACHER`/`CORE_STUDENT`）；前端不消费菜单接口。 | 可把 22 个 `Permission` 枚举名原样映射为 RuoYi `sys_menu.perms`/`@ss.hasPermi('...')`，4 角色映射为 `sys_role`（`TEACHER`、`CORE_STUDENT` 在 `sys_role.role_key` 尽量同名）；`/admin/**` 门要保留（或给 15 个仅靠 URL 门的接口显式补权限）。**RuoYi `@DataScope` 按部门不适用**：本项目数据范围是"角色 + 本人 + 公开"，不要硬套部门数据权限。 |
| **定时任务** | `TaskSettlementScheduler`（`@Scheduled(cron="${openlims.task.settlement.cron:0 5 * * * *}", zone="Asia/Shanghai")`；仅触发不持事务，逐任务调用事务方法，失败下周期重试）；`InterviewRetentionScheduler`（`${openlims.retention.interview-cleanup-cron:0 17 * * * *}`，UTC）。`OpenLIMSApplication` 有 `@EnableScheduling`。 | 可继续用 Spring `@Scheduled`（最简单、行为不变），不必上 Quartz；若入 `sys_job`，禁止在 Quartz 方法里包整批大事务，需保留逐任务事务 + 幂等 + 时区；部署多实例时需防重（现状单实例；RuoYi 集群需分布式锁/选主）。 |
| **文件上传与存储** | 6 个存储服务（成员头像、项目封面、成果/竞赛文件、招新作品集、首页模型、赞助商 logo）；文件名随机化；DB 只存元数据；prod 目录 `/var/lib/openlims/uploads/{members,projects,achievements,recruitment,homepage-models,sponsors}`；`MultipartFile`；`spring.servlet.multipart.max-file-size=20MB`、`max-request-size=80MB`；图片 WebP 用 `imageio-webp`；所有上传接口是 `multipart/form-data`（如 `file`、`avatar`、`cover`、`model`、`logo`、`images`、`certificate` 等，字段名以各 Controller 参数为准，见 §1.2）。 | 保留磁盘目录与既有文件（只迁路径/配置，不重写入库）；RuoYi 上传默认可配本地路径，但**不要换生成文件名/URL 前缀**，否则历史数据打不开；注意静态资源权限（公开的 logo/模型/公开成员头像、报名附件私密）；`multipart` 限额与 Nginx 上限同步；备份/恢复纳入部署手册。 |
| **SSE 与外部 AI 调用** | `SseEmitter` 仅在 `AiAgentService`/`AiChatController`；`POST /api/v1/ai/chat/stream`，请求头 `Accept: text/event-stream`、`Authorization: Bearer`；事件含 `event:`/`data:` 行；`OpenAiCompatibleClient` 用 JDK `HttpClient` 调外部 LLM；工具调用/知识库引用会落库；无重连。 | 网关/Nginx 关闭代理缓冲、超时需覆盖长回答；RuoYi 的 token 过滤器必须对 `POST` + `text/event-stream` 放行并保留 AsyncContext 的 SecurityContext；统一异常包装不得把手动写的 SSE 再包 JSON；配额/密钥/超时/熔断要配置化。 |
| **响应包装与异常** | 成功 `ApiResponse{data, meta{apiVersion, generatedAt}}`；错误 `GlobalExceptionHandler.ErrorResponse{message, fields, timestamp}`；业务冲突 409、校验 400 + `fields`、401 refresh、403 权限。 | RuoYi `AjaxResult`/`TableDataInfo` 是 `{code,msg,rows,total}` / `{code,msg,data}`；**与现有契约不同**。推荐在 `/api/v1/**` 保留旧包装（自定义 `@RestControllerAdvice` 与返回体），RuoYi 后台自身 API 用 RuoYi 约定，二者可共存；若统一成 RuoYi 约定则前端三处 API 客户端都要改。 |
| **数据初始化** | 6 个 `ApplicationRunner`，见 §2.3。 | 迁移时不要让 H2/dev 的 seeder 在 prod 生效；把 `RecruitmentFormInitializer`、`EquipmentDataInitializer`、`AiDataInitializer` 的必要部分改为幂等的迁移/启动任务（可配置开关），并验证重复启动不重复插入。 |
| **操作留痕** | 悬赏履约记录操作者与时间；设备操作/库存流水；任务状态与审核记录；积分发放/撤销账本；面试状态与结果；无全局 AOP 审计日志（未见 `sys_oper_log` 等价物）。 | 若上 RuoYi `@Log`/操作日志可加分，但不要以 AOP 替代业务流水表；现有财务/履约/库存记录是业务证据，必须保留。 |

### 2.3 启动数据初始化（Java 层，必须逐项决定去留）

| 顺序 / 类 | 触发条件 | 行为 | 迁移建议 |
|---|---|---|---|
| `BootstrapDataConfig` `@Order(100)` | `openlims.security.bootstrap.enabled=true`（dev 默认 true） | 建 `teacher`/`core`/`member` 演示账号与示例项目；密码 `OpenLIMS-Teacher-2026!`、`OpenLIMS-Core-2026!`、`OpenLIMS-Member-2026!` | **生产必须关闭**（prod 已 false）；不要迁入 RuoYi 初始化 SQL。 |
| `DemoContentSeeder` `@Order(200)` | `bootstrap.enabled=true` 且 `demo-content=auto/true`（auto 仅 H2） | 用 `COMPLETION_MARKER` 保证只跑一次，生成成员/项目/任务/悬赏/成果/讨论等演示数据 | 应丢弃；如 QA 需要，改为独立 profile/脚本，禁止在生产候选库运行。 |
| `InitialAdminBootstrapConfig` | `openlims.security.initial-admin.enabled=true`（默认 false；prod 走环境变量） | 幂等创建首个 `TEACHER` 管理员（默认 `member-code=T-001`） | 可保留为部署引导（首启创建 RuoYi 管理员或映射为 `sys_user`）；注意别与 RuoYi 默认 `admin` 重复。 |
| `RecruitmentFormInitializer` `@Order(200)` | 无条件 | 调 `RecruitmentFormService.initialize()` 初始化报名表单配置 | **必须保留**（否则 `/recruitment/form` 配置为空、报名页异常）；确保与 V23 配套且幂等。 |
| `EquipmentDataInitializer` `@Order(210)` | 无条件；`lab_equipments.count()==0` 才 seed 设备，`lab_consumables.count()==0` 才 seed 耗材 | 写入硬编码演示设备/耗材 | **不应在生产无条件写入**：改为配置开关（默认生产关）或独立 seed 迁移/运维脚本；否则新库一启动就带演示设备。注意"空表才写"逻辑：若历史库已有数据不受影响。 |
| `AiDataInitializer` `@Order(220)` | 无条件；按"空则 seed"策略 | 空则写 DeepSeek/通义千问模型模板（不硬编码 key，走环境变量或页面配置）；按名找/建"实验室设备与安全规程知识库"（360/40 分块）并 ingest `classpath:kb-seed/*.md`（按文件名跳过已存在、标题取首个 `#`）；`skillService.syncFromSkillsDirectory()` 扫仓库 `skills/` 或 `../skills/*.md` 同步（同名不覆盖；现有 `consumable-restock-audit.md`、`equipment-borrow-review.md`、`equipment-fault-triage.md`） | **AI 模块要保留**：模型模板、默认知识库与 seed 文档、skills 是 AI 开箱即用的一部分；迁移后需保证 classpath 资源与 skills 目录随应用发布；生产是否自动注入模型配置需评审（可能只留空壳让管理员配置）。 |

### 2.4 配置 / 部署差异（迁移必须对齐）

- **技术栈现状**：Spring Boot **4.1.1**、Java **21**、Maven；Spring Web / Validation / Security / OAuth2 Resource Server / Data JPA / Actuator / H2 / MySQL Connector-J / Flyway（+flyway-mysql）/ `imageio-webp` / OWASP Java HTML Sanitizer；**Jackson 3**（`tools.jackson`）；未引入 Redis、MyBatis、Quartz、springdoc。前端 Vue **3.5** + Vite **8** + Tailwind **4** + vue-router **5** + Tiptap 3 + Three.js + Motion，Node ≥22.13。
- **版本风险（选型先定）**：若依上游主线的常见基线是 Spring Boot 2.5.x/Java 8（RuoYi-Vue）或 Spring Boot 3.x/Java 17（RuoYi-Vue-Plus / 社区 3.x、4.x 分支），与本项目 **Spring Boot 4.1.1 / Java 21 / Jackson 3** 存在代差。开工前必须确认所选若依分支能跑在 Java 21 上（或确定升级到 Boot 3.x 的基线），**不要为了套模板把现有代码降级到 Java 8/Boot 2.5**；MyBatis 与 JPA 可在同一 Boot 里共存，但版本必须由 BOM 管理。
- **配置**（`application.yml` dev / `application-prod.yml` prod）：dev 默认 H2 文件库 `./data/openlims`（`AUTO_SERVER=TRUE`）、`ddl-auto=update`、**Flyway 关闭**、端口 8080、Actuator 仅 `health,info`；prod 为 MySQL 8、Hikari（max 10、min-idle 2、conn-timeout 20000）、`ddl-auto=validate`、Flyway 开（`baseline-on-migrate`、`baseline-version=1`、`classpath:db/migration`）；`storage` dev 在 `./data/...`、prod 在 `/var/lib/openlims/uploads/...`；JWT `issuer=openlims-api`、access TTL `PT15M`；`refresh.session-ttl=PT12H`、`remembered-ttl=P30D`、`secure-cookie` dev false/prod true；CORS 允许 localhost/127.0.0.1 任意端口（prod 需按实际域名复核）；`bootstrap.enabled` dev true/prod false；`initial-admin.enabled` 默认 false；`task.settlement.enabled=true`、cron `0 5 * * * *`；面试清理 cron `0 17 * * * *`。
- **数据访问**：Spring Data JPA + 少量原生 SQL/`JdbcTemplate`；RuoYi 默认 MyBatis。两套 ORM 并存可行（JPA 管既有实体，MyBatis 管新后台/报表），但事务管理器与锁要统一；迁移阶段不建议"一次性把所有 JPA 改 MyBatis"。
- **缓存/会话**：现状无 Redis。RuoYi 默认强依赖 Redis 存 token/验证码/缓存——若要上 RuoYi 默认栈，需新增 Redis 组件与运维；若保留现有 JWT/refresh，可暂不引入 Redis（或仅用于 RuoYi 自带功能）。这是基础设施层面的隐含成本，需在方案里写明。

---

## 3. 数据库迁移 V1–V25：模块 / 表 / MySQL 专用点 / 必须保留的种子

文件位于 `backend/src/main/resources/db/migration/`，共 **29 个脚本、67 张业务表**（含 V7_1、V7_1_1、V7_1_2 三个子版本；V1 建 21 张、V2 1、V4 2、V6 1、V7 8、V7_1 1、V7_1_2 2、V8 2、V11 5、V16 1、V17 1、V19 1、V21 2、V23 4、V24 6、V25 9）。**Flyway 只在 prod 启用；测试用 H2 且关闭 Flyway，脚本没有自动化测试；V11/V12 已在生产应用，禁止修改**（AGENTS 约定：只能新增 V13+，且对历史结构"缺什么补什么"用幂等 DDL）。

| 版本（文件） | 模块 / 用途 | 新建表或结构变更 | MySQL 专用点 / 数据回填与种子（★=必须保留） |
|---|---|---|---|
| **V1** `baseline_schema` | 基线：账号、成员档案、招新申请、项目团队、竞赛成果、新闻、首页内容 | 21 表：`accounts`、`member_profiles`、`member_achievement_records`、`member_project_records`、`member_skill_tags`、`project_teams`、`project_required_skill_tags`、`project_stage_goals`、`project_team_administrators`、`project_team_members`、`achievement_news`、`competitions`、`competition_images`、`competition_participants`、`homepage_content`、`recruitment_applications`、`recruitment_existing_skills`、`recruitment_intended_tags`、`recruitment_interest_directions`、`recruitment_suggested_tags`、`recruitment_status_history` | ENUM（role、stage、status 等）、`BINARY(16)` UUID 主键/外键、`DATETIME(6)`、`LONGTEXT`、utf8mb4 排序规则、CHECK 约束。`// 迁移必须沿用这些表，不做 ORM 重建` |
| **V2** `persistent_refresh_tokens` | 认证：刷新令牌 | `refresh_tokens`（1） | token 存 SHA-256；`@Lock` 轮换；保留历史会话不迁（可让用户重新登录），但表结构要在。 |
| **V3** `visitor_account_identifiers` | 认证/成员：访客账号标识 | `accounts.username` 放宽到 `VARCHAR(190)` | 仅 ALTER；MySQL 特定 `MODIFY COLUMN`。 |
| **V4** `member_profile_showcase` | 成员展示：精选项目/竞赛 | `member_featured_projects`、`member_featured_competitions`（2） | FK/唯一键。 |
| **V5** `recruitment_contact_details` | 招新：联系方式拆分回填 | `recruitment_applications` 增加/回填 email、phone 等（保留 `contact`） | `UPDATE` + `REGEXP`/`LIKE` 回填：email=LOWER(TRIM(contact)) 当含 `@` 且像域名；phone=TRIM(contact) 当匹配 `^[+]?[0-9][0-9 -]{6,24}$`；★回填结果必须随库迁移，不要重跑丢失。 |
| **V6** `recruitment_showcase_and_technical_answers` | 招新：作品集图片与技术问答 | `recruitment_portfolio_images`（1）；申请字段扩充 | 文件元数据（原文件名/存储名/类型/大小）；作品集文件本身在磁盘。 |
| **V7** `interviews_notifications_discussions` | 面试、通知、讨论板 | 8 表：`notifications`、`interview_sessions`、`interview_session_interviewers`、`interview_bookings`、`discussion_posts`、`discussion_replies`、`discussion_post_likes`、`discussion_reply_likes` | ENUM 状态、UUID/BINARY(16)；讨论内容 `LONGTEXT`。 |
| **V7_1** `discussion_content_numbers` | 讨论：内容编号 | `discussion_content_numbers`（1） | ★回填 `content_number`（从历史帖子/回复生成，保证展示序号连续）。 |
| **V7_1_1** `discussion_announcements_and_pins` | 讨论：公告与置顶 | `discussion_posts` 增 `announcement`、`pinned`、`pinned_at` | 仅 ALTER（`BOOLEAN`/`DATETIME(6)`）。 |
| **V7_1_2** `melina_visibility` | 通知/Melina：可见性 | `melina_role_visibility`、`melina_account_visibility`（2） | ★种子：四角色默认可见（`INSERT IGNORE ... TRUE`），否则 Melina 默认不可见。 |
| **V8** `points_ledger` | 积分：发放与账本分录 | `point_grants`、`point_entries`（2） | 金额定点/唯一键/来源字段；初始无数据。 |
| **V9** `interview_waitlist_decision` | 招新：人工面试决定（通过/拒绝/候补） | `recruitment_applications` 增 `interview_decision ENUM('PASSED','REJECTED','WAITLIST')`、`interview_decision_interviewer_names`、`interview_decision_opinion` | ★**回填**：`interview_passed=1 → PASSED`、`=0 → REJECTED`、其余 `NULL`；历史决定必须保留。 |
| **V10** `manual_interview_result_pending` | 招新：人工面试结果"待定"标记 | `recruitment_applications` 增 `interview_result_pending BIT NOT NULL DEFAULT 0` | 仅 ALTER；`BIT` 类型。 |
| **V11** `task_module` | 任务：任务/子任务/发放规则/分配/子任务进度 | 5 表：`tasks`、`task_subtasks`、`task_audience_rules`、`task_assignments`、`task_subtask_progress` | **已上线，禁止修改**；ENUM（task_type=ONBOARDING/STANDARD 当时）、JSON？以 LONGTEXT 存富文本；**注意：V11 不建模板表**（`onboarding_task_template*` 从未存在于迁移链）。 |
| **V12** `retire_probation_stage` | 招新：停用 PROBATION 阶段 | 临时表 + 状态历史 + `UPDATE` 阶段映射；不改 DB ENUM | ★**数据回填/状态迁移**：`PROBATION → SKILL_TEST`，以系统身份（UUID 全 0 的 `system` 账号）写 `recruitment_status_history`；ENUM 保留旧值仅供读取。已上线禁止改。 |
| **V13** `subtask_submission` | 任务：子任务提交内容 / 截止与时长 | `tasks` 增 `duration_days`、`task_assignments` 增 `due_date`、子任务 `content_html`；`DROP/ALTER` 防御性清理遗留模板表与 `template_synced_at` | 用 `information_schema` 探测 + 动态 DDL（幂等"缺什么补什么"）；含 `DROP TABLE IF EXISTS onboarding_task_template*`（链上从未建，属清理）；MySQL 专用。 |
| **V14** `task_settlement` | 任务：到期结算与延长截止 | `tasks.points_settled_at`、`task_assignments.due_date_extended_*` 等；回填历史 STANDARD 任务 `points_settled_at` | ★回填防重复结算；条件更新认领 + 唯一来源编号幂等。ENUM `task_type` 此时仍两类，V15 扩充。 |
| **V15** `bounty_task` | 任务：悬赏类型 | `tasks.task_type` ENUM 追加 `BOUNTY`；`task_assignments.source` 追加 `CLAIM`；动态加 `headcount_limit`、`prize_slots`、`prize_description`、`completion_rank`、`prize_awarded` 等；奖金份额不变量 | ★**ENUM 只能在末尾追加**（MySQL ENUM 序兼容）；动态列探测 + `PREPARE/EXECUTE`；CHECK 约束；`BINARY(16)`。 |
| **V16** `bounty_prize_fulfillment` | 任务：悬赏线下奖金履约台账 | `bounty_prize_fulfillments`（1）；`INSERT IGNORE` 回填 | ★**回填**：为每个 `task_type='BOUNTY' AND prize_awarded=TRUE` 的 assignment 建 `PENDING` 履约记录（`UUID_TO_BIN(UUID())`、`UTC_TIMESTAMP(6)`）；★`CHECK` 约束、ENUM 状态。 |
| **V17** `applicant_qualification_and_resubmission_deadline` | 招新：报名者自填正式成员资料、技能标签；任务：驳回重交窗口 | `recruitment_applications` 增 `member_code` + 唯一索引 `uq_recruitment_applications_member_code`；`recruitment_member_skill_tags`（1）；`task_assignments.resubmission_deadline_at`（驳回后 24h） | 仅新增字段/索引/表，不修改 V11–V16；`information_schema` 探测 + 动态 DDL；无数据回填。 |
| **V18** `member_profile_code_nullable` | 成员：`member_code` 允许为空（转正后补全） | `member_profiles.member_code` 改可空（及唯一索引处理） | 仅 ALTER；与"转正后首次补全"流程配套。 |
| **V19** `notification_mascot_preferences` | 通知：Melina 偏好设置 | `notification_mascot_preferences`（1） | 按键/账号存储偏好；无种子。 |
| **V20** `point_grant_sources` | 积分：来源绑定与幂等 | `point_grants` 动态加 `competition_id`、`project_id`（FK→`competitions`/`project_teams`，`ON DELETE SET NULL`）、`source_entity_reference`、`source_name`、`request_key`、`request_fingerprint`；`UNIQUE uk_point_grants_request(request_key)` | 动态列探测 + 幂等键；**无回填**，旧行新列保持 NULL（旧数据、证据与任务来源编号不变）。 |
| **V21** `lab_fund` | 基金：账户与流水 | `fund_accounts`、`fund_entries`（2） | ★**种子**：`INSERT IGNORE INTO fund_accounts(id) VALUES ('LAB')`（期初余额不猜、不导入，由管理员初始化）；★保留该行，否则基金接口无账户。 |
| **V22** `competition_registration` | 竞赛：报名附件与结果 | `competitions` 动态加 `result_status`、`registration_stored_name/original_name/content_type/size_bytes` | 动态加列；附件文件在磁盘（证书等）。 |
| **V23** `recruitment_form` | 招新：可配置报名表单（版本化） | 4 表：`recruitment_form_versions`、`recruitment_form_config`、`recruitment_form_attachments`、`recruitment_form_submissions` | 与 `RecruitmentFormInitializer` 配套（启动初始化表单配置）；附件文件在磁盘；`@Lock` 表单配置行。 |
| **V24** `equipment_and_consumables` | 设备与耗材 | 6 表：`lab_equipments`、`equipment_borrow_requests`、`equipment_maintenance_tickets`、`lab_consumables`、`consumable_stock_logs`、`equipment_operation_logs` | 与 `EquipmentDataInitializer` 配套（空表 seed 演示设备/耗材，生产需关）；库存流水/操作日志是审计数据。 |
| **V25** `ai_agent_platform` | AI 智能体平台 | 9 表：`ai_model_configs`、`ai_knowledge_bases`、`ai_kb_documents`、`ai_kb_segments`、`ai_skills`、`ai_chat_sessions`、`ai_chat_messages`、`ai_tool_invocations`、`ai_kb_invocations` | 与 `AiDataInitializer` 配套（模型模板、知识库、kb-seed、skills）；API key 加密/脱敏存储（以现有实现为准）；向量/分段字段结构迁移时原样保留。 |

### 3.2 迁移时的数据保全清单（不可丢 / 不可重算）

1. **结构性种子**：`fund_accounts('LAB')`（V21）、`melina_role_visibility` 四角色默认行（V7_1_2）、`fund_entries` 全部历史账本、`point_grants/point_entries` 全部流水、`bounty_prize_fulfillments` 全部履约台账（含 PENDING 回填与已发放/领取记录）。
2. **回填/迁移产生的历史数据（8 个脚本）**：V5 的 email/phone、V7_1 的 `content_number`、V7_1_2 的 Melina 角色可见性种子、V9 的 `interview_decision`（PASSED/REJECTED）、V12 的 `PROBATION → SKILL_TEST` 状态与 `recruitment_status_history` 的系统操作记录、V14 的 `points_settled_at`、V16 的履约记录、V21 的 `LAB` 账户行。`V17`（技能标签/重交窗口）、`V18`（`member_code` 可空）、`V20`（积分来源/幂等键）、`V22`（竞赛报名附件列）仅结构变更、无回填；迁移后旧行新列保持 NULL 是正常状态。
3. **磁盘文件**（不在 SQL 里）：`/var/lib/openlims/uploads/{members,projects,achievements,recruitment,homepage-models,sponsors}` 全部文件 + 随机文件名映射；`skills/*.md`、`kb-seed/*.md` 资源。
4. **枚举旧值不能删**：`RecruitmentStage.PROBATION`、`MemberStatus.CANDIDATE/PAUSED/EXITED`、以及 ENUM 中可能存在的历史状态；RuoYi 侧若用字典/枚举转换，必须保留只读反序列化。
5. **不要用 RuoYi 的 `ry_*.sql`/`quartz.sql` 覆盖或重建上述表**；若依自带表与业务表**分 schema 或加前缀共存**更稳（如 `sys_*` 与既有表并存），再新增 V26+ 桥接脚本（`sys_user` ↔ `accounts` 映射、菜单/角色/字典种子、若依 Quartz 表等）。

### 3.3 MySQL 专用点清单（影响若依/测试/H2/迁移）

- **建表/类型**：`ENGINE=InnoDB`、`utf8mb4_0900_ai_ci`、`ENUM(...)`、`LONGTEXT`、`DATETIME(6)`、`BIT(1)`、`BINARY(16)` 主键/外键、`CHECK` 约束（MySQL 8.0.16+ 才真正生效）。
- **函数/语法**：`UUID_TO_BIN(UUID())`、`BIN_TO_UUID`、`NOW(6)`/`UTC_TIMESTAMP(6)`、`INSERT IGNORE`、`CREATE TEMPORARY TABLE`、`UPDATE ... JOIN`、`MODIFY COLUMN`、`ALTER TABLE ... ADD COLUMN IF NOT EXISTS` 的替代探测（`information_schema.COLUMNS` + `SET @sql` + `PREPARE/EXECUTE/DEALLOCATE`）、`DROP TABLE IF EXISTS`、`REGEXP`、`LOWER/TRIM`。
- **无 JSON 列**：整页 CMS 内容存 `homepage_content` 的 LONGTEXT 文本（应用层 Jackson 3 读写）；AI 配置/消息也是常规列+LONGTEXT。不要误以为要迁 JSON 函数。
- **H2 不能验证迁移**：单测用 H2 `ddl-auto=update` 建表，与 MySQL 的 ENUM/动态 DDL/排序规则/锁行为不同；迁移后的每个脚本必须按 AGENTS 约定在预生产 MySQL 演练（备份 → 演练 → 核对数据），禁止写"构建/测试通过"代替实机验收，禁止 `docker compose down -v`、禁止删除 `/srv/openlims/data`。
- **Flyway 现状**：prod `baseline-on-migrate=true`、`baseline-version=1`，V11/V12 的 checksum 已在生产 `flyway_schema_history`；**不要改历史脚本、不要用 repair 代替审计**。

---

## 4. 前端调用风格与接口契约（`src/**/*.js` / `.vue`）

### 4.1 调用集中在三处（不是按模块拆 api 目录）

- `src/services/authApi.js`（约 28KB，约 136 处 `apiRequest` 调用）与 `src/services/equipmentAiApi.js`（约 42 处）是**所有业务接口**的统一封装；`src/services/publicApi.js` 用原生 `fetch` 封装公开只读接口；其他 `views` 多数只引用这些函数（少量注释/API 字符串）。
- 基础地址：`apiBaseUrl = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '')`，路径直接是 `/api/v1/...`；**没有集中式路由常量/生成客户端**，路径字符串硬编码在 `authApi.js`。迁移时若改 URL 前缀或字段名，改动集中在两个大文件但需要全量回归。
- 模块化导出（如 `authApi`、`recruitmentApi` 等对象）供 Vue 视图调用；未发现消费菜单/权限接口（无 `/menu`、`/permissions` 端点），页面权限大概率由前端路由/角色判断 + 后端 403 双保险（以现状为准，迁移时应保留前端原有路由守卫或重写为 RuoYi 动态路由，二选一）。

### 4.2 请求/响应约定（前端实际依赖）

```js
// 成功：HTTP 2xx，body = { data: T, meta: { apiVersion, generatedAt } }
// 前端只取 payload?.data ?? null
// 失败：非 2xx，body = { message: string, fields?: Record<string,string>, timestamp: string }
```

- `apiRequest(path, { method = 'GET', body, authenticated = true, optionalAuthentication = false } = {})`：`Accept: application/json`；有 body 加 `Content-Type: application/json`；有 token 时加 `Authorization: Bearer <accessToken>`；`credentials` 由 cookie 自动带（refresh）。
- **错误语义**：`ApiError(message, fields, status)`；`message` 取后端 `message`，否则 `请求失败（HTTP <status>）`；`fields` 用于表单逐字段错误（无则 `{}`）；网络失败提示 `无法连接后端服务，请确认 Spring Boot 已启动。`。前端依赖：**400 + `fields`** 做字段级提示；**401** 触发刷新重试；**403** 显示无权限；**409** 作为业务冲突提示（如余额不足、重复接取、重复审核等）。若 RuoYi 统一成 HTTP 200 + `{code,msg}`，这三类语义全部失效。
- **身份**：`accessToken` 仅存内存（不落 `localStorage`；启动时清理旧 key），刷新令牌在 HttpOnly cookie，前端拿不到；`refreshSession()` 并发去重（共享 in-flight promise + `sessionEpoch` 防竞态）；`401` 时非显式匿名请求→刷新→**重试原请求一次**；刷新失败→`clearSession()`。`rememberMe` 随登录请求发送，服务端决定 refresh cookie 寿命。
- **登录/注册/刷新/登出**：`POST /api/v1/auth/login` body `{username,password,rememberMe}` → `data` 为 `AuthResponse{accessToken,tokenType,expiresAt,account}`；`register` 类似且返回同样结构（注册即登录）；`refresh` 仅凭 cookie（`credentials: 'include'`）返回新 `AuthResponse` 并 `Set-Cookie` 轮换；`logout` 仅凭 cookie，成功后清内存态。**RuoYi 若使用自己的 token 头/字段名，这一整套都要改**。
- **公开接口**：`publicApi.js` 不带 token，直接 `fetch`，非 2xx 抛 `Public API responded with status <n>`，成功取 `payload.data`；首页/成员/项目/竞赛/新闻并行请求，单点失败逐个 catch 降级为空数组/`null`（首页 `fetchPublicHome` 出错返回 `null`），页面不白屏。后端改造时公开接口的 200 + 包装结构必须保持，否则首页静默空态。
- **编码/命名**：Jackson 默认。字段 camelCase；枚举为常量名（大写字符串）；`UUID` 为字符串；`LocalDate` 为 `YYYY-MM-DD`；时间为 ISO 字符串（前端直接展示/格式化）；`null` 表示未设置（如 `memberCode`、封面、置顶时间等）。RuoYi 侧 VO 字段名不一致会直接导致前端空白/undefined，需逐接口对照附录 A。

### 4.3 上传与 SSE（两类特殊请求）

- **文件上传**：`formRequest` 使用 `FormData`，**不手动设 `Content-Type`**（浏览器带 boundary），自动附 `Authorization: Bearer` 并支持 401 刷新重试，返回 `data`（通常是文件元数据/更新后的视图，见 §1.2 各上传接口）。字段名因接口而异（如 `file`、`avatar`、`cover`、`model`、`logo`、`images`、`certificate` 等，以 Controller 参数为准）；RuoYi 的文件上传通常是 `file` 单字段 + `AjaxResult`，**不能直接替换端点**，需要适配。
- **AI 流式**：`streamAiChat(payload, handlers)` 用 `fetch` POST `/api/v1/ai/chat/stream`，头 `Content-Type: application/json`、`Accept: text/event-stream`、`Authorization: Bearer`、`credentials: 'include'`；非 2xx 读 `err.message` → `智能体请求失败（HTTP x）`；用 `ReadableStream.getReader()` + `TextDecoder` **手工解析 SSE 的 `event:` / `data:` 行**，`data` 尝试 `JSON.parse` 后 `handlers.onEvent(event, parsed)`；**不用 `EventSource`、不自动重连**。请求模型 `ChatStreamRequest{sessionId,businessType,businessId,businessLabel,modelId,message}`。迁移时若改成 GET EventSource 或标准 RuoYi 流式接口，前端必须重写；若保持 POST+fetch，RuoYi 鉴权过滤器要支持，并注意响应不能加统一 JSON 包装/缓冲。

### 4.4 权限口径的坑（来自源码核对）

- 解析器最初只读 Controller 上的 `@PreAuthorize`，**遗漏了写在 Service 方法上的大多数权限**（约 175 处方法级标注，其中大部分在 Service）；最终表已按"Controller → Service 同方法签名/同类重载"合并，并按 `SecurityConfig` 与 Service 内校验补齐 60 个无方法级注解的接口。**迁移时不能照搬"Controller 无注解=公开"的直觉**。
- 两处 `@PreAuthorize("hasAuthority('CONTENT_MANAGE')")` 写在 `HomepageModelController.upload` 与 `SponsorLogoController.upload` 上（初始脚本按字符串解析漏配，表中已修正为 `CONTENT_MANAGE`）。
- **仅靠 URL 门**（无方法级权限）：`AdminOverviewController.overview`、`AdminBountyController` 全部 11 个、`AdminTaskController` 的 `onboardingTask/saveOnboardingTask/extendOnboardingDueDate` 3 个——它们实际生效都是 `hasAnyRole('TEACHER','CORE_STUDENT')`，因为路径在 `/api/v1/admin/**`。RuoYi 里若改用 `@ss.hasPermi` 而漏了这几处，会变成"任何登录用户可调"；若保留 URL 规则，则要确保 admin 控制器都在该路径下。
- **登录+Service 内校验**：`BountyController` 4 个成员端接口要求"登录 + 有成员档案"；`Deadline.ownDeadlines` 要求成员（VISITOR 403）；`Fund` 的 `summary/entries` 仅成员可看（VISITOR 403），`initialize/create/reverse` 为 `FUND_MANAGE`；`Auth.me/changePassword` 仅登录。RuoYi 侧需要在 Controller/Service 显式保留这些校验，不能只靠菜单/角色。
- **公开 GET 讨论**带可选认证：`GET /api/v1/discussions`、`GET /api/v1/discussions/{id}`、`GET /api/v1/discussions/{id}/contributions` 等在 `permitAll` 下还允许带 Bearer 识别"我的赞/我的帖"之类；过滤器不能让带 token 的公开请求失败。
- **角色门与权限门的叠加**：`/api/v1/admin/**` 要求 `ROLE_TEACHER`/`ROLE_CORE_STUDENT`，而某些 admin 接口还要求具体权限（如 `AI_MANAGE`/`EQUIPMENT_MANAGE`/`CONTENT_MANAGE`）；因此 `MEMBER` 即使被授予某权限也无法进 admin 路径。RuoYi 角色/菜单设计要保留这个边界。

### 4.5 RuoYi 能力对照（哪些能直接用、哪些要自建）

| 现状能力 | RuoYi 对应 | 结论 |
|---|---|---|
| 登录 / JWT / refresh cookie / 密码策略 | 自研 `AuthService`；RuoYi 默认 token + Redis + 验证码 | **适配层**（保留协议）或**联动改造前端**；BCrypt 可复用。 |
| 4 角色 / 22 权限字符串 / admin 路径门 | `sys_role`、`sys_menu.perms`、`@ss.hasPermi` | 可映射；需补 15 个 URL-only 接口、保留 4 角色边界；不套部门 `@DataScope`。 |
| 账号 + 成员档案 | `sys_user` vs `accounts`+`member_profiles` | 保留业务表，桥接 `sys_user`（或自定义 `UserDetailsService`）；不要合并掉档案。 |
| 定时任务 | `@Scheduled` vs `sys_job`(Quartz) | 保留 Spring 调度最稳；入 Quartz 需保时区+幂等+逐任务事务。 |
| 文件上传/存储 | 磁盘目录 + 6 个 Storage Service vs RuoYi 本地文件服务 | 自建/保留；保持路径、文件名、URL 兼容；补大小限制与安全校验。 |
| 站内通知 / Melina | RuoYi 无对应（`sys_notice` 只是公告） | 自建保留。 |
| 业务字典（任务类型/状态/设备等） | RuoYi `sys_dict_*` | 可逐步收编为字典用于后台展示；**API 枚举值不可改名**。 |
| 操作日志/登录日志 | RuoYi `@Log` → `sys_oper_log`、`sys_logininfor` | 可选增强，不替代业务流水（积分/履约/库存/审核）。 |
| 代码生成 | RuoYi Gen | **不适合**聚合业务/状态机/文件/JSON；最多生成简单后台查询骨架。 |
| 数据权限 | `@DataScope`（部门） | 不适用；本项目是"角色+本人+公开"，用 Service 显式校验。 |
| 缓存 | Redis（RuoYi 默认依赖） | 现状无 Redis；新增为基础设施成本，需决策是否引入。 |

---

## 5. 迁移优先级与首批可交付竖切片

### 5.1 优先级（按"风险 × 依赖 × 业务价值"）

| 优先级 | 范围 | 包含接口 | 理由与退出条件 |
|---|---|---|---|
| **P0 基座（先决）** | 版本选型与工程骨架（RuoYi + Java 21/Boot 基线）、MySQL 8 + Flyway V1–V25（不动历史脚本）+ 新桥接脚本、统一响应/异常适配、文件存储目录、4 角色/22 权限映射、认证（JWT/refresh/BCrypt 或替代决策）、通知服务内核 | 无独立接口（或含 M1 6 个） | 退出条件：旧前端不改一行能登录/刷新/登出/改密；`/api/v1/admin/**` 与公开路由生效；V1–V25 在 MySQL 8 演练通过且校验历史数据；上传目录文件可读。 |
| **P0 业务（首批）** | 公开门户只读 + 首页 CMS（M2）+ 认证（M1）+ 成员档案/管理（M3） | 6 + 26 + 14 = 46 | 公开首页是访问入口、无需登录即可验收；成员档案是招新转正/任务/竞赛等所有域的前置实体；风险低（读多写少，写仅 CMS/档案/上传）。 |
| **P1 核心业务闭环** | 招新/表单/面试/新手任务（M4）+ 通知（M10）+ 任务/悬赏（M5）+ 积分（M6）+ 日程（M11） | 36 + 6 + 41 + 8 + 2 = 93 | 平台主线：访客注册→报名→面试→新手任务→转正，任务/悬赏→审核/到期结算→积分。依赖 P0 的成员/通知/文件；并发/定时/幂等是本阶段最大风险，需 MySQL 8 专项验收（接取、顺延、结算、延长截止）。 |
| **P2 扩展业务** | 项目团队（M7）+ 竞赛/成果/新闻（M8）+ 讨论板（M9）+ 基金（M12）+ 管理概览（M15） | 8 + 19 + 12 + 6 + 1 = 46 | 项目/竞赛被公开门户与日程/积分来源引用；基金为独立强一致账本；概览最后（依赖全部待办口径）。 |
| **P3 重资产、独立栈** | 设备与耗材（M13）+ AI 智能体（M14） | 24 + 26 = 50 | 设备 27 个事务方法 + 库存/借用状态机；AI 依赖外部 LLM/embedding/SSE/文档解析，不适合早期并行；可在 P1/P2 期间作为独立子项目预研（保留内核、只换壳）。 |

> 也可按"读多写少/独立"原则把 P2 的讨论、基金适当提前（基金只依赖成员与权限；讨论只依赖账号）；但**管理概览、设备、AI 不建议提前**。P1 内可再拆：P1a 招新+表单+面试+新手任务+通知（先打通"报名到转正"），P1b 任务/悬赏/积分/日程（结算与并发专项）。

### 5.2 建议的首批可交付竖切片

**切片 A（首批，约 19 个接口的最小演示 + 32 个接口的完整 A 切片）：「认证 + 公开首页 + 首页 CMS」**

- **最小演示 A0（19 接口）**：`Auth` 6 个 + `PublicShowcase` 7 个 + `HomepageModel` 2 个 + `SponsorLogo` 2 个 + `AdminHomepage` 2 个。用户价值：现有前端保持原样，未登录访客能看到真实首页（首页 JSON、轮播/模型/赞助商 logo），教师能登录、改首页、上传模型/logo、刷新会话、登出。**几乎不碰核心业务事务**，却能完整验证：RuoYi 鉴权/权限（`CONTENT_MANAGE` + `/admin/**` 角色门）、统一包装/异常、Flyway V1–V25 真实 MySQL 8、上传/磁盘文件、JWT+refresh cookie 契约、Jackson 字段兼容。**这是推荐的第一个可交付里程碑**（建议 2–3 周内，视团队规模）。
- **完整 A 切片（32 接口）**：再补公开成果（`PublicAchievement` 6）、公开成员（`PublicMemberProfile` 4）、公开项目（`PublicProjectTeam` 3）——即 M2 全部只读/上传 + M1。验收：首页、公开项目/成员/成果/新闻页面全部真实数据；公开接口匿名可用、单接口失败时前端降级不白屏。
- **切片 A 的"完成定义"（DoD）**：① 不修改前端源码即可登录/刷新/登出，401 自动刷新后重试一次；② 首页内容、GLB 模型、赞助商 logo 从 DB/磁盘真实读取（历史文件原路径/URL 不变）；③ `TEACHER`/`CORE_STUDENT` 改首页成功，`MEMBER`/`VISITOR` 403 且错误体为 `{message,fields?,timestamp}`；④ Flyway V1–V25 在 MySQL 8 预生产演练通过，数据行数与历史库对账一致（重点 V7_1、V7_1_2、V12、V16、V21 的种子/回填）；⑤ 生产 profile 下 `bootstrap`/`DemoContentSeeder` 关闭；⑥ 有回滚方案（旧栈不拆，按端口/路由切换）。
- **A0 之后的竖切片顺序**：
  - **切片 B「成员 + 招新闭环 + 通知」**：M3(14)+M4(36)+M10(6)=56 接口。验收路径：访客注册（VISITOR）→ 登录 → 填报名表单（草稿/附件/提交）→ 初筛 → 预约面试 → 面试叫号/结果 → 分配/完成新手任务（共享大任务、子任务、驳回 24h 重交、到期延长）→ 转正为 `OFFICIAL` 并补全档案 → 收到站内通知。覆盖 P0 成员 + P1 招新/通知，是业务价值最高的一条端到端链路。
  - **切片 C「任务 / 悬赏 / 积分 / 日程」**：M5(41)+M6(8)+M11(2)=51 接口。验收：管理员发标准任务/悬赏/新手任务 → 成员接取/提交 → 审核 → 到期结算只给 `APPROVED` 发积分且不重复 → 悬赏 m 人获奖+驳回顺延+履约台账 → 公开榜与个人积分 → 公共/个人日程。必须在 MySQL 8 InnoDB 并发验收（多线程接取/结算/顺延/基金记账）。
  - **切片 D「项目 / 竞赛成果 / 讨论 / 基金 / 概览」**（46）：可按子域并行（项目团队、竞赛成果、讨论、基金彼此只共享成员/通知/文件；概览最后）。
  - **切片 E「设备与耗材 + AI 智能体」**（50）：各自独立立项；AI 先做只读会话/知识库问答（无工具）→ 再工具调用（设备/借用/维修/耗材上下文）→ 最后管理端。

### 5.3 明确不建议的做法

- **不建议"一次性换栈 + 换前端 + 换接口契约"**：三件事同时发生会让回归无法定位；先用"老前端 + 老 `/api/v1` 契约 + 若依底座（认证/RBAC/后台）"过渡，再逐个模块替换；前端是否改造成 RuoYi-Vue 页面单独决策。
- **不要用若依代码生成器重写任务/悬赏/招新/基金/AI/设备**：它们不是单表 CRUD，而是状态机 + 锁 + 幂等 + 跨域服务；生成器只适合后台简单列表/字典。
- **不要直接导入若依自带 `ry_*.sql` 覆盖现有库**：会引入表名/账号/默认数据冲突；`sys_*` 与业务表分开建，用 V26+ 桥接；不要用 `repair` 掩盖 Flyway checksum 问题，不要改 V11/V12。
- **不要以为"接口能返回"就算迁完**：必须逐项验证三个隐性契约——① 权限有效口径与 403 语义；② 响应包装与 HTTP 状态码（401/403/409/400 fields）；③ 文件磁盘路径、SSE 流、定时任务时区、锁与幂等。
- **不要在生产启用演示数据初始化**：`BootstrapDataConfig`、`DemoContentSeeder`、`EquipmentDataInitializer`（演示设备/耗材）必须按环境隔离；`RecruitmentFormInitializer`、`AiDataInitializer` 的必要种子改为幂等受控初始化。
- **不要改枚举名/删除旧枚举值/重命名对外字段**：`PROBATION`、`CANDIDATE`、`PAUSED`、`EXITED` 等只读保留；`STANDARD/BOUNTY/OFFICIAL` 等是前端与历史的契约；权限字符串可原样映射到 `sys_menu.perms`。预留权限 `QUIZ_MANAGE/QUIZ_PARTICIPATE/QUESTION_WRITE` 删除前必须确认。

---

*本盘点基于工作区 `E:\0A胡强\myJavaHomework` 当前代码快照（2026-12-25，git `main` @ `296bd31`）；接口明细由脚本从 `backend/src/main/java/**/*Controller.java` 抽取并人工核对权限，附录字段由 256 个 model record 自动抽取（219 个被接口直接/间接引用）。若代码后续变动，以重新运行盘点脚本的结果为准。*

---

## 附录 A：接口引用 DTO 字段字典（自动抽取）

> 口径：从 235 个接口的方法签名（Body / 响应类型 / 参数与枚举）沿字段类型闭包抽取，共 **219** 个 model record；字段格式为 `字段名: Java 类型`，Jackson 默认 camelCase，`UUID` 序列化为字符串、`LocalDate` 为 `YYYY-MM-DD`、枚举为常量名。未在此列出的 record 多为 Service/Repository 内部类型（如 `Actor`、`StoredFile`、`RankedMember`）或 Controller 内部局部 record（如 `DraftRequest`、`PublishRequest`、`PublishedVersion`、`AdminView`、`ApplicantView`，字段见对应 Controller 源码）；`ModelView`、`LogoView` 已按完整类名归入 A.21/A.23。

### A.1 TaskModels（42 个）

- **AssignmentRowView**：UUID assignmentId; UUID memberProfileId; String name; String memberCode; String grade; String memberStatus; String role; String source; TaskAssignmentStatus status; int submittedSubtasks; int totalSubtasks; String completionNote; Instant submittedAt; String reviewedBy; Instant reviewedAt; String reviewComment; Integer awardedPoints; String pointsSkippedReason; boolean overdue
- **AudienceMemberView**：UUID memberProfileId; String name; String memberCode; String grade; String memberStatus; String role; String source; boolean pointEligible; String pointIneligibleReason
- **AudiencePreviewView**：int total; int pointEligibleCount; boolean pointsConfigured; List<AudienceMemberView> members
- **AudienceRequest**：List<AudienceRuleRequest> rules; List<UUID> memberProfileIds
- **AudienceRuleRequest**：TaskAudienceDimension dimension; String value
- **BackfillResult**：int issued; int skipped
- **BountyAbandonResult**：long claimed; Integer headcountLimit
- **BountyBoardItemView**：UUID taskId; String title; String summary; BountyPrizeView prize; LocalDate startDate; LocalDate endDate; long daysRemaining; boolean windowOpen; String windowClosedReason; UUID myAssignmentId; TaskAssignmentStatus myStatus; Integer myRank; boolean myPrizeAwarded; boolean claimable; String claimBlockedReason
- **BountyClaimResult**：UUID assignmentId; TaskAssignmentStatus status; long claimed; Integer headcountLimit
- **BountyClaimRowView**：UUID assignmentId; UUID memberProfileId; String name; String memberCode; String grade; String memberStatus; String role; TaskAssignmentStatus status; Integer completionRank; boolean prizeAwarded; String completionNote; Instant claimedAt; Instant submittedAt; String reviewedBy; Instant reviewedAt; String reviewComment; Integer awardedPoints; String pointsSkippedReason; boolean overdue; BountyPrizeFulfillmentStatus prizeFulfillmentStatus; Instant prizeIssuedAt; String prizeIssuedBy; Instant prizeReceivedAt; String prizeReceivedBy; Instant prizeRevokedAt; String prizeRevokedBy; String prizeRevokedReason
- **BountyClaimsView**：TaskView task; Integer headcountLimit; long claimed; long occupied; long approved; long abandoned; long rejected; Integer prizeSlots; long prizeIssued; List<BountyClaimRowView> rows
- **BountyDetailView**：UUID taskId; String title; String contentHtml; BountyPrizeView prize; LocalDate startDate; LocalDate endDate; long daysRemaining; boolean windowOpen; String windowClosedReason; UUID myAssignmentId; TaskAssignmentStatus myStatus; Integer myRank; boolean myPrizeAwarded; boolean claimable; String claimBlockedReason; List<SubtaskView> subtasks
- **BountyPrizeView**：String prizeDescription; Integer prizeSlots; long prizeIssued; Integer headcountLimit; long claimed; int points; boolean pointsSettled
- **BountyRevokeRequest**：String comment
- **BountySummaryView**：UUID id; String title; TaskStatus status; LocalDate startDate; LocalDate endDate; Integer headcountLimit; long claimed; long approved; Integer prizeSlots; /** 管理端编辑表单要回填现有奖金说明：{TaskView} 不含悬赏字段，只能从列表带回来。 */ String prizeDescription; long prizeIssued; int points; Instant pointsSettledAt; boolean expired
- **CreateBountyRequest**：String title; String contentHtml; String prizeDescription; Integer prizeSlots; int points; Integer headcountLimit; LocalDate startDate; LocalDate endDate; List<SubtaskInput> subtasks; List<AudienceRuleRequest> rules
- **CreateTaskRequest**：String title; String contentHtml; LocalDate startDate; LocalDate endDate; int points; List<SubtaskInput> subtasks; List<AudienceRuleRequest> rules; List<UUID> memberProfileIds
- **DueDateExtensionView**：UUID assignmentId; UUID applicationId; String applicantName; LocalDate previousDueDate; LocalDate dueDate; Instant extendedAt; String extendedBy; String reason
- **ExtendOnboardingDueDateRequest**：LocalDate dueDate; String reason
- **MemberOptionView**：UUID profileId; String name; String memberCode; String grade; String memberStatus; String role
- **MyTaskDetailView**：UUID assignmentId; UUID taskId; String title; String contentHtml; LocalDate startDate; LocalDate endDate; int points; TaskStatus taskStatus; TaskAssignmentStatus status; String completionNote; Instant submittedAt; String reviewComment; Integer awardedPoints; String pointsSkippedReason; boolean overdue; boolean expired; boolean editable; Instant resubmissionDeadlineAt; boolean pointsSettled; TaskType taskType; String prizeDescription; Integer prizeSlots; Integer completionRank; boolean prizeAwarded; BountyPrizeFulfillmentStatus prizeFulfillmentStatus; Instant prizeIssuedAt; Instant prizeReceivedAt; List<SubtaskView> subtasks
- **MyTaskView**：UUID assignmentId; UUID taskId; String title; LocalDate startDate; LocalDate endDate; int points; TaskStatus taskStatus; TaskAssignmentStatus status; int submittedSubtasks; int totalSubtasks; Integer awardedPoints; String pointsSkippedReason; String reviewComment; boolean overdue; boolean expired; boolean editable; Instant resubmissionDeadlineAt; boolean pointsSettled; TaskType taskType; String prizeDescription; Integer prizeSlots; Integer completionRank; boolean prizeAwarded; BountyPrizeFulfillmentStatus prizeFulfillmentStatus; Instant prizeIssuedAt; Instant prizeReceivedAt
- **OnboardingOverviewView**：OnboardingTaskAdminView task; int skillTestCount; int missingTaskCount; List<OnboardingRowView> rows
- **OnboardingRowView**：UUID assignmentId; UUID taskId; UUID applicationId; String applicantName; String applicantUsername; String memberCode; List<String> skillTags; RecruitmentStage stage; TaskAssignmentStatus status; int submittedSubtasks; int totalSubtasks; String completionNote; Instant submittedAt; String reviewedBy; Instant reviewedAt; String reviewComment; String exemptionReason; UUID convertedProfileId; LocalDate startDate; LocalDate endDate; boolean overdue; Instant resubmissionDeadlineAt; Instant dueDateExtendedAt; String dueDateExtendedBy; String dueDateExtensionReason
- **OnboardingTaskAdminView**：UUID taskId; String title; String contentHtml; int durationDays; List<SubtaskDefinitionView> subtasks; Instant updatedAt; boolean usingBuiltInDefault
- **OnboardingTaskView**：UUID assignmentId; UUID taskId; String title; String contentHtml; LocalDate startDate; LocalDate endDate; Instant resubmissionDeadlineAt; long daysRemaining; boolean overdue; TaskAssignmentStatus status; String completionNote; Instant submittedAt; String reviewComment; String exemptionReason; UUID convertedProfileId; int submittedSubtasks; int totalSubtasks; boolean allSubtasksSubmitted; boolean editable; List<SubtaskView> subtasks
- **ReviewRequest**：ReviewDecision decision; String comment; String evidenceUrl; String exemptionReason
- **ReviewResultView**：UUID assignmentId; UUID taskId; TaskType taskType; TaskAssignmentStatus status; String completionNote; Instant submittedAt; String reviewComment; String exemptionReason; UUID convertedProfileId; Integer awardedPoints; String pointsSkippedReason; LocalDate startDate; LocalDate endDate; long daysRemaining; boolean overdue; Instant resubmissionDeadlineAt; List<SubtaskView> subtasks
- **SaveOnboardingTaskRequest**：String title; String contentHtml; int durationDays; List<SubtaskInput> subtasks
- **SaveOnboardingTaskResult**：OnboardingTaskAdminView task; int reopenedCount; int rescheduledCount
- **SubmitTaskRequest**：String completionNote
- **SubtaskDefinitionView**：UUID id; String title; int displayOrder; boolean hasContent
- **SubtaskDetailView**：UUID subtaskId; UUID taskId; UUID assignmentId; String taskTitle; TaskType taskType; String title; String contentHtml; boolean submitted; Instant submittedAt; /** 本人已提交的子任务内容，未提交时为 null。 */ String submittedContentHtml; int submittedSubtasks; int totalSubtasks; LocalDate dueDate; boolean overdue; boolean editable
- **SubtaskInput**：UUID id; String title; String contentHtml
- **SubtaskProgressView**：UUID subtaskId; String title; int submittedCount; int totalCount
- **SubtaskSubmissionRequest**：String contentHtml
- **SubtaskSubmissionView**：UUID subtaskId; String title; String subtaskContentHtml; boolean submitted; Instant submittedAt; String contentHtml
- **SubtaskView**：UUID id; String title; int displayOrder; /** 本人是否已提交该子任务的内容（子任务不是勾选完成，而是提交一段内容）。 */ boolean submitted; Instant submittedAt; /** 该子任务是否有管理员写的富文本说明；列表与进度接口不返回说明正文本身。 */ boolean hasContent
- **SupplementResult**：int createdCount; int skippedExistingCount
- **TaskProgressView**：TaskView task; int assignmentCount; int approvedCount; int submittedCount; int pendingCount; int rejectedCount; int awardedPointsTotal; List<SubtaskProgressView> subtaskProgress; List<AssignmentRowView> assignments
- **TaskSummaryView**：UUID id; TaskType taskType; String title; int points; TaskStatus status; LocalDate startDate; LocalDate endDate; int assignmentCount; int approvedCount; int submittedCount; int pendingCount; int rejectedCount; Instant pointsSettledAt; boolean expired
- **TaskView**：UUID id; TaskType taskType; String title; String contentHtml; LocalDate startDate; LocalDate endDate; int points; TaskStatus status; Instant publishedAt; int assignmentCount; Instant pointsSettledAt; boolean expired; List<SubtaskView> subtasks; List<AudienceRuleRequest> rules; List<UUID> memberProfileIds; SupplementResult supplementResult

### A.2 AiModels（19 个）

- **AiMonitorView**：long totalCalls; long successCalls; long failedCalls; double successRate; long avgLatencyMs; long totalPromptTokens; long totalCompletionTokens; long totalToolInvocations; long totalKbInvocations; List<ToolInvocationView> recentTools; List<KbInvocationView> recentKbHits
- **ChatMessageView**：UUID id; String role; String content; List<RetrievedChunk> retrieved; List<ToolCallRecord> toolCalls; String modelName; long latencyMs; int promptTokens; int completionTokens; boolean success; String errorMessage; Instant createdAt
- **ChatSessionView**：UUID id; BusinessContextType businessType; String businessTypeLabel; String businessId; String businessLabel; String title; Instant updatedAt
- **ChatStreamRequest**：UUID sessionId; BusinessContextType businessType; String businessId; String businessLabel; UUID modelId; String message
- **KbDocumentCreateRequest**：String title; String fileName; String content
- **KbDocumentView**：UUID id; UUID kbId; String title; String fileName; String sourceType; int segmentCount; boolean enabled; Instant createdAt; Instant updatedAt
- **KbInvocationView**：UUID id; UUID sessionId; UUID documentId; String documentTitle; int segmentIndex; double score; String snippet; Instant createdAt
- **KbSearchRequest**：String query; UUID kbId; Integer topK; Double minScore
- **KbSegmentView**：UUID id; UUID documentId; int segmentIndex; String sectionTitle; String content; int embeddingDim
- **KnowledgeBaseRequest**：String name; String description; Integer chunkSize; Integer chunkOverlap
- **KnowledgeBaseView**：UUID id; String name; String description; int chunkSize; int chunkOverlap; long documentCount; long enabledDocumentCount; long segmentCount; Instant updatedAt
- **ModelConfigRequest**：String name; ModelProvider provider; ModelType modelType; String baseUrl; String modelName; String apiKey; String envKeyName; Double temperature; Integer maxTokens; Boolean enabled
- **ModelConfigView**：UUID id; String name; ModelProvider provider; String providerLabel; ModelType modelType; String modelTypeLabel; String baseUrl; String modelName; boolean apiKeyConfigured; String maskedApiKey; String envKeyName; double temperature; int maxTokens; boolean isDefault; boolean enabled; Instant updatedAt
- **ModelTestResult**：boolean ok; long latencyMs; String message
- **RetrievedChunk**：UUID documentId; String documentTitle; String sectionTitle; int segmentIndex; double score; String snippet
- **SkillRequest**：String skillName; String displayTitle; String description; String content; Boolean enabled
- **SkillView**：UUID id; String skillName; String displayTitle; String description; String content; SkillSource source; boolean enabled; Instant updatedAt
- **ToolCallRecord**：String toolName; String arguments; String resultSummary; boolean success; long durationMs
- **ToolInvocationView**：UUID id; UUID sessionId; String toolName; String argumentsJson; String resultSummary; boolean success; long durationMs; String operatorName; Instant createdAt

### A.3 EquipmentModels（19 个）

- **BorrowCreateRequest**：UUID equipmentId; String purpose; LocalDate expectedReturnDate
- **BorrowReturnRequest**：ReturnCondition condition; String note
- **BorrowReviewRequest**：boolean approved; String comment
- **BorrowView**：UUID id; String requestNo; UUID equipmentId; String assetCode; String equipmentName; UUID borrowerAccountId; String borrowerName; String purpose; LocalDate expectedReturnDate; BorrowStatus status; String statusLabel; String approverName; String reviewComment; Instant reviewedAt; Instant checkedOutAt; Instant returnedAt; ReturnCondition returnCondition; String returnNote; boolean createdByAgent; boolean overdue; Instant createdAt
- **ConsumableRequest**：String itemCode; String name; String specification; String category; String unit; int quantity; int safetyStock; String location; String notes
- **ConsumableStockAdjustRequest**：StockLogType logType; int quantity; String reason; UUID relatedTicketId
- **ConsumableView**：UUID id; String itemCode; String name; String specification; String category; String unit; int quantity; int safetyStock; boolean lowStock; String location; String notes; Instant updatedAt
- **EquipmentDetailView**：EquipmentView equipment; List<BorrowView> recentBorrows; List<MaintenanceView> recentTickets; List<OperationLogView> operationLogs
- **EquipmentRankItem**：UUID equipmentId; String assetCode; String name; long borrowCount
- **EquipmentRequest**：String assetCode; String name; String model; EquipmentCategory category; String location; String custodianName; LocalDate purchaseDate; LocalDate warrantyUntil; String manualHint; String specs
- **EquipmentView**：UUID id; String assetCode; String name; String model; EquipmentCategory category; String categoryLabel; String location; String custodianName; EquipmentStatus status; String statusLabel; LocalDate purchaseDate; LocalDate warrantyUntil; String manualHint; String specs; Instant updatedAt
- **MaintenanceCloseRequest**：String note
- **MaintenanceCreateRequest**：UUID equipmentId; String title; String faultDescription; MaintenanceUrgency urgency; String aiDiagnosis
- **MaintenanceResolveRequest**：String resolutionNote; UUID consumableId; Integer consumableQuantity
- **MaintenanceReviewRequest**：boolean approved; String comment; String assigneeUsername
- **MaintenanceView**：UUID id; String ticketNo; UUID equipmentId; String assetCode; String equipmentName; UUID reporterAccountId; String reporterName; String title; String faultDescription; MaintenanceUrgency urgency; String urgencyLabel; MaintenanceStatus status; String statusLabel; String aiDiagnosis; boolean createdByAgent; String assigneeName; String resolutionNote; String reviewedByName; Instant reviewedAt; Instant resolvedAt; Instant closedAt; Instant createdAt
- **OperationLogView**：UUID id; String targetType; UUID targetId; String action; String detail; String operatorName; Instant createdAt
- **StatsView**：long totalEquipments; long availableEquipments; long borrowedEquipments; long maintenanceEquipments; long scrappedEquipments; long pendingBorrowCount; long activeBorrowCount; long overdueBorrowCount; long pendingReviewTicketCount; long openTicketCount; long closedTicketCount; double ticketCompletionRate; long totalConsumables; long lowStockConsumables; Map<String, Long> categoryCounts; List<EquipmentRankItem> topBorrowedEquipments; List<ConsumableView> lowStockItems
- **StockLogView**：UUID id; UUID consumableId; String itemCode; String consumableName; StockLogType logType; String logTypeLabel; int deltaQuantity; int balanceAfter; UUID relatedTicketId; String reason; String operatorName; Instant createdAt

### A.4 HomepageModels（16 个）

- **AboutFeatureItem**：String title; String description
- **AboutSection**：String eyebrow; String title; String paragraphOne; String paragraphTwo; List<String> principles; String awardsDescription; String featureEyebrow; String featureTitle; List<AboutFeatureItem> features
- **AwardItem**：String competition; String category; String level; String prize
- **ContactSection**：String eyebrow; String title; String description
- **ExternalLinkItem**：String platform; String label; String url; boolean enabled
- **HeroModelItem**：String title; String description; String modelUrl; Boolean enabled
- **HomepageAdminView**：HomepageContent content; Instant updatedAt; String updatedBy
- **HomepageContent**：ProfileContent profile; PageSections sections; List<ProofItem> proofItems; List<UpdateItem> updates; List<AwardItem> awards; List<SponsorItem> sponsors; List<ExternalLinkItem> externalLinks; UUID advisorProfileId; List<UUID> featuredAdvisorProfileIds; List<UUID> featuredMemberProfileIds; List<UUID> featuredProjectIds; HomepageDisplayOptions display; List<HeroModelItem> heroModels
- **HomepageDisplayOptions**：Boolean showProjects; Boolean showAbout; Boolean showMembers; Boolean showPartners; Boolean showAchievements; Boolean showContact; Boolean showAdvisor; Boolean showCoreMembers; Boolean showLeaderboard; SelectionMode advisorSelectionMode; SelectionMode memberSelectionMode; SelectionMode projectSelectionMode; Integer advisorLimit; Integer projectLimit; Integer memberLimit; Integer newsLimit; Integer competitionLimit; Integer sponsorLimit
- **PageSections**：SectionCopy projects; AboutSection about; SectionCopy members; SectionCopy partners; SectionCopy achievements; ContactSection contact; String footerText
- **ProfileContent**：String name; String displayName; String fullName; String slogan; String description; List<String> researchDirections; List<ResearchDirectionItem> researchDirectionItems; String heroEyebrow; String heroTitle; String heroAccent; String primaryActionLabel; String secondaryActionLabel; String primaryActionUrl; Boolean primaryActionEnabled; String secondaryActionUrl; Boolean secondaryActionEnabled
- **ProofItem**：String label; String value; String detail; ProofMetric metric; String target
- **ResearchDirectionItem**：String name; String url
- **SectionCopy**：String eyebrow; String title; String description
- **SponsorItem**：String name; String type; String description; List<String> focus; String logoUrl; String websiteUrl; String cooperationDescription
- **UpdateItem**：String publishedAt; String type; String title; String slug

### A.5 PointModels（15 个）

- **AllocationRequest**：UUID memberProfileId; int points; String contribution
- **AllocationView**：UUID memberProfileId; String memberName; String memberCode; int requestedPoints; int creditedPoints; String contribution; int currentTotalPoints
- **DailyPointView**：LocalDate date; int points
- **EntryView**：UUID id; UUID grantId; PointGrantType type; UUID reversalOfGrantId; PointCategory category; String categoryLabel; PointSubcategory subcategory; String subcategoryLabel; String title; LocalDate occurredOn; int requestedPoints; int points; String contribution; String evidenceUrl; String description; String operatorUsername; Instant createdAt
- **GrantView**：UUID id; PointGrantType type; UUID reversalOfGrantId; PointCategory category; String categoryLabel; PointSubcategory subcategory; String subcategoryLabel; String title; LocalDate occurredOn; int itemTotalPoints; int awardedPoints; String sourceReference; String evidenceUrl; String description; String operatorUsername; Instant createdAt; List<AllocationView> allocations; UUID competitionId; UUID projectId; String sourceEntityReference; String sourceName
- **LeaderboardEntry**：int rank; UUID memberProfileId; String memberName; String memberCode; String avatarUrl; Role role; int points; int totalPoints; boolean currentMember
- **LeaderboardView**：LeaderboardPeriod period; LocalDate startsOn; LocalDate endsOn; Instant generatedAt; List<LeaderboardEntry> entries
- **ManualGrantRequest**：String title; PointSubcategory subcategory; LocalDate occurredOn; int itemTotalPoints; UUID requestKey; UUID competitionId; UUID projectId; String description; List<AllocationRequest> allocations
- **MemberSummary**：int totalPoints; Integer totalRank; int participantCount; LocalDate serverDate; Map<PointCategory, Integer> categoryTotals; Map<PointSubcategory, Integer> subcategoryTotals; List<EntryView> entries; List<DailyPointView> dailyPoints
- **PublicPointSummary**：int totalPoints; LocalDate serverDate; List<DailyPointView> dailyPoints
- **ReversalRequest**：String reason; String evidenceUrl
- **RuleView**：PointCategory category; String categoryLabel; PointSubcategory subcategory; String subcategoryLabel; Integer monthlyCap; PointSubcategory.AllocationPolicy allocationPolicy
- **SourceMember**：UUID id; String name; String memberCode; int totalPoints
- **SourceOption**：UUID id; String name; String awardName; List<SourceMember> members
- **SourceOptions**：List<SourceOption> competitions; List<SourceOption> projects

### A.6 RecruitmentModels（15 个）

- **ApplicationRequest**：String name; String major; String className; String grade; String contact; String email; String phone; String wechat; String selfIntroduction; List<String> interestDirections; List<String> existingSkills; String experience; List<String> intendedTags; String portfolioIntroduction; List<MediaLinkRequest> mediaLinks; List<String> technicalQuestionIds; List<TechnicalAnswerRequest> technicalAnswers
- **ApplicationView**：UUID id; UUID applicantAccountId; String applicantUsername; String name; String major; String className; String grade; String contact; String email; String phone; String wechat; String selfIntroduction; List<String> interestDirections; List<String> existingSkills; String experience; List<String> intendedTags; String portfolioIntroduction; List<MediaLinkRequest> mediaLinks; List<TechnicalQuestionView> technicalQuestions; List<TechnicalAnswerRequest> technicalAnswers; List<PortfolioImageView> portfolioImages; RecruitmentStage stage; InterviewView interview; String linkedQuizId; UUID convertedMemberId; Instant createdAt; Instant updatedAt; List<HistoryView> history; String memberCode; List<String> skillTags
- **ConvertMemberRequest**：String exemptionReason
- **HistoryView**：RecruitmentStage fromStage; RecruitmentStage toStage; String operatorUsername; String note; Instant changedAt
- **InterviewDecisionResolutionRequest**：InterviewDecision decision; List<String> interviewerNames; Integer score; String evaluation; List<String> suggestedTags; String opinion
- **InterviewRequest**：String interviewerUsername; Integer score; String evaluation; List<String> suggestedTags; Boolean passed
- **InterviewResultPendingRequest**：Boolean pending
- **InterviewView**：UUID interviewerAccountId; String interviewerName; Integer score; String evaluation; List<String> suggestedTags; InterviewDecision decision; List<String> decisionInterviewerNames; String decisionOpinion; boolean resultPending; boolean resultPendingTransitionAllowed; boolean finalDecisionAllowed; Boolean passed
- **InterviewerView**：UUID accountId; String username; String name; String memberCode; String role
- **MediaLinkRequest**：String platform; String account; String url
- **PortfolioImageView**：UUID id; String originalName; String contentType; long sizeBytes; int displayOrder; String url
- **QualificationRequest**：String memberCode; List<String> skillTags
- **StageChangeRequest**：RecruitmentStage stage; String note; String linkedQuizId
- **TechnicalAnswerRequest**：String questionId; String answer
- **TechnicalQuestionView**：String id; String prompt

### A.7 AchievementModels（13 个）

- **CompetitionCountdownView**：UUID id; String name; String track; String stage; LocalDate date
- **CompetitionUpsertRequest**：String name; String track; CompetitionLevel level; CompetitionLifecycle lifecycle; String awardName; String description; LocalDate competitionDate; LocalDate provincialDate; LocalDate nationalDate; UUID advisorProfileId; String advisorName; UUID projectId; List<ParticipantRequest> participants; List<String> imageDescriptions; CompetitionResultStatus resultStatus
- **CompetitionView**：UUID id; String name; String track; CompetitionLevel level; CompetitionLifecycle lifecycle; String awardName; String description; LocalDate competitionDate; LocalDate provincialDate; LocalDate nationalDate; MemberOption captain; MemberOption advisor; String advisorName; ProjectOption project; List<ParticipantView> participants; List<ImageView> images; VerificationStatus verificationStatus; String reviewNote; String reviewerName; Instant reviewedAt; boolean featured; int displayOrder; boolean hasCertificate; String certificateOriginalName; boolean canEdit; boolean canReview; Instant createdAt; Instant updatedAt; CompetitionResultStatus resultStatus; boolean hasRegistration; String registrationOriginalName; boolean canReadRegistration
- **DisplayRequest**：boolean featured; int displayOrder
- **ImageView**：UUID id; String url; String description; int displayOrder
- **MemberOption**：UUID id; String name; String memberCode; Role role; String avatarUrl
- **NewsRequest**：String title; String sourceName; String sourceUrl; String summary; LocalDate publishedDate; boolean visible
- **NewsView**：UUID id; String title; String sourceName; String sourceUrl; String summary; LocalDate publishedDate; boolean visible; Instant createdAt; Instant updatedAt
- **ParticipantRequest**：String displayName; UUID linkedProfileId
- **ParticipantView**：String displayName; UUID linkedProfileId; String avatarUrl; boolean captain
- **ProjectOption**：UUID id; String name; String teamName
- **PublicCompetitionView**：UUID id; String name; String track; CompetitionLevel level; String awardName; String description; LocalDate competitionDate; MemberOption captain; MemberOption advisor; String advisorName; ProjectOption project; List<ParticipantView> participants; List<ImageView> images; boolean hasCertificate; String certificateOriginalName; String certificateContentType; String certificateUrl; int displayOrder; Instant updatedAt
- **ReviewRequest**：VerificationStatus status; String note

### A.8 RecruitmentFormModels（13 个）

- **AdminView**：Schema draft; long draftRevision; String updatedBy; Instant updatedAt; PublishedVersion published; boolean hasUnpublishedChanges
- **ApplicantVersion**：UUID id; long versionNumber; Schema schema
- **ApplicantView**：boolean legacy; ApplicantVersion form
- **BasicField**：UUID id; BasicBinding binding; String label; String description; boolean required; boolean enabled; int displayOrder
- **ChoiceSettings**：ChoiceMode mode; int minSelections; int maxSelections
- **DraftRequest**：Long expectedRevision; Schema schema
- **Module**：UUID id; ModuleType type; String title; String description; boolean required; boolean enabled; int displayOrder; ModuleBinding binding; List<BasicField> fields; List<Option> options; ChoiceSettings choice; TextSettings text; UploadSettings upload
- **Option**：UUID id; String label; int displayOrder
- **PublishRequest**：Long expectedRevision
- **PublishedVersion**：UUID id; long versionNumber; Schema schema; String publishedBy; Instant publishedAt
- **Schema**：int schemaVersion; String title; String description; List<Module> modules
- **TextSettings**：TextFormat format; int minLength; int maxLength; Integer maxEntries
- **UploadSettings**：List<FileType> allowedTypes; int maxFiles; long maxImageBytes; long maxPdfBytes

### A.9 PublicShowcase（11 个）

- **Advisor**：String initials; String name; String role; String description; List<String> tags
- **Award**：String competition; String category; String level; String prize
- **ExternalLink**：String platform; String label; String url; boolean enabled
- **Home**：Profile profile; Advisor advisor; Statistics statistics; List<Project> projects; List<Member> members; Map<String, List<RankingEntry>> rankings; int rankingTotalCount; List<Update> updates; List<Award> awards; List<Sponsor> sponsors; List<ExternalLink> externalLinks; HomepageModels.HomepageContent homepageContent
- **Member**：String slug; String initials; String name; String gradeAndMajor; List<String> tags; int points; int rank; boolean core; boolean visible
- **Profile**：String name; String displayName; String fullName; String slogan; String description; List<String> researchDirections
- **Project**：String slug; String number; String category; String title; String summary; String status; String lead; int memberCount; List<String> tech; String result; String repositoryUrl; String documentUrl
- **RankingEntry**：int rank; String memberSlug; String name; String initials; String primaryTag; int points
- **Sponsor**：String name; String type; String description; List<String> focus; String logoUrl; String websiteUrl; String cooperationDescription
- **Statistics**：int activeProjects; int members; int achievements
- **Update**：String publishedAt; String type; String title; String slug

### A.10 InterviewScheduleModels（8 个）

- **AdminSessionView**：UUID id; Instant startAt; Instant endAt; String location; int capacity; int bookedCount; int firstYearCount; int secondYearCount; InterviewSessionStatus status; String publisherUsername; List<InterviewerView> interviewers; List<QueueEntryView> queue; boolean currentUserInterviewer
- **ApplicantBookingView**：UUID bookingId; UUID sessionId; Instant startAt; Instant endAt; String location; int queueNumber; Integer currentlyCalledNumber; InterviewBookingStatus status; InterviewDecision interviewDecision; boolean canCancel
- **ApplicantScheduleView**：boolean eligible; String message; ApplicantBookingView booking; List<ApplicantSessionView> availableSessions
- **ApplicantSessionView**：UUID id; Instant startAt; Instant endAt; int remainingPlaces; InterviewSessionStatus status
- **InterviewResultRequest**：Integer score; String evaluation; List<String> suggestedTags; InterviewDecision decision; Boolean passed
- **InterviewerView**：UUID accountId; String username; String name; String role
- **QueueEntryView**：UUID bookingId; UUID applicationId; String applicantName; int queueNumber; InterviewBookingStatus status; InterviewDecision interviewDecision; Instant bookedAt
- **SessionRequest**：Instant startAt; Instant endAt; String location; int capacity; List<String> interviewerUsernames

### A.11 NotificationModels（8 个）

- **AccountMascotRequest**：UUID accountId; NotificationMascot mascot
- **AccountVisibilityRequest**：UUID accountId; Boolean visible
- **AccountVisibilityView**：UUID accountId; String username; String displayName; Role role; Boolean overrideVisible; boolean visible; NotificationMascot mascot
- **AdminVisibilityRequest**：Set<Role> visibleRoles; List<AccountVisibilityRequest> overrides; List<AccountMascotRequest> mascotOverrides
- **AdminVisibilityView**：Set<Role> visibleRoles; List<AccountVisibilityView> accounts
- **InboxView**：long unreadCount; List<NotificationView> messages; NotificationMascot mascot
- **NotificationView**：UUID id; String senderName; String type; String title; String summary; String targetPath; int aggregationCount; boolean read; Instant createdAt; Instant updatedAt
- **VisibilityView**：boolean visible; NotificationMascot mascot

### A.12 DiscussionModels（7 个）

- **AuthorView**：UUID accountId; UUID profileId; String name; String role; String avatarUrl
- **ContributionView**：long contentNumber; String type; UUID postId; String postTitle; String content; Instant createdAt
- **PostPage**：List<PostView> items; List<PostView> pinned; long totalCount; int page; int size; boolean hasMore
- **PostRequest**：String title; String content; Boolean announcement
- **PostView**：UUID id; long contentNumber; AuthorView author; String title; String content; long likeCount; boolean likedByMe; boolean canEdit; boolean canDelete; boolean announcement; boolean pinned; boolean canPin; Instant pinnedAt; Instant createdAt; Instant updatedAt; List<ReplyView> replies
- **ReplyRequest**：String content
- **ReplyView**：UUID id; long contentNumber; AuthorView author; String content; long likeCount; boolean likedByMe; boolean canEdit; boolean canDelete; Instant createdAt; Instant updatedAt

### A.13 MemberProfileModels（6 个）

- **CompleteQualificationRequest**：String memberCode; List<String> skillTags
- **ProfileView**：UUID id; String username; Role role; String name; String memberCode; String major; String className; String grade; String avatarUrl; String internalContact; MemberStatus status; List<String> skillTags; String headline; String profileHtml; int totalPoints; Integer currentRank; List<String> quizRecords; List<String> projectRecords; List<String> achievementRecords; boolean qualificationComplete; Instant updatedAt
- **ShowcaseOption**：UUID id; String title; String subtitle
- **ShowcaseSettings**：List<ShowcaseOption> projectOptions; List<ShowcaseOption> achievementOptions; List<UUID> featuredProjectIds; List<UUID> featuredCompetitionIds
- **UpdateProfileRequest**：String internalContact; String headline; String profileHtml
- **UpdateShowcaseRequest**：List<UUID> featuredProjectIds; List<UUID> featuredCompetitionIds

### A.14 ProjectModels（6 个）

- **CreateProjectRequest**：String projectName; String teamName; String description; ProjectType type; ProjectStatus status; UUID leaderProfileId; UUID advisorProfileId; Set<UUID> memberProfileIds; Set<UUID> administratorProfileIds; List<String> requiredSkillTags; LocalDate startDate; LocalDate endDate; List<String> stageGoals; String progressDescription; String outcomes; String gitRepositoryUrl; String documentUrl; boolean externallyVisible
- **MemberSummary**：UUID id; String name; String memberCode; Role role; String avatarUrl; List<String> skillTags
- **ProjectView**：UUID id; String projectName; String teamName; String description; ProjectType type; ProjectStatus status; MemberSummary leader; MemberSummary advisor; List<MemberSummary> members; List<MemberSummary> administrators; List<String> requiredSkillTags; LocalDate startDate; LocalDate endDate; List<String> stageGoals; String progressDescription; String outcomes; String gitRepositoryUrl; String documentUrl; String coverImageUrl; String coverImageOriginalName; boolean externallyVisible; boolean canEditProject; boolean canManageTeam; Instant createdAt; Instant updatedAt
- **PublicProjectView**：UUID id; String projectName; String teamName; String description; ProjectType type; ProjectStatus status; MemberSummary leader; MemberSummary advisor; List<MemberSummary> members; List<String> requiredSkillTags; LocalDate startDate; LocalDate endDate; List<String> stageGoals; String progressDescription; String outcomes; String gitRepositoryUrl; String documentUrl; String coverImageUrl; Instant updatedAt
- **UpdateProjectRequest**：String projectName; String description; ProjectType type; ProjectStatus status; UUID advisorProfileId; List<String> requiredSkillTags; LocalDate startDate; LocalDate endDate; List<String> stageGoals; String progressDescription; String outcomes; String gitRepositoryUrl; String documentUrl; boolean externallyVisible
- **UpdateTeamRequest**：String teamName; UUID leaderProfileId; Set<UUID> memberProfileIds; Set<UUID> administratorProfileIds

### A.15 FundModels（5 个）

- **EntryPage**：List<EntryView> entries; long totalCount; int page; int pageSize
- **EntryRequest**：FundEntryType type; BigDecimal amount; LocalDate occurredOn; String title; String description; UUID requestKey
- **EntryView**：UUID id; FundEntryType type; BigDecimal amount; LocalDate occurredOn; String title; String description; String operatorName; Instant recordedAt; UUID originalEntryId; String reversalReason; UUID reversalEntryId; String reversedBy; Instant reversedAt; String reason
- **ReverseRequest**：String reason; UUID requestKey
- **Summary**：boolean initialized; String currency; BigDecimal openingBalance; BigDecimal balance; BigDecimal income; BigDecimal expense; LocalDate openedOn; Instant updatedAt

### A.16 AuthModels（4 个）

- **AccountView**：UUID id; String username; Role role; List<String> permissions; boolean systemAdmin; boolean memberProfileAvailable; boolean recruitmentApplicationAvailable; String displayName; String avatarUrl
- **AuthResponse**：String accessToken; String tokenType; Instant expiresAt; AccountView account
- **ChangePasswordRequest**：String currentPassword; String newPassword
- **RegisterRequest**：^(?:[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+)$"; message = "请输入有效的邮箱" ) String username, String password

### A.17 DeadlineModels（3 个）

- **DeadlinePage**：List<Entry> entries; long totalCount; int page; int pageSize; LocalDate serverDate; Instant generatedAt
- **Entry**：SourceType sourceType; UUID sourceId; String milestoneKey; String title; String milestone; LocalDate deadlineDate; Instant deadlineAt; String status; String href; List<Participant> participants; long participantCount; String participantVisibility
- **Participant**：String name; String role

### A.18 MemberManagementModels（3 个）

- **CreateCoreStudentRequest**：^(?:[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+|\\+?[1-9](?:[ -]?\\d){6,14}|[a-z0-9_.-]{4,32})$"; message = "账号需为邮箱、手机号码或 4—32 位内部账号" ) String username, String temporaryPassword, String name, String memberCode, String major, String className, String grade, String internalContact, MemberStatus status, List<String> skillTags
- **PublicProfileView**：UUID id; Role role; String name; String major; String className; String grade; String avatarUrl; MemberStatus status; List<String> skillTags; String headline; String profileHtml; Integer totalPoints; Integer currentRank; List<String> projectRecords; List<String> achievementRecords; Instant updatedAt
- **UpdateMemberRequest**：String name; String memberCode; Role role; String major; String className; String grade; String internalContact; MemberStatus status; List<String> skillTags

### A.19 AdminOverviewService（2 个）

- **OverviewItem**：String key; String label; String hint; long count; String href
- **OverviewView**：List<OverviewItem> items; long totalPending; Instant generatedAt

### A.20 AchievementService（1 个）

- **Advisor**：MemberProfileEntity profile; String name

### A.21 HomepageModelController（1 个）

- **ModelView**：String modelUrl

### A.22 PointService（1 个）

- **PreviewPage**：List<PublicShowcase.RankingEntry> entries; int totalCount; int page; Instant updatedAt

### A.23 SponsorLogoController（1 个）

- **LogoView**：String logoUrl

## 附录 B：关键枚举、角色与权限矩阵

### B.1 角色 → 权限（`identity/model/Role.java`）

- `TEACHER` / `CORE_STUDENT`：全部 20 项管理权限（`SYSTEM_ADMIN, MEMBER_MANAGE, RECRUITMENT_MANAGE, TAG_MANAGE, QUIZ_MANAGE, POINTS_MANAGE, FUND_MANAGE, PROJECT_MANAGE, TASK_MANAGE, ACHIEVEMENT_MANAGE, CONTENT_MANAGE, EQUIPMENT_MANAGE, AI_MANAGE, EQUIPMENT_ACCESS, AI_USE, PROFILE_SELF_EDIT, DISCUSSION_ACCESS, NOTIFICATION_VIEW, QUIZ_PARTICIPATE, QUESTION_WRITE`）。
- `MEMBER`：`PROFILE_SELF_EDIT, DISCUSSION_ACCESS, NOTIFICATION_VIEW, QUIZ_PARTICIPATE, QUESTION_WRITE, EQUIPMENT_ACCESS, AI_USE`。
- `VISITOR`：`RECRUITMENT_SELF_EDIT, RECRUITMENT_SELF_VIEW, NOTIFICATION_VIEW`。
- `Permission` 全量 22 项：`SYSTEM_ADMIN, MEMBER_MANAGE, RECRUITMENT_MANAGE, TAG_MANAGE, QUIZ_MANAGE, POINTS_MANAGE, FUND_MANAGE, PROJECT_MANAGE, TASK_MANAGE, ACHIEVEMENT_MANAGE, CONTENT_MANAGE, EQUIPMENT_MANAGE, AI_MANAGE, EQUIPMENT_ACCESS, AI_USE, PROFILE_SELF_EDIT, DISCUSSION_ACCESS, NOTIFICATION_VIEW, QUIZ_PARTICIPATE, QUESTION_WRITE, RECRUITMENT_SELF_EDIT, RECRUITMENT_SELF_VIEW`。其中 `QUIZ_MANAGE / QUIZ_PARTICIPATE / QUESTION_WRITE` 为预留权限，**只有权限与字段，无业务功能**，删除前必须确认（AGENTS 约定）。`TAG_MANAGE`、`SYSTEM_ADMIN`、`DISCUSSION_ACCESS` 等在当前接口里未见独立使用（随角色硬编码授予）。

### B.2 业务枚举

- `Role`：`TEACHER, CORE_STUDENT, MEMBER, VISITOR`（数据库 `accounts.role` ENUM）
- `RecruitmentStage`：`SIGNUP, SCREENING, INTERVIEW, SKILL_TEST, PROBATION, FORMAL_MEMBER, REJECTED`；**PROBATION 已停用（仅保留读取/历史），流程为 SIGNUP → SCREENING → INTERVIEW → SKILL_TEST → FORMAL_MEMBER**
- `MemberStatus`：`CANDIDATE, TRIAL, OFFICIAL, PAUSED, EXITED`；**仅 TRIAL / OFFICIAL 仍可选**，其余停用仅保留读取
- `TaskType`：`ONBOARDING, STANDARD, BOUNTY`；`TaskStatus`：`DRAFT, PUBLISHED, CLOSED`；`TaskAssignmentStatus`：`PENDING, SUBMITTED, APPROVED, REJECTED, ABANDONED`
- `FundEntryType`：`OPENING, INCOME, EXPENSE, REVERSAL`；`SourceType`（日程/来源）：`STANDARD, BOUNTY, ONBOARDING, COMPETITION, PROJECT`
- `DiscussionModels.SortMode`：`NEWEST, OLDEST, ID_ASC, ID_DESC, MOST_LIKED, MOST_REPLIED`；`PointModels.LeaderboardPeriod`：`TOTAL, DAY, WEEK, MONTH, YEAR`
- `EquipmentCategory`：`DRONE(无人机平台), INSTRUMENT(测试仪器), WORKBENCH(实验台/电源), SENSOR(传感器/相机), FABRICATION(3D打印/加工), GENERAL(通用设备)`；`EquipmentStatus`：`AVAILABLE(在库可借), BORROWED(借出中), MAINTENANCE(维修中), SCRAPPED(已报废)`；借用 `BorrowStatus`：`SUBMITTED, APPROVED, BORROWED, RETURNED, REJECTED, CANCELLED`；归还 `ReturnCondition`：`INTACT, ABNORMAL`；维修 `MaintenanceStatus`：`PENDING_REVIEW, OPEN, IN_PROGRESS, RESOLVED, CLOSED, REJECTED`；`MaintenanceUrgency`：`LOW, MEDIUM, HIGH, URGENT`
- `AiEnums.ModelProvider`：`DEEPSEEK, QWEN, OPENAI_COMPATIBLE`；`ModelType`：`LLM, EMBEDDING`；`SkillSource`：`FILE, MANUAL`；`BusinessContextType`：`GENERAL(通用助手), EQUIPMENT(设备台账), BORROWING(借用申请), MAINTENANCE(维修工单), CONSUMABLE(耗材库存)`
