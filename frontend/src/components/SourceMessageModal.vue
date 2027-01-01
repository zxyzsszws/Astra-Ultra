<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import dayjs from 'dayjs'
import type { components } from '../api/generated'
import { ApiError } from '../api/client'
import { getMessageContext, listMessages, type Message } from '../api/history'
import { useAuth } from '../stores/auth'
import { conversationName } from '../utils/conversationName'

type Context = components['schemas']['MessageContext']

const props = withDefaults(
  defineProps<{
    messageId: number
    conversationId?: number
    contextOnly?: boolean
  }>(),
  { contextOnly: false },
)

const emit = defineEmits<{
  close: []
  openConversation: [conversationId: number, messageId: number]
}>()

const auth = useAuth()
const dialog = ref<HTMLDialogElement>()
const closeButton = ref<HTMLButtonElement>()
const scrollBox = ref<HTMLElement>()
const messages = ref<Message[]>([])
const conversation = ref<Context['conversation']>()
const busy = ref(false)
const loadingOlder = ref(false)
const failure = ref('')
const olderFailure = ref('')
const hasOlder = ref(false)
const olderCursor = ref<number>()
const highlightedId = ref<number>()
const actualConversationId = computed(() => conversation.value?.id ?? props.conversationId)

let requestController: AbortController | undefined
let olderController: AbortController | undefined
let locateController: AbortController | undefined
let generation = 0
let previousFocus: Element | null = null

function isValidId(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0
}

function sortMessages(rows: Message[]): Message[] {
  const byId = new Map<number, Message>()
  const expectedConversation = actualConversationId.value
  for (const row of rows) {
    if (isValidId(row.id) && (!expectedConversation || row.conversationId === expectedConversation)) {
      byId.set(row.id, row)
    }
  }
  return [...byId.values()].sort((left, right) => left.id - right.id)
}

function merge(rows: Message[]) {
  messages.value = sortMessages([...messages.value, ...rows])
}

function messageById(id: number): HTMLElement | undefined {
  return [...(scrollBox.value?.querySelectorAll<HTMLElement>('[data-message-id]') ?? [])].find(
    (element) => element.dataset.messageId === String(id),
  )
}

async function scrollToMessage(id: number) {
  await nextTick()
  messageById(id)?.scrollIntoView?.({ block: 'center', behavior: 'smooth' })
}

function highlight(id: number) {
  highlightedId.value = id
  void scrollToMessage(id)
}

function timeLabel(value: string): string {
  return dayjs(value).format('YYYY-MM-DD HH:mm')
}

function replyLabel(message: Message): string {
  const reply = message.replyTo
  if (!reply) return ''
  return `回复 ${reply.senderName ?? '原消息'}：${reply.contentPreview ?? ''}`
}

function unavailableMessage(error: unknown): string {
  const status =
    error instanceof ApiError
      ? error.status
      : error && typeof error === 'object' && 'status' in error
        ? Number((error as { status?: unknown }).status)
        : undefined
  if (status === 403 || status === 404) {
    return '你当前无权查看该消息，或消息已不存在。'
  }
  return '消息加载失败，请稍后重试。'
}

function cancelRequests() {
  generation++
  requestController?.abort()
  olderController?.abort()
  locateController?.abort()
  loadingOlder.value = false
  busy.value = false
}

function reset() {
  cancelRequests()
  messages.value = []
  conversation.value = undefined
  failure.value = ''
  olderFailure.value = ''
  hasOlder.value = false
  olderCursor.value = undefined
  highlightedId.value = undefined
}

async function load() {
  reset()
  requestController = new AbortController()
  const signal = requestController.signal
  const token = auth.token
  const currentGeneration = generation

  if (!token) {
    failure.value = '登录已过期，请重新登录。'
    return
  }
  if (!isValidId(props.messageId)) {
    failure.value = '你当前无权查看该消息，或消息已不存在。'
    return
  }

  busy.value = true
  try {
    const result = await getMessageContext(token, props.messageId, { before: 6, after: 6 }, signal)
    if (signal.aborted || currentGeneration !== generation || token !== auth.token) return
    if (
      (isValidId(props.conversationId) && result.anchor.conversationId !== props.conversationId) ||
      result.anchor.id !== props.messageId ||
      result.conversation.id !== result.anchor.conversationId
    ) {
      throw new Error('message context mismatch')
    }
    conversation.value = result.conversation
    merge([...result.before, result.anchor, ...result.after])
    olderCursor.value = messages.value[0]?.id
    // The context endpoint deliberately returns a bounded window and no
    // has-more flag. A non-empty prefix is therefore the safe affordance for
    // asking the cursor endpoint for earlier rows; that endpoint closes it.
    hasOlder.value = result.before.length > 0 && olderCursor.value !== undefined
    highlightedId.value = result.anchor.id
    await nextTick()
    await scrollToMessage(result.anchor.id)
  } catch (error) {
    if (signal.aborted || currentGeneration !== generation || token !== auth.token) return
    failure.value = unavailableMessage(error)
  } finally {
    if (!signal.aborted && currentGeneration === generation) busy.value = false
  }
}

async function locate(id: number) {
  if (!isValidId(id)) return
  locateController?.abort()
  olderFailure.value = ''
  if (messages.value.some((message) => message.id === id)) {
    highlight(id)
    return
  }

  const token = auth.token
  const conversationId = actualConversationId.value
  if (!token || !conversationId) return
  const controller = (locateController = new AbortController())
  const currentGeneration = generation
  try {
    const result = await getMessageContext(token, id, { before: 6, after: 6 }, controller.signal)
    if (controller.signal.aborted || currentGeneration !== generation || token !== auth.token) return
    if (
      result.anchor.id !== id ||
      result.anchor.conversationId !== conversationId ||
      result.conversation.id !== conversationId
    ) {
      throw new Error('message context mismatch')
    }
    merge([...result.before, result.anchor, ...result.after])
    highlight(id)
  } catch (error) {
    if (currentGeneration === generation && !controller.signal.aborted && token === auth.token) {
      olderFailure.value = unavailableMessage(error)
    }
  }
}

async function loadOlder() {
  const conversationId = actualConversationId.value
  const token = auth.token
  const cursor = olderCursor.value ?? messages.value[0]?.id
  if (!token || !isValidId(conversationId) || !isValidId(cursor) || loadingOlder.value || !hasOlder.value)
    return

  const element = scrollBox.value
  const previousHeight = element?.scrollHeight ?? 0
  const previousTop = element?.scrollTop ?? 0
  const controller = (olderController = new AbortController())
  const currentGeneration = generation
  loadingOlder.value = true
  olderFailure.value = ''
  try {
    const page = await listMessages(token, conversationId, { beforeId: cursor, limit: 12 }, controller.signal)
    if (currentGeneration !== generation || controller.signal.aborted || token !== auth.token) return
    if (page.items.some((item) => item.conversationId !== conversationId))
      throw new Error('Unexpected conversation')
    const next = page.items.reduce((first, row) => Math.min(first, row.id), cursor)
    if (page.hasMore && next >= cursor) throw new Error('Non-advancing cursor')
    merge(page.items)
    olderCursor.value = next
    hasOlder.value = page.hasMore
    await nextTick()
    if (element && previousHeight) element.scrollTop = previousTop + element.scrollHeight - previousHeight
  } catch (error) {
    if (currentGeneration === generation && !controller.signal.aborted && token === auth.token) {
      if (error instanceof ApiError && [403, 404].includes(error.status)) {
        reset()
        failure.value = unavailableMessage(error)
        return
      }
      olderFailure.value = unavailableMessage(error).replace(
        '消息加载失败，请稍后重试。',
        '更早消息加载失败，请重试。',
      )
    }
  } finally {
    if (currentGeneration === generation) loadingOlder.value = false
  }
}

function openConversation() {
  const conversationId = actualConversationId.value
  if (!isValidId(conversationId)) return
  emit('openConversation', conversationId, props.messageId)
  close()
}

function close() {
  cancelRequests()
  const element = dialog.value
  if (element?.open) {
    try {
      element.close()
    } catch {
      element.removeAttribute('open')
    }
  }
  if (previousFocus instanceof HTMLElement) previousFocus.focus()
  emit('close')
}

function onDialogClick(event: MouseEvent) {
  if (event.target === event.currentTarget) close()
}

onMounted(() => {
  previousFocus = document.activeElement
  const element = dialog.value
  if (element) {
    try {
      if (typeof element.showModal === 'function') element.showModal()
      else element.setAttribute('open', '')
    } catch {
      element.setAttribute('open', '')
    }
  }
  closeButton.value?.focus()
  void load()
})

watch([() => props.messageId, () => props.conversationId, () => auth.token], load)

onBeforeUnmount(() => {
  cancelRequests()
  dialog.value?.close?.()
})
</script>

<template>
  <dialog
    ref="dialog"
    class="source-message-modal"
    aria-labelledby="source-message-title"
    @cancel.prevent="close"
    @keydown.esc.prevent="close"
    @click="onDialogClick"
  >
    <section class="dialog-card" @click.stop>
      <header class="dialog-header">
        <div>
          <h2 id="source-message-title">消息原文</h2>
          <code v-if="messages.find((message) => message.id === props.messageId)">{{
            messages.find((message) => message.id === props.messageId)?.code
          }}</code>
        </div>
        <button
          ref="closeButton"
          class="icon-button"
          data-action="close"
          aria-label="关闭消息原文"
          @click="close"
        >
          ×
        </button>
      </header>

      <template v-if="conversation && !failure">
        <div class="meta-bar">
          <span class="conversation-name">
            <span class="type-tag">{{ conversation.type === 'GROUP' ? '群聊' : '单聊' }}</span>
            {{ conversationName(conversation) }}
          </span>
          <span v-if="messages.find((message) => message.id === props.messageId)" class="sender-meta">
            {{ messages.find((message) => message.id === props.messageId)?.senderName }}
            <span v-if="messages.find((message) => message.id === props.messageId)?.senderPosition">
              · {{ messages.find((message) => message.id === props.messageId)?.senderPosition }}
            </span>
            · {{ timeLabel(messages.find((message) => message.id === props.messageId)!.sentAt) }}
          </span>
          <span v-if="props.contextOnly" class="readonly-tag">只读背景</span>
        </div>

        <div class="history-toolbar">
          <button
            data-action="load-older"
            class="load-older"
            :disabled="!hasOlder || loadingOlder"
            @click="loadOlder"
          >
            {{ loadingOlder ? '加载中…' : hasOlder ? '加载更早' : '已显示全部消息' }}
          </button>
          <small>当前显示 {{ messages.length }} 条可见消息</small>
        </div>

        <div
          ref="scrollBox"
          class="message-list"
          role="log"
          aria-live="polite"
          :aria-busy="busy || loadingOlder"
        >
          <div v-if="olderFailure" class="inline-error" role="alert">{{ olderFailure }}</div>
          <article
            v-for="message in messages"
            :id="`source-message-${message.id}`"
            :key="message.id"
            :data-message-id="message.id"
            class="message-card"
            :class="{ anchor: highlightedId === message.id }"
          >
            <div class="message-meta">
              <span class="sender">{{ message.senderName }}</span>
              <span v-if="message.senderPosition">{{ message.senderPosition }}</span>
              <time :datetime="message.sentAt">{{ timeLabel(message.sentAt) }}</time>
              <span v-if="highlightedId === message.id" class="anchor-tag">定位消息</span>
            </div>
            <button
              v-if="message.replyTo?.messageId"
              class="reply-preview"
              :data-reply-id="message.replyTo.messageId"
              :title="replyLabel(message)"
              @click="locate(message.replyTo.messageId)"
            >
              ↪ {{ replyLabel(message) }}
            </button>
            <p v-if="message.content" class="message-content">{{ message.content }}</p>
            <footer class="message-footer">
              <code>{{ message.code }}</code>
            </footer>
          </article>
          <div v-if="!messages.length && !busy" class="empty-state" role="status">暂无可见消息</div>
        </div>

        <footer class="dialog-footer">
          <span class="privacy-note">仅显示你有权查看的消息</span>
          <div>
            <button class="secondary" data-action="close" @click="close">关闭</button>
            <button
              class="primary"
              data-action="open-conversation"
              :disabled="!actualConversationId"
              @click="openConversation"
            >
              打开会话
            </button>
          </div>
        </footer>
      </template>

      <div v-else-if="busy" class="loading-state" role="status" aria-label="正在加载消息">
        <span v-for="i in 3" :key="i" class="skeleton-card" />
      </div>
      <div v-else class="failure-state" role="alert">
        <h3>无法查看该消息</h3>
        <p>{{ failure || '你当前无权查看该消息，或消息已不存在。' }}</p>
        <div class="failure-actions">
          <button class="secondary" data-action="close" @click="close">关闭</button>
          <button class="primary" data-action="retry" @click="load">重试</button>
        </div>
      </div>
    </section>
  </dialog>
</template>

<style scoped>
.source-message-modal {
  width: min(var(--size-modal-source, 720px), calc(100% - 32px));
  max-height: min(82dvh, 760px);
  padding: 0;
  border: 0;
  border-radius: var(--radius-semantic-modal, 14px);
  background: transparent;
  box-shadow: var(--shadow-modal);
  color: var(--color-text-primary);
  overflow: hidden;
}
.source-message-modal::backdrop {
  background: var(--color-overlay-mask, rgba(15, 23, 42, 0.42));
}
.dialog-card {
  display: flex;
  flex-direction: column;
  max-height: min(82dvh, 760px);
  min-height: 240px;
  overflow: hidden;
  background: var(--color-bg-card);
}
.dialog-header,
.meta-bar,
.dialog-footer,
.history-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-10);
}
.dialog-header {
  justify-content: space-between;
  padding: var(--space-14) var(--space-16);
  border-bottom: 1px solid var(--color-border-default);
  background: var(--color-bg-card);
}
.dialog-header h2 {
  display: inline;
  margin-right: var(--space-8);
  font-size: var(--font-size-15-5, 15.5px);
  font-weight: 600;
}
code {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5, 11.5px);
}
.icon-button {
  width: 34px;
  height: 34px;
  flex: none;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-24);
  border-radius: var(--radius-sm);
}
.icon-button:hover {
  background: var(--color-bg-hover);
}
.meta-bar {
  flex-wrap: wrap;
  padding: var(--space-10) var(--space-16);
  color: var(--color-text-secondary);
  border-bottom: 1px solid var(--color-border-subtle);
  font-size: var(--font-size-12);
}
.conversation-name {
  font-weight: 600;
}
.type-tag,
.readonly-tag,
.anchor-tag {
  display: inline-flex;
  align-items: center;
  min-height: 20px;
  padding: 0 var(--space-6);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-11-5, 11.5px);
  font-weight: 600;
}
.type-tag {
  margin-right: var(--space-4);
  color: var(--color-text-on-primary-soft);
  background: var(--color-brand-primary-soft);
}
.readonly-tag {
  color: var(--color-text-tertiary);
  background: var(--color-bg-subtle);
}
.sender-meta {
  color: var(--color-text-tertiary);
  font-weight: 400;
}
.history-toolbar {
  justify-content: space-between;
  min-height: 38px;
  padding: var(--space-6) var(--space-16);
  color: var(--color-text-tertiary);
  border-bottom: 1px solid var(--color-border-subtle);
  font-size: var(--font-size-12);
}
.history-toolbar small {
  white-space: nowrap;
}
.load-older {
  min-height: 30px;
  padding: 0;
  color: var(--color-text-link);
  font-size: var(--font-size-12-5, 12.5px);
}
.load-older:disabled {
  color: var(--color-text-disabled);
  cursor: default;
}
.message-list {
  min-height: 0;
  flex: 1;
  overflow: auto;
  padding: var(--space-12) var(--space-16);
  background: var(--color-bg-side);
}
.message-card {
  padding: var(--space-8) var(--space-10);
  margin-bottom: var(--space-8);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-md);
  background: var(--color-bg-card);
}
.message-card.anchor {
  border-color: #709bee;
  background: var(--color-message-anchor-bg, #f0f5ff);
  box-shadow: inset 3px 0 0 var(--color-brand-primary);
}
.message-meta {
  display: flex;
  align-items: baseline;
  gap: var(--space-6);
  min-height: 20px;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5, 11.5px);
}
.sender {
  color: var(--color-text-primary);
  font-size: var(--font-size-12-5, 12.5px);
  font-weight: 600;
}
.message-meta time {
  margin-left: auto;
  white-space: nowrap;
  font-size: var(--font-size-12);
  font-variant-numeric: tabular-nums;
}
.anchor-tag {
  color: var(--color-brand-primary);
  background: var(--color-brand-primary-soft);
}
.reply-preview {
  display: block;
  max-width: 100%;
  padding: 0 0 0 var(--space-6);
  margin: var(--space-4) 0;
  color: var(--color-text-tertiary);
  border-left: 2px solid rgba(120, 140, 170, 0.6);
  font-size: var(--font-size-11-5, 11.5px);
  overflow: hidden;
  text-align: left;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.message-content {
  margin: 0;
  color: var(--color-text-primary);
  font-size: var(--font-size-13-5, 13.5px);
  line-height: 1.6;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.message-footer {
  display: flex;
  justify-content: flex-end;
  min-height: 20px;
  margin-top: var(--space-4);
}
.dialog-footer {
  justify-content: space-between;
  min-height: 54px;
  padding: var(--space-10) var(--space-16);
  border-top: 1px solid var(--color-border-default);
  background: var(--color-bg-card);
}
.dialog-footer > div,
.failure-actions {
  display: flex;
  gap: var(--space-8);
}
.privacy-note {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.loading-state,
.failure-state,
.empty-state {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: var(--space-10);
  min-height: 260px;
  padding: var(--space-20);
  color: var(--color-text-tertiary);
  text-align: center;
}
.failure-state h3 {
  color: var(--color-text-primary);
  font-size: var(--font-size-16);
}
.failure-state p {
  max-width: 320px;
  line-height: 1.6;
}
.skeleton-card {
  width: 82%;
  height: 62px;
  border-radius: var(--radius-md);
  background: var(--color-bg-skeleton);
}
.inline-error {
  padding: var(--space-8) var(--space-10);
  margin-bottom: var(--space-8);
  color: var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-12);
}
@media (max-width: 767px) {
  .source-message-modal {
    width: 100%;
    max-width: 100%;
    max-height: 100dvh;
    border-radius: 0;
  }
  .dialog-card {
    max-height: 100dvh;
  }
  .dialog-footer {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
