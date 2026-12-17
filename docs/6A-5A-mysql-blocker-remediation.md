# 6A-5A 真实 MySQL 阻断项定向修复与回归

## 1. 最终结论

**最终状态：`PASS`**

6A-5 报告中的四类已确认阻断均已定位、最小修复并完成对应回归：报销回执 Mapper、附件多重绑定失败关闭、7 项审批事务/并发测试夹具、门户创建接口 201 状态码契约。全量 `testCompile` 通过；定向 DB-independent 测试 34/34 通过；核心真实 MySQL 回归 27/27 通过；补充工作流真实 MySQL 回归 13/13 通过；两个 Spring Context 测试在隔离附件目录注入下 2/2 通过。

本阶段没有运行真实浏览器 E2E。门户契约证据来自 Spring MockMvc 加真实 MySQL，不等同于浏览器验收。

## 2. 开始前基线与资产保护

- 分支：`master`。
- HEAD：`749d798b5485598f7a651b9e08f7dea666e1cc1c`。
- `origin/master`：同一提交；ahead/behind 为 `0/0`。
- 开始前暂存区为空。
- 开始前既有 tracked 变化：
  - 删除 `code/backend/src/test/java/edu/zju/approval/attachment/AttachmentTestLauncher.java`；
  - 修改 `code/backend/src/test/java/edu/zju/approval/authorization/ResourceAuthorizationServiceTests.java`。
- 开始前已有大量未跟踪的 V9、历史报告、设计资料和用户资产；均未清理、移动、覆盖或暂存。
- 未执行 `git clean/reset/restore/checkout/stash/add/commit/push`。

## 3. 修复前失败证据

6A-5 保存的 Surefire 结果为 24 项测试中的 2 个 failure、8 个 error：

| 测试类 | 数量 | 原始结果 | 阻断表现 |
|---|---:|---:|---|
| `ApplicationDraftRepositoryIntegrationTests` | 6 | 1 error | 报销回执结果无法实例化 |
| `ApplicationPortalEndToEndIntegrationTests` | 1 | 1 failure | 创建接口实际 201，helper 固定期望 200 |
| `ResourceAuthorizationIntegrationTests` | 10 | 1 failure | 多重绑定附件只要存在一个可访问上下文即授权 |
| `WorkflowTaskActionIntegrationTests` | 7 | 7 errors | 采购报价夹具缺 URL/附件，提交校验提前失败 |

## 4. 根因、修改与契约影响

### 4.1 报销回执 Mapper

`ReimbursementReceipt` 需要 11 个构造字段，而 `ApplicationDraftMapper.xml` 原 SQL 只投影 10 列，遗漏 `uploaderName`。同模块门户 Mapper 已采用 `attachments -> users` 关联并返回 `u.full_name AS uploader_name`，证明这里是 SQL 投影遗漏，不是 DTO 构造器顺序问题。

修复：

- `ApplicationDraftMapper.xml` 增加 `JOIN users u ON u.id = a.uploader_id` 和 `u.full_name AS uploader_name`；
- `ApplicationDraftRepositoryIntegrationTests` 增加回执上传者名称非空断言。

契约影响：补齐既有 DTO 的缺失字段，不改变数据库结构或业务规则。

### 4.2 附件多重绑定失败关闭

`ResourceAuthorizationService.canDownloadAttachment` 原先对所有上下文执行 `anyMatch`。当同一附件被非法 SQL 绑定到多个申请时，只要一个上下文可访问就会放行，违反歧义时失败关闭要求。

修复：

- 下载授权只在上下文数量**恰好为 1**且该上下文授权通过时返回 true；0 个或多个上下文均拒绝。
- 新增 `AttachmentBindingMySqlIntegrationTests`，覆盖：
  1. 相同绑定幂等重放和同申请合法多附件；
  2. 两个申请并发争用同一附件时一方成功、一方 `ALREADY_BOUND`，数据库仅保留一条关系；
  3. field relation 唯一约束失败时基础 `attachment_binds` 同事务回滚。

真实 MySQL 回归进一步发现并修复两个直接相关问题：

- `AttachmentMapper.xml` 构造器映射中的 `javaType="long"` 被 MyBatis 解析为包装类型 `Long`，与 `AttachmentRecord` 的 primitive 构造器不匹配；改为 MyBatis primitive 别名 `_long`。
- 首次绑定返回值没有上传者名称，而幂等重放从数据库读取后含上传者名称；`AttachmentService` 现在从认证上下文返回上传者名称，使合法重放响应稳定。测试夹具也改为读取数据库中的真实用户名称。

这些改动不放宽绑定限制，不修改 V1–V8，也不改变附件冻结、复制、解绑或下载权限规则。

### 4.3 审批事务/并发测试夹具

7 项测试的手工采购夹具包含两条报价，但没有 `purchase_url` 或报价附件。当前正式提交契约要求每条报价至少提供 URL 或附件，因此测试在提交校验处提前失败，未进入审批事务路径。

修复：为两条报价补充固定的 `https://example.test/one` 和 `https://example.test/two`。未修改审批生产逻辑，未删除、跳过或弱化并发、幂等和回滚断言。

修复后的 7 项测试实际覆盖：首节点审批与冻结后继审批人、终节点完成、驳回、错误审批人与冲突幂等键、不同幂等键并发、每个写点失败全事务回滚、锁超时后重试。

### 4.4 门户创建接口状态码

采购、自定义、差旅和报销创建 Controller 均显式使用 `@ResponseStatus(HttpStatus.CREATED)`；提交和审批 action 则保持 200。原 E2E helper 对所有 POST 固定断言 200，属于测试契约过期。

修复：新增显式的 `postCreatedJson` helper，创建资源断言 201；提交和 action 继续断言 200。生产 Controller 未修改。

### 4.5 Spring Context 配置

生产 `application.yml` 已有附件根目录默认值；测试同名配置覆盖后缺失 `app.storage.attachment-root`。本阶段没有把任意临时路径写入生产或全局测试配置，而是在测试进程中注入本轮专属临时目录。

结果：`EnterpriseApprovalApplicationTests` 和 `HealthEndpointTests` 2/2 通过。该证据说明问题属于测试运行配置职责，不需要生产配置变更。

## 5. 真实 MySQL 环境与 Migration 证据

本轮隔离身份：

- run_id：`6a5a-20261216T111258Z-40e20bf9`；
- container ID：`36e1bd72ba1340eb6ba60f9dcdb75cbbfdf310615f107cba90c04e8e4341dbd8`；
- network ID：`233b0d52e0c5facb5ab463d3c4da41103d1134d4b0cf6d7cba385a123914375a`；
- image ID：`sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00`；
- MySQL：`8.4.13`；
- server UUID：`a77f6963-f941-11f1-9765-daddc928ef8a`；
- hostname：`36e1bd72ba13`；
- 端口：`127.0.0.1:32768`，未使用 3306、33060、13317 或 14327；
- schema：`bs_6a5a_test`；
- 存储：`/var/lib/mysql` 为本轮 container tmpfs；
- restart policy：`no`；测试前后 restart count 为 0。

实际 classpath `target/classes/db/migration` 只包含 V1–V8。Flyway history 为 1–8 全部 `success=1`，最终版本 V8，V9 行数为 0。

MySQL 8.4 开启 binary log 时，创建 V5 触发器需要 `SUPER`。未关闭 binary log、未设置 `log_bin_trust_function_creators`、未降低 SQL mode。隔离测试账号仅在 V1–V8 初始化以及两组“动态创建失败注入触发器”的测试窗口临时获得 `SUPER`，每次随后立即撤销；最终 `SHOW GRANTS` 只保留本轮 schema 权限，临时 `trg_3c_*`/相关失败注入触发器数量为 0。

V1–V8 SHA-256 复核与冻结值一致：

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

## 6. 修复后测试结果

| 证据层级 | 命令/范围 | 结果 |
|---|---|---:|
| 编译 | `mvnw.cmd clean test-compile` | 274 个生产源文件、69 个测试源文件；0 编译错误，BUILD SUCCESS |
| DB-independent | `ResourceAuthorizationServiceTests, AttachmentServiceTests, SubmissionDraftValidatorTests, ProcurementApplicationServiceTests, ApplicationLifecycleServiceTests` | 34/34 通过 |
| 真实 MySQL，普通 schema 权限 | 报销 Mapper 6 + 授权 10 + 附件绑定 3 + 门户 MockMvc 契约 1 | 20/20 通过 |
| 真实 MySQL，临时失败注入权限窗口 | `WorkflowTaskActionIntegrationTests` | 7/7 通过 |
| 真实 MySQL，补充普通权限回归 | `WorkflowSubmissionIntegrationTests` 3 + `WorkflowWriteMapperIntegrationTests` 8 | 11/11 通过 |
| 真实 MySQL，临时失败注入权限窗口 | `WorkflowSubmissionResilienceIntegrationTests` | 2/2 通过 |
| Spring Context（隔离附件目录） | `EnterpriseApprovalApplicationTests, HealthEndpointTests` | 2/2 通过 |

门户 1 项是 MockMvc HTTP 契约测试，并连接本轮真实 MySQL；没有启动浏览器，不是浏览器 E2E。

## 7. 资源清理与既有资源保护

依据完整 ID 和 labels 精确删除了本轮 container 和 network；使用 tmpfs，未创建 volume；本轮私有凭据目录和两个 Windows 临时附件目录均已删除。清理后 `edu.zju.approval.scope=6A-5A` 的 container 和 network 均为 0。

在结束本轮 WSL 保活进程之前、Docker daemon 仍可查询时，既有资源复核为：

- 14327 container 仍为 `d1c1e980a1938ef364d20dfc71931b596a288acff0710812f2d82aecd5ac7b74`，running，restart count 0，端口仍为 `127.0.0.1:14327`；
- 13317 container 仍为 `c20bbf3a8a7bd45f8df8afcef1fea5730a621c5d5ea6a40f61dc3ed79b68a9e7`，running，restart count 0，端口仍为 `127.0.0.1:13317`。

未连接或修改这两个既有数据库。未执行 prune，未主动停止、重启或删除既有容器。结束本轮 WSL 保活进程后，`wsl --list --verbose` 最终观察到 Ubuntu 自动回到 `Stopped`；没有执行 `wsl --shutdown` 或 Docker stop 命令。因 distribution 已停止，最终时点不能继续实时查询容器状态；上面的 running/restart count 证据对应保活结束前的最后一次 daemon 查询。

## 8. 修改文件

本阶段代码/测试改动：

- `code/backend/src/main/resources/mapper/application/ApplicationDraftMapper.xml`：补齐回执上传者投影。
- `code/backend/src/main/resources/mapper/attachment/AttachmentMapper.xml`：修正 primitive 构造器类型别名。
- `code/backend/src/main/java/edu/zju/approval/authorization/ResourceAuthorizationService.java`：多上下文歧义失败关闭。
- `code/backend/src/main/java/edu/zju/approval/attachment/AttachmentService.java`：首次绑定与幂等重放返回一致的上传者名称。
- `code/backend/src/test/java/edu/zju/approval/application/draft/ApplicationDraftRepositoryIntegrationTests.java`：回执字段回归断言。
- `code/backend/src/test/java/edu/zju/approval/application/web/ApplicationPortalEndToEndIntegrationTests.java`：区分 201 创建与 200 action。
- `code/backend/src/test/java/edu/zju/approval/workflow/action/WorkflowTaskActionIntegrationTests.java`：更新采购报价夹具。
- `code/backend/src/test/java/edu/zju/approval/attachment/AttachmentBindingMySqlIntegrationTests.java`：新增真实 MySQL 绑定/并发/回滚测试。
- `docs/6A-5A-mysql-blocker-remediation.md`：本报告。

开始前已有的 `AttachmentTestLauncher.java` 删除和 `ResourceAuthorizationServiceTests.java` 修改均保留，未覆盖或还原。

## 9. 尚存限制

- 未运行真实浏览器 E2E、应用部署或 HTTP over network 验收；门户证据为 MockMvc。
- 未执行全量 Maven `test`；本阶段执行的是全量测试编译、与阻断直接相关的离线测试、核心真实 MySQL 回归及必要工作流补充回归。
- 开启 binary log 的空库初始化需要受控的触发器创建权限；本阶段通过短时授权、立即撤销和最终 grants 核验处理，未修改服务器配置。后续若形成固定验收脚本，应明确区分 migration 账号与普通业务测试账号。

这些限制不影响本阶段四类阻断项已经修复并通过对应回归的结论。

## 10. 最终 Git 状态

- 分支、HEAD、远端同步状态未变化。
- 暂存区仍为空。
- 未提交、未推送。
- V1–V8 未修改；V9 未启用、未进入测试 classpath、未执行。
- 既有未跟踪资产完整保留。

