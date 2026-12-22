<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { useRouter } from "vue-router";
import {
  ElAlert,
  ElButton,
  ElCard,
  ElEmpty,
  ElOption,
  ElPagination,
  ElSelect,
  ElSkeleton,
  ElTag,
} from "element-plus";
import {
  notificationState,
  notificationsApi,
  type InAppNotification,
} from "@/api/notifications";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";

const router = useRouter();
const items = ref<InAppNotification[]>([]),
  total = ref(0),
  loading = ref(false),
  error = ref("");
const query = reactive({ state: "UNREAD", type: "", page: 0, size: 20 });
const labels: Record<string, string> = {
  TASK_ASSIGNED: "收到新待办",
  APPLICATION_SUBMITTED: "申请已提交",
  APPLICATION_APPROVED: "申请已通过",
  APPLICATION_REJECTED: "申请被驳回",
  APPLICATION_WITHDRAWN: "申请已撤回",
  TASK_OVERDUE_REMINDER: "审批任务催办",
  DELEGATION_CREATED: "收到审批委托",
  DELEGATION_REVOKED: "审批委托已撤销",
  TASK_DELEGATED: "收到代理审批任务",
  DELEGATED_APPROVAL_COMPLETED: "代理审批已完成",
};

async function load() {
  loading.value = true;
  try {
    const result = await notificationsApi.list({
      page: query.page,
      size: query.size,
      unread: query.state === "ALL" ? undefined : query.state === "UNREAD",
      type: query.type || undefined,
    });
    items.value = result.items;
    total.value = result.total;
    error.value = "";
    await notificationsApi.refreshUnreadCount();
  } catch (e) {
    error.value = readableHttpError(e);
  } finally {
    loading.value = false;
  }
}
async function markRead(item: InAppNotification) {
  try {
    await notificationsApi.markRead(item.id);
    await showActionFeedback("通知已标为已读。");
    await load();
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  }
}
async function markAll() {
  if (
    !(await confirmAction(
      "确认将当前全部未读通知标记为已读？",
      "全部标为已读",
      "info",
    ))
  )
    return;
  try {
    const result = await notificationsApi.markAllRead();
    await showActionFeedback(`已将 ${result.updated} 条通知标为已读。`);
    await load();
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  }
}
async function open(item: InAppNotification) {
  try {
    if (!item.readAt) {
      await notificationsApi.markRead(item.id);
    }
    notificationState.unreadCount = Math.max(
      0,
      notificationState.unreadCount - (item.readAt ? 0 : 1),
    );
    if (item.applicationId) {
      await router.push({
        name: "application-detail",
        params: { id: item.applicationId },
      });
    } else {
      await router.push({ name: "workflow-delegations" });
    }
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  }
}
const format = (value: string) => new Date(value).toLocaleString("zh-CN");
onMounted(load);
</script>

<template>
  <section>
    <div class="page-heading">
      <div><h1>站内通知</h1></div>
      <el-button
        :disabled="notificationState.unreadCount === 0"
        @click="markAll"
        >全部标为已读</el-button
      >
    </div>
    <el-card>
      <div class="toolbar">
        <el-select
          v-model="query.state"
          @change="
            query.page = 0;
            load();
          "
          ><el-option label="未读" value="UNREAD" /><el-option
            label="已读"
            value="READ" /><el-option label="全部" value="ALL"
        /></el-select>
        <el-select
          v-model="query.type"
          clearable
          placeholder="全部类型"
          @change="
            query.page = 0;
            load();
          "
          ><el-option
            v-for="(label, type) in labels"
            :key="type"
            :label="label"
            :value="type"
        /></el-select>
      </div>
      <el-alert
        v-if="error"
        :title="error"
        type="error"
        show-icon
      /><el-skeleton v-else-if="loading" :rows="5" animated />
      <el-empty v-else-if="!items.length" description="没有符合条件的通知" />
      <div v-else class="notice-list">
        <article
          v-for="item in items"
          :key="item.id"
          :class="['notice', { unread: !item.readAt }]"
        >
          <button class="notice-main" type="button" @click="open(item)">
            <span
              ><el-tag size="small" :type="item.readAt ? 'info' : 'primary'">{{
                labels[item.notificationType]
              }}</el-tag>
              {{ item.applicationTitle || "审批委托" }}</span
            ><small
              >{{ item.applicationNo || `委托 #${item.delegationId}` }} ·
              {{ format(item.createdAt) }}</small
            >
          </button>
          <el-button
            v-if="!item.readAt"
            link
            type="primary"
            @click="markRead(item)"
            >标为已读</el-button
          >
        </article>
      </div>
      <el-pagination
        layout="total,prev,pager,next"
        :total="total"
        :page-size="query.size"
        :current-page="query.page + 1"
        @current-change="
          (p: number) => {
            query.page = p - 1;
            load();
          }
        "
      />
    </el-card>
  </section>
</template>

<style scoped>
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 16px;
}
.toolbar .el-select {
  width: 180px;
}
.notice-list {
  display: grid;
  gap: 8px;
  margin-bottom: 16px;
}
.notice {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
}
.notice.unread {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.notice-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  border: 0;
  background: none;
  text-align: left;
  cursor: pointer;
  color: inherit;
}
.notice-main small {
  color: var(--el-text-color-secondary);
}
</style>
