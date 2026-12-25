<script setup lang="ts">
import type { AttachmentView } from "@/api/types";
import { procurementCategories } from "@/utils/applicationCategories";
import AttachmentPicker from "@/components/AttachmentPicker.vue";
import ProcurementQuoteEditor, {
  type ProcurementQuoteForm,
} from "@/components/ProcurementQuoteEditor.vue";

export interface ProcurementItemForm {
  itemName: string;
  specification: string;
  quantity: number;
  unit: string;
  unitPriceYuan: number;
}

export interface ProcurementApplicationForm {
  category: string;
  title: string;
  remarks: string;
  reason: string;
  expectedDate: string;
  budgetYuan: number;
  singleSource: boolean;
  singleSourceReason: string;
  items: ProcurementItemForm[];
  quotes: ProcurementQuoteForm[];
}

const model = defineModel<ProcurementApplicationForm>({ required: true });
const attachmentIds = defineModel<number[]>("attachmentIds", {
  required: true,
});
defineProps<{ serverTotalMinor: number | null; files: AttachmentView[] }>();
const emit = defineEmits<{ uploaded: [file: AttachmentView] }>();

function move<T>(items: T[], index: number, offset: -1 | 1) {
  const target = index + offset;
  if (target < 0 || target >= items.length) return;
  const [item] = items.splice(index, 1);
  if (item !== undefined) items.splice(target, 0, item);
}

function addItem() {
  model.value.items.push({
    itemName: "",
    specification: "",
    quantity: 1,
    unit: "件",
    unitPriceYuan: 0,
  });
}

function addQuote() {
  model.value.quotes.push({
    supplierName: "",
    quoteTotalYuan: 0,
    quotedAt: "",
    selected: false,
    selectionReason: "",
    purchaseUrl: "",
    attachmentIds: [],
  });
}
</script>

<template>
  <el-form-item label="采购原因" class="span-2">
    <el-input v-model="model.reason" type="textarea" />
  </el-form-item>
  <div class="procurement-summary span-2">
    <el-form-item label="采购类别" class="floating-field">
      <el-select
        v-model="model.category"
        placeholder="选择或搜索类别（选填）"
        filterable
        clearable
        :value-on-clear="''"
      >
        <el-option
          v-for="category in procurementCategories"
          :key="category"
          :label="category"
          :value="category"
        />
      </el-select>
    </el-form-item>
    <el-form-item label="期望日期" class="floating-field">
      <el-date-picker
        v-model="model.expectedDate"
        type="date"
        placeholder="选择日期"
        value-format="YYYY-MM-DD"
      />
    </el-form-item>
    <el-form-item label="预算（元）" class="floating-field">
      <el-input-number v-model="model.budgetYuan" :min="0" :precision="2" />
    </el-form-item>
  </div>
  <el-form-item>
    <el-checkbox v-model="model.singleSource">单一来源采购</el-checkbox>
  </el-form-item>
  <el-form-item v-if="model.singleSource" label="单一来源说明">
    <el-input v-model="model.singleSourceReason" />
  </el-form-item>
  <el-alert
    v-if="serverTotalMinor != null"
    class="span-2"
    type="success"
    :closable="false"
    :title="`服务端核算总额：¥ ${(serverTotalMinor / 100).toFixed(2)}`"
  />

  <div class="span-2 subheading">
    采购明细
    <el-button text type="primary" @click="addItem">添加一项</el-button>
  </div>
  <div
    v-for="(item, index) in model.items"
    :key="index"
    class="repeat-row span-2 procurement-row"
  >
    <label class="field-shell"
      ><span>物品名称</span>
      <el-input v-model="item.itemName" placeholder="例如：办公显示器" />
    </label>
    <label class="field-shell"
      ><span>规格</span>
      <el-input v-model="item.specification" placeholder="型号或配置" />
    </label>
    <label class="field-shell"
      ><span>数量</span>
      <el-input-number
        v-model="item.quantity"
        :min="0.001"
        :precision="3"
        aria-label="数量"
      />
    </label>
    <label class="field-shell"
      ><span>单位</span>
      <el-input v-model="item.unit" placeholder="例如：台" />
    </label>
    <label class="field-shell"
      ><span>预计单价（元）</span>
      <el-input-number
        v-model="item.unitPriceYuan"
        :min="0"
        :precision="2"
        aria-label="预计单价（元）"
      />
    </label>
    <div class="row-actions">
      <el-button
        size="small"
        :disabled="index === 0"
        @click="move(model.items, index, -1)"
        >上移</el-button
      >
      <el-button
        size="small"
        :disabled="index === model.items.length - 1"
        @click="move(model.items, index, 1)"
        >下移</el-button
      >
      <el-button
        size="small"
        type="danger"
        plain
        :disabled="model.items.length === 1"
        @click="model.items.splice(index, 1)"
        >删除</el-button
      >
    </div>
  </div>

  <div class="span-2 subheading">
    供应商报价
    <el-button text type="primary" @click="addQuote">添加报价</el-button>
  </div>
  <ProcurementQuoteEditor
    v-for="(quote, index) in model.quotes"
    :key="index"
    :quote="quote"
    :index="index"
    :count="model.quotes.length"
    :files="files"
    @select="
      model.quotes.forEach(
        (item, position) => (item.selected = position === index),
      )
    "
    @move="(offset) => move(model.quotes, index, offset)"
    @remove="model.quotes.splice(index, 1)"
    @uploaded="emit('uploaded', $event)"
  />
  <el-form-item label="申请附件" class="span-2">
    <AttachmentPicker
      v-model="attachmentIds"
      :files="files"
      @uploaded="emit('uploaded', $event)"
    />
  </el-form-item>
</template>

<style scoped>
.procurement-summary {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  column-gap: 20px;
  container-type: inline-size;
}
.procurement-summary .floating-field {
  grid-column: span 2;
  min-width: 0;
}
.procurement-summary :deep(.el-input-number),
.procurement-summary :deep(.el-date-editor),
.procurement-summary :deep(.el-select__wrapper) {
  height: 52px;
}
@container (max-width: 680px) {
  .procurement-summary .floating-field:first-child {
    grid-column: 1 / -1;
  }
  .procurement-summary .floating-field {
    grid-column: span 3;
  }
}
@container (max-width: 560px) {
  .procurement-summary .floating-field {
    grid-column: 1 / -1;
  }
}
.procurement-row {
  grid-template-columns: minmax(180px, 1.5fr) minmax(140px, 1fr) minmax(
      110px,
      0.75fr
    ) minmax(100px, 0.7fr) minmax(150px, 1fr);
}
.row-actions {
  grid-column: 1/-1;
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding-top: 2px;
}
@media (max-width: 900px) {
  .procurement-row {
    grid-template-columns: 1fr 1fr;
  }
}
@media (max-width: 720px) {
  .procurement-row {
    grid-template-columns: 1fr;
  }
  .row-actions {
    grid-column: auto;
    justify-content: flex-start;
  }
}
</style>
