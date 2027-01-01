<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, toRef, watch } from 'vue'
import dayjs from 'dayjs'
import type { components } from '../api/generated'
import { useAuth } from '../stores/auth'
import { useHistory } from '../composables/useHistory'

type Message = components['schemas']['Message']

const props = defineProps<{
  conversationId: number
  anchorId?: number
  readMode?: boolean
  embedded?: boolean
}>()
const emit = defineEmits<{
  quote: [message: Message]
  profile: [userId: number]
  updated: []
  forbidden: [scope: 'stream' | 'conversation']
}>()

const auth = useAuth()
const scrollBox = ref<HTMLElement>()
const highlighted = ref<number>()
let highlightTimer: ReturnType<typeof setTimeout> | undefined
let preserveScroll = false
let renderedOnce = false
let locateSequence = 0

const history = reactive(
  useHistory(toRef(props, 'conversationId'), {
    token: () => auth.token,
    onUpdated: () => emit('updated'),
    onForbidden: (scope) => emit('forbidden', scope),
  }),
)

const rows = computed(() => {
  let previousDay = ''
  const year = dayjs().year()
  const viewer = auth.user?.id
  return history.messages.map((message) => {
    const date = dayjs(message.sentAt)
    const day = date.format('YYYY-MM-DD')
    const separator = day === previousDay ? '' : date.format(date.year() === year ? 'M月D日' : 'YYYY年M月D日')
    previousDay = day
    return {
      message,
      separator,
      time: date.format('HH:mm'),
      mentioned: message.senderId !== viewer && message.mentions?.some((member) => member.id === viewer),
    }
  })
})

function quote(message: Message) {
  emit('quote', message)
}

function profile(userId: number) {
  emit('profile', userId)
}

function preview(message: Message): string {
  const reply = message.replyTo
  if (!reply) return ''
  const name = reply.senderName ?? '原消息'
  const text = reply.contentPreview ?? ''
  return `${name}：${text}`
}

async function locate(messageId: number) {
  const sequence = ++locateSequence
  const message = await history.locate(messageId)
  if (sequence !== locateSequence) return
  if (!message) return
  await nextTick()
  const target = scrollBox.value?.querySelector(`#message-${message.id}`)
  target?.scrollIntoView?.({ block: 'center', behavior: 'smooth' })
  highlighted.value = message.id
  if (highlightTimer !== undefined) clearTimeout(highlightTimer)
  highlightTimer = setTimeout(() => {
    highlighted.value = undefined
  }, 1_200)
}

async function loadOlder() {
  const element = scrollBox.value
  const previousHeight = element?.scrollHeight ?? 0
  preserveScroll = true
  try {
    await history.loadOlder()
    await nextTick()
    if (element && previousHeight) element.scrollTop += element.scrollHeight - previousHeight
  } finally {
    preserveScroll = false
  }
}

async function retry() {
  await history.load()
  await nextTick()
  scrollToBottom()
}

function scrollToBottom() {
  const element = scrollBox.value
  if (element) element.scrollTop = element.scrollHeight
}

// Keep the last message in view as the composer grows, without moving
// readers who have scrolled back to older messages.
let resizeObserver: ResizeObserver | undefined
onMounted(() => {
  const list = scrollBox.value
  if (!list || props.embedded || typeof ResizeObserver === 'undefined') return
  let height = list.clientHeight
  resizeObserver = new ResizeObserver(() => {
    if (list.clientHeight < height && list.scrollHeight - list.scrollTop - height <= 1) scrollToBottom()
    height = list.clientHeight
  })
  resizeObserver.observe(list)
})

function append(message: Message, reveal = false) {
  const element = scrollBox.value
  const wasNearBottom = !element || element.scrollHeight - element.scrollTop - element.clientHeight < 96
  history.append(message)
  if (reveal) void locate(message.id)
  else if (wasNearBottom) void nextTick(scrollToBottom)
}

watch(
  () => history.messages,
  async () => {
    if (preserveScroll) return
    await nextTick()
    const element = scrollBox.value
    // Initial history loads at the end. Subsequent SSE pages only move the
    // viewport when the user was already reading the newest messages.
    if (!element || !renderedOnce || element.scrollHeight - element.scrollTop - element.clientHeight < 96) {
      scrollToBottom()
    }
    renderedOnce = true
  },
  { flush: 'post' },
)

watch(
  () => props.conversationId,
  () => {
    renderedOnce = false
    locateSequence += 1
    highlighted.value = undefined
    if (highlightTimer !== undefined) clearTimeout(highlightTimer)
  },
)

watch(
  () => [props.anchorId, history.loading] as const,
  async ([anchor, loading]) => {
    if (!loading && anchor && Number.isSafeInteger(anchor) && anchor > 0) {
      await nextTick()
      await locate(anchor)
    }
  },
  { immediate: true, flush: 'post' },
)
onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  locateSequence += 1
  if (highlightTimer !== undefined) clearTimeout(highlightTimer)
})
defineExpose({
  append,
  find: (id: number) =>
    history.messages.find((row) => row.id === id && row.conversationId === props.conversationId),
})
</script>

<template>
  <section class="message-history" :class="{ embedded }" aria-label="消息历史">
    <div class="history-toolbar">
      <button class="load-older" :disabled="!history.hasOlder || history.loadingOlder" @click="loadOlder">
        {{ history.loadingOlder ? '加载中…' : history.hasOlder ? '加载更早消息' : '已显示全部消息' }}
      </button>
      <small>{{ history.messages.length }} 条消息</small>
    </div>

    <div
      ref="scrollBox"
      class="message-list"
      role="log"
      aria-live="polite"
      :aria-busy="history.loading || history.loadingOlder"
    >
      <div v-if="history.error" class="error-state" role="alert">
        <span>{{ history.error }}</span>
        <button class="secondary" @click="retry">重试</button>
      </div>
      <div v-else-if="history.loading && !history.messages.length" class="skeletons" role="status">
        <div v-for="i in 4" :key="i" class="skeleton" :class="{ mine: i % 2 === 0 }" />
      </div>
      <div v-else-if="!history.messages.length" class="empty-state" role="status">
        <span class="empty-icon" aria-hidden="true">⌁</span>
        <p>还没有消息，发第一条消息开始会话吧。</p>
      </div>
      <template v-else>
        <template v-for="{ message, separator, time, mentioned } in rows" :key="message.id">
          <div v-if="separator" class="day-divider">
            <time :datetime="message.sentAt">{{ separator }}</time>
          </div>
          <article
            :id="`message-${message.id}`"
            class="message-row"
            :class="{
              mine: message.senderId === auth.user?.id,
              highlighted: highlighted === message.id,
              anchor: embedded && anchorId === message.id,
            }"
          >
            <button
              class="avatar"
              :aria-label="`查看 ${message.senderName} 的资料`"
              @click="profile(message.senderId)"
            >
              {{ message.senderName.slice(0, 1) }}
            </button>
            <div class="message-body">
              <div class="message-meta">
                <button class="sender" @click="profile(message.senderId)">{{ message.senderName }}</button>
                <span v-if="message.senderPosition">{{ message.senderPosition }}</span>
                <time :datetime="message.sentAt">{{ time }}</time>
                <span v-if="mentioned" class="mention-label">@我</span>
                <span v-if="embedded && anchorId === message.id" class="anchor-label">定位消息</span>
              </div>
              <button
                v-if="message.replyTo?.messageId"
                class="reply-preview"
                :title="preview(message)"
                @click="locate(message.replyTo.messageId)"
              >
                ↪ {{ preview(message) }}
              </button>
              <p class="message-content">{{ message.content }}</p>
              <div class="message-actions">
                <code>{{ message.code }}</code>
                <button v-if="!readMode" class="quote" @click="quote(message)">
                  {{ embedded ? '引用这句' : '引用' }}
                </button>
              </div>
            </div>
          </article>
        </template>
      </template>
    </div>
  </section>
</template>

<style scoped>
.message-history {
  min-height: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  background: var(--color-bg-card);
}
.history-toolbar {
  min-height: 38px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-8);
  padding: var(--space-6) var(--space-16);
  border-bottom: 1px solid var(--color-border-subtle);
  color: var(--color-text-tertiary);
}
.history-toolbar small {
  font-size: var(--font-size-12);
  white-space: nowrap;
}
.load-older,
.quote {
  color: var(--color-text-link);
  min-height: 30px;
  font-size: var(--font-size-12-5);
}
.load-older:disabled {
  color: var(--color-text-disabled);
  cursor: default;
}
.message-list {
  min-height: 0;
  flex: 1;
  overflow: auto;
  padding: var(--space-14) var(--space-20);
  background: var(--color-bg-canvas);
  overscroll-behavior: contain;
}
.message-history:not(.embedded) .message-list {
  align-content: safe end;
  padding-bottom: var(--space-10);
}
.message-history:not(.embedded) .message-row:last-child {
  margin-bottom: 0;
}
.day-divider {
  text-align: center;
  margin-bottom: var(--space-12);
}
.day-divider time {
  display: inline-block;
  background: var(--color-message-date-sep-bg);
  color: var(--color-text-secondary);
  font-size: var(--font-size-11);
  padding: var(--space-2) var(--space-10);
  border-radius: var(--radius-pill);
}
.message-row {
  display: flex;
  align-items: flex-start;
  gap: var(--space-8);
  max-width: min(78%, 620px);
  margin-bottom: var(--space-12);
  transition: background-color var(--motion-duration-slow);
}
.message-row.mine {
  margin-left: auto;
  flex-direction: row-reverse;
}
.message-row.anchor,
.message-row.highlighted {
  background: var(--color-message-anchor-bg);
  border-radius: var(--radius-md);
  box-shadow: inset 3px 0 0 var(--color-brand-primary);
}
.embedded .message-row {
  padding: var(--space-10);
}
.mention-label,
.anchor-label {
  color: var(--color-text-on-primary-soft);
  background: var(--color-brand-primary-soft);
  border-radius: var(--radius-sm);
  padding: var(--space-2) var(--space-6);
}
.message-row.highlighted {
  animation: message-highlight 1.2s ease-out;
}
.avatar {
  width: var(--size-avatar-sm);
  height: var(--size-avatar-sm);
  display: grid;
  place-items: center;
  flex: none;
  color: var(--color-text-inverse);
  background: var(--color-avatar-teal);
  border-radius: 50%;
  font-size: var(--font-size-12);
}
.mine .avatar {
  background: var(--color-avatar-blue);
}
.message-body {
  min-width: 0;
}
.message-meta {
  display: flex;
  flex-wrap: wrap;
  overflow-wrap: anywhere;
  align-items: baseline;
  gap: var(--space-6);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11);
  margin-bottom: var(--space-4);
}
.sender {
  color: var(--color-text-primary);
  font-size: var(--font-size-12);
  font-weight: 600;
}
.message-meta time {
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.reply-preview {
  display: block;
  max-width: 100%;
  padding: 0 0 0 var(--space-6);
  margin-bottom: var(--space-4);
  border-left: 2px solid rgba(120, 140, 170, 0.6);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  justify-content: flex-start;
}
.message-content {
  margin: 0;
  padding: var(--space-8) var(--space-10);
  color: var(--color-text-primary);
  background: var(--color-message-other-bg);
  border-radius: var(--radius-semantic-bubble);
  font-size: var(--font-size-13-5);
  line-height: 1.62;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.mine .message-content {
  color: var(--color-brand-on-primary);
  background: linear-gradient(140deg, #2b70e8, var(--color-brand-primary));
  border-radius: 12px 4px 12px 12px;
}
.message-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-8);
  min-height: 24px;
  opacity: 0;
}
.embedded .message-actions,
.message-row:hover .message-actions,
.message-row:focus-within .message-actions {
  opacity: 1;
}
.message-actions code {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5);
}
.empty-state,
.error-state,
.skeletons {
  min-height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: var(--space-10);
  color: var(--color-text-tertiary);
  text-align: center;
}
.empty-icon {
  width: var(--size-empty-icon);
  height: var(--size-empty-icon);
  display: grid;
  place-items: center;
  color: var(--color-brand-primary);
  background: var(--color-brand-primary-soft);
  border-radius: 50%;
  font-size: var(--font-size-24);
}
.empty-state p {
  font-size: var(--font-size-13);
}
.error-state {
  color: var(--color-status-danger-base);
}
.skeletons {
  align-items: stretch;
  justify-content: flex-start;
  padding-top: var(--space-12);
}
.skeleton {
  width: 52%;
  height: 56px;
  border-radius: var(--radius-md);
  background: var(--color-bg-skeleton);
}
.skeleton.mine {
  width: 42%;
  margin-left: auto;
}
@keyframes message-highlight {
  from {
    background: var(--color-message-anchor-bg);
  }
  to {
    background: transparent;
  }
}
@media (max-width: 767px) {
  .message-list {
    padding-inline: var(--space-12);
  }
  .message-row {
    max-width: 88%;
  }
}
</style>
