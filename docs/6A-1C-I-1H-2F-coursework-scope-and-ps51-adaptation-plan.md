# 6A-1C-I-1H-2F 课程目标回归审查与 PowerShell 5.1 / Pester 3.4 最小适配方案

- 审查日期：2026-12-13（Asia/Shanghai）
- 项目：`D:\Desktop\study\bs`
- 审查性质：只读范围审查与适配方案设计
- 最终状态：`ADAPTATION_PLAN_READY_WITH_LIMITATIONS`
- V9 状态：`BLOCKED`（本阶段未解除）

## 0. 执行摘要

原始课程任务要求交付一个能够运行、验证和演示的企业审批系统。部门、用户、角色、审批职责和流程模板管理属于课程范围；采购、差旅、报销、自定义流程、顺序审批、禁止自审、服务端授权、快照、审批日志、通知和 Docker 可复现部署均有明确原文依据。课程任务没有要求独立 Observer、ECDSA checkpoint、Merkle 发布协议、lease/watchdog、独立 Runner 或签名事件链。

V9 中对部门并发、用户正式部门和审批职责管理的支持具有课程价值，但当前 V9 还加入部门树全局写锁、普通岗位、任职历史和组织聚合版本。这些是合理的工程扩展，不是原始任务逐项规定的最低交付条件。V9 数据库变更与后来形成的 PowerShell 安全执行系统也应分别评价：前者可能支持课程组织管理，后者已扩展为独立的输入发布、观察、租约、运行器和证据系统，并开始阻塞差旅、报销、通知、附件和模板管理等仍未闭合的课程功能。

本报告不建议把现有 V9 安全执行系统的完整实现继续作为课程业务开发的前置条件。若经课程缺口复核后仍决定执行 V9，应保留数据库目标身份、隔离库、Migration 内容完整性、失败关闭和精确清理等关键保护；实现可压缩为一个受控 launcher 和一份明确的 SHA-256 allowlist。Observer ECDSA、Merkle V2.1、lease/watchdog、独立 Runner、签名事件链和完整崩溃恢复可以延期，并继续保持 fail-closed，不应为兼容而弱化。

当前 Windows PowerShell 5.1 + Pester 3.4 可以承载精简后的门禁，但不能无修改运行现有完整框架。普通 hex 转换、三参数流写入、显式平台判断和 `EnvironmentVariables` 可以设计等价替换；ECDSA PKCS#8/SPKI 互操作没有足够证据证明可在当前环境中做低风险等价移植。适配成功仍需要后续获准的真实运行测试，本阶段只形成方案。

## 1. 审查范围、方法与证据口径

### 1.1 实际审查材料

本轮实际读取并交叉检查了以下材料：

- 原始任务书：`docs/3240105697-李京蔓-中期设计文档-新版PDF/assignment(2026).pdf`，6 页，SHA-256 为 `E0B798F8630CD287F9E4DC99F63AEC36FD4AC7709D185326290506AD6322C414`。该文件与 Git HEAD 中现已被工作区标记删除的 `docs/assignment(2026).pdf` 对应 blob 相同。
- 中期设计：`docs/3240105697-李京蔓-中期设计文档-新版PDF/06-企业审批系统中期设计文档-完整版.pdf`。
- 课程差距与风险材料：`docs/6A-0-baseline-and-risk-register.md`、`docs/6A-0-gap-analysis-and-implementation-roadmap.md`。
- 组织管理设计：`docs/6A-1C-design-contract.md`、`docs/6A-1C-cross-stage-compatibility-review.md`。
- V9 Migration：`code/backend/src/main/resources/db/migration/V9__add_organization_management.sql`。
- I-1H-1 至 I-1H-2E 的设计、实现、测试和独立审计报告，以及 `docs/work/` 下对应 PowerShell、Pester 和 shell 文件。
- 当前业务源码中与部门、审批职责、工作流快照、审批人解析和授权有关的实现。

没有以此前对话摘要替代原始 PDF，也没有把历史报告中的运行结论描述为本轮重新执行的结果。

### 1.2 证据标签

| 标签 | 含义 |
|---|---|
| `COURSE_REQUIREMENT` | 原始任务书直接要求 |
| `DESIGN_DECISION` | 已有设计契约或中期设计作出的选择，不自动等同课程硬性要求 |
| `CODE_FACT` | 当前文件内容直接可见的实现事实 |
| `HISTORICAL_EVIDENCE` | 历史验收或审计报告记录，本轮未重跑 |
| `RECOMMENDATION` | 本报告基于范围、风险和成本给出的建议 |
| `REQUIRES_RUNTIME_EVIDENCE` | 必须在后续授权下实际运行才能确认 |

## 2. 课程目标回归结论

### 2.1 原始任务书直接要求的交付能力

下表以原始任务书为最高依据。页码指 PDF 页码。

| 课程能力 | 原文证据 | 结论 |
|---|---|---|
| 账户与入口 | 第 1 页要求注册、登录、退出、个人信息、我的申请、待办、已办、通知中心等入口 | `COURSE_REQUIREMENT` |
| 组织基础 | 第 1 页要求至少设置研发部、市场部、财务部三个部门，并区分角色、部门和审批权限 | `COURSE_REQUIREMENT` |
| 固定业务 | 第 1–3 页分别规定采购、差旅、报销的数据和规则 | `COURSE_REQUIREMENT` |
| 自定义流程 | 第 3 页要求管理员配置自定义流程，至少两个连续审批节点 | `COURSE_REQUIREMENT` |
| 审批人规则 | 第 3 页要求至少支持指定用户和申请人所在部门负责人 | `COURSE_REQUIREMENT` |
| 提交快照 | 第 2–3 页要求提交时确定并保存审批路径、规则口径和实际审批人，后续配置变化不应改写已提交实例 | `COURSE_REQUIREMENT` |
| 顺序审批 | 第 1–3 页要求当前节点完成后后续节点才可处理 | `COURSE_REQUIREMENT` |
| 禁止自审 | 第 1 页明确普通用户不能审批本人申请 | `COURSE_REQUIREMENT` |
| 服务端授权 | 第 1–3 页要求审批、详情、附件等按身份与当前节点在服务端校验，不能只依赖前端入口 | `COURSE_REQUIREMENT` |
| 审批日志 | 第 3 页规定申请及版本、节点、操作人、动作、意见、时间和结果等持久记录 | `COURSE_REQUIREMENT` |
| 持久化通知 | 第 1、4 页将基础站内通知列为必做，并要求重启后数据仍可查询 | `COURSE_REQUIREMENT` |
| 数据库与部署 | 第 4 页要求数据库持久化、初始化/Migration 和可复现 Docker 部署 | `COURSE_REQUIREMENT` |
| 管理功能 | 任务书要求管理员管理部门、用户、角色、流程模板及系统配置 | `COURSE_REQUIREMENT` |

中期设计对上述范围作了更细的系统设计，但不能覆盖原始任务书的优先级。中期设计中的多人会签、委托、催办、OCR、重复报销预警、独立移动端等增强项不应成为基础验收阻断。

### 2.2 当前仍未闭合的课程能力

`docs/6A-0-gap-analysis-and-implementation-roadmap.md:12-14,33-48` 记录的代码审查结论是：采购和自定义申请已有部分路径，注册、组织管理、差旅、报销、完整模板管理、草稿生命周期、撤回/复制、已办、附件、持久通知、筛选统计仍未形成完整闭环。尤其是：

- 差旅为 `NOT_IMPLEMENTED`（该文档第 36 行）。
- 报销为 `NOT_IMPLEMENTED`（第 37 行）。
- 持久化站内通知为 `NOT_IMPLEMENTED`（第 48 行）。
- 采购为 `PARTIAL`，尚未闭合课程要求的结构化明细、报价、附件和完整草稿操作（第 35 行）。
- 统一附件、完整模板管理、公共草稿/撤回/已办也位于后续 6A-2 至 6A-5（第 97–105、125–175 行）。

这些缺口直接对应课程验收。继续让辅助执行框架占据主路径，会延后更高优先级的业务闭环。

### 2.3 与课程验收没有直接对应关系的机制

原始任务书和中期设计没有要求以下机制：

- 独立 Observer OS 主体及专用私钥。
- ECDSA checkpoint、签名事件链或 signed seal。
- `V9-MERKLE-V2.1` 输入发布协议。
- lease、watchdog、双通道 Session Monitor。
- 独立 Runner 容器及完整资源状态机。
- 将一次课程 Migration 建设为通用供应链执行平台。

这些机制可以提高特定威胁模型下的执行保证，但属于工程防护，不是课程功能。保留设计资料不等于必须在课程提交前实现。

## 3. V9 必要性评估

### 3.1 V9 中具有课程价值的部分

课程要求管理员维护部门，并通过申请人所属部门负责人解析审批人。6A-1C 因而不是无关扩展。以下能力具有直接或间接课程价值：

- 部门写操作的版本控制，避免两个管理员无提示覆盖。
- 部门启用/停用及其服务端状态检查。
- 用户正式部门变更的一致性控制。
- 审批职责及人员任期的可管理入口，支持未来提交时正确解析部门负责人。
- 保留已提交流程的冻结审批人快照，不因组织变化改写历史实例。

这些能力对应 `docs/6A-1C-design-contract.md:23-28` 的阶段目标，并支撑原始任务中的部门负责人规则。

### 3.2 V9 中超出课程最低要求的部分

当前 V9 实际增加：

- `departments.row_version`（V9 第 333–336 行）。
- `users.organization_version`（第 338–340 行）。
- `organization_command_locks` 和固定 `DEPARTMENT_HIERARCHY` 行（第 342–347 行）。
- `job_positions` 普通岗位表（第 349–365 行）。
- `user_job_assignments` 普通主岗位历史及审计字段（第 367–395 行）。

契约还规定部门树、普通岗位 CRUD、主岗位历史、PRIMARY/BACKUP 审批职责任期、全局跨命令锁序和组织聚合并发令牌（`docs/6A-1C-design-contract.md:23-28,104-111,146-169,228-241`）。其中，部门并发和审批职责管理能支持课程目标；普通 HR 岗位、主岗位历史、部门树高级治理、完整任期排斥和影响预览并非原始任务逐项要求。

因此应采用以下判断：

1. “课程需要组织管理”为真。
2. “课程必须按当前 V9 全量模型实现”为假，原始任务书没有这项约束。
3. 当前 V9 是一个设计合理但范围较宽的组织管理扩展，其全部实施价值需要与剩余课程工期比较。
4. 在未重新盘点课程核心功能前，不应仅因 V9 已投入较多工作就继续扩大其执行框架。

### 3.3 V9 对当前推进的影响

V9 尚未执行，且 I-1H 系列材料已经形成输入冻结、Merkle、Observer、lease、watchdog、Runner、事件链、资源生命周期和大量独立审计阶段。`docs/6A-1C-I-1H-1B-A-v9-unified-security-architecture.md:33-52,76-124` 可见该系统已覆盖从 `INPUT_FROZEN` 到 `EXECUTING` 的独立状态机和多主体协议。`docs/6A-1C-I-1H-2E-powershell-runtime-compatibility-audit.md` 又确认完整系统与当前 PowerShell/Pester 环境不兼容，V9 保持 `BLOCKED`。

这说明 Migration 风险控制已开始反向影响课程核心业务推进。风险本身不能忽略，但控制方式可以收缩：对一次隔离数据库 Migration，可靠的目标身份、输入 hash、固定版本、失败关闭和精确清理，比继续建设通用签名监督平台更贴近当前交付目标。

### 3.4 是否继续推进 V9

`RECOMMENDATION`：暂不继续“完整 V9 安全框架”，先完成一次课程基础功能完成度盘点。盘点后有两种受控选择：

- 如果部门管理和部门负责人解析确实被当前 V9 阻塞，则保留 V9，采用第 6 节的精简门禁执行，并将普通岗位/高级部门树 UI 等非必需部分延期。
- 如果现有 V1–V8 已足以完成课程要求的三部门、用户归属和审批职责配置，则 V9 可以整体延期，先完成差旅、报销、通知、附件和模板管理。

本轮没有执行数据库或测试，不能替代上述实现依赖核验。

## 4. 安全工具链范围评估

### 4.1 必须保留

| 机制 | 判断依据 | 最低可接受实现 |
|---|---|---|
| Migration 执行目标身份 | 误连现有数据库会造成不可逆影响 | 校验 loopback、随机非保护端口、container 完整 ID、image digest、network ID、server UUID、schema 和账号 grants |
| 隔离数据库限制 | 课程环境、既有 13317/14327 和 Windows MySQL 必须保持不变 | 本轮专属容器/网络/凭据；禁止受保护端口和既有 schema；执行前后只读盘点 |
| V1–V9 内容与版本完整性 | 防止执行未经审查的 SQL 或漂移脚本 | 明确 allowlist + SHA-256；执行前和执行后逐文件重算；发现未知/缺失文件即失败 |
| 失败关闭 | Migration、身份或完整性校验失败后不能继续 | 任一检查失败立即退出非零；不得自动 repair、降级或换目标 |
| 凭据隔离 | 避免密码进入项目、报告和 Git | 私有临时目录；仅向子进程临时注入；不打印、不写项目文件 |
| 精确清理范围 | 防止删除既有容器、网络或卷 | 以 manifest 的完整 ID 和 labels 复核；禁止 prune 和宽泛名称匹配 |
| 执行记录 | 支持课程验收和问题复核 | 记录 run ID、hash、目标身份、开始/结束、退出码和清理结果，不记录秘密 |

### 4.2 可以简化实现，但必须保持安全语义

| 机制 | 当前复杂度 | 可接受的简化 |
|---|---|---|
| 输入冻结 | 仓库快照、Merkle、发布状态机 | 只冻结实际执行所需的 Migration、POM、Wrapper/settings 和测试清单；拒绝未知文件；执行前后逐文件 hash |
| 完整性证明 | Merkle V2.1、COMMIT、多层 registry | 对有限文件集使用排序后的 SHA-256 manifest；manifest 自身以 `CreateNew` 创建并重验 |
| 原子写 | 多阶段发布协议 | 同卷临时文件、flush、rename、目标不存在检查和最终 hash 重验 |
| 子进程环境 | 多层 Runner/launcher | 用全新 `ProcessStartInfo` 和环境白名单构建 Maven 子进程；只注入必需变量；禁止继承项目定义的敏感变量 |
| Maven 依赖控制 | 完整供应链树和 Runner 镜像 | 固定 Wrapper/JDK/Maven 身份；使用本轮专属本地仓库或经核验的只读缓存；禁止回落到用户公共缓存 |
| 证据输出 | 签名事件链、seal | 一份严格 schema 的 JSON/文本执行记录，加前后文件 hash 和资源身份；失败时也落失败状态 |
| 清理 | 通用资源状态机 | manifest 驱动的逐对象复核与删除；身份不一致即停止并保留证据 |

简化不允许删除数据库身份校验、Migration hash、失败关闭、隔离库或精确清理。

### 4.3 可以延期实现

- ECDSA Observer、PKCS#8/SPKI 密钥互操作和独立 OS 主体。
- signed checkpoint、事件哈希链和最终 seal。
- lease/watchdog、双通道 Session Monitor 和进程组故障注入。
- 独立 Runner 容器、完整 daemon epoch 状态机和崩溃恢复协议。
- Merkle V2.1 发布协议；有限 allowlist 的逐文件 SHA-256 可先承担本课程阶段完整性验证。
- 普通岗位完整管理、PRIMARY/BACKUP 完整任期 UI、部门树高级治理；是否延期取决于课程演示方案。

延期项必须保持不可执行或 fail-closed，不能保留半成品入口并声称已受保护。

### 4.4 对当前课程阶段没有必要

- 继续把每个辅助工具缺陷拆成大量独立审计子阶段。
- 把 PowerShell 执行系统的“平台完整性”作为差旅、报销、附件、通知和模板管理的前置完成条件。
- 为一次课程 Migration 建立生产级多主体密钥托管或通用软件供应链平台。
- 为适配测试环境而安装新运行时；用户已明确以现有 Windows PowerShell 5.1 + Pester 3.4 为边界。

## 5. PowerShell 5.1 兼容性矩阵

现环境由 2E 历史审计记录为 Windows PowerShell `5.1.26100.9711`、Windows x64。以下为静态适配方案，不表示已经通过运行验证。

| 检查项 | 当前不兼容点与文件 | 5.1 / .NET Framework 判断 | 最小修改方案 | 语义风险 | 验证方法 |
|---|---|---|---|---|---|
| Hex → bytes | `docs/work/6A-1C-v9-execution-system.psm1:102,109,112,120,205,210` 使用 `[Convert]::FromHexString` | 当前 .NET Framework 无此 API | 先严格验证非空/允许空值规则、偶数长度和 `^[0-9A-Fa-f]+$`；每两字符用 `[Convert]::ToByte(...,16)` 写入固定长度 `byte[]`；拒绝空白、分隔符和奇数长度 | 异常类型、大小写、空输入和非法字符处理可能漂移 | 用合法/非法固定向量比较字节；对全部旧 hash 向量重算；非法输入必须 fail-closed |
| Stream 写入 | 同文件 `106-108,167,187` 使用单参数 `Write(byte[])` | 5.1 下 `Stream.Write(byte[],int,int)` 可用 | 改为 `$stream.Write($bytes, 0, $bytes.Length)`；空数组也显式处理 | 若误用字符写入或截断，会改变 Merkle/事件 hash | 对叶、内部节点、空树、registry 和 event 固定向量逐字节比较 |
| SHA-256 | 新旧模块均使用框架哈希 | 当前环境可实现 | 保持原始 bytes 输入，不通过字符串往返；输出 hex 大小写规范固定 | 编码或换行规范变化会改变结果 | 与已冻结 SHA-256 向量和文件 hash 交叉核对 |
| Merkle | `execution-system.psm1:98-122` 依赖上述两个不兼容 API | 算法可实现，当前代码不可直接运行 | 若保留 Merkle，只替换 hex/Write API，不改域分离、NFC UTF-8、unsigned byte 排序、big-endian 长度、entry type 和重复/空树规则 | 任一规范化、排序或长度编码变化都会产生不同 root | 在 5.1 上对所有 V2.1 固定向量重算，并与审计基线逐项一致；没有向量时保持 BLOCKED |
| ECDSA 密钥 | `execution-system.psm1:194-210` 使用 PKCS#8/SPKI import/export | 当前 ECDsa 有 sign/verify，但没有这些导入导出 API | 本课程阶段不移植；禁用/延期 Observer 成功路径并保持 fail-closed | CNG/证书存储/自写 ASN.1 会改变 provider、DER、签名格式、私钥保护和 OpenSSL 互操作 | 若未来恢复，必须固定 provider、曲线、PKCS#8/SPKI、DER/P1363，做 PowerShell↔OpenSSL 双向测试和私钥 ACL 测试 |
| 平台判断与 ACL | `docs/work/6A-1C-v9-observer.ps1:12` 使用 `$IsWindows` | PowerShell 5.1 未定义；StrictMode 下失败 | 若相关组件保留，使用明确的 Windows 5.1 平台检查，例如 `$env:OS -eq 'Windows_NT'` 并验证 `icacls.exe`；ACL 失败必须终止 | 错判平台可能跳过私钥保护 | 正/负平台 fixture、`icacls` 退出码、继承关闭和权限读取测试；Observer 延期时不开放该路径 |
| 子进程环境 | `docs/work/6A-1C-v9-gated-maven.ps1:446-465` 和普通 launcher 使用 `ProcessStartInfo.Environment` | .NET Framework 主要接口是 `EnvironmentVariables` | 使用 `EnvironmentVariables.Clear()`（若运行时行为经验证）后从明确 allowlist 重建；通过 `EnvironmentVariables[key]=value` 注入本轮变量；禁止仅删除几个已知变量 | Windows 启动所需变量、大小写不敏感键、秘密继承和 Maven/JAVA 路径可能出错 | 子进程打印变量名而非秘密值；验证禁止变量缺失、必需变量存在、退出码/超时/进程树行为 |
| JSON | 安全组件自行检查重复键、未知字段和类型 | `ConvertFrom-Json` 的深度、重复键和数字语义跨版本有差异 | 保留严格 tokenizer/validator；固定 UTF-8、键顺序是否重要、数字范围、重复键和未知字段规则；不得只依赖 `ConvertFrom-Json` | 重复键覆盖、整数变浮点、深度截断或大小写折叠 | 合法/非法 canonical fixtures；逐字节输出对照；重复键、深层、超大整数、BOM、换行负向测试 |
| 文件与原子写 | `CreateNew`、flush、同卷 rename、ACL/file identity | API 基本可用，语义依赖 NTFS | 保持目标不存在、同卷、flush、rename、最终 hash；遇 reparse/hard-link/锁/跨卷立即失败 | TOCTOU、rename 原子性、ACL 和 file identity 尚无本轮证据 | 真实 NTFS 上做锁、磁盘满、目标存在、junction/reparse/hard-link、跨卷和中断测试 |
| 进程终止 | launcher、watchdog、Runner 涉及子孙进程 | 5.1 可启动进程，但可靠终止整棵进程树未证明 | 精简 launcher 先避免后台化；超时后按已验证的 Windows 进程树策略终止；无法证明时不自动执行 Migration | 只杀父进程可能留下 Maven/Java 写库 | 故障注入验证 Maven/Java 子孙均退出，数据库无继续会话；未通过则 BLOCKED |

### 5.1 兼容替换必须保持的字节语义

所有兼容修改都应遵守：

1. 文件读取使用原始 bytes，不能先解码再重新编码。
2. 文本协议明确 UTF-8 是否带 BOM、换行形式、NFC 规范化和大小写规则。
3. 长度字段、整数端序、排序比较器和域分离常量保持不变。
4. hash 前后的 hex 只是一种表示；不得把 hex 文本本身误作原始 digest bytes。
5. 非法输入继续拒绝，不以 trim、忽略字符或容错解析换取兼容。

### 5.2 ECDSA 的处置结论

ECDSA 是当前无法证明“最小等价适配”的关键项。为 Windows PowerShell 5.1 引入 CNG、证书存储或自写 ASN.1 会产生新的密钥格式和互操作审计面，与课程目标不成比例。建议延期 Observer，而不是降低密钥保护或签名验证标准。若业务决策坚持完整 Observer，则 V9 继续 `BLOCKED`，直到另行取得受控运行时和跨实现证据。

## 6. Pester 3.4 适配矩阵

当前测试文件使用 Pester 5 风格，不能直接假设 Pester 3.4 接受。2E 报告状态为 `MIXED_COMPATIBILITY`，本轮没有运行 Pester。

| 当前用法 | 涉及文件 | Pester 3.4 最小改写 | 保持的测试语义 | 后续验证 |
|---|---|---|---|---|
| `It ... -ForEach @(...)` | `6A-1C-v9-security-components.Tests.ps1:37,48,89,183`；`gated-maven.Tests.ps1:67,81,109,120`；`execution-system.Tests.ps1:14-104` | 在 `Describe/Context` 发现阶段使用 `foreach ($case in $cases)` 生成独立 `It`；将 case 值复制到本轮局部变量，测试名包含 case ID | 每个 case 仍是一条独立测试、独立失败、发现数不减少 | 对照改写前冻结案例清单和预期发现数；检查闭包变量没有全部指向最后一项 |
| `Should -Because` | security tests 第 43、94 行；gated tests 第 117、137 行 | 删除 `-Because` 参数，将原因和 case ID 放入 `It` 名称或 assertion 输入；不得吞掉原因 | 失败仍能定位具体 case | 人为使每个 case 失败一次，确认输出包含 case ID/原因 |
| `Should -Be/-Match/-Throw/-Not` 等 Pester 5 参数式语法 | 三个测试文件多处 | 按本机 3.4 实际接口逐项改为旧式语法，例如 `Should Be`、`Should Match`、`Should Throw`；组合否定按 3.4 语法显式写出 | 断言对象、异常边界和否定方向不变 | 先建立语法 smoke tests；随后逐断言核对，不能用“脚本能解析”代替断言有效 |
| `Invoke-Pester -Output Detailed` | 2B 冻结准入命令 | 使用 Pester 3.4 已支持的调用参数；保留脚本路径、非零失败退出和结果统计；不要伪造 Detailed | 测试失败必须使准入失败，且能统计发现/通过/失败/跳过 | 在后续授权下验证退出码、空发现、单失败、Before/After 失败和跳过行为 |
| Pester 5 生命周期与 `TestDrive` 假设 | 三个测试文件 | 审查 3.4 的 `BeforeAll/BeforeEach/AfterEach` 和 `TestDrive` 生命周期；必要时改为 3.4 支持的等价布局 | fixture 隔离、清理和禁止外部副作用不变 | 连续运行两次、故意中断、残留检查；确认没有接触项目真实文件或 Docker |

适配时不得把多个参数案例合并成一个只检查“循环完成”的弱断言，也不得删除负向案例来降低发现数。若 Pester 3.4 无法可靠表达某一安全合同，应将该合同移到普通 PowerShell 自检函数或延期组件的独立测试计划中，并继续阻断对应执行路径。

## 7. 最小实施顺序

不建议继续拆分大量审计子阶段。下一轮获准实施时，可按以下六步完成一个工作量受控的闭环：

1. **课程功能完成度盘点。** 以原始任务书逐项检查三部门、采购、差旅、报销、自定义流程、快照、顺序审批、禁止自审、日志、通知、附件、管理页面和 Docker 演示。输出一个缺口清单，并判断哪些缺口确实依赖 V9。
2. **冻结 V9 最小用途。** 明确当前课程演示究竟需要部门版本、正式部门调整、审批职责管理中的哪些能力；普通岗位历史和高级部门树能力如无直接依赖则延期。不要在这一阶段改 SQL。
3. **缩减执行门禁设计。** 只保留目标身份、隔离资源、SHA-256 allowlist、凭据隔离、失败关闭、专属 Maven 仓库、执行记录和精确清理。Observer/Merkle/lease/watchdog/Runner 继续不可用且 fail-closed。
4. **适配 PowerShell 5.1。** 只修改仍保留的 launcher 与安全基础函数：hex、三参数 Write、平台判断、`EnvironmentVariables`、JSON 和原子写；不移植 ECDSA。
5. **适配 Pester 3.4 并做有限本地测试。** 逐项改写参数化、断言和准入命令，先证明发现数、退出码、TestDrive 隔离和固定向量，再测试 launcher 的纯本地负向路径。未经授权仍不得接触数据库或 Docker。
6. **单次隔离 Migration 验收。** 只有前五步通过且用户明确批准后，才创建全新临时资源、执行 V1–V9 空库/V1–V8→V9、验证回滚边界并按 manifest 精确清理。随后立即回到课程业务阶段。

如果第 1–2 步确认 V9 不是课程核心路径的当前依赖，则跳过第 3–6 步，V9 保持 `BLOCKED` 并延期。

## 8. 未解决问题与验证限制

以下结论不能通过本轮静态审查关闭：

- 当前 V1–V8 是否已经足以支撑课程演示所需的最小部门管理和部门负责人配置，需要结合拟实现 API 做一次依赖核对。
- 当前 V9 是否应拆分、重写或整体延期。本轮禁止修改 Migration，只能提出范围决策。
- PowerShell 5.1 下 hex、Stream、JSON、NTFS rename、ACL 和 file identity 的等价性仍需固定向量和真实文件系统测试。
- `ProcessStartInfo.EnvironmentVariables` 清空/重建后，Windows、Java、Maven 和 Wrapper 所需最小环境白名单尚未通过运行验证。
- Pester 3.4 的实际断言接口、生命周期、测试发现数、`TestDrive` 清理和进程退出码尚未运行确认。
- ECDSA PKCS#8/SPKI、OpenSSL 互操作和私钥保护没有当前环境下的等价方案；建议延期。
- Maven/Java 进程树在超时或宿主中断后的终止语义尚未证明。
- 精简门禁仍需独立确认不会连接 3306、33060、13317、14327 或既有课程 schema。

这些项目均标记为 `REQUIRES_RUNTIME_EVIDENCE`。报告生成不构成适配成功或 V9 可执行证明。

## 9. 最终建议

### 9.1 对用户问题的直接回答

**是否建议继续完整实现当前 V9 安全框架？**

不建议将完整框架继续作为课程交付前置。已有架构可以保留为设计资料，但 Observer、ECDSA、Merkle V2.1、lease/watchdog、独立 Runner、签名事件链和完整崩溃恢复应延期。

**是否建议以 PowerShell 5.1 + Pester 3.4 为目标适配？**

建议，但只适配最终保留的精简门禁和对应测试，不建议把整个复杂执行系统全量移植到 5.1。hex、Stream、环境和 Pester 语法可以有限适配；ECDSA 暂不适配。

**哪些组件应当保留？**

保留数据库目标身份、server UUID/schema/account/grants 校验、隔离容器/网络/凭据、V1–V9 SHA-256/version 校验、失败关闭、专属 Maven 依赖路径、执行记录、前后资源核验和 manifest 精确清理。

**哪些组件可以延期？**

延期 Observer ECDSA、Merkle 发布协议、lease/watchdog、双通道 Monitor、独立 Runner、签名 seal、完整资源状态机，以及没有课程演示依赖的普通岗位历史和高级部门树治理。

**下一步最合理的具体任务是什么？**

执行一次“课程基础功能完成度重新盘点与 V9 依赖裁决”，形成按原始任务书排序的缺口表，并给每个缺口标记“依赖 V9 / 不依赖 V9”。该任务完成后再决定是做精简 PS5.1/Pester 3.4 门禁并执行 V9，还是延期 V9、直接推进差旅/报销/通知/附件/模板。

**这项工作是否已经偏离原始课程目标？**

组织管理和 Migration 安全本身没有偏离；从 I-1H 开始形成的多主体签名监督与执行平台已经明显超过课程直接要求，并且其兼容性问题正在阻塞课程必做业务。继续增加审计层级会进一步偏离。将范围收回到“足以安全执行一次隔离 Migration”并优先完成业务闭环，能恢复与课程目标的一致性。

### 9.2 状态判定

最终状态为 `ADAPTATION_PLAN_READY_WITH_LIMITATIONS`：

- 课程范围和工具链边界已有原始材料、设计、代码和审计报告支持。
- PowerShell 5.1 / Pester 3.4 的最小改写路径已列明。
- 适配尚未实施，也没有运行时等价性证据，因此不能判定 `COURSEWORK_SCOPE_ALIGNED` 已在代码层完成。
- V9 继续保持 `BLOCKED`。

## 10. 本阶段操作与资产保护声明

- 本阶段只新增本报告，没有修改任何现有源代码、测试、配置、Migration 或其他文档。
- 没有运行 Pester、Maven、Flyway、SQL、Preflight、Cleanup、Runner 或 V9 Migration。
- 没有安装或下载 PowerShell、Pester、依赖或其他软件，没有修改 PATH、注册表或系统配置。
- 没有启动或停止 Docker、MySQL、WSL、Windows 服务或任何容器。
- 没有执行数据库连接或写操作。
- 没有执行 Git add、commit、push、reset、checkout、restore、clean 或 stash。
- 审查前观察到 branch 为 `master`，HEAD 与 `origin/master` 均为 `16907d8805ccc8121737cc4243f0047148e26fe7`，ahead/behind 为 `0/0`，暂存区为空。
- 工作区已有的大量修改、删除和未跟踪用户资产均保持原状。

