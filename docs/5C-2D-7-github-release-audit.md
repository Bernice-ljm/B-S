# 5C-2D-7 GitHub 提交前审计报告

## 1. 审计结论

审计日期：2026-12-05。

当前 114 项 Git 状态可以分为项目交付成果和明确排除资产，没有剩余 `NEEDS_REVIEW` 项。计划提交 264 个文件：应用源码、测试、V3-V7、部署配置、阶段报告、4 个可复现验收脚本及本报告。PDF、ZIP、课程原始文档、报告生成图片、本地技能仓库、运行日志和临时截图不进入提交。

提交前状态：`READY_TO_COMMIT`。该状态不改变 5C-2D-6 的生产结论；LIM-006、014、016、021 仍为 `OPEN`，LIM-020 只有在远程推送和核验完成后才能关闭 Git 可恢复性部分。

## 2. Git 基准

| 项目 | 结果 |
| --- | --- |
| 仓库 | `https://github.com/Bernice-ljm/B-S.git` |
| 分支 | `master` |
| HEAD | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| origin/master | `dec30d5448a19316efe840691c8e5cd2182d9716` |
| `HEAD...origin/master` | `0 0`，无领先、落后或分叉 |
| 初始暂存区 | 空 |
| 初始工作区 | 114 项：Modified 25、Deleted 1、Untracked 88 |

本阶段执行过 `git fetch origin master`，只更新远端跟踪引用。没有 reset、clean、checkout、stash、分支切换或历史改写。

## 3. 114 项状态分类

下表定义分类代码。后续清单逐项覆盖开始审计时的 114 条 porcelain 状态；目录状态同时检查了目录内实际文件，未跟踪目录共展开为 4,276 个文件。

| 代码 | Git 状态 | 类型 / 模块 | 产生原因 | 提交 | 判断依据 |
| --- | --- | --- | --- | --- | --- |
| P1 | M | 已跟踪源码、测试、配置 | 5C-2D-2B 至 6 实现和整改 | YES | diff 与阶段报告、最终测试对应 |
| P2 | ?? | 新源码、测试、迁移、部署文件 | 5C-2D-2B 至 6 实现 | YES | 位于 `code/`，共展开为 219 个项目文件 |
| P3 | ?? | 阶段审查和验收文档 | 各阶段形成的可追溯记录 | YES | 内容对应代码、测试与限制台账 |
| P4 | ?? | 验收编排脚本 | 真实 MySQL、binlog、Compose、恢复演练 | PARTIAL | 仅提交 4 个项目脚本；日志、截图和通用拉取工具排除 |
| X1 | M/D/?? | 用户课程文档、PDF、ZIP | 本次 Git 交付范围外或归属不应混合 | NO | 保留工作区，不提交修改或删除 |
| X2 | ?? | 文档生成脚本和生成图片 | 报告排版资产，不是运行系统所需 | NO | 大量派生图片/PDF，可由用户单独管理 |
| X3 | ?? | 本地技能和工具仓库 | 与企业审批系统源码无关 | NO | `.agents`、GSAP/taste skill、lock 文件 |

### 3.1 P1：24 项已跟踪项目修改

```text
M .gitignore
M code/.env.example
M code/backend/pom.xml
M code/backend/src/main/java/edu/zju/approval/application/domain/Application.java
M code/backend/src/main/java/edu/zju/approval/authorization/WorkflowAccessSnapshot.java
M code/backend/src/main/java/edu/zju/approval/config/SecurityConfig.java
M code/backend/src/main/java/edu/zju/approval/organization/DepartmentMapper.java
M code/backend/src/main/java/edu/zju/approval/web/GlobalExceptionHandler.java
M code/backend/src/main/java/edu/zju/approval/workflow/runtime/WorkflowInstance.java
M code/backend/src/main/java/edu/zju/approval/workflow/runtime/WorkflowNode.java
M code/backend/src/main/java/edu/zju/approval/workflow/runtime/WorkflowTask.java
M code/backend/src/main/resources/mapper/organization/DepartmentMapper.xml
M code/backend/src/test/java/edu/zju/approval/authorization/AuthorizationServiceTests.java
M code/backend/src/test/java/edu/zju/approval/authorization/ResourceAuthorizationIntegrationTests.java
M code/backend/src/test/java/edu/zju/approval/user/UserQueryIntegrationTests.java
M code/backend/src/test/java/edu/zju/approval/workflow/runtime/WorkflowInstanceTests.java
M code/docker-compose.yml
M code/frontend/package-lock.json
M code/frontend/package.json
M code/frontend/src/api/http.ts
M code/frontend/src/layouts/AppLayout.vue
M code/frontend/src/main.ts
M code/frontend/src/router/index.ts
M code/frontend/src/styles/base.css
```

### 3.2 P2：47 项未跟踪项目状态

这些目录状态展开为 219 个文件，逐个文件均为 `.java`、`.xml`、`.sql`、`.ts`、`.vue`、`.yml`、Docker/Nginx 配置或 shell 初始化脚本。

```text
?? code/backend/src/main/java/edu/zju/approval/application/draft/
?? code/backend/src/main/java/edu/zju/approval/application/web/
?? code/backend/src/main/java/edu/zju/approval/config/AcceptanceDataSeeder.java
?? code/backend/src/main/java/edu/zju/approval/config/MigrationOnlyExit.java
?? code/backend/src/main/java/edu/zju/approval/workflow/action/
?? code/backend/src/main/java/edu/zju/approval/workflow/approver/
?? code/backend/src/main/java/edu/zju/approval/workflow/definition/
?? code/backend/src/main/java/edu/zju/approval/workflow/runtime/ApprovalMode.java
?? code/backend/src/main/java/edu/zju/approval/workflow/runtime/WorkflowNodeDecision.java
?? code/backend/src/main/java/edu/zju/approval/workflow/runtime/WorkflowNodeOutcomeAggregator.java
?? code/backend/src/main/java/edu/zju/approval/workflow/snapshot/
?? code/backend/src/main/java/edu/zju/approval/workflow/submission/
?? code/backend/src/main/java/edu/zju/approval/workflow/write/
?? code/backend/src/main/resources/db/migration/V3__add_workflow_node_assignee_snapshots.sql
?? code/backend/src/main/resources/db/migration/V4__complete_course_application_fields.sql
?? code/backend/src/main/resources/db/migration/V5__add_workflow_snapshots.sql
?? code/backend/src/main/resources/db/migration/V6__enforce_approval_log_relationships.sql
?? code/backend/src/main/resources/db/migration/V7__protect_published_template_versions.sql
?? code/backend/src/main/resources/mapper/application/
?? code/backend/src/main/resources/mapper/workflow/
?? code/backend/src/test/java/edu/zju/approval/application/draft/
?? code/backend/src/test/java/edu/zju/approval/application/web/
?? code/backend/src/test/java/edu/zju/approval/migration/
?? code/backend/src/test/java/edu/zju/approval/workflow/action/
?? code/backend/src/test/java/edu/zju/approval/workflow/approver/
?? code/backend/src/test/java/edu/zju/approval/workflow/definition/
?? code/backend/src/test/java/edu/zju/approval/workflow/runtime/WorkflowNodeOutcomeAggregatorTests.java
?? code/backend/src/test/java/edu/zju/approval/workflow/snapshot/
?? code/backend/src/test/java/edu/zju/approval/workflow/submission/
?? code/backend/src/test/java/edu/zju/approval/workflow/write/
?? code/docker-compose.acceptance.yml
?? code/docker-compose.https-acceptance.yml
?? code/frontend/.dockerignore
?? code/frontend/Dockerfile
?? code/frontend/e2e/
?? code/frontend/nginx.conf
?? code/frontend/nginx.https-acceptance.conf
?? code/frontend/playwright.config.ts
?? code/frontend/src/api/applications.ts
?? code/frontend/src/api/auth.ts
?? code/frontend/src/api/types.ts
?? code/frontend/src/views/ApplicationDetailView.vue
?? code/frontend/src/views/ApplicationsView.vue
?? code/frontend/src/views/LoginView.vue
?? code/frontend/src/views/NewApplicationView.vue
?? code/frontend/src/views/TasksView.vue
?? code/mysql-init/
```

### 3.3 P3：16 项阶段文档

```text
?? docs/5C-2D-2B-mysql-integration-test-acceptance.md
?? docs/5C-2D-2B-resolver-readiness-review.md
?? docs/5C-2D-2C-mysql-test-privilege-review.md
?? docs/5C-2D-2D-mysql-test-privilege-validation.md
?? docs/5C-2D-3-task-creation-and-activation-design-review.md
?? docs/5C-2D-3A-write-side-contract-design.md
?? docs/5C-2D-3B-0-pre-implementation-readiness.md
?? docs/5C-2D-3B-1-snapshot-codec-implementation.md
?? docs/5C-2D-3B-2-persistence-infrastructure.md
?? docs/5C-2D-3B-3-submit-transaction-implementation.md
?? docs/5C-2D-3C-approval-transaction-and-progression.md
?? docs/5C-2D-4-frontend-backend-integration-and-e2e-acceptance.md
?? docs/5C-2D-5-system-acceptance-and-deployment-readiness.md
?? docs/5C-2D-6-final-limitation-register.md
?? docs/5C-2D-6-final-remediation-and-delivery-report.md
?? docs/full-project-audit-and-limitation-closure.md
```

本报告是第 264 个候选文件，创建后单独加入提交。

### 3.4 P4：1 项混合目录状态

`?? docs/work/` 展开后按内容分拣：

- 提交：`5c-2d-4-mysql-runner.sh`、`5c-2d-5-binlog-trigger-experiment.sh`、`5c-2d-5-compose-acceptance.sh`、`5c-2d-6-backup-restore.sh`。
- 排除：所有 `*.log`、`5c-2d-5-evidence/`、`tmp-pdf/`、`pull-dockerhub-oci.py`。前三类是运行证据或临时截图，通用镜像拉取工具不属于应用运行资产。

### 3.5 X1：9 项用户课程资产

```text
D  docs/3240105697-李京蔓-中期设计文档.pdf
M  docs/中期设计文档.md
?? PDF合并.pdf
?? docs/3240105697-李京蔓-中期设计文档-完整版.md
?? docs/3240105697-李京蔓-中期设计文档-新版PDF/
?? docs/3240105697-李京蔓-中期设计文档.zip
?? docs/3240105697-李京蔓-中期设计文档/
?? docs/3240105697-李京蔓-中期设计文档md/
?? docs/企业审批系统-完成实施计划书.md
```

删除的 PDF 和修改后的中期文档均保留在工作区状态中，不把用户的课程文档改动混入功能提交。

### 3.6 X2：12 项生成资产

```text
?? docs/design-assets/generate_course_er_figures.py
?? docs/design-assets/generate_report_cover.py
?? docs/design-assets/report-cover-v1/
?? docs/design-assets/report-figures-v11/
?? docs/design-assets/report-figures-v2/
?? docs/design-assets/report-figures-v3/
?? docs/design-assets/report-figures-v4/
?? docs/design-assets/report-figures-v5/
?? docs/design-assets/report-figures-v6/
?? docs/design-assets/report-figures-v7/
?? docs/design-assets/report-figures-v8/
?? docs/design-assets/report-figures-v9/
```

### 3.7 X3：5 项本地工具资产

```text
?? .agents/
?? gsap-skills-main.zip
?? gsap-skills/
?? skills-lock.json
?? taste-skill-main/
```

分类数量为 24 + 2 + 47 + 16 + 1 + 24 = 114；其中 2 是已跟踪用户文档，最后 24 是 9 项 X1、12 项 X2 和 5 项 X3 扣除其中 2 项已跟踪状态后的未跟踪项。

## 4. 提交文件范围

计划提交 264 个文件：

| 范围 | 文件数 | 内容 |
| --- | ---: | --- |
| 已跟踪项目修改 | 24 | `.gitignore`、后端、前端、Compose、环境模板 |
| 新增 `code/` 文件 | 219 | 业务实现、测试、V3-V7、Mapper、部署与 E2E |
| 阶段报告 | 16 | 2B 至 6 及全项目审计 |
| 可复现验收脚本 | 4 | MySQL、binlog、Compose、备份恢复 |
| 本报告 | 1 | 提交前分拣与安全审计 |

排除资产按 114 项状态口径为 26 项（2 项已跟踪用户修改/删除、24 项未跟踪目录或文件）。展开到实际文件后的排除数量将在暂存后由剩余工作区统计记录；这些文件不会被删除或覆盖。

## 5. 安全审查

### 5.1 凭据与私密材料

扫描范围包括候选源码、配置、阶段报告和 4 个脚本。未发现私钥、GitHub/OpenAI/AWS Token、数据库导出或真实生产凭据。

命中项经人工核对为：

- `.env.example` 的 `replace-with-*` 占位符。
- Compose 的 `${VARIABLE:?must be set}` 运行时引用。
- 测试代码中的固定测试口令和 `STAGE2A_TEST_DB_PASSWORD` 环境变量读取。
- 前端 `password` 方法参数、CSRF token 状态和 E2E 环境变量读取。

这些内容不提供真实系统访问能力。候选提交中没有 `.env`、私钥、TLS 私钥、数据库 dump、运行日志、`target`、`dist` 或 `node_modules`。

### 5.2 `.gitignore`

当前规则覆盖：

- `.env` 和 `.env.*`，仅允许 `.env.example`。
- IDE/OS 文件。
- `code/backend/target/`。
- `node_modules/`、`dist/`、`.vite/`、Playwright report/test-results。
- `uploads/`、`data/` 和 `*.log`。

本次仅新增 Playwright 两类输出目录；没有误忽略源码、V3-V7、阶段报告或验收脚本。现有规则不处理所有用户文档和生成图片，本阶段通过逐文件暂存排除它们，没有扩大 `.gitignore`。

## 6. 成果核对

- 后端：Java 21、Spring Boot 3.5.16、Spring Security 6.5.11、MyBatis、Session/CSRF、申请提交与审批事务、幂等、Snapshot Codec、审批人冻结和节点推进均存在。
- 数据库：Flyway V1-V7 完整，V7 保护已发布模板不可变性。
- 前端：Vue 3、TypeScript、Vite、Element Plus、登录、申请、新建、详情、待办和审批操作页面存在；最终路由懒加载及按需组件导入存在。
- 部署：后端/前端 Dockerfile、MySQL/migrator/backend/frontend Compose、健康检查、HTTP/HTTPS 验收配置、账号分离和日志轮转存在。
- 文档：5C-2D-6 最终限制台账、整改交付报告和全项目审计报告存在且结论一致。

## 7. 测试证据

本阶段没有重新运行功能测试。文件时间核对显示，最终 HTTPS 验收日志生成后 `code/` 下没有源码、测试、迁移或配置发生变化；本阶段新增内容仅为本审计报告。因此引用对应当前候选源码的 5C-2D-6 证据：

- 后端真实 MySQL 8.4.13：205/205，Failures 0、Errors 0、Skipped 0。
- Flyway V1-V7：通过。
- 前端：typecheck 和生产 build 通过，最大 JS 247,521 bytes。
- HTTP / HTTPS Chrome E2E：各 3/3。
- Approval Log mismatch：0。
- 隔离备份恢复和日志轮转：通过。

本阶段新执行的检查包括 Git 基准/远端同步、4,276 个未跟踪文件展开、提交候选秘密扫描、大文件检查、`.gitignore` 审查和验收后源码时间边界核对。

## 8. 提交与推送计划

- Commit message：`feat: finalize approval workflow and deployment`
- 目标：`origin/master`
- 暂存方式：由文件清单构造显式路径参数；不使用 `git add .`、`-A` 或 `--all`。
- 暂存后门检：完整检查 status、cached stat、cached diff、`diff --cached --check`、秘密模式、删除项和 V3-V7/最终报告完整性。
- 推送前门检：再次 `git fetch origin master` 并要求 `HEAD^...origin/master` 基准未变化；仅执行普通 `git push origin master`。

## 9. 风险与边界

提交和推送不能关闭生产环境限制。LIM-006、014、016、021 继续保持 `OPEN`；LIM-019 保持 `ACCEPTED`。LIM-020 在提交和远端 hash 核验成功后，可关闭「成果未进入 Git」部分，但用户排除资产仍保留为本地未提交状态。

审计没有连接数据库，没有操作 Docker 容器、网络或 volume，也没有修改用户课程文档、生成资产和本地技能目录。

## 10. 暂存后审计结果

显式暂存完成后复核结果：

| 项目 | 结果 |
| --- | --- |
| 暂存文件 | 264 |
| 新增 / 修改 / 删除 | 240 / 24 / 0 |
| `git diff --cached --check` | 通过；发现并修正一份阶段报告的 EOF 多余空行后重新检查 |
| 完整 cached diff | 已执行并按模块、状态和敏感模式复核 |
| 排除路径命中 | 0 |
| 高置信秘密命中 | 0 |
| 低置信命中 | 25，均为占位符、运行时环境变量、测试口令或代码变量 |
| 最大 staged blob | 75,281 bytes，`code/frontend/package-lock.json` |
| 必需迁移与报告 | V3-V7、5C-2D-6 两份报告、总审计报告及本报告均在暂存区 |

剩余未提交资产为 4,037 个未跟踪文件和 2 个已跟踪用户文档状态，共排除 4,039 个文件。它们保持在工作区，没有被删除、覆盖或暂存。暂存审计没有未解决归属问题。
