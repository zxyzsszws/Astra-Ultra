<script setup lang="ts">
import { provide, ref, onBeforeUnmount } from 'vue'
import type { components } from '../api/generated'
import { onScopeRemoved } from '../stores/sessionState'
import AccountMenu from './AccountMenu.vue'
import BusinessShell from './BusinessShell.vue'
import AppIcon from './AppIcon.vue'

defineProps<{ user: components['schemas']['UserProfile'] }>()
defineEmits<{ logout: [] }>()
const chat = new Map<string, unknown>()
const replies = new Map<string, unknown>()
provide('messageDrafts', chat)
provide('replyDrafts', replies)
const quotes = ref<Record<string, components['schemas']['Message'] | null>>({})
const adminPages = [
  { path: 'users', label: '用户与权限', icon: 'directory' },
  { path: 'skills', label: 'Skill 管理', icon: 'puzzle' },
  { path: 'model', label: '模型配置', icon: 'cpu' },
  { path: 'audit', label: '审计日志', icon: 'document' },
] as const
provide('messageQuotes', quotes)
const unsubscribe = onScopeRemoved(prefix => {
  for (const key of Object.keys(quotes.value)) {
    const [, id] = key.split(':')
    if (prefix === 'chat:' || prefix === 'chat:' + id + ':') delete quotes.value[key]
  }
  for (const drafts of [chat, replies]) {
    for (const key of drafts.keys()) if (key.startsWith(prefix)) drafts.delete(key)
  }
})
onBeforeUnmount(unsubscribe)
</script>
<template>
  <div v-if="user.role === 'ADMIN'" class="shell">
    <aside>
      <div class="brand-lockup"><strong>Astra</strong><span>系统管理</span></div>
      <nav aria-label="管理功能">
        <RouterLink v-for="page in adminPages" :key="page.path" :to="'/admin/' + page.path">
          <AppIcon :name="page.icon" /><span>{{ page.label }}</span>
        </RouterLink>
      </nav>
      <AccountMenu class="admin-account" :user="user" @logout="$emit('logout')" />
    </aside>
    <main><slot /></main>
  </div>
  <BusinessShell v-else :user="user" @logout="$emit('logout')"><slot /></BusinessShell>
</template>
<style scoped>.shell {
  display: grid;
  grid-template-columns: var(--layout-rail-width) minmax(0, 1fr);
  height: 100dvh;
  overflow: hidden;
  background: var(--color-bg-page);
}
main {
  min-height: 0;
  overflow: auto;
}
aside {
  padding: var(--space-16);
  display: flex;
  flex-direction: column;
  min-height: 0;
  z-index: var(--z-index-nav);
}
.brand-lockup {
  min-height: 48px;
  padding: 0 var(--space-6);
  margin-bottom: var(--space-6);
}
nav {
  display: flex;
  flex-direction: column;
  padding: var(--space-4);
  gap: var(--space-4);
}
nav a {
  width: 100%;
  min-height: var(--size-rail-item);
  justify-content: flex-start;
  padding: 0 var(--space-12);
  font-size: var(--font-size-13-5);
  color: var(--color-text-secondary);
  gap: var(--space-10);
}
nav [aria-current='page'] {
  background: var(--color-bg-selected-soft);
  color: var(--workspace-button-base);
  font-weight: 600;
}
.admin-account { margin-block-start:var(--space-16); }
@media (max-width: 767px) {
  .shell {
    grid-template-columns: 100%;
    grid-template-rows: auto minmax(0, 1fr);
  }
  aside {
    display:grid;grid-template-columns:minmax(0,1fr) auto;
    padding:var(--space-8);
  }
  nav {
    grid-column:1/-1;grid-row:2;
    flex-direction: row;
    flex-wrap:wrap;
  }
  nav a {
    width:auto;padding:0 var(--space-6);
  }
  .admin-account { grid-column:2;grid-row:1;margin:0;min-width:0; }
}
</style>
