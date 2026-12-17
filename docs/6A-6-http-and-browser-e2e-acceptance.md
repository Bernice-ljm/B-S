# 6A-6 HTTP 接口与浏览器端到端验收报告

## 1. 结论

最终状态：`PASS_WITH_LIMITATIONS`

本轮在独立 MySQL 8.4.13、真实 Spring Boot、真实 Vite 前端和本机 Google Chrome 环境中完成了 HTTP 契约检查及项目已有的 5 个 Playwright 场景。最终 Chrome 套件为 **5/5 通过**。验收过程中发现并修复了一个只有在存在已批准采购申请时才触发的真实 MyBatis 映射缺陷；同时修订了过期的浏览器测试夹具和选择器。

本轮尚未完成差旅与报销的完整浏览器闭环、附件上传/下载浏览器闭环、通知已读操作、工作台筛选分页及统计页面的逐项浏览器验收，因此不能判定为完整系统 `PASS`。

## 2. 工作区与基线

- 分支：`master`
- HEAD：`749d798b5485598f7a651b9e08f7dea666e1cc1c`
- `origin/master`：`749d798b5485598f7a651b9e08f7dea666e1cc1c`
- ahead/behind：0/0
- 验收前后暂存区：空
- 未执行 add、commit、push、reset、restore、checkout、clean 或 stash。
- 6A-5A 及更早阶段留下的 tracked 修改、删除项、大量未跟踪报告、V9 文件和用户资料均被保留。

本阶段实际修改：

1. `code/backend/src/main/resources/mapper/application/ApplicationPortalMapper.xml`
   - 调整两条报销来源查询的 SQL 投影顺序，使 `source_budget_minor`、`approved_at` 与 `ReimbursementSourceOption` record 构造参数顺序一致。
2. `code/frontend/e2e/system-acceptance.spec.ts`
   - 为采购报价补齐当前业务契约要求的采购链接。
   - 使用实际 Element Plus dialog 的 `OK` 按钮及当前按钮 role。
   - 网络故障拦截包含查询字符串。
   - 用唯一标题/用户名限定目标表格行，避免历史验收数据造成选择器歧义。
3. 本报告。

未修改 V1–V8 Migration、数据库结构、依赖或环境配置。

## 3. 环境与隔离数据库身份

### 3.1 工具

- Java：21.0.13.0.2
- Maven Wrapper：3.9.11
- Node.js：24.14.1
- npm：11.11.0
- Playwright：项目既有 `@playwright/test` 1.57
- 浏览器：本机 Google Chrome，Playwright 配置使用 `channel: chrome`
- Docker client/server：29.10.0

### 3.2 数据库

- run id：`6a6-20261216T113202Z-abfb27dd`
- schema：`bs6a6_43680c5d`
- 本轮临时 endpoint：`127.0.0.1:32768`
- 容器 ID：`91a113964592933e529d9bed03b4cf059d79069ccf3781d5b8378bb65104c48c`
- network ID：`e07081f47d9c4f7f9e4a31496f96c0cd113f01c2da853102312ea3239835f2d1`
- MySQL：8.4.13
- server UUID：`14423675-f945-11f1-98d0-22c5e46800d1`
- image ID：`sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00`
- 数据目录：容器 tmpfs `/var/lib/mysql`
- restart policy：`no`；restart count：0
- 账号：本轮独立 `approval_app` / `approval_migrator`；随机口令未写入报告。

没有连接或修改既有 13317/14327 数据库。清理前后核验的受保护容器分别为：

- `c20bbf3...b68a9e7`，`127.0.0.1:13317`，running，restart count 0。
- `d1c1e98...ac7b74`，`127.0.0.1:14327`，running，restart count 0。

### 3.3 Migration

- 从空 schema 执行 V1–V8：8/8 成功。
- Flyway history 最终版本：V8。
- V9 history 数量：0；失败 Migration 数量：0。
- 运行时 `target/classes/db/migration` 仅有 V1–V8。
- 最终表数：38。
- V1–V8 相对 HEAD 无 diff。

源码工作区中原有的未跟踪 V9 文件未被删除或修改，但未进入本轮运行 classpath，未被发现、未执行。

## 4. 运行方式

原计划复用 `code/docker-compose.acceptance.yml`。其 MySQL 无固定 host 端口、数据目录为 tmpfs、数据库网络 internal、Flyway target 为 V8；但镜像构建在容器内 `./mvnw dependency:go-offline` 长时间无进展，已安全中止，未产生 Compose 业务容器。

随后使用宿主机已有 Java/Node 启动后端和 Vite，仅 MySQL 位于本轮专属 Docker 容器：

- 后端：`http://127.0.0.1:8080`，`/actuator/health` 返回 `UP`。
- 前端：`http://127.0.0.1:5173`。
- `SESSION_COOKIE_SECURE=false` 仅用于本轮 loopback HTTP；未修改生产配置。
- Flyway 在应用启动时关闭，避免重复迁移；此前由 migrator 身份显式完成 V1–V8。

## 5. 真实 HTTP 契约

以下结果由直接 HTTP 请求获得，不是 MockMvc：

| 检查 | 实际状态 | 结果 |
|---|---:|---|
| 未登录访问 `/api/auth/me` | 401 | PASS |
| 获取 `/api/auth/csrf` | 200 | PASS |
| 登录写请求缺少 CSRF | 403 | PASS |
| 登录写请求使用错误 CSRF | 403 | PASS |
| 正确 CSRF 登录 | 200 | PASS |
| 登录后 `/api/auth/me` | 200 | PASS |
| 普通员工访问 `/api/admin/users` | 403 | PASS |
| 登出 | 204 | PASS |
| 登出后 `/api/auth/me` | 401 | PASS |
| 注册资源创建 | 201 | PASS |

Cookie 证据：

- `JSESSIONID`：HttpOnly=true、SameSite=Lax。
- `XSRF-TOKEN`：HttpOnly=false、SameSite=Lax，供 SPA 读取后送入请求头。
- loopback HTTP 验收下 Secure=false，与本轮显式环境契约一致；未将其描述为 HTTPS/生产 Cookie 验收。

## 6. 真实 Chrome E2E

最终命令：

```text
npm run test:e2e -- --reporter=list --output=<本轮临时目录> --trace=on
```

最终结果：**5 passed，0 failed，0 skipped，耗时约 1.4 分钟**。

| 场景 | 结果 | 主要证据 |
|---|---|---|
| 管理员处理待确认身份 | PASS | 注册、管理员审核、审核后用户登录与业务入口 |
| 待确认账号限制及资料编辑 | PASS | 账号不能进入业务工作台，可编辑个人资料，非法注册状态字段不提升权限 |
| Session/CSRF、采购通过/驳回及隔离 | PASS | 无 CSRF 写入 403；采购提交、两级审批、驳回；无关用户详情拒绝；退出后受保护路由重定向 |
| 两节点自定义模板顺序审批 | PASS | 首节点、次节点按冻结审批人顺序激活，最终状态与历史意见可见 |
| 网络失败恢复 | PASS | 列表请求被真实浏览器拦截后显示错误，恢复网络并刷新后页面可继续使用 |

最终 trace 的临时输出根目录为：

`%TEMP%\edu-zju-approval-6a6-20261216T113202Z-abfb27dd-playwright-final2`

该目录不是项目交付物，也未加入 Git。

## 7. 缺陷、根因与修复

### 7.1 真实生产缺陷：报销来源查询 503

复现链：

1. 采购申请完成审批后成为可报销来源。
2. 再次进入新建申请页。
3. `GET /api/applications/reimbursement-sources` 返回 503 `PERSISTENCE_SERVICE_UNAVAILABLE`。
4. 同次页面加载的已发布模板和差旅同行人接口均为 200。

根因：SQL 原投影顺序为 `approved_at, source_budget_minor`，Java record 顺序为 `sourceBudgetMinor, approvedAt`。空结果时不会实例化 record，因此此前启动及首份申请未暴露；存在已批准采购后触发 MyBatis 构造映射类型错误。

修复：将列表查询和按 ID 查询统一调整为 `source_budget_minor, approved_at`。未变更 DTO、业务规则或数据库结构。

回归：修复后完整 Chrome 套件 5/5；其中采购获批后再次新建采购成功，证明报销来源初始化接口在有数据时不再阻断页面。

### 7.2 过期 E2E 夹具/选择器

首轮结果为 2/5，三项失败经 trace 和页面快照确认：

- 采购报价缺少当前契约要求的“采购链接或附件”，草稿被正确保留，测试却等待提交跳转。
- Element Plus 当前 dialog 操作按钮为 `OK`，测试等待不存在的“确认”。
- 网络拦截 glob 未匹配带查询参数的 `/api/applications/mine?...`。
- 后续历史待办和待审核数据还暴露了使用 `.first()` 或全页“详情”的不稳定选择器。

仅修订测试输入和定位方式；没有放宽生产校验、CSRF、权限或审批规则。

## 8. 数据库只读一致性核验

浏览器场景完成后的只读 SQL 结果：

- applications：CUSTOM APPROVED 3、IN_APPROVAL 1；PROCUREMENT APPROVED 3、DRAFT 1、IN_APPROVAL 1、REJECTED 2。
- workflow instances：APPROVED 6、PENDING 2、REJECTED 2。
- workflow tasks：APPROVED 12、PENDING 2、REJECTED 2。
- approval logs：SUBMIT 10、APPROVE 12（其中 6 次进入下一节点、6 次终审通过）、REJECT 2。
- notifications：APPLICATION_SUBMITTED 10、TASK_ASSIGNED 16、APPLICATION_APPROVED 6、APPLICATION_REJECTED 2。
- application/workflow 状态不匹配：0。
- 孤立 workflow instance：0。
- 孤立 task：0。
- 孤立 approval log：0。
- 孤立 notification：0。
- Flyway max version：8；V9：0；失败 Migration：0。

本轮浏览器套件未上传附件，attachments、attachment_binds、item_receipts 均为 0。因此只能确认没有通过本轮场景产生附件孤儿，不能把附件 HTTP/E2E 闭环记为通过。

## 9. 编译、静态检查和独立测试

| 层级 | 命令/范围 | 结果 |
|---|---|---|
| 后端测试编译 | `mvnw.cmd test-compile` | BUILD SUCCESS |
| DB-independent | application lifecycle/workbench/procurement/travel/reimbursement service tests | 26/26，通过 |
| 前端类型检查 | `npm run typecheck` | 通过 |
| 前端生产构建 | `npm run build` | 通过，1787 modules transformed |
| 真实 HTTP | 独立 curl Session/CSRF/权限/201 契约 | 全部通过 |
| 真实 Chrome | 项目既有 Playwright 套件 | 5/5，通过 |
| 数据库状态 | 本轮 schema 只读 SQL | 已执行；上述一致性检查为 0 异常 |

曾误输入 Maven 非法生命周期名 `testCompile`，Maven立即以 `Unknown lifecycle phase` 失败，未执行构建或修改文件；随后使用正确的 `test-compile` 并成功。该命令错误不计为产品测试失败。

## 10. 未完成范围及影响

以下项目为 `NOT_EXECUTED`，也是最终状态不是 `PASS` 的原因：

- 差旅创建、提交、审批的完整浏览器场景。
- 关联差旅的报销创建、票据/无票说明、提交及财务审批浏览器场景。
- 附件上传、绑定、下载、无权下载及浏览器端事务补偿场景。
- 通知列表、未读数和已读操作的完整浏览器操作；本轮仅由数据库证明确有业务通知产生。
- “我的申请/待办/已办”的筛选、分页、空结果边界逐项浏览器检查。
- 个人统计、管理员统计、部门/用户/模板管理全部操作的系统性浏览器矩阵。
- HTTPS 环境下 Secure Cookie 的运行验收。

这些限制不否定已通过的注册、权限、采购、自定义两节点、Session/CSRF 和数据一致性结论，但不足以声称课程系统所有业务页面已完成完整 E2E。

## 11. 资源清理与最终保护状态

- Spring Boot 和 Vite 已停止，8080/5173 不再由本轮服务监听。
- 本轮容器和 network 已按完整 ID、scope/run-id label 核验后删除。
- scope=`6A-6` 的容器剩余 0，network 剩余 0。
- 本轮数据库使用 tmpfs，随专属容器删除，不保留用户数据。
- 未执行 Docker prune，未停止/重启/删除既有容器。
- WSL 保活进程已结束；Ubuntu 仍为 Running，因为既有 Snap Docker 及受保护的 13317/14327 容器仍在运行。为遵守“不停止既有容器”，未执行 `wsl --shutdown` 或停止 Docker daemon。
- 暂存区最终仍为空；未提交、未推送。

## 12. 最终判断

`PASS_WITH_LIMITATIONS`

核心真实 HTTP 安全契约、注册管理、采购审批、跨用户隔离、自定义两节点顺序审批和数据库一致性已有真实运行证据，且本轮发现的报销来源 Mapper 缺陷已最小修复并通过完整现有 Chrome 套件回归。下一步若继续验收，应直接补齐差旅—报销—附件场景及工作台/通知/统计浏览器矩阵，不需要新增架构或安全执行框架。
