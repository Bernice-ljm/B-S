# 6A-1B-I 管理员审核与身份管理实施报告

## 1. 结论

6A-1B-I 已按 `docs/6A-1B-design-contract.md` 实施。最终实现覆盖管理员身份审核、部门加入审核、用户状态管理、角色管理、管理审计、一次性 Bootstrap、授权版本驱动的 Session 失效、待确认用户重新申请部门，以及对应管理页面。

最终代码检查、真实 MySQL 回归和浏览器 E2E 均有通过证据。阶段实现状态为 `PASS`。本阶段没有提交或推送 Git，也没有进入后续阶段。

## 2. 实施基线与边界

- Git 分支：`master`
- Git HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`
- 设计基线：`docs/6A-1B-design-contract.md`
- 环境基线：`docs/6A-1B-E-reacceptance.md`
- 隔离容器：`bs-6a1b-test-mysql-20261209a`
- 数据库：`bs_6a1b_test`
- 主机端点：`127.0.0.1:14327`
- MySQL：8.4.13

实施没有扩展到部门组织架构管理、审批岗位任期界面、复杂 RBAC、多级管理员审批、批量导入、邮件或短信验证、密码修改及组织架构可视化。

## 3. 修改文件

### 3.1 后端生产代码

新增管理员模块：

- `code/backend/src/main/java/edu/zju/approval/admin/AdminController.java`
- `code/backend/src/main/java/edu/zju/approval/admin/AdminManagementService.java`
- `code/backend/src/main/java/edu/zju/approval/admin/AdminManagementException.java`
- `code/backend/src/main/java/edu/zju/approval/admin/AdminModels.java`
- `code/backend/src/main/java/edu/zju/approval/admin/AdminBootstrapRunner.java`
- `code/backend/src/main/java/edu/zju/approval/admin/AdminBootstrapService.java`

扩展认证、身份和持久化代码：

- `code/backend/src/main/java/edu/zju/approval/auth/AccountStatusFilter.java`
- `code/backend/src/main/java/edu/zju/approval/auth/AuthController.java`
- `code/backend/src/main/java/edu/zju/approval/auth/AuthResponse.java`
- `code/backend/src/main/java/edu/zju/approval/auth/AuthenticatedUser.java`
- `code/backend/src/main/java/edu/zju/approval/auth/DatabaseUserDetailsService.java`
- `code/backend/src/main/java/edu/zju/approval/config/SecurityConfig.java`
- `code/backend/src/main/java/edu/zju/approval/config/AcceptanceDataSeeder.java`
- `code/backend/src/main/java/edu/zju/approval/user/DepartmentReapplicationService.java`
- `code/backend/src/main/java/edu/zju/approval/user/UserMapper.java`
- `code/backend/src/main/java/edu/zju/approval/user/UserRecord.java`
- `code/backend/src/main/java/edu/zju/approval/web/ApiError.java`
- `code/backend/src/main/java/edu/zju/approval/web/GlobalExceptionHandler.java`
- `code/backend/src/main/resources/mapper/user/UserMapper.xml`
- `code/backend/src/main/resources/application.yml`

新增 Migration：

- `code/backend/src/main/resources/db/migration/V8__add_identity_administration.sql`

V1–V7 未修改。

### 3.2 前端

- `code/frontend/src/api/admin.ts`
- `code/frontend/src/api/auth.ts`
- `code/frontend/src/api/types.ts`
- `code/frontend/src/layouts/AppLayout.vue`
- `code/frontend/src/router/index.ts`
- `code/frontend/src/views/ProfileView.vue`
- `code/frontend/src/views/admin/AdminIdentityReviewsView.vue`
- `code/frontend/src/views/admin/AdminIdentityReviewDetailView.vue`
- `code/frontend/src/views/admin/AdminUsersView.vue`
- `code/frontend/src/views/admin/AdminUserDetailView.vue`
- `code/frontend/src/views/admin/AdminAuditLogsView.vue`

### 3.3 测试

- `code/backend/src/test/java/edu/zju/approval/admin/AdminManagementMySqlIntegrationTests.java`
- `code/backend/src/test/java/edu/zju/approval/migration/IdentityAdministrationMigrationTests.java`
- `code/backend/src/test/java/edu/zju/approval/auth/AccountStatusFilterTests.java`
- `code/backend/src/test/java/edu/zju/approval/auth/AuthenticationIntegrationTests.java`
- `code/backend/src/test/java/edu/zju/approval/authorization/AuthorizationServiceTests.java`
- `code/backend/src/test/java/edu/zju/approval/authorization/ResourceAuthorizationIntegrationTests.java`
- `code/backend/src/test/java/edu/zju/approval/workflow/definition/PublishedWorkflowTemplateRepositoryIntegrationTests.java`
- `code/frontend/e2e/system-acceptance.spec.ts`

工作区中还存在 6A-1A 修改、用户文档和未跟踪资产。本阶段没有恢复、清理、移动或覆盖这些内容。

## 4. 数据库变更

V8 只增加 6A-1B 所需结构：

1. `users.authorization_version BIGINT NOT NULL DEFAULT 0`，并约束为非负数。
2. `admin_audit_logs.actor_id` 改为可空，以支持外部 Bootstrap 操作者。
3. `admin_audit_logs` 增加 `actor_kind`、`actor_label`、`operation_id` 和 operation 索引。
4. 增加 actor 组合 CHECK：普通用户 actor 必须有 `actor_id`，Bootstrap actor 必须有 `actor_label` 且 `actor_id` 为空。
5. 新增 `bootstrap_completion_records`，以固定 marker 主键和 operation 唯一键保证一次性执行。

真实 MySQL 已验证：

- 空库可顺序执行 V1–V8；
- V7 可升级到 V8；
- `admin_audit_logs.idempotency_record_id` 继续允许 NULL，原外键继续约束非 NULL 引用；
- Bootstrap marker 的 `completed_at` 在全部业务变化和审计成功后、提交前写入；
- 测试临时 schema 在测试 `finally` 中删除。

## 5. 后端行为

### 5.1 身份审核和部门归属

批准身份时，服务按统一锁顺序取得角色、用户、幂等记录、部门、membership request 和 user role 相关锁。批准事务同时完成：

- `DEPARTMENT_JOIN` 申请改为 `APPROVED`；
- 设置正式 `department_id`；
- 账号从 `PENDING_CONFIRMATION` 改为 `ACTIVE`；
- 授予 `EMPLOYEE`；
- `authorization_version` 增加一次；
- 追加 membership、部门、账号和角色四项审计；
- 保存完整幂等响应。

拒绝保留账号的 `PENDING_CONFIRMATION` 状态及申请历史。待确认用户可重新选择活动部门；成功重新申请由服务端生成 operation UUID，申请和 `DEPARTMENT_REAPPLIED` 用户 actor 审计同事务提交。已有 PENDING 申请时返回稳定 409 和最近申请摘要。

### 5.2 用户状态和角色

- 管理员不能审核自己、停用或恢复自己、修改自己的角色。
- 停用持有 `SYSTEM_ADMIN` 的用户时，同事务撤销管理员角色、递增授权版本、停用账号并写两条审计。
- 恢复账号不会恢复 `SYSTEM_ADMIN`。
- 撤销最后一名有效管理员会被拒绝。
- `EMPLOYEE` 不能通过角色撤销接口移除。
- 任意角色授予或撤销使授权版本增加一次；溢出时整个事务拒绝。
- 管理员角色不自动带来采购、财务、附件或审批业务权限。

### 5.3 Session、CSRF 和授权

`AuthenticatedUser` 保存登录时的账号状态和 `authorization_version` 快照。`AccountStatusFilter` 在每个认证请求中重新读取数据库：

- 状态或授权版本与快照不一致时销毁旧 Session 并返回 401；
- 数据库故障返回受控 503，不把故障误判成账号停用；
- 待确认用户仍采用默认拒绝，仅开放身份白名单；
- `/api/admin/**` 在后端要求 `ROLE_SYSTEM_ADMIN`；前端路由隐藏只提供界面控制；
- 所有写 API 继续经过 CSRF；GET 管理接口要求有效 Session 和管理员角色，但不额外要求 CSRF；
- 现有 Session fixation、CSRF token 轮换、HttpOnly 和 SameSite 配置未被削弱。

### 5.4 幂等、并发和审计

普通管理命令使用管理员、operation 和 idempotency key 的数据库唯一语义。相同键和相同规范化请求反序列化 `saved_result`，返回首次完整响应；即使资源随后变化，也不改写重放结果或重复写审计。相同键绑定不同内容返回 409。

统一显式锁序为：

1. 角色定义行，按 role key 排序；
2. 用户行，按用户 ID 排序；
3. 普通管理员命令的幂等记录；
4. 部门行，按部门 ID 排序；
5. membership request，按 ID 排序；
6. `user_roles`，按用户 ID、角色 ID 排序。

等待角色和用户锁后重新检查操作者仍是有效管理员。状态条件更新、唯一约束和幂等记录共同防止重复激活、覆盖审核结果及重复审计。

普通管理命令按独立状态或权限变化写审计，同一命令共享 operation 和幂等记录。Bootstrap 是特殊原子初始化命令，可使用完整 before/after 的复合事件；替换合成管理员时另写 `SYNTHETIC_ADMIN_RETIRED`。所有审计与业务变更同事务提交或回滚。

### 5.5 Bootstrap

Bootstrap 默认关闭，无公开 HTTP API。只有显式启用并提供目标用户名、原因和受控 OS/CI 操作者标识时才执行。固定 marker 在业务锁之前认领；并发执行只能有一个成功。事务末尾才更新 `completed_at`。提交前失败可重试，提交后再次运行固定失败，且不会重复产生审计。

## 6. API

新增或扩展接口：

- `GET /api/admin/identity-reviews`
- `GET /api/admin/identity-reviews/{requestId}`
- `POST /api/admin/identity-reviews/{requestId}/approve`
- `POST /api/admin/identity-reviews/{requestId}/reject`
- `POST /api/auth/department-join-requests`
- `GET /api/admin/users`
- `GET /api/admin/users/{userId}`
- `POST /api/admin/users/{userId}/disable`
- `POST /api/admin/users/{userId}/restore`
- `GET /api/admin/roles`
- `POST /api/admin/users/{userId}/role-grants`
- `POST /api/admin/users/{userId}/role-revocations`
- `GET /api/admin/audit-logs`

管理员用户详情包含正式部门、角色和最近身份申请摘要。所有管理 DTO 使用严格字段校验；未知 JSON 字段返回 422，不接受客户端直接指定最终账号状态、完整角色数组或审计 actor。

## 7. 前端

新增路由：

- `/admin/identity-reviews`
- `/admin/identity-reviews/:id`
- `/admin/users`
- `/admin/users/:id`
- `/admin/users/:id/roles`
- `/admin/audit-logs`

页面使用真实 API，提供身份批准/拒绝、用户停用/恢复、角色授予/撤销、审计查询及错误状态。用户详情显示最近身份申请、申请部门、审核原因和审核时间。待确认用户的个人资料页显示最近申请结果和重新申请入口。

## 8. 测试摘要

最终结果见 `docs/6A-1B-acceptance-report.md`。关键结果：

- 无数据库后端：发现 229，执行 138，通过 138，跳过 91；
- 真实 MySQL 后端：发现 229，执行 229，通过 229；
- 浏览器 E2E：发现 5，执行 5，通过 5；
- 前端 TypeScript：通过；
- 前端生产构建：通过。

## 9. 回滚方案

尚未部署且未提交时，可按本报告文件清单逐项移除 6A-1B 新文件，并逐项反向编辑共享文件；不能使用会覆盖 6A-1A 或用户资产的整体 Git 恢复命令。

若 V8 已在非测试数据库执行，优先从执行前备份恢复数据库并部署对应旧代码。Flyway Migration 不应原地修改或删除；无法恢复备份时应采用经审查的前向修复 Migration。回滚 Bootstrap 前必须先审计实际管理员数量、目标账号和 marker，不能只删除 marker 后重复初始化。

## 10. 资产保护

- 未连接、启动、停止或修改 Windows MySQL80、其他 MySQL 容器、正式演示数据库及其卷。
- 未启动、停止、删除或重建任何 Docker 容器或 volume。
- 只连接已验收的隔离端点；迁移测试只在同一专用容器创建临时 schema。
- 测试密码从 WSL 私有目录读取，只注入实际测试进程；未写入项目、Git、报告或持久环境变量。
- 未执行 `git reset`、`git clean`、`git checkout`、`git restore` 或 `git stash`。
- 未暂存、提交或推送。

## 11. 最终状态

`PASS`
