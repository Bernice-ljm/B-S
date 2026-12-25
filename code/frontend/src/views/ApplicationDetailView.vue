<script setup lang="ts">
import {
  ElAlert,
  ElButton,
  ElCard,
  ElDescriptions,
  ElDescriptionsItem,
  ElInput,
  ElLink,
  ElSkeleton,
  ElStep,
  ElSteps,
  ElTable,
  ElTableColumn,
  ElTag,
} from "element-plus";
import { computed, onMounted, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { applicationsApi } from "@/api/applications";
import { attachmentsApi } from "@/api/applications";
import { authState } from "@/api/auth";
import { refreshActionQueues } from "@/api/actionQueues";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";
import type { ApplicationDetails, ExpenseType, ProgressItem } from "@/api/types";
import { expenseLabels, readProcurementRemarks } from "@/utils/applicationCategories";

const route = useRoute();
const router = useRouter();
const data = ref<ApplicationDetails>();
const procurementNotes = computed(() =>
  data.value?.procurement ? readProcurementRemarks(data.value.remarks ?? "") : null,
);

function expenseLabel(row: { expenseType: ExpenseType }) {
  return expenseLabels[row.expenseType] ?? "其他";
}
const loading = ref(true);
const error = ref("");
const acting = ref(false);
const comment = ref("");
const activeTask = computed(() =>
  data.value?.progress.find(
    (item) =>
      item.taskStatus === "PENDING" &&
      item.assigneeId === authState.user?.userId,
  ),
);
const nodeProgress = computed(() => {
  const groups = new Map<
    number,
    {
      nodeId: number;
      nodeName: string;
      status: string;
      approvalMode: string;
      participants: ProgressItem[];
    }
  >();
  for (const item of data.value?.progress || []) {
    const group = groups.get(item.nodeId) || {
      nodeId: item.nodeId,
      nodeName: item.nodeName,
      status: item.status,
      approvalMode: item.approvalMode,
      participants: [],
    };
    group.participants.push(item);
    groups.set(item.nodeId, group);
  }
  return [...groups.values()];
});
const modeText = (mode: string) =>
  mode === "ALL"
    ? "会签（全部同意）"
    : mode === "ANY_ONE"
      ? "或签（任一同意）"
      : "单人审批";
const progressDescription = (participants: ProgressItem[]) =>
  participants
    .map((item) => {
      const delegated = item.delegationId
        ? `（由 ${item.initialAssigneeName || "原审批人"} 委托）`
        : "";
      const reminder =
        item.reminderCount > 0 ? `，已催办 ${item.reminderCount} 次` : "";
      const opinion = item.opinion ? `，意见：${item.opinion}` : "";
      return `${item.assigneeName || "未分配"}${delegated}：${item.taskStatus || item.status}${opinion}${reminder}`;
    })
    .join("；");
const isApplicant = computed(
  () => data.value?.applicantId === authState.user?.userId,
);
const terminal = computed(
  () =>
    data.value &&
    ["APPROVED", "REJECTED", "WITHDRAWN"].includes(data.value.status),
);
const statusText: Record<string, string> = {
  DRAFT: "草稿",
  IN_APPROVAL: "审批中",
  APPROVED: "已通过",
  REJECTED: "已驳回",
  WITHDRAWN: "已撤回",
};
const typeText: Record<string, string> = {
  PROCUREMENT: "采购申请",
  TRAVEL: "差旅申请",
  REIMBURSEMENT: "报销申请",
  CUSTOM: "自定义申请",
};
const statusTagType = computed(() => {
  if (data.value?.status === "APPROVED") return "success";
  if (data.value?.status === "REJECTED") return "danger";
  if (data.value?.status === "IN_APPROVAL") return "warning";
  return "info";
});
const generalAttachments = computed(
  () =>
    data.value?.attachments.filter(
      (attachment) =>
        attachment.quoteId == null && attachment.purpose !== "RECEIPT",
    ) || [],
);
const quoteAttachments = (quoteId: number) =>
  data.value?.attachments.filter(
    (attachment) => attachment.quoteId === quoteId,
  ) || [];
const warningReceipt = (attachmentId: number) =>
  data.value?.reimbursement?.expenseItems
    .flatMap((expense) => expense.receipts)
    .find((receipt) => receipt.attachmentId === attachmentId);
const warningReason = (reason: "RECEIPT_NO_MATCH" | "FILE_HASH_MATCH") =>
  reason === "RECEIPT_NO_MATCH"
    ? "票据号码相同"
    : "上传文件字节相同（SHA-256）";
async function downloadAttachment(id: number, name: string) {
  try {
    const blob = await attachmentsApi.download(id);
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = name;
    link.click();
    URL.revokeObjectURL(url);
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  }
}
const money = (value: number | null | undefined) =>
  value == null ? "—" : `¥ ${(value / 100).toFixed(2)}`;
const format = (value: string | null) =>
  value ? new Date(value).toLocaleString("zh-CN") : "—";
const fileMeta = (attachment: ApplicationDetails["attachments"][number]) => {
  const size =
    attachment.sizeBytes < 1024
      ? `${attachment.sizeBytes} B`
      : `${(attachment.sizeBytes / 1024).toFixed(1)} KB`;
  return [
    attachment.mimeType,
    size,
    attachment.uploaderName || "未知上传者",
    format(attachment.createdAt),
  ].join(" · ");
};

async function load() {
  loading.value = true;
  try {
    data.value = await applicationsApi.details(Number(route.params.id));
    error.value = "";
  } catch (e) {
    error.value = readableHttpError(e);
  } finally {
    loading.value = false;
  }
}

async function act(action: "APPROVE" | "REJECT") {
  if (!activeTask.value) return;
  if (
    !(await confirmAction(
      action === "APPROVE" ? "确认通过当前审批？" : "确认驳回当前申请？",
      "审批确认",
      action === "APPROVE" ? "success" : "warning",
    ))
  )
    return;
  acting.value = true;
  try {
    await applicationsApi.act(
      activeTask.value.taskId as number,
      action,
      comment.value,
    );
    await refreshActionQueues(authState.user?.roleKeys ?? []);
    await showActionFeedback("审批结果已保存。");
    comment.value = "";
    await load();
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
    await load();
  } finally {
    acting.value = false;
  }
}

async function withdraw() {
  if (!data.value) return;
  if (
    !(await confirmAction(
      "撤回会终止工作流并取消当前待办，审批历史仍会保留。",
      "撤回申请",
    ))
  )
    return;
  acting.value = true;
  try {
    await applicationsApi.withdraw(data.value.id, data.value.rowVersion);
    await showActionFeedback("申请已撤回。");
    await load();
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
    await load();
  } finally {
    acting.value = false;
  }
}

async function removeDraft() {
  if (!data.value) return;
  if (!(await confirmAction("删除后无法恢复，确定删除草稿吗？", "删除草稿")))
    return;
  acting.value = true;
  try {
    await applicationsApi.deleteDraft(data.value.id, data.value.rowVersion);
    await showActionFeedback("草稿已删除。确认后返回申请列表。");
    await router.push("/applications");
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
    await load();
  } finally {
    acting.value = false;
  }
}

async function copy() {
  if (!data.value) return;
  if (
    !(await confirmAction(
      "将按当前申请内容创建一份新的独立草稿，是否继续？",
      "复制申请",
      "info",
    ))
  )
    return;
  acting.value = true;
  try {
    const draft = await applicationsApi.copyToDraft(data.value.id);
    await showActionFeedback("已复制为独立草稿。确认后进入草稿编辑页。");
    await router.push({ name: "new-application", query: { edit: draft.id } });
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  } finally {
    acting.value = false;
  }
}
onMounted(load);
</script>

<template>
  <section>
    <el-skeleton v-if="loading" :rows="8" animated />
    <el-alert v-else-if="error" :title="error" type="error" show-icon />
    <template v-else-if="data">
      <div class="page-heading">
        <div>
          <h1>{{ data.title }}</h1>
          <p class="muted">
            {{ data.applicationNo }} · {{ data.applicantName }} ·
            {{ data.departmentName }}
          </p>
        </div>
        <div class="heading-actions">
          <el-button
            v-if="isApplicant && data.status === 'DRAFT'"
            @click="
              router.push({ name: 'new-application', query: { edit: data.id } })
            "
            >编辑</el-button
          >
          <el-button
            v-if="isApplicant && data.status === 'DRAFT'"
            type="danger"
            plain
            :loading="acting"
            @click="removeDraft"
            >删除</el-button
          >
          <el-button
            v-if="isApplicant && data.status === 'IN_APPROVAL'"
            type="warning"
            :loading="acting"
            @click="withdraw"
            >撤回</el-button
          >
          <el-button
            v-if="isApplicant && terminal"
            :loading="acting"
            @click="copy"
            >复制为草稿</el-button
          >
          <el-tag size="large" :type="statusTagType">{{
            statusText[data.status] || data.status
          }}</el-tag>
        </div>
      </div>
      <div class="detail-grid">
        <el-card class="detail-main-card"
          ><template #header>申请信息</template>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="类型">{{
              typeText[data.applicationType] || data.applicationType
            }}</el-descriptions-item>
            <el-descriptions-item label="金额">{{
              money(data.totalAmountMinor)
            }}</el-descriptions-item>
            <el-descriptions-item label="提交时间">{{
              format(data.submittedAt)
            }}</el-descriptions-item>
            <el-descriptions-item label="流程状态">{{
              data.workflowStatus || "尚未提交"
            }}</el-descriptions-item>
            <el-descriptions-item
              v-if="data.sourceApplicationId"
              label="复制来源"
              :span="2"
            >
              <router-link :to="`/applications/${data.sourceApplicationId}`"
                >原申请 #{{ data.sourceApplicationId }}</router-link
              >
            </el-descriptions-item>
            <el-descriptions-item label="说明" :span="2">{{
              (procurementNotes?.notes ?? data.remarks) || "—"
            }}</el-descriptions-item>
          </el-descriptions>
          <template v-if="data.procurement">
            <h3>采购信息</h3>
            <el-descriptions :column="2" border>
              <el-descriptions-item v-if="procurementNotes?.category" label="采购类别" :span="2">
                {{ procurementNotes.category }}
              </el-descriptions-item>
              <el-descriptions-item label="采购事由" :span="2">{{
                data.procurement.reason
              }}</el-descriptions-item>
              <el-descriptions-item label="期望采购日期">{{
                data.procurement.expectedDate
              }}</el-descriptions-item>
              <el-descriptions-item label="预算">{{
                money(data.procurement.budgetMinor)
              }}</el-descriptions-item>
              <el-descriptions-item label="单一来源">{{
                data.procurement.singleSource ? "是" : "否"
              }}</el-descriptions-item>
              <el-descriptions-item label="单一来源说明">{{
                data.procurement.singleSourceReason || "—"
              }}</el-descriptions-item>
            </el-descriptions>
            <h3>采购明细</h3>
            <el-table :data="data.procurement.items" size="small"
              ><el-table-column prop="itemName" label="物品" />
              <el-table-column prop="specification" label="规格"
                ><template #default="s">{{
                  s.row.specification || "—"
                }}</template></el-table-column
              >
              <el-table-column prop="quantity" label="数量" /><el-table-column
                prop="unit"
                label="单位"
              />
              <el-table-column label="预计单价"
                ><template #default="s">{{
                  money(s.row.unitPriceMinor)
                }}</template></el-table-column
              >
              <el-table-column label="小计"
                ><template #default="s">{{
                  money(s.row.lineTotalMinor)
                }}</template></el-table-column
              ></el-table
            >
            <h3>供应商报价</h3>
            <el-table :data="data.procurement.quotes" size="small"
              ><el-table-column prop="supplierName" label="供应商" />
              <el-table-column label="报价"
                ><template #default="s">{{
                  money(s.row.quoteTotalMinor)
                }}</template></el-table-column
              >
              <el-table-column prop="quotedAt" label="报价日期" />
              <el-table-column label="采用"
                ><template #default="s"
                  ><el-tag :type="s.row.selected ? 'success' : 'info'">{{
                    s.row.selected ? "已选" : "未选"
                  }}</el-tag></template
                ></el-table-column
              >
              <el-table-column label="选择说明"
                ><template #default="s">{{
                  s.row.selectionReason || "—"
                }}</template></el-table-column
              >
              <el-table-column label="报价材料" min-width="220"
                ><template #default="s">
                  <el-link
                    v-if="s.row.purchaseUrl"
                    :href="s.row.purchaseUrl"
                    target="_blank"
                    type="primary"
                    >采购链接</el-link
                  >
                  <div
                    v-for="attachment in quoteAttachments(s.row.id)"
                    :key="attachment.id"
                    class="attachment-line"
                  >
                    <el-button
                      text
                      type="primary"
                      @click="
                        downloadAttachment(
                          attachment.id,
                          attachment.originalName,
                        )
                      "
                      >{{ attachment.originalName }}</el-button
                    >
                    <small>{{ fileMeta(attachment) }}</small>
                  </div>
                  <span
                    v-if="
                      !s.row.purchaseUrl && !quoteAttachments(s.row.id).length
                    "
                    >—</span
                  >
                </template></el-table-column
              ></el-table
            >
          </template>
          <template v-if="data.travel">
            <h3>差旅信息</h3>
            <el-descriptions :column="2" border>
              <el-descriptions-item label="出差事由" :span="2">{{
                data.travel.purpose
              }}</el-descriptions-item>
              <el-descriptions-item label="出发地">{{
                data.travel.origin
              }}</el-descriptions-item>
              <el-descriptions-item label="目的地">{{
                data.travel.destination
              }}</el-descriptions-item>
              <el-descriptions-item label="出发时间">{{
                format(data.travel.startAt)
              }}</el-descriptions-item>
              <el-descriptions-item label="返程时间">{{
                format(data.travel.endAt)
              }}</el-descriptions-item>
              <el-descriptions-item label="自然日天数"
                >{{ data.travel.durationDays }} 天</el-descriptions-item
              >
              <el-descriptions-item label="预算">{{
                money(data.travel.budgetMinor)
              }}</el-descriptions-item>
              <el-descriptions-item label="交通方式">{{
                data.travel.transportMode || "—"
              }}</el-descriptions-item>
              <el-descriptions-item label="交通说明">{{
                data.travel.transportModeNote || "—"
              }}</el-descriptions-item>
            </el-descriptions>
            <h3>同行人员</h3>
            <el-table
              v-if="data.travel.companions.length"
              :data="data.travel.companions"
              size="small"
            >
              <el-table-column prop="sequenceNo" label="序号" width="80" />
              <el-table-column prop="companionName" label="姓名" />
              <el-table-column label="类型">
                <template #default="scope">{{
                  scope.row.companionType === "SYSTEM_USER"
                    ? "系统用户"
                    : "外部人员"
                }}</template>
              </el-table-column>
            </el-table>
            <p v-else class="muted">无同行人员</p>
          </template>
          <template v-if="data.reimbursement">
            <h3>报销信息</h3>
            <el-descriptions :column="2" border>
              <el-descriptions-item label="报销说明" :span="2">{{
                data.reimbursement.explanation
              }}</el-descriptions-item>
              <el-descriptions-item label="来源申请" :span="2">
                <template v-if="data.reimbursement.source">
                  {{
                    data.reimbursement.source.applicationType === "TRAVEL"
                      ? "差旅"
                      : "采购"
                  }}
                  · {{ data.reimbursement.source.applicationNo }} ·
                  {{ data.reimbursement.source.title }}
                </template>
                <span v-else>独立报销</span>
              </el-descriptions-item>
              <el-descriptions-item label="预算策略">{{
                data.reimbursement.budgetPolicy
              }}</el-descriptions-item>
              <el-descriptions-item label="超预算说明">{{
                data.reimbursement.overBudgetReason || "—"
              }}</el-descriptions-item>
            </el-descriptions>
            <el-alert
              v-if="!data.reimbursement.duplicateReceiptCheck.available"
              class="receipt-warning"
              type="error"
              show-icon
              :closable="false"
              title="票据候选检查暂不可用，本次结果不能视为未发现匹配票据。"
            />
            <el-alert
              v-else-if="
                data.reimbursement.duplicateReceiptCheck.warnings.length
              "
              class="receipt-warning"
              type="warning"
              show-icon
              :closable="false"
              title="发现可能匹配的历史票据"
            >
              <template #default>
                <p>
                  以下结果仅为非阻断候选，不代表已经确认重复报销或欺诈，需要由有权限的财务人员进一步核实。
                </p>
                <ul>
                  <li
                    v-for="warning in data.reimbursement.duplicateReceiptCheck
                      .warnings"
                    :key="warning.attachmentId"
                  >
                    {{
                      warningReceipt(warning.attachmentId)?.originalName ||
                      "当前票据"
                    }}：
                    {{ warning.matchReasons.map(warningReason).join("、") }}；
                    涉及
                    {{ warning.candidateApplicationCount }}
                    个审批中或已通过的候选申请。
                  </li>
                </ul>
              </template>
            </el-alert>
            <h3>费用明细</h3>
            <el-table :data="data.reimbursement.expenseItems" size="small">
              <el-table-column prop="sequenceNo" label="序号" width="70" />
              <el-table-column prop="expenseType" label="类别" width="150" :formatter="expenseLabel" />
              <el-table-column prop="incurredAt" label="发生日期" width="120" />
              <el-table-column
                prop="purpose"
                label="用途说明"
                min-width="180"
              />
              <el-table-column label="金额" width="130"
                ><template #default="scope">{{
                  money(scope.row.amountMinor)
                }}</template></el-table-column
              >
              <el-table-column label="票据 / 无票说明" min-width="240">
                <template #default="scope">
                  <template v-if="scope.row.noReceiptException">
                    <el-tag type="warning">无票例外</el-tag>
                    <div>{{ scope.row.exceptionReason }}</div>
                  </template>
                  <div
                    v-for="receipt in scope.row.receipts"
                    :key="receipt.attachmentId"
                    class="attachment-line"
                  >
                    <el-button
                      text
                      type="primary"
                      @click="
                        downloadAttachment(
                          receipt.attachmentId,
                          receipt.originalName,
                        )
                      "
                      >{{ receipt.originalName }}</el-button
                    >
                    <small
                      >{{
                        receipt.receiptNo ? `票号 ${receipt.receiptNo} · ` : ""
                      }}{{ receipt.mimeType }} · {{ receipt.sizeBytes }} B ·
                      {{ receipt.uploaderName }}</small
                    >
                  </div>
                  <span
                    v-if="
                      !scope.row.noReceiptException &&
                      !scope.row.receipts.length
                    "
                    >缺少票据</span
                  >
                </template>
              </el-table-column>
            </el-table>
          </template>
          <template v-if="Object.keys(data.customFields).length"
            ><h3>模板字段</h3>
            <el-descriptions :column="1" border
              ><el-descriptions-item
                v-for="(value, key) in data.customFields"
                :key="key"
                :label="String(key)"
                >{{ value || "—" }}</el-descriptions-item
              ></el-descriptions
            >
          </template>
          <template v-if="generalAttachments.length">
            <h3>申请附件</h3>
            <div
              v-for="attachment in generalAttachments"
              :key="attachment.id"
              class="attachment-line"
            >
              <el-button
                text
                type="primary"
                @click="
                  downloadAttachment(attachment.id, attachment.originalName)
                "
                >{{ attachment.originalName }}</el-button
              >
              <small>{{ fileMeta(attachment) }}</small>
            </div>
          </template>
        </el-card>
        <aside class="detail-side">
          <el-card class="progress-card"
            ><template #header>流程进度</template>
            <el-steps
              direction="vertical"
              :active="
                nodeProgress.filter(
                  (item) =>
                    item.status === 'APPROVED' || item.status === 'SKIPPED',
                ).length
              "
            >
              <el-step
                v-for="item in nodeProgress"
                :key="item.nodeId"
                :title="`${item.nodeName} · ${modeText(item.approvalMode)}`"
                :description="progressDescription(item.participants)"
              />
            </el-steps>
          </el-card>
          <el-card v-if="activeTask" class="approval-card"
            ><template #header>处理当前待办</template>
            <el-input
              v-model="comment"
              type="textarea"
              :rows="4"
              maxlength="1000"
              show-word-limit
              placeholder="填写审批意见…"
            />
            <div class="actions">
              <el-button type="danger" :loading="acting" @click="act('REJECT')"
                >驳回</el-button
              >
              <el-button type="primary" :loading="acting" @click="act('APPROVE')"
                >通过</el-button
              >
            </div>
          </el-card>
        </aside>
      </div>
      <el-card class="section-card"
        ><template #header>审批历史</template>
        <el-table :data="data.history"
          ><el-table-column prop="action" label="动作" /><el-table-column
            prop="actorName"
            label="操作人"
          />
          <el-table-column prop="nodeName" label="节点" /><el-table-column
            prop="opinion"
            label="意见"
          />
          <el-table-column prop="resultStatus" label="结果" /><el-table-column
            label="时间"
            ><template #default="s">{{
              format(s.row.createdAt)
            }}</template></el-table-column
          ></el-table
        >
      </el-card>
    </template>
  </section>
</template>

<style scoped>
.heading-actions {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
}
.detail-side {
  min-width: 0;
  display: grid;
  gap: 18px;
  align-self: start;
  position: sticky;
  top: 84px;
}
.detail-main-card :deep(.el-card__header),
.progress-card :deep(.el-card__header),
.approval-card :deep(.el-card__header),
.section-card :deep(.el-card__header) {
  padding: 15px 18px;
  border-bottom-color: var(--app-line);
  font-size: 15px;
  font-weight: 750;
}
.progress-card :deep(.el-step__main) { padding-bottom: 23px; }
.progress-card :deep(.el-step__title) { color: var(--app-ink); font-size: 13px; }
.progress-card :deep(.el-step__description) { color: var(--app-muted); font-size: 11px; line-height: 1.55; }
.approval-card .actions { margin-top: 14px; }
.attachment-line {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  margin: 4px 0;
}
.attachment-line small {
  color: var(--el-text-color-secondary);
}
.receipt-warning {
  margin: 16px 0;
}
.receipt-warning p {
  margin: 0 0 6px;
}
.receipt-warning ul {
  margin: 0;
  padding-left: 20px;
}
@media (max-width: 820px) {
  .detail-side { position: static; }
}
</style>
