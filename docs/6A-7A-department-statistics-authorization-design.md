# 6A-7A：部门负责人授权统计设计冻结与实施前审查

审查日期：2026-12-17  
项目目录：`D:\Desktop\study\bs`  
阶段性质：实施前只读审查与设计冻结  
最终状态：`READY_FOR_IMPLEMENTATION`

## 1. 结论

本阶段推荐采用“现有 `DEPARTMENT_MANAGER` 显式角色 + 用户当前正式部门”的最小授权模型：

- `user_roles` 中有效的 `DEPARTMENT_MANAGER` 授予记录是部门统计权限依据；
- `users.department_id` 决定唯一可查询部门；
- `approval_positions`、`position_assignments`、当前待办和历史审批记录均不参与统计授权；
- 查询接口不接受可扩大范围的部门 ID；
- 用户、角色、部门状态必须在每次请求中由服务端重新核对；
- 角色授予、撤销复用现有管理员接口、幂等记录、`admin_audit_logs` 和 `authorization_version`；
- 只统计 `applications.department_id` 已冻结的申请发生部门，不按申请人当前部门回推历史申请；
- 不新增数据库表，不修改 V1–V8，不启用或执行 V9。

该方案把审批职责与统计读取权分开：一个用户只有审批岗位而没有 `DEPARTMENT_MANAGER` 角色时不能查看部门统计；只有角色但没有当前待办时仍可查看本人正式部门的聚合统计。任务书把部门负责人定义为可查询本部门审批情况的角色，当前系统又已经具备可审计的角色授予和单一正式部门，因此无需为课程最低要求新增一套授权表。

独立授权记录仍是未来支持一人管理多个部门、跨部门授权或独立有效期时的合理方案，但这些能力不是任务书基础要求。当前采用该方案会引入新 Migration、改变课程数据库终点，并与延期的 V9 版本序列产生治理问题，投入与课程收益不匹配。

## 2. 审查依据与执行边界

### 2.1 依据

| 依据 | 位置 | 用途 |
|---|---|---|
| 原始课程任务书 | `docs/3240105697-李京蔓-中期设计文档-新版PDF/assignment(2026).pdf` | 确认硬性指标、部门范围、安全要求和图表要求 |
| 新版中期设计文档 | `docs/3240105697-李京蔓-中期设计文档-新版PDF/06-企业审批系统中期设计文档-完整版.pdf` | 核对“授权部门统计”和审批职责分离的设计意图 |
| 6A-7 审查 | `docs/6A-7-coursework-requirements-and-delivery-audit.md` | 确认该项为 P0 缺口及现有交付限制 |
| 6A-2J 报告 | `docs/6A-2J-personal-and-department-statistics-implementation.md` | 核对此前未开放部门统计的原因 |
| 当前实现 | `code/backend`、`code/frontend`、V1–V8 Migration | 核对角色、岗位、部门、统计、审计及会话失效机制 |

### 2.2 本阶段未执行事项

本阶段没有修改生产代码、测试、Migration、部署配置或已有文档；没有运行 Maven、前端构建、数据库、Flyway、Docker、WSL、应用或浏览器；没有安装环境；没有执行数据库读写；没有启用 V9；没有暂存、提交或推送。

## 3. 任务书原始要求

任务书“用户部门与权限”部分规定：

> 部门负责人处理本部门分配给自己的审批任务，并查询本部门审批情况；只能处理当前节点的本人待办，不能因部门负责人身份跨部门查看全部数据。

任务书“查询统计与基础通知”部分规定：

> 提供个人申请和待办统计；负责人可按权限查看本部门各类申请数量、状态分布和审批通过金额。统计口径应明确，例如按提交时间统计已通过申请金额，不把草稿和驳回金额计入已通过金额。至少提供一种图表或直观的统计展示。

由原文能够确定：

1. 授权主体是部门负责人，而不是任意审批人、普通员工或系统管理员。
2. 基础数据范围是“本部门”，原文没有要求下级部门汇总、跨部门授权或任意部门选择。
3. 必做指标是各类申请数量、状态分布和审批通过金额。
4. 已通过金额使用提交时间口径，不能包含草稿或驳回金额。
5. 至少需要一种图表或直观展示。
6. 统计权限不能扩大审批权限；审批操作仍限当前节点的本人待办。

任务书没有规定：

- 一人同时负责多个部门；
- 下级部门递归汇总；
- 跨部门临时授权；
- 独立授权有效期；
- “审批通过金额”是否只指报销实付，还是包括采购/差旅预算和自定义申请金额。

本设计对最后一项沿用现有管理员统计定义：使用 `applications.total_amount_minor`，按业务类型共同求和，并在页面明确标注为“已通过申请记录金额”。这能与当前代码保持一致，但它不等同于财务实际支出；如教师要求“仅报销实付”，应在实施前调整 DTO 标签和聚合条件，不应静默改变含义。

## 4. 现有组织、权限与统计模型

### 4.1 用户、部门和角色

V1–V8 当前提供：

- `users.department_id`：用户唯一正式部门；ACTIVE 用户必须有部门。
- `departments.parent_id`：可表达层级，但课程统计未定义递归范围。
- `departments.status`：`ACTIVE` / `DISABLED`。
- `roles` / `user_roles`：显式角色授予关系；`user_roles` 记录 `granted_by` 和 `granted_at`。
- `DEPARTMENT_MANAGER`：V1 已初始化的系统角色，任务书也明确赋予该角色本部门查询职责。
- `users.authorization_version`：V8 增加；角色授予/撤销会递增版本。
- `AccountStatusFilter`：每个认证请求重新读取用户记录；账号停用、状态变化或授权版本不一致时使 Session 失效。
- `admin_audit_logs`：现有角色授予/撤销记录操作者、目标、前后状态、原因、请求键和幂等记录。

管理员现有接口已经覆盖统计授权所需的管理动作：

- `GET /api/admin/users?roleKey=DEPARTMENT_MANAGER`：列出持有该角色的用户，可同时按部门筛选；
- `POST /api/admin/users/{userId}/role-grants`：显式授予角色；
- `POST /api/admin/users/{userId}/role-revocations`：显式撤销角色；
- `GET /api/admin/audit-logs`：查询授予、撤销审计。

这些写接口位于 `/api/admin/**`，由 `SYSTEM_ADMIN` 服务端权限、CSRF、幂等键、事务锁和管理审计共同保护。前端 `AdminUsersView.vue` 已支持角色和部门筛选，`AdminUserDetailView.vue` 已支持带原因的角色授予与撤销。

### 4.2 审批岗位

`approval_positions` 包含部门、`duty_key`、状态和有效期；`position_assignments` 包含任职用户、`PRIMARY/BACKUP` 和任期。`ApproverCandidateMapper` 与审批人解析器根据这些关系为新提交的流程解析具体审批人。

该模型存在以下限制，不能直接承担部门统计授权：

1. 岗位表示流程处理职责，不表示持续读取全部门聚合数据的权限。
2. `PRIMARY/BACKUP` 用于审批候选语义；把 BACKUP 解释为统计负责人会改变其现有含义。
3. 任职表没有直接记录统计授权授予人、撤销人和撤销原因。
4. 用户可以被指派到与正式部门不同的审批岗位；若据此授权统计，会形成跨部门读取。
5. 当前没有面向管理员的审批岗位完整管理页面和统计授权契约。

因此，推荐方案不读取 `approval_positions` 或 `position_assignments` 来判定统计权限。持有岗位但没有 `DEPARTMENT_MANAGER` 角色的用户只处理被分配的待办，不能查看部门统计。

### 4.3 `user_job_assignments` 与组织版本

当前普通课程 V1–V8 没有 `user_job_assignments` 表，也没有 `users.organization_version` 或 `departments.row_version`。这些对象只出现在延期的 `V9__add_organization_management.sql` 设想中；默认 Maven 构建明确排除该文件，普通课程 Flyway target 为 8。

本设计不能依赖这些未启用对象，也不会借部门统计功能恢复 V9。

### 4.4 申请部门归属

`applications` 自 V1 起保存非空 `department_id`。采购、差旅、报销和自定义申请创建时，服务端从认证用户取得当前正式部门并写入该字段；复制重提也按新申请人当时的正式部门创建新记录。未发现用户调动后批量回写历史申请 `department_id` 的路径。

因此，`applications.department_id` 表示申请创建时的业务部门快照。部门名称可能后续修改，但申请与部门 ID 的关系保持稳定。部门统计应使用该字段，而不是通过 `applications.applicant_id -> users.department_id` 读取申请人当前部门。

### 4.5 现有统计接口

| 接口 | 当前范围 | 权限 | 主要口径 |
|---|---|---|---|
| `GET /api/statistics/me` | 当前用户的申请、有效待办和实际已办 | 已认证用户；身份来自 `CurrentUser` | 个人申请按 applicant；待办/已办按任务实际关系 |
| `GET /api/admin/statistics` | 全局申请、任务、部门及月趋势 | 服务端重新验证 ACTIVE `SYSTEM_ADMIN` | 时间范围按 `submitted_at`；部门按 `applications.department_id`；金额为整数分 |

管理员统计已具备业务类型、状态、部门、已通过金额和月趋势查询。部门负责人统计应提取并复用同一组时间校验、状态枚举、补零、金额和趋势聚合逻辑，只替换服务端强制的数据范围。前端不能下载全局结果后自行过滤。

## 5. 授权方案比较

### 5.1 方案 A：审批岗位关系作为授权依据

候选规则：用户必须拥有当前部门 `DEPARTMENT_MANAGER` 的有效 `approval_positions` / `position_assignments` 关系，才允许查看统计。

| 评价项 | 结果 |
|---|---|
| 授权来源 | 表面明确，但来源仍是审批职责；统计权随审批任职自动产生 |
| 撤销 | 可通过结束任期或停用岗位撤销 |
| 状态/有效期 | 岗位、任职、用户、部门均有状态或时间字段 |
| 多负责人 | PRIMARY 每岗位同一时刻至多一人；BACKUP 不应自动获得统计权 |
| 审计 | 有任期历史，但缺少统计授权专用授予人、撤销人和原因；需补管理审计 |
| 跨部门风险 | 岗位所属部门可能不同于用户正式部门，容易扩大数据范围 |
| 兼容性 | 会把工作流审批人解析与长期统计权限耦合 |
| Migration | 不需要新表 |

裁决：不采用。它违反“审批职责不自动产生统计读取权”的边界，也无法自然解释 BACKUP、多负责人和跨部门任职。

### 5.2 方案 B：独立部门统计授权记录

候选实体 `department_statistics_authorizations`：

| 字段 | 建议语义 |
|---|---|
| `id` | 主键 |
| `user_id` | 被授权用户 |
| `department_id` | 被授权部门 |
| `status` | `ACTIVE` / `REVOKED` |
| `granted_by`, `granted_at` | 授权人及时间 |
| `revoked_by`, `revoked_at` | 撤销人及时间 |
| `reason` | 授权/撤销原因，或由管理审计保存 |
| `row_version` | 并发更新控制（如采用更新式生命周期） |

应建立用户、部门外键，`(user_id, department_id)` 唯一约束或有效记录唯一约束，以及按用户/状态查询的索引。管理写操作仍需幂等记录和 `admin_audit_logs`。

| 评价项 | 结果 |
|---|---|
| 授权来源 | 最清楚，可与审批岗位、角色完全分离 |
| 撤销和审计 | 可表达独立生命周期并保留授权历史 |
| 多部门/跨部门 | 可自然支持，但超出当前任务书基础范围 |
| 多负责人 | 可自然支持 |
| 状态变化 | 仍需联查用户/部门状态并递增 `authorization_version` |
| 维护成本 | 需要新表、管理 API、页面、Migration 和更多并发测试 |
| 课程价值 | 对未来复杂授权有价值；对“负责人看本人单一正式部门”投入偏高 |

裁决：当前不采用。若教师以后明确要求一人管理多个部门、跨部门临时授权或独立有效期，再升级到该方案。

### 5.3 方案 C：显式部门负责人角色 + 当前正式部门

授权条件同时满足：

1. 用户为 `ACTIVE`；
2. 用户当前拥有状态为 `ACTIVE` 的 `DEPARTMENT_MANAGER` 角色；
3. `users.department_id` 非空；
4. 对应部门为 `ACTIVE`；
5. 查询范围固定为该 `department_id`。

| 评价项 | 结果 |
|---|---|
| 授权来源 | 管理员显式角色授予；任务书明确该角色具有本部门查询职责 |
| 与审批职责隔离 | 不读取岗位、任务或审批历史，二者独立 |
| 数据范围 | 单一正式部门，由服务端读取；不接受客户端部门选择 |
| 撤销 | 复用现有角色撤销；递增 `authorization_version` |
| 审计 | 复用 `admin_audit_logs`，记录操作者、原因、请求键和前后状态 |
| 幂等/并发 | 复用现有角色变更幂等和用户/角色锁 |
| 多负责人 | 多个同部门用户可同时持有该角色 |
| Migration | 不需要；保持 V1–V8 |
| 局限 | 不支持一人查看多个部门或跨部门临时授权；这些能力不在基础任务书中 |

裁决：采用方案 C。这里的 `DEPARTMENT_MANAGER` 是管理员显式授予的高权限角色，不是普通业务角色，也不是审批岗位的别名。角色授予统计读取权；审批岗位只决定流程节点的具体处理人。

## 6. 冻结的授权和生命周期规则

### 6.1 数据范围

- 每名负责人只查看 `users.department_id` 指向的一个正式部门。
- 不包含子部门；`departments.parent_id` 不参与统计范围展开。
- 不支持跨部门授权，也不接受客户端传入的部门 ID。
- 多名负责人可以同时查看同一部门统计；授权记录彼此独立。
- `SYSTEM_ADMIN` 不自动获得部门负责人接口权限。管理员继续使用全局统计接口；如管理员同时被显式授予 `DEPARTMENT_MANAGER`，其部门接口仍只返回本人正式部门。
- 当前审批人、曾经的审批人、附件参与者和申请详情查看权均不产生统计权限。

### 6.2 授予和撤销

- 授予：管理员通过现有角色授予接口给 ACTIVE、已有正式部门的用户授予 `DEPARTMENT_MANAGER`。
- 撤销：管理员通过现有角色撤销接口移除该角色。
- 重复授予/撤销：相同幂等键重放已有结果；不同请求重复改变同一状态按现有稳定冲突处理，不能产生重复角色或重复审计成功事件。
- 授予和撤销均必须提供原因，由 `SYSTEM_ADMIN`、CSRF、幂等和管理审计保护。
- 撤销角色会递增目标用户 `authorization_version`。`AccountStatusFilter` 在下一请求发现旧 Session 版本不一致并使其失效；部门统计服务本身也必须重新读取当前角色，不能只信任 Session 中的 `roleKeys`。

### 6.3 用户调动

当前生产代码没有面向 ACTIVE 用户的正式部门调动命令；初次身份审核只完成首次部门归属。

若后续增加调动能力，必须采用以下冻结语义：

1. 在同一事务中锁定用户、角色和目标部门。
2. 修改部门前撤销 `DEPARTMENT_MANAGER`，不把原部门统计权自动迁移到新部门。
3. 递增 `authorization_version` 并写入部门变更、角色撤销审计。
4. 管理员确认用户确为新部门负责人后，另行显式授予角色。
5. 历史申请仍按原 `applications.department_id` 统计，不随用户移动。

这一规则避免“调部门即自动成为新部门负责人”。本阶段实施不需要新增调动功能。

### 6.4 用户和部门状态

- 用户变为 `DISABLED`：`AccountStatusFilter` 和统计服务都拒绝访问。
- 用户恢复为 `ACTIVE`：若角色仍存在，则恢复后可重新登录并访问；是否同时撤销高权限角色属于账号停用管理策略，不由统计接口隐式改变。
- 部门变为 `DISABLED`：统计服务拒绝访问。当前部门管理已经禁止停用仍有用户或有效审批职责的部门，因此正常管理路径下负责人不会留在已停用部门。
- 角色本身变为非 ACTIVE：统计服务拒绝访问。
- 岗位停用或任期结束：不改变统计权限；仅影响后续审批人解析。

### 6.5 并发撤销边界

统计查询的授权线性化点是服务端读取用户、角色和部门有效状态的时刻：

- 撤销事务提交后开始的请求必须拒绝；
- 已完成授权检查、正在执行聚合的在途只读请求可以完成；
- 不为中断单个在途查询引入分布式令牌、缓存失效或额外锁框架；
- 后续请求由数据库角色复核和 `authorization_version` 双重阻断。

这是常规事务边界。验收并发测试应控制撤销提交时序，证明撤销提交后的新请求不能成功。

## 7. 冻结的统计口径

### 7.1 统一范围

所有部门指标采用同一基础谓词：

```text
applications.department_id = 服务端授权部门
AND applications.submitted_at IS NOT NULL
AND submitted_at >= 开始日期 00:00:00（如指定）
AND submitted_at < 结束日期次日 00:00:00（如指定）
```

业务时区固定为 `Asia/Shanghai`。开始日期包含，结束日期包含整日；实现时转换为左闭右开的时间区间。`from` 和 `to` 必须同时提供，顺序有效，跨度不超过 24 个月。未指定时间范围时，指标卡和分布统计全部已提交历史；月趋势默认最近 12 个自然月。

### 7.2 指标

| 指标 | 数据来源与算法 | 草稿/撤回/删除边界 |
|---|---|---|
| 申请总量 | 满足统一范围的 `applications` 行数 | 草稿因 `submitted_at IS NULL` 排除；撤回包含在总量；只能物理删除草稿，已删除草稿不存在于范围中 |
| 按类型数量 | `PROCUREMENT`、`TRAVEL`、`REIMBURSEMENT`、`CUSTOM` 分组并补零 | 各类型之和必须等于总量 |
| 状态分布 | `IN_APPROVAL`、`APPROVED`、`REJECTED`、`WITHDRAWN` 分组并补零 | 不返回伪造的 DRAFT 数；状态之和必须等于总量 |
| 已通过金额 | `SUM(CASE WHEN status='APPROVED' THEN COALESCE(total_amount_minor,0) ELSE 0 END)` | 草稿、审批中、驳回、撤回均不计入 |
| 月趋势 | 按 `submitted_at` 的 `YYYY-MM` 分组，按业务类型计数并补齐空月 | 不使用创建时间，不把草稿创建时间当提交时间 |

金额使用数据库 BIGINT 整数分聚合，响应继续使用十进制字符串，前端以 `BigInt` 格式化，避免 JavaScript `number` 精度丢失。当前 `total_amount_minor` 的业务含义分别可能是采购预算、差旅预算、报销合计或自定义申请金额，因此页面标题必须使用“已通过申请记录金额”，不能称为“实际支出”。

### 7.3 部门历史归属

部门归属依据为 `applications.department_id`。该字段在申请创建时由服务端写入并持续保留，可以支持申请发生时的部门统计。用户调动只影响以后创建的新申请；不回写历史申请。

部门名称使用部门表当前名称。若需要历史部门名称快照，现有模型不支持；任务书也未要求，因此本阶段只在统计范围说明中标注“部门 ID 为申请创建时归属，名称为当前部门名称”。

### 7.4 与管理员统计的一致性

实施时应提取一个共享的部门聚合查询组件，由管理员统计和部门负责人统计共同调用：

- 管理员调用时可返回全部部门；
- 负责人调用时强制传入服务端解析的一个部门；
- 两者共享类型、状态、时间、金额、补零和月趋势算法；
- SQL 从 `applications` 聚合，不连接一对多任务或附件表，避免重复计数。

当前管理员统计在无日期过滤时的部门列表会包含草稿，而日期过滤时因 `submitted_at` 条件自然排除草稿。实施部门统计时应把管理员“部门统计”子结果一并统一为上述正式提交口径，并更新 scope 描述及回归测试；管理员全局申请概览是否继续展示草稿可以保持现状，两者应在页面上区分。

## 8. 接口设计

### 8.1 部门统计查询

```http
GET /api/statistics/department?from=2026-01-01&to=2026-12-31
```

规则：

- 身份只来自 `CurrentUser`；Controller 不接受 user ID。
- `departmentId` 不是合法查询参数。若请求显式携带该参数，返回 `400 INVALID_QUERY`，避免产生“参数被忽略但可能有效”的歧义。
- Security 层要求已认证并具备 Session 中的 `DEPARTMENT_MANAGER` 权限；Service 再从数据库核对用户、角色和部门有效状态，并解析唯一部门 ID。
- 未授权统一返回 `403`，错误信息只说明缺少部门统计权限，不返回目标部门是否存在、部门名称或指标。
- 空部门数据返回稳定零值、四类业务类型、四种正式状态和空月补零，不返回 `404`。

建议响应：

```json
{
  "scope": {
    "departmentId": 1,
    "departmentCode": "R_AND_D",
    "departmentName": "研发部",
    "from": "2026-01-01",
    "to": "2026-12-31",
    "trendFrom": "2026-01-01",
    "trendTo": "2026-12-31",
    "dateField": "submitted_at",
    "departmentBasis": "applications.department_id",
    "draftsIncluded": false,
    "childDepartmentsIncluded": false
  },
  "applications": {
    "total": 12,
    "inApproval": 3,
    "approved": 6,
    "rejected": 2,
    "withdrawn": 1
  },
  "applicationTypes": [
    { "key": "PROCUREMENT", "count": 3 },
    { "key": "TRAVEL", "count": 3 },
    { "key": "REIMBURSEMENT", "count": 4 },
    { "key": "CUSTOM", "count": 2 }
  ],
  "applicationStatuses": [
    { "key": "IN_APPROVAL", "count": 3 },
    { "key": "APPROVED", "count": 6 },
    { "key": "REJECTED", "count": 2 },
    { "key": "WITHDRAWN", "count": 1 }
  ],
  "approvedAmountMinor": "123456",
  "monthlyTrend": []
}
```

### 8.2 授权管理接口复用

不新增一套统计授权 CRUD。现有接口与需求映射如下：

| 需求 | 复用接口 | 约束 |
|---|---|---|
| 查看授权列表 | `GET /api/admin/users?roleKey=DEPARTMENT_MANAGER&departmentId=...` | 仅 `SYSTEM_ADMIN`；服务端分页 |
| 授予负责人统计权 | `POST /api/admin/users/{userId}/role-grants`，body 的 `roleKey=DEPARTMENT_MANAGER` | CSRF、原因、幂等、目标用户 ACTIVE、角色 ACTIVE |
| 撤销负责人统计权 | `POST /api/admin/users/{userId}/role-revocations`，body 同上 | CSRF、原因、幂等、递增授权版本 |
| 查看授权审计 | `GET /api/admin/audit-logs`，按用户、动作筛选 | 只读管理员接口 |

审批岗位管理不出现在这些接口中。角色授权不会创建、结束或替换任何 `position_assignments`。

### 8.3 前端页面

最小实现：

1. 新增 `/statistics/department` 页面和 `DEPARTMENT_MANAGER` 条件导航入口。
2. 页面展示授权部门名称、统计口径提示、时间范围、申请总量、业务类型分布、状态分布、已通过申请记录金额和月趋势。
3. 复用 `statistics.ts` 的类型/状态类型、日期请求方式和现有 CSS 图表样式；可局部提取管理员统计页的类型条形图和趋势组件，不引入新图表依赖。
4. 加载、空数据、失败、权限变化后的 403 均有明确状态。
5. 前端根据角色隐藏入口只用于体验；后端 Security 与 Service 校验是权限依据。
6. 管理员继续在现有用户管理页按 `DEPARTMENT_MANAGER` 过滤、授予和撤销角色，不新增独立授权管理页面。

## 9. 数据库与 Migration 影响

推荐方案不需要新增表、字段、外键、索引或 Migration：

- `user_roles` 已提供显式角色关系；
- `users.department_id` 已提供单部门数据范围；
- `applications.department_id` 和 `idx_department_type_status` 已支持部门、类型、状态、提交时间聚合；
- `authorization_version`、`idempotency_records` 和 `admin_audit_logs` 已支持撤权失效、幂等与审计。

因此普通课程构建继续以 V1–V8 为终点，`application.yml` 和 Compose 的 Flyway target 保持 8，V9 继续被默认 Maven 资源排除，不执行 `v9-extension`。

若未来改用方案 B，需要先单独审批课程数据库边界。可考虑 `V10__add_department_statistics_authorizations.sql`，但不能直接实施，原因是：

1. 当前默认 target 为 8；
2. V9 被延期且普通构建排除；
3. 在 V8 后直接应用 V10 会要求明确“课程线永久跳过 V9”及未来合并策略；
4. 日后再启用低于当前版本的 V9 会涉及 Flyway out-of-order 语义。

在没有迁移路线裁决前，不能通过手工建表、恢复 V9 或修改 V1–V8 实现方案 B。

## 10. 安全与并发审查

| 场景 | 风险 | 冻结控制 | 期望结果 |
|---|---|---|---|
| 普通用户访问 | 读取部门聚合 | Security 角色限制 + Service 数据库复核 | `403`，无统计正文 |
| 伪造 `departmentId` | 扩大范围 | 参数不属于契约；显式检测并返回 400；范围只由服务端解析 | `400 INVALID_QUERY` |
| 负责人访问其他部门 | URL/参数篡改 | 无部门路径参数；SQL 固定 `users.department_id` | 只返回本人正式部门 |
| 审批岗位持有人访问 | 把审批职责当读取权 | 授权查询不连接岗位表 | 无角色则 `403` |
| `SYSTEM_ADMIN` 访问部门接口 | 管理权限扩张业务范围 | 不给管理员自动通行；仍要求显式负责人角色 | 无角色则 `403` |
| 撤销后旧 Session | Session 保留旧 roleKeys | 角色撤销递增 `authorization_version`；Filter 使旧 Session 失效；Service 查当前角色 | 撤销提交后的新请求拒绝 |
| 用户停用/冻结 | 旧 Session 继续读取 | Filter 检查状态；Service 要求 ACTIVE | `401/403`，无数据 |
| 用户调部门 | 自动获得新部门权限或保留旧范围 | 调动命令必须撤销负责人角色并递增版本；历史申请不改部门 | 重新显式授予前无部门统计权 |
| 部门停用 | 继续读取停用部门 | Service 联查 ACTIVE 部门；管理命令已有引用保护 | 拒绝访问 |
| 并发撤销与统计请求 | 撤销后仍有新请求成功 | 以数据库授权检查为线性化点；提交后新请求复核；不缓存范围 | 提交后请求全部拒绝 |
| 重复授权 | 重复角色/审计 | `user_roles` 主键、现有幂等记录和状态冲突 | 一条有效角色关系 |
| 多负责人同部门 | 错误唯一限制或数据串扰 | `user_roles` 按用户/角色唯一，不限制部门负责人数量；每人解析同一正式部门 | 均可访问同一部门，仅一份聚合口径 |
| 多表重复计数 | 任务/附件 JOIN 放大申请数 | 申请统计不连接任务和附件；需要任务指标时另行独立聚合 | 类型和状态合计等于总量 |
| 金额精度 | JavaScript/SQL 浮点误差 | BIGINT 整数分、数据库求和、字符串响应、前端 BigInt | 精确到分 |
| 错误信息泄露 | 探测其他部门存在性 | 授权失败统一错误，不返回目标部门元数据 | 无范围信息泄露 |

## 11. 测试与验收矩阵

| 层级 | 用例 | 关键断言 |
|---|---|---|
| 单元/契约 | 普通用户调用 Service | 在统计 SQL 前拒绝；无全局聚合查询 |
| 单元/契约 | 有效负责人解析范围 | 只返回用户当前 ACTIVE 正式部门 |
| 单元/契约 | 岗位存在但无角色 | 拒绝；证明岗位不等于统计授权 |
| 单元/契约 | `SYSTEM_ADMIN` 无负责人角色 | 部门接口拒绝；管理员全局接口保持可用 |
| 单元/契约 | 伪造 departmentId | 400；Controller 不把该值传入查询层 |
| 单元/契约 | 日期缺一端、倒序、超过 24 月 | 稳定 `INVALID_QUERY` |
| 单元/契约 | 类型、状态和空月补零 | 返回固定顺序，零值不伪造活动 |
| 单元/契约 | DTO 金额 | 使用十进制字符串，不经 double/float |
| 真实 MySQL | 同部门多类型/多状态数据 | 类型合计、状态合计均等于正式申请总量 |
| 真实 MySQL | 草稿、驳回、撤回、通过金额 | 仅 APPROVED 进入金额；草稿不进入总量和趋势 |
| 真实 MySQL | 用户当前部门与历史申请部门不同 | 历史申请按 `applications.department_id` 保持原部门 |
| 真实 MySQL | 一对多任务/附件 | 申请数量不重复 |
| 真实 MySQL | 空部门 | 部门元数据存在，指标为 0，月趋势补零 |
| 真实 MySQL | 金额边界 | 大整数分求和准确，响应可无损转换为字符串 |
| 真实 MySQL | 重复角色授予 | 同键重放；不同键重复操作冲突；无重复关系 |
| 真实 MySQL | 并发授予/撤销 | 最终角色状态唯一，授权版本单调，审计与最终状态一致 |
| 真实 HTTP | 未登录、普通用户、负责人、管理员 | 分别得到 401/403、403、200、无负责人角色时 403 |
| 真实 HTTP | 跨部门和伪造参数 | 其他部门数据不可见；伪造参数 400 |
| 真实 HTTP | 角色撤销后的旧 Session | 撤销提交后的下一请求失效或 403；重新登录仍无权限 |
| 真实 HTTP | 用户/部门停用 | 接口拒绝且不返回缓存数据 |
| 真实 HTTP | 管理员授予/撤销 | CSRF 必需；幂等生效；审计包含 actor、target、reason、request key |
| 浏览器 E2E | 管理员授权负责人 | 用户管理角色筛选、授予、审计可见 |
| 浏览器 E2E | 负责人统计页面 | 导航可见；页面只显示正式部门；数据与管理员同部门统计一致 |
| 浏览器 E2E | 时间筛选和空数据 | 请求参数、图表、零值和错误状态正确 |
| 浏览器 E2E | 撤销授权 | 页面刷新后入口消失或访问被拒绝；旧数据不继续展示 |
| 回归 | 个人统计、管理员统计、审批岗位解析 | 原接口和审批人解析行为不变；管理员部门子结果切换到正式提交口径的变化有明确断言 |

验收报告必须分别统计编译/静态检查、DB-independent、真实 MySQL、真实 HTTP 和 Chrome/Playwright，不能用 MockMvc 或单元测试替代浏览器证据。

## 12. 实施影响、成本与风险

### 12.1 预计修改范围

可能涉及：

- 新增 `DepartmentStatisticsModels`、`DepartmentStatisticsService`、`DepartmentStatisticsController`；
- 从 `AdminStatisticsService` 提取可复用的部门聚合逻辑，并更新管理员部门统计 scope；
- `SecurityConfig` 增加部门统计 GET 规则；
- 新增部门统计定向单元、真实 MySQL、HTTP 和 E2E 测试；
- `statistics.ts` 增加 DTO 和 API；
- 新增部门统计页面、路由和条件导航；
- 可选提取小型统计条形图/趋势组件；
- 更新阶段报告，不修改历史 Migration。

现有角色管理接口、管理员用户列表和用户详情页能够直接复用，预计无需新建授权管理 Controller 或页面。

### 12.2 成本

| 工作 | 估计 |
|---|---|
| 后端授权解析与聚合复用 | 中 |
| 前端部门统计页与导航 | 低至中 |
| 管理接口改动 | 低或无 |
| 数据库变更 | 无 |
| 单元/MySQL/HTTP/E2E 验收 | 中 |

### 12.3 主要风险

1. 管理员部门统计当前无时间范围时包含草稿；共享正式提交口径会产生可见数字变化，必须更新说明和回归测试。
2. `total_amount_minor` 跨业务类型含义不同；页面标签必须避免把预算总和解释为实际支出。
3. 不能只在 Security 层依赖 Session 角色；Service 必须复核数据库角色和部门状态。
4. 未来若增加用户调部门功能，必须执行“先撤角色、再改部门、再显式重授予”的规则。
5. 前端角色条件导航不是安全边界；所有负向用例必须通过真实 HTTP 验证。

## 13. 未决问题与冻结裁决

### 13.1 非阻断未决问题

1. 教师是否希望“审批通过金额”仅统计报销实付？本设计当前沿用管理员统计的 `applications.total_amount_minor` 跨类型合计，并明确标注其语义。
2. 教师是否希望部门负责人查看下级部门？任务书只写“本部门”，本设计明确不包含下级部门。
3. 将来是否需要一名负责人查看多个部门？基础任务书没有要求，当前不实现。

这些问题不会阻止按任务书字面完成最小实现。如果教师给出更窄的金额口径，应在编码前调整；如果提出多部门授权，则需重新评估方案 B 和 Migration 边界。

### 13.2 已冻结事项

- 授权依据：ACTIVE `DEPARTMENT_MANAGER` 角色。
- 数据范围：用户当前唯一正式部门。
- 审批岗位：不参与统计授权。
- 子部门/跨部门：不包含、不支持。
- 多负责人：允许。
- 历史部门：按 `applications.department_id`。
- 时间：`submitted_at`，Asia/Shanghai，日期左闭右开转换。
- 草稿：全部部门统计排除。
- 已通过金额：仅 APPROVED，整数分，字符串响应。
- 授权管理：复用现有角色授予/撤销/列表/审计。
- Session 失效：数据库复核 + `authorization_version`。
- Migration：无；V1–V8 保持不变，V9 不启用。

## 14. Git 工作区状态

审查开始时：

| 项目 | 结果 |
|---|---|
| 分支 | `master` |
| HEAD | `749d798b5485598f7a651b9e08f7dea666e1cc1c` |
| `origin/master` | `749d798b5485598f7a651b9e08f7dea666e1cc1c` |
| ahead / behind | `0 / 0` |
| 暂存区 | 空 |
| tracked 工作区变化 | 14 项，均为本阶段开始前已有 |
| 未跟踪项 | 4142 项，包含 6A-7 报告及其他既有资产；生成本报告前统计 |

本阶段没有改动或清理既有资产，没有改变暂存区，没有提交或推送。唯一新增交付物为本报告。

## 15. 最终状态

最终状态：`READY_FOR_IMPLEMENTATION`

任务书指标和“本部门”范围已经足够明确。现有 `DEPARTMENT_MANAGER` 角色、正式部门、角色审计、幂等和授权版本能够形成最小且可验证的授权依据；审批岗位继续只承担流程职责。实施阶段可以在不修改数据库结构、不突破 V1–V8 边界的前提下完成部门负责人统计，并按本报告的真实 MySQL、HTTP 和浏览器矩阵验收。
