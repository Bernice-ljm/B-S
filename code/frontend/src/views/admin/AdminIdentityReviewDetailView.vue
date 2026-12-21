<script setup lang="ts">
import { onMounted, shallowRef } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  ElAlert,
  ElButton,
  ElCard,
  ElDescriptions,
  ElDescriptionsItem,
  ElInput,
  ElTag,
} from "element-plus";
import { getReview, reviewIdentity, type IdentityReview } from "@/api/admin";
import { authState } from "@/api/auth";
import { refreshActionQueues } from "@/api/actionQueues";
import { readableHttpError } from "@/api/http";
import { confirmAction, showActionFeedback } from "@/utils/actionFeedback";

const route = useRoute();
const router = useRouter();
const item = shallowRef<IdentityReview | null>(null);
const reason = shallowRef("");
const busy = shallowRef(false);
const statusLabel: Record<string, string> = {
  PENDING: "待审核",
  APPROVED: "已批准",
  REJECTED: "已拒绝",
};

async function load() {
  try {
    item.value = await getReview(String(route.params.id));
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
  }
}

async function act(approve: boolean) {
  if (!item.value) return;
  if (!approve && !reason.value.trim()) {
    await showActionFeedback("拒绝原因不能为空。", { type: "warning" });
    return;
  }
  const roleName = item.value.requestedRole.displayName;
  const message = approve
    ? `确认批准该用户加入“${item.value.requestedDepartment.name}”并授予“${roleName}”身份？`
    : `确认拒绝该用户的“${roleName}”身份申请？`;
  if (
    !(await confirmAction(
      message,
      approve ? "批准身份申请" : "拒绝身份申请",
      approve ? "success" : "warning",
    ))
  )
    return;
  busy.value = true;
  try {
    item.value = await reviewIdentity(item.value.id, approve, reason.value);
    await refreshActionQueues(authState.user?.roleKeys ?? []);
    await showActionFeedback(
      approve ? "部门与身份申请已批准。" : "身份申请已拒绝。",
    );
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
  } finally {
    busy.value = false;
  }
}

onMounted(() => void load());
</script>

<template>
  <section v-if="item">
    <div class="page-heading">
      <div><h1>审核详情</h1></div>
      <el-button @click="router.push('/admin/identity-reviews')"
        >返回审核列表</el-button
      >
    </div>
    <el-card class="detail-card">
      <el-descriptions :column="2" border>
        <el-descriptions-item label="用户名">{{
          item.user.username
        }}</el-descriptions-item>
        <el-descriptions-item label="姓名">{{
          item.user.fullName
        }}</el-descriptions-item>
        <el-descriptions-item label="邮箱">{{
          item.user.email
        }}</el-descriptions-item>
        <el-descriptions-item label="申请部门">{{
          item.requestedDepartment.name
        }}</el-descriptions-item>
        <el-descriptions-item label="申请身份"
          ><span class="role-name">{{ item.requestedRole.displayName }}</span>
          <el-tag
            v-if="item.requestedRole.elevated"
            size="small"
            type="warning"
            effect="plain"
            >高权限</el-tag
          ></el-descriptions-item
        >
        <el-descriptions-item label="申请状态">{{
          statusLabel[item.status] || item.status
        }}</el-descriptions-item>
      </el-descriptions>
      <section
        class="permission-panel"
        aria-labelledby="requested-permissions-heading"
      >
        <div>
          <h2 id="requested-permissions-heading">批准后授予的权限</h2>
          <p>{{ item.requestedRole.description }}</p>
        </div>
        <ul>
          <li
            v-for="permission in item.requestedRole.permissions"
            :key="permission"
          >
            {{ permission }}
          </li>
        </ul>
        <el-alert
          v-if="item.requestedRole.elevated"
          type="warning"
          show-icon
          :closable="false"
          title="这是高权限申请。请确认申请人的职责、部门和实际工作范围后再批准。"
        />
      </section>
      <div v-if="item.status === 'PENDING'" class="review-panel">
        <label class="field-shell"
          ><span>审核说明</span
          ><el-input
            v-model="reason"
            name="review-reason"
            autocomplete="off"
            type="textarea"
            maxlength="440"
            show-word-limit
            placeholder="批准时可选；拒绝时必须填写具体原因…"
        /></label>
        <div class="actions">
          <el-button type="danger" :loading="busy" @click="act(false)"
            >拒绝申请</el-button
          >
          <el-button type="primary" :loading="busy" @click="act(true)"
            >批准部门与身份</el-button
          >
        </div>
      </div>
      <el-alert
        v-else
        class="result-alert"
        :title="`该申请${statusLabel[item.status] || item.status}`"
        type="info"
        :closable="false"
      />
    </el-card>
  </section>
</template>

<style scoped>
.detail-card {
  max-width: 980px;
}
.role-name {
  margin-right: 8px;
}
.permission-panel {
  margin-top: 24px;
  padding: 22px 24px;
  border: 1px solid #dce6eb;
  border-radius: 10px;
  background: #f8fafb;
}
.permission-panel h2 {
  margin: 0;
  color: #263f4e;
  font-size: 18px;
}
.permission-panel p {
  margin: 8px 0 0;
  color: #627783;
  line-height: 1.6;
}
.permission-panel ul {
  margin: 14px 0 16px;
  padding-left: 20px;
  color: #405965;
  line-height: 1.9;
}
.review-panel {
  margin-top: 26px;
  padding-top: 24px;
  border-top: 1px solid #e5ecef;
}
.result-alert {
  margin-top: 22px;
}
</style>
