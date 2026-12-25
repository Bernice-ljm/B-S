import { expect, test, type Page } from '@playwright/test'

const password = process.env.E2E_USER_PASSWORD ?? ''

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

async function createCustomApplication(page: Page, title: string): Promise<number> {
  await page.goto('/applications')
  await page.getByRole('button', { name: '新建申请' }).click()
  await page.getByRole('radio', { name: '自定义流程' }).click()
  await page.getByLabel('事项日期').fill('2027-01-15')
  await page.getByLabel('事项日期').press('Enter')
  await page.getByLabel('申请标题').fill(title)
  await page.getByText('请选择', { exact: true }).click()
  await page.getByText(/验收双节点模板/).click()
  await page.getByLabel('用途').fill(`${title}的真实流程快照`)
  await page.getByRole('button', { name: '保存并提交' }).click()
  await expect(page).toHaveURL(/\/applications\/\d+$/)
  return Number(page.url().split('/').pop())
}

async function openAcceptanceTemplate(page: Page) {
  await page.goto('/admin/workflow-templates')
  await page.getByText('验收双节点模板', { exact: true }).click()
  await expect(page.getByTestId('workflow-flow-preview').first()).toBeVisible()
}

test.beforeEach(() => expect(password.length).toBeGreaterThanOrEqual(12))

test('draft reorder persists while published and existing-instance snapshots remain protected', async ({ page }) => {
  test.setTimeout(120_000)
  const suffix = Date.now()

  await login(page, 'admin.demo')
  await openAcceptanceTemplate(page)
  await expect(page.getByText('只读版本')).toBeVisible()
  await expect(page.getByRole('button', { name: '保存草稿' })).toHaveCount(0)

  await page.getByRole('button', { name: '创建新版本' }).click()
  await expect(page.getByText('草稿可编辑')).toBeVisible()
  const templateForm = page.locator('.template-form')
  await templateForm.locator('.el-select').first().click()
  await page.getByRole('option', { name: '指定部门' }).click()
  await templateForm.locator('.el-select').nth(1).click()
  await page.getByRole('option', { name: '研发部' }).click()
  const preview = page.getByTestId('workflow-flow-preview').first()
  await expect(preview.locator('.flow-node strong')).toHaveText(['部门负责人审批', '财务指定审批'])
  await preview.locator('.flow-node').nth(1).click()
  await page.getByRole('button', { name: '上移节点 2', exact: true }).click()
  await expect(preview.locator('.flow-node strong')).toHaveText(['财务指定审批', '部门负责人审批'])

  const saveResponse = page.waitForResponse(response =>
    response.request().method() === 'PUT'
      && /\/api\/admin\/workflow-templates\/\d+\/versions\/\d+$/.test(new URL(response.url()).pathname),
  )
  await page.getByRole('button', { name: '保存草稿' }).click()
  const saved = await saveResponse
  expect(saved.status()).toBe(200)
  const savedTemplate = await saved.json() as { versions: Array<{ status: string; nodes: Array<{ nodeName: string; dutyKey: string; assigneeRule: string }> }> }
  const savedDraft = savedTemplate.versions.find(version => version.status === 'DRAFT')
  expect(savedDraft?.nodes.map(node => node.nodeName)).toEqual(['财务指定审批', '部门负责人审批'])
  expect(savedDraft?.nodes[0]?.dutyKey).toBe('DIRECT_USER')
  expect(JSON.parse(savedDraft?.nodes[0]?.assigneeRule ?? '{}')).toMatchObject({ type: 'DIRECT_USER', userId: 6 })

  await page.reload()
  await page.getByText('验收双节点模板', { exact: true }).click()
  await expect(page.getByTestId('workflow-flow-preview').first().locator('.flow-node strong')).toHaveText(['财务指定审批', '部门负责人审批'])
  await logout(page)

  await login(page, 'employee.rd')
  const oldApplicationId = await createCustomApplication(page, `可视化旧实例-${suffix}`)
  await expect(page.getByText('部门负责人审批', { exact: true }).first()).toBeVisible()
  await logout(page)

  await login(page, 'admin.demo')
  await openAcceptanceTemplate(page)
  await expect(page.getByText('草稿可编辑')).toBeVisible()
  await page.getByRole('button', { name: '发布前预览' }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('版本：v2')
  await expect(dialog.locator('.flow-node strong')).toHaveText(['财务指定审批', '部门负责人审批'])
  const publishResponse = page.waitForResponse(response =>
    response.request().method() === 'POST' && /\/publish$/.test(new URL(response.url()).pathname),
  )
  await dialog.getByRole('button', { name: '确认发布' }).click()
  expect((await publishResponse).status()).toBe(200)
  await expect(page.getByText('只读版本')).toBeVisible()
  await expect(page.getByRole('button', { name: '保存草稿' })).toHaveCount(0)

  await page.getByRole('button', { name: '创建新版本' }).click()
  await expect(page.getByText('草稿可编辑')).toBeVisible()
  await expect(page.getByRole('button', { name: '保存草稿' })).toBeVisible()
  await page.getByRole('button', { name: '停用' }).click()
  await expect(page.getByText('模板已停用')).toBeVisible()
  await page.getByRole('button', { name: '启用' }).click()
  await expect(page.getByText('模板已启用')).toBeVisible()
  await logout(page)

  await login(page, 'employee.rd')
  await page.goto(`/applications/${oldApplicationId}`)
  await expect(page.getByText('部门负责人审批', { exact: true }).first()).toBeVisible()
  const newApplicationId = await createCustomApplication(page, `可视化新实例-${suffix}`)
  await expect(page.getByText('财务指定审批', { exact: true }).first()).toBeVisible()
  expect(newApplicationId).not.toBe(oldApplicationId)
})
