import { expect, test, type Page } from '@playwright/test'

const password = process.env.E2E_USER_PASSWORD ?? ''

async function login(page:Page, username:string) {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('密码').fill(password)
  await page.getByRole('button',{name:'登录'}).click()
  await expect(page).toHaveURL(/\/applications$/)
}

async function logout(page:Page) {
  await page.getByRole('button',{name:'退出'}).click()
  await expect(page).toHaveURL(/\/login$/)
}

async function register(page:Page, username:string, departmentIndex:number, roleName:string) {
  await page.goto('/register')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('姓名').fill(`层级验收 ${username}`)
  await page.getByLabel('邮箱').fill(`${username}@example.test`)
  await page.getByLabel(/申请部门|档案归属部门/).click({force:true})
  await page.locator('.el-select-dropdown__item').nth(departmentIndex).click()
  await page.getByLabel('申请身份').click({force:true})
  await page.getByRole('option',{name:new RegExp(roleName)}).click()
  await page.getByLabel('密码',{exact:true}).fill(password)
  await page.getByLabel('确认密码').fill(password)
  await page.getByRole('button',{name:'提交注册申请'}).click()
  await expect(page.getByText('注册申请已提交')).toBeVisible()
}

async function approveByUi(page:Page, reviewer:string, username:string) {
  await login(page,reviewer)
  await page.getByRole('link',{name:/身份审核/}).click()
  await page.getByPlaceholder('用户名、姓名或邮箱').fill(username)
  await page.getByRole('button',{name:'查询'}).click()
  await page.getByRole('row').filter({hasText:username}).getByRole('link',{name:'审核详情'}).click()
  await page.getByPlaceholder('批准时可选；拒绝时必须填写具体原因…').fill('层级身份审核验收')
  await page.getByRole('button',{name:'批准部门与身份'}).click()
  await page.getByRole('dialog').getByRole('button',{name:'确认',exact:true}).click()
  await page.getByRole('dialog').getByRole('button',{name:'确认',exact:true}).click()
  await expect(page.getByText('已批准',{exact:true})).toBeVisible()
  await logout(page)
}

test.beforeEach(() => expect(password.length).toBeGreaterThanOrEqual(12))

test('root, global and department administrators enforce hierarchical review scopes', async ({page}) => {
  test.setTimeout(90_000)
  const suffix=Date.now()
  const departmentAdmin=`hier.dept.${suffix}`
  const sameDepartment=`hier.same.${suffix}`
  const otherDepartment=`hier.other.${suffix}`
  const globalAdmin=`hier.global.${suffix}`

  await register(page,departmentAdmin,0,'部门系统管理员')
  await approveByUi(page,'admin.demo',departmentAdmin)
  await register(page,sameDepartment,0,'普通员工')
  await register(page,otherDepartment,1,'普通员工')
  await register(page,globalAdmin,0,'总系统管理员')

  await login(page,'root.approver')
  const rootOrdinaryAdminStatus=await page.evaluate(async () =>
    (await fetch('/api/admin/users?page=0&size=20')).status)
  expect(rootOrdinaryAdminStatus).toBe(403)
  const globalRequest=await page.evaluate(async username => {
    const response=await fetch(`/api/admin/identity-reviews?status=PENDING&keyword=${encodeURIComponent(username)}&page=0&size=20`)
    const body=await response.json()
    if (!response.ok || !body.items?.length) throw new Error(JSON.stringify({status:response.status,body,username}))
    return body.items[0].id as number
  },globalAdmin)
  await logout(page)
  await login(page,'admin.demo')
  const protectedRootVisibility=await page.evaluate(async () => {
    const users=await fetch('/api/admin/users?keyword=root.approver&page=0&size=20')
    const roles=await fetch('/api/admin/roles')
    return {
      usersStatus:users.status,
      usersTotal:(await users.json()).total,
      rolesStatus:roles.status,
      rootRoleListed:(await roles.json()).some((role:{roleKey:string})=>role.roleKey==='ROOT_ADMIN'),
    }
  })
  expect(protectedRootVisibility).toEqual({usersStatus:200,usersTotal:0,rolesStatus:200,rootRoleListed:false})
  const forbidden=await page.evaluate(async requestId => {
    await fetch('/api/auth/csrf',{credentials:'include'})
    const token=decodeURIComponent(document.cookie.split('; ').find(value=>value.startsWith('XSRF-TOKEN='))?.split('=')[1]??'')
    return (await fetch(`/api/admin/identity-reviews/${requestId}/approve`,{method:'POST',credentials:'include',headers:{'Content-Type':'application/json','X-XSRF-TOKEN':token},body:JSON.stringify({reason:'must fail',idempotencyKey:crypto.randomUUID()})})).status
  },globalRequest)
  expect(forbidden).toBe(403)
  await logout(page)

  await approveByUi(page,'root.approver',globalAdmin)

  await login(page,departmentAdmin)
  await page.getByRole('link',{name:/身份审核/}).click()
  await expect(page.getByText(/只能处理本人正式所属部门/)).toBeVisible()
  await page.getByPlaceholder('用户名、姓名或邮箱').fill(sameDepartment)
  await page.getByRole('button',{name:'查询'}).click()
  await expect(page.getByText(sameDepartment,{exact:true})).toBeVisible()
  await page.getByPlaceholder('用户名、姓名或邮箱').fill(otherDepartment)
  await page.getByRole('button',{name:'查询'}).click()
  await expect(page.getByText(otherDepartment,{exact:true})).toHaveCount(0)
  const crossDepartmentStatus=await page.evaluate(async username => {
    const all=await fetch(`/api/admin/identity-reviews?status=PENDING&keyword=${encodeURIComponent(username)}&page=0&size=20`)
    return {status:all.status,total:(await all.json()).total}
  },otherDepartment)
  expect(crossDepartmentStatus).toEqual({status:200,total:0})
})
