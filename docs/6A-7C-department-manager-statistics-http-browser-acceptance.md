# 6A-7C：部门负责人统计真实 HTTP 与浏览器专项验收

验收日期：2026-12-17  
最终状态：`PASS`

## 1. 验收结论

6A-7B 部门负责人统计已在独立 MySQL、真实 Spring Boot HTTP 服务、真实 Vite 前端和 Google Chrome（Playwright `channel: chrome`）中完成专项验收。

最终专项 Chrome 套件为 **4/4 通过**，覆盖真实 HTTP 认证、CSRF、角色授予和撤销、`authorization_version` 导致的旧 Session 失效、部门/子部门隔离、审批岗位与审批历史不产生统计权、无正式部门和停用部门拒绝、页面数据/图表/空状态/错误状态以及撤权后的页面失效。

最终数据库状态下，部门统计接口返回的总量、状态分布、业务类型分布、月趋势和整数分金额与同一 MySQL 数据库的 SQL 聚合逐项一致。V1–V8 从空库执行至 V8，V9 未发现、未执行。未发现权限绕过、跨部门数据泄漏、撤权后旧 Session 继续读取或金额精度错误。

验收中发现一个前端展示缺陷：用于验证整数精度的超大金额在 DOM 中完整，但指标卡宽度不足时文字被截断。本阶段只为金额文本增加换行规则，修复后重新执行前端构建和 Chrome 场景并通过。

## 2. 验收前状态

### 2.1 Git 与工作区

验收开始时：

- 分支：`master`；
- HEAD：`749d798b5485598f7a651b9e08f7dea666e1cc1c`；
- `origin/master`：同一提交；
- 暂存区：空；
- tracked 工作区变化：18 项；
- 未跟踪文件：4151 个；
- 6A-7B 报告状态：`PASS_WITH_LIMITATIONS`，限制为尚未执行真实 HTTP 和 Chrome 验收。

已有工作区修改、V9 延期资产、历史报告和未跟踪文件均予以保留。本阶段没有执行 reset、checkout、restore、clean、stash、add、commit 或 push。

### 2.2 设计与实现复核

验收前重新阅读：

- `docs/6A-7A-department-statistics-authorization-design.md`；
- `docs/6A-7B-department-manager-statistics-implementation.md`；
- 部门统计 Controller、Service、DTO、异常映射和 Security 规则；
- 管理员角色授予/撤销、幂等、审计和 `authorization_version`；
- `AccountStatusFilter`；
- 部门统计页面、路由、API 和条件导航；
- 6A-6、6A-6A 的 Playwright 配置和既有验收场景。

复核确认本阶段验收的冻结边界仍为：显式 `DEPARTMENT_MANAGER` 角色、当前正式部门、`applications.department_id`、`submitted_at`、排除草稿、不含下级部门、客户端不能指定部门、整数分金额。

## 3. 环境与数据库身份

| 项目 | 实际环境 |
|---|---|
| 操作系统 | Windows，PowerShell 5.1 |
| Java | Microsoft OpenJDK 21.0.13 |
| Spring Boot | 3.5.16 |
| Node | 机器既有 Node 环境 |
| Playwright | 项目既有 `@playwright/test` 1.57.0 |
| 浏览器 | 本机 Google Chrome，由 Playwright `channel: chrome` 驱动 |
| MySQL | MySQL Community Server 8.0.46 |
| 临时监听 | MySQL `127.0.0.1:33418`、后端 `127.0.0.1:8080`、Vite `127.0.0.1:5173` |
| 数据库 | `bs_6a7c_test` |
| 附件目录 | 本阶段系统 Temp 下独立目录 |
| Session Cookie | loopback HTTP 下 `Secure=false`、`HttpOnly=true`、`SameSite=Lax` |
| CSRF Cookie | loopback HTTP 下 `Secure=false`、`HttpOnly=false`、`SameSite=Lax` |

Docker CLI 不可用，Ubuntu WSL 处于停止状态。本阶段没有启动 WSL、Docker 或既有容器。机器已有 3306 MySQL 保持运行，未使用其凭据、数据库或数据。

临时 MySQL 只绑定 loopback，使用独立端口、数据库和账号。验收结束后 33418、8080 和 5173 均已停止，临时数据库、附件和日志目录已删除；既有 3306 仍在监听。

### 3.1 Migration 证据

后端从空库启动时日志显示：

- 成功验证 8 个 Migration；
- 依次执行 V1、V2、V3、V4、V5、V6、V7、V8；
- 最终版本 V8；
- `flyway_schema_history` 中 V1–V8 均为 `success=1`；
- `V9_COUNT=0`。

默认 Maven 资源排除了工作区中的延期 V9 文件，没有启用 `v9-extension`。

## 4. 测试账号与数据配置

报告不记录密码。所有账号仅存在于 V1 基线或本阶段临时隔离库。

| 账号 | 正式部门/状态 | 角色或职责 | 用途 |
|---|---|---|---|
| `admin.demo` | 研发部 / ACTIVE | `SYSTEM_ADMIN` | 角色授予、撤销、审计和 CSRF |
| `manager.rd` | 研发部 / ACTIVE | `DEPARTMENT_MANAGER`；研发审批岗位；一条真实关系完整的历史审批记录 | 正常访问、岗位/历史不替代角色 |
| `employee.rd` | 研发部 / ACTIVE | 初始仅 `EMPLOYEE` | 普通用户拒绝、授权/撤权/重授权生命周期 |
| `employee.marketing` | 市场部 / ACTIVE | `EMPLOYEE` | 普通用户入口和直接 URL 拒绝 |
| `finance.approver` | 财务部 / ACTIVE | `FINANCE_APPROVER`；存在一个当前待办 | 待办不产生统计权、授权后空数据、撤权后页面失效 |
| `pending.manager.7c` | 无正式部门 / PENDING_CONFIRMATION | 临时角色夹具 | 无正式部门拒绝 |
| `disabled.dept.manager.7c` | 临时停用部门 / ACTIVE | 临时角色夹具 | 部门停用拒绝 |

统计数据夹具覆盖：

- 研发部五条正式提交申请：四种业务类型，状态为审批中 1、通过 2、驳回 1、撤回 1；
- 研发部一条草稿；
- 市场部一条已通过申请；
- 研发部下级部门一条已通过申请；
- 一条申请的申请人当前属于市场部，但申请记录 `department_id=1`；
- 已通过金额包含超过 JavaScript 安全整数范围的分值，用于检验精确传输和显示；
- 研发审批岗位和历史审批记录、财务当前待办均使用 V1–V8 的真实关系和外键结构。

夹具完成后补齐了对应采购、差旅和报销业务明细，避免统计专用头记录影响既有申请页面回归。

## 5. 真实 HTTP 验收矩阵

所有下表请求均经过真实 8080 Spring Boot 服务和 33418 MySQL。浏览器 `fetch` 和 Playwright API 请求只负责发出 HTTP 请求，没有使用 MockMvc。

### 5.1 认证、授权和范围

| 场景 | 实际状态 | 结果 |
|---|---:|---|
| 未登录 GET 部门统计 | 401 | `AUTHENTICATION_REQUIRED`，通过 |
| 普通用户 GET 部门统计 | 403 | 无统计正文，通过 |
| 普通用户调用管理员角色授予 | 403 | 不能自授角色，通过 |
| 有 `DEPARTMENT_MANAGER` 且有正式部门 | 200 | 返回研发部范围，通过 |
| 仅审批岗位且已有审批历史，撤销统计角色后重新登录 | 403 | 岗位和历史不产生统计权，通过 |
| 有当前待办但无统计角色 | 403 | 待办不产生统计权，通过 |
| 无正式部门 | 403 | 无统计正文，通过 |
| 正式部门停用 | 403 | 无统计正文，通过 |
| `departmentId=2` | 422 | 参数被拒绝，范围未改变，通过 |
| `departmentCode=MARKETING` | 422 | 参数被拒绝，范围未改变，通过 |
| 其他部门申请 | 不计入 | 通过 |
| 下级部门申请 | 不计入 | 通过 |
| 草稿 | 不计入 | 通过 |
| 申请人当前部门与申请记录部门不同 | 按 `applications.department_id` 计入研发部 | 通过 |

日期请求 `from=2026-12-01&to=2026-12-03` 返回 3 条，结束日期 23:59:59.999 的记录被计入，12 月 4 日记录未计入；已通过金额为 `9007199254740993` 分，验证了左闭右开边界和整数精度。

### 5.2 Session 与授权版本

`employee.rd` 的真实 HTTP 序列：

1. 初始 Session 请求部门统计：403。
2. 管理员授予 `DEPARTMENT_MANAGER`：200。
3. 使用同一幂等键重放授予：200；数据库只有一条幂等记录和一条 `ROLE_GRANTED` 审计。
4. 授予前建立的用户 Session 再请求：401。
5. 重新登录后请求：200。
6. 管理员撤销角色：200。
7. 使用同一幂等键重放撤销：200；数据库只有一条幂等记录和一条 `ROLE_REVOKED` 审计。
8. 撤销前建立的用户 Session 再请求：401。
9. 重新登录后请求：403。
10. 管理员重新授予角色后，旧 Session 再请求：401；重新登录后恢复为 200。

该序列证明角色变化递增 `authorization_version`，`AccountStatusFilter` 会使旧认证状态失效；重新认证后权限以当前数据库角色为准。Service 同时逐请求复核角色和部门状态。

`manager.rd` 在撤销角色前可访问；撤销后旧 Session 返回 401，重新登录后返回 403。数据库仍保留其研发审批岗位和历史审批记录，证明这两类业务关系不能替代统计角色。恢复角色后管理链路正常。

### 5.3 CSRF 与 Cookie

| 场景 | 实际状态 | 结果 |
|---|---:|---|
| 管理员角色写请求缺少 CSRF Token | 403 | 通过 |
| 管理员角色写请求使用错误 Token | 403 | 通过 |
| 正确 Token + 管理员 Session | 200 | 通过 |
| 正确 Token + 普通用户 Session | 403 | 管理权限拒绝，通过 |

浏览器实际收到 `JSESSIONID` 和 `XSRF-TOKEN`。Session Cookie 为 HttpOnly、SameSite=Lax；CSRF Cookie 可由 SPA 读取并通过 `X-XSRF-TOKEN` 回传。环境使用 loopback HTTP，因此 Cookie 的 `Secure=false` 仅描述本次验收环境，不能解释为生产 HTTPS Secure Cookie 已通过。

## 6. 数据库与接口一致性

### 6.1 专项夹具快照

专项 4/4 执行时，研发部 SQL 聚合为：

```text
正式申请总数 5
审批中 1 / 已通过 2 / 已驳回 1 / 已撤回 1
PROCUREMENT 2 / TRAVEL 1 / REIMBURSEMENT 1 / CUSTOM 1
已通过金额 9007199254741000 分
2026-12 月趋势 5
```

接口响应与以上值逐项相同。市场部的 999 分和下级部门的 888 分没有进入结果；研发部草稿没有进入总数。页面将金额完整显示为 `90071992547410.00` 元。

### 6.2 回归场景后的再次对照

采购通过/驳回回归又在研发部产生两条正式申请。最终再次通过独立 HTTP Session 请求接口，并用 SQL 对照：

| 指标 | HTTP | SQL |
|---|---:|---:|
| 正式申请总数 | 7 | 7 |
| 审批中 | 1 | 1 |
| 已通过 | 3 | 3 |
| 已驳回 | 2 | 2 |
| 已撤回 | 1 | 1 |
| 已通过金额（分） | `9007199254781000` | `9007199254781000` |
| PROCUREMENT | 4 | 4 |
| TRAVEL | 1 | 1 |
| REIMBURSEMENT | 1 | 1 |
| CUSTOM | 1 | 1 |
| 2026-12 月趋势 | 7 | 7 |

状态合计、类型合计均等于总数，未出现 JOIN 放大或分页式重复计算。

## 7. Chrome / Playwright 验收

新增专项文件：`code/frontend/e2e/department-statistics-acceptance.spec.ts`。

最终组合执行：

```text
Running 4 tests using 1 worker
4 passed (20.4s)
```

| Chrome 场景 | 结果 | 主要证据 |
|---|---|---|
| HTTP、CSRF、授权生命周期、Session 失效和部门范围 | PASS | 实际网络状态码、Cookie 属性、响应 JSON、幂等重放 |
| 审批岗位和历史审批记录不替代统计角色 | PASS | 撤权后旧 Session 401，重新登录 403，数据库关系仍存在 |
| 页面、图表、空数据、错误状态和撤权 | PASS | 页面和网络响应同时断言；撤权后请求 401，刷新跳转登录 |
| 无正式部门和停用部门 | PASS | 两类用户均由服务端返回 403 |

页面专项确认：

- 部门负责人能看到“部门统计”入口；普通用户看不到；
- 普通用户直接输入 `/statistics/department` 被前端守卫送回工作台，直接请求后端仍为 403；
- 页面显示当前部门、类型分布、状态分布、已通过金额和月趋势；
- 页面没有部门下拉、下级部门或跨部门选择；
- 空部门显示稳定零值和空状态；
- 网络失败显示错误 Alert，恢复网络后可重新加载；
- 撤销角色后旧页面请求返回 401，刷新后进入登录页；
- 页面刷新后权限和数据重新从服务端取得。

### 7.1 截图证据

有数据页面：

![研发部部门统计](work/6A-7C-evidence/department-statistics-populated.png)

空数据页面：

![财务部空统计](work/6A-7C-evidence/department-statistics-empty.png)

| 文件 | SHA-256 |
|---|---|
| `department-statistics-populated.png` | `89dc483d38b5871cf5385a1bfebca82102ab98416353d89c90ca59482f626ca9` |
| `department-statistics-empty.png` | `3a6cf4525691056e78a8f75927606aea2df2547d7a25f1fdacc85be8784b91db` |

## 8. 回归结果

| 层级 | 命令/场景 | 结果 |
|---|---|---|
| Maven 编译 | Spring Boot 启动前 Maven `testCompile` | 71 个测试源文件，0 编译错误 |
| DB-independent | 部门/管理员/个人统计及部门管理契约测试 | 20/20，通过 |
| 前端静态检查 | `npm run typecheck` | 通过 |
| 前端生产构建 | `npm run build` | 1790 modules transformed，通过 |
| MyBatis XML | 解析 mapper 下全部 XML | 11/11，通过 |
| 专项 Chrome | `department-statistics-acceptance.spec.ts` | 4/4，通过 |
| 个人/管理员统计与工作台 | 既有 `server-side workbench filtering, pagination and statistics authorization` | 1/1，通过 |
| Session/CSRF 与采购审批 | 既有 `protected routes, CSRF, procurement approval and rejection` | 1/1，通过 |

采购回归覆盖创建、提交、部门审批、财务审批、驳回、无关用户隔离、退出后访问和 CSRF。工作台回归覆盖服务端分页/筛选、个人统计、普通用户拒绝管理员统计、管理员统计和已办筛选。

6A-6A 已通过的差旅—报销、附件和通知场景没有因本阶段两个改动文件而改变：本阶段生产修复只涉及部门统计页金额文本 CSS，新增文件为专项 Playwright 用例。没有重复运行全部 6A-6A 套件。

## 9. 发现的问题与处理

### 9.1 临时 MySQL 时区表

首次后端启动在 Flyway 获取连接前失败：空实例未加载 MySQL 系统时区表，而默认连接串要求把 Session 强制设为 `Asia/Shanghai`。该次没有执行 Migration。

处理：使用已在 6A-7B 集成测试中验证的 JDBC `serverTimezone=Asia/Shanghai` 参数重新启动。没有修改生产配置、MySQL 全局设置或 Migration。随后空库 V1–V8 成功。

### 9.2 统计夹具不完整导致既有采购脚本首次失败

首次运行既有采购浏览器场景时，新建页面显示 `Persistence service unavailable`，脚本等待“采购原因”至 120 秒超时。原因是最初的统计夹具只插入申请头，已通过采购被报销来源查询读取时缺少对应业务明细。

处理：只在隔离库补齐夹具的采购、差旅和报销明细，没有修改生产代码或降低测试断言。相同采购场景重跑为 1/1 通过。

### 9.3 超大金额视觉截断

复现：接口和 DOM 均为 `90071992547410.00` 元，但六列指标卡在 1300px 视口中截断末尾字符。

修复：`DepartmentStatisticsView.vue` 的 `.amount-card strong` 增加 `overflow-wrap:anywhere`。修复不改变金额值、DTO 或统计 SQL。修复后：

- `npm run typecheck` 通过；
- `npm run build` 通过；
- Chrome 页面场景通过；
- 截图显示完整金额。

## 10. V1–V8 完整性

V1–V8 相对 HEAD 无差异，SHA-256 与 6A-7B 一致：

| Migration | SHA-256 |
|---|---|
| V1 | `64aeabb2ce11adcf953827a7c3ad4f7f04251d7cc3f6019065f9c623bdd92e93` |
| V2 | `a816c16cf9db9c9e09098e2a61e2034dbb4ca1eb6f1297e1587523eac111a664` |
| V3 | `432f697724b60ef0f323bc7e7dbe9d06ecec4d40e089de3e431307aa19be4bd7` |
| V4 | `0b2573004227dd1dfb583ae74c66b6b1805ea8f4678ddcf49cd3cfb73c97f073` |
| V5 | `b48e02ae446dad34aaaa4f945b03fe9a6d1c5dfd0e161d79ccc4d7e73bf0c76f` |
| V6 | `e55556556d05bb2984fb70616822ae4ec1b739ecb49f6381d62d92a6ecce0791` |
| V7 | `9c9370847960ca2a79d5d693b2880c808bf9565af91eeb5cd1cccfc447c08ff4` |
| V8 | `a86b7fb5f9a2b3af8d6624b0fd43b416c88ceacb211257093db32cce9d8cb2fd` |

工作区原有 V9 文件未修改、未复制到默认 classpath、未发现、未执行。

## 11. 修改文件

本阶段新增或修改：

| 文件 | 原因 |
|---|---|
| `code/frontend/e2e/department-statistics-acceptance.spec.ts` | 新增真实 HTTP、Session、CSRF、MySQL 数据和 Chrome 专项验收 |
| `code/frontend/src/views/DepartmentStatisticsView.vue` | 修复超大整数金额在指标卡中的视觉截断 |
| `docs/work/6A-7C-evidence/department-statistics-populated.png` | 保存有数据页面验收截图 |
| `docs/work/6A-7C-evidence/department-statistics-empty.png` | 保存空数据页面验收截图 |
| `docs/6A-7C-department-manager-statistics-http-browser-acceptance.md` | 本报告 |

未修改后端生产逻辑、V1–V8、V9、数据库结构或部署配置。

## 12. 资源清理和 Git 状态

清理结果：

- 本阶段 Vite 5173：已停止；
- 本阶段 Spring Boot 8080：已停止；
- 本阶段 MySQL 33418：已正常关闭；
- 本阶段临时数据库、数据目录、附件目录和临时日志：已删除，不可恢复；
- 既有 MySQL 3306：仍在监听；
- WSL：未启动、未停止；
- Docker：未使用。

报告生成前：

- 分支仍为 `master`；
- HEAD 与 `origin/master` 仍为 `749d798b5485598f7a651b9e08f7dea666e1cc1c`；
- 暂存区 0 项；
- tracked 工作区变化 18 项；
- 未跟踪文件约 4154 个，包含用户历史资产、6A-7B 文件、本阶段测试和证据；
- 未提交、未推送。

## 13. 限制与最终判定

本阶段使用 loopback HTTP，没有验证生产 HTTPS 下的 Secure Cookie。该限制不影响本阶段对 Session 身份、CSRF、角色权限、撤权失效和部门数据隔离的结论，也没有修改生产 Cookie 策略。

真实 HTTP、真实 MySQL 和真实 Chrome 已覆盖本阶段规定的核心场景；权限、范围、Session 失效、统计口径和页面行为均符合 6A-7A/6A-7B 契约。最终状态：

`PASS`
