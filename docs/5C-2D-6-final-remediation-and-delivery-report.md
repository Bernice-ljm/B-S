# 5C-2D-6 剩余限制整改与交付条件冻结报告

## 1. 结论

**阶段结论：`PASS_WITH_LIMITATIONS`。**

当前代码及隔离环境验收为 `PASS`。本阶段关闭前端包体积限制，完成隔离备份恢复演练并为 Compose 增加可验证的日志轮转；后端真实 MySQL、前端构建、HTTP 和 HTTPS 系统链路均通过。历史数据库、生产 binlog/Trigger 策略、生产账号、Git 提交授权以及真实生产运维条件仍未具备，因此不能判定生产交付为无条件 `PASS`。

## 2. 基准与保护

- 项目：`D:\Desktop\study\bs`
- 分支：`master`
- HEAD / `origin/master`：`dec30d5448a19316efe840691c8e5cd2182d9716`
- 初始暂存区：空
- 初始工作区：106 项状态（Modified 23、Deleted 1、Untracked 82）
- 既有 Docker 资产：容器 `bs-mysql-8413-2a6-5a`、volume `bs-mysql-8413-2a6-5a-data`

本阶段没有连接用户既有数据库，没有挂载或修改既有 volume，没有执行 prune、reset、clean、checkout、stash、commit 或 push。所有数据库写验证均位于新建的一次性 MySQL 8.4.13 环境，并按精确项目名清理。

## 3. 限制分类结果

最终台账见 [5C-2D-6-final-limitation-register.md](5C-2D-6-final-limitation-register.md)。7 项限制处理结果为：

- `LIM-018`：A 类，`CLOSED`。前端构建产物已实质缩减并完成全链回归。
- `LIM-019`：D 类，`ACCEPTED`。核心风险已有覆盖，更广浏览器和组件覆盖按明确支持范围追加。
- `LIM-006`、`LIM-014`、`LIM-016`、`LIM-020`、`LIM-021`：C 类，`OPEN`。均需要外部数据、DBA、部署环境或用户授权。

没有把“已形成方案”当作外部环境已验收，也没有把 `ACCEPTED` 等同于 `CLOSED`。

## 4. 已实施整改

### 4.1 前端构建产物

原因是页面同步导入和 Element Plus 全量插件注册。整改仅包括：

1. 登录、申请列表、新建申请、申请详情和审批待办改为路由动态导入。
2. 移除 `app.use(ElementPlus)`，组件在使用页面局部导入，公共入口只加载实际使用的组件样式。
3. 保留现有依赖、页面功能和 UI 行为。

| 指标 | 整改前 | 整改后 |
| --- | ---: | ---: |
| 主 JS / 最大 JS | 1,115,781 bytes | 247,521 bytes |
| CSS | 365,641 bytes | 135,515 bytes |
| 最终总产物 | 未作为旧门槛记录 | 787,452 bytes |
| Vite 500 kB 警告 | 有 | 无 |

曾评估手工 `manualChunks`，实测会削弱当前 Element Plus tree-shaking 并使总包回升，故未保留该改动。

### 4.2 日志轮转

`code/docker-compose.yml` 为 mysql、migrator、backend、frontend 统一配置 `json-file`：默认 `max-size=10m`、`max-file=5`，并在 `.env.example` 暴露可部署参数。验收脚本同时检查 Compose 展开配置和四个运行容器的实际 LogConfig，HTTP/HTTPS 均返回 `RUNTIME_LOG_ROTATION=PASS`。

这只证明 Docker 本地日志轮转有效，不证明生产集中日志、访问控制、检索和保留合规已经完成。

### 4.3 隔离备份恢复演练

脚本 `docs/work/5c-2d-6-backup-restore.sh` 使用两个不同的 MySQL 8.4.13 tmpfs 容器和独立 internal network；无 volume、无 published port。最终有效运行结果：

- V1-V7 迁移成功；dump 92,239 bytes。
- 源和恢复实例 `server_uuid` 不同。
- 恢复后为 37 tables、17 triggers、242 constraints、7 migrations，最新 V7。
- 代表性采购数据计数/金额为 `1:1:1:2:2:12000`。
- 关键表 checksum 一致；FK、CHECK、UNIQUE 负向探针均拒绝非法写入。
- 临时 dump、容器和网络已删除，既有容器、网络和 volume 集合不变。

前两次编排尝试分别暴露脚本续行符和测试种子 ID 冲突，均在数据库验证前或测试数据准备阶段失败，并由 trap 清理；修正编排后只执行一次最终有效验收，未通过修改业务规则掩盖失败。

## 5. 风险覆盖决策

审查了提交并发与重复请求、同 Task 竞争、逐写点事务回滚、锁超时恢复、自批与越权、幂等键冲突、Snapshot 缺失/损坏/版本不兼容、Session/CSRF 以及 V7 发布后不可变性。现有单元、真实 MySQL 和 E2E 测试已直接覆盖这些高价值风险，因此本阶段没有机械增加重复测试。

`LIM-019` 保留为明确的质量增强项：当生产支持矩阵要求 Firefox、Safari、移动端或特定组件交互时，再补对应测试。当前不引入组件框架，仅为增加测试数量会增加维护成本而没有新的风险证据。

## 6. 本阶段实际回归

### 6.1 后端真实 MySQL

- 环境：Windows Microsoft OpenJDK 21.0.13.0.2、Maven Wrapper 3.9.11、Docker Engine 29.10.0、`mysql:8.4.13`（镜像 ID `sha256:8c233bad...f40be00`）。
- 命令：隔离 runner 内执行 `mvnw.cmd verify`，连接本轮随机 MySQL 主库和受控随机迁移 schema。
- 结果：Tests run 205，Failures 0，Errors 0，Skipped 0，`BUILD SUCCESS`。
- Flyway：V1-V7 成功；测试资源和随机 schema 清理通过。
- 证据：`docs/work/5c-2d-6-backend-verify.log`。

外层 PowerShell/WSL 转发打印 localhost NAT 警告并返回包装层 exit 1；runner 的 Maven、隔离核验、清理和 `EXIT_CODE=0` 均成功。报告不把包装层告警改写成 Maven 失败，也不忽略该环境限制。

### 6.2 前端

- `npm run typecheck`：exit 0。
- `npm run build`：exit 0，1742 modules，最大 JS 247.52 kB，无 500 kB 警告。
- 证据：`docs/work/5c-2d-6-frontend-typecheck-final.log`、`5c-2d-6-frontend-build-final.log`。

### 6.3 完整系统

| 验收 | HTTP | HTTPS |
| --- | --- | --- |
| Compose 构建、健康检查 | PASS | PASS |
| MySQL tmpfs / 无 published port | PASS | PASS |
| Flyway | V7/7 | V7/7 |
| Chrome E2E | 3/3 | 3/3 |
| Approval Log mismatch / legacy | 0 / 0 | 0 / 0 |
| 数据库权限矩阵 | PASS | PASS |
| 日志轮转 | PASS | PASS |
| 敏感日志扫描 | PASS | PASS |
| 临时容器、网络、卷清理 | YES | YES |

E2E 覆盖保护路由、Session/CSRF、采购通过和驳回、双节点自定义模板按冻结审批人推进、重复动作/越权以及网络失败恢复。证据为 `docs/work/5c-2d-6-compose-http-final.log` 和 `5c-2d-6-compose-https-final.log`。

## 7. 外部交付方案

### 7.1 历史库只读审计

执行前提是数据所有者授权、目标实例身份双人确认、只读账号、脱敏副本优先。DBA 应输出而不是修改：

1. `SELECT VERSION(), @@server_uuid, @@hostname, @@port, DATABASE(), @@read_only, @@super_read_only;`
2. `information_schema.schemata/tables/columns/statistics/referential_constraints/table_constraints/check_constraints/triggers` 的目标 schema 清单。
3. `flyway_schema_history` 的 version、description、type、checksum、installed_on、success；与仓库 V1-V7 校验。
4. Workflow Instance/Node 的 snapshot 状态计数、Approval Log 的 relationship status 计数、孤儿关系和复合键不一致计数。
5. 已发布模板版本、字段、节点和部门范围的异常统计。

所有语句必须是 `SELECT`/`SHOW`；不得执行 `CREATE`、`ALTER`、`UPDATE`、`DELETE`、`DROP`、`GRANT` 或迁移。发现异常后先保存结果和备份，由开发、DBA、数据所有者共同批准修复方案。

### 7.2 生产账号权限矩阵

| 权限对象 | 运行账号 | 迁移账号 |
| --- | --- | --- |
| 目标业务 schema DML | SELECT, INSERT, UPDATE, DELETE | 迁移窗口按脚本需要 |
| 目标业务 schema DDL | 无 | CREATE, ALTER, DROP, INDEX, REFERENCES |
| Trigger | 无 | 迁移窗口需要；受 LIM-014 约束 |
| 用户/权限管理 | 无 | 无 |
| 全局权限 / GRANT OPTION | 无 | 无 |
| 凭据 | 部署密钥系统注入 | 独立凭据，仅迁移任务使用 |

授权 SQL 由 DBA 根据正式 schema、主机来源和组织规范生成并审批，不能直接复制测试随机账号。上线验收需以 `information_schema.user_privileges/schema_privileges/table_privileges` 复核，并验证运行账号不能执行 DDL、迁移账号不能管理用户或其他 schema。

### 7.3 1419 受控迁移

部署前记录 `@@log_bin`、`@@log_bin_trust_function_creators`、复制拓扑和变更审批。若风险条件成立，由 DBA 选择并演练以下受控路径之一：

1. 在批准的维护窗口临时调整 trust 设置，执行迁移，核验 17 个 Trigger 和 V7 后立即恢复原值；是否允许及复制影响由 DBA 决定。
2. DBA 以受控管理身份代执行经过校验的 Trigger DDL，再由 Flyway 按批准的基线/修复流程保持历史一致；具体步骤必须预演，不能临场修改历史表。

不得长期授予 `SUPER`，不得使用 `GRANT ALL ON *.*`，不得默认永久开启 trust。失败时停止应用切换，保存 Flyway/DDL 证据，按已审批备份恢复或回滚方案处理。

### 7.4 生产 HTTPS 与运维门

生产部署前必须具备：正式域名和 DNS、受信任 TLS 证书、自动续期与过期告警、HTTP 到 HTTPS 跳转、可信代理头边界、Secure/HttpOnly/SameSite Cookie 与 CSRF 实测；还须批准 RPO/RTO、备份频率、异地保存、恢复演练周期、磁盘/连接数/慢查询/错误率告警，以及基于负载数据的 CPU 和内存限制。

本阶段没有写死 CPU/内存值，因为缺少生产容量和负载基线。`10m × 5` 只控制每容器本地 json 日志上限，不替代集中日志和审计保留。

## 8. 交付条件冻结

### 课程项目可验收

当前可验收，前提是验收范围明确为当前工作区和隔离新库。核心审批链、授权、事务、并发、Snapshot、V1-V7、HTTP/HTTPS 和清理均有本阶段证据。LIM-006、014、016、020、021 不阻断该范围，必须在报告中披露。

### Git 可恢复交付

尚不可验收。必须由用户审阅变更和删除项、扫描敏感信息、按逻辑分组明确暂存并提交，再从新克隆仓库复跑验收。未经授权不能由本阶段自动关闭 LIM-020。

### 生产上线

尚不可无条件验收。最低门槛是关闭 LIM-006、014、016 和 LIM-021 中的真实生产子项，并完成 Git 可恢复交付。任一数据库实例身份、历史数据状态、Trigger 策略、账号权限、TLS 或恢复能力无法证明时，应停止上线而不是降低标准。

## 9. 结束核验

- 用户既有容器 `bs-mysql-8413-2a6-5a` 仍健康运行；既有 volume `bs-mysql-8413-2a6-5a-data` 仍存在。
- 本阶段 HTTP、HTTPS、后端和备份恢复临时资源均已清理。
- 分支、HEAD 和 origin/master 未变化，暂存区仍为空。
- 最终工作区为 114 项状态（Modified 25、Deleted 1、Untracked 88）；相对阶段开始的增量均为本阶段预期文件。
- 用户原有修改、删除和未跟踪资产未被覆盖或清理。
- 未提交、未推送，未自动进入下一阶段。

最终状态保持 `PASS_WITH_LIMITATIONS`。
