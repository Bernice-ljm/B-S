# 6A-6A 剩余核心业务浏览器验收报告

## 1. 结论

最终状态：`PASS_WITH_LIMITATIONS`

2026-12-16 在本阶段专属 MySQL 8.4.13 空库、真实 Spring Boot HTTP 服务、真实 Vue 开发服务和 Google Chrome（Playwright channel）上，新增的 2 个浏览器场景与 6A-6 的 5 个既有场景一次性回归 **7/7 通过**。差旅到报销、附件、通知、工作台查询以及个人/管理员统计的主要课程闭环均取得真实浏览器证据。

状态保留限制的原因不是已发现核心缺陷，而是：没有现成 HTTPS 代理或测试证书，故未验收 HTTPS `Secure` Cookie；待办和已办验证了真实服务端筛选但未分别制造足够数据切换第二页；统计验证了真实数据、用户隔离和管理员权限，但未穷举所有时间范围与空数据组合；部门负责人授权统计仍是已知未完成功能，且未被个人或管理员统计冒充。

## 2. 开始前状态与保护边界

- 分支：`master`。
- HEAD：`749d798b5485598f7a651b9e08f7dea666e1cc1c`。
- `origin/master`：同一提交，ahead/behind 为 0/0。
- 暂存区：开始前为空，结束时仍为空。
- 工作区已有 6A-5A、6A-6 的 tracked 修改、大量未跟踪文档、V9 文件及用户资产；均原样保留。
- 未执行 `reset/clean/restore/stash`，未执行 `git add`，未提交、未推送。
- 未连接、修改、停止或重启已有 `127.0.0.1:13317`、`127.0.0.1:14327` MySQL 容器；检查时其容器分别仍为 `c20bbf3a8a7b...` 与 `d1c1e980a193...`，restart count 保持 0。

## 3. 环境与数据库身份

| 项目 | 本阶段事实 |
| --- | --- |
| run id | `6a6a-20261216T123402Z-fe4eb924` |
| MySQL | 8.4.13 |
| schema | `bs6a6a_324fac1db8` |
| endpoint | `127.0.0.1:32768` |
| container | `edu-zju-approval-6a6a-20261216T123402Z-fe4eb924-mysql` |
| container ID | `ad955885954edd2923c6ba73fc3b008306fb5a8bc9c3782d271e6abae796bef9` |
| server UUID | `faa4a4be-f94c-11f1-852a-428adc17d078` |
| 存储 | 本阶段专属 tmpfs，restart policy `no` |
| 后端 | `http://127.0.0.1:8080` |
| 前端 | `http://127.0.0.1:5173` |
| 浏览器 | Google Chrome，经 Playwright 驱动 |

数据库从空库显式执行课程 V1–V8。Flyway history 为 `1,2,3,4,5,6,7,8`，最终版本 V8，V9 数量为 0；共 38 张课程表。执行时 V1–V8 checksum 分别为 `962185223`、`-1061352141`、`-1111873259`、`-1639361173`、`1468195063`、`-219109695`、`1049638107`、`-1870567753`。工作树和暂存区均没有 V1–V8 Migration diff。

## 4. 覆盖矩阵

| 场景 | 6A-6 证据 | 6A-6A 结果 | 证据层级 |
| --- | --- | --- | --- |
| 管理员处理待确认用户 | 已通过 | 回归通过 | Chrome + HTTP + MySQL |
| 用户注册与受限账号 | 已通过 | 回归通过 | Chrome + HTTP + MySQL |
| Session、CSRF、采购通过/驳回 | 已通过 | 回归通过 | Chrome + HTTP + MySQL |
| 两节点自定义流程与冻结审批人 | 已通过 | 回归通过 | Chrome + HTTP + MySQL |
| 网络失败后的可恢复错误 | 已通过 | 回归通过 | Chrome + HTTP |
| 差旅到关联报销闭环 | 未覆盖 | 通过 | Chrome + HTTP + MySQL |
| 附件上传、下载及权限隔离 | 部分 HTTP | 通过 | Chrome + HTTP + 文件字节校验 + MySQL |
| 通知单条/全部已读 | 未覆盖 | 通过 | Chrome + HTTP + MySQL |
| 我的申请筛选与分页 | 部分接口 | 通过 | Chrome + 服务端 HTTP 响应 |
| 待办/已办筛选 | 业务链路中使用 | 通过关键词/结果筛选；分页切页未穷举 | Chrome + 服务端 HTTP 响应 |
| 个人统计 | 接口证据 | 通过 | Chrome + HTTP + MySQL |
| 管理员统计与越权拒绝 | 接口证据 | 通过 | Chrome + HTTP + MySQL |
| HTTPS Secure Cookie | 未执行 | 未执行 | 环境限制 |

## 5. 新增浏览器场景实测

### 5.1 差旅—报销、附件、通知和授权隔离

场景以 `employee.rd` 创建过去日期范围内的差旅，填写事由、杭州到上海行程、预算 `1200.45`、同行人并上传两个真实 1×1 PNG。部门负责人完成差旅审批后：

- 申请状态为 `APPROVED`，行程与同行人详情可见；
- 浏览器下载 `travel-proof-a.png`，下载 Buffer 与上传 Buffer 完全一致；
- `employee.marketing` 访问他人申请详情得到 403；
- 无权附件下载按既定防枚举契约返回 404；
- 无关用户尝试重新绑定附件得到 403，且数据库没有额外绑定；
- 无关用户通知列表中不存在该申请通知。

申请人随后在浏览器中将差旅通知单条标为已读，切换“已读”筛选并刷新后状态仍持久化。再以该已批准差旅为来源创建报销，三条无票例外费用均位于差旅期间，金额为 `100.00 + 200.00 + 300.00 = 600.00`。部门负责人和财务审批人依次通过后，最终报销状态、来源关联、三条费用、无票原因、金额和通知均正确；“全部标为已读”刷新后仍生效。

过程中两次失败证明服务端规则真实生效：费用使用验收当天但不在差旅期时返回 422 `expense date must fall within the linked travel period`；改成未来差旅日期后返回 422 `expense date cannot be in the future`。测试最终改为相对当前日期生成过去差旅和费用日期，没有降低或绕过校验。

### 5.2 工作台和统计

浏览器通过真实 201 创建 11 条唯一标题的差旅草稿，然后在“我的申请”执行：

- 每页数量改为 10，HTTP 请求带 `size=10`；
- 切换第二页，HTTP 请求带 `page=1`；
- 关键词和差旅类型筛选后页码重置为 0；
- 服务端响应 `total=11`、当前页 10 条，全部为 `TRAVEL` 且标题匹配关键词；
- 页面渲染服务端首条记录；
- 不存在关键词返回真实空结果和空状态。

审批流程中待办页面多次使用服务端 `keyword` 定位当前用户有效任务；已办页面使用 `result=APPROVED` 服务端筛选。普通用户的个人统计页面数字与 `/api/statistics/me` 返回一致；普通用户访问 `/api/admin/statistics` 得到 403，访问管理员统计路由被重定向；管理员登录后，管理员统计页面与真实 API 总数一致，并展示采购、差旅、报销分类。

## 6. 发现并修复的真实缺陷

### 6.1 通知 API 被安全配置默认拒绝

通知 Controller、事务写入和前端页面均已存在，但 `SecurityConfig` 未列出 `/api/notifications/**`，请求落入 `.anyRequest().denyAll()`，真实页面显示 `Access denied` 且 Total 0。

最小修复是在管理员规则之后加入 `.requestMatchers("/api/notifications/**").authenticated()`。这没有公开通知接口，也没有改变 `NotificationService` 的 `recipient_id=当前用户` 数据隔离。`AuthenticationIntegrationTests` 新增了登录用户 200、匿名用户 401 的回归断言。

### 6.2 附件绑定检查顺序泄露资源状态

无关用户对他人已批准申请发起附件绑定时原返回 409，因为 `requireDraftOwner` 先暴露“非草稿”再检查所有者。修复后先检查申请归属，再检查草稿状态；所有者对终态申请仍得到原有 `NOT_DRAFT`，无关用户得到 403。新增单元测试确认无权请求不会继续读取附件或插入绑定。

无权下载继续返回 404，这是已有 `AttachmentServiceTests.unauthorizedBoundDownloadUsesNonEnumeratingNotFound` 明确冻结的防枚举契约，不改成 403。

## 7. 验证结果分级

| 层级 | 命令/范围 | 结果 |
| --- | --- | --- |
| 编译 | Maven 全量 `test-compile` | 69 个测试源文件，BUILD SUCCESS |
| DB-independent | 附件服务、文件签名/大小、通知、管理员统计相关测试 | 25/25，通过 25、失败 0、错误 0、跳过 0 |
| 真实 MySQL 回归 | `AttachmentServiceTests` + `AuthenticationIntegrationTests`（后者连接本轮 MySQL） | 合计 19/19；其中真实 Spring/MySQL 11/11，Flyway 校验 V1–V8 |
| 前端静态 | `npm run typecheck` | 通过 |
| 前端生产构建 | `npm run build` | 1787 modules transformed，成功 |
| MyBatis XML | 读取并解析 `mapper` 下 11 个 XML | 11/11，解析错误 0 |
| 新增 Chrome E2E | 2 个场景 | 2/2 通过 |
| 6A-6 Chrome 回归 | 5 个场景 | 5/5 通过 |
| 最终组合 Chrome E2E | 两个 spec 同进程串行执行 | **7/7 通过，1.6 min** |

最终通过日志和 trace 位于本机临时证据目录 `edu-zju-approval-6a6a-20261216T123402Z-fe4eb924-playwright-final`；失败定位过程的 trace 保留在同 run id 的 `rerun3` 至 `rerun7` 目录。它们用于区分测试夹具问题、服务端业务拒绝和真实缺陷，未把失败执行计为通过。

## 8. 数据库一致性核验

最终只读 SQL 结果：

- 申请：自定义已通过 2；采购已通过 2、已驳回 2；报销已通过 3；差旅已通过 9、草稿 66（多轮唯一标题的失败定位和分页数据均保留在本轮隔离库）。
- 工作流实例：已通过 16、已驳回 2；任务：已通过 23、已驳回 2；审批日志 43。
- 通知 61：未读 31、已读 30；重复通知身份组合 0。
- 附件 18、application bind 18、receipt bind 0；一个附件跨多个申请绑定的数量为 0。
- 差旅详情 75、报销详情 3、费用明细 9。
- workflow、task、approval log、notification、attachment bind、receipt 的孤儿计数全部为 0。
- 非草稿但缺 workflow、草稿却有 workflow、申请与 workflow 终态不一致的计数全部为 0。
- Flyway 最终 V8，V9 history 数量 0。

## 9. HTTPS Secure Cookie 评估

本阶段代码、Compose 和部署资料中没有可直接复用的 HTTPS 反向代理、测试证书、keystore 或现成 TLS E2E 配置。loopback HTTP 使用 `SESSION_COOKIE_SECURE=false`，仅限本轮验收；生产 profile 的 Secure Cookie 强制校验没有被修改。

依据“不得安装新环境或建设复杂证书系统”的边界，HTTPS E2E 标记为 `NOT_EXECUTED`。这不能解释为 Secure Cookie 已通过真实 HTTPS 验收，也不构成降低 Cookie 安全策略的理由。

## 10. 修改文件

本阶段新增或实际修改：

- `code/frontend/e2e/remaining-business-acceptance.spec.ts`：新增两个真实浏览器场景及稳定、符合业务规则的夹具。
- `code/backend/src/main/java/edu/zju/approval/config/SecurityConfig.java`：允许已认证用户进入通知 API。
- `code/backend/src/main/java/edu/zju/approval/attachment/AttachmentService.java`：所有权检查优先于状态检查；该文件还包含 6A-5A 先前已有的 uploader name 修改。
- `code/backend/src/test/java/edu/zju/approval/auth/AuthenticationIntegrationTests.java`：通知 API 认证边界回归。
- `code/backend/src/test/java/edu/zju/approval/attachment/AttachmentServiceTests.java`：附件状态防泄漏回归。
- `docs/6A-6A-remaining-business-e2e-acceptance.md`：本报告。

没有修改前端业务页面、数据库结构、V1–V8 Migration、V9、安全框架或环境配置。

## 11. 未覆盖项与影响

- HTTPS `Secure` Cookie：因无现成低成本 TLS 环境未执行，部署前必须在真实 HTTPS 终止环境验收。
- 待办/已办：真实审批场景和服务端筛选已通过，但没有为两个列表分别制造超过一页的数据进行页码和 page-size 切换；“我的申请”分页则已完整实测。
- 统计：个人与管理员真实数据及越权边界已通过，但时间范围、空库展示和所有统计口径组合未在浏览器中逐项穷举；后端相关离线测试通过。
- 部门负责人授权统计：仍未完成，未冒充为个人或管理员统计，本阶段也未越界实现。
- 未执行全量后端测试套件；本阶段运行的是全量 testCompile、25 个相关 DB-independent 测试、11 个真实 Spring/MySQL 认证回归及真实浏览器组合回归。

## 12. Git 与停止状态

- HEAD 和 `origin/master` 仍为 `749d798b5485598f7a651b9e08f7dea666e1cc1c`。
- 暂存区为空。
- 未提交、未推送。
- 所有开始前 tracked 修改、删除和未跟踪资产均保留。
- V1–V8 没有工作树或暂存区差异；V9 未发现、未执行。
- 本阶段创建的后端、前端、MySQL 容器、网络和 WSL 私有数据库目录已清理；本机 `%TEMP%` 下以本轮 run id 命名的附件与 Playwright trace 证据暂时保留，便于审阅复现。没有触碰已有 13317/14327 数据库资源。

