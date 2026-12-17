import { http } from '@/api/http'

export interface StatisticsScope {
  from: string | null
  to: string | null
  trendFrom: string
  trendTo: string
  dateField: 'submitted_at'
  departmentBasis: 'applications.department_id'
  draftsIncluded: boolean
}

export interface ApplicationOverview {
  total: number
  draft: number
  inApproval: number
  approved: number
  rejected: number
  withdrawn: number
}

export interface DimensionCount { key: string; count: number }

export interface ApprovalTaskOverview {
  total: number
  pending: number
  approved: number
  rejected: number
  cancelled: number
  handled: number
}

export interface DepartmentStatistics {
  departmentId: number
  departmentCode: string
  departmentName: string
  total: number
  inApproval: number
  approved: number
  rejected: number
  withdrawn: number
  approvedAmountMinor: string
}

export interface MonthlyTrend {
  month: string
  total: number
  procurement: number
  travel: number
  reimbursement: number
  custom: number
}

export interface StatisticsResponse {
  scope: StatisticsScope
  applications: ApplicationOverview
  applicationTypes: DimensionCount[]
  applicationStatuses: DimensionCount[]
  approvalTasks: ApprovalTaskOverview
  departments: DepartmentStatistics[]
  monthlyTrend: MonthlyTrend[]
}

export async function getAdminStatistics(from?: string, to?: string): Promise<StatisticsResponse> {
  const response = await http.get<StatisticsResponse>('/admin/statistics', {
    params: from && to ? { from, to } : undefined,
  })
  return response.data
}

export interface PersonalApplicationOverview {
  total: number
  draft: number
  submitted: number
  inApproval: number
  approved: number
  completed: number
  rejected: number
  withdrawn: number
}

export interface PersonalPendingTaskOverview {
  total: number
  applicationTypes: DimensionCount[]
  nodes: DimensionCount[]
}

export interface PersonalHandledTaskOverview {
  total: number
  approved: number
  rejected: number
  applicationTypes: DimensionCount[]
}

export interface PersonalStatisticsResponse {
  applications: PersonalApplicationOverview
  applicationTypes: DimensionCount[]
  applicationStatuses: DimensionCount[]
  pendingTasks: PersonalPendingTaskOverview
  handledTasks: PersonalHandledTaskOverview
}

export async function getPersonalStatistics(): Promise<PersonalStatisticsResponse> {
  const response = await http.get<PersonalStatisticsResponse>('/statistics/me')
  return response.data
}

export interface DepartmentStatisticsScope extends StatisticsScope {
  departmentId: number
  departmentCode: string
  departmentName: string
  childDepartmentsIncluded: boolean
}

export interface DepartmentApplicationOverview {
  total: number
  inApproval: number
  approved: number
  rejected: number
  withdrawn: number
}

export interface DepartmentStatisticsResponse {
  scope: DepartmentStatisticsScope
  applications: DepartmentApplicationOverview
  applicationTypes: DimensionCount[]
  applicationStatuses: DimensionCount[]
  approvedAmountMinor: string
  monthlyTrend: MonthlyTrend[]
}

export async function getDepartmentStatistics(
  from?: string,
  to?: string,
): Promise<DepartmentStatisticsResponse> {
  const response = await http.get<DepartmentStatisticsResponse>('/statistics/department', {
    params: from && to ? { from, to } : undefined,
  })
  return response.data
}
