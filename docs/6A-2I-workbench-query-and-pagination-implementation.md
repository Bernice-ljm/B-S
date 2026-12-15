# 6A-2I 工作台查询与分页实施报告

## 1. 最终结论

状态：`PASS_WITH_LIMITATIONS`

本阶段已补齐“我的申请”“我的待办”“我的已办”的服务端筛选、分页、稳定排序和详情入口。三个列表都从服务端认证上下文取得当前用户 ID，列表查询和总数查询使用相同的权限范围及筛选条件。前端没有加载全部记录后本地分页。

后端生产代码编译、8 个定向离线测试、前端 TypeScript 检查、前端生产构建及 11 个 MyBatis XML 解析均通过。按照阶段约束，本轮没有运行 MySQL、应用或浏览器 E2E，因此真实数据库聚合、HTTP 会话隔离和浏览器交互仍需后续隔离环境验收。

## 2. 实施前工作区与 Git 状态

实施前重新观察到：

- Branch：`master`。
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- `origin/master`：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- Ahead/behind：`0/0`。
- 暂存区为空。
- 工作区已有约 260 条历史修改、删除和未跟踪资产，包含 6A-1A 至 6A-2H 的代码、报告、V8/V9 文件和用户资料。本阶段没有清理、覆盖或移动这些资产。

最终检查时，新增本报告后 `git status --short` 条目数为 270。该数量包含全部既有工作区状态，不等于本阶段修改文件数。

## 3. 课程依据与实施前差距

本阶段直接读取了以下两份用户确认的材料：

- 原始任务书：`docs/3240105697-李京蔓-中期设计文档-新版PDF/assignment(2026).pdf`。
- 中期计划书：`docs/3240105697-李京蔓-中期设计文档-新版PDF/06-企业审批系统中期设计文档-完整版.pdf`。

任务书要求提供“我的申请”“我的待办”“已办事项”入口，申请列表按类型、状态、时间、关键词筛选并分页。计划书进一步规定：审批人在本人待办中处理实际分配节点；列表查询由申请主表提供公共字段，采用服务端分页；待办按收到时间排序。

实施前代码事实如下：

1. “我的申请”只支持状态筛选，没有业务类型、关键词和提交时间筛选。
2. 待办 SQL 已以当前用户 `assignee_id` 和 `PENDING` 任务为主体，并同时检查节点、实例和申请状态，但 API 固定返回第一页且前端没有筛选和分页控件。
3. 页面把申请人自己的终态申请 `/applications/completed` 标为“我的已办”。该接口按 `applicant_id` 查询，不能证明当前用户实际审批过这些申请。
4. 数据库已有真实任务处理字段 `workflow_node_tasks.acted_at`，任务状态 `APPROVED/REJECTED` 能表达当前审批人实际完成的节点。
5. 列表详情均可复用 `/applications/{id}` 和既有参与者授权，不需要扩大详情权限。

## 4. 三个入口的调用链

### 4.1 我的申请

调用链：

`ApplicationsView.vue -> applicationsApi.mine -> GET /api/applications/mine -> ApplicationController -> ApplicationPortalService -> ApplicationPortalMapper -> applications/workflow_instances/current node`

查询主体固定为 `applications.applicant_id = 当前 Session 用户 ID`。管理员进入个人工作台时仍只看到自己发起的申请。

### 4.2 我的待办

调用链：

`TasksView.vue -> applicationsApi.pending -> GET /api/workflow/tasks/pending -> WorkflowTaskController -> WorkflowTaskActionService -> WorkflowWriteMapper -> workflow_node_tasks`

待办必须同时满足：

- `t.assignee_id = 当前 Session 用户 ID`；
- 任务为 `PENDING`；
- 所属节点为 `PENDING`；
- 工作流实例为 `PENDING`；
- 申请为 `IN_APPROVAL`；
- 实例的 `current_node_id` 等于任务所属节点。

该组合排除已处理、撤回后取消、失效节点和其他审批人的任务。

### 4.3 我的已办

调用链：

`TasksView.vue -> applicationsApi.completedTasks -> GET /api/workflow/tasks/completed -> WorkflowTaskController -> WorkflowTaskActionService -> WorkflowWriteMapper -> workflow_node_tasks`

已办以当前用户实际处理的任务行为主体：`assignee_id = 当前用户`、状态为 `APPROVED/REJECTED`、`acted_at IS NOT NULL`。原 `/applications/completed` 仍作为申请人终态申请兼容接口保留，但前端不再把它当成审批已办。

已办列表采用“一个已处理审批节点一行”的粒度。同一用户若在同一申请中实际处理多个节点，会展示多行并保留各自节点、结果和时间；这不是 JOIN 重复，也不会丢失节点信息。

## 5. 查询契约

| 入口 | 筛选字段 | 时间口径 | 默认排序 | 行粒度 |
|---|---|---|---|---|
| 我的申请 | 状态、业务类型、编号/标题关键词、提交日期 | `applications.submitted_at` | `created_at DESC, id DESC` | 一份申请一行 |
| 我的待办 | 业务类型、申请人姓名/用户名、编号/标题关键词、进入待办日期 | `workflow_node_tasks.created_at` | `created_at DESC, task id DESC` | 一个当前有效任务一行 |
| 我的已办 | 业务类型、处理结果、编号/标题关键词、处理日期 | `workflow_node_tasks.acted_at` | `acted_at DESC, task id DESC` | 一个已处理任务一行 |

### 5.1 日期边界

时间筛选必须同时提供起止日期，起始边界包含当天零点，结束边界转换为下一日零点的开区间。因此结束日期当天的数据不会遗漏。倒序或缺少一端的范围返回稳定查询错误。

“我的申请”使用提交时间，草稿的 `submitted_at` 为 `NULL`，有提交日期筛选时草稿自然排除。页面不把 `created_at` 显示成提交时间。

### 5.2 分页和排序

- API 页码从 0 开始，默认 `page=0`、`size=20`。
- `page` 不得为负；`size` 范围为 1 至 100。
- 前端提供 10、20、50 三种每页数量，显示总记录数。
- 筛选查询、重置或每页数量变化均回到第一页。
- 后端没有接收任意排序表达式，三个查询只使用固定字段，并以唯一 ID 作为次级排序条件。

## 6. 权限与 SQL 正确性

### 6.1 用户隔离

三个 Controller 均从 `CurrentUser` 获取用户 ID，不接收客户端 `userId`：

- 我的申请使用该 ID 约束 `applicant_id`。
- 我的待办使用该 ID 约束 `assignee_id`。
- 我的已办使用该 ID 约束已处理任务的 `assignee_id`。

管理员角色没有个人工作台绕过分支。修改筛选参数不能改变查询主体。

### 6.2 总数与列表一致性

每个入口都有独立 `COUNT` 与列表 SQL。离线契约测试逐项断言两者同时包含相同的用户范围、类型、关键词、时间和状态条件。分页只应用于列表 SQL，总数不受 `LIMIT/OFFSET` 影响。

### 6.3 重复与分页

- 我的申请从 `applications` 主表计数；列表只左连接唯一的工作流实例和当前节点，不连接任务或附件，不会因一对多关系重复申请。
- 待办和已办以任务主键为行粒度。每个任务只连接一个节点、实例、申请和申请人，不使用审批历史的一对多连接。
- 已办列表明确保留同一申请的不同处理节点，不使用 `DISTINCT` 抹掉合法处理记录。

所有查询均为只读事务，没有改变申请、任务、快照、日志或通知。

## 7. 前端行为

### 7.1 我的申请

页面提供状态、四类业务、编号/标题、提交起止日期筛选，展示申请编号、标题、类型、状态、当前节点、真实提交时间和金额。草稿提交时间显示 `-`。详情、编辑、删除、撤回和终态复制继续复用现有行为。

### 7.2 我的待办与我的已办

导航增加独立的“我的待办”和“我的已办”入口：

- `/tasks/pending`：展示当前有效任务、申请人、节点、任务状态和进入待办时间。
- `/tasks/completed`：展示当前用户实际处理的节点、通过/驳回结果和处理时间。
- `/tasks` 保留为兼容入口并重定向到 `/tasks/pending`。

两个入口复用同一页面组件和分页契约，但向后端发送不同的筛选字段。点击待办进入既有详情及审批区域，点击已办进入相同详情查看审批历史。页面包含加载、空结果和错误状态。

## 8. 修改文件与原因

### 8.1 后端生产代码

- `ApplicationController.java`：接收本人申请类型、关键词和提交日期参数。
- `ApplicationPortalService.java`：校验查询参数并统一构造左闭右开日期范围。
- `ApplicationPortalMapper.java`、`ApplicationPortalMapper.xml`：本人申请列表和总数同步增加筛选条件。
- `WorkflowTaskController.java`：扩展待办参数并新增真实已办端点。
- `WorkflowTaskActionService.java`：校验待办/已办分页、类型、结果、关键词和日期参数。
- `WorkflowWriteMapper.java`、`WorkflowWriteMapper.xml`：实现待办筛选、真实已办查询和同条件计数。
- `PendingWorkflowTask.java`：补充申请人、任务状态和明确的任务创建时间字段。
- `HandledWorkflowTask.java`、`HandledTaskPage.java`：定义已办节点响应。
- `WorkflowTaskActionException.java`、`GlobalExceptionHandler.java`：将非法查询稳定映射为 `422`。

### 8.2 前端

- `api/applications.ts`、`api/types.ts`：三个入口的筛选 DTO、分页响应和任务类型。
- `ApplicationsView.vue`：本人申请完整筛选、分页、状态及时间展示。
- `TasksView.vue`：待办/已办筛选、分页、空态、错误态和详情跳转。
- `router/index.ts`、`AppLayout.vue`：增加两个独立入口并保留旧路径重定向。

### 8.3 测试

- `ApplicationWorkbenchQueryTests.java`：本人范围、参数传递、日期上界和不完整范围拒绝。
- `WorkflowTaskWorkbenchQueryTests.java`：待办当前审批人范围、已办实际处理范围、结果枚举和分页参数。
- `WorkbenchMapperContractTests.java`：列表与总数 SQL 条件一致、有效待办链、已办任务和稳定排序。

## 9. 验证结果

| 检查 | 实际结果 |
|---|---|
| 后端生产编译：`mvnw.cmd -o "-Dmaven.test.skip=true" compile` | `PASS`，271 个生产源文件编译成功 |
| 本阶段定向测试 | Discovered 8 / Executed 8 / Passed 8 / Failed 0 / Errors 0 / Skipped 0 |
| 前端 TypeScript：`npm run typecheck` | `PASS` |
| 前端生产构建：`npm run build` | `PASS`，1780 个模块完成转换 |
| MyBatis XML 解析 | `PASS`，11/11 |
| 全量后端 `test-compile` | `FAILED`，既有 7 条编译错误 |
| Migration SHA-256 | `PASS`，V1–V9 与冻结值一致 |
| 差异格式检查 | `PASS` |

定向测试通过离线 Maven classpath、`javac` 和本机 Maven 缓存中的 JUnit Platform 1.12.2 launcher 执行，没有安装或下载依赖。Mockito 输出了未来 JDK 动态 agent 行为的警告，不影响本次 8 个测试结果。

### 9.1 全量测试编译阻断

全量 `test-compile` 仍只有此前阶段记录的 7 条错误：

1. `AttachmentTestLauncher` 缺少 Maven 测试编译范围内的 JUnit Platform Launcher，产生 6 条错误。
2. `ResourceAuthorizationServiceTests` 调用已不存在的 `loadAttachment(long)`，产生 1 条错误。

错误列表没有本阶段新增测试。本阶段没有修改 `pom.xml` 或无关历史测试来绕过该问题。

## 10. Migration 哈希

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

V8 和 V9 在当前工作区原本就是未跟踪文件。本阶段没有修改任何 Migration，普通课程实现仍不引用 V9。

## 11. 未执行验证与限制

以下项目按本阶段硬性约束未执行：

- 真实 MySQL 查询结果、执行计划和索引使用情况；
- Spring 应用启动、真实 Session 和 HTTP 权限测试；
- 浏览器筛选、分页、响应式布局和详情跳转 E2E；
- Docker、WSL、Flyway 或任何数据库操作。

因此最终状态不能判为 `PASS`。后续真实数据库验收应重点检查：结束日期当天的毫秒边界、较大任务表的分页计划、撤回后待办消失、同一审批人处理同一申请多个节点时已办多行展示，以及管理员个人工作台仍只返回本人数据。

已办当前以已处理任务为权威行，并依赖既有事务保证任务状态、`acted_at` 和审批日志同时提交。没有实现任务转办功能；若未来加入转办，已办查询需要重新确认“当前 assignee”与“实际 actor”的字段语义。

## 12. 资产保护与下一阶段

- 未修改 Migration、数据库结构、Docker、WSL、MySQL 或环境配置。
- 未执行 Git 暂存、提交或推送；暂存区仍为空。
- 未执行 `reset`、`checkout`、`restore`、`clean`、`stash`。
- 未改变采购、差旅、报销校验、审批路径、审批人解析或历史快照。

下一阶段课程要求仍包括：6A-2J 的个人/待办统计及负责人授权部门统计、部门与系统配置最低管理能力，以及最终隔离 MySQL、浏览器 E2E、V1–V8 Docker 部署、演示数据、使用手册和演示视频验收。
