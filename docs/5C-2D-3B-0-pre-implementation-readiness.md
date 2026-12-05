# 5C-2D-3B-0 流程提交与首节点任务创建实施前只读预检

## 1. 结论

原预检状态：`READY_WITH_LIMITATIONS`。

当前复审结论（2026-12-05）：`PASS_WITH_LIMITATIONS`。

当前代码具备进入 3B-1 的主要设计和实现基础：流程定义对象、条件 AST、唯一审批人 Resolver、节点级 `rule_snapshot`、关系型审批人快照、任务/幂等表、写侧锁与条件更新能力均已存在；5C-2D-3A 也已冻结 `definition_snapshot`、`rule_snapshot` 和 `assignee_snapshot` 的职责及 schemaVersion 1 契约。

限制是目标数据库中的历史流程数据未获安全只读验证。本阶段没有可确认隔离的既有数据库，任务又禁止启动数据库、Docker、Flyway 或执行数据库操作，因此以下内容均为 `NOT_VERIFIED`：

- 是否存在历史 `workflow_instances`；
- 是否存在运行中、已批准、已拒绝或已撤回实例；
- 是否存在一个节点多份审批人快照或多项任务；
- 历史模板、节点、任务和审批日志是否足以可靠重建完整定义；
- 新增 `NOT NULL` 和唯一约束在目标数据库上是否会失败。

因此，3B-1 可以开始实现快照 value object/codec、只读迁移预检查及真实 MySQL 迁移测试，但不得在未经目标库基数检查和回填审计的情况下直接假定历史表为空，也不得用 `{}` 或当前模板内容伪造历史快照。

## 2. 审查范围与方法

本次只读检查覆盖：

- 六份前置阶段文档；
- Flyway V1–V4；
- 流程定义、条件、审批人 Resolver 和运行时领域对象；
- `WorkflowWriteMapper` 及 MyBatis XML；
- 迁移测试、写 Mapper 集成测试及真实 MySQL 测试启用方式；
- Git 分支、提交和工作区状态。

本报告使用下列证据标签：

- **当前代码事实**：可由当前 Java、XML、SQL 或测试文件直接证明。
- **数据库结构事实**：可由 Migration 定义证明，不表示已查询某个实际数据库中的数据。
- **实际数据事实**：必须来自获授权且隔离明确的数据库查询；本阶段没有此类证据。
- **设计推断**：根据现有结构和已冻结契约得出的实现判断。
- **建议**：下一阶段的实施或验收要求。

本阶段未运行 Maven、Flyway、Docker或数据库查询，未修改源码、测试、Migration或配置。

## 3. Git 与工作区基线

| 检查项 | 结果 |
| --- | --- |
| 分支 | `master` |
| HEAD | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| `origin/master` | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| 暂存区 | 空 |
| 本报告创建前 `git status --short` | 60 项 |
| 本报告创建前目标文件 | 不存在 |

六份要求的前置材料均存在。任务描述中的部分旧文件名与实际文件名不同，实际读取的是：

1. `docs/5C-2D-3-task-creation-and-activation-design-review.md`
2. `docs/5C-2D-3A-write-side-contract-design.md`
3. `docs/5C-2D-2B-mysql-integration-test-acceptance.md`
4. `docs/5C-2D-2B-resolver-readiness-review.md`
5. `docs/5C-2D-2C-mysql-test-privilege-review.md`
6. `docs/5C-2D-2D-mysql-test-privilege-validation.md`

原有 60 项工作区资产包含未提交的代码、测试和文档；本次将其视为用户资产保留，不据此推断它们已进入 Git 基准。

## 4. 历史流程实例与实际数据

### 4.1 可证明的仓库事实

**数据库结构事实：**V1 创建 `workflow_instances`、`workflow_instance_nodes`、`workflow_node_tasks`、`idempotency_records` 和 `approval_logs`（`V1__init_schema.sql:368-489`）；V3 创建 `workflow_node_assignees` 并改造任务表（`V3__add_workflow_node_assignee_snapshots.sql:1-67`）。

**当前代码事实：**V1 的基线数据不创建流程实例、实例节点、任务或审批日志。现有集成测试会动态插入这些记录，但测试夹具不代表任何当前持久数据库的状态。

**当前代码事实：**`WorkflowWriteMapperIntegrationTests.fixture` 显式为同一节点插入两个审批人快照和两个任务（`WorkflowWriteMapperIntegrationTests.java:248-258`）。这证明现有数据库形状和测试依赖允许多人节点，不证明生产数据中已有此类记录。

**当前代码事实：**V3 在持久 DDL 前用 `ck_v3_task_table_empty` 要求旧任务表为空（`V3__add_workflow_node_assignee_snapshots.sql:2-11`）。这说明 V3 无法从旧任务可靠恢复审批人解析来源，因此选择阻止非空任务表迁移。

### 4.2 本阶段不能证明的实际数据

以下全部为 `NOT_VERIFIED`：

| 问题 | 结论 | 原因 |
| --- | --- | --- |
| 是否存在流程实例 | `NOT_VERIFIED` | 未连接获授权的隔离数据库 |
| 是否存在未完成实例 | `NOT_VERIFIED` | 同上 |
| 是否存在完成、拒绝或撤回实例 | `NOT_VERIFIED` | 同上 |
| 历史实例是否都保存版本引用 | `NOT_VERIFIED` | Migration 有约束，但未核验实际数据 |
| 引用的模板版本与节点是否仍存在 | `NOT_VERIFIED` | 未查询实际数据，且已发布模板不可变保护不足 |
| 是否存在多快照、多任务或孤立日志 | `NOT_VERIFIED` | 未执行基数和关系链查询 |
| 历史规则能否完整还原 | `NOT_VERIFIED` | 需要逐实例对照快照、模板版本和日志 |

不能使用默认 `localhost`、现有开发数据库或业务数据库补做确认，因为其身份和隔离边界未获本任务授权。

## 5. 历史数据可恢复性分类

如果 3B-1 的受控只读预检查发现历史实例，必须逐实例分类，不能整体假设可回填。

### 5.1 可可靠重建

满足以下全部条件才可归入此类：

- 实例的固定版本键或模板版本引用有效；
- 对应版本的节点集合仍完整，顺序与实例节点一一对应；
- 每个实例节点的现有 `rule_snapshot` 可严格解析，且关系列与 JSON 一致；
- 审批人快照、任务和日志的关系可以无歧义核对；
- 可用确定性构建器生成 definition，并通过人工或程序化审计证明没有使用后来的模板语义替代历史语义。

这类记录可采用“nullable列 → 显式回填 → hash/关系校验 → 再改 NOT NULL”的分阶段迁移。

### 5.2 只能部分重建

例如版本仍存在，但历史 `rule_snapshot` 缺字段、模板节点曾原位变更，或解析来源证据不足。此类记录只能保存明确标注的 legacy 证据，不得声称拥有完整冻结定义。建议保留独立 legacy 只读路径，且不得让其进入依赖 schemaVersion 1 完整语义的新审批执行路径。

### 5.3 无法重建

例如版本来源消失、节点与版本无法对应、多人记录无可审计选择依据、任务/日志链存在冲突。此类记录必须停止自动迁移并进入人工审计或仅存档方案；不能填 `{}`、默认 JSON，不能复制当前模板冒充历史定义，也不能擅自删除或合并多人记录。

## 6. `definition_snapshot` 可实现性预检

### 6.1 当前输入对象

**当前代码事实：**`WorkflowPlanDefinition` 已包含版本引用、业务类型、有序节点和条件字段；`WorkflowNodeDefinition` 包含稳定节点引用、序号、名称、审批模式、审批规则和条件来源（`WorkflowPlanDefinition.java:8-15`；`WorkflowNodeDefinition.java:5-7`）。

固定流程和模板流程可通过密封的版本/节点引用统一表达：

- 固定流程：`FixedWorkflowVersionReference`、`FixedWorkflowNodeReference`；
- 模板流程：`TemplateWorkflowVersionReference`、`TemplateWorkflowNodeReference`。

**当前代码事实：**模板节点 ID、固定节点 key、版本引用、节点顺序和规则参数均已在定义模型中保留。节点列表和条件字段在 record 构造器中防御性复制，但当前没有专用 definition snapshot 构建器或 codec。

### 6.2 序列化结论

**设计推断：**按 3A 冻结的 schemaVersion 1，现有对象足以统一序列化固定流程和模板流程。必须由同一个构建器完成以下工作：

- 使用同一 `effectiveAt`；
- 节点按 `sequenceNo` 排序；
- `conditionFields` 按 `fieldKey` 排序；
- 将审批规则的真实类型和全部参数写入；
- 将条件规范化成 schemaVersion 1 AST；
- 使用 canonical JSON 计算 `sha256:` 加64位小写十六进制 hash；
- 严格 reader 按 schemaVersion 分派并拒绝未知字段/版本。

不应进入快照的内容包括 Repository/Mapper、数据库连接对象、Spring Bean、候选查询结果和可变 JPA/MyBatis 实体。审批人解析结果属于关系型 `assignee_snapshot`，不应混入 definition。

### 6.3 可能丢失或尚未实现的内容

- `WorkflowPlanDefinition` 本身没有 `effectiveAt`，需由提交服务以服务端统一时点补入；
- 当前没有 canonical JSON、hash 或 definition/rule 一致性校验实现；
- `AlwaysCondition` 是领域对象，输出时仍需规范化为显式 schemaVersion 1 文档；
- 当前实例表没有 definition JSON 和 hash 列；
- 已发布模板缺少数据库级不可变保护，因此新实例运行时必须只依赖冻结快照，不能回读模板决定路径。

结论：设计可实现，但实现和迁移尚未存在。

## 7. `rule_snapshot` 可实现性预检

### 7.1 真实规则类型

当前审批规则只有以下三类，不应虚构其他类型：

| 类型 | 当前对象 | 必要字段 |
| --- | --- | --- |
| 申请人部门职责 | `ApplicantDepartmentDutyRule` | `dutyKey` |
| 固定部门职责 | `FixedDepartmentDutyRule` | `departmentCode`、`dutyKey` |
| 指定用户 | `DirectUserRule` | `userId` |

`ApproverRuleJsonParser` 已使用 Jackson 严格检查字段，并只接受 `schemaVersion=1` 的模板规则 JSON（`ApproverRuleJsonParser.java:10-63`）。Resolver 成功结果携带 `userId`、`sourceType`、`sourceAssignmentId` 和序号（`ApproverResolutionResult.java:42-62`）。

### 7.2 条件规则

**当前代码事实：**条件模型支持 `Always`、`AllOf`、`AnyOf` 和 `Comparison`；值类型覆盖字符串、整数、十进制、日期、日期时间、布尔和同类型列表（`ConditionExpression.java:8-29`；`ConditionValue.java:9-53`）。`ConditionExpressionParser` 要求文档字段为 `schemaVersion` 和 `root`，只接受版本1，并对字段、复杂度、操作符和值类型执行严格验证（`ConditionExpressionParser.java:29-218`；`ConditionExpressionValidator.java:16-120`）。

**建议：**`rule_snapshot` 继续采用 3A 的 schemaVersion 1，保存 source、节点引用、顺序、名称、审批模式、审批规则、规范化条件、条件结果及 definition/node hash。未知 schemaVersion 应拒绝作为执行输入；管理页面最多展示原始 JSON，不得用默认值猜测语义。

### 7.3 默认值风险

不能在 reader 中为缺少的 `approvalMode`、审批规则参数、条件或 source 自动补默认值。默认值会让旧 JSON 在新代码下获得从未冻结的语义。缺字段应视为 legacy 或无效快照，由迁移审计处理。

## 8. `assignee_snapshot` 与一节点一审批人

### 8.1 当前结构

`workflow_node_assignees` 保存 `node_id`、`assignee_id`、节点内序号、`resolution_type`、来源 assignment 和创建时间。其外键与 CHECK 能验证用户、节点及 POSITION_ASSIGNMENT 来源关系（`V3__add_workflow_node_assignee_snapshots.sql:16-40`）。

现有唯一约束为：

- `uk_node_snapshot_assignee(node_id, assignee_id)`；
- `uk_node_snapshot_sequence(node_id, assignee_sequence_no)`；
- `uk_snapshot_identity(id, node_id, assignee_id)`。

这些约束只阻止同一审批人或同一序号在节点内重复，仍允许同一节点出现多个不同审批人。当前 Resolver 基础契约成功时只返回一人且序号为1，但服务约定不能替代数据库约束。

### 8.2 推荐约束方案

基础单人阶段建议新增：

- `UNIQUE(node_id)` 到 `workflow_node_assignees`；
- `UNIQUE(node_id)` 到 `workflow_node_tasks`，使“一节点最多一任务”不再只通过“一节点一快照 + uk_task_snapshot”间接成立。

新增前必须在目标环境执行只读检查：

```sql
SELECT node_id, COUNT(*) AS snapshot_count
FROM workflow_node_assignees
GROUP BY node_id
HAVING COUNT(*) > 1;

SELECT node_id, COUNT(*) AS task_count
FROM workflow_node_tasks
GROUP BY node_id
HAVING COUNT(*) > 1;
```

若返回记录，不得自动选择“第一人”、删除、合并或重新编号。必须依据实例状态、规则快照、任务和日志逐条审计；无法证明唯一正确审批人的记录进入 legacy/人工处置。

**测试影响：**`WorkflowWriteMapperIntegrationTests.fixture` 当前刻意为一个节点创建两份快照和两个任务。新增约束后该夹具必须按新的基础契约调整，并新增“第二份快照/第二项任务被拒绝”的约束测试。这是预期测试变更，不是可忽略的迁移噪声。

## 9. JSON 存储与 MyBatis 映射

**数据库结构事实：**`workflow_instance_nodes.rule_snapshot` 是 `JSON NOT NULL`（`V1__init_schema.sql:389-410`）；实例表当前没有 `definition_snapshot`。

**当前代码事实：**项目没有通用 JSON TypeHandler。当前方式是写入时 `CAST(#{savedResult} AS JSON)`，读取时 `CAST(... AS CHAR)`；模板和申请草稿 Mapper 也采用显式 JSON 字符串映射。项目已有 Jackson `ObjectMapper` 和严格解析器（`WorkflowWriteMapper.xml:14-18,31-36,71-75`；`PublishedWorkflowTemplateMapper.xml:29-30`）。

**建议：**沿用 MySQL 8.4 `JSON` 列与显式 codec，不在 3B-1 引入通用 TypeHandler 框架。理由是：

- 数据库可验证 JSON 语法；
- 与现有 Mapper 模式一致，迁移面小；
- 专用 codec 可以严格执行 schemaVersion、canonical hash 和未知字段规则；
- 通用 TypeHandler 容易绕过不同快照文档的专用校验。

时间使用 ISO-8601 UTC instant（带 `Z`）；对象字段 lower camel case；必填字段不以 null 表示缺省；对象字段顺序不作为普通存储语义，hash 输入必须 canonical 化。

## 10. Migration 与约束预检

| 检查项 | 当前结构事实 | 3B处理建议 |
| --- | --- | --- |
| 一申请一实例 | `uk_instance_application` 已有 | 保留；服务同时锁申请 |
| 实例内节点顺序 | `uk_instance_sequence(instance_id,sequence_no)` 已有 | 保留并验证连续序号 |
| 完整定义快照 | 不存在 | 新增 JSON 和 hash；历史未知时分阶段 |
| 节点规则快照 | `JSON NOT NULL` 已有 | 用严格 schemaVersion 1替代空对象夹具 |
| 一节点一审批人 | 尚无 | 数据预检后新增 `UNIQUE(node_id)` |
| 一节点一任务 | 仅 `uk_task_snapshot` 间接约束 | 建议增加任务 `UNIQUE(node_id)` |
| 任务身份链 | V3组合外键已绑定 snapshot/node/initial assignee | 保留 |
| 当前节点归属 | `fk_current_node_same_instance` 已有 | 保留 |
| 幂等作用域 | `uk_actor_operation_idempotency` 已有 | 服务核对 resource/draftVersion/hash |
| 日志幂等 | `uk_approval_log_idempotency` 已有 | 保留 |
| 日志完整关系链 | application/node/task独立外键 | 增加 instance和组合外键；迁移前查孤立/跨链数据 |
| 模板版本 | 实例有版本外键和XOR CHECK | 仍缺已发布版本原位修改保护 |

### 10.1 definition列的安全迁移

不应在历史数据未知时直接增加带虚假默认值的 `NOT NULL` 列。推荐迁移门：

1. 在真实 MySQL 迁移测试中先实现并验证预检查查询；
2. 对明确为空的新库，可在同一迁移中添加 `definition_snapshot JSON NOT NULL` 和 `definition_snapshot_hash CHAR(71) NOT NULL`；
3. 对存在历史实例的环境，先添加 nullable 列（或停止自动迁移），执行独立、可审计的分类回填；
4. 只有所有非 legacy 可执行实例均通过严格反序列化、hash及投影一致性检查后，才能收紧为 NOT NULL；
5. 无法可靠重建的记录不得伪造，应保留 legacy 只读路径或阻止迁移。

具体采用“迁移主动失败”还是“nullable两阶段迁移”，应由目标环境预检查结果决定；当前证据不足以无条件选择空库快速路径。

### 10.2 日志关系链

当前 `approval_logs` 分别外键到 application、node、task 和幂等记录，但数据库无法据此证明它们属于同一实例链。按3A冻结建议，3B-1应增加 `workflow_instance_id`，为任务增加 `(id,node_id)` 唯一对，并用组合外键串联 instance/application、node/instance、task/node。SUBMIT 日志可允许 node/task为空；审批动作再要求完整链。既有日志实际形状同样必须预检。

### 10.3 模板不可变性

已发布模板原位修改保护不是 definition snapshot 落库的前置阻断：新提交一旦完整冻结，运行时可不依赖模板。但模板管理写侧最终仍应禁止修改/删除已发布版本。该项可在后续模板管理阶段完成；3B必须确保执行路径不重新读取模板决定历史实例行为。

## 11. Mapper、Repository 与领域接口差距

### 11.1 提交侧

| 能力 | 当前证据 | 判断 |
| --- | --- | --- |
| 锁定申请 | `lockApplication` + `FOR UPDATE` | 可复用 |
| 查询状态/版本 | `LockedApplication`字段和锁查询 | 可复用 |
| 创建流程实例 | 无生产Mapper方法 | 必须新增 |
| 保存definition及hash | 无列、无Mapper | 迁移后新增 |
| 创建全部节点 | 无生产Mapper方法 | 必须新增 |
| 保存rule snapshot | 列存在，无插入方法 | 必须新增 |
| 保存全部审批人快照 | 只有锁查询 | 必须新增 |
| 创建首节点任务 | `insertTask` 已有 | 可复用，但应取得生成ID/核验行数 |
| 激活首节点 | `updateNodeStatus` 可条件更新 | SQL原语可复用；领域契约仍需调整 |
| 更新申请状态 | `updateApplicationStatus` | 可复用；必须检查影响行数为1 |
| 提交幂等 | 锁、插入、完成方法已有 | 原语可复用；缺应用服务编排 |
| 写SUBMIT日志 | 无生产Mapper方法 | 必须新增 |

### 11.2 审批侧（只做依赖检查）

锁实例、节点、快照、任务以及条件更新任务/节点的 SQL 原语已存在；但按 taskId 定位并验证 task → node → instance → application 的完整关系、写审批日志、创建后续任务和批量取消剩余节点仍缺接口。它们属于3C，不应为了3B首任务创建过早实现完整审批服务。

### 11.3 `WorkflowNode.activate(newTask)`

**当前代码事实：**当前 `WorkflowNode.activate()` 无参数，并要求任务列表已经包含 PENDING任务；同一类又允许 WAITING节点没有任务（`WorkflowNode.java:22-58,108-120`）。这与3A冻结的“WAITING无任务，激活时创建任务”不一致。

**建议：**3B实现首节点事务时需要明确任务创建和节点激活的原子顺序；领域方法的最终签名 `activate(WorkflowTask newTask)` 可在3C状态机对齐时完成，但3B的持久化服务不能预先为所有WAITING节点创建PENDING任务。若3B直接调用领域模型，需提前完成该最小接口调整并配套单测；不能保留两个相互冲突的激活契约。

## 12. 事务、锁与幂等依赖

提交必须是一个数据库事务，至少包含：申请锁、幂等核对、定义解析、全节点条件计算、全节点审批人解析、definition/rule/assignee冻结、实例及全部节点写入、首任务创建、首节点激活、实例当前指针、申请状态、SUBMIT日志和幂等结果。

推荐锁顺序保持：申请 → 实例 → 节点 → 快照 → 任务 → 幂等相关记录。首次提交尚无实例时，先锁申请，再在同一事务插入实例；`uk_instance_application` 是第二道并发防线。

幂等键唯一约束是 `(actor_id,operation,idempotency_key)`，服务还必须核对 `resource_id`、`draft_version` 和规范化 request hash：

- 同键同摘要：返回首次保存结果；
- 同键不同资源或摘要：`IDEMPOTENCY_CONFLICT`；
- 不同键重复提交已非DRAFT申请：状态冲突；
- 响应丢失后重试：不得创建第二个实例、任务或日志。

任何节点解析失败、快照写入失败、首任务失败、节点激活条件更新失败、日志失败或幂等完成失败，都必须使整笔事务回滚，申请保持 DRAFT。

## 13. 调整后的 3B 实施顺序

原3B-1至3B-4方向正确，但应加入历史数据门并避免在服务实现前留下不可验证的破坏性迁移。

### 3B-1A：历史数据门与 Snapshot codec

1. 实现只读预检查 SQL及其真实 MySQL 迁移测试：实例数、每节点快照数、每节点任务数、空/无效 JSON、孤立或跨链日志。
2. 实现 definition/rule value object、严格 schemaVersion 1 codec、canonical JSON和hash。
3. 单测固定/模板定义、三类审批规则、条件AST、未知字段和未知版本。
4. 不读取或修改未经授权的目标数据库。

### 3B-1B：受控 Migration

1. 根据预检查结果选择空库直接约束或非空库分阶段回填路径。
2. 增加 definition JSON/hash。
3. 在重复检查为零后增加快照及任务的节点唯一约束。
4. 增强日志关系链。
5. 用 MySQL 8.4.13 验证空库、合法历史夹具、重复/不可恢复夹具和迁移失败原子性。

### 3B-2：创建型 Mapper 与提交计划

1. 增加实例、节点、审批人快照、日志插入接口并返回生成ID/影响行数。
2. 构建内存提交计划：一次解析 definition、全部条件和全部适用节点审批人。
3. 保证所有节点使用同一 `effectiveAt`，每个适用节点恰好一名审批人。
4. Mapper测试覆盖JSON、外键、唯一键和完整关系链。

### 3B-3：提交服务与首节点激活

1. 在单事务中完成锁、幂等、全路径冻结和全部写入。
2. 只为首个适用节点创建任务；后续适用节点保持WAITING且无任务；条件不满足节点为SKIPPED。
3. 激活首节点、更新实例指针和申请状态，写SUBMIT日志，保存幂等响应。
4. 对每个条件更新检查影响行数。

### 3B-4：真实 MySQL 与并发验收

覆盖成功、多节点仅首任务、Resolver失败全回滚、快照/任务/日志失败全回滚、同键重放、同键冲突、不同键重复提交、两连接并发提交及全部数据库约束。通过后才能进入3C。

## 14. 测试与环境准备

**当前代码事实：**真实数据库测试通过 `STAGE2A_TEST_DB_URL`、`STAGE2A_TEST_DB_USERNAME` 和 `STAGE2A_TEST_DB_PASSWORD` 启用；迁移测试会创建随机 schema；写 Mapper 测试已覆盖显式行锁、条件更新并发、任务唯一和幂等唯一竞争（`WorkflowWriteMapperIntegrationTests.java:30-176`；`WorkflowAssigneeSnapshotMigrationTests.java:15-305`；`CourseApplicationFieldsMigrationTests.java:16-688`）。

前一阶段归档的 167/167 通过只能作为既有基线，不能描述成本阶段新测试结果。本阶段没有运行任何测试。

后续可复用5C-2D-2D的受控环境模式：精确 `mysql:8.4.13`、独立临时容器、internal network、tmpfs、无published port、回环代理、随机凭据和schema，以及经审查的临时 schema 最小权限。新增测试需特别覆盖：

- V5（或实际下一版本）在空库和历史夹具上的迁移行为；
- 快照严格往返与hash稳定性；
- 一个节点第二份快照/任务被数据库拒绝；
- 提交事务全回滚；
- 两连接并发提交只有一个成功；
- 幂等重放只产生一实例、一首任务、一日志；
- 测试结束随机schema数量归零，临时资源完整清理。

## 15. BLOCKER 与非阻断限制

### 15.1 进入3B-1的限制

当前没有阻止编写 codec、预检查和迁移测试的设计问题，因此不是 `BLOCKED`。但以下是收紧生产 schema 前的硬门：

1. 明确隔离且获授权的目标数据库基数检查；
2. 历史实例可恢复性分类；
3. 多快照和多任务重复检查；
4. 日志孤立/跨链检查；
5. 空库快速路径或历史回填路径的明确选择；
6. 真实 MySQL 8.4.13 迁移测试通过。

任一项未满足，不得直接部署带 NOT NULL/唯一约束的迁移。

### 15.2 非阻断限制

- 已发布模板尚无数据库级不可变保护；新实例可通过完整快照隔离，模板管理仍需后续收口。
- 3A schema比当前代码领先：codec、hash、definition列尚未实现。
- `approvalMode`模型支持ALL/ANY_ONE，但基础Resolver和本阶段约束冻结一人；启用多人前必须另行迁移并调整状态机。
- 历史审批人显示名不冻结，不影响用户ID授权证据；如课程明确要求原名展示再最小扩展。
- 大量实现仍在未提交工作区，存在可恢复性和协作风险，但不改变本次技术预检结论。

## 16. 最终建议

结论维持 `READY_WITH_LIMITATIONS`。

可以进入受控的3B-1A：先实现历史数据预检查、Snapshot codec和真实MySQL迁移测试。只有在目标数据库只读核验表明历史为空，或非空历史已经完成可靠分类和显式回填方案后，才进入3B-1B的约束收紧。后续按“创建型Mapper与提交计划 → 单事务提交与首节点激活 → 真实MySQL并发验收”推进。

本报告不授权修改数据库、运行迁移或自动进入3B-1；实际实施需等待下一步指示。

## 17. 2026-12-05 全项目复审关闭记录

3B-1 至 3C、V5/V6/V7、真实 MySQL 205/205 和 HTTP/HTTPS Chrome 验收已经关闭新数据链路的实施前阻断项。新实例不会从当前模板伪造历史 Snapshot，Approval Log 新数据也有完整关系约束。

本轮仍没有历史业务数据库副本或访问授权，不能验证旧实例、旧节点和旧日志的实际分布；`LEGACY_MISSING` / `LEGACY_UNVERIFIED` 继续保留。当前状态从“准备实施”更新为 `PASS_WITH_LIMITATIONS`，限制仅指历史数据库和未提交资产，不代表当前新写入路径失败。
