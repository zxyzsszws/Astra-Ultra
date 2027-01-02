<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { ApiError, api } from '../api/client'
import type { components } from '../api/generated'
import {
  createReplyIdempotencyKey,
  replyInWorkbench,
  type WorkbenchReplyRequest,
  type WorkbenchReplyResult,
} from '../api/reply'
import { useAuth } from '../stores/auth'
import { dropState, readState, writeState } from '../stores/sessionState'
import { conversationDetail } from '../api/conversation'
import { conversationName } from '../utils/conversationName'
import { resumeDraft, startDelivery, type DeliveryAttempt } from '../composables/draftDelivery'

type Schemas = components['schemas']
type WorkbenchDetail = Schemas['WorkbenchDetail']
type ConversationSummary = Schemas['ConversationSummary']
type EventEvidence = Schemas['EventEvidence']

const props = defineProps<{
  detail: WorkbenchDetail
  questionId?: number
  compact?: boolean
}>()

const emit = defineEmits<{
  sent: [result: WorkbenchReplyResult]
  view: [conversationId: number, messageId: number, questionId?: number]
  select: [questionId: number | undefined]
}>()

type DraftState = {
  attempt?: DeliveryAttempt
  content: string
  citedMessageIds: number[]
}

const questionLabels = {
  UNCLAIMED: '待认领',
  OPEN: '待回复',
  REPLIED: '已回复 · 待确认',
  CONFIRMED: '已确认收到',
  RESOLVED: '已解决',
  REOPENED: '重新处理中',
  PARTIAL: '部分恢复 · 待验证',
} satisfies Record<Schemas['QuestionStatus'], string>

const auth = useAuth()
const drafts = inject<Map<string, DraftState>>('replyDrafts', new Map<string, DraftState>())
const conversations = ref<ConversationSummary[]>([])
const conversationsLoading = ref(false)
const conversationsFailure = ref('')
const selectedQuestionId = ref<number | undefined>(validQuestionId(props.questionId, props.detail))
const targetConversationId = ref<number>()
const content = ref('')
const citedMessageIds = ref<number[]>([])
const citationOpen = ref(false)
const citationNotice = ref('')
const questionNotice = ref('')
const validationMessage = ref('')
const errorMessage = ref('')
const successMessage = ref('')
const sentTarget = ref<{ conversationId: number; messageId: number; questionId?: number }>()
const sending = ref(false)
const textarea = ref<HTMLTextAreaElement>()
const activeDraftKey = ref('')
let carryContentOnTargetChange: string | undefined
let disposed = false
let conversationController: AbortController | undefined
let successTimer: number | undefined

function validQuestionId(value: unknown, detail: WorkbenchDetail): number | undefined {
  if (typeof value !== 'number' || !Number.isSafeInteger(value)) return undefined
  return detail.questions.some((question) => question.id === value) ? value : undefined
}

function questionFor(id: number | undefined): Schemas['Question'] | undefined {
  return id === undefined ? undefined : props.detail.questions.find((question) => question.id === id)
}

function sourceConversationId(question: Schemas['Question'] | undefined): number | undefined {
  if (!question) return undefined
  const rawSourceIds = question.sourceMessageIds as unknown
  if (!Array.isArray(rawSourceIds) || rawSourceIds.length === 0) return undefined

  const sourceIds = new Set<number>()
  for (const sourceId of rawSourceIds) {
    if (!Number.isSafeInteger(sourceId) || sourceId <= 0) return undefined
    sourceIds.add(sourceId)
  }

  // Resolve only the question's explicit source-message references. Evidence is
  // intentionally not a fallback: an event can contain evidence from another
  // conversation, and that must never become an implicit reply destination.
  const sourceConversations = new Map<number, number | undefined>()
  for (const source of props.detail.sources ?? []) {
    if (!sourceIds.has(source.id)) continue
    const conversationId =
      Number.isSafeInteger(source.conversationId) && source.conversationId > 0 ? source.conversationId : undefined
    if (sourceConversations.has(source.id) && sourceConversations.get(source.id) !== conversationId) return undefined
    sourceConversations.set(source.id, conversationId)
  }
  if (sourceConversations.size !== sourceIds.size) return undefined

  const conversations = new Set(sourceConversations.values())
  if (conversations.size !== 1 || conversations.has(undefined)) return undefined
  return conversations.values().next().value as number
}

function conversationById(id: number | undefined): ConversationSummary | undefined {
  return id === undefined
    ? undefined
    : conversations.value.find((conversation) => conversation.id === id && conversation.canSend === true)
}

function conversationLabel(conversation: ConversationSummary): string {
  if (!conversation.name.trim()) {
    return conversation.id === targetConversationId.value && peerLabel.value
      ? peerLabel.value + '（单聊 · ' + conversation.code + '）'
      : conversationName(conversation)
  }
  return conversation.type === 'GROUP'
    ? `${conversation.name}（群聊 · ${conversation.memberCount} 人）`
    : `${conversation.name}（单聊）`
}

function detailStatePrefix(detail: WorkbenchDetail): string {
  return detail.itemType === 'question' ? `question:${detail.itemId}:` : `event:${detail.eventId ?? detail.itemId}:`
}

function draftKey(
  question = selectedQuestionId.value,
  conversation = targetConversationId.value,
  detail = props.detail,
): string {
  return `${detailStatePrefix(detail)}reply:${conversation ?? 'none'}:${question ?? 'none'}`
}

function selectedTargetKey(): string {
  return `${detailStatePrefix(props.detail)}reply-target:${selectedQuestionId.value ?? 'none'}`
}

function snapshot(): DraftState {
  return { content: content.value, citedMessageIds: [...citedMessageIds.value] }
}

function getDraft(key: string): DraftState | undefined {
  return drafts.get(key) ?? readState<DraftState | null>(key, null) ?? undefined
}

function setDraft(key: string, value: DraftState) {
  drafts.set(key, value)
  writeState(key, value)
}

function removeDraft(key: string) {
  drafts.delete(key)
  dropState(key)
}

function persistDraft(key = activeDraftKey.value) {
  if (!key) return
  if (!content.value && !citedMessageIds.value.length) return void removeDraft(key)
  const previous = getDraft(key)
  const attempt =
    previous?.content === content.value && previous.citedMessageIds.join() === citedMessageIds.value.join()
      ? previous.attempt
      : undefined
  setDraft(key, { ...snapshot(), attempt })
}

function restoreDraft() {
  const key = draftKey()
  activeDraftKey.value = key
  const persisted = getDraft(key)
  let draft = persisted
  if (persisted) {
    const resumed = new Map([[key, persisted]])
    resumeDraft(resumed, key)
    draft = resumed.get(key) ?? persisted
    setDraft(key, draft)
  }
  content.value = draft?.content ?? ''
  citedMessageIds.value = draft ? [...draft.citedMessageIds] : []
  validationMessage.value = ''
  errorMessage.value = ''
  citationNotice.value = ''
}

function currentCandidates(): EventEvidence[] {
  const conversationId = targetConversationId.value
  if (conversationId === undefined) return []
  return props.detail.evidence.filter(
    (evidence) => evidence.conversationId === conversationId && evidence.useType === 'NORMAL',
  )
}

const citationCandidates = computed(currentCandidates)
watch(
  citationCandidates,
  (items) => {
    const allowed = new Set(items.map((item) => item.messageId))
    const retained = citedMessageIds.value.filter((id) => allowed.has(id))
    if (retained.length !== citedMessageIds.value.length && draftKey() === activeDraftKey.value) {
      citedMessageIds.value = retained
      citationNotice.value = '部分证据已不可用，已从回复中移除。'
    }
  },
  { deep: true },
)
const citedEvidence = computed(() => {
  const byMessageId = new Map(citationCandidates.value.map((evidence) => [evidence.messageId, evidence]))
  return citedMessageIds.value
    .map((messageId) => byMessageId.get(messageId))
    .filter((evidence): evidence is EventEvidence => evidence !== undefined)
})
const selectedQuestion = computed(() => questionFor(selectedQuestionId.value))
const targetConversation = computed(() => conversationById(targetConversationId.value))
const unnamedDirect = computed(() => {
  const room = targetConversation.value
  return room?.type === 'DIRECT' && !room.name.trim() ? room.id : undefined
})
const peerLabel = ref('')
const peerFailure = ref(false)
const peerRetry = ref(0)
const targetName = computed(
  () => peerLabel.value || (targetConversation.value && conversationName(targetConversation.value)),
)
const unresolvedPeer = computed(() => unnamedDirect.value !== undefined && !peerLabel.value)

// Only resolve the selected direct room. A list summary may have no name,
// and its lastMessage sender is not necessarily the recipient.
watch([unnamedDirect, () => auth.token, peerRetry], async ([id, token], _, cleanup) => {
  peerLabel.value = ''
  peerFailure.value = false
  if (id === undefined || !token) return
  const controller = new AbortController()
  cleanup(() => controller.abort())
  try {
    const room = await conversationDetail(token, id, controller.signal)
    if (controller.signal.aborted || token !== auth.token || id !== unnamedDirect.value) return
    const peers = room.members.filter((person) => person.id !== auth.user?.id)
    if (room.type !== 'DIRECT' || peers.length !== 1 || !peers[0].name.trim() || room.canSend !== true) {
      peerFailure.value = true
      return
    }
    peerLabel.value = peers[0].name.trim()
  } catch {
    if (!controller.signal.aborted && token === auth.token) peerFailure.value = true
  }
})
const controlsDisabled = computed(
  () => sending.value || conversationsLoading.value || conversations.value.length === 0,
)
const contentLength = computed(() => Array.from(content.value).length)
const tooLong = computed(() => contentLength.value > 2000)
const canSend = computed(() => {
  const conversationId = targetConversationId.value
  return (
    !sending.value &&
    !unresolvedPeer.value &&
    !conversationsLoading.value &&
    conversationId !== undefined &&
    conversationById(conversationId) !== undefined &&
    (selectedQuestionId.value === undefined || selectedQuestion.value !== undefined) &&
    content.value.trim().length > 0 &&
    !tooLong.value
  )
})
const noWritableConversation = computed(() => !conversationsLoading.value && conversations.value.length === 0)

function clearSuccess() {
  successMessage.value = ''
  sentTarget.value = undefined
  if (successTimer !== undefined) {
    window.clearTimeout(successTimer)
    successTimer = undefined
  }
}

function rememberDefaultConversation() {
  if (conversationById(targetConversationId.value)) return

  targetConversationId.value = undefined
  if (props.compact) {
    const storedTarget = readState<number | null | undefined>(selectedTargetKey(), undefined)
    if (storedTarget !== undefined) {
      if (storedTarget !== null && conversationById(storedTarget)) {
        targetConversationId.value = storedTarget
        questionNotice.value = ''
      } else {
        questionNotice.value = '请选择可发送的回复会话。'
      }
      return
    }
  }
  const question = selectedQuestion.value
  const sourceId = sourceConversationId(question)
  if (sourceId !== undefined && conversationById(sourceId)) {
    targetConversationId.value = sourceId
    questionNotice.value = ''
    return
  }

  questionNotice.value = question
    ? '未能确定可发送的唯一来源会话，请手动选择回复会话。'
    : '请手动选择回复会话。'
}

async function loadConversations(token: string) {
  conversationController?.abort()
  conversationController = undefined
  conversationsLoading.value = true
  conversationsFailure.value = ''
  const controller = new AbortController()
  conversationController = controller

  if (!token) {
    conversations.value = []
    conversationsLoading.value = false
    return
  }

  const pageSize = 100
  const collected: ConversationSummary[] = []
  const seenIds = new Set<number>()
  let pageNumber = 1
  let maxPages = 1

  try {
    while (pageNumber <= maxPages) {
      const page = await api.conversations(
        token,
        { filter: 'all', page: pageNumber, pageSize },
        controller.signal,
      )
      if (controller.signal.aborted || token !== auth.token) return

      if (pageNumber === 1) maxPages = Math.max(1, Math.ceil(page.total / pageSize))
      const before = collected.length
      for (const conversation of page.items) {
        if (!seenIds.has(conversation.id)) {
          seenIds.add(conversation.id)
          collected.push(conversation)
        }
      }

      // An empty page or a page containing no new IDs is an invalid/stale pagination
      // response. Stop rather than repeatedly asking a server that is not advancing.
      if (!page.items.length || collected.length === before || collected.length >= page.total) break
      pageNumber += 1
    }

    conversations.value = collected.filter((conversation) => conversation.canSend === true)
    rememberDefaultConversation()
  } catch {
    if (controller.signal.aborted || token !== auth.token) return
    conversations.value = collected.filter((conversation) => conversation.canSend === true)
    conversationsFailure.value = '会话列表加载失败，请重试。'
  } finally {
    if (!controller.signal.aborted && token === auth.token) conversationsLoading.value = false
  }
}

function readableFailure(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 401) return '未能发送：登录状态已过期。'
    if (error.status === 403) return '未能发送：你无权在该会话发送消息。'
    if (error.status === 404) return '未能发送：目标会话或问题不存在。'
    if (error.status === 409) return '未能发送：消息参数已变化，请检查后重试。'
    if (error.status === 400) return '未能发送：请检查回复内容和引用证据。'
  }
  return '未能发送：网络异常，请稍后重试。'
}

function setQuestion(next: number | undefined, notify: boolean) {
  const previousQuestionId = selectedQuestionId.value
  const question = questionFor(next)
  selectedQuestionId.value = question ? question.id : undefined
  if (notify) emit('select', selectedQuestionId.value)
  questionNotice.value = ''
  if (previousQuestionId !== selectedQuestionId.value) targetConversationId.value = undefined
  if (!question) {
    rememberDefaultConversation()
    return
  }

  const sourceId = sourceConversationId(question)
  if (sourceId !== undefined && conversationById(sourceId)) {
    targetConversationId.value = sourceId
  } else {
    targetConversationId.value = undefined
    questionNotice.value = '未能确定可发送的唯一来源会话，请手动选择回复会话。'
  }
}

function onQuestionChange(event: Event) {
  const raw = (event.target as HTMLSelectElement).value
  const next = raw && Number.isSafeInteger(Number(raw)) ? Number(raw) : undefined
  setQuestion(next, true)
}

function onConversationChange(event: Event) {
  const raw = (event.target as HTMLSelectElement).value
  const next = raw && Number.isSafeInteger(Number(raw)) ? Number(raw) : undefined
  if (next !== targetConversationId.value) {
    carryContentOnTargetChange =
      targetConversationId.value === undefined && next !== undefined && content.value.length > 0 ? content.value : undefined
  }
  targetConversationId.value = next
  if (props.compact) writeState(selectedTargetKey(), next ?? null)
  questionNotice.value = ''
}

function onCitationToggle(messageId: number, event: Event) {
  const checked = (event.target as HTMLInputElement).checked
  if (checked) {
    if (citedMessageIds.value.includes(messageId)) return
    if (citedMessageIds.value.length >= 5) {
      ;(event.target as HTMLInputElement).checked = false
      citationNotice.value = '最多引用 5 条证据。'
      return
    }
    citedMessageIds.value.push(messageId)
    citationNotice.value = ''
    return
  }
  citationNotice.value = ''
  citedMessageIds.value = citedMessageIds.value.filter((id) => id !== messageId)
}

function removeCitation(messageId: number) {
  citationNotice.value = ''
  citedMessageIds.value = citedMessageIds.value.filter((id) => id !== messageId)
}

function cancelDraft() {
  content.value = ''
  citedMessageIds.value = []
  if (activeDraftKey.value) removeDraft(activeDraftKey.value)
  clearSuccess()
  errorMessage.value = ''
  validationMessage.value = ''
  citationNotice.value = ''
  nextTick(() => textarea.value?.focus())
}

function payloadFingerprint(payload: WorkbenchReplyRequest): string {
  return JSON.stringify({
    targetConversationId: payload.targetConversationId,
    questionId: payload.questionId ?? null,
    content: payload.content,
    citedMessageIds: payload.citedMessageIds ?? [],
  })
}

async function submit() {
  validationMessage.value = ''
  clearSuccess()
  if (sending.value || conversationsLoading.value || unresolvedPeer.value) return

  const target = targetConversationId.value
  const trimmed = content.value.trim()
  if (target === undefined || !conversationById(target)) {
    if (!questionNotice.value) validationMessage.value = '请选择回复会话。'
    return
  }
  if (!trimmed) {
    validationMessage.value = '请输入回复内容。'
    nextTick(() => textarea.value?.focus())
    return
  }
  if (tooLong.value) {
    validationMessage.value = '内容过长，请精简到 2000 字以内。'
    nextTick(() => textarea.value?.focus())
    return
  }

  if (selectedQuestionId.value !== undefined && !selectedQuestion.value) {
    validationMessage.value = '关联问题已不可用，请重新选择。'
    return
  }
  const citations = citedEvidence.value.map((item) => item.messageId)
  const payload: WorkbenchReplyRequest = {
    targetConversationId: target,
    content: trimmed,
    ...(selectedQuestionId.value === undefined ? {} : { questionId: selectedQuestionId.value }),
    ...(citations.length ? { citedMessageIds: citations } : {}),
  }
  const scope = activeDraftKey.value
  const token = auth.token
  const delivery = startDelivery(
    drafts,
    scope,
    snapshot(),
    payloadFingerprint(payload),
    createReplyIdempotencyKey,
  )
  writeState(scope, {
    ...snapshot(),
    attempt: { key: delivery.key, fingerprint: payloadFingerprint(payload) },
  })
  const active = () => !disposed && token === auth.token && scope === activeDraftKey.value

  sending.value = true
  errorMessage.value = ''
  try {
    const result = await replyInWorkbench(token, payload, delivery.key)
    if (!delivery.current()) return
    removeDraft(scope)
    if (!active()) return
    emit('sent', result)
    sentTarget.value = {
      conversationId: result.message.conversationId,
      messageId: result.message.id,
      questionId: payload.questionId ?? undefined,
    }
    content.value = ''
    citedMessageIds.value = []
    const questionText = result.question
      ? ` · 问题 ${result.question.code} 当前为「${questionLabels[result.question.status]}」`
      : ''
    successMessage.value = `已发送到「${targetName.value ?? '目标会话'}」${questionText}`
    successTimer = window.setTimeout(clearSuccess, 6000)
  } catch (error) {
    if (active() && delivery.current()) errorMessage.value = readableFailure(error)
  } finally {
    sending.value = false
  }
}

function onKeydown(event: KeyboardEvent) {
  if ((event.ctrlKey || event.metaKey) && event.key === 'Enter' && !event.isComposing) {
    event.preventDefault()
    void submit()
  }
}

watch(
  [
    selectedQuestionId,
    targetConversationId,
    () => props.detail.itemId,
    () => props.detail.eventId,
    () => auth.user?.id,
  ],
  () => {
    const previousCitedMessageIds = [...citedMessageIds.value]
    const nextDraft = getDraft(draftKey())
    const carriedContent = carryContentOnTargetChange
    carryContentOnTargetChange = undefined
    clearSuccess()
    if (activeDraftKey.value) persistDraft(activeDraftKey.value)
    restoreDraft()
    if (carriedContent !== undefined && !nextDraft) {
      content.value = carriedContent
      citedMessageIds.value = []
    }
    const validIds = new Set(citationCandidates.value.map((evidence) => evidence.messageId))
    citedMessageIds.value = citedMessageIds.value.filter((id) => validIds.has(id))
    const removed = previousCitedMessageIds.filter((id) => !validIds.has(id)).length
    if (removed) citationNotice.value = `已移除 ${removed} 条不属于目标会话的引用证据。`
  },
  { immediate: true },
)

watch(
  [content, citedMessageIds],
  () => {
    if (successMessage.value && (content.value || citedMessageIds.value.length)) clearSuccess()
    errorMessage.value = ''
    persistDraft()
  },
  { deep: true },
)

watch(
  () => props.questionId,
  (value) => {
    const next = validQuestionId(value, props.detail)
    if (next !== selectedQuestionId.value) setQuestion(next, false)
  },
)

watch(
  () => props.detail.itemId,
  () => {
    if (activeDraftKey.value) persistDraft(activeDraftKey.value)
    selectedQuestionId.value = validQuestionId(props.questionId, props.detail)
    targetConversationId.value = undefined
    questionNotice.value = ''
    citationOpen.value = false
    rememberDefaultConversation()
  },
)

watch(
  () => auth.token,
  (token) => {
    void loadConversations(token)
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  disposed = true
  conversationController?.abort()
  if (successTimer !== undefined) window.clearTimeout(successTimer)
})
</script>

<template>
  <section class="workbench-reply" :class="{ compact: props.compact }" :aria-busy="sending">
    <header v-if="!props.compact" class="reply-heading">
      <h2>回复与协作</h2>
    </header>

    <div v-if="successMessage && sentTarget" class="reply-success" role="status">
      <span>{{ successMessage }}</span>
      <button
        type="button"
        @click="emit('view', sentTarget.conversationId, sentTarget.messageId, sentTarget.questionId)"
      >
        查看会话
      </button>
      <button type="button" aria-label="关闭发送提示" @click="clearSuccess">×</button>
    </div>
    <div v-if="errorMessage" class="reply-error" role="alert">
      <span>{{ errorMessage }}</span>
      <button type="button" aria-label="重试发送" :disabled="sending" @click="submit">重试</button>
    </div>
    <p v-if="validationMessage" class="reply-validation" role="alert">{{ validationMessage }}</p>

    <div class="reply-fields">
      <label v-if="!props.compact">
        <span>关联问题</span>
        <select
          aria-label="关联问题"
          :value="selectedQuestionId === undefined ? '' : String(selectedQuestionId)"
          :disabled="controlsDisabled"
          @change="onQuestionChange"
        >
          <option value="">不关联问题（普通消息）</option>
          <option v-for="question in detail.questions" :key="question.id" :value="String(question.id)">
            {{ question.code }} · {{ question.title }} · {{ questionLabels[question.status] }}
          </option>
        </select>
      </label>

      <label>
        <span>回复到</span>
        <select
          aria-label="回复到"
          :value="targetConversationId === undefined ? '' : String(targetConversationId)"
          :disabled="controlsDisabled"
          @change="onConversationChange"
        >
          <option value="">请选择回复会话</option>
          <option
            v-for="conversation in conversations"
            :key="conversation.id"
            :value="String(conversation.id)"
          >
            {{ conversationLabel(conversation) }}
          </option>
        </select>
      </label>
    </div>

    <p v-if="props.compact && selectedQuestion" class="compact-binding" role="status">
      已关联 {{ selectedQuestion.code }} · 发送后状态变为「已回复 · 待确认」
    </p>
    <p v-if="selectedQuestion && !props.compact" class="reply-info" role="status">
      将关联问题 {{ selectedQuestion.code }}；发送后问题状态变为「已回复 · 待确认」。
    </p>
    <p v-else-if="selectedQuestionId !== undefined && !selectedQuestion" class="reply-validation" role="alert">
      关联问题已不可用，请重新选择。
    </p>
    <p v-else-if="!selectedQuestion" class="reply-neutral">普通消息：不会改变任何问题状态。</p>
    <p v-if="questionNotice" class="reply-validation" role="alert">{{ questionNotice }}</p>
    <p v-if="unresolvedPeer" class="reply-warning" role="status">
      {{ peerFailure ? '暂时无法确认单聊对象，请重试或选择其他会话。' : '正在确认单聊对象…' }}
      <button v-if="peerFailure" type="button" @click="peerRetry++">重新确认</button>
    </p>
    <p v-if="noWritableConversation || conversationsFailure" class="reply-warning" role="status">
      {{ conversationsFailure || '你当前没有可发送消息的会话，仅可查看此事件。' }}
      <button v-if="conversationsFailure" type="button" @click="loadConversations(auth.token)">重试</button>
    </p>

    <div class="reply-editor">
      <textarea
        ref="textarea"
        aria-label="回复内容"
        v-model="content"
        rows="3"
        maxlength="2000"
        placeholder="输入回复内容，Ctrl + Enter 发送"
        :disabled="controlsDisabled"
        @keydown="onKeydown"
      />
      <span class="reply-count" :class="{ invalid: tooLong }">{{ contentLength }} / 2000</span>
    </div>
    <p v-if="tooLong" class="reply-validation" role="alert">内容过长，请精简到 2000 字以内。</p>

    <div class="citation-row">
      <span>引用证据：</span>
      <button
        v-for="evidence in citedEvidence"
        :key="evidence.messageId"
        type="button"
        class="citation-chip"
        :aria-label="`移除引用 ${evidence.messageCode}`"
        :disabled="sending"
        @click="removeCitation(evidence.messageId)"
      >
        {{ evidence.messageCode }} {{ evidence.senderName }}：{{ evidence.summary }} ×
      </button>
      <button
        type="button"
        class="secondary"
        aria-label="引用证据"
        :disabled="controlsDisabled || targetConversationId === undefined"
        @click="citationOpen = true"
      >
        + 引用证据
      </button>
    </div>
    <p v-if="citationNotice && !citationOpen" class="reply-validation" role="alert">{{ citationNotice }}</p>

    <div v-if="citationOpen" class="evidence-popover" role="dialog" aria-label="引用证据">
      <strong>引用证据</strong>
      <small v-if="targetName">仅显示属于「{{ targetName }}」的证据</small>
      <small role="status">已选择 {{ citedMessageIds.length }} / 5 条证据</small>
      <label v-for="evidence in citationCandidates" :key="evidence.messageId" class="evidence-option">
        <input
          type="checkbox"
          :value="evidence.messageId"
          :checked="citedMessageIds.includes(evidence.messageId)"
          :disabled="
            sending || (citedMessageIds.length >= 5 && !citedMessageIds.includes(evidence.messageId))
          "
          @change="onCitationToggle(evidence.messageId, $event)"
        />
        <span
          ><code>{{ evidence.messageCode }}</code> {{ evidence.senderName }}：{{ evidence.summary }}</span
        >
      </label>
      <p v-if="!citationCandidates.length" class="reply-neutral">该会话暂无可引用证据。</p>
      <p v-if="citationNotice" class="reply-validation" role="alert">{{ citationNotice }}</p>
      <button type="button" class="primary" aria-label="完成引用" @click="citationOpen = false">完成</button>
    </div>

    <footer class="reply-footer">
      <span v-if="targetName">将以你的身份发送到「{{ targetName }}」</span>
      <span v-else>请选择回复会话</span>
      <button
        v-if="content.trim() || citedMessageIds.length"
        type="button"
        class="ghost"
        :disabled="sending"
        @click="cancelDraft"
      >
        取消草稿
      </button>
      <button type="submit" class="primary" :disabled="!canSend" @click="submit">
        {{ sending ? '发送中…' : '发送回复' }}
      </button>
    </footer>
  </section>
</template>

<style scoped>
.workbench-reply {
  position: relative;
  padding: var(--space-16);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-lg);
  background: var(--color-bg-card);
}
.workbench-reply.compact {
  padding: var(--space-12);
  border-color: var(--color-border-subtle);
  border-radius: var(--radius-md);
}
.compact .reply-fields {
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-6);
}
.compact .reply-fields label {
  grid-template-columns: auto minmax(0, 1fr);
  align-items: center;
  gap: var(--space-8);
}
.compact-binding {
  margin: 0;
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
.reply-heading {
  margin-bottom: var(--space-12);
}
.reply-heading h2 {
  margin: 0;
  font-size: var(--font-size-16);
}
.reply-fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-12);
}
.reply-fields label {
  display: grid;
  gap: var(--space-6);
  min-width: 0;
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
select,
textarea {
  width: 100%;
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-sm);
  background: var(--color-bg-input-subtle);
  color: var(--color-text-primary);
  font: inherit;
}
select {
  min-height: var(--size-select-height);
  padding: 0 var(--space-8);
}
textarea {
  min-height: 84px;
  max-height: 220px;
  padding: var(--space-8) var(--space-10);
  resize: vertical;
  line-height: var(--font-line-height-normal);
}
select:focus,
textarea:focus {
  border-color: var(--color-border-focus);
  box-shadow: 0 0 0 var(--size-focus-ring) var(--color-focus-ring);
  outline: none;
}
.workbench-reply:has(textarea:focus) {
  border-color: var(--workspace-editor-focus);
  box-shadow: var(--workspace-editor-ring);
}
.workbench-reply textarea,
.workbench-reply textarea:focus-visible,
.workbench-reply textarea:focus {
  outline: none;
  box-shadow: none;
  border: 0;
  background: transparent;
}
button:disabled,
select:disabled,
textarea:disabled {
  cursor: not-allowed;
  opacity: 0.58;
}
.reply-info,
.reply-neutral,
.reply-warning,
.reply-success,
.reply-error,
.reply-validation {
  margin: var(--space-8) 0 0;
  padding: var(--space-8) var(--space-10);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-12-5);
}
.reply-info {
  background: var(--color-bg-info-tint);
  color: var(--color-brand-primary);
}
.reply-neutral {
  color: var(--color-text-tertiary);
}
.reply-warning {
  background: var(--color-status-warn-soft);
  color: var(--color-status-warn-base);
}
.reply-success {
  display: flex;
  align-items: center;
  gap: var(--space-10);
  background: var(--color-status-ok-soft);
  color: var(--color-status-ok-base);
}
.reply-success span {
  flex: 1;
  overflow-wrap: anywhere;
}
.reply-success button {
  color: inherit;
  text-decoration: underline;
  flex: none;
}
.reply-error,
.reply-validation {
  border: 1px solid var(--color-border-danger-soft);
  background: var(--color-status-danger-soft);
  color: var(--color-status-danger-base);
}
.reply-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-8);
}
.reply-error button,
.reply-warning button {
  color: inherit;
  text-decoration: underline;
}
.reply-editor {
  position: relative;
  margin-top: var(--space-12);
}
.reply-count {
  position: absolute;
  right: var(--space-8);
  bottom: var(--space-6);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.reply-count.invalid {
  color: var(--color-status-danger-base);
}
.citation-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-6);
  margin-top: var(--space-10);
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
.citation-chip {
  max-width: 100%;
  overflow: hidden;
  padding: 2px var(--space-8);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-xs);
  background: var(--color-bg-cite);
  color: var(--color-text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.secondary,
.ghost,
.primary {
  min-height: var(--size-button-md);
  padding-inline: var(--space-12);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-13);
}
.secondary {
  border: 1px solid var(--color-border-default);
  color: var(--color-brand-primary);
}
.ghost {
  color: var(--color-text-secondary);
}
.primary {
  background: var(--color-brand-primary);
  color: var(--color-text-inverse);
}
.evidence-popover {
  position: absolute;
  z-index: var(--z-index-dropdown);
  right: var(--space-16);
  bottom: 64px;
  display: grid;
  width: min(360px, calc(100% - 32px));
  max-height: 320px;
  gap: var(--space-8);
  overflow: auto;
  padding: var(--space-12);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-lg);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-pop);
}
.evidence-popover small {
  color: var(--color-text-tertiary);
}
.evidence-option {
  display: flex;
  align-items: flex-start;
  gap: var(--space-8);
  padding: var(--space-6);
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
.evidence-option code {
  color: var(--color-text-link);
}
.reply-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-8);
  margin-top: var(--space-12);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.reply-footer > span {
  margin-right: auto;
}
@media (max-width: 768px) {
  .reply-fields {
    grid-template-columns: 1fr;
  }
  .reply-footer {
    flex-wrap: wrap;
  }
  .reply-footer > span {
    flex-basis: 100%;
  }
}
</style>
