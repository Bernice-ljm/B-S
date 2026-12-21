<script setup lang="ts">
import {
  ElAlert,
  ElButton,
  ElCard,
  ElForm,
  ElFormItem,
  ElInput,
  ElInputNumber,
  ElSwitch,
} from "element-plus";
import { onMounted, reactive, ref } from "vue";
import { getSystemConfiguration, updateSystemConfiguration } from "@/api/admin";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";

const loading = ref(false),
  saving = ref(false);
const form = reactive({
  organizationName: "",
  registrationEnabled: true,
  maxAttachmentsPerApplication: 20,
  maxAttachmentsPerExpense: 5,
  maxAttachmentTotalMb: 50,
  reason: "",
});
async function load() {
  loading.value = true;
  try {
    const value = await getSystemConfiguration();
    Object.assign(form, {
      organizationName: value.organizationName,
      registrationEnabled: value.registrationEnabled,
      maxAttachmentsPerApplication: value.maxAttachmentsPerApplication,
      maxAttachmentsPerExpense: value.maxAttachmentsPerExpense,
      maxAttachmentTotalMb: Math.round(
        value.maxAttachmentTotalBytes / 1024 / 1024,
      ),
      reason: "",
    });
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  } finally {
    loading.value = false;
  }
}
async function save() {
  if (!form.reason.trim()) {
    await showActionFeedback("请填写配置变更原因。", { type: "warning" });
    return;
  }
  if (
    !(await confirmAction(
      "配置保存后会立即影响新注册和附件绑定规则，是否继续？",
      "保存系统配置",
    ))
  )
    return;
  saving.value = true;
  try {
    const value = await updateSystemConfiguration({
      organizationName: form.organizationName,
      registrationEnabled: form.registrationEnabled,
      maxAttachmentsPerApplication: form.maxAttachmentsPerApplication,
      maxAttachmentsPerExpense: form.maxAttachmentsPerExpense,
      maxAttachmentTotalBytes: form.maxAttachmentTotalMb * 1024 * 1024,
      reason: form.reason.trim(),
    });
    Object.assign(form, {
      ...value,
      maxAttachmentTotalMb: Math.round(
        value.maxAttachmentTotalBytes / 1024 / 1024,
      ),
      reason: "",
    });
    await showActionFeedback("系统配置已保存，并记录管理审计日志。");
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  } finally {
    saving.value = false;
  }
}
onMounted(load);
</script>
<template>
  <el-card v-loading="loading" class="admin-page">
    <template #header
      ><div class="configuration-heading">
        <div><h1>系统配置</h1></div>
        <span>修改后立即生效</span>
      </div></template
    >
    <el-alert
      title="配置修改会立即影响注册与新附件绑定，并永久记录在管理审计中。已有申请和附件不会被删除。"
      type="info"
      :closable="false"
      show-icon
    />
    <el-form
      label-position="top"
      class="configuration-form floating-form"
      @submit.prevent="save"
    >
      <el-form-item label="组织名称"
        ><el-input v-model="form.organizationName" maxlength="100" />
        <p class="field-note">显示在系统身份和组织相关信息中。</p></el-form-item
      >
      <el-form-item label="开放新用户注册"
        ><div class="switch-row">
          <el-switch v-model="form.registrationEnabled" /><span>{{
            form.registrationEnabled
              ? "允许提交新账号申请"
              : "暂停接收新账号申请"
          }}</span>
        </div></el-form-item
      >
      <el-form-item label="每张申请最多附件数"
        ><el-input-number
          v-model="form.maxAttachmentsPerApplication"
          :min="1"
          :max="100"
        />
        <p class="field-note">
          统计申请正文、报价和报销票据关联的全部附件。
        </p></el-form-item
      >
      <el-form-item label="每条报销费用最多票据数"
        ><el-input-number
          v-model="form.maxAttachmentsPerExpense"
          :min="1"
          :max="form.maxAttachmentsPerApplication"
        />
        <p class="field-note">不能超过整张申请的附件数量上限。</p></el-form-item
      >
      <el-form-item label="每张申请附件累计上限（MB）"
        ><el-input-number
          v-model="form.maxAttachmentTotalMb"
          :min="10"
          :max="1024"
        />
        <p class="field-note">新绑定附件时按累计文件大小检查。</p></el-form-item
      >
      <el-form-item label="变更原因"
        ><el-input
          v-model="form.reason"
          type="textarea"
          maxlength="1000"
          show-word-limit
          placeholder="说明本次调整的业务原因…"
        />
        <p class="field-note">
          必填。该说明会随配置快照写入管理审计。
        </p></el-form-item
      >
      <div class="form-actions">
        <el-button type="primary" native-type="submit" :loading="saving"
          >保存配置</el-button
        >
      </div>
    </el-form>
  </el-card>
</template>
<style scoped>
.admin-page {
  max-width: 940px;
  margin: auto;
}
.configuration-heading {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
}
.configuration-heading h1,
.configuration-heading .eyebrow {
  margin: 0;
}
.configuration-heading .eyebrow {
  margin-bottom: 7px;
}
.configuration-heading > span {
  color: #6b7d88;
  font-size: 13px;
}
.configuration-form {
  margin-top: 28px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px 30px;
}
.configuration-form :deep(.el-input-number) {
  width: 100%;
}
.configuration-form .el-form-item:last-of-type {
  grid-column: 1/-1;
}
.field-note {
  margin: 8px 0 0;
  color: #71828d;
  font-size: 12px;
  line-height: 1.55;
}
.switch-row {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 40px;
  color: #536776;
  font-size: 13px;
}
.form-actions {
  grid-column: 1/-1;
  display: flex;
  justify-content: flex-end;
  margin-top: 2px;
  padding-top: 20px;
  border-top: 1px solid #e7edef;
}
@media (max-width: 700px) {
  .configuration-form {
    grid-template-columns: 1fr;
  }
  .configuration-form .el-form-item:last-of-type,
  .form-actions {
    grid-column: auto;
  }
  .configuration-heading {
    align-items: flex-start;
    flex-direction: column;
  }
  .form-actions .el-button {
    width: 100%;
  }
}
</style>
