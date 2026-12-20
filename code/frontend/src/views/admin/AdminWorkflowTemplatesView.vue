<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElAlert, ElButton, ElCard, ElCheckbox, ElDialog, ElInput, ElMessage, ElOption, ElSelect, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { createWorkflowTemplate, createWorkflowTemplateVersion, listUsers, listWorkflowTemplates, publishWorkflowTemplate, saveWorkflowTemplateDraft, setWorkflowTemplateEnabled, templateDepartments, type AdminDepartment, type AdminUser, type WorkflowTemplate, type WorkflowTemplateDraft, type WorkflowTemplateField, type WorkflowTemplateNode } from '@/api/admin'
import { readableHttpError } from '@/api/http'
import WorkflowFlowPreview from '@/components/workflow/WorkflowFlowPreview.vue'
import {
  blankWorkflowNode,
  moveWorkflowNode,
  toWorkflowNodeEditorModel,
  toWorkflowTemplateNode,
  type WorkflowNodeEditorModel,
} from '@/components/workflow/workflowVisualization'

const items = ref<WorkflowTemplate[]>([]), total = ref(0), departments = ref<AdminDepartment[]>([]), users = ref<AdminUser[]>([])
const selected = ref<WorkflowTemplate | null>(null), selectedVersionId = ref<number | null>(null), busy = ref(false), creating = ref(false)
const query = reactive({ status: '', keyword: '', page: 0, size: 20 })
const form = reactive({ name: '', description: '', departmentScope: 'ALL_DEPARTMENTS', departmentIds: [] as number[], fields: [] as WorkflowTemplateField[], nodes: [] as WorkflowNodeEditorModel[] })
const definitionHash = ref<string | null>(null)
const selectedNodeKey = ref<string | null>(null)
const publishPreviewOpen = ref(false)
const currentVersion = computed(() => selected.value?.versions.find(v => v.id === selectedVersionId.value) || null)
const editable = computed(() => creating.value || currentVersion.value?.status === 'DRAFT')
const selectedNodeIndex = computed(() => form.nodes.findIndex(node => node.clientKey === selectedNodeKey.value))
const selectedNode = computed(() => selectedNodeIndex.value >= 0 ? form.nodes[selectedNodeIndex.value] : null)
const statusLabel: Record<string, string> = { DRAFT: '草稿', PUBLISHED: '已启用', DISABLED: '已停用' }

function addField() { form.fields.push({ fieldKey: '', label: '', dataType: 'TEXT', required: true, validationRule: null }) }
function addNode() {
  const node = blankWorkflowNode()
  form.nodes.push(node)
  selectedNodeKey.value = node.clientKey
}
function selectNode(clientKey: string) { selectedNodeKey.value = clientKey }
function moveNodeByKey(clientKey: string, offset: -1 | 1) {
  const index = form.nodes.findIndex(node => node.clientKey === clientKey)
  moveWorkflowNode(form.nodes, index, offset)
}
function removeSelectedNode() {
  const index = selectedNodeIndex.value
  if (index < 0) return
  form.nodes.splice(index, 1)
  selectedNodeKey.value = form.nodes[Math.min(index, form.nodes.length - 1)]?.clientKey ?? null
}
function changeApprovalMode(mode: string) {
  if (!selectedNode.value) return
  selectedNode.value.approvalMode = mode
  if (mode === 'SINGLE') selectedNode.value.ruleType = 'APPLICANT_DEPARTMENT_DUTY'
  else selectedNode.value.ruleType = 'DIRECT_USERS'
}
function loadVersion(template: WorkflowTemplate, versionId?: number) {
  selected.value = template
  const version = versionId ? template.versions.find(v => v.id === versionId) : template.versions[0]
  selectedVersionId.value = version?.id ?? null
  creating.value = false
  form.name = template.name; form.description = template.description || ''
  form.departmentScope = version?.departmentScope || 'ALL_DEPARTMENTS'; form.departmentIds = [...(version?.departmentIds || [])]
  form.fields = (version?.fields || []).map(field => ({ ...field }))
  form.nodes = (version?.nodes || []).map(toWorkflowNodeEditorModel)
  selectedNodeKey.value = form.nodes[0]?.clientKey ?? null
  definitionHash.value = version?.definitionHash ?? null
  publishPreviewOpen.value = false
}
function newTemplate() {
  selected.value = null; selectedVersionId.value = null; creating.value = true; definitionHash.value = null
  form.name = ''; form.description = ''; form.departmentScope = 'ALL_DEPARTMENTS'; form.departmentIds = []; form.fields = []; form.nodes = []; selectedNodeKey.value = null; publishPreviewOpen.value = false
}
async function loadList() {
  busy.value = true
  try { const params: Record<string, unknown> = { page: query.page, size: query.size }; if (query.status) params.status = query.status; if (query.keyword.trim()) params.keyword = query.keyword.trim(); const result = await listWorkflowTemplates(params); items.value = result.items; total.value = result.total }
  catch (error) { ElMessage.error(readableHttpError(error)) } finally { busy.value = false }
}
function payload(): WorkflowTemplateDraft {
  const fields = form.fields.map(field => ({ ...field, fieldKey: field.fieldKey.trim(), label: field.label.trim(), validationRule: field.validationRule?.trim() || null }))
  const nodes: WorkflowTemplateNode[] = form.nodes.map(toWorkflowTemplateNode)
  return { name: form.name.trim(), description: form.description.trim() || null, departmentScope: form.departmentScope, departmentIds: form.departmentScope === 'SELECTED_DEPARTMENTS' ? [...form.departmentIds] : [], fields, nodes, expectedDefinitionHash: definitionHash.value, idempotencyKey: crypto.randomUUID() }
}
function validateForm() {
  if (!form.name.trim()) throw new Error('请填写模板名称')
  if (form.departmentScope === 'SELECTED_DEPARTMENTS' && !form.departmentIds.length) throw new Error('请选择至少一个适用部门')
  if (form.fields.some(field => !field.fieldKey.trim() || !field.label.trim())) throw new Error('字段 key 和显示名称不能为空')
  if (form.nodes.some(node => !node.nodeName.trim()
    || (node.ruleType === 'DIRECT_USER' && !node.userId)
    || (node.ruleType === 'DIRECT_USERS' && node.userIds.length < 2)
    || (node.ruleType === 'APPLICANT_DEPARTMENT_DUTY' && !node.dutyKey.trim())
    || (node.approvalMode === 'SINGLE' && node.ruleType === 'DIRECT_USERS')
    || (node.approvalMode !== 'SINGLE' && node.ruleType !== 'DIRECT_USERS'))) throw new Error('请补全节点名称和审批人配置；会签/或签至少选择两名审批人')
  for (const node of form.nodes) if (node.conditionRule.trim()) JSON.parse(node.conditionRule)
}
async function save() {
  try { validateForm() } catch (error) { ElMessage.warning(error instanceof Error ? error.message : '模板配置不完整'); return }
  busy.value = true
  try {
    const body = payload()
    const result = creating.value ? await createWorkflowTemplate(body) : await saveWorkflowTemplateDraft(selected.value!.id, selectedVersionId.value!, body)
    loadVersion(result); await loadList(); ElMessage.success('草稿已保存')
  } catch (error) { ElMessage.error(readableHttpError(error)) } finally { busy.value = false }
}
async function createVersion() {
  if (!selected.value) return
  busy.value = true
  try { const result = await createWorkflowTemplateVersion(selected.value.id); loadVersion(result); await loadList(); ElMessage.success('已创建下一版本草稿') }
  catch (error) { ElMessage.error(readableHttpError(error)) } finally { busy.value = false }
}
function requestPublish() {
  try { validateForm() } catch (error) { ElMessage.warning(error instanceof Error ? error.message : '模板配置不完整'); return }
  publishPreviewOpen.value = true
}
async function publish() {
  if (!selected.value || !selectedVersionId.value) return
  busy.value = true
  try { const result = await publishWorkflowTemplate(selected.value.id, selectedVersionId.value); loadVersion(result); await loadList(); ElMessage.success('模板版本已发布') }
  catch (error) { ElMessage.error(readableHttpError(error)) } finally { busy.value = false }
}
async function toggleEnabled(enabled: boolean) {
  if (!selected.value) return
  busy.value = true
  try { const result = await setWorkflowTemplateEnabled(selected.value.id, enabled); loadVersion(result); await loadList(); ElMessage.success(enabled ? '模板已启用' : '模板已停用') }
  catch (error) { ElMessage.error(readableHttpError(error)) } finally { busy.value = false }
}
async function loadOptions() {
  try { departments.value = await templateDepartments(); const page = await listUsers({ status: 'ACTIVE', page: 0, size: 100 }); users.value = page.items }
  catch (error) { ElMessage.error(readableHttpError(error)) }
}
onMounted(() => { void Promise.all([loadList(), loadOptions()]) })
</script>

<template>
  <section>
    <div class="page-heading"><div><p class="eyebrow">系统管理</p><h1>流程模板</h1></div><el-button type="primary" @click="newTemplate">新建模板</el-button></div>
    <div class="template-layout">
      <el-card class="template-list">
        <div class="toolbar"><el-select v-model="query.status" clearable placeholder="全部状态"><el-option label="草稿" value="DRAFT"/><el-option label="已启用" value="PUBLISHED"/><el-option label="已停用" value="DISABLED"/></el-select><el-input v-model="query.keyword" clearable placeholder="名称或模板 key" @keyup.enter="query.page=0;loadList()"/><el-button @click="query.page=0;loadList()">查询</el-button></div>
        <el-table :data="items" v-loading="busy" highlight-current-row @row-click="(row: WorkflowTemplate)=>loadVersion(row)">
          <el-table-column prop="name" label="模板" min-width="140"/><el-table-column label="版本" width="78"><template #default="s">v{{s.row.versions[0]?.versionNo ?? '—'}}</template></el-table-column><el-table-column label="状态" width="90"><template #default="s"><el-tag>{{statusLabel[s.row.status] || s.row.status}}</el-tag></template></el-table-column>
        </el-table><el-pagination layout="total, prev, pager, next" :total="total" :page-size="query.size" :current-page="query.page+1" @current-change="(p:number)=>{query.page=p-1;loadList()}"/>
      </el-card>

      <el-card class="editor-card">
        <template v-if="creating || selected">
          <div class="editor-heading"><div><h2>{{creating?'新建模板':form.name || selected?.name}}</h2><p class="muted">{{creating?'保存后会生成第一版草稿。':`模板 key：${selected?.templateKey} · 状态：${statusLabel[selected?.status || ''] || selected?.status}`}}</p></div>
            <div v-if="selected" class="actions"><el-button v-if="selected.status==='PUBLISHED'" :loading="busy" @click="toggleEnabled(false)">停用</el-button><el-button v-if="selected.status==='DISABLED'" type="success" :loading="busy" @click="toggleEnabled(true)">启用</el-button><el-button v-if="currentVersion?.status==='PUBLISHED'" :loading="busy" @click="createVersion">创建新版本</el-button></div>
          </div>
          <el-alert v-if="selected && currentVersion?.status==='PUBLISHED'" title="已发布版本不可编辑。创建新版本后再修改，已有审批实例继续使用提交时保存的流程快照。" type="info" :closable="false" show-icon/>
          <el-alert v-if="selected && selected.status==='DISABLED'" title="停用只阻止新的申请选用此模板，不改动已创建的流程实例。" type="warning" :closable="false" show-icon/>
          <div v-if="selected?.versions.length" class="version-row"><span>查看版本</span><el-select :model-value="selectedVersionId" @change="id=>loadVersion(selected!,id)"><el-option v-for="version in selected.versions" :key="version.id" :label="`v${version.versionNo} · ${statusLabel[version.status]||version.status}`" :value="version.id"/></el-select></div>
          <el-form label-position="top" class="template-form">
            <el-form-item label="模板名称"><el-input v-model="form.name" maxlength="120" :disabled="!editable || (selected?.status!=='DRAFT' && !!currentVersion?.status)"/></el-form-item>
            <el-form-item label="说明"><el-input v-model="form.description" type="textarea" maxlength="1000" :disabled="!editable"/></el-form-item>
            <el-form-item label="适用范围"><el-select v-model="form.departmentScope" :disabled="!editable"><el-option label="所有活动部门" value="ALL_DEPARTMENTS"/><el-option label="指定部门" value="SELECTED_DEPARTMENTS"/></el-select></el-form-item>
            <el-form-item v-if="form.departmentScope==='SELECTED_DEPARTMENTS'" label="适用部门"><el-select v-model="form.departmentIds" multiple filterable :disabled="!editable"><el-option v-for="department in departments.filter(d=>d.status==='ACTIVE')" :key="department.id" :value="department.id" :label="department.name"/></el-select></el-form-item>
          </el-form>

          <div class="section-title"><h3>申请字段</h3><el-button v-if="editable" @click="addField">新增字段</el-button></div>
          <el-alert title='受控校验规则 JSON：文本使用 {"minLength":1,"maxLength":200}；数字使用 {"min":0,"max":100}；单选使用 {"options":["选项一","选项二"]}。服务端发布和提交时都会校验。' type="info" :closable="false"/>
          <div v-for="(field,index) in form.fields" :key="index" class="field-row"><el-input v-model="field.fieldKey" placeholder="字段 key" :disabled="!editable"/><el-input v-model="field.label" placeholder="显示名称" :disabled="!editable"/><el-select v-model="field.dataType" :disabled="!editable"><el-option v-for="type in ['TEXT','TEXTAREA','INTEGER','DECIMAL','DATE','DATETIME','BOOLEAN','SELECT','ATTACHMENT']" :key="type" :value="type" :label="type"/></el-select><el-checkbox v-model="field.required" :disabled="!editable">必填</el-checkbox><el-input v-model="field.validationRule" placeholder="校验规则 JSON（可选）" :disabled="!editable"/><el-button v-if="editable" type="danger" link @click="form.fields.splice(index,1)">移除</el-button></div>

          <div class="section-title"><div><h3>流程预览</h3><p class="muted">开始、审批节点和结束按后端真实数组顺序展示；条件只表示节点可能跳过。</p></div><el-tag :type="editable?'warning':'info'">{{editable?'草稿可编辑':'只读版本'}}</el-tag></div>
          <WorkflowFlowPreview
            :nodes="form.nodes"
            :users="users"
            :selected-key="selectedNodeKey"
            :editable="editable"
            @select="selectNode"
            @move="moveNodeByKey"
          />

          <div class="section-title"><div><h3>审批节点配置</h3><p class="muted">点击预览中的节点查看和编辑；发布至少需要两个节点。</p></div><el-button v-if="editable" @click="addNode">新增节点</el-button></div>
          <el-alert v-if="!form.nodes.length" title="当前流程没有审批节点。请新增至少两个节点后再发布。" type="warning" :closable="false" show-icon/>
          <el-card v-if="selectedNode" :key="selectedNode.clientKey" class="node-card selected-node-editor" shadow="never">
            <div class="node-title"><strong>节点 {{selectedNodeIndex+1}} · {{selectedNode.nodeName.trim() || '未命名节点'}}</strong><div v-if="editable"><el-button link :disabled="selectedNodeIndex===0" @click="moveNodeByKey(selectedNode.clientKey,-1)">上移</el-button><el-button link :disabled="selectedNodeIndex===form.nodes.length-1" @click="moveNodeByKey(selectedNode.clientKey,1)">下移</el-button><el-button type="danger" link @click="removeSelectedNode">删除</el-button></div></div>
            <div class="node-grid"><el-form-item label="节点名称"><el-input v-model="selectedNode.nodeName" :disabled="!editable"/></el-form-item><el-form-item label="审批模式"><el-select :model-value="selectedNode.approvalMode" :disabled="!editable" @change="changeApprovalMode"><el-option label="单人审批" value="SINGLE"/><el-option label="会签（全部同意）" value="ALL"/><el-option label="或签（任一同意）" value="ANY_ONE"/></el-select></el-form-item><el-form-item label="审批人规则"><el-select v-model="selectedNode.ruleType" :disabled="!editable"><el-option v-if="selectedNode.approvalMode==='SINGLE'" label="申请人部门岗位" value="APPLICANT_DEPARTMENT_DUTY"/><el-option v-if="selectedNode.approvalMode==='SINGLE'" label="指定用户" value="DIRECT_USER"/><el-option v-else label="指定多名用户" value="DIRECT_USERS"/></el-select></el-form-item>
              <el-form-item v-if="selectedNode.ruleType==='APPLICANT_DEPARTMENT_DUTY'" label="岗位 dutyKey"><el-input v-model="selectedNode.dutyKey" placeholder="例如 DEPARTMENT_MANAGER" :disabled="!editable"/></el-form-item><el-form-item v-else-if="selectedNode.ruleType==='DIRECT_USER'" label="指定审批人"><el-select v-model="selectedNode.userId" filterable :disabled="!editable"><el-option v-for="user in users" :key="user.userId" :value="user.userId" :label="`${user.fullName} (${user.username})`"/></el-select></el-form-item><el-form-item v-else label="指定审批人（至少两名）"><el-select v-model="selectedNode.userIds" multiple filterable :disabled="!editable"><el-option v-for="user in users" :key="user.userId" :value="user.userId" :label="`${user.fullName} (${user.username})`"/></el-select></el-form-item>
            </div>
            <el-alert v-if="selectedNode.approvalMode==='ALL'" title="会签节点需要全部审批人同意；任一人拒绝即结束节点并取消其他待办。" type="info" :closable="false"/>
            <el-alert v-if="selectedNode.approvalMode==='ANY_ONE'" title="或签节点任一审批人同意即通过；只有全部拒绝时节点才拒绝。" type="info" :closable="false"/>
            <el-form-item label="条件表达式 JSON（留空表示 ALWAYS；条件不满足时跳过该节点）"><el-input v-model="selectedNode.conditionRule" type="textarea" :rows="3" placeholder='{"schemaVersion":1,"root":{"type":"ALWAYS"}}' :disabled="!editable"/></el-form-item>
          </el-card>
          <el-alert v-if="editable" title="审批人规则和条件表达式使用后端现有 JSON 契约；保存为草稿不会发布，只有显式点击发布后员工才可选择。" type="info" :closable="false"/>
          <div v-if="editable" class="actions"><el-button :loading="busy" @click="save">保存草稿</el-button><el-button v-if="!creating && currentVersion?.status==='DRAFT'" type="primary" :loading="busy" @click="requestPublish">发布前预览</el-button></div>
          <el-empty v-if="!creating && !selected?.versions.length" description="此模板还没有版本"/>
        </template>
        <el-empty v-else description="选择已有模板，或新建一个流程模板"/>
      </el-card>
    </div>

    <el-dialog v-model="publishPreviewOpen" title="发布前流程预览" width="min(1080px, 92vw)" :close-on-click-modal="!busy">
      <div class="publish-meta">
        <span><b>模板：</b>{{form.name || '未命名模板'}}</span>
        <span><b>版本：</b>{{currentVersion ? `v${currentVersion.versionNo}` : '尚未创建'}}</span>
        <span><b>当前状态：</b>{{currentVersion ? (statusLabel[currentVersion.status] || currentVersion.status) : '草稿'}}</span>
      </div>
      <WorkflowFlowPreview :nodes="form.nodes" :users="users" :selected-key="null" compact/>
      <el-alert class="publish-note" title="发布后此版本不可直接编辑；后续修改必须创建新版本。已有审批实例继续使用提交时冻结的定义、规则和审批人快照。" type="info" :closable="false" show-icon/>
      <template #footer><el-button :disabled="busy" @click="publishPreviewOpen=false">返回编辑</el-button><el-button type="primary" :loading="busy" @click="publish">确认发布</el-button></template>
    </el-dialog>
  </section>
</template>

<style scoped>
.template-layout{display:grid;grid-template-columns:minmax(300px,0.8fr) minmax(640px,1.8fr);gap:18px;align-items:start}.template-list,.editor-card{min-width:0}.editor-card{max-height:calc(100vh - 120px);overflow:auto}.editor-heading,.section-title,.node-title{display:flex;justify-content:space-between;align-items:center;gap:12px}.editor-heading h2,.section-title h3{margin:0 0 6px}.section-title{margin:24px 0 12px}.version-row{display:flex;align-items:center;gap:12px;margin:16px 0}.template-form{display:grid;grid-template-columns:1fr 1fr;gap:0 14px}.template-form :deep(.el-form-item__content){width:100%}.template-form :deep(.el-select){width:100%}.field-row{display:grid;grid-template-columns:1fr 1fr 1fr auto 1.5fr auto;gap:8px;margin:8px 0}.node-card{margin:10px 0 14px}.selected-node-editor{border-color:#bfdbfe;background:#fdfefe}.node-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 14px}.node-grid :deep(.el-form-item__content),.node-grid :deep(.el-select){width:100%}.actions{display:flex;justify-content:flex-end;gap:8px;margin-top:18px}.muted{color:var(--el-text-color-secondary);margin:6px 0 14px}.toolbar{display:flex;gap:8px;margin-bottom:12px}.toolbar .el-select{width:130px}.toolbar .el-input{min-width:140px}.publish-meta{display:flex;gap:18px;flex-wrap:wrap;margin-bottom:14px;color:#475569}.publish-note{margin-top:14px}@media(max-width:1000px){.template-layout{grid-template-columns:1fr}.editor-card{max-height:none}.field-row{grid-template-columns:1fr 1fr}.template-form{grid-template-columns:1fr}.node-grid{grid-template-columns:1fr}}@media(max-width:680px){.field-row{grid-template-columns:1fr}.editor-heading,.section-title,.node-title{align-items:flex-start;flex-direction:column}.publish-meta{flex-direction:column;gap:6px}}
</style>
