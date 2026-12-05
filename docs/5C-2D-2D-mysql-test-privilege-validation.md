# 5C-2D-2D 临时 MySQL 测试权限修正与完整验证

## 1. 阶段结论

- 阶段：`5C-2D-2D`
- 验收事项：临时 MySQL 测试权限修正与完整验证
- 执行日期：2026-12-04
- 原执行结论：`PASS`
- 当前复审结论（2026-12-05）：`PASS`
- Git 基准：`dec30d5448a19316efe840691c8e5cd2182d9716`

本阶段在全新的一次性 MySQL 8.4.13 容器中，按前置审查确定的数据库名前缀授予临时测试账户所需权限。授权核对、正向权限门和负向权限门均通过后，执行了完整的 `mvnw.cmd verify`。167 项测试全部通过，上一阶段因无权创建随机数据库而产生的 7 项错误全部消失。测试结束后，随机数据库、临时账户、授权、代理、容器、网络和临时编排文件均已清理。

本结论只覆盖当前测试套件、当前一次性容器和本次实际授权范围，不表示前缀授权可以精确约束随机数据库名后缀，也不表示 internal bridge 与宿主机之间不存在任何可达边界。

## 2. 目标与范围

本阶段只处理真实 MySQL 迁移测试的临时权限问题，范围包括：

1. 核对前置权限审查报告、当前测试代码和 7 组随机数据库名前缀。
2. 创建全新、无持久化数据的一次性 MySQL 8.4.13 环境。
3. 为临时测试账户授予主测试数据库和 7 组随机数据库前缀所需权限。
4. 在 Maven 前执行授权结构审计、正向权限验证和负向权限验证。
5. 执行完整 Maven 验证，并单独核对两个迁移测试类和 Resolver 测试。
6. 清理本阶段创建的全部临时资源并复核 Git 工作区。

本阶段没有修改 Java、测试断言、Flyway 迁移、项目配置或 Resolver 业务逻辑，也没有提交、推送或进入 `5C-2D-3`。

## 3. Git 与工作区基准

| 检查项 | 执行前结果 |
| --- | --- |
| 分支 | `master` |
| HEAD | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| `origin/master` | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| 暂存区 | 空 |
| 默认 `git status --short` 条目 | 57 |
| 既有资产边界 | 原有 54 项资产、两份 5C-2D-2B 文档和一份 5C-2D-2C 权限审查报告 |
| 本报告写入前状态 | 不存在 |

前置权限审查报告与当前测试实现再次核对后，7 组数据库名前缀、测试内建库/删库方式、Flyway 操作以及授权权限集合一致。三个 Resolver 实现与测试文件均存在。执行过程中没有覆盖或删除用户已有修改、删除项和未跟踪资产。

## 4. 执行环境与实例身份

| 项目 | 实际值 |
| --- | --- |
| Docker Client / Engine | `29.8.0` |
| MySQL 镜像 | `mysql:8.4.13` |
| 镜像 ID | `sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00` |
| 临时容器 ID | `ec5305d188da` |
| 临时网络 ID | `1776481c8079` |
| 临时代理 PID | `6020` |
| 代理路径 | WSL `127.0.0.1:18686` → `172.18.0.2:3306` |
| internal network gateway | `172.18.0.1` |
| 一次性主测试数据库 | `bs_stage2d_8baa8bb5c502` |
| 一次性测试账户 | `bst_8baa8bb5c502@%` |
| MySQL `@@server_uuid` | `966507cb-ef47-11f1-8fb4-1e234e386f66` |

上表中的数据库名和账户名是已销毁的一次性标识。报告未记录密码、临时凭据或含凭据的 JDBC URL。

Windows TCP、MySQL 协议、JDBC 认证、当前数据库、MySQL 版本和 `@@server_uuid` 已交叉核对，连接目标是本轮临时容器，不是 Windows 既有 MySQL 服务或项目业务数据库。

## 5. 环境隔离证据

本轮环境满足以下约束：

- 容器只连接本轮创建的独立 internal network。
- MySQL 数据目录位于 tmpfs；没有 Docker volume 或 bind mount。
- 没有发布 Docker 容器端口。
- Windows 只通过监听 WSL `127.0.0.1` 的临时代理访问 MySQL。
- 代理转发目标为本轮容器 IP `172.18.0.2:3306`。
- 容器内没有默认路由。
- 本轮没有连接、停止、修改或复用既有容器 `bs-mysql-8413-2a6-5a`。
- 既有 volume（包括 `bs-mysql-8413-2a6-5a-data`）未被使用或修改。

创建前后比较了 Docker 容器、网络和 volume 的完整资源集合，除本轮生命周期内的临时资源外，集合保持一致。

## 6. MySQL 配置安全门

授权前实际查询结果如下：

| 检查项 | 结果 |
| --- | --- |
| `@@version` | `8.4.13` |
| `@@global.partial_revokes` | `0`（OFF） |
| `@@session.sql_mode` | `ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,NO_ZERO_IN_DATE,NO_ZERO_DATE,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION` |
| 管理连接上下文 | `root@localhost` |

`partial_revokes=OFF` 满足数据库级通配授权的前提。本阶段没有修改 MySQL 全局配置。

## 7. 临时授权与结构化审计

### 7.1 授权范围

测试账户的全局权限只有 `USAGE ON *.*`。下列 8 个数据库授权范围分别获得相同的 10 项权限：

- 本轮主测试数据库。
- `v3_constraints_%`
- `v3_precheck_%`
- `v4_structure_%`
- `v4_upgrade_%`
- `v4_constraints_%`
- `v4_cascade_%`
- `v4_precheck_%`

每个范围的权限为：

- `SELECT`
- `INSERT`
- `UPDATE`
- `DELETE`
- `CREATE`
- `DROP`
- `ALTER`
- `INDEX`
- `REFERENCES`
- `CREATE TEMPORARY TABLES`

未授予 `GRANT OPTION`、`CREATE USER`、`ALTER USER`、`DROP USER`、`PROCESS`、`FILE`、`SUPER`、`SYSTEM_USER`、`SYSTEM_VARIABLES_ADMIN`、`SESSION_VARIABLES_ADMIN` 或其他全局管理权限，也没有执行 `GRANT ALL ON *.*`、`GRANT CREATE ON *.*` 或 `GRANT DROP ON *.*`。

### 7.2 `SHOW GRANTS` 与结构化审计

脱敏后的 `SHOW GRANTS` 与预期范围一致。对权限元数据的结构化核对结果为：

| 项目 | 结果 |
| --- | ---: |
| 数据库授权范围 | 8 |
| 每个范围的权限数 | 10 |
| schema privilege 记录总数 | 80 |
| `IS_GRANTABLE=YES` | 0 |
| 额外全局管理权限 | 0 |

审计未发现超出预期的授权。

## 8. Maven 前权限门

### 8.1 正向权限门

以下操作均由临时测试账户实际执行成功：

- 在允许的前缀下创建和删除数据库。
- 创建、修改和删除表。
- 执行 `SELECT`、`INSERT`、`UPDATE` 和 `DELETE`。
- 创建索引。
- 创建外键。
- 创建临时表。

正向权限门结果：`PASS`。

### 8.2 负向权限门

以下操作均由临时测试账户实际发起，并被 MySQL 权限系统拒绝：

1. 创建非授权前缀数据库。
2. 读取受保护数据库。
3. 执行 `CREATE USER`。
4. 执行 `ALTER USER`。
5. 执行 `DROP USER`。
6. 向其他用户执行 `GRANT`。
7. 修改全局变量。

负向权限门结果：7/7 `PASS`。授权结构审计、正向权限门和负向权限门全部通过后，才启动 Maven。

## 9. Maven 完整验证

执行命令：

```text
mvnw.cmd verify
```

完整结果：

| 项目 | 结果 |
| --- | ---: |
| Exit code | 0 |
| 测试类 | 33 |
| Tests run | 167 |
| Passed | 167 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Maven 结果 | `BUILD SUCCESS` |

真实数据库相关的 10 个测试类共 58 项，全部实际运行且零跳过：

| 测试类 | 数量 | 结果 |
| --- | ---: | --- |
| `ApplicationDraftRepositoryIntegrationTests` | 6 | 通过 |
| `AuthenticationIntegrationTests` | 6 | 通过 |
| `ResourceAuthorizationIntegrationTests` | 10 | 通过 |
| `CourseApplicationFieldsMigrationTests` | 5 | 通过 |
| `WorkflowAssigneeSnapshotMigrationTests` | 2 | 通过 |
| `UserQueryIntegrationTests` | 8 | 通过 |
| `ApproverCandidateRepositoryIntegrationTests` | 6 | 通过 |
| `ApproverResolverIntegrationTests` | 4 | 通过 |
| `PublishedWorkflowTemplateRepositoryIntegrationTests` | 4 | 通过 |
| `WorkflowWriteMapperIntegrationTests` | 7 | 通过 |

Resolver 核对结果：

- `DefaultApproverResolverTests`：13/13 通过。
- `ApproverResolverIntegrationTests`：4/4 通过。

## 10. 迁移测试与 Flyway

上一阶段的 7 项错误来自迁移测试创建随机数据库时权限不足。本轮结果为：

- `CourseApplicationFieldsMigrationTests`：5/5 通过。
- `WorkflowAssigneeSnapshotMigrationTests`：2/2 通过。
- 原有 7 项权限错误：全部消失。
- 7 组随机迁移数据库在测试后残留数量：0。
- Flyway V1、V2、V3、V4 均成功执行并由迁移测试覆盖。

编排器摘要最后捕获到的单条 Flyway 日志是某个目标版本测试的「Successfully applied 2 migrations」。该日志只对应最后一次匹配的局部运行，不能解释为整个测试阶段只执行了两个迁移版本。两个迁移测试类全部通过以及完整测试日志共同证明 V1–V4 均已执行到其各自测试目标。

## 11. 清理与既有 Docker 资源保护

主编排器在同一生命周期中完成清理，并比较创建前后的完整资源集合：

| 清理或保护项 | 结果 |
| --- | --- |
| 随机迁移数据库残留 | 0 |
| 临时授权撤销 | YES |
| 临时测试用户删除 | YES |
| 临时容器删除 | YES |
| 临时网络删除 | YES |
| 回环代理退出 | YES |
| 临时凭据清除 | YES |
| 临时编排/探针文件删除 | YES |
| 既有容器集合未改变 | YES |
| 既有网络集合未改变 | YES |
| 既有 volume 集合未改变 | YES |
| MySQL 镜像未改变 | YES |

容器销毁后，tmpfs 中的主数据库、随机迁移数据库、临时账户和权限不再存在。

收尾阶段另行发起了一次只读 WSL 查询，但该短命会话中的 Docker daemon 不在线，因此没有取得附加 Docker 列表结果；没有为此启动、停止或重启 Docker。清理结论以主编排器在资源生命周期内完成的精确 ID 清理、残留检查及创建前后完整资源集合比较为依据。

执行过程中有两次早期编排尝试在 Maven 门前停止：一次是 PowerShell 错误分支语法问题，另一次是 Bash heredoc 中反引号被命令替换。两次均未运行 Maven，并完成了各自临时资源清理。修正临时编排器后，最终全流程按本报告记录完成。

## 12. 最终 Git 与资产保护核验

报告写入前的复核结果为：

- 分支仍为 `master`。
- HEAD 和 `origin/master` 仍为 `dec30d5448a19316efe840691c8e5cd2182d9716`。
- 暂存区为空。
- 原有 57 项工作区状态保持不变。
- 原有 54 项资产、两份 5C-2D-2B 文档和 5C-2D-2C 权限审查报告均保留。
- 没有修改 Java、测试代码、SQL 迁移或项目配置。
- 本阶段唯一新增的项目文件是本报告。
- Maven 只正常刷新了构建目录中的测试产物；没有提交或推送。

## 13. 尚存限制与风险

1. **数据库名前缀授权不能限定 UUID 形状。** MySQL 数据库级通配权限只能约束到 7 组前缀，不能要求后缀恰好由 32 个十六进制字符组成。因此，同一临时实例内任何匹配前缀的数据库均属于授权范围。
2. **方案依赖 `partial_revokes=OFF`。** 本轮实际值为 `0`，但该方案不能直接推广到配置不同的实例。
3. **internal bridge 存在宿主机网关。** 容器无默认路由、无 published ports，并只连接独立 internal network；仍无法绝对证明宿主机网关 `172.18.0.1` 上不存在其他可访问服务。
4. **严格权限边界依赖一次性实例。** 前缀授权只适用于本轮无业务数据、tmpfs、测试结束即销毁的容器，不适用于共享或持久化 MySQL 实例。
5. **测试范围有限。** 167 项测试证明当前测试覆盖范围内的行为通过，不等于所有审批规则、权限组合、并发竞争和异常恢复路径均已验证。

## 14. 验收结论

授权结构审计、正向权限门、负向权限门、Windows 到临时 MySQL 的实例身份验证、167 项完整 Maven 测试、Flyway V1–V4、随机数据库清理、临时资源清理以及 Git 资产保护均通过。

最终状态：`PASS`。

本阶段到此停止。未提交、未推送，未进入 `5C-2D-3`。

## 15. 2026-12-05 全项目复审关闭记录

本阶段原 `PASS` 结论保持。后续测试规模从 167 项增长到 205 项，仍在精确 MySQL 8.4.13 镜像中零失败、零错误、零跳过；V1-V7、75 项真实数据库测试及资源清理均通过。该证据只确认一次性测试权限方案未被后续代码破坏，不改变本报告关于前缀授权、internal bridge 和共享实例的限制。
