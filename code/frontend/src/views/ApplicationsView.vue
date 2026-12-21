<script setup lang="ts">
import { Icon } from "@iconify/vue";
import briefcaseIcon from "@iconify-icons/lucide/briefcase-business";
import planeIcon from "@iconify-icons/lucide/plane";
import receiptIcon from "@iconify-icons/lucide/receipt-text";
import workflowIcon from "@iconify-icons/lucide/workflow";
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
import { onMounted, reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { applicationsApi } from "@/api/applications";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";
import type { ApplicationSummary } from "@/api/types";

const router = useRouter();
const loading = ref(true);
const actingId = ref<number>();
const error = ref("");
const items = ref<ApplicationSummary[]>([]);
const total = ref(0);
const page = ref(1);
const size = ref(20);
const filters = reactive({
  status: "",
  applicationType: "",
  keyword: "",
  submittedFrom: "",
  submittedTo: "",
});

const money = (value: number | null) =>
  value == null ? "-" : `¥ ${(value / 100).toFixed(2)}`;
const formatTime = (value: string | null) =>
  value ? value.replace("T", " ") : "-";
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
const applicationRow = (row: unknown) => row as ApplicationSummary;

async function load() {
  loading.value = true;
  error.value = "";
  try {
    const result = await applicationsApi.mine(page.value - 1, size.value, {
      status: filters.status || undefined,
      applicationType: filters.applicationType || undefined,
      keyword: filters.keyword.trim() || undefined,
      submittedFrom: filters.submittedFrom || undefined,
      submittedTo: filters.submittedTo || undefined,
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
    status: "",
    applicationType: "",
    keyword: "",
    submittedFrom: "",
    submittedTo: "",
  });
  search();
}

const applicationLaunchers = [
  {
    kind: "procurement",
    title: "采购申请",
    note: "物品、预算与供应商报价",
    icon: briefcaseIcon,
    tone: "teal",
  },
  {
    kind: "travel",
    title: "差旅申请",
    note: "行程、同行人员与费用预算",
    icon: planeIcon,
    tone: "blue",
  },
  {
    kind: "reimbursement",
    title: "报销申请",
    note: "费用明细、票据与重复预警",
    icon: receiptIcon,
    tone: "gold",
  },
  {
    kind: "custom",
    title: "自定义流程",
    note: "使用管理员发布的业务模板",
    icon: workflowIcon,
    tone: "slate",
  },
] as const;
function startApplication(kind: (typeof applicationLaunchers)[number]["kind"]) {
  void router.push({ name: "new-application", query: { type: kind } });
}

async function removeDraft(row: ApplicationSummary) {
  if (
    !(await confirmAction("删除后无法恢复，确定删除这份草稿吗？", "删除草稿"))
  )
    return;
  actingId.value = row.id;
  try {
    await applicationsApi.deleteDraft(row.id, row.rowVersion);
    await showActionFeedback("草稿已删除。");
    await load();
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
    await load();
  } finally {
    actingId.value = undefined;
  }
}

async function withdraw(row: ApplicationSummary) {
  if (
    !(await confirmAction(
      "撤回后当前待办会失效，原审批记录仍会保留。确定撤回吗？",
      "撤回申请",
    ))
  )
    return;
  actingId.value = row.id;
  try {
    await applicationsApi.withdraw(row.id, row.rowVersion);
    await showActionFeedback("申请已撤回。");
    await load();
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
    await load();
  } finally {
    actingId.value = undefined;
  }
}

async function copy(row: ApplicationSummary) {
  if (
    !(await confirmAction(
      "将按当前申请内容创建一份新的独立草稿，是否继续？",
      "复制申请",
      "info",
    ))
  )
    return;
  actingId.value = row.id;
  try {
    const draft = await applicationsApi.copyToDraft(row.id);
    await showActionFeedback("已复制为独立草稿。确认后进入草稿编辑页。");
    await router.push({ name: "new-application", query: { edit: draft.id } });
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
  } finally {
    actingId.value = undefined;
  }
}

onMounted(() => void load());
</script>

<template>
  <section>
    <div class="page-heading">
      <div><h1>我的申请</h1></div>
      <router-link to="/applications/new"
        ><el-button type="primary">新建申请</el-button></router-link
      >
    </div>
    <section
      class="application-launcher"
      aria-labelledby="quick-application-heading"
    >
      <div class="launcher-heading">
        <div>
          <h2 id="quick-application-heading">常用申请</h2>
          <p>选择类型后直接填写，保存草稿后可以继续编辑。</p>
        </div>
      </div>
      <div class="launcher-grid">
        <button
          v-for="item in applicationLaunchers"
          :key="item.kind"
          type="button"
          :class="['launcher-item', `tone-${item.tone}`]"
          @click="startApplication(item.kind)"
        >
          <span class="launcher-icon" aria-hidden="true"
            ><Icon :icon="item.icon"
          /></span>
          <span
            ><strong>{{ item.title }}</strong
            ><small>{{ item.note }}</small></span
          >
        </button>
      </div>
    </section>
    <div class="records-heading">
      <h2>申请记录</h2>
      <span>共 {{ total }} 条</span>
    </div>
    <div class="filters">
      <el-select
        v-model="filters.status"
        aria-label="按申请状态筛选"
        clearable
        placeholder="全部状态…"
        style="width: 140px"
        @change="search"
      >
        <el-option
          v-for="(label, value) in statusText"
          :key="value"
          :label="label"
          :value="value"
        />
      </el-select>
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
        v-model="filters.keyword"
        aria-label="按申请编号或标题搜索"
        clearable
        placeholder="申请编号或标题…"
        style="width: 210px"
        @keyup.enter="search"
      />
      <el-date-picker
        v-model="filters.submittedFrom"
        aria-label="提交开始日期"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="提交开始日期"
      />
      <el-date-picker
        v-model="filters.submittedTo"
        aria-label="提交结束日期"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="提交结束日期"
      />
      <el-button type="primary" @click="search">查询</el-button
      ><el-button @click="reset">重置</el-button>
    </div>
    <p class="filter-note">草稿不计入提交日期筛选。</p>
    <el-alert
      v-if="error"
      :title="error"
      type="error"
      show-icon
      :closable="false"
    />
    <el-skeleton v-else-if="loading" :rows="5" animated />
    <el-empty v-else-if="!items.length" description="暂无符合条件的申请" />
    <el-table v-else :data="items">
      <el-table-column prop="applicationNo" label="申请编号" min-width="170" />
      <el-table-column prop="title" label="标题" min-width="180" />
      <el-table-column label="类型" width="100"
        ><template #default="s">{{
          typeText[s.row.applicationType] || s.row.applicationType
        }}</template></el-table-column
      >
      <el-table-column label="状态" width="100"
        ><template #default="s"
          ><el-tag>{{
            statusText[s.row.status] || s.row.status
          }}</el-tag></template
        ></el-table-column
      >
      <el-table-column
        prop="currentNodeName"
        label="当前审批节点"
        min-width="140"
      />
      <el-table-column label="提交时间" min-width="170"
        ><template #default="s">{{
          formatTime(s.row.submittedAt)
        }}</template></el-table-column
      >
      <el-table-column label="金额" width="120"
        ><template #default="s">{{
          money(s.row.totalAmountMinor)
        }}</template></el-table-column
      >
      <el-table-column label="操作" min-width="250" fixed="right">
        <template #default="s">
          <router-link
            class="table-action-link"
            :to="{ name: 'application-detail', params: { id: s.row.id } }"
            >详情</router-link
          >
          <el-button
            v-if="s.row.status === 'DRAFT'"
            link
            type="primary"
            @click="
              router.push({
                name: 'new-application',
                query: { edit: s.row.id },
              })
            "
            >编辑</el-button
          >
          <el-button
            v-if="s.row.status === 'DRAFT'"
            link
            type="danger"
            :loading="actingId === s.row.id"
            @click="removeDraft(applicationRow(s.row))"
            >删除</el-button
          >
          <el-button
            v-if="s.row.status === 'IN_APPROVAL'"
            link
            type="warning"
            :loading="actingId === s.row.id"
            @click="withdraw(applicationRow(s.row))"
            >撤回</el-button
          >
          <el-button
            v-if="['APPROVED', 'REJECTED', 'WITHDRAWN'].includes(s.row.status)"
            link
            type="primary"
            :loading="actingId === s.row.id"
            @click="copy(applicationRow(s.row))"
            >复制为草稿</el-button
          >
        </template>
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
</template>

<style scoped>
.application-launcher {
  margin-bottom: 28px;
  padding: 4px 0 22px;
  border-bottom: 1px solid var(--app-line);
}
.launcher-heading {
  display: flex;
  align-items: end;
  justify-content: space-between;
  margin-bottom: 16px;
}
.launcher-heading h2,
.records-heading h2 {
  margin: 0;
  font-size: 19px;
}
.launcher-heading p {
  margin: 5px 0 0;
  color: var(--app-muted);
  font-size: 13px;
}
.launcher-grid {
  display: grid;
  grid-template-columns: 1.08fr 1fr 1fr 0.92fr;
  gap: 12px;
}
.launcher-item {
  min-width: 0;
  display: grid;
  grid-template-columns: 44px minmax(0, 1fr);
  align-items: center;
  gap: 12px;
  padding: 14px 15px;
  border: 1px solid var(--app-line);
  border-radius: 6px;
  background: #fff;
  color: var(--app-ink);
  text-align: left;
  transition:
    border-color 160ms cubic-bezier(0.2, 0.8, 0.2, 1),
    transform 160ms cubic-bezier(0.2, 0.8, 0.2, 1),
    background-color 160ms cubic-bezier(0.2, 0.8, 0.2, 1);
}
.launcher-item:hover {
  border-color: #91aaa6;
  background: #fbfdfc;
  transform: translateY(-1px);
}
.launcher-icon {
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  border-radius: 6px;
  background: #e5f1ef;
  color: var(--app-primary);
}
.launcher-icon svg {
  width: 22px;
  height: 22px;
}
.tone-blue .launcher-icon {
  background: #e7eff4;
  color: #47738a;
}
.tone-gold .launcher-icon {
  background: #f5ecdc;
  color: #9b6827;
}
.tone-slate .launcher-icon {
  background: #ecefed;
  color: #5c6b6c;
}
.launcher-item > span:last-child {
  min-width: 0;
  display: grid;
  gap: 4px;
}
.launcher-item strong {
  font-size: 14px;
}
.launcher-item small {
  overflow: hidden;
  color: var(--app-muted);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.records-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 0 0 12px;
}
.records-heading span {
  color: var(--app-muted);
  font-size: 12px;
}
.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 8px;
}
.filter-note {
  margin: 0 0 16px;
  color: #64748b;
  font-size: 13px;
}
.pager {
  margin-top: 18px;
  justify-content: flex-end;
}
@media (max-width: 1000px) {
  .launcher-grid {
    grid-template-columns: 1fr 1fr;
  }
}
@media (max-width: 580px) {
  .application-launcher {
    padding: 18px 16px;
  }
  .launcher-grid {
    grid-template-columns: 1fr;
  }
  .launcher-item small {
    white-space: normal;
  }
}
</style>
