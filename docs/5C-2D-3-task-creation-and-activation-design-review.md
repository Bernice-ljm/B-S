# 5C-2D-3 审批任务创建与激活机制设计审查

## 1. 审查结论

原审查结论：`READY_WITH_LIMITATIONS`。

当前复审结论（2026-12-05）：`PASS`。

当前代码已经具备进入受控实现阶段所需的主要构件：版本化流程定义、固定流程与已发布模板解析、唯一审批人 Resolver、流程实例/节点/任务领域状态、审批人快照表、幂等记录表、行锁与条件更新 Mapper，以及经过真实 MySQL 验证的数据库约束。证据包括：

- `WorkflowDefinitionResolver.resolveForNewSubmission` 能区分固定流程与自定义模板版本（`WorkflowDefinitionResolver.java:22-41`）。
- `DefaultApproverResolver` 已实现唯一 PRIMARY、资格、自审批与结构化失败规则，并保持只解析不写库（`DefaultApproverResolver.java:15-39,62-87`）。
- `workflow_instances`、`workflow_instance_nodes`、`workflow_node_tasks`、`workflow_node_assignees`、`idempotency_records` 和 `approval_logs` 已存在（`V1__init_schema.sql:368-489`；`V3__add_workflow_node_assignee_snapshots.sql:16-67`）。
- `WorkflowWriteMapper` 已提供固定顺序加锁、条件状态更新、任务与幂等记录写入的部分能力（`WorkflowWriteMapper.java:17-44`）。

限制集中在用例编排层和创建型写入能力：

1. 当前未发现申请提交、审批、驳回或节点推进的 Controller/Application Service；生产代码也没有调用流程定义 Resolver、审批人 Resolver 或写 Mapper。
2. `WorkflowWriteMapper` 缺少流程实例、节点、审批人快照、审批日志的插入方法，现状不能持久化一条完整提交路径。
3. 领域模型允许 `WAITING` 节点没有任务，但 `WorkflowNode.activate()` 要求任务已经存在；设计文档则要求后续节点激活时再创建任务。下一阶段必须统一为“提交时冻结全部审批人快照，只为首个适用节点创建任务；后续节点激活时创建任务”。
4. `rule_snapshot` 是 JSON 列，但当前没有生产序列化器或固定 schema；若只保存模板版本 ID，不能证明规则语义已经冻结。
5. 已发布模板当前只有读取和状态校验，未发现阻止原位修改/删除的生产写服务或数据库约束。运行态必须只依赖实例节点快照，不能重新读取模板节点决定路径。

上述问题应作为下一阶段实现内容和验收门，不要求在本次只读审查中先修改代码，因此结论不是 `BLOCKED`。

## 2. 审查范围与方法

本次只读取阶段报告、Java、MyBatis XML、Flyway SQL、测试和设计文档，并使用只读 Git/文本搜索建立调用与约束地图。没有运行 Maven、Flyway、数据库或 Docker，没有修改源码、测试、迁移或配置。

结论采用三类标记：

- **当前代码事实**：由现有文件、类、方法或数据库约束直接证明。
- **设计推断**：由多个现有构件组合后得到，但尚无生产用例证明。
- **建议**：下一阶段应实现或验证的内容。

## 3. Git 与工作区基线

| 检查项 | 审查开始时结果 |
| --- | --- |
| 分支 | `master` |
| HEAD | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| `origin/master` | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| 暂存区 | 空 |
| 默认 `git status --short` 条目 | 58 |
| 前置文档 | 4 份均存在 |
| 本报告写入前 | 不存在 |

58 项状态与上一阶段记录一致：原有资产以及 `5C-2D-2B`、`5C-2D-2C`、`5C-2D-2D` 阶段文档均保留。当前 Resolver、流程定义、运行时和写 Mapper 仍属于未提交工作区资产；这不改变本次设计判断，但意味着这些能力尚不能从 HEAD 单独恢复。

## 4. 前置规则恢复结果

前置文档中的审批人规则与当前 `DefaultApproverResolver` 一致：

- 职责规则只选择 PRIMARY；无 PRIMARY、多 PRIMARY、唯一 PRIMARY 不合格分别返回 `NO_CANDIDATES`、`AMBIGUOUS_CANDIDATES`、`ALL_CANDIDATES_INELIGIBLE`（`DefaultApproverResolver.java:66-83`）。
- BACKUP 不参与自动回退；多 PRIMARY 不按 ID 或数据库顺序选第一项（同文件 `70-80`）。
- DIRECT_USER 处理不存在、非 ACTIVE 和自审批（同文件 `42-59`）。
- Finance 使用稳定部门代码 `FINANCE` 和职责 `FINANCE_APPROVER`（`DefaultFixedWorkflowRegistry.java:17-18,105-109`）。
- 当前 Resolver 成功结果只产生一名实际审批人，`sequenceNo=1`（`DefaultApproverResolver.java:58,86-87,144-147`）。

`ApproverResolutionRequest` 包含规则、审批模式、申请人、申请人部门和统一的 `effectiveAt`（`ApproverResolutionRequest.java:9-23`）。这足以让所有节点使用同一提交时点解析。Resolver 不写数据库；基础设施异常不会被转换成业务失败。

## 5. 当前代码架构地图

### 5.1 提交入口

**当前代码事实：**全后端只发现认证 Controller。没有申请提交 Controller、提交 DTO/Command、提交 Application Service 或带 `@Transactional` 的流程提交用例。`Application.submit()` 只完成内存状态从 `DRAFT` 到 `IN_APPROVAL` 的转换（`Application.java:50-52`），不能创建流程实例或任务。

申请状态为 `DRAFT / IN_APPROVAL / APPROVED / REJECTED / WITHDRAWN`（`ApplicationStatus.java:6-17`），没有单独的 `SUBMITTING` 状态。该集合对单数据库事务足够：事务提交前外部看不到中间状态，无需增加持久化“提交中”。

`applications.row_version` 已存在，`updateApplicationStatus` 同时检查预期状态与版本（`WorkflowWriteMapper.xml:38-43`）。`idempotency_records` 以 `(actor_id, operation, idempotency_key)` 唯一（`V1__init_schema.sql:437-458`）。这些是并发和重试基础，但尚无服务把它们组合成提交事务。

### 5.2 流程定义与版本

固定流程由 `DefaultFixedWorkflowRegistry` 按稳定版本键提供：采购和报销是部门负责人后接 Finance，差旅当前只有部门负责人（`DefaultFixedWorkflowRegistry.java:78-90`）。自定义流程读取指定模板版本，要求模板和版本均为 `PUBLISHED`、适用申请人部门且至少两个连续节点（`PublishedWorkflowTemplateAdapter.java:34-67`）。

`WorkflowPlanDefinition` 保存版本引用、业务类型、有序节点和条件字段（`WorkflowPlanDefinition.java:8-15`）。实例通过互斥的 `template_version_id` 或 `fixed_workflow_version_key` 引用版本；数据库有 XOR CHECK 和外键（`V1__init_schema.sql:368-386`）。节点按 `(instance_id, sequence_no)` 唯一（同文件 `389-410`）。

**限制：**模板版本引用稳定，不等于运行语义自动冻结。`workflow_instance_nodes` 可以保存名称、模式、条件结果和 `rule_snapshot`，但没有模板节点 ID 字段，也没有生产代码生成完整快照。后续查询若重新读取 `template_nodes`，模板被原位修改时仍可能改变行为。下一阶段应把来源节点引用、审批规则、条件规则及其 schema 版本写入规范化 `rule_snapshot`，运行时只读取实例节点和审批人快照。

### 5.3 Resolver 接入

建议在一个提交事务中：

1. 获取一次权威提交时点 `effectiveAt`。
2. 对所有条件为真的节点构造 `ApproverResolutionRequest`。
3. 所有节点都使用相同申请人、部门和 `effectiveAt` 调用 `ApproverResolver`。
4. 任何节点返回 `Failure` 时，将其原因转换为稳定提交错误码并回滚；基础设施异常继续作为事务失败传播。

`ApproverResolutionResult.Success` 已包含创建快照所需的 `userId`、`sourceType`、`sourceAssignmentId` 和序号（`ApproverResolutionResult.java:42-63`）。它不包含节点 ID，这是合理边界：节点归属应由提交编排器在持久化时建立。

### 5.4 审批人快照

`workflow_node_assignees` 当前保存：

- 节点 ID。
- 实际审批人用户 ID。
- 节点内审批人序号。
- 解析来源类型 `DIRECT_USER / POSITION_ASSIGNMENT`。
- 来源 assignment ID。
- 创建时间。

约束包括 `(node_id, assignee_id)` 唯一、`(node_id, assignee_sequence_no)` 唯一、用户和节点外键、assignment 与用户的组合外键，以及来源类型与 assignment 可空性的 CHECK（`V3__add_workflow_node_assignee_snapshots.sql:16-40`）。任务通过 `(assignee_snapshot_id,node_id,initial_assignee_id)` 组合外键绑定到同一节点和原审批人，并以 `uk_task_snapshot` 保证一个快照最多创建一个任务（同文件 `58-67`）。

**充分性判断：**该结构足以冻结实际审批人身份和其解析来源，并能支持当前“一节点一人”。它没有保存用户显示名、职责 key 或解析时间。职责和规则来源可以由节点 `rule_snapshot` 提供，但前提是下一阶段定义并持久化完整 JSON schema。显示名变化不会改变授权身份，但历史页面可能显示新名称；若课程验收要求历史显示文字完全不变，再增加显示名快照。此项不是任务授权正确性的 BLOCKER。

生产 Mapper 当前只有快照锁定查询，没有插入方法（`WorkflowWriteMapper.java:20`；`WorkflowWriteMapper.xml:20-25`），因此快照持久化尚未实现。数据库异常与 Resolver Failure 可通过发生阶段区分：解析失败发生在写入前，插入失败由数据访问异常触发整笔事务回滚。

### 5.5 任务、激活和日志

独立任务模型已经存在，不需要另建任务概念。`WorkflowTask` 保存节点、快照、初始审批人、当前审批人、状态、意见和动作时间（`WorkflowTask.java:8-18,93-103`）；数据库表及 V3 约束与其对应。

`WorkflowNodeStatus` 的 `WAITING / PENDING / APPROVED / REJECTED / SKIPPED / CANCELLED` 已覆盖基础顺序流程（`WorkflowNodeStatus.java:3-10`）。`WorkflowTaskStatus` 的 `PENDING` 与三个终态也足够。无需新增 `ACTIVE` 状态：节点 `PENDING` 表示当前激活，任务 `PENDING` 表示可操作。

`WorkflowInstance` 能在内存中只推进到下一个 WAITING 节点，并在驳回/撤回时取消未完成节点（`WorkflowInstance.java:50-90`）；它校验最多一个 PENDING 节点和 `currentNodeId` 一致（同文件 `123-153`）。这只是领域内存约束，数据库没有跨行 CHECK 能保证一个实例最多一个 PENDING 节点，必须依靠实例行锁和事务编排。

`ApprovalLog` 领域类型和 `approval_logs` 表已存在，但生产 Mapper 没有插入日志的方法。日志直接保存申请、节点、任务、幂等记录、操作者、动作、意见、结果与时间；流程实例和版本可经 node → instance 追溯。为了降低查询歧义，日志写入前必须校验 node/task 属于该申请的实例。无需在基础阶段重复存储一份可变规则内容。

## 6. 完整提交生命周期建议

### 6.1 推荐顺序

建议一个本地数据库事务内按以下顺序完成：

1. 验证当前会话身份，确认操作者就是申请人；客户端不得提交审批人 ID。
2. 按 application ID 执行 `SELECT ... FOR UPDATE`，确认记录存在、状态为 `DRAFT`、版本与命令一致。
3. 在持有申请锁后查询/创建提交幂等记录；相同键必须核对 operation、resource、draftVersion 和规范化 request hash。
4. 执行申请类型对应的完整提交校验，服务端重新计算金额和业务规则。
5. 解析并验证固定流程版本或指定的已发布模板版本。
6. 用冻结的申请内容构造条件上下文，一次性计算全部节点；条件 false 的节点标记 `SKIPPED`。
7. 使用同一 `effectiveAt` 一次性解析所有适用节点的实际审批人；检查每个成功结果恰好一人且不是申请人。
8. 所有条件和 Resolver 结果均成功后，创建流程实例。
9. 按连续序号创建全部实例节点，并写入规范化 `rule_snapshot` 与 `condition_result_snapshot`。
10. 为每个适用节点写入唯一审批人快照；SKIPPED 节点不创建快照和任务。
11. 找到第一个适用节点，为其快照创建一个 PENDING 任务，并把该节点置为 `PENDING`；其余适用节点保持 `WAITING` 且暂不创建任务。
12. 设置实例 `current_node_id` 并保持实例状态 `PENDING`。
13. 将申请从 `DRAFT` 条件更新为 `IN_APPROVAL`，写 `submitted_at`。
14. 写入一条 `SUBMIT` 审批日志并完成幂等记录，保存可重放的响应摘要。
15. 提交事务。

步骤 5–7 可以先构造内存计划，再开始创建数据库对象；但它们仍应处于同一提交事务和一致读取视图中。任何适用节点都不存在时应拒绝提交，不创建实例。

### 6.2 必须一次性解析全部节点

选择方案 A：提交时解析全部适用节点并持久化全部审批人快照。

理由是已冻结的业务规则要求提交后组织架构、岗位任职、模板或固定规则变化不能改变历史实例。只解析首节点会使后续节点在未来按新组织状态选人，与冻结要求冲突。后续节点解析失败时，整个提交失败；不允许先创建首个任务，再在审批推进时发现 Finance 或其他节点无人可选。

“全部解析”不等于“全部任务立即成为待办”。审批人身份在提交时冻结，任务在节点激活时创建。这样同时满足历史稳定性和只有当前节点可操作。

## 7. 首节点与后续节点激活

### 7.1 状态语义

| 对象 | 状态 | 语义 |
| --- | --- | --- |
| 节点 | `SKIPPED` | 提交时条件不匹配，永不激活 |
| 节点 | `WAITING` | 条件匹配且审批人已冻结，尚未轮到 |
| 节点 | `PENDING` | 当前唯一激活节点 |
| 节点 | `APPROVED/REJECTED` | 已形成审批结果 |
| 节点 | `CANCELLED` | 流程因驳回或撤回终止，节点未继续执行 |
| 任务 | 不存在 | 节点尚未激活或节点被跳过 |
| 任务 | `PENDING` | 当前审批人可操作 |
| 任务 | `APPROVED/REJECTED/CANCELLED` | 已完成或被终止 |

### 7.2 激活算法

首节点在提交事务中直接创建任务并置为 PENDING。后续推进事务必须按“申请 → 实例 → 当前节点 → 当前任务”顺序加锁：

1. 校验请求中的 task ID 经数据库关联属于该申请的当前节点；客户端不能通过 node/task ID决定审批范围。
2. 锁定并复核实例 `current_node_id`、当前节点状态、任务状态和 `assignee_id=actorId`。
3. 条件更新当前任务和节点；受影响行数不是 1 时返回并发冲突。
4. 通过时查找序号更大的第一个 `WAITING` 节点，锁定其审批人快照，插入唯一任务，再将节点从 `WAITING` 更新为 `PENDING`，最后更新实例 `current_node_id`。
5. 没有后续 WAITING 节点时，将实例与申请更新为 APPROVED。
6. 驳回时不创建后续任务；当前节点置 REJECTED，其余 WAITING 节点置 CANCELLED，实例和申请置 REJECTED。
7. 同一事务写审批日志并完成幂等记录。

`uk_task_snapshot` 防止一个快照被重复激活成两个任务；实例行锁与 `updateNodeStatus(... expectedStatus=WAITING)` 防止两个推进请求同时激活不同节点。`workflow_instances.current_node_id` 的组合外键保证当前节点属于该实例（`V1__init_schema.sql:605-608`）。

### 7.3 当前模型冲突

`WorkflowNode` 允许 WAITING 节点无任务（`WorkflowNode.java:115-119`），但 `activate()` 要求已有 PENDING 任务（同文件 `50-58`）。现有领域测试同时存在“WAITING 节点预带任务”和“WAITING 节点无任务可取消”两种构造（`WorkflowInstanceTests.java:99-109`）。

下一阶段应将领域接口改为显式接收激活时创建的任务，或由 Application Service 完成“插任务 → WAITING 条件更新为 PENDING”。不得预先为所有 WAITING 节点创建状态为 PENDING 的任务，否则任务状态会表达“可处理”，与当前节点语义不一致。

## 8. 事务、幂等与异常场景

申请状态、实例、全部节点、全部审批人快照、首任务、当前节点指针、SUBMIT 日志和幂等成功结果必须在同一数据库事务提交。这样下列故障均整体回滚：

| 异常 | 所需结果 |
| --- | --- |
| 实例成功、快照失败 | 实例和节点回滚，申请仍为 DRAFT |
| 快照成功、首任务失败 | 快照、节点、实例全部回滚 |
| 任务成功、节点激活失败 | 任务回滚，不留下孤立 PENDING 任务 |
| 申请已更新、实例缺失 | 同事务回滚；`uk_instance_application` 作为重复防线 |
| 后续节点 Resolver 失败 | 写入任何流程对象前终止，申请保持 DRAFT |
| 同请求重复提交 | 同幂等键且摘要一致时返回首次保存结果 |
| 两请求并发提交 | 申请行锁串行化；只有 DRAFT→IN_APPROVAL 的一个事务成功 |
| 提交成功但响应丢失 | 重试核对幂等记录并返回保存响应，不再创建流程 |

数据库事务不能解决客户端是否收到响应，因此必须保存幂等结果。事务也不能自动证明请求仍获授权，幂等重放前仍需检查当前会话身份和资源访问权限。

建议幂等记录使用操作 `SUBMIT_APPLICATION`，request hash 至少覆盖 applicationId、draftVersion、模板版本引用和规范化提交内容。相同 key 但 resource/hash 不同返回 `IDEMPOTENCY_CONFLICT`；不同 key 对已提交申请返回状态冲突。失败事务中的 PROCESSING 记录会随事务回滚，不应单独提交“失败占位”。

## 9. 数据库约束与并发安全

| 安全属性 | 当前数据库 | 应用服务要求 | 判断 |
| --- | --- | --- | --- |
| 一申请一个实例 | `uk_instance_application` | 锁申请并检查 DRAFT | 已具备双层保护 |
| 模板版本引用完整 | 实例 FK + XOR CHECK | 固定/模板引用与业务类型匹配 | 基础约束已具备 |
| 节点顺序唯一 | `uk_instance_sequence` | 连续序号、稳定排序 | 已具备 |
| 每节点一个基础审批人快照 | 序号 1 可由 `(node_id,assignee_sequence_no)` 唯一保证 | 基础阶段强制 Success 恰好一人、序号 1 | 可复用现有约束 |
| 每快照最多一个任务 | `uk_task_snapshot` | 激活时插入并处理唯一冲突 | 已具备 |
| 当前任务与快照同节点同人 | V3 组合外键 | 禁止客户端指定 assignee | 已具备 |
| 一实例最多一个 PENDING 节点 | 无跨行唯一约束 | 锁实例、按 currentNodeId 推进、条件更新 | 应用事务必须保证 |
| 任务不能重复完成 | 条件 UPDATE + 行锁 | 受影响行数必须为 1 | 已具备原语，缺用例服务 |
| 审批动作幂等 | 幂等唯一键；日志唯一关联幂等记录 | 绑定资源/命令 hash并保存结果 | 已具备表，缺编排 |
| 后续节点不能提前审批 | 当前指针组合 FK；访问查询只返回当前 PENDING 任务 | 写服务也必须复核实例/节点/任务链 | 不能只依赖读侧 |
| 模板发布后不可原位修改 | 未发现数据库保护 | 发布服务禁止 UPDATE/DELETE，运行态只用快照 | 当前存在限制 |

不建议仅为“一实例一个 PENDING 节点”新增复杂触发器。持有实例行锁后更新当前节点和指针，配合条件更新及真实 MySQL 并发测试，能保持约束集中在用例事务中。若未来出现绕过服务的多写入口，再评估生成槽位或独立 active-node 表。

## 10. 安全风险

1. **越权审批：高。**当前只有授权查询能识别当前任务，尚无审批写服务。写操作必须从认证 actor 出发，通过 task → node → instance → application 重新绑定并加锁，不能信任客户端提交的 assignee、applicant 或 node 状态。
2. **半成品流程：高。**缺少统一事务服务和创建型 Mapper；分散调用会产生实例、快照、任务不一致。
3. **运行时重新解析：高。**若后续节点激活时再次调用 Resolver，组织变更会改变已提交审批人。
4. **规则快照不完整：高。**`rule_snapshot` 没有固定 schema/写入器。必须保存可审计的规则来源与条件来源，不能只写 `{}` 或版本 ID。
5. **重复提交/重复审批：高。**已有数据库原语，但未被生产服务编排。
6. **模板原位修改：中。**当前读取器验证 PUBLISHED，未发现不可变写策略；实例快照可隔离运行，但历史模板展示仍需避免回读可变节点。
7. **历史显示名漂移：低。**快照只存 user ID；不会改变授权，但用户改名后历史显示文字可能变化。
8. **增强模型误用：中。**领域层已有 ALL/ANY_ONE 和 transfer 方法，但本阶段冻结规则只允许一名实际审批人。基础实现不得据此开启会签、或签或转办。

## 11. 下一阶段测试矩阵

### 11.1 正常流程

| 场景 | 层级 | 前置/动作 | 预期数据库状态与安全属性 |
| --- | --- | --- | --- |
| 单节点提交 | MySQL Integration | DRAFT 差旅；提交 | 1实例、1节点PENDING、1快照、1任务、申请IN_APPROVAL、1日志；原子提交 |
| 多节点提交 | MySQL Integration | DRAFT采购/报销；提交 | 全节点和快照存在，仅首节点PENDING且仅首任务存在 |
| 部门经理后 Finance | MySQL Integration | 提交费用流程；首任务通过 | 首节点APPROVED，Finance节点PENDING且只创建一个Finance任务 |
| 自定义模板顺序执行 | Integration + MySQL | 已发布两节点模板；逐节点通过 | 严格按sequence推进，最终实例/申请APPROVED |
| 模板提交后修改 | MySQL Integration | 提交后修改允许变化的外部模板数据 | 实例节点、规则、审批人和执行顺序不变；验证快照独立性 |
| 条件跳过节点 | Unit + MySQL Integration | 条件false节点夹在路径中 | 节点SKIPPED、无快照/任务；推进到下一WAITING节点 |

### 11.2 Resolver 与快照

| 场景 | 层级 | 前置/动作 | 预期状态与安全属性 |
| --- | --- | --- | --- |
| 首节点解析失败 | Integration | 无PRIMARY后提交 | 结构化失败；零实例/节点/快照/任务，申请DRAFT |
| 后续节点解析失败 | Integration | 首节点可解析、Finance失败 | 与首节点失败相同，不允许半成品 |
| 多PRIMARY/无PRIMARY | Unit + Integration | 对应组织配置 | 分别映射明确错误；不按顺序选人 |
| DIRECT_USER不存在/非ACTIVE | Unit + Integration | 指定异常用户 | 对应失败；无写入 |
| 自审批冲突 | Unit + Integration | 任一节点解析为申请人 | 整体提交拒绝，不自动跳过或用BACKUP |
| 快照成功 | MySQL Integration | 合格全节点提交 | user/source/assignment/sequence与Resolver结果一致 |
| 快照唯一冲突 | MySQL Integration | 同节点重复写序号1 | 数据库拒绝；整笔事务回滚 |
| 快照写失败回滚 | MySQL Integration | 注入FK/唯一冲突 | 申请、实例、节点、任务、日志均不落库 |

### 11.3 任务与节点状态

| 场景 | 层级 | 前置/动作 | 预期状态与安全属性 |
| --- | --- | --- | --- |
| 只有首节点可审批 | Integration | 两节点实例；尝试第二节点 | 拒绝；数据库不变 |
| 下一节点激活 | MySQL Integration | 当前任务通过 | 一次创建下一任务，currentNodeId切换且最多一节点PENDING |
| 当前节点拒绝 | MySQL Integration | 当前审批人拒绝 | 流程/申请REJECTED；后续WAITING转CANCELLED，无新任务 |
| 重复激活 | MySQL Integration | 同一快照并发插任务 | `uk_task_snapshot` 只允许一个；事务返回冲突/重放 |
| 非当前审批人 | Integration | 其他用户操作当前task | 拒绝；任务和日志不变 |
| 伪造task ID | MySQL Integration | actor提交其他申请task ID | task-node-instance-application关联复核失败；无越权写入 |
| 已完成任务重试 | Integration | 终态任务再次动作 | 幂等同键重放；新键返回状态已变化 |

### 11.4 事务与并发

| 场景 | 层级 | 前置/动作 | 预期状态与安全属性 |
| --- | --- | --- | --- |
| 重复提交 | MySQL Integration | 同key同hash两次 | 第二次返回同结果；只有一个实例/日志 |
| 同key不同内容 | MySQL Integration | 相同key、不同hash/resource | `IDEMPOTENCY_CONFLICT`；不返回旧资源结果 |
| 并发提交 | MySQL Integration | 两连接同时提交同DRAFT | 一个成功；另一个重放或状态冲突；一实例 |
| 同任务并发审批 | MySQL Integration | 两连接同时通过/驳回 | 一个条件更新成功；只产生一条动作日志和一次推进 |
| 响应丢失后重试 | Integration | 首次事务已提交，模拟无响应 | 同key重放保存结果，不重复写入 |
| 任务创建失败 | MySQL Integration | 注入快照/唯一约束错误 | 节点、实例、申请更新全部回滚 |
| 节点激活失败 | MySQL Integration | 任务插入后让条件UPDATE为0 | 插入任务回滚，currentNodeId不变 |
| 日志/幂等完成失败 | MySQL Integration | 注入唯一或序列化错误 | 业务状态和下一任务一起回滚 |

单元测试负责状态机、规范化 hash、规则快照序列化和错误映射；Spring Integration 测试负责事务服务与授权；真实 MySQL Integration 必须覆盖行锁、唯一约束、组合外键、条件更新和两连接并发。不能使用 H2 代替这些验收。

## 12. 下一阶段最小实现范围

### 12.1 必须实现

1. 提交命令、认证入口与单一 `@Transactional` 提交服务。
2. 申请锁定、申请人校验、业务提交校验、rowVersion 与幂等处理。
3. 流程定义解析及规范化规则快照 schema/序列化器。
4. 条件上下文构建和全节点一次性条件计算。
5. 全部适用节点使用同一时点解析审批人；失败原因稳定映射。
6. 实例、节点、审批人快照、任务和审批日志的创建型 Mapper。
7. 首节点任务创建与激活。
8. 单人顺序批准/驳回服务，按固定顺序加锁并激活下一节点。
9. 写侧重新校验当前任务实际审批人、当前节点和申请归属。
10. 单元、事务集成和真实 MySQL 并发/约束测试。

### 12.2 可以后续实现

- 历史显示名快照。
- 通知读取页面、提醒、轮询和外部 Outbox 消费。
- 撤回、复制重提的完整体验。
- 模板发布管理 UI；但若下一阶段允许修改模板，发布版本不可变规则必须同步实现。
- 更丰富的诊断与管理修复工具。

### 12.3 当前明确不实现

- 多人会签和或签。
- 自动 BACKUP 回退。
- 审批代理、自动转交和加签。
- 提醒与通知编排扩展。
- 消息队列、分布式事务或复杂事件驱动架构。
- 客户端指定 Finance 或其他实际审批人。

## 13. BLOCKER 与非阻断问题

### 13.1 实现完成前必须解决的 BLOCKER

1. 补齐创建实例、节点、审批人快照、日志的生产持久化接口。
2. 定义 `rule_snapshot` 的版本化、可审计 schema，并确保运行时不回读模板决定路径。
3. 统一 WAITING 节点任务语义：提交冻结快照，激活时创建任务。
4. 建立单一事务服务，保证提交和推进的原子性。
5. 实现幂等重放的资源/hash核对及保存结果。
6. 写侧按 task → node → instance → application 复核授权与当前性。
7. 用真实 MySQL 测试并发提交、并发审批、重复激活和回滚。

这些是“下一阶段验收前的 BLOCKER”，不阻止开始编码；若实现方案绕过任一项，则不应进入功能验收。

### 13.2 非阻断限制

- 快照未保存历史显示名。
- `ApproverResolutionResult.Success` 契约允许列表，但当前实现只返回一人。
- 领域层存在 ALL/ANY_ONE 和 transfer 代码；基础阶段不接入即可。
- 数据库不直接表达“一实例最多一个 PENDING 节点”；固定锁顺序和事务条件更新可以承担该约束。
- 现有工作区大量代码未提交，属于仓库治理风险，不改变本次设计可行性。

## 14. 必答问题汇总

1. **能否进入任务创建实现：**可以，结论为 `READY_WITH_LIMITATIONS`。
2. **流程定义和 Resolver 能否复用：**可以；提交服务需增加条件上下文、错误映射和同一时点的全节点编排。
3. **审批人快照是否足够：**身份与解析来源足够；需用完整节点 rule snapshot补充职责/规则语义，显示名快照可后补。
4. **是否缺少独立任务模型：**不缺，`workflow_node_tasks` 和 `WorkflowTask` 可复用。
5. **如何激活：**提交时只创建首任务；通过当前节点后，在同事务中从冻结快照创建下一任务并切换 currentNodeId。
6. **是否需调整约束/索引：**基础模型现有唯一键和组合外键基本够用；优先补写服务与测试。若新增直接写入口，再评估单活节点数据库结构。
7. **是否有事务问题：**有，当前尚无事务用例服务，是主要实现缺口。
8. **是否有并发风险：**有；现有锁和条件更新原语未被生产用例使用。
9. **是否有越权风险：**有；必须实现写侧关联复核，不能仅使用前端或读侧授权。
10. **最小范围：**提交、路径/规则/审批人冻结、首任务、单人顺序推进、日志、幂等、授权和真实 MySQL 测试。
11. **BLOCKER：**创建型持久化、规则快照 schema、任务激活语义、事务/幂等/写侧授权及并发测试。
12. **后续增强：**多人聚合、BACKUP、代理/转办、提醒通知与复杂事件架构。

本阶段到此停止。未实现功能、未运行数据库操作、未提交、未推送，也未自动开始 `5C-2D-3` 编码。

## 15. 2026-12-05 全项目复审关闭记录

本报告列出的实现阻断项已经由 3B-1 至 3C 关闭：Snapshot Codec 和 V5 固定序列化契约；创建型 Mapper；提交事务冻结完整定义、节点规则和全部审批人；首节点任务创建；后续节点按冻结审批人激活；审批通过、驳回、幂等、并发和回滚。V6 补齐 Approval Log 复合关系，V7 保护已发布模板不可变。

最新真实 MySQL 8.4.13 全量回归为 205/205，HTTP/HTTPS Chrome 核心链均为 3/3。显示名冻结和多人审批保持原冻结范围，不被虚构为已交付。当前审查结论更新为 `PASS`。
