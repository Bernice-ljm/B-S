<script setup lang="ts">
import type { WorkflowTemplate } from "@/api/admin";

interface TemplateQuery {
  status: string;
  keyword: string;
  page: number;
  size: number;
}

const query = defineModel<TemplateQuery>("query", { required: true });

defineProps<{
  items: WorkflowTemplate[];
  total: number;
  busy: boolean;
  statusLabels: Record<string, string>;
}>();

const emit = defineEmits<{
  search: [];
  select: [template: WorkflowTemplate];
}>();

function searchFirstPage() {
  query.value.page = 0;
  emit("search");
}

function changePage(page: number) {
  query.value.page = page - 1;
  emit("search");
}
</script>

<template>
  <el-card class="template-list">
    <div class="toolbar">
      <el-select v-model="query.status" clearable placeholder="全部状态">
        <el-option label="草稿" value="DRAFT" />
        <el-option label="已启用" value="PUBLISHED" />
        <el-option label="已停用" value="DISABLED" />
      </el-select>
      <el-input
        v-model="query.keyword"
        clearable
        placeholder="名称或模板编号"
        @keyup.enter="searchFirstPage"
      />
      <el-button @click="searchFirstPage">查询</el-button>
    </div>
    <el-table
      :data="items"
      v-loading="busy"
      highlight-current-row
      @row-click="emit('select', $event)"
    >
      <el-table-column prop="name" label="模板" min-width="140" />
      <el-table-column label="版本" width="78">
        <template #default="scope">
          v{{ scope.row.versions[0]?.versionNo ?? "—" }}
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="scope">
          <el-tag>{{ statusLabels[scope.row.status] || scope.row.status }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      layout="total, prev, pager, next"
      :total="total"
      :page-size="query.size"
      :current-page="query.page + 1"
      @current-change="changePage"
    />
  </el-card>
</template>

<style scoped>
.template-list {
  position: sticky;
  top: 20px;
}
.toolbar {
  display: grid;
  grid-template-columns: minmax(116px, 0.7fr) minmax(150px, 1.3fr) auto;
  gap: 10px;
  margin-bottom: 16px;
}
.template-list :deep(.el-pagination) {
  margin-top: 18px;
  justify-content: center;
}
@media (max-width: 900px) {
  .template-list {
    position: static;
  }
}
</style>
