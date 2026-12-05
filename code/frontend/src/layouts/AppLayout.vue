<script setup lang="ts">
import { DocumentChecked } from '@element-plus/icons-vue'
import { ElButton, ElIcon } from 'element-plus'
import { RouterView } from 'vue-router'
import { useRouter } from 'vue-router'
import { authState, logout } from '@/api/auth'
const router=useRouter()
async function signOut(){await logout();await router.replace('/login')}
</script>

<template>
  <div class="app-shell">
    <header class="app-header">
      <div class="brand">
        <el-icon :size="22" aria-hidden="true"><DocumentChecked /></el-icon>
        <span>企业审批系统</span>
      </div>
      <nav v-if="authState.user" class="main-nav"><router-link to="/applications">我的申请</router-link><router-link to="/tasks">审批待办</router-link></nav>
      <div v-if="authState.user" class="user-area"><span>{{authState.user.fullName}}</span><el-button text @click="signOut">退出</el-button></div>
    </header>
    <main :class="['app-main', { 'login-main': !authState.user }]">
      <RouterView />
    </main>
  </div>
</template>
