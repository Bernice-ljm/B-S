# 6A-7B：部门负责人授权统计最小实现

实施日期：2026-12-17  
最终状态：`PASS_WITH_LIMITATIONS`

## 1. 结论

本阶段已按 6A-7A 冻结方案实现部门负责人授权统计：管理员显式授予的有效 `DEPARTMENT_MANAGER` 角色是唯一统计授权来源，统计范围由服务端解析为该用户当前正式所属的有效部门；审批岗位、当前待办和历史审批记录均不产生统计读取权。接口不接受部门范围参数，不包含下级部门，也不允许跨部门选择。

统计数据直接来自真实后端聚合，不是前端静态数字。申请归属使用 `applications.department_id`，时间使用 `submitted_at`，草稿因没有提交时间而被排除；已通过金额使用数据库 `BIGINT` 分值聚合并以十进制字符串返回，前端用 `BigInt` 格式化，避免 JavaScript `Number` 精度损失。

后端全量 `testCompile`、15 项定向离线测试、2 项隔离 MySQL 8.0.46 集成测试、前端 TypeScript 检查和生产构建均通过。隔离库从空库执行并验证 V1–V8，最终为 V8，V9 未发现、未执行。未重新执行真实 HTTP Session/CSRF 和 Chrome/Playwright 页面验收，因此不能给出无保留的 `PASS`。

## 2. 实施前核对

### 2.1 Git 与工作区

实施开始时：

- 分支：`master`；
- HEAD：`749d798b5485598f7a651b9e08f7dea666e1cc1c`；
- `origin/master`：同一提交；
- 暂存区为空；
- 工作区已有 14 项 tracked 变化和约 4157 个未跟踪文件，均按用户资产保留；
- 与本阶段重叠的既有 tracked 文件只有 `SecurityConfig.java`，其中已有 `/api/notifications/**` 认证规则，本阶段保留了该变化。

未执行 reset、checkout、restore、clean、stash、add、commit 或 push。

### 2.2 任务书和冻结设计

课程任务书原文经 6A-7A 核对后明确要求：负责人按权限查看本部门各类申请数量、状态分布和审批通过金额，统计按提交时间，草稿和驳回金额不计入已通过金额，并至少提供一种图表或直观展示；负责人身份不能扩大为跨部门全局读取权。

本阶段复核了以下依据：

- `docs/6A-7-coursework-requirements-and-delivery-audit.md`；
- `docs/6A-7A-department-statistics-authorization-design.md`；
- 任务书与新版中期设计文档原件；
- V1–V8 Migration、认证过滤器、管理员角色管理、统计服务及前端页面。

6A-7A 冻结的“显式角色 + 当前正式部门”方案可由 V1–V8 现有结构完成，无需新表或 Migration。

### 2.3 现有能力与差异

实施前已有：

- V1 初始化的 `DEPARTMENT_MANAGER` 角色；
- 管理员角色授予、撤销、原因、幂等记录和管理审计；
- 角色变化时递增 `users.authorization_version`；
- `AccountStatusFilter` 对账号状态和 Session 授权版本逐请求复核；
- 用户唯一正式部门 `users.department_id`；
- 申请记录归属 `applications.department_id`、提交时间 `submitted_at` 和整数分金额 `total_amount_minor`；
- 个人统计、管理员统计及可复用的时间范围、维度补零和月趋势口径。

缺少的是部门负责人专用的服务端统计边界、接口、异常映射、前端入口和针对性测试。本阶段没有重复建设角色授权 CRUD，也没有把 `approval_positions` 或 `position_assignments` 解释为统计权限。

## 3. 实际实现

### 3.1 权限链路

查询接口为：

```http
GET /api/statistics/department?from=YYYY-MM-DD&to=YYYY-MM-DD
```

权限链路如下：

1. Spring Security 要求 Session 中具有 `ROLE_DEPARTMENT_MANAGER`；`SYSTEM_ADMIN` 不自动获得该接口权限。
2. Controller 只允许 `from`、`to` 两个参数，从 `CurrentUser` 取得当前 actor ID。
3. Service 每次查询数据库，要求用户、`DEPARTMENT_MANAGER` 角色和正式部门均为 `ACTIVE`。
4. Service 从 `users.department_id` 解析唯一部门范围，不读取客户端部门 ID。
5. 所有申请聚合强制附加 `a.department_id=?`，该参数只来自上一步的可信范围。

授权 SQL 只关联 `users`、`user_roles`、`roles` 和 `departments`。它不连接审批岗位、岗位任职、审批任务或审批日志，因此仅拥有审批职责、待办或历史处理记录的用户不能获得统计权限。

无权限、用户停用、无正式部门、部门停用或角色失效统一返回 403。非法日期或额外的 `departmentId` 等查询参数按项目现有查询错误约定返回 422；额外参数不能改变数据范围，也不会泄露目标部门信息。

### 3.2 角色授予、撤销和失效

本阶段直接复用现有接口：

- `POST /api/admin/users/{userId}/role-grants`；
- `POST /api/admin/users/{userId}/role-revocations`；
- `GET /api/admin/users?roleKey=DEPARTMENT_MANAGER&departmentId=...`。

这些接口位于 `/api/admin/**`，继续受 `SYSTEM_ADMIN`、Session、CSRF、原因字段和现有幂等机制保护。`AdminManagementService.changeRole` 在实际角色变化后写入管理审计并递增目标用户 `authorization_version`；幂等重放不重复变更或重复审计。撤销提交后，旧 Session 会因版本不一致失效，同时统计 Service 的数据库复核也会拒绝后续查询。

没有新增第二套授权表、授权接口或权限缓存。

### 3.3 指标和 SQL 口径

所有指标共享以下范围：

```sql
a.department_id = 当前登录用户的正式部门
AND a.submitted_at IS NOT NULL
AND a.submitted_at >= 开始日 00:00:00       -- 指定范围时
AND a.submitted_at < 结束日次日 00:00:00    -- 指定范围时
```

业务时区为 `Asia/Shanghai`。`from`、`to` 必须同时提供，结束日期包含整日，SQL 使用左闭右开边界；日期顺序和最大跨度复用管理员统计校验。未指定日期时，概览和分布统计全部已提交历史，趋势默认最近 12 个自然月。

返回指标：

| 指标 | 口径 |
|---|---|
| 正式申请总量 | 满足统一范围的 `applications` 行数 |
| 业务类型分布 | `PROCUREMENT`、`TRAVEL`、`REIMBURSEMENT`、`CUSTOM`，缺失类型补 0 |
| 状态分布 | `IN_APPROVAL`、`APPROVED`、`REJECTED`、`WITHDRAWN`，不返回草稿状态 |
| 已通过金额 | 仅 `status='APPROVED'` 的 `total_amount_minor`，数据库精确聚合，API 返回字符串 |
| 月趋势 | 按 `submitted_at` 月份和业务类型计数，空月补 0 |

总量查询直接聚合 `applications`，不连接任务、附件或日志，不会因一对多 JOIN 放大数量。用户后续调动不改变历史统计归属：统计读取申请记录上的 `applications.department_id`，而不是申请人的当前部门。部门名称显示当前部门表名称；现有模型没有历史部门名称快照。

已通过金额沿用冻结设计和现有管理员统计语义，表示各业务类型“已通过申请记录金额”之和，不等同于只统计报销实付。

### 3.4 响应与空数据

响应包括：

- `scope`：部门、查询日期、趋势日期、`submitted_at`、`applications.department_id`、不含草稿和子部门的说明；
- `applications`：总量及四类正式状态数量；
- `applicationTypes`、`applicationStatuses`：稳定完整维度；
- `approvedAmountMinor`：整数分字符串；
- `monthlyTrend`：月度趋势。

空数据返回总量 0、金额字符串 `"0"`、各类型/状态 0 和补齐的趋势月份，不返回会导致前端异常的 null 指标。

### 3.5 前端

新增 `/statistics/department` 页面和 `departmentManager` 路由元数据。导航和路由守卫仅在当前用户具有 `DEPARTMENT_MANAGER` 时展示/放行；这只是用户体验控制，真正授权仍由后端 Security 和 Service 完成。

页面不提供部门切换、部门 ID、下级部门或跨部门筛选。它明确展示“当前所属部门”、申请归属和提交时间口径，包含：

- 正式申请总量和状态卡片；
- 已通过申请记录金额；
- 业务类型、状态分布条形图；
- 月度提交趋势；
- 日期筛选、加载、错误、空数据和重置状态。

金额使用 `BigInt` 将分转换为元，未引入新图表或其他依赖。

## 4. 修改文件

### 4.1 后端生产代码

| 文件 | 原因 |
|---|---|
| `statistics/DepartmentStatisticsException.java` | 定义访问拒绝和非法查询错误 |
| `statistics/DepartmentStatisticsModels.java` | 定义稳定的部门统计响应 DTO |
| `statistics/DepartmentStatisticsService.java` | 数据库复核授权、强制部门范围和精确统计聚合 |
| `statistics/DepartmentStatisticsController.java` | 提供只接受日期的当前用户统计接口 |
| `config/SecurityConfig.java` | 为部门统计 GET 增加 `DEPARTMENT_MANAGER` 规则；保留此前通知路由改动 |
| `web/GlobalExceptionHandler.java` | 将部门统计异常映射为 403/422 统一错误响应 |

### 4.2 前端

| 文件 | 原因 |
|---|---|
| `src/api/statistics.ts` | 增加部门统计 DTO 和 API 调用 |
| `src/views/DepartmentStatisticsView.vue` | 增加当前部门统计页面及图表 |
| `src/router/index.ts` | 增加路由和前端角色守卫 |
| `src/layouts/AppLayout.vue` | 增加条件导航入口 |

### 4.3 测试

| 文件 | 原因 |
|---|---|
| `DepartmentStatisticsContractTests.java` | 授权依赖、普通用户拒绝、参数边界、actor 来源和维度补零 |
| `DepartmentStatisticsMySqlIntegrationTests.java` | 真实角色生命周期、审计/版本、部门隔离、草稿、时间边界及金额精度 |

测试专用的 `app.storage.attachment-root` 必须由 `STAGE7B_TEST_ATTACHMENT_ROOT` 提供。该变化只在本阶段 MySQL 测试类中，不修改生产配置。

## 5. 测试和构建证据

### 5.1 编译与离线测试

| 命令 | 结果 |
|---|---|
| `code/backend/mvnw.cmd test-compile` | `BUILD SUCCESS`；278 个生产源文件、71 个测试源文件、0 编译错误 |
| `mvnw.cmd -Dtest=DepartmentStatisticsContractTests,AdminStatisticsServiceTests,PersonalStatisticsContractTests test` | 15/15 通过，failure 0、error 0、skipped 0 |
| 解析 `src/main/resources/mapper` 下 XML | 11/11 可解析，错误 0 |

15 项离线测试中，部门统计契约 5 项、管理员统计回归 5 项、个人统计回归 5 项。它们是 DB-independent/契约测试，不是 HTTP 或浏览器证据。

### 5.2 真实 MySQL

隔离环境：

- MySQL Community Server 8.0.46；
- 仅绑定 `127.0.0.1:33417`；
- 数据库 `bs_6a7b_test`；
- 独立用户 `bs_6a7b`；
- 临时数据目录位于系统 Temp 的 `bs-6a7b-mysql-32d715a4619847ea8b0934938cbf13d2`；
- 未连接、停止或修改既有 3306 实例；既有 3306 在清理后仍监听。

首次执行在 Spring Context 初始化阶段因缺少 `app.storage.attachment-root` 失败，尚未运行统计用例。这是既有上下文所需测试配置，而非统计 SQL 失败。随后仅给本测试类增加显式隔离附件目录环境变量并重跑：

```text
DepartmentStatisticsMySqlIntegrationTests
Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

两个集成用例实际覆盖：

- 普通用户拒绝；
- 管理员授予/撤销 `DEPARTMENT_MANAGER`；
- 幂等重放不重复审计；
- `authorization_version` 递增；
- 撤销后 Service 立即拒绝；
- 当前部门、其他部门和子部门隔离；
- 申请人当前部门与申请记录部门不一致时仍按申请记录归属；
- 草稿排除；
- 日期起止边界；
- 四类状态和业务类型补零/计数；
- 超过 JavaScript 安全整数范围的 `BIGINT` 金额精确返回。

Flyway 日志显示成功验证 8 个 Migration。数据库历史为 V1、V2、V3、V4、V5、V6、V7、V8，全部 `success=1`，最终版本 V8；查询得到 `V9_COUNT=0`。

测试完成后已通过 root 管理连接正常关闭 33417 实例，确认端口不再监听，并删除仅属于本阶段的临时数据库和附件目录。该临时测试数据不可恢复；未删除任何项目文件或既有数据库数据。

### 5.3 前端

| 命令 | 结果 |
|---|---|
| `npm run typecheck` | 通过 |
| `npm run build` | 通过；1790 个模块转换，部门统计页面 chunk 正常生成 |

DTO 字段、路由、条件导航、日期刷新、错误/空状态和 `BigInt` 金额格式化均进入 TypeScript 和生产构建检查。

### 5.4 未执行的验证

- 未启动完整 Spring Boot + 前端服务，因此没有本阶段新增的真实 HTTP Session/CSRF 请求证据；
- 未执行 Chrome/Playwright，因此没有管理员授予角色后重新登录、菜单显示、页面图表和跨部门负测的真实浏览器证据；
- 未做生产 HTTPS 部署验收。

这些限制不改变 Service 真实 MySQL 数据隔离与聚合结论，但阻止本阶段判定为无保留 `PASS`。后续最小补验应在隔离 V1–V8 环境中完成“管理员授予 → 负责人重新登录 → 查看本部门 → 普通用户/跨部门请求拒绝 → 管理员撤销 → 旧 Session 失效”的真实 HTTP 和 Chrome 闭环。

## 6. V1–V8 与 V9 边界

V1–V8 工作区相对 HEAD 无差异，SHA-256 为：

| Migration | SHA-256 |
|---|---|
| V1 | `64aeabb2ce11adcf953827a7c3ad4f7f04251d7cc3f6019065f9c623bdd92e93` |
| V2 | `a816c16cf9db9c9e09098e2a61e2034dbb4ca1eb6f1297e1587523eac111a664` |
| V3 | `432f697724b60ef0f323bc7e7dbe9d06ecec4d40e089de3e431307aa19be4bd7` |
| V4 | `0b2573004227dd1dfb583ae74c66b6b1805ea8f4678ddcf49cd3cfb73c97f073` |
| V5 | `b48e02ae446dad34aaaa4f945b03fe9a6d1c5dfd0e161d79ccc4d7e73bf0c76f` |
| V6 | `e55556556d05bb2984fb70616822ae4ec1b739ecb49f6381d62d92a6ecce0791` |
| V7 | `9c9370847960ca2a79d5d693b2880c808bf9565af91eeb5cd1cccfc447c08ff4` |
| V8 | `a86b7fb5f9a2b3af8d6624b0fd43b416c88ceacb211257093db32cce9d8cb2fd` |

工作区中原有未跟踪的 `V9__add_organization_management.sql` 未被修改、加载或执行。默认课程资源和本阶段测试均以 V8 为终点。

## 7. 工作区最终状态

报告生成前复核：

- 分支仍为 `master`；
- HEAD 和 `origin/master` 仍为 `749d798b5485598f7a651b9e08f7dea666e1cc1c`；
- 暂存区 0 项；
- tracked 工作区变化 18 项，其中大量为进入本阶段前已有资产；
- 未跟踪文件约 4150 个，包含历史报告、V9 延期资产、E2E 资产及本阶段新增文件；
- 未提交、未推送。

本阶段没有覆盖或清理用户已有变化。特别是 `SecurityConfig.java` 中进入本阶段前已有的通知认证规则仍然保留。工作区中其他附件、授权、Mapper、历史测试和 E2E 变化不属于本阶段，没有被修改以迁就本功能。

## 8. 尚存限制与最终判定

尚存限制：

1. 未执行真实 HTTP 和 Chrome/Playwright 的新增部门统计闭环；
2. “已通过金额”按冻结设计聚合所有业务类型的申请记录金额，不等同于仅报销实付；如教师要求不同口径，需要另行确认，不能静默改变；
3. 部门名称取当前名称，现有数据模型不能还原申请发生时的历史部门名称；部门 ID 归属本身已冻结在申请记录中。

核心授权、部门隔离、提交时间、草稿排除和整数分金额均已在真实 MySQL 下验证，前后端构建通过，Migration 边界保持不变。因缺少本阶段真实 HTTP/浏览器证据，最终状态为：

`PASS_WITH_LIMITATIONS`
