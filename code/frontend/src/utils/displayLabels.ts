const labels: Record<string, string> = {
  ACTIVE: "正常使用",
  DISABLED: "已停用",
  PENDING_CONFIRMATION: "待审核",
  PENDING: "待处理",
  APPROVED: "已通过",
  REJECTED: "已拒绝",
  REVOKED: "已撤销",
  EXPIRED: "已过期",
  EMPLOYEE: "普通员工",
  DEPARTMENT_MANAGER: "部门负责人",
  FINANCE_APPROVER: "财务审批人",
  ENTERPRISE_APPROVER: "企业审批人",
  DEPARTMENT_ADMIN: "部门系统管理员",
  SYSTEM_ADMIN: "总系统管理员",
  ROOT_ADMIN: "最高级审批账号",
  ROLE_GRANTED: "授予角色",
  ROLE_REVOKED: "撤销角色",
  MEMBERSHIP_APPROVED: "通过身份申请",
  MEMBERSHIP_REJECTED: "拒绝身份申请",
  MEMBERSHIP_REQUEST: "身份申请",
  USER_ROLE: "用户角色",
  USER: "用户",
  DEPARTMENT: "部门",
  SYSTEM: "系统",
  ORGANIZATION_SCOPE: "全组织",
};

export function displayLabel(
  value: string | null | undefined,
  fallback = "—",
): string {
  if (!value) return fallback;
  return labels[value] ?? value.replace(/_/g, " ").toLowerCase();
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) return "—";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat("zh-CN", {
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false,
  })
    .format(date)
    .replace(/\//g, "-")
    .replace(" 24:", " 00:");
}

export function statusTagType(
  status: string,
): "success" | "warning" | "danger" | "info" | "primary" {
  if (status === "ACTIVE" || status === "APPROVED") return "success";
  if (status === "PENDING" || status === "PENDING_CONFIRMATION")
    return "warning";
  if (status === "REJECTED" || status === "DISABLED") return "danger";
  return "info";
}
