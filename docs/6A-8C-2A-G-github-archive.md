# 6A-8C-2A-G：阶段性 GitHub 归档报告

## 1. 归档结论

已将旧 GitHub 基线之后完成的课程功能修复、部门负责人统计、页面内通知轮询和跨申请重复票据预警归档到 `Bernice-ljm/B-S` 的 `master` 分支。

主归档提交：

- commit：`b2f2007aafe1e8b0d59394c3225d97ec70415b5a`
- message：`feat: add department statistics and receipt warning bonuses`
- 统计：56 个文件，6279 行新增，63 行删除
- 推送：`749d798..b2f2007 master -> master`

最终状态：`PUSHED`

本报告在主归档提交成功推送后生成，因此使用独立的文档提交归档。主提交哈希和推送结果可在报告中固定记录；报告自身所在提交不在正文中自引用，其哈希以仓库 `git log` 和阶段最终回复为准。

## 2. 归档前 HEAD 与远程状态

| 项目 | 归档前结果 |
|---|---|
| 分支 | `master` |
| 本地 HEAD | `749d798b5485598f7a651b9e08f7dea666e1cc1c` |
| `origin/master` | `749d798b5485598f7a651b9e08f7dea666e1cc1c` |
| 基线提交 | `feat: complete enterprise approval coursework implementation` |
| 暂存区 | 空 |
| 远程检查 | 执行 `git fetch origin master --prune` 后，本地基线与远程一致，无新提交或分叉 |

## 3. 归档前工作区分类

### 3.1 已完成且应归档的业务代码

课程功能修复：

- `AttachmentService.java`：附件返回上传者、非所有者失败关闭顺序。
- `ResourceAuthorizationService.java`：附件出现多个业务上下文时拒绝下载。
- `SecurityConfig.java`：开放已认证通知 API，并增加部门负责人统计角色规则。
- `GlobalExceptionHandler.java`：部门统计错误响应。
- `ApplicationDraftMapper.xml`：补齐报销票据上传者投影。
- `ApplicationPortalMapper.xml`、`AttachmentMapper.xml`：修复 MyBatis 构造映射和字段顺序。
- `ApplicationPortalService.java`、`ReimbursementView.java`：接入重复票据候选检查。

部门负责人统计：

- `DepartmentStatisticsController.java`
- `DepartmentStatisticsException.java`
- `DepartmentStatisticsModels.java`
- `DepartmentStatisticsService.java`
- `statistics.ts`
- `DepartmentStatisticsView.vue`
- `router/index.ts`、`AppLayout.vue` 中对应入口和路由权限。

页面内通知轮询：

- `notificationPolling.ts`
- `AppLayout.vue`
- `main.ts`

跨申请重复票据预警：

- `DuplicateReceiptCandidateRow.java`
- `DuplicateReceiptCheckView.java`
- `DuplicateReceiptMatchReason.java`
- `DuplicateReceiptWarningMapper.java`
- `DuplicateReceiptWarningService.java`
- `DuplicateReceiptWarningMapper.xml`
- `ApplicationDetailView.vue` 和 `types.ts` 中的脱敏非阻断展示。

### 3.2 已完成且应归档的测试

后端测试：

- `ApplicationDraftRepositoryIntegrationTests.java`
- `ApplicationPortalEndToEndIntegrationTests.java`
- `AttachmentBindingMySqlIntegrationTests.java`
- `AttachmentServiceTests.java`
- `AuthenticationIntegrationTests.java`
- `ResourceAuthorizationServiceTests.java`
- `WorkflowTaskActionIntegrationTests.java`
- `DepartmentStatisticsContractTests.java`
- `DepartmentStatisticsMySqlIntegrationTests.java`
- `DuplicateReceiptWarningServiceTests.java`
- `DuplicateReceiptWarningMySqlIntegrationTests.java`
- `DuplicateReceiptWarningHttpIntegrationTests.java`
- 删除不再使用的 `AttachmentTestLauncher.java`。

前端与浏览器测试：

- `system-acceptance.spec.ts`
- `remaining-business-acceptance.spec.ts`
- `department-statistics-acceptance.spec.ts`
- `notification-polling-controller.spec.ts`
- `page-progress-polling-acceptance.spec.ts`
- `duplicate-receipt-warning-acceptance.spec.ts`

### 3.3 已完成且应归档的阶段报告

- `docs/6A-5A-mysql-blocker-remediation.md`
- `docs/6A-6-http-and-browser-e2e-acceptance.md`
- `docs/6A-6A-remaining-business-e2e-acceptance.md`
- `docs/6A-7A-department-statistics-authorization-design.md`
- `docs/6A-7B-department-manager-statistics-implementation.md`
- `docs/6A-7C-department-manager-statistics-http-browser-acceptance.md`
- `docs/6A-8B-PRE-bonus-and-feature-inventory.md`
- `docs/6A-8C-1-page-progress-polling-implementation.md`
- `docs/6A-8C-2-duplicate-receipt-warning-design-review.md`
- `docs/6A-8C-2A-duplicate-receipt-warning-implementation.md`

其中 6A-7A 是部门统计实施的冻结设计，6A-8B-PRE 是两个 Bonus 阶段直接引用的资产盘点；将其与实现、验收报告一起归档，避免 GitHub 中出现缺失的依据链接。

### 3.4 与本次归档无关或状态不明的既有文件

下列内容保留在工作区但未归档：

- `.agents/`：本地代理/技能资产。
- `gsap-skills-main.zip`、`gsap-skills/`、`taste-skill-main/`、`skills-lock.json`：本地技能包，与课程项目实现无关。
- `PDF/合并.pdf`、中期设计文档拆分 PDF、ZIP、Markdown 导出：课程材料或本地转换资产，不属于本阶段代码归档。
- `docs/design-assets/`：报告图片生成器和多版图片资产。
- `docs/final-delivery/`：最终交付文档尚未纳入本阶段归档目标。
- `docs/work/`、`docs/work/tmp-pdf/`、`docs/work/6A-7C-evidence/`：运行脚本、证据、缓存和临时转换内容。
- 6A-1B、6A-1C、6A-3、6A-4、6A-5、6A-7、6A-8A 等其他历史或规划报告：未逐份纳入本次指定阶段范围。

归档主提交完成后仍有 4140 个未跟踪文件；其中大量来自 `.agents`、技能包和设计资产。没有为追求干净工作区而清理、移动或覆盖这些文件。

## 4. 实际提交范围

主提交共 56 个文件：

| 类别 | 数量 | 内容 |
|---|---:|---|
| 生产代码与 Mapper | 23 | 课程功能修复、部门统计、轮询、重复票据预警和前端接入 |
| 测试 | 23 | 后端单元/集成/HTTP、前端逻辑及 Chrome/Playwright；包含 1 个确认删除项 |
| 阶段报告 | 10 | 6A-5A 至 6A-8C-2A 的本次范围报告及直接设计依据 |
| 合计 | 56 | 6279 insertions、63 deletions |

没有重复提交已经存在于旧 HEAD 的未变化文件。

## 5. 暂存区审查

提交前检查结果：

- 暂存文件：56 个。
- `git diff --cached --check`：仅报告部分历史 Markdown 使用尾随双空格形成显式换行，以及两个文件末尾空行；没有代码空白错误。根据“不因归档修改报告内容”的限制保留原文。
- V9 暂存文件：0。
- Migration 暂存文件：0。
- 二进制文件：0。
- 非预期扩展名：0。
- 构建产物、日志、数据库文件、截图缓存：0。

敏感信息扫描覆盖全部 55 个现存候选文本文件。匹配项均为测试环境变量引用、CSRF Cookie 解析或合成测试密码；未发现私钥、GitHub Token、云访问密钥、带凭据 URL 或生产密码。

## 6. V1–V8 与 V9 隔离检查

- V1–V8 的 SHA-256 与冻结清单逐一一致。
- V1–V8 没有进入 staged diff，历史 Migration 未修改。
- `code/backend/src/main/resources/db/migration/V9__add_organization_management.sql` 未暂存、未提交。
- `OrganizationManagementMigrationTests.java` 未暂存、未提交。
- 所有 V9 设计、审查、执行脚本和报告均未进入提交。
- `pom.xml`、`application.yml`、测试配置和 Docker Compose 均未进入提交；默认构建排除延期 V9 的策略未改变。

## 7. 提交与推送结果

主归档提交：

```text
b2f2007aafe1e8b0d59394c3225d97ec70415b5a
feat: add department statistics and receipt warning bonuses
```

推送结果：

```text
To https://github.com/Bernice-ljm/B-S.git
   749d798..b2f2007  master -> master
```

未使用 force push，没有改写远程历史，也没有发生冲突。

## 8. 推送后核验

主提交推送后的核验点：

| 项目 | 结果 |
|---|---|
| 本地 HEAD | `b2f2007aafe1e8b0d59394c3225d97ec70415b5a` |
| `origin/master` | `b2f2007aafe1e8b0d59394c3225d97ec70415b5a` |
| 暂存区 | 空 |
| V9 | 工作区保留，未进入提交 |
| V1–V8 | 哈希保持一致 |
| 既有资产 | 未删除、覆盖或移动 |

本报告随后使用独立文档提交推送。最终核验要求仍是本地 HEAD 与 `origin/master` 一致、暂存区为空；其实际结果在完成本报告提交后再次执行并向用户汇报。

## 9. 剩余工作区状态

主提交后，tracked 业务变更已归档。剩余内容均为未跟踪资产，主要包括：

- V9 SQL 与 V9 Migration 测试：2 个代码文件，明确延期。
- `docs/` 其他文件：历史环境/V9报告、最终交付草稿、设计图片和工作证据。
- `.agents/`、技能包和锁文件：本地工具资产。
- PDF、ZIP、Markdown 导出：课程原始材料或转换产物。

这些文件未被清理，后续是否归档需按各自阶段单独审查。

## 10. 最终状态

`PUSHED`

本次指定功能、测试和阶段报告已经通过精确路径归档；V9、临时资产、个人工具和范围外文档保持未归档状态。
