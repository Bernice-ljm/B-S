<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { ElAlert, ElButton, ElCard, ElEmpty } from "element-plus";
import { readableHttpError } from "@/api/http";
import {
  getPersonalStatistics,
  type DimensionCount,
  type PersonalStatisticsResponse,
} from "@/api/statistics";

const data = ref<PersonalStatisticsResponse | null>(null);
const loading = ref(false);
const error = ref("");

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

const applicationCards = computed(() =>
  data.value
    ? [
        ["申请总数", data.value.applications.total],
        ["草稿", data.value.applications.draft],
        ["已提交", data.value.applications.submitted],
        ["审批中", data.value.applications.inApproval],
        ["已完成", data.value.applications.completed],
        ["已驳回", data.value.applications.rejected],
      ]
    : [],
);

function width(value: number, rows: DimensionCount[]): string {
  const max = Math.max(1, ...rows.map((item) => item.count));
  return `${(value / max) * 100}%`;
}

async function load(): Promise<void> {
  loading.value = true;
  error.value = "";
  try {
    data.value = await getPersonalStatistics();
  } catch (cause) {
    error.value = readableHttpError(cause);
  } finally {
    loading.value = false;
  }
}

onMounted(() => void load());
</script>

<template>
  <section class="personal-statistics" v-loading="loading">
    <header class="page-heading">
      <div>
        <h1>个人统计</h1>
      </div>
      <el-button @click="load">刷新</el-button>
    </header>

    <el-alert
      v-if="error"
      type="error"
      :title="error"
      show-icon
      :closable="false"
    />

    <template v-if="data">
      <div class="metric-strip" aria-label="个人申请概览">
        <div
          v-for="card in applicationCards"
          :key="card[0]"
          class="metric-item"
        >
          <span>{{ card[0] }}</span
          ><strong>{{ card[1] }}</strong>
        </div>
      </div>

      <div class="summary-grid">
        <el-card shadow="never">
          <template #header><strong>我的待办</strong></template>
          <div class="large-number">{{ data.pendingTasks.total }}</div>
        </el-card>
        <el-card shadow="never">
          <template #header><strong>我的已办</strong></template>
          <div class="handled-row">
            <span
              ><b>{{ data.handledTasks.total }}</b> 已处理</span
            >
            <span
              ><b>{{ data.handledTasks.approved }}</b> 通过</span
            >
            <span
              ><b>{{ data.handledTasks.rejected }}</b> 驳回</span
            >
          </div>
        </el-card>
      </div>

      <div class="chart-grid">
        <el-card shadow="never">
          <template #header><strong>我的申请类型</strong></template>
          <el-empty
            v-if="data.applications.total === 0"
            description="暂无申请"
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
          <template #header><strong>我的申请状态</strong></template>
          <el-empty
            v-if="data.applications.total === 0"
            description="暂无申请"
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

      <div class="chart-grid">
        <el-card shadow="never">
          <template #header><strong>待办业务类型</strong></template>
          <el-empty
            v-if="data.pendingTasks.total === 0"
            description="暂无待办"
          />
          <div v-else class="bar-list">
            <div
              v-for="item in data.pendingTasks.applicationTypes"
              :key="item.key"
              class="bar-row"
            >
              <span>{{ typeLabels[item.key] ?? item.key }}</span>
              <div class="bar-track">
                <i
                  :style="{
                    width: width(
                      item.count,
                      data.pendingTasks.applicationTypes,
                    ),
                  }"
                />
              </div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
        <el-card shadow="never">
          <template #header><strong>待办审批节点</strong></template>
          <el-empty
            v-if="data.pendingTasks.nodes.length === 0"
            description="暂无待办节点"
          />
          <div v-else class="bar-list status-bars">
            <div
              v-for="item in data.pendingTasks.nodes"
              :key="item.key"
              class="bar-row"
            >
              <span>{{ item.key }}</span>
              <div class="bar-track">
                <i
                  :style="{ width: width(item.count, data.pendingTasks.nodes) }"
                />
              </div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
      </div>
    </template>
  </section>
</template>

<style scoped>
.personal-statistics {
  display: grid;
  gap: 16px;
}
.page-heading {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 20px;
}
.page-heading h1 {
  margin: 0 0 6px;
}
.page-heading p,
.summary-grid p {
  margin: 0;
  color: var(--app-muted);
}
.metric-strip {
  display: grid;
  grid-template-columns: repeat(6, minmax(100px, 1fr));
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
.metric-item strong,
.large-number {
  font-size: 27px;
  color: var(--app-ink);
  font-variant-numeric: tabular-nums;
}
.summary-grid,
.chart-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}
.handled-row {
  display: flex;
  gap: 28px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.handled-row span {
  color: var(--app-muted);
}
.handled-row b {
  color: var(--app-ink);
  font-size: 24px;
  margin-right: 4px;
  font-variant-numeric: tabular-nums;
}
.bar-list {
  display: grid;
  gap: 15px;
}
.bar-row {
  display: grid;
  grid-template-columns: 90px 1fr 48px;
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
@media (max-width: 1050px) {
  .metric-strip {
    grid-template-columns: repeat(3, 1fr);
    row-gap: 18px;
  }
  .metric-item:nth-child(3) {
    border-right: 0;
  }
  .summary-grid,
  .chart-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 620px) {
  .metric-strip {
    grid-template-columns: repeat(2, 1fr);
  }
  .metric-item:nth-child(3) {
    border-right: 1px solid var(--app-line);
  }
  .metric-item:nth-child(even) {
    border-right: 0;
  }
  .page-heading {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
