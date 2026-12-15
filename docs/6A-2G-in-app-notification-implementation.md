# 6A-2G 企业审批系统站内通知实施报告

**最终状态：`PASS_WITH_LIMITATIONS`**

本阶段使用 V1 已有 `notifications` 表完成通知生成、持久化、分页查询、未读统计、单条/批量已读和前端通知入口。申请提交、首个及后续审批任务分配、最终通过、驳回和撤回已接入现有业务事务。后端主源码编译、19 项选定无数据库测试、前端类型检查和生产构建通过。真实 MySQL、应用启动和浏览器 E2E 按阶段边界未执行，因此不能判定完整 `PASS`。

## 1. 实施前现状

本阶段实际核对了原始课程任务书、6A-2A 至 6A-2F 报告、课程完成度盘点、V1 表结构，以及当前提交、审批、撤回、认证和前端路由代码。

原始任务书明确要求持久化站内通知，至少覆盖新待办、申请通过、驳回和撤回，并支持未读数量、标记已读、跳转详情、重试去重和用户隔离。

实施前代码事实：

- V1 已有 `notifications(id, recipient_id, event_key, notification_type, application_id, read_at, created_at)`；`(recipient_id,event_key)` 唯一。
- V1 还有 `outbox_events`，但现有代码没有消费者或外部投递需求。
- 没有通知实体、Service、Controller、查询接口或前端页面。
- `WorkflowSubmissionService` 在一个事务中创建首个任务并提交申请。
- `WorkflowTaskActionService` 在一个事务中完成当前审批、创建后续任务或结束申请。
- `ApplicationLifecycleService` 在一个事务中撤回申请、取消任务并写审批日志。
- 前端没有通知入口、未读角标或已读操作。

## 2. 通知事件和接入位置

| 事件 | 接收人来源 | 事务接入点 | 通知类型 |
|---|---|---|---|
| 创建首个审批任务 | 提交计划中冻结的首节点审批人 | `WorkflowSubmissionService.submit` | `TASK_ASSIGNED` |
| 申请提交成功 | 锁定申请的申请人/当前操作者 | `WorkflowSubmissionService.submit` | `APPLICATION_SUBMITTED` |
| 激活后续节点任务 | 后续节点冻结审批人快照 | `WorkflowTaskActionService.act` | `TASK_ASSIGNED` |
| 全部节点通过 | 锁定申请的申请人 | `WorkflowTaskActionService.act` | `APPLICATION_APPROVED` |
| 任一节点驳回 | 锁定申请的申请人 | `WorkflowTaskActionService.act` | `APPLICATION_REJECTED` |
| 申请撤回 | 锁定申请的申请人 | `ApplicationLifecycleService.withdraw` | `APPLICATION_WITHDRAWN` |

中间节点通过时，系统只通知新产生待办的下一位审批人；申请人不会收到一个容易与最终通过混淆的“中间通过”通知。最后节点通过时生成一次 `APPLICATION_APPROVED`，该通知同时表达“审批通过”和“流程完成”，不重复生成第二条完成通知。

通知接收人没有出现在任何请求 DTO 中。任务通知来自已冻结的实际审批人，状态通知来自锁定申请的 `applicant_id`。`SYSTEM_ADMIN` 不获得读取其他用户通知的旁路。

## 3. 持久化、事务和去重

新增 `NotificationPublisher` 作为业务服务使用的最小写入接口，`InAppNotificationWriter` 直接写现有 `notifications` 表。写方法要求已存在事务（`Propagation.MANDATORY`），所以：

- 创建任务或修改业务状态失败时，通知随事务回滚。
- 通知写入失败会向上抛出，原业务事务失败，不会吞错或返回伪成功。
- 不在 Controller 中生成通知，不会因 Web 层重复调用产生第二套事件。

稳定事件键规则：

- 任务分配：`TASK:{taskId}`。同一数据库任务只能对应一次待办通知。
- 申请事件：申请 ID、通知类型和业务幂等键 SHA-256 摘要组合。相同成功命令重放得到同一事件键。
- 数据库 `(recipient_id,event_key)` 唯一约束是最终重复屏障；写入使用幂等插入语义。

提交、审批和撤回服务在读取到已成功的幂等记录时直接返回保存结果，不重新进入通知写入路径。不同幂等键竞争同一业务状态时，现有应用/任务行锁和状态条件只允许一个操作成功。

本阶段没有使用 `outbox_events`。站内通知与业务数据位于同一数据库和同一事务，直接写入能提供更强、更简单的一致性；Outbox 适合未来邮件、短信或外部推送，不是本课程阶段的必要依赖。

## 4. 通知 API

| 方法和路径 | 功能 | 规则 |
|---|---|---|
| `GET /api/notifications` | 当前用户通知分页 | `unread=true/false`、`type`、`page`、`size`；按创建时间和 ID 倒序 |
| `GET /api/notifications/unread-count` | 当前用户未读数 | 始终限定 Session 用户 |
| `POST /api/notifications/{id}/read` | 单条已读 | SQL 同时校验通知 ID 和 `recipient_id`；已读重放幂等 |
| `POST /api/notifications/read-all` | 当前用户全部已读 | 只更新当前用户且 `read_at IS NULL` 的记录 |

列表返回通知 ID、类型、申请 ID、申请编号、标题、创建时间和已读时间，不返回内部事件键。无效筛选返回 422；不存在或属于其他用户的通知统一返回 404，避免确认他人通知 ID 是否存在。所有写接口沿用现有 CSRF。

## 5. 前端入口和交互

新增 `/notifications` 页面和主导航“通知”入口：

- 导航角标从服务端未读统计读取；登录用户变化时刷新，不使用本地估算作为事实来源。
- 页面支持未读、已读、全部状态，通知类型筛选和分页。
- 支持单条及全部标为已读；成功后重新读取列表和未读数。
- 未读记录使用左边框和浅色背景区分，已读状态不过度强调。
- 点击通知先标为已读，再进入 `/applications/{applicationId}`。
- 待办通知也进入申请详情；该页面已有当前审批人的处理区域，所以可以直接审批。
- 申请提交和撤回成功后异步刷新当前用户未读数；刷新失败不会把已经成功的业务操作伪装成失败。
- 没有轮询、WebSocket、邮件、短信或外部推送依赖。

## 6. 三类业务和工作流兼容性

采购、差旅、报销和自定义申请最终都调用同一个 `WorkflowSubmissionService`，因此首个待办和申请提交通知不按业务类型复制实现。后续审批、最终通过和驳回统一经过 `WorkflowTaskActionService`；撤回统一经过公共生命周期服务。

本阶段没有修改采购、差旅、报销业务校验，没有重写审批人解析、任务状态机、快照或审批日志。通知写入位于任务/状态/日志更新所在事务内。模板管理仍只影响未来提交，通知接收人以提交时的审批人快照为准。

## 7. 修改文件

新增后端通知模块：

- `notification/NotificationType.java`
- `notification/NotificationPublisher.java`
- `notification/InAppNotificationWriter.java`
- `notification/NotificationView.java`
- `notification/NotificationPage.java`
- `notification/NotificationService.java`
- `notification/NotificationController.java`
- `notification/NotificationException.java`

后端接入及测试：

- `WorkflowSubmissionService.java`：首个待办和提交通知。
- `WorkflowTaskActionService.java`：后续待办、最终通过和驳回通知。
- `ApplicationLifecycleService.java`：撤回通知。
- `GlobalExceptionHandler.java`：通知查询错误映射。
- `NotificationPublisherIntegrationTests.java`、`NotificationServiceTests.java`：接收人、隔离、未读、批量已读、去重和失败传播测试。
- `ApplicationLifecycleServiceTests.java`：撤回通知回归断言。
- `WorkflowTaskActionIntegrationTests.java`：真实数据库阶段的后续待办、通过和驳回通知断言；本阶段未执行该数据库测试。

前端：

- `api/notifications.ts`：通知 DTO、API 和未读状态。
- `views/NotificationsView.vue`：列表、筛选、分页、已读和跳转。
- `router/index.ts`、`layouts/AppLayout.vue`：路由、入口和角标。
- `api/applications.ts`：提交/撤回后的未读数刷新。
- `main.ts`：Element Plus Badge/Pagination 样式。

只新增本主报告。没有新增或修改 Migration、SQL schema、Docker/WSL 配置。

## 8. 测试和检查

### 8.1 已执行

| 检查 | Discovered | Executed | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|---:|---:|
| 通知新增单元/服务接入测试 | 6 | 6 | 6 | 0 | 0 | 0 |
| 公共生命周期回归（含撤回通知） | 13 | 13 | 13 | 0 | 0 | 0 |
| 后端主源码离线编译 | 1 命令 / 266 源文件 | 1 | 1 | 0 | 0 | 0 |
| 前端 TypeScript 检查 | 1 | 1 | 1 | 0 | 0 | 0 |
| 前端生产构建 | 1 | 1 | 1 | 0 | 0 | 0 |
| MyBatis XML 解析 | 11 | 11 | 11 | 0 | 0 | 0 |
| V1–V9 SHA-256 | 9 | 9 | 9 | 0 | 0 | 0 |
| `git diff --check` | 1 | 1 | 1 | 0 | 0 | 0 |

新增测试实际覆盖：提交时只通知冻结首审批人和申请人、未读数限定当前用户、不能把他人通知标为已读、批量已读限定当前用户、任务事件键稳定、通知写入失败不被吞掉。公共生命周期回归覆盖撤回状态、取消任务、权限及撤回通知。

### 8.2 全量测试编译

执行 `code/backend/mvnw.cmd -o test-compile`，发现 63 个测试源文件。本阶段新增测试可以被 Maven 编译；全量编译仍在执行测试前被原有 7 条错误阻断：

- `AttachmentTestLauncher` 缺少 JUnit Platform Launcher 编译依赖，6 条包/符号错误。
- `ResourceAuthorizationServiceTests` 调用已经不存在的 `loadAttachment(long)`，1 条符号错误。

没有安装依赖、删除测试或修改无关断言绕过问题。该命令测试用例执行数为 0，不能标记全量测试通过。

### 8.3 未执行

- 真实 MySQL 的唯一键、外键、事务回滚和并发去重：`NOT_EXECUTED`。
- `WorkflowTaskActionIntegrationTests` 新增通知断言：`NOT_EXECUTED`，需要真实数据库。
- Flyway、空库和升级迁移：`NOT_EXECUTED`。
- 应用启动、HTTP Session/CSRF 运行时验收：`NOT_EXECUTED`。
- 浏览器 E2E：`NOT_EXECUTED`。
- Docker、WSL 和容器操作：`NOT_EXECUTED`。

## 9. Migration 哈希

| Migration | SHA-256 |
|---|---|
| V1 | `64AEABB2CE11ADCF953827A7C3AD4F7F04251D7CC3F6019065F9C623BDD92E93` |
| V2 | `A816C16CF9DB9C9E09098E2A61E2034DBB4CA1EB6F1297E1587523EAC111A664` |
| V3 | `432F697724B60EF0F323BC7E7DBE9D06ECEC4D40E089DE3E431307AA19BE4BD7` |
| V4 | `0B2573004227DD1DFB583AE74C66B6B1805EA8F4678DDCF49CD3CFB73C97F073` |
| V5 | `B48E02AE446DAD34AAAA4F945B03FE9A6D1C5DFD0E161D79CCC4D7E73BF0C76F` |
| V6 | `E55556556D05BB2984FB70616822AE4EC1B739ECB49F6381D62D92A6ECCE0791` |
| V7 | `9C9370847960CA2A79D5D693B2880C808BF9565AF91EEB5CD1CCCFC447C08FF4` |
| V8 | `A86B7FB5F9A2B3AF8D6624B0FD43B416C88CEACB211257093DB32CCE9D8CB2FD` |
| V9 | `EC36E5F2F6C3EE9BB208BEDA9705EEB0DE9F3F4DFE995BA4477986F6DB057D7C` |

本阶段未修改或执行任何 Migration；课程构建仍限定 V1–V8，V9 保持延期状态。

## 10. 剩余课程要求和限制

优先级建议：

1. **统计与图表**：原始任务明确要求个人/待办统计、授权部门统计、金额口径及至少一种图表，目前仍未完成。
2. **主要列表筛选与已办复核**：申请列表、待办和已办的类型、状态、时间、关键词及分页覆盖仍不一致。
3. **最小部门和系统配置管理**：管理员职责包含部门、用户、角色、模板和系统配置；用户/角色/模板已有能力，部门和系统配置仍需按课程最低范围核对和补齐。
4. **真实验收与交付**：需要隔离 MySQL、浏览器 E2E、V1–V8 初始化、Docker 部署、演示数据、使用手册和视频证据。

附件、采购、差旅、报销、公共生命周期和模板管理已有实现，但仍缺统一的真实数据库与浏览器回归。累计预算预警和 `HARD_LIMIT` 不属于原始任务书明确的基础必做项，继续作为可延期增强。

当前通知限制：

- V1 通知表没有独立标题、正文或 `task_id`；页面以通知类型和关联申请生成文案，待办通过申请详情中的当前任务处理区完成。
- 没有轮询或页面后台实时刷新；登录、进入通知页、提交/撤回和已读操作会刷新未读数。课程允许采用简单刷新方式，不要求商业推送。
- 真实事务失败、并发审批和数据库唯一键行为尚未运行验证。

## 11. Git 和资产保护

- 分支 `master`；HEAD 与 `origin/master` 均为 `16907d8805ccc8121737cc4243f0047148e26fe7`。
- 实施前暂存区为空；没有执行 Git 暂存，最终暂存区仍为空。
- 工作区原有大量修改、删除和未跟踪资产，均未清理、移动或覆盖。
- 未执行 `reset`、`checkout`、`restore`、`clean`、`stash`、`add`、`commit` 或 `push`。
- 未连接数据库，未运行 Flyway、Docker、WSL、应用或 E2E，未安装软件或新依赖。

## 12. 最终结论

`PASS_WITH_LIMITATIONS`

1. 新待办、后续待办、提交、最终通过、驳回和撤回都已在对应业务事务中生成通知。
2. 通知直接持久化到 V1 `notifications` 表；写入失败不会与业务成功分离，但真实 MySQL 事务尚未验收。
3. 查询、计数和已读 SQL全部强制使用当前 Session 用户，管理员也不能绕过个人边界。
4. 未读数量、状态/类型筛选、时间倒序、分页、单条及批量已读已经实现。
5. 点击通知进入关联申请详情；待办接收人可在详情页处理当前任务。
6. 采购、差旅、报销和自定义申请共享提交及审批服务，均已接入同一通知路径。
7. 剩余明确课程必做项主要是统计图表、完整列表筛选/已办复核、最低范围部门/配置管理，以及最终部署和运行时验收。
8. 下一阶段建议优先实施查询统计和至少一种图表，再集中完成隔离数据库与浏览器总验收。
