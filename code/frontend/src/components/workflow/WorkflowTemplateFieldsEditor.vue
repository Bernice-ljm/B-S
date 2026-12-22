<script setup lang="ts">
import {
  ElAlert,
  ElButton,
  ElCheckbox,
  ElInput,
  ElOption,
  ElSelect,
} from "element-plus";
import type { WorkflowTemplateField } from "@/api/admin";

const fields = defineModel<WorkflowTemplateField[]>({ required: true });

defineProps<{
  editable: boolean;
}>();

const fieldTypes = [
  "TEXT",
  "TEXTAREA",
  "INTEGER",
  "DECIMAL",
  "DATE",
  "DATETIME",
  "BOOLEAN",
  "SELECT",
  "ATTACHMENT",
] as const;

function addField() {
  fields.value.push({
    fieldKey: "",
    label: "",
    dataType: "TEXT",
    required: true,
    validationRule: null,
  });
}

function removeField(index: number) {
  fields.value.splice(index, 1);
}
</script>

<template>
  <div class="section-title">
    <h3>申请字段</h3>
    <el-button v-if="editable" @click="addField">新增字段</el-button>
  </div>
  <el-alert
    title='受控校验规则 JSON：文本使用 {"minLength":1,"maxLength":200}；数字使用 {"min":0,"max":100}；单选使用 {"options":["选项一","选项二"]}。服务端发布和提交时都会校验。'
    type="info"
    :closable="false"
  />
  <div v-for="(field, index) in fields" :key="index" class="field-row">
    <div class="field-row-heading">
      <strong>字段 {{ index + 1 }}</strong>
      <el-button
        v-if="editable"
        type="danger"
        link
        @click="removeField(index)"
      >
        移除
      </el-button>
    </div>
    <label class="field-shell">
      <span>字段标识</span>
      <el-input
        v-model="field.fieldKey"
        placeholder="例如 leave_reason"
        :disabled="!editable"
      />
    </label>
    <label class="field-shell">
      <span>显示名称</span>
      <el-input
        v-model="field.label"
        placeholder="员工看到的字段名称"
        :disabled="!editable"
      />
    </label>
    <label class="field-shell">
      <span>字段类型</span>
      <el-select v-model="field.dataType" :disabled="!editable">
        <el-option
          v-for="type in fieldTypes"
          :key="type"
          :value="type"
          :label="type"
        />
      </el-select>
    </label>
    <label class="field-shell validation-field">
      <span>校验规则</span>
      <el-input
        v-model="field.validationRule"
        placeholder="可选，填写受控 JSON"
        :disabled="!editable"
      />
    </label>
    <div class="required-field">
      <el-checkbox v-model="field.required" :disabled="!editable">
        设为必填字段
      </el-checkbox>
    </div>
  </div>
</template>

<style scoped>
.section-title,
.field-row-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
}
.section-title {
  margin: 32px 0 14px;
  padding-top: 4px;
}
.section-title h3 {
  margin: 0 0 6px;
}
.field-row {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 18px 16px;
  margin: 14px 0;
  padding: 18px;
  border: 1px solid #dce5e9;
  border-radius: 10px;
  background: #f8fafb;
}
.field-row-heading {
  grid-column: 1 / -1;
  padding-bottom: 10px;
  border-bottom: 1px solid #e5ecef;
}
.field-shell {
  display: grid;
  gap: 8px;
}
.validation-field {
  grid-column: 1 / 3;
}
.required-field {
  display: flex;
  align-items: flex-end;
  min-height: 40px;
  padding-bottom: 8px;
}
@media (max-width: 900px) {
  .field-row {
    grid-template-columns: 1fr;
  }
  .validation-field {
    grid-column: auto;
  }
}
</style>
