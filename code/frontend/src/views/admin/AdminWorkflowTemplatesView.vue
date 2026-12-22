<script setup lang="ts">
import { computed, onMounted, reactive, ref, toRef } from "vue";
import {
  ElAlert,
  ElButton,
  ElCard,
  ElDialog,
  ElInput,
  ElOption,
  ElSelect,
  ElTag,
} from "element-plus";
import {
  createWorkflowTemplate,
  createWorkflowTemplateVersion,
  listUsers,
  listWorkflowTemplates,
  publishWorkflowTemplate,
  saveWorkflowTemplateDraft,
  setWorkflowTemplateEnabled,
  templateDepartments,
  type AdminDepartment,
  type AdminUser,
  type WorkflowTemplate,
  type WorkflowTemplateDraft,
  type WorkflowTemplateField,
  type WorkflowTemplateNode,
} from "@/api/admin";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";
import WorkflowFlowPreview from "@/components/workflow/WorkflowFlowPreview.vue";
import WorkflowTemplateFieldsEditor from "@/components/workflow/WorkflowTemplateFieldsEditor.vue";
import WorkflowTemplateListPanel from "@/components/workflow/WorkflowTemplateListPanel.vue";
import WorkflowTemplateNodeEditor from "@/components/workflow/WorkflowTemplateNodeEditor.vue";
import { useWorkflowNodeEditor } from "@/composables/useWorkflowNodeEditor";
import {
  toWorkflowNodeEditorModel,
  toWorkflowTemplateNode,
  type WorkflowNodeEditorModel,
} from "@/components/workflow/workflowVisualization";

const items = ref<WorkflowTemplate[]>([]),
  total = ref(0),
  departments = ref<AdminDepartment[]>([]),
  users = ref<AdminUser[]>([]);
const selected = ref<WorkflowTemplate | null>(null),
  selectedVersionId = ref<number | null>(null),
  busy = ref(false),
  creating = ref(false);
const query = reactive({ status: "", keyword: "", page: 0, size: 20 });
const form = reactive({
  name: "",
  description: "",
  departmentScope: "ALL_DEPARTMENTS",
  departmentIds: [] as number[],
  fields: [] as WorkflowTemplateField[],
  nodes: [] as WorkflowNodeEditorModel[],
});
const definitionHash = ref<string | null>(null);
const selectedNodeKey = ref<string | null>(null);
const publishPreviewOpen = ref(false);
const currentVersion = computed(
  () =>
    selected.value?.versions.find((v) => v.id === selectedVersionId.value) ||
    null,
);
const editable = computed(
  () => creating.value || currentVersion.value?.status === "DRAFT",
);
const {
  select: selectNode,
  move: moveNodeByKey,
} = useWorkflowNodeEditor(toRef(form, "nodes"), selectedNodeKey);
const statusLabel: Record<string, string> = {
  DRAFT: "草稿",
  PUBLISHED: "已启用",
  DISABLED: "已停用",
};

function loadVersion(template: WorkflowTemplate, versionId?: number) {
  selected.value = template;
  const version = versionId
    ? template.versions.find((v) => v.id === versionId)
    : template.versions[0];
  selectedVersionId.value = version?.id ?? null;
  creating.value = false;
  form.name = template.name;
  form.description = template.description || "";
  form.departmentScope = version?.departmentScope || "ALL_DEPARTMENTS";
  form.departmentIds = [...(version?.departmentIds || [])];
  form.fields = (version?.fields || []).map((field) => ({ ...field }));
  form.nodes = (version?.nodes || []).map(toWorkflowNodeEditorModel);
  selectedNodeKey.value = form.nodes[0]?.clientKey ?? null;
  definitionHash.value = version?.definitionHash ?? null;
  publishPreviewOpen.value = false;
}
function newTemplate() {
  selected.value = null;
  selectedVersionId.value = null;
  creating.value = true;
  definitionHash.value = null;
  form.name = "";
  form.description = "";
  form.departmentScope = "ALL_DEPARTMENTS";
  form.departmentIds = [];
  form.fields = [];
  form.nodes = [];
  selectedNodeKey.value = null;
  publishPreviewOpen.value = false;
}
async function loadList() {
  busy.value = true;
  try {
    const params: Record<string, unknown> = {
      page: query.page,
      size: query.size,
    };
    if (query.status) {
      params.status = query.status;
    }
    if (query.keyword.trim()) {
      params.keyword = query.keyword.trim();
    }
    const result = await listWorkflowTemplates(params);
    items.value = result.items;
    total.value = result.total;
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}
function payload(): WorkflowTemplateDraft {
  const fields = form.fields.map((field) => ({
    ...field,
    fieldKey: field.fieldKey.trim(),
    label: field.label.trim(),
    validationRule: field.validationRule?.trim() || null,
  }));
  const nodes: WorkflowTemplateNode[] = form.nodes.map(toWorkflowTemplateNode);
  return {
    name: form.name.trim(),
    description: form.description.trim() || null,
    departmentScope: form.departmentScope,
    departmentIds:
      form.departmentScope === "SELECTED_DEPARTMENTS"
        ? [...form.departmentIds]
        : [],
    fields,
    nodes,
    expectedDefinitionHash: definitionHash.value,
    idempotencyKey: crypto.randomUUID(),
  };
}
function validateForm() {
  if (!form.name.trim()) {
    throw new Error("请填写模板名称");
  }
  if (
    form.departmentScope === "SELECTED_DEPARTMENTS" &&
    !form.departmentIds.length
  ) {
    throw new Error("请选择至少一个适用部门");
  }
  if (
    form.fields.some((field) => !field.fieldKey.trim() || !field.label.trim())
  ) {
    throw new Error("字段 key 和显示名称不能为空");
  }
  if (
    form.nodes.some(
      (node) =>
        !node.nodeName.trim() ||
        (node.ruleType === "DIRECT_USER" && !node.userId) ||
        (node.ruleType === "DIRECT_USERS" && node.userIds.length < 2) ||
        (node.ruleType === "APPLICANT_DEPARTMENT_DUTY" &&
          !node.dutyKey.trim()) ||
        (node.approvalMode === "SINGLE" && node.ruleType === "DIRECT_USERS") ||
        (node.approvalMode !== "SINGLE" && node.ruleType !== "DIRECT_USERS"),
    )
  ) {
    throw new Error("请补全节点名称和审批人配置；会签/或签至少选择两名审批人");
  }
  for (const node of form.nodes) {
    if (node.conditionRule.trim()) {
      JSON.parse(node.conditionRule);
    }
  }
}
async function save() {
  try {
    validateForm();
  } catch (error) {
    await showActionFeedback(
      error instanceof Error ? error.message : "模板配置不完整",
      { type: "warning" },
    );
    return;
  }
  busy.value = true;
  try {
    const body = payload();
    const result = creating.value
      ? await createWorkflowTemplate(body)
      : await saveWorkflowTemplateDraft(
          selected.value!.id,
          selectedVersionId.value!,
          body,
        );
    loadVersion(result);
    await showActionFeedback("模板草稿已保存。");
    await loadList();
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}
async function createVersion() {
  if (!selected.value) return;
  if (
    !(await confirmAction(
      "将以当前已发布版本为基础创建下一版本草稿，是否继续？",
      "创建新版本",
      "info",
    ))
  )
    return;
  busy.value = true;
  try {
    const result = await createWorkflowTemplateVersion(selected.value.id);
    loadVersion(result);
    await showActionFeedback("已创建下一版本草稿。");
    await loadList();
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}
async function requestPublish() {
  try {
    validateForm();
  } catch (error) {
    await showActionFeedback(
      error instanceof Error ? error.message : "模板配置不完整",
      { type: "warning" },
    );
    return;
  }
  publishPreviewOpen.value = true;
}
async function publish() {
  if (!selected.value || !selectedVersionId.value) return;
  busy.value = true;
  try {
    const result = await publishWorkflowTemplate(
      selected.value.id,
      selectedVersionId.value,
    );
    loadVersion(result);
    publishPreviewOpen.value = false;
    await showActionFeedback("模板版本已发布，员工现在可以使用。");
    await loadList();
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}
async function toggleEnabled(enabled: boolean) {
  if (!selected.value) return;
  if (
    !(await confirmAction(
      enabled
        ? "启用后员工可以重新选择该模板，是否继续？"
        : "停用后员工将不能新选该模板，已有流程实例不受影响。是否继续？",
      enabled ? "启用模板" : "停用模板",
    ))
  )
    return;
  busy.value = true;
  try {
    const result = await setWorkflowTemplateEnabled(selected.value.id, enabled);
    loadVersion(result);
    await showActionFeedback(enabled ? "模板已启用。" : "模板已停用。");
    await loadList();
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}
async function loadOptions() {
  try {
    departments.value = await templateDepartments();
    const page = await listUsers({ status: "ACTIVE", page: 0, size: 100 });
    users.value = page.items;
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  }
}
onMounted(() => {
  void Promise.all([loadList(), loadOptions()]);
});
</script>

<template>
  <section>
    <div class="page-heading">
      <div><h1>流程模板</h1></div>
      <el-button type="primary" @click="newTemplate">新建模板</el-button>
    </div>
    <div class="template-layout">
      <WorkflowTemplateListPanel
        v-model:query="query"
        :items="items"
        :total="total"
        :busy="busy"
        :selected-id="selected?.id ?? null"
        :status-labels="statusLabel"
        @search="loadList"
        @select="loadVersion"
      />

      <el-card class="editor-card">
        <template v-if="creating || selected">
          <div class="editor-heading">
            <div>
              <h2>{{ creating ? "新建模板" : form.name || selected?.name }}</h2>
              <p class="muted">
                {{
                  creating
                    ? "保存后会生成第一版草稿。"
                    : `模板编号：${selected?.templateKey} · 状态：${statusLabel[selected?.status || ""] || selected?.status}`
                }}
              </p>
            </div>
            <div v-if="selected" class="actions">
              <el-button
                v-if="selected.status === 'PUBLISHED'"
                :loading="busy"
                @click="toggleEnabled(false)"
                >停用</el-button
              ><el-button
                v-if="selected.status === 'DISABLED'"
                type="success"
                :loading="busy"
                @click="toggleEnabled(true)"
                >启用</el-button
              ><el-button
                v-if="currentVersion?.status === 'PUBLISHED'"
                :loading="busy"
                @click="createVersion"
                >创建新版本</el-button
              >
            </div>
          </div>
          <el-alert
            v-if="selected && currentVersion?.status === 'PUBLISHED'"
            title="已发布版本不可编辑。创建新版本后再修改，已有审批实例继续使用提交时保存的流程快照。"
            type="info"
            :closable="false"
            show-icon
          />
          <el-alert
            v-if="selected && selected.status === 'DISABLED'"
            title="停用只阻止新的申请选用此模板，不改动已创建的流程实例。"
            type="warning"
            :closable="false"
            show-icon
          />
          <div v-if="selected?.versions.length" class="version-row">
            <span>查看版本</span
            ><el-select
              :model-value="selectedVersionId"
              @change="(id) => loadVersion(selected!, id)"
              ><el-option
                v-for="version in selected.versions"
                :key="version.id"
                :label="`v${version.versionNo} · ${statusLabel[version.status] || version.status}`"
                :value="version.id"
            /></el-select>
          </div>
          <el-form label-position="top" class="template-form floating-form">
            <el-form-item label="模板名称"
              ><el-input
                v-model="form.name"
                maxlength="120"
                :disabled="
                  !editable ||
                  (selected?.status !== 'DRAFT' && !!currentVersion?.status)
                "
            /></el-form-item>
            <el-form-item label="说明"
              ><el-input
                v-model="form.description"
                type="textarea"
                maxlength="1000"
                :disabled="!editable"
            /></el-form-item>
            <el-form-item label="适用范围"
              ><el-select v-model="form.departmentScope" :disabled="!editable"
                ><el-option
                  label="所有活动部门"
                  value="ALL_DEPARTMENTS" /><el-option
                  label="指定部门"
                  value="SELECTED_DEPARTMENTS" /></el-select
            ></el-form-item>
            <el-form-item
              v-if="form.departmentScope === 'SELECTED_DEPARTMENTS'"
              label="适用部门"
              ><el-select
                v-model="form.departmentIds"
                multiple
                filterable
                :disabled="!editable"
                ><el-option
                  v-for="department in departments.filter(
                    (d) => d.status === 'ACTIVE',
                  )"
                  :key="department.id"
                  :value="department.id"
                  :label="department.name" /></el-select
            ></el-form-item>
          </el-form>

          <WorkflowTemplateFieldsEditor
            v-model="form.fields"
            :editable="editable"
          />

          <div class="section-title">
            <div>
              <h3>流程预览</h3>
              <p class="muted">
                开始、审批节点和结束按后端真实数组顺序展示；条件只表示节点可能跳过。
              </p>
            </div>
            <el-tag :type="editable ? 'warning' : 'info'">{{
              editable ? "草稿可编辑" : "只读版本"
            }}</el-tag>
          </div>
          <WorkflowFlowPreview
            :nodes="form.nodes"
            :users="users"
            :selected-key="selectedNodeKey"
            :editable="editable"
            @select="selectNode"
            @move="moveNodeByKey"
          />

          <WorkflowTemplateNodeEditor
            v-model:nodes="form.nodes"
            v-model:selected-key="selectedNodeKey"
            :editable="editable"
            :users="users"
          />
          <div v-if="editable" class="actions">
            <el-button :loading="busy" @click="save">保存草稿</el-button
            ><el-button
              v-if="!creating && currentVersion?.status === 'DRAFT'"
              type="primary"
              :loading="busy"
              @click="requestPublish"
              >发布前预览</el-button
            >
          </div>
          <el-empty
            v-if="!creating && !selected?.versions.length"
            description="此模板还没有版本"
          />
        </template>
        <el-empty v-else description="选择已有模板，或新建一个流程模板" />
      </el-card>
    </div>

    <el-dialog
      v-model="publishPreviewOpen"
      title="发布前流程预览"
      width="min(1080px, 92vw)"
      :close-on-click-modal="!busy"
    >
      <div class="publish-meta">
        <span><b>模板：</b>{{ form.name || "未命名模板" }}</span>
        <span
          ><b>版本：</b
          >{{
            currentVersion ? `v${currentVersion.versionNo}` : "尚未创建"
          }}</span
        >
        <span
          ><b>当前状态：</b
          >{{
            currentVersion
              ? statusLabel[currentVersion.status] || currentVersion.status
              : "草稿"
          }}</span
        >
      </div>
      <WorkflowFlowPreview
        :nodes="form.nodes"
        :users="users"
        :selected-key="null"
        compact
      />
      <el-alert
        class="publish-note"
        title="发布后此版本不可直接编辑；后续修改必须创建新版本。已有审批实例继续使用提交时冻结的定义、规则和审批人快照。"
        type="info"
        :closable="false"
        show-icon
      />
      <template #footer
        ><el-button :disabled="busy" @click="publishPreviewOpen = false"
          >返回编辑</el-button
        ><el-button type="primary" :loading="busy" @click="publish"
          >确认发布</el-button
        ></template
      >
    </el-dialog>
  </section>
</template>

<style scoped>
.template-layout {
  display: grid;
  grid-template-columns: minmax(300px, 0.72fr) minmax(0, 1.8fr);
  gap: 22px;
  align-items: start;
}
.editor-card {
  min-width: 0;
}
.editor-card :deep(.el-card__body) {
  padding: 26px 28px 30px;
}
.editor-heading,
.section-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 18px;
}
.editor-heading {
  padding-bottom: 20px;
  border-bottom: 1px solid #e8eef1;
}
.editor-heading h2,
.section-title h3 {
  margin: 0 0 6px;
}
.section-title {
  margin: 32px 0 14px;
  padding-top: 4px;
}
.section-title .muted {
  max-width: 720px;
}
.version-row {
  display: flex;
  align-items: center;
  gap: 14px;
  margin: 20px 0;
}
.version-row > span {
  font-weight: 600;
  color: #3b4d5b;
}
.template-form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 2px 22px;
  margin-top: 24px;
}
.template-form :deep(.el-form-item__content) {
  width: 100%;
}
.template-form :deep(.el-select) {
  width: 100%;
}
.actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 22px;
}
.muted {
  color: var(--el-text-color-secondary);
  margin: 6px 0 14px;
  line-height: 1.65;
}
.publish-meta {
  display: flex;
  gap: 18px;
  flex-wrap: wrap;
  margin-bottom: 14px;
  color: #475569;
}
.publish-note {
  margin-top: 14px;
}
@media (max-width: 1000px) {
  .template-layout {
    grid-template-columns: 1fr;
  }
  .template-list {
    position: static;
  }
  .field-row {
    grid-template-columns: 1fr 1fr;
  }
  .field-row-heading {
    grid-column: 1/-1;
  }
  .validation-field {
    grid-column: 1/-1;
  }
  .template-form {
    grid-template-columns: 1fr;
  }
  .node-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 680px) {
  .editor-card :deep(.el-card__body) {
    padding: 20px 16px;
  }
  .field-row {
    grid-template-columns: 1fr;
    padding: 16px;
  }
  .field-row-heading,
  .validation-field {
    grid-column: auto;
  }
  .required-field {
    align-items: center;
  }
  .editor-heading,
  .section-title,
  .node-title {
    align-items: flex-start;
    flex-direction: column;
  }
  .publish-meta {
    flex-direction: column;
    gap: 6px;
  }
  .toolbar {
    grid-template-columns: 1fr;
  }
}
</style>
