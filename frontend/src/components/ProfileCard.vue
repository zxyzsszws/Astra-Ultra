<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '../api/client'
import { directoryApi, type UserProfile } from '../api/directory'
import { roleNames, useAuth } from '../stores/auth'
import AppIcon from './AppIcon.vue'

const props = defineProps<{ userId: number }>()
const emit = defineEmits<{ close: [] }>()

const auth = useAuth()
const router = useRouter()
const profile = ref<UserProfile>()
const busy = ref(false)
const actionBusy = ref(false)
const failure = ref('')
const dialog = ref<HTMLDialogElement>()
const dismiss = ref<HTMLButtonElement>()
let trigger: HTMLElement | undefined
let request: AbortController | undefined

const self = computed(() => profile.value?.id === auth.user?.id)
const canMessage = computed(() => profile.value?.status === 'ACTIVE' && profile.value.role !== 'ADMIN' && !self.value)

function errorMessage(error: unknown, fallback: string) {
  if (error instanceof ApiError && error.status === 404) return '该成员不存在或不可见。'
  if (error instanceof ApiError && error.status === 403) return '当前账号无权查看该成员。'
  return fallback
}

async function load() {
  request?.abort()
  request = new AbortController()
  const signal = request.signal
  const token = auth.token
  profile.value = undefined
  actionBusy.value = false
  failure.value = ''
  if (!token) {
    failure.value = '登录已过期，请重新登录。'
    return
  }
  busy.value = true
  try {
    const result = await directoryApi.getUserProfile(token, props.userId, signal)
    if (signal.aborted || token !== auth.token) return
    profile.value = result
  } catch (error) {
    if (signal.aborted || token !== auth.token) return
    failure.value = errorMessage(error, '资料加载失败，请稍后重试。')
  } finally {
    if (!signal.aborted) busy.value = false
  }
}

watch([() => props.userId, () => auth.token], load, { immediate: true })
onMounted(() => {
  if (document.activeElement instanceof HTMLElement) trigger = document.activeElement
  if (dialog.value?.showModal) dialog.value.showModal()
  else dialog.value?.setAttribute('open','')
  dismiss.value?.focus()
})
onBeforeUnmount(() => {
  request?.abort()
  dialog.value?.close?.()
})

function close() {
  request?.abort()
  dialog.value?.close?.()
  if(trigger?.isConnected) trigger.focus()
  emit('close')
}

async function openGroup(id: number) {
  close()
  await router.push({ path: '/messages', query: { cid: String(id) } })
}

async function openDirect() {
  if (!profile.value || !canMessage.value || actionBusy.value) return
  const token = auth.token
  if (!token) {
    failure.value = '登录已过期，请重新登录。'
    return
  }
  actionBusy.value = true
  failure.value = ''
  const signal = request?.signal ?? new AbortController().signal
  try {
    const conversation = await directoryApi.openDirectConversation(token, profile.value.id, signal)
    if (signal.aborted || token !== auth.token) return
    close()
    await router.push({ path: '/messages', query: { cid: String(conversation.id) } })
  } catch (error) {
    if (!signal.aborted && token === auth.token) {
      failure.value = errorMessage(error, '无法打开单聊，请稍后重试。')
    }
  } finally {
    if (!signal.aborted) actionBusy.value = false
  }
}
</script>

<template>
  <dialog ref="dialog" class="profile-card" aria-modal="true" aria-labelledby="profile-card-title" @cancel.prevent="close" @keydown.esc.stop.prevent="close" @click.self="close">
    <section class="dialog" @click.stop>
      <header>
        <h2 id="profile-card-title">人员资料</h2>
        <button ref="dismiss" class="icon-button" aria-label="关闭资料卡" @click="close">×</button>
      </header>

      <div v-if="busy" class="state" role="status" aria-label="正在加载资料">
        <span class="spinner" />正在加载资料…
      </div>
      <div v-else-if="failure && !profile" class="state" role="alert">
        <AppIcon class="state-icon" name="alert" />
        <p>{{ failure }}</p>
        <button class="secondary" @click="load">重试</button>
      </div>
      <template v-else-if="profile">
        <div class="identity">
          <span class="avatar">{{ profile.name.slice(0, 1) }}</span>
          <div>
            <h3>{{ profile.name }}</h3>
            <p>{{ profile.position }} · {{ profile.departmentName }}</p>
            <div class="tags">
              <span class="role-tag">{{ roleNames[profile.role] }}</span>
              <span class="status-tag" :class="profile.status === 'ACTIVE' ? 'active' : 'disabled'">
                {{ profile.status === 'ACTIVE' ? '启用中' : '账号已停用' }}
              </span>
              <span v-if="self" class="self-tag">当前账号</span>
            </div>
          </div>
        </div>

        <dl class="details">
          <dt>账号编号</dt><dd>{{ profile.account }}</dd>
          <dt>部门</dt><dd>{{ profile.departmentName }}</dd>
          <dt>岗位</dt><dd>{{ profile.position }}</dd>
          <dt>直属主管</dt><dd>{{ profile.leaderName || '—' }}</dd>
          <dt>角色</dt><dd>{{ roleNames[profile.role] }}</dd>
        </dl>

        <section class="shared-groups" aria-labelledby="shared-groups-title">
          <h3 id="shared-groups-title">共同群聊（{{ profile.sharedGroups.length }}）</h3>
          <div v-if="profile.sharedGroups.length" class="group-links">
            <button
              v-for="group in profile.sharedGroups"
              :key="group.id"
              class="group-link"
              :title="group.name"
              @click="openGroup(group.id)"
            >
              {{ group.name }}
            </button>
          </div>
          <p v-else>当前账号与该同事暂无共同群聊</p>
        </section>

        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <footer>
          <button class="secondary" @click="close">关闭</button>
          <button
            v-if="canMessage"
            class="primary"
            data-action="message"
            :disabled="actionBusy"
            @click="openDirect"
          >
            <span v-if="actionBusy" class="spinner" />
            <AppIcon v-else name="messages" />
            {{ actionBusy ? '正在打开…' : '发消息' }}
          </button>
        </footer>
      </template>
    </section>
  </dialog>
</template>

<style scoped>
.profile-card {
  width: min(var(--size-modal-sm), calc(100% - 40px));
  margin: auto;
  padding: 0;
  border: none;
  background: transparent;
  color: inherit;
  overflow: visible;
  overflow-wrap: anywhere;
}
.profile-card::backdrop {
  background: var(--color-overlay-mask);
}
.dialog {
  position: relative;
  width: min(var(--size-modal-sm), 100%);
  max-height: min(88dvh, 680px);
  overflow: auto;
  background: var(--color-bg-card);
  border-radius: var(--radius-semantic-modal);
  box-shadow: var(--shadow-modal);
}
header,
footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-12);
  padding: var(--space-16) var(--space-20);
  border-bottom: 1px solid var(--color-border-default);
}
header h2 {
  font-size: var(--font-size-16);
}
.icon-button {
  width: var(--size-icon-button-touch);
  height: var(--size-icon-button-touch);
  font-size: var(--font-size-24);
  color: var(--color-text-tertiary);
}
.icon-button:hover {
  background: var(--color-bg-hover);
}
.identity {
  display: flex;
  align-items: center;
  gap: var(--space-14);
  padding: var(--space-20);
}
.avatar {
  display: grid;
  place-items: center;
  width: var(--size-avatar-xl);
  height: var(--size-avatar-xl);
  flex: none;
  border-radius: 50%;
  background: var(--color-avatar-blue);
  color: var(--color-text-inverse);
  font-size: var(--font-size-24);
}
.identity h3 {
  font-size: var(--font-size-18);
}
.identity p,
.shared-groups p {
  margin-top: var(--space-4);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13);
}
.tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-6);
  margin-top: var(--space-8);
}
.role-tag,
.status-tag,
.self-tag {
  padding: 2px var(--space-8);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-11-5);
  font-weight: 600;
}
.role-tag,
.self-tag {
  color: var(--color-text-on-primary-soft);
  background: var(--color-brand-primary-soft);
}
.status-tag.active {
  color: var(--color-status-ok-base);
  background: var(--color-status-ok-soft);
}
.status-tag.disabled {
  color: var(--color-status-neutral-base);
  background: var(--color-status-neutral-soft);
}
.details {
  display: grid;
  grid-template-columns: 90px minmax(0, 1fr);
  gap: var(--space-10) var(--space-16);
  padding: var(--space-16) var(--space-20);
  margin: 0;
  border-block: 1px solid var(--color-border-subtle);
  font-size: var(--font-size-13);
}
.details dt {
  color: var(--color-text-tertiary);
}
.details dd {
  margin: 0;
  overflow-wrap: anywhere;
}
.shared-groups {
  padding: var(--space-16) var(--space-20);
}
.shared-groups h3 {
  font-size: var(--font-size-14);
}
.group-links {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-8);
  margin-top: var(--space-10);
}
.group-link {
  min-height: var(--size-chip-height);
  padding: 0 var(--space-10);
  color: var(--color-text-on-primary-soft);
  background: var(--color-brand-primary-soft);
  border-radius: var(--radius-pill);
  font-size: var(--font-size-12);
}
.group-link:hover {
  background: var(--color-brand-primary-soft-hover);
}
.inline-error {
  margin: 0 var(--space-20) var(--space-12);
  padding: var(--space-8) var(--space-10);
  color: var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-12);
}
footer {
  justify-content: flex-end;
  border-top: 1px solid var(--color-border-default);
  border-bottom: 0;
}
.state {
  min-height: 240px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: var(--space-10);
  padding: var(--space-20);
  color: var(--color-text-tertiary);
  text-align: center;
}
.state p {
  max-width: 280px;
}
.state .state-icon {
  width: 42px;
  height: 42px;
  margin: 0;
}
.spinner {
  display: inline-block;
  width: 14px;
  height: 14px;
  border: 2px solid currentColor;
  border-right-color: transparent;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to { transform: rotate(1turn); }
}
@media (max-width: 520px) {
  .profile-card {
    margin-bottom: 0;
    width: 100%;
    max-width: 100%;
  }
  .dialog {
    width: 100%;
    max-height: 92dvh;
    border-radius: var(--radius-semantic-modal) var(--radius-semantic-modal) 0 0;
  }
}
</style>
