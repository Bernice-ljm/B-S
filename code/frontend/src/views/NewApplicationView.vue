<script setup lang="ts">
import {
  ElAlert, ElButton, ElCard, ElCheckbox, ElDatePicker, ElForm, ElFormItem, ElInput,
  ElInputNumber, ElMessage, ElOption, ElRadioButton, ElRadioGroup, ElSelect,
} from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { applicationsApi, attachmentsApi, receiptOcrApi, type ReceiptOcrConfirmation, type ReceiptOcrJob } from '@/api/applications'
import { readableHttpError } from '@/api/http'
import type { ApplicationDetails, ExpenseType, PublishedTemplate, ReimbursementDraftRequest, ReimbursementSourceOption, TravelCompanionOption, TravelDraftRequest } from '@/api/types'
import type { AttachmentView } from '@/api/types'
import AttachmentPicker from '@/components/AttachmentPicker.vue'
import ProcurementQuoteEditor from '@/components/ProcurementQuoteEditor.vue'

const route = useRoute()
const router = useRouter()
const busy = ref(false)
const loading = ref(false)
const loadError = ref('')
const kind = ref<'procurement' | 'travel' | 'reimbursement' | 'custom'>('procurement')
const templates = ref<PublishedTemplate[]>([])
const selectedTemplate = ref<number>()
const draftId = ref<number>()
const rowVersion = ref(0)
const serverTotalMinor = ref<number | null>(null)
const knownAttachments = ref<AttachmentView[]>([])
const applicationAttachmentIds = ref<number[]>([])
const ocrJobs = reactive<Record<number, ReceiptOcrJob>>({})
const ocrReview = reactive<Record<number, ReceiptOcrConfirmation>>({})
const editing = computed(() => draftId.value != null)

async function recognizeReceipt(attachmentId:number) {
  if (!draftId.value) { ElMessage.warning('请先保存报销草稿，再发起 OCR 识别'); return }
  try {
    let job = await receiptOcrApi.request(draftId.value, attachmentId)
    ocrJobs[attachmentId] = job
    for (let index=0; index<20 && ['OCR_PENDING','OCR_PROCESSING'].includes(job.status); index++) {
      await new Promise(resolve=>window.setTimeout(resolve,1000))
      job = await receiptOcrApi.get(draftId.value,job.id); ocrJobs[attachmentId]=job
    }
    if (job.status==='OCR_REVIEW_REQUIRED') {
      const text=(key:string)=>typeof job.extractedFields[key]==='string'?String(job.extractedFields[key]):''
      ocrReview[attachmentId]={receiptNo:text('receiptNo'),invoiceDate:text('invoiceDate')||null,
        amount:text('amount')||null,invoiceCode:text('invoiceCode')||null,sellerName:text('sellerName')||null,
        buyerName:text('buyerName')||null}
      ElMessage.success('OCR 识别完成，请对照原票据核对全部字段')
    }
    else if (job.status==='OCR_FAILED') ElMessage.warning('OCR 识别失败，仍可手工填写票据号码')
  } catch(error) { ElMessage.error(readableHttpError(error)) }
}
async function confirmReceiptOcr(expense:ReimbursementExpenseForm,attachmentId:number) {
  const job=ocrJobs[attachmentId]; if(!draftId.value||!job)return
  const review=ocrReview[attachmentId]
  const value=(review?.receiptNo||expense.receiptNumbers[attachmentId]||'').trim()
  if(!value){ElMessage.warning('请填写或核对票据号码');return}
  try { const body:ReceiptOcrConfirmation={receiptNo:value,invoiceDate:review?.invoiceDate||null,
      amount:review?.amount||null,invoiceCode:review?.invoiceCode||null,sellerName:review?.sellerName||null,
      buyerName:review?.buyerName||null};ocrJobs[attachmentId]=await receiptOcrApi.confirm(draftId.value,job.id,body);expense.receiptNumbers[attachmentId]=value;ElMessage.success('OCR 字段已人工核对并确认') }
  catch(error){ElMessage.error(readableHttpError(error))}
}
async function rejectReceiptOcr(attachmentId:number){const job=ocrJobs[attachmentId];if(!draftId.value||!job)return
  try{ocrJobs[attachmentId]=await receiptOcrApi.reject(draftId.value,job.id);delete ocrReview[attachmentId];ElMessage.success('已拒绝本次 OCR 结果，可重新识别或手工填写')}
  catch(error){ElMessage.error(readableHttpError(error))}}
async function viewReceipt(attachmentId:number){try{const blob=await attachmentsApi.download(attachmentId);const url=URL.createObjectURL(blob);window.open(url,'_blank','noopener,noreferrer');window.setTimeout(()=>URL.revokeObjectURL(url),60000)}catch(error){ElMessage.error(readableHttpError(error))}}
const form = reactive({
  title: '', remarks: '', reason: '', expectedDate: '', budgetYuan: 0,
  singleSource: false, singleSourceReason: '',
  items: [newItem(), newItem()], quotes: [newQuote(true), newQuote(false)],
})
type TravelCompanionForm = {
  companionType: 'SYSTEM_USER' | 'TEXT'; companionUserId?: number; companionName: string
}
const travel = reactive<{
  purpose: string; origin: string; destination: string; startAt: string; endAt: string
  budgetYuan: number; transportMode: '' | 'AIR' | 'RAIL' | 'BUS' | 'CAR' | 'OTHER'
  transportModeNote: string; companions: TravelCompanionForm[]
}>({
  purpose: '', origin: '', destination: '', startAt: '', endAt: '', budgetYuan: 0,
  transportMode: '', transportModeNote: '', companions: [],
})
const companionOptions = ref<TravelCompanionOption[]>([])
const reimbursementSources = ref<ReimbursementSourceOption[]>([])
type ReimbursementExpenseForm = {
  expenseType: ExpenseType; incurredAt: string; amountYuan: number; purpose: string
  noReceiptException: boolean; exceptionReason: string; receipts: number[]
  receiptNumbers: Record<number, string>
}
const reimbursement = reactive({ explanation: '', sourceApplicationId: null as number | null,
  overBudgetReason: '', expenses: [] as ReimbursementExpenseForm[] })
const reimbursementMinor = computed(() => reimbursement.expenses.reduce((sum, item) => {
  const value = item.amountYuan
  if (!Number.isFinite(value) || value <= 0) return sum
  const amount = Math.round(value * 100)
  return Number.isSafeInteger(amount) ? sum + amount : sum
}, 0))
const travelDuration = computed(() => {
  if (!travel.startAt || !travel.endAt) return null
  const start = new Date(travel.startAt)
  const end = new Date(travel.endAt)
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || end < start) return null
  const startDay = Date.UTC(start.getFullYear(), start.getMonth(), start.getDate())
  const endDay = Date.UTC(end.getFullYear(), end.getMonth(), end.getDate())
  return Math.floor((endDay - startDay) / 86_400_000) + 1
})
const customValues = reactive<Record<number, string>>({})
const customAttachmentIds = reactive<Record<number, number[]>>({})
const minor = (value: number) => {
  const result = Math.round(value * 100)
  if (!Number.isFinite(value) || !Number.isSafeInteger(result) || result < 0) {
    throw new Error('金额超出支持范围')
  }
  return result
}
function newItem() { return { itemName: '', specification: '', quantity: 1, unit: '件', unitPriceYuan: 0 } }
function newQuote(selected = false) { return { supplierName: '', quoteTotalYuan: 0, quotedAt: '', selected, selectionReason: '', purchaseUrl: '', attachmentIds: [] as number[] } }
function addItem() { form.items.push(newItem()) }
function addQuote() { form.quotes.push(newQuote()) }
function addCompanion() { travel.companions.push({ companionType: 'TEXT', companionName: '' }) }
function addExpense() { reimbursement.expenses.push({ expenseType: 'OTHER', incurredAt: new Date().toISOString().slice(0, 10),
  amountYuan: 0, purpose: '', noReceiptException: false, exceptionReason: '', receipts: [], receiptNumbers: {} }) }
function removeItem(index: number) { if (form.items.length > 1) form.items.splice(index, 1) }
function removeQuote(index: number) { if (form.quotes.length > 1) form.quotes.splice(index, 1) }
function removeCompanion(index: number) { travel.companions.splice(index, 1) }
function removeExpense(index: number) { reimbursement.expenses.splice(index, 1) }
function selectOptions(field: PublishedTemplate['fields'][number]): string[] {
  if (field.dataType !== 'SELECT' || !field.validationRule) return []
  try { const parsed = JSON.parse(field.validationRule) as { options?: unknown }; return Array.isArray(parsed.options) ? parsed.options.filter((option): option is string => typeof option === 'string') : [] }
  catch { return [] }
}
function move<T>(items: T[], index: number, offset: -1 | 1) {
  const target = index + offset
  if (target < 0 || target >= items.length) return
  const item = items[index]
  if (item === undefined) return
  items.splice(index, 1)
  items.splice(target, 0, item)
}

function procurementBody() {
  return {
    title: form.title, remarks: form.remarks || null, reason: form.reason,
    expectedDate: form.expectedDate, budgetMinor: minor(form.budgetYuan),
    singleSource: form.singleSource, singleSourceReason: form.singleSourceReason || null,
    attachmentIds: applicationAttachmentIds.value,
    items: form.items.map(item => ({
      itemName: item.itemName, specification: item.specification || null,
      quantity: item.quantity, unit: item.unit, unitPriceMinor: minor(item.unitPriceYuan),
    })),
    quotes: form.quotes.map(quote => ({
      supplierName: quote.supplierName, quoteTotalMinor: minor(quote.quoteTotalYuan),
      quotedAt: quote.quotedAt, selected: quote.selected,
      selectionReason: quote.selectionReason || null, purchaseUrl: quote.purchaseUrl || null,
      attachmentIds: quote.attachmentIds,
    })),
  }
}

function customBody() {
  const template = templates.value.find(item => item.templateVersionId === selectedTemplate.value)
  if (!template) throw new Error('请选择已发布模板')
  return {
    title: form.title, remarks: form.remarks || null, templateVersionId: template.templateVersionId,
    totalAmountMinor: 0,
    fields: template.fields.map(field => ({
      fieldId: field.id,
      value: field.dataType === 'ATTACHMENT' ? null : customValues[field.id] || null,
      attachmentIds: field.dataType === 'ATTACHMENT' ? customAttachmentIds[field.id] || [] : null,
    })),
  }
}

function travelBody(): TravelDraftRequest {
  if (!travel.startAt || !travel.endAt) throw new Error('请选择出发和返程时间')
  return {
    title: form.title, remarks: form.remarks || null, purpose: travel.purpose,
    origin: travel.origin, destination: travel.destination,
    startAt: travel.startAt, endAt: travel.endAt, budgetMinor: minor(travel.budgetYuan),
    transportMode: travel.transportMode || null,
    transportModeNote: travel.transportMode === 'OTHER' ? travel.transportModeNote || null : null,
    companions: travel.companions.map(companion => ({
      companionType: companion.companionType,
      companionUserId: companion.companionType === 'SYSTEM_USER' ? companion.companionUserId || null : null,
      companionName: companion.companionType === 'TEXT' ? companion.companionName || null : null,
    })),
    attachmentIds: applicationAttachmentIds.value,
  }
}

function reimbursementBody(): ReimbursementDraftRequest {
  return {
    title: form.title, remarks: form.remarks || null, explanation: reimbursement.explanation,
    sourceApplicationId: reimbursement.sourceApplicationId,
    overBudgetReason: reimbursement.overBudgetReason || null,
    expenseItems: reimbursement.expenses.map(expense => ({
      expenseType: expense.expenseType, incurredAt: expense.incurredAt,
      amount: Number(expense.amountYuan).toFixed(2), purpose: expense.purpose,
      noReceiptException: expense.noReceiptException,
      exceptionReason: expense.noReceiptException ? expense.exceptionReason || null : null,
      receipts: expense.noReceiptException ? [] : expense.receipts.map(attachmentId => ({
        attachmentId, receiptNo: expense.receiptNumbers[attachmentId] || null,
      })),
    })),
  }
}

async function searchCompanions(keyword = '') {
  companionOptions.value = await applicationsApi.travelCompanionOptions(keyword.trim() || undefined)
}

async function persistDraft() {
  if (kind.value === 'procurement') {
    return editing.value
      ? applicationsApi.updateProcurement(draftId.value as number, rowVersion.value, procurementBody())
      : applicationsApi.createProcurement(procurementBody())
  }
  if (kind.value === 'travel') {
    return editing.value
      ? applicationsApi.updateTravel(draftId.value as number, rowVersion.value, travelBody())
      : applicationsApi.createTravel(travelBody())
  }
  if (kind.value === 'reimbursement') {
    const body = reimbursementBody()
    return editing.value
      ? applicationsApi.updateReimbursement(draftId.value as number, rowVersion.value, body)
      : applicationsApi.createReimbursement(body)
  }
  return editing.value
    ? applicationsApi.updateCustom(draftId.value as number, rowVersion.value, customBody())
    : applicationsApi.createCustom(customBody())
}

async function save(submit: boolean) {
  if (busy.value) return
  busy.value = true
  try {
    const saved = await persistDraft()
    draftId.value = saved.id
    rowVersion.value = saved.rowVersion
    serverTotalMinor.value = saved.totalAmountMinor
    if (submit) {
      await applicationsApi.submit(saved.id, saved.rowVersion)
      ElMessage.success('申请已提交审批')
      await router.push(`/applications/${saved.id}`)
    } else {
      ElMessage.success('草稿已保存，金额已由服务端重新计算')
      await router.replace({ name: 'new-application', query: { edit: saved.id } })
    }
  } catch (e) {
    const message = readableHttpError(e)
    ElMessage.error(message === '请求失败' && e instanceof Error ? e.message : message)
  } finally { busy.value = false }
}

function fill(details: ApplicationDetails) {
  if (details.status !== 'DRAFT') throw new Error('该申请已不是草稿，不能编辑')
  if (!['PROCUREMENT', 'TRAVEL', 'REIMBURSEMENT', 'CUSTOM'].includes(details.applicationType)) {
    throw new Error('当前表单暂不支持该申请类型')
  }
  draftId.value = details.id
  rowVersion.value = details.rowVersion
  serverTotalMinor.value = details.totalAmountMinor
  knownAttachments.value = [...details.attachments]
  applicationAttachmentIds.value = details.attachments
    .filter(attachment => attachment.purpose === 'APPLICATION' || attachment.purpose === 'OTHER')
    .map(attachment => attachment.id)
  form.title = details.title
  form.remarks = details.remarks || ''
  kind.value = details.applicationType === 'PROCUREMENT' ? 'procurement'
    : details.applicationType === 'TRAVEL' ? 'travel'
      : details.applicationType === 'REIMBURSEMENT' ? 'reimbursement' : 'custom'
  if (details.procurement) {
    form.reason = details.procurement.reason
    form.expectedDate = details.procurement.expectedDate
    form.budgetYuan = details.procurement.budgetMinor / 100
    form.singleSource = Boolean(details.procurement.singleSource)
    form.singleSourceReason = details.procurement.singleSourceReason || ''
    form.items.splice(0, form.items.length, ...details.procurement.items.map(item => ({
      itemName: item.itemName, specification: item.specification || '', quantity: Number(item.quantity),
      unit: item.unit, unitPriceYuan: item.unitPriceMinor / 100,
    })))
    form.quotes.splice(0, form.quotes.length, ...details.procurement.quotes.map(quote => ({
      supplierName: quote.supplierName, quoteTotalYuan: quote.quoteTotalMinor / 100,
      quotedAt: quote.quotedAt, selected: quote.selected, selectionReason: quote.selectionReason || '',
      purchaseUrl: quote.purchaseUrl || '',
      attachmentIds: details.attachments.filter(attachment => attachment.quoteId === quote.id).map(attachment => attachment.id),
    })))
  } else if (details.travel) {
    travel.purpose = details.travel.purpose
    travel.origin = details.travel.origin
    travel.destination = details.travel.destination
    travel.startAt = details.travel.startAt
    travel.endAt = details.travel.endAt
    travel.budgetYuan = details.travel.budgetMinor / 100
    travel.transportMode = details.travel.transportMode || ''
    travel.transportModeNote = details.travel.transportModeNote || ''
    travel.companions.splice(0, travel.companions.length, ...details.travel.companions.map(companion => ({
      companionType: companion.companionType,
      companionUserId: companion.companionUserId || undefined,
      companionName: companion.companionName,
    })))
    details.travel.companions.filter(companion => companion.companionUserId != null).forEach(companion => {
      if (!companionOptions.value.some(option => option.id === companion.companionUserId)) {
        companionOptions.value.push({ id: companion.companionUserId as number,
          username: `user-${companion.companionUserId}`, fullName: companion.companionName })
      }
    })
  } else if (details.reimbursement) {
    reimbursement.explanation = details.reimbursement.explanation
    reimbursement.sourceApplicationId = details.reimbursement.sourceApplicationId
    reimbursement.overBudgetReason = details.reimbursement.overBudgetReason || ''
    reimbursement.expenses.splice(0, reimbursement.expenses.length,
      ...details.reimbursement.expenseItems.map(item => ({
        expenseType: item.expenseType, incurredAt: item.incurredAt,
        amountYuan: item.amountMinor / 100, purpose: item.purpose,
        noReceiptException: item.noReceiptException, exceptionReason: item.exceptionReason || '',
        receipts: item.receipts.map(receipt => receipt.attachmentId),
        receiptNumbers: Object.fromEntries(item.receipts.map(receipt => [receipt.attachmentId, receipt.receiptNo || ''])),
      })))
  } else {
    selectedTemplate.value = details.templateVersionId || undefined
    const template = templates.value.find(item => item.templateVersionId === selectedTemplate.value)
    template?.fields.forEach(field => {
      customValues[field.id] = details.customFields[field.label] || ''
      customAttachmentIds[field.id] = details.attachments
        .filter(attachment => attachment.fieldId === field.id).map(attachment => attachment.id)
    })
  }
}

onMounted(async () => {
  loading.value = true
  try {
    const [loadedTemplates, loadedSources] = await Promise.all([
      applicationsApi.templates(), applicationsApi.reimbursementSources(),
    ])
    templates.value = loadedTemplates
    reimbursementSources.value = loadedSources
    await searchCompanions()
    const edit = Number(route.query.edit)
    if (Number.isSafeInteger(edit) && edit > 0) fill(await applicationsApi.details(edit))
  } catch (e) { loadError.value = e instanceof Error && readableHttpError(e) === '请求失败' ? e.message : readableHttpError(e) }
  finally { loading.value = false }
})

function rememberAttachment(file: AttachmentView) {
  if (!knownAttachments.value.some(item => item.id === file.id)) knownAttachments.value.push(file)
}
</script>

<template>
  <section>
    <div class="page-heading"><div><p class="eyebrow">申请中心</p><h1>{{ editing ? '编辑草稿' : '新建申请' }}</h1></div></div>
    <el-alert v-if="loadError" :title="loadError" type="error" show-icon />
    <el-card v-else v-loading="loading" class="application-form-card">
      <div class="application-type-bar"><span>申请类型</span><el-radio-group v-model="kind" :disabled="editing">
        <el-radio-button value="procurement">采购申请</el-radio-button>
        <el-radio-button value="travel">差旅申请</el-radio-button>
        <el-radio-button value="reimbursement">报销申请</el-radio-button>
        <el-radio-button value="custom">自定义模板</el-radio-button>
      </el-radio-group></div>
      <el-form label-position="top" class="form-grid">
        <el-form-item label="申请标题" class="span-2"><el-input v-model="form.title" maxlength="200" show-word-limit /></el-form-item>
        <el-form-item label="附加说明" class="span-2"><el-input v-model="form.remarks" type="textarea" maxlength="2000" /></el-form-item>
        <template v-if="kind === 'procurement'">
          <el-form-item label="采购原因" class="span-2"><el-input v-model="form.reason" type="textarea" /></el-form-item>
          <el-form-item label="期望日期"><el-date-picker v-model="form.expectedDate" type="date" value-format="YYYY-MM-DD" /></el-form-item>
          <el-form-item label="预算（元）"><el-input-number v-model="form.budgetYuan" :min="0" :precision="2" /></el-form-item>
          <el-form-item><el-checkbox v-model="form.singleSource">单一来源采购</el-checkbox></el-form-item>
          <el-form-item v-if="form.singleSource" label="单一来源说明"><el-input v-model="form.singleSourceReason" /></el-form-item>
          <el-alert v-if="serverTotalMinor != null" class="span-2" type="success" :closable="false"
            :title="`服务端核算总额：¥ ${(serverTotalMinor / 100).toFixed(2)}`" />
          <div class="span-2 subheading">采购明细 <el-button text type="primary" @click="addItem">添加一项</el-button></div>
          <div v-for="(item,index) in form.items" :key="index" class="repeat-row span-2">
            <el-input v-model="item.itemName" placeholder="物品名称" /><el-input v-model="item.specification" placeholder="规格" />
            <el-input-number v-model="item.quantity" :min="0.001" :precision="3" aria-label="数量" /><el-input v-model="item.unit" placeholder="单位" />
            <el-input-number v-model="item.unitPriceYuan" :min="0" :precision="2" aria-label="预计单价（元）" />
            <div class="row-actions">
              <el-button size="small" :disabled="index === 0" @click="move(form.items,index,-1)">上移</el-button>
              <el-button size="small" :disabled="index === form.items.length - 1" @click="move(form.items,index,1)">下移</el-button>
              <el-button size="small" type="danger" plain :disabled="form.items.length === 1" @click="removeItem(index)">删除</el-button>
            </div>
          </div>
          <div class="span-2 subheading">供应商报价 <el-button text type="primary" @click="addQuote">添加报价</el-button></div>
          <procurement-quote-editor v-for="(quote,index) in form.quotes" :key="index"
            :quote="quote" :index="index" :count="form.quotes.length" :files="knownAttachments"
            @select="form.quotes.forEach((item,n)=>item.selected=n===index)"
            @move="offset=>move(form.quotes,index,offset)" @remove="removeQuote(index)"
            @uploaded="rememberAttachment" />
          <el-form-item label="申请附件" class="span-2">
            <attachment-picker v-model="applicationAttachmentIds" :files="knownAttachments" @uploaded="rememberAttachment" />
          </el-form-item>
        </template>
        <template v-else-if="kind === 'travel'">
          <el-form-item label="出差事由与必要安排" class="span-2">
            <el-input v-model="travel.purpose" type="textarea" maxlength="5000" show-word-limit />
          </el-form-item>
          <el-form-item label="出发地点"><el-input v-model="travel.origin" maxlength="160" /></el-form-item>
          <el-form-item label="目的地"><el-input v-model="travel.destination" maxlength="160" /></el-form-item>
          <el-form-item label="出发时间">
            <el-date-picker v-model="travel.startAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" />
          </el-form-item>
          <el-form-item label="返程时间">
            <el-date-picker v-model="travel.endAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" />
          </el-form-item>
          <el-form-item label="交通方式">
            <el-select v-model="travel.transportMode" clearable placeholder="请选择">
              <el-option label="飞机" value="AIR" /><el-option label="铁路" value="RAIL" />
              <el-option label="客运" value="BUS" /><el-option label="汽车" value="CAR" />
              <el-option label="其他" value="OTHER" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="travel.transportMode === 'OTHER'" label="其他交通方式说明">
            <el-input v-model="travel.transportModeNote" maxlength="200" />
          </el-form-item>
          <el-form-item label="费用预算（元）">
            <el-input-number v-model="travel.budgetYuan" :min="0" :precision="2" />
          </el-form-item>
          <el-alert v-if="travelDuration != null" class="span-2" type="info" :closable="false"
            :title="`按自然日计算：${travelDuration} 天`" />
          <el-alert v-if="serverTotalMinor != null" class="span-2" type="success" :closable="false"
            :title="`服务端确认预算：¥ ${(serverTotalMinor / 100).toFixed(2)}`" />
          <div class="span-2 subheading">同行人员 <el-button text type="primary" @click="addCompanion">添加同行人</el-button></div>
          <div v-for="(companion,index) in travel.companions" :key="index" class="repeat-row span-2">
            <el-select v-model="companion.companionType" @change="companion.companionUserId=undefined; companion.companionName=''">
              <el-option label="文本姓名" value="TEXT" /><el-option label="系统用户" value="SYSTEM_USER" />
            </el-select>
            <el-input v-if="companion.companionType === 'TEXT'" v-model="companion.companionName"
              maxlength="120" placeholder="同行人姓名" />
            <el-select v-else v-model="companion.companionUserId" filterable remote
              :remote-method="searchCompanions" placeholder="搜索系统用户">
              <el-option v-for="option in companionOptions" :key="option.id" :value="option.id"
                :label="`${option.fullName}（${option.username}）`" />
            </el-select>
            <div class="row-actions">
              <el-button size="small" :disabled="index === 0" @click="move(travel.companions,index,-1)">上移</el-button>
              <el-button size="small" :disabled="index === travel.companions.length - 1" @click="move(travel.companions,index,1)">下移</el-button>
              <el-button size="small" type="danger" plain @click="removeCompanion(index)">删除</el-button>
            </div>
          </div>
          <el-form-item label="差旅附件" class="span-2">
            <attachment-picker v-model="applicationAttachmentIds" :files="knownAttachments" @uploaded="rememberAttachment" />
          </el-form-item>
        </template>
        <template v-else-if="kind === 'reimbursement'">
          <el-form-item label="报销说明" class="span-2">
            <el-input v-model="reimbursement.explanation" type="textarea" maxlength="5000" show-word-limit />
          </el-form-item>
          <el-form-item label="关联已批准申请（可选）" class="span-2">
            <el-select v-model="reimbursement.sourceApplicationId" clearable placeholder="独立报销可不选择">
              <el-option v-for="source in reimbursementSources" :key="source.id" :value="source.id"
                :label="`${source.applicationType === 'TRAVEL' ? '差旅' : '采购'} · ${source.applicationNo} · ${source.title} · 预算 ¥${(source.sourceBudgetMinor / 100).toFixed(2)}`" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="reimbursement.sourceApplicationId" label="超预算说明（如适用）" class="span-2">
            <el-input v-model="reimbursement.overBudgetReason" type="textarea" maxlength="1000" />
          </el-form-item>
          <el-alert class="span-2" type="info" :closable="false"
            title="正式提交至少需要三条费用明细。每条费用需上传票据，或选择无票例外并填写原因。" />
          <div class="span-2 subheading">
            费用明细 <el-button text type="primary" @click="addExpense">添加费用</el-button>
            <span class="muted">当前合计 ¥ {{ (reimbursementMinor / 100).toFixed(2) }}（仅供核对，服务端重新计算）</span>
          </div>
          <div v-for="(expense,index) in reimbursement.expenses" :key="index" class="expense-card span-2">
            <div class="expense-heading"><strong>费用 {{ index + 1 }}</strong>
              <el-button text type="danger" @click="removeExpense(index)">删除费用</el-button></div>
            <label class="compact-field"><span>费用类别</span><el-select v-model="expense.expenseType" placeholder="请选择费用类别">
              <el-option label="交通" value="TRANSPORT" /><el-option label="住宿" value="ACCOMMODATION" />
              <el-option label="餐饮" value="MEALS" /><el-option label="办公" value="OFFICE" />
              <el-option label="其他" value="OTHER" />
            </el-select></label>
            <label class="compact-field"><span>发生日期</span><el-date-picker v-model="expense.incurredAt" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" /></label>
            <label class="compact-field"><span>费用金额（元）</span><el-input-number v-model="expense.amountYuan" :min="0" :precision="2" aria-label="费用金额（元）" /></label>
            <label class="compact-field"><span>费用用途</span><el-input v-model="expense.purpose" maxlength="500" placeholder="简要说明本项费用用途" /></label>
            <div class="exception-control"><el-checkbox v-model="expense.noReceiptException" @change="expense.receipts=[]">无法提供票据</el-checkbox><span>勾选后需要填写无票原因</span></div>
            <label v-if="expense.noReceiptException" class="compact-field"><span>无票原因</span><el-input v-model="expense.exceptionReason" type="textarea"
              maxlength="1000" placeholder="请说明无法提供票据的原因" /></label>
            <div v-else class="span-2">
              <span class="field-label">费用票据</span>
              <attachment-picker v-model="expense.receipts" :files="knownAttachments" @uploaded="rememberAttachment" />
              <div v-for="attachmentId in expense.receipts" :key="attachmentId" class="receipt-no-row">
                <span>{{ knownAttachments.find(file => file.id === attachmentId)?.originalName || `附件 ${attachmentId}` }}</span>
                <div><el-input v-model="expense.receiptNumbers[attachmentId]" maxlength="128" placeholder="票据号码（可选）" />
                  <div class="ocr-actions"><el-button size="small" :disabled="!editing || ['OCR_PENDING','OCR_PROCESSING'].includes(ocrJobs[attachmentId]?.status || '')" @click="recognizeReceipt(attachmentId)">真实 OCR 识别</el-button>
                    <el-button v-if="ocrJobs[attachmentId]?.status==='OCR_REVIEW_REQUIRED'" size="small" type="primary" @click="confirmReceiptOcr(expense,attachmentId)">核对并确认</el-button>
                    <el-button size="small" @click="viewReceipt(attachmentId)">查看原票据</el-button>
                    <el-button v-if="ocrJobs[attachmentId]?.status==='OCR_REVIEW_REQUIRED'" size="small" type="danger" plain @click="rejectReceiptOcr(attachmentId)">拒绝结果</el-button>
                    <span v-if="ocrJobs[attachmentId]" class="ocr-status">{{ocrJobs[attachmentId].status}}</span></div>
                  <div v-if="ocrJobs[attachmentId]?.status==='OCR_REVIEW_REQUIRED' && ocrReview[attachmentId]" class="ocr-review">
                    <el-input v-model="ocrReview[attachmentId].receiptNo" maxlength="128" placeholder="票据号码（必填）"/>
                    <el-date-picker v-model="ocrReview[attachmentId].invoiceDate" type="date" value-format="YYYY-MM-DD" placeholder="开票日期"/>
                    <el-input v-model="ocrReview[attachmentId].amount" maxlength="32" placeholder="票据金额"/>
                    <el-input v-model="ocrReview[attachmentId].invoiceCode" maxlength="64" placeholder="发票代码（如适用）"/>
                    <el-input v-model="ocrReview[attachmentId].sellerName" maxlength="200" placeholder="销售方名称（如适用）"/>
                    <el-input v-model="ocrReview[attachmentId].buyerName" maxlength="200" placeholder="购买方名称（如适用）"/>
                  </div>
                  <el-alert v-if="ocrJobs[attachmentId]?.status==='OCR_REVIEW_REQUIRED'" type="warning" :closable="false" title="OCR 文本匹配不等于票据真伪核验；请对照原票据逐项检查，修改后再确认。"/>
                </div>
              </div>
            </div>
          </div>
        </template>
        <template v-else>
          <el-form-item label="已发布模板" class="span-2"><el-select v-model="selectedTemplate" :disabled="editing" placeholder="请选择">
            <el-option v-for="template in templates" :key="template.templateVersionId" :value="template.templateVersionId" :label="`${template.templateName} v${template.versionNo}`" />
          </el-select></el-form-item>
          <el-form-item v-for="field in templates.find(item=>item.templateVersionId===selectedTemplate)?.fields || []"
            :key="field.id" :label="field.label" class="span-2">
            <attachment-picker v-if="field.dataType === 'ATTACHMENT'"
              :model-value="customAttachmentIds[field.id] || []" :files="knownAttachments"
              @update:model-value="value => customAttachmentIds[field.id] = value" @uploaded="rememberAttachment" />
            <el-select v-if="field.dataType === 'SELECT'" v-model="customValues[field.id]" clearable>
              <el-option v-for="option in selectOptions(field)" :key="option" :value="option" :label="option" />
            </el-select>
            <el-select v-else-if="field.dataType === 'BOOLEAN'" v-model="customValues[field.id]" clearable>
              <el-option label="是" value="true"/><el-option label="否" value="false"/>
            </el-select>
            <el-date-picker v-else-if="field.dataType === 'DATE'" v-model="customValues[field.id]" type="date" value-format="YYYY-MM-DD" />
            <el-date-picker v-else-if="field.dataType === 'DATETIME'" v-model="customValues[field.id]" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" />
            <el-input v-else v-model="customValues[field.id]" :type="field.dataType === 'TEXTAREA' ? 'textarea' : (field.dataType === 'INTEGER' || field.dataType === 'DECIMAL' ? 'number' : 'text')" :step="field.dataType === 'INTEGER' ? '1' : 'any'" />
          </el-form-item>
        </template>
        <div class="span-2 actions">
          <el-button :loading="busy" @click="save(false)">保存草稿</el-button>
          <el-button type="primary" :loading="busy" @click="save(true)">保存并提交</el-button>
        </div>
      </el-form>
    </el-card>
  </section>
</template>

<style scoped>
.application-form-card{border-radius:12px;border-color:#e0e7eb}.application-form-card :deep(.el-card__body){padding:28px 30px 30px}.application-type-bar{display:flex;align-items:center;gap:18px;padding-bottom:22px;border-bottom:1px solid #edf1f3}.application-type-bar>span{color:#344b5b;font-size:14px;font-weight:700;white-space:nowrap}
.row-actions { display:flex; gap:8px; align-items:center; justify-content:flex-end; }
.expense-card { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:20px 18px; padding:22px; border:1px solid #dce4ea; border-radius:12px; background:#fbfcfd; box-shadow:0 1px 2px rgba(30,55,75,.04); }
.expense-heading { grid-column:1/-1; display:flex; align-items:center; justify-content:space-between; padding-bottom:14px; border-bottom:1px solid #e8edf1; }
.compact-field{display:flex;flex-direction:column;gap:8px;min-width:0;color:#3b4d5b;font-size:14px;font-weight:600}.compact-field :deep(.el-input-number),.compact-field :deep(.el-date-editor),.compact-field :deep(.el-select){width:100%}
.exception-control{display:flex;align-items:center;gap:12px;min-height:40px;padding:0 2px}.exception-control span{color:var(--el-text-color-secondary);font-size:12px}
.field-label { display:block; margin-bottom:10px; color:#3b4d5b; font-size:14px; font-weight:600; }
.receipt-no-row { display:grid; grid-template-columns:minmax(0,1fr) minmax(220px, 360px); gap:14px; align-items:center; margin-top:12px; padding:12px; border-radius:8px; background:#f5f7f9; }
.ocr-actions{display:flex;align-items:center;flex-wrap:wrap;gap:6px;margin-top:6px}.ocr-status{font-size:12px;color:var(--el-text-color-secondary)}.ocr-review{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px;margin:8px 0}.ocr-review :deep(.el-date-editor){width:100%}
@media (max-width:720px) { .application-form-card :deep(.el-card__body){padding:20px 16px}.application-type-bar{align-items:flex-start;flex-direction:column}.expense-card { grid-template-columns:1fr;padding:16px; } .receipt-no-row { grid-template-columns:1fr; } .exception-control{align-items:flex-start;flex-direction:column;gap:4px} }
</style>
