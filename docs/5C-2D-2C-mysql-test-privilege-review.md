# 5C-2D-2C 真实 MySQL 迁移测试最小权限方案审查

## 1. 审查结论

原审查结论：`READY_WITH_LIMITATIONS`。

当前复审结论（2026-12-05）：`PASS`（限定为一次性空 MySQL 实例）。

两个迁移测试类确实需要在主测试数据库之外创建、使用并删除 7 个随机数据库。错误发生在测试自己的 `CREATE DATABASE`，不是 Flyway V1–V4 或 Resolver 测试失败。按当前测试代码，不修改测试即可执行的最小方案是：

1. 继续为临时测试用户授予主测试数据库内的既有测试权限。
2. 只对 7 组已知随机数据库名前缀授予数据库级通配权限。
3. 权限限定为迁移和断言实际需要的 `SELECT`、`INSERT`、`UPDATE`、`DELETE`、`CREATE`、`DROP`、`ALTER`、`INDEX`、`REFERENCES` 和 `CREATE TEMPORARY TABLES`。
4. 不授予 `*.*` 上的权限，不授予 `GRANT OPTION`，也不授予用户管理、进程管理、文件、复制、例程、触发器、视图或事件权限。
5. 该授权只存在于一次性 MySQL 8.4.13 容器中；Maven 完成后先核验随机数据库已删除，再撤销授权、删除临时用户并销毁容器。

限制在于：当前测试在方法内部生成 UUID，管理员在 Maven 启动前不知道 7 个完整数据库名。MySQL 数据库级授权可在 `partial_revokes=OFF` 时使用 `%` 和 `_` 匹配数据库名，但这只能限制到前缀，无法限制到某一个尚未生成的 UUID。后续执行必须只读确认 `@@GLOBAL.partial_revokes = 0`，并确认授权展示仍包含预期的转义前缀；否则方案 A 不成立，应停止，不能通过修改 MySQL 全局配置绕过。

如果要求权限精确到每个完整随机数据库名，需采用方案 C：调整测试，使管理员或测试编排器先生成并预创建确切数据库，再把名称传给测试。该方案比前缀通配授权更严格，但会修改测试代码，不是当前代码下的直接重跑方案。

## 2. Git 和工作区基准

审查开始时的只读核验结果如下：

| 项目 | 结果 |
| --- | --- |
| 分支 | `master` |
| HEAD | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| `origin/master` | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| 暂存区 | 空 |
| 默认 `git status --porcelain=v1` 条目 | 56 |
| 原有工作区资产 | 54 项边界保持不变 |
| 前置验收文档 | 两份均存在 |
| 5C-2D-2C 实现与测试 | 三个文件均存在 |
| 本报告写入前同名文件 | 不存在 |

已核验文件：

- `docs/5C-2D-2B-mysql-integration-test-acceptance.md`
- `docs/5C-2D-2B-resolver-readiness-review.md`
- `code/backend/src/main/java/edu/zju/approval/workflow/approver/DefaultApproverResolver.java`
- `code/backend/src/test/java/edu/zju/approval/workflow/approver/DefaultApproverResolverTests.java`
- `code/backend/src/test/java/edu/zju/approval/workflow/approver/ApproverResolverIntegrationTests.java`

本次审查没有运行 Maven、Flyway、Docker 或数据库命令，也没有执行任何权限变更。

## 3. 测试连接和随机数据库机制

两个测试类没有共享测试基类或数据库工具类，各自直接实现同样的连接、建库、迁移和清理逻辑：

- `CourseApplicationFieldsMigrationTests` 第 19–21 行读取 `STAGE2A_TEST_DB_URL`、`STAGE2A_TEST_DB_USERNAME` 和 `STAGE2A_TEST_DB_PASSWORD`。
- `WorkflowAssigneeSnapshotMigrationTests` 第 18–20 行读取相同环境变量。
- 两个类都用 `databaseUrl(schema)` 替换基础 URL 最后一个 `/` 后的数据库名，并保留原查询参数。
- `serverUrl()` 调用 `databaseUrl("")`，以没有默认数据库名的 JDBC URL 执行 `CREATE DATABASE` 和 `DROP DATABASE`。
- Flyway 的 `.dataSource(databaseUrl(schema), username, password)` 明确连接到每个随机数据库，而不是主测试数据库。
- 每个测试使用 `try/finally`，正常或测试断言失败时都会调用 `dropSchema(schema)`；若进程被强制终止、数据库连接中断或 `DROP DATABASE` 权限失效，仍可能留下数据库，因此外层编排器必须执行残留核验。

随机数据库名由 `prefix + "_" + UUID.randomUUID().toString().replace("-", "")` 生成。前缀和数量为：

| 测试类 | 前缀 | 数量 |
| --- | --- | ---: |
| `WorkflowAssigneeSnapshotMigrationTests` | `v3_constraints_` | 1 |
| 同上 | `v3_precheck_` | 1 |
| `CourseApplicationFieldsMigrationTests` | `v4_structure_` | 1 |
| 同上 | `v4_upgrade_` | 1 |
| 同上 | `v4_constraints_` | 1 |
| 同上 | `v4_cascade_` | 1 |
| 同上 | `v4_precheck_` | 1 |

UUID 去掉连字符后为 32 个十六进制字符。当前测试没有接收外部数据库名、前缀或预创建数据库清单的入口，也没有创建或删除 MySQL 用户。

## 4. 实际 SQL 操作

### 4.1 两个测试类直接执行的操作

两个类的 `createSchema` 和 `dropSchema` 分别执行：

```sql
CREATE DATABASE <random_database>
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

DROP DATABASE <random_database>;
```

测试在随机数据库内执行：

- `SELECT`：读取业务表、`flyway_schema_history` 以及 `information_schema.columns`、`tables`、`statistics`、`table_constraints`、`check_constraints`、`referential_constraints` 和 `key_column_usage`。
- `INSERT`：构造 V3/V4 升级与约束断言所需的数据。
- `UPDATE`：验证状态、CHECK 约束和升级后字段。
- `DELETE`：验证外键限制、级联删除和保留行为。
- `ALTER TABLE`：`CourseApplicationFieldsMigrationTests.partialV4ShapeFailsBeforeAnyAdditionalPersistentDdl` 在 V3 数据库中预先增加 `applications.remarks`，用于验证 V4 预检失败。

测试代码没有执行 `GRANT`、`REVOKE`、`CREATE USER`、`DROP USER`，没有跨随机数据库读写业务数据。对 `information_schema` 的查询都用 `DATABASE()` 限定当前数据库。

### 4.2 Flyway 执行的 V1–V4 操作

Flyway 在随机数据库中执行项目现有迁移：

- `V1__init_schema.sql`：创建业务表、索引、CHECK/UNIQUE/FOREIGN KEY 约束，执行种子数据 `INSERT`，并有后续 `ALTER TABLE`。
- `V2__align_application_approval_status.sql`：`ALTER TABLE`、`UPDATE`、删除及新增 CHECK 约束。
- `V3__add_workflow_node_assignee_snapshots.sql`：创建和删除临时表、读取预检数据、`ALTER TABLE`、创建持久表、索引和外键。
- `V4__complete_course_application_fields.sql`：创建和删除临时表、读取 `information_schema` 做预检、`ALTER TABLE`、创建持久表、索引和外键。
- Flyway 自身创建、读写和维护 `flyway_schema_history`。

V1–V4 和这两个测试均未创建存储过程、函数、触发器、视图或事件，也未使用 `GRANT`、`REVOKE`、`FILE`、`LOCK TABLES` 或跨数据库外键。

## 5. SQL 操作与 MySQL 权限映射

| 实际操作 | 所需权限 | 依据范围 |
| --- | --- | --- |
| `CREATE DATABASE` | `CREATE` | 7 个随机数据库名前缀 |
| `DROP DATABASE` | `DROP` | 7 个随机数据库名前缀 |
| `CREATE TABLE`、Flyway history 表 | `CREATE` | 随机数据库内 |
| `CREATE TEMPORARY TABLE` | `CREATE TEMPORARY TABLES` | V3/V4 预检表 |
| `ALTER TABLE`、增加/删除约束 | `ALTER` | V1–V4 与 V4 预置形状测试 |
| 创建或删除索引 | `INDEX` | 迁移中的 UNIQUE/普通索引及 ALTER |
| 创建外键 | `REFERENCES` | V1、V3、V4 的外键定义 |
| `DROP TEMPORARY TABLE`、Flyway 清理对象 | `DROP` | 随机数据库内 |
| 查询业务表和 Flyway history | `SELECT` | 随机数据库内 |
| 查询 `information_schema` | 依赖对象可见性；不单独授予 `information_schema` | 查询均按当前数据库过滤 |
| 插入测试数据和 Flyway history | `INSERT` | 随机数据库内 |
| 更新测试数据和 Flyway history | `UPDATE` | 随机数据库内 |
| 删除测试数据和失败迁移记录 | `DELETE` | 随机数据库内 |

不需要的权限包括：`CREATE USER`、`DROP USER`、`GRANT OPTION`、`CREATE ROUTINE`、`ALTER ROUTINE`、`EXECUTE`、`TRIGGER`、`CREATE VIEW`、`SHOW VIEW`、`EVENT`、`FILE`、`PROCESS`、`SUPER`、复制权限和任何动态管理权限。

`SHOW DATABASES` 也不是测试必需权限。后续编排器应由临时管理员完成资源核验，不要求 Maven 测试用户枚举整个实例。

## 6. 三种方案比较

| 方案 | 与当前测试兼容性 | 权限边界 | 主要风险 | 结论 |
| --- | --- | --- | --- | --- |
| A. 测试用户按随机数据库前缀自行创建和删除 | 无需改测试，直接兼容 | 限于 7 组前缀及列出的权限 | 依赖数据库名通配语义；同前缀任意名称均在授权范围内 | 当前重跑推荐方案 |
| B. 管理员预创建随机数据库，再授予精确数据库权限 | 当前不兼容 | 可精确到完整数据库名 | 测试内部另生成 UUID，并仍执行 `CREATE DATABASE`；管理员事前不知道名称 | 不能直接用于当前代码 |
| C. 调整隔离机制，外部生成并预创建数据库 | 需要修改测试 | 可精确到 7 个完整数据库名，并可由管理员负责删除 | 增加测试参数和清理编排，需要独立代码审查 | 长期最严格方案 |

### 6.1 方案 A

MySQL 在 `partial_revokes=OFF` 时，会把数据库级授权对象中的 `%` 和 `_` 作为通配符。数据库前缀本身包含下划线，因此 SQL 必须将固定下划线写成 `\_`，只把末尾 `%` 留作 UUID 匹配。

该方案仍有两个边界：

1. 权限覆盖匹配前缀的全部数据库名，不只覆盖某次运行生成的 32 位十六进制后缀。MySQL 的 GRANT 模式不能表达“固定前缀后必须恰好是 32 位十六进制字符”。
2. 如果 `partial_revokes=ON`，数据库名中的 `%` 和 `_` 会按字面量处理，通配授权不再达到预期。禁止为此修改全局变量；应停止并改用方案 C。

一次性容器、无其他业务数据库、无持久卷、无外部端口和测试结束即销毁的环境，将前缀通配风险限制在本轮临时实例内，但不能把它描述为对任意共享 MySQL 实例都安全。

### 6.2 方案 B

当前代码不接受管理员传入的数据库名。即使管理员预创建 7 个数据库，测试仍会生成另外 7 个 UUID 名称并再次执行 `CREATE DATABASE`。因此，单纯的预创建与精确授权无法修复当前 7 个错误。

### 6.3 方案 C

测试可改为从专用环境变量或 JUnit 扩展获得 7 个外部生成的数据库名，测试只负责在已创建数据库内运行 Flyway和断言，管理员负责创建、授权、最终删除。此时每个数据库可以使用精确的 ``GRANT ... ON `<exact_name>`.*``，Maven 用户不需要数据库级 `CREATE`/`DROP` 能力。

该方案能提供更严格的权限边界，但需要修改两个测试类或抽取共享测试工具，属于后续独立实现任务。不能在本轮只读审查中实施。

## 7. 推荐方案

对于下一次不修改当前测试代码的受控重跑，推荐方案 A，条件如下：

1. 使用全新 `mysql:8.4.13` 一次性容器和全新临时用户。
2. 由仅存在于当前编排会话的临时管理员执行授权；管理员凭据不传给 Maven。
3. 先核验 `SELECT @@GLOBAL.partial_revokes` 返回 `0`，不修改该变量。
4. 仅授予主测试数据库和下列 7 组转义前缀；不授予 `*.*`。
5. 授权后以管理员身份执行 `SHOW GRANTS FOR <test_account>` 并校验，不在报告中输出密码。
6. Maven 仍只接收 `STAGE2A_TEST_DB_URL/USERNAME/PASSWORD`，URL 指向本轮主测试数据库。
7. 测试后确认 7 组前缀匹配的数据库数量均为 0；存在残留时由临时管理员按记录的精确名称清理，不能使用模糊 DROP 或全局清理。

长期若需要把迁移测试移到共享测试实例，推荐先实施方案 C。方案 A 只适用于没有业务数据的一次性容器。

## 8. 授权 SQL 草案

以下 SQL 是审查草案，不得在本阶段执行。`<test_user>`、`<test_host>` 和 `<main_database>` 必须由下一阶段编排器用本轮实际随机值安全引用；不得字符串拼接未验证输入。MySQL 初始化用户通常是 `'<test_user>'@'%'`，但必须通过实际账户核验确定 `<test_host>`，不能猜测。

先只读核验：

```sql
SELECT @@GLOBAL.partial_revokes;
SHOW GRANTS FOR '<test_user>'@'<test_host>';
```

主测试数据库的权限草案：

```sql
GRANT SELECT, INSERT, UPDATE, DELETE,
      CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `<main_database>`.* TO '<test_user>'@'<test_host>';
```

随机迁移数据库的前缀授权草案：

```sql
GRANT SELECT, INSERT, UPDATE, DELETE,
      CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v3\_constraints\_%`.* TO '<test_user>'@'<test_host>';

GRANT SELECT, INSERT, UPDATE, DELETE,
      CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v3\_precheck\_%`.* TO '<test_user>'@'<test_host>';

GRANT SELECT, INSERT, UPDATE, DELETE,
      CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_structure\_%`.* TO '<test_user>'@'<test_host>';

GRANT SELECT, INSERT, UPDATE, DELETE,
      CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_upgrade\_%`.* TO '<test_user>'@'<test_host>';

GRANT SELECT, INSERT, UPDATE, DELETE,
      CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_constraints\_%`.* TO '<test_user>'@'<test_host>';

GRANT SELECT, INSERT, UPDATE, DELETE,
      CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_cascade\_%`.* TO '<test_user>'@'<test_host>';

GRANT SELECT, INSERT, UPDATE, DELETE,
      CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_precheck\_%`.* TO '<test_user>'@'<test_host>';
```

草案中没有 `WITH GRANT OPTION`，也没有 `GRANT ALL ON *.*`。下一阶段必须先在同版本的一次性实例中用 `SHOW GRANTS` 和一次最小探针确认转义后的数据库模式按预期匹配；若 MySQL 返回或规范化的授权对象与预期不同，应停止 Maven。

## 9. 撤销 SQL 草案

正常顺序是：Maven 结束 → 核验测试创建的数据库已删除 → 精确清理残留 → 撤销权限 → 删除临时用户 → 销毁容器。不能在测试的 `finally` 执行前撤销 `DROP`。

```sql
REVOKE SELECT, INSERT, UPDATE, DELETE,
       CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v3\_constraints\_%`.* FROM '<test_user>'@'<test_host>';

REVOKE SELECT, INSERT, UPDATE, DELETE,
       CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v3\_precheck\_%`.* FROM '<test_user>'@'<test_host>';

REVOKE SELECT, INSERT, UPDATE, DELETE,
       CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_structure\_%`.* FROM '<test_user>'@'<test_host>';

REVOKE SELECT, INSERT, UPDATE, DELETE,
       CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_upgrade\_%`.* FROM '<test_user>'@'<test_host>';

REVOKE SELECT, INSERT, UPDATE, DELETE,
       CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_constraints\_%`.* FROM '<test_user>'@'<test_host>';

REVOKE SELECT, INSERT, UPDATE, DELETE,
       CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_cascade\_%`.* FROM '<test_user>'@'<test_host>';

REVOKE SELECT, INSERT, UPDATE, DELETE,
       CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `v4\_precheck\_%`.* FROM '<test_user>'@'<test_host>';

REVOKE SELECT, INSERT, UPDATE, DELETE,
       CREATE, DROP, ALTER, INDEX, REFERENCES, CREATE TEMPORARY TABLES
ON `<main_database>`.* FROM '<test_user>'@'<test_host>';
```

临时账户由管理员创建和删除，不需要、也不允许 Maven 测试用户拥有账户管理权限。若容器使用 MySQL 镜像入口创建测试用户，账户删除可由外层管理员在资源清理阶段完成；最终销毁 tmpfs 容器仍是凭据和数据的终止边界。

## 10. 风险与隔离边界

1. **数据库名前缀不是正则表达式。**无法限制后缀长度和字符集；同前缀数据库都属于授权范围。
2. **`partial_revokes` 影响通配语义。**方案 A 必须验证为 `0`，但不能修改全局配置。
3. **一次性容器仍有 internal bridge 网关。**沿用前置验收限制：无法绝对证明宿主机网关没有其他可访问服务。容器必须无默认路由、无 published ports、只连接本轮 internal network。
4. **测试代码自行清理不等于绝对清理。**进程中断、连接丢失或权限异常可能绕过 finally 的有效结果，外层管理员必须按实际查询出的精确数据库名清理。
5. **`information_schema` 可见性依赖对象权限。**本方案不授予全局元数据权限；测试只应看到其有权限的对象。
6. **主测试数据库和迁移数据库共享同一临时用户。**账户泄露会同时影响两类数据库，因此凭据只能存在于当前进程环境，不写文件、日志或命令行。
7. **当前证据来自源码审查。**授权 SQL 尚未在 MySQL 8.4.13 上执行，本结论只表示具备进入受控验证阶段的条件，不表示权限方案已经实测通过。

## 11. 后续受控重跑步骤

1. 只读核验 Git 基准、测试文件和前置报告，记录完整 Docker 资源集合。
2. 核对本地精确镜像 ID，不拉取替代版本。
3. 在单一长生命周期会话中创建独立 internal network、tmpfs MySQL 8.4.13 容器、随机主数据库、临时管理员和临时测试用户。
4. 核验容器无 volume/bind mount、无 published ports、重启策略为 `no`、只连接本轮网络且无默认路由。
5. 只读确认 `@@GLOBAL.partial_revokes = 0`；不满足则停止并清理。
6. 由临时管理员执行第 8 节授权草案，并用 `SHOW GRANTS` 验证没有 `*.*`、`GRANT OPTION` 或额外权限。
7. 用测试用户执行权限门：
   - 能在一组允许前缀下创建、使用和删除一个随机探针数据库。
   - 不能创建不匹配前缀的数据库。
   - 不能访问主数据库和允许前缀以外的对象。
   - 探针数据库必须立即按精确名称删除。
8. 建立只监听 WSL `127.0.0.1` 的临时代理，完成 Windows TCP、MySQL JDBC 认证、数据库名、版本和 `@@server_uuid` 交叉验证。
9. 只对 Maven 子进程设置三项 `STAGE2A_TEST_DB_*` 环境变量，运行 `mvnw.cmd verify`。
10. 汇总全部测试、两个迁移测试类、Resolver 测试、Flyway 和随机数据库清理结果；不能以 `BUILD SUCCESS` 代替实际统计。
11. 查询 7 组前缀的实际残留数据库。只按本轮记录的精确名称删除残留，不执行模糊删除或 prune。
12. 执行撤销草案、删除临时用户、停止代理，并按精确 ID 删除本轮容器和网络。
13. 比较创建前后的 Docker 资源集合，复核 Git HEAD、暂存区和原有资产。

## 12. 清理与验证方案

后续编排器应记录：

- 临时容器、网络、代理的精确 ID/PID。
- 主测试数据库名。
- 权限探针数据库名。
- 两个测试类实际创建的 7 个随机数据库名；若无法从测试日志安全获得，应由管理员在测试前后查询集合差异得到。
- `SHOW GRANTS` 的脱敏结果。
- `partial_revokes` 值。
- 测试前后容器、网络、volume 和镜像集合。

清理成功条件：

- 7 组前缀数据库和探针数据库均不存在。
- 临时测试用户不存在，或容器已经被确认删除且 tmpfs 数据终止。
- 临时代理退出。
- 临时容器和网络不存在。
- 既有 Docker 资源及 MySQL 镜像未变化。
- Git HEAD、暂存区和原有工作区资产未变化。

不允许使用 `docker system prune`、`docker network prune`、`docker volume prune`，也不允许通过通配 SQL 执行 `DROP DATABASE`。

## 13. 是否可进入受控权限修正阶段

可以进入，但结论为 `READY_WITH_LIMITATIONS`。

下一阶段可以在一次性 MySQL 8.4.13 容器中实测方案 A。授权 SQL有源码依据，撤销 SQL与授权范围对称；执行前仍必须验证账户 host、`partial_revokes`、GRANT 规范化结果和拒绝非匹配数据库的负向权限门。

如果任一前提无法证明，或后续环境不再是没有业务数据的一次性容器，应停止方案 A并改为方案 C的独立测试改造审查。本报告不授权执行 GRANT、REVOKE、建库、测试或 Docker 操作。

## 14. 2026-12-05 全项目复审关闭记录

方案 A 已在 5C-2D-2D 的全新 tmpfs MySQL 8.4.13 中受控执行：确认 `partial_revokes=OFF`、授权规范化、匹配前缀正向门、非匹配数据库负向门、167/167 测试及 7 组随机 schema 清理。后续全量回归继续使用同一“一次性空实例”边界并达到 205/205。

前缀通配不能限定 UUID 形状的风险仍然存在，因此该方案不得复制到共享或生产实例。限定在本报告设计的临时测试场景内，当前结论更新为 `PASS`；生产账号权限另见 LIM-016。
