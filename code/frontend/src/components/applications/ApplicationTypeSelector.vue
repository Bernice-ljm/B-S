<script setup lang="ts">
import { Icon } from "@iconify/vue";
import briefcaseIcon from "@iconify-icons/lucide/briefcase-business";
import planeIcon from "@iconify-icons/lucide/plane";
import receiptIcon from "@iconify-icons/lucide/receipt-text";
import workflowIcon from "@iconify-icons/lucide/workflow";

export type ApplicationKind =
  | "procurement"
  | "travel"
  | "reimbursement"
  | "custom";

const kind = defineModel<ApplicationKind>({ required: true });
defineProps<{ disabled: boolean }>();

const choices = [
  {
    value: "procurement",
    label: "采购申请",
    description: "物品与供应商报价",
    icon: briefcaseIcon,
  },
  {
    value: "travel",
    label: "差旅申请",
    description: "行程与费用预算",
    icon: planeIcon,
  },
  {
    value: "reimbursement",
    label: "报销申请",
    description: "费用与票据核对",
    icon: receiptIcon,
  },
  {
    value: "custom",
    label: "自定义流程",
    description: "已发布业务模板",
    icon: workflowIcon,
  },
] as const;
</script>

<template>
  <aside class="application-type-panel" aria-label="选择申请类型">
    <div class="type-panel-heading">
      <strong>申请类型</strong>
      <span>选择要办理的业务</span>
    </div>
    <div class="type-choice-list">
      <label
        v-for="choice in choices"
        :key="choice.value"
        :class="['type-choice', { 'kind-selected': kind === choice.value, disabled }]"
      >
        <input
          v-model="kind"
          type="radio"
          name="application-kind"
          :value="choice.value"
          :disabled="disabled"
        />
        <span class="type-choice-icon" aria-hidden="true">
          <Icon :icon="choice.icon" />
        </span>
        <span class="type-choice-copy">
          <strong>{{ choice.label }}</strong>
          <small>{{ choice.description }}</small>
        </span>
      </label>
    </div>
    <p v-if="disabled" class="type-lock-note">草稿创建后不能更改申请类型。</p>
  </aside>
</template>

<style scoped>
.application-type-panel {
  position: sticky;
  top: 92px;
  min-width: 0;
  padding: 16px 10px 12px;
  border: 1px solid var(--app-line);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.72);
}

.type-panel-heading {
  display: grid;
  gap: 4px;
  padding: 0 10px 14px;
  border-bottom: 1px solid var(--app-line);
}

.type-panel-heading strong {
  font-size: 15px;
}
.type-panel-heading span,
.type-lock-note {
  color: var(--app-muted);
  font-size: 12px;
}
.type-lock-note {
  margin: 12px 10px 0;
  font-size: 11px;
  line-height: 1.55;
}

.type-choice-list {
  display: grid;
  width: 100%;
  gap: 4px;
  padding-top: 10px;
}
.type-choice {
  position: relative;
  min-width: 0;
  display: flex;
  align-items: center;
  width: 100%;
  gap: 10px;
  padding: 10px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--app-ink-soft);
  text-align: left;
  cursor: pointer;
}
.type-choice > input {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  opacity: 0;
}
.type-choice:focus-within {
  outline: 3px solid var(--app-focus);
  outline-offset: 1px;
}
.type-choice-icon {
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  flex: 0 0 auto;
  border-radius: 6px;
  background: rgba(23, 107, 104, .08);
  color: var(--app-primary);
}
.type-choice-icon svg { width: 17px; height: 17px; }
.type-choice-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  line-height: 1.35;
}
.type-choice:hover {
  background: #f0f5f3;
  color: var(--app-primary-strong);
}
.type-choice.kind-selected {
  background: var(--app-primary-soft);
  color: var(--app-primary-strong);
}
.type-choice.disabled { cursor: not-allowed; opacity: .65; }
.type-choice strong {
  display: block;
  font-size: 14px;
  white-space: nowrap;
}
.type-choice small {
  display: block;
  overflow: hidden;
  max-width: 100%;
  color: var(--app-muted);
  font-size: 11px;
  font-weight: 400;
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-width: 960px) {
  .application-type-panel {
    position: static;
  }
  .type-choice-list {
    grid-template-columns: repeat(4, 1fr);
  }
  .type-choice {
    justify-content: center;
  }
  .type-panel-heading {
    display: none;
  }
}

@media (max-width: 720px) {
  .type-choice-list {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
