<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  ElAlert, ElButton, ElCard, ElDatePicker, ElEmpty, ElTable, ElTableColumn,
} from 'element-plus'
import { readableHttpError } from '@/api/http'
import {
  getAdminStatistics,
  type DimensionCount,
  type StatisticsResponse,
} from '@/api/statistics'

const data = ref<StatisticsResponse | null>(null)
const loading = ref(false)
const error = ref('')
const from = ref('')
const to = ref('')

const typeLabels: Record<string, string> = {
  PROCUREMENT: '采购', TRAVEL: '差旅', REIMBURSEMENT: '报销', CUSTOM: '自定义',
}
const statusLabels: Record<string, string> = {
  DRAFT: '草稿', IN_APPROVAL: '审批中', APPROVED: '已通过', REJECTED: '已驳回', WITHDRAWN: '已撤回',
}

const overviewCards = computed(() => data.value ? [
  ['申请总数', data.value.applications.total],
  ['草稿', data.value.applications.draft],
  ['审批中', data.value.applications.inApproval],
  ['已通过', data.value.applications.approved],
  ['已驳回', data.value.applications.rejected],
  ['已撤回', data.value.applications.withdrawn],
] : [])

const trendMax = computed(() => Math.max(1, ...(data.value?.monthlyTrend.map(item => item.total) ?? [0])))
const trendPoints = computed(() => {
  const rows = data.value?.monthlyTrend ?? []
  if (rows.length === 0) return ''
  return rows.map((item, index) => {
    const x = rows.length === 1 ? 350 : 30 + index * 640 / (rows.length - 1)
    const y = 185 - item.total / trendMax.value * 150
    return `${x},${y}`
  }).join(' ')
})

function width(value: number, rows: DimensionCount[]): string {
  const max = Math.max(1, ...rows.map(item => item.count))
  return `${value / max * 100}%`
}

function departmentWidth(value: number): string {
  const max = Math.max(1, ...(data.value?.departments.map(item => item.total) ?? [0]))
  return `${value / max * 100}%`
}

function formatMinor(value: string): string {
  const minor = BigInt(value)
  return `${minor / 100n}.${(minor % 100n).toString().padStart(2, '0')}`
}

async function load(): Promise<void> {
  if ((from.value && !to.value) || (!from.value && to.value)) {
    error.value = '开始日期和结束日期必须同时填写'
    return
  }
  loading.value = true
  error.value = ''
  try {
    data.value = await getAdminStatistics(from.value || undefined, to.value || undefined)
  } catch (cause) {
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
  <section class="statistics-page" v-loading="loading">
    <header class="page-heading">
      <div>
        <h1>统计分析</h1>
        <p>全局申请、审批任务与部门业务量。正式申请时间统一按提交时间统计。</p>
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
      <el-alert class="scope-note" type="info" :closable="false">
        <template #title>
          {{ data.scope.from ? `${data.scope.from} 至 ${data.scope.to}，按 submitted_at` : '全量申请；趋势展示最近 12 个自然月' }}；
          部门按申请记录的 department_id，部门名称为当前名称。
        </template>
      </el-alert>

      <div class="metric-grid">
        <el-card v-for="card in overviewCards" :key="card[0]" shadow="never" class="metric-card">
          <span>{{ card[0] }}</span><strong>{{ card[1] }}</strong>
        </el-card>
      </div>

      <div class="chart-grid">
        <el-card shadow="never">
          <template #header><strong>业务类型分布</strong></template>
          <el-empty v-if="data.applications.total === 0" description="暂无申请数据" />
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
          <el-empty v-if="data.applications.total === 0" description="暂无申请数据" />
          <div v-else class="bar-list status-bars">
            <div v-for="item in data.applicationStatuses" :key="item.key" class="bar-row">
              <span>{{ statusLabels[item.key] ?? item.key }}</span>
              <div class="bar-track"><i :style="{ width: width(item.count, data.applicationStatuses) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
      </div>

      <el-card shadow="never" class="task-card">
        <template #header><strong>审批任务统计</strong></template>
        <div class="task-metrics">
          <span>任务总数 <b>{{ data.approvalTasks.total }}</b></span>
          <span>待处理 <b>{{ data.approvalTasks.pending }}</b></span>
          <span>已人工处理 <b>{{ data.approvalTasks.handled }}</b></span>
          <span>通过 <b>{{ data.approvalTasks.approved }}</b></span>
          <span>驳回 <b>{{ data.approvalTasks.rejected }}</b></span>
          <span>取消 <b>{{ data.approvalTasks.cancelled }}</b></span>
        </div>
        <p class="caption">任务数与申请数是两个独立口径；“已人工处理”仅包含通过和驳回。</p>
      </el-card>

      <el-card shadow="never">
        <template #header><strong>部门业务量</strong></template>
        <el-table :data="data.departments" empty-text="暂无部门数据">
          <el-table-column prop="departmentName" label="部门" min-width="120" />
          <el-table-column label="申请量" min-width="210">
            <template #default="scope">
              <div class="department-volume"><div class="bar-track"><i :style="{ width: departmentWidth(scope.row.total) }" /></div><b>{{ scope.row.total }}</b></div>
            </template>
          </el-table-column>
          <el-table-column prop="inApproval" label="审批中" width="90" />
          <el-table-column prop="approved" label="已通过" width="90" />
          <el-table-column prop="rejected" label="已驳回" width="90" />
          <el-table-column prop="withdrawn" label="已撤回" width="90" />
          <el-table-column label="已通过金额（元）" min-width="150" align="right">
            <template #default="scope">{{ formatMinor(scope.row.approvedAmountMinor) }}</template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card shadow="never">
        <template #header><strong>按月提交趋势</strong></template>
        <el-empty v-if="data.monthlyTrend.every(item => item.total === 0)" description="所选月份暂无已提交申请" />
        <div v-else class="trend-chart">
          <svg viewBox="0 0 700 220" role="img" aria-label="按月提交申请数量趋势">
            <line x1="30" y1="185" x2="670" y2="185" class="axis" />
            <polyline :points="trendPoints" class="trend-line" />
            <g v-for="(item, index) in data.monthlyTrend" :key="item.month">
              <circle
                :cx="data.monthlyTrend.length === 1 ? 350 : 30 + index * 640 / (data.monthlyTrend.length - 1)"
                :cy="185 - item.total / trendMax * 150" r="4" class="trend-dot"
              />
              <text
                :x="data.monthlyTrend.length === 1 ? 350 : 30 + index * 640 / (data.monthlyTrend.length - 1)"
                y="207" text-anchor="middle"
              >{{ item.month.slice(5) }}</text>
            </g>
          </svg>
          <div class="trend-legend">{{ data.scope.trendFrom }} 至 {{ data.scope.trendTo }}，不包含草稿</div>
        </div>
      </el-card>
    </template>
  </section>
</template>

<style scoped>
.statistics-page{display:grid;gap:18px}.page-heading{display:flex;justify-content:space-between;align-items:flex-end;gap:24px}.page-heading h1{margin:0 0 6px;font-size:26px}.page-heading p,.caption{margin:0;color:#64748b}.filters{display:flex;align-items:center;gap:8px;flex-wrap:wrap}.scope-note{margin-bottom:2px}.metric-grid{display:grid;grid-template-columns:repeat(6,minmax(120px,1fr));gap:12px}.metric-card :deep(.el-card__body){display:flex;flex-direction:column;gap:8px}.metric-card span{color:#64748b}.metric-card strong{font-size:28px;color:#172033}.chart-grid{display:grid;grid-template-columns:1fr 1fr;gap:18px}.bar-list{display:grid;gap:15px}.bar-row{display:grid;grid-template-columns:78px 1fr 48px;align-items:center;gap:12px}.bar-row b{text-align:right}.bar-track{height:12px;background:#edf1f7;border-radius:999px;overflow:hidden}.bar-track i{display:block;height:100%;min-width:2px;background:linear-gradient(90deg,#3b82f6,#60a5fa);border-radius:999px}.status-bars .bar-track i{background:linear-gradient(90deg,#14b8a6,#5eead4)}.task-metrics{display:flex;gap:28px;flex-wrap:wrap}.task-metrics span{color:#64748b}.task-metrics b{margin-left:5px;color:#172033;font-size:19px}.task-card .caption{margin-top:14px;font-size:13px}.department-volume{display:grid;grid-template-columns:1fr 36px;align-items:center;gap:10px}.department-volume b{text-align:right}.trend-chart svg{width:100%;height:250px}.axis{stroke:#cbd5e1;stroke-width:1}.trend-line{fill:none;stroke:#2563eb;stroke-width:3;stroke-linejoin:round}.trend-dot{fill:#fff;stroke:#2563eb;stroke-width:3}.trend-chart text{font-size:12px;fill:#64748b}.trend-legend{text-align:center;color:#64748b;font-size:13px}@media(max-width:1100px){.metric-grid{grid-template-columns:repeat(3,1fr)}.chart-grid{grid-template-columns:1fr}.page-heading{align-items:flex-start;flex-direction:column}}@media(max-width:680px){.metric-grid{grid-template-columns:repeat(2,1fr)}.filters{align-items:flex-start;flex-direction:column}.filters :deep(.el-date-editor){width:100%}}
</style>
