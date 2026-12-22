<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import {
  ElButton,
  ElInput,
  ElOption,
  ElPagination,
  ElSelect,
  ElTable,
  ElTableColumn,
  ElTag,
} from "element-plus";
import {
  adminDepartmentOptions,
  listRoles,
  listUsers,
  type AdminDepartment,
  type AdminRole,
  type AdminUser,
} from "@/api/admin";
import { readableHttpError } from "@/api/http";
import { showActionFeedback } from "@/utils/actionFeedback";
import { displayLabel, statusTagType } from "@/utils/displayLabels";
const items = ref<AdminUser[]>([]),
  departments = ref<AdminDepartment[]>([]),
  roles = ref<AdminRole[]>([]),
  total = ref(0),
  busy = ref(false);
const query = reactive({
  status: "",
  departmentId: undefined as number | undefined,
  roleKey: "",
  keyword: "",
  page: 0,
  size: 20,
});
async function load() {
  busy.value = true;
  try {
    const params: Record<string, unknown> = { ...query };
    if (!query.status) delete params.status;
    if (query.departmentId == null) delete params.departmentId;
    if (!query.roleKey) delete params.roleKey;
    if (!query.keyword.trim()) delete params.keyword;
    const result = await listUsers(params);
    items.value = result.items;
    total.value = result.total;
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}
function search() {
  query.page = 0;
  void load();
}
onMounted(async () => {
  try {
    [departments.value, roles.value] = await Promise.all([
      adminDepartmentOptions(),
      listRoles(),
    ]);
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  }
  await load();
});
</script>
<template>
  <section>
    <div class="page-heading">
      <div><h1>用户管理</h1></div>
    </div>
    <div class="user-toolbar">
      <el-select
        v-model="query.status"
        clearable
        placeholder="全部状态"
        @change="search"
        ><el-option
          v-for="status in ['PENDING_CONFIRMATION', 'ACTIVE', 'DISABLED']"
          :key="status"
          :label="displayLabel(status)"
          :value="status"
      /></el-select>
      <el-select
        v-model="query.departmentId"
        clearable
        placeholder="全部部门"
        @change="search"
        ><el-option
          v-for="department in departments"
          :key="department.id"
          :label="department.name"
          :value="department.id"
      /></el-select>
      <el-select
        v-model="query.roleKey"
        clearable
        placeholder="全部角色"
        @change="search"
        ><el-option
          v-for="role in roles"
          :key="role.roleKey"
          :label="role.displayName || displayLabel(role.roleKey)"
          :value="role.roleKey"
      /></el-select>
      <el-input
        v-model="query.keyword"
        placeholder="用户名、姓名或邮箱"
        clearable
        @keyup.enter="search"
      /><el-button type="primary" @click="search">查询</el-button>
    </div>
    <el-table :data="items" v-loading="busy" empty-text="暂无用户">
      <el-table-column
        prop="fullName"
        label="姓名"
        min-width="110"
      /><el-table-column prop="username" label="用户名" min-width="130" />
      <el-table-column label="部门" min-width="140"
        ><template #default="scope">{{
          scope.row.formalDepartment?.name || "尚未分配"
        }}</template></el-table-column
      >
      <el-table-column label="状态" width="112"
        ><template #default="scope"
          ><el-tag :type="statusTagType(scope.row.status)">{{
            displayLabel(scope.row.status)
          }}</el-tag></template
        ></el-table-column
      >
      <el-table-column label="角色" min-width="230"
        ><template #default="scope"
          ><div class="role-list">
            <el-tag
              v-for="role in scope.row.roleKeys.slice(0, 2)"
              :key="role"
              effect="plain"
              >{{ displayLabel(role) }}</el-tag
            ><span v-if="scope.row.roleKeys.length > 2" class="more-roles"
              >+{{ scope.row.roleKeys.length - 2 }}</span
            ><span v-if="!scope.row.roleKeys.length">—</span>
          </div></template
        ></el-table-column
      >
      <el-table-column label="操作" width="80"
        ><template #default="scope"
          ><router-link
            class="table-action-link"
            :to="{
              name: 'admin-user-detail',
              params: { id: scope.row.userId },
            }"
            >详情</router-link
          ></template
        ></el-table-column
      >
    </el-table>
    <el-pagination
      layout="total, prev, pager, next"
      :total="total"
      :page-size="query.size"
      :current-page="query.page + 1"
      @current-change="
        (page) => {
          query.page = page - 1;
          load();
        }
      "
    />
  </section>
</template>
<style scoped>
.user-toolbar {
  display: grid;
  grid-template-columns: 140px 160px 170px minmax(220px, 1fr) auto;
  gap: 10px;
  margin-bottom: 16px;
}
.role-list {
  display: flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}
.more-roles {
  color: #667982;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}
.el-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
@media (max-width: 900px) {
  .user-toolbar {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .user-toolbar .el-button {
    width: 100%;
  }
}
@media (max-width: 560px) {
  .user-toolbar {
    grid-template-columns: 1fr;
  }
}
</style>
