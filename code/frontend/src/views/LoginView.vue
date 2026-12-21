<script setup lang="ts">
import { Icon } from "@iconify/vue";
import arrowRightIcon from "@iconify-icons/lucide/arrow-right";
import checkIcon from "@iconify-icons/lucide/check";
import fileTextIcon from "@iconify-icons/lucide/file-text";
import eyeIcon from "@iconify-icons/lucide/eye";
import eyeOffIcon from "@iconify-icons/lucide/eye-off";
import routeIcon from "@iconify-icons/lucide/git-branch";
import shieldIcon from "@iconify-icons/lucide/shield-check";
import { ElButton, ElForm } from "element-plus";
import { reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { authState, login } from "@/api/auth";
import { readableHttpError } from "@/api/http";
import { showActionFeedback } from "@/utils/actionFeedback";
const route = useRoute(),
  router = useRouter(),
  busy = ref(false),
  showPassword = ref(false),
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
  <main class="login-page" aria-labelledby="login-title">
    <section class="login-context" aria-label="审批工作概览">
      <div class="context-heading">
        <span class="context-mark"><Icon :icon="routeIcon" /></span>
        <div>
          <p>企业审批系统</p>
          <h1>让每一项申请都有清楚的去向</h1>
        </div>
      </div>

      <div class="workflow-preview" aria-label="申请处理流程示意">
        <div class="workflow-row is-complete">
          <span class="workflow-icon" aria-hidden="true"><Icon :icon="fileTextIcon" /></span>
          <div><strong>提交申请</strong><small>填写业务信息与附件</small></div>
          <span class="workflow-state"><Icon :icon="checkIcon" /> 已提交</span>
        </div>
        <div class="workflow-connector" aria-hidden="true"></div>
        <div class="workflow-row is-current">
          <span class="workflow-icon" aria-hidden="true"><Icon :icon="routeIcon" /></span>
          <div><strong>按流程审批</strong><small>任务到达对应审批人</small></div>
          <span class="workflow-state">处理中</span>
        </div>
        <div class="workflow-connector" aria-hidden="true"></div>
        <div class="workflow-row">
          <span class="workflow-icon" aria-hidden="true"><Icon :icon="shieldIcon" /></span>
          <div><strong>留存记录</strong><small>结果、意见和操作可追溯</small></div>
          <span class="workflow-state">待完成</span>
        </div>
      </div>
    </section>

    <section class="login-panel">
      <div class="login-intro">
        <h2 id="login-title">登录</h2>
        <p>使用已注册的账号进入工作台</p>
      </div>
      <el-form class="login-form" label-position="top" @submit.prevent="submit">
        <div class="floating-field">
          <input
            id="login-username"
            v-model="form.username"
            class="floating-input"
            type="text"
            name="username"
            placeholder=" "
            autocomplete="username"
            spellcheck="false"
          />
          <label for="login-username">用户名</label>
          <span class="field-flow" aria-hidden="true"></span>
        </div>
        <div class="floating-field has-action">
          <input
            id="login-password"
            v-model="form.password"
            class="floating-input"
            :type="showPassword ? 'text' : 'password'"
            name="password"
            placeholder=" "
            autocomplete="current-password"
          />
          <label for="login-password">密码</label>
          <button
            type="button"
            class="password-toggle"
            :aria-label="showPassword ? '隐藏密码' : '显示密码'"
            :aria-pressed="showPassword"
            @click="showPassword = !showPassword"
          >
            <Icon :icon="showPassword ? eyeOffIcon : eyeIcon" aria-hidden="true" />
          </button>
          <span class="field-flow" aria-hidden="true"></span>
        </div>
        <el-button
          type="primary"
          native-type="submit"
          :loading="busy"
          class="login-submit"
        >
          登录
          <Icon :icon="arrowRightIcon" aria-hidden="true" />
        </el-button>
      </el-form>
      <p class="login-footer">
        还没有账号？<router-link to="/register">注册账号</router-link>
      </p>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  width: min(1180px, calc(100% - 64px));
  min-height: calc(100vh - 64px);
  margin: 0 auto;
  padding: clamp(42px, 7vh, 88px) 0;
  display: grid;
  grid-template-columns: minmax(0, 1.16fr) minmax(380px, 0.84fr);
  align-items: stretch;
  gap: 0;
}

.login-context {
  position: relative;
  min-height: 590px;
  padding: clamp(48px, 6vw, 76px);
  overflow: hidden;
  border: 1px solid #174f4d;
  border-radius: 10px 0 0 10px;
  background-color: #155f5c;
  background-image:
    linear-gradient(rgba(255, 255, 255, 0.035) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.035) 1px, transparent 1px);
  background-size: 36px 36px;
  color: #f5fbf9;
}

.login-context::after {
  content: "";
  position: absolute;
  right: -90px;
  bottom: -120px;
  width: 310px;
  height: 310px;
  border: 56px solid rgba(255, 255, 255, 0.055);
  border-radius: 50%;
}

.context-heading { display: flex; align-items: flex-start; gap: 18px; }
.context-mark {
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  flex: 0 0 auto;
  border: 1px solid rgba(255, 255, 255, 0.28);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.09);
}
.context-mark svg { width: 22px; height: 22px; }
.context-heading p { margin: 1px 0 13px; color: #bcd9d5; font-size: 14px; }
.context-heading h1 {
  max-width: 520px;
  margin: 0;
  color: #fff;
  font-size: clamp(30px, 3.2vw, 46px);
  font-weight: 680;
  line-height: 1.24;
  letter-spacing: -0.035em;
}

.workflow-preview { position: relative; z-index: 1; max-width: 520px; margin: 72px 0 0 62px; }
.workflow-row {
  min-height: 76px;
  display: grid;
  grid-template-columns: 38px minmax(0, 1fr) auto;
  align-items: center;
  gap: 14px;
  padding: 13px 16px;
  border: 1px solid rgba(255, 255, 255, 0.17);
  border-radius: 7px;
  background: rgba(10, 48, 47, 0.48);
}
.workflow-row.is-current { border-color: rgba(255, 255, 255, 0.48); background: rgba(9, 44, 43, 0.72); }
.workflow-icon {
  width: 36px;
  height: 36px;
  display: grid;
  place-items: center;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.1);
  color: #d9eeeb;
}
.workflow-icon svg { width: 18px; height: 18px; }
.workflow-row strong, .workflow-row small { display: block; }
.workflow-row strong { font-size: 15px; font-weight: 650; }
.workflow-row small { margin-top: 5px; color: #b8d2cf; font-size: 12px; }
.workflow-state { color: #c4dcda; font-size: 12px; white-space: nowrap; }
.workflow-state svg { width: 13px; height: 13px; vertical-align: -2px; }
.workflow-connector { width: 1px; height: 17px; margin-left: 34px; background: rgba(255, 255, 255, 0.3); }

.login-panel {
  display: flex;
  flex-direction: column;
  justify-content: center;
  padding: clamp(46px, 5vw, 72px);
  border: 1px solid var(--app-line);
  border-left: 0;
  border-radius: 0 10px 10px 0;
  background: var(--app-surface-strong);
}
.login-intro { margin-bottom: 34px; }
.login-intro h2 { margin: 0; font-size: 32px; letter-spacing: -0.03em; }
.login-intro p { margin: 10px 0 0; color: var(--app-muted); font-size: 14px; }
.floating-field { position: relative; margin-bottom: 22px; }
.floating-input {
  width: 100%;
  height: 58px;
  padding: 23px 15px 8px;
  border: 1px solid var(--app-line-strong);
  border-radius: 6px;
  outline: 0;
  background: #fff;
  color: var(--app-ink);
  font-size: 16px;
  transition: border-color 180ms ease, box-shadow 180ms ease;
}
.has-action .floating-input { padding-right: 48px; }
.floating-field label {
  position: absolute;
  top: 18px;
  left: 15px;
  color: var(--app-muted);
  font-size: 15px;
  line-height: 20px;
  pointer-events: none;
  transform-origin: left top;
  transition: transform 180ms cubic-bezier(.2, .75, .3, 1), color 180ms ease;
}
.floating-input:focus,
.floating-input:not(:placeholder-shown) { border-color: #7da5a1; }
.floating-input:focus + label,
.floating-input:not(:placeholder-shown) + label {
  color: var(--app-primary);
  transform: translateY(-11px) scale(.78);
}
.field-flow {
  position: absolute;
  right: 50%;
  bottom: 0;
  left: 50%;
  height: 2px;
  border-radius: 0 0 6px 6px;
  background: var(--app-primary);
  transition: right 220ms cubic-bezier(.2, .75, .3, 1), left 220ms cubic-bezier(.2, .75, .3, 1);
}
.floating-input:focus ~ .field-flow { right: 0; left: 0; }
.floating-input:focus { box-shadow: 0 0 0 3px var(--app-focus); }
.password-toggle {
  position: absolute;
  z-index: 2;
  top: 10px;
  right: 8px;
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--app-muted);
}
.password-toggle:hover { background: var(--app-primary-soft); color: var(--app-primary); }
.password-toggle svg { width: 18px; height: 18px; }
.login-submit { width: 100%; min-height: 46px; margin-top: 2px; font-weight: 700; }
.login-submit svg { width: 17px; height: 17px; margin-left: 6px; }
.login-footer { margin: 30px 0 0; padding-top: 22px; border-top: 1px solid var(--app-line); color: var(--app-muted); font-size: 14px; }
.login-footer a { margin-left: 4px; font-weight: 650; text-underline-offset: 3px; }

@media (max-width: 880px) {
  .login-page { width: min(620px, calc(100% - 40px)); grid-template-columns: 1fr; }
  .login-context { min-height: auto; padding: 34px; border-radius: 10px 10px 0 0; }
  .context-heading h1 { font-size: 28px; }
  .workflow-preview { margin: 36px 0 0; }
  .workflow-row:nth-of-type(n + 3), .workflow-connector:nth-of-type(n + 2) { display: none; }
  .login-panel { border: 1px solid var(--app-line); border-top: 0; border-radius: 0 0 10px 10px; }
}

@media (max-width: 560px) {
  .login-page { width: 100%; min-height: calc(100vh - 64px); padding: 0; }
  .login-context { padding: 28px 22px; border: 0; border-radius: 0; }
  .context-mark { width: 38px; height: 38px; }
  .context-heading h1 { font-size: 24px; }
  .workflow-preview { display: none; }
  .login-panel { padding: 34px 22px 46px; border: 0; border-radius: 0; }
  .login-intro h2 { font-size: 28px; }
}
</style>
