# 5C-2D-2B 后续审批人 Resolver 实现前独立设计审查

## 1. 审查结论

原审查结论：`READY_WITH_LIMITATIONS`。

当前复审结论（2026-12-05）：`PASS`。

当前契约、规则分派、候选查询和组织数据模型足以开始“唯一实际审批人”的 Resolver 最终选人实现，不需要先增加数据库字段、Flyway 迁移或新的查询接口。实现可以保持纯解析职责：读取 `ApproverRuleCandidateDispatcher` 返回的原始事实，按冻结规则完成 PRIMARY 唯一性、资格、自审批冲突和失败语义判断，返回 `ApproverResolutionResult`，不创建任务、不写审批快照，也不启动提交事务。

该结论带有以下限制：

1. `ApproverResolver` 目前只有接口，没有生产实现或调用方；最终选人规则尚未被任何测试证明。
2. 职责候选 SQL 在查询层已经按左闭右开区间排除无效岗位和任职，因此 Resolver 能使用查询结果判断当前有效候选，但无法统计“被查询排除的过期任职数量”。`assignmentEffectivePeriodExcluded` 应继续标记为 `UNAVAILABLE`，不能伪造为 0。
3. `ApproverResolutionResult.Success` 的公共契约允许列表中出现多个审批人，而冻结规则要求当前基础模型只返回一人。当前实现应强制只构造一个结果并以测试固定，不在本阶段擅自收紧公共契约。
4. 候选读取是数据库状态的瞬时快照。Resolver 本身不负责锁定组织配置；提交事务稍后必须在同一业务事务中使用解析结果并冻结快照，不能在解析与写入之间重新解析或依赖当前配置。
5. 当前 Resolver、候选查询和 V3/V4 等代码属于未提交工作区资产。它们已通过既有测试验收，但尚未成为 `HEAD` 可恢复内容；这不阻止本次设计判断，却是进入更大范围开发前的仓库治理风险。

## 2. Git 和工作区基准

审查开始时的只读核验结果：

| 项目 | 结果 |
| --- | --- |
| 分支 | `master` |
| HEAD | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| `origin/master` | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| 暂存区 | 空 |
| 审查前默认 Git 状态条目 | 55 |
| 原有工作区资产 | 54 项，完整存在 |
| 已归档验收文档 | `docs/5C-2D-2B-mysql-integration-test-acceptance.md` |
| 本报告写入前同名文件 | 不存在 |

55 项基准由此前原有 54 项修改、删除或未跟踪资产，加一份 MySQL 验收文档组成。本次没有执行 reset、clean、checkout、stash、add、commit 或 push。

## 3. 实际检查的文件

### 3.1 Resolver 契约与候选链路

- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverResolutionRequest.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverResolver.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverResolutionResult.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverResolutionDiagnostics.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverCandidateLookup.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverRuleCandidateDispatcher.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverDatabaseTime.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/DirectUserCandidateQuery.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/DepartmentDutyCandidateQuery.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/FixedDepartmentScopeQuery.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverCandidateRepository.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/MyBatisApproverCandidateRepository.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/ApproverCandidateMapper.java`
- `code/backend/src/main/resources/mapper/workflow/ApproverCandidateMapper.xml`

### 3.2 模型、规则与组织查询

- `ApproverCandidateRecord.java`、`ApproverUserRecord.java`
- `ApproverUserStatus.java`、`DepartmentStatus.java`、`ApprovalPositionStatus.java`、`PositionAssignmentType.java`
- `DirectUserRule.java`、`ApplicantDepartmentDutyRule.java`、`FixedDepartmentDutyRule.java`
- `DefaultFixedWorkflowRegistry.java`
- `DepartmentMapper.java`、`DepartmentRecord.java`、`DepartmentMapper.xml`
- `UserMapper.xml`、`UserRecord.java`
- `V1__init_schema.sql`

以上 Java 文件均位于相应的 `code/backend/src/main/java/edu/zju/approval/...` 路径；SQL 位于 `code/backend/src/main/resources/db/migration/`。

### 3.3 测试与文档

- `ApproverResolutionContractTests.java`
- `ApproverRuleCandidateDispatcherTests.java`
- `DirectUserCandidateQueryTests.java`
- `DepartmentDutyCandidateQueryTests.java`
- `FixedDepartmentScopeQueryTests.java`
- `ApproverCandidateModelTests.java`
- `ApproverCandidateRepositoryIntegrationTests.java`
- `UserQueryIntegrationTests.java`
- `docs/5C-2D-2B-mysql-integration-test-acceptance.md`
- `docs/企业审批系统-完成实施计划书.md`
- `docs/3240105697-李京蔓-中期设计文档-完整版.md`

本次只读取源码、测试和文档，没有运行 Maven、Flyway、Docker 或数据库操作。

## 4. 当前架构和调用链

现有链路是候选事实查询，不是最终解析：

```text
ApproverResolutionRequest
        |
        v
ApproverRuleCandidateDispatcher.lookup
        |
        +-- DirectUserRule
        |      -> DirectUserCandidateQuery
        |      -> ApproverCandidateRepository.findUserById
        |      -> ApproverCandidateLookup.DirectUser
        |
        +-- ApplicantDepartmentDutyRule
        |      -> DepartmentDutyCandidateQuery(applicantDepartmentId)
        |      -> findEffectiveAssignments
        |      -> ApproverCandidateLookup.DepartmentDuty
        |
        +-- FixedDepartmentDutyRule
               -> FixedDepartmentScopeQuery.findByCode
               -> DepartmentDutyCandidateQuery(resolved fixed department id)
               -> ApproverCandidateLookup.FixedDepartmentDuty

未来的 Resolver 实现
        -> PRIMARY 数量与资格判断
        -> 自审批冲突判断
        -> ApproverResolutionResult.Success / Failure
```

证据：`ApproverResolver.resolve` 仅定义接口；全仓库没有 `implements ApproverResolver`，也没有生产调用点。`ApproverRuleCandidateDispatcher.lookup` 的类注释明确说明只做类型安全的候选查询，后续策略层才把查询结果转换为 `ApproverResolutionResult`。

Dispatcher 的类级只读事务覆盖固定部门解析和候选查询。它不会捕获基础设施异常；`ApproverRuleCandidateDispatcherTests.propagatesInfrastructureFailureInsteadOfReturningBusinessFailure` 已验证异常继续传播。

## 5. 已实现与尚未实现的能力

### 5.1 已实现事实

- `ApproverResolutionRequest` 已携带规则、审批模式、申请人 ID、申请人部门 ID 和 `Instant effectiveAt`，并校验空值和正 ID。
- `ApproverDatabaseTime.fromInstant` 是当前 Resolver 链路中唯一的数据库时间转换入口，固定使用 `Asia/Shanghai`。请求中不存在调用方可指定的时区字段。
- `ApproverResolutionResult` 提供结构化成功、失败、来源类型和 8 类失败原因。
- `ApproverResolutionDiagnostics` 能保存原始候选引用以及用户、部门、岗位、自批等排除统计，并能明确区分 `AVAILABLE`、`NOT_EVALUATED` 和 `UNAVAILABLE`。
- `DIRECT_USER` 只按规则中的用户 ID 调用 `findUserById`，不查询部门职责或任职。
- 申请人部门职责严格使用 `request.applicantDepartmentId()`。
- 固定部门职责先通过稳定编码查部门，再用解析出的部门 ID 查询职责。固定流程注册表使用 `FixedDepartmentDutyRule("FINANCE", "FINANCE_APPROVER")`。
- 候选记录包含 assignment type、用户/部门/岗位状态、岗位及任职有效期和来源 assignment ID。
- SQL 使用 `<= effectiveAt` 与 `> effectiveAt` 实现左闭右开区间，同时保留 PRIMARY/BACKUP 和三类状态供策略层判断。
- SQL 的 `ORDER BY pa.id` 只保证返回稳定；Dispatcher 原样保留全部候选，没有在查询层选择第一项。

### 5.2 尚未实现事实

- 没有 Resolver 生产实现。
- 没有 PRIMARY/BACKUP 初始选择策略。
- 没有用户、部门、岗位 ACTIVE 资格聚合判断。
- 没有 `NO_CANDIDATES`、`AMBIGUOUS_CANDIDATES`、`ALL_CANDIDATES_INELIGIBLE`、`SELF_APPROVAL_CONFLICT` 或 `SCOPE_NOT_CONFIGURED` 的生产映射。
- 没有成功结果“恰好一名审批人”的策略测试。
- 没有 Resolver 级单元测试或真实 MySQL 端到端解析测试。
- 没有任务创建、路径实例化、快照写入或提交事务；这些也不属于本阶段。

## 6. 冻结规则核验

| 冻结规则 | 当前支撑证据 | 实现要求 | 判断 |
| --- | --- | --- | --- |
| 初始解析只用 PRIMARY | `PositionAssignmentType` 区分 PRIMARY/BACKUP；查询保留两者 | Resolver 先按 assignment type 分类，BACKUP 只进诊断事实 | 可实现 |
| BACKUP 不自动兜底 | 查询没有预选；Dispatcher 原样返回全部记录 | 任何 PRIMARY 缺失、不可用或自批都不得选择 BACKUP | 可实现，必须新增测试 |
| 无 PRIMARY | 原始列表可区分 assignment type | 返回 `NO_CANDIDATES`，包括“只有 BACKUP” | 可实现 |
| 多个 PRIMARY | 候选保留 assignment ID，未去重 | 按 PRIMARY assignment 数量判定 `AMBIGUOUS_CANDIDATES`，不得按用户去重后选人 | 可实现 |
| 唯一 PRIMARY 不可用 | 候选包含用户、部门、岗位状态 | 任一状态非 ACTIVE 时返回 `ALL_CANDIDATES_INELIGIBLE` | 可实现 |
| 任职左闭右开 | Mapper XML 第 25–28 行使用 `<=`/`>`；集成测试覆盖两端边界 | Resolver 不改变查询时点或另行采用系统当前时间 | 已具备 |
| DIRECT_USER 不存在 | `Optional<ApproverUserRecord>` | 空值映射 `USER_NOT_FOUND` | 可实现 |
| DIRECT_USER 非 ACTIVE | 用户记录保留状态 | 返回 `ALL_CANDIDATES_INELIGIBLE`；不查任职 | 可实现 |
| DIRECT_USER 自批 | request 含 applicantId | 返回 `SELF_APPROVAL_CONFLICT`，不改选其他人 | 可实现 |
| 申请人部门职责 | Dispatcher 第 39–42 行使用 applicantDepartmentId | 不跨部门、不转财务范围 | 已具备查询边界 |
| 固定 FINANCE 职责 | 固定注册表第 105–109 行；Dispatcher 第 43–48 行 | 部门缺失返回 `SCOPE_NOT_CONFIGURED` | 已具备查询事实，待 Resolver 映射 |
| 用户/部门/岗位 ACTIVE | 候选记录第 13–15 字段 | 唯一 PRIMARY 上逐项判断并记录诊断 | 可实现 |
| 自审批不兜底 | request 与候选均有 userId | 唯一合格 PRIMARY 等于 applicantId 时返回冲突 | 可实现 |
| 当前只返回一人 | Success 是列表但可只构造一个元素 | SINGLE/ALL/ANY_ONE 均不得扩展为多人 | 可实现，有契约宽于策略的限制 |
| 基础设施异常传播 | 查询层不吞异常，已有传播测试 | Resolver 只处理业务事实，不捕获数据库异常并伪装失败 | 已具备边界 |

### 判定顺序

为避免数据库排序或 ID 形成隐式优先级，职责规则必须采用集合式判定：

1. 从原始候选中取全部 PRIMARY；BACKUP 不进入初始选择。
2. PRIMARY 为 0：`NO_CANDIDATES`。
3. PRIMARY 大于 1：`AMBIGUOUS_CANDIDATES`，即使多个 assignment 指向同一用户也不去重选人。
4. 唯一 PRIMARY 的用户、部门或岗位非 ACTIVE：`ALL_CANDIDATES_INELIGIBLE`。
5. 唯一合格 PRIMARY 的 userId 等于 applicantId：`SELF_APPROVAL_CONFLICT`。
6. 否则返回一名 `POSITION_ASSIGNMENT` 来源的审批人。

DIRECT_USER 使用独立路径：不存在、非 ACTIVE、自批、成功依次判断；不得查询任职或要求其属于申请人部门。该顺序把“不可用”与“自批”分别映射到冻结语义，不会通过排除申请人后改选 BACKUP。

## 7. 重点问题逐项回答

1. **契约是否足够：**足够。request 包含规则、申请人、部门和绝对时点；result 能表达来源、唯一审批人和 8 类失败。Success 的列表形式偏宽，但不妨碍实现层返回一人。
2. **资格信息是否完整：**对当前冻结规则完整。职责记录包含 assignment type、三类 ACTIVE 状态和两组有效期；DIRECT_USER 按规则只需要用户存在性和用户状态。
3. **PRIMARY 唯一性和资格由谁负责：**应由新的 Resolver 策略实现负责。Repository/Query 只返回事实，Dispatcher 只分派，不应把业务选择下推到 SQL。
4. **DIRECT_USER 与职责规则是否走不同资格路径：**是。DIRECT_USER 只判断指定用户存在、ACTIVE 和自批；职责规则还判断 PRIMARY 数量、部门/岗位状态和 assignment 来源。
5. **自批能否正确表达：**能。request 和两类候选都含 userId，已有 `SELF_APPROVAL_CONFLICT`；实现必须直接失败，不过滤后重选。
6. **FINANCE 固定作用域是否完整：**查询和缺失事实完整。稳定编码、部门状态、固定部门 ID 候选查询均已具备；Resolver 仍需把空 department 映射为 `SCOPE_NOT_CONFIGURED`。
7. **8 类错误是否足够：**足够覆盖全部冻结规则。本阶段主要使用前 6 类；`INVALID_RULE` 和 `INVALID_RESOLUTION_CONTEXT` 保留给契约上下文错误，不应用来吞基础设施异常。
8. **重复查询、竞态、时间边界：**单次 Dispatcher 调用没有重复查询；固定范围是一次部门查询加一次候选查询。时间由唯一入口转换且 SQL 边界正确。数据库状态可在解析后变化，属于未来提交事务冻结必须处理的竞态；Resolver 不应为此写库或加任务逻辑。
9. **能否保持纯解析：**能。所需输入和查询端口均存在，无需调用 workflow write mapper。
10. **成功结果最小信息：**一个 userId、`SourceType`、职责规则对应的 sourceAssignmentId（DIRECT_USER 为 null）和 sequenceNo=1，加结构化 diagnostics。当前阶段不加入任务 ID、节点 ID或快照 ID。
11. **实现需改哪些文件：**见第 10 节。核心是新增实现类和测试；无需修改 SQL/迁移。
12. **是否缺数据库能力：**不缺阻断能力。有效期排除数量不可观测是诊断限制，不影响最终选人正确性。
13. **150/54 项测试能证明什么：**证明当时 V1–V4、MyBatis 映射、候选查询、边界时点及相关仓储在 MySQL 8.4.13 上按测试覆盖运行；不能证明尚不存在的 Resolver 选择策略、自批、错误映射、并发提交或快照写入。
14. **能否进入实现：**可以，但只允许进入第 11 节界定的 Resolver 纯解析实现，结论为 `READY_WITH_LIMITATIONS`。

## 8. 测试覆盖矩阵

| 行为 | 单元测试证据 | 真实 MySQL 证据 | 当前结论 |
| --- | --- | --- | --- |
| request 字段与 Instant | `ApproverResolutionContractTests.validatesEveryRequiredResolutionRequestField` | 无需 DB | 已证明契约 |
| 固定时区转换 | Dispatcher tests 的 `convertsEveryResolutionInstant...`、`conversionDoesNotDepend...` | SQL 边界另有集成测试 | 已证明转换入口 |
| DIRECT_USER 精确查询 | `DirectUserCandidateQueryTests` | `directUserQueryUsesRepositoryIdentityLookupAndPreservesExistenceAndStatus` | 已证明查询，不含最终映射 |
| 申请人部门职责分派 | `parsesAndDispatchesCourseDepartmentManagerRule...` | `departmentDutyQueryReturnsCompleteUnfilteredAssignmentRecords` | 已证明范围和事实返回 |
| 固定 FINANCE 作用域 | `dispatchesFixedDepartmentDutyUsingDepartmentCode...`、FixedDepartmentScope tests | `UserQueryIntegrationTests.findsFinanceDepartmentByItsStableCode...` | 已证明编码查询；失败映射未证明 |
| 左闭右开有效期 | Dispatcher 边界传递测试 | `appliesLeftClosedRightOpenPositionAndAssignmentPeriods` | 已证明 SQL 边界 |
| 保留状态和 BACKUP | Candidate query/model tests | Repository integration tests | 已证明原始事实完整 |
| 不按顺序选择 | `preservesEveryCandidateAndDoesNotTreatAssignmentOrderAsPriority` | SQL 仍按 assignment ID 稳定排序 | 查询未选人；Resolver 尚未证明 |
| 基础设施异常传播 | Direct/query/dispatcher propagation tests | 未做故障注入 | 单元层已证明 |
| PRIMARY 唯一性 | 无 | 无 | 未实现、必须新增 |
| 三类 ACTIVE 资格聚合 | 无 | 状态映射已由集成测试证明 | 最终规则未实现 |
| BACKUP 不兜底 | 无 Resolver 测试 | 无 | 必须新增 |
| 自审批冲突 | Query 测试只证明未在查询层处理 | 无 | 必须新增 Resolver 测试 |
| 8 类失败映射 | Contract 仅证明枚举存在 | 无 | 生产行为未证明 |
| 成功恰好一人 | Contract 允许一人及多人 | 无 | 必须由实现测试固定 |
| 提交、任务、快照、并发 | 其他模型/Mapper 测试不构成闭环 | 当前 54 项不覆盖 Resolver 提交流程 | 明确不属于本阶段 |

## 9. 问题分级

### BLOCKER

无。当前没有必须先改数据库、契约或迁移才能安全实现 Resolver 的问题。

### HIGH

1. **最终选择策略完全缺失。**证据：全仓库没有 `implements ApproverResolver`。这正是下一阶段的目标，不能把现有 150 项通过解释为已完成。
2. **必须显式禁止顺序选人。**Repository 注释和 SQL 都说明按 assignment ID 排序。如果实现直接取 `candidates.get(0)`，会把数据库顺序变成业务优先级，违反冻结规则。
3. **公共 Success 契约比当前策略宽。**它接受非空多人列表。下一阶段必须以 Resolver 测试保证只返回一个人，不得借 ALL/ANY_ONE 扩展多人。

### MEDIUM

1. **有效期排除诊断不可计数。**SQL 预过滤过期记录，Resolver 看不到排除前集合。正确做法是保持 `UNAVAILABLE`，而不是新增宽查询或报告 0。
2. **解析与提交之间存在状态竞态。**纯 Resolver 读取后组织状态可能变化。下一阶段不解决写入竞态；后续 M2 提交事务必须在明确事务边界内解析并立即冻结。
3. **职责规则需要按 assignment 而非 distinct user 判断歧义。**同一用户通过两个 PRIMARY assignment 出现仍应视为配置歧义，避免掩盖数据问题。
4. **当前关键代码仍未提交。**HEAD 不能单独恢复本次审查所依据的 Resolver 相关资产；应按 M0 计划独立整理，但本次不得提交。

### LOW

1. `approvalMode` 存在于 request，但当前冻结模型不允许它改变选人数量。实现应保留该上下文而不为 ALL/ANY_ONE 增加分支。
2. `DepartmentRecord.status` 是字符串，而候选记录使用 `DepartmentStatus`。固定部门存在但没有候选时，Resolver 只需区分 scope 存在与否；不要在本阶段扩展公共模型。

## 10. 必须先修正的问题

没有需要在进入下一阶段之前单独修改数据库或公共契约的 BLOCKER。实现开始时必须同时落实以下约束，否则不得验收：

- 不使用列表首项、assignment ID、user ID 或 SQL 顺序选人。
- 先按 PRIMARY assignment 数量判定 0/1/多，再对唯一 PRIMARY 判定资格和自批。
- BACKUP 始终不参与初始成功结果，也不兜底。
- DIRECT_USER 不查询岗位或任职。
- 固定部门缺失映射 `SCOPE_NOT_CONFIGURED`，基础设施异常继续传播。
- 所有当前审批模式只返回一个实际审批人。
- 对有效期排除诊断使用 `UNAVAILABLE`，不得提供虚假精确计数。

这些属于下一阶段实现和测试的同步要求，不要求先开一个迁移或契约修改阶段。

## 11. Resolver 最终实现建议边界

### 11.1 应包含

- 新增一个实现 `ApproverResolver` 的 Spring 服务，例如 `DefaultApproverResolver`。
- 复用 `ApproverRuleCandidateDispatcher.lookup`，每次 resolve 只调用一次。
- 分别处理 DirectUser、DepartmentDuty、FixedDepartmentDuty 三种 sealed lookup。
- 生成完整 diagnostics 和结构化成功/失败。
- 对所有冻结分支编写单元测试。
- 增加少量真实 MySQL Resolver 集成测试，验证查询事实到最终结果的组合，而非重复 Mapper 全部用例。

### 11.2 不应包含

- 审批任务、流程实例或节点创建。
- 提交应用服务、幂等记录和事务锁。
- 审批人快照写入、后续节点激活或审批日志。
- 委托、转办、催办或 BACKUP 启用。
- ALL/ANY_ONE 多人会签或或签。
- 企业负责人、金额阈值或未经确认的新规则。
- Controller、前端页面或公开 API 错误响应改造。

## 12. 建议修改的文件

### 12.1 生产文件

- **新增** `code/backend/src/main/java/edu/zju/approval/workflow/approver/DefaultApproverResolver.java`：实现纯解析策略。

在现有契约足够的前提下，不建议修改其他生产文件。如果实现确实发现公共契约不能满足冻结规则，应停止并重新审查，而不是顺手扩充错误枚举。

### 12.2 测试文件

- **新增** `code/backend/src/test/java/edu/zju/approval/workflow/approver/DefaultApproverResolverTests.java`。
- **建议新增** `code/backend/src/test/java/edu/zju/approval/workflow/approver/ApproverResolverIntegrationTests.java`，使用现有真实 MySQL 环境变量门控方式。

测试至少覆盖：DIRECT_USER 不存在/停用/自批/成功；职责无 PRIMARY、仅 BACKUP、多 PRIMARY、唯一 PRIMARY 的三类状态失效、自批和成功；固定部门缺失/停用/成功；同一用户多个 PRIMARY；候选顺序反转；ALL/ANY_ONE 仍只返回一人；基础设施异常传播；diagnostics 的计数状态。

## 13. 不应修改的文件

本阶段不应修改：

- `ApproverResolutionRequest.java`
- `ApproverResolutionResult.java`
- `ApproverResolutionDiagnostics.java`
- `ApproverCandidateLookup.java`
- `ApproverRuleCandidateDispatcher.java`
- `DirectUserCandidateQuery.java`
- `DepartmentDutyCandidateQuery.java`
- `FixedDepartmentScopeQuery.java`
- `ApproverCandidateMapper.xml`
- `DepartmentMapper.xml`
- `V1__init_schema.sql` 至 `V4__complete_course_application_fields.sql`
- workflow write mapper、运行时实体、Controller、前端和现有阶段文档

原因是现有能力已经足够，修改这些文件会扩大范围或把任务创建/持久化提前并入 Resolver。

## 14. 下一阶段编号、目标和验收标准

### 编号依据

仓库现有正式计划只定义 M0–M9，没有定义 `5C-2D-2B` 的子阶段后继编号；全仓库可检索到的 `5C-2D-2B` 仅为 MySQL 验收文档。因此，不存在可从仓库引用的“既定下一编号”。为保持当前局部编号连续，本报告建议将下一阶段标记为：

**`5C-2D-2C：审批人 Resolver 唯一选人实现与验证`**。

该编号是基于现有局部编号的顺序建议，不冒充仓库已经发布的阶段定义；在总计划中它属于 `M0：基线与测试环境` 的审批人解析代码收尾，为后续 `M2：采购最小闭环` 的提交事务提供前置能力。

### 目标

在不改变公共契约和数据库结构的前提下，实现纯 Resolver 策略，完成唯一 PRIMARY、资格、自批、固定 FINANCE scope 和结构化诊断，并用单元测试及真实 MySQL 组合测试证明。

### 验收标准

1. 三类规则全部产生冻结语义规定的 Success/Failure。
2. 成功结果始终且仅包含一名审批人，来源信息正确。
3. BACKUP 在所有初始解析分支中均不被选中。
4. 多 PRIMARY 不受输入顺序、assignment ID 或 user ID 影响，始终返回 `AMBIGUOUS_CANDIDATES`。
5. 用户、部门、岗位 ACTIVE 与左闭右开有效期规则得到验证。
6. DIRECT_USER 不读取任职，固定 FINANCE 不使用申请人部门。
7. 自批不自动兜底，基础设施异常不被转换成业务失败。
8. diagnostics 不伪造有效期排除计数。
9. Resolver 不产生任何数据库写入，也不依赖任务创建或提交流程。
10. 新增测试通过，真实 MySQL 测试实际运行且零跳过；单独归档阶段验收证据。

## 15. 最终决定

允许进入建议阶段 `5C-2D-2C`，但授权范围仅限 Resolver 最终选人实现与验证，结论为 `READY_WITH_LIMITATIONS`。本报告不授权编码，也不授权自动进入任务创建、提交事务、审批快照或多人审批阶段。

## 16. 2026-12-05 全项目复审关闭记录

原审查列出的生产实现缺口已由 `DefaultApproverResolver` 关闭。13 项 Resolver 单元测试和 4 项真实 MySQL 组合测试验证了唯一 PRIMARY、ACTIVE、左闭右开有效期、DIRECT_USER、固定 FINANCE、自批失败、无 BACKUP 回退及多候选失败。后续提交事务在同一业务事务中冻结解析结果，推进阶段从已保存快照创建任务，没有重新解析。

`assignmentEffectivePeriodExcluded=UNAVAILABLE` 仍是如实诊断，不是功能缺陷；公共成功契约保留列表而生产基础路径只生成一人，属于冻结范围。当前结论更新为 `PASS`，证据索引见全项目审计报告。
