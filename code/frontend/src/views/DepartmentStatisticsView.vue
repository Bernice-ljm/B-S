<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElAlert, ElButton, ElCard, ElDatePicker, ElEmpty } from 'element-plus'
import { readableHttpError } from '@/api/http'
import {
  getDepartmentStatistics,
  type DepartmentStatisticsResponse,
  type DimensionCount,
} from '@/api/statistics'

const data = ref<DepartmentStatisticsResponse | null>(null)
const loading = ref(false)
const error = ref('')
const from = ref('')
const to = ref('')

const typeLabels: Record<string, string> = {
  PROCUREMENT: '采购', TRAVEL: '差旅', REIMBURSEMENT: '报销', CUSTOM: '自定义',
}
const statusLabels: Record<string, string> = {
  IN_APPROVAL: '审批中', APPROVED: '已通过', REJECTED: '已驳回', WITHDRAWN: '已撤回',
}

const overviewCards = computed(() => data.value ? [
  ['正式申请总数', data.value.applications.total],
  ['审批中', data.value.applications.inApproval],
  ['已通过', data.value.applications.approved],
  ['已驳回', data.value.applications.rejected],
  ['已撤回', data.value.applications.withdrawn],
] : [])

function width(value: number, rows: DimensionCount[]): string {
  const max = Math.max(1, ...rows.map(item => item.count))
  return `${value / max * 100}%`
}

function trendWidth(value: number): string {
  const max = Math.max(1, ...(data.value?.monthlyTrend.map(item => item.total) ?? [0]))
  return `${value / max * 100}%`
}

function formatMinor(value: string): string {
  const minor = BigInt(value)
  const sign = minor < 0n ? '-' : ''
  const absolute = minor < 0n ? -minor : minor
  return `${sign}${absolute / 100n}.${(absolute % 100n).toString().padStart(2, '0')}`
}

async function load(): Promise<void> {
  if ((from.value && !to.value) || (!from.value && to.value)) {
    error.value = '开始日期和结束日期必须同时填写'
    return
  }
  loading.value = true
  error.value = ''
  try {
    data.value = await getDepartmentStatistics(from.value || undefined, to.value || undefined)
  } catch (cause) {
    data.value = null
    error.value = readableHttpError(cause)
  } finally {
    loading.value = false
  }
}

async function reset(): Promise<void> {
  from.value = ''
  to.value = ''
  await load()
}

onMounted(() => void load())
</script>

<template>
  <section class="department-statistics" v-loading="loading">
    <header class="page-heading">
      <div>
        <p class="eyebrow">部门负责人授权统计</p>
        <h1>{{ data?.scope.departmentName ?? '当前所属部门' }}</h1>
        <p>只统计申请创建时归属于当前部门且已经正式提交的申请，不包含下级部门。</p>
      </div>
      <div class="filters">
        <el-date-picker v-model="from" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" />
        <span>至</span>
        <el-date-picker v-model="to" type="date" value-format="YYYY-MM-DD" placeholder="结束日期" />
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="reset">全部</el-button>
      </div>
    </header>

    <el-alert v-if="error" type="error" :title="error" show-icon :closable="false" />

    <template v-if="data">
      <el-alert type="info" :closable="false">
        <template #title>
          时间字段：submitted_at；部门依据：applications.department_id；草稿和下级部门均不包含。
        </template>
      </el-alert>

      <div class="metric-grid">
        <el-card v-for="card in overviewCards" :key="card[0]" shadow="never" class="metric-card">
          <span>{{ card[0] }}</span><strong>{{ card[1] }}</strong>
        </el-card>
        <el-card shadow="never" class="metric-card amount-card">
          <span>已通过申请记录金额（元）</span><strong>{{ formatMinor(data.approvedAmountMinor) }}</strong>
        </el-card>
      </div>

      <div class="chart-grid">
        <el-card shadow="never">
          <template #header><strong>业务类型分布</strong></template>
          <el-empty v-if="data.applications.total === 0" description="当前范围暂无正式申请" />
          <div v-else class="bar-list">
            <div v-for="item in data.applicationTypes" :key="item.key" class="bar-row">
              <span>{{ typeLabels[item.key] ?? item.key }}</span>
              <div class="bar-track"><i :style="{ width: width(item.count, data.applicationTypes) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>

        <el-card shadow="never">
          <template #header><strong>申请状态分布</strong></template>
          <el-empty v-if="data.applications.total === 0" description="当前范围暂无正式申请" />
          <div v-else class="bar-list status-bars">
            <div v-for="item in data.applicationStatuses" :key="item.key" class="bar-row">
              <span>{{ statusLabels[item.key] ?? item.key }}</span>
              <div class="bar-track"><i :style="{ width: width(item.count, data.applicationStatuses) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
      </div>

      <el-card shadow="never">
        <template #header><strong>按月提交趋势</strong></template>
        <el-empty v-if="data.monthlyTrend.every(item => item.total === 0)" description="当前时间范围暂无正式申请" />
        <div v-else class="trend-list">
          <div v-for="item in data.monthlyTrend" :key="item.month" class="trend-row">
            <span>{{ item.month }}</span>
            <div class="bar-track"><i :style="{ width: trendWidth(item.total) }" /></div>
            <b>{{ item.total }}</b>
          </div>
        </div>
        <p class="caption">{{ data.scope.trendFrom }} 至 {{ data.scope.trendTo }}，按正式提交月份统计。</p>
      </el-card>
    </template>
  </section>
</template>

<style scoped>
.department-statistics{display:grid;gap:18px}.page-heading{display:flex;justify-content:space-between;align-items:flex-end;gap:24px}.page-heading h1{margin:2px 0 6px;font-size:26px}.page-heading p,.caption{margin:0;color:#64748b}.eyebrow{font-size:12px;letter-spacing:.08em;text-transform:uppercase;color:#2563eb!important}.filters{display:flex;align-items:center;gap:8px;flex-wrap:wrap}.metric-grid{display:grid;grid-template-columns:repeat(6,minmax(120px,1fr));gap:12px}.metric-card :deep(.el-card__body){display:flex;flex-direction:column;gap:8px}.metric-card span{color:#64748b}.metric-card strong{font-size:28px;color:#172033}.amount-card strong{font-size:22px;overflow-wrap:anywhere}.chart-grid{display:grid;grid-template-columns:1fr 1fr;gap:18px}.bar-list,.trend-list{display:grid;gap:15px}.bar-row,.trend-row{display:grid;grid-template-columns:90px 1fr 48px;align-items:center;gap:12px}.bar-row b,.trend-row b{text-align:right}.bar-track{height:12px;background:#edf1f7;border-radius:999px;overflow:hidden}.bar-track i{display:block;height:100%;min-width:2px;background:linear-gradient(90deg,#3b82f6,#60a5fa);border-radius:999px}.status-bars .bar-track i,.trend-list .bar-track i{background:linear-gradient(90deg,#14b8a6,#5eead4)}.caption{margin-top:14px;font-size:13px}@media(max-width:1100px){.metric-grid{grid-template-columns:repeat(3,1fr)}.chart-grid{grid-template-columns:1fr}.page-heading{align-items:flex-start;flex-direction:column}}@media(max-width:680px){.metric-grid{grid-template-columns:repeat(2,1fr)}.filters{align-items:flex-start;flex-direction:column}.filters :deep(.el-date-editor){width:100%}}
</style>
