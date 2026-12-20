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
    <div class="attachment-upload">
      <input ref="input" type="file" accept=".jpg,.jpeg,.png,.pdf,image/jpeg,image/png,application/pdf"
        :disabled="disabled || busy" @change="upload" />
      <span class="attachment-hint">支持 JPEG、PNG、PDF，单文件不超过 10 MB；数量和累计容量受系统配置限制</span>
    </div>
    <div v-if="modelValue.length" class="attachment-list">
      <div v-for="id in modelValue" :key="id" class="attachment-row">
        <el-tag>{{ fileById(id)?.originalName || `附件 ${id}` }}</el-tag>
        <span class="attachment-actions"><el-button text size="small" @click="download(id)">下载</el-button><el-button text size="small" type="danger" :disabled="disabled" @click="remove(id)">移除</el-button></span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.attachment-picker{display:flex;flex-direction:column;gap:12px;min-width:0}.attachment-upload{display:flex;align-items:center;gap:14px;min-width:0;padding:12px 14px;border:1px dashed #c9d5de;border-radius:9px;background:#f8fafb}.attachment-upload input{min-width:230px;max-width:100%;color:#526675}.attachment-upload input::file-selector-button{margin-right:10px;padding:7px 12px;border:1px solid #b9c8d3;border-radius:6px;background:#fff;color:#2f4858;cursor:pointer}.attachment-upload input::file-selector-button:hover{border-color:#409eff;color:#2876bd}.attachment-hint{color:var(--el-text-color-secondary);font-size:12px;line-height:1.55}.attachment-list{display:flex;flex-direction:column;gap:8px}.attachment-row{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%;padding:7px 10px;border-radius:7px;background:#f5f7f9}.attachment-actions{display:flex;align-items:center;white-space:nowrap}
@media(max-width:720px){.attachment-upload{align-items:flex-start;flex-direction:column}.attachment-upload input{min-width:0;width:100%}}
</style>
