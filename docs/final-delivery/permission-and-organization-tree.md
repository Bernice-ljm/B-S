# 企业审批系统组织与权限关系

## 1. 设计结论

系统采用两套相互独立的分配关系：

1. 权限角色决定账号能访问哪些页面、执行哪些管理操作。
2. 审批岗位决定一张申请在某个节点实际交给谁处理。

因此，给用户授予 `DEPARTMENT_MANAGER`、`FINANCE_APPROVER` 等角色，只代表该用户具备相应业务身份；审批任务仍需由流程节点和 `approval_positions`、`position_assignments` 岗位记录共同确定。没有有效岗位分配时，系统不会为了显示待办而临时选择某个管理员。

## 2. 谁管理谁

```mermaid
flowchart TD
    ROOT[ROOT_ADMIN<br/>最高级治理账号]
    SYS[SYSTEM_ADMIN<br/>组织级系统管理员]
    DEPTADMIN[DEPARTMENT_ADMIN<br/>部门系统管理员]
    MANAGER[DEPARTMENT_MANAGER<br/>部门负责人]
    FINANCE[FINANCE_APPROVER<br/>财务审批人]
    ENTERPRISE[ENTERPRISE_APPROVER<br/>企业级业务审批人]
    EMPLOYEE[EMPLOYEE<br/>普通员工]

    ROOT -->|审批、授予、撤销、停用| SYS
    ROOT -->|创建和调整| ORG[部门与子部门]
    SYS -->|管理普通用户和业务角色| DEPTADMIN
    SYS -->|管理普通用户和业务角色| MANAGER
    SYS -->|管理普通用户和业务角色| FINANCE
    SYS -->|管理普通用户和业务角色| ENTERPRISE
    SYS -->|管理| EMPLOYEE
    DEPTADMIN -->|仅审核本部门普通身份申请| EMPLOYEE
    MANAGER -->|处理负责人审批节点| EMPLOYEE
    FINANCE -->|处理财务审批节点| EMPLOYEE
    ENTERPRISE -->|处理企业级审批节点| EMPLOYEE
```

文本版关系如下：

```text
ROOT_ADMIN（最高级治理账号）
├── 治理 SYSTEM_ADMIN
│   ├── 审核总系统管理员注册申请
│   ├── 授予或撤销 SYSTEM_ADMIN
│   └── 停用 SYSTEM_ADMIN 账号
├── 管理组织树
│   ├── 创建顶级部门
│   ├── 在现有部门下创建子部门，例如「研发部 / 研发一部」
│   └── 调整、启用和停用部门
└── 查看用户与管理审计

SYSTEM_ADMIN（组织级系统管理员）
├── 管理 DEPARTMENT_ADMIN
├── 管理普通用户和业务角色
├── 管理部门与子部门
├── 管理流程模板和系统配置
└── 不能管理 ROOT_ADMIN，也不能授予、撤销或停用其他 SYSTEM_ADMIN

DEPARTMENT_ADMIN（部门系统管理员）
└── 仅审核本部门普通身份申请

业务审批岗位
├── DEPARTMENT_MANAGER：处理部门负责人节点
├── FINANCE_APPROVER：处理财务节点
└── ENTERPRISE_APPROVER：处理企业级业务节点

EMPLOYEE（普通员工）
├── 发起和查看本人申请
├── 查看通知与个人统计
└── 仅处理明确分配给本人的审批任务
```

## 3. 权限边界

| 身份 | 可以执行 | 明确禁止 |
| --- | --- | --- |
| `ROOT_ADMIN` | 治理系统管理员；创建和调整部门、子部门；查看用户和管理审计 | 发起日常申请；参与普通业务审批；通过普通管理接口修改自身角色 |
| `SYSTEM_ADMIN` | 管理普通用户、部门、流程模板、系统配置、统计和普通业务角色 | 管理 `ROOT_ADMIN`；授予、撤销或停用其他 `SYSTEM_ADMIN` |
| `DEPARTMENT_ADMIN` | 查看并审核本部门普通身份申请 | 审核其他部门；审核 `DEPARTMENT_ADMIN` 或 `SYSTEM_ADMIN` 申请；管理流程和系统配置 |
| `DEPARTMENT_MANAGER` | 处理分配到本人的部门负责人节点；查看部门统计 | 因角色名称自动获得全部本部门待办；管理账号权限 |
| `FINANCE_APPROVER` | 处理分配到本人的财务节点 | 修改组织结构或用户角色 |
| `ENTERPRISE_APPROVER` | 处理分配到本人的企业级业务节点 | 修改组织结构或用户角色 |
| `EMPLOYEE` | 发起申请；查看本人申请、通知和统计；处理明确分配的任务 | 访问系统管理功能 |

## 4. 部门树与审批继承

部门支持任意层级的父子关系。例如：

```text
公司
├── 研发部
│   ├── 研发一部
│   └── 研发二部
├── 市场部
└── 财务部
```

部门负责人审批按以下顺序解析：

1. 先查申请人所在部门是否配置了对应审批岗位。
2. 如果该部门没有配置岗位，沿父部门逐级向上查找最近的岗位。
3. 如果子部门已经配置岗位，即使该配置无效，也不跳过它去使用父部门负责人；提交时返回明确错误，避免任务分配到错误人员。
4. 直接指定用户的流程节点不使用部门继承。

例如「研发一部」刚创建且尚未设置独立负责人时，可以继承「研发部」负责人；为「研发一部」配置岗位后，后续申请使用该子部门自己的负责人。

## 5. 当前演示账号

| 账号 | 角色或岗位 | 主要用途 |
| --- | --- | --- |
| `root.approver` | `ROOT_ADMIN` | 审核总系统管理员、管理组织树和系统管理员 |
| `admin.demo` | `SYSTEM_ADMIN` | 日常系统管理、流程模板和配置管理 |
| `manager.rd` | `DEPARTMENT_MANAGER`，研发部负责人岗位 | 研发部及未单独配置岗位的研发子部门负责人审批 |
| `manager.marketing` | `DEPARTMENT_MANAGER`，市场部负责人岗位 | 市场部负责人审批 |
| `finance.approver` | `FINANCE_APPROVER`，财务岗位 | 财务节点审批 |
| `enterprise.approver` | `ENTERPRISE_APPROVER`，企业级岗位 | 企业级业务节点审批 |
| `employee.rd` | `EMPLOYEE` | 发起申请和查看本人记录 |

## 6. 本次问题对应关系

`employee.rd` 的 `ACC-7C-STAT-001` 原先只有申请状态，没有工作流实例和任务，所以任何账号都看不到待办。`ACC-7C-STAT-003` 同样没有审批日志，所以详情页无法显示驳回历史。本次为这些验收申请补建真实的工作流实例、节点、任务和日志，并保持重复启动不重复写入。

新建的子部门可以继承最近的上级部门审批岗位。部门创建和层级管理入口已对 `ROOT_ADMIN` 开放；`SYSTEM_ADMIN` 仍保留日常组织管理权限。

## 7. 当前限制

系统目前已有审批岗位数据模型和任务解析逻辑，但还没有完整的「岗位任命管理」页面。管理员可以管理角色和部门，已有演示岗位也能正常参与流程；如果要在界面上为每个新子部门指定独立负责人，还需要增加岗位任命管理功能。现阶段新子部门会先使用最近的上级部门岗位，不会随机选择审批人。
