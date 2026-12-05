# 5C-2D-3C 审批事务与后续节点推进实施报告

## 1. 阶段结论

- 阶段：`5C-2D-3C`
- 执行日期：2026-12-04
- 原执行结论：`PASS`
- 当前复审结论（2026-12-05）：`PASS`
- Git 基准：`master` / `dec30d5448a19316efe840691c8e5cd2182d9716`
- 验证命令：`mvnw.cmd verify`
- 验证结果：202 项通过，0 失败，0 错误，0 跳过，`BUILD SUCCESS`

本阶段已实现批准、驳回、后续节点激活、最终完成、待办查询、`ACT_ON_TASK` 幂等和审批日志。审批动作在一个 Spring 数据库事务中完成任务、节点、日志、后续 Task、实例、申请单和幂等结果的更新。真实 MySQL 8.4.13 验证覆盖了正常推进、最终通过、驳回、越权、重复请求、并发审批、锁超时恢复和逐写点故障回滚。

结论只适用于当前后端实现和测试覆盖。前端审批页面、端到端浏览器联调、生产环境 Flyway 兼容性及历史数据库数据审计不属于本阶段已验证范围。

## 2. 实现范围

### 2.1 新增审批入口

新增接口：

- `GET /api/workflow/tasks/pending`：查询当前认证用户的待办；支持 `page` 和 `size`。
- `POST /api/workflow/tasks/{taskId}/actions`：执行 `APPROVE` 或 `REJECT`。

Controller 只从 `CurrentUser` 取得 actor ID。请求不接收 assignee、申请人、实例、节点、下一审批人或状态字段。`SecurityConfig` 要求 `/api/workflow/tasks/**` 已认证；原有 CSRF 机制继续保护 POST 请求。

动作请求包含 action、comment 和 idempotencyKey。驳回意见必填；幂等键去除首尾空白后限制为 1–80 个字符。

### 2.2 事务服务

`WorkflowTaskActionService.act` 使用单个 `@Transactional` 边界，执行顺序为：

1. 通过 Task ID 定位申请、实例和节点关系。
2. 按申请、实例、节点、任务顺序取得行锁。
3. 验证关系链、当前节点、当前待办、实例状态和申请状态。
4. 使用认证 actor 校验实际 assignee，并禁止申请人自批。
5. 校验当前节点 Rule Snapshot 和 Assignee Snapshot。
6. 原子 claim `ACT_ON_TASK` 幂等记录。
7. 条件更新当前 Task 和 Node。
8. 批准时激活冻结路径中的下一节点，或完成实例和申请；驳回时终止实例和申请并取消等待节点。
9. 写入 Approval Log。
10. 将稳定结果 JSON 写入幂等记录。

任一持久化操作影响行数不为 1，事务以明确的持久化冲突失败，不将未知结果当作成功。

## 3. 状态转换

### 3.1 批准并继续

当前 Task 从 `PENDING` 转为 `APPROVED`，当前 Node 从 `PENDING` 转为 `APPROVED`。若冻结路径中存在直接后续适用节点：

- 从 `workflow_node_assignees` 读取唯一冻结审批人；
- 创建一个 `PENDING` Task；
- 将目标 Node 从 `WAITING` 转为 `PENDING`；
- 更新实例 `current_node_id`；
- 实例保持 `PENDING`，申请保持 `IN_APPROVAL`。

节点激活前调用 `WorkflowNode.activate(WorkflowTask)` 复核领域约束。审批过程中没有重新运行 Resolver，也没有查询当前职责分配替换审批人。

### 3.2 最终批准

没有后续适用节点时：

- 当前 Task 和 Node 转为 `APPROVED`；
- Workflow Instance 转为 `APPROVED`，清空 `current_node_id` 并写入完成时间；
- 申请单转为 `APPROVED`；
- 不创建额外 Task。

### 3.3 驳回

驳回意见必须存在。成功驳回后：

- 当前 Task 和 Node 转为 `REJECTED`；
- 后续 `WAITING` 节点转为 `CANCELLED`；
- Workflow Instance 和申请单转为 `REJECTED`；
- 不创建后续 Task。

当前冻结状态机将驳回定义为终态。本阶段没有增加撤回、重新提交、转办、代理、加签或会签策略。

## 4. 当前审批人和待办权限

服务端同时检查以下条件：

- Task、Node、Instance、Application 关系链未变化；
- Task 是实例 `current_node_id` 对应节点的唯一 `PENDING` Task；
- Node、Instance、Application 分别处于 `PENDING`、`PENDING`、`IN_APPROVAL`；
- 当前认证 actor 等于 Task 的 `assignee_id`；
- actor 不是申请人；
- Task 与当前节点唯一 Assignee Snapshot 的 ID 和初始审批人一致。

待办查询直接使用认证用户 ID，并同时过滤 Task、Node、Instance、Application 四层状态及 `current_node_id`。客户端不能用 userId 参数读取他人待办；返回投影不包含 Definition Snapshot 或 Rule Snapshot JSON。

## 5. `ACT_ON_TASK` 幂等与并发控制

幂等作用域沿用数据库唯一键 `(actor_id, operation, idempotency_key)`，operation 固定为 `ACT_ON_TASK`。请求摘要绑定 Task ID、action 和标准化 comment。

相同 key、相同请求在首次成功后反序列化 `saved_result` 并返回同一结果；相同 key 绑定不同 Task、action 或 comment 时返回 `IDEMPOTENCY_CONFLICT`。`PROCESSING` 且没有结果的记录不会被解释为成功。

不存在记录时不再先执行 gap-locking read。Mapper 使用：

```sql
INSERT ...
ON DUPLICATE KEY UPDATE id = LAST_INSERT_ID(id)
```

该操作原子取得新记录或既有记录 ID。服务随后锁定记录并校验 resource/hash。相同申请或 Task 仍由业务主资源行锁串行化；不同申请不因幂等表不存在行的 gap lock 而互相阻塞。Task 状态条件更新、节点状态条件更新和数据库唯一约束继续作为重复执行的防线。

## 6. Approval Log

每次成功动作写入一条日志，字段来源如下：

| 字段 | 来源 |
| --- | --- |
| application_id | 已锁定的申请 |
| node_id | 已锁定的当前节点 |
| task_id | 已锁定的当前任务 |
| idempotency_record_id | 本事务 claim 的幂等记录 |
| actor_id | 服务端认证上下文 |
| action | `APPROVE` / `REJECT` |
| opinion | 标准化后的请求意见 |
| result_status | 事务计算出的申请结果状态 |
| request_key | 本次幂等键 |
| created_at | 同一动作时间 |

`approval_logs.idempotency_record_id` 的唯一约束阻止同一幂等动作重复写日志。失败事务不会保留成功日志。

当前表没有独立的 `workflow_instance_id` 列，日志通过 application、node 和 task 的外键关系间接关联实例。运行时会重新验证完整关系链，但数据库不能仅凭一条 Approval Log 行上的复合约束证明 application、node、task 属于同一实例。这是现有审计结构的限制；本阶段没有修改历史日志结构。

## 7. 3B-3 遗留验收

| 遗留项 | 真实 MySQL 结果 |
| --- | --- |
| 提交事务 7 个写点故障注入 | 通过；Instance、Node、Assignee Snapshot、首 Task、申请状态、幂等完成和日志失败均无部分提交 |
| 不同申请并发提交 | 通过；生成不同实例，节点和快照未串单 |
| 锁超时恢复 | 通过；超时后没有虚假幂等成功或部分动作，释放锁后同请求可成功重试 |
| 持久化节点激活 | 通过；使用冻结审批人创建后续 Task，节点、实例 current node 和 Task 状态一致 |

提交侧使用申请主资源锁和原子幂等 claim，消除了不存在幂等记录时 gap lock 对不同申请并发的影响。

## 8. 审批事务故障回滚证据

`WorkflowTaskActionIntegrationTests.everyApprovalWriteFailureRollsBackTheWholeAction` 在全新的业务夹具上逐一注入 7 个失败点：

1. 当前 Task 更新。
2. 当前 Node 更新。
3. Approval Log 插入。
4. 后续 Task 插入。
5. 后续 Node 激活。
6. 最终申请状态更新。
7. `ACT_ON_TASK` 幂等结果更新。

每个失败点都比较失败前后的申请状态/版本、实例状态/版本/current node、全部节点状态、全部 Task 状态、日志数量和审批幂等记录数量，结果完全一致。最终申请更新用例先合法推进到最后节点，再注入失败，以覆盖终态分支。

锁超时测试使用第二个真实 JDBC 事务锁定申请行。动作事务在 1 秒等待后失败，数据库中没有审批幂等记录、日志或状态变化；释放锁后使用原请求重试成功并只产生一条日志和一个后续 Task。

## 9. 并发和业务路径验证

真实 MySQL 审批集成测试共 7 项：

- 批准当前任务，使用冻结审批人激活下一节点，并精确重放幂等结果；
- 最终节点批准后完成实例和申请；
- 驳回终止流程并取消等待节点；
- 拒绝非 assignee 以及相同 key 的冲突请求；
- 两个不同幂等键并发操作同一 Task，最终只有一次动作、一条日志和一个后续 Task；
- 7 个审批写点逐点失败时整体回滚；
- 锁超时无部分提交，释放后重试成功。

提交韧性集成测试另有 2 项，覆盖提交侧 7 个写点回滚和不同申请并发提交。

## 10. 真实 MySQL 8.4.13 环境

最终验证使用一次性隔离环境：

| 项目 | 结果 |
| --- | --- |
| Docker Engine | `29.8.0` |
| 镜像 | `mysql:8.4.13` |
| 镜像 ID | `sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00` |
| 容器 ID | `d06338a0d10e421a764e546ca5442edff33ab41de0a543354b4f1d748c00d1b5` |
| internal network ID | `6a89f995c70cf771106e0869e70204a37d1c22bc30e27b661a85c3e65a2aca44` |
| 回环代理 | WSL `127.0.0.1:35756` |
| 实例身份 | `@@server_uuid=a3622f88-efd1-11f1-b31e-d27b8df54475` |
| 数据持久化 | 容器 tmpfs；无 volume、无 bind mount |
| Docker published ports | 无 |
| 容器默认路由 | 无 |

容器只连接本轮 internal network。Windows Maven 只通过 WSL 回环代理访问本轮容器。测试账号只获得主测试数据库和测试代码实际使用的随机 schema 前缀权限，没有 `*.*` 权限、`GRANT OPTION` 或用户管理权限。

V5 创建触发器。MySQL 8.4 镜像默认启用 binary logging 时，即使账号具有 schema 级 `TRIGGER`，仍要求全局 `SUPER`。本轮没有扩大账号权限，而是在无复制、无持久化数据的一次性测试容器启动参数中使用 `--skip-log-bin`，并在测试前断言 `@@log_bin=0`。该设置不影响宿主机、既有 MySQL 或项目配置。

Flyway 成功执行 V1–V5，主测试 schema 最终版本为 V5。Flyway 11.7.2 会提示其已正式测试的 MySQL 上限为 8.1；本轮迁移和 202 项测试均成功，但该版本声明仍作为环境限制保留。

## 11. 完整测试结果

| 项目 | 结果 |
| --- | ---: |
| 测试类 | 43 |
| Tests run | 202 |
| Passed | 202 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Maven | `BUILD SUCCESS` |

未把环境变量缺失导致的跳过计为通过；最终运行的跳过数为 0。此前用于定位 V5 trigger 权限和新增随机 schema 前缀的失败运行不属于最终通过统计。

## 12. 资源清理

最终 runner 的生命周期报告确认：

- 临时容器残留：0；
- 临时网络残留：0；
- 回环代理：已退出；
- 凭据文件：已删除；
- 无 Docker volume 或 bind mount；
- 精确镜像未删除；
- 未执行任何 prune；
- 未访问现有持久化 MySQL 数据。

internal bridge 仍存在宿主机网关 `172.18.0.1`。容器无默认路由且只有本轮网络，但本次证据不能绝对证明宿主机网关上不存在任何其他可访问服务。

## 13. 文件变化

本阶段主要新增：

- `workflow/action` 下的请求、命令、结果、异常、事务服务、Controller 和待办投影；
- 审批动作真实 MySQL 集成测试；
- 提交韧性真实 MySQL 集成测试；
- 本阶段报告。

主要调整：

- `WorkflowWriteMapper` 及 XML：关系查询、锁定读取、条件更新、日志、待办和原子幂等 claim；
- `WorkflowInstance`、`WorkflowNode`、`WorkflowTask`：批准、驳回、激活及任务一致性领域约束；
- `SecurityConfig` 和 `GlobalExceptionHandler`：认证入口与稳定错误映射；
- `WorkflowWriteMapperIntegrationTests`：重复幂等键测试与原子 claim 契约一致。

没有新增 Flyway 迁移，也没有修改现有 V1–V5 文件来迁就测试。

## 14. 限制及后续影响

1. 当前实际路径由 Resolver 冻结为每个节点一个审批人。领域对象保留 `ALL` / `ANY_ONE` 聚合能力，但本阶段持久化审批服务按唯一 Assignee Snapshot 和唯一当前 Task 执行；多审批人节点尚未开放。
2. Approval Log 没有直接的 instance 外键，审计关系完整性部分依赖运行时关系校验。
3. 前端尚未接入待办列表、批准/驳回交互、幂等键管理和冲突提示。联调时应复用同一请求的幂等键，不应在网络重试时生成新 key。
4. 尚未进行浏览器级 CSRF、Session 失效和双击交互测试；后端集成测试已验证业务事务和数据库并发结果。
5. 生产或共享 MySQL 环境不能照搬本轮 `--skip-log-bin`。部署前需要由数据库管理员决定 V5 trigger 的执行账号和 binary logging 策略，并保持最小权限。
6. 历史数据库状态仍需独立审计；Codec、Migration 和新写入测试通过不等于既有业务数据已完成兼容性核验。

下一步适合进入前端待办与审批联调，并补充 Controller/MockMvc 权限和 CSRF 用例。该建议不改变本阶段已经完成的后端事务验收范围。

## 15. Git 与工作区保护

最终核验结果：

- 分支仍为 `master`；
- HEAD 与 `origin/master` 均为 `dec30d5448a19316efe840691c8e5cd2182d9716`；
- 暂存区为空；
- 用户原有已修改、已删除和未跟踪资产均保留；
- 本阶段没有执行 reset、clean、checkout、stash、commit 或 push；
- Maven 只刷新 `target/` 构建产物和测试报告。

本阶段到此停止，未自动进入前端或下一开发阶段。

## 16. 2026-12-05 全项目复审关闭记录

原 `PASS` 结论保持。V6 已补齐 Approval Log 与 Instance/Node/Task 的新数据关系；4/5 阶段和本轮 HTTP/HTTPS Chrome 验收已覆盖待办、批准、驳回、CSRF、Session、双击、越权和双节点推进。最新全量回归为 205/205。

多人审批和转办仍是冻结范围外；生产 V5 Trigger 策略与历史数据库审计仍是外部部署限制。它们不改变本阶段已声明的单审批人事务范围。
