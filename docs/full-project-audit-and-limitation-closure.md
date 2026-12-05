# 全项目历史阶段复审与限制关闭台账

## 1. 审计结论

- 审计日期：2026-12-05
- 分支：`master`
- 初始 HEAD / `origin/master`：`dec30d5448a19316efe840691c8e5cd2182d9716`
- 初始暂存区：空
- 初始工作区：106 项状态，其中 Modified 23、Deleted 1、Untracked 82
- 当前工作区代码与隔离验收：`PASS`
- 全项目生产部署就绪：`PASS_WITH_LIMITATIONS`

本报告以当前工作区源码、Migration、自动化测试、阶段报告和本轮实际运行证据为准。`HEAD` 只包含早期基线，5C-2D-2B 之后的大量成果仍未提交，因此“当前工作区可验证”不等于“可从 Git 基准恢复”。审计没有连接用户既有 MySQL 容器、持久 volume、未知数据库或历史业务数据库。

检查范围包括 `docs/`、后端和前端源码、单元/集成测试、Playwright、Flyway V1-V7、Dockerfile、Compose、Nginx、阶段证据和 Git 历史。仓库根目录没有 `analysis/` 或 `review/`；没有发现 5C-2D-6 报告、实现记录或独立证据，因此不把 5C-2D-6 计为已执行阶段。

## 2. 历史阶段状态

| 阶段 | 原始状态 | 当前状态 | 关闭证据 | 剩余限制 |
| --- | --- | --- | --- | --- |
| 2A 基线系列 | 无独立报告 | `PASS_WITH_LIMITATIONS` | 后续认证、授权、用户、真实 MySQL 和浏览器回归 | 后续成果尚未进入 HEAD |
| 5C-2D-2B MySQL 验收 | `PASS_WITH_LIMITATIONS` | `PASS` | 后续零跳过 MySQL 回归，本轮 205/205 | 仅限一次性隔离环境，不声称绝对网络隔离 |
| 5C-2D-2B Resolver 预审 | `READY_WITH_LIMITATIONS` | `PASS` | `DefaultApproverResolver`、13 项单元和 4 项 MySQL 测试 | 无代码级遗留 |
| 5C-2D-2C 权限方案审查 | `READY_WITH_LIMITATIONS` | `PASS` | 2D 正负权限门、随机 schema 清理及后续回归 | 前缀授权只适用于一次性空实例 |
| 5C-2D-2D 权限验证 | `PASS` | `PASS` | 167/167、Flyway V1-V4、资源清理 | 不外推到共享或生产实例 |
| 5C-2D-3 任务设计审查 | `READY_WITH_LIMITATIONS` | `PASS` | 3B-1 至 3C 已实现阻断项并完成真实 MySQL 验证 | 多人审批和显示名冻结属于冻结范围外 |
| 5C-2D-3A 写侧契约 | `READY_WITH_LIMITATIONS` | `PASS` | V5/V6/V7、Codec、提交/审批事务及 205/205 | 无本阶段代码级遗留 |
| 5C-2D-3B-0 实施预检 | `READY_WITH_LIMITATIONS` | `PASS_WITH_LIMITATIONS` | 新数据链路已由 3B-1 至 5 完成 | 历史业务数据库未获授权核验 |
| 5C-2D-3B-1 Snapshot Codec | `PASS_WITH_LIMITATIONS` | `PASS` | 严格 Codec、canonical JSON、SHA-256 及后续全量回归 | 无本阶段代码级遗留 |
| 5C-2D-3B-2 持久化基础设施 | `PASS_WITH_LIMITATIONS` | `PASS_WITH_LIMITATIONS` | V5 在 MySQL 8.4.13 反复执行；创建型 Mapper 已接入 | 历史 `LEGACY_MISSING` 和生产 Trigger 策略待外部核验 |
| 5C-2D-3B-3 提交事务 | `PASS_WITH_LIMITATIONS` | `PASS` | 3C 补齐逐写点回滚、并发和锁恢复；本轮 205/205 | 无当前代码级遗留 |
| 5C-2D-3C 审批事务 | `PASS` | `PASS` | 真实 MySQL 并发、回滚、幂等及后续 Chrome 回归 | 多人审批、转办未开放，属于冻结范围 |
| 5C-2D-4 前后端联调 | `PASS_WITH_LIMITATIONS` | `PASS_WITH_LIMITATIONS` | HTTP/HTTPS Chrome 各 3/3、完整 Compose、V6/V7 | 生产域名/证书与更广浏览器覆盖未验证 |
| 5C-2D-5 系统验收 | `PASS_WITH_LIMITATIONS` | `PASS_WITH_LIMITATIONS` | 205/205、HTTP/HTTPS Chrome、V1-V7、权限和清理 | 历史库、DBA/binlog、生产运维前置条件 |

原始状态统计以 13 份阶段报告为准：`PASS_WITH_LIMITATIONS` 6 份、`READY_WITH_LIMITATIONS` 5 份、`PASS` 2 份、`BLOCKED` 0 份。2A 没有独立阶段报告，不纳入该统计。

## 3. 去重限制台账

| 编号 | 来源 | 分类 | 最终判断与证据 |
| --- | --- | --- | --- |
| LIM-001 | 2B MySQL | F | internal bridge 存在宿主网关；所有写测试使用一次性容器、独立网络、无数据库 published port 并比较资源集合。接受为测试环境边界，不表述为绝对隔离。 |
| LIM-002 | 2B Resolver | B | 唯一 PRIMARY、ACTIVE、`[validFrom, validTo)`、无 BACKUP 回退及自批失败均已实现并测试。已关闭。 |
| LIM-003 | 2C 权限 | B | 2D 在空实例验证前缀授权、正负权限门和随机 schema 清理。已关闭于测试范围。 |
| LIM-004 | 3/3A/3B-0 | B | Snapshot Codec、V5、创建型 Mapper、提交时冻结及按冻结审批人推进已实现。新数据路径已关闭。 |
| LIM-005 | 3B-1/3B-2 | B | 早期跳过的 MySQL 测试已由后续零跳过真实 MySQL 回归补齐。已关闭。 |
| LIM-006 | 3B-0 | E | 未获授权读取历史业务数据库；V5/V6 保留 `LEGACY_MISSING` / `LEGACY_UNVERIFIED`，不伪造历史。需脱敏副本和 DBA 授权。 |
| LIM-007 | 3/3A | B | V7 为已发布模板版本、字段、节点和部门范围增加不可变 Trigger；真实 MySQL 正负测试通过。已关闭。 |
| LIM-008 | 3/3A/3B-0 | F | 当前基础服务固定每节点一个实际审批人；ALL/ANY_ONE 未接入提交 Resolver。属于明确范围边界。 |
| LIM-009 | 3/3A | F | Assignee Snapshot 冻结授权所需 ID、assignment 和解析类型，不冻结显示名。历史名称原样展示未交付，属于明确范围边界。 |
| LIM-010 | 3A/3B-2/3C | B | V6 建立 Application/Instance、Instance/Node、Node/Task 复合关系；新日志只允许 `READY`。新数据已关闭，旧数据并入 LIM-006。 |
| LIM-011 | 3B-3 | B | 真实 MySQL 覆盖逐写点回滚、不同申请并发、同任务竞争、锁超时及重试。已关闭。 |
| LIM-012 | 3C/4 | B | Chrome 覆盖登录、CSRF、采购通过/驳回、双节点模板、越权、重复点击、登出和网络恢复。核心浏览器链路已关闭。 |
| LIM-013 | 4 | B | Frontend Dockerfile、Nginx 同源代理、SPA fallback 和完整 Compose 已实现并实跑。已关闭。 |
| LIM-014 | 5 | E | binlog=ON、trust=OFF、低权限 migrator 下 V5 稳定返回 MySQL 1419；未授予 SUPER。需 DBA 选择受控 Trigger 部署策略。 |
| LIM-015 | 4/5 | B | 基础 Compose 默认 `prod` + Secure Cookie；隔离 HTTPS Chrome 验证 Session/CSRF Cookie 属性和完整写链路。代码与隔离验收已关闭，真实证书归 LIM-021。 |
| LIM-016 | 4/5 | E | 隔离 Compose 已验证应用 DML 与迁移 DDL 账号分离；生产账号尚未创建，需生产管理员实施并复核。 |
| LIM-017 | 4/5 | B | Flyway 升级到 11.20.3；MySQL 8.4.13 的 V1-V7 全量迁移无旧版支持上限警告。已关闭。 |
| LIM-018 | 4/5/6 | A | 5C-2D-6 通过路由懒加载和 Element Plus 按需导入将最大 JS 从 1,115,781 bytes 降至 247,521 bytes；typecheck、build、HTTP/HTTPS E2E 通过且无 500 kB 警告。已关闭。 |
| LIM-019 | 4/5/6 | D | HTTP 与 HTTPS 各有 3 项真实 Chrome 核心 E2E，后端高风险行为已有 205 项回归；更广浏览器、组件和异常组合属于非阻断优化，5C-2D-6 明确接受并保留责任边界。 |
| LIM-020 | 各阶段 Git | E | 5C-2D-2B 后源码、Migration、测试和报告仍未进入 HEAD。任务禁止提交，需用户审阅后独立提交。 |
| LIM-021 | 5/6 部署 | C | 5C-2D-6 已完成隔离 V1-V7 备份恢复演练，并验证四服务 `10m × 5` 日志轮转；真实域名/证书、生产备份调度与 RTO/RPO、容量和集中日志仍依赖生产环境。部分整改完成，限制未关闭。 |

5C-2D-6 复审后统计：已关闭 12 项（含 LIM-018）；接受的业务/隔离边界和非阻断风险 4 项（含 LIM-019）；仍未关闭 5 项（LIM-006、014、016、020、021）；被新设计取代 0 项。共 21 项，数量闭合。

## 4. 本轮实际修复

### 4.1 Published Template 不可变保护

- 新增 `V7__protect_published_template_versions.sql`。
- DRAFT 允许编辑和删除；发布后只允许 `PUBLISHED -> DISABLED`。
- 已发布版本的 fields、nodes 和 department scope 禁止新增、修改或删除。
- 新增 `PublishedTemplateImmutabilityMigrationTests`，覆盖允许路径和全部拒绝路径。
- 调整测试及验收夹具为“DRAFT 组装定义，再发布”，没有削弱 V7 规则。

### 4.2 Flyway 与部署安全默认值

- Flyway 从 11.7.2 升级到 11.20.3；真实 MySQL 8.4.13 回归不再出现旧版“官方测试上限 MySQL 8.1”警告。
- 基础 Compose 默认使用 `SPRING_PROFILES_ACTIVE=prod` 和 `SESSION_COOKIE_SECURE=true`。
- HTTP acceptance 明确覆盖为非生产配置；HTTPS acceptance 使用本轮临时自签证书、Nginx TLS 终止和 prod profile。
- HTTPS 临时证书改在 Snap Docker 可见的仓库临时目录生成，退出 trap 精确删除；不写入凭据或长期证书。

### 4.3 验收编排器

- MySQL runner 接受已审计的 Docker 29.x，并加入 V7 随机 schema 权限。
- Compose runner 支持 HTTP/HTTPS，校验 V7/7、账号权限、Approval Log 关系和敏感日志。
- binlog runner 更新到 V7 基准，并以实际凭据执行 `SELECT 1` 作为初始化门，避免 `mysqladmin ping` 的过早成功。

### 4.4 本轮文件范围

- Migration 与依赖：`code/backend/pom.xml`、`V7__protect_published_template_versions.sql`。
- V7 测试与夹具：`PublishedTemplateImmutabilityMigrationTests`、`ApplicationDraftRepositoryIntegrationTests`、`ApplicationPortalEndToEndIntegrationTests`、`PublishedWorkflowTemplateRepositoryIntegrationTests`、`AcceptanceDataSeeder`。
- 部署与 HTTPS：`code/docker-compose.yml`、`code/docker-compose.https-acceptance.yml`、`code/.env.example`、`code/frontend/nginx.https-acceptance.conf`。
- 浏览器验收：`code/frontend/playwright.config.ts`、`code/frontend/e2e/system-acceptance.spec.ts`。
- 编排与证据：`docs/work/5c-2d-4-mysql-runner.sh`、`5c-2d-5-compose-acceptance.sh`、`5c-2d-5-binlog-trigger-experiment.sh` 及本轮日志。
- 文档：本报告和 13 份阶段报告的后续关闭记录。

没有修改既有 Flyway V1-V6 来迁就测试，也没有降低生产断言或测试预期。

## 5. 最终回归证据

### 5.1 后端与数据库

| 项目 | 结果 |
| --- | --- |
| 命令 | `mvnw.cmd verify` |
| Java / Maven Wrapper | Microsoft OpenJDK 21.0.13.0.2 / Maven 3.9.11 |
| Docker / MySQL 镜像 | Engine 29.10.0 / `mysql:8.4.13`，`sha256:8c233bad...f40be00` |
| Tests run | 205 |
| Failures / Errors / Skipped | 0 / 0 / 0 |
| 真实 MySQL 测试 | 17 个类、75 项，全部实际运行 |
| Flyway | V1-V7，成功记录 7 条，最新 V7 |
| MySQL / Flyway | MySQL 8.4.13 / Flyway 11.20.3 |
| Published Template | V7 专项正负测试通过 |
| 资源清理 | 临时 container、network、proxy 均删除；既有集合不变 |

首次加入 V7 后的全量运行有 6 个错误，原因是旧测试夹具先插入 PUBLISHED 再插定义子项，V7 正确拒绝。修正夹具顺序后独立重跑得到上述 205/205；没有修改 V7 或放宽断言。证据为 `docs/work/full-audit-backend-verify.log` 和 `docs/work/full-audit-backend-verify-2.log`。

### 5.2 前端与浏览器

| 项目 | 结果 |
| --- | --- |
| `npm run typecheck` | 通过 |
| `npm run build` | 通过，1691 modules |
| HTTP Chrome E2E | 3/3 |
| HTTPS Chrome E2E | 3/3 |
| HTTPS Cookie | `JSESSIONID`: Secure + HttpOnly + SameSite=Lax；`XSRF-TOKEN`: Secure + 可读 + SameSite=Lax |
| 业务链 | 采购通过/驳回、双节点模板、CSRF、越权、双击、登出、网络恢复 |

HTTP 证据为 `docs/work/full-audit-compose-http.log`。HTTPS 的第一次运行因 Snap Docker 无法可靠挂载 WSL 私有 `/tmp` 中的 PEM 而失败并完整清理；改用项目内随机临时目录后，主编排器输出 `COMPOSE_ACCEPTANCE=PASS` 和 `COMPOSE_ACCEPTANCE_EXIT_CODE=0`，证据为 `docs/work/full-audit-compose-https-2.log`。外层 Windows PowerShell 将 WSL localhost 警告标为 NativeCommandError，不改变主编排器退出码和断言结果。

### 5.3 Compose、权限与关系一致性

- MySQL、迁移器、后端和前端按依赖顺序启动；MySQL、后端和前端均 healthy，迁移器 exit 0。
- MySQL 数据使用 tmpfs，无数据 volume、无 published port；Frontend 只绑定 `127.0.0.1`。
- Flyway 观测为 V7/7；新 Approval Log 关系 mismatch 0、legacy 0。
- 应用账号 DML 权限 4 项、禁止权限 0；迁移账号目标 schema 所需权限 11 项；全局实权 0、grantable 0。
- HTTP 和 HTTPS 项目 container、network、volume 均删除；用户既有容器 `bs-mysql-8413-2a6-5a` 和 volume 未操作。

### 5.4 binlog / Trigger 生产前置条件

隔离实验使用 MySQL 8.4.13，`@@log_bin=1`、`@@log_bin_trust_function_creators=0`，迁移账号无全局权限和 GRANT OPTION。V1-V4 成功，V5 在首个 Trigger 处返回 1419；Flyway 保留 V5 失败记录，成功数为 4，Trigger 数为 0。实验以 `EXPECTED_DEPLOYMENT_PREREQUISITE_FAILURE` 正常结束，且资源集合不变。证据为 `docs/work/full-audit-binlog-experiment-3.log`。

这证明问题真实存在，也证明当前代码没有通过授予 SUPER 或关闭 binlog 掩盖问题；它不能替代生产 DBA 的部署决策。

## 6. 历史数据兼容性

- 新提交实例完整保存 definition/rule Snapshot、摘要及审批人快照，不依赖可变模板重新解释。
- V5 对不可可信的既有实例保留 `LEGACY_MISSING`；V6 对不可证明关系的既有日志保留 `LEGACY_UNVERIFIED`。
- V6/V7 在全新 MySQL 8.4.13 及当前测试数据上通过，不等于未知历史业务库已经兼容。
- 本轮没有历史库副本，也没有访问授权，因此 LIM-006 保持未关闭。未来只能在脱敏副本上先做只读统计、备份和迁移预演，不能从当前模板回填未知历史事实。

## 7. 历史报告更新原则与记录

相关阶段报告已追加“2026-12-05 全项目复审关闭记录”，保留原始问题、解决阶段、代码/测试证据和仍未关闭的外部边界。已实际关闭的阶段更新当前结论为 `PASS`；涉及历史库、生产 DBA、真实证书或未提交资产的报告继续保持 `PASS_WITH_LIMITATIONS`。没有仅靠修改状态文字制造通过。

关键映射：

- Resolver 与临时权限限制：由 2C/2D 及后续真实 MySQL 回归关闭。
- Snapshot/Mapper/提交/审批限制：由 3B-1 至 3C 和本轮 205/205 关闭。
- Approval Log 新数据关系：由 V6、迁移测试、Compose mismatch=0 关闭；历史行仍归 LIM-006。
- Published Template：由 V7 和正负迁移测试关闭。
- 浏览器、完整 Compose、HTTPS Cookie：由 5 阶段及本轮 HTTP/HTTPS Chrome 验收关闭代码与隔离环境部分。
- Flyway 兼容警告：由 11.20.3 和 MySQL 8.4.13 V1-V7 回归关闭。

## 8. 5C-2D-6 最终分类

| 类别 | 项目 | 当前状态 | 关闭或接受依据 |
| --- | --- | --- | --- |
| A | LIM-018 前端包体积 | CLOSED | 路由懒加载和 Element Plus 按需导入后最大 JS 247,521 bytes；最终 typecheck、build、HTTP/HTTPS E2E 通过。 |
| D | LIM-019 浏览器覆盖深度 | ACCEPTED | Chrome 核心链和后端高风险行为已有直接覆盖；更广矩阵属于非阻断优化，待明确生产支持范围后补验。 |
| C | LIM-006 历史业务库 | OPEN | 仍需脱敏副本、只读审计、备份和 DBA/数据所有者授权。 |
| C | LIM-014 binlog Trigger | OPEN | 仍需 DBA 选择并演练受控迁移策略，不长期授予 SUPER。 |
| C | LIM-016 生产账号 | OPEN | 仍需生产管理员按权限矩阵创建并复核。 |
| C | LIM-020 Git 可恢复性 | OPEN | 仍需用户审阅后分阶段提交；本任务禁止 commit/push。 |
| C | LIM-021 生产运维 | OPEN | 隔离备份恢复及日志轮转已通过；真实域名/证书、生产备份调度与 RTO/RPO、容量和集中日志仍未验证。 |

详细字段、责任方和验收条件见 `docs/5C-2D-6-final-limitation-register.md`。

## 9. Git、资源与资产保护

- 最终分支仍为 `master`，HEAD 和 `origin/master` 仍为 `dec30d5448a19316efe840691c8e5cd2182d9716`。
- 暂存区为空；没有执行 add、commit、push、reset、clean、checkout、restore 或 stash。
- 5C-2D-6 最终 `git status --porcelain=v1` 为 114 项：Modified 25、Deleted 1、Untracked 88。全项目审计开始时的 23 个修改、1 个删除及全部既有未跟踪资产均保留；相对该基准的增量对应 V7/HTTPS 后续成果和本阶段前端、日志、备份恢复、证据及报告。
- 所有本轮临时 Compose、binlog、MySQL、network、proxy 和 TLS 目录均已删除。
- 最终只存在用户原有容器 `bs-mysql-8413-2a6-5a`；其持久 volume `bs-mysql-8413-2a6-5a-data` 未被挂载、查询、修改或删除。
- 未连接生产或历史业务数据库，未修改 Docker daemon、MySQL 全局配置、系统环境或长期凭据。

## 10. 最终验收判定

**最终项目状态：`PASS_WITH_LIMITATIONS`。**

当前工作区代码在声明的隔离验收范围内为 `PASS`：核心审批链、授权、Snapshot、事务、并发、幂等、关系一致性、V1-V7、HTTP/HTTPS 浏览器链和 Compose 清理均有真实证据，未发现未解决的代码级阻断问题。

全项目不能判为无条件 `PASS`，因为历史业务数据库、生产 binlog/DBA 策略、生产账号、真实证书/域名和运维演练尚未提供，且当前成果尚未提交。上述 E 类事项不是通过本地修改可以诚实关闭的条件。

截至全项目审计阶段的原始量化结果为：审计 13 份阶段报告和 2A 基线；原始 `PASS_WITH_LIMITATIONS` 6、`READY_WITH_LIMITATIONS` 5、`PASS` 2、`BLOCKED` 0。经 5C-2D-6 整改复审，21 项去重限制中关闭 12、接受范围边界或非阻断风险 4、仍未关闭 5、被新设计取代 0。未提交、未推送，未自动进入后续阶段。

## 11. 2026-12-05 5C-2D-6 整改复审

本轮没有改写上述历史执行事实。新增证据和结论如下：

1. 前端 5 个页面改为路由动态导入，Element Plus 从全量注册改为局部组件和必要样式导入。最大 JS 从 1,115,781 bytes 降至 247,521 bytes，无 500 kB 警告；LIM-018 关闭。
2. Compose 四个服务增加 `json-file` 日志轮转，默认 `10m × 5`；HTTP/HTTPS 运行时检查均为 `RUNTIME_LOG_ROTATION=PASS`。
3. 两个独立 MySQL 8.4.13 tmpfs 实例完成 V1-V7 备份恢复。恢复后 37 张表、17 个 Trigger、242 个约束、7 条迁移记录，代表性数据和 checksum 一致，FK/CHECK/UNIQUE 负向探针通过。
4. 本阶段新执行后端真实 MySQL 验证为 205/205、0 failure、0 error、0 skipped；最终前端 typecheck/build 通过；HTTP 和 HTTPS Chrome 各 3/3，Flyway V7/7、Approval Log mismatch 0、资源清理通过。
5. 现有测试已覆盖提交并发、同任务竞争、逐写点回滚、锁超时、自批/越权、幂等冲突、Snapshot 非法输入、CSRF 和 V7 不可变性。本轮没有为了增加数量而重复添加低价值测试；LIM-019 作为非阻断风险接受。
6. LIM-006、014、016、020、021 仍是开放项。完成隔离演练或编写交付方案不等于历史库、生产 DBA、真实证书、生产运维或 Git 可恢复交付已经验收。

本阶段证据和生产交付门详见 `docs/5C-2D-6-final-remediation-and-delivery-report.md`。当前代码与隔离验收为 `PASS`；生产交付和 5C-2D-6 总结论保持 `PASS_WITH_LIMITATIONS`。
