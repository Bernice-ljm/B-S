# 6A-1A 实施报告

## 结论

6A-1A-I 已按 `docs/6A-1A-design-contract.md` 完成，未进入 6A-1B/1C。实现保持三态账号模型，新增注册、待确认受限 Session、本人资料读写和对应前端页面。未增加或修改 Migration，V1–V7 保持不变。

## 实现范围

新增 API：

- `GET /api/auth/registration-options`：公开读取活动部门注册选项。
- `POST /api/auth/register`：严格字段注册，成功返回 201，不建立认证 Session。
- `PATCH /api/auth/me`：只更新提交的 `fullName`、`email`。

注册事务规范化用户名、姓名和邮箱，校验密码字符数及 UTF-8 72 字节边界，使用现有 BCrypt。事务写入 `PENDING_CONFIRMATION` 用户（正式部门为空、不写角色）和 `DEPARTMENT_JOIN/PENDING` 申请。唯一键冲突统一为 409，部门不可用和未知/越权字段为 422，持久层故障为受控 503。

认证链允许 `ACTIVE` 与 `PENDING_CONFIRMATION` 使用正确密码登录。Session principal 保存账号状态快照；`AccountStatusFilter` 每个认证请求读取数据库状态。待确认账号仅放行 CSRF、本人资料、退出和注册辅助读取，业务请求返回 `403 ACCOUNT_PENDING_CONFIRMATION` 且保留 Session。账号删除、停用或状态快照变化返回 401 并销毁 Session；数据库故障仍返回 503，不误删 Session。既有登录 Session ID 与 CSRF Token 轮换逻辑未削弱。

前端新增 `/register`、`/profile`，登录页增加注册入口。注册页使用真实部门与注册 API，成功明确显示待确认且不进入工作台。资料页显示状态、正式部门、申请部门、角色，只允许姓名和邮箱编辑。待确认登录和业务路由均导向资料页；HTTP 401 清理本地认证与 CSRF，待确认 403 不清理 Session。

## 修改文件

后端主要文件：

- `auth`：`AuthController`、`AuthenticatedUser`、`DatabaseUserDetailsService`、`AccountStatusFilter`、`AuthResponse`、注册/资料 DTO 和响应 DTO。
- `user`：`UserIdentityService`、业务异常、新用户与 membership 写入模型、Mapper。
- `organization`：活动部门查询及行锁查询。
- `config/web`：Security 白名单和稳定错误映射。
- Mapper XML：用户定向写入、部门查询、membership 写入与查询。

前端主要文件：

- `src/api/auth.ts`、`src/api/types.ts`、`src/router/index.ts`。
- `src/views/RegisterView.vue`、`ProfileView.vue`、`LoginView.vue`。
- `src/layouts/AppLayout.vue`。

测试文件：

- `UserIdentityServiceTests`、`UserIdentityMySqlIntegrationTests`。
- 扩展 `AuthenticationIntegrationTests`、`AccountStatusFilterTests` 和既有 principal 测试夹具。
- 扩展 `frontend/e2e/system-acceptance.spec.ts`。
- 新增隔离执行器 `docs/work/6A-1A-e2e-runner.sh`。

## 数据库与回滚

没有 schema 变化，没有 V8。空库真实执行 V1–V7 成功，Flyway 报告 7 个 Migration、最终版本 V7。代码回滚可移除新增路由、服务、Mapper 与前端页面；已经合法注册的用户和 membership request 属于业务数据，不应批量删除。

## 资产保护

实施前分支为 `master`，HEAD 为 `16907d8805ccc8121737cc4243f0047148e26fe7`，暂存区为空。未执行 reset、clean、checkout、restore、stash、commit、push 或批量 add；未修改 V1–V7。用户原有 docs 删除、修改和未跟踪资产均未处理。真实数据库和 E2E 均使用随机命名隔离容器/数据库；运行后现有容器、网络、volume 与镜像状态保持不变。
