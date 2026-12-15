# 6A-1B-I 管理员审核与身份管理验收报告

## 1. 验收结论

6A-1B-I 最终状态：`PASS`。

判定依据：最终真实 MySQL 全量测试 229/229 通过，浏览器 E2E 5/5 通过，前端类型检查和生产构建通过；V1–V8 空库迁移及 V7→V8 升级均通过。最终结果没有失败、错误或跳过项。实现前发现的两处契约差距——幂等重放首次完整响应、管理员用户详情最近身份申请摘要——已补齐并通过真实 MySQL 针对性验证。

## 2. 环境和连接目标复核

测试前重新确认：

| 项目 | 结果 |
| --- | --- |
| 容器 | `bs-6a1b-test-mysql-20261209a`，running |
| 主机映射 | `127.0.0.1:14327 -> 3306` |
| 数据库 | `bs_6a1b_test` |
| MySQL | 8.4.13 |
| 数据库身份 | `bs_6a1b_test_user@%`；迁移临时 schema 测试使用同一专用容器的 root 测试凭据 |
| 容器主机名 | `d1c1e980a193`，与环境验收记录一致 |

凭据文件位于 WSL 用户私有目录，目录和文件权限沿用环境验收结果。密码只在 PowerShell 测试进程中临时设置为 `STAGE2A_TEST_DB_*`，进程结束后在 `finally` 中清除。报告未记录密码。

## 3. 最终测试统计

### 3.1 后端无数据库回归

命令：`mvnw.cmd test`，不设置 `STAGE2A_TEST_DB_*`。

| Discovered | Executed | Passed | Failed | Errors | Skipped |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 229 | 138 | 138 | 0 | 0 | 91 |

91 项跳过均由真实 MySQL 环境变量条件控制，不是测试失败。

### 3.2 真实 MySQL 全量回归

命令：向单个 Maven 进程临时注入隔离 URL、用户名和密码后执行 `mvnw.cmd test`。

| Discovered | Executed | Passed | Failed | Errors | Skipped |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 229 | 229 | 229 | 0 | 0 | 0 |

最终完成时间：2026-12-09 19:19（Asia/Shanghai）。

### 3.3 管理模块针对性真实 MySQL

在补齐首次响应重放和最近申请摘要后，`AdminManagementMySqlIntegrationTests`：

| Discovered | Executed | Passed | Failed | Errors | Skipped |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 6 | 6 | 6 | 0 | 0 | 0 |

该测试验证：身份批准原子变化和四项审计、拒绝后重新申请、最近身份申请摘要、角色版本递增、资源后续变化时仍重放首次保存响应、管理员停用撤权与恢复、Bootstrap marker 和复合审计、并发审核唯一终态。

### 3.4 前端

| 检查 | 结果 |
| --- | --- |
| `npm run typecheck` | PASS |
| `npm run build` | PASS，1757 modules transformed |

### 3.5 浏览器 E2E

| Discovered | Executed | Passed | Failed | Errors | Skipped |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 5 | 5 | 5 | 0 | 0 | 0 |

覆盖：

1. 管理员从管理页面批准待确认身份；
2. 注册、受限登录、资料修改和防止自我提权；
3. 受保护路由、CSRF、采购审批通过与驳回；
4. 自定义双节点审批和冻结办理人；
5. 网络失败后的可恢复状态。

最后补充的管理员详情摘要展示通过 TypeScript 检查和生产构建；其后端响应和数据内容通过真实 MySQL 针对性测试。该补充未改变上述管理员批准 E2E 流程。

## 4. Migration 验收

| 场景 | 结果 |
| --- | --- |
| 隔离空库顺序执行 V1–V8 | PASS |
| 已执行 V1–V7 的 schema 升级到 V8 | PASS |
| `authorization_version` 默认值、非负约束和溢出拒绝 | PASS |
| Bootstrap marker 唯一性和 `completed_at` 最终写入 | PASS |
| Bootstrap/reapply 审计使用 NULL `idempotency_record_id` | PASS |
| 普通管理审计关联有效幂等记录 | PASS |
| 非法非 NULL 审计外键被拒绝 | PASS |
| V1–V7 文件未修改 | PASS |

测试日志中出现的部分 Migration ERROR 是故意构造的前置条件拒绝用例；对应测试类最终均为 0 failure、0 error。

## 5. 契约验收矩阵

| 能力 | 验收证据 | 结果 |
| --- | --- | --- |
| 管理员 API 后端鉴权 | `/api/admin/**` 要求 `ROLE_SYSTEM_ADMIN`，普通用户访问测试 | PASS |
| 自审核和自操作防护 | 自审核、自停用、自改角色拒绝 | PASS |
| 身份批准原子性 | 申请、部门、ACTIVE、EMPLOYEE、版本、四审计同事务 | PASS |
| 身份拒绝和重新申请 | 历史保留、USER actor、重复 409、失败零成功审计 | PASS |
| 最近申请摘要 | 管理员详情和本人资料返回最新申请 | PASS |
| 停用管理员 | 撤销 SYSTEM_ADMIN、版本递增、停用、两审计同事务 | PASS |
| 恢复管理员 | 恢复 ACTIVE，不恢复 SYSTEM_ADMIN | PASS |
| 最后管理员保护 | 最后有效管理员撤权或停用被拒绝 | PASS |
| 任意角色变化版本递增 | 授予和撤销均使版本增加一次 | PASS |
| Session 失效 | 状态或授权版本变化后旧 Session 返回 401 | PASS |
| 待确认 Session | 仅身份白名单可用，业务接口返回受控 403 | PASS |
| CSRF | 写接口要求 CSRF；只读管理 API 不附加 CSRF 条件 | PASS |
| 幂等响应 | 同键同内容返回首次完整 `saved_result`，不重复审计 | PASS |
| 幂等冲突 | 同键异内容返回 409 | PASS |
| 并发审核 | 两管理员处理同一申请只有一个成功终态 | PASS |
| 锁顺序 | 角色→用户→幂等→部门→申请→user_roles | PASS |
| 审计关联 | 同命令事件共享 operation，普通命令关联幂等记录 | PASS |
| Bootstrap | 默认关闭、无 HTTP API、固定 marker、失败可重试、成功不可重放 | PASS |
| 原业务回归 | 认证、采购、自定义申请、待办、审批通过和驳回 | PASS |

## 6. 中间失败与处理记录

这些结果不计入最终统计，但保留用于说明问题定位过程：

1. 首轮无数据库回归出现 2 个 Spring Context error。原因是新增的 `JdbcTemplate` 服务未受 persistence 条件控制；补充条件后通过。
2. 首轮真实数据库回归暴露 MyBatis mapper 路径、旧 Flyway 版本断言和普通测试账号无 CREATE DATABASE 权限。修正 mapper 配置和断言后，迁移测试改用同一隔离容器的私有 root 测试凭据。
3. 首轮 E2E 为 2/5。新增管理员用例存在定位器歧义，旧审批用例受到持久测试数据影响。修正定位并重建专用测试 schema 后为 5/5。
4. E2E seeder 更新演示密码后，一次全量回归触发旧 BCrypt cost 断言。重建专用 schema、关闭 seeder 后，全量真实 MySQL 为 229/229。
5. 补充幂等响应测试的首次执行使用了数据库不存在的 `PURCHASE_APPROVER`，因此 6 项中 1 项 error。测试改用已有 `ENTERPRISE_APPROVER` 后针对性结果为 6/6，最终全量仍为 229/229。

没有通过屏蔽断言、忽略失败或修改 V1–V7 来取得最终结果。

## 7. Git、数据库和用户资产保护

- 分支仍为 `master`，HEAD 仍为 `16907d8805ccc8121737cc4243f0047148e26fe7`。
- 暂存区为空；没有 commit 或 push。
- 未使用 `git reset`、`git clean`、`git checkout`、`git restore`、`git stash`、`git add .` 或 `git add -A`。
- 未操作 Windows MySQL80、既有 MySQL 容器、正式演示数据库或其卷。
- 未启动、停止或删除 Docker 资源。
- 迁移测试创建的临时 schema 位于专用容器，并由测试清理。
- 用户原有文档删除状态、大量未跟踪资产和 6A-1A 修改均保持原状。
- 测试凭据没有写入代码、配置、Git 或报告。

## 8. 风险和限制

1. Bootstrap 依赖部署操作者正确提供受控 OS/CI 身份、目标用户名和原因。默认关闭降低误触风险，但部署时仍应执行双人复核并保留运行日志。
2. 全局锁顺序已在实现中统一，并验证同一申请的并发终态；测试没有穷举所有不同资源组合的高并发死锁排列。生产监控仍应记录数据库 deadlock 和重试情况。
3. `authorization_version` 使用 BIGINT，溢出已拒绝；正常使用下几乎不可达，但拒绝行为会要求人工处理，不能回绕版本。
4. 浏览器 E2E 使用隔离测试数据，不代表正式部署环境的反向代理、TLS、Cookie domain 和运维 Bootstrap 配置已经验收。

这些风险不缺失设计契约要求的功能，也不影响本阶段 `PASS` 判定。

## 9. 回滚

- 代码未部署且未提交时，按实施报告清单逐文件反向撤销，保留 6A-1A 和用户资产。
- V8 已执行时，从执行前备份恢复数据库并部署匹配代码；不能修改已发布的 V8 文件。
- 不能恢复备份时，使用单独评审的前向 Migration 修复。
- Bootstrap 已提交时，不得只删除 marker 后重跑；应先核对管理员、角色、账号状态和审计记录。

## 10. 最终状态

`PASS`
