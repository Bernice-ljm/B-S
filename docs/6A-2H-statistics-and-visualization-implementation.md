# 6A-2H 统计与图表功能实施报告

## 1. 最终结论

状态：`PASS_WITH_LIMITATIONS`

本阶段已实现管理员全局统计 API 和管理端统计页面。页面中的申请总量、状态、业务类型、审批任务、部门业务量、已通过金额和月趋势均来自后端聚合查询，没有使用前端静态业务数字。后端生产代码编译、统计单元测试、前端 TypeScript 检查和生产构建均通过。

本阶段按约束没有连接真实数据库、启动应用、执行 Flyway、Docker、WSL 或浏览器 E2E。因此，聚合 SQL 在 MySQL 8 上的真实结果、管理员会话下的完整 HTTP 响应和图表浏览器交互仍待隔离环境验收。原始任务书还要求个人/待办统计和负责人按授权查看本部门统计；本阶段按任务边界只提供 `SYSTEM_ADMIN` 全局统计，这两类授权范围统计仍是课程必做缺口。

## 2. 实施前现状及代码依据

### 2.1 课程与设计依据

本阶段直接读取了 `docs/3240105697-李京蔓-中期设计文档-新版PDF/assignment(2026).pdf`。原始任务书第 3 页要求：

- 提供个人申请和待办统计；
- 负责人按权限查看本部门各类申请数量、状态分布和审批通过金额；
- 明确统计口径，例如按提交时间统计已通过金额，不把草稿、驳回金额计入已通过金额；
- 至少提供一种图表或直观统计展示。

中期设计文档将通知与统计定义为对申请和工作流数据的只读查询，并要求财务或部门统计不能仅凭角色自动扩大数据范围。6A-2A、2C、2D、2E、2F、2G 的现有代码提供了申请生命周期、采购、差旅、报销、模板和通知数据来源，本阶段没有改变这些业务规则。

### 2.2 实施前代码事实

- 没有统计 Controller、Service、API、管理页面或静态统计占位。
- `applications` 已保存 `application_type`、`status`、`department_id`、`total_amount_minor`、`submitted_at` 和 `created_at`。
- 申请类型受 V1 约束为 `PROCUREMENT`、`TRAVEL`、`REIMBURSEMENT`、`CUSTOM`。
- V2 后申请状态为 `DRAFT`、`IN_APPROVAL`、`APPROVED`、`REJECTED`、`WITHDRAWN`，没有独立 `COMPLETED` 状态。
- `workflow_node_tasks` 的状态为 `PENDING`、`APPROVED`、`REJECTED`、`CANCELLED`。
- `applications.department_id` 直接引用部门；V1 已有按部门、类型、状态和提交时间组成的索引。
- `/api/admin/**` 已由 Spring Security 限制为 `SYSTEM_ADMIN`，既有管理 Service 还会实时检查用户、角色和角色状态。
- 前端依赖只有 Vue 3、Vue Router、Element Plus 和 Axios，没有 ECharts、Chart.js 或 D3。

## 3. 实际实现

### 3.1 后端接口

新增只读接口：

`GET /api/admin/statistics?from=YYYY-MM-DD&to=YYYY-MM-DD`

接口返回稳定 DTO，包含：

- `scope`：筛选范围、趋势范围、时间字段和部门口径；
- `applications`：总数、草稿、审批中、已通过、已驳回、已撤回；
- `applicationTypes`：四类申请数量；
- `applicationStatuses`：五种申请状态数量；
- `approvalTasks`：任务总数、待处理、通过、驳回、取消和人工已处理；
- `departments`：各部门申请量、审批中、已通过、已驳回、已撤回和已通过金额；
- `monthlyTrend`：每月提交总数及四类业务数量。

日期参数必须同时提供。服务端拒绝倒序范围和跨越超过 24 个自然月的范围。没有日期参数时，总体等聚合返回全量数据，趋势返回最近 12 个自然月；指定日期时，所有聚合按该范围内的 `submitted_at` 查询。

### 3.2 权限边界

权限采用两层校验：

1. `SecurityConfig` 的 `/api/admin/**` 规则要求会话包含 `SYSTEM_ADMIN`。
2. `AdminStatisticsService` 在每次查询前重新读取 `users`、`user_roles` 和 `roles`，要求用户与角色均为 `ACTIVE`。

部门筛选不是授权条件，接口也没有接受客户端指定全局/部门数据范围的参数。普通用户不能通过参数扩大范围。`SYSTEM_ADMIN` 只获得本管理统计端点的访问权；本阶段没有改变其采购、差旅、报销正文或附件权限。

### 3.3 前端统计页

新增 `/admin/statistics` 路由和管理员导航入口。页面包含：

- 六张申请总体指标卡；
- 业务类型水平条形图；
- 申请状态水平条形图；
- 审批任务独立指标；
- 部门业务量条形对比和状态/金额表格；
- 按月提交的 SVG 趋势图；
- 开始/结束日期筛选、重置、加载、错误和空数据状态；
- 页面可见的统计口径说明。

项目没有现成图表库，且任务禁止安装依赖，因此条形图使用 CSS，趋势使用原生 SVG。所有长度、点位和表格值均由 API 响应计算；空数据展示 `ElEmpty`，没有填入样例趋势。

## 4. 统计指标与口径

| 指标 | 统计对象 | 时间与状态口径 | 重复计数控制 |
|---|---|---|---|
| 申请总数/状态 | `applications` 行 | 无筛选时包含草稿和所有终态；有筛选时按 `submitted_at`，草稿自然排除 | 只查询申请表，不连接任务 |
| 业务类型 | `applications.application_type` | 与申请总体使用同一范围 | 按申请行分组，四类补零 |
| 待审批任务 | `workflow_node_tasks.status=PENDING` | 日期筛选通过所属申请的 `submitted_at` | 统计任务行，不描述为申请数 |
| 已处理任务 | 任务状态 `APPROVED + REJECTED` | `CANCELLED` 单列，不算人工已处理 | 每个任务只按一个状态计数 |
| 部门业务量 | `applications.department_id` | 与申请总体使用同一范围 | 先按申请部门聚合，部门左连接保留零值 |
| 已通过金额 | `status=APPROVED` 的 `total_amount_minor` | 日期筛选按申请提交时间；不含草稿、审批中、驳回和撤回 | MySQL 整数分 `SUM`，API 以十进制字符串返回 |
| 月趋势 | `submitted_at` 非空申请 | 无筛选时最近 12 个自然月；有筛选时为所选月份 | 按申请行和月份分组，服务层只补零月 |

### 4.1 状态边界

`APPROVED` 是当前申请模型的最终完成状态。本阶段没有重复增加一个“已完成”计数，也没有把流程实例状态或任务状态当成申请状态。

撤回申请计入全量总数和 `WITHDRAWN` 分组，但不计入已通过金额。当前结构没有应用软删除字段；草稿删除为物理删除后不会出现在统计中。

### 4.2 部门归属

部门统计使用申请记录上的 `applications.department_id`，不连接 `users.department_id`。因此用户后来调整当前部门不会使既有申请迁移到新部门。

这个字段在创建草稿时写入，并非独立的“提交时部门快照”。若用户在草稿创建后、正式提交前调整部门，V1–V8 无法精确还原提交时部门。部门 ID 保持历史引用，展示名称来自当前 `departments.name`，部门改名会反映为当前名称。页面和 DTO 均声明了这一口径。

### 4.3 时间范围

正式申请和金额统计只使用 `submitted_at`，没有把草稿 `created_at` 当作提交时间。日期上界转换为下一日零点的开区间，包含用户选择的结束日期；默认最近 12 个月窗口按 `Asia/Shanghai` 业务时区确定。服务端最多返回 24 个自然月，避免无限范围图表和过大的聚合请求。

## 5. 数据查询与正确性措施

- 所有指标由 `JdbcTemplate` 在服务端执行 `COUNT`、条件 `SUM` 和 `GROUP BY`，没有读取全部业务明细到 Java 或浏览器汇总。
- 申请总量、状态和类型直接查询 `applications`，不会因一份申请有多个节点或任务而重复。
- 审批任务通过 `task -> instance node -> instance -> application` 关联，只用于任务指标及其提交时间范围，不参与申请总数。
- 部门已通过金额保持数据库整数分语义，后端转换为十进制字符串；前端用 `BigInt` 拆分元和分，避免浮点累计。
- 无数据聚合返回零，缺少的类型、状态和月份由服务层按固定维度补零；补零不会制造非零业务量。
- 查询为只读事务，不修改申请、工作流、通知或管理审计数据。

## 6. 修改文件清单

| 文件 | 本阶段修改原因 |
|---|---|
| `code/backend/src/main/java/edu/zju/approval/statistics/AdminStatisticsModels.java` | 定义稳定统计响应 DTO |
| `code/backend/src/main/java/edu/zju/approval/statistics/AdminStatisticsService.java` | 管理员实时校验、参数校验和服务端聚合 |
| `code/backend/src/main/java/edu/zju/approval/statistics/AdminStatisticsController.java` | 暴露只读管理员统计接口 |
| `code/backend/src/test/java/edu/zju/approval/statistics/AdminStatisticsServiceTests.java` | 覆盖范围校验、权限变化和零值补齐 |
| `code/frontend/src/api/statistics.ts` | 定义前后端一致的统计 DTO 和 API 调用 |
| `code/frontend/src/views/admin/AdminStatisticsView.vue` | 实现指标、图表、表格、筛选和页面状态 |
| `code/frontend/src/router/index.ts` | 增加 `/admin/statistics` 管理员路由；本阶段只增加一条路由 |
| `code/frontend/src/layouts/AppLayout.vue` | 增加“统计分析”管理员导航；本阶段只增加一个入口 |
| `docs/6A-2H-statistics-and-visualization-implementation.md` | 本报告 |

仓库在本阶段前已有大量修改和未跟踪资产。上表仅列本阶段实际增量，不把这些历史资产归入本阶段。

## 7. 测试与验证结果

| 检查 | 命令/方式 | 结果 |
|---|---|---|
| 后端生产编译 | `mvnw.cmd -o "-Dmaven.test.skip=true" compile` | `PASS`，269 个源文件编译成功 |
| 统计选定测试 | 离线生成测试 classpath，`javac` 编译统计测试，JUnit Platform 1.12.2 launcher 从本机 Maven 缓存临时注入 JShell | `PASS`，Discovered 5 / Executed 5 / Passed 5 / Failed 0 / Errors 0 / Skipped 0 |
| 前端类型检查 | `npm run typecheck` | `PASS` |
| 前端生产构建 | `npm run build` | `PASS`，1779 个模块转换，含统计页产物 |
| 全量测试编译 | `mvnw.cmd -o test-compile` | `FAILED`，7 个既有编译错误 |
| MyBatis XML | 使用禁用 DTD 的 .NET XML Reader 解析全部 Mapper XML | `PASS`，11/11 |
| Migration 哈希 | `Get-FileHash -Algorithm SHA256` | `PASS`，V1–V9 均与冻结值一致 |
| 本阶段差异格式 | `git diff --check` 加新增文件尾随空白检查 | `PASS` |

首次后端编译命令中的未加引号 `-D` 参数被 Windows PowerShell 解释为错误生命周期，Maven 没有进入编译；改用带引号的同一离线参数后编译通过。该次命令解析失败不计为代码测试失败。

### 7.1 选定测试覆盖

- 仅提供一个日期边界时，在访问数据库前拒绝请求；
- 倒序范围和超过 24 个自然月的范围被拒绝；
- 操作者的有效 `SYSTEM_ADMIN` 资格变化后拒绝查询；
- 缺失业务类型和状态维度返回稳定零值；
- 月趋势补齐缺失月份且不生成非零活动。

### 7.2 全量测试编译的既有阻断

全量 `test-compile` 的 7 条错误与 6A-2D 至 6A-2G 已记录结果一致：

1. `AttachmentTestLauncher` 直接引用未进入 Maven 测试编译依赖的 JUnit Platform Launcher，产生 6 条错误。
2. `ResourceAuthorizationServiceTests` 调用已不存在的 `loadAttachment(long)`，产生 1 条错误。

错误列表没有本阶段统计类。本阶段没有修改 `pom.xml`、历史测试或授权代码来绕过该阻断。统计选定测试仅向实际测试进程临时加入本机已缓存的 JUnit Platform 1.12.2 launcher，没有安装或下载依赖。

### 7.3 未执行项目

以下项目依据本阶段约束为 `NOT_EXECUTED`：

- MySQL 真实聚合结果和查询计划；
- Spring 应用启动及真实 Session/HTTP 权限验收；
- Flyway 和任何数据库写操作；
- Docker、WSL 和容器操作；
- 浏览器 E2E、视觉尺寸和交互验收；
- 采购、差旅、报销、审批和通知的真实数据库回归。

这些项目没有被描述为通过。

## 8. 回归与兼容性检查

- 统计代码只读 V1–V8 已有表，没有改变采购、差旅、报销的创建、提交、审批、撤回或复制规则。
- 没有修改工作流推进、审批日志或通知写入代码；审批任务只用于只读计数。
- 没有修改模板管理接口或页面。
- 生产后端整体编译通过，前端整体类型检查和构建通过，表明新增路由、API 类型和页面引用能与现有代码共同编译。
- 全部 11 个 MyBatis XML 能解析；本阶段没有新增或修改 Mapper XML。
- V1–V9 文件哈希保持不变。本阶段普通课程实现仍只依赖 V1–V8，没有引用 V9 表或字段。

真实数据库事务和浏览器回归未执行，不能据此宣称运行时无回归。

## 9. Migration 哈希

| Migration | SHA-256 |
|---|---|
| V1 | `64AEABB2CE11ADCF953827A7C3AD4F7F04251D7CC3F6019065F9C623BDD92E93` |
| V2 | `A816C16CF9DB9C9E09098E2A61E2034DBB4CA1EB6F1297E1587523EAC111A664` |
| V3 | `432F697724B60EF0F323BC7E7DBE9D06ECEC4D40E089DE3E431307AA19BE4BD7` |
| V4 | `0B2573004227DD1DFB583AE74C66B6B1805EA8F4678DDCF49CD3CFB73C97F073` |
| V5 | `B48E02AE446DAD34AAAA4F945B03FE9A6D1C5DFD0E161D79CCC4D7E73BF0C76F` |
| V6 | `E55556556D05BB2984FB70616822AE4EC1B739ECB49F6381D62D92A6ECCE0791` |
| V7 | `9C9370847960CA2A79D5D693B2880C808BF9565AF91EEB5CD1CCCFC447C08FF4` |
| V8 | `A86B7FB5F9A2B3AF8D6624B0FD43B416C88CEACB211257093DB32CCE9D8CB2FD` |
| V9 | `EC36E5F2F6C3EE9BB208BEDA9705EEB0DE9F3F4DFE995BA4477986F6DB057D7C` |

## 10. 剩余课程要求与限制

### 10.1 统计范围限制

- 原始任务书要求的个人申请/本人待办统计尚无专用页面。
- 部门负责人按授权查看本部门统计尚未实现。当前权限模型能判断审批任务归属，但尚未形成可靠的“可统计部门集合”授权契约。本阶段没有把 `DEPARTMENT_MANAGER` 角色直接等同于任意部门数据范围。
- 财务审批人授权范围统计尚未实现，且不能仅凭 `FINANCE_APPROVER` 自动获得全部财务数据。
- 真实 MySQL 聚合和性能尚未验收。现有索引可作为基础，但最终查询计划需在隔离数据库中观察。
- 没有可靠的独立提交时部门名称快照；部门统计口径受第 4.2 节限制。

### 10.2 其他课程必做项简要盘点

- 我的申请、待办、已办需要最终复核类型、状态、时间、关键词筛选与分页；尤其已办结果和完整历史仍需以当前代码重新验收。
- 部门基础管理、用户/角色管理和系统配置需要按任务书最低范围完成度复核；V9 的完整组织岗位模型不是完成这些最低要求的前提。
- 采购、差旅、报销已进入当前统一申请表并被本阶段四类统计覆盖；运行时数据正确性仍待真实数据库验收。
- 最终还需要 V1–V8 隔离数据库验收、浏览器 E2E、可复现 Docker 部署、演示数据、实验报告、使用手册和演示视频。
- 累计预算预警和 `HARD_LIMIT` 不是原始任务书列出的基础必做项，可继续作为增强功能，不应阻断当前课程主线。

下一阶段最值得完成的是申请/待办/已办筛选分页和个人/授权部门统计缺口，然后进入隔离数据库与浏览器级综合验收。部门授权统计在实现前应先明确最小数据范围来源，不能复用管理员全局权限替代。

## 11. Git 与资产保护

- Branch：`master`。
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- `origin/master`：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- Ahead/behind：`0/0`。
- 暂存区：空，本阶段没有改变暂存区。
- 实施后 `git status --short` 共 260 条，包含本阶段前已经存在的大量修改、删除和未跟踪资产；这些资产未被清理、覆盖或移动。
- 未执行 `git add`、`commit`、`push`、`reset`、`checkout`、`restore`、`clean` 或 `stash`。
- 未修改任何 Migration、数据库结构、Docker 配置或测试环境配置。

## 12. 任务问题逐项回答

1. **是否实现真实后端统计：**是。页面数据来自 `/api/admin/statistics` 的数据库聚合查询，不是前端静态数字。
2. **状态、类型、部门和趋势是否准确：**代码口径相互一致，并避免任务 JOIN 重复申请；离线编译和单元测试通过。真实 MySQL 结果尚未执行，最终准确性仍需运行时验收。
3. **部门归属和提交时间口径：**已明确。部门使用 `applications.department_id`，名称取当前部门名；正式统计使用 `submitted_at`，不把草稿创建时间当提交时间。
4. **管理员权限是否由服务端验证：**是。Security 路由校验和 Service 实时管理员资格校验同时生效。
5. **图表是否使用后端数据：**是。CSS 条形图、部门表格和 SVG 趋势均使用 API 响应，空数据不生成样例数字。
6. **采购、差旅、报销是否纳入：**是，同时保留 `CUSTOM`；类型受数据库约束，四类固定补零。
7. **还剩哪些明确必做项：**个人/待办统计、授权部门统计、列表筛选分页复核、部门和系统配置最低管理范围，以及最终数据库、E2E、Docker、文档和演示验收。
8. **下一阶段建议：**先补齐筛选分页和按本人/授权部门的数据范围统计，再执行隔离环境综合验收；不扩展为 BI 平台。

