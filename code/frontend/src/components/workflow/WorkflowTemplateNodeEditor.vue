<script setup lang="ts">
import {
  ElAlert,
  ElButton,
  ElCard,
  ElFormItem,
  ElInput,
  ElOption,
  ElSelect,
} from "element-plus";
import type { AdminUser } from "@/api/admin";
import { useWorkflowNodeEditor } from "@/composables/useWorkflowNodeEditor";
import type { WorkflowNodeEditorModel } from "./workflowVisualization";

const nodes = defineModel<WorkflowNodeEditorModel[]>("nodes", {
  required: true,
});
const selectedKey = defineModel<string | null>("selectedKey", {
  required: true,
});

const props = defineProps<{
  editable: boolean;
  users: AdminUser[];
}>();

const {
  selectedIndex,
  selectedNode,
  add,
  move,
  removeSelected,
  changeApprovalMode,
} = useWorkflowNodeEditor(nodes, selectedKey);
</script>

<template>
  <div class="section-title">
    <div>
      <h3>审批节点配置</h3>
      <p class="muted">点击预览中的节点查看和编辑；发布至少需要两个节点。</p>
    </div>
    <el-button v-if="editable" @click="add">新增节点</el-button>
  </div>
  <el-alert
    v-if="!nodes.length"
    title="当前流程没有审批节点。请新增至少两个节点后再发布。"
    type="warning"
    :closable="false"
    show-icon
  />
  <el-card
    v-if="selectedNode"
    :key="selectedNode.clientKey"
    class="node-card selected-node-editor"
    shadow="never"
  >
    <div class="node-title">
      <strong>
        节点 {{ selectedIndex + 1 }} ·
        {{ selectedNode.nodeName.trim() || "未命名节点" }}
      </strong>
      <div v-if="editable">
        <el-button
          link
          :disabled="selectedIndex === 0"
          @click="move(selectedNode.clientKey, -1)"
        >
          上移
        </el-button>
        <el-button
          link
          :disabled="selectedIndex === nodes.length - 1"
          @click="move(selectedNode.clientKey, 1)"
        >
          下移
        </el-button>
        <el-button type="danger" link @click="removeSelected">删除</el-button>
      </div>
    </div>
    <div class="node-grid">
      <el-form-item label="节点名称">
        <el-input v-model="selectedNode.nodeName" :disabled="!editable" />
      </el-form-item>
      <el-form-item label="审批模式">
        <el-select
          :model-value="selectedNode.approvalMode"
          :disabled="!editable"
          @change="changeApprovalMode"
        >
          <el-option label="单人审批" value="SINGLE" />
          <el-option label="会签（全部同意）" value="ALL" />
          <el-option label="或签（任一同意）" value="ANY_ONE" />
        </el-select>
      </el-form-item>
      <el-form-item label="审批人规则">
        <el-select v-model="selectedNode.ruleType" :disabled="!editable">
          <el-option
            v-if="selectedNode.approvalMode === 'SINGLE'"
            label="申请人部门岗位"
            value="APPLICANT_DEPARTMENT_DUTY"
          />
          <el-option
            v-if="selectedNode.approvalMode === 'SINGLE'"
            label="指定用户"
            value="DIRECT_USER"
          />
          <el-option v-else label="指定多名用户" value="DIRECT_USERS" />
        </el-select>
      </el-form-item>
      <el-form-item
        v-if="selectedNode.ruleType === 'APPLICANT_DEPARTMENT_DUTY'"
        label="岗位 dutyKey"
      >
        <el-input
          v-model="selectedNode.dutyKey"
          placeholder="例如 DEPARTMENT_MANAGER"
          :disabled="!editable"
        />
      </el-form-item>
      <el-form-item
        v-else-if="selectedNode.ruleType === 'DIRECT_USER'"
        label="指定审批人"
      >
        <el-select v-model="selectedNode.userId" filterable :disabled="!editable">
          <el-option
            v-for="user in users"
            :key="user.userId"
            :value="user.userId"
            :label="`${user.fullName} (${user.username})`"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-else label="指定审批人（至少两名）">
        <el-select
          v-model="selectedNode.userIds"
          multiple
          filterable
          :disabled="!editable"
        >
          <el-option
            v-for="user in users"
            :key="user.userId"
            :value="user.userId"
            :label="`${user.fullName} (${user.username})`"
          />
        </el-select>
      </el-form-item>
    </div>
    <el-alert
      v-if="selectedNode.approvalMode === 'ALL'"
      title="会签节点需要全部审批人同意；任一人拒绝即结束节点并取消其他待办。"
      type="info"
      :closable="false"
    />
    <el-alert
      v-if="selectedNode.approvalMode === 'ANY_ONE'"
      title="或签节点任一审批人同意即通过；只有全部拒绝时节点才拒绝。"
      type="info"
      :closable="false"
    />
    <el-form-item label="条件表达式 JSON（留空表示 ALWAYS；条件不满足时跳过该节点）">
      <el-input
        v-model="selectedNode.conditionRule"
        type="textarea"
        :rows="3"
        placeholder='{"schemaVersion":1,"root":{"type":"ALWAYS"}}'
        :disabled="!editable"
      />
    </el-form-item>
  </el-card>
  <el-alert
    v-if="editable"
    title="审批人规则和条件表达式使用后端现有 JSON 契约；保存为草稿不会发布，只有显式点击发布后员工才可选择。"
    type="info"
    :closable="false"
  />
</template>

<style scoped>
.section-title,
.node-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 18px;
}
.section-title {
  margin: 32px 0 14px;
  padding-top: 4px;
}
.section-title h3 {
  margin: 0 0 6px;
}
.muted {
  max-width: 720px;
  margin: 6px 0 14px;
  color: var(--el-text-color-secondary);
  line-height: 1.65;
}
.node-card {
  margin: 12px 0 18px;
}
.node-card :deep(.el-card__body) {
  padding: 22px;
}
.selected-node-editor {
  border-color: #afcce2;
  background: #fbfdfe;
}
.node-title {
  margin-bottom: 20px;
  padding-bottom: 14px;
  border-bottom: 1px solid #e5ecef;
}
.node-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 2px 20px;
}
.node-grid :deep(.el-form-item__content),
.node-grid :deep(.el-select) {
  width: 100%;
}
@media (max-width: 900px) {
  .node-grid {
    grid-template-columns: 1fr;
  }
}
</style>
