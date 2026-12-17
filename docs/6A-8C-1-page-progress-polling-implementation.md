# 6A-8C-1：页面内审批进度轮询与变化提示

验收日期：2026-12-17  
最终状态：`PASS_WITH_LIMITATIONS`

## 1. 结论

本阶段在现有持久化站内通知上增加了唯一的页面内轮询生命周期，没有新增后端接口、数据库结构、Migration 或第三方依赖。认证后的全局 `AppLayout` 每 30 秒复用 `GET /api/notifications/unread-count`；未读数增加时显示可点击的 Element Plus 轻提示，点击进入通知中心。提示不包含前端推断的申请状态或正文，通知列表和申请详情继续使用原有后端鉴权。

真实 MySQL 8.0.46、Spring Boot HTTP、Vite 和 Google Chrome（Playwright `channel: chrome`）专项最终为 3/3 通过。双独立浏览器 Session 中，审批人处理差旅申请后，申请人页面没有刷新便在下一轮发现变化；提示可进入通知中心并打开已批准申请。真实 Session 失效后的轮询得到 401，随后停止；退出后跨越一个完整周期也没有新请求。

状态保留限制的唯一原因是：本机 Playwright 管理的 Chrome 页面在 headless 和 headed 模式下切换自动化标签时都持续报告 `document.visibilityState=visible`，未获得原生标签隐藏事件证据。纯控制器测试已覆盖 hidden/visible，真实 Chrome 页面也通过触发同一个 `visibilitychange` 接入路径验证了 31.5 秒暂停和恢复时立即刷新，但后者不能冒充原生标签切换。因此本阶段不是无条件 `PASS`。

## 2. 实施前代码证据与最小方案

实施前确认：

- `code/frontend/src/layouts/AppLayout.vue` 是认证后唯一全局布局；原实现只在用户 ID/状态变化时刷新一次未读数，没有定时器。
- `code/frontend/src/api/notifications.ts` 已有 `GET /notifications/unread-count`，并维护全局 `notificationState.unreadCount`。
- `code/frontend/src/api/auth.ts` 的 Axios 401 拦截器会清空 `authState.user` 和 CSRF 状态；`logout()` 也会清空身份。
- 后端 `NotificationController` 从 `CurrentUser` 取得调用者；`NotificationService.unreadCount()` 使用 `recipient_id=? AND read_at IS NULL`。`/api/notifications/**` 只允许已认证用户。
- `NotificationsView.vue` 的通知点击仍先标已读再进入申请详情；详情权限由后端独立判断。
- 项目没有 Vitest/Jest，已有 Playwright 1.57、TypeScript、vue-tsc 和真实 Chrome，不安装新依赖。

据此采用纯 TypeScript 单实例控制器，由 `AppLayout` 唯一持有；不轮询待办摘要，不新增复杂接口。

## 3. 修改文件

| 文件 | 变更 |
| --- | --- |
| `code/frontend/src/notifications/notificationPolling.ts` | 新增可注入、可确定性测试的单实例轮询控制器 |
| `code/frontend/src/layouts/AppLayout.vue` | 接入认证身份、页面可见性、轻提示、跳转与卸载清理 |
| `code/frontend/src/main.ts` | 引入 Element Plus Notification 样式 |
| `code/frontend/e2e/notification-polling-controller.spec.ts` | 新增 6 个控制器逻辑测试 |
| `code/frontend/e2e/page-progress-polling-acceptance.spec.ts` | 新增真实 HTTP、Session 失效和双 Session Chrome 专项 3 个场景 |
| `docs/6A-8C-1-page-progress-polling-implementation.md` | 本报告 |

`AppLayout.vue` 在本阶段开始前已经包含未提交的部门统计导航改动；本阶段仅局部增加轮询接入，没有覆盖该既有工作。

## 4. 轮询生命周期与请求策略

### 4.1 启停规则

- 仅当 `authState.user.status === ACTIVE` 且有用户 ID 时启动。
- 同一 identity 重复 `start()` 为严格幂等，避免 watcher 重复触发产生第二实例。
- 账号切换会先停止旧 generation、清除定时器和未读基线，再为新用户建立基线；首次成功只设置基线，不弹提示。
- 页面隐藏时清除定时器；重新可见时立即刷新一次，再恢复周期。
- 退出按钮在调用后端 logout 前先停止轮询；401 拦截器清空身份后，watcher 同样停止。
- 组件卸载时移除 `visibilitychange` listener 并 dispose；晚到响应通过 generation/identity 检查丢弃。

### 4.2 并发与退避

- 正常间隔：30,000 ms。
- 连续失败：30,000 / 60,000 / 120,000 ms，120 秒封顶；成功后恢复 30 秒。
- 同一时刻最多一个未读计数请求在途；在途期间的刷新请求只合并为一次后续刷新。
- 页面隐藏、身份无效或已 dispose 时不安排下一轮。

专项诊断运行记录到的连续请求时间戳为 `1797507615357`、`1797507645385`、`1797507675417`，实际间隔分别为 30,028 ms 和 30,032 ms。最终通过用例继续断言正常间隔在 28,000–35,000 ms 内，隐藏事件测试窗口为 31,500 ms，窗口内请求数为 0。

## 5. 变化提示与原有语义

轮询只比较服务端未读总数。首次响应和账号切换仅建立新基线；数量不变不提示，数量下降则更新基线，之后只对新的增长提示一次。提示内容为“审批进度有新变化 / 新增 N 条未读通知，点击查看”，持续 7 秒并使用 `polling-notification-change` 测试类名。

点击提示只进入 `/notifications`。通知正文、业务状态、申请 ID 和权限均不由轮询推断。通知单条/全部已读、`(recipient_id,event_key)` 去重、通知详情跳转和申请详情后端鉴权没有修改。

## 6. 权限、Session 与 HTTP 证据

专项测试使用真实 5173 前端代理、8080 Spring Boot、真实 Cookie Session 和 33419 MySQL，没有使用 MockMvc。

| 场景 | 实际结果 |
| --- | --- |
| 匿名请求未读计数 | 401 |
| `employee.rd` 请求自己的未读数 | 200，`count` 为数字 |
| `manager.rd` 独立 Session 请求自己的未读数 | 200，服务端按该 Session 当前用户统计 |
| 申请人退出后再次请求 | 401 |
| 清除真实浏览器 Session Cookie 后的下一轮 | 401；`authState.user` 被清空 |
| Session 失效后再观察 31.5 秒 | 没有后续轮询请求 |
| 退出后再观察 31.5 秒 | 没有后续轮询请求 |

轮询接口是只读 GET，不需要 CSRF。通知全部已读和业务提交/审批仍使用现有 `XSRF-TOKEN` / `X-XSRF-TOKEN` 双提交约定；专项业务夹具通过真实 CSRF 写请求创建、提交和审批，没有关闭或绕过 CSRF。

## 7. Chrome / Playwright 双 Session 验收

最终命令：

```text
npx playwright test e2e/page-progress-polling-acceptance.spec.ts --project=chromium
Running 3 tests using 1 worker
3 passed (3.7m)
```

核心双 Session 场景耗时 2.6 分钟，步骤和结果如下：

1. Session A 以 `employee.rd` 登录，清除其已有未读并等待一个真实 30 秒周期建立零基线。
2. A 通过真实浏览器 HTTP 创建并提交差旅申请。
3. 独立 Session B 以 `manager.rd` 登录，在真实待办页面查询该申请并完成审批。
4. A 未刷新页面，在下一轮看到轻提示；此时 URL 仍为原工作台页面。
5. A 点击提示进入通知中心，找到对应业务通知，再点击进入申请详情。
6. 详情返回 `APPROVED`，证明跳转后的原有资源权限链仍生效。
7. 再跨越一个轮询周期，没有重复提示堆积。
8. A 退出后跨越一个轮询周期，没有继续访问未读接口。

隐藏页部分在真实 Chrome 页面上触发与浏览器相同的 `visibilitychange` 事件，确认 31.5 秒内无请求、恢复后立即发出一次请求。由于本机自动化标签未产生原生 hidden 状态，该项按限制处理，详见第 12 节。

## 8. 测试与回归分级

| 层级 | 范围 | 结果 |
| --- | --- | --- |
| 前端控制器逻辑 | 启动资格、基线/增长/下降、隐藏/恢复、停止/卸载、退避、在途锁/账号替换 | 6/6 |
| TypeScript | `npm run typecheck` | 通过 |
| 生产构建 | `npm run build` | 1,795 modules transformed，成功 |
| Maven 编译 | 全量 `test-compile` | 71 个测试源文件，0 编译错误 |
| DB-independent | `NotificationServiceTests` 5 + `NotificationPublisherIntegrationTests` 1 | 6/6 |
| 真实 HTTP/Chrome 专项 | 未登录/双用户/登出、Session 失效、双 Session 自动发现 | 3/3，3.7 分钟 |
| 既有浏览器回归 | 差旅—报销、附件、通知已读和权限隔离 | 1/1，18.5 秒 |
| 真实 MySQL只读核验 | Migration、通知唯一性/孤儿、专项申请终态 | 通过 |

前端控制器测试由 Playwright test runner 执行，但没有启动页面，故只计为前端逻辑测试，不冒充浏览器 E2E。`NotificationPublisherIntegrationTests` 使用 Mockito，也按 DB-independent 统计。

## 9. 真实 MySQL 与数据一致性

隔离身份：

| 项目 | 值 |
| --- | --- |
| MySQL | Community Server 8.0.46 |
| endpoint | `127.0.0.1:33419` |
| schema | `bs_6a8c1_test` |
| 数据目录 | 系统临时目录 `6a8c1-20261217-193900/mysql-data` |
| 现有实例 | 本机 3306 保持运行，未连接、未修改 |

后端从空库启动日志显示验证并依次执行 8 个 Migration，最终为 V8。只读 SQL 结果：

```text
FLYWAY=1,2,3,4,5,6,7,8 FINAL=8 V9=0
NOTIFICATION_DUPLICATES=0
ORPHAN_NOTIFICATIONS=0
POLL_TITLES=1 APPROVED=1
```

最终业务回归还生成了正常的差旅、报销、任务和通知数据；没有通过直接 SQL 修改业务结果。

## 10. 缺陷与修复记录

首轮真实 Chrome 退出测试发现：点击退出没有发出 `/api/auth/logout`。根因是控制器把浏览器原生 `clearTimeout` 直接保存为对象字段，再以字段方法形式调用，浏览器可能因错误 receiver 抛出 `Illegal invocation`，导致 `signOut()` 在后端 logout 前中断。

最小修复是将默认取消函数改为闭包 `timer => clearTimeout(timer)`。修复后：

- 控制器测试 6/6；
- 真实退出后跳转登录页；
- 退出后未读接口为 401；
- 跨越 31.5 秒无后续轮询；
- 最终专项 3/3 通过。

首轮尝试使用 Chrome `Page.setWebLifecycleState(frozen)` 验证隐藏页，但该命令不触发 `visibilitychange`，仍按 30 秒发出请求。该结果被判定为无效夹具而非通过证据，没有放宽断言。

## 11. V1–V8 / V9 边界

V1–V8 没有工作区或暂存区差异，最终 SHA-256 与 6A-7B/6A-7C 记录一致：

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

工作区原有 V9 文件没有修改，Maven 默认资源继续排除它；本阶段数据库 history 的 V9 数量为 0。没有启用 `v9-extension`。

## 12. 限制

1. 未取得本机 Playwright 管理窗口中的原生标签 `hidden` 状态。控制器与真实页面事件接入均已验证，但仍应在人工浏览器验收时切换到其他标签，观察 Network 面板确认暂停；这不影响认证、通知发现、去重和退出/Session 失效结论。
2. 页面内提示依赖页面保持打开；本阶段按范围不支持页面关闭后的 Web Push、系统通知、邮件或 App 推送。
3. 轮询仅发现未读通知增长，不提供待办摘要；通知内容和业务状态必须进入原通知中心/详情查询。
4. 使用 loopback HTTP，未验证生产 HTTPS Secure Cookie；没有因此修改 Cookie 策略。

## 13. Git 与工作区保护

阶段开始时：`master`，HEAD 与 `origin/master` 均为 `749d798b5485598f7a651b9e08f7dea666e1cc1c`，暂存区为空；已有 18 项 tracked 变化和大量未跟踪历史资产。本阶段保留了全部既有修改、删除和未跟踪文件。

没有执行 `git clean/reset/restore/stash/add/commit/push`，暂存区保持为空。没有安装依赖，没有修改后端生产代码、测试、Migration、部署配置或通知数据库逻辑。

隔离 MySQL、Spring Boot 和 Vite 均已停止，8080、5173、33419 均不再监听；两个以 `6a8c1-20261217-` 开头的本阶段系统临时目录已移入回收站，原临时数据库和日志在回收站清空前仍可恢复。现有 MySQL 3306 继续监听，未停止、未连接、未修改；WSL 和其他用户资源未停止、未修改。

结束核对：分支仍为 `master`，HEAD 与 `origin/master` 仍为 `749d798b5485598f7a651b9e08f7dea666e1cc1c`；暂存区 0 项。本阶段新增的两个测试文件、轮询控制器和报告均未暂存，授权范围外的工作区资产保持原状。

最终判定：`PASS_WITH_LIMITATIONS`
