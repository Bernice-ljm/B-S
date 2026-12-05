# 5C-2D-2B 真实 MySQL 集成测试验收记录

## 1. 阶段信息

- 阶段：`5C-2D-2B`
- 验收事项：真实 MySQL 集成测试
- 原执行结论：`PASS_WITH_LIMITATIONS`
- 当前复审结论（2026-12-05）：`PASS`（仅限一次性隔离测试环境）
- 执行日期：2026-12-04
- Git 基准：`dec30d5448a19316efe840691c8e5cd2182d9716`

## 2. 执行环境

| 项目 | 版本或标识 |
| --- | --- |
| Java | Windows Microsoft OpenJDK `21.0.13.0.2` |
| Maven Wrapper | `3.9.11` |
| Docker Client / Engine | `29.8.0` |
| MySQL 镜像 | `mysql:8.4.13` |
| MySQL 镜像 ID | `sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00` |

本轮临时资源及连接标识如下：

| 资源 | 标识 |
| --- | --- |
| 临时容器 | `bs-test-mysql-0f927a7d1212` |
| 临时容器 ID | `2879ad23c69e` |
| 临时 internal network | `bs-test-net-0f927a7d1212` |
| 临时网络 ID | `0ce4c54072d5` |
| 临时回环代理 PID | `5187` |
| 代理监听地址 | `127.0.0.1:34795` |
| 代理转发目标 | `172.18.0.2:3306` |
| internal network 网关 | `172.18.0.1` |
| 脱敏 JDBC 目标 | `jdbc:mysql://127.0.0.1:34795/bs_test_0f927a7d1212?[query-redacted]` |

记录中未保存数据库密码、临时凭据或含有凭据的完整连接参数。

## 3. 隔离与连接验证

本轮使用独立的 Docker internal network。MySQL 容器未连接既有网络，没有 Docker volume 或 bind mount；数据目录使用容器内临时 `tmpfs`。容器未发布 Docker 端口，且无默认路由。临时代理仅监听 WSL 回环地址 `127.0.0.1`，并将连接转发到本轮临时 MySQL 容器的 `172.18.0.2:3306`。

以下验证均已通过：

- JDBC URL 的 scheme、主机、端口、数据库名和查询参数边界结构正确，且 URL 不含用户名或密码。
- Windows 到 WSL 临时代理的 TCP 连接成功。
- MySQL 协议握手成功。
- 使用本轮临时凭据进行 JDBC 认证成功。
- 只读 SQL 返回的数据库名称、MySQL 版本 `8.4.13` 和 `@@server_uuid` 与本轮容器内实例交叉验证一致。

上述证据能够证明 Maven 使用的 JDBC 连接指向本轮创建的临时 MySQL 实例，而非 Windows 既有 MySQL 服务或项目业务数据库。

隔离仍有边界限制：Docker internal bridge 存在宿主机网关 `172.18.0.1`，本次检查无法绝对证明该网关上不存在其他可被容器访问的宿主机服务。因此，本记录不将该环境描述为绝对隔离、完全安全或无风险。

## 4. Maven 测试结果

- 执行命令：`mvnw.cmd verify`
- Exit code：`0`
- Tests run：`150`
- Passed：`150`
- Failures：`0`
- Errors：`0`
- Skipped：`0`
- 构建结果：`BUILD SUCCESS`

真实数据库测试类及执行数量如下：

| 测试类 | 数量 |
| --- | ---: |
| `ApplicationDraftRepositoryIntegrationTests` | 6 |
| `AuthenticationIntegrationTests` | 6 |
| `ResourceAuthorizationIntegrationTests` | 10 |
| `CourseApplicationFieldsMigrationTests` | 5 |
| `WorkflowAssigneeSnapshotMigrationTests` | 2 |
| `UserQueryIntegrationTests` | 8 |
| `ApproverCandidateRepositoryIntegrationTests` | 6 |
| `PublishedWorkflowTemplateRepositoryIntegrationTests` | 4 |
| `WorkflowWriteMapperIntegrationTests` | 7 |
| **合计** | **54** |

此前因缺少真实数据库连接条件而跳过的 54 项测试，本轮已全部实际运行，失败 0、错误 0、跳过 0。`BUILD SUCCESS` 与测试报告统计相互一致，不存在以环境变量缺失导致的跳过冒充通过的情况。

## 5. Flyway 与数据库清理

- Flyway `V1` 至 `V4` 迁移均成功执行。
- 成功迁移记录为 4 条。
- 最新迁移版本为 `V4`。
- 测试创建的随机 schema 清理后剩余数量为 0。
- 临时主数据库的数据位于本轮 MySQL 容器的 `tmpfs` 中，未写入宿主机目录或 Docker volume。

## 6. 资源清理

主编排器完成后的资源核验结果如下：

| 核验项 | 结果 |
| --- | --- |
| 临时容器删除 | YES |
| 临时网络删除 | YES |
| 回环代理退出 | YES |
| 既有容器未改变 | YES |
| 既有网络未改变 | YES |
| 既有 volume 未改变 | YES |
| MySQL 镜像未改变 | YES |

最后一次额外的短会话残留查询未获得附加结果，原因是 Windows 向 WSL 传递包含空格的 PATH 时发生引号解析错误。该额外查询不记为成功。资源清理结论依据主编排器在创建前后对容器、网络、volume 和镜像完整资源集合的比较结果；该比较已确认本轮临时资源清理完成，既有资源未改变。

## 7. Git 与工作区保护

- 执行前后分支均为 `master`，HEAD 保持为 `dec30d5448a19316efe840691c8e5cd2182d9716`。
- 暂存区保持为空。
- 原有 54 项工作区资产完整保留。
- 用户已有的修改、删除和未跟踪文件均未被覆盖或删除。
- 测试过程仅正常刷新被 Git 忽略的 `target/` 测试报告。
- 本阶段未执行 Git 提交或推送。

## 8. 验收结论与限制

最终验收结论为：`PASS_WITH_LIMITATIONS`。

本轮在受控临时 MySQL 8.4.13 环境中实际执行了全部 150 项测试，其中 54 项为真实 MySQL 集成测试；测试、Flyway 迁移、随机 schema 清理和临时资源清理均达到本阶段验收要求。

该结论仅证明当前自动化测试覆盖范围内的数据库行为通过验证，不表示所有审批业务规则、权限场景、并发竞争场景和异常恢复行为均已实现或完成验证。结合 internal bridge 宿主机网关的可达性边界，本阶段结论不得提升为 `PASS`。

本记录完成后停止，不自动进入下一阶段。

## 9. 2026-12-05 全项目复审关闭记录

原结论保留用于说明当时只完成 150 项测试及 54 项真实 MySQL 测试。后续 2D、3B-3、3C、4、5 和本轮全项目审计持续扩大真实数据库覆盖；最新隔离 MySQL 8.4.13 运行实际执行 205 项，0 失败、0 错误、0 跳过，其中 17 个真实数据库测试类共 75 项。Flyway V1-V7 全部成功，临时资源均清理，既有资源集合未变化。

internal bridge 的宿主网关边界没有被删除或误写为绝对隔离；它被归类为一次性测试环境的明确边界。限定在本阶段“真实 MySQL 集成测试是否实际通过”的验收范围内，当前结论更新为 `PASS`。生产或共享实例不在该结论范围内，完整证据见 `docs/full-project-audit-and-limitation-closure.md`。
