import { expect, test, type Page } from '@playwright/test'

const password = process.env.E2E_USER_PASSWORD ?? ''

async function login(page: Page, username: string) {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('密码').fill(password)
  await page.getByRole('button', { name: '登录' }).click()
  await expect(page).toHaveURL(/\/dashboard$/)
}

async function assertSecureCookies(page: Page) {
  if (process.env.E2E_EXPECT_SECURE_COOKIES !== 'true') return
  const cookies = await page.context().cookies()
  const session = cookies.find(cookie => cookie.name === 'JSESSIONID')
  const csrf = cookies.find(cookie => cookie.name === 'XSRF-TOKEN')
  expect(session).toMatchObject({ secure: true, httpOnly: true, sameSite: 'Lax' })
  expect(csrf).toMatchObject({ secure: true, httpOnly: false, sameSite: 'Lax' })
}

async function logout(page: Page) {
  await page.getByRole('button', { name: '退出' }).click()
  await expect(page).toHaveURL(/\/login$/)
}

async function createProcurement(page: Page, title: string) {
  await page.goto('/applications')
  await page.getByRole('button', { name: '新建申请' }).click()
  await page.getByLabel('申请标题').fill(title)
  await page.getByLabel('采购原因').fill('系统级浏览器验收')
  await page.getByLabel('期望日期').fill('2027-01-15')
  const numbers = page.locator('.el-input-number input')
  await numbers.nth(0).fill('500')
  await page.getByPlaceholder('物品名称').nth(0).fill('键盘')
  await numbers.nth(1).fill('1')
  await page.getByPlaceholder('单位').nth(0).fill('件')
  await numbers.nth(2).fill('120')
  await page.getByPlaceholder('物品名称').nth(1).fill('显示器')
  await numbers.nth(3).fill('1')
  await page.getByPlaceholder('单位').nth(1).fill('台')
  await numbers.nth(4).fill('280')
  await page.getByPlaceholder('供应商').nth(0).fill('供应商 A')
  await numbers.nth(5).fill('400')
  await page.locator('.el-date-editor input').nth(1).fill('2027-01-10')
  await page.getByPlaceholder('选择说明').nth(0).fill('最低报价')
  await page.getByPlaceholder('采购链接').nth(0).fill('https://example.test/quote-a')
  await page.getByPlaceholder('供应商').nth(1).fill('供应商 B')
  await numbers.nth(6).fill('420')
  await page.locator('.el-date-editor input').nth(2).fill('2027-01-10')
  await page.getByPlaceholder('选择说明').nth(1).fill('备选报价')
  await page.getByPlaceholder('采购链接').nth(1).fill('https://example.test/quote-b')
  const quoteImage = { name: 'synthetic-quote.png', mimeType: 'image/png', buffer: Buffer.from(
    'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
    'base64',
  ) }
  for (let index = 0; index < 2; index += 1) {
    const quoteRow = page.getByPlaceholder('供应商').nth(index)
      .locator('xpath=ancestor::div[contains(@class,"repeat-row")]')
    await quoteRow.locator('input[type=file]').setInputFiles(quoteImage)
    await expect(quoteRow.getByText('synthetic-quote.png')).toBeVisible()
  }
  let submits = 0
  page.on('request', request => {
    if (request.method() === 'POST' && request.url().includes('/submit')) submits += 1
  })
  const submit = page.getByRole('button', { name: '保存并提交' })
  await submit.evaluate((button: HTMLButtonElement) => {
    button.click()
    button.click()
  })
  await expect(page).toHaveURL(/\/applications\/\d+$/)
  expect(submits).toBe(1)
  return Number(page.url().split('/').pop())
}

async function approveCurrent(page: Page, action: '通过' | '驳回', opinion: string) {
  await page.getByPlaceholder('填写审批意见').fill(opinion)
  await page.getByRole('button', { name: action, exact: true }).click()
  await page.getByRole('dialog').getByRole('button', { name: '确认', exact: true }).click()
  await expect(page.getByText('审批结果已保存')).toBeVisible()
  await page.getByRole('dialog').getByRole('button', { name: '确认', exact: true }).click()
}

test.beforeEach(() => expect(password.length).toBeGreaterThanOrEqual(12))

test('administrator approves a pending identity through the management UI', async ({ page }) => {
  const suffix=Date.now(),username=`admin.review.${suffix}`
  await page.goto('/register')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('姓名').fill('管理审核验收用户')
  await page.getByLabel('邮箱').fill(`${username}@example.test`)
  await page.getByLabel('申请部门').click({force:true});await page.locator('.el-select-dropdown__item').first().click()
  await page.getByLabel('申请身份').click({force:true});await page.getByRole('option',{name:/财务审批人/}).click()
  await page.getByLabel('密码',{exact:true}).fill(password);await page.getByLabel('确认密码').fill(password)
  await page.getByRole('button',{name:'提交注册申请'}).click();await expect(page.getByText('注册申请已提交')).toBeVisible()
  await page.getByRole('button',{name:'前往登录'}).click()
  await page.getByLabel('用户名').fill('admin.demo');await page.getByLabel('密码').fill(password);await page.getByRole('button',{name:'登录'}).click()
  await expect(page.getByRole('link',{name:/身份审核，\d+ 项待处理/})).toBeVisible()
  await page.getByRole('link',{name:'身份审核'}).click();await expect(page).toHaveURL(/\/admin\/identity-reviews$/)
  await page.getByPlaceholder('用户名、姓名或邮箱').fill(username);await page.getByRole('button',{name:'查询'}).click()
  await expect(page.getByText(username)).toBeVisible();await page.getByRole('row').filter({hasText:username}).getByRole('link',{name:'审核详情'}).click()
  await expect(page.getByText('财务审批人',{exact:true})).toBeVisible()
  await page.getByPlaceholder('批准时可选；拒绝时必须填写具体原因…').fill('浏览器管理员审核通过');await page.getByRole('button',{name:'批准部门与身份'}).click()
  await page.getByRole('dialog').getByRole('button',{name:'确认',exact:true}).click()
  await page.getByRole('dialog').getByRole('button',{name:'确认',exact:true}).click()
  await expect(page.getByText('已批准',{exact:true})).toBeVisible();await logout(page)
  await login(page,username);await expect(page.getByRole('link',{name:'我的申请'})).toBeVisible()
  await page.goto('/profile');await expect(page.getByText('FINANCE_APPROVER')).toBeVisible()
})

test('registration creates a restricted pending account with editable profile', async ({ page }) => {
  test.setTimeout(45_000)
  const suffix=Date.now();const username=`pending.${suffix}`;const email=`pending.${suffix}@example.test`
  await page.goto('/register')
  await expect(page.getByLabel('申请部门')).toBeVisible()
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('姓名').fill('待确认用户')
  await page.getByLabel('邮箱').fill(email)
  await page.getByLabel('申请部门').click({force:true});await page.locator('.el-select-dropdown__item').first().click()
  await expect(page.getByLabel('申请身份')).toHaveValue('EMPLOYEE')
  await page.getByLabel('密码', { exact: true }).fill('Pending-Password-1')
  await page.getByLabel('确认密码').fill('Pending-Password-1')
  await page.getByRole('button',{name:'提交注册申请'}).click()
  await expect(page.getByText('注册申请已提交')).toBeVisible()
  const registrationTamperStatus=await page.evaluate(async()=>{
    const token=decodeURIComponent(document.cookie.split('; ').find(v=>v.startsWith('XSRF-TOKEN='))?.split('=')[1]||'')
    return (await fetch('/api/auth/register',{method:'POST',credentials:'include',headers:{'Content-Type':'application/json','X-XSRF-TOKEN':token},body:JSON.stringify({username:`elevate.${Date.now()}`,fullName:'Elevate',email:`elevate.${Date.now()}@example.test`,password:'Pending-Password-1',requestedDepartmentId:1,status:'ACTIVE'})})).status
  })
  expect(registrationTamperStatus).toBe(422)
  await page.getByRole('button',{name:'前往登录'}).click()
  await page.getByLabel('用户名').fill(username);await page.getByLabel('密码').fill('Pending-Password-1')
  await page.getByRole('button',{name:'登录'}).click();await expect(page).toHaveURL(/\/profile$/)
  await expect(page.getByText('账号正在等待管理员确认')).toBeVisible()
  await expect(page.getByText('待确认用户')).toBeVisible()
  const profileTamperStatus=await page.evaluate(async()=>{const token=decodeURIComponent(document.cookie.split('; ').find(v=>v.startsWith('XSRF-TOKEN='))?.split('=')[1]||'');return (await fetch('/api/auth/me',{method:'PATCH',credentials:'include',headers:{'Content-Type':'application/json','X-XSRF-TOKEN':token},body:JSON.stringify({status:'ACTIVE'})})).status})
  expect(profileTamperStatus).toBe(422)
  await page.goto('/applications');await expect(page).toHaveURL(/\/profile$/)
  await page.getByLabel('姓名').fill('待确认用户已修改');await page.getByRole('button',{name:'保存'}).click()
  await expect(page.getByText('个人资料已保存')).toBeVisible();await expect(page).toHaveURL(/\/profile$/)
})

test('protected routes, CSRF, procurement approval and rejection', async ({ page, context }) => {
  await page.goto('/tasks')
  await expect(page).toHaveURL(/\/login\?redirect=/)

  await login(page, 'employee.rd')
  await page.goto('/profile');await page.getByLabel('姓名').fill('研发员工 E2E');await page.getByRole('button',{name:'保存'}).click();await expect(page.getByText('个人资料已保存')).toBeVisible();await page.goto('/applications')
  await assertSecureCookies(page)
  const csrfStatus = await page.evaluate(async () => (await fetch('/api/applications/procurement', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}', credentials: 'include',
  })).status)
  expect(csrfStatus).toBe(403)

  const approvedTitle = `浏览器通过-${Date.now()}`
  const approvedId = await createProcurement(page, approvedTitle)
  await expect(page.getByText('IN_APPROVAL').first()).toBeVisible()
  await expect(page.getByText('处理当前待办')).toHaveCount(0)
  await logout(page)

  await login(page, 'employee.marketing')
  await page.goto(`/applications/${approvedId}`)
  await expect(page.getByRole('alert')).toContainText('application is not visible to the current user')
  await logout(page)

  await login(page, 'manager.rd')
  await page.goto('/tasks')
  await page.getByRole('row').filter({ hasText: approvedTitle }).getByRole('link', { name: '查看并处理' }).click()
  await approveCurrent(page, '通过', '部门浏览器验收通过')
  await logout(page)

  await login(page, 'finance.approver')
  await page.goto('/tasks')
  await page.getByRole('row').filter({ hasText: approvedTitle }).getByRole('link', { name: '查看并处理' }).click()
  await approveCurrent(page, '通过', '财务浏览器验收通过')
  await logout(page)

  await login(page, 'employee.rd')
  await page.goto(`/applications/${approvedId}`)
  await expect(page.getByText('APPROVED').first()).toBeVisible()
  await expect(page.getByText('部门浏览器验收通过', { exact: true })).toBeVisible()
  await expect(page.getByText('财务浏览器验收通过', { exact: true })).toBeVisible()

  const rejectedId = await createProcurement(page, `浏览器驳回-${Date.now()}`)
  await logout(page)
  await login(page, 'manager.rd')
  await page.goto(`/applications/${rejectedId}`)
  await approveCurrent(page, '驳回', '浏览器验收驳回意见')
  await logout(page)
  await login(page, 'employee.rd')
  await page.goto(`/applications/${rejectedId}`)
  await expect(page.getByText('REJECTED').first()).toBeVisible()
  await expect(page.getByText('浏览器验收驳回意见', { exact: true })).toBeVisible()

  await logout(page)
  await page.goto(`/applications/${approvedId}`)
  await expect(page).toHaveURL(/\/login\?redirect=/)
  await context.clearCookies()
})

test('two-node published template activates frozen assignees in order', async ({ page }) => {
  await login(page, 'employee.rd')
  await page.getByRole('button', { name: '新建申请' }).click()
  await page.getByRole('radio', { name: '自定义流程' }).click()
  await page.getByLabel('事项日期').fill('2027-01-15')
  await page.getByLabel('事项日期').press('Enter')
  await page.getByLabel('申请标题').fill(`浏览器自定义-${Date.now()}`)
  await page.getByText('请选择', { exact: true }).click()
  await page.getByText(/验收双节点模板/).click()
  await page.getByLabel('用途').fill('真实浏览器双节点验收')
  await page.getByRole('button', { name: '保存并提交' }).click()
  await expect(page).toHaveURL(/\/applications\/\d+$/)
  const id = Number(page.url().split('/').pop())
  await logout(page)

  await login(page, 'finance.approver')
  await page.goto(`/applications/${id}`)
  await expect(page.getByText('处理当前待办')).toHaveCount(0)
  await logout(page)

  await login(page, 'manager.rd')
  await page.goto(`/applications/${id}`)
  await approveCurrent(page, '通过', '自定义首节点通过')
  await logout(page)

  await login(page, 'finance.approver')
  await page.goto(`/applications/${id}`)
  await approveCurrent(page, '通过', '自定义第二节点通过')
  await logout(page)

  await login(page, 'employee.rd')
  await page.goto(`/applications/${id}`)
  await expect(page.getByText('APPROVED').first()).toBeVisible()
  await expect(page.getByText('真实浏览器双节点验收')).toBeVisible()
  await expect(page.getByText('自定义首节点通过', { exact: true })).toBeVisible()
  await expect(page.getByText('自定义第二节点通过', { exact: true })).toBeVisible()
})

test('network failure keeps server state and displays a recoverable error', async ({ page }) => {
  await login(page, 'employee.rd')
  const mineRequest = /\/api\/applications\/mine(?:\?|$)/
  await page.route(mineRequest, route => route.abort('failed'))
  await page.goto('/applications')
  await expect(page.getByRole('alert')).toBeVisible()
  await page.unroute(mineRequest)
  await page.reload()
  await expect(page.getByRole('button', { name: '新建申请' })).toBeVisible()
})
