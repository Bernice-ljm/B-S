<script setup lang="ts">
export type ApplicationKind =
  | "procurement"
  | "travel"
  | "reimbursement"
  | "custom";

const kind = defineModel<ApplicationKind>({ required: true });
defineProps<{ disabled: boolean }>();
</script>

<template>
  <aside class="application-type-panel" aria-label="选择申请类型">
    <div class="type-panel-heading">
      <strong>申请类型</strong>
      <span>选择要办理的业务</span>
    </div>
    <el-radio-group v-model="kind" :disabled="disabled">
      <el-radio-button
        value="procurement"
        :class="{ 'kind-selected': kind === 'procurement' }"
      >
        <strong>采购申请</strong><small>物品与供应商报价</small>
      </el-radio-button>
      <el-radio-button
        value="travel"
        :class="{ 'kind-selected': kind === 'travel' }"
      >
        <strong>差旅申请</strong><small>行程与费用预算</small>
      </el-radio-button>
      <el-radio-button
        value="reimbursement"
        :class="{ 'kind-selected': kind === 'reimbursement' }"
      >
        <strong>报销申请</strong><small>费用与票据核对</small>
      </el-radio-button>
      <el-radio-button
        value="custom"
        :class="{ 'kind-selected': kind === 'custom' }"
      >
        <strong>自定义流程</strong><small>已发布业务模板</small>
      </el-radio-button>
    </el-radio-group>
    <p v-if="disabled" class="type-lock-note">草稿创建后不能更改申请类型。</p>
  </aside>
</template>

<style scoped>
.application-type-panel {
  position: sticky;
  top: 92px;
  padding: 18px 10px 12px;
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

.application-type-panel :deep(.el-radio-group) {
  display: grid;
  width: 100%;
  gap: 4px;
  padding-top: 10px;
}

.application-type-panel :deep(.el-radio-button) {
  width: 100%;
}
.application-type-panel :deep(.el-radio-button__inner) {
  display: grid;
  width: 100%;
  gap: 3px;
  padding: 11px 10px;
  border: 0 !important;
  border-radius: 6px !important;
  background: transparent !important;
  box-shadow: none !important;
  color: var(--app-ink-soft);
  text-align: left;
}
.application-type-panel :deep(.el-radio-button__inner:hover) {
  background: #f0f5f3 !important;
  color: var(--app-primary-strong);
}
.application-type-panel
  :deep(.el-radio-button.kind-selected .el-radio-button__inner) {
  background: var(--app-primary-soft) !important;
  color: var(--app-primary-strong);
}
.application-type-panel :deep(.el-radio-button__inner strong) {
  font-size: 14px;
}
.application-type-panel :deep(.el-radio-button__inner small) {
  color: var(--app-muted);
  font-size: 11px;
  font-weight: 400;
}

@media (max-width: 960px) {
  .application-type-panel {
    position: static;
  }
  .application-type-panel :deep(.el-radio-group) {
    grid-template-columns: repeat(4, 1fr);
  }
  .application-type-panel :deep(.el-radio-button__inner) {
    text-align: center;
  }
  .type-panel-heading {
    display: none;
  }
}

@media (max-width: 720px) {
  .application-type-panel :deep(.el-radio-group) {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
