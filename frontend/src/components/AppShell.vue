<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, onMounted, onUnmounted, provide, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import type { components } from '../api/generated'
import { roleNames } from '../stores/auth'
import AppIcon from './AppIcon.vue'
import { agentKey, type AgentEntry } from '../composables/agentEntry'

const props = defineProps<{ user: components['schemas']['UserProfile'] }>()
// 只在当前已登录的外壳中共享草稿。退出后随外壳销毁，不写入浏览器存储。
provide('messageDrafts', new Map())
provide('replyDrafts', new Map())
provide('messageQuotes', ref<Record<string, components['schemas']['Message'] | null>>({}))
defineEmits<{ logout: [] }>()
const route = useRoute()
const expanded = ref(false)
const trigger = ref<HTMLButtonElement>()
const exitButton = ref<HTMLButtonElement>()
const account = ref<HTMLElement>()
const admin = computed(() => props.user.role === 'ADMIN')
const AgentDialog = defineAsyncComponent(() => import('./AgentDialog.vue'))
const agentOpen = ref(false)
const entry = ref<AgentEntry>()
const recentId = ref<number>()
provide(agentKey, (initial) => {
  if (admin.value || agentOpen.value) return
  entry.value = initial
  agentOpen.value = true
})
function closeAgent(id?: number) {
  if (id || !entry.value) recentId.value = id
  entry.value = undefined
  agentOpen.value = false
}
const business = [
  { path: '/work', icon: 'work', title: '工作台' },
  { path: '/messages', icon: 'messages', title: '消息' },
  { path: '/directory', icon: 'directory', title: '通讯录' },
] as const
const manager = [
  { path: '/review', icon: 'review', title: '工作回顾' },
  { path: '/dashboard', icon: 'dashboard', title: '数据看板' },
] as const
const links = computed(() => {
  if (admin.value) return [{ path: '/admin/users', icon: 'admin', title: '系统管理' }] as const
  return props.user.role === 'MANAGER' ? [...business, ...manager] : business
})
function selected(path: string) {
  return admin.value ? route.meta.area === 'admin' : route.path === path || route.path.startsWith(path + '/')
}

async function toggle() {
  expanded.value = !expanded.value
  await nextTick()
  if (expanded.value) exitButton.value?.focus()
  else trigger.value?.focus()
}
function dismiss(event: Event) {
  if (!account.value?.contains(event.target as Node)) expanded.value = false
}
watch(
  () => route.fullPath,
  () => {
    expanded.value = false
  },
)
onMounted(() => {
  document.addEventListener('click', dismiss)
  document.addEventListener('focusin', dismiss)
})
onUnmounted(() => {
  document.removeEventListener('click', dismiss)
  document.removeEventListener('focusin', dismiss)
})
</script>

<template>
  <div class="shell">
    <aside>
      <div class="brand-lockup"><AppIcon class="brand-mark" name="spark" /><span>Astra</span></div>
      <div ref="account" class="account" @keydown.esc="expanded && toggle()">
        <button
          ref="trigger"
          class="user"
          aria-haspopup="menu"
          :aria-expanded="expanded"
          :aria-label="user.name + '，账号菜单'"
          :title="user.name"
          @click="toggle"
        >
          <span class="avatar">{{ user.name.slice(0, 1) }}</span>
          <span class="identity"
            ><strong>{{ user.name }}</strong
            ><small>{{ roleNames[user.role] }}</small></span
          >
          <AppIcon name="chevron" />
        </button>
        <div v-if="expanded" class="popover" role="menu" aria-label="账号菜单">
          <div class="profile">
            <span class="avatar">{{ user.name.slice(0, 1) }}</span>
            <div>
              <strong>{{ user.name }}</strong>
              <p>{{ user.departmentName }} · {{ user.position }}</p>
            </div>
          </div>
          <dl>
            <dt>账号</dt>
            <dd>{{ user.account }}</dd>
            <dt>部门</dt>
            <dd>{{ user.departmentName }}</dd>
            <dt>角色</dt>
            <dd>{{ roleNames[user.role] }}</dd>
          </dl>
          <button ref="exitButton" role="menuitem" @click="$emit('logout')">
            <AppIcon name="logout" />退出登录
          </button>
        </div>
      </div>
      <nav aria-label="主导航">
        <RouterLink
          v-for="link in links"
          :key="link.path"
          :to="link.path"
          :title="link.title"
          :aria-label="link.title"
          :aria-current="selected(link.path) ? 'page' : undefined"
        >
          <AppIcon :name="link.icon" /><span>{{ link.title }}</span>
          <small v-if="['review', 'dashboard'].includes(link.icon)">规划中</small>
        </RouterLink>
        <div v-if="!admin" class="assistant">
          <button
            title="AI 助手"
            aria-label="AI 助手"
            aria-haspopup="dialog"
            :aria-expanded="agentOpen"
            @click="agentOpen = true"
          >
            <AppIcon name="spark" /><span>AI 助手</span>
          </button>
        </div>
      </nav>
    </aside>
    <main><slot /></main>
    <AgentDialog v-if="!admin && agentOpen" :entry="entry" :resume-id="recentId" @close="closeAgent" />
  </div>
</template>

<style scoped>
.shell {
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
.account {
  position: relative;
  padding-bottom: var(--space-10);
  border-bottom: 1px solid var(--color-border-side);
  margin-bottom: var(--space-10);
}
.user {
  padding: var(--space-4) var(--space-6);
  width: 100%;
  text-align: left;
}
.user:hover,
nav a:hover {
  background: var(--color-bg-hover);
}
.user svg {
  width: 14px;
  color: var(--color-text-tertiary);
}
.identity {
  min-width: 0;
  flex: 1;
  font-size: var(--font-size-13-5);
}
.identity strong {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.identity small,
nav small {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11);
}
.avatar {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: var(--color-avatar-blue);
  color: var(--color-text-inverse);
  flex: none;
}
.popover {
  position: absolute;
  top: 100%;
  left: var(--space-4);
  width: 248px;
  max-width: 94vw;
  padding: var(--space-12);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-pop);
  border-radius: var(--radius-lg);
  overflow-wrap: anywhere;
  z-index: var(--z-index-dropdown);
}
.profile {
  display: flex;
  align-items: center;
  gap: var(--space-10);
  padding: var(--space-4);
}
.profile .avatar {
  width: var(--size-avatar-lg);
  height: var(--size-avatar-lg);
}
.profile p,
dt {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
dl {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: var(--space-8) var(--space-16);
  padding: var(--space-12) var(--space-4);
  margin: var(--space-8) 0;
  border-block: 1px solid var(--color-border-default);
  font-size: var(--font-size-13);
}
dd {
  margin: 0;
}
.popover button {
  color: var(--color-status-danger-base);
  width: 100%;
  min-height: var(--size-control-md);
}
.popover button:hover {
  background: var(--color-status-danger-soft);
}
nav {
  display: flex;
  flex-direction: column;
  overflow: auto;
  padding: var(--space-4);
  margin: -4px;
  gap: var(--space-4);
}
nav a,
.assistant button {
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
.assistant {
  border-top: 1px solid var(--color-border-side);
  margin-top: var(--space-8);
  padding-top: var(--space-8);
}
.assistant button {
  color: var(--color-ai-hover);
}
.assistant button:hover,
.assistant button[aria-expanded='true'] {
  background: var(--color-ai-soft-hover);
}
@media (max-width: 1023px) {
  .shell {
    grid-template-columns: var(--layout-rail-collapsed) minmax(0, 1fr);
  }
  .identity,
  .user svg,
  nav span,
  nav small,
  .brand-lockup span {
    display: none;
  }
  .brand-lockup,
  nav a,
  .assistant button {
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
  .account,
  .assistant {
    margin: 0;
    padding: 0;
    border: 0;
  }
  nav a,
  .assistant {
    flex: 1;
  }
  nav a,
  .assistant button {
    padding: 0;
    min-width: 36px;
  }
  .popover {
    bottom: 100%;
    top: auto;
  }
}
</style>
