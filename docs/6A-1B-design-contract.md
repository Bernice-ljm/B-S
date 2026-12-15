# 6A-1B 管理员审核与身份管理设计契约

状态：`READY_FOR_REVIEW`

设计阶段：6A-1B-D（仅设计，不实施）

设计日期：2026-12-06（Asia/Shanghai）

实现基线：`master` / `16907d8805ccc8121737cc4243f0047148e26fe7`

前置阶段：6A-1A-I，验收状态 `PASS`

本文是 6A-1B-I 的候选正式基线。未经用户明确批准，不得据此修改代码、测试、Migration、前端或配置。

## 1. 阶段目标与非目标

### 1.1 目标

本阶段为系统管理员提供以下可实际操作、可审计、由后端强制授权的能力：

1. 查看注册产生的待确认用户及其部门加入申请；
2. 批准或拒绝初始身份和部门加入申请；
3. 查看用户、停用和恢复用户；
4. 向有效用户授予或撤销既有固定角色；
5. 安全初始化首个可信管理员，防止自授权和最后一个有效管理员被移除；
6. 在状态或角色变化后使旧 Session 按一致规则失效；
7. 以幂等事务和追加式管理日志保留审核、授权及状态变化证据。

### 1.2 非目标

本阶段不实现部门组织架构完整管理、部门调动、审批岗位任期和 PRIMARY/BACKUP 管理界面、角色定义 CRUD、复杂 RBAC 表达式、多级管理员审批、批量导入、邮件或短信验证、密码修改、组织架构可视化、模板管理或业务数据“管理员全权访问”。

`DEPARTMENT_MANAGER`、`FINANCE_APPROVER`、`ENTERPRISE_APPROVER` 的授予只改变角色归属，不创建审批岗位任期，也不使用户自动成为某个工作流节点的实际审批人。审批岗位管理留给 6A-1C。

## 2. 依据、方法与结论标识

### 2.1 审查依据

设计同时核对了当前源码与 V1–V7 结构、6A-0/6A-1A 文档、课程任务书 `assignment(2026).pdf` 和中期设计文档。课程任务书要求管理员独立入口、用户部门和角色管理、服务端权限检查以及管理授权留痕；中期设计明确一个用户可兼任多个角色，`SYSTEM_ADMIN` 管理权限不等于业务正文、附件或审批权限。

仓库没有适用于本任务的 `agent.md` 或根级 `AGENTS.md`。可用 Skill 中只有 `technical-writing` 与本任务直接相关并已用于本文；没有独立的 software architecture / architecture review、security review、database design 或 test design Skill，因此没有声称使用这些不存在的 Skill。

### 2.2 标识

- **[事实]**：当前代码、数据库或已验收行为已经支持；
- **[新增]**：6A-1B-I 必须实现；
- **[决策]**：本设计冻结的业务或技术规则；
- **[风险]**：实现和上线需要保留的风险或取舍；
- **[未决]**：需在批准前由用户选择，或只能在实施取证后确认。

本文没有阻断实施的未决业务分支；第 16 节的限制不改变 API 和状态机。

## 3. 当前实现基线

### 3.1 Git 与资产

- **[事实]** 审查开始时分支为 `master`，HEAD 为 `16907d8805ccc8121737cc4243f0047148e26fe7`，暂存区为空。
- **[事实]** 工作区已有 6A-1A 代码、测试、报告及其他用户资产的修改和未跟踪文件；它们不是本设计阶段产生的内容，不得覆盖或清理。
- **[事实]** 6A-1A 报告记录真实 MySQL 220/220、Chromium 4/4 和前端生产构建通过。本设计阶段不重新运行测试、数据库或 Docker。

### 3.2 当前认证和身份能力

- **[事实]** 注册固定创建 `PENDING_CONFIRMATION` 用户，`department_id=NULL`，不写 `user_roles`，并在同一事务创建一条 `DEPARTMENT_JOIN/PENDING`。
- **[事实]** `AuthenticatedUser` 快照用户 ID、用户名、姓名、部门、角色集合和账号状态。
- **[事实]** `AccountStatusFilter` 对每个认证请求重新读取数据库状态；用户不存在、变为 `DISABLED` 或状态与 Session 快照不同会销毁 Session 并返回 401；数据库故障返回受控 503 且不误删 Session。
- **[事实]** 待确认用户采用白名单，只能访问 CSRF、本人资料、注册选项和退出；业务接口返回 `403 ACCOUNT_PENDING_CONFIRMATION` 且保留受限 Session。
- **[事实]** 登录执行 Session ID 和 CSRF Token 轮换；现有 CSRF、HttpOnly Session Cookie、SameSite 和 Session fixation 防护不得削弱。
- **[事实]** 当前没有 `/api/admin/**` 授权规则、管理员 Controller/Service、审核写 Mapper 或管理页面。

### 3.3 当前数据能力

- **[事实]** `users.status` 只有 `PENDING_CONFIRMATION|ACTIVE|DISABLED`；CHECK 要求 `ACTIVE` 用户必须有非空正式部门。
- **[事实]** `membership_requests` 支持 `DEPARTMENT_JOIN|ROLE_GRANT` 及 `PENDING|APPROVED|REJECTED|WITHDRAWN`，包含审核人、审核时间和原因；生成列唯一约束保证每个用户最多一条任意类型的待处理申请。
- **[事实]** 角色目录已有 `EMPLOYEE`、`DEPARTMENT_MANAGER`、`FINANCE_APPROVER`、`ENTERPRISE_APPROVER`、`SYSTEM_ADMIN`；`user_roles` 复合主键防止重复当前授权，并保存授权人和授权时间。
- **[事实]** `admin_audit_logs` 已有操作者、动作、目标、前后 JSON、原因、幂等记录、请求键和时间，可作为追加式管理审计表。V1 中 `actor_id` 是 NOT NULL，而 `idempotency_record_id` 是 NULL；后者由 `fk_admin_audit_idempotency` 引用 `idempotency_records(id)`，非 NULL 值受外键约束。V1 DDL 未给 `idempotency_record_id` 定义唯一约束。真实 MySQL 约束行为列入第 15 节验收。
- **[事实]** `idempotency_records` 以 `(actor_id, operation, idempotency_key)` 唯一，能保存请求摘要、执行状态和完整响应。
- **[事实]** `approval_logs` 表达申请工作流动作，不适合承载身份和角色管理日志。
- **[事实]** V1 合成数据含 `admin.demo` 的 ACTIVE 用户及 `SYSTEM_ADMIN` 角色，但这只是课程演示基线，不是可信的生产初始化策略。

### 3.4 当前授权边界

- **[事实]** `AuthorizationService` 对业务正文、附件和审批使用申请人、显式授权和当前任务负责人判断；没有因 `SYSTEM_ADMIN` 自动放宽业务访问。
- **[决策]** 6A-1B 只能增加管理 API 的 `SYSTEM_ADMIN` 判定，不得把该角色加入申请、附件、待办或审批的通配授权。
- **[风险]** 前端角色集合来自 Session 快照；当前系统只比较账号状态，角色在数据库变化后旧 Session 仍可能保留旧权限，必须通过第 10 节的授权版本解决。

## 4. 核心状态与流程决策

### 4.1 初始身份审核和部门加入的关系

**[决策]** 初次注册的“身份批准”和注册时 `DEPARTMENT_JOIN` 的“部门批准”在界面上展示为两个语义，但由一个原子批准命令完成，不提供只激活账号或只批准初始部门的接口。

理由：

1. 数据库禁止 `ACTIVE` 且 `department_id=NULL`；
2. 注册必然创建一条部门加入申请；
3. 分开提交会产生“申请已批准但用户仍待确认”或“用户已激活但没有正式部门”的中间状态；
4. 课程要求部门归属由管理员确认，但没有要求两个独立审批层级。

批准事务按第 13.3 节的全局顺序锁定 `EMPLOYEE` 和 `SYSTEM_ADMIN` 角色行（role key 升序）、相关用户、目标部门、membership request 和相关 `user_roles` 行，确认：

- 用户仍为 `PENDING_CONFIRMATION`；
- 申请仍为 `DEPARTMENT_JOIN/PENDING` 且属于该用户；
- 目标部门仍为 `ACTIVE`；
- 用户当前没有正式部门和任何角色。

随后在同一事务中：

1. 将申请置为 `APPROVED`，填写 `reviewed_by/reviewed_at/reason`；
2. 将申请部门写入 `users.department_id`，将用户置为 `ACTIVE`；
3. 授予基础角色 `EMPLOYEE`，并将该用户 `authorization_version` 递增一次；
4. 分别写入 membership 批准、部门赋值、账号激活和 EMPLOYEE 授予四项审计，并完成幂等记录。

任一步失败全部回滚。批准接口不接受客户端提交最终账号状态、正式部门、角色或审核人。

### 4.2 拒绝和重新申请

**[决策]** 拒绝只处理当前申请：申请变为 `REJECTED` 并保存必填原因、审核人和时间；用户保持 `PENDING_CONFIRMATION`、`department_id=NULL`、无角色。拒绝不复用 `DISABLED`，因为“资料或部门申请未通过”和“管理员停用账号”是不同语义。

拒绝后的用户可继续受限登录、查看本人资料和最近一次部门申请结果，并可通过专用接口重新选择一个活动部门。重新申请规则为：

- 仅 `PENDING_CONFIRMATION` 本人可提交；
- 当前不存在 `PENDING` membership request；
- 最近的初始部门申请为 `REJECTED`；
- 目标部门必须活动，原因可选；
- 创建新的 `DEPARTMENT_JOIN/PENDING`，旧记录保持不可修改；
- 并发重复提交由 `uk_membership_pending_user` 最终阻止并统一返回 409。

每次成功重新申请由服务端生成 UUID `operation_id`。新 membership request 与 `DEPARTMENT_REAPPLIED` 审计在同一事务提交；审计 actor 是当前 PENDING 用户（`actor_kind=USER`、`actor_id` 为该用户），不能标记为 SYSTEM_ADMIN。该接口不复用普通管理命令幂等机制：命令由普通用户发起，现有 `idempotency_records` 的 actor 语义用于受认证用户的幂等命令，接口也没有客户端幂等键；重复保护依靠用户行锁、待处理申请唯一约束和状态条件。已有 PENDING 申请时返回稳定 409 `MEMBERSHIP_REQUEST_PENDING`，响应 `ApiError.details.recentRequest` 包含最近申请摘要。失败时 membership 与审计一并回滚，不留下成功审计。事务开始后生成的 UUID 只有随成功事务的审计写入才持久化；回滚时不留下 operation 记录。

**[新增]** `/api/auth/me` 应返回最近一条部门加入申请，而不再只返回待处理申请，使拒绝原因和处理时间可见。待确认白名单增加重新申请接口。

### 4.3 重复和并发审核

**[决策]** 相同管理员、相同幂等键、相同规范化命令重放首次完整响应；同一键绑定不同请求返回 409。不同键或不同管理员再次处理已结束申请返回 409，并返回当前申请摘要供刷新，不重复激活、授权或写审计。

两个管理员并发审核时，双方均先按全局顺序锁定所需角色定义行和用户行，再竞争同一 membership request；先获得申请锁者执行，后执行者看到非 `PENDING` 后返回冲突。不得绕过前置锁直接竞争申请，也不得采用“最后写入覆盖”。

## 5. 管理员身份与安全初始化

### 5.1 管理员判定

**[决策]** 有效管理员必须同时满足：

- 数据库用户存在且状态为 `ACTIVE`；
- `SYSTEM_ADMIN` 角色本身为 `ACTIVE`；
- `user_roles` 存在该用户与该角色的当前关系；
- Session 账号状态和 `authorization_version` 与数据库一致。

前端路由 meta 和菜单隐藏只改善体验，不构成授权。后端对全部 `/api/admin/**` 默认要求 `ROLE_SYSTEM_ADMIN`，服务层再次执行领域级目标、自操作和最后管理员检查。

### 5.2 首个可信管理员

**[事实]** V1 的 `admin.demo` 能满足课程演示和测试的初始数据要求，但合成账号不应被当作生产后门。

**[决策]** 增加一个默认关闭、只能在部署主机执行的一次性 bootstrap 命令，不提供 HTTP API、隐藏页面、特殊用户名或公开注册字段。bootstrap 不复用普通管理命令的 `idempotency_records`：该表的唯一键和外键要求数据库用户 `actor_id`，而 bootstrap 操作者位于系统外部。可靠的一次性约束由 V8 新增的持久化 `bootstrap_completion_records` 提供。

操作流程为：

1. 部署者先通过正常注册创建目标账号及部门申请，密码只经过既有 BCrypt 注册流程；
2. 停止对外流量，以短期环境开关启用 bootstrap 命令，并提供目标用户名和必填原因；部署启动器从受控执行环境取得操作者标识，不接受 HTTP 或注册请求传入；
3. 开启事务，生成稳定 `operation_id`，并先尝试以固定主键 `INITIAL_SYSTEM_ADMIN` 插入目标用户、操作者、原因和 `completed_at=NULL` 的候选行；该行仅在整个事务提交后成为完成记录，主键唯一约束是跨进程、跨节点的串行化边界；
4. 命令按全局顺序锁定 `EMPLOYEE`、`SYSTEM_ADMIN` 两个角色定义行（按 role key 排序），再按用户 ID 升序锁定目标用户和可选的合成管理员，随后锁定目标部门、membership request 及相关 `user_roles`；仅在没有有效管理员，或唯一管理员是精确匹配 V1 合成账号 `admin.demo` 时继续；
5. 原子批准目标身份和部门、授予 `EMPLOYEE` 与 `SYSTEM_ADMIN`；目标用户在本命令内虽然改变两个角色，但 `authorization_version` 统一递增一次；
6. 写入 `BOOTSTRAP_ADMIN` 审计；若存在合成 `admin.demo`，同一事务撤销其 `SYSTEM_ADMIN`、将其授权版本递增一次、将其停用，并另写 `SYNTHETIC_ADMIN_RETIRED`；两条事件共享 marker 中的 `operation_id`；
7. 所有业务变化和审计写入成功后，执行 `UPDATE ... SET completed_at=CURRENT_TIMESTAMP(3)`，检查恰好更新一行，再将 marker、账号、申请、角色、授权版本和全部审计一起提交；
8. 命令成功后立即移除开关并验证新管理员能登录。

并发命令只能有一个事务插入固定 marker；另一事务在唯一键判定后失败。事务提交前任一步失败时 marker 和全部业务写入回滚，允许安全重试；提交后 marker 永久存在，再次执行固定返回“已完成”，不得把它当作普通幂等重放并再次写审计。该约束不依赖进程内锁。

部署操作者标识只能来自部署访问控制已经认证的主体：交互式部署取受控主机的 OS 账号，自动部署取 CI/CD 服务主体和不可变任务 ID；启动器将其规范化为 `actor_label`。自由文本 CLI 参数、浏览器字段和公开环境变量不能覆盖该值。审计只证明命令由该部署主体执行，不提供对自然人身份的密码学不可否认性；OS/CI 访问日志是边界外的补充证据。部署日志记录 `operation_id`、执行时间、目标 ID 和审计 ID，不记录密码。

**[风险]** bootstrap 具有最高权限，必须在网络开放前执行并由部署访问控制保护。课程演示环境可保留合成管理员，但验收报告必须明确它不是生产凭据。

### 5.3 Bootstrap 完成时间

**[决策]** 保留 marker 字段名 `completed_at`。事务开始时插入候选 marker，`completed_at` 暂为 NULL；只有目标身份、部门、角色、授权版本及所有审计写入成功后，才在提交前使用数据库 `CURRENT_TIMESTAMP(3)` 更新该字段。提交后的 marker 必须有非空完成时间；事务中途失败时整行回滚。该字段表示 bootstrap 业务操作已完成并即将提交的数据库时间，不表示进程启动或事务开始时间。

## 6. 用户状态管理

### 6.1 停用

**[决策]** 只能停用 `ACTIVE` 用户；不能停用自己。停用命令先锁定 `SYSTEM_ADMIN` 角色定义行，再按用户 ID 升序锁定操作者和目标用户，最后锁定相关 `user_roles`；等待锁后重新校验操作者仍是有效管理员。若目标持有 `SYSTEM_ADMIN`，命令必须先确认撤销后仍至少有一名其他有效管理员，再在同一事务删除该角色关系、将目标用户 `authorization_version` 递增一次并把账号状态改为 `DISABLED`。该命令写两条共享同一 `operation_id` 和幂等记录的审计：`ROLE_REVOKED` 与 `USER_DISABLED`。角色撤销、版本变化、停用、两条审计和幂等结果必须同提交或同回滚。

除 `SYSTEM_ADMIN` 外，正式部门、普通业务角色、申请和历史均保留。目标没有 `SYSTEM_ADMIN` 时只改变账号状态并写 `USER_DISABLED`，不因状态变化额外递增授权版本；状态快照本身会使旧 Session 失效。

目标为 `PENDING_CONFIRMATION` 时，应使用申请审核而不是停用接口；目标已停用时，不同键返回状态冲突，相同幂等命令重放结果。

### 6.2 恢复

**[决策]** 恢复只允许 `DISABLED -> ACTIVE`，并要求目标仍有活动正式部门和 `EMPLOYEE` 角色。恢复不自动补角色、不自动更换部门，也不恢复停用时撤销的 `SYSTEM_ADMIN` 或其他已撤销角色。恢复后如需管理员权限，必须由另一名有效管理员通过角色授予 API 显式授予。条件不满足返回 409，管理员需先解决数据异常；本阶段不提供部门修复接口。

恢复后的用户仅拥有数据库中仍保留的普通业务角色。恢复后旧的停用前 Session 不能复活，用户必须重新登录。

## 7. 角色授予与撤销规则

### 7.1 角色目录和多角色

**[事实]** 当前固定角色为 `EMPLOYEE`、`DEPARTMENT_MANAGER`、`FINANCE_APPROVER`、`ENTERPRISE_APPROVER`、`SYSTEM_ADMIN`。

**[决策]** 一个 ACTIVE 用户可以拥有多个角色。本阶段只管理上述固定目录，不创建、编辑、停用角色定义。

- `EMPLOYEE`：ACTIVE 用户的基础角色；身份批准时自动授予。ACTIVE 用户不得通过普通撤权命令移除该角色。
- 三类业务角色：管理员可授予或撤销，但实际审批仍需审批岗位或任务分配。
- `SYSTEM_ADMIN`：只提供本契约中的管理能力，不提供业务正文、附件、统计或审批的额外访问。

### 7.2 授权规则

**[决策]** 角色变更要求操作者和目标都是 ACTIVE 用户，目标不是操作者本人，角色处于 ACTIVE，原因必填，且请求使用幂等键。任何管理员不得通过角色接口修改自己的任一角色。

每个成功角色变更命令对目标用户的 `authorization_version` 恰好递增一次。单个普通角色命令只改变一个角色；若内部命令（初始批准、管理员停用或 bootstrap）在同一事务改变同一用户的多个角色，也按“每个受影响用户、每个命令一次”递增，不按角色条数累加。递增前必须检查未达到 BIGINT 上限，溢出时拒绝并回滚整个事务。

授予已持有角色返回 409；撤销未持有角色返回 409。`user_roles` 只保存当前关系，撤销历史由 `admin_audit_logs` 保留。普通资料 PATCH、注册和重新申请接口继续采用严格 DTO，角色、状态、正式部门、审核人等未知或提权字段返回 422。

### 7.3 最后一个管理员保护

**[决策]** 所有管理员授予、撤销和用户停用命令都先锁定 `SYSTEM_ADMIN` 角色定义行；角色管理命令还锁定目标角色定义行，多个角色按 role key 升序获取。该规则以 SYSTEM_ADMIN 行串行化管理员资格和数量变化。随后按用户 ID 升序锁定操作者和目标用户，并在锁内重新校验操作者资格和有效管理员数量。停用管理员必须撤销其 `SYSTEM_ADMIN`；撤销或停用导致数量小于 1 时返回 `409 LAST_ACTIVE_ADMIN_REQUIRED`。

数据库外键和复合主键不足以单独保证“至少一个管理员”，因此该规则必须由同一事务内的角色行锁和计数实现。禁止只在前端禁用按钮。

## 8. API 契约

### 8.1 通用约定

- 所有管理 API 都需要有效 ACTIVE Session、有效授权版本和 `SYSTEM_ADMIN`。POST、PATCH、PUT、DELETE 等写 API 还必须通过 CSRF 校验；GET 等只读 API 不要求提交 CSRF Token，但仍由后端执行 Session 和管理员授权检查。
- JSON DTO 严格拒绝未知字段。校验失败返回 422。
- 命令在 JSON 中接收 `idempotencyKey`，长度 1–80；前端每次用户动作生成 UUID，网络重试复用同一键。
- 管理命令不接收 `actorId`、`reviewedBy`、最终账号状态、正式部门或任意角色集合。
- 时间为 ISO-8601；分页 `page` 从 0 开始，`size` 为 1–100。
- 错误沿用 `ApiError`：`{ "code", "message", "path", "timestamp" }`，不返回 SQL、约束名、堆栈或密码字段。
- 通用状态：401 未认证或 Session 已失效；403 非管理员或禁止自操作；404 资源不存在；409 并发、幂等或状态冲突；422 请求字段无效；503 受控持久层故障。`ApiError` 可带可选 `details`；仅在契约要求时返回最小状态摘要，不包含凭据或不相关个人资料。

### 8.2 响应模型

```json
{
  "id": 81,
  "user": {
    "userId": 45,
    "username": "li.jingman",
    "fullName": "李京蔓",
    "email": "user@example.com",
    "status": "PENDING_CONFIRMATION",
    "formalDepartment": null,
    "roleKeys": []
  },
  "requestType": "DEPARTMENT_JOIN",
  "status": "PENDING",
  "requestedDepartment": { "id": 1, "departmentCode": "R_AND_D", "name": "研发部", "status": "ACTIVE" },
  "reviewReason": null,
  "createdAt": "2026-12-06T10:00:00+08:00",
  "reviewedBy": null,
  "reviewedAt": null
}
```

分页响应统一为：

```json
{ "items": [], "page": 0, "size": 20, "total": 0 }
```

用户管理摘要返回 `userId, username, fullName, email, status, formalDepartment, roleKeys, createdAt, updatedAt`，绝不返回 `passwordHash` 或认证凭据。

### 8.3 身份审核 API

| 方法与路径 | 请求字段 | 成功响应 | 权限 | 特有错误 |
| --- | --- | --- | --- | --- |
| `GET /api/admin/identity-reviews` | Query：`status=PENDING|APPROVED|REJECTED`（默认 PENDING）、`departmentId?`、`keyword?`、`page`、`size` | 200，分页审核摘要 | SYSTEM_ADMIN | `INVALID_QUERY` 422 |
| `GET /api/admin/identity-reviews/{requestId}` | 无 | 200，完整 `IdentityReviewView` | SYSTEM_ADMIN | `IDENTITY_REVIEW_NOT_FOUND` 404 |
| `POST /api/admin/identity-reviews/{requestId}/approve` | `{ "reason": "资料核验通过", "idempotencyKey": "uuid" }`；reason 可空，最多 500 | 200，处理后的 `IdentityReviewView` | SYSTEM_ADMIN；不得审核自己的注册申请 | `SELF_IDENTITY_REVIEW_FORBIDDEN` 403；`DEPARTMENT_UNAVAILABLE`、`IDENTITY_REVIEW_ALREADY_PROCESSED`、`IDENTITY_REVIEW_STATE_CONFLICT`、`AUTHORIZATION_VERSION_EXHAUSTED`、`IDEMPOTENCY_CONFLICT` 409 |
| `POST /api/admin/identity-reviews/{requestId}/reject` | `{ "reason": "部门选择不符", "idempotencyKey": "uuid" }`；reason 必填，1–500 | 200，处理后的 `IdentityReviewView` | SYSTEM_ADMIN；不得审核自己 | 同上，但不检查部门当前活动状态 |
| `POST /api/auth/department-join-requests` | `{ "requestedDepartmentId": 2 }` | 201，新申请摘要 | PENDING_CONFIRMATION 本人；加入待确认白名单；写请求校验 CSRF | `REAPPLICATION_NOT_ALLOWED`、`MEMBERSHIP_REQUEST_PENDING` 409（后者含 `details.recentRequest`）；`DEPARTMENT_UNAVAILABLE` 422 |

列表与详情只读取身份管理所需资料，不返回密码哈希、业务申请、附件或其他业务正文。

### 8.4 用户状态 API

| 方法与路径 | 请求字段 | 成功响应 | 权限 | 特有错误 |
| --- | --- | --- | --- | --- |
| `GET /api/admin/users` | Query：`status?`、`departmentId?`、`roleKey?`、`keyword?`、`page`、`size` | 200，分页用户摘要 | SYSTEM_ADMIN | `INVALID_QUERY` 422 |
| `GET /api/admin/users/{userId}` | 无 | 200，用户详情、角色和最近身份申请摘要 | SYSTEM_ADMIN | `USER_NOT_FOUND` 404 |
| `POST /api/admin/users/{userId}/disable` | `{ "reason": "离职停用", "idempotencyKey": "uuid" }`；reason 必填，1–1000 | 200，更新后用户详情；若原持有 SYSTEM_ADMIN，响应中的角色集合不再包含它 | SYSTEM_ADMIN；禁止自己；写请求校验 CSRF | `SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN` 403；`LAST_ACTIVE_ADMIN_REQUIRED`、`AUTHORIZATION_VERSION_EXHAUSTED`、`USER_STATE_CONFLICT` 409 |
| `POST /api/admin/users/{userId}/restore` | `{ "reason": "复职", "idempotencyKey": "uuid" }`；reason 必填，1–1000 | 200，更新后用户详情；不恢复 SYSTEM_ADMIN | SYSTEM_ADMIN；禁止自己；写请求校验 CSRF | `SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN` 403；`FORMAL_DEPARTMENT_UNAVAILABLE`、`BASE_ROLE_REQUIRED`、`USER_STATE_CONFLICT` 409 |

### 8.5 角色 API

| 方法与路径 | 请求字段 | 成功响应 | 权限 | 特有错误 |
| --- | --- | --- | --- | --- |
| `GET /api/admin/roles` | 无 | 200，固定角色的 `roleKey, displayName, status` | SYSTEM_ADMIN | 无 |
| `POST /api/admin/users/{userId}/role-grants` | `{ "roleKey": "FINANCE_APPROVER", "reason": "财务岗位授权", "idempotencyKey": "uuid" }`；reason 必填 | 200，更新后的用户角色视图 | SYSTEM_ADMIN；禁止修改自己；写请求校验 CSRF | `SELF_ROLE_CHANGE_FORBIDDEN` 403；`ROLE_NOT_FOUND` 404；`ROLE_UNAVAILABLE`、`ROLE_ALREADY_GRANTED`、`TARGET_USER_NOT_ACTIVE`、`AUTHORIZATION_VERSION_EXHAUSTED`、`IDEMPOTENCY_CONFLICT` 409 |
| `POST /api/admin/users/{userId}/role-revocations` | `{ "roleKey": "FINANCE_APPROVER", "reason": "岗位调整", "idempotencyKey": "uuid" }`；reason 必填 | 200，更新后的用户角色视图 | SYSTEM_ADMIN；禁止修改自己；写请求校验 CSRF | `SELF_ROLE_CHANGE_FORBIDDEN` 403；`BASE_ROLE_REQUIRED`、`ROLE_NOT_GRANTED`、`LAST_ACTIVE_ADMIN_REQUIRED`、`TARGET_USER_NOT_ACTIVE`、`AUTHORIZATION_VERSION_EXHAUSTED`、`IDEMPOTENCY_CONFLICT` 409 |

采用显式命令端点而不是带 JSON body 的 DELETE，便于严格校验原因和幂等键。接口不接受完整角色数组，避免丢失更新覆盖其他管理员的并发变更。

### 8.6 审计查询 API

| 方法与路径 | 请求字段 | 成功响应 | 权限 | 特有错误 |
| --- | --- | --- | --- | --- |
| `GET /api/admin/audit-logs` | Query：`operationId?`、`targetType?`、`targetId?`、`action?`、`actorId?`、`page`、`size` | 200，分页管理审计 | SYSTEM_ADMIN | `INVALID_QUERY` 422 |

审计响应包括 `id, operationId?, actorKind, actorId?, actorLabel?, action, targetType, targetId, beforeSummary, afterSummary, reason, requestKey, createdAt`。只读，无更新或删除 API；摘要只保留状态、部门 ID、角色 key 和申请 ID，不存密码、CSRF、Session ID 或完整敏感资料。

## 9. 前端页面和路由

**[决策]** 身份审核与角色管理拆分为两个功能模块，避免把“确认注册事实”和“授予持续权限”混成一个表单。

| 路由 | 页面职责 |
| --- | --- |
| `/admin/identity-reviews` | 待审核/已处理列表、筛选、状态和并发刷新提示 |
| `/admin/identity-reviews/:id` | 注册资料、申请部门、部门当前状态、历史处理信息、批准/拒绝确认框 |
| `/admin/users` | 用户列表，按状态、部门、角色筛选 |
| `/admin/users/:id` | 用户详情、停用/恢复入口、最近身份申请、到角色管理的链接 |
| `/admin/users/:id/roles` | 固定角色授予/撤销及影响说明；SYSTEM_ADMIN 使用额外危险确认 |
| `/admin/audit-logs` | 只读管理审计查询 |

新增 AdminLayout 或管理导航，只对前端会话中含 `SYSTEM_ADMIN` 的 ACTIVE 用户显示。路由 meta `requiresAdmin` 在客户端阻止误入并导向普通工作台或 403 页面，但每次 API 调用仍由后端判定。

所有命令按钮应有加载锁、明确确认和结果提示。409 时刷新详情并显示“已由其他管理员处理”，不得在客户端伪造成功。待确认用户的 `/profile` 展示最近申请状态、拒绝原因和“重新申请部门”入口；批准后旧页面请求收到 401，跳转登录并提示“身份已更新，请重新登录”。

## 10. 数据模型与 Migration 决策

### 10.1 现有结构是否足够

| 能力 | 现有结构结论 |
| --- | --- |
| 用户审核和正式部门 | 基本足够：用户状态、正式部门、申请状态和审核字段已经存在 |
| 多次拒绝后重新申请 | 足够：结束记录不占生成唯一键，可追加新 PENDING 记录 |
| 当前角色关系 | 足够：角色目录、复合主键、授权人和时间已存在 |
| 撤权历史 | 依赖 `admin_audit_logs`，不能只查 `user_roles` |
| 普通管理命令幂等 | 足够：复用 `idempotency_records` |
| Bootstrap 一次性约束 | 不足：`idempotency_records.actor_id` 必须引用用户，不能表达外部部署主体，也没有固定的完成 marker |
| 管理审计 | 普通登录管理员操作基本足够；缺少 bootstrap 外部操作者和同一命令多事件的稳定关联字段 |
| 角色变化后的 Session 失效 | 不足：用户没有授权版本，Filter 只比较账号状态 |

### 10.2 最小 V8

**[决策]** 6A-1B-I 确实需要新增 V8；不得修改 V1–V7。V8 只包含：

1. `users.authorization_version BIGINT NOT NULL DEFAULT 0`，并加非负 CHECK；
2. 将 `admin_audit_logs.actor_id` 从 NOT NULL 放宽为 NULL；
3. 增加 `actor_kind VARCHAR(16) NOT NULL DEFAULT 'USER'`；
4. 增加 `actor_label VARCHAR(128) NULL`；
5. 增加 `operation_id CHAR(36) NULL` 和普通索引，用于把同一命令产生的多条审计关联起来；历史行允许 NULL，6A-1B 新写入必须由应用保证非空；
6. 增加 CHECK：`USER` 必须有 `actor_id` 且无 `actor_label`，`BOOTSTRAP` 必须无 `actor_id` 且有非空 `actor_label`；
7. 新增 `bootstrap_completion_records`：`marker_key VARCHAR(64) PRIMARY KEY`、`operation_id CHAR(36) NOT NULL UNIQUE`、`actor_label VARCHAR(128) NOT NULL`、`target_user_id BIGINT NOT NULL`、`reason VARCHAR(1000) NOT NULL`、`completed_at DATETIME(3) NULL`。`target_user_id` 不设外键：marker gate 必须在全局用户锁之前插入，外键会隐式提前锁目标用户；目标存在性和状态由同事务后续显式用户锁校验。候选 marker 在事务开始时插入且完成时间为空，事务最后由数据库时间填充；成功提交后必须非空。唯一固定 `marker_key=INITIAL_SYSTEM_ADMIN` 是 bootstrap 的数据库级一次性约束。

**[事实]** V1 中 `admin_audit_logs.idempotency_record_id` 已允许 NULL，且外键 `fk_admin_audit_idempotency` 仍约束所有非 NULL 值；因此 V8 不修改该字段、外键或其可空性。bootstrap 和用户重新申请审计可写 NULL，普通管理员管理命令继续关联真实 `idempotency_records.id`。既有历史行在新增 actor 字段后通过默认 `USER` 保持兼容。V1 的 `actor_id` 为 NOT NULL，因此 V8 必须放宽该列，才能让 `actor_kind=BOOTSTRAP` 使用 NULL actor 并通过新的 CHECK。

bootstrap marker 只记录完成事实和关联信息，不保存密码或秘密。V8 不改变 `idempotency_records.actor_id` 语义，不增加新角色、不改变现有状态枚举、不修改 membership 唯一约束、不建立复杂权限表。

**[取舍]** 可通过每次请求重查角色集合来避免授权版本字段，但这会增加查询、集合规范化和竞态复杂度。单调递增版本既能检测授予也能检测撤销，并与既有状态快照规则一致。

## 11. 权限矩阵

| 动作 | 未登录 | PENDING 本人 | ACTIVE 普通用户 | SYSTEM_ADMIN | 额外限制 |
| --- | ---: | ---: | ---: | ---: | --- |
| 注册、注册选项 | 允许 | 允许读取选项 | 允许读取选项 | 允许读取选项 | 注册不建立 Session |
| 本人资料读写 | 禁止 | 允许 | 允许 | 允许 | 只改姓名和邮箱 |
| 拒绝后重新申请部门 | 禁止 | 允许 | 禁止 | 禁止代替用户提交 | 仅无 PENDING 且最近申请已拒绝 |
| 身份审核列表/详情 | 禁止 | 禁止 | 禁止 | 允许 | 不含业务正文 |
| 批准/拒绝身份 | 禁止 | 禁止 | 禁止 | 允许 | 禁止审核自己 |
| 用户列表/详情 | 禁止 | 禁止 | 禁止 | 允许 | 最小身份字段 |
| 停用/恢复 | 禁止 | 禁止 | 禁止 | 允许 | 禁止自己；保护最后管理员 |
| 授予/撤销角色 | 禁止 | 禁止 | 禁止 | 允许 | 禁止修改自己；保护基础角色和最后管理员 |
| 查看管理审计 | 禁止 | 禁止 | 禁止 | 允许 | 只读 |
| 业务申请正文/附件 | 依既有规则 | 禁止 | 依既有资源规则 | 仍依既有资源规则 | 管理员无通配访问 |
| 业务审批 | 禁止 | 禁止 | 仅当前本人待办 | 仅当前本人待办 | 管理员身份不等于审批人 |

## 12. Session、CSRF 与状态变化

### 12.1 Session 快照

**[新增]** `AuthenticatedUser` 和认证查询增加 `authorizationVersion`。成功登录将数据库状态、角色集合和授权版本同时写入 Session。`AccountStatusFilter` 每个认证请求读取用户状态与授权版本并按以下顺序处理：

1. 数据库异常：503，不销毁 Session；
2. 用户不存在或 `DISABLED`：销毁 Session、清 SecurityContext、401；
3. 账号状态快照不一致：销毁 Session、401；
4. 授权版本不一致：销毁 Session、401；
5. 当前状态为 PENDING：执行既有默认拒绝白名单；
6. 其余继续授权链。

### 12.2 变化规则

| 变化 | 数据变化 | 旧 Session |
| --- | --- | --- |
| PENDING 获批为 ACTIVE | 状态、部门、EMPLOYEE；该命令因角色变化将授权版本递增一次 | 状态或版本不一致，下一请求 401；必须重新登录，不自动升级受限 Session |
| PENDING 申请被拒 | 用户状态不变；申请结束 | Session 保留，可访问身份白名单和重新申请 |
| ACTIVE 普通用户被停用 | 状态变 DISABLED；普通业务角色保留 | 下一请求 401 并销毁 |
| ACTIVE 管理员被停用 | 撤销 SYSTEM_ADMIN、授权版本按命令递增一次、状态变 DISABLED；其他角色保留 | 下一请求 401 并销毁；恢复时不恢复管理员角色 |
| DISABLED 被恢复 | 状态变 ACTIVE；不恢复 SYSTEM_ADMIN | 停用前 Session 已销毁，必须重新登录 |
| 任意角色授予/撤销 | `user_roles` 变化；每个受影响用户在该命令内授权版本统一 `+1` | 下一请求 401；重新登录获得新角色集合 |
| 本人姓名/邮箱修改 | 不改变授权版本 | Session 保留；响应刷新资料 |

不得因 403 管理权限不足销毁有效 Session。不得改变登录时 Session ID/CSRF 轮换、退出清理、Cookie 安全属性或 CSRF 校验。所有写 API 校验 CSRF；GET 等只读 API 不携带 CSRF Token，但仍要求相应 Session 和后端权限。

## 13. 事务、并发与幂等

### 13.1 通用命令模板

每个由已登录管理员发起的管理写命令在一个数据库事务中完成：

1. 从认证上下文取得操作者；通过非锁定读取确定目标资源和需要锁定的角色 key，读取结果只作为定位提示；
2. 按第 13.3 节先锁角色定义行，再按 user ID 升序锁操作者和目标用户；每个管理命令都锁 `SYSTEM_ADMIN` 行，身份批准另锁 `EMPLOYEE`，角色命令另锁目标角色；
3. 在角色和用户锁持有期间重新验证操作者为 ACTIVE SYSTEM_ADMIN，再校验自操作限制；
4. 锁定或认领幂等记录，计算规范化请求 SHA-256；同键异内容返回 `IDEMPOTENCY_CONFLICT`；首次认领时生成 `operation_id`，相同请求重放已保存结果且不写新审计；
5. 按全局顺序锁定部门、membership request、`user_roles`；校验目标状态和最后管理员规则；
6. 使用带原状态条件的 UPDATE/INSERT/DELETE；受影响行数必须符合预期；
7. 同事务追加一条或多条共享 `operation_id` 和幂等记录的 `admin_audit_logs`；事件数量由实际状态和权限变化决定；
8. 保存完整成功响应并完成幂等记录；
9. 提交后才向客户端返回。

operation 使用不超过 32 字符的稳定值，例如 `IDENTITY_APPROVE`、`IDENTITY_REJECT`、`USER_DISABLE`、`USER_RESTORE`、`ROLE_GRANT`、`ROLE_REVOKE`。普通命令继续使用 `idempotency_records`；bootstrap 按第 13.2 节的独立规则执行。

### 13.2 Bootstrap 一次性事务

bootstrap 在一个事务中按以下规则执行：

1. 生成一个 UUID `operation_id`，尝试插入固定主键 `INITIAL_SYSTEM_ADMIN` 且字段完整、`completed_at=NULL` 的 `bootstrap_completion_records` 候选行；该行在提交前不可被视为已完成；
2. 插入成功后按全局资源顺序锁定 `EMPLOYEE`、`SYSTEM_ADMIN` 角色行，按用户 ID 升序锁定目标用户和可选的合成管理员，再锁定目标部门、membership request 和相关 `user_roles`；
3. 重新检查管理员现状、目标状态和部门状态；
4. 完成申请、账号、角色和授权版本变化；同一用户不论本命令改变几个角色，版本只递增一次；任一版本达到上限则整个事务失败；
5. 写入共享该 `operation_id` 的 `BOOTSTRAP_ADMIN`，并在替换合成管理员时写入 `SYNTHETIC_ADMIN_RETIRED`；bootstrap 审计的 `idempotency_record_id=NULL`；
6. 业务变化和所有审计成功写入后，将 marker 的 `completed_at` 更新为数据库 `CURRENT_TIMESTAMP(3)`，并检查更新行数为 1；
7. 提交 marker、业务变化和审计；只有提交成功后 marker 才表示 bootstrap 已完成。

固定主键由数据库唯一约束保证并发时只有一个事务成功。插入后的校验或写入失败会连同 marker 回滚，因此可安全重试；一旦提交，marker 保留且所有后续执行必须失败。bootstrap 不返回普通命令的缓存响应，也不通过伪造用户 `actor_id` 使用 `idempotency_records`。

### 13.3 全局资源锁顺序

管理员命令的幂等记录本身排在用户行之后、部门行之前；bootstrap 的 marker 是不含外键的专用一次性 gate，在全局资源锁序列之前插入。之后各命令按以下共享业务资源类别顺序获取显式行锁，只跳过本命令不涉及的类别，不得调整类别顺序：

1. **角色定义行**：按 `role_key` 字典序升序。每个管理员写命令都锁 `SYSTEM_ADMIN` 以校验并串行化操作者资格；身份批准另锁 `EMPLOYEE`；角色授予/撤销另锁目标角色；bootstrap 锁 `EMPLOYEE` 与 `SYSTEM_ADMIN`，顺序为 `EMPLOYEE` 后 `SYSTEM_ADMIN`。涉及更多角色时仍按同一排序。
2. **用户行**：按 `user_id` 数值升序。一个命令涉及操作者、目标用户和合成管理员时，先去重再排序；同一用户不能因不同语义重复加锁。
3. **管理员幂等记录**：完成上述用户锁后，按操作者、operation、idempotency key 定位并锁定/创建本命令记录；该记录的 actor 外键不会越过角色和用户锁顺序。
4. **部门行**：按 `department_id` 数值升序。
5. **membership request 行**：按 `membership_request_id` 数值升序。若申请 ID 尚未可信，先通过非锁定读取确定候选 ID，再按顺序加锁并复核其 user/type/status/target。
6. **`user_roles` 行**：按 `(user_id, role_id)` 字典序升序。不存在的关系由 INSERT/DELETE 的唯一键和行数检查处理。

有效管理员计数必须在 SYSTEM_ADMIN 角色行锁和相关用户行锁之后执行。等待这些锁后重新验证操作者 ACTIVE 状态及 SYSTEM_ADMIN 关系，避免管理员等待期间已失权仍继续执行。

该规则应用于身份批准/拒绝、用户停用/恢复、角色授予/撤销、本人重新申请和 bootstrap。本人重新申请不是管理员命令，无角色行和管理员幂等记录，按用户 → 部门 → 现有相关 membership request → 新 membership INSERT/审计的顺序处理；目标部门不可用时事务回滚，不留新申请或审计。bootstrap marker gate 无外键，避免在全局资源锁之前触发用户外键锁。拒绝/恢复等没有变更某类资源的命令仍按全局顺序取得其实际需要的锁。命令提交的 INSERT/UPDATE/DELETE 必须置于相应显式锁之后；数据库外键可能取得隐式锁，因此 Mapper 必须避免在获取前置资源锁之前执行会触发外键检查的写操作。

**[当前实现限制]** 当前 Mapper 主要提供查询，缺少覆盖上述次序的管理写入和 `FOR UPDATE` 方法，不能据此声称现有 SQL 已保证该顺序。6A-1B-I 必须新增显式锁定查询和写 Mapper，并用并发真实 MySQL 测试验证；若 MyBatis/数据库外键行为导致无法维持该顺序，应先调整事务 SQL 设计，不能假定不存在死锁。检测到死锁或锁等待失败时回滚并返回受控 409/503，不暴露数据库细节。

### 13.4 一致性不变量

提交后必须始终满足：

- ACTIVE 用户有正式部门和 `EMPLOYEE`；
- 初始部门申请 APPROVED 时，对应用户 ACTIVE 且正式部门等于请求部门；
- PENDING_CONFIRMATION 用户没有正式部门和任何角色；
- 同一用户最多一条 PENDING membership request；
- 有效 SYSTEM_ADMIN 数量至少为 1（bootstrap 前的受控维护窗口除外）；被停用用户不保留 SYSTEM_ADMIN，恢复也不自动获得该角色；
- 每项普通管理命令的独立状态或权限变化恰有一条审计；同一命令的事件共享 `operation_id` 和幂等记录，并与业务变更同提交或同回滚；重新申请则依第 14.2 节使用独立用户 actor 与事务级 UUID；
- bootstrap 完成后恰有一条 `INITIAL_SYSTEM_ADMIN` marker 且 `completed_at` 非空；同一 `operation_id` 关联一条 `BOOTSTRAP_ADMIN`，替换合成管理员时再关联一条 `SYNTHETIC_ADMIN_RETIRED`，复合事件不重复拆记同一子动作；
- 任意角色授予或撤销都使对应用户的授权版本单调增加；同一命令对同一用户无论改变几个角色只递增一次，溢出时拒绝而不回绕。

## 14. 审计日志设计

### 14.1 日志边界

**[决策]** 身份批准/拒绝、重新申请、停用/恢复、角色授予/撤销和 bootstrap 写 `admin_audit_logs`。普通管理命令按每项独立状态或权限变化记录一条事件；bootstrap 是特殊原子初始化命令，允许按目标生命周期写复合事件。业务申请审批继续写 `approval_logs`，两者不得混用。

管理动作值固定为：

- `MEMBERSHIP_APPROVED`
- `DEPARTMENT_ASSIGNED`
- `USER_ACTIVATED`
- `MEMBERSHIP_REJECTED`
- `DEPARTMENT_REAPPLIED`
- `USER_DISABLED`
- `USER_RESTORED`
- `ROLE_GRANTED`
- `ROLE_REVOKED`
- `BOOTSTRAP_ADMIN`
- `SYNTHETIC_ADMIN_RETIRED`

`target_type` 使用 `MEMBERSHIP_REQUEST`、`USER` 或 `USER_ROLE`。角色目标 ID 可用目标用户 ID，角色 key 放在前后摘要。

普通管理命令按原子状态/权限变化记录事件：身份批准写 `MEMBERSHIP_APPROVED`、`DEPARTMENT_ASSIGNED`、`USER_ACTIVATED`、`ROLE_GRANTED` 各一条；身份拒绝写 `MEMBERSHIP_REJECTED`；重新申请写 `DEPARTMENT_REAPPLIED`；普通角色授予/撤销各写一条；停用普通用户写 `USER_DISABLED`，停用 SYSTEM_ADMIN 另写 `ROLE_REVOKED`，两条共享 operation；恢复写 `USER_RESTORED`。每条事件的 before/after 只描述该项变化，并共同覆盖命令的全部业务副作用。

Bootstrap 是唯一允许的生命周期复合事件：`BOOTSTRAP_ADMIN` 的 before/after 必须完整列出初始 membership 批准、正式部门赋值、账号激活、`EMPLOYEE` 与 `SYSTEM_ADMIN` 授予及授权版本变化；若替换 V1 合成管理员，另写 `SYNTHETIC_ADMIN_RETIRED`，完整列出该账号的 SYSTEM_ADMIN 撤销、授权版本变化和停用。不得为相同 bootstrap 子动作再额外写重复的 membership、role 或 user 状态事件；两个复合事件分别对应新管理员和被退休合成账号，使用同一 `operation_id`。

### 14.2 内容和不可变性

普通管理员动作 `actor_kind=USER, actor_id=<session user>`；重新申请动作也为 `actor_kind=USER, actor_id=<当前 PENDING 用户>`；bootstrap 为 `actor_kind=BOOTSTRAP, actor_id=NULL, actor_label=<受控 OS/CI 部署主体>`。`before_summary/after_summary` 只保存必要的状态、部门 ID、角色 key、membership ID 和授权版本。原因按 API 要求保存，request key 仅用于诊断。

每个命令生成一个稳定 `operation_id`。普通管理命令的全部审计关联同一个真实 `idempotency_record_id`；相同幂等请求重放已保存响应，不再次写审计。重新申请没有客户端幂等键，也不复用管理命令幂等记录，其服务端 UUID `operation_id` 与成功创建的 membership 和单条审计同事务持久化，`idempotency_record_id=NULL`；若失败则三者均不留存。bootstrap 的多条审计共享 marker 的 `operation_id`，`idempotency_record_id=NULL`；marker 唯一约束阻止提交后的重试和并发执行产生重复审计。V1 的该字段允许 NULL，V8 不改它；其 FK 仍约束普通命令的非 NULL 引用。所有审计与对应账号、角色、申请、版本和 marker 变化在同一事务提交或回滚。

应用只提供 INSERT 和分页查询，不提供 UPDATE/DELETE Mapper 或 API。数据库运维保留策略不属于 6A-1B，但不得在课程验收前清除审计。

## 15. 测试矩阵

6A-1B-I 必须在单元/切片测试、隔离真实 MySQL 和真实浏览器三个层次验证。报告分别记录 Discovered、Executed、Passed、Failed、Errors、Skipped；未执行真实 MySQL 或 E2E 不得标完整 PASS。

| 类别 | 必测场景 | 关键断言 |
| --- | --- | --- |
| 管理鉴权 | 未登录、普通 ACTIVE、PENDING 访问每类 admin API | 401/403；无数据变化；前端隐藏不能替代后端 |
| 数据隔离 | SYSTEM_ADMIN 查看管理身份数据后访问无关业务正文/附件 | 仍按既有规则拒绝 |
| 批准 | 正常批准注册申请 | 用户、部门、EMPLOYEE、申请、四项独立审计、幂等结果原子提交 |
| 拒绝 | 必填原因；拒绝后本人查看结果 | 用户保持 PENDING；历史保留；Session 保留 |
| 重新申请 | 拒绝后换活动部门；存在 PENDING；非 PENDING 用户；目标部门停用竞态 | 成功时服务端 UUID、membership 和 USER actor 的 `DEPARTMENT_REAPPLIED` 同事务；重复为 409 并含最近申请摘要；失败零写入/审计 |
| 失效部门 | 列表后部门被停用，再批准 | 409；所有写入回滚 |
| 用户状态竞态 | 批准前用户状态或正式部门被改变 | 409；不覆盖新值 |
| 并发审核 | 两管理员同意/同拒/一同意一拒 | 只有一个成功结果；成功动作的每项独立变化恰一条审计；无重复角色 |
| 幂等 | 同键同内容重放；同键异内容；新键重做已处理申请 | 原响应；409；409 |
| 角色授予 | 三类业务角色、SYSTEM_ADMIN、单命令内部多角色 bootstrap | 关系、grantor、审计正确；每个受影响用户每命令版本只增 1 |
| 角色重复 | 并发授予同一角色 | 只有一次授权；另一请求受控冲突 |
| 角色撤销 | 正常撤销、未持有、撤销 EMPLOYEE | 成功或稳定 409；历史由审计保留 |
| 自操作 | 管理员授予/撤销自己任一角色、停用自己、审核自己 | 403；零写入 |
| 管理员停用/恢复 | 停用持有 SYSTEM_ADMIN 的用户；恢复该用户 | 停用原子撤权、版本 +1、状态 DISABLED、两条同 operation 审计；业务角色保留；恢复不恢复 SYSTEM_ADMIN |
| 最后管理员 | 并发撤销/停用仅存管理员；两个管理员交叉停用；等待锁后操作者已失权 | 至少保留一名有效管理员；已失权操作者不能继续提交 |
| Session 角色变更 | 登录后授予或撤销角色 | 旧 Session 下一请求 401；重新登录获得新集合 |
| Session 状态变化 | PENDING 批准、ACTIVE 停用、恢复 | 旧 Session 不自动升级或复活 |
| 数据库故障 | 状态检查、列表、写命令中断 | 受控 503；未误删可恢复 Session；事务回滚 |
| 严格 DTO | 注册/PATCH/重申请/审核/角色命令注入状态、角色、actor | 422；不能自我提权 |
| 授权版本边界 | 普通授予/撤销、管理员停用、bootstrap 多角色、BIGINT 上限 | 每个受影响用户每命令只增 1；溢出时全部回滚 |
| 审计 | 普通身份批准各独立变化、管理员停用、bootstrap 复合事件、多次重放、失败动作 | 普通命令按独立变化各记一条；停用管理员两条；bootstrap 生命周期复合事件不重复拆记；共享 operation；重放不重复；失败不留伪成功日志 |
| bootstrap | 两进程并发、事务中途失败后重试、提交后重试、只有合成管理员、已有可信管理员 | 并发仅一成功；回滚后可重试；提交后固定失败；marker、状态、角色、版本和审计原子提交；外部主体边界明确 |
| Migration | V1–V8 空库；V1–V7 既有库升级；现有审计行；bootstrap marker 唯一约束 | 均成功，默认版本 0，历史行满足新 CHECK，并发 marker 只有一次插入成功 |
| 审计 FK 与 NULL | 隔离真实 MySQL 插入 `idempotency_record_id=NULL` 的 bootstrap/reapply 审计；普通管理员命令关联真实幂等记录；非法非 NULL FK | NULL 可保存；有效普通 FK 可保存；无效非 NULL FK 被拒；V8 不修改该字段或外键 |
| Marker 时间 | bootstrap 事务成功、最终更新时间前强制失败、提交后重试 | 成功 marker 的 `completed_at` 为数据库时间且非空；失败事务 marker 不存在；提交后因唯一 marker 失败 |
| 全局锁顺序 | 身份审核、角色命令、停用、本人重申请和 bootstrap 并发交错 | 锁顺序遵守 role key、user ID、department ID、request ID、user_roles 复合键顺序；无死锁残留、重复审计或部分提交 |
| 前端 | 列表、详情、确认框、409 刷新、路由守卫、审计页 | 使用真实 API，无 Mock 代替验收 |
| 6A-1A 回归 | 注册、受限登录、资料 GET/PATCH、未知字段、状态失效 | 既有契约不退化 |
| 业务回归 | ACTIVE 登录、采购、自定义申请、待办、通过/驳回、附件授权 | SYSTEM_ADMIN 改动不扩大或破坏业务权限 |
| 安全回归 | 所有写 API 缺失/错误 CSRF；GET 管理查询不带 CSRF；Session fixation、Cookie、退出、错误脱敏 | 写请求拒绝；有效管理员 GET 正常；既有安全机制不削弱 |

真实 MySQL 必须使用已确认隔离的测试库；若无法确认隔离则停止并标记 BLOCKED。E2E 使用临时环境，不操作用户现有容器、网络、volume 或数据库。

## 16. 回滚策略、风险和限制

### 16.1 实现回滚

- 发布前备份数据库并记录 V7/V8 校验和；V1–V7 不变。
- 应用回滚必须与 schema 兼容：V8 的用户版本列有默认值，审计 `actor_id` 放宽且新增字段允许旧行兼容；旧应用可忽略 bootstrap marker 表，但回滚期间不得再次执行 bootstrap。
- 不建议直接逆向删除 `authorization_version`、`operation_id`、外部操作者字段或 `bootstrap_completion_records`；需要回退时先禁用管理写接口和 bootstrap、回滚应用、保留 V8 数据，再以经过审查的新 Migration 前向修复。
- 角色或账号误操作通过新的反向管理命令恢复，不能删除或修改原审计日志。恢复账号不会恢复停用时撤销的 SYSTEM_ADMIN，必须由其他管理员重新授予。
- bootstrap 中任何一步失败由事务整体回滚，包括未提交 marker；不留下半激活账号或已停用但未替换的合成管理员。已提交 marker 不得为“重试”而删除，否则会破坏一次性保证。
- marker 的 `completed_at` 允许 NULL 只服务于事务内候选状态；回滚后该行不存在，成功提交前必须以数据库时间更新。回滚或运维检查发现已提交 NULL marker 时不得视为成功完成，必须停止 bootstrap 并人工核验，不能自动删除或重跑。

### 16.2 风险与取舍

1. **[风险]** 角色变化采用强制重新登录，安全性和一致性优先于无感刷新；用户体验上会看到一次 401 提示。
2. **[风险]** `admin_audit_logs` 是应用级追加写，不是防数据库超级用户篡改的密码学不可否认日志；课程范围内接受，生产可另接外部审计存储。
3. **[风险]** V1 合成管理员存在于所有基线数据库。部署必须在开放流量前运行可信 bootstrap 或明确限定为课程演示环境。
4. **[取舍]** 初次身份与部门批准合并，牺牲了两个独立审批步骤，但符合当前 ACTIVE 数据约束并显著降低不一致风险。
5. **[取舍]** 角色申请 `ROLE_GRANT` 的自助页面本阶段不实现；角色由管理员直接授予。现有枚举保留给后续，不阻碍本阶段。
6. **[限制]** 恢复用户时不提供部门修复；若历史数据不满足活动部门和基础角色条件，必须在后续组织管理阶段解决，不能由恢复接口暗中修复。
7. **[限制]** 6A-1B 不建立审批岗位，因此授予业务角色不保证用户能收到待办；页面必须明确提示。
8. **[风险]** bootstrap marker 保证数据库内只完成一次，但 `actor_label` 的真实性依赖受控主机或 CI/CD 的身份管理；应用审计不能替代 OS/CI 访问日志。
9. **[取舍]** 停用管理员会永久撤销其 SYSTEM_ADMIN 当前关系；恢复后需要另一管理员重新授予，增加一次管理操作，以避免账号恢复时权限静默复活。
10. **[风险]** 全局锁顺序是 6A-1B-I 的实现约束，当前 Mapper 尚未提供全部显式锁查询；外键或索引访问仍可能引入数据库隐式锁，必须用隔离 MySQL 并发测试验证，不能仅凭代码顺序宣称无死锁。
11. **[取舍]** bootstrap marker 的 `target_user_id` 不设外键，以免 gate 插入在角色锁之前隐式锁用户；目标一致性由同事务显式用户锁、状态校验和审计承担。

### 16.3 已回答的设计审查问题

| 问题 | 结论 |
| --- | --- |
| 当前数据库是否足够 | 审核和普通命令幂等基本足够；角色 Session 失效、bootstrap 一次性约束、外部操作者及多事件关联不足 |
| 是否需要 Migration | 需要最小 V8：授权版本、审计操作者/operation 字段和 bootstrap 完成 marker |
| 身份和部门申请是否会不一致 | 有风险；用初次批准原子命令、行锁和不变量消除 |
| 管理员如何初始化 | 默认关闭的一次性部署命令；数据库 marker 保证只完成一次；无公开 API/后门；替换合成管理员并审计 |
| 如何保护最后管理员 | SYSTEM_ADMIN 角色行锁串行化，再事务内计数并拒绝归零 |
| 如何避免自改角色 | 后端比较 actor/target，任何角色自操作均 403 |
| 如何防止并发重复 | 普通管理命令使用幂等唯一键；重新申请使用用户锁和待处理唯一约束；所有业务资源遵循全局锁顺序、状态条件更新和 user_roles 主键 |
| 如何追溯审核 | membership 审核字段 + 同事务追加 admin audit；撤权靠 audit 保留历史 |
| 是否复用审批日志 | 不复用；审批日志与管理审计语义不同 |
| 前端隐藏是否足够 | 不足；SecurityConfig 和服务层都必须校验 |
| 页面是否拆分 | 拆分身份审核、用户/角色和审计模块，并相互链接 |
| 如何保护 6A-1A | 专项回归注册、受限 Session、资料、状态变化，并回归业务主链和安全机制 |

## 17. 实施顺序与验收标准

### 17.1 实施顺序

1. 再次核对 Git 和用户资产，只暂存明确的 6A-1B 文件；
2. 编写并验证 V8 升级设计和 Migration 测试，包括授权版本、审计 operation、V1 审计幂等外键/NULL 兼容、bootstrap 外部操作者、唯一 marker 和 `completed_at` 最终更新时间；
3. 扩展用户授权版本、Session 快照和 AccountStatusFilter；
4. 建立管理 DTO、只读查询、SecurityConfig 的 `/api/admin/**` 后端授权；
5. 先实现按 role key、user ID、department ID、membership ID 和 user_roles 复合键排序的显式锁 Mapper，再实现身份批准/拒绝、重新申请及各自的审计/幂等规则；
6. 实现用户停用/恢复：停用管理员时原子撤销 SYSTEM_ADMIN、版本递增、双事件审计，并保留最后管理员保护；
7. 实现角色授予/撤销及“每个受影响用户每命令一次”的授权版本递增；
8. 实现只读审计查询和由持久化 marker 保护的一次性 bootstrap 命令；
9. 实现分离的管理前端页面、路由和待确认资料页扩展；
10. 执行单元/集成、隔离 MySQL、浏览器 E2E 和 6A-1A/业务/安全回归；
11. 生成实施与验收报告，不自动进入 6A-1C，不自动 commit/push。

### 17.2 验收标准

6A-1B-I 只有同时满足以下条件才能判为 PASS：

- 所有 API、状态、权限、错误码和严格 DTO 与本文一致；
- 初始批准原子完成账号激活、正式部门、EMPLOYEE、申请和四项独立审计；
- 拒绝历史保留且用户能按规则重新申请；重新申请使用 PENDING 用户 actor、服务端 operation UUID 和 NULL 幂等关联，重复请求稳定返回最近申请摘要；
- 普通用户、待确认用户和客户端字段均不能提权；
- 管理员不能修改自己的角色或状态，任何并发路径都不能移除最后一个有效管理员；停用管理员会原子撤销 SYSTEM_ADMIN，恢复不自动恢复该角色；
- 角色变化和账号状态变化后的旧 Session 按本文失效，获批的受限 Session 不自动升级；
- SYSTEM_ADMIN 未获得无关业务正文、附件或审批权限；
- 普通管理命令按每项独立状态或权限变化记录审计；bootstrap 仅使用 `BOOTSTRAP_ADMIN` 和可选 `SYNTHETIC_ADMIN_RETIRED` 生命周期复合事件，before/after 完整且不重复拆记；
- 同一命令的多条事件共享 operation，普通幂等重放和 bootstrap 再执行均不重复审计；
- bootstrap marker、账号、申请、角色、授权版本和全部审计原子提交，并发只能一个成功，失败回滚后可安全重试，成功后再次执行固定失败；成功 marker 的 `completed_at` 必须在事务末尾取数据库时间且非空；
- 真实 MySQL 证明 bootstrap/reapply 审计可使用 NULL `idempotency_record_id`，普通管理员审计继续关联有效幂等记录，非法非 NULL 外键被拒绝；
- 全部并发写命令遵守统一资源锁顺序，等待锁后重验管理员资格；当前 Mapper 限制必须在实施中补齐并以交错并发测试验证；
- 任意角色授予或撤销都递增授权版本；同一命令对同一用户只递增一次，溢出时事务整体拒绝；
- 所有写 API 通过 CSRF，GET 管理查询不以 CSRF Token 为条件但仍要求有效管理员 Session；
- V1–V8 空库和 V1–V7 升级均在隔离真实 MySQL 通过；
- 6A-1A、原有 ACTIVE 登录和审批主链回归通过；
- 真实 MySQL 与浏览器 E2E 有实际零失败证据，测试计数如实报告；
- 未操作用户已有数据库、Docker 资产或未跟踪文件，未自动提交或推送。

## 18. 设计批准门

当前建议状态为 `READY_FOR_REVIEW`。用户明确回复批准本文后，才可进入 6A-1B-I。任何影响状态机、API、V8、bootstrap、Session 失效或权限矩阵的修改都必须先更新本文并重新取得批准。
