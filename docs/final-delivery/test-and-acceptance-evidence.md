# 测试与验收证据

## 1. 证据口径

本文按证据层级汇总当前有效结果。最新动态依据为 6A-9C-5、6、7 和 8B；较早的 5C、6A-1/2/5/6 阶段结果仍作为实现演进证据，不再作为当前最终数字。

历史结论只适用于各报告记录的代码输入。当前本地 `master` HEAD 为 `260d4d0dbf192eb0dce5bd6dd67e06033c6028ea`；V12、最新前端视觉调整和本次文档修订不能由较早的验收自动覆盖。

## 2. 最终证据矩阵

| 验证项 | 阶段与依据 | 环境/对象 | 结果 | 限制 |
| --- | --- | --- | --- | --- |
| 完整 Playwright | 6A-9C-7、8B | 8 specs / 24 tests | 24/24 passed、0 failed、0 skipped、0 flaky/retry | 16 真实环境、6 DB-independent、2 Mock API UI |
| 部门统计 | 6A-9C-5 | 真实 MySQL/HTTP/Chrome | 原专项 4/4 PASS，重启后统计保持 | 不扩展为所有统计查询的性能证明 |
| 流程可视化 | 6A-9C-6 | 真实专项 1/1；Mock UI 2/2 | `PASS_WITH_LIMITATIONS` | 冲突、下移边界和部分摘要仅 Mock UI |
| Docker 构建边界 | 6A-9C-8B | 原始 backend context、无缓存构建 | 当时 context V9=0、JAR 仅 V1–V8、负向门禁失败关闭 | 当前门禁已扩展到 V10–V12，需按新集合重跑 |
| Flyway | 6A-9C-8B | 全新 MySQL 8.4.13 | V1–V8 全成功，version=8，V9=0 | 未执行 V9；历史业务库未迁移 |
| 认证与安全 | 6A-9C-7 | 真实 HTTP/Chrome/MySQL | Session、CSRF、撤权失效、资源隔离通过 | 可信 TLS Secure Cookie 未验证 |
| 持久化 | 6A-9C-7、8B | 应用及 MySQL 分别重启 | 数据库摘要和附件 SHA-256 diff 均为 0 | 不等同生产备份/RPO/RTO |
| 历史后端回归 | 6A-1A/1B、5A | 真实 MySQL与定向回归 | 220/220、229/229及阻断项回归均通过 | 不冒充 9C-7 同时点的全量后端重跑 |
| 当前代码回归 | 当前 HEAD 与前端工作树 | Maven、TypeScript、Vite | 后端 366 tests、0 failure、0 error、112 skipped；前端 typecheck/build 通过 | skipped 不视为通过；不替代真实环境专项 |

## 3. 核心行为的测试依据

### 3.1 提交事务

`WorkflowSubmissionIntegrationTests` 覆盖完整提交路径、首 Task 创建、相同幂等键重放、重复写入失败回滚和同键并发。`WorkflowSubmissionResilienceIntegrationTests` 覆盖多个写入故障点的整体回滚，以及不同申请并发不相互串联。

这些测试支持的结论是：当前测试场景中，Instance、Nodes、Assignee Snapshots、首 Task、Application 状态、日志和幂等记录按同一事务成败。

### 3.2 审批事务与推进

`WorkflowTaskActionIntegrationTests` 覆盖：

- 从冻结 Assignee Snapshot 激活下一节点；
- 最终节点通过后完成流程；
- 驳回后取消后续 WAITING 节点；
- 错误 actor 和幂等冲突；
- 同一 Task 不同请求键并发时只产生一次动作、日志和下一 Task；
- 各写入点失败时整体回滚；
- 锁超时无部分写入，锁释放后可以重试。

### 3.3 Snapshot 契约

`WorkflowSnapshotCodecTests` 覆盖固定和模板定义往返、canonical 稳定性、SHA-256 哈希、条件 AST 以及非法输入严格失败。测试确认不支持版本、未知字段、未知规则和哈希篡改不会静默回退到当前模板。

### 3.4 模板不可变

`PublishedTemplateImmutabilityMigrationTests` 在真实 MySQL 中验证：DRAFT 模板可编辑；PUBLISHED 和 DISABLED 模板版本的受保护定义不能修改。

## 4. 证据环境

注册前后端一致校验、附件业务上限、采购链接与截图双证据、报销双来源、系统配置中心以及后续 Bonus 能力跨越了多轮实现和验收。当前正式 Migration 源码集合为 V1–V8、V10–V12，V9 仍排除；已有真实迁移记录止于 V11。若要把 V12 和最新工作树标记为真实验收通过，必须另行在独立空库环境执行 Migration、HTTP、Chrome、持久化、权限、审计和正反向业务场景。

当前配置与最近验收中的主要版本如下：

| 组件 | 版本 |
| --- | --- |
| Windows Microsoft OpenJDK | 21.0.13.0.2 |
| Maven Wrapper | 3.9.11 |
| Docker Client/Engine | 29.10.0 |
| MySQL image | 8.4.13 |
| Flyway | 11.20.3 |
| Spring Boot | 3.5.16 |
| Vue | 3.5.x |
| Playwright | 1.57.x |

真实数据库测试使用独立临时 MySQL 环境，不挂载项目业务数据库。该证据能证明当前代码在该隔离环境和覆盖范围内的行为，不能替代生产数据审计、生产容量评估或正式灾难恢复演练。

## 5. Playwright 包装器异常

6A-9C-7/8B 的测试完成后，Windows PowerShell 把 Node 的 `NO_COLOR`/`FORCE_COLOR` 警告转换为 `NativeCommandError`，外层返回 1，包装脚本未写自定义 native exit-code 文件。Playwright JSON、HTML、`.last-run.json` 和 24 个 trace 均已完整生成并一致报告 24 项通过。该异常属于证据包装问题，不是测试失败；正式运行没有为了得到绿色结果而重跑。

## 6. 证据来源

- `docs/5C-2D-6-final-remediation-and-delivery-report.md`
- `docs/5C-2D-6-final-limitation-register.md`
- `docs/5C-2D-5-system-acceptance-and-deployment-readiness.md`
- `docs/5C-2D-4-frontend-backend-integration-and-e2e-acceptance.md`
- `docs/5C-2D-3C-approval-transaction-and-progression.md`
- `docs/5C-2D-7-github-release-audit.md`
- `docs/6A-9C-5-department-statistics-real-acceptance.md`
- `docs/6A-9C-6-workflow-visualization-real-acceptance.md`
- `docs/6A-9C-7-full-playwright-suite-acceptance.md`
- `docs/6A-9C-8B-docker-build-boundary-remediation-and-acceptance.md`

以上报告记录不同阶段。当前测试数字以 6A-9C-7 和 8B 为准；单项功能状态仍保留其专项报告的限制。
