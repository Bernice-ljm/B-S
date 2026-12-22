import { csrfHeaders, http } from "./http";
import type { Page } from "./types";

export interface AdminDepartment {
  id: number;
  departmentCode: string;
  name: string;
  status: string;
}
export interface RequestedRole {
  roleKey: string;
  displayName: string;
  description: string;
  permissions: string[];
  elevated: boolean;
}
export interface ManagedDepartment {
  id: number;
  departmentCode: string;
  name: string;
  parentId: number | null;
  parentName: string | null;
  status: string;
  assignedUserCount: number;
  activeChildCount: number;
  createdAt: string;
  updatedAt: string;
}
export interface DepartmentCommand {
  departmentCode: string;
  name: string;
  parentId: number | null;
  reason: string;
  idempotencyKey: string;
}
export interface IdentityRequestSummary {
  id: number;
  requestType: string;
  status: string;
  requestedDepartment: AdminDepartment;
  requestedRole: RequestedRole;
  reviewReason: string | null;
  createdAt: string;
  reviewedBy: number | null;
  reviewedAt: string | null;
}
export interface AdminUser {
  userId: number;
  username: string;
  fullName: string;
  email: string;
  status: string;
  formalDepartment: AdminDepartment | null;
  roleKeys: string[];
  createdAt: string;
  updatedAt: string;
  recentIdentityRequest: IdentityRequestSummary | null;
}
export interface IdentityReview {
  id: number;
  user: AdminUser;
  requestType: string;
  status: string;
  requestedDepartment: AdminDepartment;
  requestedRole: RequestedRole;
  reviewReason: string | null;
  createdAt: string;
  reviewedBy: number | null;
  reviewedAt: string | null;
}
export interface IdentityReviewGroup {
  departmentId: number | null;
  departmentName: string;
  pendingCount: number;
  organizationWide: boolean;
}
export interface AdminRole {
  roleKey: string;
  displayName: string;
  status: string;
}
export interface AuditLog {
  id: number;
  operationId: string | null;
  actorKind: string;
  actorId: number | null;
  actorLabel: string | null;
  action: string;
  targetType: string;
  targetId: number;
  beforeSummary: Record<string, unknown>;
  afterSummary: Record<string, unknown>;
  reason: string | null;
  requestKey: string | null;
  createdAt: string;
}
export interface SystemConfiguration {
  organizationName: string;
  registrationEnabled: boolean;
  maxAttachmentsPerApplication: number;
  maxAttachmentsPerExpense: number;
  maxAttachmentTotalBytes: number;
}
export interface WorkflowTemplateField {
  fieldKey: string;
  label: string;
  dataType: string;
  required: boolean;
  validationRule: string | null;
}
export interface WorkflowTemplateNode {
  nodeName: string;
  approvalMode: string;
  dutyKey: string;
  assigneeRule: string;
  conditionRule: string | null;
}
export interface WorkflowTemplateVersion {
  id: number;
  versionNo: number;
  status: string;
  departmentScope: string;
  publishedAt: string | null;
  createdAt: string;
  departmentIds: number[];
  fields: WorkflowTemplateField[];
  nodes: WorkflowTemplateNode[];
  definitionHash: string;
}
export interface WorkflowTemplate {
  id: number;
  templateKey: string;
  name: string;
  description: string | null;
  status: string;
  createdBy: number;
  createdAt: string;
  updatedAt: string;
  versions: WorkflowTemplateVersion[];
}
export interface WorkflowTemplateDraft {
  name: string;
  description: string | null;
  departmentScope: string;
  departmentIds: number[];
  fields: WorkflowTemplateField[];
  nodes: WorkflowTemplateNode[];
  expectedDefinitionHash: string | null;
  idempotencyKey: string;
}

const key = () => crypto.randomUUID();
export const listReviews = (params: Record<string, unknown>) =>
  http
    .get<Page<IdentityReview>>("/admin/identity-reviews", { params })
    .then((r) => r.data);
export const listReviewGroups = () =>
  http
    .get<IdentityReviewGroup[]>("/admin/identity-reviews/groups")
    .then((r) => r.data);
export const getReview = (id: string | number) =>
  http.get<IdentityReview>(`/admin/identity-reviews/${id}`).then((r) => r.data);
export const reviewIdentity = async (
  id: number,
  approve: boolean,
  reason: string,
) =>
  http
    .post<IdentityReview>(
      `/admin/identity-reviews/${id}/${approve ? "approve" : "reject"}`,
      { reason: reason || null, idempotencyKey: key() },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
export const listUsers = (params: Record<string, unknown>) =>
  http.get<Page<AdminUser>>("/admin/users", { params }).then((r) => r.data);
export const listDepartments = (params: Record<string, unknown>) =>
  http
    .get<Page<ManagedDepartment>>("/admin/departments", { params })
    .then((r) => r.data);
export const adminDepartmentOptions = () =>
  http
    .get<AdminDepartment[]>("/admin/departments/options")
    .then((r) => r.data);
export const createDepartment = async (body: DepartmentCommand) =>
  http
    .post<ManagedDepartment>("/admin/departments", body, {
      headers: await csrfHeaders(),
    })
    .then((r) => r.data);
export const updateDepartment = async (id: number, body: DepartmentCommand) =>
  http
    .put<ManagedDepartment>(`/admin/departments/${id}`, body, {
      headers: await csrfHeaders(),
    })
    .then((r) => r.data);
export const setDepartmentEnabled = async (
  id: number,
  enabled: boolean,
  reason: string,
) =>
  http
    .post<ManagedDepartment>(
      `/admin/departments/${id}/${enabled ? "enable" : "disable"}`,
      { reason, idempotencyKey: key() },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
export const getUser = (id: string | number) =>
  http.get<AdminUser>(`/admin/users/${id}`).then((r) => r.data);
export const setUserState = async (
  id: number,
  action: "disable" | "restore",
  reason: string,
) =>
  http
    .post<AdminUser>(
      `/admin/users/${id}/${action}`,
      { reason, idempotencyKey: key() },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
export const listRoles = () =>
  http.get<AdminRole[]>("/admin/roles").then((r) => r.data);
export const changeRole = async (
  id: number,
  roleKey: string,
  grant: boolean,
  reason: string,
) =>
  http
    .post<AdminUser>(
      `/admin/users/${id}/${grant ? "role-grants" : "role-revocations"}`,
      { roleKey, reason, idempotencyKey: key() },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
export const listAudits = (params: Record<string, unknown>) =>
  http.get<Page<AuditLog>>("/admin/audit-logs", { params }).then((r) => r.data);
export const getSystemConfiguration = () =>
  http
    .get<SystemConfiguration>("/admin/system-configuration")
    .then((r) => r.data);
export const updateSystemConfiguration = async (
  body: SystemConfiguration & { reason: string },
) =>
  http
    .put<SystemConfiguration>(
      "/admin/system-configuration",
      { ...body, idempotencyKey: key() },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
export const listWorkflowTemplates = (params: Record<string, unknown>) =>
  http
    .get<Page<WorkflowTemplate>>("/admin/workflow-templates", { params })
    .then((r) => r.data);
export const getWorkflowTemplate = (id: number) =>
  http
    .get<WorkflowTemplate>(`/admin/workflow-templates/${id}`)
    .then((r) => r.data);
export const templateDepartments = () =>
  http
    .get<AdminDepartment[]>("/admin/workflow-template-options/departments")
    .then((r) => r.data);
export const createWorkflowTemplate = async (body: WorkflowTemplateDraft) =>
  http
    .post<WorkflowTemplate>("/admin/workflow-templates", body, {
      headers: await csrfHeaders(),
    })
    .then((r) => r.data);
export const saveWorkflowTemplateDraft = async (
  id: number,
  versionId: number,
  body: WorkflowTemplateDraft,
) =>
  http
    .put<WorkflowTemplate>(
      `/admin/workflow-templates/${id}/versions/${versionId}`,
      body,
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
export const createWorkflowTemplateVersion = async (id: number) =>
  http
    .post<WorkflowTemplate>(
      `/admin/workflow-templates/${id}/versions`,
      { idempotencyKey: key() },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
export const publishWorkflowTemplate = async (id: number, versionId: number) =>
  http
    .post<WorkflowTemplate>(
      `/admin/workflow-templates/${id}/versions/${versionId}/publish`,
      { idempotencyKey: key() },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
export const setWorkflowTemplateEnabled = async (
  id: number,
  enabled: boolean,
) =>
  http
    .post<WorkflowTemplate>(
      `/admin/workflow-templates/${id}/${enabled ? "enable" : "disable"}`,
      { idempotencyKey: key() },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
