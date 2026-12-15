# 6A-2D 企业审批系统差旅业务闭环实施报告

## 1. 最终结论

**阶段状态：`PASS_WITH_LIMITATIONS`**

差旅申请已经接入现有申请门户、公共业务生命周期、附件服务和工作流引擎，形成了创建草稿、查询详情、编辑、删除、提交、审批、撤回、终态复制及本人列表/待办/已办衔接的代码闭环。服务端负责日期、自然日天数、金额、交通方式、同行人员、附件绑定和提交完整性校验；前端提供差旅表单、详情、附件和生命周期入口。

本轮完成了后端主代码编译、35 项定向离线单元/回归测试、前端类型检查与生产构建、MyBatis XML 解析和 Migration 哈希检查。受任务边界限制，未连接真实 MySQL、未执行 Flyway、未启动应用、未运行浏览器 E2E，因此不能将事务、SQL 和浏览器交互标记为运行时通过。

## 2. 实施前现状及代码依据

### 2.1 已有且直接复用的能力

- V1 已有 `travel_details`，保存事由、出发地、目的地、起止时间、总预算和自然日天数；V4 已有交通方式字段及 `travel_companions`。
- `DefaultFixedWorkflowRegistry` 已定义 `TRAVEL_WORKFLOW_V1`，使用申请人所属部门负责人审批；提交服务继续负责审批人解析、节点/规则/实际审批人快照、禁止自审、顺序审批、幂等和审批日志。
- 6A-2A 已有草稿锁定、版本控制、删除、撤回、终态复制、本人申请/已办查询和详情权限框架。
- 6A-2B 已有统一上传、绑定、冻结、下载授权、草稿解绑和终态附件复制能力。
- 6A-2C 已形成采购表单、详情和通用页面交互范式，可用于差旅接入而无需新路由或第二套生命周期。

### 2.2 实施前缺失

- 没有差旅草稿创建/编辑 API、DTO 和持久化语句。
- 申请详情未返回差旅明细与同行人员。
- 通用删除和终态复制虽然有类型分支，但差旅所需的完整写入、附件更新及页面交互未闭环。
- 提交校验只覆盖基本日期和天数，缺少必填、总预算、交通方式和同行人员一致性检查。
- 前端没有差旅新建/编辑表单和差旅详情展示。

### 2.3 范围裁决

原始课程材料要求差旅的目的地、出发地、起止时间、事由、同行人员、交通方式、预算和附件。V1–V8 没有多段行程或预算分项表，因此本轮以现有起止地点、时间、交通方式、事由/必要安排和总预算表达课程所需行程与预算，不虚构不存在的数据列，也不新增 Migration。多段行程和结构化费用分项可作为后续增强，不是本阶段绕过 V1–V8 边界的理由。

## 3. 实际实现功能

### 3.1 后端 API

- `POST /api/applications/travel`：创建差旅草稿。
- `PUT /api/applications/{applicationId}/travel?expectedDraftVersion=...`：按行版本更新本人差旅草稿。
- `GET /api/applications/travel-companion-options?keyword=...`：搜索可作为同行人的活动系统用户，排除申请人本人。
- `GET /api/applications/{applicationId}`：详情响应新增 `travel`，包含差旅明细和有序同行人员。
- 复用既有提交、删除、撤回、终态复制、本人列表、已办列表和审批操作 API。

### 3.2 差旅数据写入与查询

- 创建时在同一事务写入通用 `applications`、`travel_details`、有序 `travel_companions` 和附件绑定。
- 更新前锁定本人 `DRAFT`，校验 `expectedDraftVersion`；更新通用表头、替换差旅明细/同行人员和附件绑定，事务失败整体回滚。
- 详情按既有参与者规则授权后读取差旅明细和同行人员，不向未参与用户暴露数据。
- 删除按附件绑定、同行人员、差旅明细、申请主表的顺序处理。
- 终态复制创建新的申请主键、差旅明细行、自动生成的同行人员主键和新的附件绑定；不复制工作流实例、待办或审批日志，不复用旧业务明细 ID/附件关联 ID。

### 3.3 前端

- 通用新建页面新增差旅类型，可维护事由/必要安排、出发地、目的地、出发和返程时间、交通方式、预算、文本同行人、系统用户同行人及附件。
- 同行人员支持新增、删除、排序和远程搜索活动用户。
- 自然日天数在前端预览；金额转换仅作输入辅助，服务端仍执行最终校验。
- 草稿详情可回填并编辑全部差旅字段和附件。
- 详情页展示差旅时段、自然日天数、交通方式、预算、同行人员、附件、流程进度和审批历史。
- 编辑、删除、撤回、终态复制继续使用通用按钮和路由；申请列表、待办和已办无需新增差旅专用路由。

## 4. 关键业务规则与服务端校验

### 4.1 草稿写入

- 标题、事由、出发地、目的地和说明执行长度限制并去除首尾空白。
- V1 的起止时间列为非空，因此草稿必须提供起止时间；没有使用占位日期。事由、地点和交通方式允许草稿阶段暂不完整，在正式提交时强制完整。
- `endAt` 不得早于 `startAt`；自然日天数由服务端按本地日期差加一计算，不接受客户端天数。
- 预算使用最小货币单位 `long` 保存，后端拒绝负数；没有使用浮点数计算持久化金额。
- `OTHER` 必须提供交通说明，其他方式不得携带该说明。
- 文本同行人只能提供非空姓名；系统用户同行人只能提供用户 ID。系统用户必须当前为 `ACTIVE`，申请人不能把自己列为同行人，同一系统用户不能重复。持久化姓名使用服务端查询结果，不信任客户端姓名。
- 同一请求中的附件 ID 不得重复，绑定继续由公共附件服务验证所有权和可绑定状态。

### 4.2 正式提交

正式提交继续经过 `SubmissionDraftValidator`，新增或补全以下稳定规则：

- 事由、出发地、目的地和交通方式必填。
- 起止时间顺序和服务端自然日天数必须一致。
- 差旅预算非负，且 `applications.total_amount_minor` 必须等于差旅预算。
- `OTHER` 交通说明语义必须一致。
- 同行人员序号、类型、姓名、系统用户引用和唯一性必须一致。

提交后由既有服务冻结申请、附件关系和工作流快照，创建 `TRAVEL_WORKFLOW_V1` 实例。审批人解析、顺序审批、禁止自审、服务端任务归属校验、幂等及审批日志均未另起实现。

## 5. 生命周期、附件和审批复用情况

| 能力 | 实现方式 |
| --- | --- |
| 草稿创建/查询/编辑/删除 | 差旅 DTO/Mapper 写入接入 6A-2A 通用锁、版本和详情权限 |
| 提交 | 复用 `WorkflowSubmissionService`，只扩展差旅提交校验 |
| 本人申请、已办、详情 | 复用通用分页和参与者权限，详情增加 `travel` 视图 |
| 撤回 | 复用 6A-2A 原子撤回、待办取消、审批日志和幂等逻辑 |
| 终态复制 | 复用通用复制事务，差旅明细/同行人和附件建立独立关系 |
| 附件 | 复用 6A-2B 上传、绑定、冻结、列表、下载授权、解绑和复制 |
| 审批 | 复用固定流程注册表、审批人解析、快照、顺序任务和日志 |

## 6. 本阶段修改文件

### 6.1 后端生产代码

- `ApplicationController.java`：新增差旅创建、编辑和同行人候选 API。
- `ApplicationDetails.java`：详情增加差旅视图。
- `ApplicationPortalMapper.java`、`ApplicationPortalMapper.xml`：增加差旅明细/同行人写入、更新、读取、删除、复制和候选用户查询。
- `ApplicationPortalService.java`：创建草稿、差旅详情和同行人候选服务。
- `ApplicationLifecycleService.java`：差旅草稿更新、删除和终态复制分支。
- `SubmissionDraftValidator.java`：补全差旅正式提交规则。
- 新增 `CreateTravelRequest.java`、`TravelRequestSupport.java`、`TravelDetailRow.java`、`TravelCompanionRow.java`、`TravelCompanionOption.java`、`TravelView.java`。

### 6.2 后端测试

- 新增 `TravelApplicationServiceTests.java`：创建、自然日、同行人、交通方式、附件去重、详情权限测试。
- `ApplicationLifecycleServiceTests.java`：增加差旅更新、删除和终态复制测试。
- `SubmissionDraftValidatorTests.java`：增加差旅提交完整性、日期、天数、预算、交通方式、同行人和总额测试。

### 6.3 前端

- `src/api/types.ts`：新增差旅详情、草稿请求和同行人候选类型。
- `src/api/applications.ts`：新增差旅创建、更新和同行人查询调用。
- `NewApplicationView.vue`：新增差旅表单、回填、附件与保存/提交交互。
- `ApplicationDetailView.vue`：新增差旅信息和同行人员展示，复用通用附件、审批和生命周期入口。

未修改路由、数据库 Migration、SQL schema 或 V9 执行工具。

## 7. 测试与验证

### 7.1 实际执行结果

| 检查 | 命令/方式 | 结果 |
| --- | --- | --- |
| 后端主代码离线编译 | `.\mvnw.cmd -o '-Dmaven.test.skip=true' compile` | PASS，248 个主源文件编译成功 |
| 差旅及既有核心回归 | 本地缓存依赖下用 `javac` 编译 6 个选定测试类，并通过 JUnit Platform Launcher 执行 | Discovered 35 / Executed 35 / Passed 35 / Failed 0 / Errors 0 / Skipped 0 |
| Maven 全量测试编译 | `.\mvnw.cmd -o '-DskipTests' test-compile` | BLOCKED：7 个既有编译错误，详见 7.2 |
| 前端类型检查 | `npm run typecheck` | PASS |
| 前端生产构建 | `npm run build` | PASS，Vite 转换 1764 个模块 |
| MyBatis XML | PowerShell XML 解析全部 mapper | PASS，11/11 |
| 差异空白检查 | `git diff --check` | PASS |
| Migration 哈希 | `Get-FileHash -Algorithm SHA256` | PASS，V1–V9 均与冻结值一致 |

35 项定向测试覆盖差旅创建、详情权限、日期/自然日边界、预算和总额、交通规则、同行人员、草稿编辑/删除、附件操作顺序、终态复制，以及采购、附件、提交服务和通用生命周期回归。

### 7.2 已知全量测试编译阻断

全量 `testCompile` 仍有两个实施前已经记录的兼容问题，共表现为 7 个编译错误：

1. `AttachmentTestLauncher` 直接引用 `junit-platform-launcher`，但该库不是当前 Maven 测试编译依赖。
2. `ResourceAuthorizationServiceTests` 仍调用已移除的 `loadAttachment(long)` 签名。

本阶段没有升级 Maven、增加依赖或修改这些无关历史测试。定向测试使用仓库中已经缓存的相同 JUnit/Mockito 依赖编译并执行，不跳过断言。

### 7.3 未执行

- 真实 MySQL、事务回滚和 MyBatis SQL 运行时验收：`NOT_EXECUTED`。
- Flyway 和 Migration：`NOT_EXECUTED`。
- 应用启动、HTTP 集成测试：`NOT_EXECUTED`。
- 浏览器 E2E：`NOT_EXECUTED`。
- Docker、WSL 和任何数据库写操作：`NOT_EXECUTED`。

## 8. 采购及其他既有功能兼容性

- 差旅继续使用统一应用表、通用生命周期和工作流提交入口，没有新增差旅审批引擎。
- 采购、附件、通用生命周期和工作流提交相关定向测试包含在 35/35 回归结果中。
- 前端生产构建包含采购、自定义申请、管理员和认证页面，构建成功。
- MyBatis 的 11 个 mapper XML 全部可解析。
- 差旅改动没有改变采购流程定义、报价规则、附件下载授权或通用审批权限。

## 9. Migration 完整性

本阶段没有新增或修改 Migration。复核哈希如下：

```text
V1  64AEABB2CE11ADCF953827A7C3AD4F7F04251D7CC3F6019065F9C623BDD92E93
V2  A816C16CF9DB9C9E09098E2A61E2034DBB4CA1EB6F1297E1587523EAC111A664
V3  432F697724B60EF0F323BC7E7DBE9D06ECEC4D40E089DE3E431307AA19BE4BD7
V4  0B2573004227DD1DFB583AE74C66B6B1805EA8F4678DDCF49CD3CFB73C97F073
V5  B48E02AE446DAD34AAAA4F945B03FE9A6D1C5DFD0E161D79CCC4D7E73BF0C76F
V6  E55556556D05BB2984FB70616822AE4EC1B739ECB49F6381D62D92A6ECCE0791
V7  9C9370847960CA2A79D5D693B2880C808BF9565AF91EEB5CD1CCCFC447C08FF4
V8  A86B7FB5F9A2B3AF8D6624B0FD43B416C88CEACB211257093DB32CCE9D8CB2FD
V9  EC36E5F2F6C3EE9BB208BEDA9705EEB0DE9F3F4DFE995BA4477986F6DB057D7C
```

普通课程构建仍以 V1–V8 为边界；V9 文件虽保持原哈希，但仍处于隔离和 `BLOCKED` 状态，本轮未加载或执行。

## 10. 已知问题与限制

- 未进行真实 MySQL 验收，数据库约束、生成主键、事务回滚和 SQL 方言只能由静态结构及 Mapper 检查支撑。
- 未运行浏览器 E2E，动态同行人选择、附件上传/下载、提交、撤回和复制的完整浏览器交互仍需后续受控验收。
- 受 V1–V8 数据模型约束，当前差旅行程是单一起点/终点/时间段/交通方式，预算为总额；没有多段行程表和结构化费用分项。这不删除原始课程字段，但属于可选增强限制。
- 因 `travel_details.start_at/end_at` 为非空，草稿不能完全缺省日期；本轮选择明确要求日期，而不是写入虚假占位值。
- 全量 Maven `testCompile` 仍受两个历史测试兼容问题阻断；本轮定向测试不能替代后续全量测试修复。

## 11. Git 与资产保护

- 实施基线和结束时分支均为 `master`；HEAD 和 `origin/master` 均为 `16907d8805ccc8121737cc4243f0047148e26fe7`。
- 实施前工作区已有 226 个修改/删除/未跟踪状态项，包含前序 6A 阶段成果及用户文档资产；均保留，没有清理、覆盖或回退。
- 暂存区在实施前为空，本阶段未执行 Git 暂存、提交或推送。
- 未执行 `reset`、`checkout`、`restore`、`clean`、`stash`、`git add .` 或 `git add -A`。
- 未启动或停止 Docker、WSL、MySQL，未操作任何数据库或卷。

## 12. 下一步建议

差旅业务的代码闭环已经具备，可以进入下一项课程核心业务开发；但在最终课程验收前，应在明确隔离的环境中补做 V1–V8 真实 MySQL 集成测试和浏览器 E2E，并修复两项既有全量测试编译兼容问题。上述运行时验证未完成前，本阶段保持 `PASS_WITH_LIMITATIONS`，不宣称完整运行时 PASS。
