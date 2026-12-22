<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import {
  ElButton,
  ElCard,
  ElDialog,
  ElForm,
  ElFormItem,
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
  createDepartment,
  listDepartments,
  setDepartmentEnabled,
  updateDepartment,
  type AdminDepartment,
  type ManagedDepartment,
} from "@/api/admin";
import { readableHttpError } from "@/api/http";
import {
  requestActionReason,
  showActionFeedback,
} from "@/utils/actionFeedback";

const items = ref<ManagedDepartment[]>([]);
const parentOptions = ref<AdminDepartment[]>([]);
const total = ref(0);
const busy = ref(false);
const saving = ref(false);
const dialogOpen = ref(false);
const editingId = ref<number | null>(null);
const query = reactive({ status: "", keyword: "", page: 0, size: 20 });
const form = reactive({
  departmentCode: "",
  name: "",
  parentId: null as number | null,
  reason: "",
});
const availableParents = computed(() =>
  parentOptions.value.filter((item) => item.id !== editingId.value),
);
const departmentRow = (row: unknown): ManagedDepartment =>
  row as ManagedDepartment;

async function load(): Promise<void> {
  busy.value = true;
  try {
    const params: Record<string, unknown> = { ...query };
    if (!query.status) {
      delete params.status;
    }
    if (!query.keyword.trim()) {
      delete params.keyword;
    }
    const result = await listDepartments(params);
    items.value = result.items;
    total.value = result.total;
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}

async function refreshOptions(): Promise<void> {
  parentOptions.value = await adminDepartmentOptions();
}

function openCreate(): void {
  editingId.value = null;
  Object.assign(form, {
    departmentCode: "",
    name: "",
    parentId: null,
    reason: "",
  });
  dialogOpen.value = true;
}

function openEdit(row: ManagedDepartment): void {
  editingId.value = row.id;
  Object.assign(form, {
    departmentCode: row.departmentCode,
    name: row.name,
    parentId: row.parentId,
    reason: "",
  });
  dialogOpen.value = true;
}

async function save(): Promise<void> {
  if (!form.departmentCode.trim() || !form.name.trim() || !form.reason.trim()) {
    await showActionFeedback("部门编码、名称和修改原因不能为空。", {
      type: "warning",
    });
    return;
  }
  saving.value = true;
  try {
    const body = {
      departmentCode: form.departmentCode.trim(),
      name: form.name.trim(),
      parentId: form.parentId,
      reason: form.reason.trim(),
      idempotencyKey: crypto.randomUUID(),
    };
    if (editingId.value == null) {
      await createDepartment(body);
    } else {
      await updateDepartment(editingId.value, body);
    }
    await showActionFeedback(
      editingId.value == null ? "部门已创建。" : "部门已更新。",
    );
    dialogOpen.value = false;
    await Promise.all([load(), refreshOptions()]);
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    saving.value = false;
  }
}

async function changeState(
  row: ManagedDepartment,
  enabled: boolean,
): Promise<void> {
  try {
    const value = await requestActionReason(
      enabled
        ? "请输入启用原因"
        : "停用前会检查用户、子部门、待处理加入申请和有效审批职责。请输入原因",
      enabled ? "启用部门" : "停用部门",
    );
    if (!value) return;
    await setDepartmentEnabled(row.id, enabled, value);
    await showActionFeedback(enabled ? "部门已启用。" : "部门已停用。");
    await Promise.all([load(), refreshOptions()]);
  } catch (error) {
    if (error !== "cancel" && error !== "close")
      await showActionFeedback(readableHttpError(error), { type: "error" });
  }
}

onMounted(async () => {
  await Promise.all([load(), refreshOptions()]);
});
</script>

<template>
  <section>
    <div class="page-heading">
      <div><h1>部门管理</h1></div>
      <el-button type="primary" @click="openCreate">新建部门</el-button>
    </div>
    <el-card>
      <div class="toolbar">
        <el-select
          v-model="query.status"
          clearable
          placeholder="全部状态"
          @change="
            query.page = 0;
            load();
          "
        >
          <el-option label="启用" value="ACTIVE" /><el-option
            label="停用"
            value="DISABLED"
          />
        </el-select>
        <el-input
          v-model="query.keyword"
          clearable
          placeholder="部门编码或名称"
          @keyup.enter="
            query.page = 0;
            load();
          "
        />
        <el-button
          type="primary"
          @click="
            query.page = 0;
            load();
          "
          >查询</el-button
        >
      </div>
      <el-table :data="items" v-loading="busy" empty-text="暂无部门">
        <el-table-column prop="departmentCode" label="编码" min-width="120" />
        <el-table-column prop="name" label="名称" min-width="140" />
        <el-table-column label="上级部门" min-width="140"
          ><template #default="scope">{{
            scope.row.parentName || "—"
          }}</template></el-table-column
        >
        <el-table-column label="状态" width="100"
          ><template #default="scope"
            ><el-tag
              :type="scope.row.status === 'ACTIVE' ? 'success' : 'info'"
              >{{ scope.row.status === "ACTIVE" ? "启用" : "停用" }}</el-tag
            ></template
          ></el-table-column
        >
        <el-table-column
          prop="assignedUserCount"
          label="关联用户"
          width="100"
        />
        <el-table-column
          prop="activeChildCount"
          label="启用子部门"
          width="110"
        />
        <el-table-column label="操作" width="210">
          <template #default="scope">
            <el-button
              link
              type="primary"
              @click="openEdit(departmentRow(scope.row))"
              >编辑</el-button
            >
            <el-button
              v-if="scope.row.status === 'ACTIVE'"
              link
              type="danger"
              @click="changeState(departmentRow(scope.row), false)"
              >停用</el-button
            >
            <el-button
              v-else
              link
              type="primary"
              @click="changeState(departmentRow(scope.row), true)"
              >启用</el-button
            >
          </template>
        </el-table-column>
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
    </el-card>

    <el-dialog
      v-model="dialogOpen"
      :title="editingId == null ? '新建部门' : '编辑部门'"
      width="520px"
    >
      <el-form label-width="90px">
        <el-form-item label="部门编码"
          ><el-input
            v-model="form.departmentCode"
            maxlength="32"
            placeholder="例如 RND_PLATFORM"
        /></el-form-item>
        <el-form-item label="部门名称"
          ><el-input v-model="form.name" maxlength="100"
        /></el-form-item>
        <el-form-item label="上级部门"
          ><el-select v-model="form.parentId" clearable placeholder="无上级部门"
            ><el-option
              v-for="item in availableParents"
              :key="item.id"
              :label="item.name"
              :value="item.id" /></el-select
        ></el-form-item>
        <el-form-item label="操作原因"
          ><el-input
            v-model="form.reason"
            type="textarea"
            maxlength="1000"
            show-word-limit
        /></el-form-item>
      </el-form>
      <template #footer
        ><el-button @click="dialogOpen = false">取消</el-button
        ><el-button type="primary" :loading="saving" @click="save"
          >保存</el-button
        ></template
      >
    </el-dialog>
  </section>
</template>

<style scoped>
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 16px;
}
.toolbar .el-select {
  width: 150px;
}
.toolbar .el-input {
  max-width: 300px;
}
.el-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
