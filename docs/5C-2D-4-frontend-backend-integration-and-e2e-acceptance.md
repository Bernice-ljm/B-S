# 5C-2D-4 前后端联调、端到端业务验收与部署风险审查

## 1. 阶段结论

原执行结论：`PASS_WITH_LIMITATIONS`

当前复审结论（2026-12-05）：`PASS_WITH_LIMITATIONS`

执行日期：2026-12-04

Git 基准：`master` / `dec30d5448a19316efe840691c8e5cd2182d9716`

本阶段已经实现登录、申请创建与提交、我的申请、申请详情、流程进度、审批历史、待办查询和审批操作页面，并补齐对应的申请门户接口。隔离 MySQL 8.4.13 全量验证实际执行 203 项测试，失败 0、错误 0、跳过 0；其中新增的 HTTP 端到端测试使用真实 Session、CSRF、Controller、MyBatis、Flyway V1–V5 和 MySQL，完成采购审批通过、采购审批驳回以及双节点自定义模板审批。

结论保留限制，原因如下：

1. 当前仓库没有浏览器自动化或前端组件测试框架；前端通过类型检查和生产构建，但没有把 MockMvc 集成测试描述为真实浏览器 E2E。
2. V5 Trigger 在隔离环境中以关闭 binary logging 的方式验证，生产环境的 binlog、迁移账号和 Trigger definer 策略尚未实测。
3. `approval_logs` 的独立外键可以防止孤儿引用，但不能在数据库层证明 application、node、task 属于同一个 Workflow Instance。
4. Compose 尚未包含前端镜像或统一反向代理，当前不能视为一条命令完成前后端生产部署。

## 2. 实际实现

### 2.1 前端

新增页面：

- `LoginView.vue`：登录、错误反馈和登录后重定向。
- `ApplicationsView.vue`：当前用户申请列表、状态和详情入口。
- `NewApplicationView.vue`：采购申请和已发布自定义模板申请。
- `ApplicationDetailView.vue`：申请信息、节点进度、任务状态和审批历史。
- `TasksView.vue`：当前用户待办、详情入口、审批通过和驳回。

新增或调整的公共能力：

- `api/auth.ts` 保存当前会话状态，并在页面刷新时调用 `/api/auth/me` 恢复身份。
- `api/http.ts` 使用 Cookie Session，读取和刷新 CSRF token，并为写请求设置 CSRF Header。
- `api/applications.ts` 集中维护申请、模板、待办和审批 API。
- `api/types.ts` 定义页面使用的接口类型；没有用 `any` 绕过契约。
- 路由守卫拒绝未登录用户访问业务页面；授权仍由后端执行。
- 审批操作包含二次确认、请求期间禁用和成功后重新读取服务端状态。
- 布局和基础样式补充了导航、加载、空结果、错误状态和窄屏布局。

客户端没有提交审批人、流程节点或可信业务状态。采购金额由服务端根据项目与报价重新计算；审批路径由提交服务冻结。

### 2.2 后端

新增申请门户模块 `edu.zju.approval.application.web`：

- `ApplicationController`
- `ApplicationPortalService`
- `ApplicationPortalMapper`
- 采购、自定义申请、分页列表、详情、模板和流程展示所需 DTO
- `ApplicationPortalMapper.xml`

新增接口：

| Method | URL | 作用 |
|---|---|---|
| POST | `/api/applications/procurement` | 创建采购草稿 |
| POST | `/api/applications/custom` | 创建已发布模板申请草稿 |
| POST | `/api/applications/{applicationId}/submit` | 调用 3B-3 提交事务 |
| GET | `/api/applications/mine` | 查询当前用户申请 |
| GET | `/api/applications/{applicationId}` | 查询授权范围内的申请、流程和历史 |
| GET | `/api/applications/templates/published` | 查询适用于当前部门的已发布模板 |

复用的 3C 接口：

| Method | URL | 作用 |
|---|---|---|
| GET | `/api/workflow/tasks/pending` | 查询当前用户待办 |
| POST | `/api/workflow/tasks/{taskId}/actions` | 对当前任务执行 APPROVE 或 REJECT |

`SecurityConfig` 保护 `/api/applications/**` 和 `/api/workflow/tasks/**`，同时保留旧的 `GET /api/applications` 显式拒绝契约。`GlobalExceptionHandler` 增加申请、草稿和提交校验异常映射。没有新增或修改 Flyway Migration。

## 3. 页面与接口映射

| 页面 | 主要接口 | 认证 | 后端权限边界 |
|---|---|---|---|
| 登录 | `/api/auth/csrf`、`/api/auth/login` | 登录前可访问 | CSRF 校验后由数据库用户认证 |
| 应用布局 | `/api/auth/me`、`/api/auth/logout` | Session | 身份来自服务端 SecurityContext |
| 新建申请 | `/api/applications/procurement`、`/custom`、`/{id}/submit` | Session + 写请求 CSRF | 申请人取自当前身份；模板必须已发布并适用当前部门 |
| 我的申请 | `/api/applications/mine` | Session | 查询条件固定为当前用户 ID |
| 申请详情 | `/api/applications/{id}` | Session | 仅申请人或冻结审批路径中的参与人可读 |
| 我的待办 | `/api/workflow/tasks/pending` | Session | 仅返回当前用户的有效 PENDING Task |
| 审批操作 | `/api/workflow/tasks/{id}/actions` | Session + CSRF | 锁定后校验当前 assignee、节点与任务状态；客户端角色不能替代任务归属 |

详情响应返回业务字段、节点、任务和审批历史，不暴露 Definition Snapshot 或 Rule Snapshot JSON。

## 4. 端到端业务验收

新增测试类：`ApplicationPortalEndToEndIntegrationTests`

执行层级为 MockMvc HTTP 请求，但其下游使用真实 Spring Security、Session、CSRF、Controller、Service、MyBatis 和隔离 MySQL 8.4.13。测试夹具临时替换演示用户密码，并在测试结束恢复原始 `$2a$12$` 哈希，避免污染后续测试。

| 场景 | 实际执行内容 | 结果 |
|---|---|---|
| 采购审批通过 | 申请人登录、创建、提交；部门负责人查询待办并通过；财务审批人查询待办并通过；申请人读取 APPROVED 与 3 条历史 | 通过 |
| 采购审批驳回 | 创建并提交；部门负责人驳回；申请变为 REJECTED；后续节点为 CANCELLED | 通过 |
| 自定义模板 | 测试库创建已发布模板及两个顺序节点；第一节点使用申请人部门职责，第二节点使用 DIRECT_USER；两次审批后最终 APPROVED | 通过 |
| Snapshot 与冻结审批人 | 提交复用 3B Snapshot Codec、Submission Service 和 Resolver；后续节点由冻结 assignee snapshot 创建任务 | 通过既有 3B/3C 测试和本阶段流程结果交叉验证 |
| 审批历史 | 三个申请共创建 3 个流程实例和 8 条日志；详情接口按时间返回历史 | 通过 |

这里的自定义模板数据是隔离测试数据库中的真实持久化夹具，不是 Controller mock。测试同时断言流程实例和审批日志数量。

## 5. 权限与安全验证

| 身份/请求 | 目标 | 预期与实际结果 | 写副作用 |
|---|---|---|---|
| 未带 CSRF 的已登录申请人 | 创建采购申请 | 403 | 无 |
| 外部普通用户 | 读取其他用户申请 | 403 | 无 |
| 非任务审批人 | 审批财务任务 | 403 | 无审批推进 |
| 部门负责人 | 自己的当前部门待办 | 200，可处理 | 按事务推进 |
| 财务审批人 | 部门节点通过后生成的财务待办 | 200，可处理 | 最终 APPROVED |
| 申请人 | 自己的申请和历史 | 200 | 只读 |

本阶段还回归了 3C 的重复审批、相同幂等键不同请求、等待节点提前操作、无效任务、并发审批和事务故障注入测试。全量结果 203/203、零跳过，说明这些已有用例确实被执行。本阶段没有浏览器层网络断线自动化；页面在请求失败后不乐观更新，并重新读取服务端状态。

## 6. Approval Log 关联完整性审查

### 6.1 当前结构

`approval_logs` 分别保存并外键关联：

- `application_id -> applications.id`
- `node_id -> workflow_instance_nodes.id`
- `task_id -> workflow_node_tasks.id`
- `idempotency_record_id -> idempotency_records.id`，并有唯一约束
- `actor_id`、`from_assignee_id`、`to_assignee_id -> users.id`

因此，删除关联记录或写入不存在的单个 ID 会被外键拒绝，不会形成孤儿日志。提交与审批服务先锁定 Application、Instance、Node 和 Task，再在同一事务内构造 `CreateApprovalLogCommand`。

### 6.2 尚存边界与本阶段决策

独立外键不能证明以下联合关系：

- `node_id` 所属 Instance 对应同一 `application_id`；
- `task_id` 所属 Node 等于日志的 `node_id`；
- `idempotency_record_id` 的 actor 和 operation 对应本条日志。

应用层当前写路径保持这些关系，203 项测试和三条本阶段 E2E 流程未发现错配，但数据库仍接受由其他 SQL 客户端拼接出的、各 ID 单独存在但彼此不一致的日志。

本阶段未新增 `instance_id` 或复合外键。原因是当前历史数据未经过授权审计，直接回填会把推测写成审计事实；仅增加冗余 `instance_id` 也不能单独约束 task、node、application 的链式一致性。生产化前应先执行只读历史关联审计，再决定采用冗余实例键和复合唯一键，或将日志关系收敛为以 task/node 为根的可验证关系。此项不阻断当前唯一应用写路径的课程验收，但属于生产数据完整性限制。

## 7. V5 Trigger 与 binary logging 审查

V5 创建 4 个 `BEFORE INSERT/UPDATE` Trigger，用于拒绝新行冒充 `LEGACY_MISSING`，以及阻止 READY Snapshot 降级。Trigger 只通过 `SET NEW...` 触发已有 CHECK 约束，没有动态 SQL、跨库访问或显式 `DEFINER`。

隔离验证使用：

- Docker Engine 29.8.0；
- 精确镜像 `mysql:8.4.13`，ID `sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00`；
- 测试用户具有目标 schema 的 DML、DDL、`CREATE TEMPORARY TABLES` 和 `TRIGGER`，没有 `GRANT OPTION`、用户管理或全局管理权限；
- 容器参数 `--skip-log-bin`。

V1–V5 在该条件下迁移成功，说明 SQL 语法、MySQL 8.4 CHECK/JSON/Trigger 行为和最小 schema 权限路径可运行。该结果没有验证生产 binary logging。

生产部署前需要 DBA 核对：

1. Flyway 迁移账号在目标 schema 上具有 V1–V5 所需 DDL 和 `TRIGGER` 权限；业务运行账号不应为了迁移而获得 Trigger 创建权限。
2. 未显式写 `DEFINER` 时，实际创建账号会成为 definer；必须确认该账号在迁移后仍存在，并具有 Trigger 激活所需权限。若组织要求固定 definer，应由 DBA 制定账号生命周期和部署方式，不能临时改写历史 Migration。
3. 核对目标实例 `log_bin`、复制格式和 `log_bin_trust_function_creators` 等实际策略。不要把存储函数的限制直接等同于 Trigger 结论；应在与生产相同策略的预发布 MySQL 8.4 上执行 V5 并检查 server error log。
4. 如果目标策略要求 `SUPER` 或其他全局权限才能创建 Trigger，不应把全局权限永久授予应用账号；应停止自动部署，改由受控 DBA 迁移账号执行并复核 definer。
5. Flyway 当前版本在运行中提示其已测试的最高 MySQL 版本为 8.1。虽然本轮 8.4.13 全部测试通过，升级 Flyway 或取得版本兼容确认仍是生产前事项。

停止部署条件：迁移账号权限来源不明、Trigger definer 不可持续、预发布 binlog 策略下 V5 失败、V5 checksum 与仓库不一致，或目标库历史数据预检不通过。

## 8. 测试与构建结果

### 8.1 后端和真实 MySQL

最终命令：`mvnw.cmd verify`

| 指标 | 数量 |
|---|---:|
| Tests run | 203 |
| Passed | 203 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Surefire 测试类 | 44 |

Flyway 主测试库从空库执行 V1–V5，最终版本 V5。迁移测试使用授权前缀的随机 schema；预期失败用例在测试内部被断言，不计为 Maven 失败。新增 E2E 测试实际执行 1 项综合场景并通过。

最终隔离资源：

- 容器：`c4c7f383cb8e08d811bbc1eb5669af1810a6145f25dc50b8e2e3f0009defaf2d`
- internal network：`18d0e42f85df69b9e624371f510f8b2228cad7b840383db2b11cb81788d91f32`
- 回环代理：WSL `127.0.0.1:51985`
- 临时数据库：`bs2d4_4581_12354`
- Docker published port：无
- volume / bind mount：无；MySQL 数据目录使用 tmpfs
- 默认路由：无

清理核验均为 YES：临时容器删除、临时网络删除、代理退出、既有容器/网络/volume/image 集合不变。

### 8.2 前端

| 命令/检查 | 结果 |
|---|---|
| `npm run typecheck` | 通过 |
| `npm run build` | 通过，1691 modules transformed |
| ESLint | 未运行；项目未配置 lint script |
| 组件测试 | 未运行；项目无组件测试框架 |
| 浏览器 E2E | 未运行；项目无 Playwright/Cypress 等环境 |

Vite 产物中主 JS 为 1,115.68 kB（gzip 369.53 kB），超过默认 500 kB 警告阈值。该问题不影响功能构建，但应通过路由懒加载和 vendor 拆包降低首屏下载量。

## 9. 风险和遗留事项（原阶段执行时）

### 9.1 当前课程闭环的限制

- 没有真实浏览器自动化证据；Session/CSRF 与业务链路证据来自 MockMvc HTTP 集成测试。
- 自定义模板页面当前拒绝附件字段；附件上传不在本阶段最小流程范围。
- 前端请求超时后会显示失败并刷新状态，但每次人工再次操作会生成新的 idempotency key；尚未实现网络层对同一次意图的自动安全重试。

### 9.2 生产部署前必须处理

- 在匹配生产 binlog、复制和账号策略的预发布 MySQL 8.4 上验证 V5。
- 对 Approval Log 历史关系执行只读审计，再决定是否增加数据库级联合约束。
- Compose 目前只有 MySQL 和后端，且 MySQL 使用浮动 `mysql:8.4` 标签；需固定镜像 digest/patch 版本，并增加前端 Dockerfile、静态站点和 `/api` 反向代理。
- 生产必须启用 `SESSION_COOKIE_SECURE=true`，使用 HTTPS，并确认反向代理 Cookie 与 SameSite 行为。
- 处理 Flyway 对 MySQL 8.4 的版本支持警告。

### 9.3 后续增强

- 前端路由级代码拆分、组件测试和浏览器 E2E。
- 页面级分页参数和更完整的筛选。
- 附件、自定义字段更多类型以及通知入口。

## 10. Git 与工作区保护

结束核验：

- 分支：`master`
- HEAD：`dec30d5448a19316efe840691c8e5cd2182d9716`
- `origin/master`：`dec30d5448a19316efe840691c8e5cd2182d9716`
- 暂存区：空
- 操作前已有大量修改、删除和未跟踪资产：全部保留
- 本阶段没有执行 reset、clean、checkout、stash、commit 或 push
- 未连接生产数据库，未修改生产 MySQL 配置或既有持久化 Docker 资源

本阶段新增或修改集中在申请门户后端、对应 Mapper 与 E2E 测试、前端 API/页面/路由/样式、本报告和隔离测试 runner。仓库整体 `git status` 仍包含此前阶段和用户资产，不能把全部工作区变更归为 5C-2D-4。

本阶段到此停止，不自动进入下一阶段，不提交、不推送。

## 11. 2026-12-05 全项目复审关闭记录

原限制 1、3、4 已由后续阶段关闭：Playwright 在真实 Chromium 中执行；V6 建立 Approval Log 复合关系；Frontend Dockerfile、Nginx 同源代理和完整 Compose 已实跑。本轮 HTTP 与 HTTPS 各执行 3 项 Chrome 测试，覆盖原核心链；HTTPS 还断言 Session/CSRF Cookie 的 Secure、HttpOnly 和 SameSite 属性。Flyway 11.20.3 在 MySQL 8.4.13 上完成 V1-V7，无旧版支持上限警告。

当前结论仍为 `PASS_WITH_LIMITATIONS`：生产 binlog/DBA 策略、真实域名/证书、历史业务库及更广浏览器/组件覆盖未完成。隔离 HTTPS 通过不能表述为生产 HTTPS 已上线。
