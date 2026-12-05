export interface UserSession {
  userId: number
  username: string
  fullName: string
  email: string
  status: string
  department: { id: number; departmentCode: string; name: string } | null
  roleKeys: string[]
}

export interface Page<T> { items: T[]; total: number; page: number; size: number }
export interface ApplicationSummary {
  id: number; applicationNo: string; applicationType: string; title: string
  totalAmountMinor: number | null; status: string; currentNodeName: string | null
  submittedAt: string | null; createdAt: string
}
export interface ProgressItem {
  nodeId: number; sequenceNo: number; nodeName: string; status: string
  assigneeId: number | null; assigneeName: string | null; taskId: number | null; taskStatus: string | null
  opinion: string | null; actedAt: string | null
}
export interface HistoryItem {
  id: number; action: string; actorName: string; nodeName: string | null
  opinion: string | null; resultStatus: string; createdAt: string
}
export interface ApplicationDetails {
  id: number; applicationNo: string; applicationType: string; title: string
  remarks: string | null; totalAmountMinor: number | null; status: string; rowVersion: number
  applicantName: string; departmentName: string; submittedAt: string | null; createdAt: string
  workflowStatus: string | null
  procurement: null | {
    reason: string; expectedDate: string; budgetMinor: number; singleSource: boolean | null
    singleSourceReason: string | null
    items: Array<{ itemName: string; specification: string | null; quantity: string; unit: string; unitPriceMinor: number; lineTotalMinor: number }>
    quotes: Array<{ supplierName: string; quoteTotalMinor: number; quotedAt: string; selected: boolean; selectionReason: string | null; purchaseUrl: string | null }>
  }
  customFields: Record<string, string | null>
  progress: ProgressItem[]; history: HistoryItem[]
}
export interface PendingTask {
  taskId: number; nodeId: number; instanceId: number; applicationId: number
  applicationNo: string; applicationType: string; title: string; nodeName: string
  sequenceNo: number; submittedAt: string; createdAt: string
}
export interface PublishedTemplate {
  templateVersionId: number; templateName: string; versionNo: number
  fields: Array<{ id: number; fieldKey: string; label: string; dataType: string; required: boolean; sequenceNo: number }>
}
