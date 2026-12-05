<script setup lang="ts">
import {
  ElButton,
  ElCard,
  ElCheckbox,
  ElDatePicker,
  ElForm,
  ElFormItem,
  ElInput,
  ElInputNumber,
  ElMessage,
  ElOption,
  ElRadio,
  ElRadioButton,
  ElRadioGroup,
  ElSelect,
} from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { applicationsApi } from '@/api/applications'
import { readableHttpError } from '@/api/http'
import type { PublishedTemplate } from '@/api/types'
const router=useRouter(), busy=ref(false), kind=ref<'procurement'|'custom'>('procurement'), templates=ref<PublishedTemplate[]>([]), selectedTemplate=ref<number>()
const form=reactive({title:'',remarks:'',reason:'',expectedDate:'',budgetYuan:0,singleSource:false,singleSourceReason:'',items:[{itemName:'',quantity:1,unit:'件',unitPriceYuan:0},{itemName:'',quantity:1,unit:'件',unitPriceYuan:0}],quotes:[{supplierName:'',quoteTotalYuan:0,quotedAt:'',selected:true,selectionReason:''},{supplierName:'',quoteTotalYuan:0,quotedAt:'',selected:false,selectionReason:''}]})
const customValues=reactive<Record<number,string>>({})
const minor=(v:number)=>Math.round(v*100)
onMounted(async()=>{try{templates.value=await applicationsApi.templates()}catch{templates.value=[]}})
function addItem(){form.items.push({itemName:'',quantity:1,unit:'件',unitPriceYuan:0})} function addQuote(){form.quotes.push({supplierName:'',quoteTotalYuan:0,quotedAt:'',selected:false,selectionReason:''})}
async function saveAndSubmit(){
  if(busy.value)return
  busy.value=true
  try{
    let created:{id:number;rowVersion:number}
    if(kind.value==='procurement') created=await applicationsApi.createProcurement({title:form.title,remarks:form.remarks||null,reason:form.reason,expectedDate:form.expectedDate,budgetMinor:minor(form.budgetYuan),singleSource:form.singleSource,singleSourceReason:form.singleSourceReason||null,items:form.items.map(i=>({itemName:i.itemName,quantity:i.quantity,unit:i.unit,unitPriceMinor:minor(i.unitPriceYuan)})),quotes:form.quotes.map(q=>({supplierName:q.supplierName,quoteTotalMinor:minor(q.quoteTotalYuan),quotedAt:q.quotedAt,selected:q.selected,selectionReason:q.selectionReason||null,purchaseUrl:null}))})
    else { const t=templates.value.find(x=>x.templateVersionId===selectedTemplate.value); if(!t) throw new Error('请选择已发布模板'); created=await applicationsApi.createCustom({title:form.title,remarks:form.remarks||null,templateVersionId:t.templateVersionId,totalAmountMinor:0,fields:t.fields.map(f=>({fieldId:f.id,value:customValues[f.id]||null}))}) }
    await applicationsApi.submit(created.id,created.rowVersion); ElMessage.success('申请已提交'); await router.push(`/applications/${created.id}`)
  }catch(e){ElMessage.error(readableHttpError(e) === '请求失败' && e instanceof Error ? e.message : readableHttpError(e))}finally{busy.value=false}
}
</script>
<template><section><div class="page-heading"><div><p class="eyebrow">申请中心</p><h1>新建申请</h1></div></div>
<el-card><el-radio-group v-model="kind"><el-radio-button value="procurement">采购申请</el-radio-button><el-radio-button value="custom">自定义模板</el-radio-button></el-radio-group>
<el-form label-position="top" class="form-grid"><el-form-item label="申请标题" class="span-2"><el-input v-model="form.title" maxlength="200" show-word-limit/></el-form-item><el-form-item label="附加说明" class="span-2"><el-input v-model="form.remarks" type="textarea" maxlength="2000"/></el-form-item>
<template v-if="kind==='procurement'"><el-form-item label="采购原因" class="span-2"><el-input v-model="form.reason" type="textarea"/></el-form-item><el-form-item label="期望日期"><el-date-picker v-model="form.expectedDate" type="date" value-format="YYYY-MM-DD"/></el-form-item><el-form-item label="预算（元）"><el-input-number v-model="form.budgetYuan" :min="0" :precision="2"/></el-form-item><el-form-item><el-checkbox v-model="form.singleSource">单一来源采购</el-checkbox></el-form-item><el-form-item v-if="form.singleSource" label="单一来源说明"><el-input v-model="form.singleSourceReason"/></el-form-item>
<div class="span-2 subheading">采购明细 <el-button text type="primary" @click="addItem">添加一项</el-button></div><div v-for="(i,n) in form.items" :key="n" class="repeat-row span-2"><el-input v-model="i.itemName" placeholder="物品名称"/><el-input-number v-model="i.quantity" :min="0.001" :precision="3"/><el-input v-model="i.unit" placeholder="单位"/><el-input-number v-model="i.unitPriceYuan" :min="0" :precision="2"/></div>
<div class="span-2 subheading">供应商报价 <el-button text type="primary" @click="addQuote">添加报价</el-button></div><div v-for="(q,n) in form.quotes" :key="n" class="repeat-row span-2"><el-input v-model="q.supplierName" placeholder="供应商"/><el-input-number v-model="q.quoteTotalYuan" :min="0" :precision="2"/><el-date-picker v-model="q.quotedAt" type="date" value-format="YYYY-MM-DD"/><el-radio :model-value="q.selected" :value="true" @change="form.quotes.forEach((x,k)=>x.selected=k===n)">选中</el-radio><el-input v-model="q.selectionReason" placeholder="选择说明"/></div></template>
<template v-else><el-form-item label="已发布模板" class="span-2"><el-select v-model="selectedTemplate" placeholder="请选择"><el-option v-for="t in templates" :key="t.templateVersionId" :value="t.templateVersionId" :label="`${t.templateName} v${t.versionNo}`"/></el-select></el-form-item><template v-for="f in templates.find(t=>t.templateVersionId===selectedTemplate)?.fields||[]" :key="f.id"><el-form-item :label="f.label" class="span-2"><el-input v-model="customValues[f.id]" :type="f.dataType==='TEXTAREA'?'textarea':'text'"/></el-form-item></template></template>
<div class="span-2 actions"><el-button type="primary" :loading="busy" @click="saveAndSubmit">保存并提交</el-button></div></el-form></el-card></section></template>
