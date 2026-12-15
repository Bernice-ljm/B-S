# 6A-2C 采购业务闭环实施报告

最终状态：`PASS_WITH_LIMITATIONS`

报告日期：2026-12-13

## 1. 课程要求与实施结论

本阶段重新核对了原始课程作业 PDF、中期设计文档、6A-2A 公共生命周期报告、6A-2B 附件报告和课程完成度盘点。课程采购要求的核心是结构化采购明细、多份报价及报价材料、服务端金额核算，以及复用统一工作流完成提交、审批、历史查询和终态复制。本阶段没有扩展为供应商门户、竞价平台、预算平台或第二套工作流。

现有 6A-2A/6A-2B 已经提供申请草稿、工作流、撤回、终态复制和公共附件服务。本阶段在这些能力上补齐采购规则和页面闭环：

- 采购草稿支持单条或多条明细保存，提交时仍要求至少两条明细。
- 服务端按数量和最小货币单位单价重算明细金额和总额，并在草稿写入响应中返回核算结果。
- 非单一来源提交时至少需要两份报价；单一来源、选中报价、非最低价说明均在提交时校验。
- 每份报价提交时必须具有 HTTP(S) 采购链接或绑定到该报价的附件。
- 采购表单支持明细和报价的新增、修改、删除、上移、下移及附件维护。
- 采购详情展示完整采购字段、报价链接、按报价分组的附件、上传者、审批进度和实际审批历史。
- 删除采购草稿时先解除报价附件关系，再删除报价行，满足 V1 外键顺序。
- 终态采购复制继续复用公共复制服务，重新创建明细和报价，并将复制附件重新映射到新报价。

由于阶段规则禁止连接 MySQL、执行 Flyway、启动应用和运行浏览器 E2E，最终结论不能记为完整 `PASS`。

## 2. 实施前现状映射

| 采购能力 | 已有实现 | 实施前缺口 | 本阶段处理 |
|---|---|---|---|
| 采购申请基本信息 | 标题、备注、事由、期望日期、预算、单一来源信息 | 详情展示不完整 | 补齐采购详情展示 |
| 采购明细 | V1 表、DTO、Mapper、事务写入和服务端金额计算 | DTO 强制草稿至少两条；页面不能删除或排序；写入响应无核算总额 | 草稿允许单条；增加删除/排序；响应返回服务端总额 |
| 报价信息 | 多报价、选中报价、非最低价理由、链接 | 草稿保存与提交规则混在一起；提交未要求报价材料 | 分离草稿与提交校验；新增报价材料规则 |
| 报价附件 | 6A-2B 上传、绑定、鉴权下载和报价 ID 关联 | 详情未按报价分组，未显示上传者 | 按报价展示附件；查询上传者姓名 |
| 草稿创建 | 已有 `POST /api/applications/procurement` | 不支持单条明细草稿 | 已支持 |
| 草稿编辑 | 已有版本检查、行锁和事务重建子项 | 页面缺少删除、排序；提交完整性过早限制保存 | 已修正 |
| 草稿删除 | 已有公共删除 | 报价附件外键可能先于报价删除形成阻断 | 先解除绑定，再删除报价 |
| 提交审批 | 已有幂等提交、快照、审批人解析、实例和首个待办 | 报价链接/附件完整性未校验 | 在现有提交校验器中补齐 |
| 审批详情 | 已有进度、任务和历史日志 | 采购字段及报价材料展示不足 | 已补齐，不重新解析历史审批人 |
| 审批历史 | 已使用持久化 `approval_logs` | 无采购专属缺口 | 保持复用 |
| 申请撤回 | 已有幂等撤回和任务终止 | 无采购专属缺口 | 回归测试保持通过 |
| 终态复制重提 | 已复制采购明细、报价和附件 | 缺少采购专属回归证据 | 增加明细、报价映射和附件独立性测试 |

## 3. 数据模型与字段来源

本阶段只使用 V1–V8 既有结构，没有新增字段或 Migration。

用户可编辑的采购字段包括标题、备注、采购事由、期望日期、预算、单一来源标记和理由、明细名称/规格/数量/单位/预计单价，以及报价供应商、报价金额、报价日期、是否选中、选择说明、采购链接和附件 ID。

以下字段不能由客户端指定：

- `applicant_id` 来自 `AuthenticatedUser.userId`；
- `department_id` 来自认证会话中的正式部门；
- 申请编号由服务端生成；
- 申请状态固定从 `DRAFT` 开始；
- 明细小计和申请总额由服务端计算；
- 报价数据库 ID 和附件关系由服务端写入；
- 工作流实例、节点、审批人快照、任务、状态和审批日志由现有工作流服务创建。

身份、部门、状态和审批人均没有新增客户端输入入口。

## 4. 明细与金额核算

`CreateProcurementRequest` 不接收客户端总金额。每条明细仍使用 `BigDecimal quantity` 和整数最小货币单位 `unitPriceMinor`。服务端执行：

1. `quantity × unitPriceMinor`；
2. 使用 `RoundingMode.UNNECESSARY` 要求结果精确到整数分；
3. 使用 `longValueExact` 拒绝非整数或越界结果；
4. 使用 `Math.addExact` 汇总，拒绝总额溢出；
5. 将服务端结果写入 `procurement_items.line_total_minor` 和 `applications.total_amount_minor`。

草稿写入响应 `CreatedApplication` 新增 `totalAmountMinor`，前端明确标为“服务端核算总额”。前端金额换算只用于请求构造和用户体验，服务端仍是最终金额依据。

草稿阶段至少保存一条明细和一份报价，但允许先保存单条明细、非单一来源的一份报价、尚未选中报价或尚未填写单一来源理由。提交阶段由 `SubmissionDraftValidator` 强制执行完整规则，避免将不完整草稿误启动为正式流程。

## 5. 报价和公共附件接入

本阶段继续使用 6A-2B 的统一上传、绑定、下载和复制服务，没有新增采购专属文件存储。

- 报价附件使用 `attachment_binds.purpose = 'QUOTE'` 和同申请内的 `quote_id`。
- 绑定仍检查草稿所有者、附件上传者、申请状态和跨申请占用。
- 正式提交后，现有附件接口的 `DRAFT` 检查继续冻结关系。
- 下载继续使用申请参与关系鉴权，不暴露物理存储键。
- 详情查询通过 `attachments.uploader_id -> users.full_name` 返回上传者姓名。
- 终态复制创建新附件元数据和新物理文件，并使用源报价 ID 到新报价 ID 的映射写入新绑定。

提交完整性规则为：每份报价至少具有一个 HTTP(S) `purchaseUrl`，或至少一个指向该报价 ID 的 `QUOTE` 附件。普通申请附件不能替代报价材料。链接 DTO 只接受 `http://` 或 `https://`。

## 6. 草稿、提交、撤回与复制

### 草稿创建和编辑

创建和更新仍处于单一事务。更新先锁定申请，验证申请人、`DRAFT` 状态、申请类型、部门和 `expectedDraftVersion`，随后更新主表、重建采购子项和附件关系。提交与编辑竞争时，二者都以申请行及版本为准，失败的一方不能覆盖正式申请。

### 草稿删除

采购草稿删除的事务顺序调整为：解除草稿附件绑定、清空选中报价外键、删除明细、删除报价、删除采购详情、按版本删除申请。该顺序避免 `attachment_binds(quote_id, application_id)` 外键阻止报价删除。未绑定上传文件继续遵循 6A-2B 的受控清理规则，本阶段没有执行清理。

### 提交和审批

提交继续使用既有 `SUBMIT_APPLICATION` 幂等范围。锁定草稿并校验版本后，读取持久化采购聚合，执行金额、明细、报价、选中报价、单一来源、非最低价理由和报价材料校验，再复用现有审批人解析、快照、实例、节点、首个待办和提交日志写入。客户端不能指定审批人。

### 撤回

采购没有另写撤回逻辑。现有撤回在同一事务中取消当前待办和未完成节点、终止实例、更新申请状态并写入 `WITHDRAW` 日志；附件关系和历史日志保留。

### 终态复制重提

只有本人终态申请可以复制。复制创建新申请 ID、明细行、报价行、选中报价映射和独立附件；不复制源工作流实例、任务、审批日志或审批人快照。新草稿再次提交时重新校验采购内容并重新解析审批人。

## 7. 详情、进度和历史

采购详情页现在显示：

- 申请人、申请部门、状态、服务端总额、提交时间和流程状态；
- 采购事由、期望日期、预算、单一来源标记及理由；
- 明细名称、规格、数量、单位、预计单价和服务端小计；
- 报价供应商、金额、日期、采用状态、选择说明、采购链接；
- 按报价分组的附件名称、MIME、大小、上传者、上传时间和受保护下载入口；
- 当前持久化节点/实际审批人、已完成操作、意见、结果和时间。

页面继续读取实例启动时持久化的审批人快照和真实 `approval_logs`，没有用当前部门负责人覆盖历史，也没有从当前快照反推历史操作。

## 8. 前端操作链路

采购表单支持新增、编辑、删除、上移和下移明细及报价；单条明细/报价保留最小表单行。报价可关联公共附件或填写采购链接。保存草稿后页面保留在编辑状态，显示后端响应中的核算总额和新版本；保存并提交成功后进入详情页。

草稿的编辑、删除、提交按钮，审批人的待办处理，申请人的撤回和终态复制仍使用公共页面和 API。页面按钮隐藏仅用于用户体验，后端申请人、状态、版本、参与关系和任务归属检查仍是权限边界。

## 9. 测试与实际结果

| 检查 | Discovered | Executed | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|---:|---:|
| 定向非数据库 JUnit | 24 | 24 | 24 | 0 | 0 | 0 |
| 后端主源码离线编译 | 242 个源码 / 1 组 | 1 | 1 | 0 | 0 | 0 |
| 前端 TypeScript 检查 | 1 | 1 | 1 | 0 | 0 | 0 |
| 前端生产构建 | 1 | 1 | 1 | 0 | 0 | 0 |
| 变更相关 MyBatis XML 解析 | 2 | 2 | 2 | 0 | 0 | 0 |
| Maven 全量 testCompile 尝试 | 1 | 1 | 0 | 0 | 1 | 0 |
| 真实 MySQL/Flyway | 0 | 0 | 0 | 0 | 0 | 0 |
| 浏览器 E2E | 0 | 0 | 0 | 0 | 0 | 0 |

定向 JUnit 实际覆盖：服务端金额精确计算、非整数分和溢出拒绝、至少两条明细提交规则、总额一致性、单一来源理由、非最低价理由、报价链接/附件证据、单条明细草稿保存、所有者和状态限制、版本更新、提交幂等回归、撤回、采购子项复制、选中报价 ID 重映射、报价附件独立物理复制、附件所有权、跨申请抢占和下载鉴权。

执行命令均使用本机已有 JDK 21、已缓存的 Maven Wrapper 3.9.11 和本地依赖，使用 `-o` 离线模式，没有下载依赖。后端主源码通过 `mvnw.cmd -o -Dmaven.test.skip=true compile` 编译 242 个文件。由于项目现有全量 testCompile 同时编译全部历史测试，首次定向 Maven 测试尝试被两类既有问题阻断：

1. `AttachmentTestLauncher` 直接引用 JUnit Platform Launcher，但 POM 测试依赖未提供该 API；
2. `ResourceAuthorizationServiceTests` 仍调用已从当前 `ApplicationAccessContextLoader` 移除的 `loadAttachment(long)`。

该命令报告 7 个编译错误，尚未进入测试执行。本阶段没有为通过采购测试而修改这两个无关历史问题。随后使用相同本地依赖对五个相关测试类定向 `javac` 编译，并用已有 JUnit Platform Launcher 执行 24/24 通过。这是非数据库单元测试证据，不等同于 Maven 全量测试或真实 MySQL 验收。

## 10. 未执行验证与限制

- `NOT_EXECUTED`：真实 MySQL、V1–V8 空库、Flyway、MyBatis SQL 和外键行为。
- `NOT_EXECUTED`：应用启动、HTTP 集成测试和浏览器 E2E。
- `NOT_EXECUTED`：Docker、WSL、Compose 和任何数据库写操作。
- `NOT_EXECUTED`：真实并发下的编辑/提交竞争和数据库事务回滚。
- 全量 Maven testCompile 仍有上述历史测试源码兼容问题；这不影响主源码编译和本阶段 24 个定向测试，但需要后续独立修复后才能取得全量 Maven 测试证据。
- 报价 URL 只校验协议和基本非空格式，不主动访问外部站点；附件内容继续采用 6A-2B 的类型、大小和哈希规则，不扩展病毒扫描或 OCR。
- 工作区包含大量前序阶段修改和未跟踪资产，因此本报告只陈述本阶段实际触碰文件，不将整个工作区差异归因于 6A-2C。

## 11. 本阶段修改文件

生产后端：

- `code/backend/src/main/java/edu/zju/approval/application/web/CreateProcurementRequest.java`
- `code/backend/src/main/java/edu/zju/approval/application/web/CreatedApplication.java`
- `code/backend/src/main/java/edu/zju/approval/application/web/ApplicationPortalService.java`
- `code/backend/src/main/java/edu/zju/approval/application/web/ApplicationLifecycleService.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/submission/SubmissionDraftValidator.java`
- `code/backend/src/main/java/edu/zju/approval/attachment/AttachmentView.java`
- `code/backend/src/main/java/edu/zju/approval/attachment/AttachmentService.java`
- `code/backend/src/main/resources/mapper/attachment/AttachmentMapper.xml`

后端测试：

- `code/backend/src/test/java/edu/zju/approval/workflow/submission/SubmissionDraftValidatorTests.java`
- `code/backend/src/test/java/edu/zju/approval/workflow/submission/WorkflowSubmissionIntegrationTests.java`
- `code/backend/src/test/java/edu/zju/approval/workflow/submission/WorkflowSubmissionResilienceIntegrationTests.java`
- `code/backend/src/test/java/edu/zju/approval/application/web/ApplicationPortalEndToEndIntegrationTests.java`
- `code/backend/src/test/java/edu/zju/approval/application/web/ApplicationLifecycleServiceTests.java`
- `code/backend/src/test/java/edu/zju/approval/application/web/ProcurementApplicationServiceTests.java`（新增）
- `code/backend/src/test/java/edu/zju/approval/attachment/AttachmentServiceTests.java`

前端：

- `code/frontend/src/api/types.ts`
- `code/frontend/src/api/applications.ts`
- `code/frontend/src/views/NewApplicationView.vue`
- `code/frontend/src/views/ApplicationDetailView.vue`

报告：

- `docs/6A-2C-procurement-business-implementation.md`（新增）

构建产生的 `target/`、`dist/` 和定向测试临时文件位于现有忽略目录，不是交付源码，也未暂存。

## 12. Migration 哈希保护

实施后重新计算的 SHA-256：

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

全部与实施前冻结值一致。V9 仍为 `BLOCKED`，默认课程构建继续排除 V9；本阶段没有修改 V1–V9、没有创建 V10、没有执行任何 Migration。

## 13. Git 和资产保护

- 分支：`master`。
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- `origin/master`：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- ahead/behind：`0/0`。
- 暂存区：空。
- 实施前工作区已有 218 个修改、删除或未跟踪条目；这些前序资产均保留。
- 没有执行 `git add`、commit、push、reset、checkout、restore、clean 或 stash。
- 没有覆盖或清理用户文档、既有删除项、数据库资产或容器资源。
- 没有启动或停止 MySQL、Docker、WSL、Compose，也没有连接数据库或执行 SQL。

## 14. 后续建议

在独立授权的隔离环境中先修复两个历史 testCompile 问题，再运行 Maven 全量测试、V1–V8 空库、采购真实 MySQL 集成和浏览器 E2E。获得真实数据库事务、外键、工作流和页面证据后，才可将本阶段从 `PASS_WITH_LIMITATIONS` 提升为完整 `PASS`。本阶段完成后应按课程路线进入 6A-2D 差旅业务，不继续扩展 V9 或附件平台。
