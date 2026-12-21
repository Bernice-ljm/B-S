<script setup lang="ts">
import { ElButton, ElCard, ElForm, ElFormItem, ElInput } from "element-plus";
import { reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { authState, login } from "@/api/auth";
import { readableHttpError } from "@/api/http";
import { showActionFeedback } from "@/utils/actionFeedback";
const route = useRoute(),
  router = useRouter(),
  busy = ref(false),
  form = reactive({ username: "", password: "" });
async function submit() {
  if (!form.username || !form.password) {
    await showActionFeedback("请输入用户名和密码。", { type: "warning" });
    return;
  }
  busy.value = true;
  try {
    await login(form.username, form.password);
    await router.replace(
      authState.user?.status === "PENDING_CONFIRMATION"
        ? "/profile"
        : String(route.query.redirect || "/applications"),
    );
  } catch (e) {
    await showActionFeedback(readableHttpError(e), { type: "error" });
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="login-page compact-auth-page">
    <el-card class="login-card">
      <div class="login-intro">
        <h1>登录工作台</h1>
      </div>
      <el-form class="login-form" label-position="top" @submit.prevent="submit">
        <el-form-item label="用户名"
          ><el-input v-model="form.username" autocomplete="username"
        /></el-form-item>
        <el-form-item label="密码"
          ><el-input
            v-model="form.password"
            type="password"
            autocomplete="current-password"
            show-password
        /></el-form-item>
        <el-button
          type="primary"
          native-type="submit"
          :loading="busy"
          class="full-button"
          >登录</el-button
        >
      </el-form>
      <p class="login-footer muted">
        还没有账号？<router-link to="/register">注册账号</router-link>
      </p>
    </el-card>
  </div>
</template>
