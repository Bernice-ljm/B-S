# 6A-2A 公共业务生命周期实施报告

**阶段结论：`PASS_WITH_LIMITATIONS`**  
本阶段实施了草稿与已办申请生命周期的后端 API、前端操作入口和非数据库测试。前端类型检查/生产构建及 5 项隔离单元测试通过。没有执行 Maven 全套测试、真实 MySQL 并发验收或浏览器 E2E，因此不能判定完整 `PASS`。

## 1. 范围与实施前基线

本阶段依据原始课程任务和现有 6A-2A 任务边界，增加草稿保存、编辑、删除、提交入口、申请人撤回、申请人终态已办列表、终态复制为独立草稿等能力。工作流提交仍调用既有 `WorkflowSubmissionService`，审批人解析、提交快照和审批动作没有重写。

实施前 Git 观察结果：分支 `master`，HEAD `16907d8805ccc8121737cc4243f0047148e26fe7`，`origin/master` 与 HEAD 一致，暂存区为空。工作区原已存在 35 个修改、2 个删除和 149 个未跟踪路径；这些资产按原状保留。本阶段只在既有源文件上做必要改动，并新增本报告、生命周期实现和单元测试；未清理其他改动。

已读取任务所指课程作业 PDF 的项目副本并核对 V1 表结构。V1 已有 `applications.status`、`row_version`、`source_application_id`、`submitted_at`，并支持 `WITHDRAWN`；工作流实例支持 `WITHDRAWN`，节点和任务支持 `CANCELLED`。因此本阶段没有新增或修改任何 Migration，也没有执行 V9。

## 2. 实现内容

### 后端

- 新增 `ApplicationLifecycleService`，负责版本受控的草稿编辑/删除、复制和撤回事务。
- 新增 `WithdrawApplicationRequest` 与 `WithdrawApplicationResult`。撤回要求申请人身份、预期申请版本和幂等键。
- 新增 `GET /api/applications/completed`：按当前申请人查询终态申请，支持分页、终态、类型和编号/标题关键字筛选。
- 扩展 `GET /api/applications/mine` 的状态筛选；列表响应增加 `rowVersion` 和工作流完成时间。
- 新增 `PUT /api/applications/{id}/procurement`、`PUT /api/applications/{id}/custom`，只在申请人拥有、草稿状态和版本匹配时更新。
- 新增 `DELETE /api/applications/{id}?expectedDraftVersion=...`。按业务类型清除草稿专属明细，再删除草稿；整个操作位于事务中。已提交申请不满足状态条件。
- 新增 `POST /api/applications/{id}/withdraw`。在与审批动作相同的“申请 → 流程实例 → 节点 → 任务”顺序下锁定并重新检查状态/版本；在同一事务中取消活动任务、当前及等待节点，结束流程实例和申请，写 `WITHDRAW` 审批日志并完成 `WITHDRAW_APPLICATION` 幂等记录。审批和撤回竞争时，先取得申请行锁的一方可完成状态转换；另一方读取到终态后返回冲突，不会保留第二个成功结果。
- 新增 `POST /api/applications/{id}/copies`。仅允许申请人复制自己已完成、驳回或撤回的申请。新申请使用新编号和 ID、当前部门、`DRAFT` 状态及 `source_application_id` 关联；只复制白名单业务字段，不复制工作流实例、节点、待办、审批日志或幂等记录。自定义模板会在当前部门重新确认仍可用。
- 创建 API 返回 `201`；删除成功返回 `204`。状态/版本冲突统一映射为 `409`，请求校验错误为 `422`，所有写请求沿用项目现有 CSRF 机制。

关键文件：

- `code/backend/src/main/java/edu/zju/approval/application/web/ApplicationLifecycleService.java`
- `code/backend/src/main/java/edu/zju/approval/application/web/ApplicationController.java`
- `code/backend/src/main/java/edu/zju/approval/application/web/ApplicationPortalService.java`
- `code/backend/src/main/java/edu/zju/approval/application/web/ApplicationPortalMapper.java`
- `code/backend/src/main/resources/mapper/application/ApplicationPortalMapper.xml`
- `code/backend/src/main/java/edu/zju/approval/workflow/write/WorkflowWriteMapper.java`
- `code/backend/src/main/resources/mapper/workflow/WorkflowWriteMapper.xml`
- `code/backend/src/main/java/edu/zju/approval/web/GlobalExceptionHandler.java`

### 前端

- 扩展“我的申请”列表，增加全部/草稿/审批中/申请人已办视图、筛选、分页、草稿编辑/删除、申请撤回及终态复制操作。
- 新建/编辑页增加“保存草稿”和“保存并提交”；编辑时回填已有采购或自定义申请数据，并沿用原提交 API。
- 申请详情显示申请人归属，申请人可从详情编辑/删除草稿、撤回审批中申请、复制终态申请；审批人原有审批入口保留。
- 所有操作使用真实 API 和 CSRF Header，没有新增 Mock 数据。

关键文件：

- `code/frontend/src/api/applications.ts`
- `code/frontend/src/api/types.ts`
- `code/frontend/src/views/ApplicationsView.vue`
- `code/frontend/src/views/NewApplicationView.vue`
- `code/frontend/src/views/ApplicationDetailView.vue`

## 3. 状态、事务与幂等

草稿更新通过 `applications.row_version` 做乐观并发控制；服务先锁定申请并检查申请人、`DRAFT` 状态和预期版本，再以相同版本条件更新并递增版本。删除同样先锁申请并校验状态/版本，删除业务子项和申请记录处于同一事务，任何外键或写入失败都会回滚。

提交仍使用现有 `SUBMIT_APPLICATION` 幂等机制，不将待办动作幂等规则挪用到申请提交。撤回使用独立操作名 `WITHDRAW_APPLICATION`，幂等记录、状态变化及 `WITHDRAW` 审批日志同事务提交；同键不同申请或版本返回冲突。成功重放返回保存的撤回结果。

审批服务和撤回服务都先锁 `applications`，所以同一申请的审批/撤回状态竞争由数据库行锁串行化。审批成功后申请不再是 `IN_APPROVAL`，撤回失败；撤回成功后待办已 `CANCELLED`，审批失败。日志使用现有 `approval_logs`，保留原有历史记录。

## 4. 测试和静态验证

### 执行结果

| 检查 | Discovered | Executed | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|---:|---:|
| 新增非数据库 JUnit 单元测试 | 5 | 5 | 5 | 0 | 0 | 0 |
| 前端 TypeScript 检查 | 1 项命令 | 1 | 1 | 0 | 0 | 0 |
| 前端生产构建 | 1 项命令 | 1 | 1 | 0 | 0 | 0 |
| 后端选定源文件及新增测试 `javac` 编译 | 1 组 | 1 | 1 | 0 | 0 | 0 |
| 两个变更 MyBatis XML 解析 | 2 | 2 | 2 | 0 | 0 | 0 |

新增单元测试覆盖：非本人不得删除草稿、已提交申请不能通过草稿接口修改、撤回会取消当前任务和等待节点、非申请人不能撤回、终态自定义申请复制为独立草稿且不创建工作流或审批日志。

实际运行：`npm run typecheck`；`npm run build`；使用本机已有 JDK 21 和 Maven 本地缓存依赖编译本阶段选定后端源文件/测试，并通过 JUnit Platform Launcher 直接执行该测试类；用 PowerShell XML 解析器解析 `ApplicationPortalMapper.xml` 与 `WorkflowWriteMapper.xml`。构建第一次指出列表行推断类型不匹配，修正后类型检查及构建通过。

### 未执行

- **未运行 Maven 全量编译/测试**：系统没有 `mvn` 命令，`code/backend/mvnw.cmd` 也不存在；未下载 Maven 或 Wrapper。
- **未运行真实 MySQL 或并发集成测试**：阶段明确禁止连接数据库。行锁竞争语义目前由 SQL/服务代码审查和单元测试覆盖，尚无真实数据库竞争证据。
- **未运行浏览器 E2E**。
- **未运行 Flyway/V1–V8 migration 测试**。

未将上述项目记为通过或跳过测试；均为 `NOT_EXECUTED`。本阶段没有执行 Docker、WSL、Compose、Preflight、Runner 或 Cleanup。

## 5. 限制与风险

1. 当前前端表单只覆盖采购和自定义申请，这是既有新申请 UI 的类型范围。后端删除和复制会按现有 V1–V8 字段处理出差/报销数据，但没有新增其完整编辑表单；复制的出差/报销草稿目前不能经本阶段前端表单编辑并提交。报销凭证附件不复制，若业务校验要求凭证，新副本需要后续附件能力后才能满足提交校验。
2. 审批与撤回竞争的真实 MySQL 并发结果尚未验收。数据库事务和 InnoDB 行锁顺序来自现有实现，但最终验收前应在已批准的隔离测试库执行对应并发集成测试。
3. 本阶段新增单元测试不替代完整既有 ACTIVE 用户审批回归；没有数据库连接，因此审批通过/驳回及已存在任务历史未做端到端回归。
4. 终态复制只复制无附件的业务数据，不复制快照/决策结果；重新提交由既有引擎重新校验并生成新快照和审批人。

## 6. 修改文件清单

本阶段修改的既有文件：

- 后端：`ApplicationController.java`、`ApplicationCreateRow.java`、`ApplicationDetailHeader.java`、`ApplicationDetails.java`、`ApplicationPortalException.java`、`ApplicationPortalMapper.java`、`ApplicationPortalService.java`、`ApplicationSummary.java`、`WorkflowWriteMapper.java`、`GlobalExceptionHandler.java`、`ApplicationPortalMapper.xml`、`WorkflowWriteMapper.xml`。
- 前端：`applications.ts`、`types.ts`、`ApplicationsView.vue`、`NewApplicationView.vue`、`ApplicationDetailView.vue`。

本阶段新增文件：

- `ApplicationLifecycleService.java`、`WithdrawApplicationRequest.java`、`WithdrawApplicationResult.java`。
- `ApplicationLifecycleServiceTests.java`。
- 本报告。

没有修改 V1–V9 SQL、构建配置、应用配置、现有用户文档或既有测试文件。工作区原本存在其他 6A-1A/6A-1B、V9、3B 文件的修改、删除及未跟踪状态；它们没有被清理或覆盖。未执行 Git 暂存、提交、推送、重置、清理、切换、还原或暂存保存操作。

## 7. 最终判定

**`PASS_WITH_LIMITATIONS`**：采购/自定义草稿与申请人生命周期 API/UI 已实现，现有提交引擎复用；5/5 新增无数据库单元测试、前端类型检查/构建通过。全量 Maven、MySQL 并发回归、浏览器 E2E 未执行；出差/报销前端编辑及附件复制受范围限制，因此仍需在后续阶段补齐或明确该阶段只验收采购/自定义表单的交互链路。

V9 仍保持 `BLOCKED`；本阶段没有连接数据库、执行 Flyway 或 Migration，也没有修改 Migration。未提交或推送任何 Git 变更。
