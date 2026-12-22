import { expect, test, type Page, type Route } from '@playwright/test'

const user = {
  userId: 7,
  username: 'layout.reviewer',
  fullName: '界面审查用户',
  email: 'layout@example.test',
  status: 'ACTIVE',
  department: { id: 1, departmentCode: 'RD', name: '研发部' },
  roleKeys: ['EMPLOYEE'],
  membershipRequest: null,
}

async function installApi(page: Page) {
  await page.route(/^https?:\/\/[^/]+\/api\//, async (route: Route) => {
    const path = new URL(route.request().url()).pathname
    const json = (body: unknown, status = 200) => route.fulfill({
      status, contentType: 'application/json', body: JSON.stringify(body),
    })
    if (path === '/api/auth/me') return json(user)
    if (path === '/api/notifications/unread-count') return json({ count: 3 })
    if (path === '/api/notifications') return json({
      items: [], total: 0, page: 0, size: 5,
    })
    if (path === '/api/statistics/me') return json({
      applications: {
        total: 6, draft: 1, submitted: 5, inApproval: 2,
        approved: 2, completed: 2, rejected: 1, withdrawn: 0,
      },
      applicationTypes: [],
      applicationStatuses: [],
      pendingTasks: { total: 1, applicationTypes: [], nodes: [] },
      handledTasks: { total: 4, approved: 3, rejected: 1, applicationTypes: [] },
    })
    if (path === '/api/applications/templates/published') return json([])
    if (path === '/api/applications/reimbursement-sources') return json([])
    if (path === '/api/applications/travel-companion-options') return json([])
    if (path === '/api/applications/mine') return json({
      items: [{ id: 42, applicationNo: 'APP-000042', applicationType: 'TRAVEL', title: '详情导航检查',
        totalAmountMinor: 120000, status: 'DRAFT', rowVersion: 0, currentNodeName: null,
        submittedAt: null, createdAt: '2026-12-20T09:00:00', completedAt: null }],
      total: 1, page: 0, size: 20,
    })
    if (path === '/api/workflow/tasks/pending') return json({
      items: [], total: 1, page: 0, size: 5,
    })
    if (path === '/api/applications/42') return json({ message: '只验证详情路由导航' }, 404)
    return json({ message: `Unexpected request ${route.request().method()} ${path}` }, 404)
  })
}

test('dashboard uses live API values and provides task-oriented navigation', async ({ page }) => {
  await installApi(page)
  await page.goto('/dashboard')

  await expect(page.getByRole('heading', { name: '界面审查用户，欢迎回来' })).toBeVisible()
  await expect(page.getByText('我的申请').first()).toBeVisible()
  await expect(page.locator('.summary-strip').getByText('6', { exact: true })).toBeVisible()
  await expect(page.getByRole('link', { name: /采购申请/ })).toHaveAttribute(
    'href',
    '/applications/new?type=procurement',
  )
})

test('top navigation aligns, form labels keep spacing and details use a real route link', async ({ page }) => {
  await installApi(page)
  await page.goto('/applications/new')

  await expect(page.getByRole('radio', { name: '采购申请' })).toBeVisible()
  const spacing = await page.getByLabel('申请标题').evaluate(input => {
    const item = input.closest('.el-form-item')!
    const label = item.querySelector('.el-form-item__label')!
    const labelStyle = getComputedStyle(label)
    return { display: labelStyle.display, paddingBottom: labelStyle.paddingBottom }
  })
  expect(spacing).toEqual({ display: 'block', paddingBottom: '12px' })

  const notificationBox = await page.getByRole('link', { name: '查看通知' }).boundingBox()
  const profileBox = await page.locator('.header-profile-link').boundingBox()
  expect(notificationBox?.y).toBe(profileBox?.y)
  expect(notificationBox?.height).toBe(profileBox?.height)

  await page.goto('/applications')
  const detail = page.getByRole('link', { name: '详情', exact: true })
  await expect(detail).toHaveAttribute('href', '/applications/42')
  await detail.click()
  await expect(page).toHaveURL(/\/applications\/42$/)
})

test('action feedback is a centered dialog that requires confirmation', async ({ page }) => {
  await page.goto('/login')
  await page.getByRole('button', { name: '登录' }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('请输入用户名和密码。')
  await expect(dialog.getByRole('button', { name: '确认', exact: true })).toBeVisible()
  await dialog.getByRole('button', { name: '确认', exact: true }).click()
  await expect(dialog).toHaveCount(0)
})

test('application workspace keeps the selected type and avoids horizontal overflow', async ({ page }) => {
  await installApi(page)
  for (const viewport of [{ width: 375, height: 760 }, { width: 768, height: 900 }, { width: 1024, height: 900 }]) {
    await page.setViewportSize(viewport)
    await page.goto('/applications/new?type=travel')
    await expect(page.getByRole('radio', { name: '差旅申请' })).toBeChecked()
    const sizes = await page.evaluate(() => ({ client: document.documentElement.clientWidth, scroll: document.documentElement.scrollWidth }))
    expect(sizes.scroll).toBeLessThanOrEqual(sizes.client)
  }
})
