<script setup lang="ts">
import { ref, nextTick, onMounted, onUnmounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import type { components } from '../api/generated'
import { roleNames } from '../stores/auth'
import AppIcon from './AppIcon.vue'
defineProps<{user: components['schemas']['UserProfile']; footer?: boolean}>()
defineEmits<{ logout: [] }>()
const route = useRoute()
const expanded = ref(false)
const trigger = ref<HTMLButtonElement>()
const exitButton = ref<HTMLButtonElement>()
const account = ref<HTMLElement>()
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
      <div ref="account" class="account" :class="{footer}" @keydown.esc="expanded && toggle()">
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
</template>
<style scoped>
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
.user:hover {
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
.identity small {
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
.footer {
  border: none;
  margin: 0;
  padding: 0 18px;
  display: flex;
  align-items: center;
}
.footer .user { width: auto; max-width: 100%; gap: var(--space-10); }
.footer .identity { display: flex; gap: var(--space-8); align-items: center; }
.footer small { white-space: nowrap; font-size: var(--font-size-12); }
.footer .avatar { background: var(--color-bg-selected); color: var(--color-text-on-primary-soft); width: 34px; height: 34px; }
.footer .popover { top: auto; bottom: calc(100% - 2px); left: 16px; }
@media (max-width:1023px) {
  .account:not(.footer) :is(.identity,.user svg){display:none}
}
@media (max-width:767px) {
  .account:not(.footer){margin:0;padding:0;border:none}
  .popover {bottom:100%;top:auto}
}
</style>