# 6A-2B 企业审批系统公共附件管理能力实施报告

**最终状态：`PASS_WITH_LIMITATIONS`**

本阶段在 V1–V8 既有表结构上实现了本地附件上传、草稿绑定/解绑、报销票据绑定、受保护下载、详情元数据、受控清理和终态复制。前端已把可复用附件组件接入采购申请、采购报价和自定义附件字段。17/17 个无数据库单元/回归测试、前端 TypeScript 检查和生产构建通过。由于阶段禁止数据库、应用启动和 E2E，MyBatis SQL、真实事务/外键/并发及浏览器链路没有运行证据，因此不能判定完整 `PASS`。

## 1. 课程要求与实现映射

实际读取的原始课程任务书要求附件支持 JPEG、PNG、PDF，单文件不超过 10 MB，并要求报价、票据或申请材料能够与业务申请关联，预览/下载受服务端权限保护。本阶段按该边界实现：

- 服务端同时校验扩展名、声明 MIME 和文件签名/结束结构；空文件、超限文件、伪造类型和路径型文件名失败关闭。
- 物理文件名由服务端 UUID 生成，存储根目录默认位于用户目录下的 `.enterprise-approval/attachments`，不写入源码目录，也不作为静态资源公开。
- 采购申请、采购报价、自定义附件字段、差旅通用材料和报销票据复用 V1/V4 的关系表。
- 附件下载重新执行申请业务授权；`SYSTEM_ADMIN` 不获得无条件附件旁路。

## 2. 既有结构和代码审查

实施前数据库已有：

- `attachments`：上传者、服务端存储键、原始名、MIME、字节数、SHA-256 和创建时间。
- `attachment_binds`：申请级、报价级和其他材料关系。
- `item_receipts`：费用项、报销申请和票据附件关系。
- `application_field_attachments`：自定义模板附件字段关系，并通过 V4 外键要求对应 `attachment_binds` 和字段值存在。

现有代码能够读取这些关系并参与草稿校验，但没有上传、物理存储、下载、绑定控制器或清理实现。原附件授权查询只覆盖 `attachment_binds`，未覆盖 `item_receipts`；终态复制只复制业务字段，不复制附件。现有结构没有独立附件状态字段，因此本阶段采用最小模型：没有被上述任何关系引用的附件为“临时附件”，存在关系的附件为“已绑定附件”。没有新增状态系统或 Migration。

## 3. 上传与存储实现

新增统一上传 `POST /api/attachments`，请求为 `multipart/form-data` 的 `file` 字段，成功返回 201 和安全展示元数据，不返回存储键或物理路径。

`LocalAttachmentStorage` 的规则：

- 只接收 `.jpg`/`.jpeg`、`.png`、`.pdf`；大小上限 10 MiB。
- PDF 要求 `%PDF-` 头和末尾区域的 `%%EOF`；JPEG 要求 SOI/EOI；PNG 要求签名和 IEND 结尾。
- 原始名含 `/`、`\` 或非法路径语义时拒绝；存储键固定为 UUID 加受控扩展名。
- 先写同目录临时文件，再原子移动；文件名随机，不覆盖同名上传。
- 文件写入后元数据插入失败会删除本次文件；事务后来回滚时通过事务同步补偿删除文件。
- 下载会重新验证文件字节数和 SHA-256，元数据与物理内容不一致时返回受控 503。

Spring multipart 上限同步改为 10 MB/11 MB；超限统一为 413。存储路径可由 `ATTACHMENT_STORAGE_PATH` 配置。

## 4. 绑定、解绑和授权

新增 API：

| 方法与路径 | 用途 | 关键权限/规则 |
|---|---|---|
| `POST /api/attachments` | 上传临时附件 | 已认证用户；CSRF；10 MB/类型/内容校验 |
| `GET /api/attachments/{id}/content` | 下载 | 已认证；上传者可访问未绑定文件；已绑定文件按申请权限 |
| `POST /api/applications/{id}/attachments` | 申请、报价或自定义字段绑定 | 当前申请人拥有的 DRAFT；附件属于当前用户；报价/字段属于该申请 |
| `DELETE /api/applications/{id}/attachments/{attachmentId}` | 草稿通用附件解绑 | 当前申请人拥有的 DRAFT |
| `POST /api/applications/{id}/receipts` | 费用项票据绑定 | 本人报销 DRAFT；费用项属于该申请；附件属于本人 |
| `DELETE /api/applications/{id}/receipts/{attachmentId}` | 票据解绑 | 当前申请人拥有的 DRAFT |
| `POST /api/admin/attachments/cleanup` | 受控清理 | `SYSTEM_ADMIN`；CSRF；固定根目录和批量上限 |

绑定服务先锁申请，再验证申请人和 `DRAFT` 状态，然后锁附件并检查上传者和已有引用。数据库主键/唯一键是并发重复绑定的最终屏障；重复绑定到相同关系按幂等成功处理，试图抢占其他申请或把同一附件换到不同关系返回冲突。正式申请、审批中和终态申请不能解绑或替换附件。

下载授权与申请详情保持一致：申请人、当前审批人和工作流历史参与者可按现有申请查看语义下载；猜测附件 ID 对无权限用户返回非枚举式 404。管理员角色本身不授予业务附件访问权。授权所属申请查询同时覆盖 `attachment_binds` 和 `item_receipts`。

## 5. 详情元数据和前端

`GET /api/applications/{id}` 增加 `attachments`，仅返回附件 ID、原始名、MIME、字节数、创建时间、用途、报价 ID 和模板字段 ID，不返回存储键或服务器路径。采购报价 DTO 增加报价 ID，用于把报价附件精确回填到对应报价。

新增 `AttachmentPicker.vue`：

- 选择 JPEG/PNG/PDF、显示 10 MB 提示、上传状态和失败提示。
- 通过带 Session 的真实 API 上传和 Blob 下载，不使用公开静态 URL。
- 草稿可移除，详情页只提供受保护下载。
- 已接入采购申请级附件、每个供应商报价附件和自定义模板 `ATTACHMENT` 字段。

报销完整前端表单尚不存在，因此本阶段只提供报销票据后端接入点，没有虚构报销页面。

## 6. 文件与数据库一致性

- 上传：物理文件先落临时文件并原子移动；元数据失败或事务回滚时精确删除本次生成键。
- 绑定：元数据和关系写入同一数据库事务；关系失败不会修改正式申请。
- 解绑/草稿删除：只删除关系，附件转为未绑定临时状态，避免事务回滚与本地文件删除之间不可恢复的不一致。
- 下载：文件缺失、字节数或 SHA-256 不一致时失败关闭，不伪装成可下载。
- 复制：先验证源文件完整性，复制到新 UUID 物理文件，创建新 `attachments` 行和新目标关系；失败/回滚清理本轮新文件。
- 清理：数据库删除在事务内完成，物理文件在提交后删除；若提交后删除失败，之后的孤儿文件扫描可重新定位。回滚前不会提前删除仍可能恢复的文件。

数据库事务不能天然回滚本地文件。本实现使用上述补偿和可重试清理，不声称两者具备分布式原子性。

## 7. 清理机制

没有引入调度框架。管理员显式调用清理 API 后：

1. 以数据库当前时间为基准，仅选择创建超过 7 天、且不被 `attachment_binds`、`item_receipts`、`application_field_attachments` 引用的附件。
2. 每批最多 100（可配置，代码硬限制不超过 500），逐条锁定并再次以 `NOT EXISTS` 条件删除。
3. 事务提交后精确删除对应 UUID 文件。
4. 扫描根目录第一层中符合服务端 UUID 命名且超过 7 天、数据库中没有存储键的孤儿文件；不递归、不接受外部路径、不删除未知命名文件。

本阶段没有对任何真实用户目录执行清理。

## 8. 复制重提附件规则

6A-2A 的终态复制现已覆盖全部既有关系：

- 普通申请/差旅材料：复制物理字节，创建新附件元数据和目标 `attachment_binds`。
- 采购报价：按源、目标报价顺序建立源报价 ID 到新报价 ID 的映射，再建立新报价附件关系。
- 报销票据：按费用项 `sequence_no` 定位新费用项，建立新的 `item_receipts`。
- 自定义附件字段：复用同一冻结模板字段 ID，创建新附件、通用绑定和字段附件关系。

源申请、源文件和源关系保持不变；新旧申请不共享附件 ID 或物理文件。新申请仍不复制工作流实例、任务、审批日志或快照。

## 9. 测试与静态验证

| 检查 | Discovered | Executed | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|---:|---:|
| 附件存储单元测试 | 7 | 7 | 7 | 0 | 0 | 0 |
| 附件服务授权/绑定单元测试 | 5 | 5 | 5 | 0 | 0 | 0 |
| 6A-2A 生命周期回归单元测试 | 5 | 5 | 5 | 0 | 0 | 0 |
| 前端 TypeScript 检查 | 1 | 1 | 1 | 0 | 0 | 0 |
| 前端生产构建 | 1 | 1 | 1 | 0 | 0 | 0 |
| 后端主源码纯 `javac` 编译 | 1 组 | 1 | 1 | 0 | 0 | 0 |
| 变更相关 MyBatis XML 解析 | 4 | 4 | 4 | 0 | 0 | 0 |

附件测试实际覆盖：合法 PDF/JPEG/PNG 字节落盘、空文件、超限、扩展名/MIME/内容不匹配、路径穿越、同名不覆盖、复制物理隔离、本人绑定、他人附件拒绝、正式申请解绑拒绝、跨申请抢占拒绝、无权下载非枚举失败。生命周期回归覆盖原有草稿权限、撤回和终态复制行为。

后端因环境没有 `mvn` 和 `mvnw.cmd`，使用本机 JDK 21、已有本地 Maven 缓存依赖和 JUnit Platform Launcher 完成主源码纯编译及选定测试；未下载或安装依赖。编译排除了与本阶段无关、需要额外 Flyway 编译类路径的既有 `CourseworkFlywayBoundaryConfiguration.java`，因此这不是 Maven 全量构建证据。

## 10. 未执行验证

- Maven 全量 `test`/`package`：`NOT_EXECUTED`，Maven/Wrapper 不可用。
- 真实 MySQL、Flyway、V1–V8 空库、MyBatis SQL、外键和并发测试：`NOT_EXECUTED`，阶段禁止数据库操作。
- 应用启动、HTTP 集成测试和浏览器 E2E：`NOT_EXECUTED`。
- Docker、WSL、Compose：`NOT_EXECUTED`。
- 真实附件目录批量清理：`NOT_EXECUTED`。

以上项目没有记为通过或跳过测试。

## 11. 现存限制

1. MyBatis SQL、真实事务回滚、外键关系和并发唯一约束仅通过代码/XML审查，必须在获准的隔离 MySQL 环境补充验收。
2. 文件签名校验满足课程范围，但不是病毒扫描、PDF 深层解析或图片解码沙箱；本阶段按要求没有引入此类平台。
3. 清理是受控管理员操作，不是自动定时任务；这避免为课程项目引入调度系统，但需要运维显式执行。
4. 报销没有完整前端表单，票据 API 和复制能力已经建立，UI 留给报销业务阶段。
5. 没有执行浏览器下载、Content-Disposition 中文文件名和大文件网络中断的端到端验证。

## 12. 修改文件清单

新增后端附件包：

- `AttachmentBindingRequest.java`、`ReceiptBindingRequest.java`、`AttachmentController.java`、`AdminAttachmentController.java`
- `AttachmentService.java`、`LocalAttachmentStorage.java`、`AttachmentConfiguration.java`
- `AttachmentMapper.java`、`AttachmentRecord.java`、`AttachmentRow.java`、`AttachmentView.java`
- `AttachmentDraftTarget.java`、`AttachmentCopySource.java`、`AttachmentException.java`
- `mapper/attachment/AttachmentMapper.xml`

新增测试：

- `LocalAttachmentStorageTests.java`
- `AttachmentServiceTests.java`
- `AttachmentTestLauncher.java`

修改后端：

- `ApplicationDetails.java`、`ApplicationPortalService.java`、`CreateCustomApplicationRequest.java`
- `CreateProcurementRequest.java`、`ProcurementView.java`、`ApplicationLifecycleService.java`
- `ApplicationAccessContextLoader.java`、`ApplicationAccessMapper.java`、`ResourceAuthorizationService.java`
- `SecurityConfig.java`、`GlobalExceptionHandler.java`、`application.yml`
- `ApplicationPortalMapper.xml`、`ApplicationAccessMapper.xml`

修改/新增前端：

- `api/applications.ts`、`api/types.ts`
- `views/NewApplicationView.vue`、`views/ApplicationDetailView.vue`
- `components/AttachmentPicker.vue`

新增本报告。没有修改 Docker、POM、测试配置或 Migration。

## 13. Migration 哈希保护

本阶段重新计算并与冻结材料核对；V1–V9 未修改：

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

V9 仍保持 `BLOCKED`，本阶段没有执行任何 Migration。

## 14. Git 与资产保护

实施前及完成时分支均为 `master`，HEAD 和 `origin/master` 均为 `16907d8805ccc8121737cc4243f0047148e26fe7`，ahead/behind 为 0/0，暂存区为空。实施前工作区已有 206 条状态（50 修改、2 删除、154 未跟踪）；本阶段在其上增量合并，没有恢复、覆盖或清理既有资产。

未执行 Git add、commit、push、reset、checkout、restore、clean 或 stash；未启动应用、数据库、Docker 或 WSL；未连接 MySQL、执行 SQL/Flyway 或操作用户容器/卷。

## 15. 最终结论

`PASS_WITH_LIMITATIONS`：课程范围内的公共附件上传、业务绑定、保护下载、详情展示、清理和复制重提已完成，且无数据库测试、前端构建与选定生命周期回归均通过。由于真实 MySQL、HTTP/E2E 和 Maven 全量测试按阶段约束未执行，数据库关系、事务竞争和完整浏览器链路仍需后续获准环境验收。

下一阶段应回到 `6A-2C` 采购业务闭环，不继续扩张附件平台。
