# 6A-8B-PRE：课程基础功能与 Bonus 功能资产盘点

最终状态：`INVENTORY_COMPLETE`

盘点日期：2026-12-17（Asia/Shanghai）

## 1. 项目版本、依据和 Git 状态

### 1.1 结论摘要

课程基础功能已经覆盖任务书的主要业务范围。注册与身份审核、三类业务、自定义第四类流程、审批流转、附件、通知、工作台和三类统计均存在实际前后端调用链；其中主要路径已经取得真实 MySQL、真实 HTTP 和 Chrome/Playwright 证据。最终 Compose 从零复现、待办/已办跨页专项浏览器证据和系统配置最低口径仍是基础交付限制，不应当因为规划 Bonus 而被忽略。

当前 Bonus 资产呈现三种情况：

1. **接近完整但缺少提分验收**：响应式 Web、条件节点、页面内通知。
2. **已有数据或领域脚手架但没有产品调用链**：会签/或签、转办、Web Push、OCR。
3. **具备低成本复用基础但尚未实现**：跨申请重复票据预警、页面打开时自动轮询、流程图形化展示。

基于课程演示价值、现有架构兼容性和回归风险，本报告建议优先考虑：页面内进度轮询、跨申请重复票据预警、流程可视化展示/编辑增强；移动端完整流程应先确认教师是否接受 PWA/响应式 Web，之后再决定投入。会签/或签和 OCR 的成本及回归风险明显更高，不宜在交付 P0 尚未关闭时启动。

### 1.2 原始依据

首要依据为 `docs/3240105697-李京蔓-中期设计文档-新版PDF/assignment(2026).pdf`。本轮直接读取了第 1–6 页：

- 第 1 页定义基础必做、重点提分和可选增强三层范围。
- 第 1–3 页规定通用页面、权限、采购、差旅、报销、自定义模板、审批流转、统计和站内通知。
- 第 4 页规定移动端与进度提醒，并列出会签/或签、委托/催办、流程可视化、跨申请重复票据预警和 OCR。
- 第 5–6 页为实验报告封面模板，不增加产品功能要求。

中期设计、阶段报告和路线图只作为代码与历史证据的索引，不把其中的计划自动视为已实现功能。

### 1.3 Git 快照与保护边界

| 项目 | 盘点开始时结果 |
|---|---|
| 分支 | `master` |
| HEAD | `749d798b5485598f7a651b9e08f7dea666e1cc1c` |
| `origin/master` | 与 HEAD 相同 |
| tracked 工作区变化 | 18 项 |
| 未跟踪文件 | 4156 个；新增本报告后为 4157 个 |
| 暂存区 | 空 |

本轮没有执行应用、Docker、WSL、MySQL 或浏览器，没有运行数据库写操作，也没有修改 README、交付文档、代码、测试、Migration 或配置。此前被新任务替代的 6A-8B README 补丁因校验失败，没有产生文件修改。

### 1.4 状态解释

- `IMPLEMENTED_AND_VERIFIED`：存在可用调用链，并有与结论匹配的有效测试或验收。
- `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED`：调用链存在，但关键环境、浏览器或异常组合未充分验收。
- `PARTIALLY_IMPLEMENTED`：只有部分产品能力，或只有表、字段、领域类、API 片段、前端片段。
- `NOT_IMPLEMENTED`：未发现可用实现。
- `UNCLEAR`：任务口径或代码证据不足。

## 2. 基础必做功能完成矩阵

### 2.1 通用界面与功能

| 功能 | 状态 | 实现证据 | 验收证据与限制 |
|---|---|---|---|
| 注册、登录、退出 | `IMPLEMENTED_AND_VERIFIED` | `AuthController`、`UserIdentityService`、`RegisterView.vue`、`LoginView.vue` | 6A-6 真实 HTTP 和 Chrome；待确认账号、登录、登出均覆盖 |
| 个人信息 | `IMPLEMENTED_AND_VERIFIED` | `GET/PATCH /api/me`、`ProfileView.vue` | 6A-6 Chrome 覆盖待确认用户资料修改 |
| 我的申请 | `IMPLEMENTED_AND_VERIFIED` | `GET /api/applications/mine`、`ApplicationsView.vue` | 6A-6A 真实服务端筛选与 11 条数据跨页 |
| 我的待办 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | `GET /api/workflow/tasks/pending`、`TasksView.vue` | 真实业务和关键词筛选通过；未单独制造第二页并切换页码/page-size |
| 我的已办 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | `GET /api/workflow/tasks/completed`、`TasksView.vue` | 真实处理记录与结果筛选通过；未单独制造第二页 |
| 通知中心 | `IMPLEMENTED_AND_VERIFIED` | Notification Controller/Service/Mapper、`NotificationsView.vue` | 6A-6A Chrome 覆盖列表、单条/全部已读、刷新持久化和用户隔离 |
| 管理员入口 | `IMPLEMENTED_AND_VERIFIED` | Router `meta.admin`、AppLayout、身份/用户/部门/模板/统计/审计页面 | 6A-6 注册审核和管理员权限；普通用户请求管理员接口为 403 |
| 草稿、编辑、删除、提交 | `IMPLEMENTED_AND_VERIFIED` | Application Controller、Lifecycle Service、`NewApplicationView.vue` | 6A-2A 离线；6A-6/6A-6A 真实业务创建和提交 |
| 详情、当前节点、审批历史 | `IMPLEMENTED_AND_VERIFIED` | Application detail 聚合、`ApplicationDetailView.vue` | 采购、自定义、差旅—报销 Chrome 场景均检查详情/历史 |
| 撤回、终态复制为草稿 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | `POST /withdraw`、`POST /copies`、页面操作入口 | 生命周期测试和数据库链路存在；浏览器专项证据少于提交/审批主路径 |
| 类型、状态、时间、关键词筛选 | `IMPLEMENTED_AND_VERIFIED` | Application/Task Controller、Service、Mapper | 6A-6A 核对真实请求参数与服务端响应 |
| 分页 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | 三个页面均使用服务端 `page/size/total` | 我的申请跨页已验收；待办、已办跨页证据不足 |
| 加载、空结果、错误、成功状态 | `IMPLEMENTED_AND_VERIFIED` | `ElSkeleton`、`ElEmpty`、`ElAlert`、`ElMessage` 分布于业务页面 | 6A-6 网络失败恢复；6A-7C 部门统计空数据/错误页面 |
| 删除、撤回确认 | `IMPLEMENTED_AND_VERIFIED` | `ApplicationsView.vue` 使用 `ElMessageBox.confirm` | 代码和离线测试证据；属于明确交互实现 |
| 申请编号唯一 | `IMPLEMENTED_AND_VERIFIED` | `applications.application_no` 唯一约束及服务端编号生成 | V1–V8 真实 MySQL初始化和业务创建 |
| 申请人、部门、操作时间由服务端确定 | `IMPLEMENTED_AND_VERIFIED` | 认证上下文、正式部门解析、服务端时间；请求不接收可扩大范围字段 | 6A-6 权限/篡改负测；6A-7C 部门参数伪造负测 |
| 刷新后持久化 | `IMPLEMENTED_AND_VERIFIED` | MySQL 持久化、通知读状态和业务记录 | 6A-6A 刷新后通知和业务状态保持 |
| 服务与数据库重启后持久化 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Compose 有 MySQL/附件命名卷 | 既有阶段有持久化设计证据，但最终待归档 Compose 尚未完成从零启动—重启—复核 |

### 2.2 用户、部门与权限

| 功能 | 状态 | 实现证据 | 验收证据与限制 |
|---|---|---|---|
| 注册与待确认状态 | `IMPLEMENTED_AND_VERIFIED` | 注册写入 `PENDING_CONFIRMATION` 和 membership request | 6A-6 Chrome 注册—管理员审核—重新登录 |
| 用户名、邮箱唯一 | `IMPLEMENTED_AND_VERIFIED` | V1 唯一约束；`UserIdentityService` 预查和重复键处理 | 认证/身份测试和真实注册场景 |
| 密码规则和安全存储 | `IMPLEMENTED_AND_VERIFIED` | 服务端至少 8 字符；Spring `PasswordEncoder`/BCrypt；V1 仅存哈希 | 注册与登录测试；无明文密码字段 |
| 部门管理 | `IMPLEMENTED_AND_VERIFIED` | Admin Department API、Service、`AdminDepartmentsView.vue` | 6A-2K 契约；6A-7C 部门停用行为及相关回归 |
| 多角色 | `IMPLEMENTED_AND_VERIFIED` | `roles`、`user_roles`；管理员授予/撤销 | 6A-7C 授予、幂等、撤销和审计 |
| 管理员授权 | `IMPLEMENTED_AND_VERIFIED` | Admin User/Role API、`AdminUserDetailView.vue` | 6A-7C CSRF、普通用户拒绝、旧 Session 失效 |
| 普通员工边界 | `IMPLEMENTED_AND_VERIFIED` | 本人申请、参与者附件、禁止自批 | 6A-6/6A-6A 跨用户详情和附件拒绝 |
| 部门负责人审批边界 | `IMPLEMENTED_AND_VERIFIED` | 审批岗位解析到当前具体 Task assignee | 真实采购、差旅、报销和自定义审批场景 |
| 部门负责人统计边界 | `IMPLEMENTED_AND_VERIFIED` | 显式 `DEPARTMENT_MANAGER` 角色 + 当前正式部门；服务端确定范围 | 6A-7C 真实 HTTP/MySQL/Chrome 4/4 |
| 财务审批人边界 | `IMPLEMENTED_AND_VERIFIED` | 固定财务部门职责解析，仍以实际 Task assignee 授权 | 采购/报销第二节点真实审批；角色本身不授予全部正文 |
| 企业负责人业务路径 | `PARTIALLY_IMPLEMENTED` | V1 有 `ENTERPRISE_APPROVER` 角色、岗位和演示用户 | 当前三类固定流程未使用企业负责人节点；可通过自定义 DIRECT_USER 指定个人，但没有按企业负责人角色/阈值的独立已验收路径 |
| 系统管理员边界 | `IMPLEMENTED_AND_VERIFIED` | Admin API 需 `SYSTEM_ADMIN`；业务正文/附件仍走资源授权 | 6A-6 管理权限，6A-6A 附件隔离，6A-7C 角色管理 |
| 系统配置中心 | `UNCLEAR` | 未发现配置表、Controller 或页面；部署配置来自 YAML/环境变量 | 任务书只写“系统配置”，未列在线配置项、生效和持久化口径，需教师确认 |
| 列表、详情、审批、附件服务端隔离 | `IMPLEMENTED_AND_VERIFIED` | Security、Resource Authorization、Task assignee、Attachment Service | 6A-5A、6A-6、6A-6A 真实 MySQL/HTTP/Chrome |

### 2.3 采购审批

| 功能 | 状态 | 实现与证据 |
|---|---|---|
| 多条采购明细 | `IMPLEMENTED_AND_VERIFIED` | Procurement request/service/mapper/form；服务端提交要求至少两条；6A-6 Chrome |
| 两家及以上供应商报价 | `IMPLEMENTED_AND_VERIFIED` | Quote 行、选择约束和报价材料；采购 E2E |
| 单一来源说明 | `IMPLEMENTED_AND_VERIFIED` | `singleSource`/说明校验和表单；采购服务测试 |
| 拟选供应商和选择理由 | `IMPLEMENTED_AND_VERIFIED` | 唯一 selected quote 与 reason；数据库唯一约束 |
| 非最低价说明 | `IMPLEMENTED_AND_VERIFIED` | 服务端比较报价并要求原因；采购测试及 E2E 夹具曾触发真实规则 |
| 采购/报价附件 | `IMPLEMENTED_AND_VERIFIED` | 通用 Attachment Picker、QUOTE 绑定、下载授权；6A-6A 公共附件浏览器证据 |
| 金额服务端重算 | `IMPLEMENTED_AND_VERIFIED` | 明细数量/单价精确计算；提交校验；真实审批场景 |

### 2.4 差旅申请

| 功能 | 状态 | 实现与证据 |
|---|---|---|
| 目的地、出发地、开始/结束时间、目的 | `IMPLEMENTED_AND_VERIFIED` | Travel request/support/mapper/form；6A-6A Chrome |
| 同行人员 | `IMPLEMENTED_AND_VERIFIED` | 支持系统用户或文本同行人，检查重复和本人；差旅 E2E |
| 交通方式、预算和附件 | `IMPLEMENTED_AND_VERIFIED` | 预设交通方式/说明、整数分预算、Attachment Picker；6A-6A 上传真实 PNG |
| 日期和预算校验 | `IMPLEMENTED_AND_VERIFIED` | 服务端结束时间、未来/范围和预算规则；6A-6A 两次 422 负测 |
| 时长计算 | `IMPLEMENTED_AND_VERIFIED` | `TravelRequestSupport` 按自然日计算 `durationDays`，详情返回 | 服务测试及真实差旅详情 |
| 审批状态 | `IMPLEMENTED_AND_VERIFIED` | 公共生命周期及固定部门负责人节点 | 6A-6A 提交、审批、最终状态 |
| 获批差旅关联报销 | `IMPLEMENTED_AND_VERIFIED` | Reimbursement source 查询和来源外键 | 6A-6A 差旅—报销完整 Chrome/MySQL 场景 |

### 2.5 报销审批

| 功能 | 状态 | 实现与证据 |
|---|---|---|
| 多费用明细 | `IMPLEMENTED_AND_VERIFIED` | Expense rows/form；正式提交至少三条；6A-6A 使用三条费用 |
| 自动金额合计 | `IMPLEMENTED_AND_VERIFIED` | 前端即时展示，后端重新计算整数分并检测溢出 | 6A-6A `100+200+300=600` 元核对 |
| 费用类型 | `IMPLEMENTED_AND_VERIFIED` | 交通、住宿、餐饮、办公和其他预设枚举 | 请求校验和页面选择 |
| 票据上传和号码 | `IMPLEMENTED_AND_VERIFIED` | `item_receipts`、`receipt_no`、Attachment Picker | 6A-5A Mapper/绑定真实 MySQL；6A-6A 公共附件 E2E |
| 无票说明 | `IMPLEMENTED_AND_VERIFIED` | 无票标志与理由互斥校验 | 6A-6A 三条无票费用真实提交 |
| 采购或差旅关联、独立报销 | `IMPLEMENTED_AND_VERIFIED` | 来源只能为本人已批准采购/差旅，也允许 null | 差旅来源 E2E；采购来源有服务/MySQL证据，浏览器证据较少 |
| 票据访问权限 | `IMPLEMENTED_AND_VERIFIED` | 参与者授权、上下文恰好一个才允许下载 | 6A-5A 失败关闭，6A-6A 无关用户下载 404 |
| 金额精度 | `IMPLEMENTED_AND_VERIFIED` | BigDecimal 输入、整数分持久化/计算 | 服务测试、真实业务和统计大整数验收 |
| 同一报销单重复票据 | `IMPLEMENTED_AND_VERIFIED` | 请求内 attachment ID 集合和 `uk_receipt_reimbursement_attachment` | `ReimbursementApplicationServiceTests` 与真实外键结构 |
| 跨申请重复票据预警 | `NOT_IMPLEMENTED` | 附件已有 SHA-256、票据号和索引，但没有跨申请比较、预警结果、审核展示或误报处置调用链 |

### 2.6 管理员自定义审批流程

| 功能 | 状态 | 实现与证据 |
|---|---|---|
| 创建、编辑、发布、停用/启用 | `IMPLEMENTED_AND_VERIFIED` | Admin Template Controller/Service、`AdminWorkflowTemplatesView.vue`；6A-2F 测试，6A-6 自定义模板真实使用 |
| 模板版本 | `IMPLEMENTED_AND_VERIFIED` | 发布版本不可改、从已发布版本创建新草稿、V7 Trigger | 真实 MySQL Migration/模板测试 |
| 动态表单字段 | `IMPLEMENTED_AND_VERIFIED` | TEXT、TEXTAREA、INTEGER、DECIMAL、DATE、DATETIME、BOOLEAN、SELECT、ATTACHMENT | 前后端代码；自定义文本流程 E2E；附件字段在 6A-2B 接入，未单独完整浏览器穷举全部类型 |
| 表单校验 | `IMPLEMENTED_AND_VERIFIED` | `TemplateFieldValidation`、发布校验、提交再校验 | 单元/契约测试 |
| 至少两个顺序节点 | `IMPLEMENTED_AND_VERIFIED` | 发布至少两节点，列表顺序；上移/下移调整顺序 | 6A-6 两节点顺序 Chrome |
| 指定用户审批人 | `IMPLEMENTED_AND_VERIFIED` | DIRECT_USER 规则与用户选择 | 6A-6 第二节点真实执行 |
| 申请人部门负责人规则 | `IMPLEMENTED_AND_VERIFIED` | APPLICANT_DEPARTMENT_DUTY | 6A-6 第一节点真实执行 |
| 条件表达式和发布前校验 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | JSON Condition AST、字段引用/规则/节点完整性校验；提交时求值 | 单元和快照证据充分，但未发现完整条件分支 Chrome 场景；页面要求直接填写 JSON |
| 模板/规则/审批人实例快照 | `IMPLEMENTED_AND_VERIFIED` | Definition、Rule、Assignee Snapshot | 6A-5A 真实 MySQL事务/快照测试，6A-6 冻结审批人 E2E |
| 至少一种第四类业务 | `IMPLEMENTED_AND_VERIFIED` | CUSTOM 申请使用已发布模板，不复制固定业务页面 | 6A-6 两节点自定义模板 Chrome 场景 |

### 2.7 审批流转、统计与提醒

| 功能 | 状态 | 实现与证据 |
|---|---|---|
| 通过、驳回、撤回 | `IMPLEMENTED_AND_VERIFIED` | Task Action 与 Lifecycle Service；真实业务场景和 MySQL事务测试 |
| 审批历史 | `IMPLEMENTED_AND_VERIFIED` | Approval Log 与详情聚合；真实 Chrome 详情 |
| 审批人快照 | `IMPLEMENTED_AND_VERIFIED` | Assignee Snapshot；后续节点从快照创建 Task |
| 并发、幂等、失败回滚 | `IMPLEMENTED_AND_VERIFIED` | Idempotency Key、行锁、版本、事务 | 6A-5A 核心 MySQL 27/27、补充工作流 13/13；不能描述为全量测试 |
| 审批日志 | `IMPLEMENTED_AND_VERIFIED` | 提交、通过、驳回、撤回记录；普通用户无修改入口 | MySQL一致性和浏览器详情 |
| 个人统计 | `IMPLEMENTED_AND_VERIFIED` | `/api/statistics/me` 与页面 | 6A-6A Chrome/HTTP/MySQL |
| 部门负责人统计 | `IMPLEMENTED_AND_VERIFIED` | 显式角色、当前正式部门、`applications.department_id`、`submitted_at` | 6A-7C 真实 HTTP/MySQL/Chrome 4/4 |
| 管理员统计 | `IMPLEMENTED_AND_VERIFIED` | `/api/admin/statistics` 与页面 | 6A-6A 管理员成功、普通用户 403 |
| 图表或直观展示 | `IMPLEMENTED_AND_VERIFIED` | 类型/状态条形图、月趋势、指标卡 | 6A-6A 和 6A-7C 页面验收 |
| 持久化站内通知 | `IMPLEMENTED_AND_VERIFIED` | `notifications`、Notification Writer/Service/Page | 6A-6A Chrome/MySQL |
| 未读数量、标已读、详情跳转 | `IMPLEMENTED_AND_VERIFIED` | AppLayout badge、单条/全部已读、通知点击路由 | 6A-6A 刷新持久化与用户隔离 |
| 通知去重 | `IMPLEMENTED_AND_VERIFIED` | `(recipient_id,event_key)` 唯一键 + upsert | 通知单测；6A-6A 重复身份组合为 0 |
| 页面打开时自动发现变化 | `PARTIALLY_IMPLEMENTED` | 登录/身份变化时刷新未读数，进入通知页时加载；没有定时轮询、SSE 或 WebSocket | 用户停留在其他页面时需要手动导航/刷新才能发现后续变化 |
| 页面关闭/后台提醒 | `PARTIALLY_IMPLEMENTED` | V1 有 `push_subscriptions` 表 | 未发现 Service、Controller、Service Worker、订阅页面、发送器或 E2E，不能称为 Web Push |

### 2.8 数据库与部署

| 功能 | 状态 | 实现与证据 |
|---|---|---|
| 核心实体完整性 | `IMPLEMENTED_AND_VERIFIED` | V1–V8 覆盖用户、部门、角色、岗位、模板/版本、申请与明细、实例/节点/任务、日志、附件、通知和审计 | 6A-5A/6A-6/6A-6A/6A-7C 空库真实 MySQL |
| Migration | `IMPLEMENTED_AND_VERIFIED` | 默认课程构建 V1–V8，最终 V8 | 多轮 `flyway_schema_history` 1–8，V9=0；V1–V8 未修改 |
| 初始化数据 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | V1 提供三个部门、角色、演示用户/岗位；acceptance seeder 提供模板和临时密码 | 分阶段验收使用过；最终 Compose 演示复现尚未完成 |
| Dockerfile | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Java 21 多阶段后端、Node 22/Nginx 前端 | 配置存在；最终工作区镜像未重新从零构建 |
| Docker Compose | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | MySQL、migrator、backend、frontend、内部网络 | 配置完整；最终版本从零复现未完成 |
| 数据持久化 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | MySQL和附件命名卷 | 真实 MySQL业务持久化已验证，最终 Compose 重启复核未完成 |
| 健康检查 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | MySQL/backend/frontend healthcheck 和依赖条件 | 配置存在，最终组合尚未复验 |
| V9 边界 | `IMPLEMENTED_AND_VERIFIED` | `pom.xml` 默认排除未跟踪 V9，Flyway target=8 | 既有验收 classpath 只含 V1–V8；不得启用 `v9-extension` |
| 全新环境可复现 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Compose 具备结构条件 | 6A-8A 已列为提交前 P0；不能把静态审查写成部署通过 |

## 3. 重点提分功能完成矩阵

任务书第 4 页将“移动端完成全部核心操作、界面适配，以及审批进度变化提醒”列为重点提分。当前响应式 Web 和站内通知只能提供部分基础，尚不足以证明该提分项完整完成。

### 3.1 移动端能力

| 子项 | 状态 | 代码事实 | 缺口 |
|---|---|---|---|
| 独立小程序或 App | `NOT_IMPLEMENTED` | 未发现小程序、Android/iOS、Capacitor/Cordova 或独立移动工程 | 需要选择平台并建立构建/发布/验收方式 |
| PWA/可安装 Web | `NOT_IMPLEMENTED` | 未发现 manifest、Service Worker 或离线/安装配置 | 教师是否接受 PWA 作为“移动端”需确认 |
| 手机浏览器登录/注册 | `PARTIALLY_IMPLEMENTED` | 页面为响应式 Vue，`body min-width:320px` | 无真实手机或 375px Chrome 核心流程验收 |
| 手机端采购、差旅、报销、自定义申请 | `PARTIALLY_IMPLEMENTED` | 共用 Web 表单；费用卡片和重复行在小屏改为单列 | 未验证全部核心表单在手机尺寸可操作；列表/表格仍有多列最小宽度 |
| 手机拍摄/选择票据 | `PARTIALLY_IMPLEMENTED` | 浏览器文件上传可选择文件 | 未发现 `capture` 属性、相机专用交互或移动设备证据 |
| 手机审批 | `PARTIALLY_IMPLEMENTED` | 详情页同一审批操作可由移动浏览器访问 | 未执行移动尺寸 E2E，导航和详情表格可能横向拥挤 |
| 手机查看进度/通知 | `PARTIALLY_IMPLEMENTED` | 详情与通知页存在，部分布局响应式 | 未执行移动设备/视口完整场景 |
| 主流屏幕适配 | `PARTIALLY_IMPLEMENTED` | `base.css` 640px 断点；统计页 620/680px；表单 720px | 顶部导航链接多，未见折叠菜单；Element Plus 多列表格仍可能横向滚动 |
| 触控体验和无横向滚动 | `PARTIALLY_IMPLEMENTED` | 按钮和单列表单可用 | 未做触控尺寸、软键盘、日期/金额输入和横向溢出专项验收 |

结论：当前属于“响应式 Web 基础”，不能描述为“移动端完成全部核心操作”。

### 3.2 审批进度变化提醒

| 子项 | 状态 | 代码事实 | 缺口 |
|---|---|---|---|
| 业务变化生成通知 | `IMPLEMENTED_AND_VERIFIED` | 新待办、通过、驳回、撤回写入站内通知 | MySQL和 Chrome 已验收 |
| 页面打开时自动发现变化 | `PARTIALLY_IMPLEMENTED` | AppLayout 只在当前用户/状态变化时刷新；通知页 `onMounted(load)` | 没有周期轮询或事件推送，停留页面需手动刷新/导航 |
| 提醒跳转有权限详情 | `IMPLEMENTED_AND_VERIFIED` | 通知点击先标已读再跳申请详情；后端详情另行鉴权 | 6A-6A 覆盖 |
| 后台/页面关闭触达 | `PARTIALLY_IMPLEMENTED` | 只有 `push_subscriptions` 数据表 | 无订阅管理、Service Worker、加密端点使用、发送器、失败处理和浏览器验收 |
| 邮件/App 推送 | `NOT_IMPLEMENTED` | 未发现 SMTP、邮件或 App 推送生产代码 | 需要外部配置和失败降级 |
| 推送失败后站内通知可用 | `UNCLEAR` | 站内通知本身独立可用 | 因推送没有实现，尚不存在可验证的失败降级链路 |

最小可演示改进是“页面打开时轮询未读数量并提示”，无需新增数据库结构。完整 Web Push 需要 Service Worker、VAPID/密钥配置、订阅 API、发送与撤销、失败降级和真实浏览器权限测试。

## 4. 五类可选增强功能完成矩阵

### 4.1 多人会签或或签

状态：`PARTIALLY_IMPLEMENTED`

| 环节 | 当前资产 | 判断 |
|---|---|---|
| 数据模型 | `approval_mode` 支持 `SINGLE/ALL/ANY_ONE`；节点可关联多个 Task | 脚手架存在 |
| 审批人解析 | `ApproverResolutionResult.Success` 可容纳列表 | Resolver 契约具备多人的形状 |
| 提交计划 | `WorkflowSubmissionPlanBuilder` 明确要求 `approvers.size() == 1` | 产品链路阻断多人节点 |
| Task 创建 | 计划节点只保存一个 `ResolvedApprover`，提交只创建一个首 Task | 未实现多人任务创建 |
| 聚合规则 | `WorkflowNodeOutcomeAggregator` 和 `WorkflowNode` 有 ALL/ANY_ONE 逻辑 | 有领域单元能力 |
| 并发/取消剩余任务 | 有通用锁与聚合器逻辑，但没有由真实多人提交产生的数据 | 未形成可用闭环 |
| 历史和前端 | 模板页面可选择 ALL/ANY_ONE，但实际提交会因单审批人基数规则失败；无多人进度/意见 UI | 前端选择项会造成误解，不能算可用功能 |
| 测试 | 有领域/Mapper 局部测试 | 无真实 MySQL + HTTP + Chrome 多人会签/或签验收 |

要完成该 Bonus，需要冻结多个审批人快照、批量创建任务、定义 ALL/ANY_ONE 的驳回语义、终止/取消其他任务、并发竞争、通知和多人进度 UI。它会直接触及最稳定的提交和审批事务，回归风险高。

### 4.2 审批委托及超时催办

状态：`PARTIALLY_IMPLEMENTED`

| 环节 | 当前资产 | 判断 |
|---|---|---|
| 单次转办字段 | `workflow_node_tasks.transferred_from_id`、日志转办字段、`WorkflowTask.transferTo()` | 领域/数据库脚手架 |
| 转办服务/API/页面 | 未发现生产 Service、Controller、授权管理或前端入口 | 未实现 |
| 长期委托 | 未发现委托人、代理人、范围、有效期和撤销模型 | 未实现；大概率需要新表/Migration |
| 委托审计 | 表字段可承载部分单次转办来源 | 无完整写入和读取链路 |
| 超时判断 | 未发现 SLA、deadline、调度器或扫描服务 | 未实现 |
| 催办通知 | 站内通知类型没有 REMINDER；无重复催办 key 规则 | 未实现 |
| 测试 | 只有 `WorkflowTask.transferTo()` 领域痕迹 | 无产品链路测试 |

若只做“当前审批人手工转办一次”，可复用现有字段并可能不新增 Migration；这与任务书“审批委托”是否等价需教师确认。完整委托有效期与范围通常需要新表。单独做“超时催办”可先采用现有通知表和唯一 event key，但仍需可靠的超时口径和调度机制。

### 4.3 可视化流程编辑

状态：`PARTIALLY_IMPLEMENTED`

| 环节 | 当前资产 | 判断 |
|---|---|---|
| 节点配置 | 表单可新增/删除节点，使用“上移/下移”调整顺序 | 已实现普通配置编辑 |
| 审批人规则 | 支持申请人部门岗位和指定用户 | 已实现并影响实例 |
| 条件 | 可填写 Condition JSON，发布/提交时校验 | 已实现技术接口，易用性有限 |
| 保存/发布 | 草稿、版本、发布、停用、快照均存在 | 已实现并有真实自定义流程证据 |
| 拖拽/画布/连线 | 未发现 drag/canvas/图编辑器 | 未实现 |
| 分支可视化 | 条件以 JSON 文本显示，没有分支图或路径预览 | 未实现 |
| 真实影响流程 | 普通表单配置会影响后续实例 | 具备可视化增强的可靠后端基础 |

这不是完整可视化编辑器，但已非常接近“为现有可靠模板编辑器增加可视化层”的形态。用现有 Vue/CSS/SVG增加节点卡片排序、路径预览和条件摘要，可不改数据库；若目标是任意图/DAG，则会显著扩大模型和校验范围。

### 4.4 跨申请重复票据预警

状态：`NOT_IMPLEMENTED`

| 环节 | 当前资产 | 判断 |
|---|---|---|
| 票据号码 | V4 `item_receipts.receipt_no`，请求和页面可录入 | 可复用 |
| 文件哈希 | `attachments.sha256` 和索引，存储/复制时校验完整性 | 可复用 |
| 同单重复 | 请求内集合 + 唯一约束拒绝同一附件重复 | 基础要求已完成 |
| 跨申请比较 | 未发现按 receipt_no/hash 查询其他报销的生产逻辑 | 未实现 |
| 用户范围 | 未定义同用户、跨用户、已驳回/撤回是否计入 | 需冻结规则 |
| 预警/阻断 | 未定义警告还是硬阻断 | 任务书用“预警”，优先非阻断 |
| 财务界面 | 无重复来源提示、证据摘要或误报确认 | 未实现 |
| 测试 | 无跨申请重复票据测试 | 未实现 |

该功能可以不新增 Migration：基于现有 `receipt_no`、`sha256`、报销/申请状态和索引查询候选，提交时保存或动态计算预警，并在财务详情展示。若需要持久化人工处置、误报原因和审计，则建议新增后续 Migration。

### 4.5 OCR 票据识别

状态：`PARTIALLY_IMPLEMENTED`

| 环节 | 当前资产 | 判断 |
|---|---|---|
| 数据表 | V1 有 `receipt_extractions`：附件、内容哈希、JSON 字段、置信度、待复核/确认/忽略 | 数据脚手架 |
| 文件输入 | JPEG/PNG/PDF 安全上传已实现 | 可复用 |
| OCR 引擎 | 未发现 OCR 库、外部服务客户端或识别器 | 未实现 |
| 提取 API | 未发现 Controller/Service/Mapper | 未实现 |
| 用户确认/修改 | 无前端候选卡片或确认/忽略操作 | 未实现 |
| 接入费用明细 | 无确认后生成/更新费用项的业务事务 | 未实现 |
| 失败、隐私和资源限制 | 只有通用附件安全；没有 OCR 特有超时、隐私、配额策略 | 未实现 |
| 测试 | 未发现 OCR 生产链路测试 | 未实现 |

表结构不能证明 OCR 已实现。完整功能需要选择本地引擎或外部服务、处理图片/PDF、字段规范化、置信度、用户复核、幂等确认、隐私边界和真实票据验收，成本和环境依赖均高。

## 5. 其他已完成或接近完成的增强资产

下列能力有课程交付价值，但不是任务书第 4 页列出的五类 Bonus，不能冒充规定 Bonus：

| 能力 | 状态 | 证据和价值 |
|---|---|---|
| 条件节点 AST 与严格快照 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Condition Parser/Evaluator、字段引用验证、canonical Snapshot；缺少浏览器条件分支演示 |
| 角色撤销使旧 Session 失效 | `IMPLEMENTED_AND_VERIFIED` | `authorization_version`；6A-7C 旧 Session 401、重新登录 403 |
| 部门负责人精确授权统计 | `IMPLEMENTED_AND_VERIFIED` | 显式角色、服务端部门范围、大整数金额；6A-7C 4/4 |
| 附件失败关闭与字节完整性 | `IMPLEMENTED_AND_VERIFIED` | SHA-256、文件签名、单一授权上下文；6A-5A/6A-6A |
| 终态复制为独立草稿 | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | 复制业务明细与附件，不复用旧流程；测试充分，浏览器专项较少 |
| 管理员审计和幂等角色变更 | `IMPLEMENTED_AND_VERIFIED` | Admin Audit Log、request key、授权版本；6A-7C |
| 精确金额跨 JavaScript 安全整数显示 | `IMPLEMENTED_AND_VERIFIED` | API 字符串 + 前端 `BigInt`；6A-7C 超大金额 |
| 防枚举附件错误语义 | `IMPLEMENTED_AND_VERIFIED` | 无关用户下载 404、非法绑定 403；6A-6A |

## 6. 代码与测试证据索引

| 主题 | 主要代码 | 主要报告/测试证据 |
|---|---|---|
| 认证与身份 | `auth/*`、`user/*`、Admin Identity 页面 | 6A-6；`AuthenticationIntegrationTests` |
| 三类业务与生命周期 | `application/web/*`、`application/draft/*`、`NewApplicationView.vue` | 6A-2A/C/D/E、6A-5A、6A-6/6A-6A |
| 附件 | `attachment/*`、Attachment Mapper、Attachment Picker | 6A-2B、6A-5A、6A-6A |
| 模板和条件 | Admin Template Service/View、workflow definition/condition | 6A-2F、6A-5A、6A-6 |
| 工作流事务 | submission/action/write/runtime/snapshot | 6A-5A 核心 27/27、补充 13/13 |
| 通知 | `notification/*`、`NotificationsView.vue` | 6A-2G、6A-6A |
| 工作台 | Application/Task Controller、Mapper、列表页面 | 6A-2I、6A-6A |
| 统计 | Personal/Admin/Department Statistics | 6A-2H/J、6A-7B、6A-7C |
| Migration/部署 | V1–V8、Compose、Dockerfile | 6A-5A、6A-6、6A-6A、6A-7C、6A-8A |
| Bonus 脚手架 | V1 push/extraction/transfer 字段、ApprovalMode/Aggregator | 本报告代码审查；没有对应完整运行验收 |

历史数字应按阶段分别引用：

- 6A-5A：DB-independent 34/34；核心真实 MySQL 27/27；补充工作流真实 MySQL 13/13；Context 2/2。
- 6A-6：真实 HTTP 核心契约通过；Chrome 5/5；最终状态 `PASS_WITH_LIMITATIONS`。
- 6A-6A：相关 DB-independent 25/25；附件/认证 19/19，其中真实 Spring/MySQL 11/11；组合 Chrome 7/7；最终状态 `PASS_WITH_LIMITATIONS`。
- 6A-7B：部门统计离线 15/15、真实 MySQL 2 项，未做 HTTP/Chrome，状态 `PASS_WITH_LIMITATIONS`。
- 6A-7C：部门统计真实 HTTP/MySQL/Chrome 4/4，状态 `PASS`；相关编译、20/20 DB-independent、前端构建和 MyBatis XML 11/11 也通过。

这些数字来自不同测试集合，不能相加，也不能把 MockMvc 计为真实 HTTP 或把真实 MySQL计为浏览器 E2E。

## 7. Bonus 潜力、成本和风险比较

| 方向 | 当前状态 | 课程依据 | 剩余工作 | 成本 | 技术风险 | 演示价值 | 架构兼容性 | 回归风险 | 是否值得实现 |
|---|---|---|---|---|---|---|---|---|---|
| 页面内进度轮询与提醒 | `PARTIALLY_IMPLEMENTED` | 第 4 页：页面打开时自动显示变化，无需手动刷新 | 可见页面定时刷新未读数/待办，变化提示，退避和卸载清理，Chrome E2E | 低 | 低 | 高 | 高 | 低 | **优先**；直接补齐重点提分的第一层，不需 Migration |
| 完整 Web Push | `PARTIALLY_IMPLEMENTED` | 第 4 页：后台触达可选 Web Push | Service Worker、VAPID、订阅 API、加密存储使用、发送、撤销、失败降级 | 高 | 高 | 高 | 中 | 中 | P0 完成后再评估；必须有真实权限/后台证据 |
| 移动端完整核心操作 | `PARTIALLY_IMPLEMENTED` | 第 4 页重点提分 | 先确认 PWA/响应式 Web 是否被接受；导航折叠、表格卡片化、触控优化、375px 全流程 E2E | 高 | 中 | 高 | 中至高 | 中 | 评分价值高，但范围大；需教师确认平台口径 |
| 跨申请重复票据预警 | `NOT_IMPLEMENTED` | 第 4 页明确增强 | 冻结规则；按号码/hash 查询；非阻断警告；财务页面；误报语义；MySQL/Chrome | 中 | 中 | 高 | 高 | 低至中 | **优先**；现有数据字段和哈希可复用，业务可演示性强 |
| 流程可视化展示/轻量编辑 | `PARTIALLY_IMPLEMENTED` | 第 4 页明确增强 | 节点卡片/连线/拖拽排序、条件摘要、发布前预览、E2E | 中 | 低至中 | 高 | 高 | 低 | **优先**；不改变执行引擎即可形成可见成果 |
| 任意图/DAG流程编辑 | `NOT_IMPLEMENTED` | “流程可视化”可被解释为编辑增强 | 新图模型、环检测、分支合并、执行语义和迁移 | 高 | 高 | 高 | 低 | 高 | 不建议；课程不要求复杂 BPMN/DAG |
| 单次任务转办 | `PARTIALLY_IMPLEMENTED` | 第 3 页提到若增加转办需留痕；第 4 页委托 | Service/API/权限/目标资格/审计/通知/页面/并发测试 | 中 | 中至高 | 中至高 | 中 | 高 | 可作为后续候选，但会触及审批事务 |
| 长期审批委托 | `NOT_IMPLEMENTED` | 第 4 页明确增强 | 授权范围、有效期、撤销、冲突、代理审计、可能新表 | 高 | 高 | 中 | 中 | 高 | 暂不建议；需 Migration 和复杂授权语义 |
| 超时催办 | `NOT_IMPLEMENTED` | 第 4 页明确增强 | SLA口径、deadline/扫描、通知去重、频率限制、页面 | 中 | 中 | 中 | 高 | 中 | 可在轮询后考虑；先确认超时规则 |
| 多人会签/或签 | `PARTIALLY_IMPLEMENTED` | 第 4 页明确增强 | 多人快照/Task、聚合终态、并发、通知、UI、MySQL/Chrome | 高 | 高 | 高 | 中 | 高 | 暂不建议；会改动核心事务路径 |
| OCR票据识别 | `PARTIALLY_IMPLEMENTED` | 第 4 页明确增强 | OCR引擎/API、候选、置信度、复核、费用写入、隐私、E2E | 高 | 高 | 高 | 中 | 中至高 | 暂不建议；表存在但生产能力几乎为零 |

## 8. 最值得实施的 3–5 项建议

### 8.1 第一优先：页面打开时的进度轮询与变化提示

- **预期工作量**：1–2 个小阶段。
- **可复用资产**：站内通知 API、未读数、AppLayout、通知跳详情、事件去重。
- **最小成果**：只在活动 Session/可见页面轮询未读数和待办摘要；计数增加时显示提示；点击进入有权限详情；页面隐藏时退避或暂停。
- **验收**：两个浏览器 Session，审批人处理后申请人页面无需手动刷新即出现变化；通知详情权限仍由后端控制。
- **风险**：轮询频率过高造成无意义请求；需在登出/失效 Session 时停止。

### 8.2 第二优先：跨申请重复票据预警

- **预期工作量**：2–3 个小阶段。
- **可复用资产**：`receipt_no`、附件 SHA-256、报销来源/状态、财务详情、通知/审计惯例。
- **最小成果**：同一票据号码或相同文件哈希出现在另一份非草稿报销时返回不泄露他人正文的候选警告；不默认硬阻断；财务页面显示预警来源摘要。
- **验收**：同用户/不同用户、相同号码/相同哈希、撤回/驳回状态、误报和无权数据脱敏；真实 MySQL、HTTP、Chrome。
- **Migration**：动态查询方案可不新增；若持久化人工处置则需要后续 Migration，不能修改 V1–V8。

### 8.3 第三优先：轻量流程可视化

- **预期工作量**：2 个小阶段。
- **可复用资产**：模板节点顺序、上移/下移、审批人规则、条件 JSON、版本和发布校验。
- **最小成果**：节点卡片与连线预览、拖拽或明确排序、审批人和条件摘要；保存仍调用现有 API，不改变执行模型。
- **验收**：管理页面调整节点后发布，新申请实例按新顺序执行；旧实例快照不变。
- **风险**：不要扩展为任意图或自行引入复杂流程库。

### 8.4 条件优先：移动端核心流程适配

- **前置条件**：向教师确认响应式 PWA 是否可视为任务书所述移动端；若必须小程序/独立 App，成本会显著增加。
- **预期工作量**：响应式 PWA 为 3–5 个小阶段；独立 App/小程序更高。
- **最小成果**：折叠导航、列表卡片化、无横向滚动、相机/文件选择、采购/差旅/报销/自定义/审批/通知的 375px 真实 Chrome 场景。
- **风险**：当前宽表和顶部导航需要系统调整；仅做登录页截图不能计分。

### 8.5 后续候选：超时催办

- **前置条件**：冻结“何时超时、谁能催、多久一次、哪些终态停止”的规则。
- **预期工作量**：2–3 个小阶段。
- **最小成果**：基于当前待办创建时间扫描，使用现有 notification event key 去重，审批人收到催办且申请人可见处理状态。
- **Migration**：若只按 `created_at` 和固定配置计算可不新增；需要每流程 SLA 或催办历史管理时应新增后续 Migration。

## 9. 不建议近期实施的功能

1. **多人会签/或签**：虽有枚举和聚合器，但提交、快照、任务创建、并发与 UI 都需要改动。它会影响已通过真实 MySQL 验收的核心事务路径。
2. **完整长期委托**：授权范围、有效期、跨部门、撤销和冲突语义均缺失，需要新数据模型；单次转办也不应冒充长期委托。
3. **OCR**：数据表存在但识别器、服务、复核和费用接入均不存在。引入外部服务还增加隐私、凭据、费用和网络稳定性问题。
4. **任意图/BPMN 编辑器**：任务书只要求可选的流程可视化，当前顺序节点已经满足基础流程；复杂图执行会扩大数据库和引擎语义。
5. **一次性同时实现所有 Bonus**：会稀释演示质量，并提高对采购、报销、附件和审批稳定路径的回归风险。

## 10. 需教师确认的评分口径

1. 响应式 Web 或可安装 PWA 是否满足“移动端可采用小程序或独立 App”的验收口径？
2. 页面可见时轮询是否足以获得进度提醒的部分分，还是必须实现页面关闭后的 Web Push/邮件/App 推送？
3. 现有“节点卡片 + 上移/下移 + 条件配置”增加连线和拖拽后，是否可计作可视化流程编辑？
4. 任务转办能否作为审批委托的最小实现，还是必须有跨任务有效期和范围授权？
5. 跨申请重复票据“预警”是否要求保存人工处置/误报原因，还是实时非阻断提示即可？
6. 系统配置中心的基础验收项仍不明确；该问题属于课程基础交付，不应被 Bonus 代替。

## 11. Migration 与兼容性判断

| 方向 | 可否不新增 Migration | 说明 |
|---|---|---|
| 页面轮询/变化提示 | 可以 | 复用通知与待办 API |
| 轻量流程可视化 | 可以 | 复用模板字段、节点顺序和 API |
| 移动端响应式/PWA | 可以 | 主要为前端；完整 Push 例外 |
| 跨申请重复票据实时预警 | 可以 | 复用 receipt_no、sha256、状态；持久化处置需新表 |
| 单次任务转办 | 可能可以 | V1 已有转办字段，但必须先验证约束能承载完整审计 |
| 超时催办 | 简单固定 SLA 可以 | 持久化 SLA/催办记录可能需要新表 |
| 完整委托 | 通常不可以 | 需要委托主体、代理人、范围、有效期、状态和审计 |
| 多人会签/或签 | 数据表可能可承载，但不建议仅据此判断 | 关键改动在快照、任务、事务和 UI，仍需真实 MySQL验证 |
| OCR | V1 表可承载候选记录 | 生产服务、复核和费用接入仍需大量实现；字段是否足够需设计审查 |

任何新增数据库结构都应使用 V1–V8 之后的新 Migration，不得修改历史 Migration，也不得擅自启用当前延期 V9。

## 12. 建议的分阶段顺序

1. **先关闭最终交付 P0**：归档当前实现、更新交付文档、最终 Compose 复现、实验报告和视频准备。Bonus 不能替代这些硬性要求。
2. **Bonus-1：页面内进度轮询**：范围小、无需 Migration，先取得真实双 Session Chrome 证据。
3. **Bonus-2：重复票据预警设计冻结**：先确定状态范围、跨用户脱敏、警告/阻断和误报语义，再实现无 Migration 版本。
4. **Bonus-3：轻量流程可视化**：只增加现有顺序模型的可视层，保持 API 和实例语义不变。
5. **教师确认后决定移动端**：若响应式 PWA 可计分，再进行小屏业务适配和全流程 E2E；否则评估独立小程序/App 的实际工期。
6. **有剩余时间再考虑超时催办**：冻结 SLA 和去重规则后实施。
7. **DEFER**：多人会签/或签、长期委托、OCR 和任意图工作流。

每个实施阶段都应分别保留单元/契约、真实 MySQL、真实 HTTP 和 Chrome 证据；不得用其中一种替代另一种。

## 13. 最终工作区保护检查

- 只新增了 `docs/6A-8B-PRE-bonus-and-feature-inventory.md`。
- README、`docs/final-delivery`、代码、测试、V1–V8、V9、配置和截图均未修改。
- 未启动或停止 Docker、MySQL、WSL、应用或浏览器。
- 未运行数据库写操作，未安装依赖或环境。
- 暂存区保持为空；未执行清理、恢复、暂存、提交或推送。
- 当前盘点结论基于只读代码检查和既有阶段证据，不描述为本轮重新执行验收。

最终状态：`INVENTORY_COMPLETE`
