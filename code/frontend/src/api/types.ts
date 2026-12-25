export type AccountStatus = 'PENDING_CONFIRMATION' | 'ACTIVE' | 'DISABLED'
export interface DepartmentSummary { id: number; departmentCode: string; name: string }
export interface MembershipRequest { id: number; requestType: 'DEPARTMENT_JOIN'; status: string; requestedDepartment: DepartmentSummary }
export interface UserSession {
  userId: number
  username: string
  fullName: string
  email: string
  status: AccountStatus
  department: DepartmentSummary | null
  roleKeys: string[]
  membershipRequest: MembershipRequest | null
  avatarVersion?: number | null
}

export interface Page<T> { items: T[]; total: number; page: number; size: number }
export interface ApplicationSummary {
  id: number; applicationNo: string; applicationType: string; title: string
  totalAmountMinor: number | null; status: string; rowVersion: number; currentNodeName: string | null
  submittedAt: string | null; createdAt: string; completedAt: string | null
}
export interface ProgressItem {
  nodeId: number; sequenceNo: number; nodeName: string; status: string
  approvalMode: 'SINGLE' | 'ALL' | 'ANY_ONE'
  initialAssigneeId: number | null; initialAssigneeName: string | null
  assigneeId: number | null; assigneeName: string | null; taskId: number | null; taskStatus: string | null
  opinion: string | null; actedAt: string | null; delegationId: number | null
  dueAt: string | null; reminderCount: number; lastRemindedAt: string | null
}
export interface HistoryItem {
  id: number; action: string; actorName: string; nodeName: string | null
  opinion: string | null; resultStatus: string; createdAt: string
}
export interface ApplicationDetails {
  id: number; applicantId: number; applicationNo: string; applicationType: string; title: string
  remarks: string | null; totalAmountMinor: number | null; templateVersionId: number | null
  sourceApplicationId: number | null; status: string; rowVersion: number
  applicantName: string; departmentName: string; submittedAt: string | null; createdAt: string
  workflowStatus: string | null
  attachments: AttachmentView[]
  procurement: null | {
    reason: string; expectedDate: string; budgetMinor: number; singleSource: boolean | null
    singleSourceReason: string | null
    items: Array<{ itemName: string; specification: string | null; quantity: string; unit: string; unitPriceMinor: number; lineTotalMinor: number }>
    quotes: Array<{ id: number; supplierName: string; quoteTotalMinor: number; quotedAt: string; selected: boolean; selectionReason: string | null; purchaseUrl: string | null }>
  }
  travel: null | {
    purpose: string; origin: string; destination: string; startAt: string; endAt: string
    budgetMinor: number; durationDays: number
    transportMode: 'AIR' | 'RAIL' | 'BUS' | 'CAR' | 'OTHER' | null
    transportModeNote: string | null
    companions: Array<{
      id: number; sequenceNo: number; companionType: 'SYSTEM_USER' | 'TEXT'
      companionUserId: number | null; companionName: string
    }>
  }
  reimbursement: null | {
    explanation: string; sourceApplicationId: number | null
    budgetPolicy: 'WARN_ONLY' | 'HARD_LIMIT'; overBudgetReason: string | null
    source: ReimbursementSourceOption | null
    expenseItems: Array<{
      id: number; sequenceNo: number; expenseType: ExpenseType; incurredAt: string
      amountMinor: number; purpose: string; noReceiptException: boolean; exceptionReason: string | null
      receipts: Array<{ attachmentId: number; receiptNo: string | null; originalName: string
        mimeType: string; sizeBytes: number; uploaderName: string }>
    }>
    duplicateReceiptCheck: {
      available: boolean; message: string | null
      warnings: Array<{
        attachmentId: number
        matchReasons: Array<'RECEIPT_NO_MATCH' | 'FILE_HASH_MATCH'>
        candidateApplicationCount: number
        candidates: Array<{
          status: 'IN_APPROVAL' | 'APPROVED'; submittedAt: string
          matchReasons: Array<'RECEIPT_NO_MATCH' | 'FILE_HASH_MATCH'>
        }>
      }>
    }
  }
  customFields: Record<string, string | null>
  progress: ProgressItem[]; history: HistoryItem[]
}
export interface AttachmentView {
  id: number; originalName: string; mimeType: string; sizeBytes: number; createdAt: string | null
  purpose: 'APPLICATION' | 'QUOTE' | 'OTHER' | 'RECEIPT' | null; quoteId: number | null; fieldId: number | null
  uploaderName: string | null
}
export interface DraftWriteResult {
  id: number; applicationNo: string; applicationType: string; status: string
  rowVersion: number; totalAmountMinor: number | null
}
export interface TravelCompanionOption { id: number; username: string; fullName: string }
export interface TravelDraftRequest {
  title: string; remarks: string | null; purpose: string; origin: string; destination: string
  startAt: string; endAt: string; budgetMinor: number
  transportMode: 'AIR' | 'RAIL' | 'BUS' | 'CAR' | 'OTHER' | null
  transportModeNote: string | null
  companions: Array<{
    companionType: 'SYSTEM_USER' | 'TEXT'; companionUserId: number | null; companionName: string | null
  }>
  attachmentIds: number[]
}
export type ExpenseType = keyof typeof import('@/utils/applicationCategories').expenseLabels
export interface ReimbursementSourceOption {
  id: number; applicationNo: string; applicationType: 'PROCUREMENT' | 'TRAVEL'
  title: string; sourceBudgetMinor: number; approvedAt: string
}
export interface ReimbursementDraftRequest {
  title: string; remarks: string | null; explanation: string; sourceApplicationId: number | null
  overBudgetReason: string | null
  expenseItems: Array<{
    expenseType: ExpenseType; incurredAt: string; amount: string; purpose: string
    noReceiptException: boolean; exceptionReason: string | null
    receipts: Array<{ attachmentId: number; receiptNo: string | null }>
  }>
}
export interface PendingTask {
  taskId: number; nodeId: number; instanceId: number; applicationId: number
  applicationNo: string; applicationType: string; title: string
  applicantId: number; applicantName: string; nodeName: string
  sequenceNo: number; approvalMode: 'SINGLE' | 'ALL' | 'ANY_ONE'; taskStatus: 'PENDING'
  initialAssigneeId: number; initialAssigneeName: string; delegationId: number | null
  dueAt: string | null; reminderCount: number; lastRemindedAt: string | null
  submittedAt: string; taskCreatedAt: string
}
export interface HandledTask {
  taskId: number; nodeId: number; instanceId: number; applicationId: number
  applicationNo: string; applicationType: string; title: string
  applicantId: number; applicantName: string; nodeName: string
  sequenceNo: number; taskStatus: 'APPROVED' | 'REJECTED'; actedAt: string
}
export interface PublishedTemplate {
  templateVersionId: number; templateName: string; versionNo: number
  fields: Array<{ id: number; fieldKey: string; label: string; dataType: string; required: boolean; validationRule: string | null; sequenceNo: number }>
}
