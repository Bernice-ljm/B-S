# 6A-0 当前基线、保护报告与风险台账

## 1. 基线结论

- 检查时间：2026-12-06（Asia/Shanghai）
- 当前分支：`master`
- 本地 HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`
- 本地 `origin/master`：`16907d8805ccc8121737cc4243f0047148e26fe7`
- GitHub `refs/heads/master`：只读 `git ls-remote` 返回同一 Commit
- Commit message：`feat: finalize approval workflow and deployment`
- 暂存区：空
- 6A-0 最终状态：`PASS`

功能规划建立在正式 Commit `16907d8` 上。工作区同时包含用户自己的课程文档、生成资产和本地工具，不能将“正式 Commit 干净”误写为“工作区干净”。本阶段没有修改业务源码、测试、Migration 或现有交付文档，只新增两份获准的 6A-0 报告。

## 2. Git 与用户资产保护记录

### 2.1 创建报告前的状态

| 项目 | 实际结果 |
| --- | --- |
| `git status --porcelain` 顶层状态数 | 30 |
| 跟踪修改 | 1：`docs/中期设计文档.md` |
| 跟踪删除 | 1：`docs/3240105697-李京蔓-中期设计文档.pdf` |
| 未跟踪顶层状态 | 28，包含课程 PDF/Markdown、生成图、最终交付文档、工作证据和本地 Skills |
| 暂存文件 | 0 |
| `code/` 状态 | 无工作区改动 |

未跟踪目录可能展开为大量文件，状态数不等于文件总数。以下资产明确属于用户已有内容并受保护：

- `.agents/`、`gsap-skills/`、`taste-skill-main/` 及相关压缩包/lock 文件；
- 课程设计 PDF、Markdown、ZIP、合并 PDF；
- `docs/design-assets/` 下生成脚本和多版本图；
- `docs/final-delivery/`；
- `docs/work/` 下日志、截图、验收脚本与证据；
- 用户对跟踪设计文档的修改和删除状态。

本阶段未执行 `reset`、`clean`、`checkout`、`restore`、`stash`、`add`、`commit` 或 `push`，也未覆盖、移动或删除上述文件。

### 2.2 允许新增文件

本阶段仅新增：

1. `docs/6A-0-gap-analysis-and-implementation-roadmap.md`
2. `docs/6A-0-baseline-and-risk-register.md`

它们保持未暂存、未提交状态，等待用户审核。

## 3. 资料与源码可访问性

| 检查对象 | 状态 | 说明 |
| --- | --- | --- |
| 课程任务书 | `VERIFIED` | 实际文件为 `docs/assignment(2026).pdf`，6 页，可提取正文 |
| 中期设计完整版 | `VERIFIED` | 实际文件位于指定新版 PDF 目录，57 页；同内容 Markdown 便于接口逐项比对 |
| `docs/final-delivery/` | `VERIFIED` | 9 份最终交付文档均可读，但该目录当前未跟踪 |
| 全项目审计及 5C-2D-6/7 报告 | `VERIFIED` | 指定文件均存在且可读 |
| 当前源码、Migration、测试和路由 | `VERIFIED` | `code/` 在 Git 工作区无改动；控制器、路由、V1-V7 和测试源码已检查 |
| 功能演示视频 | `NOT_FOUND` | 排除 `.git`、依赖和本地 Skills 后未发现常见视频扩展名；不能证明外部提交平台不存在视频 |

## 4. Skills 使用记录

任务指定的 Skills 与本会话实际可用性如下：

| 指定 Skill | 结果 |
| --- | --- |
| `planning-with-files` | 不在本会话可用 Skills 清单，未调用 |
| `architecture-design` | 不在本会话可用 Skills 清单，未调用 |
| `backend-development` | 不在本会话可用 Skills 清单，未调用 |
| `frontend-design` | 不在本会话可用 Skills 清单，未调用 |
| `ui-ux-pro-max` | 不在本会话可用 Skills 清单，未调用 |
| `database-design` | 不在本会话可用 Skills 清单，未调用 |
| `test-driven-development` | 不在本会话可用 Skills 清单，未调用 |
| `security-review` | 不在本会话可用 Skills 清单，未调用 |
| `code-review` | 不在本会话可用 Skills 清单，未调用 |

本阶段实际使用了可用的 `technical-writing` Skill，用于把源码证据、判断、限制和阶段计划分开表达。Skill 文件本身存在编码显示异常，但其 evidence-first、模块级写作和少用无证据强判断的规则可执行。没有声称使用任何不可用 Skill。

## 5. 数据库、Docker 与运行环境基线

| 对象 | 当前状态 | 证据边界 |
| --- | --- | --- |
| 数据库当前运行态 | `UNVERIFIED` | 本阶段没有连接任何数据库、容器或 volume，也没有执行 SQL |
| Windows Docker CLI | `UNAVAILABLE` | 当前 PowerShell 中 `docker` 命令不可识别 |
| WSL Docker daemon/容器/volume | `UNVERIFIED` | 为避免跨环境操作用户资源，本阶段没有进入 WSL 查询或启动 Docker |
| 历史用户容器 | `HISTORICAL_ONLY` | 5C-2D-6 报告曾记录 `bs-mysql-8413-2a6-5a` 和 volume；不能据此断言 2026-12-06 仍运行 |
| Compose 配置 | `VERIFIED_AS_CODE` | `code/docker-compose.yml`、acceptance override、Dockerfile 和 Nginx 配置存在 |
| 当前网站运行态 | `UNVERIFIED` | 未启动后端、前端、MySQL 或浏览器 E2E |

历史报告中的 MySQL 8.4.13、Flyway V1-V7、HTTP/HTTPS E2E、备份恢复和日志轮转结果继续作为历史证据，不作为本阶段实时运行状态。

## 6. 测试证据基线

### 6.1 历史验收结果

5C-2D-6 在隔离环境记录：

- 后端 205/205，Failures 0、Errors 0、Skipped 0；
- 17 个真实 MySQL 测试类、75 项实际运行；
- Flyway V1-V7；
- 前端 typecheck/build 通过；
- HTTP Chrome 3/3、HTTPS Chrome 3/3；
- Approval Log mismatch 0、隔离备份恢复与日志轮转通过。

这些结果对应当时的冻结源码和隔离环境。当前 HEAD 与远端仍为该正式提交，但历史结果不能自动覆盖未来 6A 功能。

### 6.2 当前本地已有报告

`code/backend/target/surefire-reports/` 的时间范围为 2026-12-06 02:53:09 至 02:53:16。只读汇总结果：

| 指标 | 数值 |
| --- | ---: |
| Tests discovered | 205 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 75 |
| 实际执行 | 130 |

75 项跳过来自 17 个以 `STAGE2A_TEST_DB_URL` 为启用条件的真实 MySQL 测试类。`src/test/resources/application.yml` 默认关闭 persistence。当前结果应表述为“无数据库测试通过，MySQL 测试未在该次运行中执行”，不能写成当前 205/205 零跳过。

前端 `dist/index.html` 的时间为 2026-12-06 02:53:10；同一轮先前记录显示 typecheck 和生产 build 成功。本 6A-0 阶段没有重新执行 Maven、Node、Playwright、Flyway、数据库或 Docker 测试。

## 7. 核心架构保护清单

下列资产在功能补齐期间为受保护边界：

| 资产 | 当前实现位置 | 变更门槛 |
| --- | --- | --- |
| Session/CSRF/Cookie | `SecurityConfig`、`AuthController`、前端 HTTP interceptor | 安全设计审查、HTTP/HTTPS 回归 |
| 当前负责人审批与禁止自批 | `WorkflowTaskActionService`、资源授权服务 | 正负授权、并发和真实 MySQL 回归 |
| 服务端审批人解析 | approver/definition 模块 | Resolver 单元与 MySQL 测试，不接受客户端审批人 |
| Definition/Rule/Assignee Snapshot | submission、snapshot、V3/V5 | Codec、迁移兼容和历史实例回归 |
| 后续节点从快照激活 | `WorkflowTaskActionService` | 节点推进和组织变更后稳定性测试 |
| 事务、锁序和幂等 | submission/action/write 模块 | 逐写点回滚、竞争、锁超时和重放测试 |
| 审批日志追加写 | `approval_logs`、V6、写 Mapper | 关系一致性、普通用户不可改删 |
| 已发布模板不可变 | V7 Trigger | 只能新增 Migration，必须真实 MySQL 正负测试 |
| MySQL 与 Compose | V1-V7、Dockerfile、Compose、Nginx | 空环境、重启持久化、账号隔离和备份恢复 |

## 8. 风险台账

| ID | 风险 | 当前级别 | 触发条件 | 控制和关闭条件 | 责任阶段 |
| --- | --- | --- | --- | --- | --- |
| 6A-R01 | 工作区用户资产被批量暂存、覆盖或清理 | 高 | 使用 `git add ./-A`、clean/reset 或生成工具覆盖同名文件 | 每阶段显式文件清单；操作前后 status；禁止破坏性 Git 命令 | 全阶段 |
| 6A-R02 | 把数据库表/领域模型误判为功能完成 | 高 | 仅凭 V1 表或 DTO 宣称差旅、报销、通知已完成 | DONE 必须同时具备 API、页面、服务端规则和测试/演示 | 全阶段 |
| 6A-R03 | 管理员角色意外获得全部业务数据 | 高 | 将 `SYSTEM_ADMIN` 直接映射为正文/附件通配权限 | 管理权限和资源权限分离；管理员越权负向测试 | 6A-1 |
| 6A-R04 | 注册请求自授角色或部门负责人 | 高 | DTO 接收 role/status/审批岗位字段 | 服务端白名单命令；默认待确认；审核审计 | 6A-1 |
| 6A-R05 | 草稿改造破坏现有立即提交链 | 高 | 重构 ApplicationPortalService 时改变提交前提 | 兼容测试、采购旧路径回归、分阶段切换前端 | 6A-2 |
| 6A-R06 | 撤回与审批竞争产生不一致状态 | 高 | 不同锁序或通知在事务外写入 | 复用锁顺序、幂等、状态复核；真实 MySQL 并发测试 | 6A-2/5 |
| 6A-R07 | 附件越权或路径泄露 | 高 | 静态目录直出、信任文件名/MIME、只在前端隐藏 | 随机 key、真实 MIME、受控下载、逐次资源授权 | 6A-3 |
| 6A-R08 | 文件与数据库双写产生孤儿或误删 | 中高 | 上传/绑定中断或清理任务范围过宽 | 暂存状态、明确补偿、只清理已确认过期未绑定对象 | 6A-3 |
| 6A-R09 | 模板管理修改已发布历史语义 | 高 | 更新 PUBLISHED/DISABLED 子项或绕过 V7 | DRAFT 编辑、新版本发布、V7 正负测试 | 6A-4 |
| 6A-R10 | 通知重复或业务成功但通知缺失 | 高 | 通知在提交后异步直接写表、无稳定事件键 | 同库事务写通知/Outbox，唯一 event key，重放测试 | 6A-5 |
| 6A-R11 | 新业务绕过统一工作流和权限 | 高 | 差旅/报销另建审批字段或客户端指定审批人 | 复用 Application、Submission、Resolver、Snapshot 和 Task | 6A-6/7 |
| 6A-R12 | 报销金额、票据和预算口径不一致 | 高 | 前后端各算一套或使用浮点决定路径 | 整数分、服务端重算、预算口径冻结、并发测试 | 6A-7 |
| 6A-R13 | 统计查询扩大数据范围 | 高 | 聚合 SQL 在授权过滤前运行 | 服务端范围谓词、负向授权测试、口径版本 | 6A-8 |
| 6A-R14 | 测试跳过被误报为通过 | 高 | 未设置 DB 环境仍引用 205/205 | 分开记录 discovered/executed/skipped；阶段门要求真实 MySQL 零跳过 | 全阶段 |
| 6A-R15 | Migration 历史被修改导致 checksum/升级失败 | 高 | 为方便新功能改写 V1-V7 | 只追加 V8+；空库和升级路径同时验证 | 全阶段 |
| 6A-R16 | 生产 Trigger 1419 限制仍存在 | 中（课程）/高（生产） | binlog on、trust off、低权限 migrator | 课程隔离验收披露；生产由 DBA 受控执行并撤权 | 6A-9/生产 |
| 6A-R17 | 历史业务库兼容性未知 | 中（课程）/高（生产） | 将 V1+ 直接用于未知历史库 | 不连接未知库；获得授权后在脱敏副本只读审计和预演 | 生产 |
| 6A-R18 | 正式视频或文档暴露凭据/个人数据 | 中 | 录屏显示密码、环境变量、真实邮箱或 token | 使用 acceptance 账号与临时密码；剪辑和秘密扫描 | 6A-9 |
| 6A-R19 | 选做增强挤占基础必做工期 | 中高 | 提前实现会签、OCR、Push 或独立 App | C 组统一后置；A 组全部 DONE 后再授权 | 项目管理 |
| 6A-R20 | 路线图阶段过大，最后才暴露集成问题 | 中高 | 多阶段代码堆积后一次测试 | 每阶段独立 Migration、API、真实 MySQL 和 E2E 门 | 全阶段 |

## 9. 已知历史限制的继承关系

- LIM-006（历史业务库）、LIM-014（binlog Trigger）、LIM-016（生产账号）和 LIM-021（正式运维）继续属于生产部署限制，不阻塞课程隔离环境的基础功能补齐。
- LIM-019（浏览器覆盖）为已接受风险；6A-9 至少复验目标 Chrome 和手机宽度，若承诺其他浏览器再扩展矩阵。
- 原 LIM-020（Git 可恢复性）在 `16907d8` 已提交推送后关闭正式应用成果部分；当前两份 6A-0 报告和用户文档仍是未提交工作区资产，后续必须继续显式分拣。
- 会签/或签、转办和显示名冻结是范围边界，不应被重新包装成课程基础阻断项。

## 10. 本阶段完成核验

### 已完成

- 课程任务书、中期设计、最终交付材料、历史审计报告、源码、路由、API、Migration 和测试证据已重新交叉核对。
- 每项基础功能已按 `DONE/PARTIAL/NOT_IMPLEMENTED/NOT_REQUIRED/UNVERIFIED` 口径分类并给出实现与证据边界。
- 课程基础项、中期设计扩展和提分项已经分组。
- 依赖、九个实施阶段、阶段验收条件、架构冻结点和风险台账已经形成。
- Git 本地/远端 Commit、暂存区、工作区和用户资产已只读核验。

### 明确限制

- 指定的九个 Skills 在本会话不可用，未调用；已记录实际使用的 `technical-writing`。
- Windows 环境没有 Docker CLI；本阶段没有进入 WSL，因此当前 Docker、数据库和网站运行态为 `UNVERIFIED`。
- 本阶段没有重新执行测试；当前本地测试数字来自已有 Surefire 文件，历史零跳过结果来自归档报告。
- 未发现仓库内功能视频，不排除视频存放在仓库外或教学平台。

这些限制不影响后续阶段依赖和实施范围判断，因此 6A-0 状态为 `PASS`，不是 `PASS_WITH_LIMITATIONS`。下一阶段仍需用户明确审核并授权，不能自动进入 6A-1。
