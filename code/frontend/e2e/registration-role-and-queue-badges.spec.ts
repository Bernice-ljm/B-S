import { expect, test, type Page, type Route } from '@playwright/test'

const admin = {
  userId: 1,
  username: 'admin.demo',
  fullName: '系统管理员',
  email: 'admin@example.test',
  status: 'ACTIVE',
  departmentId: 1,
  departmentName: '研发部',
  roleKeys: ['EMPLOYEE', 'SYSTEM_ADMIN'],
}

const pageResult = (total: number) => ({ items: [], total, page: 0, size: 20 })

async function json(route: Route, body: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json; charset=utf-8',
    body: JSON.stringify(body),
  })
}

async function mockAdministratorQueues(page: Page) {
  await page.route(/^https?:\/\/[^/]+\/api\//, async route => {
    const path = new URL(route.request().url()).pathname
    if (path === '/api/auth/me') return json(route, admin)
    if (path === '/api/notifications/unread-count') return json(route, { count: 6 })
    if (path === '/api/workflow/tasks/pending') return json(route, pageResult(4))
    if (path === '/api/admin/identity-reviews/groups') return json(route, [
      { departmentId:1, departmentName:'研发部', pendingCount:2, organizationWide:false },
      { departmentId:2, departmentName:'市场部', pendingCount:1, organizationWide:false },
    ])
    if (path === '/api/admin/identity-reviews') return json(route, pageResult(3))
    if (path === '/api/applications/mine') return json(route, pageResult(0))
    if (path === '/api/applications/templates/published') return json(route, [])
    return json(route, {})
  })
}

test('registration exposes six reviewed identities and explains elevated access', async ({ page }) => {
  test.setTimeout(30_000)
  await page.route('**/api/auth/registration-options', route => json(route, {
    departments:[{ id:1, departmentCode:'R_AND_D', name:'研发部' }],
    roles:[
      { roleKey:'EMPLOYEE', displayName:'普通员工', description:'普通员工', permissions:['创建申请'], elevated:false },
      { roleKey:'DEPARTMENT_MANAGER', displayName:'部门负责人', description:'部门负责人', permissions:['部门统计'], elevated:true },
      { roleKey:'FINANCE_APPROVER', displayName:'财务审批人', description:'财务审批人', permissions:['财务审批'], elevated:true },
      { roleKey:'ENTERPRISE_APPROVER', displayName:'企业审批人', description:'企业审批人', permissions:['企业审批'], elevated:true },
      { roleKey:'DEPARTMENT_ADMIN', displayName:'部门系统管理员', description:'本部门身份审核', permissions:['审核本部门普通身份申请'], elevated:true },
      { roleKey:'SYSTEM_ADMIN', displayName:'总系统管理员', description:'全组织管理', permissions:['管理部门、流程模板和系统配置'], elevated:true },
    ],
  }))
  await page.goto('/register')

  await expect(page.getByLabel('申请部门')).toBeVisible()
  await expect(page.getByLabel('申请身份')).toBeVisible()
  await page.getByLabel('申请身份').click({ force: true })

  for (const role of ['普通员工', '部门负责人', '财务审批人', '企业审批人', '部门系统管理员', '总系统管理员']) {
    await expect(page.getByRole('option', { name: new RegExp(role) })).toBeVisible()
  }

  await page.getByRole('option', { name: /总系统管理员/ }).click()
  await expect(page.getByLabel('申请部门')).toHaveCount(0)
  await expect(page.getByText('高权限申请', { exact: true })).toBeVisible()
  await expect(page.getByText(/只能由最高级审批账号批准/)).toBeVisible()
  await expect(page.getByText('管理部门、流程模板和系统配置')).toBeVisible()
})

test('header renders numeric badges for every actionable queue', async ({ page }) => {
  await mockAdministratorQueues(page)
  await page.goto('/applications')

  const pending = page.getByRole('link', { name: '我的待办，4 项待处理' })
  const notifications = page.getByRole('link', { name: '通知，6 条未读' })
  const identities = page.getByRole('link', { name: '身份审核，3 项待处理' })

  await expect(pending).toBeVisible()
  await expect(notifications).toBeVisible()
  await expect(identities).toBeVisible()
  await expect(pending.locator('.el-badge__content')).toHaveText('4')
  await expect(notifications.locator('.el-badge__content')).toHaveText('6')
  await expect(identities.locator('.el-badge__content')).toHaveText('3')
  await identities.click()
  await expect(page.getByRole('button', { name:'研发部 2' })).toBeVisible()
  await expect(page.getByRole('button', { name:'市场部 1' })).toBeVisible()
})
