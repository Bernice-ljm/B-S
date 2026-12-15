<script setup lang="ts">
import {
  ElAlert, ElButton, ElDatePicker, ElEmpty, ElInput, ElMessage, ElMessageBox,
  ElOption, ElPagination, ElSelect, ElSkeleton, ElTable, ElTableColumn, ElTag,
} from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { applicationsApi } from '@/api/applications'
import { readableHttpError } from '@/api/http'
import type { ApplicationSummary } from '@/api/types'

const router = useRouter()
const loading = ref(true)
const actingId = ref<number>()
const error = ref('')
const items = ref<ApplicationSummary[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const filters = reactive({ status: '', applicationType: '', keyword: '', submittedFrom: '', submittedTo: '' })

const money = (value: number | null) => value == null ? '-' : `¥ ${(value / 100).toFixed(2)}`
const formatTime = (value: string | null) => value ? value.replace('T', ' ') : '-'
const statusText: Record<string, string> = {
  DRAFT: '草稿', IN_APPROVAL: '审批中', APPROVED: '已通过', REJECTED: '已驳回', WITHDRAWN: '已撤回',
}
const typeText: Record<string, string> = {
  PROCUREMENT: '采购', TRAVEL: '差旅', REIMBURSEMENT: '报销', CUSTOM: '自定义',
}
const applicationRow = (row: unknown) => row as ApplicationSummary

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = await applicationsApi.mine(page.value - 1, size.value, {
      status: filters.status || undefined,
      applicationType: filters.applicationType || undefined,
      keyword: filters.keyword.trim() || undefined,
      submittedFrom: filters.submittedFrom || undefined,
      submittedTo: filters.submittedTo || undefined,
    })
    items.value = result.items
    total.value = result.total
  } catch (cause) {
    error.value = readableHttpError(cause)
  } finally { loading.value = false }
}

function search() { page.value = 1; void load() }
function reset() {
  Object.assign(filters, { status: '', applicationType: '', keyword: '', submittedFrom: '', submittedTo: '' })
  search()
}

async function removeDraft(row: ApplicationSummary) {
  await ElMessageBox.confirm('删除后无法恢复，确定删除这份草稿吗？', '删除草稿', { type: 'warning' })
  actingId.value = row.id
  try { await applicationsApi.deleteDraft(row.id, row.rowVersion); ElMessage.success('草稿已删除'); await load() }
  catch (cause) { ElMessage.error(readableHttpError(cause)); await load() }
  finally { actingId.value = undefined }
}

async function withdraw(row: ApplicationSummary) {
  await ElMessageBox.confirm('撤回后当前待办会失效，原审批记录仍会保留。确定撤回吗？', '撤回申请', { type: 'warning' })
  actingId.value = row.id
  try { await applicationsApi.withdraw(row.id, row.rowVersion); ElMessage.success('申请已撤回'); await load() }
  catch (cause) { ElMessage.error(readableHttpError(cause)); await load() }
  finally { actingId.value = undefined }
}

async function copy(row: ApplicationSummary) {
  actingId.value = row.id
  try {
    const draft = await applicationsApi.copyToDraft(row.id)
    ElMessage.success('已复制为独立草稿')
    await router.push({ name: 'new-application', query: { edit: draft.id } })
  } catch (cause) { ElMessage.error(readableHttpError(cause)) }
  finally { actingId.value = undefined }
}

onMounted(() => void load())
</script>

<template>
  <section>
    <div class="page-heading">
      <div><p class="eyebrow">申请中心</p><h1>我的申请</h1></div>
      <router-link to="/applications/new"><el-button type="primary">新建申请</el-button></router-link>
    </div>
    <div class="filters">
      <el-select v-model="filters.status" clearable placeholder="全部状态" style="width:140px" @change="search">
        <el-option v-for="(label, value) in statusText" :key="value" :label="label" :value="value" />
      </el-select>
      <el-select v-model="filters.applicationType" clearable placeholder="全部类型" style="width:140px" @change="search">
        <el-option v-for="(label, value) in typeText" :key="value" :label="label" :value="value" />
      </el-select>
      <el-input v-model="filters.keyword" clearable placeholder="申请编号或标题" style="width:210px" @keyup.enter="search" />
      <el-date-picker v-model="filters.submittedFrom" type="date" value-format="YYYY-MM-DD" placeholder="提交开始日期" />
      <el-date-picker v-model="filters.submittedTo" type="date" value-format="YYYY-MM-DD" placeholder="提交结束日期" />
      <el-button type="primary" @click="search">查询</el-button><el-button @click="reset">重置</el-button>
    </div>
    <p class="filter-note">提交日期筛选不包含尚未提交的草稿；草稿不会显示伪造的提交时间。</p>
    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <el-skeleton v-else-if="loading" :rows="5" animated />
    <el-empty v-else-if="!items.length" description="暂无符合条件的申请" />
    <el-table v-else :data="items">
      <el-table-column prop="applicationNo" label="申请编号" min-width="170" />
      <el-table-column prop="title" label="标题" min-width="180" />
      <el-table-column label="类型" width="100"><template #default="s">{{ typeText[s.row.applicationType] || s.row.applicationType }}</template></el-table-column>
      <el-table-column label="状态" width="100"><template #default="s"><el-tag>{{ statusText[s.row.status] || s.row.status }}</el-tag></template></el-table-column>
      <el-table-column prop="currentNodeName" label="当前审批节点" min-width="140" />
      <el-table-column label="提交时间" min-width="170"><template #default="s">{{ formatTime(s.row.submittedAt) }}</template></el-table-column>
      <el-table-column label="金额" width="120"><template #default="s">{{ money(s.row.totalAmountMinor) }}</template></el-table-column>
      <el-table-column label="操作" min-width="250" fixed="right">
        <template #default="s">
          <el-button link type="primary" @click="router.push(`/applications/${s.row.id}`)">详情</el-button>
          <el-button v-if="s.row.status === 'DRAFT'" link type="primary" @click="router.push({ name:'new-application', query:{ edit:s.row.id } })">编辑</el-button>
          <el-button v-if="s.row.status === 'DRAFT'" link type="danger" :loading="actingId === s.row.id" @click="removeDraft(applicationRow(s.row))">删除</el-button>
          <el-button v-if="s.row.status === 'IN_APPROVAL'" link type="warning" :loading="actingId === s.row.id" @click="withdraw(applicationRow(s.row))">撤回</el-button>
          <el-button v-if="['APPROVED','REJECTED','WITHDRAWN'].includes(s.row.status)" link type="primary" :loading="actingId === s.row.id" @click="copy(applicationRow(s.row))">复制为草稿</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination v-if="total > 0" v-model:current-page="page" v-model:page-size="size" :total="total"
      :page-sizes="[10,20,50]" layout="sizes, prev, pager, next, total" class="pager"
      @current-change="load" @size-change="search" />
  </section>
</template>

<style scoped>
.filters{display:flex;flex-wrap:wrap;gap:10px;margin-bottom:8px}.filter-note{margin:0 0 16px;color:#64748b;font-size:13px}.pager{margin-top:18px;justify-content:flex-end}
</style>
