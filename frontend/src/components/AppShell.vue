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
      <div class="brand-lockup"><AppIcon class="brand-mark" name="spark" /><span>Astra</span></div>
      <AccountMenu :user="user" @logout="$emit('logout')" />
      <nav aria-label="主导航">
        <RouterLink to="/admin/users" title="系统管理" aria-label="系统管理" :aria-current="$route.meta.area === 'admin' ? 'page' : undefined">
          <AppIcon name="admin" /><span>系统管理</span>
        </RouterLink>
      </nav>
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
}
main {
  min-height: 0;
  overflow: auto;
}
aside {
  background: var(--color-bg-rail);
  border-right: 1px solid var(--color-border-side);
  padding: var(--space-12) var(--space-10);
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
  overflow: auto;
  padding: var(--space-4);
  margin: -4px;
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
nav small {
  margin-left: auto;
}
nav [aria-current='page'] {
  background: var(--color-bg-canvas);
  color: var(--color-brand-primary);
  box-shadow: var(--shadow-rail-active);
  font-weight: 600;
}
@media (max-width: 1023px) {
  .shell {
    grid-template-columns: var(--layout-rail-collapsed) minmax(0, 1fr);
  }
  nav span,
  nav small,
  .brand-lockup span {
    display: none;
  }
  .brand-lockup,
  nav a {
    justify-content: center;
  }
}
@media (max-width: 767px) {
  .shell {
    grid-template-columns: 100%;
    grid-template-rows: minmax(0, 1fr) var(--layout-rail-mobile-bottom);
  }
  aside {
    grid-row: 2;
    flex-direction: row;
    padding: var(--space-8);
    border: 0;
    border-top: 1px solid var(--color-border-side);
  }
  .brand-lockup {
    display: none;
  }
  nav {
    flex: 1;
    flex-direction: row;
  }
  nav a {
    flex: 1;
  }
  nav a {
    padding: 0;
    min-width: 36px;
  }
}
</style>
