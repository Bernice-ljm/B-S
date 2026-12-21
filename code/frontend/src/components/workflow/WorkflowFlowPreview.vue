<script setup lang="ts">
import { computed } from "vue";
import type { AdminUser } from "@/api/admin";
import {
  approvalModeSummary,
  approverRuleSummary,
  conditionSummary,
  type WorkflowNodeEditorModel,
} from "./workflowVisualization";

const props = withDefaults(
  defineProps<{
    nodes: WorkflowNodeEditorModel[];
    users: AdminUser[];
    selectedKey?: string | null;
    editable?: boolean;
    compact?: boolean;
  }>(),
  {
    selectedKey: null,
    editable: false,
    compact: false,
  },
);

const emit = defineEmits<{
  select: [clientKey: string];
  move: [clientKey: string, offset: -1 | 1];
}>();

const hasInvalidCondition = computed(() =>
  props.nodes.some((node) =>
    conditionSummary(node.conditionRule).includes("无法"),
  ),
);
</script>

<template>
  <div
    class="flow-preview"
    :class="{ compact }"
    data-testid="workflow-flow-preview"
  >
    <div v-if="!nodes.length" class="flow-empty" role="status">
      <strong>尚未配置审批节点</strong>
      <span>新增节点后，这里会按真实执行顺序生成线性预览。</span>
    </div>
    <template v-else>
      <div class="flow-track" role="listbox" aria-label="线性审批流程">
        <div class="terminal-node start-node" data-testid="workflow-start-node">
          <span>开始</span>
        </div>
        <div class="connector" aria-hidden="true"><span>→</span></div>
        <template v-for="(node, index) in nodes" :key="node.clientKey">
          <div
            class="flow-node"
            :class="{
              selected: node.clientKey === selectedKey,
              readonly: !editable,
            }"
            role="option"
            tabindex="0"
            :aria-selected="node.clientKey === selectedKey"
            :data-node-key="node.clientKey"
            :data-node-index="index"
            @click="emit('select', node.clientKey)"
            @keydown.enter.prevent="emit('select', node.clientKey)"
            @keydown.space.prevent="emit('select', node.clientKey)"
          >
            <span class="node-sequence">节点 {{ index + 1 }} · 顺序审批</span>
            <strong>{{ node.nodeName.trim() || "未命名节点" }}</strong>
            <span class="node-summary">{{
              approverRuleSummary(node, users)
            }}</span>
            <span class="node-summary">{{
              approvalModeSummary(node.approvalMode)
            }}</span>
            <span
              class="condition-summary"
              :class="{
                invalid: conditionSummary(node.conditionRule).includes('无法'),
              }"
            >
              {{ conditionSummary(node.conditionRule) }}
            </span>
            <span
              v-if="editable && node.clientKey === selectedKey"
              class="node-actions"
              @click.stop
            >
              <button
                type="button"
                :disabled="index === 0"
                :aria-label="`上移节点 ${index + 1}`"
                @click="emit('move', node.clientKey, -1)"
              >
                上移
              </button>
              <button
                type="button"
                :disabled="index === nodes.length - 1"
                :aria-label="`下移节点 ${index + 1}`"
                @click="emit('move', node.clientKey, 1)"
              >
                下移
              </button>
            </span>
          </div>
          <div class="connector" aria-hidden="true"><span>→</span></div>
        </template>
        <div class="terminal-node end-node" data-testid="workflow-end-node">
          <span>结束</span>
        </div>
      </div>
      <p class="flow-caption">
        连线仅表示现有线性执行顺序；带条件的节点在提交时判断是否执行，否则跳过，不形成分支。
      </p>
      <p v-if="hasInvalidCondition" class="flow-warning" role="alert">
        存在无法解析的条件 JSON。预览不会推测其含义，保存或发布前请修正。
      </p>
    </template>
  </div>
</template>

<style scoped>
.flow-preview {
  border: 1px solid var(--app-line);
  border-radius: 6px;
  background: #f4f7f5;
  padding: 16px;
  overflow: hidden;
}
.flow-track {
  display: flex;
  align-items: stretch;
  overflow-x: auto;
  padding: 4px 2px 12px;
  scrollbar-width: thin;
}
.terminal-node,
.flow-node {
  flex: 0 0 210px;
  min-height: 126px;
  border-radius: 6px;
}
.terminal-node {
  flex-basis: 72px;
  min-height: 72px;
  align-self: center;
  display: grid;
  place-items: center;
  border: 2px solid #829995;
  background: #fff;
  color: var(--app-ink);
  font-weight: 700;
}
.start-node {
  border-color: var(--app-primary);
  color: var(--app-primary-strong);
}
.end-node {
  border-color: #a56f2a;
  color: #81541e;
}
.connector {
  flex: 0 0 42px;
  display: grid;
  place-items: center;
  color: #6d807f;
  font-size: 22px;
  font-weight: 700;
}
.flow-node {
  appearance: none;
  text-align: left;
  border: 1px solid var(--app-line-strong);
  background: #fff;
  color: var(--app-ink);
  padding: 13px;
  display: flex;
  flex-direction: column;
  gap: 7px;
  cursor: pointer;
  transition:
    border-color 0.15s cubic-bezier(0.2, 0.8, 0.2, 1),
    box-shadow 0.15s cubic-bezier(0.2, 0.8, 0.2, 1);
}
.flow-node:hover {
  border-color: #6e9692;
}
.flow-node.selected {
  border-color: var(--app-primary);
  box-shadow: 0 0 0 3px rgba(23, 107, 104, 0.13);
}
.flow-node.readonly {
  cursor: default;
}
.node-sequence {
  font-size: 12px;
  color: var(--app-muted);
}
.node-summary,
.condition-summary {
  font-size: 12px;
  line-height: 1.45;
  color: var(--app-ink-soft);
}
.condition-summary {
  margin-top: auto;
  padding-top: 7px;
  border-top: 1px dashed var(--app-line-strong);
  color: var(--app-primary-strong);
}
.condition-summary.invalid,
.flow-warning {
  color: var(--app-danger);
}
.node-actions {
  display: flex;
  gap: 8px;
  margin-top: 3px;
}
.node-actions button {
  border: 0;
  background: var(--app-primary-soft);
  color: var(--app-primary-strong);
  border-radius: 5px;
  padding: 5px 9px;
  cursor: pointer;
}
.node-actions button:disabled {
  color: #8c9c9a;
  cursor: not-allowed;
  background: #edf1ef;
}
.flow-caption,
.flow-warning {
  font-size: 12px;
  margin: 8px 0 0;
  line-height: 1.5;
}
.flow-caption {
  color: var(--app-muted);
}
.flow-empty {
  min-height: 104px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 7px;
  color: var(--app-muted);
  text-align: center;
}
.flow-empty strong {
  color: var(--app-ink);
}
.compact {
  padding: 12px;
}
.compact .flow-node {
  flex-basis: 190px;
  min-height: 112px;
}
.compact .node-actions {
  display: none;
}
@media (max-width: 720px) {
  .flow-track {
    flex-direction: column;
    align-items: stretch;
    overflow-x: visible;
  }
  .terminal-node,
  .flow-node {
    flex-basis: auto;
    width: 100%;
    min-height: auto;
  }
  .terminal-node {
    min-height: 54px;
  }
  .connector {
    flex-basis: 32px;
    transform: rotate(90deg);
  }
  .flow-node {
    min-height: 120px;
  }
}
</style>
