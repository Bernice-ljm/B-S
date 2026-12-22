<script setup lang="ts">
import {
  ElButton,
  ElCard,
  ElEmpty,
  ElInput,
  ElOption,
  ElPagination,
  ElSelect,
  ElTag,
  vLoading,
} from "element-plus";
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
  selectedId: number | null;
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
      <el-select
        v-model="query.status"
        aria-label="按模板状态筛选"
        clearable
        placeholder="全部状态…"
      >
        <el-option label="草稿" value="DRAFT" />
        <el-option label="已启用" value="PUBLISHED" />
        <el-option label="已停用" value="DISABLED" />
      </el-select>
      <el-input
        v-model="query.keyword"
        aria-label="按模板名称或编号搜索"
        clearable
        placeholder="名称或模板编号…"
        @keyup.enter="searchFirstPage"
      />
      <el-button @click="searchFirstPage">查询</el-button>
    </div>
    <div v-loading="busy" class="template-items">
      <el-empty v-if="!items.length" :image-size="52" description="暂无模板" />
      <button
        v-for="template in items"
        v-else
        :key="template.id"
        type="button"
        :class="['template-item', { selected: template.id === selectedId }]"
        :aria-pressed="template.id === selectedId"
        @click="emit('select', template)"
      >
        <span class="template-item-main">
          <strong>{{ template.name }}</strong>
          <small>v{{ template.versions[0]?.versionNo ?? "—" }}</small>
        </span>
        <el-tag size="small">{{
          statusLabels[template.status] || template.status
        }}</el-tag>
      </button>
    </div>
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
  top: 84px;
}
.toolbar {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 10px;
  margin-bottom: 16px;
}
.toolbar .el-select { grid-column: 1 / -1; }
.template-items {
  min-height: 120px;
  overflow: hidden;
  border: 1px solid var(--app-line);
  border-radius: 6px;
}
.template-item {
  width: 100%;
  min-width: 0;
  min-height: 58px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 12px;
  border: 0;
  border-bottom: 1px solid var(--app-table-line);
  background: #fff;
  color: var(--app-ink);
  text-align: left;
}
.template-item:last-child { border-bottom: 0; }
.template-item:hover { background: var(--app-table-hover); }
.template-item.selected {
  background: var(--app-primary-soft);
  box-shadow: 3px 0 0 var(--app-primary) inset;
}
.template-item-main { min-width: 0; display: grid; gap: 4px; }
.template-item-main strong {
  overflow: hidden;
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.template-item-main small { color: var(--app-muted); font-size: 11px; }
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
