<script setup lang="ts">
import {
  ElButton,
  ElDatePicker,
  ElInput,
  ElInputNumber,
  ElRadio,
} from "element-plus";
import AttachmentPicker from "@/components/AttachmentPicker.vue";
import type { AttachmentView } from "@/api/types";

export interface ProcurementQuoteForm {
  supplierName: string;
  quoteTotalYuan: number;
  quotedAt: string;
  selected: boolean;
  selectionReason: string;
  purchaseUrl: string;
  attachmentIds: number[];
}
defineProps<{
  quote: ProcurementQuoteForm;
  index: number;
  count: number;
  files: AttachmentView[];
}>();
defineEmits<{
  select: [];
  move: [offset: -1 | 1];
  remove: [];
  uploaded: [file: AttachmentView];
}>();
</script>
<template>
  <div class="quote-card span-2">
    <div class="quote-heading">
      <div>
        <strong>报价 {{ index + 1 }}</strong
        ><span class="quote-caption"
          >填写供应商报价，并同时提供采购链接和页面截图</span
        >
      </div>
      <el-radio
        :model-value="quote.selected"
        :value="true"
        @change="$emit('select')"
        >设为选中报价</el-radio
      >
    </div>
    <div class="quote-grid">
      <label class="field-shell"
        ><span>供应商</span
        ><el-input v-model="quote.supplierName" placeholder="请输入供应商名称"
      /></label>
      <label class="field-shell"
        ><span>报价总额（元）</span
        ><el-input-number
          v-model="quote.quoteTotalYuan"
          :min="0"
          :precision="2"
          aria-label="报价总额（元）"
      /></label>
      <label class="field-shell"
        ><span>报价日期</span
        ><el-date-picker
          v-model="quote.quotedAt"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="选择日期"
      /></label>
      <label class="field-shell"
        ><span>选择说明</span
        ><el-input
          v-model="quote.selectionReason"
          placeholder="非最低价时请说明原因"
      /></label>
      <label class="field-shell span-all"
        ><span>线上采购链接</span
        ><el-input
          v-model="quote.purchaseUrl"
          type="url"
          inputmode="url"
          placeholder="https://supplier.example/…"
      /></label>
      <div class="field-shell span-all">
        <span>报价页面截图</span
        ><attachment-picker
          v-model="quote.attachmentIds"
          :files="files"
          @uploaded="(file) => $emit('uploaded', file)"
        />
      </div>
    </div>
    <div class="quote-actions">
      <el-button size="small" :disabled="index === 0" @click="$emit('move', -1)"
        >上移</el-button
      >
      <el-button
        size="small"
        :disabled="index === count - 1"
        @click="$emit('move', 1)"
        >下移</el-button
      >
      <el-button
        size="small"
        type="danger"
        plain
        :disabled="count === 1"
        @click="$emit('remove')"
        >删除</el-button
      >
    </div>
  </div>
</template>

<style scoped>
.quote-card {
  padding: 20px;
  border: 1px solid var(--app-line);
  border-radius: 6px;
  background: var(--app-surface);
}
.quote-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding-bottom: 16px;
  margin-bottom: 18px;
  border-bottom: 1px solid #e8edf1;
}
.quote-heading > div {
  display: flex;
  align-items: baseline;
  gap: 12px;
  min-width: 0;
}
.quote-caption {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.5;
}
.quote-grid {
  display: grid;
  grid-template-columns: 1.2fr 0.8fr 1fr;
  gap: 18px 16px;
}
.field-shell {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  color: #3b4d5b;
  font-size: 14px;
  font-weight: 600;
}
.field-shell :deep(.el-input-number),
.field-shell :deep(.el-date-editor) {
  width: 100%;
}
.span-all {
  grid-column: 1/-1;
}
.quote-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid #eef2f5;
}
@media (max-width: 840px) {
  .quote-grid {
    grid-template-columns: 1fr 1fr;
  }
  .quote-heading {
    align-items: flex-start;
  }
  .quote-heading > div {
    flex-direction: column;
    gap: 4px;
  }
}
@media (max-width: 640px) {
  .quote-grid {
    grid-template-columns: 1fr;
  }
  .span-all {
    grid-column: auto;
  }
  .quote-heading {
    flex-direction: column;
  }
  .quote-caption {
    display: block;
  }
  .quote-actions {
    justify-content: flex-start;
  }
}
</style>
