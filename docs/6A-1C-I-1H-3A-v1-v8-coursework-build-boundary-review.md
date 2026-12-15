# 6A-1C-I-1H-3A V1–V8 课程构建边界冻结与 V9 隔离实施方案

- 审查日期：2026-12-13（Asia/Shanghai）
- 项目：`D:\Desktop\study\bs`
- 分支：`master`
- HEAD：`16907d8805ccc8121737cc4243f0047148e26fe7`
- 最终状态：`BUILD_BOUNDARY_REVIEW_COMPLETE_WITH_LIMITATIONS`
- V9 决策：`DEFER_V9`
- V9 执行状态：`BLOCKED`，本轮未解除

## 1. 执行摘要

当前源码没有形成 V1–V8 课程构建边界。`application.yml` 指向整个 `classpath:db/migration`，`pom.xml` 没有资源排除或构建 profile，V1–V9 又位于同一主资源目录。因此下一次 Maven 资源处理会把 V9 作为普通主资源处理；Spring Boot 普通启动、Compose `migrator` 以及重新启用 Flyway 的真实 MySQL 测试都可能看到它（`code/backend/src/main/resources/application.yml:20-29`；`code/backend/pom.xml:72-79`；`code/docker-compose.yml:38-56`）。

本轮找到了一套工作量受控的边界方案：

1. Maven 默认资源无条件排除精确文件 `V9__add_organization_management.sql`。
2. `application.yml` 固定 `spring.flyway.target: 8`，Compose `migrator` 再显式设置 `SPRING_FLYWAY_TARGET=8`。target 只作为第二道保护，不承担 classpath 隔离。
3. 仅在显式 `v9-extension` Maven profile 中把原位置的 V9 加回资源；该 profile 不进入课程默认 Dockerfile、普通测试 launcher 或 Compose。
4. 普通数据库 launcher 在启动 Maven 前校验 V1–V8 精确文件名和 SHA-256、拒绝未知 Migration、拒绝 `-P` 及 Flyway target/location 覆盖，并固定课程 target。
5. V9 文件保留原名和原位置；V9 专用执行路径继续 `BLOCKED`。未来恢复 V9 时必须显式启用扩展 profile，并继续经过独立授权。

这是一项「默认资源排除 + 固定 target」的组合方案，下文记为方案 D。它比只设置 `target=8` 更强：默认课程产物中没有 V9，target 配置遗漏也不会让当前默认产物执行 V9；同时 target=8 可以在开发工具意外直接使用源码资源时阻止 V9 执行。

本轮没有实施该方案。原因不是方案方向不明确，而是实施门禁尚未全部满足：无法在本轮获准运行 Maven 资源处理或检查新 JAR，不能用实际产物证明 profile 合并和默认 classpath；`application.yml` 已有用户修改，普通数据库 launcher 是未跟踪用户资产，修改前还需要一次明确的定向实施授权和逐文件差异确认。按任务第八节要求，本轮停止在审查与设计，不以静态推断冒充实现通过。

### 1.1 五个最终问题

| 问题 | 结论 |
|---|---|
| 是否找到可靠的 V1–V8 课程构建边界 | **设计上已找到**：方案 D；当前工作区尚未实施 |
| V9 能否从课程默认构建资源安全隔离 | **可以**，但必须完成配置修改、产物内容检查和隔离 MySQL 动态验收后才能判定已隔离 |
| 是否需要修改配置 | **需要**：`pom.xml`、`application.yml`、`docker-compose.yml` 和普通数据库 launcher；建议新增一个只读边界测试 |
| PS5.1/Pester 3.4 能否维护门禁 | **可以维护最小门禁**；现有普通 launcher 在本机 PS5.1 解析为 0 错误，相关 API 也存在；Pester 3.4 测试仍未执行 |
| 是否可以进入公共业务功能开发 | **设计工作可以开始，涉及数据库/集成测试/Compose 的实现验收暂不可开始**；应先用一个有限实施任务完成边界配置和验收，不再扩张 V9 安全框架 |

## 2. 证据类型与本轮边界

| 类型 | 含义 |
|---|---|
| `OBSERVED_FACT` | 本轮通过只读命令直接取得的 Git、文件、哈希、归档或本机 API 事实 |
| `CODE_FACT` | 当前配置、源码、测试或脚本直接表达的行为 |
| `HISTORICAL_FACT` | 既有报告记录的过去运行结果，不代表当前环境仍相同 |
| `INFERENCE` | 根据代码和工具约定推导、仍需实际构建或运行确认的结论 |
| `UNVERIFIED` | 本轮因授权边界没有验证的事项 |

本轮只读取文件、Git 元数据、现有 JAR 条目、本机 PowerShell/Pester 模块信息，并用 PowerShell AST parser 解析普通 launcher。没有连接数据库，没有启动或查询 Docker/WSL，没有运行 Maven、Flyway、Pester、JUnit、Compose、Preflight、Runner 或 Cleanup。

technical-writing 技能用于组织本报告：关键判断均回指文件或观察证据，无法由本轮静态检查确认的结论标为 `UNVERIFIED`。

## 3. Git 与工作区保护快照

### 3.1 基线

| 项目 | 本轮观察 | 类型 |
|---|---|---|
| branch | `master` | `OBSERVED_FACT` |
| HEAD | `16907d8805ccc8121737cc4243f0047148e26fe7` | `OBSERVED_FACT` |
| origin/master | `16907d8805ccc8121737cc4243f0047148e26fe7` | `OBSERVED_FACT` |
| ahead/behind | `0/0` | `OBSERVED_FACT` |
| 暂存区 | 0 项 | `OBSERVED_FACT` |
| 工作区状态条目 | 173：27 modified、2 deleted、144 untracked | `OBSERVED_FACT` |

V1–V7 为 tracked；V8、V9 为 untracked。`application.yml` 已有两组用户修改：未知 JSON 字段拒绝配置及 `admin-bootstrap.enabled=false`。普通 launcher `docs/work/6A-1C-db-gated-maven.ps1` 也是 untracked。上述状态解释了为何不能把这些文件当作可任意覆盖的干净基线。

### 3.2 关键文件修改前哈希

| 文件 | SHA-256 | 状态 |
|---|---|---|
| `code/backend/pom.xml` | `CB62156884089C02F441E45CF3F891609C2224F07A5FD2A000B1811CCDD8D0F7` | tracked、clean |
| `code/backend/src/main/resources/application.yml` | `800931E752791D80A5CDB93C0492B65C34D8CC1A3F50EA5338D5E897D15ACB87` | tracked、modified |
| `code/docker-compose.yml` | `C57DF26735F7F323EFC452A2B2A6B839BD6894EC0B3DC96D9BBD939B9E03B86D` | tracked、clean |
| `code/backend/Dockerfile` | `89987E084DFBF1BD4ADFAE6761E7D0178212D61BC2A6BCF713DAD6DE42DD4208` | tracked、clean |
| `docs/work/6A-1C-db-gated-maven.ps1` | `D8E5ACD6DC0545E911F6020C41E4B612C642C9D3084D5E68634980439F71052E` | untracked |

本轮只新增本报告，没有修改上述文件。

## 4. Flyway 执行链路

### 4.1 链路图

```text
src/main/resources/db/migration/V1..V9
                |
                | Maven 默认资源处理（当前没有 include/exclude）
                v
target/classes/db/migration + Spring Boot JAR
                |
                +--> java -jar / spring-boot:run
                |      application.yml -> Flyway enabled -> classpath:db/migration
                |
                +--> Docker image（Dockerfile clean package -DskipTests）
                |      |
                |      +--> Compose migrator
                |      |      Flyway enabled -> migrate -> application runner 退出
                |      |
                |      +--> Compose backend
                |             SPRING_FLYWAY_ENABLED=false -> 不迁移
                |
                +--> 真实 MySQL Spring 集成测试（14 个类）
                |      清空 test exclusion + spring.flyway.enabled=true
                |
                +--> 直接 Flyway Migration 测试（7 个类）
                       Flyway.configure().locations("classpath:db/migration")
```

### 4.2 入口逐项判断

| 入口 | 是否扫描 Migration | 是否可能执行 | 当前范围证据 |
|---|---|---|---|
| `java -jar` / IDE 启动 / `spring-boot:run` | 是 | 是，应用上下文启动时自动 migrate | `application.yml:20-29`；应用入口 `EnterpriseApprovalApplication.java:6-10` |
| `mvnw compile` | 处理资源，但不启动 Spring | 否；POM 没有 Flyway Maven plugin | `pom.xml:72-79` 只有 Spring Boot plugin |
| `mvnw test-compile` | 处理主/测试资源 | 命令自身不迁移 | 是否后续执行测试取决于 lifecycle |
| `mvnw package -DskipTests` | 处理并打包资源 | 不启动应用，不执行 Flyway | `Dockerfile:8-9`；仍会把当前资源复制进 JAR |
| `mvnw test`，未设置数据库变量 | 主资源进入 test classpath | 当前真实 MySQL 类按条件跳过，普通单元测试不迁移 | `src/test/resources/application.yml:1-5` 默认排除 DataSource/Flyway |
| 指定真实 MySQL Spring 测试 | 是 | 是 | 14 个类重新清空 exclusion 并设置 `spring.flyway.enabled=true`，示例 `AuthenticationIntegrationTests.java:34-64` |
| 直接 Migration 测试 | 是 | 是 | 7 个类调用 `Flyway.configure`；其中多个无 target 调用，例 `PublishedTemplateImmutabilityMigrationTests.java:23-27` |
| Docker build | Maven 打包时处理资源 | build 阶段不迁移 | `Dockerfile:1-18` |
| Compose `migrator` | 是 | 是 | `docker-compose.yml:38-56`；`APP_MIGRATION_ONLY=true` |
| Compose `backend` | JAR 内仍有资源 | 否，显式关闭 | `docker-compose.yml:58-75` |

`MigrationOnlyExit` 是应用启动后的 `ApplicationRunner`（`MigrationOnlyExit.java:12-25`）。Flyway 自动配置发生在应用 runner 之前，所以 `APP_MIGRATION_ONLY=true` 的含义是「迁移后退出」，不是「不迁移」。

### 4.3 当前入口不一致

1. 主应用和 Spring 集成测试使用 Spring 配置的同一 location。
2. 七个 Migration 测试绕过 Spring 配置，直接硬编码 `classpath:db/migration`。
3. V9 专用测试以 `V9_MIGRATION_EXECUTION_APPROVED=true` 为启用条件（`OrganizationManagementMigrationTests.java:20-31`），但普通业务集成测试没有 V9 文件级 allowlist。
4. 普通数据库 launcher 只禁止测试 selector 含 `migration`，没有控制 Spring 启动时会迁移到哪个版本（`6A-1C-db-gated-maven.ps1:146-158,213-216`）。因此「不选择 Migration 测试」不等于「不会执行 Migration」。
5. Compose migrator 和本地应用共享 JAR；只要 JAR 含 V9 且未固定 target，两者都会把 V9 纳入候选。

### 4.4 当前产物不能作为新边界证据

本轮只读检查发现：

- `target/classes/db/migration` 当前有 V1–V8，没有 V9。
- 现存 JAR 的时间为 2026-12-06，只含 V1–V7。
- 源目录 V9 的创建晚于该旧 JAR。

这些是陈旧构建输出。它们只能证明旧产物当时没有 V9，不能证明下一次构建仍然排除 V9。当前 POM 没有资源过滤，下一次资源处理的行为必须以源码和 POM 为准。

## 5. V1–V9 Migration 文件清单

当前九个文件命名均符合 `V<整数>__<description>.sql`，版本连续 1–9；没有重复版本、命名冲突或版本空洞。

| 版本 | 文件 | 当前 SHA-256 | Git | 默认 Maven 主资源 | 硬编码引用 |
|---|---|---|---|---|---|
| V1 | `V1__init_schema.sql` | `64AEABB2CE11ADCF953827A7C3AD4F7F04251D7CC3F6019065F9C623BDD92E93` | tracked | 是 | 通过 location 集合引用 |
| V2 | `V2__align_application_approval_status.sql` | `A816C16CF9DB9C9E09098E2A61E2034DBB4CA1EB6F1297E1587523EAC111A664` | tracked | 是 | 同上 |
| V3 | `V3__add_workflow_node_assignee_snapshots.sql` | `432F697724B60EF0F323BC7E7DBE9D06ECEC4D40E089DE3E431307AA19BE4BD7` | tracked | 是 | 同上 |
| V4 | `V4__complete_course_application_fields.sql` | `0B2573004227DD1DFB583AE74C66B6B1805EA8F4678DDCF49CD3CFB73C97F073` | tracked | 是 | 同上 |
| V5 | `V5__add_workflow_snapshots.sql` | `B48E02AE446DAD34AAAA4F945B03FE9A6D1C5DFD0E161D79CCC4D7E73BF0C76F` | tracked | 是 | 同上 |
| V6 | `V6__enforce_approval_log_relationships.sql` | `E55556556D05BB2984FB70616822AE4EC1B739ECB49F6381D62D92A6ECCE0791` | tracked | 是 | 同上 |
| V7 | `V7__protect_published_template_versions.sql` | `9C9370847960CA2A79D5D693B2880C808BF9565AF91EEB5CD1CCCFC447C08FF4` | tracked | 是 | 同上 |
| V8 | `V8__add_identity_administration.sql` | `A86B7FB5F9A2B3AF8D6624B0FD43B416C88CEACB211257093DB32CCE9D8CB2FD` | untracked | 是 | `IdentityAdministrationMigrationTests` 以 target 8 验证 |
| V9 | `V9__add_organization_management.sql` | `EC36E5F2F6C3EE9BB208BEDA9705EEB0DE9F3F4DFE995BA4477986F6DB057D7C` | untracked | **当前是** | `OrganizationManagementMigrationTests` 和 V9 gated launcher |

V1–V8 哈希与 `6A-1C-E-environment-recheck.md:266-273`、`6A-1C-I-0-migration-environment-acceptance.md:63-70` 的冻结值完全一致。V9 哈希与 `6A-1C-I-1G-v9-sha256-manifest.txt` 一致。上述对比是本轮文件哈希观察，不代表 Migration 已运行。

## 6. 现有数据库身份门禁

### 6.1 普通真实 MySQL launcher

`docs/work/6A-1C-db-gated-maven.ps1` 静态固定：

- WSL distribution：`Ubuntu`。
- container：`bs-6a1b-test-mysql-20261209a`，完整 ID `d1c1e980a1938ef364d20dfc71931b596a288acff0710812f2d82aecd5ac7b74`。
- image ID：`sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00`。
- network/volume：专用 6A-1B 资源。
- JDBC：`127.0.0.1:14327/bs_6a1b_test`。
- server UUID：`bf7c455a-f39c-11f1-af33-f63387d17525`。
- 版本：MySQL 8.4.13。
- 凭据：WSL 私有文件，仅向 Maven 子进程注入三个 `STAGE2A_TEST_DB_*` 变量。

代码会核对 container ID、运行/健康状态、restart count、image、network、mount、loopback 端口和 MySQL 身份，任一不符即抛错（`6A-1C-db-gated-maven.ps1:86-143`）。它还拒绝 3306、33060、13317 以及错误数据库（同文件 `74-83,185-201`）。这是 fail-closed 的目标身份门禁。

本轮没有执行 `-PreflightOnly`，所以上述 ID 和 UUID 是 `CODE_FACT`；I-1B 报告中的匹配结果是 `HISTORICAL_FACT`，不能写成本轮实时 PASS。

### 6.2 当前门禁缺口

| 缺口 | 证据 | 影响 |
|---|---|---|
| 没有 V1–V8 文件 allowlist/hash 校验 | launcher `1-230` 无 Migration 清单 | 数据库身份正确仍不能证明输入 Migration 正确 |
| 只按 test selector 名称排除 Migration 测试 | `146-158` | Spring 业务测试仍可在上下文启动时执行 Flyway |
| Maven 参数可携带 profile 或 Flyway 属性 | `149-158` 的允许字符集未禁止 `-P`/`-Dspring.flyway.*` | 可改变默认资源或 target |
| 子进程继承父环境 | `168-178` 仅移除三个 root 变量 | 父进程中的 `SPRING_FLYWAY_*`/`FLYWAY_*` 可能覆盖课程边界 |
| 没有执行记录 | launcher 只输出目标和 Maven 退出码 | 后续验收需要另存命令、输入哈希和结果 |

V9 专用 launcher 有更复杂的 manifest、输入冻结、专用 repository 和资源清理设计，但其 `-Execute` 在代码中主动抛错，V9 仍被阻断（`6A-1C-v9-gated-maven.ps1:474-480`）。课程边界不应复用或继续扩张该完整框架。

### 6.3 必须保留的安全语义

| 语义 | 课程边界处理 |
|---|---|
| 数据库目标身份 | 保留普通 launcher 的固定 URL/container/image/network/volume/UUID 检查 |
| 隔离数据库 | 真实 MySQL 测试只允许已核验隔离目标；Compose 验收使用专属临时环境 |
| Migration SHA-256 | launcher/只读检查器固定 V1–V8 精确 hash；V9 hash只用于证明未改动 |
| 允许清单 | 课程集合恰好 V1–V8；源目录允许额外存在唯一延期文件 V9；拒绝未知版本 |
| fail-closed | 配置、hash、文件集合、目标身份或 profile 任一不符即不启动 Maven/Flyway |
| 凭据隔离 | 保留私有文件读取和进程内临时注入；报告不记录秘密 |
| 专用 Maven repository | 普通 launcher 当前没有该要求；V9 独立执行设计中的 repository 保持不变，不移植到日常课程构建 |
| 执行记录 | 动态验收阶段记录命令、产物 hash、目标身份、测试统计和退出码，不建立新事件链平台 |
| Cleanup manifest | 只适用于后续获准创建的临时验收资源；普通持久测试库不由课程构建命令清理 |
| 未知数据库拒绝 | launcher 保持固定身份，不接受任意 JDBC 覆盖 |

## 7. A/B/C/D 方案比较

### 7.1 比较矩阵

| 维度 | A：独立课程 location | B：只设 Flyway target=8 | C：只用课程 build profile | D：默认排除 + target=8 + 显式 V9 profile |
|---|---|---|---|---|
| V9 是否进入课程 classpath | 可不进入，但需移动/复制文件 | **进入** | 可不进入，取决于 profile 是否启用 | **默认不进入** |
| 是否可能扫描 V9 | 否，前提是所有入口改 location | 是；是否解析/校验细节本轮未运行确认 | profile 遗漏或 IDE 路径可能扫描 | 默认产物否；源码直读由 target 作第二道保护 |
| 是否可能执行 V9 | location 一致时否 | target 在所有入口生效时否 | 错用 profile 时可能 | 默认资源和 target 双重阻止 |
| 空库行为 | V1–V8 | V1–V8，但 V9 仍在资源集合 | profile 正确时 V1–V8 | V1–V8 |
| V1–V8 升级行为 | 执行缺失的批准版本 | 同左 | 同左 | 同左 |
| Compose 一致性 | 需同步 location 和资源路径 | 必须额外给 migrator target | Docker build/profile容易漂移 | 默认 Docker build排除，migrator再固定 target |
| 测试一致性 | 需修改 7 个硬编码 location | Spring/直接 Flyway测试都要分别固定 target | 必须保证所有测试使用同一 profile | 默认 test classpath排除；V9测试显式 profile才恢复 |
| 默认配置安全性 | 中；路径复制或遗漏会漂移 | 低；任一入口忘设 target 即失守 | 中；activeByDefault profile 可被其他 profile 关闭 | 高；排除是默认 build 资源规则，target 是第二道保护 |
| V9 原文件保留 | 若复制则保留但重复；若移动违反本轮约束 | 保留 | 保留 | 保留原名原位置 |
| 回滚难度 | 高，涉及路径和多处引用 | 低 | 中 | 中；删除排除/profile/target 即恢复原资源行为，但恢复 V9 仍需授权 |
| 维护复杂度 | 高 | 低，但隔离不足 | 中 | 低到中 |

### 7.2 方案 A

独立 location 能提供最清晰的资源边界，但现状下必须移动 V1–V8、移动 V9，或复制一套 Migration。移动违反本轮「不移动 V9」约束；复制会形成两个 V1–V8 真源并带来 hash 漂移。七个直接 Flyway 测试还硬编码旧 location，需要逐一修改。该方案对课程项目的维护成本高于收益，不推荐。

### 7.3 方案 B

Flyway target 能限制迁移终点，但 V9 仍进入课程 classpath。Spring 配置、直接 Flyway 测试、Compose 环境变量和命令行覆盖都可能形成不同 target。target 对高于目标版本资源的发现/校验细节没有在本轮以 Flyway 11.20.3 实际运行确认，标记 `UNVERIFIED`。因此它适合作为第二道保护，不能单独承担隔离。

### 7.4 方案 C

只用 active-by-default profile 存在一个 Maven 行为风险：显式启用其他 profile 时，active-by-default profile 可能不再激活。若 Dockerfile、IDE、测试 launcher 或后续开发命令忘记 profile，边界会退化。profile 应只用于显式把 V9 加回，不应用于建立默认安全性。

### 7.5 方案 D（推荐）

默认 `<build><resources>` 无条件排除精确 V9 文件；显式 `v9-extension` profile 只把同一原文件加回。课程路径无需传 profile，所以遗漏参数不会退化为包含 V9。应用和 Compose 的 target=8 负责防御 IDE/环境差异。普通 launcher 再禁止 profile/target/location 覆盖并校验输入集合。

该方案不修改 V1–V9 SQL，不移动/复制 V9，不引入新依赖，也不要求继续实现 ECDSA、Merkle、Observer、Lease、Watchdog 或独立 Runner。

## 8. 推荐方案的精确实施设计

### 8.1 `code/backend/pom.xml`

1. 在默认 `<build>` 中显式声明 `src/main/resources`，精确排除 `db/migration/V9__add_organization_management.sql`。
2. 新增不自动激活的 `v9-extension` profile；该 profile 只追加上述 V9 文件作为资源。
3. 不增加 Flyway Maven plugin，不在 build lifecycle 中执行 migrate。
4. 不使用可由普通 `-D` 任意覆盖的 exclude 属性；默认排除应写成固定 XML。

预期结果：普通 `compile/test/package/Docker build` 的输出资源只有 V1–V8；只有显式 `-Pv9-extension` 才可能把 V9 加回。Maven profile 的资源合并和实际 JAR 条目仍需下一阶段运行验证。

### 8.2 `code/backend/src/main/resources/application.yml`

在现有 Flyway 块增加固定 `target: 8`。必须以最小补丁保留当前 JSON 与 admin bootstrap 用户修改。location 继续为 `classpath:db/migration`，因为默认产物已经通过 Maven 资源边界排除 V9。

该 target 不应写成带默认值的外部变量，例如 `${FLYWAY_TARGET:8}`；否则普通环境变量可以把课程应用提升到 V9。V9 专用测试使用直接 `Flyway.configure`，不依赖应用 target。

### 8.3 `code/docker-compose.yml`

在 `migrator.environment` 中显式增加 `SPRING_FLYWAY_TARGET: "8"`，使部署文件本身也能显示课程边界。backend 继续保留 `SPRING_FLYWAY_ENABLED=false`。Dockerfile 不传 `v9-extension`，无需修改。

### 8.4 `docs/work/6A-1C-db-gated-maven.ps1`

保持现有数据库身份检查，增加四项最小规则：

1. 启动 WSL/Maven 前，校验 Migration 目录恰好含冻结的 V1–V8 和唯一延期 V9；V1–V8 hash 必须匹配本报告第 5 节，V9 hash 必须匹配当前冻结值。
2. 静态确认 POM 默认排除、应用 target=8、Compose migrator target=8；任一缺失即失败。
3. Maven 参数拒绝 `-P*`、`--activate-profiles`、`-Dspring.flyway.*`、`-Dflyway.*`、资源目录/target/location 覆盖及 Migration 测试 selector。
4. 子进程显式固定 `SPRING_FLYWAY_TARGET=8`，并移除继承的 `SPRING_FLYWAY_*`/`FLYWAY_*` 后再设置允许项；不得接受调用者覆盖 JDBC 目标。

这不是新的通用执行平台。它只把「固定数据库身份」和「固定 V1–V8 输入」放在同一个普通课程测试入口。

### 8.5 对应静态测试

建议新增 `docs/work/6A-1C-coursework-build-boundary.Tests.ps1`，只测试纯函数或临时 fixture：

- V1–V8 正确集合和 hash 通过。
- 任一 hash 改变、缺文件、额外 V10、V9 改名或第二个 V9 都失败。
- POM 缺默认 exclude、profile 自动激活或 Dockerfile启用 V9 profile时失败。
- application/Compose 缺 target=8 时失败。
- `-Pv9-extension`、`-Dspring.flyway.target=9`、`-Dspring.flyway.locations=...` 均被拒绝。
- 不执行 WSL、Docker、数据库或 Maven；外部调用函数必须 mock，并断言拒绝发生在调用之前。

测试语法只使用 Pester 3.4 支持的 `Describe/Context/It`、`Mock/Assert-MockCalled` 和基础 `Should` 形式，不使用 `It -ForEach`、`Should -Because` 或 `Invoke-Pester -Output Detailed`。

## 9. PowerShell 5.1 / Pester 3.4 审查

### 9.1 本轮观察

| 项目 | 结果 | 类型 |
|---|---|---|
| Windows PowerShell | `5.1.26100.9711`，Desktop | `OBSERVED_FACT` |
| Pester | `3.4.0`，系统模块目录 | `OBSERVED_FACT` |
| 普通 launcher AST parser | 0 error | `OBSERVED_FACT` |
| `ProcessStartInfo.Environment` 属性 | 当前运行时存在 | `OBSERVED_FACT` |
| `ProcessStartInfo.EnvironmentVariables` 属性 | 当前运行时存在 | `OBSERVED_FACT` |

因此，2F 报告中对 `ProcessStartInfo.Environment` 的兼容性担忧在本机当前 PS5.1/.NET Framework 组合上没有表现为 API 缺失。仍需注意：本轮没有启动子进程，环境清理、Java/Maven 必需变量和秘密继承行为尚未验证。

### 9.2 最小兼容边界

课程 build boundary 不需要 hex、Merkle、ECDSA、Observer、Lease、Watchdog 或独立 Runner。V1–V8 hash 校验可直接使用 PS5.1 的 `Get-FileHash -Algorithm SHA256`；固定集合比较和 XML/文本检查也能使用现有 API。

Pester 3.4 已安装，但本轮按约束没有运行。建议测试不采用 Pester 5 参数化和输出 API。是否能稳定报告 discovered/passed/failed/skipped、mock 外部进程并以非零退出阻断下一步，仍为 `UNVERIFIED`。

## 10. 静态验证结果

| 检查 | 结果 | 说明 |
|---|---|---|
| Git branch/HEAD/origin | PASS | 三者匹配冻结基线，ahead/behind 0/0 |
| 暂存区 | PASS | 空 |
| 工作区保护 | PASS | 未清理、覆盖、暂存、提交或推送 |
| V1–V9 命名/连续性 | PASS | 1–9 连续，无重复或空洞 |
| V1–V8 hash | PASS | 与既有冻结值逐项一致 |
| V9 hash 保持 | PASS | 与 I-1G manifest 一致 |
| 当前默认 POM 资源边界 | FAIL | 没有 resources exclude/profile，V9 会作为普通主资源处理 |
| 当前 Spring target | FAIL | location 存在，未配置 target |
| 当前 Compose target | FAIL | migrator 未配置 target |
| 普通 launcher 数据库身份代码 | PASS（静态） | 固定身份并 fail-closed；没有执行实时 preflight |
| 普通 launcher Migration allowlist | FAIL | 当前不存在 |
| PS5.1 语法解析 | PASS | 普通 launcher parser 0 error |
| Pester 3.4 测试 | NOT EXECUTED | 未运行任何测试 |
| 默认 JAR V9 排除 | UNVERIFIED | 现存 JAR 陈旧；没有运行新 package |
| Flyway 11.20.3 空库/升级行为 | NOT EXECUTED | 未连接数据库、未运行 Flyway |

### 10.1 实施门禁七项复核

| 条件 | 判定 |
|---|---|
| 唯一明确方案 | 满足：方案 D |
| 证明不会触发 V9 | **未满足**：设计有双重保护，但尚无新 classpath/JAR/运行证据 |
| 不绕过数据库身份门禁 | 设计满足；实现尚未验证 |
| 不影响 V1–V8 SQL | 满足：方案只改资源/配置/launcher，不改 SQL |
| 无数据库/Docker/WSL即可验证静态正确性 | 部分满足；XML/YAML/PS 可静态检查，最终 Maven 资源合并仍需产物检查 |
| 修改范围仅限必要文件 | 满足 |
| 不覆盖用户未提交改动 | **尚需实施前确认**：`application.yml` modified，launcher untracked |

至少第二、第五和第七项尚未完全满足，因此本轮不允许有限实施。

## 11. 未验证事项与阻断条件

### 11.1 `UNVERIFIED`

- 新 POM 默认 build 后 JAR 是否恰好含 V1–V8、完全不含 V9。
- `v9-extension` profile 是否只增加一次 V9、不会重复资源。
- IDE 导入 Maven resource exclude 后是否与命令行构建一致。
- Flyway 11.20.3 在 target=8 且 classpath仍有 V9时对 V9 的扫描/校验细节。
- 空库执行 V1–V8、V7→V8/V8既有库 no-op 和 Compose migrator 行为。
- 普通 launcher 变更后的子进程环境、Maven退出码和凭据隔离。
- Pester 3.4 测试发现、mock、统计和失败退出行为。
- 当前 Docker/MySQL/WSL/container/server UUID 状态；本轮完全未观察。

### 11.2 下一阶段必须停止的情况

- V1–V8 或 V9 hash 与本报告不一致。
- 默认产物包含 V9，或缺少任一 V1–V8。
- 未启用 `v9-extension` 时 V9 可从 classloader 读取。
- 普通 launcher 接受 profile/Flyway override，或身份检查发生在 Maven 启动之后。
- 空库/升级测试的当前版本不是 8，或出现 V9 history。
- 测试目标不是已授权隔离数据库，container/server UUID 不匹配。
- 修改需要覆盖 `application.yml` 现有 JSON/admin-bootstrap 改动或替换未跟踪 launcher。
- 需要执行 Flyway repair、修改历史 Migration、移动/删除 V9 或放宽 fail-closed 才能继续。

## 12. 下一阶段实施与验证授权边界

建议下一次只授权一个「课程边界最小实施」任务，不再新增 V9 审计子系统。

### 12.1 允许的实施文件

1. 修改 `code/backend/pom.xml`。
2. 对 `code/backend/src/main/resources/application.yml` 做保留现有改动的最小 target 补丁。
3. 修改 `code/docker-compose.yml` 的 migrator target。
4. 定向修改 `docs/work/6A-1C-db-gated-maven.ps1`。
5. 新增 `docs/work/6A-1C-coursework-build-boundary.Tests.ps1`。
6. 新增一份实施/验收报告；不修改 V1–V9 SQL。

### 12.2 第一层：无外部服务验证

获得明确授权后，可依次执行：

1. PowerShell parser 检查和 Pester 3.4 纯本地测试。
2. `mvnw.cmd -o -DskipTests package` 或等价离线构建；风险是使用本地 Maven cache并写 `target`，不会启动 Spring/Flyway。执行前仍需确认离线依赖完整，并由用户单独授权。
3. 只读检查 JAR：V1–V8 恰好各一份，V9 为零份；检查 V1–V8 JAR entry hash。
4. 显式 profile 构建放在独立临时输出目录，只验证 V9 恰好一份；V9 profile 不运行应用、测试或 Flyway。

### 12.3 第二层：需要数据库生命周期授权的验证

在第一层通过后，另行授权：

1. 普通 launcher `-PreflightOnly`，重新确认固定 container/server UUID。
2. 隔离 MySQL 上执行 V1–V8 空库及 V7→V8/V8 no-op 测试，检查 `flyway_schema_history` 最大版本严格为 8。
3. 运行获准的课程业务回归测试；不得选择 V9测试，不得设置 V9 profile/环境变量。
4. 独立临时 Compose 验收，检查 migrator成功、backend不迁移、schema history无 V9。
5. 按精确 manifest 清理本轮临时资源。

这些命令本轮均未执行。动态验收通过前，不得把 `BUILD_BOUNDARY_REVIEW_COMPLETE_WITH_LIMITATIONS` 提升为实现 PASS。

## 13. 课程业务恢复路径

边界最小实施通过后，不再继续扩张 V9 工具链。业务开发按 2G 已冻结的课程缺口推进：公共草稿、撤回和竞争控制、已办、复制重提、附件、采购补齐、差旅、报销、模板管理、通知、最小组织管理、筛选统计及最终 Docker/E2E 验收。

其中纯 Java/Vue、且不需要启动数据库或 Compose 的设计和局部实现可以先行；任何需要真实 MySQL、Flyway 或 Compose 的验收必须等待 V1–V8 边界实际通过。

## 14. 精确变更文件与资产保护结果

### 14.1 本轮实际变更

- 新增：`docs/6A-1C-I-1H-3A-v1-v8-coursework-build-boundary-review.md`

没有修改：

- Java、Vue、TypeScript、测试或配置。
- `pom.xml`、Dockerfile、Compose 或 launcher。
- V1–V9 SQL。
- 既有报告、manifest、脚本或用户未跟踪资产。

### 14.2 未执行操作

- 未运行 Maven、Flyway、JUnit、Pester、npm、Playwright 或 E2E。
- 未连接 MySQL，未执行 SQL 或 Migration。
- 未启动、停止或查询 Docker、WSL、MySQL 或容器。
- 未运行 Preflight、Runner、Cleanup 或 Compose。
- 未安装软件、下载依赖或修改 PATH/注册表/系统配置。
- 未执行 Git add、commit、push、reset、checkout、restore、clean、stash 或分支操作。

## 15. 最终结论

方案 D 已把课程默认资源、Flyway 执行上限、Compose入口和普通数据库门禁放到同一边界中，能够保留 V9 原文件和以后恢复的可能性，同时不把完整 V9 安全执行系统带回课程关键路径。

当前工作区仍没有实施该边界。下一阶段应完成五个有限文件变更，并按「纯本地测试与产物检查 -> 隔离 MySQL -> 临时 Compose」顺序验收。第一层没有通过时不得接触数据库；数据库身份或 Migration 集合不匹配时必须 fail-closed。

最终状态：`BUILD_BOUNDARY_REVIEW_COMPLETE_WITH_LIMITATIONS`

