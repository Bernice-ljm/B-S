# 企业审批系统课程实验报告（Bonus 整合版）

> 文档状态：`BONUS_COURSEWORK_REPORT_INTEGRATED`
> 编制日期：2026-12-20
> 本版整合已完成的 Bonus 真实验收与后续分层身份治理。当前源码已增加 V12 组织注册范围；V12 和最新前端调整晚于既有真实验收，需要在最终提交前补充对应专项。本报告不包含密码、Cookie、Session、Token、数据库口令或本机绝对路径。

---

## 本科实验报告封面

| 项目 | 内容 |
|---|---|
| 课程名称 | B/S体系软件设计 |
| 课程编号 | `[待填写]` |
| 实验项目名称 | 企业审批系统 |
| 学生姓名 | 李京蔓 |
| 学号 | 3240105697 |
| 学院 | 计算机科学与技术学院 |
| 系 | 计算机 |
| 专业 | 信息安全 |
| 指导教师 | 胡晓军 |
| 实验地点 | `[待填写]` |
| 实验日期 | 2026.12.25 |

注：项目中未发现学校官方 DOCX/DOTX/ODT 模板。本版采用通用本科课程实验报告排版，课程与个人字段由提交人依据教师要求填写。

```{=openxml}
<w:p><w:r><w:br w:type="page"/></w:r></w:p>
<w:p><w:r><w:fldChar w:fldCharType="begin" w:dirty="true"/></w:r><w:r><w:instrText xml:space="preserve">TOC \o "1-3" \h \z \u</w:instrText></w:r><w:r><w:fldChar w:fldCharType="separate"/></w:r><w:r><w:t>目录（请在 Word 中更新整个目录）</w:t></w:r><w:r><w:fldChar w:fldCharType="end"/></w:r></w:p>
<w:p><w:r><w:br w:type="page"/></w:r></w:p>
```

```{=latex}
\newpage
\tableofcontents
\newpage
```

---

## 摘要

本项目面向企业采购、差旅、报销和自定义申请场景，设计并实现了一套前后端分离的企业审批系统。系统以统一申请生命周期连接身份组织、业务明细、附件、流程模板与版本、运行实例、审批任务、通知和统计，并通过服务端权限校验、流程快照、事务、行锁、版本和幂等记录保持审批历史可解释。

在课程核心功能之外，项目完成五项非移动端提分能力。流程节点支持 ALL 会签与 ANY_ONE 或签，为每位审批人建立独立任务，并在节点终局取消剩余待办；审批委托保留原责任人与实际操作人，服务端按持久化到期时间生成可恢复、可去重的催办事件；线性流程编辑器支持预览、选择、高亮、重排、发布预览、版本与已发布只读；跨申请重复票据功能按票据号和附件 SHA-256 给出权限受控的非阻断候选；容器内 Tesseract 从 PNG、JPEG 或 PDF 提取票据字段，用户修正并确认后再参与重复票据匹配。移动端 App/小程序未实现，明确标记为延期。

真实验收结果为：Bonus 阶段后端 Maven 360 项测试，0 failures、0 errors、109 skipped；独立 MySQL 8.4 集成与并发 25/25 通过；既有 Playwright 8 个 spec、24/24 通过；Bonus 专项 16/16 通过；前端 typecheck 与 production build 通过。分层身份审核补充完成后，本地 Maven 回归为 365 项、0 failures、0 errors、112 skipped，注册与数字徽标 Mock UI 专项 2/2 通过，分层权限真实 Chrome 专项 1/1 通过。当前完整后端 Maven 基线进一步增加为 366 项，仍为 0 failures、0 errors、112 skipped。已有真实数据库历史为 V1–V8、V10–V11，V9 为 0；当前源码正式集合已扩展到 V12，但 V12 尚未复用旧结果冒充真实迁移验收。

**关键词：** 企业审批；多人会签；审批委托；OCR；Spring Boot；Vue 3；MySQL；Flyway；Playwright

---

# 第一章 项目背景与需求分析

## 1.1 项目背景

企业申请经常跨越申请人、部门负责人、财务审批人和系统管理员。纸质表单或聊天记录难以稳定表达申请状态、审批依据、附件权限和责任人变化。本项目将四类申请纳入统一身份、流程、任务、通知和统计体系，在保留采购、差旅、报销与自定义明细差异的同时，统一处理草稿、提交、审批、驳回、撤回、复制重提和历史查询。

课程任务书还给出移动端与进度提醒，以及多人会签或或签、审批委托及超时催办、可视化流程编辑、跨申请重复票据预警、OCR 识别票据并由用户确认等提分方向。本项目完成后五项，移动端保持延期。

## 1.2 用户与业务目标

- 普通用户：注册时选择部门并申请受控身份，登录、维护资料，创建四类申请，上传附件，查看进度与通知。
- 审批人：处理本人或合法委托给本人的任务，查看待办、已办与审批依据。
- 部门负责人：在服务端限定的当前部门范围内查看统计。
- 部门系统管理员：只审核本人正式所属部门的普通身份申请，不能跨部门或审核管理员申请。
- 总系统管理员：管理全组织用户、部门、角色、有限系统配置、流程模板、审计与统计，并审核普通身份与部门系统管理员。
- 最高级审批账号：只审核总系统管理员申请，不开放注册，也不参与普通管理。

系统目标是从申请创建走到可审计的终局，并保证定义变化、人员变化、并发操作和重复请求不会破坏既有实例。

## 1.3 任务书提分功能对照

| 任务书提分项 | 本项目结果 | 状态 |
|---|---|---|
| 移动端与进度提醒 | Web 站内通知已实现；独立 App/小程序及后台推送未实现 | `MOBILE_BONUS_DEFERRED` |
| 多人会签或或签 | ALL 与 ANY_ONE 均实现，每审批人独立 task | `PASS` |
| 审批委托及超时催办 | 有效期委托、撤销、代理审计、服务端持久催办 | `PASS` |
| 可视化流程编辑 | 线性节点预览、选择、重排、发布、版本与只读 | `PASS_WITH_LIMITATIONS` |
| 跨申请重复票据预警 | 票号/SHA-256 候选，权限裁剪，非阻断 | `PASS_WITH_LIMITATIONS` |
| OCR 识别票据并由用户确认 | 真实 Tesseract、字段候选、修改、确认、拒绝和重识别 | `PASS` |

完整原文和逐项证据见 `docs/bonus-upgrade/bonus-taskbook-final-mapping.md`。

## 1.4 非功能要求

系统重点控制安全性、一致性、可追溯性、可恢复性和可部署性。数据范围由后端依据当前用户计算；审批操作在事务内锁定关键记录；模板和审批人快照隔离定义变化；委托与催办状态持久化；数据库可从空库迁移到 V11，同时明确跳过延期 V9；验收结论区分代码级、真实 MySQL、真实 HTTP、真实 Chrome 与 Mock UI 补充证据。

# 第二章 系统总体设计

## 2.1 技术架构

系统采用 Vue 3、TypeScript、Vite 和 Element Plus 构建前端，Nginx 提供静态资源与同源 `/api` 代理；后端采用 Java 21、Spring Boot 3.5.16、Spring Security 与 MyBatis；MySQL 8.4 保存业务、流程和审计状态；Flyway 管理 V1–V8、V10–V12 并排除延期 V9；Docker Compose 编排迁移、后端、前端、数据库与持久化资源。

```mermaid
flowchart LR
    U[浏览器] --> N[Nginx 前端入口]
    N -->|/api| B[Spring Boot]
    B --> S[Spring Security]
    S --> A[应用服务与事务]
    A --> M[MyBatis]
    M --> D[(MySQL 8.4)]
    A --> F[(附件 Volume)]
    A --> O[Tesseract OCR]
    R[服务端 Scheduler] --> A
    G[Flyway Migrator] -->|V1-V8 + V10-V11；排除 V9| D
```

架构不依赖外部在线 OCR 服务，也没有引入消息中间件或通用图工作流引擎。

## 2.2 模块划分

后端按身份管理、申请、工作流、委托、提醒、附件、票据 OCR、通知、统计和管理审计组织。前端按登录注册、工作台、申请、任务、通知、委托和管理页面划分。界面采用“审批台账”视觉体系：登录后以分组侧栏区分日常工作、统计审核和系统管理，移动端切换为遮罩导航；表单、数据表、流程预览和状态反馈共享统一的间距、焦点与响应式规则。Bonus 改造集中在既有工作流与票据边界内，没有把普通统计、附件限制或 Docker 部署重复包装为提分功能。

## 2.3 认证和授权

系统使用 Session 保存安全上下文，登录后更换 Session ID；CSRF Cookie 与 Header 配合校验；密码使用 BCrypt。账户状态过滤器重新读取用户状态与 `authorization_version`，使停用或撤权后的旧会话失效。URL 权限是入口约束，应用服务继续检查申请所有权、任务指派、部门范围、附件绑定和 OCR job 归属。

## 2.4 部署隔离

Bonus 验收使用独立 Compose project `bs-bonus-upgrade`。MySQL 不发布宿主机端口，前端只绑定 `127.0.0.1:18089`；数据库、附件、网络和容器名称均独立。两个历史 MySQL 容器完整 ID、运行状态和 restart count 在验收前后保持不变，Windows MySQL80 保持 Running/Automatic。

# 第三章 数据库与迁移设计

## 3.1 核心数据关系

系统以 `applications` 为申请主表，采购、差旅、报销和自定义申请分别保存业务明细。流程模板版本与运行实例分离；实例包含线性节点、审批人快照和独立 task。附件物理对象与申请、报价、费用项或自定义字段绑定分离。通知、审批日志、管理员审计和幂等结果构成可追溯记录。

Bonus V10 增加委托、催办与 OCR 所需结构，并补充报销复制来源字段：

- `approval_delegations`：委托人、代理人、部门、有效期、状态和撤销信息；
- task 的 due、reminder、initial/current assignee、delegation 关联字段；
- `task_reminder_events`：按 task 和提醒轮次唯一；
- `receipt_ocr_jobs`：附件、SHA-256、attempt、状态、识别字段、确认字段和引擎信息；
- `applications.copied_from_application_id`：与报销业务来源分离。

## 3.2 正式迁移边界

| 版本 | 作用 |
|---|---|
| V1–V8 | 初始业务、状态对齐、审批人/流程快照、课程字段、日志关系、模板保护和身份管理 |
| V9 | 延期的组织管理研究输入；不进入正式构建或执行 |
| V10 | Bonus 多人流程、委托、催办、OCR 与复制来源扩展 |
| V11 | 分层身份治理：部门系统管理员、受保护的最高级审批账号与总系统管理员审批边界 |

已有真实 Flyway history 为 `1,2,3,4,5,6,7,8,10,11`。V1–V8 文件未修改；当前 Docker input gate 与 JAR gate 精确允许 V1–V8、V10–V12，并要求 V9 数量为 0；运行时 target 为 12。V12 需要在独立空库中补充真实迁移记录。

## 3.3 空库与升级验证

Bonus 阶段真实 MySQL 8.4 空库验证执行 9 个 migration 后到 V10，并验证 V8→V10 升级保留探针数据。分层身份治理部署随后在同一受控演示环境执行 V11；当前 history 为 10 条，即 `1..8,10,11`，V9=0。V11 新增 `DEPARTMENT_ADMIN`、`ROOT_ADMIN` 角色和受保护的 `root.approver` 账号，不修改 V1–V8 或 V10。

# 第四章 核心业务功能

## 4.1 身份、组织与系统配置

注册前后端共同校验用户名、邮箱与密码长度。注册页提供普通员工、部门负责人、财务审批人、企业审批人、部门系统管理员和总系统管理员六类白名单身份，并展示对应权限；注册提交只形成待审核申请，不会直接授权，`ROOT_ADMIN` 不开放注册。身份审核页按部门显示待处理数量，服务端强制执行三级边界：部门系统管理员仅审核本人正式部门的普通身份；总系统管理员审核全组织普通身份和部门系统管理员；受保护的最高级账号只审核总系统管理员。批准操作在单一事务中激活账号、确认部门、授予基础 `EMPLOYEE` 与所申请角色、更新 `authorization_version` 并写入审计；未知角色、同级总管理员自批、跨部门审核和普通管理员操作最高级账号均由后端拒绝。

管理员还可管理部门、用户状态、角色和有限全局配置。部门统计范围由服务端根据当前用户和角色确定，客户端不能指定其他部门。部门负责人、财务审批人和企业审批人角色只表示可承担的职责，实际待办仍由有效岗位和流程配置决定。

## 4.2 四类申请与附件

采购申请保存采购项、预算和报价，正式提交时每条线上报价必须同时具有 HTTP(S) 链接和 JPEG/PNG 截图。差旅申请保存行程和同行人。报销申请保存费用项、票据以及采购/差旅来源；复制重提来源另由 `copied_from_application_id` 表达。自定义申请基于已发布模板字段生成。

附件服务校验 MIME 与文件签名、单文件大小、每申请数量与累计容量、每费用项票据数，并在下载时重新检查申请访问权和完整性摘要。

![图 4-1 采购申请真实页面](media/S01-purchase-application.png)

![图 4-2 报销申请真实页面](media/S03-reimbursement-application.png)

## 4.3 统一审批生命周期

草稿提交时，系统解析当前模板并冻结定义、规则和审批人快照。实例只激活第一个适用节点；节点完成后再激活下一个。审批动作验证当前认证用户、task 归属、节点与实例状态、row version 和幂等键，并在同一事务中写 task、节点、实例、申请、日志和通知。

![图 4-3 申请提交后的审批中状态](media/S04-application-submission.png)

## 4.4 通知、待办和统计

待办只返回当前用户可处理的 PENDING task；已办依据审批历史展示。通知支持未读数、分页和已读操作。登录后的分组侧栏为所有活动账号显示“我的待办”和“通知”数字徽标，并为具有 `DEPARTMENT_ADMIN`、`SYSTEM_ADMIN` 或 `ROOT_ADMIN` 的账号显示“身份审核”数字徽标；身份审核数量同样经过服务端范围裁剪，只统计该账号有权处理的申请。计数在登录、页面切换、可见页面轮询以及审批或身份审核完成后刷新，数量为 0 时隐藏。统计分别面向个人、总系统管理员和部门负责人。页面轮询能在 Web 页面打开时更新状态，但不等同于任务书要求的独立移动端后台推送。

# 第五章 Bonus 提分功能实现

## 5.1 ALL 会签与 ANY_ONE 或签

每个流程节点带有 `SINGLE`、`ALL` 或 `ANY_ONE` 模式。多人模式使用明确且有序的 `DIRECT_USERS` 集合，提交时为每位审批人建立独立 assignee snapshot 与 task。

- ALL：全部 task 同意后节点通过；任一拒绝立即使节点拒绝。
- ANY_ONE：任一 task 同意后节点通过；只有全部拒绝才使节点拒绝。
- 节点进入终态时，其他 PENDING task 被取消；迟到请求返回冲突。
- 并发动作由行锁、状态、row version 和幂等记录控制，下一节点只激活一次。

![图 5-1 ALL 会签的部分审批进度](../work/bonus-upgrade-evidence/screenshots-final/S01-multi-approver-all-partial-progress.png)

![图 5-2 ANY_ONE 或签完成后的节点状态](../work/bonus-upgrade-evidence/screenshots-final/S02-multi-approver-any-one-completed-node.png)

## 5.2 审批委托与责任链

审批人可在同一部门的有效审批候选中创建有起止时间的委托，并可撤销。服务端禁止自委托、无审批资格、跨部门、重叠和链式/循环委托，也不会把申请人自己的审批任务委托给申请人。task 保留初始责任人、当前处理人、转移来源和委托记录；页面与审计据此区分「原审批人」和「实际操作人」。

多人节点还增加席位保护：若代理人已经持有同节点的有效 task，不再把另一席位转给同一代理人。

![图 5-3 有效审批委托](../work/bonus-upgrade-evidence/screenshots-final/S03-active-approval-delegation.png)

![图 5-4 代理任务与原审批人](../work/bonus-upgrade-evidence/screenshots-final/S04-delegated-task-original-assignee.png)

## 5.3 服务端超时催办

后端 Scheduler 为 PENDING task 计算 `due_at`，按提醒间隔扫描到期任务。每次提醒先写入 `(task_id, reminder_no)` 唯一事件，再更新 task 次数和通知。扫描要求 task、节点、实例和申请均处于活动状态，因此节点完成、申请终止或 task 取消后不会继续催办。状态保存在 MySQL，浏览器关闭或应用重启后仍可恢复。

![图 5-5 服务端超时任务与催办次数](../work/bonus-upgrade-evidence/screenshots-final/S05-server-side-overdue-reminder-task.png)

## 5.4 Tesseract OCR 与人工确认

报销申请人可为本人草稿中的票据附件发起 OCR。任务经过 `OCR_PENDING`、`OCR_PROCESSING`、`OCR_REVIEW_REQUIRED`，最终由用户确认或拒绝。PNG/JPEG 直接调用 Tesseract，PDF 第一页先转换为 PNG。外部命令使用参数列表执行，设置超时和最大输出长度。

系统提取票据号、日期、金额、发票代码及购销方候选，并以 `TEXT_PATTERN_MATCH` 或 `NOT_FOUND` 表示字段匹配状态。用户可修正字段；系统保存原始识别投影、确认投影、修改字段列表、附件 SHA-256、attempt、引擎与版本。引擎不可用或识别失败时，手工填写路径仍可使用。

![图 5-6 真实 Tesseract 识别后等待人工复核](../work/bonus-upgrade-evidence/screenshots-final/S06-real-tesseract-review-required.png)

![图 5-7 用户修正并确认 OCR 字段](../work/bonus-upgrade-evidence/screenshots-final/S07-ocr-human-confirmed.png)

OCR 只提供录入候选，不连接票据验真服务，也不鉴定真伪。

## 5.5 跨申请重复票据预警

系统按确认票号和附件 SHA-256 查找跨申请候选，并依据当前用户数据权限裁剪结果。候选显示匹配依据，但不会自动拒绝申请；查询异常返回 unavailable，主业务仍能继续。OCR 只有在人工确认后才把正式票号写入票据记录并参与匹配。

![图 5-8 OCR 确认票号触发的重复票据候选](../work/bonus-upgrade-evidence/screenshots-final/S08-ocr-duplicate-receipt-warning.png)

该能力用于提醒人工复核，不构成欺诈检测。

## 5.6 线性流程可视化

管理端提供开始节点、审批节点与结束节点的线性预览。管理员可选择、高亮、上移或下移草稿节点；节点名称、审批模式、审批规则和条件规则作为整体移动。发布前可只读预览，已发布版本不能直接编辑，修改需建立新版本；既有实例继续使用提交时快照。

![图 5-9 线性流程可视化与多人模式摘要](../work/bonus-upgrade-evidence/screenshots-final/S09-linear-workflow-visualization-multi-approver.png)

该模型不支持任意 DAG、并行网关、循环或完整 BPMN。

# 第六章 安全性与工程边界

## 6.1 业务授权

多人审批仍以服务端 task participant 为准；前端标签不构成授权。委托创建验证部门、用户状态和审批岗位，代理审批验证实际认证用户与有效 task。OCR 仅允许申请人处理本人草稿报销中已绑定的票据附件；确认前再次核对附件 SHA-256，避免识别后附件变化。

## 6.2 审计与幂等

审批日志记录实际动作，task 保存原责任人与代理关系。委托事件、催办事件和 OCR job 均持久化。审批动作和系统配置使用幂等键；催办使用唯一事件键；重复或冲突请求不会生成第二次状态推进。

## 6.3 构建供应边界

`.dockerignore` 排除 V9 SQL 与 V9 专项测试；Dockerfile 在 Maven 构建前执行输入门禁，打包后检查 JAR migration 精确集合；运行时 Flyway 配置目标为 12，并保留边界保护。当前源码要求的 JAR migration 精确集合为 V1–V8、V10–V12；已有历史验收仍只证明当时的 Docker context V9=0、JAR V9=0、Flyway history V9=0。

## 6.4 已知安全限制

本阶段没有在可信 TLS 终止环境真实验收 Secure Cookie；OCR 和重复票据不提供专业票据验真或反欺诈结论；验收不能替代渗透测试和生产合规评估。

# 第七章 测试与验收

## 7.1 证据层级

测试结论按代码级单元/构建、真实 MySQL 集成与并发、真实 HTTP、真实 Chrome、Mock UI 补充和静态审查区分。Mock 只用于历史流程 UI 的少数边界状态，不替代 Bonus 五项能力的真实服务验收。

## 7.2 结果汇总

| 验收项目 | 结果 | 解释 |
|---|---:|---|
| Maven 全量 | 360 tests；0 failures；0 errors；109 skipped | skipped 不计为 passed |
| 分层身份审核与数字提醒补充回归 | Maven 365 tests、0 failures、0 errors、112 skipped；Mock UI 2/2 PASS；真实 Chrome 1/1 PASS | 真实专项覆盖三级审批范围、跨部门隐藏、同级越权 403 和最高级账号保护；MySQL 条件测试未在本轮 Maven 命令中启用 |
| 真实 MySQL 核心集成/并发 | 25/25 PASS；0 skipped | 随机临时 schema；真实 MySQL 8.4 |
| 既有 Playwright | 8 specs；24/24 PASS | 保持原完整回归结论 |
| Bonus Playwright | 16/16 PASS | 真实 Chrome、Spring Boot、HTTP、MySQL |
| 前端检查 | typecheck PASS；production build PASS | TypeScript 与构建证据 |
| V8→V10 | 1/1 PASS | 只执行 V10；原探针数据保留 |
| Migration | history=`1..8,10,11`；V9=0；failed=0 | 当前 schema version 11 |
| HTTP health | `/actuator/health`=200；`/healthz`=200 | 重启后复核 |
| 临时 schema | 0 | `it_bonus_*` 已清理 |

Maven 的 109 个 skipped 主要是需要外部数据库环境变量的 gated tests。它们没有被计为通过；独立 25 项 MySQL 套件补充验证 workflow mapper、提交、动作、回滚、并发、附件绑定和重复票据路径。

## 7.3 Bonus 16 项覆盖

专项覆盖 ALL/ANY_ONE 四种终局、剩余任务取消、委托创建与撤销、代理责任审计、自委托/无资格/跨部门/链式委托拒绝、无关用户和重复动作拒绝、服务端 durable reminder、真实 Tesseract、人工修正确认、owner scope、拒绝与重识别、OCR 重复票据联动、SINGLE 回归、采购/差旅/报销 HTTP 回归及真实后端流程可视化。

## 7.4 持久化与资源保护

Bonus 验收中的应用和数据库容器重启后，模板、流程、委托、提醒和 OCR 数据仍存在；分层身份治理部署 V11 后，当前 migration history 为 `1..8,10,11`。最终数据库检查未发现重复提醒 task/轮次或重复 OCR attachment/attempt。历史容器未停止、重启或删除；本项目数据库与附件 Volume、网络和证据均保留。

# 第八章 适用范围与限制

## 8.1 移动端延期

项目未实现独立 Android/iOS App 或小程序。响应式 Web、站内通知和页面轮询不能替代任务书要求的手机完整业务与后台触达，因此状态为 `MOBILE_BONUS_DEFERRED`。

## 8.2 流程模型边界

可视化编辑与多人审批发生在线性节点序列内。系统没有任意 DAG、并行网关、循环或完整 BPMN 建模能力。

## 8.3 OCR 与重复预警边界

OCR 候选需要人工确认；匹配标记不是概率置信度或真伪结论。重复票据是非阻断候选提示，不能识别所有重新编码或内容相似的票据，也不构成欺诈判定。

## 8.4 归档与部署边界

当前本地 `master` HEAD 为 `260d4d0dbf192eb0dce5bd6dd67e06033c6028ea`，已包含 Bonus、分层身份治理及结构调整。V12、最新前端调整和交付文档修订仍需在最终归档前核对。生产部署前还需填写真实配置，并在 TLS 环境验收 Secure Cookie。

# 第九章 总结

本项目完成了从身份组织、四类申请、附件和模板，到提交、多人审批、委托、催办、通知、统计和审计的企业审批业务。工程实现将流程定义与实例快照分离，用事务和行锁处理多人决策，用持久化字段保留代理责任链，用服务端 Scheduler 处理到期提醒，并把 OCR 的机器识别与人的最终确认分开。

五项非移动端提分能力均有真实 MySQL、HTTP 和 Chrome 验收。Bonus 阶段 360 项 Maven、25/25 MySQL、24/24 既有 Playwright、16/16 Bonus Playwright，以及 V8→V10 升级承担不同论证职责；分层身份审核完成后又通过 365 项本地 Maven 回归、2/2 Mock UI 和 1/1 真实 Chrome 专项，并在受控演示库确认 history 为 `1..8,10,11`、V9=0。当前 Maven 基线为 366 项，V12 仍需真实环境专项。移动端、可信 TLS 和通用 DAG 等范围没有被写成已完成功能。

这些结果使系统的主要优势集中在三点：审批语义可执行并可并发验证；代理、提醒与 OCR 状态可追溯并可重启恢复；数据库和构建输入具有明确版本边界。课程提交前只需填写封面、在目标 Word 环境更新目录并完成最终 Git 归档确认。

# 附录 A 关键接口

| 领域 | 接口示例 |
|---|---|
| 身份 | `POST /api/auth/register`、`POST /api/auth/login`、`GET /api/auth/me` |
| 申请 | `POST /api/applications/{type}`、`POST /api/applications/{id}/submit` |
| 任务 | `GET /api/workflow/tasks/pending`、`POST /api/workflow/tasks/{id}/actions` |
| 委托 | `GET/POST /api/workflow/delegations`、`POST /{id}/revoke` |
| OCR | `POST /api/applications/{id}/ocr/attachments/{attachmentId}`、`POST /{jobId}/confirm` |
| 通知 | `GET /api/notifications`、`GET /unread-count`、`POST /{id}/read` |
| 统计 | `GET /api/statistics/me`、`GET /api/admin/statistics`、`GET /api/statistics/department` |
| 模板 | `/api/admin/workflow-templates` 及版本、发布和启停子路径 |

# 附录 B 测试与证据索引

- Bonus 最终验收：`docs/bonus-upgrade/bonus-final-acceptance-report.md`
- 逐项证据复核：`docs/bonus-upgrade/bonus-evidence-reconciliation.md`
- 测试索引：`docs/bonus-upgrade/bonus-test-evidence.md`
- 迁移边界：`docs/bonus-upgrade/bonus-database-build-boundary-review.md`
- 演示素材：`docs/bonus-upgrade/bonus-demo-evidence-index.md`
- 原始证据：`docs/work/bonus-upgrade-evidence/`

# 附录 C 提交前人工操作

1. 填写封面中尚缺的课程编号与实验地点。
2. 在提交所用 Microsoft Word 中更新整个目录和页码域，执行一次打印预览。
3. 若教师提供官方模板，将本版内容迁移到官方模板，不改变测试数字和能力边界。
4. Git add、commit、push 必须等待用户单独明确授权。
