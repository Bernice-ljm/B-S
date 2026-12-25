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

test('purchase fields align and category survives saving and reopening a draft', async ({ page }) => {
  await installApi(page)
  const draft = {
    id: 42, status: 'DRAFT', applicationType: 'PROCUREMENT', title: '采购纸张',
    attachments: [], rowVersion: 1, remarks: '', totalAmountMinor: 0,
    progress: [], history: [], customFields: {}, applicationNo: 'APP-42', applicantId: 7,
    procurement: { reason: '打印', expectedDate: '2027-01-15', budgetMinor: 0, items: [], quotes: [] },
  }
  await page.route('**/api/auth/csrf', route => route.fulfill({ json: { headerName: 'X-XSRF-TOKEN', token: 'test' } }))
  await page.route('**/api/applications/procurement', route => {
    draft.title = route.request().postDataJSON().title
    draft.remarks = route.request().postDataJSON().remarks
    return route.fulfill({ json: draft })
  })
  await page.route('**/api/applications/42', route => route.fulfill({ json: draft }))
  await page.setViewportSize({ width: 1536, height: 960 })
  await page.goto('/applications/new')
  const summary = page.locator('.procurement-summary')
  await expect(summary).toBeVisible()
  const boxes = await summary.locator('.el-select__wrapper, .el-input__wrapper').evaluateAll(elements =>
    elements.map(element => {
      const { top, height } = element.getBoundingClientRect()
      return [top, height]
    }),
  )
  expect(boxes).toEqual([boxes[0], boxes[0], boxes[0]])
  await page.getByLabel('申请标题').fill('采购纸张')
  await page.getByLabel('期望日期').fill('2027-01-15')
  await page.getByLabel('期望日期').press('Enter')
  await expect(page.locator('.title-date')).toHaveText('【2027-01-15】')
  await page.getByLabel('附加说明').fill('保留原说明')
  await summary.locator('.el-select').click()
  await page.getByRole('option', { name: '办公用品' }).click()
  await page.getByRole('button', { name: '保存草稿' }).click()
  await page.getByRole('dialog').getByRole('button', { name: '确认' }).click()
  await expect(page).toHaveURL(/edit=42/)
  expect(draft.title).toBe('【2027-01-15】采购纸张')
  expect(draft.remarks).toBe('采购类别：办公用品\n保留原说明')
  await page.reload()
  await expect(page.getByLabel('申请标题')).toHaveValue('采购纸张')
  await expect(page.locator('.title-date')).toHaveText('【2027-01-15】')
  await expect(summary).toContainText('办公用品')
  await expect(page.getByLabel('附加说明')).toHaveValue('保留原说明')
  await page.setViewportSize({ width: 375, height: 820 })
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await page.goto('/applications/42')
  await expect(page.getByText('办公用品', { exact: true })).toBeVisible()
  await expect(page.getByText('保留原说明', { exact: true })).toBeVisible()
})

test('expense categories can be searched and selected independently', async ({ page }) => {
  await installApi(page)
  await page.route('**/api/auth/csrf', route => route.fulfill({ json: { headerName: 'X-XSRF-TOKEN', token: 'test' } }))
  await page.route('**/api/applications/reimbursement', route => route.fulfill({ json: { id: 42, rowVersion: 1 } }))
  await page.goto('/applications/new?type=reimbursement')
  await page.getByLabel('申请标题').fill('出差报销')
  for (const [index, label] of ['交通出行', '办公用品', '快递与物流'].entries()) {
    await page.getByRole('button', { name: '添加费用' }).click()
    const select = page.locator('.expense-card').nth(index).locator('.el-select')
    await select.click()
    await select.locator('input').fill(label.slice(-2))
    await page.getByRole('option', { name: label }).click()
  }
  await expect(page.locator('.expense-card .el-select')).toHaveText(['交通出行', '办公用品', '快递与物流'])
  const dates = page.locator('.expense-card .el-date-editor input')
  for (const [index, date] of ['2026-12-09', '2026-12-05', '2026-12-07'].entries()) {
    await dates.nth(index).fill(date)
    await dates.nth(index).press('Enter')
  }
  await expect(page.locator('.title-date')).toHaveText('【2026-12-05】')
  const saved = page.waitForRequest('**/api/applications/reimbursement')
  await page.getByRole('button', { name: '保存草稿' }).click()
  const { expenseItems, title } = (await saved).postDataJSON()
  expect(title).toBe('【2026-12-05】出差报销')
  expect(expenseItems.map((item: { expenseType: string }) => item.expenseType)).toEqual(['TRANSPORT', 'OFFICE', 'SHIPPING'])
})

test('title follows travel departure and requires a separate date for custom forms', async ({ page }) => {
  await installApi(page)
  await page.goto('/applications/new?type=travel')
  await page.getByLabel('出发时间').fill('2027-02-03 14:00:00')
  await page.getByLabel('出发时间').press('Enter')
  await expect(page.locator('.title-date')).toHaveText('【2027-02-03】')
  await page.getByRole('radio', { name: '自定义流程' }).click()
  await expect(page.locator('.title-date')).toHaveText('事项日期')
  await page.getByLabel('事项日期').fill('2027-03-01')
  await page.getByLabel('事项日期').press('Enter')
  await expect(page.locator('.title-date')).toHaveText('【2027-03-01】')
})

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
