# 6A-2F 企业审批系统流程模板管理实施报告

**最终状态：`PASS_WITH_LIMITATIONS`**

本阶段在 V1–V8 既有模板、版本、字段、节点和适用部门结构上，增加了管理员流程模板管理 API 与 Vue 管理页面。管理员可以创建模板草稿、维护字段和顺序审批节点、配置审批人及条件、发布版本、创建新版本、停用和重新启用模板。后端主源码编译、7 项新增无数据库单元测试、前端类型检查和生产构建通过。阶段边界禁止真实数据库、应用启动和浏览器 E2E；全量 Maven `test-compile` 还受到两个既有测试兼容问题阻断，因此不能判定完整 `PASS`。

## 1. 实施依据与实施前现状

本阶段实际核对了原始课程任务书、项目中期设计、6A-2A 至 6A-2E 实施报告、课程完成度盘点，以及当前模板读取、审批定义解析、流程提交和快照代码。

原始任务书对模板管理的最低要求为：管理员通过管理界面创建、编辑、启用和停用模板；模板包含名称、说明、适用部门、版本和启用状态；表单支持文本、数字/金额、日期、单选和附件字段；至少配置两个顺序审批节点；审批人支持指定用户和申请人所属部门负责人；发布前校验字段、条件和审批人；管理变更留痕。不能用修改代码或直接写数据库代替管理界面。

实施前的代码事实如下：

- V1、V4、V7 已有 `workflow_templates`、`workflow_template_versions`、`template_fields`、`template_nodes` 和版本适用部门表；状态支持 `DRAFT`、`PUBLISHED`、`DISABLED`。
- V7 数据库触发器禁止修改、删除已发布版本的字段、节点和适用部门，允许草稿编辑。
- 员工端已有发布模板查询、自定义申请提交、审批人解析、条件表达式解析和提交快照，但没有模板管理写 API。
- 前端没有流程模板管理路由和页面，既有验收数据通过种子代码直接创建，不能满足课程的管理界面要求。
- 工作流实例保存定义、规则和实际审批人快照；后续模板变化不参与既有任务的推进。
- `/api/admin/**` 已由 Spring Security 限定为 `SYSTEM_ADMIN`，已有 CSRF、幂等记录和管理员审计表可复用。

## 2. 已实现的模板管理闭环

### 2.1 管理 API

新增或接入以下接口：

| 方法与路径 | 用途 | 主要约束 |
|---|---|---|
| `GET /api/admin/workflow-templates` | 模板列表 | 支持状态、名称/key、分页筛选；仅管理员 |
| `GET /api/admin/workflow-templates/{templateId}` | 模板及全部版本详情 | 返回字段、节点、规则、适用部门和定义哈希 |
| `GET /api/admin/workflow-template-options/departments` | 部门选项 | 管理员读取，页面只选择活动部门 |
| `POST /api/admin/workflow-templates` | 创建首版草稿 | 返回 201；生成不可由客户端指定的模板 key |
| `PUT /api/admin/workflow-templates/{templateId}/versions/{versionId}` | 保存草稿 | 仅 `DRAFT`；定义哈希做乐观并发检查 |
| `POST /api/admin/workflow-templates/{templateId}/versions` | 从最新发布版克隆新草稿 | 同一模板最多一个待编辑草稿 |
| `POST /api/admin/workflow-templates/{templateId}/versions/{versionId}/publish` | 校验并发布草稿 | 至少两个节点，校验部门、规则、条件及审批人 |
| `POST /api/admin/workflow-templates/{templateId}/disable` | 停用模板 | 必须已有发布版本且根状态为 `PUBLISHED` |
| `POST /api/admin/workflow-templates/{templateId}/enable` | 重新启用模板 | 只允许从 `DISABLED` 恢复，不改版本内容 |

写接口先锁定 `SYSTEM_ADMIN` 角色行并重新确认操作者仍是活动管理员，再锁模板和目标版本。命令使用现有 `idempotency_records`；相同键和相同请求重放已保存结果，相同键绑定不同请求时返回冲突。模板定义并发编辑使用服务端生成的 SHA-256 定义哈希，过期页面不能覆盖已保存草稿。

### 2.2 字段、节点和规则

模板字段按页面顺序写入 `sequence_no`，支持：

- `TEXT`、`TEXTAREA`：受控 `minLength`、`maxLength`。
- `INTEGER`、`DECIMAL`：受控 `min`、`max`，金额和数值使用精确十进制解析。
- `DATE`、`DATETIME`、`BOOLEAN`。
- `SELECT`：非空、唯一字符串选项数组。
- `ATTACHMENT`：沿用 6A-2B 的附件字段关系，不接受文本值。

校验规则只接受上述固定 JSON 键，不执行脚本或任意正则。发布时校验规则结构；员工正式提交自定义申请时再次校验实际值的类型、范围、文本长度和单选集合。员工端按字段类型渲染文本、多行文本、整数、小数、日期、日期时间、布尔、单选和附件控件。

节点顺序由页面上移/下移后重新生成连续 `sequence_no`。节点沿用现有 `ApprovalMode`、`ApproverRuleJsonParser` 和 `ConditionExpressionParser`，没有增加第二套解析器：

- `DIRECT_USER` 必须解析为一个当前活动用户。
- `APPLICANT_DEPARTMENT_DUTY` 必须在模板适用的每个活动部门中解析到恰好一个有效 PRIMARY 审批人。
- 条件 JSON 必须符合现有 AST、字段类型、操作符、深度和节点数限制。
- 自定义流程发布至少需要两个节点；申请人自审限制仍由现有提交和审批服务执行。

## 3. 创建、编辑、发布和停用规则

1. 新建模板同时创建版本号为 1 的草稿。草稿允许反复保存不完整定义，但字段、规则 JSON 和基础引用仍须合法。
2. 发布前执行完整校验；缺少两个节点、选定部门为空、部门无效、审批人无法唯一解析或条件非法时拒绝发布。
3. 已发布版本不通过管理 API修改。需要修改时，从最新发布版本复制字段、节点和部门范围到下一版本草稿。
4. V7 触发器仍是数据库最终不可变保障；本阶段没有修改 V7。
5. 已首次发布的模板名称保持固定，避免历史版本在同一模板 key 下产生含义漂移；版本定义通过新草稿演进。
6. 停用只更新模板根状态为 `DISABLED`，不改已发布版本、不删除定义、不触碰流程实例。重新启用恢复为 `PUBLISHED`。
7. 员工端模板查询同时要求模板根状态和版本状态为 `PUBLISHED`，限定当前用户正式部门，并只返回该模板对该部门适用的最新发布版本。因此停用模板不能用于新建申请。

## 4. 审批实例与三类业务兼容性

采购、差旅和报销固定流程没有被改写。它们继续通过现有固定定义注册表提交；自定义申请消费本阶段发布的模板版本。模板管理只增加定义的管理入口，没有改变工作流提交、任务推进或审批人解析协议。

现有提交事务继续把以下内容保存到工作流实例及节点：

- 模板版本或固定流程定义标识；
- 流程定义快照；
- 节点条件和审批人规则快照；
- 提交时解析出的实际审批人快照。

后续发布新版本、停用模板或组织岗位变化只影响未来提交。进行中的任务从实例快照推进，历史详情和审批日志从申请、实例、节点和日志读取，不依赖当前模板根状态。静态代码检查未发现采购、差旅、报销 DTO 或业务校验被模板管理替换。

## 5. 权限、审计和错误处理

- Spring Security 对全部 `/api/admin/**` 执行 `ROLE_SYSTEM_ADMIN` 检查；Service 写操作再次读取数据库中的管理员资格。
- 前端路由和菜单隐藏只用于交互，不能代替后端鉴权。
- 所有写请求沿用现有 Session、CSRF Header 和幂等键机制。
- 创建、保存草稿、创建版本、发布、停用和启用分别写 `admin_audit_logs`，记录操作者、模板、before/after 摘要、请求键和幂等记录。
- 管理员角色没有被扩展为采购、差旅、报销审批权或附件正文读取权。
- 模板不存在返回 404；请求或定义校验错误返回 422；状态、版本、幂等或持久化冲突返回 409；底层数据库不可用由全局处理返回受控 503。

## 6. 前端管理页面

新增 `/admin/workflow-templates`，并在现有管理员导航中增加“流程模板”入口。页面使用真实 API，提供：

- 状态、关键词筛选和分页列表；
- 模板版本和状态详情；
- 新建模板、保存草稿、字段增删；
- 节点增删、排序、审批模式、指定用户或部门岗位规则；
- 适用全部部门或指定部门；
- 条件表达式和受控字段校验规则；
- 发布、停用、启用和创建下一版本；
- 已发布不可编辑、停用不影响旧实例、草稿未发布等明确提示；
- 后端校验失败信息展示。

## 7. 修改文件

本阶段相关后端文件：

- `admin/AdminController.java`：接入模板管理端点，创建接口返回 201。
- `admin/AdminManagementException.java`、`web/GlobalExceptionHandler.java`：模板错误类型和 HTTP 映射。
- `admin/WorkflowTemplateAdminService.java`：模板生命周期、事务、权限、幂等和审计。
- `admin/WorkflowTemplateDefinitionRequest.java`：管理端定义 DTO。
- `admin/WorkflowTemplateDefinitionValidator.java`：字段、节点、规则、条件和发布校验。
- `application/draft/TemplateFieldValidation.java`：受控字段规则及提交值校验。
- `application/web/PublishedTemplateView.java`、`ApplicationPortalMapper.xml`：向员工端返回校验规则，并限制可用模板。
- `workflow/submission/SubmissionDraftValidator.java`：自定义申请提交值校验。
- `WorkflowTemplateDefinitionValidatorTests.java`、`TemplateFieldValidationTests.java`：7 项无数据库单元测试。

本阶段相关前端文件：

- `api/admin.ts`：模板 DTO 和真实管理 API。
- `views/admin/AdminWorkflowTemplatesView.vue`：模板管理页面。
- `router/index.ts`、`layouts/AppLayout.vue`：管理员路由与导航。
- `views/NewApplicationView.vue`：按已发布字段类型和单选规则渲染自定义表单。

只新增本主报告，没有为子模块另建报告。没有新增或修改 Migration、数据库结构、Docker/WSL 配置或部署脚本。

## 8. 测试与检查结果

### 8.1 已执行

| 检查 | Discovered | Executed | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|---:|---:|
| 模板定义校验单元测试 | 4 | 4 | 4 | 0 | 0 | 0 |
| 字段规则和值校验单元测试 | 3 | 3 | 3 | 0 | 0 | 0 |
| 后端主源码离线编译 | 1 命令 / 258 源文件 | 1 | 1 | 0 | 0 | 0 |
| 前端 TypeScript 检查 | 1 | 1 | 1 | 0 | 0 | 0 |
| 前端生产构建 | 1 | 1 | 1 | 0 | 0 | 0 |
| MyBatis XML 语法解析 | 11 | 11 | 11 | 0 | 0 | 0 |
| V1–V9 SHA-256 检查 | 9 | 9 | 9 | 0 | 0 | 0 |
| `git diff --check` | 1 | 1 | 1 | 0 | 0 | 0 |

实际命令包括：

- `code/backend/mvnw.cmd -o -Dmaven.test.skip=true compile`
- 使用 Maven 本地缓存构建测试 classpath，`javac` 编译两个新增测试类，并通过 JUnit Platform Launcher 执行；结果 7/7 通过。
- `npm run typecheck`
- `npm run build`
- PowerShell/.NET XML 解析器读取 11 个 Mapper XML。
- `Get-FileHash -Algorithm SHA256` 校验 Migration。
- `git diff --check`

### 8.2 全量测试编译阻断

执行 `code/backend/mvnw.cmd -o test-compile` 时，Maven发现 61 个测试源文件，但测试执行前发生 7 条编译错误：

1. `AttachmentTestLauncher` 引用的 JUnit Platform Launcher 类不在 POM 的测试编译 classpath，共 6 条符号/包错误。
2. `ResourceAuthorizationServiceTests` 调用已不存在的 `ApplicationAccessContextLoader.loadAttachment(long)`，1 条符号错误。

这与前序阶段记录的两个历史兼容问题一致。本阶段没有安装依赖、修改 POM 或改写无关历史测试来绕过问题。该命令统计为：测试用例 `Executed 0`，测试失败 `0`，测试运行错误 `0`，测试编译诊断 `7`；不能据此宣称全量测试通过。

### 8.3 未执行

- 真实 MySQL、事务、外键、触发器和并发验收：`NOT_EXECUTED`，阶段明确禁止数据库操作。
- Flyway 和 V1–V8 空库/升级测试：`NOT_EXECUTED`。
- 应用启动、HTTP Session/CSRF 运行时验证：`NOT_EXECUTED`。
- 浏览器 E2E：`NOT_EXECUTED`。
- Docker、WSL 和容器操作：`NOT_EXECUTED`。

## 9. Migration 哈希

本阶段最终读取值如下，和实施前冻结值一致：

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

普通课程构建仍以 V1–V8 为边界；V9 本阶段未实施、未执行、未修改。

## 10. 剩余课程要求与优先级

根据原始任务书和当前源码，建议按以下顺序继续：

1. **站内通知闭环**：课程明确为基础必做。需覆盖新待办、通过、驳回和撤回，支持未读数、已读、详情跳转、用户隔离和重试去重。当前没有可用通知中心。
2. **查询筛选、分页和已办入口复核**：主要申请、待办、已办列表需完整支持类型、状态、时间和关键词；当前各列表覆盖程度不一致。
3. **个人/部门统计与至少一种图表**：课程明确必做，需写清统计口径和服务端数据范围。
4. **最小部门与系统配置管理**：系统管理员职责中包含部门和系统配置；应按课程最低语义补齐，不恢复 V9 的复杂组织岗位扩展。
5. **真实验收和交付材料**：在批准的隔离环境完成 V1–V8 数据库、三类业务、自定义流程、附件、通知和权限 E2E，并整理 Docker 部署、初始化数据、使用手册和演示材料。

原始课程 PDF 没有把“累计预算预警”或 `HARD_LIMIT` 列为基础必做项。它们来自中期设计或后续增强设想；当前 V1–V8 也没有完整的预算周期、限额策略和占用流水模型。本阶段没有实现，也不应优先于通知、统计和最终验收。

## 11. 已知限制与风险

- 未在真实 MySQL 上验证 V7 触发器、JSON 写入、审计外键、幂等唯一键和事务回滚；这些结论目前来自 SQL 与 Java 静态检查。
- 发布校验按事务读取当时的部门、用户和审批岗位状态；真实数据库中与部门/岗位并发变更的竞争结果尚未测试。提交时仍会重新解析审批人并失败关闭，不会使用无法解析的配置创建流程实例。
- 全量测试编译阻断使 Controller/Security 集成回归未能在本阶段运行。后端仍有 Spring Security 与 Service 两层管理员检查，但需要后续隔离环境验收普通用户 403、CSRF 和 Session 行为。
- 浏览器没有实际操作页面；节点排序、错误展示、发布确认和不同屏幕布局只有 TypeScript/构建及代码检查证据。

## 12. Git 与资产保护

- 分支：`master`。
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`；`origin/master` 与其一致。
- 实施前暂存区为空；本阶段没有执行 Git 暂存操作，最终暂存区仍为空。
- 工作区在本阶段前已有大量修改、删除和未跟踪文件。本阶段没有清理、覆盖或移动这些资产。
- 未执行 `git reset`、`checkout`、`restore`、`clean`、`stash`、`add`、`commit` 或 `push`。
- 未连接数据库，未运行 Flyway、Docker、WSL、应用或 E2E，未安装新环境或依赖。

## 13. 最终结论

`PASS_WITH_LIMITATIONS`

1. 管理员已经可以从前端完成模板列表、详情、创建、草稿编辑、发布、新版本、停用和启用操作。
2. 已支持字段、节点顺序、审批模式、指定用户、申请人部门岗位规则和条件表达式配置。
3. Service 状态检查与 V7 触发器共同保护已发布版本不可变；修改通过新版本完成。
4. 模板变化不会修改既有审批实例；实例继续使用提交时保存的定义、规则和实际审批人快照。
5. 采购、差旅、报销固定流程接口未被替换，自定义申请使用当前有效模板；离线编译和静态兼容检查通过，但真实数据库及 E2E 回归尚未执行。
6. 累计预算预警和 `HARD_LIMIT` 不是原始课程任务书的明确基础必做项，当前应作为延期增强。
7. 剩余课程核心项主要是站内通知、完整筛选/已办复核、统计图表、最小部门/配置管理及最终部署验收。
8. 下一阶段最值得优先实施持久化站内通知，因为它是原始任务书明确要求、可直接复用现有 `notifications/outbox_events`，且能补齐提交和审批结果反馈。

