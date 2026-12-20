<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import {
  ElButton, ElCard, ElDatePicker, ElForm, ElFormItem, ElInput, ElMessage,
  ElOption, ElSelect, ElTable, ElTableColumn,
} from 'element-plus'
import { createDelegation, delegationCandidates, listDelegations, revokeDelegation, type ApprovalDelegation, type DelegationCandidate } from '@/api/workflowBonus'
import { readableHttpError } from '@/api/http'
const items=ref<ApprovalDelegation[]>([]),candidates=ref<DelegationCandidate[]>([]),busy=ref(false)
const form=reactive({delegateId:null as number|null,startsAt:'',endsAt:'',reason:''})
async function load(){busy.value=true;try{[items.value,candidates.value]=await Promise.all([listDelegations(),delegationCandidates()])}catch(e){ElMessage.error(readableHttpError(e))}finally{busy.value=false}}
async function create(){if(!form.delegateId||!form.startsAt||!form.endsAt||!form.reason.trim()){ElMessage.warning('请完整填写委托信息');return}busy.value=true;try{await createDelegation({delegateId:form.delegateId,startsAt:new Date(form.startsAt).toISOString(),endsAt:new Date(form.endsAt).toISOString(),reason:form.reason.trim()});ElMessage.success('审批委托已创建');await load()}catch(e){ElMessage.error(readableHttpError(e))}finally{busy.value=false}}
async function revoke(id:number){const reason=window.prompt('请输入撤销原因');if(!reason?.trim())return;busy.value=true;try{await revokeDelegation(id,reason.trim());ElMessage.success('审批委托已撤销');await load()}catch(e){ElMessage.error(readableHttpError(e))}finally{busy.value=false}}
onMounted(load)
</script>
<template><section><div class="page-heading"><div><p class="eyebrow">审批协作</p><h1>审批委托</h1><p>仅可委托给本部门当前有效审批人；代理审批会保留原责任人与实际操作人审计记录。</p></div></div>
<el-card><el-form label-position="top"><div class="grid"><el-form-item label="代理审批人"><el-select v-model="form.delegateId" filterable><el-option v-for="u in candidates" :key="u.userId" :value="u.userId" :label="`${u.fullName} (${u.username})`"/></el-select></el-form-item><el-form-item label="开始时间"><el-date-picker v-model="form.startsAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss"/></el-form-item><el-form-item label="结束时间"><el-date-picker v-model="form.endsAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss"/></el-form-item><el-form-item label="委托原因"><el-input v-model="form.reason" maxlength="1000"/></el-form-item></div><el-button type="primary" :loading="busy" @click="create">创建委托</el-button></el-form></el-card>
<el-card class="list"><el-table :data="items" v-loading="busy"><el-table-column prop="delegateId" label="代理人 ID"/><el-table-column prop="startsAt" label="开始"/><el-table-column prop="endsAt" label="结束"/><el-table-column prop="status" label="状态"/><el-table-column prop="reason" label="原因"/><el-table-column label="操作"><template #default="s"><el-button v-if="s?.row?.status==='ACTIVE'" type="danger" link @click="revoke(s.row.id)">撤销</el-button></template></el-table-column></el-table></el-card></section></template>
<style scoped>.grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 16px}.grid :deep(.el-select),.grid :deep(.el-date-editor){width:100%}.list{margin-top:18px}@media(max-width:720px){.grid{grid-template-columns:1fr}}</style>
