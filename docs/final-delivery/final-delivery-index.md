# 企业审批系统最终交付材料索引

> 当前实现、任务书映射、审批路径、权限和截图口径以 [current-implementation-and-coursework-mapping.md](current-implementation-and-coursework-mapping.md) 为准。本目录只保留当前交付材料，不保留同一报告的历史草稿、排版记录和旧格式导出件。

## 1. 版本基线

| 层次 | 当前事实 |
| --- | --- |
| GitHub 已归档 | 最近确认的 `origin/master` = `260d4d0dbf192eb0dce5bd6dd67e06033c6028ea` |
| 本地 HEAD | `master` = `260d4d0dbf192eb0dce5bd6dd67e06033c6028ea` |
| 当前本地版本 | HEAD 加未提交的前端视觉调整与交付文档修订 |
| 最近构建输入 | 历史隔离构建直接使用原始 `code/backend` context；不是仅用 HEAD |
| Migration | 正式源码为 V1–V8、V10–V12；V9 延期且不得执行 |

当前交付文档仍在本地修订。引用测试结果时必须注明测试对应的代码输入，不能用旧验收替代 V12 和后续修改的专项验收。

## 2. 建议阅读顺序

1. [`Final-Coursework-Experiment-Report.md`](Final-Coursework-Experiment-Report.md)：课程实验报告 Markdown 主稿，包含需求、设计、ER 图、模块实现、测试与限制。
2. [`current-implementation-and-coursework-mapping.md`](current-implementation-and-coursework-mapping.md)：当前实现与任务书的逐项映射。
3. [`screenshot-catalog.md`](screenshot-catalog.md)：截图采集清单、图注口径和隐私检查。
4. [`../../README.md`](../../README.md)：项目入口、功能范围和启动概览。
5. [`architecture-and-design.md`](architecture-and-design.md)：架构、工作流和安全设计。
6. [`user-manual.md`](user-manual.md)：操作与部署说明。
7. [`test-and-acceptance-evidence.md`](test-and-acceptance-evidence.md)：测试结果和证据层级。
8. [`known-limitations-and-deployment-checklist.md`](known-limitations-and-deployment-checklist.md)：限制与提交前检查。
9. [`demo-script.md`](demo-script.md) 与 [`defense-qa.md`](defense-qa.md)：演示和答辩准备。

## 3. 当前功能口径

已实现的 Web 能力包括注册与账号确认、用户/部门/角色管理、有限系统配置、采购/差旅/报销/自定义申请、草稿生命周期、附件、审批、通知、工作台、统计、流程模板版本和线性流程可视化。注册执行前后端一致校验，线上采购提交要求链接与截图，报销业务来源与复制来源分离，附件具有按申请和费用项的数量及容量上限。

系统已实现顺序节点内的 ALL 会签、ANY_ONE 或签、有效期审批委托、超时催办和受控票据 OCR。仍不能写成已完成的能力包括：独立 App/小程序、任意 DAG、并行网关、通用转办、无期限委托和外部商业 OCR 平台。系统配置中心已按少量全局参数和可审计更新实现，但尚未完成独立真实 MySQL/HTTP/Chrome 与重启持久化专项。

## 4. 测试事实

- 历史隔离 Playwright 验收记录为 8 specs、24/24 passed；16 项真实 Chrome/HTTP/MySQL，6 项 DB-independent，2 项 Chrome + Mock API。
- 历史隔离构建记录中，原始 backend context、JAR 与 Flyway 中 V9 均为 0；全新 MySQL 当时仅执行 V1–V8。当前门禁已扩展至 V10–V12，不将此记录写成新集合的验收。
- PowerShell 外层把 Node 颜色警告转换为 `NativeCommandError` 并返回 1，但 JSON、HTML、`.last-run.json` 和 24 个 trace 一致证明测试全部通过。该包装异常不是测试失败，也没有被隐去。
- 应用和 MySQL 分别重启后，数据库摘要和附件 SHA-256 保持一致。
- 当前工作树后端 Maven 基线为 373 tests（0 failure、0 error；115 项环境依赖测试 skipped），前端 typecheck/production build 通过；不能把 skipped 或仅代码级回归写成真实环境专项已通过。

## 5. 交付说明

当前交付以本目录中的代码实现映射、用户手册、测试证据说明、限制清单和答辩材料为主。重复的阶段审查、问题整改和构建边界记录不再随交付包保留。

## 6. 尚待完成

- 确认最终实验报告 Markdown 主稿与当前 V10–V12 功能口径一致；
- 可信 TLS Secure Cookie 实验；
- 本轮五项补充能力的真实 MySQL/HTTP/Chrome、系统配置重启持久化与审计专项；
- 对 V12、最新前端与交付文档执行最终归档前核对。
