<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import {
  ElAlert,
  ElButton,
  ElForm,
  ElFormItem,
  ElInput,
  ElTag,
} from "element-plus";
import {
  authState,
  deleteAvatar,
  refreshProfile,
  updateProfile,
  uploadAvatar,
} from "@/api/auth";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";
import { displayLabel, statusTagType } from "@/utils/displayLabels";
import UserAvatar from "@/components/UserAvatar.vue";
const busy = ref(false),
  form = reactive({ fullName: "", email: "" });
const avatarBusy = ref(false);
const avatarInput = ref<HTMLInputElement | null>(null);
function reset() {
  form.fullName = authState.user?.fullName || "";
  form.email = authState.user?.email || "";
}
onMounted(async () => {
  try {
    await refreshProfile();
    reset();
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  }
});
async function save() {
  busy.value = true;
  try {
    await updateProfile({ ...form });
    reset();
    await showActionFeedback("个人资料已保存。");
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}

function chooseAvatar() {
  avatarInput.value?.click();
}

async function changeAvatar(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;
  if (!(["image/jpeg", "image/png"] as string[]).includes(file.type)) {
    await showActionFeedback("请选择 JPEG 或 PNG 图片。", { type: "warning" });
    return;
  }
  if (file.size > 2 * 1024 * 1024) {
    await showActionFeedback("头像文件不能超过 2 MB。", { type: "warning" });
    return;
  }
  avatarBusy.value = true;
  try {
    await uploadAvatar(file);
    await showActionFeedback("头像已更新。");
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    avatarBusy.value = false;
  }
}

async function restoreDefaultAvatar() {
  if (!authState.user?.avatarVersion) return;
  const confirmed = await confirmAction("恢复默认头像后，将显示姓名首字。", "恢复默认头像");
  if (!confirmed) return;
  avatarBusy.value = true;
  try {
    await deleteAvatar();
    await showActionFeedback("已恢复默认头像。");
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    avatarBusy.value = false;
  }
}
</script>
<template>
  <section v-if="authState.user">
    <div class="page-heading">
      <div><h1>个人资料</h1></div>
    </div>
    <el-alert
      v-if="authState.user.status === 'PENDING_CONFIRMATION'"
      title="账号正在等待管理员审核，审核通过后可进入业务工作台。"
      type="warning"
      show-icon
      :closable="false"
    />
    <div class="profile-summary">
      <UserAvatar
        class="avatar"
        :full-name="authState.user.fullName"
        :username="authState.user.username"
        :avatar-version="authState.user.avatarVersion"
      />
      <div class="identity">
        <h2>{{ authState.user.fullName }}</h2>
        <p>
          {{ authState.user.department?.name || "尚未分配部门" }} ·
          {{ authState.user.username }}
        </p>
        <div class="tags">
          <el-tag :type="statusTagType(authState.user.status)">{{
            displayLabel(authState.user.status)
          }}</el-tag
          ><el-tag
            v-for="role in authState.user.roleKeys"
            :key="role"
            effect="plain"
            >{{ displayLabel(role) }}</el-tag
          >
        </div>
      </div>
      <div class="avatar-actions">
        <input
          ref="avatarInput"
          class="avatar-input"
          type="file"
          accept="image/jpeg,image/png"
          aria-label="选择新头像"
          @change="changeAvatar"
        />
        <el-button :loading="avatarBusy" @click="chooseAvatar">更换头像</el-button>
        <el-button
          v-if="authState.user.avatarVersion"
          :disabled="avatarBusy"
          @click="restoreDefaultAvatar"
        >恢复默认</el-button>
        <small>支持 JPEG、PNG，最大 2 MB</small>
      </div>
    </div>
    <div class="profile-grid">
      <div class="account-facts">
        <h2>账号信息</h2>
        <dl>
          <div>
            <dt>用户名</dt>
            <dd>{{ authState.user.username }}</dd>
          </div>
          <div>
            <dt>正式部门</dt>
            <dd>{{ authState.user.department?.name || "尚未分配" }}</dd>
          </div>
          <div>
            <dt>申请部门</dt>
            <dd>
              {{
                authState.user.membershipRequest?.requestedDepartment.name ||
                "无待处理申请"
              }}
            </dd>
          </div>
        </dl>
      </div>
      <el-form label-position="top" class="edit-form floating-form" @submit.prevent="save"
        ><h2>编辑资料</h2>
        <el-form-item label="姓名"
          ><el-input v-model="form.fullName" /></el-form-item
        ><el-form-item label="邮箱"
          ><el-input v-model="form.email"
        /></el-form-item>
        <div class="actions">
          <el-button @click="reset">取消</el-button
          ><el-button type="primary" native-type="submit" :loading="busy"
            >保存</el-button
          >
        </div></el-form
      >
    </div>
  </section>
</template>
<style scoped>
.profile-summary {
  display: flex;
  align-items: center;
  gap: 18px;
  padding: 20px 0 24px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.avatar {
  display: grid;
  place-items: center;
  width: 58px;
  height: 58px;
  border-radius: 8px;
  background: #dcebea;
  color: #235f5c;
  font-size: 24px;
  font-weight: 700;
}
.avatar-input {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  clip-path: inset(50%);
  white-space: nowrap;
}
.avatar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}
.avatar-actions small {
  margin-left: 4px;
  color: #6b7b83;
}
.identity h2,
.profile-grid h2 {
  margin: 0;
  font-size: 18px;
}
.identity p {
  margin: 5px 0 9px;
  color: #65757d;
}
.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.profile-grid {
  display: grid;
  grid-template-columns: minmax(260px, 0.8fr) minmax(340px, 1.2fr);
  gap: 48px;
  padding-top: 26px;
}
.account-facts dl {
  margin: 18px 0 0;
}
.account-facts dl div {
  display: grid;
  grid-template-columns: 88px 1fr;
  padding: 11px 0;
  border-bottom: 1px solid #edf0f0;
}
.account-facts dt {
  color: #6b7b83;
}
.account-facts dd {
  margin: 0;
}
.edit-form h2 {
  margin-bottom: 18px;
}
.actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
@media (max-width: 760px) {
  .profile-grid {
    grid-template-columns: 1fr;
    gap: 28px;
  }
  .profile-summary {
    align-items: flex-start;
    flex-wrap: wrap;
  }
  .avatar-actions {
    width: 100%;
    margin-left: 76px;
    flex-wrap: wrap;
  }
}
</style>
