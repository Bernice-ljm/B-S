# 当前实现与课程任务书对照说明

> 版本口径：当前工作树；本文件与 `assignment(2026).pdf` 和当前源码共同使用。最终演示截图尚待按 `screenshot-catalog.md` 在最终部署环境中采集。
>
> 证据口径：代码级回归、历史隔离环境验收和页面截图分别标注，不把未运行的 MySQL 集成测试、未复跑的 Playwright 或文本摘要写成新的真实运行证据。

## 1. 系统目标与范围

系统实现企业内部采购、差旅、报销和自定义审批。用户提交业务数据后，服务端根据流程定义、部门岗位和审批人规则创建审批实例与待办；审批记录、附件、通知、统计和管理审计均保存到 MySQL。

课程任务书要求的基础能力与当前实现的对应关系如下。

| 任务书能力 | 当前实现 | 实现位置或交付证据 |
| --- | --- | --- |
| 注册、登录、退出、个人资料 | 注册申请、会话登录、注销、个人资料和头像上传/删除 | `auth`、`user` 模块；`ProfileView.vue` |
| 用户、部门与角色 | 多部门树、账号启停、角色授予/撤销、分层身份审核、管理审计 | `admin`、`organization` 模块；权限树文档 |
| 采购申请 | 采购明细、供应商报价、预算、线上购买链接和截图双证据 | `ProcurementApplication*`、`SubmissionDraftValidator` |
| 差旅申请 | 行程、出发地/目的地、日期、同行人、交通方式、预算和关联报销 | `TravelApplication*` |
| 报销申请 | 多费用项、精确金额合计、票据、无票例外、来源关联、复制重提来源 | `ReimbursementApplication*`、`item_receipts` |
| 自定义流程 | 管理界面创建模板、字段、顺序节点、版本、发布、启停；员工按已发布模板提交 | `WorkflowTemplate*`、管理端模板页面 |
| 审批与历史 | 草稿、提交、通过、驳回、撤回、复制重提、审批日志、流程快照 | `workflow`、`application` 模块 |
| 通知与统计 | 持久化站内通知、未读数量、待办、已办、个人/部门/管理统计 | `notification`、`statistics` 模块 |
| 附件与部署 | 类型及签名校验、访问授权、Compose、Flyway、Dockerfile 构建边界 | `attachment`、`code/docker-compose*.yml` |

## 2. 技术设计与代码分层

前端为 Vue 3、TypeScript、Vite 和 Element Plus 单页应用。Nginx 提供静态文件，并把同源 `/api` 请求转发至后端。后端使用 Java 21、Spring Boot、Spring Security、MyBatis 和少量职责明确的 `JdbcTemplate` Repository；MySQL 保存持久化状态，Flyway 管理数据库版本。

```mermaid
flowchart LR
  B[浏览器 / Vue 3] --> N[Nginx]
  N -->|/api| S[Spring Boot]
  S --> SEC[Session、CSRF 与服务端授权]
  S --> APP[申请、审批、管理服务]
  APP --> DB[(MySQL)]
  APP --> FS[受控附件存储]
  APP --> OCR[Tesseract OCR]
  F[Flyway migrator] --> DB
```

后端按职责组织：`auth` 处理认证和资料；`user`、`organization`、`role` 保存身份组织数据；`application` 保存四类申请与草稿；`workflow` 负责定义解析、提交、任务、日志和快照；`admin` 负责用户、部门、身份审核、模板、审计和有限系统配置；`attachment`、`notification`、`statistics`、`receipt.ocr` 分别处理横切业务。

当前重构后的模板写侧通过构造器注入 `WorkflowTemplateDefinitionValidator`、`WorkflowTemplateDefinitionRepository`、`WorkflowTemplateDefinitionService`、`WorkflowTemplateAuthorization`、`WorkflowTemplateCommandJournal` 和 `WorkflowTemplateViewReader`。命令服务保持事务编排，定义读写、审计/幂等与视图读取由协作对象承担。部门创建、修改和启停已下沉到 `AdminDepartmentRepository`，命令服务继续保留授权、锁定顺序、幂等和审计编排。

## 3. 身份、角色、岗位与数据范围

角色决定能访问的管理功能；审批岗位决定某个流程节点的实际处理人。拥有 `DEPARTMENT_MANAGER` 或 `FINANCE_APPROVER` 角色本身不会自动获得全部待办，系统仍要求该用户是当前节点快照中的审批人或有效委托代理人。

| 身份 | 可执行操作 | 数据与边界 |
| --- | --- | --- |
| `EMPLOYEE` | 注册申请、登录、维护资料、创建/编辑草稿、提交、撤回、复制重提、查看本人通知与统计 | 仅访问本人申请及有权限附件；不能自批 |
| `DEPARTMENT_MANAGER` | 处理分配给本人的部门负责人节点、查看受限部门统计 | 不因角色名称越过 task 分配或跨部门读取业务正文 |
| `FINANCE_APPROVER` | 处理分配给本人的财务节点 | 不获得用户、部门或模板管理权限 |
| `ENTERPRISE_APPROVER` | 处理分配给本人的企业级节点 | 不获得系统管理权限 |
| `DEPARTMENT_ADMIN` | 审核正式所属部门的普通身份申请 | 不能审核其他部门、部门管理员或总系统管理员申请 |
| `SYSTEM_ADMIN` | 管理普通用户、部门、业务角色、模板、有限系统配置、审计和组织级身份审核 | 不能治理 `ROOT_ADMIN`，不能授予、撤销或停用其他 `SYSTEM_ADMIN` |
| `ROOT_ADMIN` | 审核总系统管理员申请；治理系统管理员；管理组织树、用户目录和管理审计 | 不作为普通业务审批的越权入口；不能通过普通管理接口修改自身角色 |

部门负责人解析遵循“本部门岗位优先、未配置时向父部门逐级继承”的规则。子部门一旦配置该岗位，即使配置失效也不会跳过到父部门，提交会返回明确错误，避免把任务交给错误人员。

## 4. 四类申请与审批路径

### 4.1 采购

采购申请包含标题、原因、期望到货日期、预算、采购明细、供应商报价和选择理由。每条采购明细包含名称、规格、数量、单位、预计单价和金额。线上报价在提交时要求同时提供 HTTP(S) 购买链接与 JPEG/PNG 截图；采购链接或审批人不能由客户端绕过服务端校验。

默认采购流程使用申请人部门负责人节点。流程定义可以增加财务或企业级节点；每个节点的实际处理人由服务端解析并冻结。

![图 4-1 采购申请真实系统页面：采购明细、报价和预算信息](media/S01-purchase-application.png)

### 4.2 差旅

差旅申请保存出发地、目的地、开始/结束日期、出差目的、同行人员、交通方式、预算和补充附件。结束日期不得早于开始日期，金额不得为负数。获批差旅可以被本人后续报销选择，报销详情显示关联来源。

![图 4-2 差旅申请真实系统页面](media/S02-travel-application.png)

### 4.3 报销

报销申请由多个费用项组成，服务端重新计算总额，不以客户端传入合计决定审批路径。费用项保存类型、日期、用途、金额和票据；票据支持 JPEG、PNG、PDF，上传、预览和下载都再次检查申请访问权。无票支出必须选择例外并填写原因。报销可关联本人已批准的采购或差旅申请；复制重提来源单独记录，不会覆盖业务来源。

默认路径为“部门负责人 → 财务审批人”。财务节点突出无票例外和票据资料，但财务角色不会自动得到所有报销数据。

![图 4-3 报销申请真实系统页面：费用明细和票据资料](media/S03-reimbursement-application.png)

### 4.4 自定义申请

系统管理员可以创建请假、用章或设备借用等模板。模板包含名称、说明、适用部门、版本和状态；表单支持单行文本、多行文本、数字/金额、日期、单选和附件。草稿模板可编辑；发布前检查字段标识、校验规则、条件引用、节点完整性和审批人规则。已发布版本不可直接改写，修改应创建新草稿版本。

## 5. 审批生命周期与一致性设计

```mermaid
stateDiagram-v2
  [*] --> DRAFT
  DRAFT --> IN_APPROVAL: 提交并创建首个待办
  IN_APPROVAL --> APPROVED: 最后节点通过
  IN_APPROVAL --> REJECTED: 任一有效节点驳回
  IN_APPROVAL --> WITHDRAWN: 申请人撤回
  REJECTED --> DRAFT: 复制为新申请后修改
  WITHDRAWN --> DRAFT: 复制为新申请后修改
```

提交时系统保存流程定义、节点规则与审批人快照。后续模板、部门岗位或用户资料变化不会重算已经提交实例的审批路径。实例仅在前一节点完成后激活下一节点；审批动作在同一事务中更新 task、节点、实例、申请、审批日志、通知和幂等结果。

![图 5-1 真实系统页面：申请提交后进入审批中](media/S04-application-submission.png)

![图 5-2 真实系统页面：审批完成后的历史记录](media/S04-approval-completion.png)

为处理重复点击、网络重试和并发审批，服务端组合使用 `Idempotency-Key`、状态检查、行锁和版本校验。申请人不能审批自己的申请；非当前 task 处理人、过期委托代理人或已终态 task 都不能产生第二次有效流转。

## 6. 扩展能力与明确边界

| 能力 | 当前实现 | 边界 |
| --- | --- | --- |
| ALL 会签 | 为每位审批人创建 task；全部通过才通过，任一拒绝结束节点 | 发生在线性流程节点内 |
| ANY_ONE 或签 | 任一通过即完成节点；全部拒绝才拒绝 | 不等同任意并行网关 |
| 审批委托与催办 | 有效期委托、代理责任链、持久化到期提醒和去重事件 | 不提供通用转办或无期限委托 |
| 流程可视化 | 线性节点预览、选择、重排、发布和版本只读 | 不支持任意 DAG、循环或完整 BPMN |
| 重复票据预警 | 票据号和附件 SHA-256 候选，按权限裁剪 | 非阻断提醒，不构成反欺诈判断 |
| OCR | Tesseract 识别候选，用户确认后写入票据资料 | 不连接外部验真服务，不判断真伪 |
| 移动端 | 响应式 Web 与页面轮询 | 未实现独立 App/小程序或后台推送 |

![图 6-1 真实系统页面：线性流程可视化](media/S06-workflow-visualization.png)

![图 6-2 真实系统页面：重复票据候选预警](media/S07-duplicate-receipt-warning.png)

## 7. 安全与部署

密码通过 BCrypt 保存；认证使用 Session，登录成功更换 Session ID；SPA 使用 CSRF Cookie 与 Header。`AccountStatusFilter` 会重新读取账号状态和 `authorization_version`，账号停用或授权变更后旧会话失效。服务端对列表、详情、审批、附件、OCR 和通知分别检查所有权、task 指派、部门范围或资源绑定，前端隐藏按钮不是授权依据。

附件服务检查扩展名、声明 MIME、文件签名、大小、数量和累计容量，并生成服务端存储键。验收 Seeder 同时要求 `acceptance` Profile 和 `app.acceptance-seed.enabled=true`，不会因默认启动而执行。数据库正式构建集合是 V1–V8、V10–V12；V9 被 Maven、Docker 输入/JAR 门禁和 Flyway 目标边界排除。

## 8. 当前验证与限制

本工作树已执行的代码级验证为：后端 Maven `373` tests，`0` failures、`0` errors、`115` skipped；前端 `npm run typecheck` 和 `npm run build` 通过。被跳过的 MySQL 集成测试不计为通过。本轮未在可用 Docker 环境中重跑完整 Playwright，也未重新采集页面截图。

![图 8-1 验收结果摘要图，不是实时系统页面](media/S08-playwright-acceptance-summary.png)

![图 8-2 构建边界摘要图，不是实时系统页面](media/S09-v8-v9-build-boundary-summary.png)

历史隔离环境的 Docker、真实 MySQL、HTTP/Chrome 与截图证据继续保留在现有报告中，但只能说明当时记录的代码输入。可信 TLS Secure Cookie、V12 空库迁移专项、独立移动端、完整岗位任命页面和生产运维准备均不应写成已完成。

## 9. 截图使用说明

最终交付目录已有 S01–S09 及部门统计截图。S01–S07 作为系统页面或页面操作证据使用；S08、S09 仅作为“验收结果摘要/构建边界摘要”，不伪装为实时系统页面。详细映射见 [screenshot-catalog.md](screenshot-catalog.md)。
