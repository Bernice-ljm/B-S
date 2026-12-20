<script setup lang="ts">
import { ElButton,ElCard,ElForm,ElFormItem,ElInput,ElMessage,ElOption,ElSelect } from 'element-plus'
import { computed,onMounted,reactive,ref } from 'vue'
import { register,registrationOptions } from '@/api/auth'
import type { DepartmentSummary,UserSession } from '@/api/types'
import { readableHttpError } from '@/api/http'

const departments=ref<DepartmentSummary[]>([]),busy=ref(false),result=ref<UserSession|null>(null)
const form=reactive({username:'',fullName:'',email:'',password:'',confirmPassword:'',requestedDepartmentId:undefined as number|undefined})
const usernamePattern=/^[a-z0-9][a-z0-9._-]{2,63}$/
const emailPattern=/^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$/
const passwordBytes=computed(()=>new TextEncoder().encode(form.password).length)

onMounted(async()=>{try{departments.value=await registrationOptions()}catch(e){ElMessage.error(readableHttpError(e))}})

async function submit(){
  const username=form.username.trim().toLowerCase(),email=form.email.trim().toLowerCase()
  if(!username||!form.fullName.trim()||!email||!form.password||!form.requestedDepartmentId)return ElMessage.warning('请完整填写注册信息')
  if(!usernamePattern.test(username))return ElMessage.warning('用户名须为 3–64 位小写字母、数字、点、下划线或连字符，并以字母或数字开头')
  if(email.length>254||!emailPattern.test(email))return ElMessage.warning('请输入有效的邮箱地址')
  if(form.password.length<8||form.password.length>72||passwordBytes.value>72)return ElMessage.warning('密码须为 8–72 个字符，UTF-8 编码后不能超过 72 字节')
  if(form.password!==form.confirmPassword)return ElMessage.warning('两次输入的密码不一致')
  busy.value=true
  try{result.value=await register({username,fullName:form.fullName.trim(),email,password:form.password,requestedDepartmentId:form.requestedDepartmentId})}
  catch(e){ElMessage.error(readableHttpError(e))}finally{busy.value=false}
}
</script>
<template>
  <div class="login-page">
    <el-card v-if="!result" class="login-card"><div class="login-intro"><p class="eyebrow">企业审批系统</p><h1>注册账号</h1><p class="muted">提交后账号进入待确认状态，部门意向需由管理员审核。</p></div>
      <el-form class="login-form" label-position="top" @submit.prevent="submit">
        <el-form-item label="用户名"><el-input v-model="form.username" maxlength="64" placeholder="3–64 位小写字母、数字、点、下划线或连字符" /></el-form-item>
        <el-form-item label="姓名"><el-input v-model="form.fullName" maxlength="100" /></el-form-item>
        <el-form-item label="邮箱"><el-input v-model="form.email" type="email" maxlength="254" /></el-form-item>
        <el-form-item label="申请部门"><el-select v-model="form.requestedDepartmentId" class="full-button"><el-option v-for="d in departments" :key="d.id" :label="d.name" :value="d.id" /></el-select></el-form-item>
        <el-form-item label="密码"><el-input v-model="form.password" type="password" maxlength="72" show-password placeholder="至少 8 个字符" /></el-form-item>
        <el-form-item label="确认密码"><el-input v-model="form.confirmPassword" type="password" maxlength="72" show-password /></el-form-item>
        <el-button type="primary" native-type="submit" :loading="busy" class="full-button">提交注册</el-button>
      </el-form><p class="login-footer muted"><router-link to="/login">返回登录</router-link></p>
    </el-card>
    <el-card v-else class="login-card"><div class="login-intro"><p class="eyebrow">PENDING_CONFIRMATION</p><h1>注册已提交</h1><p class="muted">账号正在等待管理员确认，当前不能发起申请。你可以登录查看处理状态。</p></div><router-link to="/login"><el-button type="primary" class="full-button">前往登录</el-button></router-link></el-card>
  </div>
</template>
