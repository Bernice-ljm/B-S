<script setup lang="ts">
import {
  ElAlert,
  ElButton,
  ElDatePicker,
  ElEmpty,
  ElInput,
  ElOption,
  ElPagination,
  ElSelect,
  ElSkeleton,
  ElTable,
  ElTableColumn,
  ElTag,
} from "element-plus";
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { applicationsApi } from "@/api/applications";
import { readableHttpError } from "@/api/http";
import type { HandledTask, PendingTask } from "@/api/types";

const route = useRoute();
const mode = computed<"pending" | "completed">(() =>
  route.name === "completed-tasks" ? "completed" : "pending",
);
const loading = ref(true);
const error = ref("");
const items = ref<Array<PendingTask | HandledTask>>([]);
const total = ref(0);
const page = ref(1);
const size = ref(20);
const filters = reactive({
  applicationType: "",
  applicant: "",
  result: "",
  keyword: "",
  from: "",
  to: "",
});
const typeText: Record<string, string> = {
  PROCUREMENT: "采购",
  TRAVEL: "差旅",
  REIMBURSEMENT: "报销",
  CUSTOM: "自定义",
};
const resultText: Record<string, string> = {
  APPROVED: "通过",
  REJECTED: "驳回",
};
const formatTime = (value: string) => value.replace("T", " ");
const pendingItem = (row: PendingTask | HandledTask): row is PendingTask =>
  row.taskStatus === "PENDING";
const taskRow = (row: unknown) => row as PendingTask | HandledTask;
function taskTime(row: unknown): string {
  const item = taskRow(row);
  return pendingItem(item) ? item.taskCreatedAt : item.actedAt;
}

async function load() {
  loading.value = true;
  error.value = "";
  try {
    const result =
      mode.value === "pending"
        ? await applicationsApi.pending(page.value - 1, size.value, {
            applicationType: filters.applicationType || undefined,
            applicant: filters.applicant.trim() || undefined,
            keyword: filters.keyword.trim() || undefined,
            createdFrom: filters.from || undefined,
            createdTo: filters.to || undefined,
          })
        : await applicationsApi.completedTasks(page.value - 1, size.value, {
            applicationType: filters.applicationType || undefined,
            result: filters.result || undefined,
            keyword: filters.keyword.trim() || undefined,
            actedFrom: filters.from || undefined,
            actedTo: filters.to || undefined,
          });
    items.value = result.items;
    total.value = result.total;
  } catch (cause) {
    error.value = readableHttpError(cause);
  } finally {
    loading.value = false;
  }
}

function search() {
  page.value = 1;
  void load();
}
function reset() {
  Object.assign(filters, {
    applicationType: "",
    applicant: "",
    result: "",
    keyword: "",
    from: "",
    to: "",
  });
  search();
}
watch(mode, reset);
onMounted(() => void load());
</script>

<template>
  <section>
    <div class="page-heading">
      <div>
        <h1>{{ mode === "pending" ? "我的待办" : "我的已办" }}</h1>
      </div>
    </div>
    <section class="task-workspace" aria-labelledby="task-list-heading">
      <div class="task-workspace-heading">
        <div class="task-tabs" aria-label="审批记录类型">
          <router-link
            :to="{ name: 'pending-tasks' }"
            :class="{ active: mode === 'pending' }"
            >待处理</router-link
          >
          <router-link
            :to="{ name: 'completed-tasks' }"
            :class="{ active: mode === 'completed' }"
            >已处理</router-link
          >
        </div>
        <div class="task-total">
          <strong id="task-list-heading">{{
            mode === "pending" ? "待处理任务" : "处理记录"
          }}</strong
          ><span>共 {{ total }} 条</span>
        </div>
      </div>
      <div class="task-filter-panel">
        <div class="filters">
          <el-select
            v-model="filters.applicationType"
            aria-label="按申请类型筛选"
            clearable
            placeholder="全部类型…"
            style="width: 140px"
            @change="search"
          >
            <el-option
              v-for="(label, value) in typeText"
              :key="value"
              :label="label"
              :value="value"
            />
          </el-select>
          <el-input
            v-if="mode === 'pending'"
            v-model="filters.applicant"
            aria-label="按申请人搜索"
            clearable
            placeholder="申请人姓名或用户名…"
            style="width: 200px"
            @keyup.enter="search"
          />
          <el-select
            v-else
            v-model="filters.result"
            aria-label="按处理结果筛选"
            clearable
            placeholder="全部结果…"
            style="width: 130px"
            @change="search"
          >
            <el-option label="通过" value="APPROVED" /><el-option
              label="驳回"
              value="REJECTED"
            />
          </el-select>
          <el-input
            v-model="filters.keyword"
            aria-label="按申请编号或标题搜索"
            clearable
            placeholder="申请编号或标题…"
            style="width: 210px"
            @keyup.enter="search"
          />
          <el-date-picker
            v-model="filters.from"
            aria-label="筛选开始日期"
            type="date"
            value-format="YYYY-MM-DD"
            :placeholder="
              mode === 'pending' ? '进入待办开始日期' : '处理开始日期'
            "
          />
          <el-date-picker
            v-model="filters.to"
            aria-label="筛选结束日期"
            type="date"
            value-format="YYYY-MM-DD"
            :placeholder="
              mode === 'pending' ? '进入待办结束日期' : '处理结束日期'
            "
          />
          <el-button type="primary" @click="search">查询</el-button
          ><el-button @click="reset">重置</el-button>
        </div>
      </div>
      <el-alert
        v-if="error"
        :title="error"
        type="error"
        show-icon
        :closable="false"
      />
      <el-skeleton v-else-if="loading" :rows="5" animated />
      <el-empty
        v-else-if="!items.length"
        :description="
          mode === 'pending'
            ? '当前没有符合条件的待办任务'
            : '当前没有符合条件的已办记录'
        "
      />
      <el-table v-else :data="items" class="task-table">
        <el-table-column label="审批事项" min-width="280">
          <template #default="s">
            <div class="task-primary-cell">
              <router-link
                :to="{
                  name: 'application-detail',
                  params: { id: s.row.applicationId },
                }"
                >{{ s.row.title }}</router-link
              >
              <span>{{ s.row.applicationNo }} · {{ s.row.applicantName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="100"
          ><template #default="s">{{
            typeText[s.row.applicationType] || s.row.applicationType
          }}</template></el-table-column
        >
        <el-table-column prop="nodeName" label="审批节点" min-width="140" />
        <el-table-column
          v-if="mode === 'pending'"
          label="任务属性"
          min-width="190"
        >
          <template #default="s"
            ><div class="task-flags">
              <el-tag v-if="s.row.approvalMode === 'ALL'" size="small"
                >会签</el-tag
              >
              <el-tag v-else-if="s.row.approvalMode === 'ANY_ONE'" size="small"
                >或签</el-tag
              >
              <el-tag v-if="s.row.delegationId" size="small" type="warning"
                >代理任务 · 原审批人 {{ s.row.initialAssigneeName }}</el-tag
              >
              <el-tag
                v-if="
                  s.row.dueAt && new Date(s.row.dueAt).getTime() <= Date.now()
                "
                size="small"
                type="danger"
                >已超时</el-tag
              >
              <span v-if="s.row.reminderCount"
                >已催办 {{ s.row.reminderCount }} 次</span
              >
            </div></template
          >
        </el-table-column>
        <el-table-column label="任务状态" width="100">
          <template #default="s"
            ><el-tag
              :type="
                s.row.taskStatus === 'REJECTED'
                  ? 'danger'
                  : s.row.taskStatus === 'APPROVED'
                    ? 'success'
                    : 'warning'
              "
              >{{
                s.row.taskStatus === "PENDING"
                  ? "待处理"
                  : resultText[s.row.taskStatus]
              }}</el-tag
            ></template
          >
        </el-table-column>
        <el-table-column
          :label="mode === 'pending' ? '进入待办时间' : '实际处理时间'"
          min-width="180"
        >
          <template #default="s">{{ formatTime(taskTime(s.row)) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="s"
            ><router-link
              class="table-action-link"
              :to="{
                name: 'application-detail',
                params: { id: s.row.applicationId },
              }"
              >{{ mode === "pending" ? "查看并处理" : "查看详情" }}</router-link
            ></template
          >
        </el-table-column>
      </el-table>
      <el-pagination
        v-if="total > 0"
        v-model:current-page="page"
        v-model:page-size="size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="sizes, prev, pager, next, total"
        class="pager"
        @current-change="load"
        @size-change="search"
      />
    </section>
  </section>
</template>

<style scoped>
.task-workspace {
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--app-line);
  border-radius: 8px;
  background: #fff;
}
.task-workspace-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 0;
  padding: 0 18px;
  border-bottom: 1px solid var(--app-line);
}
.task-tabs {
  display: flex;
  align-items: center;
  gap: 22px;
}
.task-tabs a {
  position: relative;
  min-width: 70px;
  padding: 18px 4px 16px;
  color: var(--app-muted);
  font-size: 13px;
  font-weight: 700;
  text-align: center;
  text-decoration: none;
}
.task-tabs a:hover { color: var(--app-ink); }
.task-tabs a.active {
  color: var(--app-primary-strong);
}
.task-tabs a.active::after {
  position: absolute;
  right: 4px;
  bottom: -1px;
  left: 4px;
  height: 2px;
  background: var(--app-primary);
  content: "";
}
.task-total {
  display: flex;
  align-items: baseline;
  gap: 10px;
}
.task-total strong {
  font-size: 15px;
}
.task-total span {
  color: var(--app-muted);
  font-size: 12px;
}
.task-filter-panel {
  margin: 0;
  padding: 13px 18px;
  border-bottom: 1px solid var(--app-line);
  background: #f7f9fc;
}
.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 0;
}
.pager {
  margin: 0;
  padding: 16px 18px;
  justify-content: flex-end;
}
.task-workspace :deep(.el-alert) { margin: 16px 18px; width: auto; }
.task-workspace :deep(.el-skeleton) { padding: 20px 18px; }
.task-workspace :deep(.el-empty) { padding-block: 36px; }
.task-flags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.task-primary-cell { min-width: 0; display: grid; gap: 4px; }
.task-primary-cell a {
  overflow: hidden;
  color: var(--app-ink);
  font-weight: 700;
  text-decoration: none;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.task-primary-cell a:hover { color: var(--app-primary); text-decoration: underline; text-underline-offset: 3px; }
.task-primary-cell span { color: var(--app-muted); font-size: 12px; font-variant-numeric: tabular-nums; }
@media (max-width: 640px) {
  .task-workspace {
    overflow: visible;
  }
  .task-workspace-heading {
    align-items: flex-start;
    flex-direction: column;
  }
  .task-tabs {
    width: 100%;
  }
  .task-tabs a {
    flex: 1;
  }
  .task-filter-panel {
    padding: 12px 0;
  }
}
</style>
