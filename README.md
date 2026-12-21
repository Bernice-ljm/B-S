# 企业审批系统

本仓库是 BS 体系软件设计课程的企业审批 Web 系统。当前本地实现覆盖用户与部门管理、有限系统配置、采购/差旅/报销/自定义申请、附件、顺序审批、通知、工作台、统计和流程模板可视化。

## 技术栈

- 前端：Vue 3、TypeScript、Vite、Element Plus、Vue Router
- 后端：Java 21、Spring Boot 3.5.16、Spring Security、MyBatis
- 数据库：MySQL 8.4、Flyway V1–V8、V10–V12（V9 延期且不执行）
- 安全：Session、HttpOnly / SameSite=Lax Cookie、CSRF、BCrypt、服务端资源授权、`authorization_version`
- 部署：Docker Compose、Nginx、独立 Flyway migrator、数据库和附件命名 Volume

## 已实现范围

- 注册、账号确认、登录、退出、个人资料及账号状态限制；用户名、邮箱与密码由前后端共同校验，注册者可申请 6 类白名单身份，高权限按部门管理员、总系统管理员和最高级审批账号分层审核后授予
- 管理员用户、部门、角色、按部门分组的身份审核、审计记录，以及组织名称、注册开关和附件上限等有限系统配置；部门系统管理员仅审核本部门普通身份，总系统管理员审核全组织普通身份与部门管理员，最高级账号仅审核总系统管理员
- 采购、差旅、报销和自定义申请的草稿、编辑、提交、撤回、删除与复制重提；线上采购提交要求链接与截图双证据，报销业务来源与复制来源分离
- 我的申请、待办、已办的查询、筛选和服务端分页
- 审批通过、驳回、审批历史、幂等、并发保护和流程 Snapshot
- 附件上传、业务绑定、鉴权下载及持久化；默认每申请 20 个、累计 50 MB、每费用项 5 张票据
- 站内通知、未读计数和页面内进度轮询；分组侧栏（移动端为遮罩导航）分别显示审批待办、未读通知和管理员身份审核的红色数字徽标
- 个人、管理员和部门负责人统计
- 流程模板创建、版本、发布、停启用和线性流程可视化
- 顺序节点内的单人审批、ALL 会签与 ANY_ONE 或签；有效期审批委托和超时催办
- 受控票据 OCR：识别结果必须由用户核对、确认或拒绝，不作为票据真伪证明
- 重复票据号码候选预警

流程模型按顺序节点运行，不宣称支持任意 DAG、并行网关、通用转办或无期限委托。会签和或签仅作用于单个顺序节点内的多名审批人。

## 版本与证据基线

- 当前本地 `master` HEAD：`260d4d0dbf192eb0dce5bd6dd67e06033c6028ea`；该提交已包含分层身份审核、Bonus 工作流能力及前后端结构调整。
- 当前工作区仍有未提交的前端视觉调整和本地交付文档；引用 GitHub 版本时应以实际 `origin/master` 为准。
- 最近真实验收以当前工作树为输入：原始 backend Docker context 无缓存构建通过，完整 Playwright 为 8 specs、24/24 passed、0 failed、0 skipped、0 flaky/retry。
- 当前完整后端 Maven 基线为 366 项（0 failure、0 error、112 skipped），前端 typecheck 与 production build 通过。跳过项主要依赖外部 MySQL 环境，不应写成已执行通过。
- 当前正式 Migration 源码集合为 V1–V8、V10–V12。V9 继续延期，构建门禁要求其不得进入 Docker context、JAR 或 Flyway history，也不得执行。
- 已有真实环境记录证明 `1..8,10,11` 可迁移且 V9 为 0；V12 及其组织注册范围能力仍需在独立空库中补充真实迁移和业务专项。

详细证据见：

- [`docs/6A-9C-7-full-playwright-suite-acceptance.md`](docs/6A-9C-7-full-playwright-suite-acceptance.md)
- [`docs/6A-9C-8B-docker-build-boundary-remediation-and-acceptance.md`](docs/6A-9C-8B-docker-build-boundary-remediation-and-acceptance.md)
- [`docs/final-delivery/test-and-acceptance-evidence.md`](docs/final-delivery/test-and-acceptance-evidence.md)

## 目录

- `code/backend`：Spring Boot 后端、Flyway Migration 和 Docker 构建门禁
- `code/frontend`：Vue 前端、Nginx 配置和 Playwright spec
- `code/docker-compose.yml`：基础 Compose 配置
- `code/docker-compose.acceptance.yml`：隔离 HTTP 验收覆盖；MySQL 使用 tmpfs，不作为持久部署依据
- `docs/final-delivery`：课程交付说明、手册、证据和答辩材料
- `docs/work`：本地验收原始记录，不属于默认公开提交范围

## 提交范围

课程源码归档以 `code`、本 README、`docs/final-delivery` 和其中明确引用的必要验收材料为主。以下内容仅在本地保留，不应随源码仓库提交：

- 编辑器、自动化工具和本地辅助配置；
- 第三方技能仓库、课程课件和其他课程实验；
- Playwright trace、临时日志、数据库文件和构建产物；
- 重复的阶段审查、调试记录和仅用于故障定位的截图。

需要提交的第三方材料和工具使用情况应按课程要求如实说明，不以删除历史记录代替披露。

## Docker Compose

先复制环境变量模板并替换所有占位密码：

```powershell
Set-Location code
Copy-Item .env.example .env
docker compose -f docker-compose.yml config
docker compose -f docker-compose.yml up --build -d
docker compose -f docker-compose.yml ps -a
```

基础 Compose 使用 `mysql:8.4.13`，由一次性 `migrator` 以独立迁移账号执行 V1–V8、V10–V12，并通过门禁持续排除 V9；业务后端关闭自身 Flyway，使用权限较低的应用账号。MySQL 数据保存在 `mysql-data`，附件保存在 `attachment-volume`。只有前端发布到 `127.0.0.1:${APP_PORT:-8080}`，MySQL 和后端不发布宿主机端口。

基础配置默认 `SPRING_PROFILES_ACTIVE=prod`、`SESSION_COOKIE_SECURE=true`。这要求在可信 HTTPS 终止之后使用认证功能；直接访问本地 HTTP 不能作为 Secure Cookie 验收。隔离 HTTP 演示方式、停止方式和限制见 [`docs/final-delivery/user-manual.md`](docs/final-delivery/user-manual.md)。

停止服务但保留数据库和附件 Volume：

```powershell
Set-Location code
docker compose -f docker-compose.yml stop
```

不要在需要保留数据时使用 `down --volumes`，也不要执行全局 Docker 清理命令。

## 本地开发

后端需要可用的 MySQL 和 `DB_PASSWORD` 等环境变量：

```powershell
Set-Location code/backend
.\mvnw.cmd spring-boot:run
```

前端：

```powershell
Set-Location code/frontend
npm ci
npm run dev
```

Vite 会将 `/api` 和 `/actuator` 代理到后端。前端生产构建命令为 `npm run build`。

## 已知限制

- 可信 TLS 环境下的 Secure Cookie 尚未真实验收。
- 独立 Android/iOS App 和微信小程序未实现，移动端 Bonus 已延期；响应式 Web 不等同于独立移动端。
- 系统配置中心已按有限全局参数、管理员授权、变更原因、幂等及前后值审计实现；其真实 MySQL/HTTP/Chrome、重启持久化和页面专项仍待补验。
- 流程可视化的保存冲突、下移边界及部分规则摘要由 Chrome + Mock API 测试覆盖；真实后端专项覆盖核心重排、发布、版本和快照。
- V12、最新文档和当前前端视觉调整尚未形成新的完整真实环境验收记录。
