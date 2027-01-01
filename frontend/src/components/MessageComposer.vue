<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import { resumeDraft, startDelivery, type DeliveryAttempt } from '../composables/draftDelivery'
import type { components } from '../api/generated'
import { ApiError } from '../api/client'
import { createIdempotencyKey, sendMessage } from '../api/send'
import { createReplyIdempotencyKey, replyInWorkbench } from '../api/reply'
import { useAuth } from '../stores/auth'
import { dropState, readState, writeState } from '../stores/sessionState'

type Schemas = components['schemas']
type ConversationDetail = Schemas['ConversationDetail']
type Message = Schemas['Message']
type SendMessageRequest = Schemas['SendMessageRequest']

const props = withDefaults(
  defineProps<{
    conversation: ConversationDetail
    targetName?: string
    quote?: Message | null
    readonly?: boolean
    embedded?: boolean
    questionId?: number
  }>(),
  { quote: null, readonly: false },
)

const emit = defineEmits<{
  sent: [message: Message]
  answered: [question: Schemas['QuestionRef'] | undefined]
  forbidden: []
  clearQuote: []
}>()

type DraftState = {
  attempt?: DeliveryAttempt
  content: string
  mentionedUserIds: number[]
}

const auth = useAuth()
const textarea = ref<HTMLTextAreaElement>()
const content = ref('')
const mentionedUserIds = ref<number[]>([])
const showMentionMenu = ref(false)
const mentionQuery = ref('')
const mentionStart = ref<number | null>(null)
const activeMentionIndex = ref(0)
const menuId = useId()
const menu = ref<HTMLElement>()
const errorMessage = ref('')
const validationMessage = ref('')
const sending = ref(false)
const drafts = inject<Map<string, DraftState>>('messageDrafts', new Map<string, DraftState>())
const revokeChatRoom = inject<((id: number) => void) | undefined>('revokeChatRoom', undefined)
let disposed = false
onBeforeUnmount(() => {
  disposed = true
})

const draftKey = computed(() =>
  [
    `chat:${props.conversation.id}`,
    props.embedded ? 'popup' : 'room',
    props.questionId ?? 'ordinary',
  ].join(':'),
)
const writable = computed(() => !props.readonly && props.conversation.canSend === true)
const canMention = computed(() => !props.questionId && props.conversation.type === 'GROUP')
const candidates = computed(() => {
  const query = mentionQuery.value.trim().toLocaleLowerCase()
  return props.conversation.members.filter((member) => {
    if (member.status !== 'ACTIVE' || member.id === auth.user?.id) return false
    if (!query) return true
    return `${member.name} ${member.position}`.toLocaleLowerCase().includes(query)
  })
})

const activeOption = computed(() => {
  const member = showMentionMenu.value && candidates.value[activeMentionIndex.value]
  return member ? menuId + '-' + member.id : undefined
})
watch(
  activeOption,
  () => {
    menu.value?.querySelector('[aria-selected="true"]')?.scrollIntoView?.({ block: 'nearest' })
  },
  { flush: 'post' },
)

function snapshot(): DraftState {
  return {
    content: content.value,
    mentionedUserIds: [...mentionedUserIds.value],
  }
}

function getDraft(scope: string): DraftState | undefined {
  // Keep the in-memory attempt authoritative while an older editor request is
  // still in flight. Session storage is the recovery source after a reload,
  // but must not erase the identity used by delivery.current().
  return drafts.get(scope) ?? readState<DraftState | null>(scope, null) ?? undefined
}

function setDraft(scope: string, value: DraftState) {
  drafts.set(scope, value)
  writeState(scope, value)
}

function removeDraft(scope: string) {
  drafts.delete(scope)
  dropState(scope)
}

function persistDraft() {
  const scope = draftKey.value
  if (!content.value) return void removeDraft(scope)
  const previous = getDraft(scope)
  const attempt = previous?.content === content.value ? previous.attempt : undefined
  setDraft(scope, { ...snapshot(), attempt })
}

function restoreDraft() {
  const scope = draftKey.value
  const draft = getDraft(scope)
  if (draft) {
    const resumed = new Map([[scope, draft]])
    resumeDraft(resumed, scope)
    setDraft(scope, resumed.get(scope) ?? draft)
  }
  content.value = draft?.content ?? ''
  mentionedUserIds.value = draft ? [...draft.mentionedUserIds] : []
  errorMessage.value = ''
  validationMessage.value = ''
  showMentionMenu.value = false
  mentionStart.value = null
  activeMentionIndex.value = 0
}

watch(draftKey, restoreDraft, { immediate: true })
watch([content, mentionedUserIds], persistDraft, { deep: true })

function updateMentionMenu() {
  if (!canMention.value) return
  const cursor = textarea.value?.selectionStart ?? content.value.length
  const beforeCursor = content.value.slice(0, cursor)
  const match = beforeCursor.match(/(^|\s)@([^\s@]*)$/u)
  if (!match) {
    showMentionMenu.value = false
    mentionStart.value = null
    return
  }

  mentionStart.value = cursor - match[2].length - 1
  mentionQuery.value = match[2]
  activeMentionIndex.value = 0
  showMentionMenu.value = true
}

async function mentionMember() {
  const field = textarea.value
  if (!field || !canMention.value || sending.value) return
  const start = field.selectionStart
  const prefix = content.value.slice(0, start)
  const marker = prefix && !/\s$/.test(prefix) ? ' @' : '@'
  content.value = prefix + marker + content.value.slice(field.selectionEnd)
  mentionedUserIds.value = currentMentionIds(content.value)
  await nextTick()
  field.focus()
  field.setSelectionRange(start + marker.length, start + marker.length)
  updateMentionMenu()
}

function onInput(event: Event) {
  content.value = (event.target as HTMLTextAreaElement).value
  mentionedUserIds.value = currentMentionIds(content.value)
  errorMessage.value = ''
  validationMessage.value = ''
  updateMentionMenu()
}

function chooseMention(member: Schemas['UserSummary']) {
  const cursor = textarea.value?.selectionStart ?? content.value.length
  const start = mentionStart.value ?? cursor
  const before = content.value.slice(0, start)
  const after = content.value.slice(cursor)
  const inserted = `@${member.name} `
  content.value = before + inserted + after
  if (!mentionedUserIds.value.includes(member.id)) mentionedUserIds.value.push(member.id)
  showMentionMenu.value = false
  mentionStart.value = null
  mentionQuery.value = ''
  persistDraft()
  nextTick(() => {
    const position = before.length + inserted.length
    textarea.value?.focus()
    textarea.value?.setSelectionRange(position, position)
  })
}

function onKeydown(event: KeyboardEvent) {
  if (event.isComposing) return
  if (showMentionMenu.value && candidates.value.length) {
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      activeMentionIndex.value = (activeMentionIndex.value + 1) % candidates.value.length
      return
    }
    if (event.key === 'ArrowUp') {
      event.preventDefault()
      activeMentionIndex.value =
        (activeMentionIndex.value - 1 + candidates.value.length) % candidates.value.length
      return
    }
    if (event.key === 'Enter' || event.key === 'Tab') {
      event.preventDefault()
      chooseMention(candidates.value[activeMentionIndex.value] ?? candidates.value[0])
      return
    }
  }

  if (event.key === 'Escape') {
    if (showMentionMenu.value) {
      event.preventDefault()
      showMentionMenu.value = false
      return
    }
    if (!content.value.trim() && props.quote) {
      event.preventDefault()
      emit('clearQuote')
      return
    }
  }

  if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
    event.preventDefault()
    void submit()
  }
}

function removeQuote() {
  emit('clearQuote')
  nextTick(() => textarea.value?.focus())
}

function readableFailure(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 400) return '发送失败，请检查内容、引用消息和所选成员。'
    if (error.status === 404) return '发送失败，请检查关联问题和会话是否仍可访问。'
    if (error.status === 403) return '发送失败，当前账号不能在该会话发送消息。'
    if (error.status === 409) return '发送失败，消息参数已变化，请检查后重试。'
    if (error.status === 401) return '发送失败，登录状态已过期。'
  }
  return '发送失败，内容已保留，请重试。'
}

function currentMentionIds(value: string): number[] {
  return mentionedUserIds.value.filter((id) => {
    const member = props.conversation.members.find((item) => item.id === id)
    return member?.status === 'ACTIVE' && member.id !== auth.user?.id && value.includes(`@${member.name}`)
  })
}

function messageFingerprint(payload: SendMessageRequest): string {
  return JSON.stringify({
    content: payload.content,
    replyToMessageId: payload.replyToMessageId ?? null,
    mentionedUserIds: payload.mentionedUserIds ?? [],
  })
}

async function submit() {
  validationMessage.value = ''
  if (sending.value || !writable.value) return
  if (props.quote && props.quote.conversationId !== props.conversation.id) {
    validationMessage.value = '引用消息不属于当前会话，请取消引用后重试。'
    return
  }

  const trimmed = content.value.trim()
  if (!trimmed) {
    validationMessage.value = '请输入消息内容。'
    nextTick(() => textarea.value?.focus())
    return
  }
  if (Array.from(trimmed).length > 2000) {
    validationMessage.value = '消息不能超过 2000 字。'
    nextTick(() => textarea.value?.focus())
    return
  }

  const questionId = props.questionId
  const mentionIds = canMention.value ? currentMentionIds(trimmed) : []
  const payload: SendMessageRequest = {
    content: trimmed,
    ...(props.quote ? { replyToMessageId: props.quote.id } : {}),
    ...(mentionIds.length ? { mentionedUserIds: mentionIds } : {}),
  }
  const scope = draftKey.value
  const token = auth.token
  const conversationId = props.conversation.id
  const delivery = startDelivery(
    drafts,
    scope,
    snapshot(),
    messageFingerprint(payload),
    questionId ? createReplyIdempotencyKey : createIdempotencyKey,
  )
  // Persist the retry identity without replacing the in-memory attempt object;
  // startDelivery.current() intentionally uses reference identity.
  writeState(scope, { ...snapshot(), attempt: { key: delivery.key, fingerprint: messageFingerprint(payload) } })
  const active = () => !disposed && token === auth.token && scope === draftKey.value

  sending.value = true
  showMentionMenu.value = false
  errorMessage.value = ''
  try {
    // A bound reply must be atomic with updating the question. The chat
    // endpoint accepts ordinary messages only.
    const result: Schemas['WorkbenchReplyResult'] = questionId
      ? await replyInWorkbench(
          token,
          {
            targetConversationId: props.conversation.id,
            questionId,
            content: payload.content,
            replyToMessageId: payload.replyToMessageId,
          },
          delivery.key,
        )
      : await sendMessage(token, props.conversation.id, payload, delivery.key)
    if (!delivery.current()) return
    removeDraft(scope)
    if (!active()) return
    emit('sent', result.message)
    if (questionId) emit('answered', result.question)
    content.value = ''
    mentionedUserIds.value = []
    if (props.quote?.id === payload.replyToMessageId) emit('clearQuote')
  } catch (error) {
    if (auth.token !== token || !delivery.current()) return
    // Core hides a non-member's conversation behind NOT_FOUND. A workbench
    // reply may instead refer to a missing question, so it is not conclusive.
    if (!questionId && error instanceof ApiError && [403, 404].includes(error.status)) {
      if (active()) emit('forbidden')
      else revokeChatRoom?.(conversationId)
      return
    }
    if (active()) errorMessage.value = readableFailure(error)
  } finally {
    sending.value = false
  }
}
defineExpose({ focus: () => textarea.value?.focus(), sending })
</script>

<template>
  <section class="message-composer" :class="{ embedded }" :aria-busy="sending">
    <div v-if="quote && writable" class="quote-bar">
      <span>回复 {{ quote.senderName }}：{{ quote.content.slice(0, 40) }}</span>
      <button type="button" aria-label="取消引用" title="取消引用" :disabled="sending" @click="removeQuote">
        ×
      </button>
    </div>

    <div v-if="errorMessage && writable" class="composer-error" role="alert">
      <span>{{ errorMessage }}</span>
      <button type="button" @click="submit" :disabled="sending">重试</button>
    </div>
    <p v-if="validationMessage" class="composer-validation" role="alert">{{ validationMessage }}</p>

    <div v-if="!writable" class="readonly-bar" role="status">🔒 当前为只读状态，不能在该会话发送消息。</div>
    <div v-else class="composer-row">
      <div class="textarea-wrap">
        <textarea
          ref="textarea"
          aria-label="消息内容"
          :aria-controls="showMentionMenu ? menuId : undefined"
          :aria-activedescendant="activeOption"
          :aria-autocomplete="canMention ? 'list' : undefined"
          :value="content"
          :rows="embedded ? 3 : 2"
          maxlength="2000"
          :placeholder="embedded ? '输入回复内容，Ctrl + Enter 发送' : '发送消息到' + (targetName || '当前会话')"
          :disabled="sending"
          @input="onInput"
          @keydown="onKeydown"
        />
        <div
          v-if="showMentionMenu"
          ref="menu"
          :id="menuId"
          class="mention-menu"
          role="listbox"
          aria-label="会话成员"
        >
          <button
            v-for="(member, index) in candidates"
            :key="member.id"
            :id="menuId + '-' + member.id"
            tabindex="-1"
            type="button"
            role="option"
            :title="member.name + ' · ' + member.position"
            :aria-selected="index === activeMentionIndex"
            @mousedown.prevent
            @click="chooseMention(member)"
          >
            <span class="member-avatar" aria-hidden="true">{{ member.name.slice(0, 1) }}</span>
            <span class="member-name">{{ member.name }}</span>
            <small>{{ member.position }}</small>
          </button>
          <p v-if="!candidates.length">没有匹配的成员</p>
        </div>
      </div>
      <button v-if="canMention && !embedded" type="button" class="mention-trigger"
        aria-label="提及会话成员" title="提及会话成员" :disabled="sending" @click="mentionMember">@</button>
      <button
        type="button"
        class="primary send-button"
        :disabled="sending || (embedded && !content.trim())"
        @click="submit"
      >
        {{ sending ? '发送中…' : '发送' }}
      </button>
    </div>
  </section>
</template>

<style scoped>
.message-composer {
  position: relative;
  flex: none;
  padding: var(--space-10) var(--space-18);
  border-top: 1px solid var(--color-border-default);
  background: var(--color-bg-canvas);
}
.message-composer:not(.embedded) {
  padding-top: var(--space-20);
}
.quote-bar,
.composer-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  min-height: 34px;
  margin-bottom: var(--space-8);
  padding: var(--space-6) var(--space-10);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-12-5);
}
.quote-bar {
  background: var(--color-bg-cite);
  color: var(--color-text-secondary);
}
.quote-bar span,
.composer-error span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.quote-bar button {
  flex: none;
  width: 24px;
  height: 24px;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-18);
}
.composer-error {
  border-color: var(--color-border-danger-soft);
  background: var(--color-status-danger-soft);
  color: var(--color-status-danger-base);
}
.composer-error button {
  flex: none;
  color: var(--color-status-danger-base);
  font-size: var(--font-size-12-5);
  text-decoration: underline;
}
.composer-validation {
  margin: 0 0 var(--space-6);
  color: var(--color-status-danger-base);
  font-size: var(--font-size-12-5);
}
.composer-row {
  display: flex;
  align-items: flex-end;
  gap: var(--space-10);
}
.textarea-wrap {
  position: relative;
  min-width: 0;
  flex: 1;
}
textarea {
  display: block;
  width: 100%;
  min-height: var(--size-textarea-min-height);
  max-height: 140px;
  resize: none;
  field-sizing: content;
  overflow-y: auto;
  padding: var(--space-8) var(--space-10);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-semantic-input);
  background: var(--color-bg-input-subtle);
  color: var(--color-text-primary);
  font: inherit;
  line-height: var(--font-line-height-normal);
}
.message-composer:not(.embedded) textarea {
  min-height: max(var(--size-textarea-min-height), calc(2lh + 2 * var(--space-8) + 2px));
}
.embedded textarea {
  min-height: calc(3lh + 2 * var(--space-8) + 2px);
}
textarea:focus {
  border-color: var(--color-border-focus);
  box-shadow: 0 0 0 var(--size-focus-ring) var(--color-focus-ring);
  outline: none;
}
textarea::placeholder {
  color: var(--color-text-placeholder);
}
.send-button {
  flex: none;
  min-height: var(--size-button-lg);
  padding-inline: var(--space-16);
  white-space: nowrap;
}
.mention-menu {
  position: absolute;
  z-index: var(--z-index-dropdown);
  left: 0;
  bottom: calc(100% + var(--space-8));
  width: 240px;
  max-height: 260px;
  overflow: auto;
  padding: var(--space-4);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-sm);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-pop);
}
.mention-menu button {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  width: 100%;
  gap: var(--space-8);
  padding: var(--space-8);
  border-radius: var(--radius-xs);
  text-align: left;
  font-size: var(--font-size-13);
}
.mention-menu button:hover,
.mention-menu button[aria-selected='true'] {
  background: var(--color-bg-selected-soft);
}
.member-name,
.mention-menu small {
  min-width: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.member-name {
  flex: 0 0 6em;
}
.mention-menu small {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.member-avatar {
  display: grid;
  width: var(--size-avatar-xs);
  height: var(--size-avatar-xs);
  flex: none;
  place-items: center;
  border-radius: var(--radius-semantic-avatar);
  background: var(--color-avatar-blue);
  color: var(--color-text-inverse);
  font-size: var(--font-size-11);
}
.mention-menu p {
  margin: var(--space-8);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  text-align: center;
}
.readonly-bar {
  display: grid;
  min-height: 56px;
  place-items: center;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-13);
}
@media (max-width: 520px) {
  .message-composer {
    padding-inline: var(--space-10);
  }
  .send-button {
    padding-inline: var(--space-10);
  }
}
</style>
