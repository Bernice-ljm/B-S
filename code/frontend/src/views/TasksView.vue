<script setup lang="ts">
import {
  ElAlert, ElButton, ElDatePicker, ElEmpty, ElInput, ElOption, ElPagination,
  ElSelect, ElSkeleton, ElTable, ElTableColumn, ElTag,
} from 'element-plus'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { applicationsApi } from '@/api/applications'
import { readableHttpError } from '@/api/http'
import type { HandledTask, PendingTask } from '@/api/types'

const route = useRoute()
const router = useRouter()
const mode = computed<'pending' | 'completed'>(() => route.name === 'completed-tasks' ? 'completed' : 'pending')
const loading = ref(true)
const error = ref('')
const items = ref<Array<PendingTask | HandledTask>>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const filters = reactive({ applicationType: '', applicant: '', result: '', keyword: '', from: '', to: '' })
const typeText: Record<string, string> = { PROCUREMENT: '采购', TRAVEL: '差旅', REIMBURSEMENT: '报销', CUSTOM: '自定义' }
const resultText: Record<string, string> = { APPROVED: '通过', REJECTED: '驳回' }
const formatTime = (value: string) => value.replace('T', ' ')
const pendingItem = (row: PendingTask | HandledTask): row is PendingTask => row.taskStatus === 'PENDING'
const taskRow = (row: unknown) => row as PendingTask | HandledTask
function taskTime(row: unknown): string {
  const item = taskRow(row)
  return pendingItem(item) ? item.taskCreatedAt : item.actedAt
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = mode.value === 'pending'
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
        })
    items.value = result.items
    total.value = result.total
  } catch (cause) { error.value = readableHttpError(cause) }
  finally { loading.value = false }
}

function search() { page.value = 1; void load() }
function reset() {
  Object.assign(filters, { applicationType: '', applicant: '', result: '', keyword: '', from: '', to: '' })
  search()
}
watch(mode, reset)
onMounted(() => void load())
</script>

<template>
  <section>
    <div class="page-heading"><div><p class="eyebrow">审批工作台</p><h1>{{ mode === 'pending' ? '我的待办' : '我的已办' }}</h1></div></div>
    <div class="task-tabs">
      <el-button :type="mode === 'pending' ? 'primary' : 'default'" @click="router.push({name:'pending-tasks'})">我的待办</el-button>
      <el-button :type="mode === 'completed' ? 'primary' : 'default'" @click="router.push({name:'completed-tasks'})">我的已办</el-button>
    </div>
    <div class="filters">
      <el-select v-model="filters.applicationType" clearable placeholder="全部类型" style="width:140px" @change="search">
        <el-option v-for="(label, value) in typeText" :key="value" :label="label" :value="value" />
      </el-select>
      <el-input v-if="mode === 'pending'" v-model="filters.applicant" clearable placeholder="申请人姓名或用户名" style="width:200px" @keyup.enter="search" />
      <el-select v-else v-model="filters.result" clearable placeholder="全部结果" style="width:130px" @change="search">
        <el-option label="通过" value="APPROVED" /><el-option label="驳回" value="REJECTED" />
      </el-select>
      <el-input v-model="filters.keyword" clearable placeholder="申请编号或标题" style="width:210px" @keyup.enter="search" />
      <el-date-picker v-model="filters.from" type="date" value-format="YYYY-MM-DD" :placeholder="mode === 'pending' ? '进入待办开始日期' : '处理开始日期'" />
      <el-date-picker v-model="filters.to" type="date" value-format="YYYY-MM-DD" :placeholder="mode === 'pending' ? '进入待办结束日期' : '处理结束日期'" />
      <el-button type="primary" @click="search">查询</el-button><el-button @click="reset">重置</el-button>
    </div>
    <p class="filter-note">{{ mode === 'pending' ? '时间按任务进入待办的 created_at 统计。' : '时间按当前用户实际处理任务的 acted_at 统计；每行代表一个处理过的审批节点。' }}</p>
    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <el-skeleton v-else-if="loading" :rows="5" animated />
    <el-empty v-else-if="!items.length" :description="mode === 'pending' ? '当前没有符合条件的待办任务' : '当前没有符合条件的已办记录'" />
    <el-table v-else :data="items">
      <el-table-column prop="applicationNo" label="申请编号" min-width="170" />
      <el-table-column prop="title" label="标题" min-width="180" />
      <el-table-column prop="applicantName" label="申请人" min-width="110" />
      <el-table-column label="类型" width="100"><template #default="s">{{ typeText[s.row.applicationType] || s.row.applicationType }}</template></el-table-column>
      <el-table-column prop="nodeName" label="审批节点" min-width="140" />
      <el-table-column v-if="mode === 'pending'" label="任务属性" min-width="190">
        <template #default="s"><div class="task-flags">
          <el-tag v-if="s.row.approvalMode==='ALL'" size="small">会签</el-tag>
          <el-tag v-else-if="s.row.approvalMode==='ANY_ONE'" size="small">或签</el-tag>
          <el-tag v-if="s.row.delegationId" size="small" type="warning">代理任务 · 原审批人 {{s.row.initialAssigneeName}}</el-tag>
          <el-tag v-if="s.row.dueAt && new Date(s.row.dueAt).getTime() <= Date.now()" size="small" type="danger">已超时</el-tag>
          <span v-if="s.row.reminderCount">已催办 {{s.row.reminderCount}} 次</span>
        </div></template>
      </el-table-column>
      <el-table-column label="任务状态" width="100">
        <template #default="s"><el-tag :type="s.row.taskStatus === 'REJECTED' ? 'danger' : s.row.taskStatus === 'APPROVED' ? 'success' : 'warning'">{{ s.row.taskStatus === 'PENDING' ? '待处理' : resultText[s.row.taskStatus] }}</el-tag></template>
      </el-table-column>
      <el-table-column :label="mode === 'pending' ? '进入待办时间' : '实际处理时间'" min-width="180">
        <template #default="s">{{ formatTime(taskTime(s.row)) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="120" fixed="right">
        <template #default="s"><el-button link type="primary" @click="router.push(`/applications/${s.row.applicationId}`)">{{ mode === 'pending' ? '查看并处理' : '查看详情' }}</el-button></template>
      </el-table-column>
    </el-table>
    <el-pagination v-if="total > 0" v-model:current-page="page" v-model:page-size="size" :total="total"
      :page-sizes="[10,20,50]" layout="sizes, prev, pager, next, total" class="pager"
      @current-change="load" @size-change="search" />
  </section>
</template>

<style scoped>
.task-tabs{display:flex;gap:8px;margin-bottom:16px}.filters{display:flex;flex-wrap:wrap;gap:10px;margin-bottom:8px}.filter-note{margin:0 0 16px;color:#64748b;font-size:13px}.pager{margin-top:18px;justify-content:flex-end}.task-flags{display:flex;flex-wrap:wrap;align-items:center;gap:5px;font-size:12px;color:var(--el-text-color-secondary)}
</style>
