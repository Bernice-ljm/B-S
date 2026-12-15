<script setup lang="ts">
import { ref } from 'vue'
import { ElButton, ElMessage, ElTag } from 'element-plus'
import { attachmentsApi } from '@/api/applications'
import { readableHttpError } from '@/api/http'
import type { AttachmentView } from '@/api/types'

const props = defineProps<{ modelValue: number[]; files: AttachmentView[]; disabled?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: number[]]; uploaded: [file: AttachmentView] }>()
const busy = ref(false)
const fileById = (id: number) => props.files.find(file => file.id === id)

async function upload(event: Event) {
  const target = event.target as HTMLInputElement
  const file = target.files?.[0]
  target.value = ''
  if (!file || busy.value) return
  busy.value = true
  try {
    const uploaded = await attachmentsApi.upload(file)
    emit('uploaded', uploaded)
    emit('update:modelValue', [...props.modelValue, uploaded.id])
    ElMessage.success('附件已安全上传')
  } catch (error) { ElMessage.error(readableHttpError(error)) }
  finally { busy.value = false }
}

async function download(id: number) {
  const metadata = fileById(id)
  if (!metadata) return
  try {
    const blob = await attachmentsApi.download(id)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = metadata.originalName
    link.click()
    URL.revokeObjectURL(url)
  } catch (error) { ElMessage.error(readableHttpError(error)) }
}

function remove(id: number) { emit('update:modelValue', props.modelValue.filter(value => value !== id)) }
</script>

<template>
  <div class="attachment-picker">
    <input ref="input" type="file" accept=".jpg,.jpeg,.png,.pdf,image/jpeg,image/png,application/pdf"
      :disabled="disabled || busy" @change="upload" />
    <span class="attachment-hint">JPEG、PNG 或 PDF，单个文件不超过 10 MB</span>
    <div v-for="id in modelValue" :key="id" class="attachment-row">
      <el-tag>{{ fileById(id)?.originalName || `附件 ${id}` }}</el-tag>
      <el-button text size="small" @click="download(id)">下载</el-button>
      <el-button text size="small" type="danger" :disabled="disabled" @click="remove(id)">移除</el-button>
    </div>
  </div>
</template>

<style scoped>
.attachment-picker{display:flex;flex-wrap:wrap;align-items:center;gap:8px}.attachment-hint{color:var(--el-text-color-secondary);font-size:12px}.attachment-row{display:flex;align-items:center;gap:4px;width:100%}
</style>
