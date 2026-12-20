<script setup lang="ts">
import { DocumentChecked } from '@element-plus/icons-vue'
import { ElBadge,ElButton,ElIcon,ElNotification } from 'element-plus'
import { onUnmounted,watch } from 'vue'
import { RouterView,useRouter } from 'vue-router'
import { authState,logout } from '@/api/auth'
import { notificationState,notificationsApi } from '@/api/notifications'
import { NotificationPollingController } from '@/notifications/notificationPolling'
const router=useRouter();async function signOut(){polling.stop();await logout();await router.replace('/login')}
const polling=new NotificationPollingController({
  fetchUnreadCount:notificationsApi.refreshUnreadCount,
  isEligible:()=>authState.user?.status==='ACTIVE',
  isVisible:()=>document.visibilityState==='visible',
  onIncrease:(increase)=>ElNotification({
    title:'审批进度有新变化',
    message:`新增 ${increase} 条未读通知，点击查看`,
    type:'info',duration:7000,customClass:'polling-notification-change',
    onClick:()=>void router.push('/notifications'),
  }),
})
watch(()=>`${authState.user?.userId ?? ''}:${authState.user?.status ?? ''}`,()=>{
  if(authState.user?.status==='ACTIVE')polling.start(String(authState.user.userId))
  else {polling.stop();notificationState.unreadCount=0}
},{immediate:true})
const handleVisibilityChange=()=>polling.handleVisibilityChange()
document.addEventListener('visibilitychange',handleVisibilityChange)
onUnmounted(()=>{document.removeEventListener('visibilitychange',handleVisibilityChange);polling.dispose()})
</script>
<template>
  <div class="app-shell">
    <header class="app-header">
      <div class="brand"><el-icon :size="22"><DocumentChecked /></el-icon><span>企业审批系统</span></div>
      <nav v-if="authState.user" class="main-nav">
        <template v-if="authState.user.status==='ACTIVE'">
          <router-link to="/workflow/delegations">审批委托</router-link>
          <router-link to="/applications">我的申请</router-link><router-link to="/tasks/pending">我的待办</router-link><router-link to="/tasks/completed">我的已办</router-link><router-link to="/statistics/me">个人统计</router-link>
          <router-link v-if="authState.user.roleKeys.includes('DEPARTMENT_MANAGER')" to="/statistics/department">部门统计</router-link>
          <router-link to="/notifications"><el-badge :value="notificationState.unreadCount" :hidden="notificationState.unreadCount===0" :max="99">通知</el-badge></router-link>
          <template v-if="authState.user.roleKeys.includes('SYSTEM_ADMIN')">
            <router-link to="/admin/identity-reviews">身份审核</router-link><router-link to="/admin/users">用户管理</router-link><router-link to="/admin/departments">部门管理</router-link><router-link to="/admin/workflow-templates">流程模板</router-link><router-link to="/admin/statistics">统计分析</router-link><router-link to="/admin/system-configuration">系统配置</router-link><router-link to="/admin/audit-logs">管理审计</router-link>
          </template>
        </template>
        <router-link to="/profile">个人资料</router-link>
      </nav>
      <div v-if="authState.user" class="user-area"><span>{{authState.user.fullName}}</span><el-button text @click="signOut">退出</el-button></div>
    </header>
    <main :class="['app-main',{'login-main':!authState.user}]"><RouterView /></main>
  </div>
</template>
