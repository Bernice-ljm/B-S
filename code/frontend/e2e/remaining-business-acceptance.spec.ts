import { expect, test, type Download, type Page } from '@playwright/test'

const password = process.env.E2E_USER_PASSWORD ?? ''
const pngBytes = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
  'base64',
)

function localDateDaysAgo(days: number): string {
  const value = new Date()
  value.setDate(value.getDate() - days)
  const year = value.getFullYear()
  const month = String(value.getMonth() + 1).padStart(2, '0')
  const day = String(value.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

async function login(page: Page, username: string) {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('密码').fill(password)
  await page.getByRole('button', { name: '登录' }).click()
  await expect(page).toHaveURL(/\/applications$/)
}

async function logout(page: Page) {
  await page.getByRole('button', { name: '退出' }).click()
  await expect(page).toHaveURL(/\/login$/)
}

async function approveByTitle(page: Page, username: string, title: string, opinion: string) {
  await login(page, username)
  await page.goto('/tasks/pending')
  const response = page.waitForResponse(response => {
    const url = new URL(response.url())
    return url.pathname === '/api/workflow/tasks/pending' && url.searchParams.get('keyword') === title
  })
  await page.getByPlaceholder('申请编号或标题').fill(title)
  await page.getByRole('button', { name: '查询' }).click()
  expect((await response).status()).toBe(200)
  await page.getByRole('row').filter({ hasText: title }).getByRole('link', { name: '查看并处理' }).click()
  await page.getByPlaceholder('填写审批意见').fill(opinion)
  await page.getByRole('button', { name: '通过', exact: true }).click()
  await page.getByRole('dialog').getByRole('button', { name: '确认', exact: true }).click()
  await expect(page.getByText('审批结果已保存')).toBeVisible()
  await page.getByRole('dialog').getByRole('button', { name: '确认', exact: true }).click()
  await logout(page)
}

async function uploadTwoTravelFiles(page: Page) {
  const picker = page.locator('.el-form-item').filter({ hasText: '差旅附件' }).locator('input[type=file]')
  await picker.setInputFiles({ name: 'travel-proof-a.png', mimeType: 'image/png', buffer: pngBytes })
  await expect(page.getByText('附件已安全上传')).toBeVisible()
  await picker.setInputFiles({ name: 'travel-proof-b.png', mimeType: 'image/png', buffer: pngBytes })
  await expect(page.getByText('travel-proof-a.png')).toBeVisible()
  await expect(page.getByText('travel-proof-b.png')).toBeVisible()
}

async function readDownload(download: Download): Promise<Buffer> {
  const stream = await download.createReadStream()
  const chunks: Buffer[] = []
  for await (const chunk of stream) chunks.push(Buffer.from(chunk))
  return Buffer.concat(chunks)
}

async function createTravel(page: Page, title: string): Promise<number> {
  await page.goto('/applications/new')
  await page.getByRole('radio', { name: '差旅申请' }).click()
  await page.getByLabel('申请标题').fill(title)
  await page.getByLabel('出差事由与必要安排').fill('课程项目差旅与报销浏览器验收')
  await page.getByLabel('出发地点').fill('杭州')
  await page.getByLabel('目的地').fill('上海')
  await page.getByLabel('出发时间').fill(`${localDateDaysAgo(4)}T09:00:00`)
  await page.getByLabel('返程时间').fill(`${localDateDaysAgo(2)}T18:00:00`)
  await page.locator('.el-form-item').filter({ hasText: '交通方式' }).locator('.el-select').click()
  await page.getByRole('option', { name: '铁路' }).click()
  await page.getByRole('spinbutton', { name: '费用预算（元）' }).fill('1200.45')
  await page.getByRole('button', { name: '添加同行人' }).click()
  await page.getByPlaceholder('同行人姓名').fill('课程验收同行人')
  await uploadTwoTravelFiles(page)
  await page.getByRole('button', { name: '保存并提交' }).click()
  await expect(page).toHaveURL(/\/applications\/\d+$/)
  await expect(page.getByText('IN_APPROVAL').first()).toBeVisible()
  return Number(page.url().split('/').pop())
}

async function createReimbursement(page: Page, title: string, sourceTitle: string): Promise<number> {
  await page.goto('/applications/new')
  await page.getByRole('radio', { name: '报销申请' }).click()
  await page.getByLabel('申请标题').fill(title)
  await page.getByLabel('报销说明').fill('差旅完成后的课程项目报销验收')
  await page.locator('.el-form-item').filter({ hasText: '关联已批准申请（可选）' }).locator('.el-select').click()
  await page.getByRole('option', { name: new RegExp(sourceTitle) }).click()
  for (let index = 0; index < 3; index += 1) {
    await page.getByRole('button', { name: '添加费用' }).click()
    const card = page.locator('.expense-card').nth(index)
    await card.locator('.el-date-editor input').fill(localDateDaysAgo(3))
    await card.getByRole('spinbutton', { name: '费用金额（元）' }).fill(String((index + 1) * 100))
    await card.getByPlaceholder('费用用途说明').fill(`课程验收费用-${index + 1}`)
    await card.locator('label.el-checkbox').filter({ hasText: '无票例外' }).click()
    await card.getByPlaceholder('请说明无法提供票据的原因').fill(`电子行程无纸质票据-${index + 1}`)
  }
  await expect(page.getByText('当前合计 ¥ 600.00')).toBeVisible()
  await page.getByRole('button', { name: '保存并提交' }).click()
  await expect(page).toHaveURL(/\/applications\/\d+$/)
  await expect(page.getByText('IN_APPROVAL').first()).toBeVisible()
  return Number(page.url().split('/').pop())
}

test.beforeEach(() => expect(password.length).toBeGreaterThanOrEqual(12))

test('travel to reimbursement, attachments, notifications and authorization isolation', async ({ page }) => {
  const suffix = Date.now()
  const travelTitle = `差旅报销验收-${suffix}`
  const reimbursementTitle = `关联报销验收-${suffix}`

  await login(page, 'employee.rd')
  const travelId = await createTravel(page, travelTitle)
  const travelDetails = await page.evaluate(async id => (await fetch(`/api/applications/${id}`)).json(), travelId)
  const attachmentIds = (travelDetails.attachments as Array<{ id: number }>).map(item => item.id)
  expect(attachmentIds).toHaveLength(2)
  await logout(page)

  await approveByTitle(page, 'manager.rd', travelTitle, '差旅部门审批通过')

  await login(page, 'employee.rd')
  await page.goto(`/applications/${travelId}`)
  await expect(page.getByText('APPROVED').first()).toBeVisible()
  await expect(page.getByText('课程项目差旅与报销浏览器验收')).toBeVisible()
  await expect(page.getByText('课程验收同行人')).toBeVisible()
  const downloadPromise = page.waitForEvent('download')
  await page.getByRole('button', { name: 'travel-proof-a.png' }).click()
  const download = await downloadPromise
  expect(download.suggestedFilename()).toBe('travel-proof-a.png')
  expect(await readDownload(download)).toEqual(pngBytes)
  await logout(page)

  await login(page, 'employee.marketing')
  const forbidden = await page.evaluate(async ({ applicationId, attachmentId }) => {
    const details = await fetch(`/api/applications/${applicationId}`)
    const content = await fetch(`/api/attachments/${attachmentId}/content`)
    const token = decodeURIComponent(document.cookie.split('; ').find(value => value.startsWith('XSRF-TOKEN='))!.split('=')[1]!)
    const bind = await fetch(`/api/applications/${applicationId}/attachments`, {
      method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': token },
      body: JSON.stringify({ attachmentId, purpose: 'APPLICATION', quoteId: null, fieldId: null, sequenceNo: 1 }),
    })
    return { details: details.status, content: content.status, bind: bind.status }
  }, { applicationId: travelId, attachmentId: attachmentIds[0] })
  // Attachment downloads deliberately use 404 for unauthorized callers to avoid resource enumeration.
  expect(forbidden).toEqual({ details: 403, content: 404, bind: 403 })
  await page.goto('/notifications')
  await expect(page.getByText(travelTitle)).toHaveCount(0)
  await logout(page)

  await login(page, 'employee.rd')
  await page.goto('/notifications')
  const notice = page.locator('article.notice').filter({ hasText: travelTitle }).first()
  await expect(notice).toBeVisible()
  await notice.getByRole('button', { name: '标为已读' }).click()
  await page.locator('.toolbar .el-select').first().click()
  await page.getByRole('option', { name: '已读' }).click()
  await expect(page.getByText(travelTitle).first()).toBeVisible()
  await page.reload()
  await expect(page.getByText(travelTitle).first()).toBeVisible()

  const reimbursementId = await createReimbursement(page, reimbursementTitle, travelTitle)
  await logout(page)
  await approveByTitle(page, 'manager.rd', reimbursementTitle, '报销部门审批通过')
  await approveByTitle(page, 'finance.approver', reimbursementTitle, '报销财务审批通过')

  await login(page, 'employee.rd')
  await page.goto(`/applications/${reimbursementId}`)
  await expect(page.getByText('APPROVED').first()).toBeVisible()
  await expect(page.getByText(travelTitle)).toBeVisible()
  await expect(page.getByText('课程验收费用-1')).toBeVisible()
  await expect(page.getByText('电子行程无纸质票据-3')).toBeVisible()
  await expect(page.getByText('¥ 600.00', { exact: true })).toBeVisible()
  await page.goto('/notifications')
  await expect(page.locator('article.notice').filter({ hasText: reimbursementTitle }).first()).toBeVisible()
  await page.getByRole('button', { name: '全部标为已读' }).click()
  await expect(page.getByText(/已将 \d+ 条通知标为已读/)).toBeVisible()
  await page.reload()
  await expect(page.getByRole('button', { name: '全部标为已读' })).toBeDisabled()
})

test('server-side workbench filtering, pagination and statistics authorization', async ({ page }) => {
  const suffix = Date.now()
  await login(page, 'employee.rd')
  await page.goto('/applications')

  const created = await page.evaluate(async seed => {
    const token = decodeURIComponent(document.cookie.split('; ').find(value => value.startsWith('XSRF-TOKEN='))!.split('=')[1]!)
    const statuses: number[] = []
    for (let index = 0; index < 11; index += 1) {
      const response = await fetch('/api/applications/travel', {
        method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': token },
        body: JSON.stringify({ title: `分页差旅-${seed}-${index}`, remarks: null, purpose: '分页服务端验收',
          origin: '杭州', destination: '上海', startAt: '2027-04-01T09:00:00', endAt: '2027-04-02T18:00:00',
          budgetMinor: 10000, transportMode: 'RAIL', transportModeNote: null, companions: [], attachmentIds: [] }),
      })
      statuses.push(response.status)
    }
    return statuses
  }, suffix)
  expect(created).toEqual(Array(11).fill(201))

  await page.reload()
  const pageSizeResponse = page.waitForResponse(response => {
    const url = new URL(response.url())
    return url.pathname === '/api/applications/mine' && url.searchParams.get('size') === '10'
  })
  await page.locator('.el-pagination .el-select').click()
  await page.getByRole('option', { name: '10/page' }).click()
  expect((await pageSizeResponse).status()).toBe(200)
  const secondPageResponse = page.waitForResponse(response => {
    const url = new URL(response.url())
    return url.pathname === '/api/applications/mine' && url.searchParams.get('page') === '1'
  })
  await page.getByRole('button', { name: 'Go to next page' }).click()
  expect((await secondPageResponse).status()).toBe(200)

  const filteredResponse = page.waitForResponse(response => {
    const url = new URL(response.url())
    return url.pathname === '/api/applications/mine' && url.searchParams.get('page') === '0'
      && url.searchParams.get('applicationType') === 'TRAVEL' && url.searchParams.get('keyword') === `分页差旅-${suffix}`
  })
  await page.getByPlaceholder('申请编号或标题').fill(`分页差旅-${suffix}`)
  await page.locator('.filters .el-select').nth(1).click()
  await page.getByRole('option', { name: '差旅' }).click()
  const filtered = await filteredResponse
  expect(filtered.status()).toBe(200)
  const filteredPage = await filtered.json() as {
    total: number
    items: Array<{ title: string; applicationType: string }>
  }
  expect(filteredPage.total).toBe(11)
  expect(filteredPage.items).toHaveLength(10)
  expect(filteredPage.items.every(item => item.applicationType === 'TRAVEL')).toBe(true)
  expect(filteredPage.items.every(item => item.title.includes(`分页差旅-${suffix}`))).toBe(true)
  await expect(page.getByText(filteredPage.items[0]!.title)).toBeVisible()

  const emptyResponse = page.waitForResponse(response => new URL(response.url()).searchParams.get('keyword') === '绝不存在的申请')
  await page.getByPlaceholder('申请编号或标题').fill('绝不存在的申请')
  await page.getByRole('button', { name: '查询' }).click()
  expect((await emptyResponse).status()).toBe(200)
  await expect(page.getByText('暂无符合条件的申请')).toBeVisible()

  const personalResponsePromise = page.waitForResponse(response => new URL(response.url()).pathname === '/api/statistics/me')
  await page.goto('/statistics/me')
  const personalResponse = await personalResponsePromise
  expect(personalResponse.status()).toBe(200)
  const personal = await personalResponse.json()
  await expect(page.locator('.metric-card').filter({ hasText: '申请总数' }).locator('strong')).toHaveText(String(personal.applications.total))
  const denied = await page.evaluate(async () => (await fetch('/api/admin/statistics')).status)
  expect(denied).toBe(403)
  await page.goto('/admin/statistics')
  await expect(page).toHaveURL(/\/applications$/)
  await logout(page)

  await login(page, 'manager.rd')
  await page.goto('/tasks/completed')
  const handledResponse = page.waitForResponse(response => {
    const url = new URL(response.url())
    return url.pathname === '/api/workflow/tasks/completed' && url.searchParams.get('result') === 'APPROVED'
  })
  await page.locator('.filters .el-select').nth(1).click()
  await page.getByRole('option', { name: '通过' }).click()
  expect((await handledResponse).status()).toBe(200)
  await expect(page.getByRole('heading', { name: '我的已办' })).toBeVisible()
  await logout(page)

  await login(page, 'admin.demo')
  const adminResponsePromise = page.waitForResponse(response => new URL(response.url()).pathname === '/api/admin/statistics')
  await page.goto('/admin/statistics')
  const adminResponse = await adminResponsePromise
  expect(adminResponse.status()).toBe(200)
  const admin = await adminResponse.json()
  await expect(page.locator('.metric-card').filter({ hasText: '申请总数' }).locator('strong')).toHaveText(String(admin.applications.total))
  await expect(page.getByText('采购').first()).toBeVisible()
  await expect(page.getByText('差旅').first()).toBeVisible()
  await expect(page.getByText('报销').first()).toBeVisible()
})
