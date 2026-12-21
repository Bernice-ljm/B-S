<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import {
  ElAlert,
  ElButton,
  ElCard,
  ElDatePicker,
  ElEmpty,
  ElPopover,
} from "element-plus";
import { readableHttpError } from "@/api/http";
import {
  getDepartmentStatistics,
  type DepartmentStatisticsResponse,
  type DimensionCount,
} from "@/api/statistics";

const data = ref<DepartmentStatisticsResponse | null>(null);
const loading = ref(false);
const error = ref("");
const from = ref("");
const to = ref("");

const typeLabels: Record<string, string> = {
  PROCUREMENT: "采购",
  TRAVEL: "差旅",
  REIMBURSEMENT: "报销",
  CUSTOM: "自定义",
};
const statusLabels: Record<string, string> = {
  IN_APPROVAL: "审批中",
  APPROVED: "已通过",
  REJECTED: "已驳回",
  WITHDRAWN: "已撤回",
};

const overviewCards = computed(() =>
  data.value
    ? [
        ["正式申请总数", data.value.applications.total],
        ["审批中", data.value.applications.inApproval],
        ["已通过", data.value.applications.approved],
        ["已驳回", data.value.applications.rejected],
        ["已撤回", data.value.applications.withdrawn],
      ]
    : [],
);

function width(value: number, rows: DimensionCount[]): string {
  const max = Math.max(1, ...rows.map((item) => item.count));
  return `${(value / max) * 100}%`;
}

function trendWidth(value: number): string {
  const max = Math.max(
    1,
    ...(data.value?.monthlyTrend.map((item) => item.total) ?? [0]),
  );
  return `${(value / max) * 100}%`;
}

function formatMinor(value: string): string {
  const minor = BigInt(value);
  const sign = minor < 0n ? "-" : "";
  const absolute = minor < 0n ? -minor : minor;
  return `${sign}${absolute / 100n}.${(absolute % 100n).toString().padStart(2, "0")}`;
}

async function load(): Promise<void> {
  if ((from.value && !to.value) || (!from.value && to.value)) {
    error.value = "开始日期和结束日期必须同时填写";
    return;
  }
  loading.value = true;
  error.value = "";
  try {
    data.value = await getDepartmentStatistics(
      from.value || undefined,
      to.value || undefined,
    );
  } catch (cause) {
    data.value = null;
    error.value = readableHttpError(cause);
  } finally {
    loading.value = false;
  }
}

async function reset(): Promise<void> {
  from.value = "";
  to.value = "";
  await load();
}

onMounted(() => void load());
</script>

<template>
  <section class="department-statistics" v-loading="loading">
    <header class="page-heading">
      <div>
        <h1>{{ data?.scope.departmentName ?? "当前所属部门" }}</h1>
        <p>
          只统计申请创建时归属于当前部门且已经正式提交的申请，不包含下级部门。
        </p>
      </div>
      <div class="filters">
        <el-date-picker
          v-model="from"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="开始日期"
        />
        <span>至</span>
        <el-date-picker
          v-model="to"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="结束日期"
        />
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="reset">全部</el-button>
      </div>
    </header>

    <el-alert
      v-if="error"
      type="error"
      :title="error"
      show-icon
      :closable="false"
    />

    <template v-if="data">
      <div class="scope-row">
        <span>按申请提交日期统计当前部门的正式申请</span>
        <el-popover placement="bottom-end" :width="310" trigger="click">
          <template #reference
            ><el-button link type="primary" aria-label="查看统计口径"
              >统计口径</el-button
            ></template
          >
          <div class="scope-details">
            <strong>统计口径</strong>
            <p>
              部门数据按申请提交时所属部门统计；部门更名后统一显示最新名称。
            </p>
            <p>草稿和下级部门申请不计入当前结果。</p>
          </div>
        </el-popover>
      </div>

      <div class="metric-strip" aria-label="部门申请概览">
        <div v-for="card in overviewCards" :key="card[0]" class="metric-item">
          <span>{{ card[0] }}</span
          ><strong>{{ card[1] }}</strong>
        </div>
        <div class="metric-item amount-item">
          <span>已通过申请记录金额（元）</span
          ><strong>{{ formatMinor(data.approvedAmountMinor) }}</strong>
        </div>
      </div>

      <div class="chart-grid">
        <el-card shadow="never">
          <template #header><strong>业务类型分布</strong></template>
          <el-empty
            v-if="data.applications.total === 0"
            description="当前范围暂无正式申请"
          />
          <div v-else class="bar-list">
            <div
              v-for="item in data.applicationTypes"
              :key="item.key"
              class="bar-row"
            >
              <span>{{ typeLabels[item.key] ?? item.key }}</span>
              <div class="bar-track">
                <i
                  :style="{ width: width(item.count, data.applicationTypes) }"
                />
              </div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>

        <el-card shadow="never">
          <template #header><strong>申请状态分布</strong></template>
          <el-empty
            v-if="data.applications.total === 0"
            description="当前范围暂无正式申请"
          />
          <div v-else class="bar-list status-bars">
            <div
              v-for="item in data.applicationStatuses"
              :key="item.key"
              class="bar-row"
            >
              <span>{{ statusLabels[item.key] ?? item.key }}</span>
              <div class="bar-track">
                <i
                  :style="{
                    width: width(item.count, data.applicationStatuses),
                  }"
                />
              </div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
      </div>

      <el-card shadow="never">
        <template #header><strong>按月提交趋势</strong></template>
        <el-empty
          v-if="data.monthlyTrend.every((item) => item.total === 0)"
          description="当前时间范围暂无正式申请"
        />
        <div v-else class="trend-list">
          <div
            v-for="item in data.monthlyTrend"
            :key="item.month"
            class="trend-row"
          >
            <span>{{ item.month }}</span>
            <div class="bar-track">
              <i :style="{ width: trendWidth(item.total) }" />
            </div>
            <b>{{ item.total }}</b>
          </div>
        </div>
        <p class="caption">
          {{ data.scope.trendFrom }} 至
          {{ data.scope.trendTo }}，按正式提交月份统计。
        </p>
      </el-card>
    </template>
  </section>
</template>

<style scoped>
.department-statistics {
  display: grid;
  gap: 16px;
}
.page-heading {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 24px;
}
.page-heading h1 {
  margin: 2px 0 6px;
}
.page-heading p,
.caption {
  margin: 0;
  color: var(--app-muted);
}
.filters {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.scope-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 2px;
  border-bottom: 1px solid var(--app-line);
  color: var(--app-muted);
  font-size: 13px;
}
.scope-details {
  display: grid;
  gap: 8px;
  color: var(--app-ink-soft);
  line-height: 1.6;
}
.scope-details p {
  margin: 0;
}
.metric-strip {
  display: grid;
  grid-template-columns: repeat(6, minmax(110px, 1fr));
  padding: 16px 0;
  border-bottom: 1px solid var(--app-line);
}
.metric-item {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 2px 16px;
  border-right: 1px solid var(--app-line);
}
.metric-item:first-child {
  padding-left: 2px;
}
.metric-item:last-child {
  border-right: 0;
}
.metric-item span {
  color: var(--app-muted);
  font-size: 13px;
}
.metric-item strong {
  font-size: 27px;
  color: var(--app-ink);
  font-variant-numeric: tabular-nums;
}
.amount-item strong {
  font-size: 21px;
  overflow-wrap: anywhere;
}
.chart-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}
.bar-list,
.trend-list {
  display: grid;
  gap: 15px;
}
.bar-row,
.trend-row {
  display: grid;
  grid-template-columns: 90px 1fr 48px;
  align-items: center;
  gap: 12px;
}
.bar-row b,
.trend-row b {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
.bar-track {
  height: 10px;
  background: #e3e9e7;
  border-radius: 2px;
  overflow: hidden;
}
.bar-track i {
  display: block;
  height: 100%;
  min-width: 2px;
  background: linear-gradient(90deg, var(--app-primary-strong), #5d9691);
  border-radius: 2px;
}
.status-bars .bar-track i,
.trend-list .bar-track i {
  background: linear-gradient(90deg, #8a5c24, #d1a45e);
}
.caption {
  margin-top: 14px;
  font-size: 13px;
}
@media (max-width: 1100px) {
  .metric-strip {
    grid-template-columns: repeat(3, 1fr);
    row-gap: 18px;
  }
  .metric-item:nth-child(3) {
    border-right: 0;
  }
  .chart-grid {
    grid-template-columns: 1fr;
  }
  .page-heading {
    align-items: flex-start;
    flex-direction: column;
  }
}
@media (max-width: 680px) {
  .metric-strip {
    grid-template-columns: repeat(2, 1fr);
  }
  .metric-item:nth-child(3) {
    border-right: 1px solid var(--app-line);
  }
  .metric-item:nth-child(even) {
    border-right: 0;
  }
  .filters {
    align-items: flex-start;
    flex-direction: column;
  }
  .filters :deep(.el-date-editor) {
    width: 100%;
  }
}
.department-statistics .eyebrow {
  font-size: 13px;
  letter-spacing: 0;
  text-transform: none;
  color: var(--app-primary) !important;
}
.department-statistics .bar-track {
  height: 10px;
  background: #e3e9e7;
  border-radius: 2px;
}
.department-statistics .bar-track i {
  background: linear-gradient(90deg, var(--app-primary-strong), #5d9691);
  border-radius: 2px;
}
.department-statistics .status-bars .bar-track i,
.department-statistics .trend-list .bar-track i {
  background: linear-gradient(90deg, #8a5c24, #d1a45e);
}
</style>
