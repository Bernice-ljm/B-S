<script setup lang="ts">
import { computed } from "vue";
import type { ReceiptOcrConfirmation, ReceiptOcrJob } from "@/api/applications";
import type {
  AttachmentView,
  ExpenseType,
  ReimbursementSourceOption,
} from "@/api/types";
import AttachmentPicker from "@/components/AttachmentPicker.vue";
import { expenseLabels } from "@/utils/applicationCategories";

export interface ReimbursementExpenseForm {
  expenseType: ExpenseType;
  incurredAt: string;
  amountYuan: number;
  purpose: string;
  noReceiptException: boolean;
  exceptionReason: string;
  receipts: number[];
  receiptNumbers: Record<number, string>;
}

export interface ReimbursementApplicationForm {
  explanation: string;
  sourceApplicationId: number | null;
  overBudgetReason: string;
  expenses: ReimbursementExpenseForm[];
}

const model = defineModel<ReimbursementApplicationForm>({ required: true });
const props = defineProps<{
  sources: ReimbursementSourceOption[];
  files: AttachmentView[];
  jobs: Record<number, ReceiptOcrJob>;
  reviews: Record<number, ReceiptOcrConfirmation>;
  draftSaved: boolean;
}>();
const emit = defineEmits<{
  uploaded: [file: AttachmentView];
  recognize: [attachmentId: number];
  confirmOcr: [expense: ReimbursementExpenseForm, attachmentId: number];
  rejectOcr: [attachmentId: number];
  viewReceipt: [attachmentId: number];
}>();

const totalMinor = computed(() =>
  model.value.expenses.reduce((sum, item) => {
    if (!Number.isFinite(item.amountYuan) || item.amountYuan <= 0) return sum;
    const amount = Math.round(item.amountYuan * 100);
    return Number.isSafeInteger(amount) ? sum + amount : sum;
  }, 0),
);

function addExpense() {
  const today = new Date();
  const localDate = new Date(today.getTime() - today.getTimezoneOffset() * 60_000);
  model.value.expenses.push({
    expenseType: "OTHER",
    incurredAt: localDate.toISOString().slice(0, 10),
    amountYuan: 0,
    purpose: "",
    noReceiptException: false,
    exceptionReason: "",
    receipts: [],
    receiptNumbers: {},
  });
}

function removeExpense(index: number) {
  model.value.expenses.splice(index, 1);
}

function sourceLabel(source: ReimbursementSourceOption): string {
  const type = source.applicationType === "TRAVEL" ? "差旅" : "采购";
  const budget = (source.sourceBudgetMinor / 100).toFixed(2);
  return `${type} · ${source.applicationNo} · ${source.title} · 预算 ¥${budget}`;
}
</script>

<template>
  <el-form-item label="报销说明" class="span-2">
    <el-input
      v-model="model.explanation"
      type="textarea"
      maxlength="5000"
      show-word-limit
    />
  </el-form-item>
  <el-form-item label="关联已批准申请（可选）" class="span-2">
    <el-select
      v-model="model.sourceApplicationId"
      clearable
      placeholder="独立报销可不选择"
    >
      <el-option
        v-for="source in sources"
        :key="source.id"
        :value="source.id"
        :label="sourceLabel(source)"
      />
    </el-select>
  </el-form-item>
  <el-form-item
    v-if="model.sourceApplicationId"
    label="超预算说明（如适用）"
    class="span-2"
  >
    <el-input
      v-model="model.overBudgetReason"
      type="textarea"
      maxlength="1000"
    />
  </el-form-item>
  <el-alert
    class="span-2"
    type="info"
    :closable="false"
    title="正式提交至少需要三条费用明细。每条费用需上传票据，或选择无票例外并填写原因。"
  />
  <div class="span-2 subheading">
    费用明细
    <el-button text type="primary" @click="addExpense">添加费用</el-button>
    <span class="muted"
      >当前合计 ¥
      {{ (totalMinor / 100).toFixed(2) }}（仅供核对，服务端重新计算）</span
    >
  </div>
  <div
    v-for="(expense, index) in model.expenses"
    :key="index"
    class="expense-card span-2"
  >
    <div class="expense-heading">
      <strong>费用 {{ index + 1 }}</strong>
      <el-button text type="danger" @click="removeExpense(index)"
        >删除费用</el-button
      >
    </div>
    <label class="compact-field">
      <span>费用类别</span>
      <el-select v-model="expense.expenseType" filterable placeholder="选择或搜索费用类别">
        <el-option
          v-for="(label, code) in expenseLabels"
          :key="code"
          :label="label"
          :value="code"
        />
      </el-select>
    </label>
    <label class="compact-field"
      ><span>发生日期</span
      ><el-date-picker
        v-model="expense.incurredAt"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="选择日期"
    /></label>
    <label class="compact-field"
      ><span>费用金额（元）</span
      ><el-input-number
        v-model="expense.amountYuan"
        :min="0"
        :precision="2"
        aria-label="费用金额（元）"
    /></label>
    <label class="compact-field"
      ><span>费用用途</span
      ><el-input
        v-model="expense.purpose"
        maxlength="500"
        placeholder="简要说明本项费用用途"
    /></label>
    <div class="exception-control">
      <el-checkbox
        v-model="expense.noReceiptException"
        @change="expense.receipts = []"
        >无法提供票据</el-checkbox
      ><span>勾选后需要填写无票原因</span>
    </div>
    <label v-if="expense.noReceiptException" class="compact-field"
      ><span>无票原因</span
      ><el-input
        v-model="expense.exceptionReason"
        type="textarea"
        maxlength="1000"
        placeholder="请说明无法提供票据的原因"
    /></label>
    <div v-else class="span-2">
      <span class="field-label">费用票据</span>
      <attachment-picker
        v-model="expense.receipts"
        :files="files"
        @uploaded="emit('uploaded', $event)"
      />
      <div
        v-for="attachmentId in expense.receipts"
        :key="attachmentId"
        class="receipt-no-row"
      >
        <span>{{
          files.find((file) => file.id === attachmentId)?.originalName ||
          `附件 ${attachmentId}`
        }}</span>
        <div>
          <el-input
            v-model="expense.receiptNumbers[attachmentId]"
            maxlength="128"
            placeholder="票据号码（可选）"
          />
          <div class="ocr-actions">
            <el-button
              size="small"
              :disabled="
                !draftSaved ||
                ['OCR_PENDING', 'OCR_PROCESSING'].includes(
                  jobs[attachmentId]?.status || '',
                )
              "
              @click="emit('recognize', attachmentId)"
              >真实 OCR 识别</el-button
            >
            <el-button
              v-if="jobs[attachmentId]?.status === 'OCR_REVIEW_REQUIRED'"
              size="small"
              type="primary"
              @click="emit('confirmOcr', expense, attachmentId)"
              >核对并确认</el-button
            >
            <el-button size="small" @click="emit('viewReceipt', attachmentId)"
              >查看原票据</el-button
            >
            <el-button
              v-if="jobs[attachmentId]?.status === 'OCR_REVIEW_REQUIRED'"
              size="small"
              type="danger"
              plain
              @click="emit('rejectOcr', attachmentId)"
              >拒绝结果</el-button
            >
            <span v-if="jobs[attachmentId]" class="ocr-status">{{
              jobs[attachmentId].status
            }}</span>
          </div>
          <div
            v-if="
              jobs[attachmentId]?.status === 'OCR_REVIEW_REQUIRED' &&
              reviews[attachmentId]
            "
            class="ocr-review"
          >
            <el-input
              v-model="reviews[attachmentId].receiptNo"
              maxlength="128"
              placeholder="票据号码（必填）"
            />
            <el-date-picker
              v-model="reviews[attachmentId].invoiceDate"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="开票日期"
            />
            <el-input
              v-model="reviews[attachmentId].amount"
              maxlength="32"
              placeholder="票据金额"
            />
            <el-input
              v-model="reviews[attachmentId].invoiceCode"
              maxlength="64"
              placeholder="发票代码（如适用）"
            />
            <el-input
              v-model="reviews[attachmentId].sellerName"
              maxlength="200"
              placeholder="销售方名称（如适用）"
            />
            <el-input
              v-model="reviews[attachmentId].buyerName"
              maxlength="200"
              placeholder="购买方名称（如适用）"
            />
          </div>
          <el-alert
            v-if="jobs[attachmentId]?.status === 'OCR_REVIEW_REQUIRED'"
            type="warning"
            :closable="false"
            title="OCR 文本匹配不等于票据真伪核验；请对照原票据逐项检查，修改后再确认。"
          />
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.expense-card {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px 18px;
  padding: 22px;
  border: 1px solid var(--app-line);
  border-radius: 6px;
  background: var(--app-surface);
}
.expense-heading {
  grid-column: 1/-1;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 14px;
  border-bottom: 1px solid #e8edf1;
}
.compact-field {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  color: #3b4d5b;
  font-size: 14px;
  font-weight: 600;
}
.compact-field :deep(.el-input-number),
.compact-field :deep(.el-date-editor),
.compact-field :deep(.el-select) {
  width: 100%;
}
.exception-control {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 40px;
  padding: 0 2px;
}
.exception-control span,
.ocr-status {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.field-label {
  display: block;
  margin-bottom: 10px;
  color: #3b4d5b;
  font-size: 14px;
  font-weight: 600;
}
.receipt-no-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(220px, 360px);
  gap: 14px;
  align-items: center;
  margin-top: 12px;
  padding: 12px;
  border-radius: 8px;
  background: #f5f7f9;
}
.ocr-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
.ocr-review {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  margin: 8px 0;
}
.ocr-review :deep(.el-date-editor) {
  width: 100%;
}
@media (max-width: 720px) {
  .expense-card {
    grid-template-columns: 1fr;
    padding: 16px;
  }
  .receipt-no-row {
    grid-template-columns: 1fr;
  }
  .exception-control {
    align-items: flex-start;
    flex-direction: column;
    gap: 4px;
  }
}
</style>
