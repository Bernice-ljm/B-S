# 6A-1C-I-1H-2G 课程基础功能完成度盘点与 V9 依赖裁决

- 审查日期：2026-12-13（Asia/Shanghai）
- 项目根目录：`D:\Desktop\study\bs`
- 审查方式：只读代码、Migration、前端、测试和历史验收材料审查
- 最终状态：`COURSEWORK_GAP_REVIEW_COMPLETE_WITH_LIMITATIONS`
- V9 依赖结论：`DEFER_V9`
- V9 执行状态：`BLOCKED`（本轮未解除）

## 0. 结论摘要

现有 V1–V8 已经提供课程审批核心所需的组织和流程数据基础：研发、市场、财务三个部门，用户正式部门，角色，部门审批职责及人员任职，固定和自定义流程模板，申请及三类业务明细，流程实例、节点、实际审批人快照、定义快照、审批日志、附件和通知表。当前业务代码也已经能够使用 V1–V8 完成采购和自定义申请的提交、顺序审批、禁止自审、审批人归属校验、幂等、快照和历史查询。

V9 没有新增差旅、报销、附件、通知、模板编辑或审批运行所需的数据结构。它新增的是部门版本、自父级约束、部门层级写锁、用户组织聚合版本、普通岗位及普通主岗位历史。当前 Java、Vue 和 TypeScript 业务代码没有引用这些 V9 对象；只有 V9 Migration 和对应 Migration 测试引用它们。因此，没有代码证据支持“必须先执行 V9，才能实现课程核心业务”。本报告选择 `DEFER_V9`。

当前课程项目仍有较大业务缺口：差旅和报销没有创建 API、写服务、页面和详情；附件只有表结构、草稿读取和授权判断，没有上传下载链路；通知只有表结构，没有服务、接口和页面；模板只能消费已发布数据，管理员不能通过界面创建、编辑、发布或停用；采购缺少可保存编辑的草稿、报价附件/截图、项目字段和完整明细交互；已办、撤回、复制重提、筛选统计也尚未实现。

V9 当前仍会影响一个工程入口：Compose 的 migrator 扫描整个 `classpath:db/migration`，当前构建产物包含 V9 时会尝试执行它。该问题属于 Migration 打包和执行范围耦合，不表示课程业务依赖 V9。后续若接受 `DEFER_V9`，需要通过受审查的构建/迁移范围决策确保课程环境只执行已批准版本；本轮没有修改任何门禁或配置。

## 1. 审查范围、材料版本与证据标准

### 1.1 实际读取的最高优先级材料

本轮实际读取：

- 原始任务书：`docs/3240105697-李京蔓-中期设计文档-新版PDF/assignment(2026).pdf`。
  - 页数：6。
  - SHA-256：`E0B798F8630CD287F9E4DC99F63AEC36FD4AC7709D185326290506AD6322C414`。
  - 课程要求主要位于第 1–4 页。
- 中期设计：`docs/3240105697-李京蔓-中期设计文档-新版PDF/06-企业审批系统中期设计文档-完整版.pdf`。
- 范围与路线材料：`docs/6A-0-baseline-and-risk-register.md`、`docs/6A-0-gap-analysis-and-implementation-roadmap.md`。
- 组织管理设计：`docs/6A-1C-design-contract.md`、`docs/6A-1C-cross-stage-compatibility-review.md`。
- 上轮范围审查：`docs/6A-1C-I-1H-2F-coursework-scope-and-ps51-adaptation-plan.md`。
- 当前 V1–V9 SQL、Java/Mapper、Vue/TypeScript、JUnit 和 Playwright 文件。
- 6A-1A、6A-1B 验收报告，仅作为历史运行证据。

### 1.2 当前代码和 Git 基线

- Branch：`master`。
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- `origin/master`：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- Ahead/behind：`0/0`。
- 暂存区：空。
- 工作区已有大量 6A-1A/1B 修改、被标记删除的旧 PDF、未跟踪 V8/V9、代码、测试、报告和用户资产。本轮没有清理、暂存或覆盖这些内容。
- 项目根目录没有适用的 `AGENTS.md`；`gsap-skills/AGENTS.md` 位于独立第三方目录，不适用于本项目。

### 1.3 状态与证据口径

| 状态 | 本报告使用条件 |
|---|---|
| `COMPLETE` | 当前前后端关键链路、持久化和授权均存在，并有相匹配的自动化或历史验收证据 |
| `PARTIAL` | 已有部分可用实现，但缺少课程要求中的关键步骤、交互、校验或充分证据 |
| `NOT_IMPLEMENTED` | 没有用户可用的实现；只有表、领域对象或测试 fixture 不算完成 |
| `BLOCKED_BY_V9` | 当前实现有对 V9 字段/表的具体引用，不执行 V9 将直接失败 |
| `BLOCKED_BY_OTHER` | 存在另一个明确阻断项 |
| `UNVERIFIED` | 文件不足，或必须运行才能判断且没有可信历史证据 |

本轮没有运行测试。6A-1A 的 MySQL 220/220、浏览器 4/4，6A-1B 的 MySQL 229/229、浏览器 5/5是 `HISTORICAL_EVIDENCE`，不能描述为本轮结果。测试文件存在也不等于当前工作区已通过。

## 2. 原始课程任务要求矩阵

| 类别 | 要求 | 原始依据 | 分类 |
|---|---|---|---|
| 基础目标 | 可运行企业审批 Web 应用，覆盖采购、差旅、报销和管理员自定义流程 | 第 1 页 1.1 | `MANDATORY` |
| 数据与部署 | 数据库持久化、可复现 Docker 部署 | 第 1、4 页 | `MANDATORY` |
| 账户入口 | 注册、登录、退出、个人信息 | 第 1 页 1.2.1 | `MANDATORY` |
| 工作台 | 我的申请、待办、已办、通知中心、独立管理员入口 | 第 1 页 1.2.1 | `MANDATORY` |
| 申请生命周期 | 保存草稿、编辑/删除、提交、详情、当前审批人、历史、撤回、终态复制重提 | 第 1、3 页 | `MANDATORY` |
| 查询 | 类型、状态、时间、关键词筛选和分页 | 第 1 页 | `MANDATORY` |
| 组织 | 至少研发、市场、财务三个部门 | 第 1 页 1.2.2 | `MANDATORY` |
| 身份权限 | 管理员确认部门和高权限角色；客户端不能自提权；服务端授权 | 第 1–2 页 | `MANDATORY` |
| 管理功能 | 管理部门、用户、角色、流程模板及系统配置，变更留痕 | 第 2–3 页 | `MANDATORY` |
| 采购 | 结构化申请、至少两明细、报价、选择理由、附件/依据、单一来源例外 | 第 2 页 | `MANDATORY` |
| 差旅 | 地点、时间、目的、同行人、交通、预算、附件、日期/预算校验、进度 | 第 2 页 | `MANDATORY` |
| 报销 | 至少三费用项、精确合计、票据、无票例外、来源申请、部门和财务审批 | 第 2–3 页 | `MANDATORY` |
| 自定义模板 | 管理界面创建/编辑/启停，不得靠改代码或直接 SQL；字段、范围、版本 | 第 3 页 | `MANDATORY` |
| 自定义审批 | 至少两个顺序节点；指定用户和申请人部门负责人规则 | 第 3 页 | `MANDATORY` |
| 快照 | 提交时冻结路径、规则和实际审批人；配置变化不改写旧实例 | 第 3 页 | `MANDATORY` |
| 审批安全 | 当前节点、禁止越级、禁止自审、并发/重试不重复流转 | 第 2–3 页 | `MANDATORY` |
| 审批日志 | 申请/版本、节点、操作人、动作、意见、时间、结果持久化 | 第 3 页 | `MANDATORY` |
| 通知 | 新待办、通过、驳回、撤回；未读数、已读、详情跳转、去重和归属授权 | 第 3 页 | `MANDATORY` |
| 附件 | 上传、票据/报价/申请关联、预览下载鉴权、类型和大小限制 | 第 1–3 页 | `MANDATORY` |
| 统计 | 个人/待办统计、授权部门统计、明确口径和至少一种图表 | 第 3 页 | `MANDATORY` |
| 移动端 | 手机完成核心操作和响应式体验 | 第 1、4 页 | `OPTIONAL`，重点提分 |
| 外部提醒 | 邮件、Web Push 或 App 后台推送 | 第 4 页 | `OPTIONAL` |
| 高级流程 | 会签/或签、委托、催办、可视化编辑 | 第 1、4 页 | `OPTIONAL` |
| 智能票据 | OCR、跨申请重复票据预警 | 第 1、4 页 | `OPTIONAL` |
| PENDING 状态机、授权版本 | 项目为满足身份安全选定的实现方式 | 6A-1A/1B 契约 | `DESIGN_DECISION` |
| 部门树、普通岗位历史、组织聚合版本 | 6A-1C 组织治理模型 | `docs/6A-1C-design-contract.md` | `DESIGN_DECISION` |
| ECDSA/Merkle/Observer/Runner | V9 执行风险控制工具 | I-1H 系列设计 | `ENGINEERING_EXTRA` |

## 3. 当前课程功能完成度总矩阵

| 功能 | 状态 | 当前代码事实 | 测试/运行证据 | V9 依赖 |
|---|---|---|---|---|
| 注册 | `COMPLETE` | `/api/auth/register`、注册页、事务创建待确认用户和部门申请 | 6A-1A 历史 MySQL/E2E；当前测试文件存在 | 无 |
| 登录、退出、Session、CSRF | `COMPLETE` | `AuthController`、`SecurityConfig`、Session/CSRF 轮换与退出 | 6A-1A/1B 历史证据 | 无 |
| 个人资料 | `COMPLETE` | GET/PATCH `/api/auth/me`，只改姓名/邮箱；`ProfileView` | 6A-1A 历史证据 | 无 |
| 身份审核、停用恢复、角色管理 | `COMPLETE` | `AdminController`、`AdminManagementService`、5 个管理页面 | 6A-1B 历史 229/229、E2E 5/5 | 无 |
| 初次正式部门归属 | `COMPLETE` | 审核批准更新 `users.department_id`，激活并授予 EMPLOYEE | 6A-1B 历史证据 | 无 |
| 部门 CRUD/启停 | `NOT_IMPLEMENTED` | 无 Controller/Service/API/页面 | 无对应业务测试 | 无；V1 已有 departments |
| ACTIVE 用户调部门 | `NOT_IMPLEMENTED` | 无调岗/改部门 API | 无 | 无；V1+V8 可支撑最小实现 |
| 审批职责维护 | `NOT_IMPLEMENTED` | 解析器可读，管理员无写入口 | 只有解析和 fixture 测试 | 无；V1 已有两张职责表 |
| 系统配置管理 | `NOT_IMPLEMENTED` | 无配置管理模块 | 无 | 无 |
| 采购创建与提交 | `PARTIAL` | 可创建并立即提交；结构化明细、报价和服务端合计存在 | 历史采购 E2E，当前集成测试存在 | 无 |
| 采购草稿编辑/删除 | `NOT_IMPLEMENTED` | 无 PUT/PATCH/DELETE；页面只有“保存并提交” | 无 | 无 |
| 差旅用户链路 | `NOT_IMPLEMENTED` | 无创建/更新/详情 API，无页面 | 只有读取 fixture 与校验器代码 | 无 |
| 报销用户链路 | `NOT_IMPLEMENTED` | 无创建/更新/详情 API，无页面 | 只有读取 fixture 与校验器代码 | 无 |
| 自定义申请消费 | `PARTIAL` | 能列出已发布模板、填值、提交、双节点审批 | 历史 E2E 与当前测试存在 | 无 |
| 模板管理 | `NOT_IMPLEMENTED` | 无管理员模板 Controller/Service/API/页面 | 测试和 Seeder 通过直接 SQL 建模板 | 无 |
| 待办 | `COMPLETE` | `/api/workflow/tasks/pending` 和 `TasksView` | 历史 E2E/集成测试 | 无 |
| 已办 | `NOT_IMPLEMENTED` | 无 API、路由或页面 | 无 | 无 |
| 通过/驳回 | `COMPLETE` | 锁内校验、幂等、日志、终态及下一节点激活 | 历史 E2E 与并发测试报告 | 无 |
| 当前节点/禁止越级/禁止自审 | `COMPLETE` | `requireActor`、`requireActionable`、冻结 assignee 校验 | 单元/集成及历史验收 | 无 |
| 流程与人员快照 | `COMPLETE` | V3/V5、提交时 definition/rule/assignee snapshot | 快照、提交、审批测试及历史证据 | 无 |
| 审批日志与详情历史 | `COMPLETE` | `approval_logs`、提交/审批同事务写入、详情展示 | 历史采购/自定义 E2E | 无 |
| 撤回 | `NOT_IMPLEMENTED` | 仅领域方法，无 Controller/Service/Mapper 事务链路 | 领域行为不能证明用户功能 | 无 |
| 复制重提 | `NOT_IMPLEMENTED` | 无 API/页面/来源关联命令 | 无 | 无 |
| 通知中心 | `NOT_IMPLEMENTED` | 只有 `notifications/outbox_events` 表；无 Java/Mapper/API/Vue | 无 | 无 |
| 附件上传/下载 | `NOT_IMPLEMENTED` | 有表、草稿读取和授权函数；无存储 Service/Controller/API/页面 | 授权单元测试不构成文件链路 | 无 |
| 我的申请 | `PARTIAL` | 有分页参数和列表；无筛选条件 | 历史 E2E覆盖基本列表 | 无 |
| 搜索筛选 | `NOT_IMPLEMENTED` | 我的申请/待办只有 page/size；无类型/状态/时间/关键词 | 无 | 无 |
| 统计和图表 | `NOT_IMPLEMENTED` | 无统计 API/页面 | 无 | 无 |
| V1–V8 Migration | `COMPLETE`（历史证据） | SQL 完整存在 | 6A-1B 报告记录空库 V1–V8 和 V7→V8 PASS | 无 |
| Docker 编排 | `BLOCKED_BY_V9`（当前打包入口） | Compose 完整，但 migrator 扫描 classpath，当前包含 V9 | 本轮未启动；旧历史结果早于当前 V9 | 仅执行打包耦合，不是业务依赖 |
| 初始化数据 | `PARTIAL` | V1 有三部门、用户、角色和审批职责；Acceptance Seeder 有双节点模板 | 历史 E2E使用隔离数据 | 缺正式演示凭据说明和完整业务样例；无 V9 业务依赖 |

## 4. 账户、管理和组织功能证据

### 4.1 已完整实现的账户与身份链路

`AuthController` 提供注册选项、注册、CSRF、重新申请、登录、个人资料读写；退出由 Spring Security `/api/auth/logout` 处理。`SecurityConfig:102-112` 将公开身份接口、受限身份接口、管理员接口和业务接口分开授权，写请求仍受 CSRF 保护。

`UserIdentityService`、`MembershipRequestMapper`、`UserMapper` 和 V1/V8 支撑注册、资料更新、待确认状态和唯一性。`AdminManagementService:96-132` 在身份批准时处理申请、正式部门、ACTIVE、EMPLOYEE、`authorization_version` 和审计；角色授予撤销、管理员停用撤权、恢复不恢复管理员也已有代码。

前端存在：

- `/register`、`RegisterView.vue`。
- `/profile`、`ProfileView.vue`。
- `/admin/identity-reviews` 及详情。
- `/admin/users` 及详情/角色。
- `/admin/audit-logs`。

历史验收与这些当前文件相匹配，因此账户与 6A-1B 身份管理可判 `COMPLETE`，但本轮没有重跑。

### 4.2 组织管理仍缺少的能力

当前 `AdminController` 只有身份审核、用户状态、角色和审计接口，没有部门、用户调部门或审批职责写接口。前端路由也没有 `/admin/organization`、`/admin/approval-positions` 等页面。

原任务要求系统管理员管理部门，并且部门负责人配置不能依赖直接改数据库。当前只能使用 V1 初始化的三部门和审批职责，无法从管理界面维护，因此：

- “至少有三个部门”已经满足数据初始化要求。
- “管理员管理部门”未实现。
- “管理员维护部门负责人/财务审批职责”未实现。
- 新用户首次部门归属可通过身份审核完成；ACTIVE 用户后续调部门未实现。

上述缺口不依赖 V9：V1 已有 `departments`、`users.department_id`、`approval_positions`、`position_assignments`；V8 已有 `authorization_version`。课程最小实现可以在这些表上使用事务、行锁、唯一约束和审计完成。V9 的部门版本/层级锁会增强并发控制，但不是建立基本管理入口的不可替代前提。

## 5. 采购、差旅和报销详细缺口

### 5.1 采购：`PARTIAL`

当前完整部分：

- `POST /api/applications/procurement` 创建 DRAFT。
- DTO 要求至少两条明细，并校验数量、单价、日期和长度。
- Service 以精确小数计算行金额和总额，要求一个选中报价、普通采购至少两报价、非最低价理由、单一来源理由。
- V1/V4 保存明细、报价、单一来源、购买链接字段。
- 提交复用统一工作流；固定采购流程是部门负责人→财务两节点。
- 详情显示采购明细、报价、流程进度和审批历史。
- 当前集成测试 `realSessionCsrfProcurementAndCustomFlowsEnforceAuthorizationAndReachTerminalStates` 覆盖通过/驳回和越权；历史 E2E 也记录采购通过/驳回。

课程缺口：

- `NewApplicationView` 创建成功后立即提交，没有“仅保存草稿”、重新打开、编辑或删除。
- 明细只能添加，界面没有删除；没有项目字段；页面没有规格输入，虽然后端 DTO/表支持。
- 页面没有购买链接输入，发送时固定 `purchaseUrl:null`。
- 没有报价附件、截图、上传或绑定。
- 页面没有删除报价；单一来源时仍由后端要求恰好一个选中报价，交互没有形成完整例外体验。
- 当前详情不显示采购预算上限、选中理由、购买链接和附件。

采购可以直接在 V1–V8 上补齐，不依赖 V9。

### 5.2 差旅：`NOT_IMPLEMENTED`

已有基础不能误判为完成功能：

- V1 有 `travel_details`；V4 增加交通方式和 `travel_companions`。
- `MyBatisApplicationDraftRepository` 能读取测试 fixture。
- `SubmissionDraftValidator` 有日期、自然日时长和预算合计校验。
- `DefaultFixedWorkflowRegistry` 定义差旅的部门负责人审批节点。

缺少：

- 创建/更新/删除差旅 DTO、Controller、Service 和写 Mapper。
- 出发地、目的地、起止时间、目的、同行人、交通、预算、附件的前端表单。
- 草稿保存、编辑、提交入口。
- 差旅详情投影和页面展示。
- 差旅状态、终态和附件 E2E。
- 获批差旅作为报销来源的查询 API。

`SubmissionDraftValidatorTests` 当前只构造采购，没有差旅单元案例；Repository 集成测试读取直接插入的 fixture，不能证明用户链路。差旅不依赖 V9。

### 5.3 报销：`NOT_IMPLEMENTED`

已有基础：

- V1 有 `reimbursement_details`、`expense_items`、`item_receipts` 和来源申请 FK；V4 增加票据号码。
- Draft Repository 能读取费用项和票据 fixture。
- Validator 有至少三项、精确合计、票据或无票原因校验。
- 固定报销流程已定义为部门负责人→财务。

缺少：

- 报销创建/更新/删除 API、Service、写 Mapper和页面。
- 来源候选只能是本人已批准采购/差旅的服务端校验。
- 费用明细增删改、前端即时合计和服务端完整重算链路。
- 票据上传/绑定、文件类型/大小限制、同单去重和无票例外展示。
- 报销/来源详情、部门负责人和财务审批 E2E。
- 独立报销与关联报销两条可演示路径。

这些表均在 V1–V4；固定审批定义在 Java 中，不依赖 V9。

## 6. 模板管理、通知和附件缺口

### 6.1 自定义流程消费为 `PARTIAL`，模板管理为 `NOT_IMPLEMENTED`

已经存在的运行基础：

- V1/V4/V7 定义模板、版本、字段、节点、适用部门和发布后不可变保护。
- `PublishedWorkflowTemplateRepository` 和 Adapter 能读取发布版本。
- 规则解析支持 `DIRECT_USER` 与 `APPLICANT_DEPARTMENT_DUTY`。
- 前端能列出已发布模板并提交自定义申请。
- 提交时冻结定义、规则和实际审批人；当前双节点 E2E证明顺序激活。

未完成的课程要求：

- 没有管理员模板列表、创建、编辑、字段管理、节点排序、校验、发布、停用 API或页面。
- 当前测试与 `AcceptanceDataSeeder` 通过直接 SQL 创建两节点模板，原任务明确不接受用直接数据库操作替代管理界面。
- 前端自定义字段一律用 `el-input`，没有按数字、金额、日期、单选和附件类型渲染。
- Service 明确拒绝 ATTACHMENT 字段，提示等待附件阶段。

模板管理所需表、版本和快照都已在 V1–V7，不依赖 V9。

### 6.2 通知中心：`NOT_IMPLEMENTED`

V1 已创建 `notifications` 和 `outbox_events`，但当前主代码没有通知领域 Service、Mapper、Controller，也没有前端 API、路由、列表、未读数或标记已读。提交、审批通过和驳回事务没有写通知；撤回本身也未实现。

因此临时 `ElMessage`、审批历史或日志不能作为通知中心。通知不依赖 V9。

### 6.3 附件管理：`NOT_IMPLEMENTED`

当前已有：

- V1 的 `attachments`、`attachment_binds`、`item_receipts`，V4 的动态附件关联。
- Compose 的 `attachment-volume` 和 `ATTACHMENT_STORAGE_PATH`。
- Draft Repository 读取附件元数据。
- `AuthorizationService.canDownloadAttachment` 根据所属申请重新鉴权。

但没有上传/下载 Controller、存储 Service、元数据创建、临时文件状态、绑定命令、文件内容响应、删除/清理生命周期或前端组件。授权函数没有被实际下载端点调用。当前状态不能超过 `NOT_IMPLEMENTED`。附件不依赖 V9。

## 7. 审批执行、查询和生命周期分析

### 7.1 已完成的审批核心

`WorkflowSubmissionService` 在同一事务中：锁申请、校验所有者和草稿版本、复核完整 Draft、解析全部审批人、写定义/规则/人员快照、创建全部节点、只激活第一任务、更新申请状态、写提交日志和幂等结果。

`WorkflowTaskActionService` 在同一事务中校验：

- 操作者就是当前任务审批人。
- 操作者不是申请人。
- 申请/实例/当前节点/任务均处于可操作状态。
- 当前任务与冻结审批人一致。
- 后续节点通过冻结审批人快照激活，不重新解析当前组织配置。
- 驳回取消后续等待节点；通过只激活下一个节点或完成申请。
- 同一幂等键重放结果，不重复写日志。

V3 保存实际审批人，V5 保存定义与规则快照，V6强化日志关系，V7保护已发布模板。上述课程核心语义不依赖 V9。

### 7.2 仍未完成的审批周边功能

- 只有待办，没有已办接口和页面。
- 只有“我的申请”基本分页，没有类型、状态、时间、关键词筛选。
- 撤回只有领域对象方法，没有 Web/Service/Mapper 原子事务及与审批竞争控制。
- 已驳回/撤回申请没有复制重提。
- 没有个人、部门、财务统计或图表。
- 详情授权允许申请人和所有冻结审批人查看；这符合必要参与者读取，但尚未实现任务书所述的额外授权统计/企业范围读取。

这些缺口均可在 V1–V8 之上实现。

## 8. V1–V8 当前能力分析

### 8.1 最小组织管理能力

V1 直接提供：

- `departments(id, department_code, name, parent_id, status)`，code 唯一。
- `users.department_id` 外键；ACTIVE 用户必须有正式部门。
- `roles` 和 `user_roles`。
- `membership_requests`，支持部门加入和角色申请审计字段。
- `approval_positions(department_id, duty_key, effective_from/to, status)`。
- `position_assignments(position_id, user_id, PRIMARY/BACKUP, assigned_at/ended_at)`，每个职责最多一个未结束 PRIMARY。
- 初始化研发、市场、财务三部门。
- 初始化研发/市场部门负责人、财务审批人和企业审批人职责及 PRIMARY 人员。

V8 增加 `users.authorization_version` 和管理员审计/Bootstrap 能力。因此，不执行 V9 时已经能够：

1. 展示并使用三个必需部门。
2. 在身份审核时给用户设置正式部门。
3. 用现有职责表确定部门负责人和财务审批人。
4. 在服务端解析具体审批人并拒绝停用、歧义或自审候选。
5. 用 V3/V5 在提交时冻结实际审批人、规则和定义。
6. 保持已提交实例不受后续职责人员变化影响。

当前缺失的是这些表的管理员写服务和页面，不是数据结构本身。

### 8.2 三类业务、模板与附件通知数据能力

V1 已创建采购、差旅、报销、费用项、附件、通知、模板、流程实例和日志表；V2–V7分别补齐状态、人员快照、课程字段、定义快照、日志关系和模板不可变保护。

所以“表存在”已经满足后续实现基础，但不能据此判定差旅、报销、通知或附件功能完成。业务写服务、授权端点、页面和测试仍需实现。

## 9. V9 新增能力及必要性分析

### 9.1 V9 实际持久变更

忽略执行前漂移检查，V9 的持久 DDL 只有：

1. `departments.row_version` 与非负 CHECK、自父级 CHECK。
2. `users.organization_version` 与非负 CHECK。
3. `organization_command_locks`，初始化 `DEPARTMENT_HIERARCHY`。
4. `job_positions`：普通 HR/组织岗位。
5. `user_job_assignments`：用户普通主岗位历史及 assigned/ended actor。

V9 不修改 `approval_positions` 或 `position_assignments` 的业务列，不新增任何差旅、报销、通知、附件、模板或审批快照表。

### 9.2 按课程必要性分类

| V9 内容 | 分类 | 理由 |
|---|---|---|
| 部门 `row_version` | 对课程有直接帮助的增强 | 改名/启停/改父级可做乐观并发；课程要求并发可靠，但可用行锁和条件 UPDATE 替代 |
| 部门不能自指父级 CHECK | 对课程有帮助的增强 | 防止一种树错误；课程只硬性要求三个部门，没有强制部门树 |
| `DEPARTMENT_HIERARCHY` 锁 | 可延期工程增强 | 串行化高级树写操作；最小三部门管理不要求完整树并发治理 |
| `organization_version` | 可延期设计增强 | 保护正式部门+普通主岗位聚合；当前代码没有该聚合，也未引用该字段 |
| `job_positions` | 可延期扩展 | 表达普通 HR 岗位；课程审批职责已由 V1 的 approval positions 表达 |
| `user_job_assignments` | 可延期扩展 | 保存普通主岗位历史；课程没有要求普通 HR 岗位任职历史 |

没有一项 V9 DDL 是当前课程硬性功能不可替代的基础。

### 9.3 当前业务代码是否依赖 V9

对 `organization_version`、`organization_command_locks`、`job_positions`、`user_job_assignments` 和 V9 的 department `row_version` 进行全仓搜索后：

- Java 主代码：无引用。
- Vue/TypeScript：无引用。
- Mapper：无引用。
- 引用仅存在于 V9 SQL、`OrganizationManagementMigrationTests` 和 6A-1C 设计/报告。

6A-1B 的身份批准仍只更新 `status`、`department_id`、`authorization_version`；没有因未执行 V9 而读取不存在列。因此当前业务二进制在 V1–V8 schema 上没有静态 V9 字段依赖。

## 10. 每项课程功能的 V9 依赖裁决

| 课程功能 | V9 依赖 | 具体依据 | 不执行 V9 的实现路径 | 快照/权限影响 |
|---|---|---|---|---|
| 三部门初始化 | 不依赖 | V1:611-614 已插入三部门 | 直接保留 V1 数据 | 无 |
| 注册申请部门 | 不依赖 | V1 membership + 6A-1A Service | 继续使用现链路 | 无 |
| 身份批准设置正式部门 | 不依赖 | `AdminManagementService:114-115` 只用 V1+V8 列 | 保持原事务 | 授权版本已使 Session 失效 |
| 部门 CRUD | 不依赖 | V1 departments 已有 code/name/parent/status | 新增 V1 表上的管理 Service；条件 UPDATE/行锁/审计 | 不改历史申请的 department_id 快照语义 |
| ACTIVE 用户调部门 | 不依赖 | V1 users.department_id + V8 authorization_version | 锁用户和两部门，更新部门与授权版本 | 旧 Session 失效；已提交流程不改 |
| 部门负责人维护 | 不依赖 | V1 approval_positions/assignments | 新增受控职责写服务 | 只影响未来提交；V3 快照保护旧实例 |
| 财务审批人维护 | 不依赖 | 同上 | 同上 | 同上 |
| 指定用户规则 | 不依赖 | `DirectUserRule` 与 Resolver 已实现 | 模板管理写入既有 rule JSON | 提交时冻结用户 |
| 部门负责人规则 | 不依赖 | `ApplicantDepartmentDutyRule` 和 V1 职责表 | 继续使用现 Resolver | 提交时冻结 assignment/user |
| 采购 | 不依赖 | V1/V4 业务表和固定流程 | 补草稿、附件和 UI | 不影响现快照 |
| 差旅 | 不依赖 | V1/V4 表、固定流程和 validator | 新增写链路和页面 | 复用提交快照 |
| 报销 | 不依赖 | V1/V4 表、固定两节点流程 | 新增写链路、来源/票据和页面 | 复用提交快照 |
| 模板管理 | 不依赖 | V1/V4/V7 已有模板版本模型 | 新增管理 API/UI | 发布版本不可变；实例另有 V5 快照 |
| 审批执行 | 不依赖 | V1–V6 + 当前 Service | 继续现链路 | 已完整使用快照 |
| 通知 | 不依赖 | V1 notifications/outbox | 在提交/审批/撤回事务内写 | 不改变审批权限 |
| 附件 | 不依赖 | V1/V4 表和当前授权 context | 新增存储与端点 | 下载重新执行申请授权 |
| 撤回/复制 | 不依赖 | V1 状态和来源字段已存在 | 新增事务服务、幂等、日志、通知 | 撤回不改已记录快照 |
| 查询统计 | 不依赖 | V1 申请/部门/状态/金额索引基础存在 | 新增授权查询和明确口径 | 后端控制数据范围 |
| Docker 当前迁移入口 | **执行入口依赖** | Flyway location 是整个 classpath，当前包含 V9 | 明确批准的 version/file 范围后再构建；不得临时绕门禁 | 与业务语义无关 |

没有课程业务被判为 `BLOCKED_BY_V9`。Docker 当前迁移入口是唯一与 V9 直接耦合的工程路径。

## 11. V9 最终决策

最终选择：`DEFER_V9`。

证据链：

1. V1–V8 已包含三部门、正式部门、角色、审批职责、负责人/财务人员、模板、快照和全部课程业务表。
2. 当前审批人解析直接查询 V1 的 `approval_positions/position_assignments`。
3. V3/V5 已冻结实际审批人、规则和定义，V9 不参与快照。
4. 当前业务源码没有读取 V9 新字段或表。
5. 尚未完成的课程功能均缺 Controller/Service/API/UI，而不是缺 V9 数据对象。
6. V9 的普通岗位和组织历史是合理扩展，但原任务没有要求。
7. 执行 V9 及其安全框架已经延迟更高优先级的差旅、报销、附件、通知和模板管理。

`DEFER_V9` 不等于删除 V9、降低 Migration 安全或绕过门禁。本轮没有修改 V9。后续需先由用户批准以下一种明确处置：

- 将未执行的 V9 从课程交付 Migration 集中隔离，保留在设计/后续分支；或
- 为课程构建冻结受控的 Flyway target/locations，确保不意外执行 V9；或
- 未来课程核心闭合后，再恢复 V9 的精简安全执行计划。

具体处置必须经过独立变更授权和验证，不能临时改名、删除 SQL 或在未知数据库上试跑。

## 12. 后续课程开发优先级

建议不再新增 V9 审计子阶段，按下列业务依赖推进。

### 优先级 0：冻结课程 Migration 边界

先批准 `DEFER_V9` 的工程落地方案，使日常构建、真实 MySQL 测试和 Compose 能明确停在 V8，同时继续拒绝未知数据库。该工作只解决执行范围，不能扩张为新的通用 PowerShell 平台。

### 优先级 1：公共申请生命周期与附件基础

先实现所有业务共同依赖的：

- DRAFT 保存、读取、编辑、删除和乐观锁。
- 审批中撤回及与审批竞争。
- 终态复制重提。
- 已办查询。
- 附件上传、绑定、下载鉴权和清理。

采购、差旅、报销和自定义 ATTACHMENT 字段都依赖这些能力。先做公共层可以避免三套重复接口。

### 优先级 2：补齐采购并实现差旅

- 补采购规格、项目、购买链接、报价附件、明细/报价删除和详情展示。
- 基于现有 `travel_details/travel_companions` 实现差旅 CRUD、提交、详情、附件和完整 E2E。

两项均不依赖 V9。

### 优先级 3：实现报销完整链路

在附件和差旅终态可用后，实现费用项、精确合计、票据、无票例外、本人已批准采购/差旅来源和部门负责人→财务审批。报销不依赖 V9，但来源关联依赖采购/差旅完成度。

### 优先级 4：管理员模板管理

在 V1/V4/V7 上实现模板草稿、字段、适用部门、至少两节点、规则校验、发布、停用和版本 UI。消费端随后补齐各字段类型。无需等待 V9。

### 优先级 5：持久通知

在提交、新待办、通过、驳回和撤回事务中写入 `notifications/outbox_events`，实现未读数、列表、已读、跳转和归属授权。通知不依赖 V9，但撤回通知依赖生命周期阶段。

### 优先级 6：最小课程组织管理

实现部门基础 CRUD/启停、用户正式部门调整、审批职责人员维护和管理审计。使用 V1/V8 表，不引入普通 HR 岗位。组织变更只影响未来提交，历史快照不改。

### 优先级 7：筛选、统计、Docker 和最终验收

补齐类型/状态/时间/关键词筛选、个人与授权部门统计、至少一张图表；随后完成 V1–V8 空库/升级、三类业务、自定义流程、通知、附件、管理员和授权 E2E，验证 Compose、初始化数据、使用手册和演示视频。

## 13. 当前主要风险和未验证事项

- 本轮没有运行代码。当前工作区相对 6A-1B 验收后又增加 V9 和工具文件，历史 229/229、5/5不能证明现在仍通过。
- 当前真实 MySQL、Docker、WSL 和网站运行状态未观察，均为 `UNVERIFIED`。
- V9 已位于默认 Flyway classpath；在没有批准隔离方案前运行普通构建/Compose可能触发 V9，继续保持 `BLOCKED`。
- V1 的演示账号含 BCrypt hash，但 README 未给出受控演示凭据；Acceptance Seeder 修改密码只适合隔离验收，不等于正式演示账号方案。
- 部门 CRUD 不使用 V9 时仍需设计最小并发规则。可以采用部门行锁、条件状态 UPDATE、code 唯一约束和审计；若要支持复杂树并发移动，才需重新评估 V9 层级锁。
- 审批职责管理需要跨记录有效期重叠检查。V1 有基础唯一约束，生产 Service仍需锁内复核；这不要求普通岗位表。
- `AuthorizationService.canDownloadAttachment` 只是授权原语；真实下载端点必须避免路径穿越、存储 key 泄露和未绑定文件访问。
- 当前详情对所有冻结审批参与者开放；如果课程演示要求部门统计或企业范围查询，需要独立数据范围授权，不能把管理员角色自动当业务读取权限。
- 原始任务要求报价附件、通知、统计、撤回和复制重提；这些不能因工期紧而从 Mandatory 降为 Optional。

## 14. 本阶段资产保护和操作记录

- 只新增了 `docs/6A-1C-I-1H-2G-coursework-completion-and-v9-dependency-review.md`。
- 没有修改 Java、Vue、TypeScript、SQL Migration、测试、配置或其他既有文档。
- 没有运行 Pester、Maven、npm、应用构建、JUnit、Playwright 或 E2E。
- 没有连接数据库，没有执行 SQL、Flyway、Migration、Preflight、Cleanup 或 Runner。
- 没有启动、停止或查询 Docker daemon、MySQL、WSL 或容器运行状态。
- 没有安装软件、下载依赖或访问外部网络。
- 没有执行 Git add、commit、push、reset、checkout、restore、clean 或 stash。
- Branch 为 `master`；HEAD 与 `origin/master` 均为 `16907d8805ccc8121737cc4243f0047148e26fe7`；ahead/behind 为 `0/0`；暂存区为空。
- 原有工作区修改、删除和未跟踪资产保持原状。
- V9 继续保持 `BLOCKED`，本报告的 `DEFER_V9` 是范围裁决，不是执行授权。

## 15. 最终状态

`COURSEWORK_GAP_REVIEW_COMPLETE_WITH_LIMITATIONS`

完成部分：原始课程要求、当前前后端/数据库能力、业务缺口和 V9 静态依赖已经逐项核对；V9 决策有足够代码证据，可选择 `DEFER_V9`。

限制：本轮遵守只读要求，没有运行测试、数据库或容器，因此当前可运行性、历史测试在现工作区的可重复性和 V1–V8 课程构建方案仍需后续授权验证。报告不能被解释为 V9 已解除阻断或 PowerShell 门禁已经通过。
