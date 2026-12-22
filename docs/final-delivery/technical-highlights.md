# 关键技术问题与实现

## 1. 审批人解析与冻结

审批人不能等到后续节点激活时再按当前组织结构重新解析。模板内容、部门负责人、用户状态都可能在申请运行期间变化；重新解析会使同一份申请的历史路径随当前数据改变。

提交服务先解析完整定义和条件，再为每个适用节点调用 Resolver。当前基础路径要求每个节点恰好得到一名审批人，随后保存 Definition、Rule 和 Assignee Snapshot。后续节点激活只读取对应的 Assignee Snapshot，不再次查询规则来选人。这使“提交当时由谁审批”成为持久化事实。

Resolver 支持当前模型中实际使用的 `DIRECT_USER`、申请人部门职责和固定部门职责规则。申请人提交的数据不包含财务审批人选择项。

## 2. 事务原子性

一次提交会写入幂等记录、流程实例、全部节点、审批人快照、首个 Task、申请状态和审批日志。任一步失败而其他写入保留，都会形成不可执行或不可审计的流程。因此 `WorkflowSubmissionService.submit()` 使用一个事务覆盖整组操作。

审批动作同样在一个事务中完成当前 Task/Node 状态、后续节点激活或流程终态、Application 状态、Approval Log 和幂等结果。历史真实 MySQL 测试对多个写入故障点注入失败，验证没有部分写入残留。

## 3. 幂等与并发

- 重复提交和重复审批携带 `Idempotency-Key`，服务端把请求键与业务操作绑定；相同请求可返回既有结果，冲突内容会被拒绝。
- 同一申请提交时先锁定 Application，并检查 `DRAFT` 和 `rowVersion`。
- 审批时按 Application、Instance、Nodes、Tasks 的固定顺序加锁，并再次校验状态与版本。
- 同一 Task 的不同请求键并发时，测试验证只有一个动作、一个审批日志和一个后续 Task 成功产生。
- 不同申请的并发测试验证事务不会串联成全局锁。
- 锁超时测试验证失败请求没有部分写入，锁释放后可重试。

幂等记录不能替代状态校验和数据库锁；它处理请求重放，锁与版本处理同时到达的不同请求。

## 4. 权限边界

隐藏前端按钮无法阻止直接构造 HTTP 请求。审批服务以认证用户为 actor，并校验 `task.assigneeId == actorId`、Task 仍处于可执行状态、任务属于当前实例和节点，以及 `application.applicantId != actorId`。申请详情和待办查询也在服务端执行参与者与 assignee 限制。

这套校验覆盖“看见不属于自己的申请”“审批他人的待办”“申请人自批”和“提前处理后续节点”等越权路径。它不依赖客户端传回角色名称或审批人 ID。

## 5. Snapshot Codec

`WorkflowSnapshotCodec` 为实例级 Definition Snapshot 和节点级 Rule Snapshot 使用 `schemaVersion = 1`。它生成 canonical JSON：对象字段稳定排序，数组顺序保持业务顺序；SHA-256 digest 使用 `sha256:` 前缀，用于检测内容篡改和定义、节点投影不一致。

反序列化严格拒绝空或损坏 JSON、重复字段、未知字段、缺少或不支持的版本、未知规则、字段类型错误、非法条件 AST、非 canonical UTC Instant、哈希不一致和不属于定义的节点。失败时不会返回空规则，也不会回退到当前模板。否则历史申请可能被当前模板重新解释，审计结果将失去稳定依据。

## 6. 已发布模板不可变

V7 Migration 通过数据库 Trigger 保护 `PUBLISHED` 和 `DISABLED` 模板版本的定义内容，`DRAFT` 仍可编辑。`PublishedTemplateImmutabilityMigrationTests` 验证草稿可修改、已发布或停用版本的受保护内容不能被更新。

数据库约束是应用校验之外的第二道边界，可阻止旁路脚本或遗漏校验的写操作改变已被申请引用的模板语义。

## 7. Trigger 的生产迁移限制

隔离 MySQL 8.4.13 环境已经验证 V1–V8 和 Trigger 行为。但在 `binlog=ON`、`log_bin_trust_function_creators=OFF` 且迁移账号没有高权限的生产约束下，创建 V5 Trigger 会返回 MySQL 1419。

长期授予 `SUPER` 或等价的广泛管理权限会扩大迁移账号的影响范围，因此不能作为默认绕过方式。生产部署需要 DBA 评审并选择受控方案，例如由 DBA 在变更窗口执行 Trigger DDL，或按组织安全政策临时授权后立即撤销并审计。该项仍是上线前置条件 `LIM-014`。

## 8. 当前能力边界

技术实现和当前测试支持单审批人顺序流程。自定义附件字段已经接入申请路径；`ALL`、`ANY_ONE`、转办、任意 DAG、循环和并行网关没有接入当前执行路径。Snapshot 冻结审批人身份与规则语义，但不冻结显示名。流程可视化的核心重排、发布、版本和实例快照有真实后端证据；保存冲突、下移边界及部分规则摘要只有 Mock UI 证据。

系统配置中心按最小企业管理边界实现组织名称、注册开关和附件业务上限，并要求管理员、变更原因、幂等键与前后值审计。附件限制在服务端绑定事务和复制重提路径执行，不能通过分批上传绕过。当前工作树后端 Maven 基线为 373 项（0 failure、0 error、115 skipped），前端 typecheck/production build 通过；环境依赖测试的跳过项和真实 MySQL/HTTP/Chrome 专项仍需分别说明。

## 9. V9 构建边界

正式课程数据库边界是 V1–V8、V10–V12，V9 延期。当前实现采用四层控制：`.dockerignore` 排除已知延期输入、Dockerfile 的 Maven 前输入门禁、package 后 JAR 精确集合门禁，以及 POM 排除、Flyway target 12 和运行时 guard。6A-9C-8B 的历史验收曾证明 V1–V8 context 和 JAR 中 V9 为 0；门禁现已扩展到 V10–V12，需要按新集合重跑原始 context、JAR、空库和负向输入专项。

相关源码已进入当前 HEAD。若 V9 将来正式启用，需要同步修改并重新验收全部边界，不能只删除一个忽略规则。

## 10. 证据边界

完整 Playwright 为 8 specs、24/24 passed。其构成为 16 项真实 Chrome/HTTP/MySQL、6 项 DB-independent 和 2 项 Chrome + Mock API。PowerShell 外层曾因 Node 颜色警告返回 1，但 Playwright JSON、HTML、`.last-run.json` 和 24 个 trace 一致证明全部测试完成并通过。可信 TLS Secure Cookie、独立移动端，以及本轮五项补充能力的真实环境专项仍未闭合。
