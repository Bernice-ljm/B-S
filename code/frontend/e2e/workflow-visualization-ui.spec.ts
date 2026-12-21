import { expect, test, type Page, type Route } from '@playwright/test'

type TemplateNode = {
  nodeName: string
  approvalMode: string
  dutyKey: string
  assigneeRule: string
  conditionRule: string | null
}

type Template = {
  id: number
  templateKey: string
  name: string
  description: string | null
  status: string
  createdBy: number
  createdAt: string
  updatedAt: string
  versions: Array<{
    id: number
    versionNo: number
    status: string
    departmentScope: string
    publishedAt: string | null
    createdAt: string
    departmentIds: number[]
    fields: unknown[]
    nodes: TemplateNode[]
    definitionHash: string
  }>
}

const admin = {
  userId: 1,
  username: 'admin.demo',
  fullName: '系统管理员',
  email: 'admin@example.test',
  status: 'ACTIVE',
  department: { id: 1, departmentCode: 'RD', name: '研发部' },
  roleKeys: ['EMPLOYEE', 'SYSTEM_ADMIN'],
  membershipRequest: null,
}

const users = [
  { userId: 21, username: 'finance.approver', fullName: '财务审批人', email: 'finance@example.test', status: 'ACTIVE', formalDepartment: { id: 2, departmentCode: 'FIN', name: '财务部' }, roleKeys: ['EMPLOYEE'], createdAt: '', updatedAt: '', recentIdentityRequest: null },
]

function draftTemplate(): Template {
  return {
    id: 70,
    templateKey: 'CUSTOM_VISUAL_TEST',
    name: '可视化测试模板',
    description: '浏览器受控测试',
    status: 'DRAFT',
    createdBy: 1,
    createdAt: '2026-12-17T08:00:00',
    updatedAt: '2026-12-17T08:00:00',
    versions: [{
      id: 701,
      versionNo: 1,
      status: 'DRAFT',
      departmentScope: 'ALL_DEPARTMENTS',
      publishedAt: null,
      createdAt: '2026-12-17T08:00:00',
      departmentIds: [],
      fields: [],
      nodes: [
        {
          nodeName: '部门初审',
          approvalMode: 'SINGLE',
          dutyKey: 'DEPARTMENT_MANAGER',
          assigneeRule: JSON.stringify({ schemaVersion: 1, type: 'APPLICANT_DEPARTMENT_DUTY' }),
          conditionRule: null,
        },
        {
          nodeName: '财务复核',
          approvalMode: 'SINGLE',
          dutyKey: 'DIRECT_USER',
          assigneeRule: JSON.stringify({ schemaVersion: 1, type: 'DIRECT_USER', userId: 21 }),
          conditionRule: JSON.stringify({ schemaVersion: 1, root: { type: 'COMPARISON', field: 'amount', operator: 'GT', value: 1000 } }),
        },
      ],
      definitionHash: 'hash-1',
    }],
  }
}

async function installApi(page: Page, options: { failSave?: boolean } = {}) {
  let template = draftTemplate()
  let savedBody: Record<string, unknown> | null = null

  await page.route(/^https?:\/\/[^/]+\/api\//, async (route: Route) => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname
    const json = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) })

    if (path === '/api/auth/me') return json(admin)
    if (path === '/api/auth/csrf') return json({ headerName: 'X-XSRF-TOKEN', token: 'test-token' })
    if (path === '/api/notifications/unread-count') return json({ count: 0 })
    if (path === '/api/admin/workflow-template-options/departments') return json([{ id: 1, departmentCode: 'RD', name: '研发部', status: 'ACTIVE' }])
    if (path === '/api/admin/users') return json({ items: users, total: users.length, page: 0, size: 100 })
    if (path === '/api/admin/workflow-templates' && request.method() === 'GET') return json({ items: [template], total: 1, page: 0, size: 20 })
    if (path === '/api/admin/workflow-templates/70/versions/701' && request.method() === 'PUT') {
      savedBody = request.postDataJSON() as Record<string, unknown>
      if (options.failSave) return json({ message: '草稿已被其他管理员修改，请重新加载' }, 409)
      const body = savedBody as { name: string; description: string | null; nodes: TemplateNode[] }
      template = {
        ...template,
        name: body.name,
        description: body.description,
        versions: [{ ...template.versions[0]!, nodes: body.nodes, definitionHash: 'hash-2' }],
      }
      return json(template)
    }
    if (path === '/api/admin/workflow-templates/70/versions/701/publish' && request.method() === 'POST') {
      template = {
        ...template,
        status: 'PUBLISHED',
        versions: [{ ...template.versions[0]!, status: 'PUBLISHED', publishedAt: '2026-12-17T09:00:00' }],
      }
      return json(template)
    }
    return json({ message: `Unexpected request ${request.method()} ${path}` }, 404)
  })

  return { getSavedBody: () => savedBody }
}

async function acknowledgeFeedback(page: Page) {
  await page.getByRole('dialog').getByRole('button', { name: '确认', exact: true }).click()
}

test('linear preview selects, reorders, saves and publishes without inventing branches', async ({ page }) => {
  test.setTimeout(30_000)
  page.on('pageerror', error => console.error('browser page error:', error.message))
  const api = await installApi(page)
  await page.goto('/admin/workflow-templates')
  await page.getByText('可视化测试模板', { exact: true }).click()

  const preview = page.getByTestId('workflow-flow-preview').first()
  await expect(preview.getByTestId('workflow-start-node')).toHaveText('开始')
  await expect(preview.getByTestId('workflow-end-node')).toHaveText('结束')
  await expect(preview.locator('.flow-node strong')).toHaveText(['部门初审', '财务复核'])
  await expect(preview.getByText('申请人所属部门 · DEPARTMENT_MANAGER · 唯一有效 PRIMARY')).toBeVisible()
  await expect(preview.getByText('指定用户 · 财务审批人（finance.approver）')).toBeVisible()
  await expect(preview.getByText(/满足条件时执行，否则跳过 · amount GT 1000/)).toBeVisible()
  await expect(preview.getByText(/连线仅表示现有线性执行顺序/)).toBeVisible()
  await expect(preview.locator('[class*="gateway"], [data-branch]')).toHaveCount(0)

  await preview.locator('.flow-node').nth(1).click()
  await expect(page.getByText('节点 2 · 财务复核', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: '上移节点 2' }).click()
  await expect(preview.locator('.flow-node strong')).toHaveText(['财务复核', '部门初审'])
  await expect(page.getByText('节点 1 · 财务复核', { exact: true })).toBeVisible()

  await page.getByRole('button', { name: '保存草稿' }).click()
  await expect(page.getByText('草稿已保存')).toBeVisible()
  await acknowledgeFeedback(page)
  const saved = api.getSavedBody() as { expectedDefinitionHash: string; nodes: TemplateNode[] }
  expect(saved.expectedDefinitionHash).toBe('hash-1')
  expect(saved.nodes.map(node => node.nodeName)).toEqual(['财务复核', '部门初审'])
  expect(JSON.parse(saved.nodes[0]!.assigneeRule)).toEqual({ schemaVersion: 1, type: 'DIRECT_USER', userId: 21 })
  expect(JSON.parse(saved.nodes[1]!.assigneeRule)).toEqual({ schemaVersion: 1, type: 'APPLICANT_DEPARTMENT_DUTY' })

  await page.reload()
  await page.getByText('可视化测试模板', { exact: true }).click()
  await expect(page.getByTestId('workflow-flow-preview').first().locator('.flow-node strong')).toHaveText(['财务复核', '部门初审'])

  await page.getByRole('button', { name: '发布前预览' }).click()
  await expect(page.getByRole('dialog')).toContainText('版本：v1')
  await expect(page.getByRole('dialog').locator('.flow-node strong')).toHaveText(['财务复核', '部门初审'])
  await page.getByRole('dialog').getByRole('button', { name: '确认发布' }).click()
  await expect(page.getByText('模板版本已发布')).toBeVisible()
  await acknowledgeFeedback(page)
  await expect(page.getByText('只读版本')).toBeVisible()
  await expect(page.getByRole('button', { name: '保存草稿' })).toHaveCount(0)
  await expect(page.getByRole('button', { name: '新增节点' })).toHaveCount(0)
})

test('boundary moves, empty state and save conflicts preserve the edited node', async ({ page }) => {
  test.setTimeout(30_000)
  page.on('pageerror', error => console.error('browser page error:', error.message))
  await installApi(page, { failSave: true })
  await page.goto('/admin/workflow-templates')
  await page.getByText('可视化测试模板', { exact: true }).click()

  const preview = page.getByTestId('workflow-flow-preview').first()
  await preview.locator('.flow-node').first().click()
  await expect(page.getByRole('button', { name: '上移节点 1' })).toBeDisabled()
  await preview.locator('.flow-node').last().click()
  await expect(page.getByRole('button', { name: '下移节点 2' })).toBeDisabled()

  const nodeNameInput = page.locator('.selected-node-editor .el-input__inner').first()
  await nodeNameInput.fill('财务复核（未保存）')
  await page.getByRole('button', { name: '保存草稿' }).click()
  await expect(page.getByText('草稿已被其他管理员修改，请重新加载')).toBeVisible()
  await acknowledgeFeedback(page)
  await expect(nodeNameInput).toHaveValue('财务复核（未保存）')
  await expect(preview.locator('.flow-node strong').last()).toHaveText('财务复核（未保存）')

  await page.getByRole('button', { name: '删除' }).click()
  await page.getByRole('button', { name: '删除' }).click()
  await expect(preview.getByText('尚未配置审批节点')).toBeVisible()
  await expect(page.getByText('当前流程没有审批节点。请新增至少两个节点后再发布。')).toBeVisible()
})
