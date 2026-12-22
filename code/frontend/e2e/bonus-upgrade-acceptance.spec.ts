import { expect, test, type Browser, type Page } from '@playwright/test'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const password = process.env.E2E_USER_PASSWORD ?? ''
const evidenceDir = process.env.BONUS_EVIDENCE_DIR ?? ''
const invoicePng = readFileSync(fileURLToPath(new URL('./fixtures/bonus-ocr-invoice.png', import.meta.url)))

type ApiResult<T> = { status: number; body: T }
type PendingTask = {
  taskId: number
  applicationId: number
  title: string
  approvalMode: string
  initialAssigneeId: number
  delegationId: number | null
  reminderCount: number
}
type Created = { id: number; rowVersion: number; status: string }

async function evidenceShot(page: Page, fileName: string): Promise<void> {
  if (!evidenceDir) return
  await page.screenshot({ path: `${evidenceDir}/${fileName}`, fullPage: true })
}

async function login(page: Page, username: string): Promise<void> {
  await page.goto('/login')
  await page.locator('input[autocomplete="username"]').fill(username)
  await page.locator('input[autocomplete="current-password"]').fill(password)
  await page.locator('button[type="submit"]').click()
  await expect(page).toHaveURL(/\/applications$/)
  const authenticated = await page.evaluate(async () => {
    const response = await fetch('/api/auth/me', { credentials: 'include' })
    return { status: response.status, body: await response.json() }
  })
  expect(authenticated.status).toBe(200)
  expect((authenticated.body as { username: string }).username).toBe(username)
}

async function actor(browser: Browser, username: string): Promise<Page> {
  const context = await browser.newContext()
  const page = await context.newPage()
  await login(page, username)
  return page
}

async function api<T>(page: Page, path: string, init: { method?: string; body?: unknown } = {}): Promise<ApiResult<T>> {
  return page.evaluate(async ({ requestPath, requestInit }) => {
    const token = decodeURIComponent(document.cookie.split('; ')
      .find(value => value.startsWith('XSRF-TOKEN='))?.split('=')[1] ?? '')
    const response = await fetch(requestPath, {
      method: requestInit.method ?? 'GET',
      credentials: 'include',
      headers: requestInit.method && requestInit.method !== 'GET'
        ? { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': token }
        : undefined,
      body: requestInit.body === undefined ? undefined : JSON.stringify(requestInit.body),
    })
    const text = await response.text()
    return { status: response.status, body: text ? JSON.parse(text) : null }
  }, { requestPath: path, requestInit: init })
}

async function upload(page: Page, name = 'synthetic-invoice.png'): Promise<number> {
  const encoded = invoicePng.toString('base64')
  const result = await page.evaluate(async ({ base64, fileName }) => {
    const token = decodeURIComponent(document.cookie.split('; ')
      .find(value => value.startsWith('XSRF-TOKEN='))?.split('=')[1] ?? '')
    const bytes = Uint8Array.from(atob(base64), value => value.charCodeAt(0))
    const data = new FormData()
    data.append('file', new File([bytes], fileName, { type: 'image/png' }))
    const response = await fetch('/api/attachments', {
      method: 'POST', credentials: 'include', headers: { 'X-XSRF-TOKEN': token }, body: data,
    })
    return { status: response.status, body: await response.json() }
  }, { base64: encoded, fileName: name })
  expect(result.status).toBe(201)
  return (result.body as { id: number }).id
}

async function createCustom(page: Page, mode: 'ALL' | 'ANY_ONE', title: string): Promise<Created> {
  const templates = await api<Array<{
    templateName: string
    templateVersionId: number
    fields: Array<{ id: number; required: boolean }>
  }>>(page, '/api/applications/templates/published')
  expect(templates.status).toBe(200)
  const templateName = mode === 'ALL' ? '验收会签流程' : '验收或签流程'
  const template = templates.body.find(item => item.templateName === templateName)
  expect(template).toBeTruthy()
  const created = await api<Created>(page, '/api/applications/custom', {
    method: 'POST',
    body: {
      title,
      remarks: `Real MySQL and Chrome ${mode} acceptance`,
      templateVersionId: template!.templateVersionId,
      totalAmountMinor: 12345,
      fields: template!.fields.map(field => ({ fieldId: field.id, value: 'Synthetic acceptance value', attachmentIds: [] })),
    },
  })
  expect(created.status).toBe(201)
  return created.body
}

async function submit(page: Page, created: Created): Promise<void> {
  const result = await api(page, `/api/applications/${created.id}/submit`, {
    method: 'POST', body: { expectedDraftVersion: created.rowVersion, idempotencyKey: crypto.randomUUID() },
  })
  expect(result.status).toBe(200)
}

async function pending(page: Page, title: string): Promise<PendingTask[]> {
  const result = await api<{ items: PendingTask[] }>(page,
    `/api/workflow/tasks/pending?size=100&keyword=${encodeURIComponent(title)}`)
  expect(result.status).toBe(200)
  return result.body.items.filter(item => item.title === title)
}

async function act(page: Page, taskId: number, action: 'APPROVE' | 'REJECT', comment: string): Promise<ApiResult<Record<string, unknown>>> {
  return api(page, `/api/workflow/tasks/${taskId}/actions`, {
    method: 'POST', body: { action, comment, idempotencyKey: crypto.randomUUID() },
  })
}

async function status(page: Page, applicationId: number): Promise<string> {
  const details = await api<{ status: string }>(page, `/api/applications/${applicationId}`)
  expect(details.status, JSON.stringify(details.body)).toBe(200)
  return details.body.status
}

async function createTravel(page: Page, title: string): Promise<Created> {
  const created = await api<Created>(page, '/api/applications/travel', {
    method: 'POST',
    body: {
      title, remarks: 'Bonus acceptance', purpose: 'Synthetic coursework travel',
      origin: 'Synthetic City A', destination: 'Synthetic City B',
      startAt: '2027-05-01T09:00:00', endAt: '2027-05-02T18:00:00',
      budgetMinor: 88000, transportMode: 'RAIL', transportModeNote: null,
      companions: [], attachmentIds: [],
    },
  })
  expect(created.status).toBe(201)
  return created.body
}

async function createReimbursementDraft(page: Page, title: string, attachmentId: number): Promise<Created> {
  const created = await api<Created>(page, '/api/applications/reimbursement', {
    method: 'POST',
    body: {
      title, remarks: 'Synthetic OCR acceptance', explanation: 'Real Tesseract OCR acceptance',
      sourceApplicationId: null, overBudgetReason: null,
      expenseItems: [
        {
          expenseType: 'OTHER', incurredAt: '2026-12-19', amount: 1234.56,
          purpose: 'Synthetic office supplies', noReceiptException: false, exceptionReason: null,
          receipts: [{ attachmentId, receiptNo: null }],
        },
        {
          expenseType: 'MEALS', incurredAt: '2026-12-19', amount: 10,
          purpose: 'Synthetic acceptance meal', noReceiptException: true,
          exceptionReason: 'Synthetic no-receipt acceptance line', receipts: [],
        },
        {
          expenseType: 'TRANSPORT', incurredAt: '2026-12-19', amount: 20,
          purpose: 'Synthetic acceptance transport', noReceiptException: true,
          exceptionReason: 'Synthetic no-receipt acceptance line', receipts: [],
        },
      ],
    },
  })
  expect(created.status).toBe(201)
  return created.body
}

async function recognize(page: Page, applicationId: number, attachmentId: number) {
  const requested = await api<{ id: number; status: string }>(page,
    `/api/applications/${applicationId}/receipt-ocr/attachments/${attachmentId}`, { method: 'POST' })
  expect(requested.status).toBe(200)
  let latest = requested.body
  await expect.poll(async () => {
    const result = await api<typeof latest>(page, `/api/applications/${applicationId}/receipt-ocr/${requested.body.id}`)
    latest = result.body
    return latest.status
  }, { timeout: 45_000, intervals: [500, 1000, 2000] }).toBe('OCR_REVIEW_REQUIRED')
  return latest as typeof latest & { extractedFields: Record<string, unknown> }
}

async function createDelegation(page: Page): Promise<number> {
  const existing = await api<Array<{ id: number; status: string }>>(page, '/api/workflow/delegations')
  expect(existing.status).toBe(200)
  for (const item of existing.body.filter(value => value.status === 'ACTIVE')) {
    await revokeDelegation(page, item.id)
  }
  const candidates = await api<Array<{ userId: number; username: string }>>(page, '/api/workflow/delegations/candidates')
  expect(candidates.status).toBe(200)
  expect(candidates.body).toContainEqual(expect.objectContaining({ userId: 7, username: 'enterprise.approver' }))
  const created = await api<{ id: number; status: string }>(page, '/api/workflow/delegations', {
    method: 'POST',
    body: {
      delegateId: 7,
      startsAt: new Date(Date.now() - 10_000).toISOString(),
      endsAt: new Date(Date.now() + 60 * 60 * 1000).toISOString(),
      reason: 'Synthetic real-environment delegation acceptance',
    },
  })
  expect(created.status).toBe(200)
  expect(created.body.status).toBe('ACTIVE')
  return created.body.id
}

async function revokeDelegation(page: Page, id: number): Promise<void> {
  const revoked = await api<{ status: string }>(page, `/api/workflow/delegations/${id}/revoke`, {
    method: 'POST', body: { reason: 'Acceptance cleanup without deleting audit data' },
  })
  expect(revoked.status).toBe(200)
  expect(revoked.body.status).toBe('REVOKED')
}

test.beforeEach(() => expect(password.length).toBeGreaterThanOrEqual(12))

test('ALL requires every approver before activating the finance node', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const manager = await actor(browser, 'manager.rd')
  const enterprise = await actor(browser, 'enterprise.approver')
  const finance = await actor(browser, 'finance.approver')
  const title = `bonus-all-approve-${Date.now()}`
  const created = await createCustom(applicant, 'ALL', title)
  await submit(applicant, created)
  const managerTask = (await pending(manager, title))[0]!
  expect(managerTask.approvalMode).toBe('ALL')
  expect((await act(manager, managerTask.taskId, 'APPROVE', 'first co-signer approved')).status).toBe(200)
  expect(await status(applicant, created.id)).toBe('IN_APPROVAL')
  expect(await pending(finance, title)).toHaveLength(0)
  await applicant.goto(`/applications/${created.id}`)
  await expect(applicant.getByText('会签（全部同意）').first()).toBeVisible()
  await evidenceShot(applicant, 'S01-multi-approver-all-partial-progress.png')
  expect((await act(enterprise, (await pending(enterprise, title))[0]!.taskId, 'APPROVE', 'second co-signer approved')).status).toBe(200)
  expect(await pending(finance, title)).toHaveLength(1)
  expect((await act(finance, (await pending(finance, title))[0]!.taskId, 'APPROVE', 'finance approved')).status).toBe(200)
  expect(await status(applicant, created.id)).toBe('APPROVED')
})

test('ALL rejects immediately when one approver rejects', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const manager = await actor(browser, 'manager.rd')
  const enterprise = await actor(browser, 'enterprise.approver')
  const title = `bonus-all-reject-${Date.now()}`
  const created = await createCustom(applicant, 'ALL', title)
  await submit(applicant, created)
  const enterpriseTask = (await pending(enterprise, title))[0]!
  expect((await act(manager, (await pending(manager, title))[0]!.taskId, 'REJECT', 'co-signer rejected')).status).toBe(200)
  expect(await status(applicant, created.id)).toBe('REJECTED')
  expect(await pending(enterprise, title)).toHaveLength(0)
  expect((await act(enterprise, enterpriseTask.taskId, 'APPROVE', 'late action')).status).toBe(409)
})

test('ANY_ONE advances on one approval and invalidates the remaining task', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const manager = await actor(browser, 'manager.rd')
  const enterprise = await actor(browser, 'enterprise.approver')
  const finance = await actor(browser, 'finance.approver')
  const title = `bonus-any-approve-${Date.now()}`
  const created = await createCustom(applicant, 'ANY_ONE', title)
  await submit(applicant, created)
  const cancelledTask = (await pending(enterprise, title))[0]!
  const managerTask = (await pending(manager, title))[0]!
  expect(managerTask.approvalMode).toBe('ANY_ONE')
  expect((await act(manager, managerTask.taskId, 'APPROVE', 'one signer is sufficient')).status).toBe(200)
  expect(await pending(enterprise, title)).toHaveLength(0)
  await applicant.goto(`/applications/${created.id}`)
  await expect(applicant.getByText('或签（任一同意）').first()).toBeVisible()
  await evidenceShot(applicant, 'S02-multi-approver-any-one-completed-node.png')
  expect((await act(enterprise, cancelledTask.taskId, 'APPROVE', 'late action')).status).toBe(409)
  expect((await act(finance, (await pending(finance, title))[0]!.taskId, 'APPROVE', 'finance approved')).status).toBe(200)
  expect(await status(applicant, created.id)).toBe('APPROVED')
})

test('ANY_ONE rejects only after every approver rejects', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const manager = await actor(browser, 'manager.rd')
  const enterprise = await actor(browser, 'enterprise.approver')
  const title = `bonus-any-reject-${Date.now()}`
  const created = await createCustom(applicant, 'ANY_ONE', title)
  await submit(applicant, created)
  expect((await act(manager, (await pending(manager, title))[0]!.taskId, 'REJECT', 'first rejection')).status).toBe(200)
  expect(await status(applicant, created.id)).toBe('IN_APPROVAL')
  expect((await act(enterprise, (await pending(enterprise, title))[0]!.taskId, 'REJECT', 'final rejection')).status).toBe(200)
  expect(await status(applicant, created.id)).toBe('REJECTED')
})

test('delegation can be created, displayed in real UI and revoked', async ({ browser }) => {
  const manager = await actor(browser, 'manager.rd')
  const id = await createDelegation(manager)
  try {
    const loaded = manager.waitForResponse(value =>
      new URL(value.url()).pathname === '/api/workflow/delegations' && value.status() === 200)
    await manager.goto('/workflow/delegations')
    await loaded
    await expect(manager).toHaveURL(/\/workflow\/delegations$/)
    await expect(manager.locator('.el-table__row').filter({ hasText: 'ACTIVE' }).first()).toBeVisible()
    await evidenceShot(manager, 'S03-active-approval-delegation.png')
  } finally {
    await revokeDelegation(manager, id)
  }
  const listed = await api<Array<{ id: number; status: string }>>(manager, '/api/workflow/delegations')
  expect(listed.body.find(item => item.id === id)?.status).toBe('REVOKED')
})

test('active delegation transfers a new task and preserves its audit identity', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const manager = await actor(browser, 'manager.rd')
  const delegate = await actor(browser, 'enterprise.approver')
  const id = await createDelegation(manager)
  try {
    const title = `bonus-delegated-task-${Date.now()}`
    const created = await createTravel(applicant, title)
    await submit(applicant, created)
    await expect.poll(async () => (await pending(delegate, title))[0]?.delegationId,
      { timeout: 10_000, intervals: [500, 1000] }).toBe(id)
    expect(await pending(manager, title)).toHaveLength(0)
    const delegated = (await pending(delegate, title))[0]!
    expect(delegated.initialAssigneeId).toBe(3)
    expect(delegated.delegationId).toBe(id)
    await delegate.goto('/tasks/pending')
    await expect(delegate.getByText(title).first()).toBeVisible()
    await evidenceShot(delegate, 'S04-delegated-task-original-assignee.png')
    expect((await act(delegate, delegated.taskId, 'APPROVE', 'approved as delegated actor')).status).toBe(200)
    const details = await api<{ progress: Array<{ initialAssigneeId: number; assigneeId: number; delegationId: number }> }>(
      applicant, `/api/applications/${created.id}`)
    expect(details.body.progress).toContainEqual(expect.objectContaining({
      initialAssigneeId: 3, assigneeId: 7, delegationId: id,
    }))
  } finally {
    await revokeDelegation(manager, id)
  }
})

test('delegation policy rejects self, ineligible, cross-department and chained delegates', async ({ browser }) => {
  const manager = await actor(browser, 'manager.rd')
  const enterprise = await actor(browser, 'enterprise.approver')
  const command = (delegateId: number) => ({
    delegateId,
    startsAt: new Date(Date.now() - 10_000).toISOString(),
    endsAt: new Date(Date.now() + 60 * 60 * 1000).toISOString(),
    reason: 'Synthetic negative delegation policy acceptance',
  })
  expect((await api(manager, '/api/workflow/delegations', { method: 'POST', body: command(3) })).status).toBe(422)
  expect((await api(manager, '/api/workflow/delegations', { method: 'POST', body: command(2) })).status).toBe(422)
  expect((await api(manager, '/api/workflow/delegations', { method: 'POST', body: command(5) })).status).toBe(422)

  const id = await createDelegation(manager)
  try {
    expect((await api(enterprise, '/api/workflow/delegations', {
      method: 'POST', body: command(3),
    })).status).toBe(409)
  } finally {
    await revokeDelegation(manager, id)
  }
})

test('task actions use the authenticated participant and reject duplicate or unrelated actors', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const manager = await actor(browser, 'manager.rd')
  const unrelated = await actor(browser, 'employee.marketing')
  const title = `bonus-task-security-${Date.now()}`
  const created = await createCustom(applicant, 'ALL', title)
  await submit(applicant, created)
  const task = (await pending(manager, title))[0]!
  expect((await act(unrelated, task.taskId, 'APPROVE', 'unrelated actor')).status).toBe(403)
  expect((await act(manager, task.taskId, 'APPROVE', 'legitimate participant')).status).toBe(200)
  expect((await act(manager, task.taskId, 'APPROVE', 'duplicate action')).status).toBe(409)
})

test('server-side scheduler emits a durable overdue reminder', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const manager = await actor(browser, 'manager.rd')
  const title = `bonus-reminder-${Date.now()}`
  const created = await createTravel(applicant, title)
  await submit(applicant, created)
  await expect.poll(async () => (await pending(manager, title))[0]?.reminderCount ?? 0,
    { timeout: 25_000, intervals: [1000, 2000] }).toBeGreaterThan(0)
  const task = (await pending(manager, title))[0]!
  await manager.goto('/tasks/pending')
  await expect(manager.getByText(title).first()).toBeVisible()
  await evidenceShot(manager, 'S05-server-side-overdue-reminder-task.png')
  await manager.goto('/notifications')
  await expect(manager.locator('.notice-main').filter({ hasText: title }).first()).toBeVisible()
  await evidenceShot(manager, 'S10-overdue-reminder-notification.png')
  expect((await act(manager, task.taskId, 'REJECT', 'close reminder acceptance task')).status).toBe(200)
})

test('real Tesseract recognizes a synthetic invoice attachment', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const attachmentId = await upload(applicant, `ocr-real-${Date.now()}.png`)
  const draft = await createReimbursementDraft(applicant, `bonus-ocr-real-${Date.now()}`, attachmentId)
  await applicant.goto(`/applications/new?edit=${draft.id}`)
  await applicant.getByRole('button', { name: '真实 OCR 识别' }).first().click()
  await expect(applicant.getByText('OCR_REVIEW_REQUIRED').first()).toBeVisible({ timeout: 30_000 })
  await expect(applicant.locator('.ocr-review input').first()).toHaveValue('INV20261219001')
  await evidenceShot(applicant, 'S06-real-tesseract-review-required.png')
  await applicant.getByRole('button', { name: '核对并确认' }).first().click()
  await expect(applicant.getByText('CONFIRMED').first()).toBeVisible()
  await evidenceShot(applicant, 'S07-ocr-human-confirmed.png')
})

test('OCR requires human review and records corrected confirmation fields', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const attachmentId = await upload(applicant, `ocr-confirm-${Date.now()}.png`)
  const draft = await createReimbursementDraft(applicant, `bonus-ocr-confirm-${Date.now()}`, attachmentId)
  const job = await recognize(applicant, draft.id, attachmentId)
  const confirmed = await api<{ status: string; confirmedFields: Record<string, unknown> }>(applicant,
    `/api/applications/${draft.id}/receipt-ocr/${job.id}/confirm`, {
      method: 'POST',
      body: {
        receiptNo: 'MANUAL-20261219-01', invoiceDate: '2026-12-19', amount: '1234.56',
        invoiceCode: '330022001111', sellerName: 'Synthetic Office Supplies', buyerName: 'Synthetic Research Department',
      },
    })
  expect(confirmed.status).toBe(200)
  expect(confirmed.body.status).toBe('CONFIRMED')
  expect(confirmed.body.confirmedFields).toMatchObject({ receiptNo: 'MANUAL-20261219-01' })
  expect(confirmed.body.confirmedFields.modifiedFields).toContain('receiptNo')
})

test('OCR jobs are owner-scoped and support reject followed by a new recognition attempt', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const unrelated = await actor(browser, 'employee.marketing')
  const attachmentId = await upload(applicant, `ocr-retry-${Date.now()}.png`)
  const draft = await createReimbursementDraft(applicant, `bonus-ocr-retry-${Date.now()}`, attachmentId)
  const first = await recognize(applicant, draft.id, attachmentId)
  expect((await api(unrelated, `/api/applications/${draft.id}/receipt-ocr/${first.id}`)).status).toBe(404)
  const rejected = await api<{ status: string }>(applicant,
    `/api/applications/${draft.id}/receipt-ocr/${first.id}/reject`, { method: 'POST' })
  expect(rejected.status).toBe(200)
  expect(rejected.body.status).toBe('REJECTED')
  expect((await api(applicant, `/api/applications/${draft.id}/receipt-ocr/${first.id}/confirm`, {
    method: 'POST', body: { receiptNo: 'MUST-NOT-CONFIRM', invoiceDate: null, amount: null,
      invoiceCode: null, sellerName: null, buyerName: null },
  })).status).toBe(409)
  const retry = await recognize(applicant, draft.id, attachmentId)
  expect(retry.id).not.toBe(first.id)
  expect(retry.status).toBe('OCR_REVIEW_REQUIRED')
})

test('OCR-confirmed receipt numbers feed the duplicate-receipt warning', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const receiptNo = `OCR-DUP-${Date.now()}`
  const createConfirmed = async (suffix: string) => {
    const attachmentId = await upload(applicant, `ocr-duplicate-${suffix}.png`)
    const draft = await createReimbursementDraft(applicant, `bonus-ocr-duplicate-${suffix}-${Date.now()}`, attachmentId)
    const job = await recognize(applicant, draft.id, attachmentId)
    const confirmed = await api(applicant, `/api/applications/${draft.id}/receipt-ocr/${job.id}/confirm`, {
      method: 'POST', body: { receiptNo, invoiceDate: null, amount: null, invoiceCode: null, sellerName: null, buyerName: null },
    })
    expect(confirmed.status).toBe(200)
    await submit(applicant, draft)
    return draft.id
  }
  await createConfirmed('candidate')
  const currentId = await createConfirmed('current')
  const details = await api<{ reimbursement: { duplicateReceiptCheck: {
    available: boolean
    warnings: Array<{ matchReasons: string[] }>
  } } }>(applicant, `/api/applications/${currentId}`)
  expect(details.body.reimbursement.duplicateReceiptCheck.available).toBe(true)
  expect(details.body.reimbursement.duplicateReceiptCheck.warnings[0]!.matchReasons)
    .toEqual(expect.arrayContaining(['RECEIPT_NO_MATCH', 'FILE_HASH_MATCH']))
  await applicant.goto(`/applications/${currentId}`)
  await expect(applicant.locator('.receipt-warning')).toBeVisible()
  await evidenceShot(applicant, 'S08-ocr-duplicate-receipt-warning.png')
})

test('single-approver linear workflow remains compatible', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const manager = await actor(browser, 'manager.rd')
  const finance = await actor(browser, 'finance.approver')
  const title = `bonus-linear-regression-${Date.now()}`
  const created = await createTravel(applicant, title)
  await submit(applicant, created)
  expect((await act(manager, (await pending(manager, title))[0]!.taskId, 'APPROVE', 'manager approved')).status).toBe(200)
  if (await status(applicant, created.id) === 'IN_APPROVAL') {
    expect((await act(finance, (await pending(finance, title))[0]!.taskId, 'APPROVE', 'finance approved')).status).toBe(200)
  }
  expect(await status(applicant, created.id)).toBe('APPROVED')
})

test('procurement, travel and reimbursement drafts still persist through real HTTP', async ({ browser }) => {
  const applicant = await actor(browser, 'employee.rd')
  const quoteAttachment = await upload(applicant, `procurement-quote-${Date.now()}.png`)
  const procurement = await api<Created>(applicant, '/api/applications/procurement', {
    method: 'POST', body: {
      title: `bonus-procurement-${Date.now()}`, remarks: null, reason: 'Synthetic online purchase',
      expectedDate: '2027-06-01', budgetMinor: 50000, singleSource: true,
      singleSourceReason: 'Only synthetic supplier available',
      items: [{ itemName: 'Synthetic equipment', specification: 'Coursework fixture', quantity: 1, unit: 'item', unitPriceMinor: 50000 }],
      quotes: [{ supplierName: 'Synthetic Supplier', quoteTotalMinor: 50000, quotedAt: '2026-12-19', selected: true,
        selectionReason: 'Only quote', purchaseUrl: 'https://example.invalid/synthetic-product', attachmentIds: [quoteAttachment] }],
      attachmentIds: [],
    },
  })
  expect(procurement.status).toBe(201)
  expect(procurement.body.status).toBe('DRAFT')
  const travel = await createTravel(applicant, `bonus-travel-draft-${Date.now()}`)
  expect(travel.status).toBe('DRAFT')
  const receiptAttachment = await upload(applicant, `reimbursement-receipt-${Date.now()}.png`)
  const reimbursement = await createReimbursementDraft(applicant, `bonus-reimbursement-draft-${Date.now()}`, receiptAttachment)
  expect(reimbursement.status).toBe('DRAFT')
})

test('workflow visualization loads from the real backend in Chrome', async ({ browser }) => {
  const admin = await actor(browser, 'admin.demo')
  const response = admin.waitForResponse(value =>
    new URL(value.url()).pathname === '/api/admin/workflow-templates' && value.status() === 200)
  await admin.goto('/admin/workflow-templates')
  const templatesResponse = await response
  const templatesBody = await templatesResponse.json() as {
    items: Array<{ templateKey: string; versions: Array<{ nodes: Array<{ approvalMode: string }> }> }>
  }
  const modes = templatesBody.items
    .filter(item => item.templateKey === 'ACCEPTANCE_MULTI_ALL' || item.templateKey === 'ACCEPTANCE_MULTI_ANY')
    .flatMap(item => item.versions.flatMap(version => version.nodes.map(node => node.approvalMode)))
  expect(modes).toEqual(expect.arrayContaining(['ALL', 'ANY_ONE']))
  await expect(admin).toHaveURL(/\/admin\/workflow-templates$/)
  const keyword = admin.locator('.template-list input').last()
  await keyword.fill('ACCEPTANCE_MULTI_ALL')
  await keyword.press('Enter')
  await admin.locator('.template-list .template-item').first().click()
  await expect(admin.locator('.editor-heading')).toContainText('ACCEPTANCE_MULTI_ALL')
  await expect(admin.getByTestId('workflow-flow-preview').first()).toBeVisible()
  await expect(admin.locator('.flow-node').first()).toBeVisible()
  await evidenceShot(admin, 'S09-linear-workflow-visualization-multi-approver.png')
})
