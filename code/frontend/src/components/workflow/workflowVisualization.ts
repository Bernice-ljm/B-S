import type { AdminUser, WorkflowTemplateNode } from '@/api/admin'

export type WorkflowRuleType = 'APPLICANT_DEPARTMENT_DUTY' | 'DIRECT_USER' | 'DIRECT_USERS'

export interface WorkflowNodeEditorModel {
  clientKey: string
  nodeName: string
  approvalMode: string
  ruleType: WorkflowRuleType
  dutyKey: string
  userId: number | null
  userIds: number[]
  conditionRule: string
}

function clientKey(): string {
  return crypto.randomUUID()
}

export function blankWorkflowNode(): WorkflowNodeEditorModel {
  return {
    clientKey: clientKey(),
    nodeName: '',
    approvalMode: 'SINGLE',
    ruleType: 'APPLICANT_DEPARTMENT_DUTY',
    dutyKey: 'DEPARTMENT_MANAGER',
    userId: null,
    userIds: [],
    conditionRule: '',
  }
}

export function toWorkflowNodeEditorModel(node: WorkflowTemplateNode): WorkflowNodeEditorModel {
  const fallback = blankWorkflowNode()
  try {
    const rule = JSON.parse(node.assigneeRule) as { type?: string; userId?: number; userIds?: number[] }
    return {
      clientKey: fallback.clientKey,
      nodeName: node.nodeName,
      approvalMode: node.approvalMode,
      ruleType: rule.type === 'DIRECT_USERS' ? 'DIRECT_USERS'
        : rule.type === 'DIRECT_USER' ? 'DIRECT_USER' : 'APPLICANT_DEPARTMENT_DUTY',
      dutyKey: node.dutyKey,
      userId: typeof rule.userId === 'number' ? rule.userId : null,
      userIds: Array.isArray(rule.userIds) ? rule.userIds.filter(id => typeof id === 'number') : [],
      conditionRule: node.conditionRule || '',
    }
  } catch {
    return {
      ...fallback,
      nodeName: node.nodeName,
      approvalMode: node.approvalMode,
      dutyKey: node.dutyKey,
      conditionRule: node.conditionRule || '',
    }
  }
}

export function workflowRuleJson(node: WorkflowNodeEditorModel): string {
  return node.ruleType === 'DIRECT_USERS'
    ? JSON.stringify({ schemaVersion: 1, type: 'DIRECT_USERS', userIds: node.userIds })
    : node.ruleType === 'DIRECT_USER'
    ? JSON.stringify({ schemaVersion: 1, type: 'DIRECT_USER', userId: node.userId })
    : JSON.stringify({ schemaVersion: 1, type: 'APPLICANT_DEPARTMENT_DUTY' })
}

export function toWorkflowTemplateNode(node: WorkflowNodeEditorModel): WorkflowTemplateNode {
  return {
    nodeName: node.nodeName.trim(),
    approvalMode: node.approvalMode,
    dutyKey: node.ruleType === 'DIRECT_USERS' ? 'DIRECT_USERS'
      : node.ruleType === 'DIRECT_USER' ? 'DIRECT_USER' : node.dutyKey.trim(),
    assigneeRule: workflowRuleJson(node),
    conditionRule: node.conditionRule.trim() || null,
  }
}

export function moveWorkflowNode(
  nodes: WorkflowNodeEditorModel[],
  index: number,
  offset: -1 | 1,
): boolean {
  const target = index + offset
  if (index < 0 || index >= nodes.length || target < 0 || target >= nodes.length) return false
  const [node] = nodes.splice(index, 1)
  if (!node) return false
  nodes.splice(target, 0, node)
  return true
}

export function approverRuleSummary(node: WorkflowNodeEditorModel, users: AdminUser[]): string {
  if (node.ruleType === 'DIRECT_USERS') {
    const names = node.userIds.map(id => {
      const user = users.find(item => item.userId === id)
      return user ? `${user.fullName} (${user.username})` : `#${id}`
    })
    return `${node.approvalMode === 'ALL' ? '会签' : '或签'} · ${names.length ? names.join('、') : '未选择审批人'}`
  }
  if (node.ruleType === 'DIRECT_USER') {
    const user = users.find(item => item.userId === node.userId)
    return user
      ? `指定用户 · ${user.fullName}（${user.username}）`
      : `指定用户 · ${node.userId ? `用户 #${node.userId}` : '未选择'}`
  }
  return `申请人所属部门 · ${node.dutyKey.trim() || '未配置岗位'} · 唯一有效 PRIMARY`
}

function printableValue(value: unknown): string {
  if (typeof value === 'string') return `“${value}”`
  if (typeof value === 'number' || typeof value === 'boolean') return String(value)
  if (Array.isArray(value)) return `[${value.map(printableValue).join(', ')}]`
  return '配置值'
}

export function conditionSummary(raw: string): string {
  if (!raw.trim()) return '始终执行'
  try {
    const document = JSON.parse(raw) as {
      root?: { type?: string; field?: string; operator?: string; value?: unknown; conditions?: unknown[] }
    }
    const root = document.root
    if (!root || typeof root.type !== 'string') return '条件 JSON 结构无法识别'
    if (root.type === 'ALWAYS') return '始终执行'
    if (root.type === 'COMPARISON') {
      const detail = [root.field, root.operator, printableValue(root.value)].filter(Boolean).join(' ')
      return `满足条件时执行，否则跳过 · ${detail || '字段比较'}`
    }
    if (root.type === 'ALL_OF' || root.type === 'ANY_OF') {
      const count = Array.isArray(root.conditions) ? root.conditions.length : 0
      return `${root.type === 'ALL_OF' ? '满足全部条件' : '满足任一条件'}时执行，否则跳过 · ${count} 项`
    }
    return `满足条件时执行，否则跳过 · ${root.type}`
  } catch {
    return '条件 JSON 无法解析'
  }
}

export function approvalModeSummary(mode: string): string {
  if (mode === 'SINGLE') return '单审批人'
  if (mode === 'ALL') return '会签：全部审批人同意后通过'
  if (mode === 'ANY_ONE') return '或签：任一审批人同意后通过'
  return `未知模式 ${mode}`
}
