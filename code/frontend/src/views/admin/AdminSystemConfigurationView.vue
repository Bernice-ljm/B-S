<script setup lang="ts">
import { ElAlert,ElButton,ElCard,ElForm,ElFormItem,ElInput,ElInputNumber,ElMessage,ElSwitch } from 'element-plus'
import { onMounted,reactive,ref } from 'vue'
import { getSystemConfiguration,updateSystemConfiguration } from '@/api/admin'
import { readableHttpError } from '@/api/http'

const loading=ref(false),saving=ref(false)
const form=reactive({organizationName:'',registrationEnabled:true,maxAttachmentsPerApplication:20,maxAttachmentsPerExpense:5,maxAttachmentTotalMb:50,reason:''})
async function load(){loading.value=true;try{const value=await getSystemConfiguration();Object.assign(form,{organizationName:value.organizationName,registrationEnabled:value.registrationEnabled,maxAttachmentsPerApplication:value.maxAttachmentsPerApplication,maxAttachmentsPerExpense:value.maxAttachmentsPerExpense,maxAttachmentTotalMb:Math.round(value.maxAttachmentTotalBytes/1024/1024),reason:''})}catch(e){ElMessage.error(readableHttpError(e))}finally{loading.value=false}}
async function save(){if(!form.reason.trim())return ElMessage.warning('请填写配置变更原因');saving.value=true;try{const value=await updateSystemConfiguration({organizationName:form.organizationName,registrationEnabled:form.registrationEnabled,maxAttachmentsPerApplication:form.maxAttachmentsPerApplication,maxAttachmentsPerExpense:form.maxAttachmentsPerExpense,maxAttachmentTotalBytes:form.maxAttachmentTotalMb*1024*1024,reason:form.reason.trim()});Object.assign(form,{...value,maxAttachmentTotalMb:Math.round(value.maxAttachmentTotalBytes/1024/1024),reason:''});ElMessage.success('系统配置已保存并记录审计日志')}catch(e){ElMessage.error(readableHttpError(e))}finally{saving.value=false}}
onMounted(load)
</script>
<template>
  <el-card v-loading="loading" class="admin-page">
    <template #header><h1>系统配置</h1></template>
    <el-alert title="配置修改会立即影响注册与新附件绑定，并永久记录在管理审计中。已有申请和附件不会被删除。" type="info" :closable="false" show-icon />
    <el-form label-position="top" class="configuration-form" @submit.prevent="save">
      <el-form-item label="组织名称"><el-input v-model="form.organizationName" maxlength="100" /></el-form-item>
      <el-form-item label="开放新用户注册"><el-switch v-model="form.registrationEnabled" /></el-form-item>
      <el-form-item label="每张申请最多附件数"><el-input-number v-model="form.maxAttachmentsPerApplication" :min="1" :max="100" /></el-form-item>
      <el-form-item label="每条报销费用最多票据数"><el-input-number v-model="form.maxAttachmentsPerExpense" :min="1" :max="form.maxAttachmentsPerApplication" /></el-form-item>
      <el-form-item label="每张申请附件累计上限（MB）"><el-input-number v-model="form.maxAttachmentTotalMb" :min="10" :max="1024" /></el-form-item>
      <el-form-item label="变更原因"><el-input v-model="form.reason" type="textarea" maxlength="1000" show-word-limit placeholder="必填，用于审计追踪" /></el-form-item>
      <el-button type="primary" native-type="submit" :loading="saving">保存配置</el-button>
    </el-form>
  </el-card>
</template>
<style scoped>.admin-page{max-width:900px;margin:auto}.admin-page h1{margin:0}.configuration-form{margin-top:20px;display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 24px}.configuration-form .el-form-item:last-of-type{grid-column:1/-1}@media(max-width:700px){.configuration-form{grid-template-columns:1fr}}</style>
