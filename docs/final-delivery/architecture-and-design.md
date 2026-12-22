# 架构与设计说明

## 1. 总体架构

```mermaid
flowchart LR
    Browser[Browser / Vue 3 SPA] -->|HTTP or HTTPS| Nginx[Nginx]
    Nginx -->|/api reverse proxy| Backend[Spring Boot]
    Backend --> Security[Spring Security]
    Backend --> App[Application Services]
    App --> Domain[Workflow Domain]
    App --> Mapper[MyBatis Mappers]
    Mapper --> MySQL[(MySQL 8.4)]
    Flyway[Flyway Migrator] --> MySQL
    Compose[Docker Compose] -. manages .-> Nginx
    Compose -. manages .-> Backend
    Compose -. manages .-> MySQL
    Compose -. one-shot .-> Flyway
```

前端使用 Vue 3、TypeScript、Vite 和 Element Plus，Nginx 托管静态资源并同源代理 `/api`。后端使用 Java 21、Spring Boot 3.5.16、Spring Security 和 MyBatis。MySQL 保存业务与工作流数据，独立 Flyway migrator 负责 V1–V8、V10–V12，并持续排除延期的 V9。生产配置将迁移账号与应用运行账号分开，后端和数据库不直接发布宿主机端口，前端入口默认只绑定 `127.0.0.1`。

## 2. 后端边界

| 层次 | 实际职责 |
| --- | --- |
| Controller | 接收认证、申请、模板读取和审批请求，转换 HTTP 输入输出 |
| Application Service | 编排申请创建、提交、审批动作、详情聚合和授权检查 |
| Domain | 表达流程定义、节点规则、条件 AST、状态和审批人解析语义 |
| Repository / Mapper | 使用 MyBatis 查询、锁定和写入 Application、Instance、Node、Task、Snapshot、Log 与幂等记录 |
| Security | Session 认证、CSRF、Cookie、安全路径与未匹配路径拒绝 |
| Infrastructure | Snapshot Codec、JSON、哈希、数据库映射和部署配置 |
| System Configuration | 管理少量全局参数，以管理员权限、变更原因、幂等记录和前后值审计控制更新 |
| Database Migration | Flyway V1–V8、V10–V12 建表并演进约束、身份管理、Bonus 工作流与组织注册范围；V9 排除 |

Resolver 只负责根据规则解析候选人与唯一审批人；Snapshot Codec 负责历史定义的严格序列化；提交和审批 Application Service 负责事务写入。三者职责没有混合。

## 3. 工作流持久化对象

| 对象 | 职责 |
| --- | --- |
| Workflow Instance | 一次申请对应的流程运行实例，记录状态与当前节点 |
| Workflow Node | 实例中的顺序节点，记录节点状态、位置和规则快照 |
| Workflow Task | 节点激活后分配给实际审批人的待办 |
| Definition Snapshot | 提交时冻结的完整流程定义，包含 `schemaVersion` 和完整节点语义 |
| Rule Snapshot | 可独立读取的单节点规则投影 |
| Assignee Snapshot | 提交时冻结节点审批人的用户 ID、assignment 与解析类型 |
| Approval Log | 记录提交、通过或驳回等动作及其上下文 |
| Idempotency Record | 绑定请求键、操作与结果，避免重复业务写入 |

Assignee Snapshot 不冻结显示名。显示名可在查询时从当前用户资料读取，因此审计时以冻结的用户 ID 和规则语义为准。

## 4. 申请提交流程

```mermaid
sequenceDiagram
    actor User as Applicant
    participant API as ApplicationController
    participant Svc as WorkflowSubmissionService
    participant Plan as SubmissionPlanBuilder
    participant Resolver as AssigneeResolver
    participant DB as MySQL

    User->>API: Submit application with Idempotency-Key
    API->>Svc: submit(applicationId, actor, version, key)
    Svc->>DB: Lock Application
    Svc->>Svc: Check applicant, DRAFT and rowVersion
    Svc->>DB: Find or lock idempotency record
    Svc->>Plan: Build complete submission plan
    Plan->>Plan: Resolve definition and evaluate conditions
    loop Every applicable node
        Plan->>Resolver: Resolve exactly one assignee
        Resolver-->>Plan: Frozen assignee result
    end
    Plan->>Plan: Encode Definition and Rule Snapshots
    Svc->>DB: Insert idempotency record
    Svc->>DB: Insert Instance and all Nodes
    Svc->>DB: Insert Assignee Snapshots
    Svc->>DB: Insert first applicable Task only
    Svc->>DB: Update Instance current node
    Svc->>DB: Update Application to IN_APPROVAL
    Svc->>DB: Insert submission Approval Log
    Svc->>DB: Complete idempotency record
    Svc-->>API: Commit transaction and return result
```

路径解析和所有节点审批人预解析发生在写入流程对象之前。任何解析失败或写入失败都会使事务回滚，不会留下只有部分节点或没有首 Task 的流程实例。

## 5. 审批与节点推进

```mermaid
sequenceDiagram
    actor Approver
    participant API as Task API
    participant Svc as WorkflowTaskActionService
    participant Codec as Snapshot Codec
    participant DB as MySQL

    Approver->>API: Approve or reject with Idempotency-Key
    API->>Svc: act(taskId, actor, action, key)
    Svc->>DB: Locate relation
    Svc->>DB: Lock Application, Instance, Nodes, Tasks
    Svc->>Svc: Check state, version, assignee and no self-approval
    Svc->>DB: Find or claim idempotency record
    Svc->>Codec: Verify frozen snapshots
    Svc->>DB: Update current Task and Node
    alt Rejected
        Svc->>DB: Cancel later WAITING nodes
        Svc->>DB: Set Instance and Application REJECTED
    else Approved with next node
        Svc->>DB: Read unique frozen Assignee Snapshot
        Svc->>DB: Ensure next Task does not exist
        Svc->>DB: Create next Task and activate next Node
        Svc->>DB: Update current node
    else Final approval
        Svc->>DB: Set Instance and Application APPROVED
    end
    Svc->>DB: Insert Approval Log and complete idempotency
    Svc-->>API: Commit transaction and return result
```

锁顺序固定为 Application、Instance、Nodes、Tasks。审批服务同时检查 Task、Node、Instance 和 Application 的关联关系，避免仅凭一个 Task ID 更新不相关记录。

## 6. 安全架构

- Session 认证使用 `HttpSessionSecurityContextRepository`，登录成功后更换 Session ID。
- Session Cookie 为 `HttpOnly`，`SameSite=Lax`；`Secure` 由 `SESSION_COOKIE_SECURE` 控制。基础生产配置要求启用，但可信 TLS 下的真实验收尚未完成。
- SPA 通过 CSRF Cookie 取得 token，并在请求 Header 中回传；登录和 CSRF token 入口公开，其余申请和任务 API 要求认证。
- 未匹配的后端路径执行 `denyAll`。
- 申请详情、列表、模板和待办均在服务端按当前用户过滤或授权。
- 审批动作校验实际 Task assignee，并禁止申请人自批。前端按钮可见性只用于交互提示，不作为授权依据。
- 客户端不能指定审批人；固定职责和 DIRECT_USER 均由后端流程定义解释。
- 部署时 Flyway 迁移账号与应用运行账号分离。应用账号不承担建表或 Trigger 创建职责。

## 7. 业务模块与构建边界

当前 Web 界面覆盖注册与账号确认、用户/部门/角色、有限系统配置、采购/差旅/报销/自定义申请、附件、我的申请、待办/已办、通知、个人/管理员/部门统计和流程模板管理。申请表单支持草稿保存与编辑；模板页面支持版本、发布、停启用和线性流程预览。线上采购正式提交要求购买链接与 JPEG/PNG 截图同时存在；报销将采购/差旅业务来源与复制重提来源分开保存。附件绑定默认限制为每申请 20 个、累计 50 MB、每费用项 5 张票据。

系统配置中心当前管理组织名称、注册开关和三项附件业务上限。最新合法 `SYSTEM_CONFIGURATION_UPDATED` 审计事件作为当前配置，更新结果同时写入既有幂等存储。该模型适合少量课程级全局参数；若配置数量、作用域或发布流程扩大，应改为独立配置表与版本化发布，不应无限扩展审计日志承担状态存储。

课程构建边界现为 V1–V8、V10–V12。默认 Maven resources 排除延期 V9，Compose migrator 固定 target 12，运行时 guard 检查 target、location 和 classpath。Docker `.dockerignore` 精确排除 V9 SQL/专项测试；Dockerfile 在 Maven 前执行输入门禁，在 package 后检查 JAR Migration 集合必须精确等于 V1–V8、V10–V12。6A-9C-8B 的历史动态验收止于 V8；当前门禁源码已扩展到 V12，但仍需针对新集合重跑原始 context、JAR 和空库专项。

流程模型是顺序节点；单个节点支持单人审批、ALL 会签或 ANY_ONE 或签。可视化不表示支持任意 DAG、循环或并行网关。
