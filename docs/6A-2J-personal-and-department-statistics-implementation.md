# 6A-2J 个人统计与部门负责人授权统计实施报告

最终状态：`PASS_WITH_LIMITATIONS`

## 1. 结论

本阶段完成了个人申请、个人待办和个人已办统计，并新增普通 ACTIVE 用户可访问的个人统计页面。统计数据由后端针对当前认证用户直接聚合，不接受客户端 `userId` 或 `departmentId`，也不从前端列表数据推算。

部门负责人统计没有实施。现有设计明确把 `approval_positions` 和 `position_assignments` 限定为工作流审批职责与候选人任期，没有赋予长期部门数据读取权；系统角色和普通组织岗位也不能自动映射为这一权限。在缺少明确授权契约且本阶段禁止修改数据库结构的条件下，开放部门统计会扩大数据访问范围。

后端生产编译、个人统计定向测试、前端 TypeScript 检查和生产构建均通过。按任务约束未连接真实 MySQL、未启动应用、未执行浏览器 E2E，因此最终状态不能判定为 `PASS`。

## 2. 实施前 Git 与工作区状态

实施前重新观察到：

- 分支：`master`。
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- `origin/master`：同一提交。
- ahead / behind：`0 / 0`。
- 暂存区：空。
- `git status --short`：270 条，包含此前阶段留下的大量修改和未跟踪资产。

本阶段没有清理、覆盖或移动这些资产，也没有执行 `git add`、`commit`、`push`、`reset`、`checkout`、`restore`、`clean` 或 `stash`。

## 3. 课程要求与实施范围

实际读取的最高优先级材料为：

- `docs/3240105697-李京蔓-中期设计文档-新版PDF/assignment(2026).pdf`；
- `docs/3240105697-李京蔓-中期设计文档-新版PDF/06-企业审批系统中期设计文档-完整版.pdf`。

任务书要求个人申请和待办统计，并要求负责人在权限范围内查看本部门申请数量、状态分布和审批通过金额；统计需要明确时间、状态和金额口径，并提供图表或直观展示。6A-2H 已提供 `SYSTEM_ADMIN` 全局统计，但没有个人统计，也没有可验证的部门负责人统计授权范围。6A-2I 已补齐本人申请、有效待办和本人已办查询，本阶段以相同数据主体和状态条件建立聚合口径。

本阶段没有修改申请生命周期、审批人解析、任务快照、业务状态或历史数据。

## 4. 现有统计能力与本阶段差距

6A-2H 的 `GET /api/admin/statistics` 提供全局申请、业务类型、审批任务、部门、已通过金额和月趋势统计，并在服务端再次校验 ACTIVE `SYSTEM_ADMIN`。该接口面向系统管理统计，不能作为普通用户个人统计入口，也不能作为部门负责人的无约束查询入口。

本阶段新增 `GET /api/statistics/me`：

- Security 配置只允许已认证请求；`AccountStatusFilter` 继续阻止 PENDING_CONFIRMATION 和失效 Session 访问该路径。
- Controller 只从 `CurrentUser` 读取 actor ID。
- 请求不包含身份、部门或授权范围参数。
- 管理员调用此接口时也只获得自己的统计，不会因 `SYSTEM_ADMIN` 扩大个人接口范围。

## 5. 部门负责人授权裁决

### 5.1 代码和设计证据

现有 V1 表结构确实包含：

- `approval_positions`：部门、职责 key、状态和有效期；
- `position_assignments`：审批职责任职人、PRIMARY/BACKUP 和任期。

`ApproverCandidateMapper` 与 `DefaultApproverResolver` 使用这些关系解析未来工作流节点的审批候选人。该调用链证明的是审批职责，不是部门统计读取权。

设计契约进一步明确：

- `docs/6A-1C-design-contract.md` 第 2、5、7 节规定审批职责只产生未来审批候选语义，不产生管理员权限或普通组织岗位权限；当前课程范围不增加“本部门/下属部门”业务数据权限。
- `docs/6A-1B-design-contract.md` 第 1、7 节规定 `DEPARTMENT_MANAGER` 等业务角色的授予不创建审批岗位，`SYSTEM_ADMIN` 也不自动获得业务正文、附件、统计或审批额外访问权。
- 6A-2H 已记录当前模型尚未形成可靠的“可统计部门集合”授权契约。

因此，审批职责、业务角色、用户当前部门、历史审批记录和前端传入部门 ID 均不能单独作为部门统计授权来源。

### 5.2 本阶段边界

本阶段未新增部门统计 API、路由或菜单，没有让普通用户读取任何部门聚合数据。个人统计 SQL 也不包含部门范围条件或部门聚合。

后续最小设计需要先明确：授权来源、可访问部门集合、多部门关系、有效期和状态、撤权时点、审计记录，以及查询层统一强制范围。该设计可能需要新的权限语义或持久化关系，不能在禁止 Migration 的 6A-2J 中自行实现。

## 6. 个人统计定义

### 6.1 个人申请

统计对象是 `applications` 中 `applicant_id = 当前认证用户 ID` 的唯一申请行：

| 指标 | 口径 |
| --- | --- |
| 总数 | 当前用户全部现存申请，单个申请只计一次 |
| 草稿 | `status = DRAFT` |
| 已提交 | `submitted_at IS NOT NULL`，不使用 `created_at` 替代 |
| 审批中 | `status = IN_APPROVAL` |
| 已完成 | 当前状态模型没有独立 COMPLETED；使用 `APPROVED`，响应同时保留 `approved` 与说明明确的 `completed` |
| 已驳回 | `status = REJECTED` |
| 已撤回 | `status = WITHDRAWN` |
| 业务类型 | PROCUREMENT、TRAVEL、REIMBURSEMENT、CUSTOM；缺失类型补零 |

草稿没有提交时间，统计实现没有伪造该字段。当前结构对草稿删除采用物理删除，已删除记录不会进入统计。

### 6.2 个人待办

统计单位是一条当前有效审批任务。查询条件与 6A-2I 工作台一致：

1. `workflow_node_tasks.assignee_id` 等于当前用户；
2. task 为 `PENDING` 且 `acted_at IS NULL`；
3. node 和 instance 均为 `PENDING`；
4. application 为 `IN_APPROVAL`；
5. `workflow_instances.current_node_id` 等于该 task 所属 node。

返回待办总数、业务类型分布和真实 `node_name` 分布。每条 task 只连接一个 node、instance 和 application，不连接一对多审批日志或附件，因此不会因 JOIN 重复计数。

### 6.3 个人已办

统计单位是一条由当前用户实际处理的 task：

- `assignee_id = 当前用户 ID`；
- task 状态为 `APPROVED` 或 `REJECTED`；
- `acted_at IS NOT NULL`。

返回处理总数、通过数、驳回数和业务类型分布。多节点流程中，同一用户实际处理多个任务时按任务分别计数；申请终态不能替代个人处理记录。

## 7. 前端展示

新增 `/statistics/me` 页面和“个人统计”导航入口。页面直接请求后端统计接口，展示：

- 申请总数、草稿、已提交、审批中、已完成和已驳回指标卡；
- 个人待办总数；
- 个人已办总数、通过数和驳回数；
- 申请类型、申请状态、待办业务类型和待办节点的 CSS 条形图；
- 加载、空数据、失败和手动刷新状态。

页面复用 Vue 3、TypeScript、Element Plus 和现有 CSS 图表方式，没有增加第三方依赖。普通 ACTIVE 用户可看到个人统计；现有管理员全局统计入口仍只对 `SYSTEM_ADMIN` 显示。页面没有部门统计入口。

## 8. 修改文件

| 文件 | 本阶段修改 |
| --- | --- |
| `code/backend/src/main/java/edu/zju/approval/statistics/PersonalStatisticsModels.java` | 新增稳定的个人统计响应模型 |
| `code/backend/src/main/java/edu/zju/approval/statistics/PersonalStatisticsService.java` | 新增申请、有效待办和真实已办的只读服务端聚合 |
| `code/backend/src/main/java/edu/zju/approval/statistics/PersonalStatisticsController.java` | 新增无客户端身份参数的 `/api/statistics/me` |
| `code/backend/src/main/java/edu/zju/approval/config/SecurityConfig.java` | 将个人统计 GET 端点限定为已认证访问 |
| `code/backend/src/test/java/edu/zju/approval/statistics/PersonalStatisticsContractTests.java` | 新增个人隔离、任务口径、补零和 API 参数契约测试 |
| `code/frontend/src/api/statistics.ts` | 新增个人统计 DTO 和 API 调用 |
| `code/frontend/src/views/PersonalStatisticsView.vue` | 新增个人统计页面和图表 |
| `code/frontend/src/router/index.ts` | 新增个人统计路由 |
| `code/frontend/src/layouts/AppLayout.vue` | 新增 ACTIVE 用户个人统计导航 |
| `docs/6A-2J-personal-and-department-statistics-implementation.md` | 本报告 |

统计目录和若干前端文件在本阶段开始前已包含前序未跟踪或未提交内容；以上修改是在现状上增量完成，没有覆盖前序功能。

## 9. 测试与构建结果

| 验证 | 命令或方式 | 结果 |
| --- | --- | --- |
| 后端生产打包 | `mvnw.cmd -o "-Dmaven.test.skip=true" package` | PASS；274 个生产源文件已成功编译并生成 jar |
| 个人统计定向测试 | 离线生成测试 classpath，`javac` 只编译本阶段测试，使用本机缓存 JUnit Platform 1.12.2 launcher 执行 | PASS；Discovered 5 / Executed 5 / Passed 5 / Failed 0 / Errors 0 / Skipped 0 |
| 全量测试编译 | `mvnw.cmd -o -DskipTests package` | BLOCKED；复现既有 7 条测试编译错误，本阶段代码不在错误列表中 |
| 前端 TypeScript | `npm run typecheck` | PASS |
| 前端生产构建 | `npm run build` | PASS；1783 个模块转换，包含个人统计页面产物 |
| MyBatis XML | PowerShell XML 解析全部 mapper | PASS；11 / 11 可解析 |
| 差异格式 | `git diff --check` | PASS；无空白错误，仅显示工作区既有 LF/CRLF 提示 |
| Markdown 与文本编码 | 标题、围栏、UTF-8 replacement character、行尾空白检查 | PASS；18 个标题、0 个未配对围栏、0 个 replacement character、0 处行尾空白 |

全量测试编译的既有错误为：

- `AttachmentTestLauncher` 引用当前测试编译依赖中不存在的 JUnit Platform Launcher 类型，共 6 条；
- `ResourceAuthorizationServiceTests` 调用不存在的 `loadAttachment(long)`，共 1 条。

本阶段没有修改 `pom.xml`、上述历史测试或依赖配置来绕过错误。定向测试只临时使用本机 Maven 缓存，未下载或安装依赖；临时测试目录在执行后已精确删除。

## 10. Migration 完整性

本阶段没有修改或执行 Migration。最终 SHA-256 为：

| Migration | SHA-256 |
| --- | --- |
| V1 | `64AEABB2CE11ADCF953827A7C3AD4F7F04251D7CC3F6019065F9C623BDD92E93` |
| V2 | `A816C16CF9DB9C9E09098E2A61E2034DBB4CA1EB6F1297E1587523EAC111A664` |
| V3 | `432F697724B60EF0F323BC7E7DBE9D06ECEC4D40E089DE3E431307AA19BE4BD7` |
| V4 | `0B2573004227DD1DFB583AE74C66B6B1805EA8F4678DDCF49CD3CFB73C97F073` |
| V5 | `B48E02AE446DAD34AAAA4F945B03FE9A6D1C5DFD0E161D79CCC4D7E73BF0C76F` |
| V6 | `E55556556D05BB2984FB70616822AE4EC1B739ECB49F6381D62D92A6ECCE0791` |
| V7 | `9C9370847960CA2A79D5D693B2880C808BF9565AF91EEB5CD1CCCFC447C08FF4` |
| V8 | `A86B7FB5F9A2B3AF8D6624B0FD43B416C88CEACB211257093DB32CCE9D8CB2FD` |
| V9 | `EC36E5F2F6C3EE9BB208BEDA9705EEB0DE9F3F4DFE995BA4477986F6DB057D7C` |

普通课程构建仍以 V1–V8 为边界；V9 仅做哈希核验，没有引入或执行。

## 11. 未执行验证与限制

按任务约束，本阶段未执行：

- 真实 MySQL 聚合结果和 SQL 执行计划；
- HTTP Session 下的完整接口响应；
- 应用启动、Docker、WSL、Flyway 和任何数据库写操作；
- 浏览器 E2E、响应式布局和真实空数据交互；
- 部门负责人统计，因为现有模型没有明确的数据读取授权语义。

静态和单元验证不能替代真实数据库及浏览器验收。上线或演示前仍需在隔离 V1–V8 MySQL 中核对个人统计与 6A-2I 列表总数，并验证不同用户、管理员和 PENDING_CONFIRMATION 账号的 HTTP 数据隔离。

## 12. 最终 Git 状态与下一阶段建议

最终检查时：

- 分支、HEAD、`origin/master` 和 ahead/behind 均未变化；
- 暂存区仍为空；
- 未提交、未推送；
- 未修改 Migration、数据库结构或环境配置；
- 未启动 Docker、WSL、MySQL 或应用。

6A-2K 若继续补课程功能，应优先依据任务书盘点部门管理、系统配置、最终演示与部署资料等剩余最低要求。部门统计若仍是必做项，下一步应先形成一个小范围、可审计的部门数据读取授权契约，再决定是否需要持久化变更；不能直接复用审批职责或业务角色扩大读取范围。
