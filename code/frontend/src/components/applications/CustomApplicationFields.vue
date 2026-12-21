<script setup lang="ts">
import type { AttachmentView, PublishedTemplate } from "@/api/types";
import AttachmentPicker from "@/components/AttachmentPicker.vue";

const selectedTemplate = defineModel<number | undefined>("selectedTemplate", {
  required: true,
});
const values = defineModel<Record<number, string>>("values", {
  required: true,
});
const attachmentIds = defineModel<Record<number, number[]>>("attachmentIds", {
  required: true,
});

const props = defineProps<{
  templates: PublishedTemplate[];
  files: AttachmentView[];
  editing: boolean;
}>();
const emit = defineEmits<{ uploaded: [file: AttachmentView] }>();

function selectOptions(field: PublishedTemplate["fields"][number]): string[] {
  if (field.dataType !== "SELECT" || !field.validationRule) return [];
  try {
    const parsed = JSON.parse(field.validationRule) as { options?: unknown };
    return Array.isArray(parsed.options)
      ? parsed.options.filter(
          (option): option is string => typeof option === "string",
        )
      : [];
  } catch {
    return [];
  }
}
</script>

<template>
  <el-form-item label="已发布模板" class="span-2">
    <el-select
      v-model="selectedTemplate"
      :disabled="editing"
      placeholder="请选择"
    >
      <el-option
        v-for="template in templates"
        :key="template.templateVersionId"
        :value="template.templateVersionId"
        :label="`${template.templateName} v${template.versionNo}`"
      />
    </el-select>
  </el-form-item>
  <el-form-item
    v-for="field in props.templates.find(
      (item) => item.templateVersionId === selectedTemplate,
    )?.fields || []"
    :key="field.id"
    :label="field.label"
    class="span-2"
  >
    <AttachmentPicker
      v-if="field.dataType === 'ATTACHMENT'"
      :model-value="attachmentIds[field.id] || []"
      :files="files"
      @update:model-value="(value) => (attachmentIds[field.id] = value)"
      @uploaded="emit('uploaded', $event)"
    />
    <el-select
      v-else-if="field.dataType === 'SELECT'"
      v-model="values[field.id]"
      clearable
    >
      <el-option
        v-for="option in selectOptions(field)"
        :key="option"
        :value="option"
        :label="option"
      />
    </el-select>
    <el-select
      v-else-if="field.dataType === 'BOOLEAN'"
      v-model="values[field.id]"
      clearable
    >
      <el-option label="是" value="true" /><el-option
        label="否"
        value="false"
      />
    </el-select>
    <el-date-picker
      v-else-if="field.dataType === 'DATE'"
      v-model="values[field.id]"
      type="date"
      value-format="YYYY-MM-DD"
    />
    <el-date-picker
      v-else-if="field.dataType === 'DATETIME'"
      v-model="values[field.id]"
      type="datetime"
      value-format="YYYY-MM-DDTHH:mm:ss"
    />
    <el-input
      v-else
      v-model="values[field.id]"
      :type="
        field.dataType === 'TEXTAREA'
          ? 'textarea'
          : field.dataType === 'INTEGER' || field.dataType === 'DECIMAL'
            ? 'number'
            : 'text'
      "
      :step="field.dataType === 'INTEGER' ? '1' : 'any'"
    />
  </el-form-item>
</template>
