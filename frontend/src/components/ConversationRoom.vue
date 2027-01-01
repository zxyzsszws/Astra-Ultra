<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { conversationName } from '../utils/conversationName'
import { useRouter } from 'vue-router'
import { useAuth, roleNames } from '../stores/auth'
import { ApiError } from '../api/client'
import type { components } from '../api/generated'
import { conversationDetail } from '../api/conversation'
import AppIcon from './AppIcon.vue'
import MessageHistory from './MessageHistory.vue'
import MessageComposer from './MessageComposer.vue'
import ProfileCard from './ProfileCard.vue'
import RelatedQuestions from './RelatedQuestions.vue'
import { dropPrefix } from '../stores/sessionState'

type S = components['schemas']
const props = defineProps<{
  id: number
  summary?: S['ConversationSummary']
  backQuery: Record<string, string | number>
  backPath?: string
  anchorId?: number
  embedded?: boolean
  question?: Pick<S['Question'], 'id' | 'code'>
}>()
const emit = defineEmits<{
  updated: []
  sent: [message: S['Message']]
  forbidden: []
  revoked: [id: number]
  authorized: [id: number]
  answered: []
}>()
const auth = useAuth()
const router = useRouter()
const conversation = shallowRef<S['ConversationDetail']>()
const title = computed(() => {
  const room = props.summary ?? conversation.value
  return room ? conversationName(room) : ''
})
const failure = ref('')
const info = ref(false)
const infoButton = ref<HTMLButtonElement>()
const panel = ref<HTMLElement>()
const profile = ref<number>()
const history = ref<InstanceType<typeof MessageHistory>>()
const composer = ref<InstanceType<typeof MessageComposer>>()
const quotes = inject('messageQuotes', ref<Record<string, S['Message'] | null>>({}))
const drafts = inject<Map<string, unknown>>('messageDrafts', new Map())
const quoteKey = computed(() =>
  [auth.user?.id, props.id, props.embedded ? 'popup' : 'room', props.question?.id ?? 'ordinary'].join(':'),
)
const replying = ref(false)
const restricted = ref(false)
const sending = computed(() => !!composer.value?.sending)
defineExpose({ sending, revalidate: load })
const readMode = computed(() => props.embedded && !replying.value)
const readOnly = computed(() => conversation.value?.canSend !== true || props.summary?.canSend === false)
const anchor = computed(() => (props.anchorId ? history.value?.find(props.anchorId) : undefined))
const anchorReturnLabel = computed(() => {
  if (props.backPath?.startsWith('/work/event/')) return '返回事件'
  if (props.backPath?.startsWith('/work/question/')) return '返回问题'
  return '返回会话列表'
})
const replyButton = ref<HTMLButtonElement>()
const notice = ref('')
let noticeTimer: ReturnType<typeof setTimeout> | undefined
function announce(text: string) {
  clearTimeout(noticeTimer)
  notice.value = text
  noticeTimer = setTimeout(() => {
    notice.value = ''
  }, 6000)
}
async function beginReply() {
  if (!conversation.value || (props.anchorId && !anchor.value)) return
  if (!(quoteKey.value in quotes.value) && anchor.value) quotes.value[quoteKey.value] = anchor.value
  replying.value = true
  notice.value = ''
  await nextTick()
  composer.value?.focus()
}
async function read() {
  if (composer.value?.sending) return
  replying.value = false
  await nextTick()
  replyButton.value?.focus()
}
function answered(question?: S['QuestionRef']) {
  announce(
    question?.status === 'REPLIED'
      ? '已答复，问题 ' + question.code + ' 已标记为「已回复 · 待确认」'
      : '答复已发送',
  )
  emit('answered')
}
let controller: AbortController | undefined

function deny(scope: 'stream' | 'conversation') {
  conversation.value = undefined
  restricted.value = true
  const prefix = scope === 'stream' ? `${auth.user?.id}:` : `${auth.user?.id}:${props.id}:`
  for (const key of Object.keys(quotes.value)) {
    if (key.startsWith(prefix)) delete quotes.value[key]
  }
  if (props.embedded) dropPrefix(scope === 'stream' ? 'chat:' : `chat:${props.id}:`)
  replying.value = false
  info.value = false
  profile.value = undefined
  failure.value = '当前账号无权查看此会话。'
  if (scope === 'stream') emit('forbidden')
  else emit('revoked', props.id)
}

async function load() {
  replying.value = false
  restricted.value = false
  notice.value = ''
  controller?.abort()
  controller = new AbortController()
  const { signal } = controller
  const token = auth.token
  conversation.value = undefined
  failure.value = ''
  info.value = false
  profile.value = undefined
  try {
    const data = await conversationDetail(token, props.id, signal)
    if (!signal.aborted && auth.token === token) {
      conversation.value = data
      emit('authorized', data.id)
    }
  } catch (error) {
    if (signal.aborted || token !== auth.token) return
    const status = error instanceof ApiError ? error.status : 0
    if (status === 401) {
      auth.clear()
      if (router.currentRoute.value.path === '/messages')
        await router.replace({ name: 'login', query: { reason: 'expired' } })
    } else if ([403, 404].includes(status)) deny('conversation')
    else failure.value = '会话信息加载失败'
  }
}
watch(() => props.id, load, { immediate: true })

async function toggle() {
  info.value = !info.value
  await nextTick()
  if (info.value) panel.value?.focus()
  else infoButton.value?.focus()
}
function outside(e: Event) {
  // 重试时按钮可能已经被加载状态替换，事件路径仍保留原来所属的面板。
  const path = e.composedPath()
  if (
    info.value &&
    panel.value &&
    !path.includes(panel.value) &&
    infoButton.value &&
    !path.includes(infoButton.value)
  )
    void toggle()
}
function sent(message: S['Message']) {
  if (message.conversationId !== props.id) return
  history.value?.append(message, props.embedded)
  if (props.embedded && !props.question) announce('消息已发送')
  emit('sent', message)
}
onMounted(() => document.addEventListener('click', outside))
onBeforeUnmount(() => {
  controller?.abort()
  clearTimeout(noticeTimer)
  if (props.embedded && !drafts.has(quoteKey.value)) delete quotes.value[quoteKey.value]
  document.removeEventListener('click', outside)
})
</script>

<template>
  <section class="room" aria-label="当前会话">
    <header>
      <RouterLink
        v-if="!embedded"
        class="back"
        :to="backPath || { path: '/messages', query: backQuery }"
        aria-label="返回会话列表"
        ><AppIcon name="arrow"
      /></RouterLink>
      <template v-if="conversation">
        <span class="avatar" :class="{ direct: conversation.type === 'DIRECT' }" aria-hidden="true">{{
          title.slice(0, 1)
        }}</span>
        <h2 :title="title">{{ title }}</h2>
        <small v-if="conversation.type === 'GROUP'">群聊 · {{ conversation.members.length }} 人</small>
        <small v-else-if="title !== '单聊'">单聊</small>
        <small v-if="embedded && auth.user" class="viewer">
          {{ auth.user.name }} · {{ roleNames[auth.user.role] }}
        </small>
        <div class="room-actions">
          <button
            ref="infoButton"
            type="button"
            aria-label="会话信息"
            title="会话信息"
            aria-haspopup="dialog"
            :aria-expanded="info"
            @click="toggle"
          >
            <AppIcon name="alert" class="info-icon" />
          </button>
        </div>
      </template>
      <h2 v-else>会话</h2>
    </header>
    <div v-if="!embedded && anchorId && conversation" class="anchor-banner" role="status">
      <span>已定位引用的原消息</span>
      <span aria-hidden="true">·</span>
      <RouterLink :to="backPath || { path: '/messages', query: backQuery }">{{ anchorReturnLabel }}</RouterLink>
    </div>
    <div v-if="restricted && embedded" role="alert" class="restricted">
      <strong>无权查看该会话</strong>
      <p>你已不是该会话成员，或会话不存在。原消息内容不会显示。</p>
    </div>
    <div v-else-if="failure" role="alert" class="center-state">
      <AppIcon name="alert" class="state-icon" />
      <p>{{ failure }}</p>
      <button class="secondary" @click="load">重试</button>
    </div>
    <template v-else-if="conversation">
      <MessageHistory
        :key="id"
        ref="history"
        :conversation-id="id"
        :anchor-id="anchorId"
        :read-mode="readMode || readOnly"
        :embedded="embedded"
        @quote="quotes[quoteKey] = $event"
        @profile="profile = $event"
        @updated="emit('updated')"
        @forbidden="deny"
      />
      <div v-if="embedded" class="mode-bar" :class="{ bound: question && replying }">
        <div>
          <strong v-if="question">问题 {{ question.code }}</strong>
          <span v-if="readMode">阅读模式 · 只查看，不会发出任何消息</span>
          <span v-else-if="question">发往「{{ title }}」，发送后该问题将标记为「已回复 · 待确认」。</span>
          <span v-else>发往「{{ title }}」，普通消息不会改变问题状态。</span>
        </div>
        <button
          v-if="readMode"
          ref="replyButton"
          class="primary"
          :disabled="(!!anchorId && !anchor) || readOnly"
          @click="beginReply"
        >
          去回复
        </button>
        <button v-else class="secondary" :disabled="composer?.sending" @click="read">返回阅读</button>
      </div>
      <p v-if="notice" role="status" class="delivery-notice">{{ notice }}</p>
      <MessageComposer
        v-if="!readMode"
        :key="quoteKey"
        ref="composer"
        :conversation="conversation"
        :target-name="title"
        :readonly="readOnly"
        :embedded="embedded"
        :question-id="question?.id"
        :quote="quotes[quoteKey] ?? null"
        @clear-quote="quotes[quoteKey] = null"
        @forbidden="deny('conversation')"
        @answered="answered"
        @sent="sent"
      />
      <div
        v-if="info"
        ref="panel"
        tabindex="-1"
        role="dialog"
        aria-label="会话成员与事项"
        @keydown.esc.stop.prevent="toggle"
      >
        <div class="title">
          <h2>会话信息</h2>
          <button aria-label="关闭会话信息" @click="toggle">×</button>
        </div>
        <p>
          {{ conversation.type === 'GROUP' ? '群聊' : '单聊' }} · {{ conversation.members.length }} 人 ·
          {{ conversation.visibleMessageCount }} 条可见消息
        </p>
        <strong>成员</strong>
        <ul>
          <li
            v-for="member in conversation.members"
            :key="member.id"
            :title="member.name + ' · ' + member.position"
          >
            <b>{{ member.name.slice(0, 1) }}</b
            >{{ member.name }}
            <small>{{ member.departmentName }} · {{ roleNames[member.role] }}</small>
          </li>
        </ul>
        <RelatedQuestions :conversation-id="id" />
        <small>仅显示你有权查看的成员与消息。</small>
      </div>
      <ProfileCard v-if="profile" :user-id="profile" @close="profile = undefined" />
    </template>
    <p v-else role="status" class="center-state">正在加载会话…</p>
  </section>
</template>

<style scoped>
.restricted {
  margin: auto var(--space-20);
  padding: var(--space-14);
  border: 1px dashed var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
  border-radius: var(--radius-md);
  color: var(--color-status-danger-base);
}
.restricted p {
  margin: var(--space-6) 0 0;
  color: inherit;
}
.anchor-banner {
  display: flex;
  align-items: center;
  gap: var(--space-6);
  min-height: 38px;
  padding: var(--space-6) var(--space-16);
  border-bottom: 1px solid var(--color-border-default);
  color: var(--color-text-secondary);
  background: var(--color-brand-primary-soft);
  font-size: var(--font-size-12-5);
}
.anchor-banner a {
  color: var(--color-text-link);
  font-weight: 600;
}
header .viewer {
  flex: 0 1 auto;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.mode-bar.bound {
  color: var(--color-text-on-primary-soft);
  background: var(--color-brand-primary-soft);
}
.mode-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-12);
  border-top: 1px solid var(--color-border-default);
  padding: var(--space-10) var(--space-16);
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
  overflow-wrap: anywhere;
}
.mode-bar strong {
  color: var(--color-text-on-primary-soft);
  margin-right: var(--space-8);
}
.mode-bar button {
  flex: none;
}
.delivery-notice {
  padding: var(--space-8) var(--space-16);
  color: var(--color-status-ok-base);
  background: var(--color-status-ok-soft);
}
.avatar {
  display: grid;
  place-items: center;
  width: var(--size-avatar-md);
  height: var(--size-avatar-md);
  flex: none;
  border-radius: var(--radius-md);
  background: var(--color-avatar-teal);
  color: var(--color-text-inverse);
}
.avatar.direct {
  background: var(--color-avatar-blue);
  border-radius: 50%;
}
.room {
  display: flex;
  flex-direction: column;
  position: relative;
  min-height: 0;
  min-width: 0;
  background: var(--color-bg-card);
}
header,
.title,
li {
  display: flex;
  align-items: center;
  gap: var(--space-10);
}
header {
  padding: 0 var(--space-16);
  min-height: 60px;
  border-bottom: 1px solid var(--color-border-default);
}
h2 {
  font-size: var(--font-size-15);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.room-actions,
.title button,
li small {
  margin-left: auto;
  flex: none;
}
.room-actions {
  display: flex;
  gap: var(--space-4);
}
.room-actions button {
  position: relative;
  width: var(--size-icon-button-modal-min);
  height: var(--size-icon-button-modal-min);
  color: var(--color-text-secondary);
}
.room-actions button:not([aria-expanded]) {
  color: var(--color-ai-hover);
}
.room-actions button:hover,
.room-actions button:focus-visible,
.room-actions button[aria-expanded='true'] {
  background: var(--color-bg-selected-soft);
}
.room-actions button:focus-visible::after {
  content: attr(title);
  position: absolute;
  z-index: var(--z-index-dropdown);
  top: calc(100% + var(--space-6));
  right: 0;
  white-space: nowrap;
  pointer-events: none;
  font-size: var(--font-size-12);
  padding: var(--space-4) var(--space-8);
  border-radius: var(--radius-xs);
  color: var(--color-text-inverse);
  background: var(--color-text-primary);
}
.info-icon {
  transform: rotate(180deg);
}
.back {
  display: none;
}
small,
p {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
header small {
  flex: none;
}
[role='dialog'] {
  position: absolute;
  z-index: var(--z-index-dropdown);
  top: 54px;
  right: var(--space-14);
  width: min(var(--layout-history-max-width), 94%);
  max-height: calc(100% - 76px);
  overflow: auto;
  padding: var(--space-14);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-lg);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-pop);
  outline: none;
}
.title button {
  font-size: var(--font-size-20);
  width: 28px;
  height: 28px;
}
[role='dialog'] p {
  margin: var(--space-8) 0 var(--space-16);
}
ul {
  padding: 0;
  margin: var(--space-10) 0;
  list-style: none;
  max-height: 220px;
  overflow: auto;
}
li {
  padding: var(--space-6) 0;
  font-size: var(--font-size-13);
  overflow-wrap: anywhere;
}
li b {
  display: grid;
  place-items: center;
  flex: none;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--color-brand-primary-soft);
  color: var(--color-brand-primary);
}
@media (max-width: 767px) {
  .back {
    display: inline-flex;
    transform: rotate(180deg);
  }
  header small {
    display: none;
  }
}
</style>
