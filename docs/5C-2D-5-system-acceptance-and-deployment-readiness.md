# 5C-2D-5 系统级验收与部署准备报告

## 1. 执行摘要

- 阶段：`5C-2D-5`
- 执行日期：2026-12-05
- 原执行结论：`PASS_WITH_LIMITATIONS`
- 当前复审结论（2026-12-05）：`PASS_WITH_LIMITATIONS`
- Git 基准：`master`，`HEAD = origin/master = dec30d5448a19316efe840691c8e5cd2182d9716`
- 提交状态：未执行 `git add`、`commit` 或 `push`

本阶段在全新临时 MySQL 8.4.13 和随机 Compose project 中完成了后端真实数据库验证、完整镜像构建、Flyway V1-V6、同源反向代理、真实 Chrome E2E、Approval Log 关系核验、账号权限核验和资源清理。后端真实数据库测试为 204/204，浏览器测试为 3/3，均为零失败、零错误、零跳过。

结论保留限制，原因有三项。第一，未连接或审计历史业务数据库，V6 对无法证明关系的旧 Approval Log 只标记为 `LEGACY_UNVERIFIED`。第二，隔离实验确认：生产若启用 binlog 且 `log_bin_trust_function_creators=OFF`，仅有 schema 级权限的迁移账号会在 V5 创建 Trigger 时收到 MySQL 1419，部署前需要数据库管理员确认处理策略。第三，本阶段验证的是 HTTP 隔离环境；生产仍须使用 HTTPS，并将 `SESSION_COOKIE_SECURE` 设为 `true`。

## 2. 初始 Git 与工作区基线

执行前记录如下：

| 项目 | 结果 |
| --- | --- |
| 分支 | `master` |
| HEAD | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| origin/master | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| 暂存区 | 空 |
| 工作区状态项 | 90 |
| Modified | 18 |
| Deleted | 1 |
| Untracked | 71 |

工作区在本阶段开始前已经包含 5C-2D-2B 至 5C-2D-4 的源码、测试、迁移和阶段文档。所有既有修改及未跟踪资产均按用户资产处理。本阶段没有执行 reset、clean、checkout、restore、stash 或批量暂存。

## 3. 环境与版本

| 组件 | 实际值 | 证据等级 |
| --- | --- | --- |
| Windows Java | Microsoft OpenJDK `21.0.13.0.2` | 实际执行 |
| Maven Wrapper | `3.9.11` | 实际执行 |
| Node.js 基础镜像 | `node:22-alpine` | 隔离镜像构建 |
| Nginx 基础镜像 | `nginx:1.27-alpine` | 隔离镜像构建 |
| Docker Compose | `v5.5.1` | 实际执行 |
| Docker Engine | 开始时 `29.8.0`，最终验收时 `29.10.0` | 环境漂移，实际记录 |
| MySQL | `mysql:8.4.13` | 实际执行 |
| MySQL image ID | `sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00` | 每轮启动前和容器运行时核对 |
| 浏览器 | Google Chrome `158.0.8127.91` | Playwright 系统 Chrome channel |
| Playwright | `1.57.0` | 实际执行 |

Docker Engine 的补丁版本由外部环境在阶段中从 29.8.0 变为 29.10.0。本阶段未执行 Docker 服务控制、升级或系统配置修改。MySQL 镜像使用精确 ID 核对，不受该漂移影响。

WSL 无法访问 Docker Registry，而 Windows 可以访问。为保持 Dockerfile 的官方镜像来源，本阶段通过 Docker Registry 官方 API 下载并校验 OCI blob，再导入 WSL Docker；验收完成后删除了临时 OCI archive 和对应导入标签。没有改用第三方镜像源。

## 4. 本阶段实现与修正

### 4.1 Approval Log 关系一致性

新增 `V6__enforce_approval_log_relationships.sql`，为新日志建立可验证的 Application、Workflow Instance、Workflow Node 和 Workflow Task 联合关系：

- `workflow_node_tasks` 增加 `(id, node_id)` 唯一键，供复合外键引用。
- `approval_logs` 增加 `instance_id` 和 `relationship_state`。
- 能通过现有表关系证明一致的历史行升级为 `READY`。
- 无法证明的历史行保持 `LEGACY_UNVERIFIED`，不猜测回填 `instance_id`。
- 新日志通过复合外键约束 Application/Instance、Instance/Node 和 Node/Task。
- Trigger 禁止新日志写入 `LEGACY_UNVERIFIED`，并禁止 `READY` 降级。

写侧命令、提交服务、审批动作服务和 MyBatis Mapper 同步写入 `instance_id`。迁移测试包含正确关系、三类错配、历史可证明升级和历史不可证明保留等正反用例。

### 4.2 浏览器验收发现的产品问题

真实浏览器执行暴露并修正了以下问题：

1. 详情页原先只判断存在任意 PENDING Task，会向申请人显示审批操作区。现改为同时要求 `task.assigneeId` 等于当前用户 ID；后端授权没有放宽。
2. 新建申请按钮的 loading 状态不能阻止同一事件循环中的第二次处理函数调用。`saveAndSubmit` 增加 `busy` 入口保护，真实快速双击只产生一次提交请求。
3. 审批确认框显式使用中文「确认/取消」，避免默认 `OK/Cancel` 与中文界面不一致。
4. 前端新增 `.dockerignore`，Docker build context 从约 162.5 MB 降为约 32 KB，不再传输本地 `node_modules`、构建目录和 Playwright 产物。

### 4.3 部署组成

完整 Compose 包含：

```text
Browser -> 127.0.0.1:<random> -> Nginx frontend
                                  |-- /, SPA routes
                                  |-- /api -> backend:8080
                                  `-- /actuator -> backend:8080

backend -> internal database network -> MySQL 8.4.13
migrator -> internal database network -> MySQL 8.4.13
```

- 只有前端绑定宿主 `127.0.0.1` 随机端口。
- Backend 和 MySQL 不发布宿主端口。
- MySQL 网络为 `internal`。
- 验收 override 使用 `/var/lib/mysql` tmpfs，不使用项目或用户既有 `mysql-data`。
- Migrator 与运行账号分离。
- 运行账号只获得 `SELECT/INSERT/UPDATE/DELETE`。
- Migrator 获得 schema 级迁移所需 DDL 和 `TRIGGER`，没有全局实权和 `GRANT OPTION`。
- 附件使用本轮随机 Compose volume，清理时按 project label 删除。

## 5. 真实浏览器 E2E 设计与结果

Playwright 使用系统 Chrome、单 worker、真实页面导航、Session Cookie 和 CSRF 流程。最终执行：

| 场景 | 结果 | 主要验证点 |
| --- | --- | --- |
| 采购通过和采购驳回 | PASS | 登录、创建、快速重复提交、待办、两级通过、驳回、状态和审批意见 |
| 双节点已发布自定义模板 | PASS | 冻结审批人、首节点处理前第二节点不可操作、顺序激活、最终通过 |
| 网络失败与恢复 | PASS | 列表 API 中断显示错误，解除中断后刷新恢复 |

统计：`3 passed`，`0 failed`，`0 skipped`，总耗时约 18 秒。

安全和异常边界的浏览器证据包括：

- 未登录访问 `/tasks` 被送往登录页。
- 缺少 CSRF Token 的写请求返回 403。
- 其他部门普通用户访问申请详情收到明确拒绝。
- 申请人看不到审批操作区。
- 第二节点审批人在第一节点完成前看不到审批操作区。
- 快速双击保存并提交仅产生一次 `/submit` 请求。
- 退出后再次访问受保护详情会回到登录页。
- API 网络失败不会伪造服务器成功状态，恢复后可重新加载。

非 assignee 直接调用审批接口、自我审批、并发审批和事务回滚还由本轮 204 项后端测试中的授权、提交和审批动作集成测试覆盖。浏览器测试没有把「按钮隐藏」作为后端授权正确的唯一证据。

证据：

- `code/frontend/playwright-report/index.html`
- `docs/work/5c-2d-5-evidence/playwright-output.txt`

## 6. 后端、前端和数据库测试统计

| 范围 | 命令 | 结果 |
| --- | --- | --- |
| 后端完整真实 MySQL | `mvnw.cmd verify` | 204 run，0 failure，0 error，0 skipped，BUILD SUCCESS |
| Flyway | 真实 MySQL 8.4.13 | V1-V6，6/6 success |
| 前端类型检查 | `npm run typecheck` | PASS |
| 前端生产构建 | `npm run build` | PASS，1691 modules |
| 浏览器 E2E | `npm run test:e2e` | 3/3 PASS |
| Compose config | base + acceptance override | PASS |
| 完整镜像构建 | Backend、Migrator、Frontend | PASS |
| 完整栈健康检查 | MySQL、Backend、Frontend、Migrator | healthy/healthy/healthy/exit 0 |

真实数据库测试最初出现 1 个失败：发布模板仓储测试硬编码 Flyway 最新版本为 V5。V6 已成为当前最新迁移，因此将期望值更新为 V6；重新执行后 204/204 通过。V6 迁移升级测试仍显式以 V5 为起点，没有被错误改成 V6。

前端构建存在非阻断警告：主 JavaScript 约 `1,115.78 kB`，gzip 约 `369.57 kB`，超过 Vite 500 kB chunk 建议值。该项影响首屏下载性能，不影响本阶段功能验收。

## 7. Approval Log 数据库一致性结果

完整浏览器场景结束后的隔离数据库计数：

| 表/对象 | 数量 |
| --- | ---: |
| applications | 3 |
| workflow_instances | 3 |
| workflow_instance_nodes | 6 |
| workflow_node_tasks | 5 |
| approval_logs | 8 |
| schema triggers | 6 |

对所有 `relationship_state='READY'` 的日志执行复合关系反查：

- Application/Instance 错配：0
- Instance/Node 错配：0
- Node/Task 错配：0
- `LEGACY_UNVERIFIED`：0（全新隔离库不存在历史行）

因此可以证明新写入日志在本轮场景中满足 V6 联合关系约束。不能据此宣称历史业务数据库中的所有旧日志均已验证；该数据库未被连接。

## 8. V5/V6 Trigger、binlog 与 Flyway 审查

### 8.1 binlog 关闭的完整部署

Acceptance Compose 显式使用 `--skip-log-bin`。该环境中：

- `@@log_bin = 0`
- Flyway V1-V6 成功
- 6 个 Trigger 创建成功
- Migrator 仅有 schema 级权限
- 应用运行账号无 CREATE、ALTER、DROP、TRIGGER 或授权能力

### 8.2 binlog 开启的隔离实验

另建精确 MySQL 8.4.13 临时容器，使用 tmpfs、独立 internal network、无 published port，配置：

- `@@log_bin = 1`
- `@@log_bin_trust_function_creators = 0`
- Migrator 全局实权：0
- Migrator 可转授权权限：0
- Migrator 只有目标 schema 的迁移权限

实际结果：

- V1-V4 成功。
- V5 第 47 行创建 Trigger 时返回 MySQL `1419`。
- 错误明确要求 SUPER，或调整 `log_bin_trust_function_creators`。
- Flyway history 显示 V5 失败，成功迁移数为 4。
- V6 未执行，Trigger 数为 0。

没有为通过实验而授予 SUPER 或其他全局高权限。此结果证明，当前 Migration 在常见的「binlog 开启、trust 关闭、低权限迁移账号」生产配置下不能直接部署。

生产前应由数据库管理员在以下方案中选择并评审：

1. 在受控迁移窗口设置 `log_bin_trust_function_creators=ON`，迁移完成后按组织策略恢复并验证；该变量的变更范围、持久化方式和复制安全影响需要 DBA 确认。
2. 由受控高权限部署流程创建并审计 Trigger，但不能把高权限授给应用运行账号。
3. 若组织不允许前两项，需要重新设计 Trigger 部署方式；不能以 `GRANT ALL ON *.*` 或长期 SUPER 作为默认方案。

本阶段没有修改宿主或既有 MySQL 的全局配置。

证据：`docs/work/5c-2d-5-evidence/binlog-experiment.log`。

## 9. 完整隔离部署结果

最终验收 project：`bs5c2d5-ea5fde2012`，宿主绑定为 `127.0.0.1:58987`。该 project 已在验收结束后删除，标识只用于追溯。

实际通过项：

- Compose 合并结果中 MySQL 数据目录仅为 tmpfs。
- MySQL 唯一 mount 是只读初始化脚本。
- MySQL、Backend 均无 published port。
- Frontend 仅绑定 `127.0.0.1`。
- MySQL image ID 与预期完全一致。
- Migrator exit code 为 0。
- MySQL、Backend、Frontend health 均为 healthy。
- `/` 返回前端页面。
- `/applications` 深层路由返回 SPA 页面，不返回 404。
- `/actuator/health` 经 Nginx 返回 `UP`。
- `/api/auth/csrf` 经同源代理可访问。
- Flyway 最新版本为 V6，成功记录 6 条。
- 日志未发现本轮四项随机密码、`JSESSIONID=` 或 `X-CSRF-TOKEN:`。

## 10. 数据库账号权限结果

通过 `information_schema` 查询，而不是仅解析 `SHOW GRANTS` 文本：

| 检查 | 结果 |
| --- | ---: |
| 应用账号目标 schema DML 权限 | 4 |
| 应用账号 CREATE/ALTER/DROP/TRIGGER 等禁止权限 | 0 |
| Migrator 必需 schema 权限 | 11 |
| 两账号全局实权（排除 USAGE） | 0 |
| 两账号可转授权权限 | 0 |

这证明了隔离 Compose 中的账号分离配置。未来生产账号仍需由部署环境管理员按同等原则创建和复核。

## 11. Docker 资源清理

每一轮编排使用随机 project、容器、网络、数据库和凭据，并在 `trap` 中按精确 ID 或 project label 清理。最终核验：

| 项目 | 结果 |
| --- | --- |
| 本阶段 Compose 容器 | 已删除 |
| 本阶段 Compose 网络 | 已删除 |
| 本阶段附件 volume | 已删除 |
| binlog 实验容器 | 已删除 |
| binlog 实验 internal network | 已删除 |
| 本阶段构建镜像标签 | 已删除 |
| 临时 OCI archive | 已删除 |
| 既有容器集合 | 未改变 |
| 既有网络集合 | 未改变 |
| 既有 volume 集合 | 未改变 |
| `bs-mysql-8413-2a6-5a` | 保留且 healthy |
| `bs-mysql-8413-2a6-5a-data` | 保留，未挂载或修改 |

没有执行 `docker system prune`、`docker volume prune` 或 `docker network prune`。

## 12. Git 与工作区保护

结束时：

- 分支仍为 `master`。
- HEAD 和 `origin/master` 仍为 `dec30d5448a19316efe840691c8e5cd2182d9716`。
- 暂存区为空。
- 用户原有修改、删除和未跟踪文件均保留。
- 原有被删除的中期设计 PDF 状态没有被恢复或覆盖。
- 测试只刷新正常的 `target/`、`dist/`、Playwright report 和本阶段 evidence。
- 未提交、未推送。

结束时 `git status --porcelain` 有 106 个状态项，其中 24 个 tracked 状态和 82 个 untracked 状态。相对执行前增加的是本阶段源码、迁移、部署、测试、证据和本报告；没有发现与本阶段无关的意外覆盖或删除。

## 13. 证据索引

| 证据 | 路径 |
| --- | --- |
| 主报告 | `docs/5C-2D-5-system-acceptance-and-deployment-readiness.md` |
| Playwright HTML | `code/frontend/playwright-report/index.html` |
| Playwright 文本结果 | `docs/work/5c-2d-5-evidence/playwright-output.txt` |
| Compose 服务日志 | `docs/work/5c-2d-5-evidence/compose.log` |
| binlog 实验日志 | `docs/work/5c-2d-5-evidence/binlog-experiment.log` |
| Compose 验收编排器 | `docs/work/5c-2d-5-compose-acceptance.sh` |
| binlog 实验编排器 | `docs/work/5c-2d-5-binlog-trigger-experiment.sh` |

## 14. 部署前置条件

### 已验证

- Java 21、Maven Wrapper、前端构建和完整镜像构建可用。
- MySQL 8.4.13 精确镜像可用。
- Flyway 11.20.3 的 V1-V7 在 binlog 关闭的隔离环境成功。
- 同源 Nginx、Session、CSRF、SPA fallback 和健康检查可用。
- 应用账号与迁移账号可以分离。
- 核心申请、两级审批、驳回和双节点自定义模板可以通过真实浏览器完成。

### 生产环境管理员必须确认

- binlog 开启时 V5/V6 Trigger 的部署策略；当前默认低权限路径会在 V5 返回 1419。
- 生产 HTTPS 终止位置、真实证书/域名和 `SESSION_COOKIE_SECURE=true`；隔离 HTTPS 与 Cookie 属性已经通过。
- 数据库备份、恢复演练、迁移窗口和失败后的人工处置流程。
- 生产持久 volume、附件备份、磁盘容量和日志保留策略。
- 历史库 V6 前的 Approval Log 关系审计结果。

### 后续质量项

- 对前端主 chunk 做路由级拆分，降低约 1.1 MB 的初始 JavaScript。
- 在受控历史库副本上运行 V6 只读预审，统计可升级为 `READY` 与必须保留 `LEGACY_UNVERIFIED` 的记录。
- 将 binlog 部署前置检查写入正式 runbook，避免迁移到 V5 时才发现 1419。

## 15. 最终结论

`PASS_WITH_LIMITATIONS`

当前源码在隔离 MySQL 8.4.13 和完整 Compose 环境中通过了后端真实数据库测试、真实 Chrome 核心业务验收、权限边界、Approval Log 新数据一致性和资源清理。没有隐藏的核心测试失败或跳过项。

该结论不等于生产已可无条件启动。生产部署前仍须解决或批准 binlog 下 Trigger 创建的 1419 前置条件，配置真实域名/证书与 HTTPS 终止，并在历史数据库副本上审计 V6 兼容性。Flyway 版本支持警告和隔离 HTTPS/Secure Cookie 已在后续复审中关闭。本阶段到此停止，不自动进入下一阶段。

## 16. 2026-12-05 全项目复审关闭记录

本轮全项目复审在原阶段之上增加了三项关闭证据：

1. Flyway 升级为 11.20.3，MySQL 8.4.13 上 V1-V7 成功，后端 205/205、0 跳过。
2. 基础 Compose 默认启用 prod profile 和 Secure Session Cookie；隔离 HTTPS 通过真实 Chrome 3/3，并断言 Session/CSRF Cookie 属性。
3. V7 为已发布模板增加数据库不可变保护，专项正负测试通过。

HTTP 与 HTTPS Compose 都验证了 V7/7、Approval Log mismatch=0、应用/迁移账号分离、敏感日志扫描和资源清理。binlog 实验再次确认 V5 在 `log_bin=1`、`trust_function_creators=0`、无全局权限时返回 1419，未通过授予 SUPER 绕过。

当前结论继续保持 `PASS_WITH_LIMITATIONS`。已关闭的是 Flyway 支持警告、隔离 HTTPS/Secure Cookie 和 Published Template 数据库保护；未关闭的是历史业务库、生产 DBA Trigger 策略、生产账号、真实域名/证书、备份恢复、容量/日志策略及 Git 未提交状态。总证据见 `docs/full-project-audit-and-limitation-closure.md`。
