<script setup lang="ts">
import { Icon } from "@iconify/vue";
import archiveIcon from "@iconify-icons/lucide/archive";
import bellIcon from "@iconify-icons/lucide/bell";
import buildingIcon from "@iconify-icons/lucide/building-2";
import chartIcon from "@iconify-icons/lucide/chart-no-axes-combined";
import checkSquareIcon from "@iconify-icons/lucide/square-check-big";
import clipboardIcon from "@iconify-icons/lucide/clipboard-list";
import fileClockIcon from "@iconify-icons/lucide/file-clock";
import fileTextIcon from "@iconify-icons/lucide/file-text";
import fingerprintIcon from "@iconify-icons/lucide/fingerprint";
import historyIcon from "@iconify-icons/lucide/history";
import dashboardIcon from "@iconify-icons/lucide/layout-dashboard";
import logOutIcon from "@iconify-icons/lucide/log-out";
import menuIcon from "@iconify-icons/lucide/menu";
import networkIcon from "@iconify-icons/lucide/network";
import plusIcon from "@iconify-icons/lucide/plus";
import settingsIcon from "@iconify-icons/lucide/settings-2";
import shieldIcon from "@iconify-icons/lucide/shield-check";
import userIcon from "@iconify-icons/lucide/user-round";
import usersIcon from "@iconify-icons/lucide/users-round";
import xIcon from "@iconify-icons/lucide/x";
import { ElBadge, ElNotification } from "element-plus";
import { computed, onUnmounted, ref, watch } from "vue";
import { RouterView, useRoute, useRouter } from "vue-router";
import { authState, completeLogout, logout } from "@/api/auth";
import { notificationState, notificationsApi } from "@/api/notifications";
import {
  actionQueueState,
  clearActionQueues,
  refreshActionQueues,
} from "@/api/actionQueues";
import { NotificationPollingController } from "@/notifications/notificationPolling";
import UserAvatar from "@/components/UserAvatar.vue";

const router = useRouter();
const route = useRoute();
const navigationOpen = ref(false);

const roles = computed(() => authState.user?.roleKeys ?? []);
const isActive = computed(() => authState.user?.status === "ACTIVE");
const canReviewIdentity = computed(() =>
  roles.value.some((role) =>
    ["ROOT_ADMIN", "SYSTEM_ADMIN", "DEPARTMENT_ADMIN"].includes(role),
  ),
);
const isSystemAdmin = computed(() => roles.value.includes("SYSTEM_ADMIN"));
const isRootAdmin = computed(() => roles.value.includes("ROOT_ADMIN"));
const isPlatformAdmin = computed(
  () => isSystemAdmin.value || isRootAdmin.value,
);
const isDepartmentManager = computed(() =>
  roles.value.includes("DEPARTMENT_MANAGER"),
);
const canUseDailyWorkflow = computed(() => !roles.value.includes("ROOT_ADMIN"));
const canCreateApplication = computed(
  () => isActive.value && !roles.value.includes("ROOT_ADMIN"),
);

const pageTitles: Record<string, string> = {
  dashboard: "工作台",
  applications: "我的申请",
  "new-application": "发起申请",
  "application-detail": "申请详情",
  "pending-tasks": "我的待办",
  "completed-tasks": "我的已办",
  notifications: "通知中心",
  "workflow-delegations": "审批委托",
  "personal-statistics": "个人统计",
  "department-statistics": "部门统计",
  profile: "个人资料",
  "admin-identity-reviews": "身份审核",
  "admin-identity-review-detail": "身份审核详情",
  "admin-users": "用户管理",
  "admin-user-detail": "用户详情",
  "admin-user-roles": "角色权限",
  "admin-departments": "部门管理",
  "admin-workflow-templates": "流程模板",
  "admin-statistics": "统计分析",
  "admin-system-configuration": "系统配置",
  "admin-audit-logs": "管理审计",
};
const currentPageTitle = computed(
  () => pageTitles[String(route.name ?? "")] ?? "企业审批系统",
);

async function refreshHeaderCounts() {
  const [unreadCount] = await Promise.all([
    notificationsApi.refreshUnreadCount(),
    refreshActionQueues(roles.value),
  ]);
  return unreadCount;
}

async function signOut() {
  polling.stop();
  clearActionQueues();
  try {
    await logout();
  } catch {
    // Local session state is still cleared when the server is temporarily unavailable.
  } finally {
    try {
      await router.replace("/login");
    } finally {
      completeLogout();
    }
  }
}

const polling = new NotificationPollingController({
  fetchUnreadCount: refreshHeaderCounts,
  isEligible: () => authState.user?.status === "ACTIVE",
  isVisible: () => document.visibilityState === "visible",
  onIncrease: (increase) =>
    ElNotification({
      title: "审批进度有新变化",
      message: `新增 ${increase} 条未读通知，点击查看`,
      type: "info",
      duration: 7000,
      customClass: "polling-notification-change",
      onClick: () => void router.push("/notifications"),
    }),
});

watch(
  () =>
    `${authState.user?.userId ?? ""}:${authState.user?.status ?? ""}:${roles.value.join(",")}`,
  () => {
    if (authState.user?.status === "ACTIVE")
      polling.start(String(authState.user.userId));
    else {
      polling.stop();
      notificationState.unreadCount = 0;
      clearActionQueues();
    }
  },
  { immediate: true },
);
watch(
  () => route.fullPath,
  () => {
    navigationOpen.value = false;
    polling.refreshNow();
  },
);

const handleVisibilityChange = () => polling.handleVisibilityChange();
document.addEventListener("visibilitychange", handleVisibilityChange);
onUnmounted(() => {
  document.removeEventListener("visibilitychange", handleVisibilityChange);
  polling.dispose();
});
</script>

<template>
  <div :class="['app-shell', { 'is-authenticated': authState.user }]">
    <a class="skip-link" href="#main-content">跳到主要内容</a>

    <template v-if="authState.user">
      <button
        v-if="navigationOpen"
        class="navigation-scrim"
        type="button"
        aria-label="关闭导航"
        @click="navigationOpen = false"
      />

      <header class="workspace-header">
        <div class="header-brand-area">
          <button
            class="navigation-toggle"
            type="button"
            aria-label="打开导航"
            @click="navigationOpen = true"
          >
            <Icon :icon="menuIcon" aria-hidden="true" />
          </button>
          <router-link class="header-brand" to="/dashboard">
            <span class="brand-mark" aria-hidden="true">
              <Icon :icon="checkSquareIcon" />
            </span>
            <strong><span>B-S</span> 企业审批平台</strong>
          </router-link>
        </div>
        <div class="workspace-title">
          <span>当前位置</span><strong>{{ currentPageTitle }}</strong>
        </div>
        <div class="header-actions">
          <router-link
            v-if="
              canCreateApplication &&
              !['dashboard', 'applications', 'new-application'].includes(
                String(route.name),
              )
            "
            class="header-create-link"
            to="/applications/new"
            aria-label="发起申请"
            ><Icon :icon="plusIcon" aria-hidden="true" /><span
              >发起申请</span
            ></router-link
          >
          <router-link
            class="header-icon-link"
            to="/notifications"
            aria-label="查看通知"
          >
            <el-badge
              :value="notificationState.unreadCount"
              :hidden="notificationState.unreadCount === 0"
              :max="99"
              ><Icon :icon="bellIcon" aria-hidden="true"
            /></el-badge>
          </router-link>
          <router-link class="header-profile-link" to="/profile">
            <UserAvatar
              class="header-avatar"
              :full-name="authState.user.fullName"
              :username="authState.user.username"
              :avatar-version="authState.user.avatarVersion"
              decorative
            />
            <span class="header-user-copy">
              <strong>{{ authState.user.fullName }}</strong>
              <small>{{
                authState.user.department?.name ?? "待确认部门"
              }}</small>
            </span>
          </router-link>
        </div>
      </header>

      <aside
        :class="['app-sidebar', { open: navigationOpen }]"
        aria-label="主导航"
      >
        <div class="sidebar-mobile-heading">
          <strong>功能导航</strong>
          <button
            class="sidebar-close"
            type="button"
            aria-label="关闭导航"
            @click="navigationOpen = false"
          >
            <Icon :icon="xIcon" aria-hidden="true" />
          </button>
        </div>

        <nav class="sidebar-nav">
          <template v-if="isActive">
            <section class="nav-section nav-section-home" aria-label="工作台">
              <router-link to="/dashboard"
                ><Icon :icon="dashboardIcon" /><span>工作台</span></router-link
              >
            </section>
            <section
              v-if="canUseDailyWorkflow"
              class="nav-section"
              aria-labelledby="nav-work"
            >
              <h2 id="nav-work">日常工作</h2>
              <router-link to="/applications"
                ><Icon :icon="fileTextIcon" /><span>我的申请</span></router-link
              >
              <router-link
                to="/tasks/pending"
                :aria-label="
                  actionQueueState.pendingTasks
                    ? `我的待办，${actionQueueState.pendingTasks} 项待处理`
                    : '我的待办'
                "
              >
                <Icon :icon="clipboardIcon" /><el-badge
                  class="nav-label-badge"
                  :value="actionQueueState.pendingTasks"
                  :hidden="actionQueueState.pendingTasks === 0"
                  :max="99"
                  >我的待办</el-badge
                >
              </router-link>
              <router-link to="/tasks/completed"
                ><Icon :icon="archiveIcon" /><span>我的已办</span></router-link
              >
              <router-link
                to="/notifications"
                :aria-label="
                  notificationState.unreadCount
                    ? `通知，${notificationState.unreadCount} 条未读`
                    : '通知'
                "
              >
                <Icon :icon="bellIcon" /><el-badge
                  class="nav-label-badge"
                  :value="notificationState.unreadCount"
                  :hidden="notificationState.unreadCount === 0"
                  :max="99"
                  >通知中心</el-badge
                >
              </router-link>
            </section>

            <section class="nav-section" aria-labelledby="nav-insight">
              <h2 id="nav-insight">管理与统计</h2>
              <router-link v-if="canUseDailyWorkflow" to="/workflow/delegations"
                ><Icon :icon="fileClockIcon" /><span
                  >审批委托</span
                ></router-link
              >
              <router-link v-if="canUseDailyWorkflow" to="/statistics/me"
                ><Icon :icon="chartIcon" /><span>个人统计</span></router-link
              >
              <router-link
                v-if="isDepartmentManager"
                to="/statistics/department"
                ><Icon :icon="buildingIcon" /><span>部门统计</span></router-link
              >
              <router-link
                v-if="canReviewIdentity"
                to="/admin/identity-reviews"
                :aria-label="
                  actionQueueState.pendingIdentityReviews
                    ? `身份审核，${actionQueueState.pendingIdentityReviews} 项待处理`
                    : '身份审核'
                "
              >
                <Icon :icon="fingerprintIcon" /><el-badge
                  class="nav-label-badge"
                  :value="actionQueueState.pendingIdentityReviews"
                  :hidden="actionQueueState.pendingIdentityReviews === 0"
                  :max="99"
                  >身份审核</el-badge
                >
              </router-link>
            </section>

            <section
              v-if="isPlatformAdmin"
              class="nav-section"
              aria-labelledby="nav-admin"
            >
              <h2 id="nav-admin">系统后台</h2>
              <router-link to="/admin/users"
                ><Icon :icon="usersIcon" /><span>用户管理</span></router-link
              >
              <router-link to="/admin/departments"
                ><Icon :icon="buildingIcon" /><span>部门管理</span></router-link
              >
              <router-link v-if="isSystemAdmin" to="/admin/workflow-templates"
                ><Icon :icon="networkIcon" /><span>流程模板</span></router-link
              >
              <router-link v-if="isSystemAdmin" to="/admin/statistics"
                ><Icon :icon="chartIcon" /><span>统计分析</span></router-link
              >
              <router-link v-if="isSystemAdmin" to="/admin/system-configuration"
                ><Icon :icon="settingsIcon" /><span>系统配置</span></router-link
              >
              <router-link to="/admin/audit-logs"
                ><Icon :icon="historyIcon" /><span>管理审计</span></router-link
              >
            </section>
          </template>
          <section class="nav-section" aria-labelledby="nav-account">
            <h2 id="nav-account">账户</h2>
            <router-link to="/profile"
              ><Icon :icon="userIcon" /><span>个人资料</span></router-link
            >
          </section>
        </nav>

        <div class="sidebar-account">
          <UserAvatar
            class="account-avatar"
            :full-name="authState.user.fullName"
            :username="authState.user.username"
            :avatar-version="authState.user.avatarVersion"
            decorative
          />
          <span class="account-copy"
            ><strong>{{ authState.user.fullName }}</strong
            ><small>{{
              authState.user.department?.name ?? "待确认部门"
            }}</small></span
          >
          <button
            type="button"
            title="退出登录"
            aria-label="退出登录"
            @click="signOut"
          >
            <Icon :icon="logOutIcon" />
          </button>
        </div>
      </aside>

      <div class="workspace-column">
        <main id="main-content" class="app-main" tabindex="-1">
          <RouterView />
        </main>
      </div>
    </template>

    <template v-else>
      <header class="public-header">
        <router-link class="public-brand" to="/login"
          ><Icon :icon="shieldIcon" /><span>企业审批系统</span></router-link
        >
      </header>
      <main id="main-content" class="app-main login-main" tabindex="-1">
        <RouterView />
      </main>
    </template>
  </div>
</template>
