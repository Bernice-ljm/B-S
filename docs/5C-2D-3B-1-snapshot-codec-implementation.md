# 5C-2D-3B-1 Workflow Snapshot 契约与 Codec 实现报告

## 1. 结论

原执行结论：`PASS_WITH_LIMITATIONS`。

当前复审结论（2026-12-05）：`PASS`。

本阶段已经实现实例级 `definition_snapshot` 和节点级 `rule_snapshot` 的 schemaVersion 1 对象契约、严格 Codec、规范化 JSON、SHA-256 摘要及单元测试。当前固定流程、自定义模板、三种现有审批规则、全部现有审批模式和条件 AST 均可序列化、反序列化并形成稳定 JSON；无效结构不会回退到模板、默认规则、空列表或 `{}`。

限制来自测试环境：完整后端测试命令执行成功，但 58 项依赖 `STAGE2A_TEST_DB_URL` 的真实 MySQL 测试按既有条件跳过。本阶段按任务边界未启动 Docker、未连接数据库、未执行 Flyway，因此不能把这些跳过项计为通过，也不能据此声称数据库存储和历史迁移已经验证。

## 2. 实现范围

本阶段只新增 Snapshot 源码、对应单元测试和本报告。没有修改现有领域规则、Resolver、MyBatis、Migration、数据库配置或工作流运行时状态机。

新增文件：

- `code/backend/src/main/java/edu/zju/approval/workflow/snapshot/SnapshotCodecException.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/snapshot/WorkflowDefinitionSnapshot.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/snapshot/WorkflowNodeRuleSnapshot.java`
- `code/backend/src/main/java/edu/zju/approval/workflow/snapshot/WorkflowSnapshotCodec.java`
- `code/backend/src/test/java/edu/zju/approval/workflow/snapshot/WorkflowSnapshotCodecTests.java`
- `docs/5C-2D-3B-1-snapshot-codec-implementation.md`

没有新增依赖，也没有修改 `pom.xml`。Codec 使用 Spring 已有的 `ObjectMapper`，构造时复制其配置，再增加重复字段检测、BigDecimal 读取和 JSON 嵌套深度限制。这样既复用项目统一 Jackson 模块，也避免改变全局 ObjectMapper。

## 3. Snapshot schemaVersion 1

### 3.1 实例级 definition snapshot

`WorkflowDefinitionSnapshot` 直接复用当前 `WorkflowPlanDefinition`，只补充提交时统一的 `effectiveAt`。JSON字段为：

| 字段 | 来源与语义 |
| --- | --- |
| `schemaVersion` | 固定为整数1 |
| `businessType` | `ApplicationType` |
| `source` | 固定版本引用或模板版本引用 |
| `effectiveAt` | canonical ISO-8601 UTC `Instant` |
| `conditionFields` | 条件字段 key/type/required，按fieldKey排序 |
| `nodes` | `WorkflowNodeDefinition`有序数组 |

固定来源保存 `fixedWorkflowVersionKey`；模板来源保存 `templateId`、`templateVersionId` 和 `versionNo`。每个节点保存稳定节点引用、顺序、名称、审批模式、完整审批规则和规范化条件文档。模板 ID或版本 ID只是来源证据，不能代替节点和规则内容。

### 3.2 节点级 rule snapshot

`WorkflowNodeRuleSnapshot` 保存：

- `schemaVersion`；
- 完整 definition 的 `definitionHash`；
- 节点定义的 `nodeDefinitionHash`；
- 流程来源；
- 节点引用、顺序、名称和审批模式；
- 完整审批规则；
- 规范化条件 AST；
- 本次提交的 `conditionResult`。

节点快照可单独反序列化和审计。它不含 definition 的 `conditionFields`，因此独立读取时严格检查条件文档版本、节点类型、字段形状、复合节点、比较值形状和复杂度，并保留原 AST；字段数据类型与操作符矩阵的完整校验由实例 definition 中的 `conditionFields` 完成。Codec 不根据字符串或数值猜测 DATE、DATETIME、TEXT、INTEGER或DECIMAL业务类型。

### 3.3 当前支持的封闭类型

流程来源：

- `FIXED`
- `TEMPLATE`

节点引用：

- `FIXED_NODE`
- `TEMPLATE_NODE`

审批规则：

- `APPLICANT_DEPARTMENT_DUTY(dutyKey)`
- `FIXED_DEPARTMENT_DUTY(departmentCode,dutyKey)`
- `DIRECT_USER(userId)`

条件 AST：

- `ALWAYS`
- `ALL_OF`
- `ANY_OF`
- `COMPARISON(field,operator,value)`

审批模式沿用 `SINGLE / ALL / ANY_ONE`。本阶段没有新增业务字段、规则类型或审批语义。

## 4. Codec 实现与错误策略

`WorkflowSnapshotCodec` 提供以下入口：

- `freezeDefinition(definition,effectiveAt)`
- `writeDefinition(snapshot)`
- `readDefinition(json)`
- `definitionHash(snapshot)`
- `freezeRule(definitionSnapshot,node,conditionResult)`
- `writeRule(snapshot)`
- `readRule(json)`

序列化使用显式类型分派，没有启用任意多态反序列化。对象键按字典序输出，数组保持业务顺序，十进制去除无意义尾零，时间使用 canonical UTC instant。摘要格式为 `sha256:` 加64位小写十六进制。

严格读取包括：

1. 开启 JSON重复字段检测。
2. 根节点必须是对象；空文本和损坏 JSON 明确失败。
3. 每一级对象必须与允许字段集合完全相等，未知和缺失字段均失败。
4. `schemaVersion`必须是整数1；未来版本当前明确拒绝。
5. 枚举、来源类型、节点引用和审批规则使用封闭分派；未知类型明确失败。
6. definition 复用 `WorkflowDefinitionValidator`和`ConditionExpressionParser`验证业务类型、连续顺序、来源一致性、条件字段、操作符和值类型。
7. rule 读取后重新计算 `nodeDefinitionHash`，内容被修改时返回摘要不匹配。
8. `freezeRule`要求节点属于冻结 definition，防止拼入其他模板节点。

`SnapshotCodecException` 将失败分为：

- `JSON_FORMAT`
- `SCHEMA_VERSION`
- `STRUCTURE`
- `UNSUPPORTED_TYPE`
- `SEMANTIC_VALIDATION`
- `HASH_MISMATCH`

异常不会转换成空快照，也不会触发模板查询。Codec不依赖 Repository、Resolver或数据库。

## 5. 测试覆盖和执行结果

### 5.1 新增测试

命令：

```text
mvnw.cmd -Dtest=WorkflowSnapshotCodecTests test
```

结果：

- Tests run：9
- Failures：0
- Errors：0
- Skipped：0
- BUILD SUCCESS

覆盖内容包括：

- 固定采购流程与多节点顺序；
- 模板流程来源和模板节点引用；
- `SINGLE / ALL / ANY_ONE`；
- 三种现有审批规则；
- `ALWAYS / ALL_OF / ANY_OF / COMPARISON`；
- definition和rule的对象→JSON→对象→JSON稳定性；
- definition及节点摘要；
- 模板替换不会改变已经生成的JSON；
- 空、损坏、重复字段、缺少版本、不支持版本；
- 未知规则、缺少规则字段、额外字段、字段类型错误、空规则；
- 非法条件类型、来源与节点引用不一致；
- rule内容篡改、未知字段、未知条件类型；
- 外部节点和非canonical时间。

第一次新增测试运行出现3项断言失败。原因是 `JsonConditionRuleSource` 以原始JSON字符串参与record相等判断，而规范化会调整空白、对象键顺序、十进制尾零和日期时间的等价文本。实现生成的第二次JSON已稳定，业务语义没有丢失。测试随后改为比较业务字段并单独验证第二次JSON完全一致；未放宽Codec输入验证。最终新增测试9/9通过。

### 5.2 相关流程定义、条件和Resolver回归

命令：

```text
mvnw.cmd -Dtest='edu.zju.approval.workflow.definition.**.*Tests,edu.zju.approval.workflow.approver.*Tests,edu.zju.approval.workflow.snapshot.*Tests' test
```

结果：

- Tests run：97
- Failures：0
- Errors：0
- Skipped：14
- 实际执行通过：83
- BUILD SUCCESS

14项跳过来自需要真实MySQL环境变量的既有集成测试，不能计为通过。

### 5.3 完整后端测试

命令：

```text
mvnw.cmd test
```

结果：

- Tests run：176
- Failures：0
- Errors：0
- Skipped：58
- 实际执行通过：118
- BUILD SUCCESS

58项跳过均由既有真实数据库测试启用条件造成。本阶段没有提供 `STAGE2A_TEST_DB_*`，也没有连接数据库。测试日志另有Mockito动态加载Java agent的未来兼容性警告，不影响本轮结果，也不是Snapshot实现引入的失败。

## 6. 设计与源码差异处理

3A报告冻结的是新契约，当前源码原先没有 Snapshot value object、codec、canonical hash 或实例级快照列。本阶段补齐前三项，不创建数据库列。

当前 `ConditionRuleSource` 对模板条件保存原始 JSON字符串，因此对象本身的record相等不代表语义相等。Codec在写入时通过已有严格Parser转成AST再规范化；往返验收以领域字段和稳定JSON为准，不承诺保留原始空白、对象键顺序、十进制尾零或等价日期时间文本。

rule snapshot包含definition hash，但独立读取时没有完整definition文档，因而只能验证hash格式和节点自身hash。下一阶段持久化或提交服务必须把rule与对应definition一起校验，才能证明 `definitionHash`确实指向该实例定义。

## 7. 对3B-2的依赖

### 7.1 Migration依赖

后续Migration需要：

- 在 `workflow_instances` 增加 `definition_snapshot JSON`；
- 增加 `definition_snapshot_hash CHAR(71)`；
- 继续使用节点现有 `rule_snapshot JSON`；
- 在收紧NOT NULL前执行3B-0要求的历史实例检查。

本阶段没有解决历史数据兼容。目标数据库仍为 `NOT_VERIFIED`；不能用当前Codec生成的空值或当前模板内容替代历史事实。

### 7.2 Mapper依赖

创建型Mapper应把Codec输出作为不可变字符串写入MySQL JSON列，并显式使用 `CAST(... AS JSON)` 或项目一致的JSON绑定方式。Mapper不应重新拼装JSON，也不应查询模板补字段。写入前应验证：

- definition hash与JSON一致；
- rule由同一definition生成；
- rule的definitionHash等于实例hash；
- nodeDefinitionHash与节点投影一致；
- 节点关系列与rule投影一致。

读取路径应调用严格Codec；不支持版本或损坏数据应暴露明确错误，不能回退当前模板。

### 7.3 提交服务依赖

提交服务需在同一权威 `effectiveAt` 下调用 `freezeDefinition`，再从该快照为每个节点调用 `freezeRule`。Resolver仍只负责选人，不承担Snapshot序列化或数据库写入。

## 8. 未解决事项

- 实例级数据库列和Mapper尚未实现。
- definition/rule/关系型assignee的一致写入尚未实现。
- 目标数据库历史实例、多审批人和日志关系仍未核验。
- 已发布模板的数据库级不可变保护尚未实现；新快照本身不依赖模板，但模板管理仍需后续限制原位修改。
- Snapshot未接入提交事务，因此当前只有Codec层保证，没有数据库原子性或并发证据。
- schemaVersion 1是当前唯一可读版本；未来版本必须新增显式reader，不得改变版本1语义。

## 9. Git与工作区保护

实施前基线：

- 分支：`master`
- HEAD与`origin/master`：`dec30d5448a19316efe840691c8e5cd2182d9716`
- 暂存区：空
- `git status --short`：61项

本阶段没有执行reset、clean、checkout、stash、add、commit或push。原有61项工作区状态保留；本阶段只新增第2节列出的6个文件。Maven正常刷新 `target/`，该目录不作为源码变更归档。

## 10. 阶段判断

Codec层验收项已经满足：契约明确、现有类型完整覆盖、条件AST可往返、无效输入明确失败、没有模板回退，新增测试和可执行的相关回归均通过。

由于58项真实数据库测试当时未执行，原执行状态保持 `PASS_WITH_LIMITATIONS`。下一阶段可以开始受控的Migration历史数据门与创建型Mapper设计，但不能自动执行Migration、连接历史数据库或进入提交服务实现。

## 11. 2026-12-05 全项目复审关闭记录

原结论中的 58 项真实数据库跳过已由 3B-2、3B-3、3C、4、5 及本轮审计补齐。最新全量运行在 MySQL 8.4.13 中执行 205 项，0 跳过；Codec、V5 Snapshot 持久化、提交冻结和后续按冻结数据推进均在回归范围内。V7 进一步保证已发布模板不能改变既有定义来源。

没有发现静默回退到当前模板、空对象或默认规则的路径。本阶段当前结论更新为 `PASS`；未知历史数据库兼容性仍由 LIM-006 独立跟踪。
