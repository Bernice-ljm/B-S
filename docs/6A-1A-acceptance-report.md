# 6A-1A 验收报告

## 最终状态

`PASS`

判定依据：新增后端测试、完整真实 MySQL 套件、前端生产构建和真实浏览器 E2E 均已执行且零失败；原有认证、采购、自定义申请、待办、审批通过/驳回主链均回归通过。

## 测试统计

| 测试层 | Discovered | Executed | Passed | Failed | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 后端本地（无数据库环境变量） | 220 | 137 | 137 | 0 | 0 | 83 |
| 后端隔离真实 MySQL | 220 | 220 | 220 | 0 | 0 | 0 |
| 浏览器 E2E（Chromium） | 4 | 4 | 4 | 0 | 0 | 0 |
| 前端生产构建 | 1 | 1 | 1 | 0 | 0 | 0 |

本地 83 个 skipped 均是由 `STAGE2A_TEST_DB_URL` 门控的真实数据库测试；同一最终代码随后在隔离 MySQL 中完整执行 220/220，未把 skipped 计为 passed。

## 关键证据

真实 MySQL 最终执行时间为 2026-12-06 03:56–03:57（Asia/Shanghai）：

- Docker Engine `29.10.0`，MySQL 镜像摘要 `sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00`。
- 随机隔离库 `bs2d4_28857_2004`，MySQL 数据目录为 tmpfs，无 volume、无宿主端口。
- 空库成功应用 V1–V7，最终 V7；本阶段没有 V8。
- Maven：220 tests，220 passed，0 failures，0 errors，0 skipped。
- 覆盖用户名和邮箱两类并发注册、数据库唯一约束、membership 故障事务回滚、部门停用竞态、邮箱冲突回滚、待确认 Session、状态变化后旧 Session 失效、未知/提权字段 422、既有 ACTIVE 登录及审批回归。
- 清理：临时容器、网络、代理均清理；`EXISTING_CONTAINERS/NETWORKS/VOLUMES/IMAGES_UNCHANGED=YES`。

浏览器最终执行时间为 2026-12-06 03:58–03:59（Asia/Shanghai）：

- 随机 Compose 项目，数据库 tmpfs，只有前端绑定随机本机端口；后端和数据库不直接发布。
- Chromium 4/4 passed（13.9 秒）。
- 覆盖真实注册、待确认反馈、待确认登录与资料、业务 URL 限制且 Session 保留、本人资料修改、注册/PATCH 自我提权 422。
- 回归 ACTIVE 资料修改、采购、两节点自定义申请、跨用户隔离、待办、审批通过/驳回、CSRF、退出与网络故障恢复。
- 清理后现有容器、网络和 volume 均保持不变。

前端 `npm run build` 通过，包含 TypeScript 检查和 Vite 生产构建。

## 未解决风险

- 应用内未实现登录/注册速率限制，继续依赖部署层限流；这是批准设计中保留的上线风险。
- `AuthenticatedUser` 序列化结构改变，部署升级后旧版本 Session 应重新登录，符合设计预期。
- 6A-1B 尚未实现，因此没有管理员确认 UI；测试中的状态切换只验证 Session 契约，不代表已交付管理员审核功能。

## 失败尝试说明

验收期间曾出现三类已修复的测试基础设施问题：Java 测试 JSON 文本写法导致编译错误、独立 MySQL 测试遗漏 Mapper XML 扫描配置、Element Plus 下拉框遮罩导致 Playwright 点击超时。修复后均重新完整执行；最终状态只依据上述最终零失败结果。

## Git 与交付边界

未自动 commit 或 push，暂存区保持为空。未进入 6A-1B/1C，未操作用户已有数据库、容器或 volume，也未覆盖用户原有文档资产。
