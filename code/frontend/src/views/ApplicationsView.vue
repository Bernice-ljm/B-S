<script setup lang="ts">
import { ElAlert, ElButton, ElEmpty, ElSkeleton, ElTable, ElTableColumn } from 'element-plus'
import { onMounted, ref } from 'vue'
import { applicationsApi } from '@/api/applications'
import { readableHttpError } from '@/api/http'
import type { ApplicationSummary } from '@/api/types'
const loading=ref(true), error=ref(''), items=ref<ApplicationSummary[]>([])
const money=(v:number|null)=>v==null?'—':`¥ ${(v/100).toFixed(2)}`
onMounted(async()=>{try{items.value=(await applicationsApi.mine()).items}catch(e){error.value=readableHttpError(e)}finally{loading.value=false}})
</script>
<template><section><div class="page-heading"><div><p class="eyebrow">申请中心</p><h1>我的申请</h1></div><router-link to="/applications/new"><el-button type="primary">新建申请</el-button></router-link></div>
  <el-alert v-if="error" :title="error" type="error" show-icon /><el-skeleton v-else-if="loading" :rows="5" animated />
  <el-empty v-else-if="!items.length" description="暂无申请" />
  <el-table v-else :data="items"><el-table-column prop="applicationNo" label="申请编号" min-width="170"/><el-table-column prop="title" label="标题" min-width="180"/><el-table-column prop="applicationType" label="类型" width="120"/><el-table-column label="金额" width="130"><template #default="s">{{money(s.row.totalAmountMinor)}}</template></el-table-column><el-table-column prop="status" label="状态" width="120"/><el-table-column prop="currentNodeName" label="当前节点" min-width="140"/><el-table-column label="操作" width="90"><template #default="s"><router-link :to="`/applications/${s.row.id}`">详情</router-link></template></el-table-column></el-table>
</section></template>
