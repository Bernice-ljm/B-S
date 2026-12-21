<script setup lang="ts">
import { onMounted, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  ElButton,
  ElCard,
  ElDescriptions,
  ElDescriptionsItem,
  ElInput,
  ElOption,
  ElSelect,
  ElTag,
} from "element-plus";
import {
  changeRole,
  getUser,
  listRoles,
  setUserState,
  type AdminRole,
  type AdminUser,
} from "@/api/admin";
import { authState } from "@/api/auth";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";
import {
  displayLabel,
  formatDateTime,
  statusTagType,
} from "@/utils/displayLabels";

const route = useRoute();
const router = useRouter();
const user = ref<AdminUser | null>(null);
const roles = ref<AdminRole[]>([]);
const selectedRole = ref("");
const reason = ref("");
const busy = ref(false);

async function load(): Promise<void> {
  try {
    [user.value, roles.value] = await Promise.all([
      getUser(String(route.params.id)),
      listRoles(),
    ]);
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  }
}

async function changeState(action: "disable" | "restore"): Promise<void> {
  if (!reason.value.trim()) {
    await showActionFeedback("操作原因不能为空。", { type: "warning" });
    return;
  }
  const confirmed = await confirmAction(
    action === "disable"
      ? "停用后该用户将无法继续使用业务功能，是否继续？"
      : "确认恢复该用户账号？",
    action === "disable" ? "停用账号" : "恢复账号",
  );
  if (!confirmed || !user.value) return;

  busy.value = true;
  try {
    user.value = await setUserState(
      user.value.userId,
      action,
      reason.value.trim(),
    );
    reason.value = "";
    await showActionFeedback("账号状态已更新。");
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}

async function changeSelectedRole(grant: boolean): Promise<void> {
  if (!selectedRole.value || !reason.value.trim()) {
    await showActionFeedback("请选择角色并填写操作原因。", { type: "warning" });
    return;
  }
  const confirmed = await confirmAction(
    grant ? "确认向该用户授予所选角色？" : "确认撤销该用户的所选角色？",
    grant ? "授予角色" : "撤销角色",
  );
  if (!confirmed || !user.value) return;

  busy.value = true;
  try {
    user.value = await changeRole(
      user.value.userId,
      selectedRole.value,
      grant,
      reason.value.trim(),
    );
    reason.value = "";
    await showActionFeedback("用户角色已更新。");
  } catch (error) {
    await showActionFeedback(readableHttpError(error), { type: "error" });
  } finally {
    busy.value = false;
  }
}

onMounted(load);
</script>

<template>
  <section v-if="user">
    <div class="page-heading">
      <h1>用户详情</h1>
      <el-button @click="router.push('/admin/users')">返回</el-button>
    </div>

    <el-card class="detail-card">
      <el-descriptions :column="2" border>
        <el-descriptions-item label="用户名">{{
          user.username
        }}</el-descriptions-item>
        <el-descriptions-item label="姓名">{{
          user.fullName
        }}</el-descriptions-item>
        <el-descriptions-item label="邮箱">{{
          user.email
        }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTagType(user.status)">{{
            displayLabel(user.status)
          }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="正式部门">
          {{ user.formalDepartment?.name || "—" }}
        </el-descriptions-item>
        <el-descriptions-item label="角色">
          <el-tag v-for="role in user.roleKeys" :key="role" effect="plain">
            {{ displayLabel(role) }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="最近身份申请">
          <template v-if="user.recentIdentityRequest">
            {{ user.recentIdentityRequest.requestedDepartment.name }} /
            {{ displayLabel(user.recentIdentityRequest.status) }}
          </template>
          <template v-else>—</template>
        </el-descriptions-item>
        <el-descriptions-item label="审核原因">
          {{ user.recentIdentityRequest?.reviewReason || "—" }}
        </el-descriptions-item>
        <el-descriptions-item label="审核时间">
          {{ formatDateTime(user.recentIdentityRequest?.reviewedAt) }}
        </el-descriptions-item>
      </el-descriptions>

      <div
        v-if="user.userId !== authState.user?.userId"
        class="management-panel"
      >
        <label class="field-shell">
          <span>操作原因</span>
          <el-input
            v-model="reason"
            type="textarea"
            maxlength="1000"
            show-word-limit
            placeholder="说明本次账号或角色调整原因"
          />
        </label>
        <div class="toolbar">
          <el-select v-model="selectedRole" placeholder="选择角色">
            <el-option
              v-for="role in roles"
              :key="role.roleKey"
              :label="role.displayName"
              :value="role.roleKey"
            />
          </el-select>
          <el-button :loading="busy" @click="changeSelectedRole(true)"
            >授予角色</el-button
          >
          <el-button :loading="busy" @click="changeSelectedRole(false)"
            >撤销角色</el-button
          >
          <el-button
            v-if="user.status === 'ACTIVE'"
            type="danger"
            :loading="busy"
            @click="changeState('disable')"
          >
            停用账号
          </el-button>
          <el-button
            v-if="user.status === 'DISABLED'"
            type="primary"
            :loading="busy"
            @click="changeState('restore')"
          >
            恢复账号
          </el-button>
        </div>
      </div>
    </el-card>
  </section>
</template>

<style scoped>
.detail-card {
  max-width: 980px;
}
.management-panel {
  margin-top: 24px;
  padding-top: 24px;
  border-top: 1px solid var(--app-line);
}
.management-panel .toolbar {
  display: flex;
  flex-wrap: wrap;
  margin-top: 16px;
}
.management-panel .el-select {
  width: 220px;
}
</style>
