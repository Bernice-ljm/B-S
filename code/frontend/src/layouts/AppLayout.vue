<script setup lang="ts">
import { DocumentChecked } from '@element-plus/icons-vue'
import { ElBadge,ElButton,ElIcon } from 'element-plus'
import { watch } from 'vue'
import { RouterView,useRouter } from 'vue-router'
import { authState,logout } from '@/api/auth'
import { notificationState,notificationsApi } from '@/api/notifications'
const router=useRouter();async function signOut(){await logout();await router.replace('/login')}
watch(()=>`${authState.user?.userId ?? ''}:${authState.user?.status ?? ''}`,()=>{
  if(authState.user?.status==='ACTIVE')void notificationsApi.refreshUnreadCount().catch(()=>undefined)
  else notificationState.unreadCount=0
},{immediate:true})
</script>
<template>
  <div class="app-shell">
    <header class="app-header">
      <div class="brand"><el-icon :size="22"><DocumentChecked /></el-icon><span>企业审批系统</span></div>
      <nav v-if="authState.user" class="main-nav">
        <template v-if="authState.user.status==='ACTIVE'">
          <router-link to="/applications">我的申请</router-link><router-link to="/tasks/pending">我的待办</router-link><router-link to="/tasks/completed">我的已办</router-link><router-link to="/statistics/me">个人统计</router-link>
          <router-link to="/notifications"><el-badge :value="notificationState.unreadCount" :hidden="notificationState.unreadCount===0" :max="99">通知</el-badge></router-link>
          <template v-if="authState.user.roleKeys.includes('SYSTEM_ADMIN')">
            <router-link to="/admin/identity-reviews">身份审核</router-link><router-link to="/admin/users">用户管理</router-link><router-link to="/admin/departments">部门管理</router-link><router-link to="/admin/workflow-templates">流程模板</router-link><router-link to="/admin/statistics">统计分析</router-link><router-link to="/admin/audit-logs">管理审计</router-link>
          </template>
        </template>
        <router-link to="/profile">个人资料</router-link>
      </nav>
      <div v-if="authState.user" class="user-area"><span>{{authState.user.fullName}}</span><el-button text @click="signOut">退出</el-button></div>
    </header>
    <main :class="['app-main',{'login-main':!authState.user}]"><RouterView /></main>
  </div>
</template>
