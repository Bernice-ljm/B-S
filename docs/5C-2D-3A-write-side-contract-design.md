# 5C-2D-3A 审批写侧契约与持久化设计冻结

## 1. 冻结结论

原审查结论：`READY_WITH_LIMITATIONS`。

当前复审结论（2026-12-05）：`PASS`。

本报告冻结 5C-2D-3B 与 5C-2D-3C 使用的写侧契约：

1. 流程实例保存完整 `definition_snapshot`；每个实例节点保存从该定义派生的 `rule_snapshot`；实际审批人继续使用关系型 `workflow_node_assignees` 保存。三者职责不同，不互相替代。
2. 提交时计算全部节点条件，并使用同一个 `effectiveAt` 解析全部适用节点的实际审批人。任一适用节点解析失败时，申请保持 `DRAFT`，不得创建任何流程记录。
3. 采用任务生命周期方案 B：提交时创建全部节点和全部审批人快照，只创建首个适用节点的任务；后续节点在激活事务中依据已冻结快照创建任务。
4. `WorkflowNode.activate()` 冻结为接收新任务的原子领域操作，不再允许无参激活。WAITING 节点在激活前没有任务。
5. 提交和审批分别使用一个本地数据库事务；不引入消息队列、分布式事务或运行时重新解析审批人。
6. 提交和审批均使用客户端生成、重试复用的幂等键；服务端将资源、操作和规范化命令摘要与幂等记录绑定。
7. 下一阶段需要新增 Migration、创建型 Mapper 和 Application Service。当前未实现这些能力，报告中的接口名和 JSON schema 均为冻结建议，不描述为现有代码。

限制包括：当前数据库没有 `definition_snapshot` 列；快照表允许同一节点出现多个审批人；审批日志的独立外键不能证明 application、instance、node、task 属于同一条关系链；已发布模板也没有数据库级不可变保护。这些问题已给出确定的迁移与服务契约，可以在 3B/3C 内受控解决，因此不构成开始实现前的设计阻断。

## 2. 审查范围与方法

本阶段只读取现有 Java、MyBatis XML、Flyway Migration、测试和阶段文档，重点对照：

- `docs/5C-2D-3-task-creation-and-activation-design-review.md`
- `docs/5C-2D-2B-mysql-integration-test-acceptance.md`
- `docs/5C-2D-2B-resolver-readiness-review.md`
- `docs/5C-2D-2C-mysql-test-privilege-review.md`
- `docs/5C-2D-2D-mysql-test-privilege-validation.md`
- `docs/中期设计文档.md`

报告用以下标记区分证据与设计：

- **当前代码事实**：现有类、方法、字段、SQL 或约束能够直接证明。
- **设计推断**：现有构件组合后可实现，但尚无生产用例验证。
- **冻结建议**：3B/3C 必须按此实现和验收的新契约。

本阶段没有运行 Maven、Flyway、数据库或 Docker，没有修改源代码、测试、Migration 或配置。

## 3. Git 与工作区基线

| 检查项 | 审查开始时结果 |
| --- | --- |
| 分支 | `master` |
| HEAD | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| `origin/master` | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| 暂存区 | 空 |
| 默认 `git status --short` 条目 | 59 |
| 前置阶段文档 | 5 份均存在 |
| 本报告写入前状态 | 不存在 |

59 项状态与 5C-2D-3 结束时一致。现有流程定义、Resolver、运行时、V3/V4 和阶段文档仍是未提交工作区资产；本报告不改变这些文件。

## 4. 当前架构事实

### 4.1 流程定义

固定流程与自定义模板使用不同版本引用：

- 固定流程使用 `FixedWorkflowVersionReference.versionKey`，节点使用 `FixedWorkflowNodeReference.nodeKey`（`FixedWorkflowVersionReference.java:3-8`；`FixedWorkflowNodeReference.java:3-8`）。
- 自定义流程使用 `TemplateWorkflowVersionReference(templateId, templateVersionId, versionNo)`，节点使用 `TemplateWorkflowNodeReference.templateNodeId`（`TemplateWorkflowVersionReference.java:3-9`；`TemplateWorkflowNodeReference.java:3-8`）。

`WorkflowPlanDefinition` 包含版本引用、业务类型、有序节点和条件字段；每个 `WorkflowNodeDefinition` 包含稳定引用、顺序、名称、审批模式、审批人规则和条件来源（`WorkflowPlanDefinition.java:8-15`；`WorkflowNodeDefinition.java:5-7`）。

当前规则类型只有：

- `ApplicantDepartmentDutyRule(dutyKey)`。
- `FixedDepartmentDutyRule(departmentCode,dutyKey)`。
- `DirectUserRule(userId)`。

当前条件文档已有严格 schemaVersion 1，根节点支持 `ALWAYS / ALL_OF / ANY_OF / COMPARISON`，解析器拒绝未知字段、未知版本和过深/过大的表达式（`ConditionExpressionParser.java:22-32,49-82,84-109`）。

**当前代码事实：**数据库实例只保存模板版本 ID或固定版本键；节点表有 `rule_snapshot JSON NOT NULL`，没有实例级 `definition_snapshot`（`V1__init_schema.sql:368-410`）。当前没有完整流程定义快照构建器或序列化器。

**当前代码事实：**模板读取器要求模板和版本均为 `PUBLISHED`，但未发现模板写服务或数据库触发器阻止已发布节点原位修改（`PublishedWorkflowTemplateAdapter.java:34-48`）。因此模板版本 ID本身不是完整冻结证据。

### 4.2 Resolver

`ApproverResolutionRequest` 包含规则、审批模式、申请人 ID、申请人部门 ID 和 `Instant effectiveAt`（`ApproverResolutionRequest.java:9-23`）。`DefaultApproverResolver`：

- 只选择唯一 PRIMARY。
- 不使用 BACKUP 自动回退。
- 判断用户、部门、职位 ACTIVE。
- 处理 DIRECT_USER 不存在、非 ACTIVE、自审批。
- 返回结构化失败。
- 成功时只返回一个 `ResolvedApprover`。

证据见 `DefaultApproverResolver.java:28-87`。候选查询使用同一请求时点，并在 SQL 层实现 `[validFrom,validTo)`；Resolver 不写数据库。该契约足以在一次提交中依次解析所有适用节点。

### 4.3 审批人快照

实际表名是 `workflow_node_assignees`。当前没有名为 `WorkflowAssigneeSnapshot` 的独立领域类；写侧只存在读取投影 `LockedWorkflowAssigneeSnapshot`（`LockedWorkflowAssigneeSnapshot.java:5-7`）。

现有字段为：`id`、`node_id`、`assignee_id`、`assignee_sequence_no`、`resolution_type`、`source_assignment_id`、`created_at`。现有约束保证：

- 节点和用户存在。
- POSITION_ASSIGNMENT 的 assignment 与 user 匹配。
- 同一节点的审批人 ID和序号分别唯一。
- DIRECT_USER 不带 assignment；POSITION_ASSIGNMENT 必须带 assignment。

证据见 `V3__add_workflow_node_assignee_snapshots.sql:16-40`。

该表冻结了实际执行身份和解析来源，但现有唯一键仍允许同一节点插入序号 1、2 的不同用户。基础阶段“一节点一名实际审批人”还没有数据库级唯一约束。

### 4.4 节点、任务、日志和幂等

节点状态为 `WAITING / PENDING / APPROVED / REJECTED / SKIPPED / CANCELLED`；任务状态为 `PENDING / APPROVED / REJECTED / CANCELLED`（`WorkflowNodeStatus.java:3-10`；`WorkflowTaskStatus.java:3-8`）。

`WorkflowNode.activate()` 当前要求节点为 WAITING，且任务列表已经包含 PENDING 任务（`WorkflowNode.java:50-58`）。同一类又允许 WAITING 节点没有任务（同文件 `115-119`），现有测试也构造了无任务的 WAITING 节点（`WorkflowInstanceTests.java:99-109`）。这是本阶段必须冻结的生命周期冲突。

任务通过 `assignee_snapshot_id`、`node_id` 和 `initial_assignee_id` 的组合外键绑定到快照；`uk_task_snapshot` 防止同一快照创建两个任务（`V3__add_workflow_node_assignee_snapshots.sql:58-67`）。

`WorkflowWriteMapper` 已有申请、实例、节点、快照、任务和幂等记录的锁定读取，以及条件状态更新、任务插入和幂等写入；缺少实例、节点、快照、审批日志的创建方法（`WorkflowWriteMapper.java:17-44`）。

`idempotency_records` 以 `(actor_id,operation,idempotency_key)` 唯一；`approval_logs` 以 `idempotency_record_id` 唯一（`V1__init_schema.sql:437-489`）。现有生产代码未编排这两个表。

## 5. 三类 Snapshot 最终契约

### 5.1 总体职责

| 快照 | 存储位置 | 唯一职责 | 运行时用途 |
| --- | --- | --- | --- |
| `definition_snapshot` | `workflow_instances` 新增 JSON 列 | 保存提交时采用的完整流程定义 | 历史还原、完整性校验；不在审批时重新路由 |
| `rule_snapshot` | 现有 `workflow_instance_nodes.rule_snapshot` | 保存单个运行节点的可执行规则投影及条件结果 | 节点审计、详情展示、快照一致性校验 |
| `assignee_snapshot` | 现有关系表 `workflow_node_assignees` | 保存该节点解析出的实际审批人及来源 | 任务创建和审批权限依据 |

`definition_snapshot` 是完整历史定义的权威归档；`rule_snapshot` 是由同一个冻结构建器生成的节点级执行投影；`assignee_snapshot` 是 Resolver 结果。Application Service 不允许分别拼装三类快照。

为防止两个 JSON 事实源分叉，实例保存 `definition_snapshot_hash`，节点 `rule_snapshot` 保存同一个 `definitionHash` 和自身 `nodeDefinitionHash`。写入前以结构化对象比较节点投影与 definition 中对应节点；数据库写入后不提供更新接口。

### 5.2 `definition_snapshot` schemaVersion 1

#### 字段契约

| 字段 | 类型 | 语义 |
| --- | --- | --- |
| `schemaVersion` | integer，固定 1 | 快照文档版本，执行语义 |
| `businessType` | enum string | `PROCUREMENT/TRAVEL/REIMBURSEMENT/CUSTOM`，执行语义 |
| `source` | object | 固定流程或模板版本来源，执行和审计语义 |
| `effectiveAt` | ISO-8601 UTC instant | 全节点 Resolver 共同有效时点，执行证据 |
| `conditionFields` | array | 条件可引用字段的 key/type/required，执行语义 |
| `nodes` | ordered array | 全部节点完整定义，数组顺序必须与 sequenceNo 一致 |

每个节点保存：

- `nodeReference`：固定节点 key 或 templateNodeId。
- `sequenceNo`：执行顺序。
- `nodeName`：历史展示信息。
- `approvalMode`：当前仍保存真实定义值；3B只允许生成一个审批人。
- `approverRule`：类型和全部参数。
- `condition`：规范化条件 AST 文档。

节点名称属于展示信息；其余字段影响解析、条件判断或顺序，属于执行语义。`effectiveAt` 必须与申请 `submitted_at` 使用同一个服务端时点。

#### 固定流程 JSON 示例

```json
{
  "schemaVersion": 1,
  "businessType": "PROCUREMENT",
  "source": {
    "type": "FIXED",
    "fixedWorkflowVersionKey": "PROCUREMENT_WORKFLOW_V1"
  },
  "effectiveAt": "2026-12-04T08:30:15.123Z",
  "conditionFields": [],
  "nodes": [
    {
      "nodeReference": {
        "type": "FIXED_NODE",
        "nodeKey": "DEPARTMENT_MANAGER_APPROVAL"
      },
      "sequenceNo": 1,
      "nodeName": "部门负责人审批",
      "approvalMode": "SINGLE",
      "approverRule": {
        "type": "APPLICANT_DEPARTMENT_DUTY",
        "dutyKey": "DEPARTMENT_MANAGER"
      },
      "condition": {
        "schemaVersion": 1,
        "root": { "type": "ALWAYS" }
      }
    },
    {
      "nodeReference": {
        "type": "FIXED_NODE",
        "nodeKey": "FINANCE_APPROVAL"
      },
      "sequenceNo": 2,
      "nodeName": "财务审批",
      "approvalMode": "SINGLE",
      "approverRule": {
        "type": "FIXED_DEPARTMENT_DUTY",
        "departmentCode": "FINANCE",
        "dutyKey": "FINANCE_APPROVER"
      },
      "condition": {
        "schemaVersion": 1,
        "root": { "type": "ALWAYS" }
      }
    }
  ]
}
```

#### 自定义流程来源示例

```json
{
  "type": "TEMPLATE",
  "templateId": 21,
  "templateVersionId": 37,
  "versionNo": 3
}
```

自定义节点引用使用：

```json
{
  "type": "TEMPLATE_NODE",
  "templateNodeId": 104
}
```

DIRECT_USER 规则使用：

```json
{
  "type": "DIRECT_USER",
  "userId": 42
}
```

条件表达式沿用当前 `ConditionExpressionParser` 的 schemaVersion 1。例如：

```json
{
  "schemaVersion": 1,
  "root": {
    "type": "COMPARISON",
    "field": "amount",
    "operator": "GTE",
    "value": 10000.00
  }
}
```

本报告不新增规则类型、条件操作符或字段类型。

### 5.3 `rule_snapshot` schemaVersion 1

每个节点单独保存一个 JSON 文档：

```json
{
  "schemaVersion": 1,
  "definitionHash": "sha256:0123456789abcdef...",
  "nodeDefinitionHash": "sha256:abcdef0123456789...",
  "source": {
    "type": "FIXED",
    "fixedWorkflowVersionKey": "PROCUREMENT_WORKFLOW_V1"
  },
  "nodeReference": {
    "type": "FIXED_NODE",
    "nodeKey": "FINANCE_APPROVAL"
  },
  "sequenceNo": 2,
  "nodeName": "财务审批",
  "approvalMode": "SINGLE",
  "approverRule": {
    "type": "FIXED_DEPARTMENT_DUTY",
    "departmentCode": "FINANCE",
    "dutyKey": "FINANCE_APPROVER"
  },
  "condition": {
    "schemaVersion": 1,
    "root": { "type": "ALWAYS" }
  },
  "conditionResult": true
}
```

冻结规则：

1. 每个实例节点必须保存一个 `rule_snapshot`；流程实例不再另存第二份节点级规则 JSON。
2. `source`、`nodeReference`、顺序、名称、审批模式、规则和条件必须等于 `definition_snapshot.nodes[sequenceNo-1]`。
3. `conditionResult` 是本次提交的求值结果；`definition_snapshot` 只保存定义，不保存结果。
4. 节点关系列 `sequence_no/node_name/approval_mode/condition_result_snapshot` 是查询与约束投影，必须与 rule JSON 相同。写入器一次绑定，不提供更新接口。
5. `definitionHash` 是 canonical definition JSON 的 SHA-256；`nodeDefinitionHash` 是不含 `conditionResult` 和两个 hash 字段的 canonical 节点定义 SHA-256。
6. 固定流程和模板只通过 `source.type` 与对应字段区分；不允许字段混用。
7. 反序列化必须先按 `schemaVersion` 分派，再执行严格字段、枚举、数值范围、节点引用和 source 一致性校验。未知字段和不支持的 schemaVersion 均拒绝作为执行输入；历史管理页面可显示原始 JSON，但不得猜测执行语义。

### 5.4 `assignee_snapshot` 契约

基础阶段继续使用关系型 `workflow_node_assignees`，不再增加第三个 JSON 文档。冻结字段映射为：

| 业务信息 | 存储来源 |
| --- | --- |
| 流程实例 ID | 经 `node_id → workflow_instance_nodes.instance_id` 获取 |
| 节点 ID | `node_id` |
| 节点顺序 | 经节点 `sequence_no` 获取 |
| 审批人用户 ID | `assignee_id` |
| 节点内序号 | `assignee_sequence_no`，基础阶段固定 1 |
| 解析来源 | `resolution_type` |
| 来源 assignment | `source_assignment_id` |
| duty/rule 标识 | 节点 `rule_snapshot.approverRule` |
| 解析有效时点 | 实例 `definition_snapshot.effectiveAt`，等于提交时点 |
| 快照创建时间 | `created_at` |

不重复保存 instance ID、节点顺序、dutyKey 或 schemaVersion；这些值已有受外键保护的唯一来源。关系表的版本由 Migration 控制。

基础阶段不复制用户名、邮箱、部门名和职位名。用户 ID与 source assignment 是授权和审计证据；用户后来离职、调岗或资料变化不改变快照，也不触发重新解析。历史详情可以显示“提交时审批人 ID/解析来源”和当前显示名。若课程后续明确要求历史名称原样显示，再单独增加 `assignee_display_name`，不得复制邮箱等无关资料。

### 5.5 JSON 序列化规范

- 数据库列使用 MySQL 8.4 `JSON`；现有 Mapper 已用 `CAST(... AS CHAR)` 读取 JSON 字符串（`WorkflowWriteMapper.xml:14-18`）。
- 字段名统一 lower camel case。
- UTF-8，无 BOM。
- 时间统一 ISO-8601 UTC instant，包含 `Z`；不在快照中使用本地无时区时间。
- 必填字段不得用 null 表示缺省；不适用字段直接省略。例如 FIXED source 不出现 template 字段。
- 数组顺序具有业务意义；nodes 必须按 sequenceNo，conditionFields 按 fieldKey 排序。
- 普通存储不依赖 JSON 对象字段顺序；计算 hash 时使用 canonical JSON：对象键按字典序、数组保持语义顺序、无无意义空白、数字使用稳定十进制表示。
- 反序列化严格拒绝未知字段；升级时新增 schemaVersion 和独立 reader，不修改版本 1含义。
- 历史快照只读。禁止 UPDATE `definition_snapshot`、`rule_snapshot` 或 `workflow_node_assignees` 的普通生产接口。
- 不引入通用脚本或任意多态 JSON 框架；只为上述封闭类型编写显式 codec。

## 6. 节点与任务生命周期冻结

### 6.1 方案比较与选择

| 方案 | 结果 |
| --- | --- |
| A：提交创建全部任务 | 会使未激活节点产生 PENDING 任务；现有任务枚举没有 WAITING，容易被待办查询或错误写入口视为可操作 |
| B：提交创建全部节点和快照，只创建当前任务 | 审批人已冻结，未激活节点没有可操作任务；与设计文档 `createPendingTasks(firstApplicableNode)` 一致 |
| C：激活时重新解析审批人 | 组织变化会改变已提交路径，违反冻结规则 |

冻结选择：方案 B。

### 6.2 创建与转换时机

1. 提交时创建全部节点。
2. 条件为 true 的全部节点在提交时创建唯一审批人快照；SKIPPED 节点没有审批人快照。
3. 提交时只为第一个适用节点创建任务。
4. 首节点及首任务在同一提交事务中进入 PENDING。
5. 当前任务批准并使节点完成后，在同一审批事务中为下一个 WAITING 节点创建任务并激活。
6. 任务批准/拒绝时立即进入对应终态；一个任务只能完成一次。
7. 当前节点批准后才推进；拒绝后不创建后续任务，所有 WAITING 节点变为 CANCELLED，SKIPPED 保持不变。

### 6.3 状态转换表

| 对象 | 起始 | 事件 | 目标 | 必要条件 |
| --- | --- | --- | --- | --- |
| 节点 | 创建 | 条件 false | `SKIPPED` | 无快照、无任务 |
| 首节点 | 创建 | 提交成功 | `PENDING` | 条件 true、快照和唯一 PENDING 任务已准备 |
| 后续节点 | 创建 | 提交成功 | `WAITING` | 条件 true、已有快照、无任务 |
| 后续节点 | `WAITING` | 前节点批准 | `PENDING` | 同事务创建唯一任务 |
| 节点 | `PENDING` | 当前任务批准 | `APPROVED` | actor是任务审批人 |
| 节点 | `PENDING` | 当前任务拒绝 | `REJECTED` | actor是任务审批人 |
| 节点 | `WAITING` | 流程拒绝/撤回 | `CANCELLED` | 不创建任务 |
| 任务 | 不存在 | 节点激活 | `PENDING` | 从该节点唯一快照创建 |
| 任务 | `PENDING` | 批准 | `APPROVED` | 条件更新命中 1行 |
| 任务 | `PENDING` | 拒绝 | `REJECTED` | 条件更新命中 1行 |
| 任务 | `PENDING` | 流程终止 | `CANCELLED` | 仅当前已存在任务需要取消 |

### 6.4 `WorkflowNode.activate()` 最终契约

**冻结建议：**3C 将无参 `activate()` 替换为等价于下述语义的领域操作：

```text
activate(WorkflowTask newTask)
```

前置条件：

- 节点状态为 WAITING。
- `conditionResultSnapshot == true`。
- 节点当前任务集合为空。
- `newTask` 非空、状态为 PENDING、未处理。
- `newTask.nodeId` 与节点一致。
- `newTask.assigneeSnapshotId` 指向该节点唯一快照；此项由数据库组合外键和 Application Service校验。

后置条件：任务加入节点，节点变为 PENDING，`actedAt` 仍为空。任一条件不满足时拒绝转换。

首节点可以通过同一个工厂契约直接构造成“节点 PENDING + 一个 PENDING 任务”。Application Service 的持久化顺序为插入任务后条件更新节点；两步必须处于同一事务。领域对象的操作原子性不代表两条 SQL 可脱离事务。

## 7. 提交 Application Service 事务契约

### 7.1 输入与输出

冻结的提交命令至少包含：

- `applicationId`
- `expectedDraftVersion`
- `idempotencyKey`

actor ID只能来自认证上下文。模板版本来自锁定的申请记录，不能由客户端在提交时替换。输出为稳定的提交结果摘要，至少包含 applicationId、workflowInstanceId、currentNodeId、currentTaskId、applicationStatus 和 submittedAt，并保存到幂等记录。

### 7.2 单事务步骤

1. 从认证上下文取得 actor，校验幂等键格式。
2. `SELECT applications ... FOR UPDATE`；不存在则返回 NOT_FOUND。
3. 确认 actor是申请人，并检查资源访问权限。
4. 锁定 `(actor,SUBMIT_APPLICATION,idempotencyKey)` 幂等记录：
   - SUCCEEDED 且 resource/hash一致：返回 savedResult。
   - 相同 key但资源/hash不同：返回 `IDEMPOTENCY_CONFLICT`。
   - 首次请求：插入 PROCESSING 记录。
5. 确认申请为 DRAFT 且 `row_version == expectedDraftVersion`，执行完整业务提交校验。
6. 解析固定流程或指定模板版本；对模板记录执行事务内重新读取并确认仍为 PUBLISHED、版本和部门适用性未变。
7. 取得一个服务端 `Instant effectiveAt`；解析条件 AST，构造冻结条件上下文，计算全部节点。
8. 对全部条件 true 节点使用同一个 effectiveAt 调用 Resolver。任何 `Failure` 或异常立即使事务失败。
9. 构造并严格自校验 definition/rule/assignee snapshots；确认至少一个适用节点。
10. 插入流程实例（暂时 currentNodeId=null）、全部节点和全部适用节点快照。
11. 从首节点快照创建唯一任务，将首节点设为 PENDING，再设置实例 currentNodeId。
12. 以状态和 rowVersion 条件更新申请为 IN_APPROVAL，并写同一个 submittedAt；受影响行数必须为 1。
13. 写 SUBMIT 日志，其 nodeId/taskId 为 null，resultStatus为 IN_APPROVAL。
14. 完成幂等记录并保存响应 JSON。
15. 提交事务后返回响应。

步骤 2–14 必须在同一数据库事务。定义的纯内存适配、JSON codec选择和静态命令格式校验可以在事务外预处理，但数据库定义、申请内容、组织候选和状态必须在事务内重新读取。Resolver 查询应加入外层写事务；其内部 `readOnly=true` 会参与同一 Spring 事务。

使用默认 InnoDB `REPEATABLE READ` 即可，不建议全局调整隔离级别。正确性依赖申请行锁、唯一约束和条件更新，而不是依赖范围查询幻读。若模板发布管理允许并发原位修改，提交应锁定版本及节点行；长期方案仍是禁止已发布版本原位修改。

后续节点解析失败、快照/任务/节点写入失败、申请条件更新为 0、日志或幂等完成失败，均回滚整个事务。数据库提交成功但响应丢失由同 key重放 savedResult处理。

## 8. 审批 Application Service 事务契约

### 8.1 输入

- `taskId`
- `action`：3C只允许 `APPROVE` 或 `REJECT`
- `comment`：标准化为去除首尾空白后的字符串；REJECT 必填
- `idempotencyKey`

actor ID来自认证上下文。请求不接受 actorUserId、nextNodeId、nextAssigneeId 或结果状态。

### 8.2 锁定和执行顺序

1. 只读使用 taskId定位 applicationId、instanceId、nodeId；该查询只用于确定锁顺序，不授予权限。
2. 依次锁定 application → workflow instance → current node → task。
3. 在持锁状态下重新验证 task仍属于该 application/instance/node 关系链。
4. 验证申请 IN_APPROVAL、实例 PENDING、`instance.currentNodeId==node.id`、节点 PENDING、任务 PENDING。
5. 验证 `task.assigneeId==actorId` 且 actor不是申请人。
6. 查询/创建操作名为 `ACT_ON_TASK` 的幂等记录；resourceId固定为 taskId，请求 hash绑定 taskId、action和标准化 comment。
7. 相同 key、相同资源/hash且已成功：在完成上述身份与关系检查后返回 savedResult。相同 key不同命令返回 `IDEMPOTENCY_CONFLICT`。
8. 条件更新任务为 APPROVED或REJECTED；受影响行数必须为 1。
9. 更新当前节点：基础阶段一任务即节点结果。
10. APPROVE：锁定下一个 sequence更大的 WAITING 节点及其唯一快照；创建一个任务，条件更新节点 WAITING→PENDING，并更新实例 currentNodeId。不存在下一节点时完成实例和申请。
11. REJECT：当前节点 REJECTED，其余 WAITING节点 CANCELLED；不创建新任务；实例和申请 REJECTED，currentNodeId清空。
12. 写一条审批日志并完成幂等记录。
13. 提交事务。

非当前审批人、伪造 taskId、后续节点提前操作、已完成任务使用新 key再次操作均返回稳定的无权限或状态冲突，不写日志、不推进节点。两个并发请求只能有一个任务条件更新命中；另一个在获得锁后重放同 key结果或返回状态冲突。

## 9. 幂等契约

### 9.1 通用格式

- 幂等键由客户端生成，建议 UUID，服务端只接受 1–80 个可打印 ASCII 字符。选择 80 是因为 `approval_logs.request_key` 当前为 `VARCHAR(80)`，虽然幂等表列允许 120。
- 客户端对同一次网络重试必须复用同一个键；新的用户意图使用新键。
- `request_hash` 使用 SHA-256 小写十六进制，对 canonical command JSON计算。
- PROCESSING记录、业务变更、日志、savedResult与 SUCCEEDED 状态必须在同一事务中提交。失败事务不保留独立 PROCESSING占位。

### 9.2 提交幂等

- operation：`SUBMIT_APPLICATION`。
- resourceId：applicationId。
- hash：`applicationId + expectedDraftVersion + templateVersionReference + canonicalSubmittedContent`。
- 同 key同 hash重试返回首次结果。
- 同 key不同 application/version/content返回 `IDEMPOTENCY_CONFLICT`。
- 同申请不同 key再次提交：若第一次已成功，DRAFT状态检查返回 `APPLICATION_ALREADY_SUBMITTED`，不得创建第二实例。
- `uk_instance_application` 是最后一道数据库保护（`V1__init_schema.sql:378`）。

### 9.3 审批幂等

- operation：统一使用 `ACT_ON_TASK`，APPROVE和REJECT由 hash区分。这样同一 key从批准改为拒绝会冲突，不会因 operation不同而占两个幂等槽。
- resourceId：taskId。
- hash：`taskId + action + normalizedComment`。
- 同任务相同 key和命令重放保存结果。
- 同任务相同 key但动作或意见不同返回 `IDEMPOTENCY_CONFLICT`。
- 同任务不同 key在首次成功后返回 `TASK_ALREADY_COMPLETED` 或当前状态冲突，不新增日志。
- 不同用户不能重放他人的结果，因为唯一键包含 actor，且重放前仍验证任务关系和 actor身份。

## 10. 并发控制策略

| 机制 | 使用位置 | 作用 |
| --- | --- | --- |
| 行锁 `FOR UPDATE` | 申请、实例、当前节点、当前任务、幂等记录 | 固定顺序串行化同一业务资源的写操作 |
| 乐观版本 | `applications.row_version`、`workflow_instances.row_version` | 检测陈旧命令或绕过预期锁的写入 |
| 条件 UPDATE | DRAFT→IN_APPROVAL、WAITING→PENDING、PENDING任务→终态 | 受影响行数必须为1，防止先查后写竞态 |
| 唯一约束 | 一申请一实例、一节点一快照/任务、幂等键、日志幂等关联 | 拦截重复创建和重复激活 |
| 组合外键 | task→snapshot/node/user；日志关系链 | 防止跨节点或跨流程错误关联 |

并发提交由申请行锁、DRAFT/rowVersion条件更新和 `uk_instance_application`共同处理。并发审批由固定锁顺序、任务状态条件更新和日志幂等唯一键处理。重复激活由节点 WAITING条件更新和任务唯一约束处理。

Java层的状态检查用于返回清晰错误，数据库条件和约束承担最终一致性保护。不能只依赖领域对象、前端按钮禁用或普通 SELECT。

## 11. 数据库约束与索引冻结建议

本阶段不创建 Migration。下表是3B/3C必须实现并用真实MySQL验证的建议。

| 安全属性 | 当前状态 | 冻结建议 | Migration/影响 |
| --- | --- | --- | --- |
| 一申请最多一实例 | `uk_instance_application` 已有 | 保留，服务层同时锁申请 | 无新迁移 |
| 实例节点顺序唯一 | `uk_instance_sequence` 已有 | 保留并校验连续序号 | 无新迁移 |
| 完整定义快照 | 不存在 | `workflow_instances` 增加 `definition_snapshot JSON`、`definition_snapshot_hash CHAR(71)` | 需要新Migration；先检查历史实例 |
| 一节点一审批人快照 | 现有两个组合唯一键仍允许多人 | 增加 `UNIQUE(node_id)`；基础阶段固定一人 | 需要新Migration；上线前检查重复节点 |
| 一节点最多一任务 | `uk_task_snapshot` 间接保证一个快照一任务 | 在一节点一快照前提下已成立；建议再增加 `UNIQUE(node_id)` 使约束直接可见 | 需要新Migration；未来多人功能需显式迁移移除 |
| 任务只完成一次 | 无版本列；有状态条件UPDATE | 保留 `WHERE status='PENDING'`，受影响行数必须为1 | 无必需迁移，需并发测试 |
| 当前节点属于实例 | 组合FK `fk_current_node_same_instance` 已有 | 保留 | 无新迁移 |
| task绑定同节点快照和原审批人 | V3组合FK已存在 | 保留 | 无新迁移 |
| 日志幂等唯一 | `uk_approval_log_idempotency` 已有 | 保留 | 无新迁移 |
| 日志关系链一致 | 当前application/node/task分别独立FK | approval_logs增加 `workflow_instance_id`；增加 `(id,node_id)` task唯一对；用组合FK验证 instance-application、node-instance、task-node | 需要新Migration与Mapper字段扩展 |
| 幂等作用域唯一 | `(actor_id,operation,idempotency_key)` 已有 | 保留；服务核对resource/hash | 无新迁移 |

`definition_snapshot_hash` 格式冻结为 `sha256:` 加64位小写十六进制，共71字符。也可以只存64位裸摘要，但3B必须选定一种并保持与 JSON示例一致；本报告选择带算法前缀的71字符格式。

新增 definition列时不能无条件给历史实例填 `{}`。迁移必须先统计历史 `workflow_instances`：

- 如果为空，可直接增加 NOT NULL列。
- 如果非空，停止自动迁移并制定基于现有实例节点/模板版本的显式回填与审计方案；不能伪造完整定义。

日志关系链建议：

- `workflow_instances` 已有 `(id,application_id)` 唯一。
- `workflow_instance_nodes` 已有 `(id,instance_id)` 唯一。
- 为 `workflow_node_tasks` 增加 `(id,node_id)` 唯一。
- 日志增加 instance_id 后分别使用组合外键连接上述关系。
- SUBMIT日志允许 instanceId存在、nodeId/taskId为空；APPROVE/REJECT要求三者非空，可用 action CHECK约束。

现有索引已覆盖 instance按application、node按instance/status/sequence、task按assignee/status/time、日志按application/time。新增唯一键同时提供所需索引；本阶段不建议再增加通用 JSON索引。

## 12. 分层职责与接口缺口

### 12.1 Application Service

负责认证身份、事务、锁顺序、业务校验、流程/条件/Resolver编排、快照构建、状态转换、幂等、日志和稳定错误映射。建议3B/3C分别形成提交服务和任务动作服务，不把两条用例合并为通用“流程执行器”。

### 12.2 Domain

负责：

- `WorkflowInstance/WorkflowNode/WorkflowTask` 状态不变量。
- `activate(newTask)`、approve、reject、cancel转换。
- Snapshot value object与codec输入验证。
- 不允许的转换拒绝。

Domain不启动事务、不读取认证上下文、不执行Mapper，也不自行重新解析审批人。

### 12.3 Resolver

继续只把规则和候选事实转换为结构化成功/失败，不创建实例、节点、快照或任务。现有 `ApproverResolver` 不扩展写方法。

### 12.4 Repository / Mapper

负责精确SQL和持久化，不负责编排。现有能力包括锁定、条件更新、任务和幂等写入。缺失能力至少包括：

- 插入流程实例并返回ID。
- 插入实例节点并返回ID。
- 插入审批人快照并返回ID。
- 插入审批日志。
- 按taskId只读定位完整关系链。
- 锁定下一WAITING节点及其快照。
- 批量取消剩余WAITING节点。
- 读取和验证 definition/rule snapshot。

Mapper方法应返回受影响行数或生成ID；Application Service统一检查结果。Mapper不得调用Resolver、拼装业务状态机或控制事务。

## 13. 3B测试契约：提交与首节点

| 场景 | 层级 | 前置/动作 | 关键数据库结果 | 安全属性 |
| --- | --- | --- | --- | --- |
| definition快照序列化 | Unit | 固定/模板定义codec往返 | canonical hash稳定，字段完整 | 定义可恢复 |
| rule快照严格读取 | Unit | 合法、未知字段、未知版本JSON | 合法通过；未知内容拒绝 | 不猜测历史语义 |
| 三类规则JSON | Unit | 部门职责、Finance、DIRECT_USER | 参数无丢失，类型严格 | 与当前规则一致 |
| 条件AST快照 | Unit | ALWAYS及复合/比较条件 | schemaVersion 1往返一致 | 条件语义冻结 |
| 单节点提交 | MySQL Integration | DRAFT差旅提交 | 1实例、1节点、1快照、1任务、1日志 | 原子提交 |
| 多节点提交 | MySQL Integration | 采购/报销提交 | 全节点/快照存在，仅首节点有任务 | 全路径冻结 |
| Finance顺序 | MySQL Integration | 费用流程提交 | 第二节点WAITING，Finance人已冻结，无任务 | 不提前审批 |
| 模板修改后历史不变 | MySQL Integration | 提交后改变模板测试夹具 | definition/rule/assignee均不变 | 历史独立 |
| 用户资料/任职变化 | MySQL Integration | 提交后停用或调岗 | 快照user/source不变 | 不重新解析 |
| 后续节点Resolver失败 | Integration | 首节点成功、第二节点失败 | 零流程记录，申请DRAFT | 无半成品 |
| 快照/首任务/激活失败 | MySQL Integration | 注入FK/唯一/条件冲突 | 所有写入回滚 | 事务原子性 |
| 相同key重放 | MySQL Integration | 成功后重复同命令 | 返回同结果，一实例一日志 | 提交幂等 |
| 相同key不同hash | MySQL Integration | 修改版本或内容重试 | IDEMPOTENCY_CONFLICT | 防结果串用 |
| 不同key重复提交 | MySQL Integration | 成功后新key提交 | 状态冲突，一实例 | 业务唯一性 |
| 两连接并发提交 | MySQL Integration | 同一DRAFT同时提交 | 仅一事务成功 | 行锁/唯一约束 |

3B还必须验证 definition列Migration在空库成功、非空历史实例时按设计停止或经过审计回填；不得只在H2测试。

## 14. 3C测试契约：审批与顺序推进

| 场景 | 层级 | 前置/动作 | 关键数据库结果 | 安全属性 |
| --- | --- | --- | --- | --- |
| activate(newTask) | Unit | WAITING无任务节点 | 任务加入且节点PENDING | 生命周期一致 |
| 非法激活 | Unit | 非WAITING、已有任务、错节点任务 | 全部拒绝 | 防重复激活 |
| 正确审批人批准 | MySQL Integration | 当前任务PENDING | 任务/节点APPROVED，下一任务唯一创建 | 顺序推进 |
| 正确审批人拒绝 | MySQL Integration | 当前任务PENDING | 当前REJECTED、流程终止、WAITING取消 | 终止一致性 |
| 非当前审批人 | Integration | 其他actor提交taskId | 无状态变化、无日志 | 写侧鉴权 |
| 后续节点提前审批 | MySQL Integration | WAITING节点无任务或伪造ID | 拒绝 | currentNode约束 |
| 同key重放 | MySQL Integration | 首次成功后相同请求 | 返回savedResult，无重复日志/推进 | 审批幂等 |
| 同key不同动作 | MySQL Integration | APPROVE后同key REJECT | IDEMPOTENCY_CONFLICT | 命令绑定 |
| 新key重复审批 | MySQL Integration | 已完成任务再次动作 | TASK_ALREADY_COMPLETED，无新日志 | 状态保护 |
| 两连接并发审批 | MySQL Integration | 同任务同时批准/拒绝 | 只有一个条件更新和一个日志成功 | 并发安全 |
| 并发重复激活 | MySQL Integration | 两事务推进同一下一节点 | 仅一任务，至多一PENDING节点 | 唯一与锁 |
| 日志关系链错误 | MySQL Integration | 跨节点task/node组合 | 组合FK拒绝 | 审计完整性 |
| 推进中任一步失败 | MySQL Integration | 插任务后制造节点更新失败 | 当前审批动作和新任务全部回滚 | 原子推进 |

## 15. 实施切分

### 15.1 5C-2D-3B：流程提交与首节点任务创建

范围冻结为：

- Snapshot value objects、严格codec、canonical hash。
- definition/log关系链及单人约束Migration。
- 创建型Mapper与对应真实MySQL约束测试。
- 提交Application Service。
- 全节点条件计算和审批人解析。
- 全定义、节点规则和实际审批人冻结。
- 首节点任务创建、激活、提交日志和幂等。
- 并发提交和回滚测试。

不单独增加Snapshot实现阶段。Snapshot codec、Migration和提交写入相互依赖，放在3B能以完整事务验收，避免只生成没有生产消费者的孤立模型。3B可在内部按“codec → Migration/Mapper → Service → MySQL测试”分小提交。

### 15.2 5C-2D-3C：审批操作与顺序节点推进

范围冻结为：

- `WorkflowNode.activate(newTask)`及基础单人状态机对齐。
- 审批Application Service与task关系定位查询。
- 当前审批人写侧鉴权。
- 任务/节点/实例/申请状态更新。
- 下一节点任务创建和激活。
- 拒绝终止、审批日志和审批幂等。
- 并发审批、重复激活和事务回滚真实MySQL测试。

3C不实现多人ALL/ANY_ONE、BACKUP回退、转办、代理、提醒、通知消费或复杂事件架构。

## 16. 未决问题与风险

以下是非阻断限制，3B开始前不需要重新做架构决策，但实现时必须按冻结规则处理：

1. **历史实例迁移前置条件未知。**新增 NOT NULL definition列前必须查询实际实例数量；存在历史数据时不得填假快照。
2. **模板发布不可变性尚未实现。**3B通过完整实例快照保护运行语义；模板管理写服务仍需在后续禁止已发布版本原位修改。
3. **固定流程条件字段当前为空。**schema支持 conditionFields；未来固定流程增加金额条件时必须发布新固定版本键，不能修改V1含义。
4. **approvalMode契约宽于基础实现。**定义快照保留原值，但3B Resolver仍只冻结一人；3C按单任务处理。启用多人前必须独立迁移唯一约束和状态机。
5. **历史显示名不冻结。**不影响授权和执行证据；若验收要求原始文字展示，再增加最小显示名字段。
6. **工作区未提交资产较多。**这是可恢复性和提交治理风险，不改变本报告的写侧契约。

## 17. 最终设计冻结结论

以下关键语义已经明确：

- `definition_snapshot` 与 `rule_snapshot` 的职责、schema和一致性关系。
- assignee关系快照的最小字段和历史证据边界。
- 全节点提交时解析与冻结策略。
- 节点、快照和任务的创建时机。
- `WorkflowNode.activate(newTask)`契约。
- 提交事务和审批事务的原子边界。
- 提交与审批的幂等资源、operation和hash语义。
- 行锁、版本、条件更新、唯一约束与组合外键的分工。
- 3B和3C的实现范围及真实MySQL验收矩阵。

因此在原审查时可以在上述限制下进入5C-2D-3B，当时状态为 `READY_WITH_LIMITATIONS`。

本阶段到此停止。未修改代码、测试、Migration或配置，未运行数据库操作，未提交、未推送，也未开始3B或3C实现。

## 18. 2026-12-05 全项目复审关闭记录

冻结契约已由后续阶段完整落地：3B-1 实现严格 Snapshot Codec；3B-2/V5 实现快照和历史状态；3B-3 实现提交、幂等和首任务；3C 实现审批事务及顺序推进；V6 强化日志关系；V7 阻止已发布模板版本和子定义被原位修改。最新 MySQL 8.4.13 回归 205/205，Flyway V1-V7 全部成功。

历史业务库仍需独立审计，但它不改变本阶段写侧契约已经实现的判断；该外部事项在全项目台账中作为 LIM-006 保留。当前阶段结论更新为 `PASS`。
