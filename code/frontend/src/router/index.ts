import { createRouter, createWebHistory } from "vue-router";

import { authState, restoreSession } from "@/api/auth";

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: "/",
      redirect: "/dashboard",
    },
    {
      path: "/login",
      name: "login",
      component: () => import("@/views/LoginView.vue"),
      meta: { public: true },
    },
    {
      path: "/register",
      name: "register",
      component: () => import("@/views/RegisterView.vue"),
      meta: { public: true },
    },
    {
      path: "/dashboard",
      name: "dashboard",
      component: () => import("@/views/DashboardView.vue"),
    },
    {
      path: "/profile",
      name: "profile",
      component: () => import("@/views/ProfileView.vue"),
    },
    {
      path: "/applications",
      name: "applications",
      component: () => import("@/views/ApplicationsView.vue"),
    },
    {
      path: "/statistics/me",
      name: "personal-statistics",
      component: () => import("@/views/PersonalStatisticsView.vue"),
    },
    {
      path: "/statistics/department",
      name: "department-statistics",
      component: () => import("@/views/DepartmentStatisticsView.vue"),
      meta: { departmentManager: true },
    },
    {
      path: "/applications/new",
      name: "new-application",
      component: () => import("@/views/NewApplicationView.vue"),
    },
    {
      path: "/applications/:id",
      name: "application-detail",
      component: () => import("@/views/ApplicationDetailView.vue"),
    },
    {
      path: "/tasks",
      redirect: "/tasks/pending",
    },
    {
      path: "/tasks/pending",
      name: "pending-tasks",
      component: () => import("@/views/TasksView.vue"),
    },
    {
      path: "/tasks/completed",
      name: "completed-tasks",
      component: () => import("@/views/TasksView.vue"),
    },
    {
      path: "/notifications",
      name: "notifications",
      component: () => import("@/views/NotificationsView.vue"),
    },
    {
      path: "/workflow/delegations",
      name: "workflow-delegations",
      component: () => import("@/views/DelegationsView.vue"),
    },
    {
      path: "/admin/identity-reviews",
      name: "admin-identity-reviews",
      component: () => import("@/views/admin/AdminIdentityReviewsView.vue"),
      meta: { identityReviewer: true },
    },
    {
      path: "/admin/identity-reviews/:id",
      name: "admin-identity-review-detail",
      component: () =>
        import("@/views/admin/AdminIdentityReviewDetailView.vue"),
      meta: { identityReviewer: true },
    },
    {
      path: "/admin/users",
      name: "admin-users",
      component: () => import("@/views/admin/AdminUsersView.vue"),
      meta: { platformAdmin: true },
    },
    {
      path: "/admin/departments",
      name: "admin-departments",
      component: () => import("@/views/admin/AdminDepartmentsView.vue"),
      meta: { platformAdmin: true },
    },
    {
      path: "/admin/users/:id",
      name: "admin-user-detail",
      component: () => import("@/views/admin/AdminUserDetailView.vue"),
      meta: { platformAdmin: true },
    },
    {
      path: "/admin/users/:id/roles",
      name: "admin-user-roles",
      component: () => import("@/views/admin/AdminUserDetailView.vue"),
      meta: { platformAdmin: true },
    },
    {
      path: "/admin/audit-logs",
      name: "admin-audit-logs",
      component: () => import("@/views/admin/AdminAuditLogsView.vue"),
      meta: { platformAdmin: true },
    },
    {
      path: "/admin/workflow-templates",
      name: "admin-workflow-templates",
      component: () => import("@/views/admin/AdminWorkflowTemplatesView.vue"),
      meta: { admin: true },
    },
    {
      path: "/admin/statistics",
      name: "admin-statistics",
      component: () => import("@/views/admin/AdminStatisticsView.vue"),
      meta: { admin: true },
    },
    {
      path: "/admin/system-configuration",
      name: "admin-system-configuration",
      component: () => import("@/views/admin/AdminSystemConfigurationView.vue"),
      meta: { admin: true },
    },
  ],
});

router.beforeEach(async (to) => {
  if (authState.loggingOut) {
    return to.name === "login" ? true : { name: "login" };
  }
  if (!authState.ready) await restoreSession();
  if (!to.meta.public && !authState.user)
    return { name: "login", query: { redirect: to.fullPath } };
  if (
    authState.user?.status === "PENDING_CONFIRMATION" &&
    to.name !== "profile"
  )
    return { name: "profile" };
  if (to.meta.admin && !authState.user?.roleKeys.includes("SYSTEM_ADMIN"))
    return { name: "dashboard" };
  if (
    to.meta.platformAdmin &&
    !authState.user?.roleKeys.some((role) =>
      ["ROOT_ADMIN", "SYSTEM_ADMIN"].includes(role),
    )
  )
    return { name: "dashboard" };
  if (
    to.meta.identityReviewer &&
    !authState.user?.roleKeys.some((role) =>
      ["ROOT_ADMIN", "SYSTEM_ADMIN", "DEPARTMENT_ADMIN"].includes(role),
    )
  )
    return { name: "dashboard" };
  if (
    to.meta.departmentManager &&
    !authState.user?.roleKeys.includes("DEPARTMENT_MANAGER")
  )
    return { name: "dashboard" };
  if ((to.name === "login" || to.name === "register") && authState.user)
    return {
      name: authState.user.status === "ACTIVE" ? "dashboard" : "profile",
    };
  return true;
});

export default router;
