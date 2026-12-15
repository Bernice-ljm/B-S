# 6A-1C-I-1H-3B V1–V8 课程构建边界最小实施报告

- 实施日期：2026-12-13（Asia/Shanghai）
- 项目：`D:\Desktop\study\bs`
- 分支：`master`
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`
- 最终状态：`BUILD_BOUNDARY_IMPLEMENTED_WITH_LIMITATIONS`
- V9 决策：`DEFER_V9`
- V9 执行状态：`BLOCKED`

## 1. 实施摘要

本阶段已经把 3A 方案落实到 Maven 默认资源、Spring Boot、测试配置、Compose migrator、直接创建 Flyway 的课程 Migration 测试和普通数据库 launcher：

1. Maven 默认资源精确排除 `V9__add_organization_management.sql`。
2. 不自动激活的 `v9-extension` profile 在 `process-resources` 阶段只恢复该 V9 文件。
3. 主应用、测试资源和 Compose migrator 均固定 `classpath:db/migration` 与 target 8。
4. 应用增加迁移前运行时校验。target、location 被外部配置覆盖，或 V9 实际进入课程 runtime classpath 时，在 `flyway.migrate()` 之前失败。
5. 六个课程范围直接 Flyway 测试的默认终点固定为 V8；V9 专用测试保持独立环境变量门控，没有并入课程测试。
6. 普通 launcher 增加 V1–V8 精确 SHA-256 allowlist、延期 V9 原文件校验、POM/YAML/Compose/Java guard 静态检查、危险 Maven 参数拒绝及子进程环境重建。
7. 新增 PowerShell 5.1 / Pester 3.4 测试，最终发现并通过 20/20。

本轮没有运行 Maven。系统没有 `mvn`，Maven Wrapper 3.9.11 分发也不在本机；调用 Wrapper可能下载分发包，违反「不下载工具或依赖」约束。因此最终 JAR/`target/classes` 的真实 V1–V8 资源集合和 `v9-extension` 的 Maven 合并结果仍未由 Maven 产物证明。状态不能判为 `BUILD_BOUNDARY_IMPLEMENTED_STATICALLY_VERIFIED`。

## 2. 证据类型与执行边界

| 类型 | 含义 |
|---|---|
| `OBSERVED_FACT` | 本轮只读/本地静态命令直接得到的事实 |
| `CODE_FACT` | 当前配置、源码或脚本明确表达的行为 |
| `TEST_FACT` | 本轮实际运行的无外部服务测试结果 |
| `UNVERIFIED` | 因禁止外部操作或本机工具缺失而未验证 |

本轮使用 technical-writing 技能编写本报告。技能要求影响了证据表达：配置事实、运行结果和未验证事项分开记录，没有把 Pester、`javac -proc:only` 或静态文件检查表述成 Maven、Flyway 或数据库验收。

## 3. 实施前 Git 与工作区状态

### 3.1 基线

| 项目 | 实施前结果 | 类型 |
|---|---|---|
| branch | `master` | `OBSERVED_FACT` |
| HEAD | `16907d8805ccc8121737cc4243f0047148e26fe7` | `OBSERVED_FACT` |
| origin/master | 同 HEAD | `OBSERVED_FACT` |
| ahead/behind | `0/0` | `OBSERVED_FACT` |
| 暂存区 | 空 | `OBSERVED_FACT` |
| 3A 完成时工作区 | 173 项：27 modified、2 deleted、144 untracked | `OBSERVED_FACT`（紧接本阶段的保护快照） |

实施前逐一检查了目标文件：

- `application.yml` 已含用户的未知 JSON 字段拒绝及 `admin-bootstrap.enabled=false` 修改；本轮仅在现有 Flyway 块增加 target，两个已有修改完整保留。
- 普通 launcher、V8、V9、身份管理 Migration 测试和 V9 Migration 测试均为未跟踪用户资产；本轮没有用 HEAD 覆盖它们。
- `pom.xml`、测试 `application.yml`、Compose 和五个既有课程 Migration 测试在实施前无工作区差异。
- V1–V9 SQL 文件内容未修改、未移动、未改名、未删除。

## 4. 3A 方案落实情况

| 3A 决策 | 本轮实现 | 证据 |
|---|---|---|
| Maven 默认排除 V9 | 已实现精确文件排除 | `code/backend/pom.xml:72-80` |
| 显式 profile 恢复 V9 | 已实现不带 activation 的 `v9-extension` | `pom.xml:88-119` |
| 应用 target=8 | 已实现 | `application.yml:20-29` |
| Compose target=8 | 已实现 location 与 target 字面量 | `docker-compose.yml:38-58` |
| 测试使用 V1–V8 | 测试配置和六个直接 Flyway入口已固定 | 第 7 节 |
| launcher allowlist | 已实现 V1–V8 文件名/版本/hash和未知文件拒绝 | `6A-1C-db-gated-maven.ps1:32-108` |
| 拒绝边界覆盖 | 已实现参数和子进程环境控制 | 同脚本 `310-376` |

## 5. Maven 资源隔离修改

### 5.1 默认资源

`pom.xml` 现在显式声明 `src/main/resources`，仅排除：

`db/migration/V9__add_organization_management.sql`

没有使用 `V9*`、`V*.sql` 或目录级通配规则。V1–V8 的名称、内容、顺序和源目录保持不变。

### 5.2 `v9-extension`

profile 具有以下静态属性：

- id 为 `v9-extension`。
- 不含 `<activation>`，默认不会激活。
- 在 `process-resources` 绑定 `maven-resources-plugin:copy-resources`。
- 输出到 `${project.build.outputDirectory}`。
- 资源 include 恰好为延期 V9 文件。
- V9 仍使用原路径和原文件，不存在第二份 SQL 真源。

Pester 会检查默认 exclude、profile 唯一性、无 activation、execution phase/goal/output、source directory 和精确 include。实际 Maven model 合并和最终输出目录没有执行验证，标记 `UNVERIFIED`。

## 6. 应用与 Compose Flyway 配置

### 6.1 主应用与测试资源

主配置和测试同名资源均包含：

```yaml
flyway:
  locations: classpath:db/migration
  target: "8"
```

测试资源需要单独配置，因为 `src/test/resources/application.yml` 位于测试 classpath；只修改主配置不能充分证明真实 MySQL Spring 测试获得 target 8。

### 6.2 运行时防覆盖

新增 `CourseworkFlywayBoundaryConfiguration`，提供 `FlywayMigrationStrategy`。调用 `migrate()` 前依次检查：

1. 实际 Flyway target 等于 `MigrationVersion.fromVersion("8")`。
2. 实际 location 恰好只有 `classpath:db/migration`。
3. classloader 无法找到延期 V9 资源。

因此命令行参数、系统属性、外部配置文件、环境变量或 profile-specific 配置即使取得更高 Spring 配置优先级，也只能改变绑定结果；改变后的 target/location 会被策略在 Migration 之前拒绝。若 V9 因 IDE 或资源合并差异进入 classpath，也在 Migration 之前拒绝。

Compose backend 原有 `SPRING_FLYWAY_ENABLED=false` 保持不变；它仍依赖 migrator完成迁移。Compose migrator 新增固定 location 和 target，没有改动数据库凭据、volume、network、依赖或 secret 机制。

## 7. 测试资源及动态 Flyway 修改

### 7.1 课程范围直接 Flyway 测试

| 文件 | 修改 |
|---|---|
| `IdentityAdministrationMigrationTests.java` | helper 的 null target 改为 V8 |
| `ApprovalLogRelationshipMigrationTests.java` | helper 的 null target 改为 V8 |
| `WorkflowSnapshotPersistenceMigrationTests.java` | helper 的 null target 改为 V8 |
| `CourseApplicationFieldsMigrationTests.java` | helper 的 null target 改为 V8 |
| `WorkflowAssigneeSnapshotMigrationTests.java` | helper 的 null target 改为 V8 |
| `PublishedTemplateImmutabilityMigrationTests.java` | inline Flyway 增加 `.target("8")` |

较低版本的显式 target（例如 V3、V4、V5、V7）保留，用于测试历史升级边界；只有原先表示「latest」的 null 路径改为课程 latest V8。

### 7.2 V9 扩展测试

`OrganizationManagementMigrationTests` 没有被改写为 V8。它仍要求 `V9_MIGRATION_EXECUTION_APPROVED=true` 和独立 V9 数据库身份变量，属于延期扩展路径。默认 Maven 资源不再含 V9；未来如恢复该测试，还必须显式启用 `v9-extension` 并重新取得 V9 执行授权。本轮没有修改或运行 V9 launcher。

### 7.3 Spring 真实 MySQL 测试

14 个 Spring 集成测试会清除测试配置中的自动配置 exclusion并重新启用 Flyway。它们现在共同读取测试 `application.yml` 的 target/location，并受应用 `FlywayMigrationStrategy` 的运行时检查保护。没有删除、Mock 化或跳过任何真实 MySQL 测试。

## 8. Launcher allowlist 与 fail-closed

### 8.1 输入清单

普通 launcher 现在定义：

- 课程 allowlist：V1–V8 精确文件名及 SHA-256。
- 延期文件：V9 精确名称和冻结 SHA-256，单独记录，不属于课程 allowlist。
- 源目录只允许「V1–V8 + 唯一延期 V9」；缺失、额外文件、非法命名、重复版本或 hash 漂移均拒绝。
- 课程产物检查函数只允许 V1–V8；V9 或任何其他 SQL 均拒绝。

launcher 在调用 `Get-LiveObservation` 之前执行上述文件、POM、主/测试 YAML、Compose 及 Java guard检查。边界失败时不会启动 WSL、读取凭据或调用 Maven。

### 8.2 参数覆盖拒绝

普通 launcher 现在只接受两个 Maven 参数：

- 一个不含通配符、名称不含 `Migration` 的 `-Dtest=<具体测试类>`。
- `test` goal。

以下输入被拒绝：Maven profile、Flyway 参数、Spring config覆盖、资源/输出目录、classpath/loader path、数据库/V9环境参数、Migration测试 selector、通配 selector及其他 lifecycle。

### 8.3 子进程环境

启动 Maven 子进程前，launcher 移除继承的：

- `SPRING_FLYWAY_*`、`FLYWAY_*`、`SPRING_CONFIG_*`、`V9_*`。
- `MAVEN_ARGS`、`MAVEN_OPTS`、`JAVA_TOOL_OPTIONS`、`JDK_JAVA_OPTIONS`、`_JAVA_OPTIONS`。
- 通用 `DB_*`、原有 `STAGE2A_TEST_DB_*` 和 root 密码变量。

随后重新注入固定数据库身份、`SPRING_FLYWAY_LOCATIONS=classpath:db/migration` 和 `SPRING_FLYWAY_TARGET=8`。PATH 等普通进程运行变量保留。数据库 container、image、network、volume、port、schema、account、hostname及 Server UUID 的原有检查没有删除或放宽。

## 9. PowerShell 5.1 / Pester 3.4 兼容性

| 检查 | 结果 |
|---|---|
| Windows PowerShell | 5.1 Desktop |
| Pester | 3.4.0 |
| launcher parser | 0 error |
| 测试脚本 parser | 0 error |
| Pester 5 特性 | 未使用 |
| PS7 专属 API/语法 | 未引入 |
| `Convert.FromHexString` | 未使用 |

首轮 Pester发现 14、通过 13、失败 1。失败原因是 StrictMode 下直接读取不存在的 XML `activation` 属性。实现改用 XPath `SelectSingleNode` 检查，保持「存在 activation 即拒绝」语义。后续扩充配置和环境负向用例后，最终结果为 20/20。

## 10. 修改前后配置差异

| 文件/入口 | 修改前 | 修改后 |
|---|---|---|
| Maven 默认资源 | 整个 `src/main/resources`，包含 V9 | 精确排除 V9 |
| Maven V9 恢复 | 无独立入口 | 仅显式 `v9-extension` profile |
| 主应用 target | 未设置 | 固定 8，运行时复核 |
| 测试 target | 测试资源未设置；直接实例 null=latest | 测试资源固定 8；课程实例 null=8 |
| Compose migrator | 使用整个 classpath，无 target | location固定，target=8 |
| 普通 launcher Migration输入 | 无 allowlist | V1–V8 hash allowlist + V9冻结校验 + 未知文件拒绝 |
| launcher Maven 参数 | 允许较宽的参数集合 | 只允许具体 selector + `test` |
| launcher 子进程环境 | 继承父环境，只移除三个 root变量 | 移除边界覆盖，重新注入固定 target/location/DB身份 |

## 11. Migration SHA-256

### 11.1 V1–V8

| 文件 | SHA-256 | 结果 |
|---|---|---|
| V1 | `64AEABB2CE11ADCF953827A7C3AD4F7F04251D7CC3F6019065F9C623BDD92E93` | 匹配冻结值 |
| V2 | `A816C16CF9DB9C9E09098E2A61E2034DBB4CA1EB6F1297E1587523EAC111A664` | 匹配 |
| V3 | `432F697724B60EF0F323BC7E7DBE9D06ECEC4D40E089DE3E431307AA19BE4BD7` | 匹配 |
| V4 | `0B2573004227DD1DFB583AE74C66B6B1805EA8F4678DDCF49CD3CFB73C97F073` | 匹配 |
| V5 | `B48E02AE446DAD34AAAA4F945B03FE9A6D1C5DFD0E161D79CCC4D7E73BF0C76F` | 匹配 |
| V6 | `E55556556D05BB2984FB70616822AE4EC1B739ECB49F6381D62D92A6ECCE0791` | 匹配 |
| V7 | `9C9370847960CA2A79D5D693B2880C808BF9565AF91EEB5CD1CCCFC447C08FF4` | 匹配 |
| V8 | `A86B7FB5F9A2B3AF8D6624B0FD43B416C88CEACB211257093DB32CCE9D8CB2FD` | 匹配 |

### 11.2 V9

`EC36E5F2F6C3EE9BB208BEDA9705EEB0DE9F3F4DFE995BA4477986F6DB057D7C`

与 I-1G 冻结 manifest 及 3A 观察值一致。V9 原文件未修改。

## 12. 正向与负向验证结果

### 12.1 Pester 3.4

最终统计：

| Discovered | Executed | Passed | Failed | Errors | Skipped/Pending |
|---:|---:|---:|---:|---:|---:|
| 20 | 20 | 20 | 0 | 0 | 0 |

覆盖：

- 当前 POM/YAML/Compose/Java guard/source inventory 正向检查。
- 模拟课程产物恰好 V1–V8。
- 产物出现 V9。
- 未知 Migration、缺失 V8、V1–V8 hash 漂移、V9 hash 漂移、重复版本。
- POM 不再精确排除 V9、应用 target=9、Compose target=9。
- 静态边界检查发生在数据库实时观察之前。
- 非法 Maven profile、target、location、V9测试 selector、通配 selector和错误 lifecycle。
- 子进程危险环境变量移除及固定值重新注入。

测试只操作 Pester `TestDrive` 临时 fixture，没有调用 WSL、Docker、数据库、Maven、Flyway、Preflight、Runner 或 Cleanup。

### 12.2 Java 静态类型检查

使用本机 `javac -proc:only` 和本地已存在的 Flyway/Spring/JUnit/AssertJ JAR检查新增主类与测试类：

| 对象 | Exit code | 生成 `.class` |
|---|---:|---:|
| `CourseworkFlywayBoundaryConfiguration.java` | 0 | 0 |
| `CourseworkFlywayBoundaryConfigurationTests.java` | 0 | 0 |

该检查不运行注解处理器、Spring、Flyway或测试，不连接外部服务。它证明新增文件在给定本地 API 下通过语法/类型分析，不等价于完整 Maven compile/test。

### 12.3 未完成的 Maven 验证

- 系统 Maven：不存在。
- Maven Wrapper配置存在，但 3.9.11 本地分发不存在。
- 未调用 Wrapper，避免网络下载。
- 未运行 `process-resources`、`compile`、`test`、`package` 或 `verify`。
- 最终 Maven默认资源目录和显式 profile资源目录：`UNVERIFIED`。

## 13. 未执行的数据库、Docker与WSL验证

以下均为 `NOT_EXECUTED`：

- 普通 launcher `-PreflightOnly`。
- MySQL连接、SQL及 Flyway migrate/validate/repair/clean。
- V1–V8 空库、V7→V8、V8 no-op及真实 MySQL业务回归。
- Docker/WSL状态查询、启动、停止、重启或清理。
- Compose config/up/down、Docker build。
- Playwright E2E。
- V9 profile执行、V9 Migration或 V9安全框架。

没有把历史数据库 PASS 写成本轮 PASS。

## 14. 当前限制

1. Maven最终资源集合尚未由 Maven实际生成；profile合并语义目前由 POM结构、Pester静态检查和运行时 classpath guard共同约束。
2. 完整项目没有执行 Maven compile/test；只有新增 Java文件经过 `javac -proc:only`。
3. Spring运行时 guard没有启动应用验证，真实配置绑定与 Flyway initializer顺序仍需后续无生产风险环境验收。
4. 普通数据库身份门禁代码保留且静态顺序正确，但本轮没有实时观察 container/server UUID。
5. V9 gated launcher仍按旧命令构造，没有增加 `-Pv9-extension`；它的 `-Execute` 继续主动阻断。未来恢复 V9时必须单独更新输入 manifest/hash并取得授权，不能复用课程 launcher。
6. 工作区仍含大量历史修改和未跟踪文件。本轮没有清理，也没有把它们纳入本阶段成果。

## 15. 精确修改文件清单

### 15.1 配置与运行时保护

1. `code/backend/pom.xml`
2. `code/backend/src/main/resources/application.yml`
3. `code/backend/src/test/resources/application.yml`
4. `code/docker-compose.yml`
5. `code/backend/src/main/java/edu/zju/approval/config/CourseworkFlywayBoundaryConfiguration.java`（新增）

### 15.2 Java测试

6. `code/backend/src/test/java/edu/zju/approval/config/CourseworkFlywayBoundaryConfigurationTests.java`（新增）
7. `code/backend/src/test/java/edu/zju/approval/migration/IdentityAdministrationMigrationTests.java`
8. `code/backend/src/test/java/edu/zju/approval/migration/ApprovalLogRelationshipMigrationTests.java`
9. `code/backend/src/test/java/edu/zju/approval/migration/WorkflowSnapshotPersistenceMigrationTests.java`
10. `code/backend/src/test/java/edu/zju/approval/migration/CourseApplicationFieldsMigrationTests.java`
11. `code/backend/src/test/java/edu/zju/approval/migration/WorkflowAssigneeSnapshotMigrationTests.java`
12. `code/backend/src/test/java/edu/zju/approval/migration/PublishedTemplateImmutabilityMigrationTests.java`

### 15.3 Launcher、静态测试与报告

13. `docs/work/6A-1C-db-gated-maven.ps1`
14. `docs/work/6A-1C-coursework-build-boundary.Tests.ps1`（新增）
15. `docs/6A-1C-I-1H-3B-v1-v8-coursework-build-boundary-implementation.md`（新增）

未修改 `OrganizationManagementMigrationTests.java`、V9 gated launcher、Dockerfile、其他 application/Compose 文件或任何 V1–V9 SQL。

## 16. Git与资产保护结果

完成后：

- branch、HEAD、origin/master仍匹配冻结基线；ahead/behind仍为 `0/0`。
- 暂存区为空。
- 没有执行 Git add、commit、push、reset、checkout、restore、clean、stash或分支操作。
- 没有覆盖 `application.yml` 原有用户修改。
- 没有修改、移动、改名或删除 V1–V9。
- 没有清理历史 modified/deleted/untracked资产。
- 没有安装或下载 PowerShell、Pester、Maven、插件或其他依赖。

最终工作区仍是脏工作区。本阶段只对第 15 节列出的文件负责。

## 17. 最终判定与下一步

代码和配置层面的 V1–V8 默认边界已经实施；PowerShell/Pester静态门禁、负向覆盖和新增 Java类型分析均通过。Maven产物、Spring启动、Flyway和真实数据库行为尚未执行，因此最终状态为：

`BUILD_BOUNDARY_IMPLEMENTED_WITH_LIMITATIONS`

后续不再扩张 V9安全执行框架。下一次取得适当的离线 Maven/Wrapper条件后，只需完成一次有限资源产物检查和隔离数据库验收；课程业务工作应回到公共草稿保存/读取/编辑/删除、撤回与审批竞争、已办、复制重提和附件链路。V9继续 `BLOCKED`。
