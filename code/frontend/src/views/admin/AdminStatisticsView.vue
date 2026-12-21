<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import {
  ElAlert,
  ElButton,
  ElCard,
  ElDatePicker,
  ElEmpty,
  ElPopover,
  ElTable,
  ElTableColumn,
} from "element-plus";
import { readableHttpError } from "@/api/http";
import {
  getAdminStatistics,
  type DimensionCount,
  type StatisticsResponse,
} from "@/api/statistics";

const data = ref<StatisticsResponse | null>(null);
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
  DRAFT: "草稿",
  IN_APPROVAL: "审批中",
  APPROVED: "已通过",
  REJECTED: "已驳回",
  WITHDRAWN: "已撤回",
};

const overviewCards = computed(() =>
  data.value
    ? [
        ["申请总数", data.value.applications.total],
        ["草稿", data.value.applications.draft],
        ["审批中", data.value.applications.inApproval],
        ["已通过", data.value.applications.approved],
        ["已驳回", data.value.applications.rejected],
        ["已撤回", data.value.applications.withdrawn],
      ]
    : [],
);

const trendMax = computed(() =>
  Math.max(1, ...(data.value?.monthlyTrend.map((item) => item.total) ?? [0])),
);
const trendPoints = computed(() => {
  const rows = data.value?.monthlyTrend ?? [];
  if (rows.length === 0) return "";
  return rows
    .map((item, index) => {
      const x =
        rows.length === 1 ? 350 : 30 + (index * 640) / (rows.length - 1);
      const y = 185 - (item.total / trendMax.value) * 150;
      return `${x},${y}`;
    })
    .join(" ");
});

function width(value: number, rows: DimensionCount[]): string {
  const max = Math.max(1, ...rows.map((item) => item.count));
  return `${(value / max) * 100}%`;
}

function departmentWidth(value: number): string {
  const max = Math.max(
    1,
    ...(data.value?.departments.map((item) => item.total) ?? [0]),
  );
  return `${(value / max) * 100}%`;
}

function formatMinor(value: string): string {
  const minor = BigInt(value);
  return `${minor / 100n}.${(minor % 100n).toString().padStart(2, "0")}`;
}

async function load(): Promise<void> {
  if ((from.value && !to.value) || (!from.value && to.value)) {
    error.value = "开始日期和结束日期必须同时填写";
    return;
  }
  loading.value = true;
  error.value = "";
  try {
    data.value = await getAdminStatistics(
      from.value || undefined,
      to.value || undefined,
    );
  } catch (cause) {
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
  <section class="statistics-page" v-loading="loading">
    <header class="page-heading">
      <div>
        <h1>统计分析</h1>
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
        <span>{{
          data.scope.from
            ? `${data.scope.from} 至 ${data.scope.to}的已提交申请`
            : "全部申请，趋势展示最近 12 个自然月"
        }}</span>
        <el-popover placement="bottom-end" :width="320" trigger="click">
          <template #reference
            ><el-button link type="primary" aria-label="查看统计口径"
              >统计口径</el-button
            ></template
          >
          <div class="scope-details">
            <strong>统计口径</strong>
            <p>正式申请按提交日期统计；草稿计入申请概览，但不计入提交趋势。</p>
            <p>
              部门数据按申请提交时所属部门统计；部门更名后统一显示最新名称。
            </p>
            <p>审批任务与申请分别计数，“已人工处理”只包含通过和驳回。</p>
          </div>
        </el-popover>
      </div>

      <div class="metric-strip" aria-label="申请概览">
        <div v-for="card in overviewCards" :key="card[0]" class="metric-item">
          <span>{{ card[0] }}</span
          ><strong>{{ card[1] }}</strong>
        </div>
      </div>

      <div class="chart-grid">
        <el-card shadow="never">
          <template #header><strong>业务类型分布</strong></template>
          <el-empty
            v-if="data.applications.total === 0"
            description="暂无申请数据"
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
            description="暂无申请数据"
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

      <el-card shadow="never" class="task-card">
        <template #header><strong>审批任务统计</strong></template>
        <div class="task-metrics">
          <span
            >任务总数 <b>{{ data.approvalTasks.total }}</b></span
          >
          <span
            >待处理 <b>{{ data.approvalTasks.pending }}</b></span
          >
          <span
            >已人工处理 <b>{{ data.approvalTasks.handled }}</b></span
          >
          <span
            >通过 <b>{{ data.approvalTasks.approved }}</b></span
          >
          <span
            >驳回 <b>{{ data.approvalTasks.rejected }}</b></span
          >
          <span
            >取消 <b>{{ data.approvalTasks.cancelled }}</b></span
          >
        </div>
      </el-card>

      <el-card shadow="never">
        <template #header><strong>部门业务量</strong></template>
        <el-table :data="data.departments" empty-text="暂无部门数据">
          <el-table-column prop="departmentName" label="部门" min-width="120" />
          <el-table-column label="申请量" min-width="210">
            <template #default="scope">
              <div class="department-volume">
                <div class="bar-track">
                  <i :style="{ width: departmentWidth(scope.row.total) }" />
                </div>
                <b>{{ scope.row.total }}</b>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="inApproval" label="审批中" width="90" />
          <el-table-column prop="approved" label="已通过" width="90" />
          <el-table-column prop="rejected" label="已驳回" width="90" />
          <el-table-column prop="withdrawn" label="已撤回" width="90" />
          <el-table-column
            label="已通过金额（元）"
            min-width="150"
            align="right"
          >
            <template #default="scope">{{
              formatMinor(scope.row.approvedAmountMinor)
            }}</template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card shadow="never">
        <template #header><strong>按月提交趋势</strong></template>
        <el-empty
          v-if="data.monthlyTrend.every((item) => item.total === 0)"
          description="所选月份暂无已提交申请"
        />
        <div v-else class="trend-chart">
          <svg
            viewBox="0 0 700 220"
            role="img"
            aria-label="按月提交申请数量趋势"
          >
            <line x1="30" y1="185" x2="670" y2="185" class="axis" />
            <polyline :points="trendPoints" class="trend-line" />
            <g v-for="(item, index) in data.monthlyTrend" :key="item.month">
              <circle
                :cx="
                  data.monthlyTrend.length === 1
                    ? 350
                    : 30 + (index * 640) / (data.monthlyTrend.length - 1)
                "
                :cy="185 - (item.total / trendMax) * 150"
                r="4"
                class="trend-dot"
              />
              <text
                :x="
                  data.monthlyTrend.length === 1
                    ? 350
                    : 30 + (index * 640) / (data.monthlyTrend.length - 1)
                "
                y="207"
                text-anchor="middle"
              >
                {{ item.month.slice(5) }}
              </text>
            </g>
          </svg>
          <div class="trend-legend">
            {{ data.scope.trendFrom }} 至 {{ data.scope.trendTo }}，不包含草稿
          </div>
        </div>
      </el-card>
    </template>
  </section>
</template>

<style scoped>
.statistics-page {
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
  margin: 0 0 6px;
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
  gap: 18px;
  padding: 10px 2px;
  color: var(--app-muted);
  font-size: 13px;
  border-bottom: 1px solid var(--app-line);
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
  padding: 2px 18px;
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
  color: var(--app-ink);
  font-size: 27px;
  font-variant-numeric: tabular-nums;
}
.chart-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}
.bar-list {
  display: grid;
  gap: 15px;
}
.bar-row {
  display: grid;
  grid-template-columns: 78px 1fr 48px;
  align-items: center;
  gap: 12px;
}
.bar-row b {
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
.status-bars .bar-track i {
  background: linear-gradient(90deg, #8a5c24, #d1a45e);
}
.task-metrics {
  display: flex;
  gap: 28px;
  flex-wrap: wrap;
}
.task-metrics span {
  color: var(--app-muted);
}
.task-metrics b {
  margin-left: 5px;
  color: var(--app-ink);
  font-size: 19px;
  font-variant-numeric: tabular-nums;
}
.department-volume {
  display: grid;
  grid-template-columns: 1fr 36px;
  align-items: center;
  gap: 10px;
}
.department-volume b {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
.trend-chart svg {
  width: 100%;
  height: 250px;
}
.axis {
  stroke: #cbd5e1;
  stroke-width: 1;
}
.trend-line {
  fill: none;
  stroke: var(--app-primary);
  stroke-width: 3;
  stroke-linejoin: round;
}
.trend-dot {
  fill: #fff;
  stroke: var(--app-primary);
  stroke-width: 3;
}
.trend-chart text {
  font-size: 12px;
  fill: #64748b;
}
.trend-legend {
  text-align: center;
  color: var(--app-muted);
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
  .scope-row {
    align-items: flex-start;
  }
}
.statistics-page .bar-track {
  height: 10px;
  background: #e3e9e7;
  border-radius: 2px;
}
.statistics-page .bar-track i {
  background: linear-gradient(90deg, var(--app-primary-strong), #5d9691);
  border-radius: 2px;
}
.statistics-page .status-bars .bar-track i {
  background: linear-gradient(90deg, #8a5c24, #d1a45e);
}
</style>
