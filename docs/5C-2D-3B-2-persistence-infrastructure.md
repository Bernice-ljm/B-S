# 5C-2D-3B-2 Snapshot 持久化基础设施与创建型 Mapper

## 1. 结论

原执行结论：`PASS_WITH_LIMITATIONS`。

当前复审结论（2026-12-05）：`PASS_WITH_LIMITATIONS`。

本阶段已实现 Snapshot 持久化 Migration 草案、历史兼容状态门、创建型 Mapper、生成 ID 回传、Codec 到持久化参数的强类型边界，以及对应的单元和真实 MySQL 条件测试。新建实例和节点只能通过 `READY` 状态写入完整 Snapshot；既有记录在 Migration 中被明确标记为 `LEGACY_MISSING`，没有生成 `{}`、默认规则或当前模板快照。

限制有两项：

1. 当前没有获授权且隔离边界明确的 MySQL 环境，历史数据仍为 `NOT_VERIFIED`。
2. V5 Migration 和创建型 Mapper 的真实 MySQL 测试已编写，但本轮没有提供 `STAGE2A_TEST_DB_*`，因此没有执行。Migration只写入仓库，未运行Flyway。

按验收规则，本阶段不能判定 `PASS`。

## 2. 基线与范围

实施前：

- 分支：`master`
- HEAD与`origin/master`：`dec30d5448a19316efe840691c8e5cd2182d9716`
- 暂存区：空
- `git status --short`：64项

本阶段读取了3A、3B-0、3B-1报告，核对了3B-1 Codec、V1–V4、当前写Mapper、审批人快照结构和真实MySQL测试启用条件。

范围只包括Migration、创建命令、创建型Mapper、读取投影调整、必要测试夹具和本报告。没有实现提交Application Service、事务编排、任务创建、节点激活、幂等或Controller。

## 3. 历史数据兼容门

### 3.1 实际数据状态

历史数据检查结果：`NOT_VERIFIED`。

本轮没有获授权的只读数据库，也没有获准创建临时Docker/MySQL环境。因此没有连接默认localhost、开发库或业务库，也没有执行任何历史数据查询。

以下内容仍不能证明：

- 实际流程实例数量和状态分布；
- 模板版本、实例节点和申请关联完整性；
- 同节点多审批人或多任务的实际数量；
- 审批日志是否存在孤立或跨链记录；
- 历史实例能否完整重建definition和rule。

### 3.2 兼容分类

V5使用显式状态区分：

- `READY`：Snapshot完整，并通过数据库结构检查；用于所有新写入。
- `LEGACY_MISSING`：迁移前已有记录，不能可靠重建Snapshot。

Migration增加列时临时用 `LEGACY_MISSING` 默认值覆盖既有行，随后立即删除默认值。数据库触发器进一步禁止未来INSERT显式使用legacy状态，也禁止READY记录降级为legacy。历史记录可以在独立审计后从legacy提升为READY，但本阶段没有实现或执行回填。

历史分类仍需在授权环境中完成：可完整重建者可审计提升；部分可重建者保留只读legacy标记；无法重建者不得进入依赖Snapshot的执行路径。

## 4. V5 Migration设计

文件：`V5__add_workflow_snapshots.sql`。

### 4.1 实例字段

`workflow_instances`新增：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `definition_snapshot` | `JSON NULL` | 3B-1完整definition JSON |
| `definition_snapshot_hash` | `CHAR(71) NULL` | `sha256:`加64位小写十六进制 |
| `definition_snapshot_state` | `VARCHAR(24) NOT NULL` | `READY/LEGACY_MISSING`，最终无默认值 |

CHECK要求：legacy行JSON和hash都为空；READY行JSON非空、根为OBJECT、schemaVersion为1且hash格式合法。

### 4.2 节点字段

`workflow_instance_nodes`保留现有 `rule_snapshot JSON NOT NULL`，新增：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `node_definition_hash` | `CHAR(71) NULL` | 节点定义摘要 |
| `rule_snapshot_state` | `VARCHAR(24) NOT NULL` | `READY/LEGACY_MISSING`，最终无默认值 |

READY节点要求rule为OBJECT、schemaVersion为1、hash格式合法，并且JSON内 `nodeDefinitionHash` 等于关系列。legacy节点允许保留V1时代已有的rule JSON，但不会被新执行路径视为有效Snapshot。

### 4.3 新写入防绕过

四个触发器承担兼容边界：

- 新实例INSERT只能使用READY；
- 新节点INSERT只能使用READY；
- READY实例不能降级成LEGACY_MISSING；
- READY节点不能降级成LEGACY_MISSING。

触发器没有自动生成Snapshot，也不修改历史内容。它们只阻止新数据利用历史兼容状态。

### 4.4 唯一约束

本轮没有增加：

- `workflow_node_assignees UNIQUE(node_id)`；
- `workflow_node_tasks UNIQUE(node_id)`。

原因是两个表的实际历史重复情况均为 `NOT_VERIFIED`。V5末尾明确记录这两个待审计约束，但不执行。现有 `uk_task_snapshot`、快照身份组合外键和节点内审批人/序号唯一键继续保留。

## 5. 创建型持久化接口

`WorkflowWriteMapper`新增：

- `insertWorkflowInstance(CreateWorkflowInstanceCommand)`
- `insertWorkflowNode(CreateWorkflowNodeCommand)`
- `insertAssigneeSnapshot(CreateAssigneeSnapshotCommand)`
- `insertApprovalLog(CreateApprovalLogCommand)`

实例、节点和审批人快照使用MySQL自增ID，并通过MyBatis `useGeneratedKeys/keyProperty=id`回传。Approval Log目前不需要在本阶段回传ID。

### 5.1 Codec边界

`CreateWorkflowInstanceCommand.ready`只接受 `WorkflowDefinitionSnapshot` 和 `WorkflowSnapshotCodec`，通过Codec产生definition JSON和hash；同时校验固定/模板来源与实例引用列一致。

`CreateWorkflowNodeCommand.ready`只接受 `WorkflowNodeRuleSnapshot`，从快照投影sequence、名称、审批模式、条件结果、rule JSON和node hash。调用方不能单独提交相互矛盾的关系列和JSON。

两个创建命令的持久化状态固定为READY，没有创建legacy命令的生产入口。

`CreateAssigneeSnapshotCommand`直接接收Resolver的 `ResolvedApprover`，保存user、序号、来源类型和assignment；Mapper不自行选人。

### 5.2 JSON和枚举映射

MyBatis使用 `CAST(#{...} AS JSON)`写入Codec输出，读取时继续 `CAST(... AS CHAR)`交给严格Codec。枚举沿用项目既有VARCHAR映射。数据库默认时间负责实例、节点和审批人快照的创建时间；Approval Log显式接收权威 `createdAt`。

`LockedWorkflowInstance`和`LockedWorkflowNode`已补充JSON、hash和状态字段，为3B-3锁定后校验Snapshot准备数据。

## 6. 测试

### 6.1 新增非数据库测试

命令：

```text
mvnw.cmd -Dtest='WorkflowCreationCommandTests,WorkflowSnapshotCodecTests' test
```

结果：11项执行，11通过，0失败，0错误，0跳过，BUILD SUCCESS。

覆盖：Codec输出绑定、READY状态、生成ID槽位、固定来源一致性、节点状态/条件一致性、Resolver结果到assignee参数映射，以及3B-1全部Codec回归。

### 6.2 相关回归

命令覆盖definition、approver、snapshot、write和V5 migration测试。

- Tests run：108
- 实际通过：85
- Skipped：23
- Failures：0
- Errors：0
- BUILD SUCCESS

跳过项均为需要真实MySQL环境变量的既有或新增集成测试。

### 6.3 完整后端

```text
mvnw.cmd test
```

- Tests run：180
- 实际通过：120
- Skipped：60
- Failures：0
- Errors：0
- BUILD SUCCESS

新增真实MySQL覆盖包括：

- V4历史夹具迁移到V5后成为LEGACY_MISSING且未生成假Snapshot；
- 未来INSERT缺少状态或显式使用legacy被拒绝；
- 实例、节点和审批人快照由创建型Mapper落库并读取；
- definition/rule经数据库JSON往返后可由Codec严格读取；
- 自增ID、外键和摘要字段映射。

上述MySQL场景本轮均因没有授权环境而跳过，不能视为已验证。

## 7. 对3B-3的影响

3B-3可以复用现有创建命令和Mapper，但进入前仍需要一道受控验收：

1. 在授权的隔离MySQL 8.4.13中执行V1–V5 Migration测试；
2. 验证V5触发器和CHECK的MySQL语义；
3. 运行 `WorkflowWriteMapperIntegrationTests` 的8项测试，包括新增创建/读取场景；
4. 核验随机schema和临时资源清理；
5. 对目标数据库分别查询实例、快照、任务和日志历史情况；
6. 只有重复计数为零且处置方案获确认后，另写Migration增加单人唯一约束。

在此之前，3B-3若开始编写提交服务，只能作为代码实现，不能宣称真实数据库提交链已经验收。

## 8. 风险和限制

- V5尚未在真实MySQL执行，SQL语法、触发器和CHECK行为仍需验证。
- 历史数据的三类恢复结论尚未形成；LEGACY_MISSING只是在不伪造数据的前提下保留可识别状态。
- 一节点一审批人和一任务的直接唯一约束仍缺失。
- Approval Log关系链增强没有在本轮扩大实现；当前仍是application/node/task独立外键。这是3A已记录的后续约束缺口。
- 创建型Mapper不提供事务边界；3B-3必须由Application Service在单事务中编排并检查每个影响行数。
- 本阶段没有创建真实流程实例、任务或审批日志。

## 9. 工作区保护

本阶段未执行reset、clean、checkout、stash、add、commit或push；没有连接数据库、执行Flyway或操作Docker。原有64项工作区资产均保留。

最终核验应确认：分支、HEAD、origin/master和暂存区不变；本阶段只涉及V5、workflow write新增/调整文件、必要授权/写Mapper测试夹具、V5测试和本报告。

## 10. 阶段判断

持久化代码和测试契约已具备进入受控真实MySQL验收的条件，但历史数据兼容与Migration执行结果仍未知。最终状态为 `PASS_WITH_LIMITATIONS`。本阶段结束后不自动进入3B-3，也不执行Migration。

## 11. 2026-12-05 全项目复审关闭记录

V5 已在多轮隔离 MySQL 8.4.13 中实际执行；创建型 Mapper 已由提交和审批事务使用，最新全量回归 205/205、0 跳过。V6 增加 Approval Log 关系，V7 增加已发布模板不可变保护。早期“Migration 未实跑”和“Mapper 尚无调用方”已经关闭。

当前结论仍为 `PASS_WITH_LIMITATIONS`：未授权历史业务库中的 `LEGACY_MISSING` 分布没有核验；生产 binlog=ON、trust=OFF 的低权限路径在 V5 仍返回 1419，需要 DBA 部署策略。两项均不能由本地空实例结果外推关闭。
