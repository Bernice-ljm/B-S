<script setup lang="ts">
import { computed } from "vue";
import type { AttachmentView, TravelCompanionOption } from "@/api/types";
import AttachmentPicker from "@/components/AttachmentPicker.vue";

export interface TravelCompanionForm {
  companionType: "SYSTEM_USER" | "TEXT";
  companionUserId?: number;
  companionName: string;
}

export interface TravelApplicationForm {
  purpose: string;
  origin: string;
  destination: string;
  startAt: string;
  endAt: string;
  budgetYuan: number;
  transportMode: "" | "AIR" | "RAIL" | "BUS" | "CAR" | "OTHER";
  transportModeNote: string;
  companions: TravelCompanionForm[];
}

const model = defineModel<TravelApplicationForm>({ required: true });
const attachmentIds = defineModel<number[]>("attachmentIds", {
  required: true,
});
defineProps<{
  serverTotalMinor: number | null;
  files: AttachmentView[];
  companionOptions: TravelCompanionOption[];
}>();
const emit = defineEmits<{
  uploaded: [file: AttachmentView];
  searchCompanions: [keyword: string];
}>();

const duration = computed(() => {
  if (!model.value.startAt || !model.value.endAt) return null;
  const start = new Date(model.value.startAt);
  const end = new Date(model.value.endAt);
  if (
    Number.isNaN(start.getTime()) ||
    Number.isNaN(end.getTime()) ||
    end < start
  )
    return null;
  const startDay = Date.UTC(
    start.getFullYear(),
    start.getMonth(),
    start.getDate(),
  );
  const endDay = Date.UTC(end.getFullYear(), end.getMonth(), end.getDate());
  return Math.floor((endDay - startDay) / 86_400_000) + 1;
});

function move(index: number, offset: -1 | 1) {
  const target = index + offset;
  if (target < 0 || target >= model.value.companions.length) return;
  const [companion] = model.value.companions.splice(index, 1);
  if (companion) model.value.companions.splice(target, 0, companion);
}

function changeType(companion: TravelCompanionForm) {
  companion.companionUserId = undefined;
  companion.companionName = "";
}
</script>

<template>
  <el-form-item label="出差事由与必要安排" class="span-2">
    <el-input
      v-model="model.purpose"
      type="textarea"
      maxlength="5000"
      show-word-limit
    />
  </el-form-item>
  <el-form-item label="出发地点"
    ><el-input v-model="model.origin" maxlength="160"
  /></el-form-item>
  <el-form-item label="目的地"
    ><el-input v-model="model.destination" maxlength="160"
  /></el-form-item>
  <el-form-item label="出发时间">
    <el-date-picker
      v-model="model.startAt"
      type="datetime"
      value-format="YYYY-MM-DDTHH:mm:ss"
    />
  </el-form-item>
  <el-form-item label="返程时间">
    <el-date-picker
      v-model="model.endAt"
      type="datetime"
      value-format="YYYY-MM-DDTHH:mm:ss"
    />
  </el-form-item>
  <el-form-item label="交通方式">
    <el-select v-model="model.transportMode" clearable placeholder="请选择">
      <el-option label="飞机" value="AIR" /><el-option
        label="铁路"
        value="RAIL"
      />
      <el-option label="客运" value="BUS" /><el-option
        label="汽车"
        value="CAR"
      />
      <el-option label="其他" value="OTHER" />
    </el-select>
  </el-form-item>
  <el-form-item v-if="model.transportMode === 'OTHER'" label="其他交通方式说明">
    <el-input v-model="model.transportModeNote" maxlength="200" />
  </el-form-item>
  <el-form-item label="费用预算（元）">
    <el-input-number v-model="model.budgetYuan" :min="0" :precision="2" />
  </el-form-item>
  <el-alert
    v-if="duration != null"
    class="span-2"
    type="info"
    :closable="false"
    :title="`按自然日计算：${duration} 天`"
  />
  <el-alert
    v-if="serverTotalMinor != null"
    class="span-2"
    type="success"
    :closable="false"
    :title="`服务端确认预算：¥ ${(serverTotalMinor / 100).toFixed(2)}`"
  />

  <div class="span-2 subheading">
    同行人员
    <el-button
      text
      type="primary"
      @click="
        model.companions.push({ companionType: 'TEXT', companionName: '' })
      "
    >
      添加同行人
    </el-button>
  </div>
  <div
    v-for="(companion, index) in model.companions"
    :key="index"
    class="repeat-row span-2 travel-row"
  >
    <label class="field-shell"
      ><span>人员类型</span>
      <el-select
        v-model="companion.companionType"
        @change="changeType(companion)"
      >
        <el-option label="文本姓名" value="TEXT" /><el-option
          label="系统用户"
          value="SYSTEM_USER"
        />
      </el-select>
    </label>
    <label v-if="companion.companionType === 'TEXT'" class="field-shell"
      ><span>同行人姓名</span>
      <el-input
        v-model="companion.companionName"
        maxlength="120"
        placeholder="请输入同行人姓名"
      />
    </label>
    <label v-else class="field-shell"
      ><span>系统用户</span>
      <el-select
        v-model="companion.companionUserId"
        filterable
        remote
        :remote-method="(keyword: string) => emit('searchCompanions', keyword)"
        placeholder="搜索系统用户"
      >
        <el-option
          v-for="option in companionOptions"
          :key="option.id"
          :value="option.id"
          :label="`${option.fullName}（${option.username}）`"
        />
      </el-select>
    </label>
    <div class="row-actions">
      <el-button size="small" :disabled="index === 0" @click="move(index, -1)"
        >上移</el-button
      >
      <el-button
        size="small"
        :disabled="index === model.companions.length - 1"
        @click="move(index, 1)"
        >下移</el-button
      >
      <el-button
        size="small"
        type="danger"
        plain
        @click="model.companions.splice(index, 1)"
        >删除</el-button
      >
    </div>
  </div>
  <el-form-item label="差旅附件" class="span-2">
    <AttachmentPicker
      v-model="attachmentIds"
      :files="files"
      @uploaded="emit('uploaded', $event)"
    />
  </el-form-item>
</template>

<style scoped>
.travel-row {
  grid-template-columns: minmax(160px, 0.8fr) minmax(260px, 1.6fr);
}
.row-actions {
  grid-column: 1/-1;
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
@media (max-width: 720px) {
  .travel-row {
    grid-template-columns: 1fr;
  }
  .row-actions {
    grid-column: auto;
    justify-content: flex-start;
  }
}
</style>
