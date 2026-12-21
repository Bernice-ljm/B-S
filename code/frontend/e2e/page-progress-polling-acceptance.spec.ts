import { expect, test, type BrowserContext, type Page } from '@playwright/test'

const password = process.env.E2E_USER_PASSWORD ?? ''

async function login(page: Page, username: string) {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('密码').fill(password)
  await page.getByRole('button', { name: '登录' }).click()
  await expect(page).toHaveURL(/\/applications$/)
}

async function csrfFetch<T>(page: Page, path: string, init: RequestInit): Promise<{ status: number; body: T }> {
  return page.evaluate(async ({ requestPath, requestInit }) => {
    const token = decodeURIComponent(document.cookie.split('; ')
      .find(value => value.startsWith('XSRF-TOKEN='))?.split('=')[1] ?? '')
    const response = await fetch(requestPath, {
      ...requestInit,
      credentials: 'include',
      headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': token, ...requestInit.headers },
    })
    return { status: response.status, body: await response.json() }
  }, { requestPath: path, requestInit: init })
}

async function createSubmittedTravel(page: Page, title: string): Promise<number> {
  const created = await csrfFetch<{ id: number; rowVersion: number }>(page, '/api/applications/travel', {
    method: 'POST',
    body: JSON.stringify({
      title,
      remarks: null,
      purpose: '页面轮询双 Session 验收',
      origin: '杭州',
      destination: '上海',
      startAt: '2027-04-01T09:00:00',
      endAt: '2027-04-02T18:00:00',
      budgetMinor: 12345,
      transportMode: 'RAIL',
      transportModeNote: null,
      companions: [],
      attachmentIds: [],
    }),
  })
  expect(created.status).toBe(201)
  const submitted = await csrfFetch(page, `/api/applications/${created.body.id}/submit`, {
    method: 'POST',
    body: JSON.stringify({
      expectedDraftVersion: created.body.rowVersion,
      idempotencyKey: crypto.randomUUID(),
    }),
  })
  expect(submitted.status).toBe(200)
  return created.body.id
}

async function clearUnread(page: Page) {
  const result = await csrfFetch<{ updated: number }>(page, '/api/notifications/read-all', {
    method: 'POST', body: 'null',
  })
  expect(result.status).toBe(200)
}

test.beforeEach(() => expect(password.length).toBeGreaterThanOrEqual(12))

test('real HTTP unread count is session-scoped and logout invalidates access', async ({ browser }) => {
  const applicantContext = await browser.newContext()
  const approverContext = await browser.newContext()
  try {
    const applicant = await applicantContext.newPage()
    const approver = await approverContext.newPage()
    const anonymous = await browser.newContext()
    const anonymousResponse = await anonymous.request.get('/api/notifications/unread-count')
    expect(anonymousResponse.status()).toBe(401)
    await anonymous.close()

    await login(applicant, 'employee.rd')
    await login(approver, 'manager.rd')
    const applicantCount = await applicant.evaluate(async () => {
      const response = await fetch('/api/notifications/unread-count')
      return { status: response.status, body: await response.json() }
    })
    const approverCount = await approver.evaluate(async () => {
      const response = await fetch('/api/notifications/unread-count')
      return { status: response.status, body: await response.json() }
    })
    expect(applicantCount.status).toBe(200)
    expect(approverCount.status).toBe(200)
    expect(typeof applicantCount.body.count).toBe('number')
    expect(typeof approverCount.body.count).toBe('number')

    await applicant.getByRole('button', { name: '退出' }).click()
    await expect(applicant).toHaveURL(/\/login$/)
    const afterLogout = await applicant.request.get('/api/notifications/unread-count')
    expect(afterLogout.status()).toBe(401)
  } finally {
    await applicantContext.close()
    await approverContext.close()
  }
})

test('an expired browser session receives 401 and stops subsequent polling', async ({ browser }, testInfo) => {
  test.setTimeout(75_000)
  const context = await browser.newContext()
  try {
    const page = await context.newPage()
    const requestTimes: number[] = []
    const statuses: number[] = []
    page.on('request', request => {
      if (new URL(request.url()).pathname === '/api/notifications/unread-count') requestTimes.push(Date.now())
    })
    page.on('response', response => {
      if (new URL(response.url()).pathname === '/api/notifications/unread-count') statuses.push(response.status())
    })
    await login(page, 'employee.rd')
    await expect.poll(() => statuses).toContain(200)
    await context.clearCookies()
    await expect.poll(() => statuses, { timeout: 36_000 }).toContain(401)
    const requestsAfterRejection = requestTimes.length
    await page.waitForTimeout(31_500)
    expect(requestTimes).toHaveLength(requestsAfterRejection)
    await expect(page.getByRole('button', { name: '退出' })).toHaveCount(0)
    await testInfo.attach('session-expiry-polling.json', {
      body: Buffer.from(JSON.stringify({ requestTimes, statuses, requestsAfterRejection }, null, 2)),
      contentType: 'application/json',
    })
  } finally {
    await context.close()
  }
})

test('two browser sessions discover an approval change without refresh and do not pile up polling', async ({ browser }, testInfo) => {
  test.setTimeout(220_000)
  const applicantContext: BrowserContext = await browser.newContext()
  const approverContext: BrowserContext = await browser.newContext()
  try {
    const applicant = await applicantContext.newPage()
    const approver = await approverContext.newPage()
    const requestTimes: number[] = []
    applicant.on('request', request => {
      if (new URL(request.url()).pathname === '/api/notifications/unread-count') requestTimes.push(Date.now())
    })

    await login(applicant, 'employee.rd')
    await expect.poll(() => requestTimes.length).toBeGreaterThanOrEqual(1)
    await clearUnread(applicant)

    // Let one normal 30-second cycle establish the zero baseline after read-all.
    await expect.poll(() => requestTimes.length, { timeout: 36_000 }).toBeGreaterThanOrEqual(2)
    const regularInterval = requestTimes[1]! - requestTimes[0]!
    expect(regularInterval).toBeGreaterThanOrEqual(28_000)
    expect(regularInterval).toBeLessThan(35_000)

    // Playwright-managed Chrome pages remain visible on this host even in
    // headed mode. Dispatch the browser event against the real application
    // page to verify the AppLayout integration; controller tests cover the
    // same state transition independently and deterministically.
    await applicant.evaluate(() => {
      Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => 'hidden' })
      document.dispatchEvent(new Event('visibilitychange'))
    })
    const beforeHiddenWait = requestTimes.length
    await new Promise(resolve => setTimeout(resolve, 31_500))
    expect(requestTimes).toHaveLength(beforeHiddenWait)
    await applicant.evaluate(() => {
      Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => 'visible' })
      document.dispatchEvent(new Event('visibilitychange'))
    })
    await expect.poll(() => requestTimes.length, { timeout: 5_000 }).toBe(beforeHiddenWait + 1)

    const title = `轮询进度验收-${Date.now()}`
    const applicationId = await createSubmittedTravel(applicant, title)

    await login(approver, 'manager.rd')
    await approver.goto('/tasks/pending')
    await approver.getByPlaceholder('申请编号或标题').fill(title)
    await approver.getByRole('button', { name: '查询' }).click()
    await approver.getByRole('row').filter({ hasText: title })
      .getByRole('link', { name: '查看并处理' }).click()
    await approver.getByPlaceholder('填写审批意见').fill('轮询双 Session 审批通过')
    await approver.getByRole('button', { name: '通过', exact: true }).click()
    await approver.getByRole('dialog').getByRole('button', { name: '确认', exact: true }).click()
    await expect(approver.getByText('审批结果已保存')).toBeVisible()

    const notice = applicant.locator('.polling-notification-change')
    await expect(notice).toBeVisible({ timeout: 36_000 })
    await expect(notice).toContainText('新增')
    await expect(applicant).toHaveURL(/\/applications$/)
    await notice.click()
    await expect(applicant).toHaveURL(/\/notifications$/)
    const applicationNotice = applicant.locator('article.notice').filter({ hasText: title }).first()
    await expect(applicationNotice).toBeVisible()
    await applicationNotice.locator('button.notice-main').click()
    await expect(applicant).toHaveURL(new RegExp(`/applications/${applicationId}$`))
    await expect(applicant.getByText('APPROVED').first()).toBeVisible()

    const promptCount = await applicant.locator('.polling-notification-change').count()
    await applicant.waitForTimeout(31_500)
    expect(await applicant.locator('.polling-notification-change').count()).toBeLessThanOrEqual(promptCount)

    await applicant.getByRole('button', { name: '退出' }).click()
    await expect(applicant).toHaveURL(/\/login$/)
    const beforeLogoutWait = requestTimes.length
    await applicant.waitForTimeout(31_500)
    expect(requestTimes).toHaveLength(beforeLogoutWait)
    await testInfo.attach('polling-intervals.json', {
      body: Buffer.from(JSON.stringify({
        requestTimes,
        intervalsMs: requestTimes.slice(1).map((value, index) => value - requestTimes[index]!),
        regularIntervalMs: regularInterval,
        hiddenWindowMs: 31_500,
        requestsDuringHiddenWindow: 0,
        requestsAfterLogoutWindow: 0,
      }, null, 2)),
      contentType: 'application/json',
    })
  } finally {
    await applicantContext.close()
    await approverContext.close()
  }
})
