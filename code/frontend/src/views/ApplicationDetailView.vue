<script setup lang="ts">
import {
  ElAlert,
  ElButton,
  ElCard,
  ElDescriptions,
  ElDescriptionsItem,
  ElInput,
  ElMessage,
  ElMessageBox,
  ElSkeleton,
  ElStep,
  ElSteps,
  ElTable,
  ElTableColumn,
  ElTag,
} from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { applicationsApi } from '@/api/applications'
import { authState } from '@/api/auth'
import { readableHttpError } from '@/api/http'
import type { ApplicationDetails } from '@/api/types'
const route=useRoute(), data=ref<ApplicationDetails>(), loading=ref(true), error=ref(''), acting=ref(false), comment=ref('')
const activeTask=computed(()=>data.value?.progress.find(x=>x.taskStatus==='PENDING'&&x.assigneeId===authState.user?.userId))
const money=(v:number|null|undefined)=>v==null?'—':`¥ ${(v/100).toFixed(2)}`
const format=(v:string|null)=>v?new Date(v).toLocaleString('zh-CN'):'—'
async function load(){loading.value=true;try{data.value=await applicationsApi.details(Number(route.params.id));error.value=''}catch(e){error.value=readableHttpError(e)}finally{loading.value=false}}
async function act(action:'APPROVE'|'REJECT') { if(!activeTask.value)return; await ElMessageBox.confirm(action==='APPROVE'?'确认通过当前审批？':'确认驳回当前申请？','审批确认',{type:action==='APPROVE'?'success':'warning',confirmButtonText:'确认',cancelButtonText:'取消'}); acting.value=true;try{await applicationsApi.act(activeTask.value.taskId as number,action,comment.value);ElMessage.success('审批结果已保存');comment.value='';await load()}catch(e){ElMessage.error(readableHttpError(e));await load()}finally{acting.value=false}}
onMounted(load)
</script>
<template><section><el-skeleton v-if="loading" :rows="8" animated/><el-alert v-else-if="error" :title="error" type="error" show-icon/><template v-else-if="data"><div class="page-heading"><div><p class="eyebrow">{{data.applicationNo}}</p><h1>{{data.title}}</h1><p class="muted">{{data.applicantName}} · {{data.departmentName}}</p></div><el-tag size="large">{{data.status}}</el-tag></div>
<div class="detail-grid"><el-card><template #header>申请信息</template><el-descriptions :column="2" border><el-descriptions-item label="类型">{{data.applicationType}}</el-descriptions-item><el-descriptions-item label="金额">{{money(data.totalAmountMinor)}}</el-descriptions-item><el-descriptions-item label="提交时间">{{format(data.submittedAt)}}</el-descriptions-item><el-descriptions-item label="流程状态">{{data.workflowStatus||'尚未提交'}}</el-descriptions-item><el-descriptions-item label="说明" :span="2">{{data.remarks||'—'}}</el-descriptions-item></el-descriptions>
<template v-if="data.procurement"><h3>采购明细</h3><p>{{data.procurement.reason}}</p><el-table :data="data.procurement.items" size="small"><el-table-column prop="itemName" label="物品"/><el-table-column prop="quantity" label="数量"/><el-table-column prop="unit" label="单位"/><el-table-column label="小计"><template #default="s">{{money(s.row.lineTotalMinor)}}</template></el-table-column></el-table><h3>报价</h3><el-table :data="data.procurement.quotes" size="small"><el-table-column prop="supplierName" label="供应商"/><el-table-column label="报价"><template #default="s">{{money(s.row.quoteTotalMinor)}}</template></el-table-column><el-table-column label="采用"><template #default="s">{{s.row.selected?'是':'否'}}</template></el-table-column></el-table></template>
<template v-if="Object.keys(data.customFields).length"><h3>模板字段</h3><el-descriptions :column="1" border><el-descriptions-item v-for="(v,k) in data.customFields" :key="k" :label="String(k)">{{v||'—'}}</el-descriptions-item></el-descriptions></template></el-card>
<el-card><template #header>流程进度</template><el-steps direction="vertical" :active="data.progress.filter(x=>x.status==='APPROVED'||x.status==='SKIPPED').length"><el-step v-for="p in data.progress" :key="p.nodeId" :title="p.nodeName" :description="`${p.assigneeName||'未分配'} · ${p.status}${p.opinion?' · '+p.opinion:''}`"/></el-steps></el-card></div>
<el-card class="section-card"><template #header>审批历史</template><el-table :data="data.history"><el-table-column prop="action" label="动作"/><el-table-column prop="actorName" label="操作人"/><el-table-column prop="nodeName" label="节点"/><el-table-column prop="opinion" label="意见"/><el-table-column prop="resultStatus" label="结果"/><el-table-column label="时间"><template #default="s">{{format(s.row.createdAt)}}</template></el-table-column></el-table></el-card>
<el-card v-if="activeTask" class="section-card"><template #header>处理当前待办</template><el-input v-model="comment" type="textarea" :rows="3" maxlength="1000" show-word-limit placeholder="填写审批意见"/><div class="actions"><el-button type="danger" :loading="acting" @click="act('REJECT')">驳回</el-button><el-button type="primary" :loading="acting" @click="act('APPROVE')">通过</el-button></div></el-card></template></section></template>
