<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElAlert, ElButton, ElCard, ElEmpty } from 'element-plus'
import { readableHttpError } from '@/api/http'
import {
  getPersonalStatistics,
  type DimensionCount,
  type PersonalStatisticsResponse,
} from '@/api/statistics'

const data = ref<PersonalStatisticsResponse | null>(null)
const loading = ref(false)
const error = ref('')

const typeLabels: Record<string, string> = {
  PROCUREMENT: '采购', TRAVEL: '差旅', REIMBURSEMENT: '报销', CUSTOM: '自定义',
}
const statusLabels: Record<string, string> = {
  DRAFT: '草稿', IN_APPROVAL: '审批中', APPROVED: '已通过', REJECTED: '已驳回', WITHDRAWN: '已撤回',
}

const applicationCards = computed(() => data.value ? [
  ['申请总数', data.value.applications.total],
  ['草稿', data.value.applications.draft],
  ['已提交', data.value.applications.submitted],
  ['审批中', data.value.applications.inApproval],
  ['已完成', data.value.applications.completed],
  ['已驳回', data.value.applications.rejected],
] : [])

function width(value: number, rows: DimensionCount[]): string {
  const max = Math.max(1, ...rows.map(item => item.count))
  return `${value / max * 100}%`
}

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    data.value = await getPersonalStatistics()
  } catch (cause) {
    error.value = readableHttpError(cause)
  } finally {
    loading.value = false
  }
}

onMounted(() => void load())
</script>

<template>
  <section class="personal-statistics" v-loading="loading">
    <header class="page-heading">
      <div>
        <h1>个人统计</h1>
        <p>统计范围固定为当前登录用户，不接受用户或部门范围参数。</p>
      </div>
      <el-button @click="load">刷新</el-button>
    </header>

    <el-alert v-if="error" type="error" :title="error" show-icon :closable="false" />

    <template v-if="data">
      <div class="metric-grid">
        <el-card v-for="card in applicationCards" :key="card[0]" shadow="never" class="metric-card">
          <span>{{ card[0] }}</span><strong>{{ card[1] }}</strong>
        </el-card>
      </div>

      <div class="summary-grid">
        <el-card shadow="never">
          <template #header><strong>我的待办</strong></template>
          <div class="large-number">{{ data.pendingTasks.total }}</div>
          <p>仅统计当前节点中分配给我的有效 PENDING 任务。</p>
        </el-card>
        <el-card shadow="never">
          <template #header><strong>我的已办</strong></template>
          <div class="handled-row">
            <span><b>{{ data.handledTasks.total }}</b> 已处理</span>
            <span><b>{{ data.handledTasks.approved }}</b> 通过</span>
            <span><b>{{ data.handledTasks.rejected }}</b> 驳回</span>
          </div>
          <p>一个由我实际处理的审批任务计数一次。</p>
        </el-card>
      </div>

      <div class="chart-grid">
        <el-card shadow="never">
          <template #header><strong>我的申请类型</strong></template>
          <el-empty v-if="data.applications.total === 0" description="暂无申请" />
          <div v-else class="bar-list">
            <div v-for="item in data.applicationTypes" :key="item.key" class="bar-row">
              <span>{{ typeLabels[item.key] ?? item.key }}</span>
              <div class="bar-track"><i :style="{ width: width(item.count, data.applicationTypes) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
        <el-card shadow="never">
          <template #header><strong>我的申请状态</strong></template>
          <el-empty v-if="data.applications.total === 0" description="暂无申请" />
          <div v-else class="bar-list status-bars">
            <div v-for="item in data.applicationStatuses" :key="item.key" class="bar-row">
              <span>{{ statusLabels[item.key] ?? item.key }}</span>
              <div class="bar-track"><i :style="{ width: width(item.count, data.applicationStatuses) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
      </div>

      <div class="chart-grid">
        <el-card shadow="never">
          <template #header><strong>待办业务类型</strong></template>
          <el-empty v-if="data.pendingTasks.total === 0" description="暂无待办" />
          <div v-else class="bar-list">
            <div v-for="item in data.pendingTasks.applicationTypes" :key="item.key" class="bar-row">
              <span>{{ typeLabels[item.key] ?? item.key }}</span>
              <div class="bar-track"><i :style="{ width: width(item.count, data.pendingTasks.applicationTypes) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
        <el-card shadow="never">
          <template #header><strong>待办审批节点</strong></template>
          <el-empty v-if="data.pendingTasks.nodes.length === 0" description="暂无待办节点" />
          <div v-else class="bar-list status-bars">
            <div v-for="item in data.pendingTasks.nodes" :key="item.key" class="bar-row">
              <span>{{ item.key }}</span>
              <div class="bar-track"><i :style="{ width: width(item.count, data.pendingTasks.nodes) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
        </el-card>
      </div>
    </template>
  </section>
</template>

<style scoped>
.personal-statistics{display:grid;gap:18px}.page-heading{display:flex;justify-content:space-between;align-items:flex-end;gap:20px}.page-heading h1{margin:0 0 6px;font-size:26px}.page-heading p,.summary-grid p{margin:0;color:#64748b}.metric-grid{display:grid;grid-template-columns:repeat(6,minmax(110px,1fr));gap:12px}.metric-card :deep(.el-card__body){display:flex;flex-direction:column;gap:8px}.metric-card span{color:#64748b}.metric-card strong,.large-number{font-size:28px;color:#172033}.summary-grid,.chart-grid{display:grid;grid-template-columns:1fr 1fr;gap:18px}.handled-row{display:flex;gap:28px;flex-wrap:wrap;margin-bottom:12px}.handled-row span{color:#64748b}.handled-row b{color:#172033;font-size:24px;margin-right:4px}.bar-list{display:grid;gap:15px}.bar-row{display:grid;grid-template-columns:90px 1fr 48px;align-items:center;gap:12px}.bar-row b{text-align:right}.bar-track{height:12px;background:#edf1f7;border-radius:999px;overflow:hidden}.bar-track i{display:block;height:100%;min-width:2px;background:linear-gradient(90deg,#3b82f6,#60a5fa);border-radius:999px}.status-bars .bar-track i{background:linear-gradient(90deg,#14b8a6,#5eead4)}@media(max-width:1050px){.metric-grid{grid-template-columns:repeat(3,1fr)}.summary-grid,.chart-grid{grid-template-columns:1fr}}@media(max-width:620px){.metric-grid{grid-template-columns:repeat(2,1fr)}.page-heading{align-items:flex-start;flex-direction:column}}
</style>
