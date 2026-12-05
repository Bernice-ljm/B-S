# 5C-2D-3B-3 流程提交事务与首节点任务创建

## 1. 阶段结论

原执行结论：`PASS_WITH_LIMITATIONS`。

当前复审结论（2026-12-05）：`PASS`。

本阶段已实现后端流程提交事务：服务端锁定申请单，校验草稿和版本，计算完整流程路径，解析全部适用节点的唯一审批人，冻结实例与节点 Snapshot，创建实例、全部节点、全部适用审批人快照、首节点 Task、提交日志和幂等结果，并将申请单更新为审批中。所有写操作由同一个 Spring 数据库事务覆盖。

最终在隔离 MySQL 8.4.13 中执行 `mvnw.cmd verify`：191 项测试全部实际运行，191 项通过，0 失败、0 错误、0 跳过。Flyway V1-V5、V5 触发器、创建型 Mapper、提交事务、回滚、同键并发和数据库唯一约束均得到真实数据库验证。

结论没有提升为 `PASS`，原因如下：

1. 任务书列出的每个写入点故障注入尚未全部形成独立真实 MySQL 用例，例如节点、审批人快照、Task 和申请状态写入分别失败时的逐点回滚测试。
2. 尚无“不同申请单并发提交”“锁等待超时/死锁恢复”“首次业务失败后以同键重试”的独立集成用例。
3. 后续节点激活目前完成了领域契约和 Mapper 并发基础验证，尚未实现 3C 所需的持久化激活事务服务。
4. 历史业务数据库仍为 `NOT_VERIFIED`。本次只验证了全新临时数据库，不代表生产历史记录已通过兼容性审计。

## 2. 基准与实施范围

实施前后均为：

- 分支：`master`
- HEAD：`dec30d5448a19316efe840691c8e5cd2182d9716`
- `origin/master`：`dec30d5448a19316efe840691c8e5cd2182d9716`
- 暂存区：空

本阶段没有提交、推送、切换分支或执行 reset、clean、checkout、stash。原有已修改和未跟踪资产均保留。

实施范围包括：

- 提交命令、结果、错误类型和提交计划；
- 草稿完整性校验；
- 完整路径计算和全节点审批人解析；
- 单事务提交服务；
- Task、幂等记录和提交日志写入；
- 节点激活领域契约；
- Mapper、迁移、提交、回滚和并发测试；
- V4 专项迁移测试对 V5 引入后的 target 隔离修正。

本阶段未增加 Controller，未实现审批通过、驳回、转交或完整的后续节点持久化激活事务。

## 3. 提交计划

`WorkflowSubmissionPlanBuilder` 在任何流程持久化写入前完成计划构建。输入是数据库读取的 `ApplicationDraftAggregate` 和统一的提交时间，输出包括：

- 3B-1 Codec 冻结的完整 `WorkflowDefinitionSnapshot`；
- 按定义顺序排列的全部节点；
- 每个节点的条件计算结果和 `WorkflowNodeRuleSnapshot`；
- 每个适用节点由 `DefaultApproverResolver` 返回的唯一实际审批人；
- 唯一的首个适用节点标记。

条件表达式继续使用现有 AST parser、字段上下文和 evaluator。条件不成立的节点仍保留在实例快照和节点列表中，并以 `SKIPPED` 持久化；适用节点才生成审批人快照。任一适用节点解析失败、返回人数不是 1 或整个定义没有适用节点时，计划构建明确失败，流程写入尚未开始。

审批人由服务端根据申请人、申请部门、节点规则、审批模式和提交时间解析，提交命令不接收审批人 ID。

## 4. 草稿与权限校验

`WorkflowSubmissionService.submit` 首先通过 `SELECT ... FOR UPDATE` 锁定申请单，随后验证：

- 申请存在；
- 当前 actor 是申请人；
- 申请状态是 `DRAFT`；
- 锁定行的 `row_version` 与命令中的预期版本一致；
- 聚合读取结果与锁定行的 ID、申请人、部门、版本和状态一致；
- 业务草稿满足当前类型的提交完整性规则。

当前 `SubmissionDraftValidator` 对采购草稿执行服务端金额重算，并校验至少两条采购明细、至少两份报价、选中报价和必要说明。其他申请类型保留当前领域模型已有的基础校验范围；更完整的差旅、报销和自定义字段提交规则仍需按业务阶段补齐。

## 5. 事务边界与写入顺序

公开提交方法由 `@Transactional` 管理。真实 Spring 上下文测试发现并修复了两个代理问题：生产构造器需要明确注入，事务 Service 不能声明为 `final` 供默认 CGLIB 代理。

事务内顺序为：

1. 锁定申请单。
2. 锁定并检查相同 actor、operation、idempotency key 的记录。
3. 校验状态、版本和草稿聚合。
4. 构建完整提交计划并生成所有 Snapshot。
5. 插入 `PROCESSING` 幂等记录。
6. 插入 Workflow Instance。
7. 按顺序插入全部 Workflow Node。
8. 为全部适用节点插入 Assignee Snapshot。
9. 只为首个适用节点插入 PENDING Task。
10. 设置实例当前节点并推进实例版本。
11. 以状态和版本条件更新申请单为 `IN_APPROVAL`。
12. 写入 `SUBMIT` Approval Log。
13. 将幂等记录更新为 `SUCCEEDED` 并保存提交结果 JSON。

Mapper 的每个预期单行写入都检查影响行数，所有自增资源都检查 ID 回传。任何异常或影响行数不为 1 都会让事务回滚。提交日志使用 `SUBMIT`，没有伪造成审批通过事件。

## 6. Snapshot 与持久化

实例通过 `CreateWorkflowInstanceCommand.ready` 接收完整 `WorkflowDefinitionSnapshot`，由 3B-1 `WorkflowSnapshotCodec` 生成 canonical JSON 和 `sha256:` 摘要。节点通过 `CreateWorkflowNodeCommand.ready` 接收独立的 `WorkflowNodeRuleSnapshot`，JSON 内的节点摘要与关系字段保持一致。

新实例和新节点只写 `READY`。生产创建接口不提供 `LEGACY_MISSING` 入口，也不直接拼接 Snapshot JSON。V5 的 CHECK 和触发器进一步拒绝新记录缺失 Snapshot、显式使用历史兼容状态以及 READY 记录降级。

本次真实 MySQL 测试验证了 JSON 写入、读取、严格 Codec 反序列化、摘要映射、自增 ID、外键和快照身份约束。

## 7. 首节点 Task 与节点激活

提交时创建全部定义节点。第一个适用节点状态为 `PENDING`，其他适用节点为 `WAITING`，条件不成立的节点为 `SKIPPED`。全部适用节点都在提交时冻结唯一审批人，但只有首节点创建可执行 Task；Task 的 `assignee_snapshot_id`、`initial_assignee_id` 和当前 `assignee_id` 均来自冻结结果。

领域层已按冻结契约实现 `WorkflowNode.activate(WorkflowTask newTask)`：

- 只允许 WAITING 节点激活；
- Task 必须属于该节点并对应已冻结审批人；
- 激活操作同时把 Task 加入节点并将节点改为 PENDING；
- 已激活、完成、跳过或取消节点不能重复激活；
- 错误 Task 不会改变节点状态。

数据库测试还验证了相同审批人快照槽位的并发 Task 插入只能成功一次。持久化的“锁节点、插入 Task、更新节点和实例当前节点”事务服务尚未实现，留给 3C。

## 8. 幂等与并发控制

提交幂等范围为 `SUBMIT_APPLICATION`。唯一键由数据库约束 actor、operation 和 idempotency key；记录同时保存 application ID、draft version 和请求摘要。

相同键和相同请求在首次事务完成后读取已保存结果，不重新构建计划或创建实例。相同键绑定不同申请、不同版本或不同请求摘要时返回幂等冲突。`PROCESSING` 且没有完成结果的记录不会被当成成功。

同一申请单并发提交由申请单行锁串行化。首次事务提交后，等待方读取同一幂等记录并返回同一结果。数据库还通过 `workflow_instances.application_id` 唯一约束阻止一个申请单生成第二个实例；Task 快照槽位和幂等键的并发唯一冲突也在真实 MySQL 中得到验证。

真实测试最终状态确认：同一申请只有一个实例、一个幂等结果和一个首节点 Task，没有孤立审批人快照或部分提交残留。

## 9. V5 和真实 MySQL 验收

最终验收环境：

| 项目 | 实际值 |
| --- | --- |
| Docker Engine | `29.8.0` |
| MySQL 镜像 | `mysql:8.4.13` |
| 镜像 ID | `sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00` |
| 临时容器 ID | `7ee4ddb2de14` |
| 临时网络 ID | `f2ff39ab3a42` |
| JDBC 代理 | WSL `127.0.0.1:34857` |
| 临时数据库 | `bs_3b3_b22748f7a84e` |
| MySQL server UUID | `1d03f1d5-efad-11f1-9255-e2ee69327b9c` |

容器只连接本轮 internal network；没有 published port、Docker volume 或 bind mount；`/var/lib/mysql` 使用 tmpfs，容器内没有默认路由。Windows JDBC 认证返回的数据库名、MySQL 版本和 `@@server_uuid` 与容器内实例一致。

V5 首次真实执行遇到 MySQL 错误 1419：实例启用二进制日志时，普通迁移账户创建触发器需要受控实例配置。没有授予 `SUPER`。后续全新一次性容器以 `log_bin_trust_function_creators=1` 启动，并只向主测试库和测试实际创建的随机数据库前缀授予数据库级 `TRIGGER`；没有授予全局 CREATE/DROP、GRANT OPTION 或用户管理权限。该参数、账户和权限随临时容器销毁。

最终结果：

- Flyway V1-V5 顺序执行成功，当前版本 V5；
- V5 迁移测试 1/1 通过，四个触发器实际存在并生效；
- V4 专项测试显式 target V4，避免后续 V5 改变其迁移数量断言；
- Mapper 集成测试 8/8 通过；
- 提交集成测试 3/3 通过；
- 随机迁移数据库均由测试 `finally` 删除；
- 主数据库位于 tmpfs，并随容器删除。

## 10. 测试结果

最终命令：

```text
D:\Desktop\study\bs\code\backend\mvnw.cmd verify
```

最终统计：

| 指标 | 数量 |
| --- | ---: |
| 测试类 | 40 |
| Tests run | 191 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

关键验证包括：

- 正常提交生成完整实例 Snapshot、全部节点和全部适用审批人快照，只生成首节点 Task；
- 顺序重复提交返回稳定幂等结果；
- 两个线程以同键提交同一申请，只持久化一套结果；
- 预先存在实例导致的新提交失败会回滚新幂等记录、节点和申请状态更新；
- 后续节点解析失败时，在任何流程写入前拒绝计划；
- 申请锁会阻塞第二连接，Task 条件更新只允许一个结果胜出；
- 相同幂等键和相同 Task 快照槽位的并发插入只允许一个成功；
- 节点激活拒绝错误顺序、错误审批人、错误 Task 和重复激活；
- Snapshot Codec、Resolver、条件 AST、固定流程和模板流程回归均通过。

中途真实测试还发现并修复了：Spring 构造器注入、CGLIB 事务代理、V4 专项迁移 target、模板仓库 V5 版本断言、申请状态断言和报价测试主键碰撞。最终统计只取修复后的独立全量验收运行。

## 11. 清理与工作区保护

最终编排器的生命周期核验为：

| 核验项 | 结果 |
| --- | --- |
| 临时容器删除 | YES |
| 临时网络删除 | YES |
| 回环代理退出 | YES |
| 既有容器集合未改变 | YES |
| 既有网络集合未改变 | YES |
| 既有 volume 集合未改变 | YES |

临时凭据、临时 JDBC 探针和编排文件均已删除，密码未写入仓库或报告。最后一次额外短 WSL 只读查询时 Docker daemon 已随短会话停止，因此未取得附加列表；清理结论来自主编排器在资源生命周期内按精确 ID 删除、残留检查和创建前后完整资源集合比较。

Git 分支、HEAD、`origin/master` 和暂存区均未变化。Maven 只刷新 `target/` 构建与测试报告；没有覆盖或删除用户原有源码、文档和未跟踪资产。未提交、未推送。

## 12. 对 3C 的依赖

3C 可以复用：

- `WorkflowSubmissionService` 的事务和锁顺序；
- `WorkflowWriteMapper` 的实例、节点、审批人、Task、幂等和条件更新接口；
- `WorkflowNode.activate(WorkflowTask)` 领域契约；
- 提交时冻结的 Assignee Snapshot，不得重新运行 Resolver；
- 3B-1 Snapshot Codec 和 V5 READY 约束。

进入 3C 前应补充持久化节点激活事务，并将“锁实例、锁节点、读取唯一冻结审批人、插入 Task、更新节点、更新实例 current node”放在同一事务中。审批通过、驳回、转交和撤回仍需各自的幂等范围、日志语义和并发测试。

本阶段完成后不自动进入 3C，不连接或修改历史业务数据库。

## 13. 2026-12-05 全项目复审关闭记录

原结论中的逐写点故障注入、不同申请并发、锁超时恢复和后续节点激活缺口已由 3C 的真实 MySQL 用例补齐。后续 HTTP/Chrome 验收还验证了重复点击只产生一次提交、双节点按顺序激活及网络失败后的状态恢复。最新全量回归为 205/205、0 跳过。

历史业务库继续由 LIM-006 独立跟踪，不是当前新提交事务的代码缺陷。限定于本阶段提交事务范围，当前结论更新为 `PASS`。
