<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { roleNames, useAuth } from '../stores/auth'
import AppIcon from '../components/AppIcon.vue'

defineEmits<{ logout: [] }>()
const auth = useAuth()
const route = useRoute()
const reason = computed(() => {
  if (auth.user?.role === 'ADMIN') return '工作台、消息与通讯录仅对业务用户开放。'
  if (route.query.area === 'manager') return '数据看板与工作回顾仅对业务管理人员开放。'
  return '系统管理仅对系统管理员开放。'
})
</script>

<template>
  <section class="center-state">
    <template v-if="route.name === 'missing'">
      <AppIcon name="search" class="state-icon" />
      <h1>页面不存在</h1>
      <p>链接可能已失效，或地址有误。</p>
      <RouterLink class="primary" :to="auth.user ? auth.home : '/login'">返回首页</RouterLink>
    </template>
    <template v-else-if="route.path === '/403' && auth.user">
      <AppIcon name="lock" class="state-icon" />
      <h1>无权访问该页面</h1>
      <p>当前账号（{{ roleNames[auth.user.role] }}）无权访问此页面。<br />{{ reason }}</p>
      <div class="actions">
        <RouterLink class="primary" :to="auth.home">{{
          auth.user.role === 'ADMIN' ? '前往系统管理' : '返回工作台'
        }}</RouterLink>
        <button class="secondary" @click="$emit('logout')">退出登录</button>
      </div>
    </template>
    <template v-else>
      <AppIcon
        :name="route.meta.area === 'admin' ? 'admin' : route.path === '/directory' ? 'directory' : 'work'"
        class="state-icon"
      />
      <h1>{{ route.meta.title }}</h1>
      <template v-if="route.meta.area === 'admin'">
        <p>此管理功能暂未开放。系统管理员无法查看业务消息。</p>
      </template>
      <template v-else>
        <p>此功能暂未开放，你可以先查看会话列表。</p>
        <RouterLink class="primary" to="/messages">查看消息<AppIcon name="arrow" /></RouterLink>
      </template>
    </template>
  </section>
</template>
