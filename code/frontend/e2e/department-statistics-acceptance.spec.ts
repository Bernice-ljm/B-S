import { expect, test, type Browser, type Page } from '@playwright/test'

const password = process.env.E2E_USER_PASSWORD ?? ''
const evidenceDir = process.env.E2E_EVIDENCE_DIR ?? ''
const runId = Date.now().toString(36)
const key = (name: string) => `7c-${runId}-${name}`

async function login(page: Page, username: string): Promise<void> {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('密码').fill(password)
  await page.getByRole('button', { name: '登录' }).click()
  await expect(page).toHaveURL(/\/(applications|profile)$/)
}

async function csrf(page: Page): Promise<{ header: string; token: string }> {
  return page.evaluate(async () => {
    await fetch('/api/auth/csrf', { credentials: 'include' })
    const encoded = document.cookie.split('; ').find(value => value.startsWith('XSRF-TOKEN='))?.split('=')[1]
    if (!encoded) throw new Error('CSRF cookie is unavailable')
    return { header: 'X-XSRF-TOKEN', token: decodeURIComponent(encoded) }
  })
}

async function roleChange(
  page: Page,
  userId: number,
  grant: boolean,
  idempotencyKey: string,
  tokenMode: 'correct' | 'missing' | 'wrong' = 'correct',
): Promise<{ status: number; body: unknown }> {
  const token = tokenMode === 'missing' ? null : await csrf(page)
  return page.evaluate(async ({ userId, grant, idempotencyKey, token, tokenMode }) => {
    const headers: Record<string, string> = { 'Content-Type': 'application/json' }
    if (token) headers[token.header] = tokenMode === 'wrong' ? `${token.token}-wrong` : token.token
    const response = await fetch(`/api/admin/users/${userId}/${grant ? 'role-grants' : 'role-revocations'}`, {
      method: 'POST', credentials: 'include', headers,
      body: JSON.stringify({ roleKey: 'DEPARTMENT_MANAGER', reason: '6A-7C真实HTTP验收', idempotencyKey }),
    })
    let body: unknown = null
    try { body = await response.json() } catch { /* no body */ }
    return { status: response.status, body }
  }, { userId, grant, idempotencyKey, token, tokenMode })
}

async function statistics(page: Page, query = ''): Promise<{ status: number; body: any }> {
  return page.evaluate(async query => {
    const response = await fetch(`/api/statistics/department${query}`, { credentials: 'include' })
    let body: unknown = null
    try { body = await response.json() } catch { /* no body */ }
    return { status: response.status, body }
  }, query)
}

async function pages(browser: Browser, usernames: string[]): Promise<{ pages: Page[]; close: () => Promise<void> }> {
  const contexts = await Promise.all(usernames.map(() => browser.newContext()))
  const result = await Promise.all(contexts.map(context => context.newPage()))
  for (let index = 0; index < usernames.length; index += 1) await login(result[index]!, usernames[index]!)
  return { pages: result, close: async () => { await Promise.all(contexts.map(context => context.close())) } }
}

test.beforeEach(() => expect(password.length).toBeGreaterThanOrEqual(12))

test('real HTTP enforces CSRF, role lifecycle, session invalidation and department scope', async ({ browser, request }) => {
  const anonymous = await request.get('/api/statistics/department')
  expect(anonymous.status()).toBe(401)

  const session = await pages(browser, ['admin.demo', 'employee.rd'])
  const [admin, employee] = session.pages
  try {
    const cookies = await employee!.context().cookies()
    expect(cookies.find(cookie => cookie.name === 'JSESSIONID')).toMatchObject({ httpOnly: true, sameSite: 'Lax', secure: false })
    expect(cookies.find(cookie => cookie.name === 'XSRF-TOKEN')).toMatchObject({ httpOnly: false, sameSite: 'Lax', secure: false })
    expect((await statistics(employee!)).status).toBe(403)
    expect((await roleChange(employee!, 2, true, key('self-grant'))).status).toBe(403)

    const employeeGrantKey = key('grant-employee')
    const granted = await roleChange(admin!, 2, true, employeeGrantKey)
    expect(granted.status, JSON.stringify(granted.body)).toBe(200)
    expect((granted.body as { roleKeys: string[] }).roleKeys).toContain('DEPARTMENT_MANAGER')
    expect((await roleChange(admin!, 2, true, employeeGrantKey)).status).toBe(200)

    const csrfSessions = await pages(browser, ['admin.demo', 'admin.demo'])
    try {
      expect((await roleChange(csrfSessions.pages[0]!, 2, true, key('csrf-missing'), 'missing')).status).toBe(403)
      expect((await roleChange(csrfSessions.pages[1]!, 2, true, key('csrf-wrong'), 'wrong')).status).toBe(403)
    } finally {
      await csrfSessions.close()
    }

    expect((await statistics(employee!)).status).toBe(401)
    await login(employee!, 'employee.rd')
    const scoped = await statistics(employee!)
    expect(scoped.status).toBe(200)
    expect(scoped.body.scope).toMatchObject({ departmentId: 1, departmentCode: 'R_AND_D', childDepartmentsIncluded: false })
    expect(scoped.body.applications).toEqual({ total: 5, inApproval: 1, approved: 2, rejected: 1, withdrawn: 1 })
    expect(scoped.body.approvedAmountMinor).toBe('9007199254741000')
    expect(scoped.body.applicationTypes).toEqual([
      { key: 'PROCUREMENT', count: 2 }, { key: 'TRAVEL', count: 1 },
      { key: 'REIMBURSEMENT', count: 1 }, { key: 'CUSTOM', count: 1 },
    ])
    expect((await statistics(employee!, '?departmentId=2')).status).toBe(422)
    expect((await statistics(employee!, '?departmentCode=MARKETING')).status).toBe(422)
    const bounded = await statistics(employee!, '?from=2026-12-01&to=2026-12-03')
    expect(bounded.status).toBe(200)
    expect(bounded.body.applications.total).toBe(3)
    expect(bounded.body.approvedAmountMinor).toBe('9007199254740993')

    const employeeRevokeKey = key('revoke-employee')
    const revoked = await roleChange(admin!, 2, false, employeeRevokeKey)
    expect(revoked.status).toBe(200)
    expect((revoked.body as { roleKeys: string[] }).roleKeys).not.toContain('DEPARTMENT_MANAGER')
    expect((await roleChange(admin!, 2, false, employeeRevokeKey)).status).toBe(200)
    expect((await statistics(employee!)).status).toBe(401)
    await login(employee!, 'employee.rd')
    expect((await statistics(employee!)).status).toBe(403)

    expect((await roleChange(admin!, 2, true, key('regrant-employee'))).status).toBe(200)
    expect((await statistics(employee!)).status).toBe(401)
    await login(employee!, 'employee.rd')
    expect((await statistics(employee!)).status).toBe(200)
  } finally {
    await session.close()
  }
})

test('approval position and approval history do not substitute for the statistics role', async ({ browser }) => {
  const session = await pages(browser, ['admin.demo', 'manager.rd'])
  const [admin, manager] = session.pages
  try {
    expect((await statistics(manager!)).status).toBe(200)
    expect((await roleChange(admin!, 3, false, key('revoke-manager'))).status).toBe(200)
    expect((await statistics(manager!)).status).toBe(401)
    await login(manager!, 'manager.rd')
    expect((await statistics(manager!)).status).toBe(403)
    expect((await roleChange(admin!, 3, true, key('restore-manager'))).status).toBe(200)
  } finally {
    await session.close()
  }
})

test('Chrome renders scoped charts, empty and failure states, and reacts to revocation', async ({ browser }) => {
  const session = await pages(browser, ['admin.demo', 'manager.rd', 'employee.marketing'])
  const [admin, manager, ordinary] = session.pages
  try {
    await expect(manager!.getByRole('link', { name: '部门统计' })).toBeVisible()
    const responsePromise = manager!.waitForResponse(response => new URL(response.url()).pathname === '/api/statistics/department')
    await manager!.getByRole('link', { name: '部门统计' }).click()
    const response = await responsePromise
    expect(response.status()).toBe(200)
    await expect(manager!.getByRole('heading', { name: '研发部' })).toBeVisible()
    await expect(manager!.locator('.metric-card').filter({ hasText: '正式申请总数' }).locator('strong')).toHaveText('5')
    await expect(manager!.locator('.amount-card strong')).toHaveText('90071992547410.00')
    for (const label of ['采购', '差旅', '报销', '自定义', '审批中', '已通过', '已驳回', '已撤回', '2026-12']) {
      await expect(manager!.getByText(label, { exact: true }).first()).toBeVisible()
    }
    await expect(manager!.locator('.filters .el-select')).toHaveCount(0)
    if (evidenceDir) await manager!.screenshot({ path: `${evidenceDir}/department-statistics-populated.png`, fullPage: true })

    await expect(ordinary!.getByRole('link', { name: '部门统计' })).toHaveCount(0)
    await ordinary!.goto('/statistics/department')
    await expect(ordinary!).toHaveURL(/\/applications$/)
    expect((await statistics(ordinary!)).status).toBe(403)

    const emptyContext = await browser.newContext()
    const empty = await emptyContext.newPage()
    await login(empty, 'finance.approver')
    expect((await statistics(empty)).status).toBe(403)
    expect((await roleChange(admin!, 6, true, key('grant-finance-empty'))).status).toBe(200)
    expect((await statistics(empty)).status).toBe(401)
    await login(empty, 'finance.approver')
    await empty.goto('/statistics/department')
    await expect(empty.getByText('当前范围暂无正式申请').first()).toBeVisible()
    await expect(empty.locator('.metric-card').filter({ hasText: '正式申请总数' }).locator('strong')).toHaveText('0')
    await expect(empty.locator('.amount-card strong')).toHaveText('0.00')
    if (evidenceDir) await empty.screenshot({ path: `${evidenceDir}/department-statistics-empty.png`, fullPage: true })

    await empty.route('**/api/statistics/department*', route => route.abort('failed'))
    await empty.reload()
    await expect(empty.getByRole('alert')).toBeVisible()
    await empty.unroute('**/api/statistics/department*')
    await empty.reload()
    await expect(empty.getByText('当前范围暂无正式申请').first()).toBeVisible()

    expect((await roleChange(admin!, 6, false, key('revoke-finance'))).status).toBe(200)
    const revokedResponse = empty.waitForResponse(response => new URL(response.url()).pathname === '/api/statistics/department')
    await empty.getByRole('button', { name: '查询' }).click()
    expect((await revokedResponse).status()).toBe(401)
    await expect(empty.getByRole('alert')).toBeVisible()
    await empty.reload()
    await expect(empty).toHaveURL(/\/login\?redirect=/)
    await emptyContext.close()
  } finally {
    await session.close()
  }
})

test('users without a formal department or with a disabled department are rejected', async ({ browser }) => {
  const session = await pages(browser, ['pending.manager.7c', 'disabled.dept.manager.7c'])
  const [pending, disabledDepartment] = session.pages
  try {
    expect((await statistics(pending!)).status).toBe(403)
    expect((await statistics(disabledDepartment!)).status).toBe(403)
  } finally {
    await session.close()
  }
})
