<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import {
  ElButton,
  ElCard,
  ElDatePicker,
  ElForm,
  ElFormItem,
  ElInput,
  ElOption,
  ElSelect,
  ElTable,
  ElTableColumn,
} from "element-plus";
import {
  createDelegation,
  delegationCandidates,
  listDelegations,
  revokeDelegation,
  type ApprovalDelegation,
  type DelegationCandidate,
} from "@/api/workflowBonus";
import { readableHttpError } from "@/api/http";
import {
  confirmAction,
  requestActionReason,
  showActionFeedback,
} from "@/utils/actionFeedback";
import {
  displayLabel,
  formatDateTime,
  statusTagType,
} from "@/utils/displayLabels";
const items = ref<ApprovalDelegation[]>([]),
  candidates = ref<DelegationCandidate[]>([]),
  busy = ref(false);
const form = reactive({
  delegateId: null as number | null,
  startsAt: "",
  endsAt: "",
  reason: "",
});
async function load() {
  busy.value = true;
  try {
    [items.value, candidates.value] = await Promise.all([
      listDelegations(),
      delegationCandidates(),
    ]);
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  } finally {
    busy.value = false;
  }
}
async function create() {
  if (
    !form.delegateId ||
    !form.startsAt ||
    !form.endsAt ||
    !form.reason.trim()
  ) {
    await showActionFeedback("请完整填写委托信息。", { type: "warning" });
    return;
  }
  if (
    !(await confirmAction(
      "确认按当前人员、时间范围和原因创建审批委托？",
      "创建审批委托",
      "info",
    ))
  )
    return;
  busy.value = true;
  try {
    await createDelegation({
      delegateId: form.delegateId,
      startsAt: new Date(form.startsAt).toISOString(),
      endsAt: new Date(form.endsAt).toISOString(),
      reason: form.reason.trim(),
    });
    await showActionFeedback("审批委托已创建。");
    await load();
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  } finally {
    busy.value = false;
  }
}
async function revoke(id: number) {
  const reason = await requestActionReason(
    "撤销后，尚未完成的代理关系将失效。请填写撤销原因。",
    "撤销审批委托",
  );
  if (!reason) return;
  busy.value = true;
  try {
    await revokeDelegation(id, reason);
    await showActionFeedback("审批委托已撤销。");
    await load();
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  } finally {
    busy.value = false;
  }
}
onMounted(load);
function delegateName(id: number) {
  const candidate = candidates.value.find((item) => item.userId === id);
  return candidate
    ? `${candidate.fullName}（${candidate.username}）`
    : `用户 #${id}`;
}
</script>
<template>
  <section>
    <div class="page-heading">
      <div><h1>审批委托</h1></div>
    </div>
    <el-card class="delegation-card">
      <div class="card-intro"><h2>创建委托</h2></div>
      <el-form label-position="top" class="floating-form" @submit.prevent="create">
        <div class="grid">
          <el-form-item label="代理审批人"
            ><el-select
              v-model="form.delegateId"
              filterable
              placeholder="选择本部门审批人"
              ><el-option
                v-for="u in candidates"
                :key="u.userId"
                :value="u.userId"
                :label="`${u.fullName} (${u.username})`" /></el-select
          ></el-form-item>
          <el-form-item label="开始时间"
            ><el-date-picker
              v-model="form.startsAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              placeholder="选择开始时间"
          /></el-form-item>
          <el-form-item label="结束时间"
            ><el-date-picker
              v-model="form.endsAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              placeholder="选择结束时间"
          /></el-form-item>
          <el-form-item label="委托原因"
            ><el-input
              v-model="form.reason"
              maxlength="1000"
              placeholder="简要说明委托原因…"
          /></el-form-item>
        </div>
        <div class="form-actions">
          <el-button type="primary" native-type="submit" :loading="busy"
            >创建委托</el-button
          >
        </div>
      </el-form>
    </el-card>
    <div class="list">
      <div class="list-heading">
        <h2>委托记录</h2>
        <span>{{ items.length }} 条</span>
      </div>
      <el-table :data="items" v-loading="busy" empty-text="暂无委托记录"
        ><el-table-column label="代理审批人" min-width="180"
          ><template #default="s">{{
            delegateName(s.row.delegateId)
          }}</template></el-table-column
        ><el-table-column label="开始" width="176"
          ><template #default="s">{{
            formatDateTime(s.row.startsAt)
          }}</template></el-table-column
        ><el-table-column label="结束" width="176"
          ><template #default="s">{{
            formatDateTime(s.row.endsAt)
          }}</template></el-table-column
        ><el-table-column label="状态" width="100"
          ><template #default="s"
            ><el-tag :type="statusTagType(s.row.status)">{{
              displayLabel(s.row.status)
            }}</el-tag></template
          ></el-table-column
        ><el-table-column
          prop="reason"
          label="原因"
          min-width="160"
          show-overflow-tooltip
        /><el-table-column label="操作" width="80"
          ><template #default="s"
            ><el-button
              v-if="s?.row?.status === 'ACTIVE'"
              type="danger"
              link
              @click="revoke(s.row.id)"
              >撤销</el-button
            ></template
          ></el-table-column
        ></el-table
      >
    </div>
  </section>
</template>
<style scoped>
.delegation-card :deep(.el-card__body) {
  padding: 24px 26px;
}
.card-intro {
  margin-bottom: 20px;
}
.card-intro h2,
.list-heading h2 {
  margin: 0;
  font-size: 18px;
}
.grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 2px 24px;
}
.grid :deep(.el-select),
.grid :deep(.el-date-editor) {
  width: 100%;
}
.form-actions {
  display: flex;
  justify-content: flex-end;
  padding-top: 4px;
}
.list {
  margin-top: 28px;
}
.list-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.list-heading span {
  color: #71828d;
  font-size: 13px;
}
@media (max-width: 720px) {
  .delegation-card :deep(.el-card__body) {
    padding: 20px 16px;
  }
  .grid {
    grid-template-columns: 1fr;
  }
  .form-actions .el-button {
    width: 100%;
  }
}
</style>
