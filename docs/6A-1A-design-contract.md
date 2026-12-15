# 6A-1A 用户注册、身份状态与个人资料设计契约

## 1. 文档状态与边界

- 阶段：`6A-1A-D` 设计审查与契约冻结。
- 基线：`master`，`16907d8805ccc8121737cc4243f0047148e26fe7`；本次核对时本地 `origin/master` 与该提交一致，暂存区为空。
- 状态：**待用户批准**。用户批准本文后，本文中的接口、状态机、权限边界和数据库语义才成为 `6A-1A-I` 的实施基线。
- 本文只覆盖用户注册、用户身份状态和本人资料。管理员入口、身份审核、角色授权、部门 CRUD、审批岗位维护属于 `6A-1B/6A-1C`，本文只为其保留数据与状态转换接缝。
- 本次没有修改业务源码、测试、Flyway V1-V7、数据库、Docker、Git 暂存区或远端，也没有运行 Maven、Node、Playwright、Flyway 或真实数据库测试。

本文以当前源码和 V1-V7 为事实基准，并对照课程任务书、中期设计文档、`6A-0-baseline-and-risk-register.md`、`6A-0-gap-analysis-and-implementation-roadmap.md` 及最终交付文档。中期设计描述的是目标能力，不等同于当前实现。

## 2. 当前实现结论与差距

当前系统已经具备 BCrypt、数据库账号认证、服务端 Session、登录时 Session ID 轮换、CSRF Cookie/Header、退出销毁 Session、`GET /api/auth/me` 和逐请求账户状态复核。尚不存在注册 API、注册页面、个人资料写接口、资料页面以及注册部门意向的应用服务。

| 能力 | 当前状态 | 源码事实 | 6A-1A 目标 |
| --- | --- | --- | --- |
| 注册 | 未实现 | `AuthController` 只有 CSRF、登录和当前用户接口 | 增加公开但受 CSRF 保护的注册闭环 |
| 登录/退出 | 已实现 | 数据库认证、统一认证失败、Session fixation 防护、Spring Security logout | 保持现有契约；增加待确认用户的受限登录语义 |
| 当前用户资料 | 部分实现 | `GET /api/auth/me` 从数据库读取资料，不返回密码哈希 | 复用该路径并增加白名单更新 |
| 用户状态 | 数据与认证已存在 | V1 有三态；当前仅 `ACTIVE` 能登录 | 冻结三态及待确认受限 Session |
| Session 状态失效 | 已实现停用场景 | `AccountStatusFilter` 每个认证请求回查 `users.status`，停用后立即销毁 Session | 保留该机制，并处理待确认、审核后状态变化 |
| 用户名/邮箱唯一性 | 数据库已具备 | V1 两个 UNIQUE，表使用 `utf8mb4_0900_ai_ci` | 增加输入规范化、并发冲突转换和负向测试 |
| 部门意向 | 仅有表结构 | `membership_requests` 可表达 `DEPARTMENT_JOIN` | 注册事务同时创建待处理部门加入申请 |
| 前端 | 未实现 | 只有登录、申请、详情、待办路由 | 增加注册和个人资料/身份状态页面 |

历史证据只说明基线曾在隔离环境完成后端 205/205、其中真实 MySQL 75 项且零跳过。当前已有 Surefire 报告的口径是发现 205、实际执行 130、跳过 75；本设计阶段没有生成新的测试结果，不能把历史结果外推为 6A-1A 已通过。

## 3. 当前数据模型

### 3.1 直接相关表

| 表 | 当前关键字段 | 当前关键约束及 6A-1A 用法 |
| --- | --- | --- |
| `users` | `id`, `department_id`, `username`, `full_name`, `email`, `password_hash`, `status`, `created_at`, `updated_at` | `username`、`email` 分别 UNIQUE；状态限 `PENDING_CONFIRMATION/ACTIVE/DISABLED`；`ACTIVE` 必须有部门。注册用户的 `department_id = NULL`，密码只存 BCrypt 哈希 |
| `departments` | `id`, `department_code`, `name`, `parent_id`, `status` | 部门编码 UNIQUE；状态为 `ACTIVE/DISABLED`。注册只可选择活动部门作为意向 |
| `membership_requests` | `user_id`, `request_type`, `requested_department_id`, `requested_role_id`, `status`, `reason`, `reviewed_by`, `reviewed_at`, 时间戳 | 部门申请必须仅设置 `requested_department_id`；状态为 `PENDING/APPROVED/REJECTED/WITHDRAWN`；生成列及 UNIQUE 保证一个用户同一时刻最多一条 `PENDING` 申请 |
| `roles` | `role_key`, `display_name`, `status` | 注册不读取客户端角色、不自动创建或授予任何角色 |
| `user_roles` | `user_id`, `role_id`, `granted_by`, `granted_at` | 注册事务不得写入；后续仅由 6A-1B 管理命令写入 |
| `approval_positions` / `position_assignments` | 部门职责、任期、主备审批人 | 6A-1A 不读写；注册用户不能声明审批身份 |
| `admin_audit_logs` | 操作者、动作、目标、前后摘要、原因 | 6A-1A 不伪造管理员审核；6A-1B 审核时使用 |

### 3.2 数据库事实与影响

1. V2-V7 没有改变 `users`、`membership_requests` 或用户唯一键；用户相关语义仍以 V1 为准。
2. 所有相关表是 InnoDB、`utf8mb4_0900_ai_ci`。因此现有用户名和邮箱唯一键在 MySQL 中不区分大小写，也不区分部分重音差异。
3. V1 的真实待确认值是 `PENDING_CONFIRMATION`。本文及实现不得另造 `PENDING` 用户状态；`PENDING` 只用于 `membership_requests.status`。
4. 当前历史种子用户均为 `ACTIVE` 且已有部门，因此不需要数据回填或状态迁移。
5. `users.department_id` 表示正式归属，不表示注册意向。注册意向只写 `membership_requests.requested_department_id`。

## 4. 当前认证与 Session 生命周期

当前流程如下：

1. 浏览器先调用 `GET /api/auth/csrf`，获得 `XSRF-TOKEN` Cookie 和请求 Header 名称。
2. `POST /api/auth/login` 通过 `DatabaseUserDetailsService` 读取用户、角色和密码哈希；未知用户、错误密码、停用用户和待确认用户目前统一返回 `401 AUTHENTICATION_FAILED`。
3. 登录成功后构建 `AuthenticatedUser`，通过 `ChangeSessionIdAuthenticationStrategy` 更换 Session ID，轮换 CSRF Token，并将 SecurityContext 显式保存到 HttpSession。
4. `JSESSIONID` 为 HttpOnly、SameSite=Lax，生产配置要求 Secure；Session 默认 30 分钟超时。CSRF Cookie 为可由 SPA 读取的 SameSite=Lax Cookie，生产同样要求 Secure。
5. 每个已有认证的请求经过 `AccountStatusFilter`。它实时按用户 ID 查询数据库；用户不存在或不是 `ACTIVE` 时立即销毁 Session、清空 SecurityContext 并返回 401；数据库不可用时返回受控 503，且不误删 Session。
6. `POST /api/auth/logout` 需要 CSRF，销毁 Session、清理认证并删除 `JSESSIONID` 和 `XSRF-TOKEN`；重复退出保持 204。

6A-1A 不改为 JWT，不关闭 CSRF，不引入客户端可信角色，也不重写现有认证体系。

## 5. 冻结的身份状态机

### 5.1 状态与转换

| 当前状态 | 含义 | 允许的转换 | 6A-1A 权限 |
| --- | --- | --- | --- |
| `PENDING_CONFIRMATION` | 注册完成，部门归属和普通员工身份尚未由管理员确认 | 6A-1B：审核通过转 `ACTIVE`；拒绝策略由 6A-1B 冻结，6A-1A 不执行审核 | 可受限登录，只能访问本人身份/资料接口；不能访问任何业务申请、待办、审批或他人数据 |
| `ACTIVE` | 已确认且具备正式部门归属 | 管理员停用转 `DISABLED` | 按角色、资源和当前任务继续使用现有业务能力 |
| `DISABLED` | 账户停用，不允许继续认证 | 恢复策略由 6A-1B 冻结；不能由本人修改 | 不能登录；已有 Session 在下一次请求立即失效 |

不允许本人或注册请求直接修改状态。6A-1A 不提供审核、停用、恢复接口。

### 5.2 注册和待确认 Session

- 注册成功不建立认证，不调用登录逻辑，也不把注册用户写入 SecurityContext。为取得 CSRF Token 而出现的匿名会话不等同于认证 Session。
- `PENDING_CONFIRMATION` 用户使用正确用户名和密码时可以登录，获得**受限 Session**。这是为了满足中期设计“注册后可查看处理进度”的要求。
- 受限 Session 只允许：`GET /api/auth/csrf`、`GET /api/auth/me`、`PATCH /api/auth/me`、`POST /api/auth/logout`，以及公开注册辅助读取。任何 `/api/applications/**`、`/api/workflow/tasks/**` 或未来业务 API 返回 `403 ACCOUNT_PENDING_CONFIRMATION`，且不销毁 Session。
- 待确认用户没有角色和正式部门；即使数据库被错误写入角色，也不能绕过上述状态门。
- 待确认用户不能创建、提交或查看业务申请，不能获取待办、审批任务或他人业务数据。

### 5.3 状态变化与已有 Session

`AuthenticatedUser` 在实施时增加 `accountStatus` 快照。`AccountStatusFilter` 仍在每次认证请求查询数据库，并按以下规则处理：

1. 数据库记录不存在或为 `DISABLED`：立即销毁当前 Session，清空 SecurityContext，返回 `401 AUTHENTICATION_REQUIRED`。
2. 数据库状态与 Session 中的状态快照不同（主要是未来审核使 `PENDING_CONFIRMATION → ACTIVE`）：立即销毁 Session 并返回 401。用户重新登录后才获得最新部门和角色，避免继续使用陈旧 principal。
3. 数据库和 Session 均为 `PENDING_CONFIRMATION`：只放行白名单身份接口；其他接口返回上述 403。
4. 数据库和 Session 均为 `ACTIVE`：进入现有授权链。
5. 数据库查询或事务启动失败：沿用当前 `503 AUTHENTICATION_SERVICE_UNAVAILABLE`，不误删可恢复的 Session。

该方案不使用状态缓存，因此停用在用户下一次 HTTP 请求时生效；“立即”不表示服务器主动推送或删除浏览器中静止未请求的 Cookie。

## 6. 注册契约

### 6.1 注册辅助读取

`GET /api/auth/registration-options`

- 认证：公开。
- CSRF：安全读取，不要求 Header。
- 成功：`200 OK`，仅返回 `ACTIVE` 部门的 `id`、`departmentCode`、`name`，按稳定顺序排列。
- 不返回组织内部授权、岗位、用户或角色信息。
- 该接口只是注册选项读取，不属于部门管理，不替代 6A-1C。

示例：

```json
{
  "departments": [
    { "id": 1, "departmentCode": "R_AND_D", "name": "研发部" }
  ]
}
```

### 6.2 创建注册

`POST /api/auth/register`

- 认证：公开。
- CSRF：必须使用现有 Cookie/Header 流程；`permitAll` 不等于关闭 CSRF。
- Content-Type：`application/json`。
- 成功：`201 Created`，不创建认证 Session。

严格请求白名单：

```json
{
  "username": "new.employee",
  "fullName": "新员工",
  "email": "new.employee@example.com",
  "password": "a-secret-with-at-least-8-characters",
  "requestedDepartmentId": 1
}
```

字段规则：

| 字段 | 规则 |
| --- | --- |
| `username` | 必填；去除首尾空白并按 `Locale.ROOT` 转小写后保存；3-64 个 ASCII 字符；正则 `[a-z0-9][a-z0-9._-]{2,63}` |
| `fullName` | 必填；去除首尾空白；1-100 个字符；允许中文，不允许仅空白或控制字符 |
| `email` | 必填；去除首尾空白并整体转小写后保存；有效 ASCII 邮箱格式；最长 254 字符 |
| `password` | 必填；不 trim、不改变大小写；8-72 个字符，且 UTF-8 编码不超过 72 bytes；使用现有 `PasswordEncoder` 生成 BCrypt 哈希 |
| `requestedDepartmentId` | 必填、正整数；必须引用提交时仍为 `ACTIVE` 的部门；仅代表申请意向 |

JSON DTO 采用严格未知字段拒绝。请求包含 `role`、`roles`、`admin`、`isAdmin`、`status`、`enabled`、`departmentId`、审批岗位或其他非白名单字段时返回 422，不能静默绑定到 User 实体。前端的“确认密码”只用于本地一致性检查，不发送给后端。

成功响应：

```json
{
  "userId": 101,
  "username": "new.employee",
  "fullName": "新员工",
  "email": "new.employee@example.com",
  "status": "PENDING_CONFIRMATION",
  "department": null,
  "roleKeys": [],
  "membershipRequest": {
    "id": 501,
    "requestType": "DEPARTMENT_JOIN",
    "status": "PENDING",
    "requestedDepartment": {
      "id": 1,
      "departmentCode": "R_AND_D",
      "name": "研发部"
    }
  }
}
```

注册应用服务在一个事务中完成：

1. 规范化并校验输入；锁定并确认目标部门仍为活动状态。
2. 插入 `users`：`department_id = NULL`、状态显式写 `PENDING_CONFIRMATION`、密码写 BCrypt 哈希。
3. 不写 `user_roles`、审批岗位或管理员审计。
4. 插入一条 `membership_requests`：`DEPARTMENT_JOIN`、目标部门、`PENDING`。
5. 任一步失败时整体回滚，不能留下没有部门申请的孤立待确认用户。

### 6.3 唯一性与并发

- Java 可在插入前做友好预检，但数据库 UNIQUE 是最终裁决，不能依赖“先查再写”。
- 用户名和邮箱均按上述规则规范化后查询和保存；MySQL 的现有不区分大小写唯一键提供第二层保护。
- 两个并发注册请求只能有一个事务成功。唯一键冲突转换为 `409 IDENTITY_ALREADY_EXISTS`，消息统一为“用户名或邮箱已被使用”，不返回约束名、SQL 或明确指出哪个标识已存在。
- 部门不存在或已停用统一返回 `422 REQUESTED_DEPARTMENT_UNAVAILABLE`。
- 用户名和邮箱的格式校验限制为 ASCII，避免 Java 规范化与当前 MySQL 重音不敏感比较产生难以解释的差异。

### 6.4 错误契约

| HTTP | code | 语义 |
| ---: | --- | --- |
| 403 | `ACCESS_DENIED` | 缺少或错误 CSRF Token，沿用现有安全响应 |
| 409 | `IDENTITY_ALREADY_EXISTS` | 用户名或邮箱发生预检/数据库唯一冲突 |
| 422 | `VALIDATION_FAILED` | 字段格式、长度、未知字段或白名单违反 |
| 422 | `REQUESTED_DEPARTMENT_UNAVAILABLE` | 目标部门不存在或不是活动状态 |
| 503 | `REGISTRATION_SERVICE_UNAVAILABLE` | 持久层暂时不可用；不暴露内部异常 |

错误继续使用现有 `ApiError {code,message,path,timestamp}`。日志可以记录内部原因，但响应不得包含密码、密码哈希、SQL、约束名或堆栈。

## 7. 当前用户资料契约

### 7.1 查询

保留并扩展现有 `GET /api/auth/me`，不新建重复的 `GET /api/me`。

- `ACTIVE` 和受限 `PENDING_CONFIRMATION` Session 均可调用。
- 每次从数据库读取，不把 Session principal 当作资料真值。
- 响应沿用现有 `userId/username/fullName/email/status/department/roleKeys`，增加可空的 `membershipRequest`。
- 待确认用户返回正式 `department = null`、`roleKeys = []` 以及当前待处理部门申请。
- 不返回 `passwordHash`、认证凭据、内部 Session 信息或无关用户数据。

### 7.2 修改

新增 `PATCH /api/auth/me`。

- 认证：本人 `ACTIVE` 或 `PENDING_CONFIRMATION` Session。
- CSRF：必须。
- 可写白名单：`fullName`、`email`；两个字段均可选，但请求至少包含一个。
- 使用专用 DTO 和定向 SQL，只更新实际提交的白名单列；禁止把请求绑定为完整 `UserRecord`。
- `fullName`、`email` 使用与注册相同的规范化和校验规则。
- 成功返回 `200 OK` 及完整、刷新后的本人资料视图。
- 邮箱并发冲突返回 `409 IDENTITY_ALREADY_EXISTS`，事务回滚。

以下字段明确不可由本人资料接口修改：`id`、`username`、`status`、`departmentId`、正式部门、`roleKeys/roles`、管理员标志、审批岗位、`createdAt/updatedAt` 和密码哈希。额外字段按严格 DTO 返回 422，不忽略。

### 7.3 密码修改边界

中期设计曾提出本人可修改密码，但本次任务的明确验收项要求的是注册密码安全和资料字段白名单，现有系统又没有能使**全部既有 Session**随密码变化失效的凭据版本机制。为避免交付“改了密码但其他 Session 仍有效”的半安全功能，6A-1A 冻结为：

- 本次不把密码放入 `PATCH /api/auth/me`，也不新增密码修改 API。
- 若后续单独实施密码修改，应采用独立命令（建议 `PUT /api/auth/me/password`），验证当前密码，并通过追加 Migration 引入凭据版本或等效的全 Session 失效机制。
- 该取舍是本文相对中期目标设计的显式差异；批准本文即批准本阶段暂不实现密码修改。

## 8. 安全设计

### 8.1 密码与账号枚举

- 只使用项目现有 `BCryptPasswordEncoder`，不自行实现加密或哈希。
- 原始密码只存在于请求处理内存，不写日志、响应、Session 或数据库。
- 登录继续对错误密码、未知用户和停用用户返回统一 `401 AUTHENTICATION_FAILED`。
- 注册唯一冲突使用合并错误码，不向匿名请求指出究竟是用户名还是邮箱命中。
- 速率限制当前不在应用内实现；部署层应限制登录和注册频率。它是上线风险，不作为关闭 CSRF 或改变响应契约的理由。

### 8.2 CSRF、Cookie 与 Session

- 注册、资料更新和退出均使用现有 CSRF 机制；不为公开注册增加 CSRF ignore。
- 保持 `JSESSIONID` HttpOnly、SameSite=Lax、生产 Secure；保持 XSRF Cookie SameSite=Lax、生产 Secure。
- 登录成功继续轮换 Session ID 和 CSRF Token。
- 注册成功不自动登录；前端清晰显示待确认状态，并引导用户去登录查看状态。
- 401 后前端清空本地 `authState` 和 CSRF 缓存，再回登录页；403 待确认错误不清空 Session，而回个人资料/身份状态页。

### 8.3 授权边界

- 后端是最终授权者；前端路由守卫只改善体验。
- `SYSTEM_ADMIN` 仍只是未来的管理权限，不自动获得业务正文或审批权限。
- 6A-1A 不改变现有申请资源授权、当前 Task 负责人校验、禁止自批、审批人解析、快照或审批事务。
- 注册的 `requestedDepartmentId` 不能被用于业务授权；只有审核后写入的正式 `users.department_id` 才能参与业务范围判断。

## 9. 数据库与 Migration 方案

### 9.1 冻结结论

6A-1A **不需要 V8 Migration**。V1 已具备：

- 三态用户状态和活动用户必须有部门的 CHECK；
- 用户名、邮箱数据库唯一键；
- 待确认用户可空的正式部门；
- 部门加入申请、审核字段、目标一致性 CHECK；
- 每用户最多一条待处理 membership request 的数据库约束。

实施只增加 Mapper/Repository 写方法，不修改 V1-V7，也不新建重复业务表。若实施中发现当前已审查事实之外的硬性数据库缺口，应暂停并重新提交设计，不得自行追加 V8。

### 9.2 历史兼容与回滚

- 现有 `ACTIVE` 用户、角色、部门和密码哈希不迁移、不重编码，现有登录响应字段保持兼容。
- 新增响应字段必须是向后兼容的附加字段。
- 因无 schema 变更，代码回滚不涉及 Flyway 回退。已经注册的待确认用户和 membership request 属于业务数据，不得通过回滚脚本删除；旧版本无法使用注册入口，但既有业务仍可运行。
- 任何测试数据只在可证明隔离的临时 MySQL 中创建并由测试事务/容器清理，不接触用户现有数据库或 volume。

## 10. 前端页面与路由

### 10.1 新增路由

| 路由 | 可访问身份 | 页面职责 |
| --- | --- | --- |
| `/register` | 公开；已登录用户重定向到对应首页 | 加载活动部门、注册表单、前端校验、真实 API 提交、待确认成功反馈 |
| `/profile` | `ACTIVE`、`PENDING_CONFIRMATION` | 展示用户名、状态、正式/申请部门、角色；编辑姓名和邮箱；保存、取消、加载/错误/成功状态 |

登录页增加“注册账号”入口。登录成功后的跳转规则为：`ACTIVE → 原 redirect 或 /applications`；`PENDING_CONFIRMATION → /profile`，忽略指向业务页的 redirect。

### 10.2 路由与交互规则

- `authState` 的用户类型增加 `membershipRequest`，状态使用明确联合类型而不是任意字符串。
- 路由守卫发现待确认用户访问业务页时转到 `/profile` 并显示待审核说明；服务器仍执行最终拒绝。
- 注册表单包含用户名、姓名、邮箱、密码、确认密码和申请部门；确认密码不发给后端。
- 成功页明确说明“已提交、等待管理员确认、当前不能发起申请”，不得显示成已激活或已授予普通员工角色。
- 资料页只渲染姓名和邮箱的可编辑控件；用户名、状态、部门、角色均只读。
- HTTP 层区分 401、`ACCOUNT_PENDING_CONFIRMATION` 和普通 403，避免把待确认状态误报为 Session 丢失。
- 继续使用 Vue 3、TypeScript、Element Plus 和现有 SaaS 视觉样式，不引入新 UI 框架。

## 11. 后端实施结构

建议保持现有包边界，并增加最小职责对象：

- `auth`：注册 Controller DTO/响应、待确认登录与 Session 状态门。
- `user`：`UserRegistrationService`（或等价应用服务）、资料更新服务、定向 Mapper 写方法。
- `organization`：活动注册选项查询和目标部门锁定查询。
- `membership`（若沿用现有项目组织也可置于 user/organization）：注册时创建及查询本人当前部门申请。
- `web`：注册/资料业务异常到稳定 `ApiError` 的映射，包含未知 JSON 字段的受控 422。

注册、资料更新不得进入申请、workflow 或 authorization 模块，也不得让客户端传入审批人、角色或正式部门。

## 12. 测试与验收计划

实施报告必须分别记录 discovered、executed、passed、failed、errors、skipped，跳过不能算通过。本设计阶段未执行下列测试。

### 12.1 单元与 Web 安全测试

至少覆盖：

1. 注册输入规范化、格式边界、密码字符/UTF-8 byte 边界和 BCrypt 非明文存储。
2. 严格字段白名单；角色、状态、正式部门、审批岗位及任意未知字段返回 422。
3. 注册初始化为 `PENDING_CONFIRMATION`，正式部门为空、角色为空，并创建 `DEPARTMENT_JOIN/PENDING`。
4. 用户名/邮箱预检冲突和数据库冲突均映射为统一 409。
5. 部门不存在、停用及注册事务任一步失败时整体回滚。
6. 本人资料读取不含密码哈希；资料更新只改姓名/邮箱，空 patch、非法值和权限字段失败。
7. 待确认用户正确密码可建立受限 Session，错误密码仍统一失败。
8. 待确认 Session 对身份白名单放行，对申请/待办/审批接口返回 403 且 Session 保留。
9. 停用、用户删除或 Session 状态快照变化后立即销毁 Session；数据库故障保持现有受控 503 和可恢复 Session。
10. 注册和 PATCH 缺失、错误、陈旧 CSRF 均被拒绝；登录仍轮换 Session ID/CSRF。

### 12.2 隔离真实 MySQL 集成测试

仅在明确的 `STAGE2A_TEST_DB_URL` 隔离库中执行：

1. 从空库执行 V1-V7；确认本阶段没有 V8，而不是伪造“V8 通过”。
2. 数据库层验证大小写变体用户名/邮箱唯一冲突。
3. 两线程并发提交相同用户名、相同邮箱：各场景仅一条用户和一条 membership request 成功。
4. 注册中 membership request 插入失败时用户插入回滚。
5. 部门状态与注册竞争时不能生成指向已停用部门的有效待确认申请。
6. 历史 V1 种子用户仍能登录，角色和部门读取不变。
7. 待确认状态、部门意向和资料修改持久化正确，密码哈希可由现有 PasswordEncoder 验证。
8. 邮箱更新唯一冲突回滚，其他资料不被部分更新。
9. `ACTIVE → DISABLED` 和 `PENDING_CONFIRMATION → ACTIVE` 后已有 Session 按契约失效。

### 12.3 浏览器 E2E

在隔离环境用真实后端 API 覆盖：

1. 匿名用户打开注册页，加载活动部门并成功注册。
2. 注册成功页展示 `PENDING_CONFIRMATION`，没有自动进入业务工作台。
3. 待确认用户登录后进入资料/状态页，可看到申请部门和待审核状态。
4. 待确认用户直接访问申请、创建和待办 URL 被限制，且回到资料页后 Session 仍有效。
5. 已准备的 `ACTIVE` 用户登录、查看资料、修改姓名/邮箱并刷新后保持。
6. 客户端篡改 PATCH 或注册 JSON 加入角色、状态、正式部门时被后端拒绝。
7. 退出后受保护页面回到登录页。
8. 现有采购、自定义申请、审批通过/驳回、跨用户隔离、CSRF 和网络失败 3 个场景全部回归。

6A-1B 尚未实现时，E2E 不伪造管理员审核页面。可由隔离测试夹具在场景开始前准备 `ACTIVE` 用户；如果测试状态转换，可直接由测试夹具更新隔离库，并在报告中明确这不是管理员功能验收。

### 12.4 阶段完成门

`6A-1A-I` 只有在新增单元/Web 测试、真实 MySQL 集成测试和浏览器 E2E 均实际执行且零失败，现有认证与审批主链回归也通过后，才能判为 `PASS`。没有隔离数据库、真实 MySQL 测试被跳过或 E2E 未执行时，不得宣称完整 PASS。

## 13. 对既有系统的影响

- 登录响应保留所有现有字段；新增 membership 信息为兼容字段。
- `AuthenticatedUser` 增加状态快照会影响测试夹具和 Session 序列化，但不改变资源授权接口；部署升级会自然使旧序列化 Session 重新登录，部署说明需披露。
- `AccountStatusFilter` 增加待确认分支，但 `ACTIVE` 用户仍按当前授权链处理。
- `GET /api/auth/me` 继续从数据库读取真实资料，避免 principal 中姓名陈旧。
- 注册用户没有正式部门和角色，因此现有申请服务的部门前置条件不能被绕过。
- 不修改 Application、Workflow、Resolver、Snapshot、Task、幂等、审批日志及其表结构。

## 14. 风险、控制与回滚

| 风险 | 控制 | 回滚/处置 |
| --- | --- | --- |
| 注册 JSON 自我提权 | 严格 DTO、未知字段 422、服务端固定状态/空角色/空正式部门、负向测试 | 回滚注册入口；保留合法业务数据，不批量删除 |
| Java 与 MySQL 唯一语义不一致 | ASCII 标识、统一小写、数据库 UNIQUE 最终裁决、真实 MySQL 大小写测试 | 暂停注册并修正规范化；不得修改历史 Migration |
| 并发注册留下半条数据 | 单事务、唯一键、受控异常转换、回滚测试 | 代码回滚；检查隔离测试数据，不操作未知库 |
| 待确认 Session 越权 | 后端逐请求状态门、精确白名单、无角色无正式部门、业务负向 E2E | 关闭待确认登录并保留注册状态；需要重新审查契约 |
| 审核后 Session principal 陈旧 | 状态快照不一致即销毁，重新登录加载部门和角色 | 保持现有停用失效逻辑，回滚新增分支 |
| 资料接口批量赋值 | 专用 DTO、定向 UPDATE、未知字段拒绝 | 回滚 PATCH；查询接口不受影响 |
| 注册接口被枚举或滥用 | 合并冲突提示、统一内部错误、部署层限流建议 | 临时下线注册路由；不影响现有登录 |
| 误报测试通过 | 分列统计；真实 MySQL/E2E 为阶段门 | 标记 BLOCKED 或 PASS_WITH_LIMITATIONS，不伪造结果 |
| 用户工作区资产被覆盖 | 只修改批准范围内文件，显式 status/diff，禁止 reset/clean/stash/批量 add | 停止并报告，不清理用户资产 |

## 15. 与既有设计的差异及待批准项

1. 中期文档曾写 `GET/PATCH /api/me`；当前真实接口是 `GET /api/auth/me`。为避免重复 API，本文冻结为 `GET/PATCH /api/auth/me`。
2. 中期文档写“忽略”注册中的高权限字段；本文选择严格拒绝未知/越权字段并返回 422，使客户端错误和攻击可观测。
3. `6A-0` 路线图用过概括值 `PENDING`；V1 和中期详细设计的真实用户状态是 `PENDING_CONFIRMATION`，本文以后者为唯一值。
4. 当前测试明确拒绝待确认用户登录；本文为满足“可查看处理进度”而冻结为受限登录，因此实施时必须有意识地更新该测试，并新增业务拒绝测试，不能把变化当作无关回归。
5. 密码修改按第 7.3 节暂缓；这是需要用户随本文一并批准的范围取舍。

除上述明确取舍和未来 6A-1B 的审核拒绝/恢复策略外，6A-1A 实施没有尚未解决的技术决策。若用户不同意“待确认受限登录”或“本阶段暂缓密码修改”，应先修改本文，不进入实现。

## 16. 审批门

批准本文只授权进入 `6A-1A-I`，不授权 6A-1B、6A-1C、Git commit/push、连接未知数据库或操作现有 Docker volume。实施若必须改变本文冻结的状态机、API、权限边界或数据库结论，应停止并重新请求设计批准。

