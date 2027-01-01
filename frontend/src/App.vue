<script setup lang="ts">
import { onBeforeUnmount } from 'vue'
import { onUnauthorized } from './api/client'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from './stores/auth'
import AppShell from './components/AppShell.vue'
import AppIcon from './components/AppIcon.vue'

const auth = useAuth()
const router = useRouter()
const route = useRoute()
const unsubscribe = onUnauthorized((token, reason) => {
  // 身份恢复由路由守卫处理。过期的旧请求不能清掉刚登录的新会话。
  if (!auth.user || auth.token !== token) return
  auth.clear()
  void router.replace({ name: 'login', query: { reason } })
})
onBeforeUnmount(unsubscribe)
function retry() {
  router.replace({ path: route.path, query: route.query, hash: route.hash, force: true })
}
function logout() {
  auth.signOut()
  router.replace({ name: 'login', query: { reason: 'logout' } })
}
</script>

<template>
  <main v-if="auth.restoring" class="center-state startup" role="status">
    <AppIcon name="spark" class="brand-mark" /><span class="spinner" /> 正在加载…
  </main>
  <main v-else-if="auth.unavailable" class="center-state" role="alert">
    <AppIcon name="alert" class="state-icon" />
    <h1>页面加载失败</h1>
    <p>无法获取账号信息，请重试。</p>
    <div class="actions">
      <button class="primary" @click="retry">重试</button>
      <button class="secondary" @click="logout">退出登录</button>
    </div>
  </main>
  <AppShell v-else-if="auth.user && route.name !== 'login'" :key="auth.user.id + ':' + auth.user.role" :user="auth.user" @logout="logout">
    <RouterView @logout="logout" />
  </AppShell>
  <RouterView v-else-if="route.name === 'login' || route.name === 'missing'" />
</template>
