<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import {
  ElButton,
  ElInput,
  ElPagination,
  ElTable,
  ElTableColumn,
  ElTag,
} from "element-plus";
import { listAudits, type AuditLog } from "@/api/admin";
import { readableHttpError } from "@/api/http";
import { showActionFeedback } from "@/utils/actionFeedback";
import { displayLabel, formatDateTime } from "@/utils/displayLabels";
const items = ref<AuditLog[]>([]),
  total = ref(0),
  busy = ref(false);
const query = reactive({ operationId: "", action: "", page: 0, size: 20 });
async function load() {
  busy.value = true;
  try {
    const params: Record<string, unknown> = { ...query };
    if (!query.operationId.trim()) delete params.operationId;
    if (!query.action.trim()) delete params.action;
    const result = await listAudits(params);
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
function actor(log: Pick<AuditLog, "actorLabel" | "actorId" | "actorKind">) {
  return (
    log.actorLabel ||
    (log.actorId ? `用户 #${log.actorId}` : displayLabel(log.actorKind))
  );
}
function target(log: Pick<AuditLog, "targetType" | "targetId">) {
  return `${displayLabel(log.targetType)} #${log.targetId}`;
}
onMounted(load);
</script>
<template>
  <section>
    <div class="page-heading">
      <div><h1>管理审计</h1></div>
    </div>
    <div class="audit-toolbar">
      <el-input
        v-model="query.operationId"
        placeholder="操作编号"
        clearable
        @keyup.enter="search"
      /><el-input
        v-model="query.action"
        placeholder="操作类型"
        clearable
        @keyup.enter="search"
      /><el-button type="primary" @click="search">查询</el-button>
    </div>
    <el-table :data="items" v-loading="busy" empty-text="暂无审计记录">
      <el-table-column label="时间" width="176"
        ><template #default="scope">{{
          formatDateTime(scope.row.createdAt)
        }}</template></el-table-column
      >
      <el-table-column label="操作" min-width="150"
        ><template #default="scope"
          ><el-tag effect="plain">{{
            displayLabel(scope.row.action)
          }}</el-tag></template
        ></el-table-column
      >
      <el-table-column label="操作者" min-width="150"
        ><template #default="scope">{{
          actor(scope.row as AuditLog)
        }}</template></el-table-column
      >
      <el-table-column label="对象" min-width="140"
        ><template #default="scope">{{
          target(scope.row as AuditLog)
        }}</template></el-table-column
      >
      <el-table-column label="原因" min-width="190" show-overflow-tooltip
        ><template #default="scope">{{
          scope.row.reason || "—"
        }}</template></el-table-column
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
.audit-toolbar {
  display: grid;
  grid-template-columns: minmax(180px, 260px) minmax(180px, 260px) auto;
  gap: 10px;
  margin-bottom: 16px;
}
.audit-toolbar .el-button {
  justify-self: start;
}
.el-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
@media (max-width: 700px) {
  .audit-toolbar {
    grid-template-columns: 1fr;
  }
  .audit-toolbar .el-button {
    width: 100%;
  }
}
</style>
