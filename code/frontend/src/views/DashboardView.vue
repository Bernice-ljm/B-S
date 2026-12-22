<script setup lang="ts">
import { Icon } from "@iconify/vue";
import arrowRightIcon from "@iconify-icons/lucide/arrow-right";
import bellIcon from "@iconify-icons/lucide/bell";
import clipboardIcon from "@iconify-icons/lucide/clipboard-list";
import fileTextIcon from "@iconify-icons/lucide/file-text";
import plusIcon from "@iconify-icons/lucide/plus";
import { computed, onMounted, ref } from "vue";
import { authState } from "@/api/auth";
import { applicationsApi } from "@/api/applications";
import { readableHttpError } from "@/api/http";
import {
  notificationState,
  notificationsApi,
  type InAppNotification,
} from "@/api/notifications";
import {
  getPersonalStatistics,
  type PersonalStatisticsResponse,
} from "@/api/statistics";
import type {
  ApplicationSummary,
  PendingTask,
} from "@/api/types";

const loading = ref(true);
const error = ref("");
const statistics = ref<PersonalStatisticsResponse | null>(null);
const recentApplications = ref<ApplicationSummary[]>([]);
const recentTasks = ref<PendingTask[]>([]);
const recentNotifications = ref<InAppNotification[]>([]);

const isRootAdmin = computed(() =>
  authState.user?.roleKeys.includes("ROOT_ADMIN"),
);
const firstName = computed(() => authState.user?.fullName || "你好");
const applicationStatus = computed(() => {
  const applications = statistics.value?.applications;
  const items = [
    { label: "审批中", value: applications?.inApproval ?? 0, tone: "active" },
    { label: "已通过", value: applications?.approved ?? 0, tone: "success" },
    { label: "草稿", value: applications?.draft ?? 0, tone: "draft" },
    { label: "已驳回", value: applications?.rejected ?? 0, tone: "danger" },
  ];
  const maximum = Math.max(1, ...items.map((item) => item.value));
  return items.map((item) => ({
    ...item,
    width: `${Math.max(item.value ? 8 : 0, (item.value / maximum) * 100)}%`,
  }));
});
const today = new Intl.DateTimeFormat("zh-CN", {
  month: "long",
  day: "numeric",
  weekday: "long",
}).format(new Date());

const statusText: Record<string, string> = {
  DRAFT: "草稿",
  IN_APPROVAL: "审批中",
  APPROVED: "已通过",
  REJECTED: "已驳回",
  WITHDRAWN: "已撤回",
};
const typeText: Record<string, string> = {
  PROCUREMENT: "采购",
  TRAVEL: "差旅",
  REIMBURSEMENT: "报销",
  CUSTOM: "自定义",
};
const notificationText: Record<string, string> = {
  TASK_ASSIGNED: "收到新的审批任务",
  APPLICATION_SUBMITTED: "申请已提交",
  APPLICATION_APPROVED: "申请已通过",
  APPLICATION_REJECTED: "申请已驳回",
  APPLICATION_WITHDRAWN: "申请已撤回",
  TASK_OVERDUE_REMINDER: "审批任务即将超时",
  DELEGATION_CREATED: "审批委托已创建",
  DELEGATION_REVOKED: "审批委托已撤销",
  TASK_DELEGATED: "收到委托审批任务",
  DELEGATED_APPROVAL_COMPLETED: "委托审批已完成",
};

const dateTimeFormatter = new Intl.DateTimeFormat("zh-CN", {
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});
const formatTime = (value: string | null) =>
  value ? dateTimeFormatter.format(new Date(value)) : "-";

async function loadDashboard() {
  loading.value = true;
  error.value = "";
  try {
    if (isRootAdmin.value) {
      const notifications = await notificationsApi.list({ page: 0, size: 5 });
      recentNotifications.value = notifications.items;
      return;
    }

    const [statsResult, applicationsResult, tasksResult, notificationsResult] =
      await Promise.all([
        getPersonalStatistics(),
        applicationsApi.mine(0, 5),
        applicationsApi.pending(0, 5),
        notificationsApi.list({ page: 0, size: 5 }),
      ]);
    statistics.value = statsResult;
    recentApplications.value = applicationsResult.items;
    recentTasks.value = tasksResult.items;
    recentNotifications.value = notificationsResult.items;
  } catch (cause) {
    error.value = readableHttpError(cause);
  } finally {
    loading.value = false;
  }
}

onMounted(() => void loadDashboard());
</script>

<template>
  <section class="dashboard-page">
    <header class="dashboard-heading">
      <div>
        <p>{{ today }}</p>
        <h1>{{ firstName }}，欢迎回来</h1>
      </div>
      <router-link v-if="!isRootAdmin" class="dashboard-create" to="/applications/new">
        <Icon :icon="plusIcon" aria-hidden="true" />
        发起申请
      </router-link>
    </header>

    <el-alert
      v-if="error"
      :title="error"
      type="error"
      show-icon
      :closable="false"
    />
    <el-skeleton v-else-if="loading" :rows="8" animated />

    <template v-else-if="isRootAdmin">
      <section class="root-entry">
        <div>
          <span>身份治理</span>
          <h2>处理总系统管理员身份申请</h2>
          <p>最高级账号只负责总系统管理员审核，不参与日常申请与审批。</p>
        </div>
        <router-link to="/admin/identity-reviews">
          进入身份审核 <Icon :icon="arrowRightIcon" aria-hidden="true" />
        </router-link>
      </section>
    </template>

    <template v-else>
      <section class="summary-strip" aria-label="工作摘要">
        <router-link to="/tasks/pending">
          <span class="summary-icon tone-blue" aria-hidden="true">
            <Icon :icon="clipboardIcon" />
          </span>
          <span class="summary-copy">
            <small>待我审批</small>
            <strong>{{ statistics?.pendingTasks.total ?? 0 }}</strong>
          </span>
        </router-link>
        <router-link to="/applications">
          <span class="summary-icon tone-teal" aria-hidden="true">
            <Icon :icon="fileTextIcon" />
          </span>
          <span class="summary-copy">
            <small>我的申请</small>
            <strong>{{ statistics?.applications.total ?? 0 }}</strong>
          </span>
        </router-link>
        <router-link to="/tasks/completed">
          <span class="summary-icon tone-violet" aria-hidden="true">
            <Icon :icon="arrowRightIcon" />
          </span>
          <span class="summary-copy">
            <small>已处理</small>
            <strong>{{ statistics?.handledTasks.total ?? 0 }}</strong>
          </span>
        </router-link>
        <router-link to="/notifications">
          <span class="summary-icon tone-amber" aria-hidden="true">
            <Icon :icon="bellIcon" />
          </span>
          <span class="summary-copy">
            <small>未读通知</small>
            <strong>{{ notificationState.unreadCount }}</strong>
          </span>
        </router-link>
      </section>

      <div class="dashboard-grid">
        <div class="dashboard-main-column">
          <section class="dashboard-panel status-panel">
            <div class="panel-heading">
              <div>
                <Icon :icon="fileTextIcon" aria-hidden="true" />
                <h2>申请状态</h2>
              </div>
              <router-link to="/statistics/me">查看统计</router-link>
            </div>
            <div class="status-chart" aria-label="申请状态数量">
              <div v-for="item in applicationStatus" :key="item.label" class="status-row">
                <span>{{ item.label }}</span>
                <div class="status-track">
                  <i :class="`tone-${item.tone}`" :style="{ width: item.width }" />
                </div>
                <strong>{{ item.value }}</strong>
              </div>
            </div>
          </section>

          <section class="dashboard-panel application-panel">
          <div class="panel-heading">
            <div>
              <Icon :icon="fileTextIcon" aria-hidden="true" />
              <h2>最近申请</h2>
            </div>
            <router-link to="/applications">全部申请</router-link>
          </div>
          <el-empty
            v-if="!recentApplications.length"
            :image-size="56"
            description="还没有申请记录"
          />
          <ul v-else class="work-list">
            <li v-for="application in recentApplications" :key="application.id">
              <router-link
                :to="{ name: 'application-detail', params: { id: application.id } }"
              >
                <span class="work-list-main">
                  <strong>{{ application.title }}</strong>
                  <small>{{ application.applicationNo }} · {{ typeText[application.applicationType] || application.applicationType }}</small>
                </span>
                <span class="work-list-side">
                  <b>{{ statusText[application.status] || application.status }}</b>
                  <small>{{ formatTime(application.submittedAt || application.createdAt) }}</small>
                </span>
              </router-link>
            </li>
          </ul>
          </section>
        </div>

        <aside class="dashboard-side-column">
          <section class="dashboard-panel task-panel">
            <div class="panel-heading">
              <div>
                <Icon :icon="clipboardIcon" aria-hidden="true" />
                <h2>最近待办</h2>
              </div>
              <router-link to="/tasks/pending">全部待办</router-link>
            </div>
            <el-empty
              v-if="!recentTasks.length"
              :image-size="56"
              description="当前没有待处理事项"
            />
            <ul v-else class="work-list compact-work-list">
              <li v-for="task in recentTasks" :key="task.taskId">
                <router-link
                  :to="{ name: 'application-detail', params: { id: task.applicationId } }"
                >
                  <span class="work-list-main">
                    <strong>{{ task.title }}</strong>
                    <small>{{ task.applicantName }} · {{ task.nodeName }}</small>
                  </span>
                  <span class="work-list-side">
                    <small>{{ formatTime(task.taskCreatedAt) }}</small>
                  </span>
                </router-link>
              </li>
            </ul>
          </section>

          <section class="dashboard-panel quick-panel">
            <div class="panel-heading">
              <div>
                <Icon :icon="plusIcon" aria-hidden="true" />
                <h2>快捷发起</h2>
              </div>
            </div>
            <div class="quick-links">
              <router-link to="/applications/new?type=procurement"><span>采购申请</span><small>物品与供应商报价</small></router-link>
              <router-link to="/applications/new?type=travel"><span>差旅申请</span><small>行程与费用预算</small></router-link>
              <router-link to="/applications/new?type=reimbursement"><span>报销申请</span><small>费用明细与票据</small></router-link>
              <router-link to="/applications/new?type=custom"><span>自定义流程</span><small>使用已发布模板</small></router-link>
            </div>
          </section>

          <section class="dashboard-panel notification-panel">
          <div class="panel-heading">
            <div>
              <Icon :icon="bellIcon" aria-hidden="true" />
              <h2>最近通知</h2>
            </div>
            <router-link to="/notifications">通知中心</router-link>
          </div>
          <el-empty
            v-if="!recentNotifications.length"
            :image-size="56"
            description="暂无通知"
          />
          <ul v-else class="notification-list">
            <li v-for="item in recentNotifications" :key="item.id">
              <span :class="['unread-dot', { hidden: item.readAt }]" aria-hidden="true" />
              <router-link
                :to="item.applicationId ? `/applications/${item.applicationId}` : '/notifications'"
              >
                <strong>{{ notificationText[item.notificationType] || "业务通知" }}</strong>
                <small>{{ item.applicationTitle || item.applicationNo || formatTime(item.createdAt) }}</small>
              </router-link>
            </li>
          </ul>
          </section>
        </aside>
      </div>
    </template>
  </section>
</template>

<style scoped>
.dashboard-page { display: grid; gap: 22px; }
.dashboard-heading { display: flex; align-items: end; justify-content: space-between; gap: 24px; padding: 4px 0 2px; }
.dashboard-heading p { margin: 0 0 7px; color: var(--app-muted); font-size: 13px; }
.dashboard-create {
  min-height: 40px;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 9px 15px;
  border-radius: 6px;
  background: var(--app-primary);
  color: #fff;
  font-size: 13px;
  font-weight: 700;
  text-decoration: none;
}
.dashboard-create:hover { background: var(--app-primary-strong); }
.dashboard-create svg { width: 17px; height: 17px; }
.summary-strip { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border: 1px solid var(--app-line); border-radius: 8px; background: #fff; }
.summary-strip a {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 13px;
  padding: 18px 20px;
  border-right: 1px solid var(--app-line);
  color: var(--app-ink);
  text-decoration: none;
}
.summary-strip a:last-child { border-right: 0; }
.summary-strip a:hover { background: var(--app-panel-muted); }
.summary-icon { width: 42px; height: 42px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 10px; }
.summary-icon svg { width: 20px; height: 20px; }
.summary-icon.tone-blue { background: #e6effa; color: #3973b8; }
.summary-icon.tone-teal { background: #e3f2ee; color: #14806f; }
.summary-icon.tone-violet { background: #ece9f8; color: #6958ae; }
.summary-icon.tone-amber { background: #faecdd; color: #b46828; }
.summary-copy { min-width: 0; display: grid; gap: 2px; }
.summary-copy strong { font-size: 27px; line-height: 1.1; font-variant-numeric: tabular-nums; }
.summary-copy small { color: var(--app-muted); font-size: 12px; }
.dashboard-grid { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(300px, .8fr); gap: 18px; align-items: start; }
.dashboard-main-column,
.dashboard-side-column { min-width: 0; display: grid; gap: 18px; }
.dashboard-panel { min-width: 0; border: 1px solid var(--app-line); border-radius: 8px; background: #fff; }
.panel-heading { min-height: 56px; display: flex; align-items: center; justify-content: space-between; gap: 16px; padding: 13px 18px; border-bottom: 1px solid var(--app-line); }
.panel-heading > div { display: flex; align-items: center; gap: 9px; }
.panel-heading svg { width: 18px; height: 18px; color: var(--app-primary); }
.panel-heading h2 { margin: 0; font-size: 16px; }
.panel-heading > a { color: var(--app-primary); font-size: 12px; font-weight: 700; text-decoration: none; }
.status-chart { display: grid; gap: 17px; padding: 21px 20px 23px; }
.status-row { display: grid; grid-template-columns: 58px minmax(0, 1fr) 34px; align-items: center; gap: 13px; }
.status-row > span { color: var(--app-ink-soft); font-size: 12px; }
.status-row > strong { text-align: right; font-size: 13px; font-variant-numeric: tabular-nums; }
.status-track { height: 8px; overflow: hidden; border-radius: 4px; background: #edf1f5; }
.status-track i { display: block; height: 100%; border-radius: inherit; }
.status-track .tone-active { background: #4c86cf; }
.status-track .tone-success { background: #2b9a78; }
.status-track .tone-draft { background: #9aa8b8; }
.status-track .tone-danger { background: #c76558; }
.work-list, .notification-list { margin: 0; padding: 0; list-style: none; }
.work-list li + li, .notification-list li + li { border-top: 1px solid var(--app-table-line); }
.work-list a { min-height: 68px; display: flex; align-items: center; justify-content: space-between; gap: 20px; padding: 12px 18px; color: var(--app-ink); text-decoration: none; }
.work-list a:hover, .notification-list li:hover { background: var(--app-table-hover); }
.work-list-main, .work-list-side { min-width: 0; display: grid; gap: 4px; }
.work-list-main strong, .work-list-main small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.work-list-main strong { font-size: 14px; }
.work-list-main small, .work-list-side small { color: var(--app-muted); font-size: 12px; }
.work-list-side { flex: 0 0 auto; justify-items: end; }
.work-list-side b { color: var(--app-primary-strong); font-size: 12px; font-weight: 700; }
.compact-work-list a { min-height: 60px; padding-block: 10px; }
.compact-work-list .work-list-side { align-self: end; }
.quick-links { display: grid; grid-template-columns: 1fr 1fr; }
.quick-links a {
  min-width: 0;
  display: grid;
  gap: 4px;
  padding: 16px;
  border-right: 1px solid var(--app-line);
  border-bottom: 1px solid var(--app-line);
  color: var(--app-ink);
  text-decoration: none;
}
.quick-links a:nth-child(2n) { border-right: 0; }
.quick-links a:nth-last-child(-n + 2) { border-bottom: 0; }
.quick-links a:hover { background: var(--app-primary-soft); }
.quick-links span { font-size: 13px; font-weight: 700; }
.quick-links small { overflow: hidden; color: var(--app-muted); font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
.notification-list li { display: grid; grid-template-columns: 8px minmax(0, 1fr); gap: 9px; padding: 12px 16px; }
.notification-list a { min-width: 0; display: grid; gap: 4px; color: var(--app-ink); text-decoration: none; }
.notification-list strong, .notification-list small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.notification-list strong { font-size: 13px; }
.notification-list small { color: var(--app-muted); font-size: 11px; }
.unread-dot { width: 6px; height: 6px; margin-top: 6px; border-radius: 50%; background: var(--app-danger); }
.unread-dot.hidden { visibility: hidden; }
.root-entry {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 28px;
  padding: 28px;
  border: 1px solid var(--app-line);
  border-left: 4px solid var(--app-primary);
  background: #fff;
}
.root-entry span { color: var(--app-primary); font-size: 12px; font-weight: 800; }
.root-entry h2 { margin: 7px 0; font-size: 20px; }
.root-entry p { margin: 0; color: var(--app-muted); line-height: 1.6; }
.root-entry > a { display: inline-flex; align-items: center; gap: 8px; flex: 0 0 auto; color: var(--app-primary); font-weight: 700; text-decoration: none; }
.root-entry svg { width: 17px; height: 17px; }

@media (max-width: 980px) {
  .summary-strip { grid-template-columns: 1fr 1fr; }
  .summary-strip a:nth-child(2) { border-right: 0; }
  .summary-strip a:nth-child(-n + 2) { border-bottom: 1px solid var(--app-line); }
  .dashboard-grid { grid-template-columns: 1fr; }
}
@media (max-width: 600px) {
  .dashboard-heading { align-items: flex-start; }
  .dashboard-heading h1 { font-size: 24px; }
  .dashboard-create { width: 40px; padding: 0; justify-content: center; font-size: 0; }
  .summary-strip { grid-template-columns: 1fr; }
  .summary-strip a { border-right: 0; border-bottom: 1px solid var(--app-line); }
  .summary-strip a:nth-child(2) { border-bottom: 1px solid var(--app-line); }
  .summary-strip a:last-child { border-bottom: 0; }
  .work-list a { align-items: flex-start; }
  .work-list-side { max-width: 42%; }
  .root-entry { align-items: flex-start; flex-direction: column; }
}
</style>
