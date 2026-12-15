<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ElButton, ElCard, ElInput, ElMessage, ElOption, ElPagination, ElSelect,
  ElTable, ElTableColumn, ElTag,
} from 'element-plus'
import {
  listRoles, listUsers, templateDepartments,
  type AdminDepartment, type AdminRole, type AdminUser,
} from '@/api/admin'
import { readableHttpError } from '@/api/http'

const router = useRouter()
const items = ref<AdminUser[]>([])
const departments = ref<AdminDepartment[]>([])
const roles = ref<AdminRole[]>([])
const total = ref(0)
const busy = ref(false)
const query = reactive({ status: '', departmentId: undefined as number | undefined, roleKey: '', keyword: '', page: 0, size: 20 })

async function load(): Promise<void> {
  busy.value = true
  try {
    const params: Record<string, unknown> = { ...query }
    if (!query.status) delete params.status
    if (query.departmentId == null) delete params.departmentId
    if (!query.roleKey) delete params.roleKey
    if (!query.keyword.trim()) delete params.keyword
    const result = await listUsers(params)
    items.value = result.items
    total.value = result.total
  } catch (error) {
    ElMessage.error(readableHttpError(error))
  } finally {
    busy.value = false
  }
}

function search(): void {
  query.page = 0
  void load()
}

onMounted(async () => {
  try {
    [departments.value, roles.value] = await Promise.all([templateDepartments(), listRoles()])
  } catch (error) {
    ElMessage.error(readableHttpError(error))
  }
  await load()
})
</script>

<template>
  <section>
    <div class="page-heading"><div><p class="eyebrow">身份管理</p><h1>用户管理</h1></div></div>
    <el-card>
      <div class="toolbar">
        <el-select v-model="query.status" clearable placeholder="全部状态" @change="search">
          <el-option v-for="status in ['PENDING_CONFIRMATION','ACTIVE','DISABLED']" :key="status" :value="status"/>
        </el-select>
        <el-select v-model="query.departmentId" clearable placeholder="全部部门" @change="search">
          <el-option v-for="department in departments" :key="department.id" :label="department.name" :value="department.id"/>
        </el-select>
        <el-select v-model="query.roleKey" clearable placeholder="全部角色" @change="search">
          <el-option v-for="role in roles" :key="role.roleKey" :label="role.displayName" :value="role.roleKey"/>
        </el-select>
        <el-input v-model="query.keyword" placeholder="用户名、姓名或邮箱" clearable @keyup.enter="search"/>
        <el-button type="primary" @click="search">查询</el-button>
      </div>
      <el-table :data="items" v-loading="busy" empty-text="暂无用户">
        <el-table-column prop="username" label="用户名"/>
        <el-table-column prop="fullName" label="姓名"/>
        <el-table-column prop="formalDepartment.name" label="部门"/>
        <el-table-column label="状态"><template #default="scope"><el-tag>{{ scope.row.status }}</el-tag></template></el-table-column>
        <el-table-column label="角色"><template #default="scope">{{ scope.row.roleKeys.join('、') || '—' }}</template></el-table-column>
        <el-table-column label="操作"><template #default="scope"><el-button link type="primary" @click="router.push(`/admin/users/${scope.row.userId}`)">详情</el-button></template></el-table-column>
      </el-table>
      <el-pagination layout="total, prev, pager, next" :total="total" :page-size="query.size" :current-page="query.page+1" @current-change="page=>{query.page=page-1;load()}"/>
    </el-card>
  </section>
</template>

<style scoped>
.toolbar{display:flex;gap:10px;flex-wrap:wrap;margin-bottom:16px}.toolbar .el-select{width:150px}.toolbar .el-input{max-width:280px}.el-pagination{margin-top:16px;justify-content:flex-end}
</style>
