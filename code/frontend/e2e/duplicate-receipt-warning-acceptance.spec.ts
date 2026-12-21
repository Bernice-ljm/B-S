import { expect, test, type Page } from '@playwright/test'

const password = process.env.E2E_USER_PASSWORD ?? ''
const pngBytes = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
  'base64',
)

async function login(page: Page, username: string): Promise<void> {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('密码').fill(password)
  await page.getByRole('button', { name: '登录' }).click()
  await expect(page).toHaveURL(/\/applications$/)
}

async function logout(page: Page): Promise<void> {
  await page.getByRole('button', { name: '退出' }).click()
  await expect(page).toHaveURL(/\/login$/)
}

async function createReimbursement(
  page: Page,
  title: string,
  receiptNo: string,
  fileName: string,
): Promise<number> {
  await page.goto('/applications/new')
  await page.getByRole('radio', { name: '报销申请' }).click()
  await page.getByLabel('申请标题').fill(title)
  await page.getByLabel('报销说明').fill('跨申请重复票据非阻断预警浏览器验收')

  for (let index = 0; index < 3; index += 1) {
    await page.getByRole('button', { name: '添加费用' }).click()
    const card = page.locator('.expense-card').nth(index)
    await card.locator('.el-date-editor input').fill('2026-12-16')
    await card.getByRole('spinbutton', { name: '费用金额（元）' }).fill(String(index + 1))
    await card.getByPlaceholder('费用用途说明').fill(`票据预警验收费用-${index + 1}`)
    if (index === 0) {
      await card.locator('input[type=file]').setInputFiles({
        name: fileName,
        mimeType: 'image/png',
        buffer: pngBytes,
      })
      await expect(page.getByText('附件已安全上传')).toBeVisible()
      await card.getByPlaceholder('票据号码（可选）').fill(receiptNo)
    } else {
      await card.locator('label.el-checkbox').filter({ hasText: '无票例外' }).click()
      await card.getByPlaceholder('请说明无法提供票据的原因').fill(`浏览器验收无票说明-${index + 1}`)
    }
  }

  await page.getByRole('button', { name: '保存并提交' }).click()
  await expect(page).toHaveURL(/\/applications\/\d+$/)
  await expect(page.getByText('IN_APPROVAL').first()).toBeVisible()
  return Number(page.url().split('/').pop())
}

async function openPendingByTitle(page: Page, title: string): Promise<void> {
  await page.goto('/tasks/pending')
  const response = page.waitForResponse(value => {
    const url = new URL(value.url())
    return url.pathname === '/api/workflow/tasks/pending' && url.searchParams.get('keyword') === title
  })
  await page.getByPlaceholder('申请编号或标题').fill(title)
  await page.getByRole('button', { name: '查询' }).click()
  expect((await response).status()).toBe(200)
  await page.getByRole('row').filter({ hasText: title })
    .getByRole('link', { name: '查看并处理' }).click()
}

async function approveCurrent(page: Page, opinion: string): Promise<void> {
  await page.getByPlaceholder('填写审批意见').fill(opinion)
  await page.getByRole('button', { name: '通过', exact: true }).click()
  await page.getByRole('dialog').getByRole('button', { name: '确认', exact: true }).click()
  await expect(page.getByText('审批结果已保存')).toBeVisible()
  await page.getByRole('dialog').getByRole('button', { name: '确认', exact: true }).click()
}

test.beforeEach(() => expect(password.length).toBeGreaterThanOrEqual(12))

test('real Chrome shows a minimized non-blocking warning and preserves authorization', async ({ page }) => {
  const suffix = Date.now().toString(36)
  const receiptNo = `E2E-${suffix}`
  const candidateTitle = `跨部门票据候选-${suffix}`
  const currentTitle = `当前票据预警-${suffix}`

  await login(page, 'employee.marketing')
  await createReimbursement(page, candidateTitle, receiptNo, `candidate-${suffix}.png`)
  await logout(page)

  await login(page, 'employee.rd')
  const currentId = await createReimbursement(page, currentTitle, receiptNo, `current-${suffix}.png`)

  const detailsPromise = page.waitForResponse(response =>
    new URL(response.url()).pathname === `/api/applications/${currentId}` && response.status() === 200,
  )
  await page.reload()
  const detailsResponse = await detailsPromise
  const detailsText = await detailsResponse.text()
  expect(detailsText).not.toContain(candidateTitle)
  const details = JSON.parse(detailsText) as {
    reimbursement: { duplicateReceiptCheck: {
      available: boolean
      warnings: Array<{
        matchReasons: string[]
        candidateApplicationCount: number
        candidates: Array<Record<string, unknown>>
      }>
    } }
  }
  const check = details.reimbursement.duplicateReceiptCheck
  expect(check.available).toBe(true)
  expect(check.warnings).toHaveLength(1)
  expect(check.warnings[0]!.matchReasons).toEqual(['RECEIPT_NO_MATCH', 'FILE_HASH_MATCH'])
  expect(check.warnings[0]!.candidateApplicationCount).toBe(1)
  expect(check.warnings[0]!.candidates[0]).toMatchObject({
    status: 'IN_APPROVAL',
    matchReasons: ['RECEIPT_NO_MATCH', 'FILE_HASH_MATCH'],
  })
  expect(check.warnings[0]!.candidates[0]).not.toHaveProperty('applicationId')
  expect(check.warnings[0]!.candidates[0]).not.toHaveProperty('attachmentId')
  expect(check.warnings[0]!.candidates[0]).not.toHaveProperty('applicantName')
  expect(check.warnings[0]!.candidates[0]).not.toHaveProperty('departmentName')
  expect(check.warnings[0]!.candidates[0]).not.toHaveProperty('downloadUrl')

  await expect(page.getByText('发现可能匹配的历史票据')).toBeVisible()
  await expect(page.getByText(/不代表已经确认重复报销或欺诈/)).toBeVisible()
  await expect(page.getByText(/票据号码相同、上传文件字节相同（SHA-256）/)).toBeVisible()
  await expect(page.getByText(/涉及 1 个审批中或已通过的候选申请/)).toBeVisible()
  await logout(page)

  await login(page, 'employee.marketing')
  const forbidden = await page.evaluate(async id => (await fetch(`/api/applications/${id}`)).status, currentId)
  expect(forbidden).toBe(403)
  await page.goto(`/applications/${currentId}`)
  await expect(page.getByText('发现可能匹配的历史票据')).toHaveCount(0)
  await logout(page)

  await login(page, 'manager.rd')
  await openPendingByTitle(page, currentTitle)
  await expect(page.getByText('发现可能匹配的历史票据')).toBeVisible()
  await approveCurrent(page, '部门审批确认，预警不阻断流转')
  await logout(page)

  await login(page, 'finance.approver')
  await openPendingByTitle(page, currentTitle)
  await expect(page.getByText('发现可能匹配的历史票据')).toBeVisible()
  await expect(page.getByText(/需要由有权限的财务人员进一步核实/)).toBeVisible()
  await approveCurrent(page, '财务已核实候选依据，批准本次报销')
  await expect(page.getByText('APPROVED').first()).toBeVisible()
})
