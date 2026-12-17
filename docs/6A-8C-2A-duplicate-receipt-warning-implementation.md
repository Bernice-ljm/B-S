# 6A-8C-2A：跨申请重复票据非阻断预警最小实现

## 1. 结论

本阶段按 `docs/6A-8C-2-duplicate-receipt-warning-design-review.md` 的无表方案完成第一版实时候选预警。实现复用 `item_receipts.receipt_no`、票据附件的 `attachments.sha256`、申请状态和现有申请详情权限，不新增接口、数据库表、字段、索引、Migration 或依赖。

预警只提供候选依据，不阻断保存、提交或审批。真实 MySQL、真实 HTTP Session/CSRF、真实 Chrome/Playwright 和关联回归均取得通过证据。由于票据号码没有索引、预警不保存人工处置和审计信息、不同扫描文件只能依赖手工票号命中，本阶段最终状态为：

`PASS_WITH_LIMITATIONS`

## 2. 实施前核对

### 2.1 Git 与工作区

- 分支：`master`。
- HEAD：`749d798b5485598f7a651b9e08f7dea666e1cc1c`，与 `origin/master` 一致。
- 开始和结束时暂存区均为空；未执行 Git add、commit、push、clean、reset、restore 或 stash。
- 工作区开始前已有多项 tracked 修改、删除和 untracked 文件，包括延期的 `V9__add_organization_management.sql`、部门统计、通知轮询、阶段报告和设计资产。本阶段保留这些资产，没有覆盖或清理。

### 2.2 代码事实

实施前重新核对得到以下结论：

1. `item_receipts.receipt_no` 是真实持久化的可选字段；现有写入规则只做 `trim`，没有票据类型、发票代码、销售方、票据日期或票据金额等独立身份字段。
2. `attachments.sha256` 保存上传文件字节的 SHA-256；`item_receipts.attachment_id` 能把票据附件关联到费用明细和报销申请。
3. 普通申请附件、采购报价附件和自定义字段附件不进入 `item_receipts`，不能仅凭相同哈希成为票据候选。
4. 申请详情由 `ApplicationPortalService.details()` 先调用 `ApplicationPortalMapper.isParticipant()`，现有参与者权限通过后才组装报销详情。
5. 现有状态包含 `DRAFT`、`IN_APPROVAL`、`APPROVED`、`REJECTED`、`WITHDRAWN`；冻结设计要求候选只取 `IN_APPROVAL` 和 `APPROVED`。
6. 现有提交、审批、CSRF、幂等、通知和附件绑定链路无需改变。现有数据足以实现有限候选检查，没有触发数据库结构门禁。

## 3. 实际实现范围

### 3.1 修改文件

生产实现新增：

- `code/backend/src/main/java/edu/zju/approval/application/warning/DuplicateReceiptMatchReason.java`
- `code/backend/src/main/java/edu/zju/approval/application/warning/DuplicateReceiptCandidateRow.java`
- `code/backend/src/main/java/edu/zju/approval/application/warning/DuplicateReceiptWarningMapper.java`
- `code/backend/src/main/java/edu/zju/approval/application/warning/DuplicateReceiptCheckView.java`
- `code/backend/src/main/java/edu/zju/approval/application/warning/DuplicateReceiptWarningService.java`
- `code/backend/src/main/resources/mapper/application/DuplicateReceiptWarningMapper.xml`

生产实现修改：

- `code/backend/src/main/java/edu/zju/approval/application/web/ApplicationPortalService.java`
- `code/backend/src/main/java/edu/zju/approval/application/web/ReimbursementView.java`
- `code/frontend/src/api/types.ts`
- `code/frontend/src/views/ApplicationDetailView.vue`

测试新增：

- `code/backend/src/test/java/edu/zju/approval/application/warning/DuplicateReceiptWarningServiceTests.java`
- `code/backend/src/test/java/edu/zju/approval/application/warning/DuplicateReceiptWarningMySqlIntegrationTests.java`
- `code/backend/src/test/java/edu/zju/approval/application/warning/DuplicateReceiptWarningHttpIntegrationTests.java`
- `code/frontend/e2e/duplicate-receipt-warning-acceptance.spec.ts`

### 3.2 调用链

```text
GET /api/applications/{id}
  -> ApplicationPortalService.details()
  -> 现有 isParticipant(applicationId, currentUserId) 鉴权
  -> 加载当前报销的 item_receipts 与票据附件元数据
  -> DuplicateReceiptWarningService.check()
       -> 按 receipt_no 查询其他候选报销
       -> 按票据附件 sha256 查询其他候选报销
       -> 按“当前票据附件 + 候选申请”聚合原因
       -> 删除候选申请 ID 等敏感定位信息
  -> ReimbursementView.duplicateReceiptCheck
  -> ApplicationDetailView 非阻断 Alert
```

没有新增可按申请 ID、附件 ID或部门 ID枚举候选的接口。客户端附加 `departmentId`、`receiptNo` 或 `candidateApplicationId` 查询参数不会进入检查条件。

## 4. 匹配规则

### 4.1 共同范围

- 只查询其他报销申请，显式排除当前报销 ID。
- 候选状态只允许 `IN_APPROVAL`、`APPROVED`。
- `DRAFT`、`REJECTED`、`WITHDRAWN` 及其他状态不会成为候选。
- 当前报销可以处于草稿或审批中；检查是详情读取时的实时计算，不改变当前状态。
- 两条查询分别限制最多读取 1001 行。任一结果达到该上限时，不返回截断后可能误导的候选，而是返回检测不可用。

### 4.2 票据号码

- 原因枚举：`RECEIPT_NO_MATCH`。
- 只复用现有 `trim` 语义；null、空串和纯空白不参与匹配。
- SQL 使用二进制精确比较，保留大小写、分隔符和前导零的差异。
- 没有 OCR、NFKC、票据类型规则或字符删除；因此不会把格式近似号码包装成确定匹配。

### 4.3 文件 SHA-256

- 原因枚举：`FILE_HASH_MATCH`。
- 查询从 `attachments` 连接 `item_receipts`，只有已绑定为费用票据的附件参与检查。
- 相同 SHA-256 仅表示上传文件字节相同；页面没有把它表述为同一张发票。
- 普通证明材料即使哈希相同，也不会成为候选。

### 4.4 聚合与失败语义

- 同一候选同时命中票据号和哈希时，保留两个匹配依据。
- 同一候选因关联行重复出现时，按候选申请去重。
- 不计算或返回欺诈分数。
- 数据访问异常或结果超过边界时返回 `available=false` 和空 warnings；前端显示“检测暂不可用，本次结果不能视为未发现匹配票据”，没有伪造“无重复”结论。

## 5. 权限和隐私边界

详情接口沿用现有参与者权限，预警计算位于该鉴权之后。响应只包含当前票据附件 ID、候选数量、候选状态、提交时间和匹配依据。

候选摘要不返回：

- 候选 application ID 或 applicationNo；
- 候选 attachment ID 或下载地址；
- 申请标题、申请人姓名或用户 ID；
- 部门 ID 或部门名称；
- 完整申请内容、费用明细或附件元数据。

当前附件 ID 用于把警告对应到调用者已经有权查看的当前报销票据，并不提供候选资源定位能力。附件下载仍独立经过原有后端鉴权。

跨用户和跨部门可以产生脱敏候选，因为增强项要发现跨申请复用；它不会因此授予另一申请的详情或附件访问权限。真实 HTTP 和 Chrome 用例都验证了无关用户访问当前申请仍被拒绝。

## 6. 前端展示

报销详情页增加两种状态：

1. 检测不可用：红色 Alert 明确提示结果不可当作“未发现匹配”。
2. 检测到候选：黄色 Alert 显示当前票据文件名、`票据号码相同`、`上传文件字节相同（SHA-256）` 和候选申请数量。

页面文案明确说明“仅为非阻断候选，不代表已经确认重复报销或欺诈，需要由有权限的财务人员进一步核实”。没有候选时不显示警告。申请人、部门审批人和财务审批人看到的都是同一份脱敏摘要；财务审批按钮及原有审批事务未被修改。

## 7. 测试与实际结果

### 7.1 DB-independent 单元与关联回归

命令：

```text
mvnw.cmd -Dtest=DuplicateReceiptWarningServiceTests,ReimbursementApplicationServiceTests,AttachmentServiceTests test
```

结果：17/17 通过，其中本功能单元测试 4/4，报销服务回归 5/5，附件服务回归 8/8。

本功能单元测试覆盖原因合并、共享身份映射、候选去重、trim-only、空票号、查询失败和 1001 行边界。该层没有被描述为真实数据库或 HTTP 证据。

### 7.2 真实 MySQL 8.4.13

固定隔离门禁目标：`127.0.0.1:14327/bs_6a1b_test`，完整容器 ID 与 server UUID 经门禁核对。Flyway 验证 8 个 Migration，schema 当前版本为 8。

结果：

- `DuplicateReceiptWarningMySqlIntegrationTests`：2/2 通过。
- `AttachmentBindingMySqlIntegrationTests`：3/3 通过。
- `ApplicationPortalEndToEndIntegrationTests`：1/1 通过；该类使用 MockMvc 和真实 MySQL，未描述为真实网络 HTTP。

覆盖当前申请不匹配自身、`IN_APPROVAL` 和 `APPROVED`、两种原因同时命中、排除状态、跨用户/跨部门脱敏、普通附件排除、无票说明、大小写与分隔符差异、附件绑定幂等/并发以及既有申请门户流程。

第一次重新组合执行时，WSL 空闲退出导致 14327 转发消失，连接被拒绝；保持本轮 WSL 前台会话后，本功能和附件测试通过。申请门户类随后因测试进程未提供 `app.storage.attachment-root` 在上下文加载阶段失败；仅为重跑进程设置独立的 `APP_STORAGE_ATTACHMENT_ROOT=target/6a8c2a-portal-attachments` 后 1/1 通过。两次均不是业务断言失败，没有修改生产配置或测试预期。

本功能 MySQL 测试首次开发执行还曾因缺少测试附件根目录失败；补充测试专用临时目录后通过。该改动属于测试夹具完善，不是生产逻辑修复。

### 7.3 真实 HTTP Session、CSRF 与权限

`DuplicateReceiptWarningHttpIntegrationTests` 使用 `@SpringBootTest(RANDOM_PORT)`、真实 Tomcat、Java `HttpClient`、真实 Session Cookie 和真实 MySQL，结果 1/1 通过；最后一次 Tomcat 随机端口为 10723。

验证内容：

- 未登录详情请求被拒绝；
- 申请人详情返回 `RECEIPT_NO_MATCH` 和 `FILE_HASH_MATCH`；
- 响应不包含候选申请 ID、附件 ID、人员、部门或下载地址；
- 伪造部门、票号和候选 ID 查询参数不改变结果；
- 无关用户访问详情返回 403；
- 缺 CSRF 的提交返回 403，申请仍为 `DRAFT`。

### 7.4 真实 Chrome / Playwright

使用全新隔离 Compose project `bs6a8c2a-9bc39688e1`、随机 loopback 前端端口 41375、内部 MySQL 网络、MySQL tmpfs 和独立附件卷。栈中 migrator、后端和前端健康后，以真实 Chrome 执行：

```text
playwright test duplicate-receipt-warning-acceptance.spec.ts
```

结果：1/1 通过，耗时 8.9 秒（Playwright 总耗时 11.3 秒）。

浏览器用例完成：

1. `employee.marketing` 创建并提交跨部门候选报销；
2. `employee.rd` 上传相同字节的 PNG、填写相同票号并提交当前报销；
3. 捕获真实详情网络响应，确认两个原因、候选状态和脱敏字段；
4. 页面显示非阻断警告和限定文案；
5. 候选申请人直接读取当前报销得到 403，页面不能显示警告；
6. `manager.rd` 在看到警告后完成部门审批；
7. `finance.approver` 在看到警告后完成财务审批；
8. 当前报销最终成为 `APPROVED`，证明预警没有阻断审批事务。

测试结束后只删除本轮 Compose project。创建前后既有容器、网络和卷清单分别核对为 `UNCHANGED=YES`。

### 7.5 构建

- 前端 `npm run build` 通过，包含 `vue-tsc -b` 和 Vite 生产构建。
- 后端镜像构建执行 Maven `clean package -DskipTests` 成功，编译 283 个生产源文件和 74 个测试源文件。
- 新增 MyBatis XML 已进入后端构建并由真实 MySQL 测试执行。

## 8. SQL 与性能风险

两条查询均为一次批量 `IN` 查询，没有逐票据 N+1。服务最多接受 1001 个候选行，超过后返回检测不可用。

真实 MySQL `EXPLAIN` 结果：

| 查询 | 访问路径 | 当前估算 | 额外操作 | 结论 |
|---|---|---:|---|---|
| 票据号 | `item_receipts` 通过现有 `uk_receipt_reimbursement_attachment` 做 range，随后 `applications` 主键 `eq_ref` | 当前库示例 2 行 | `Using temporary; Using filesort` | `receipt_no` 本身没有索引；数据增长后可能扫描大部分票据关系 |
| SHA-256 | `attachments.idx_attachment_sha256` 为 ref，随后票据外键索引和 application 主键 | 当前库示例各 1 行 | 排序使用临时表/filesort | 哈希筛选能使用现有索引 |

首版没有修改 V1–V8 或新增索引。课程数据规模下该限制可接受，但不能据此宣称适合大规模历史报销库。后续若数据量增长，应在新的、经批准的 Migration 中评估 `item_receipts.receipt_no` 索引及分页/受控窗口；本阶段没有创建 V10。

## 9. Flyway 与版本边界

- V1–V8 源文件 SHA-256 与冻结清单逐一一致。
- Maven 默认打包目录仅包含 V1–V8，`PACKAGED_V9=False`。
- 真实 MySQL 日志显示 `Successfully validated 8 migrations`、schema version 8、无需执行新 Migration。
- 未创建或执行 V10。
- 工作区中原有未跟踪 V9 继续延期；本阶段没有修改、启用、打包或执行 V9。
- 本阶段的隔离 Compose 证明当前镜像可从 V1–V8 启动，但报告不把它扩大描述为最终交付的全新部署复现结论。

## 10. 未实现能力与已知限制

无表方案明确不包含：

- 不同扫描、旋转、压缩或格式转换后，在没有相同手工票号时识别同一票据；
- OCR、票据类型、发票代码、销售方、票据日期和票据金额组合识别；
- 欺诈判断、风险评分或自动拒绝；
- 预警记录、稳定预警 ID、财务处置状态、误报原因和处置审计；
- 预警通知或批量历史扫描；
- 针对票据号的数据库索引和大数据量性能验收。

实时结果会随候选申请状态和当前数据变化；两个请求之间不保证候选顺序或稳定标识。SHA-256 相同只代表文件字节相同，票据号相同也只构成候选依据。

## 11. 工作区保护结果

- HEAD 和 `origin/master` 均保持 `749d798b5485598f7a651b9e08f7dea666e1cc1c`。
- 暂存区为空；未提交或推送。
- 没有修改 V1–V8、V9、Docker Compose、部署配置或与本功能无关的既有资产。
- 隔离 Chrome 环境已清理；既有容器、网络和卷未变化。
- 为申请门户回归创建的附件目录位于后端 `target/` 下，属于构建产物；没有删除或覆盖工作区用户文件。

## 12. 最终状态

`PASS_WITH_LIMITATIONS`

核心能力、权限隔离、两类匹配、失败语义、非阻断审批、真实 MySQL、真实 HTTP 和真实 Chrome 均有证据。限制集中在无表方案本身的不可审计性、票据号无索引及缺少 OCR/不同扫描识别，不构成第一版课程 Bonus 演示的阻断。
