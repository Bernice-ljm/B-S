# 6A-2K 部门、用户、角色与系统配置最低要求实施报告

最终状态：`PASS_WITH_LIMITATIONS`

## 1. 结论

本阶段先依据原始任务书和当前代码重新划分管理功能边界，再补齐缺失项。部门管理此前只有注册、模板等场景使用的查询能力，没有管理员列表和写入口；本阶段新增部门列表、创建、基本信息与父部门编辑、启用、受约束停用以及管理页面。用户和角色管理的核心后端与页面已经存在，本阶段没有重写，只补齐用户列表的部门和角色筛选。

没有创建独立系统配置中心。任务书要求系统管理员管理系统配置，但没有列出需要在线修改的具体配置项；V1–V8 也没有通用配置表。当前数据库、Session、附件大小和存储路径等配置来自 `application.yml` 与环境变量，包含部署或敏感边界，不适合通过普通管理 API 修改。将配置写入内存、前端静态数据或借用其他业务表都会伪造持久化语义，因此保留为明确限制。

后端生产编译、部门管理定向契约测试、前端 TypeScript 检查和生产构建通过。真实 MySQL、应用启动和浏览器 E2E 按约束未执行，部门写事务与审计的运行时结果仍需隔离环境验收。

## 2. 实施前 Git 和工作区状态

实施前重新观察结果：

- 分支：`master`。
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`。
- `origin/master`：同一提交。
- ahead / behind：`0 / 0`。
- 暂存区：空。
- `git status --short`：272 条，包含此前阶段的大量修改和未跟踪资产。

本阶段保留了全部已有资产，没有执行 `git add`、`commit`、`push`、`reset`、`checkout`、`restore`、`clean` 或 `stash`。

## 3. 原始课程要求

实际读取的最高优先级材料为：

- `docs/3240105697-李京蔓-中期设计文档-新版PDF/assignment(2026).pdf`；
- `docs/3240105697-李京蔓-中期设计文档-新版PDF/06-企业审批系统中期设计文档-完整版.pdf`。

任务书明确要求：

1. 至少存在研发部、市场部和财务部；V1 已提供三者。
2. 用户可以兼任多个角色，但部门、角色和数据访问范围必须明确。
3. 注册用户的部门归属和高权限角色由管理员确认或授予，客户端不能自授管理员、财务或负责人身份。
4. 系统管理员管理部门、用户、角色、流程模板和系统配置。
5. 管理权限不等于业务正文、票据或审批权限，授权和管理变更需要留痕。

任务书没有要求复杂岗位体系、角色继承、动态权限策略、组织树拖拽或批量调岗。中期设计对审批岗位、版本化规则和部署配置给出更多方案；这些内容只有在支撑任务书必做功能时才作为本阶段依据。

## 4. 实施前功能盘点

### 4.1 部门管理

V1 已有 `departments` 表、父部门外键、唯一 `department_code`、ACTIVE/DISABLED 状态，以及研发、市场、财务三个初始部门。`DepartmentMapper` 支持按 ID、编码和注册可用状态查询。

实施前缺少：

- `/api/admin/departments` 管理接口；
- 管理员部门列表和详情展示；
- 创建、编辑、启用和停用命令；
- 部门写操作的幂等与审计；
- 部门管理前端入口。

因此，实施前结论为 `PARTIAL`，不能仅凭表和查询 Mapper 判定为完整部门管理。

### 4.2 用户管理

现有 `AdminController`、`AdminManagementService`、`AdminUsersView` 和 `AdminUserDetailView` 已提供：

- 用户列表、详情、关键词、状态、部门、角色筛选和服务端分页；
- ACTIVE 用户停用、DISABLED 用户恢复；
- 自操作禁止；
- 停用管理员时撤销 `SYSTEM_ADMIN`，恢复时不恢复该角色；
- 最后一个有效管理员保护；
- 正式部门不可用时禁止恢复；
- 身份审核、注册待确认状态和重新申请兼容；
- 操作幂等、授权版本更新和管理审计。

后端已支持部门和角色筛选，但原用户列表页只显示状态和关键词筛选，属于 `BACKEND_ONLY` 的界面缺口。姓名和邮箱已经由本人资料页及服务端唯一性校验维护；任务书没有要求管理员代改用户资料或密码，本阶段没有增加该权限。

### 4.3 角色管理

V1 固定角色为 `EMPLOYEE`、`DEPARTMENT_MANAGER`、`FINANCE_APPROVER`、`ENTERPRISE_APPROVER` 和 `SYSTEM_ADMIN`。现有实现已提供角色目录、向 ACTIVE 用户授予或撤销已有角色、授权版本递增、服务端管理员复核、幂等与审计。

既有保护包括：

- 管理员不能修改自己的角色；
- `EMPLOYEE` 基础角色不能撤销；
- 最后一个有效 `SYSTEM_ADMIN` 不能撤销；
- 角色状态不可用时拒绝授予；
- 业务角色不自动获得系统管理或业务正文通配权限。

课程只要求管理员管理已有角色归属，没有要求动态创建角色或权限策略平台，结论为 `IMPLEMENTED`。

### 4.4 系统配置

代码中没有系统配置 Controller、Service、管理页面或通用配置表。`application.yml` 中的数据库连接、连接池、Flyway、附件限制、附件路径、Session 和 Cookie 设置均由部署环境控制；其中包含数据库凭据或文件路径边界，不应暴露给前端。

中期设计曾建议 `REIMBURSEMENT_BUDGET_POLICY` 配置，但当前实际代码固定使用 `WARN_ONLY`，V1–V8 没有安全持久化该配置的模型。任务书允许费用类型采用明确预设列表，并没有指定某个必须在线修改的系统配置项。

因此独立系统配置功能结论为 `MISSING_WITH_MODEL_LIMITATION`。本阶段没有用假页面、进程内变量或业务表复用来伪造持久化效果。

## 5. 功能差距矩阵

| 功能 | 实施前 | 本阶段后 | 代码证据与说明 |
| --- | --- | --- | --- |
| 三个基础部门 | IMPLEMENTED | IMPLEMENTED | V1 初始化研发、市场、财务 |
| 部门查询 | PARTIAL | IMPLEMENTED | `AdminController.departments`、`AdminManagementService.listDepartments` |
| 部门创建与编辑 | MISSING | IMPLEMENTED | `/api/admin/departments` POST/PUT；编码、名称、父部门与环检测 |
| 部门启用与停用 | MISSING | IMPLEMENTED | enable/disable 命令；无物理删除接口 |
| 部门层级展示 | BACKEND_ONLY | IMPLEMENTED | 返回 `parentId`/`parentName`，管理页展示和选择父部门 |
| 用户列表、详情、分页 | IMPLEMENTED | IMPLEMENTED | 既有 Admin Service、Controller 和页面 |
| 用户状态与关键词筛选 | IMPLEMENTED | IMPLEMENTED | 既有服务端查询和页面 |
| 用户部门、角色筛选 | BACKEND_ONLY | IMPLEMENTED | 本阶段在 `AdminUsersView` 补前端参数与选择器 |
| 用户停用、恢复 | IMPLEMENTED | IMPLEMENTED | 既有自操作、部门、基础角色及最后管理员保护 |
| 本人基本资料维护 | IMPLEMENTED | IMPLEMENTED | `PATCH /api/auth/me`、`ProfileView`；未扩大为管理员代改 |
| 已有角色查看、授予、撤销 | IMPLEMENTED | IMPLEMENTED | 既有 role API、详情页、幂等与审计 |
| 动态角色/复杂 RBAC | NOT_REQUIRED | NOT_REQUIRED | 任务书未要求，本阶段不实施 |
| 流程模板管理 | IMPLEMENTED | IMPLEMENTED | 6A-2F 已有创建、编辑、版本、发布、启停 |
| 独立系统配置中心 | MISSING | MISSING_WITH_MODEL_LIMITATION | 无明确在线配置项、无 V1–V8 持久化模型；未伪造实现 |
| 管理审计查询 | IMPLEMENTED | IMPLEMENTED | 既有 `admin_audit_logs` 查询和页面 |

## 6. 本阶段部门管理实现

### 6.1 接口

新增接口：

| 接口 | 作用 |
| --- | --- |
| `GET /api/admin/departments` | 状态、编码/名称关键词筛选和分页 |
| `POST /api/admin/departments` | 创建 ACTIVE 部门 |
| `PUT /api/admin/departments/{id}` | 修改编码、名称和父部门 |
| `POST /api/admin/departments/{id}/disable` | 受约束停用 |
| `POST /api/admin/departments/{id}/enable` | 父部门可用时启用 |

没有 DELETE 接口，历史申请和外键引用不会被物理删除。

### 6.2 输入和层级规则

- 部门编码规范化为大写，格式为 2–32 位大写字母、数字或下划线，首字符必须为字母。
- 名称去除首尾空白，长度为 1–100。
- 编码使用现有唯一约束，并在写入前返回受控冲突。
- 父部门必须存在且 ACTIVE。
- 禁止把自身设为父部门。
- 使用 MySQL 8 递归 CTE 检查新父链中是否包含目标部门，防止形成环。
- 列表中的用户数和启用子部门数使用相关子查询，不通过一对多 JOIN 产生重复部门行。

### 6.3 停用保护

停用前检查：

- 正式关联该部门的任何用户；
- ACTIVE 子部门；
- 指向该部门的 PENDING 加入申请；
- 当前有效的 ACTIVE 审批职责。

任一计数非零时返回 `DEPARTMENT_IN_USE`，并在错误详情中给出各阻断计数。历史申请、已处理加入申请和失效审批职责保留，不作为物理删除理由。

### 6.4 并发、幂等和审计

部门写命令沿用管理命令顺序：锁定 `SYSTEM_ADMIN` 角色定义行，锁定 actor 用户，重新验证 ACTIVE 管理员资格，认领幂等记录，再按部门 ID 升序锁定目标和父部门行。所有部门写命令通过同一角色行串行化，避免创建子部门、换父和停用之间互相穿透。

成功事件为 `DEPARTMENT_CREATED`、`DEPARTMENT_UPDATED`、`DEPARTMENT_ENABLED` 和 `DEPARTMENT_DISABLED`。审计保存 USER actor、目标部门、operation ID、before/after 摘要、原因、幂等记录和 request key，不包含密码、令牌或部署配置。

## 7. 用户和角色管理调整

本阶段只修改用户列表页面：

- 新增 ACTIVE 部门筛选；
- 新增固定角色筛选；
- 筛选变化后回到第一页；
- 参数继续交给后端执行数据查询和分页。

用户详情、状态变化、角色授予/撤销、身份审核、最后管理员保护和审计逻辑均已存在，无需重写。管理员仍不能通过普通用户资料接口修改角色或状态，也不能操作自己的角色和账号状态。

## 8. 系统配置裁决

本阶段没有实施独立配置页面，原因如下：

1. 任务书没有指定可在线修改的配置 key、值类型或生效语义。
2. V1–V8 没有配置表、版本或审计关联模型。
3. 当前 `application.yml` 设置主要属于部署配置；把数据库密码、存储路径、Cookie 或 Flyway 设置开放给管理页面会突破安全边界。
4. 修改进程内变量不能跨重启持久化，修改打包资源或宿主文件不适用于 Docker 部署，也无法与 `admin_audit_logs` 原子提交。
5. 复用角色、模板或其他业务表存配置会污染既有模型。

流程模板已经具有完整管理能力，但任务书将模板和系统配置分别列出，报告没有把模板管理伪称为通用配置中心。后续如教师明确要求某个配置项，应先定义小型白名单配置模型、值类型、版本、审计和生效时点，再决定是否增加 Migration。

## 9. 权限与审计检查

- `SecurityConfig` 对全部 `/api/admin/**` 要求 `SYSTEM_ADMIN`。
- 前端写请求通过现有 `csrfHeaders()` 获取 CSRF 头。
- 部门 Service 在取得锁后再次检查 actor 为 ACTIVE 且拥有 ACTIVE `SYSTEM_ADMIN`。
- 客户端请求没有 actor ID，操作者只来自 `CurrentUser`。
- 部门写命令要求原因和幂等 key。
- 用户和角色管理继续保护自操作、基础角色和最后一个有效管理员。
- 管理权限没有扩大申请正文、附件、个人统计或审批任务权限。
- 部门负责人统计仍保持 6A-2J 的结论：审批职责不自动产生长期部门数据读取授权。

## 10. 修改文件

| 文件 | 本阶段修改 |
| --- | --- |
| `code/backend/src/main/java/edu/zju/approval/admin/AdminModels.java` | 增加部门管理响应 DTO |
| `code/backend/src/main/java/edu/zju/approval/admin/AdminManagementException.java` | 增加受控部门错误原因 |
| `code/backend/src/main/java/edu/zju/approval/admin/AdminManagementService.java` | 实现部门查询、创建、编辑、启停、层级校验、幂等和审计 |
| `code/backend/src/main/java/edu/zju/approval/admin/AdminController.java` | 暴露管理员部门 API 和校验 DTO |
| `code/backend/src/main/java/edu/zju/approval/web/GlobalExceptionHandler.java` | 将部门不存在映射为 404 |
| `code/backend/src/test/java/edu/zju/approval/admin/AdminDepartmentManagementContractTests.java` | 增加部门输入、SQL 粒度和 API 身份契约测试 |
| `code/frontend/src/api/admin.ts` | 增加部门 DTO 和管理 API |
| `code/frontend/src/views/admin/AdminDepartmentsView.vue` | 新增部门管理页面 |
| `code/frontend/src/views/admin/AdminUsersView.vue` | 补齐部门和角色筛选 |
| `code/frontend/src/router/index.ts` | 增加部门管理路由 |
| `code/frontend/src/layouts/AppLayout.vue` | 增加管理员部门入口 |
| `docs/6A-2K-department-user-and-system-config-implementation.md` | 本报告 |

admin 目录、路由、布局和 API 文件在本阶段开始前已包含前序未提交内容；本阶段只做增量修改，没有清理或覆盖其他阶段资产。

## 11. 离线验证结果

| 验证 | 方式 | 结果 |
| --- | --- | --- |
| 后端生产打包 | `mvnw.cmd -o "-Dmaven.test.skip=true" package` | PASS；274 个生产源文件编译，jar 生成成功 |
| 部门管理定向测试 | 离线 classpath + `javac` + 本机缓存 JUnit Platform 1.12.2 launcher | PASS；Discovered 5 / Executed 5 / Passed 5 / Failed 0 / Errors 0 / Skipped 0 |
| 全量测试编译 | `mvnw.cmd -o "-DskipTests" package` | BLOCKED；复现既有 7 条历史测试编译错误 |
| 前端 TypeScript | `npm run typecheck` | PASS |
| 前端生产构建 | `npm run build` | PASS；1787 个模块转换，包含部门管理页面产物 |
| MyBatis XML | 解析全部 mapper XML | PASS；11 / 11 可解析 |
| 差异格式 | `git diff --check` | PASS；无空白错误，只有工作区既有 LF/CRLF 提示 |
| Markdown 与编码 | 标题、围栏、UTF-8 replacement character 和行尾空白检查 | PASS；23 个标题、0 个未配对围栏、0 个 replacement character、0 处行尾空白 |

全量测试编译的既有错误仍为：

- `AttachmentTestLauncher` 缺少 JUnit Platform Launcher 编译依赖，6 条；
- `ResourceAuthorizationServiceTests` 调用不存在的 `loadAttachment(long)`，1 条。

本阶段没有修改 `pom.xml`、无关历史测试或依赖配置。定向测试只使用本机缓存，临时测试目录已精确删除。

## 12. V1–V8 Migration 哈希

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

哈希与冻结值一致。本阶段没有修改或执行任何 Migration，没有引入 V9，也没有改变数据库结构。

## 13. 未执行验证和限制

按任务约束未执行：

- MySQL 上的部门创建、唯一冲突、递归 CTE、停用阻断和审计事务；
- 两个管理员并发创建、换父、停用同一部门的锁等待结果；
- HTTP Session、CSRF 和错误响应的实际请求；
- 应用启动、Docker、WSL、Flyway、浏览器 E2E；
- 页面在真实数据、空数据和移动宽度下的交互验收。

系统配置中心仍未完成，原因见第 8 节。部门管理在隔离 MySQL 和浏览器验证前不能描述为运行时验收通过。

## 14. 课程整体完成情况与建议

当前管理端已经具备身份审核、用户查询与状态管理、已有角色分配、部门基础管理、流程模板管理、统计和管理审计。任务书中的用户、部门、角色和模板管理已有前后端入口；独立系统配置仍需教师或产品给出具体配置项后再设计持久化语义。

最终集成验收应优先执行：

1. 在隔离 V1–V8 MySQL 上验证部门事务、幂等、审计、唯一约束和并发锁序。
2. 执行管理员与普通用户的 HTTP 越权负向测试。
3. 浏览器验证部门管理、用户筛选、角色管理及错误提示。
4. 从空环境复验 Docker Compose、演示数据、附件持久化和重启后查询。
5. 完成课程实验报告、使用说明、Git 信息和演示视频。
6. 若必须提供独立系统配置，先向教师确认至少一个具体、非敏感、需要在线持久化的配置项；确认前不创建通用配置平台。
