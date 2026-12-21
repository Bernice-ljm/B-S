<script setup lang="ts">
import {
  ElAlert,
  ElButton,
  ElCard,
  ElForm,
  ElFormItem,
  ElInput,
  ElOption,
  ElSelect,
  ElTag,
} from "element-plus";
import { computed, onMounted, reactive, ref, shallowRef, watch } from "vue";
import {
  register,
  registrationOptions,
  type RegistrationRoleOption,
} from "@/api/auth";
import type { DepartmentSummary, UserSession } from "@/api/types";
import { readableHttpError } from "@/api/http";
import { showActionFeedback } from "@/utils/actionFeedback";

const departments = ref<DepartmentSummary[]>([]);
const roles = ref<RegistrationRoleOption[]>([]);
const busy = shallowRef(false);
const result = shallowRef<UserSession | null>(null);
const form = reactive({
  username: "",
  fullName: "",
  email: "",
  password: "",
  confirmPassword: "",
  requestedDepartmentId: undefined as number | undefined,
  requestedRoleKey: "",
});
const usernamePattern = /^[a-z0-9][a-z0-9._-]{2,63}$/;
const emailPattern =
  /^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$/;
const passwordBytes = computed(
  () => new TextEncoder().encode(form.password).length,
);
const selectedRole = computed(
  () =>
    roles.value.find((role) => role.roleKey === form.requestedRoleKey) ?? null,
);
const needsDepartment = computed(
  () => form.requestedRoleKey !== "SYSTEM_ADMIN",
);

watch(
  () => form.requestedRoleKey,
  (roleKey) => {
    if (roleKey === "SYSTEM_ADMIN") form.requestedDepartmentId = undefined;
  },
);

onMounted(async () => {
  try {
    const options = await registrationOptions();
    departments.value = options.departments;
    roles.value = options.roles;
    if (!roles.value.some((role) => role.roleKey === form.requestedRoleKey)) {
      form.requestedRoleKey = roles.value[0]?.roleKey ?? "";
    }
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
  }
});

async function submit() {
  const username = form.username.trim().toLowerCase();
  const email = form.email.trim().toLowerCase();
  if (
    !username ||
    !form.fullName.trim() ||
    !email ||
    !form.password ||
    (needsDepartment.value && !form.requestedDepartmentId) ||
    !form.requestedRoleKey
  ) {
    await showActionFeedback("请完整填写注册信息。", { type: "warning" });
    return;
  }
  if (!usernamePattern.test(username)) {
    await showActionFeedback(
      "用户名须为 3–64 位小写字母、数字、点、下划线或连字符，并以字母或数字开头。",
      { type: "warning" },
    );
    return;
  }
  if (email.length > 254 || !emailPattern.test(email)) {
    await showActionFeedback("请输入有效的邮箱地址。", { type: "warning" });
    return;
  }
  if (
    form.password.length < 8 ||
    form.password.length > 72 ||
    passwordBytes.value > 72
  ) {
    await showActionFeedback(
      "密码须为 8–72 个字符，UTF-8 编码后不能超过 72 字节。",
      { type: "warning" },
    );
    return;
  }
  if (form.password !== form.confirmPassword) {
    await showActionFeedback("两次输入的密码不一致。", { type: "warning" });
    return;
  }
  busy.value = true;
  try {
    result.value = await register({
      username,
      fullName: form.fullName.trim(),
      email,
      password: form.password,
      requestedDepartmentId: form.requestedDepartmentId,
      requestedRoleKey: form.requestedRoleKey,
    });
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <div class="login-page registration-page compact-auth-page">
    <el-card v-if="!result" class="login-card registration-card">
      <div class="login-intro">
        <h1>申请企业账号</h1>
      </div>
      <el-form
        class="login-form registration-form floating-form"
        label-position="top"
        @submit.prevent="submit"
      >
        <div class="form-section-title span-2"><strong>账号信息</strong></div>
        <el-form-item label="用户名">
          <el-input
            v-model="form.username"
            name="username"
            autocomplete="username"
            maxlength="64"
            spellcheck="false"
          />
        </el-form-item>
        <el-form-item label="姓名">
          <el-input
            v-model="form.fullName"
            name="name"
            autocomplete="name"
            maxlength="100"
          />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input
            v-model="form.email"
            name="email"
            type="email"
            autocomplete="email"
            maxlength="254"
            spellcheck="false"
          />
        </el-form-item>
        <div class="form-section-title span-2"><strong>身份申请</strong></div>
        <el-form-item label="申请身份">
          <el-select
            v-model="form.requestedRoleKey"
            class="full-button"
            placeholder="请选择"
          >
            <el-option
              v-for="role in roles"
              :key="role.roleKey"
              :value="role.roleKey"
              :label="role.displayName"
            >
              <span>{{ role.displayName }}</span
              ><span v-if="role.elevated" class="option-risk"
                >需管理员授权</span
              >
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item v-if="needsDepartment" label="申请部门">
          <el-select
            v-model="form.requestedDepartmentId"
            class="full-button"
            placeholder="请选择"
          >
            <el-option
              v-for="department in departments"
              :key="department.id"
              :label="department.name"
              :value="department.id"
            />
          </el-select>
        </el-form-item>
        <div v-else class="organization-scope">
          <span>管理范围</span><strong>全组织</strong>
        </div>
        <section
          v-if="selectedRole"
          class="role-preview span-2"
          aria-live="polite"
        >
          <div class="role-preview-heading">
            <strong>{{ selectedRole.displayName }}</strong>
            <el-tag v-if="selectedRole.elevated" type="warning" effect="plain"
              >高权限申请</el-tag
            >
          </div>
          <ul v-if="selectedRole.elevated">
            <li
              v-for="permission in selectedRole.permissions"
              :key="permission"
            >
              {{ permission }}
            </li>
          </ul>
          <el-alert
            v-if="selectedRole.elevated"
            type="warning"
            :closable="false"
            show-icon
            :title="
              selectedRole.roleKey === 'SYSTEM_ADMIN'
                ? '总系统管理员申请面向全组织，不归属具体部门，只能由最高级审批账号批准。'
                : selectedRole.roleKey === 'DEPARTMENT_ADMIN'
                  ? '部门系统管理员只能审核所属部门的普通身份申请，并由总系统管理员批准。'
                  : '提交申请不会直接获得该权限，必须由有权管理员审核批准。'
            "
          />
        </section>
        <div class="form-section-title span-2"><strong>安全设置</strong></div>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            name="new-password"
            type="password"
            autocomplete="new-password"
            maxlength="72"
            show-password
          />
        </el-form-item>
        <el-form-item label="确认密码">
          <el-input
            v-model="form.confirmPassword"
            name="confirm-password"
            type="password"
            autocomplete="new-password"
            maxlength="72"
            show-password
          />
        </el-form-item>
        <el-button
          type="primary"
          native-type="submit"
          :loading="busy"
          class="full-button span-2"
          >提交注册申请</el-button
        >
      </el-form>
      <p class="login-footer muted">
        <router-link to="/login">返回登录</router-link>
      </p>
    </el-card>
    <el-card v-else class="login-card">
      <div class="login-intro">
        <h1>注册申请已提交</h1>
        <p class="muted">
          部门和“{{
            selectedRole?.displayName || "申请身份"
          }}”权限尚未生效。你可以登录查看处理状态。
        </p>
      </div>
      <router-link to="/login"
        ><el-button type="primary" class="full-button"
          >前往登录</el-button
        ></router-link
      >
    </el-card>
  </div>
</template>

<style scoped>
.registration-card {
  width: min(820px, 100%);
}
.registration-form {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 28px;
}
.form-section-title {
  margin: 4px 0 20px;
  padding: 0 0 10px;
  border-bottom: 1px solid var(--app-line);
}
.form-section-title:not(:first-child) {
  margin-top: 8px;
}
.form-section-title strong {
  font-size: 15px;
  color: var(--app-ink);
}
.role-preview {
  margin: 0 0 24px;
  padding: 16px 18px;
  border: 1px solid var(--app-line);
  border-radius: 6px;
  background: var(--app-primary-soft);
}
.role-preview-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
}
.role-preview-heading strong {
  color: var(--app-ink);
  font-size: 16px;
}
.role-preview ul {
  display: flex;
  flex-wrap: wrap;
  gap: 7px 20px;
  margin: 14px 0 16px;
  padding-left: 18px;
  color: var(--app-ink-soft);
  font-size: 13px;
  line-height: 1.6;
}
.organization-scope {
  min-height: 72px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 22px;
}
.organization-scope span {
  color: #344a51;
  font-size: 14px;
  font-weight: 700;
}
.organization-scope strong {
  min-height: 42px;
  display: flex;
  align-items: center;
  padding: 0 12px;
  border: 1px solid var(--app-line);
  border-radius: 6px;
  background: #f5f7f6;
  color: var(--app-ink-soft);
  font-size: 14px;
}
.option-risk {
  float: right;
  margin-left: 24px;
  color: #9a6700;
  font-size: 12px;
}
@media (max-width: 640px) {
  .registration-form {
    grid-template-columns: 1fr;
  }
  .span-2 {
    grid-column: auto;
  }
  .role-preview-heading {
    display: block;
  }
  .role-preview-heading .el-tag {
    margin-top: 12px;
  }
}
</style>
