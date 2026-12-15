# 6A-2E 企业审批系统报销业务闭环实施报告

## 1. 最终结论

**阶段状态：`PASS_WITH_LIMITATIONS`**

报销业务已接入现有申请门户、草稿生命周期、附件服务和固定审批流程。代码实现覆盖独立报销及已批准采购/差旅来源、费用明细、精确金额校验、票据或无票说明、草稿更新、提交前校验、详情展示和终态复制。离线编译、选定回归、前端类型检查与生产构建、Mapper XML 解析均有通过记录。

本阶段约束下没有连接真实 MySQL、运行 Flyway、启动应用或浏览器 E2E；因此数据库事务/约束、完整 HTTP 交互及浏览器流程尚未做运行时验收。此外，报销预算策略目前固定为 `WARN_ONLY`，尚未实现中期设计描述的累计已批准和审批中金额统计、结构化预警及 `HARD_LIMIT` 并发控制。

## 2. 实施前现状与依据

实施时检查了原始课程任务材料、中期设计文档，以及 6A-2A 公共业务生命周期、6A-2B 附件、6A-2C 采购、6A-2D 差旅和 6A-1C-I-1H-2G 课程范围审查资料，并对照当前源码确认可复用能力：

- V1–V4 已包含 `reimbursement_details`、`expense_items`、`item_receipts`、票据号字段及费用项/无票例外/票据所属报销单的约束。课程边界限定本阶段只使用现有结构，不新增 Migration。
- `DefaultFixedWorkflowRegistry` 已注册报销固定流程，节点为申请人部门负责人和财务；工作流提交链已有审批人解析、实际审批人快照、顺序审批、自审限制和审批日志。
- 6A-2A 已有草稿版本控制、删除、撤回、详情/历史和终态复制入口。
- 6A-2B 已有附件上传、草稿绑定、票据绑定、授权下载及复制机制。
- 采购与差旅的申请数据及批准状态可由门户服务查询，用于报销来源候选和服务端所有权/状态校验。

原始课程要求所需核心语义是费用明细、服务端合计、票据或无票例外、合规报销来源选择，以及部门负责人后接财务审批。本阶段没有把中期文档的预算累计策略扩张为新的数据库或并发模型。

## 3. 实际实现

### 3.1 后端 API 与数据处理

- `POST /api/applications/reimbursement` 创建报销草稿，响应使用现有 `CreatedApplication`。
- `PUT /api/applications/{applicationId}/reimbursement?expectedDraftVersion={version}` 按申请人、草稿状态及版本更新报销内容。
- `GET /api/applications/reimbursement-sources` 返回当前用户可关联的已批准采购和差旅申请。
- 既有详情 API 返回报销说明、业务来源、预算策略、费用行、票据号、票据附件元数据及无票原因。
- 正式提交仍由公共提交入口执行，并继续使用既有幂等提交及工作流快照逻辑。

请求 DTO `CreateReimbursementRequest` 使用 `BigDecimal` 接收金额。服务端将金额精确转换为整数分，拒绝非正金额、超过两位小数和整数范围溢出，并使用精确加法重算合计，不信任客户端合计。费用类别限定为交通、住宿、餐饮、办公、其他；费用日期不能晚于当前日期。关联差旅时，费用日期必须落在已批准差旅的起止日期内。

来源只能是当前申请人拥有且已经批准的采购或差旅；来源为空表示独立报销。报销票据通过 `AttachmentService.bindReceipt` 绑定到相应费用行；请求内附件不能重复。票据例外必须提供说明且不能同时附票据；普通票据行不能携带例外说明。草稿可保存空费用列表，由正式提交校验拒绝不完整申请。

### 3.2 正式提交校验

`SubmissionDraftValidator` 对提交快照至少检查：费用行不少于三条；费用类别、日期、用途和正金额有效；合计与持久化申请金额一致；关联票据必须属于本报销且不能重复；每条费用必须有票据或有效的无票说明。验证错误由服务端拒绝，不依赖前端按钮状态。

### 3.3 生命周期、附件和审批

- 新建及更新在服务事务中写申请头、报销详情、费用行和票据关联；更新沿用申请行锁与 `expectedDraftVersion` 乐观版本检查。
- 删除与终态复制接入公共生命周期服务。
- 终态复制为新申请生成新的费用行 ID，并通过附件服务复制票据文件及元数据，再按费用序号建立新票据关联；不复用源费用行 ID 或源票据关联 ID。
- 复制报销时，`applications.source_application_id` 和 `reimbursement_details.source_application_id` 均保留原采购/差旅来源，避免把源报销单误作业务来源。
- 报销继续使用既有“部门负责人 → 财务”固定审批，不建立专属审批引擎。服务端审批权限、顺序、自审防护、流程快照和审批日志沿用公共工作流实现。

### 3.4 前端

现有新建/编辑申请页增加报销类型入口、费用行增删、金额辅助合计、来源选择、票号、票据附件与无票说明；编辑时由详情回填。申请详情页展示报销来源、预算策略、费用项目、票据和无票原因。金额合计仅用于辅助核对，后端重新计算。

## 4. 主要改动文件

以下为本阶段报销功能涉及的文件。工作区包含其他阶段既存的修改和未跟踪文件，无法仅凭当前累计 Git diff 将每个共享文件的全部变化归属到本阶段；此处按报销功能触及范围列出：

- 后端接口与模型：`code/backend/src/main/java/edu/zju/approval/application/web/ApplicationController.java`、`ApplicationPortalService.java`、`ApplicationLifecycleService.java`、`ApplicationPortalMapper.java`、`ApplicationDetails.java`、`ApplicationCreateRow.java`、`ApplicationDetailHeader.java`、`ApplicationSummary.java`、`ApplicationPortalException.java`、`CreatedApplication.java`、`ReimbursementView.java`、`ReimbursementSourceOption.java`、`CreateReimbursementRequest.java`、`ExpenseItemRow.java`、`ExpenseType.java`、`ReimbursementRequestSupport.java`、`code/backend/src/main/java/edu/zju/approval/application/draft/ReimbursementReceipt.java`。
- SQL 映射：`code/backend/src/main/resources/mapper/application/ApplicationPortalMapper.xml`。
- 提交规则：`code/backend/src/main/java/edu/zju/approval/workflow/submission/SubmissionDraftValidator.java`。
- 前端：`code/frontend/src/api/applications.ts`、`code/frontend/src/api/types.ts`、`code/frontend/src/views/NewApplicationView.vue`、`code/frontend/src/views/ApplicationDetailView.vue`。
- 测试：`code/backend/src/test/java/edu/zju/approval/application/web/ReimbursementApplicationServiceTests.java`、`ApplicationLifecycleServiceTests.java`、`code/backend/src/test/java/edu/zju/approval/workflow/submission/SubmissionDraftValidatorTests.java`、`code/backend/src/test/java/edu/zju/approval/attachment/AttachmentServiceTests.java`。

没有新增或修改 Migration/SQL schema；Mapper XML 中增加的是现有表的读写映射。

## 5. 验证记录

| 检查 | Discovered | Executed | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|---:|---:|
| 选定后端报销、采购、差旅、附件/存储、固定流程与工作流回归 | 56 | 56 | 56 | 0 | 0 | 0 |
| 后端主源码离线编译 | 254 个源文件 | 254 | 254 | 0 | 0 | 0 |
| 前端 TypeScript 检查 | 1 命令 | 1 | 1 | 0 | 0 | 0 |
| 前端生产构建 | 1 命令 | 1 | 1 | 0 | 0 | 0 |
| MyBatis Mapper XML 解析 | 11 个文件 | 11 | 11 | 0 | 0 | 0 |
| 全量 Maven `test-compile` | 编译阶段失败 | 1 | 0 | 1 | 0 | 0 |
| 真实 MySQL / Flyway / 应用运行 / 浏览器 E2E | 未执行 | 0 | 0 | 0 | 0 | 1 |

执行命令/方式记录：后端主源码编译为 `.\mvnw.cmd -o '-Dmaven.test.skip=true' compile`；全量测试编译检查为 `.\mvnw.cmd -o '-DskipTests' test-compile`；前端检查为 `npm run typecheck`、`npm run build`；Mapper XML 使用 PowerShell XML parser 逐文件解析；56 项后端选定回归由本地依赖、定向 `javac` 编译和 JUnit Platform Launcher 执行。前述离线通过项是在本阶段前序执行中记录的结果；本轮最终复核额外确认了 Migration 文件当前哈希、工作区基线和 `git diff --check`。全量 Maven `test-compile` 仍被两类既存问题阻断：测试 launcher 引用 POM 未提供的 JUnit Platform Launcher 编译依赖；`ResourceAuthorizationServiceTests` 调用不存在的 `loadAttachment(long)`。本阶段未通过升级环境或修改历史测试来绕过该问题。报销新增测试没有出现在该编译错误中；这不代表全量测试编译成功。

### Migration 完整性

本阶段没有触碰 Migration。最终检查的当前 SHA-256 如下（当前目录中的 V8、V9 文件为工作区未跟踪历史产物）：

| 文件 | SHA-256 |
|---|---|
| V1__init_schema.sql | `64AEABB2CE11ADCF953827A7C3AD4F7F04251D7CC3F6019065F9C623BDD92E93` |
| V2__align_application_approval_status.sql | `A816C16CF9DB9C9E09098E2A61E2034DBB4CA1EB6F1297E1587523EAC111A664` |
| V3__add_workflow_node_assignee_snapshots.sql | `432F697724B60EF0F323BC7E7DBE9D06ECEC4D40E089DE3E431307AA19BE4BD7` |
| V4__complete_course_application_fields.sql | `0B2573004227DD1DFB583AE74C66B6B1805EA8F4678DDCF49CD3CFB73C97F073` |
| V5__add_workflow_snapshots.sql | `B48E02AE446DAD34AAAA4F945B03FE9A6D1C5DFD0E161D79CCC4D7E73BF0C76F` |
| V6__enforce_approval_log_relationships.sql | `E55556556D05BB2984FB70616822AE4EC1B739ECB49F6381D62D92A6ECCE0791` |
| V7__protect_published_template_versions.sql | `9C9370847960CA2A79D5D693B2880C808BF9565AF91EEB5CD1CCCFC447C08FF4` |
| V8__add_identity_administration.sql | `A86B7FB5F9A2B3AF8D6624B0FD43B416C88CEACB211257093DB32CCE9D8CB2FD` |
| V9__add_organization_management.sql | `EC36E5F2F6C3EE9BB208BEDA9705EEB0DE9F3F4DFE995BA4477986F6DB057D7C` |

哈希只证明本轮检查时的文件内容；由于工作区原有修改跨越多个阶段，无法从干净提交基线推断这些 V8/V9 文件何时进入工作区。本阶段没有更改其内容，也没有执行数据库操作。

## 6. 未执行、已知限制与风险

- 未连接 MySQL、未执行 Flyway、未启动应用、未执行 HTTP 集成或浏览器 E2E；事务回滚、真实约束行为、CSRF 和完整页面交互仍待运行环境验收。
- 预算策略固定 `WARN_ONLY`。没有根据同来源采购预算汇总已批准和审批中报销，也没有累计超额提示或 `HARD_LIMIT` 阻止策略。本阶段不应宣称完成了中期设计所述的预算累计控制。
- 全量 Maven `test-compile` 受历史测试编译问题阻断；后续需要先单独处理兼容性问题，再进行完整回归。
- 由于当前工作区高度 dirty，无法从本轮开始时的干净 Git 基线提供精确的逐文件归属或与最初状态的哈希对比；报告采用当前源码检查和当前文件哈希，保留全部既有资产。

## 7. Git 与资产保护

最终检查：分支 `master`；HEAD 与 `origin/master` 均为 `16907d8805ccc8121737cc4243f0047148e26fe7`；暂存区为空。工作区包含大量既有修改、删除和未跟踪文件，本报告不将其整体归因于 6A-2E。没有执行暂存、提交、推送、重置、清理、还原或 stash 操作；没有删除、覆盖或移动既有资产。最终 `git diff --check` 对本次相关源码范围未发现空白错误。

## 8. 后续建议

报销代码路径已形成课程要求范围内的业务闭环，可以进入下一业务阶段。若要将报销阶段提升为运行时完整验收，仍应在明确隔离的数据库和浏览器环境中完成真实事务/约束测试及 E2E；预算累计和 `HARD_LIMIT` 属于中期设计增强，应先单独裁决是否纳入课程交付范围，再安排实现。
