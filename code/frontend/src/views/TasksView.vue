<script setup lang="ts">
import { ElAlert, ElEmpty, ElSkeleton, ElTable, ElTableColumn } from 'element-plus'
import { onMounted, ref } from 'vue'
import { applicationsApi } from '@/api/applications'
import { readableHttpError } from '@/api/http'
import type { PendingTask } from '@/api/types'
const loading=ref(true), error=ref(''), items=ref<PendingTask[]>([])
onMounted(async()=>{try{items.value=(await applicationsApi.pending()).items}catch(e){error.value=readableHttpError(e)}finally{loading.value=false}})
</script>
<template><section><div class="page-heading"><div><p class="eyebrow">审批工作台</p><h1>我的待办</h1></div></div><el-alert v-if="error" :title="error" type="error"/><el-skeleton v-else-if="loading" :rows="5" animated/><el-empty v-else-if="!items.length" description="当前没有待审批任务"/><el-table v-else :data="items"><el-table-column prop="applicationNo" label="申请编号" min-width="170"/><el-table-column prop="title" label="申请摘要" min-width="200"/><el-table-column prop="applicationType" label="类型"/><el-table-column prop="nodeName" label="当前节点"/><el-table-column prop="submittedAt" label="提交时间" min-width="170"/><el-table-column label="操作"><template #default="s"><router-link :to="`/applications/${s.row.applicationId}`">查看并处理</router-link></template></el-table-column></el-table></section></template>
