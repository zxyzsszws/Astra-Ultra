<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from '../stores/auth'
import { loginDestination } from '../router'
import { ApiError } from '../api/client'
import AppIcon from '../components/AppIcon.vue'

const auth = useAuth()
const route = useRoute()
const router = useRouter()
const account = ref('')
const password = ref('')
const show = ref(false)
const busy = ref(false)
const checked = ref(false)
const error = ref('')
const accountField = ref<HTMLInputElement>()
const passwordField = ref<HTMLInputElement>()
const missingAccount = computed(() => checked.value && !account.value.trim())
const missingPassword = computed(() => checked.value && !password.value)
const notices = {
  expired: '登录已过期，请重新登录。',
  disabled: '账号已停用，请联系系统管理员。',
  logout: '已退出登录',
  role: '角色已变更，请重新登录。',
}
const notice = computed(() => {
  const reason = route.query.reason
  return reason === 'expired' || reason === 'disabled' || reason === 'logout' || reason === 'role'
    ? notices[reason]
    : ''
})

onMounted(() => accountField.value?.focus())

async function submit() {
  if (busy.value) return
  error.value = ''
  checked.value = true
  if (missingAccount.value || missingPassword.value) {
    await nextTick()
    return (missingAccount.value ? accountField : passwordField).value?.focus()
  }
  busy.value = true
  checked.value = false
  try {
    const active = await auth.signIn({ account: account.value.trim(), password: password.value })
    if (active && auth.user) {
      await router.replace(loginDestination(router, route.query.redirect, auth.user.role))
    } else error.value = notices.disabled
  } catch (failure) {
    if (failure instanceof ApiError && failure.status === 401) {
      error.value = failure.code === 'AUTH_ACCOUNT_DISABLED' ? notices.disabled : '账号或密码错误，请重试。'
    } else if (failure instanceof ApiError && failure.status === 429)
      error.value = '登录过于频繁，请稍后重试。'
    else error.value = '登录失败，请稍后重试。'
  } finally {
    busy.value = false
    password.value = ''
    show.value = false
    await nextTick()
    if (error.value) passwordField.value?.focus()
  }
}
</script>

<template>
  <main class="login-page">
    <section class="brand-panel" aria-label="Astra 云网协同办公平台">
      <svg class="orbits" viewBox="0 0 560 900" preserveAspectRatio="xMidYMax slice" aria-hidden="true">
        <g transform="rotate(-30 330 810)" fill="none" stroke="currentColor">
          <ellipse
            v-for="n in 8"
            :key="n"
            cx="330"
            cy="810"
            :rx="458 + n * 20"
            :ry="100 + n * 18"
            :opacity="0.28 - n * 0.027"
          />
        </g>
        <path
          d="M409 678q0 14 14 14-14 0-14 14 0-14-14-14 14 0 14-14M474 636q0 6 6 6-6 0-6 6 0-6-6-6 6 0 6-6"
          fill="currentColor"
        />
      </svg>
      <div class="brand-lockup"><AppIcon name="spark" class="brand-mark" />Astra</div>
      <p class="slogan">让事件、消息与 AI<br />在同一处协同</p>
      <ul>
        <li><AppIcon name="work" />事件进展与协作，一屏掌握</li>
        <li><AppIcon name="messages" />会话、引用回复与 @ 提及</li>
        <li><AppIcon name="spark" />AI 助手只基于你可见的内容作答与执行</li>
      </ul>
      <small>Astra · 云网协同办公平台</small>
    </section>
    <section class="login-content">
      <form :aria-busy="busy" aria-labelledby="login-title" novalidate @submit.prevent="submit">
        <h1 id="login-title">登录 Astra</h1>
        <p>使用你的工作账号继续</p>
        <label for="account">账号</label>
        <input
          id="account"
          ref="accountField"
          v-model="account"
          autocomplete="username"
          autocapitalize="off"
          :spellcheck="false"
          maxlength="32"
          placeholder="请输入账号"
          :disabled="busy"
          required
          :aria-invalid="missingAccount"
          :aria-describedby="missingAccount ? 'account-error' : undefined"
        />
        <span v-if="missingAccount" id="account-error" class="validation">请输入账号</span>
        <label for="password">密码</label>
        <div class="password">
          <input
            id="password"
            ref="passwordField"
            v-model="password"
            :type="show ? 'text' : 'password'"
            autocomplete="current-password"
            maxlength="100"
            placeholder="请输入密码"
            :disabled="busy"
            required
            :aria-invalid="missingPassword"
            :aria-describedby="missingPassword ? 'password-error' : undefined"
          />
          <button
            type="button"
            :aria-label="show ? '隐藏密码' : '显示密码'"
            :aria-pressed="show"
            :disabled="busy"
            @click="show = !show"
          >
            <AppIcon :name="show ? 'hidden' : 'eye'" />
          </button>
        </div>
        <span v-if="missingPassword" id="password-error" class="validation">请输入密码</span>
        <div
          v-if="error || (notice && !busy)"
          class="notice"
          :role="error ? 'alert' : 'status'"
          :class="{ warning: (error || notice) === notices.disabled }"
        >
          <AppIcon name="alert" />{{ error || notice }}
        </div>
        <button type="submit" class="primary" :disabled="busy">
          <span v-if="busy" class="spinner" />{{ busy ? '登录中…' : '登录' }}
        </button>
        <small>遇到登录问题，请联系系统管理员。</small>
      </form>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  display: grid;
  grid-template-columns: min(560px, 44vw) 1fr;
  min-height: 100dvh;
}
.brand-panel {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  justify-content: center;
  padding: var(--space-64) var(--space-32) var(--space-64) clamp(36px, 5vw, 64px);
  color: var(--color-text-inverse);
  background:
    radial-gradient(ellipse at 90% 57%, rgb(255 255 255 / 10%), transparent 52%),
    radial-gradient(ellipse at 8% 95%, rgb(0 255 244 / 12%), transparent 55%),
    linear-gradient(160deg, #0f2d6b, var(--color-brand-primary) 62%, var(--color-message-me-from));
}
.orbits {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  z-index: -1;
  opacity: 0.72;
}
.brand-lockup {
  font-size: 32px;
  color: inherit;
  gap: var(--space-12);
}
.brand-lockup .brand-mark {
  width: 40px;
  height: 40px;
  padding: var(--space-8);
  border-radius: var(--radius-md);
  background: var(--color-bg-canvas);
  color: var(--color-brand-primary);
}
.slogan {
  font-size: var(--font-size-22);
  line-height: 1.5;
  font-weight: 600;
  margin: var(--space-40) 0 var(--space-24);
}
ul {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: var(--space-12);
}
li {
  display: flex;
  align-items: center;
  gap: var(--space-12);
  color: rgb(255 255 255 / 90%);
}
li svg {
  width: 18px;
  height: 18px;
}
.brand-panel small {
  position: absolute;
  bottom: var(--space-32);
  opacity: 0.84;
}
.login-content {
  display: grid;
  place-items: center;
  padding: var(--space-32) var(--space-20);
}
form {
  width: min(400px, 100%);
  display: flex;
  flex-direction: column;
  padding: var(--space-8) 0;
}
h1 {
  font-size: var(--font-size-24);
  line-height: 1.3;
  margin: 0 0 var(--space-8);
}
form p,
form small {
  color: var(--color-text-tertiary);
}
form p {
  margin-bottom: var(--space-12);
}
form small {
  text-align: center;
  margin-top: var(--space-18);
}
label {
  font-size: var(--font-size-13);
  font-weight: 500;
  margin: var(--space-16) 0 var(--space-8);
}
input,
button[type='submit'] {
  width: 100%;
  height: var(--size-control-xl);
}
input {
  padding: 0 var(--space-12);
}
input[aria-invalid='true'] {
  border-color: var(--color-status-danger-base);
}
.validation {
  color: var(--color-status-danger-base);
  font-size: var(--font-size-12);
  margin-top: var(--space-4);
}
.password {
  position: relative;
}
.password input {
  padding-right: var(--space-48);
}
.password button {
  position: absolute;
  top: 4px;
  right: 4px;
  width: 34px;
  height: 34px;
  color: var(--color-text-tertiary);
}
.password button:hover {
  color: var(--color-brand-primary);
  background: var(--color-bg-hover);
}
button[type='submit'] {
  margin-top: var(--space-24);
  font-size: var(--font-size-14);
}
.notice {
  display: flex;
  align-items: center;
  gap: var(--space-8);
  margin-top: var(--space-16);
  padding: var(--space-8) var(--space-10);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-12-5);
  background: var(--color-status-info-soft);
  color: var(--color-status-info-base);
}
.notice svg {
  width: 16px;
  height: 16px;
}
.notice[role='alert'] {
  background: var(--color-status-danger-soft);
  color: var(--color-status-danger-base);
}
.notice.warning {
  background: var(--color-status-warn-soft);
  color: var(--color-status-warn-base);
}
@media (max-width: 899px) {
  .login-page {
    grid-template-columns: 1fr;
    grid-template-rows: 64px 1fr;
  }
  .brand-panel {
    padding: 0 var(--space-20);
    flex-direction: row;
    justify-content: flex-start;
    align-items: center;
    gap: var(--space-16);
  }
  .brand-lockup {
    font-size: var(--font-size-20);
    gap: var(--space-8);
  }
  .brand-lockup .brand-mark {
    width: 28px;
    height: 28px;
    padding: var(--space-6);
    border-radius: var(--radius-sm);
  }
  .slogan {
    margin: 0;
    white-space: nowrap;
    text-overflow: ellipsis;
    overflow: hidden;
    font-size: var(--font-size-12);
    font-weight: 400;
  }
  br,
  ul,
  .brand-panel small,
  .orbits {
    display: none;
  }
}
</style>
