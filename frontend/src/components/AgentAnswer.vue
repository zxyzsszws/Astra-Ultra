<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import dayjs from 'dayjs'
import DOMPurify from 'dompurify'
import MarkdownIt from 'markdown-it'
import type { components } from '../api/generated'
import type { ApprovalResult } from '../api/approval'
import { finalAnswerItems } from '../api/agent'
import type { ApprovalPersonOption, ApprovalSelectorOption } from '../composables/useEditableApproval'
import EditableApproval from './EditableApproval.vue'
import AppIcon from './AppIcon.vue'

type Schemas = components['schemas']
type TraceEvent = Schemas['AgentTraceEvent']
type ToolReference = Schemas['ToolReference']
type ToolCall = Schemas['AgentToolCall']
type ApprovalRequiredEvent = Extract<TraceEvent, { type: 'approval_required' }>
type ApprovalDecidedEvent = Extract<TraceEvent, { type: 'approval_decided' }>
type RunStatus = Schemas['AgentRunStatus']

const props = withDefaults(
  defineProps<{
    detail: Schemas['AgentRunDetail']
    answer?: string
    deciding?: boolean
    readonly?: boolean
    disconnected?: boolean
    /** Bearer token used by the owner-only editable approval detail endpoint. */
    approvalToken?: string
    approvalAssignees?: ApprovalPersonOption[]
    approvalEventOptions?: ApprovalSelectorOption[]
    approvalSourceOptions?: ApprovalSelectorOption[]
  }>(),
  {
    answer: '',
    deciding: false,
    readonly: false,
    disconnected: false,
    approvalToken: undefined,
    approvalAssignees: undefined,
    approvalEventOptions: undefined,
    approvalSourceOptions: undefined,
  },
)

const emit = defineEmits<{
  retry: []
  source: [ref: ToolReference]
  expired: [approvalId: number]
  approvalDecided: [result: ApprovalResult]
  approvalRefresh: [approvalId: number]
  approvalContext: [ref: { type: 'EVENT' | 'MESSAGE'; id: number }]
}>()

const markdown = new MarkdownIt({
  html: false,
  breaks: true,
  linkify: false,
  typographer: false,
})

const runStatusLabels: Record<RunStatus, string> = {
  RUNNING: '生成中',
  WAITING_APPROVAL: '等待你确认',
  SUCCEEDED: '已完成',
  FAILED: '未完成',
  CANCELLED: '已停止',
  TIMEOUT: '已超时',
}

const toolLabels: Record<Schemas['ToolName'], string> = {
  query_workbench: '工作台查询',
  analyze_event: '事件分析',
  summarize_conversation: '会话摘要',
  draft_reply: '回复草拟',
  create_question: '创建问题单',
  create_task: '创建任务',
}

const toolStatusLabels: Record<Schemas['ToolCallStatus'], string> = {
  PROPOSED: '已规划',
  PENDING_APPROVAL: '等待确认',
  APPROVED: '已确认',
  REJECTED: '已取消',
  EXECUTING: '执行中',
  SUCCEEDED: '已完成',
  FAILED: '失败',
  CANCELLED: '已取消',
}

const now = ref(Date.now())
const timelineExpanded = ref(props.detail.run.status === 'RUNNING' || props.detail.run.status === 'WAITING_APPROVAL')
const copyStatus = ref('复制')
const sourcesExpanded = ref(false)
const emittedExpired = new Set<number>()
let expirationTimer: ReturnType<typeof setInterval> | undefined
let copyTimer: ReturnType<typeof setTimeout> | undefined

function orderedEvents(detail: Schemas['AgentRunDetail']): TraceEvent[] {
  return detail.traceEvents
    .filter((event): event is TraceEvent => Boolean(event))
    .slice()
    .sort((left, right) => left.seq - right.seq)
}

const events = computed(() => orderedEvents(props.detail))

function isApprovalRequired(event: TraceEvent): event is ApprovalRequiredEvent {
  return event.type === 'approval_required'
}

function isApprovalDecided(event: TraceEvent): event is ApprovalDecidedEvent {
  return event.type === 'approval_decided'
}

function isValidDate(value: string | null | undefined): value is string {
  return Boolean(value && Number.isFinite(Date.parse(value)))
}

function truncate(value: string | null | undefined, limit = 240): string {
  const text = value?.trim() ?? ''
  if (text.length <= limit) return text
  return `${text.slice(0, limit)}…`
}

function toolLabel(name: Schemas['ToolName']): string {
  return toolLabels[name] ?? name
}

// Match complete, fixed public messages before formatting. A known prefix
// or error code alone does not make an exception safe to display.
const toolFailures = new Set([
  '事件不存在或不可见', '部分消息不存在或不可访问', '来源消息不存在或不可访问',
  '必须提供 eventId 或 questionId', '必须提供 eventId、conversationId 或 context',
  '缺少 conversationId', '缺少必填参数 eventId', '创建问题单失败', '创建任务失败',
])
const runFailures = new Set([
  '工具重复失败，已停止执行',
  '超过最大执行步数', '运行超时', '模型服务响应超时', '模型调用被中断',
  'Agent 繁忙，请稍后重试', 'Skill 不存在或已停用',
])

function publicFailure(value: string | null | undefined, allowed: ReadonlySet<string>) {
  if (typeof value !== 'string' || value.length > 240) return
  const message = value.trim()
  return allowed.has(message) ? truncate(message, 120) : undefined
}

function readableError(code: string | null | undefined): string {
  switch (code) {
    case 'UNAUTHORIZED':
    case 'TOKEN_EXPIRED':
      return '登录状态已失效，请重新登录后重试。'
    case 'FORBIDDEN':
      return '无权访问该事件或会话，或内容不存在。'
    case 'NOT_FOUND':
      return '关联内容不存在或已不可见。'
    case 'VALIDATION_ERROR':
    case 'BAD_REQUEST':
      return '参数不符合要求，请检查后重试。'
    case 'APPROVAL_ALREADY_DECIDED':
      return '确认请求已处理，请查看上方执行过程。'
    case 'AGENT_RUN_ACTIVE':
    case 'AGENT_BUSY':
      return '上一条回答仍在进行中，请稍候。'
    case 'RATE_LIMITED':
      return '请求较多，请稍后重试。'
    case 'LLM_UPSTREAM_ERROR':
      return '模型服务暂时不可用，请稍后重试。'
    case 'AUTH_ACCOUNT_DISABLED':
      return '当前账号已停用，无法使用 AI 助手。'
    case 'INTERNAL_ERROR':
      return '服务暂时不可用，请稍后重试。'
    default:
      return '本次回答未完成，请稍后重试。'
  }
}

const statusForDisplay = computed<RunStatus>(() => {
  if (props.disconnected && (props.detail.run.status === 'RUNNING' || props.detail.run.status === 'WAITING_APPROVAL')) {
    return 'FAILED'
  }
  return props.detail.run.status
})

const statusLabel = computed(() => runStatusLabels[statusForDisplay.value])
const latestError = computed(() => {
  const event = [...events.value].reverse().find((item) => item.type === 'error')
  return event?.type === 'error' ? event : undefined
})

const runFailure = computed(() =>
  publicFailure(props.detail.run.errorMessage, runFailures) ??
  publicFailure(latestError.value?.payload.message, runFailures) ??
  (statusForDisplay.value === 'TIMEOUT'
    ? '本次回答超时，未完成全部步骤。'
    : readableError(latestError.value?.payload.code ?? props.detail.run.errorCode)),
)

const failureMessage = computed(() => {
  if (props.disconnected) return '连接已中断，回答可能不完整。'
  if (statusForDisplay.value === 'TIMEOUT' || statusForDisplay.value === 'FAILED') return runFailure.value
  return ''
})

const toolCalls = computed(() => {
  const map = new Map<number, ToolCall>()
  for (const toolCall of props.detail.toolCalls) map.set(toolCall.id, toolCall)
  return map
})

// Live SSE and restored traces can contain a result before the tool list
// catches up. A completed write must not revert to a pending confirmation.
const resultStatuses = computed(() => {
  const statuses = new Map<number, Schemas['ToolCallStatus']>()
  for (const event of events.value) {
    if (event.type === 'tool_result') statuses.set(event.payload.toolCallId, event.payload.status)
  }
  return statuses
})

const sourceRefs = computed<ToolReference[]>(() => finalAnswerItems(props.detail) === undefined
  ? events.value.flatMap(event => event.type === 'tool_result' && event.payload.status === 'SUCCEEDED'
    ? event.payload.refs ?? [] : [])
  : [])
const distinctSources = computed(() => sourceRefs.value
  .map((ref, index) => ({ ref, index }))
  .filter(({ ref, index }) => sourceRefs.value.findIndex(candidate =>
    candidate.type === ref.type && candidate.id === ref.id) === index))

type ApprovalState = 'pending' | 'approved' | 'rejected' | 'failed' | 'expired' | 'unknown'

type ApprovalModel = {
  event: ApprovalRequiredEvent
  decision?: ApprovalDecidedEvent
  toolCall?: ToolCall
  status?: Schemas['ToolCallStatus']
  state: ApprovalState
  current: boolean
}

const approvalModels = computed<ApprovalModel[]>(() => {
  const approvalEvents = events.value.filter(isApprovalRequired)
  const decisions = new Map<number, ApprovalDecidedEvent>()
  for (const event of events.value) {
    if (isApprovalDecided(event)) decisions.set(event.payload.approvalId, event)
  }
  const latestApprovalId = approvalEvents[approvalEvents.length - 1]?.payload.approvalId

  return approvalEvents.map((event) => {
    const decision = decisions.get(event.payload.approvalId)
    const toolCall = toolCalls.value.get(event.payload.toolCallId)
    const status = resultStatuses.value.get(event.payload.toolCallId) ??
      (toolCall && ['SUCCEEDED', 'FAILED', 'REJECTED', 'CANCELLED'].includes(toolCall.status)
        ? toolCall.status : decision?.payload.toolStatus ?? toolCall?.status)
    const expired =
      !decision &&
      ((isValidDate(event.payload.expiresAt) && Date.parse(event.payload.expiresAt) <= now.value) ||
        props.detail.run.status === 'TIMEOUT')
    const cancelledWithoutDecision = !decision && props.detail.run.status === 'CANCELLED'
    const failedWithoutDecision = !decision && props.detail.run.status === 'FAILED'
    let state: ApprovalState = 'pending'
    if (status === 'SUCCEEDED') {
      state = 'approved'
    } else if (
      decision?.payload.decision === 'REJECTED' ||
      status === 'REJECTED' ||
      status === 'CANCELLED' ||
      cancelledWithoutDecision
    ) {
      state = 'rejected'
    } else if (status === 'FAILED' || failedWithoutDecision) {
      state = 'failed'
    } else if (expired) {
      state = 'expired'
    } else if (!['RUNNING','WAITING_APPROVAL'].includes(props.detail.run.status)) {
      state = 'unknown'
    } else if (decision?.payload.decision === 'APPROVED' || status === 'APPROVED' || status === 'EXECUTING') {
      state = 'approved'
    }

    const current = latestApprovalId === event.payload.approvalId
    return { event, decision, toolCall, status, state, current }
  })
})

function approvalStateLabel(approval: ApprovalModel): string {
  switch (approval.state) {
    case 'pending':
      return '需要你确认后执行'
    case 'approved':
      return approval.status === 'SUCCEEDED' ? '已确认 · 执行成功' : '已确认，正在执行…'
    case 'unknown':
      return '未收到执行结果，请核实后再操作'
    case 'rejected':
      return '已取消 · 未写入任何数据'
    case 'failed':
      return '执行失败 · 未写入任何数据'
    case 'expired':
      return '确认已超时 · 未执行任何操作'
    default:
      return '需要你确认后执行'
  }
}

function approvalSummary(approval: ApprovalModel): string {
  return truncate(approval.toolCall?.argumentsSummary || approval.event.payload.summary, 320) || '服务端未提供可展示的操作摘要。'
}

const fieldLabels: Record<string, string> = { title:'标题', questionText:'问题正文', text:'任务说明', eventId:'关联事件', sourceMessageIds:'来源消息', ownerId:'负责人', assigneeId:'处理人', dueText:'期限' }
const changedFields = ref<string[]>([])
function approvalDecided(result: ApprovalResult) {
  changedFields.value = (result.changedFields ?? []).flatMap(key => fieldLabels[key] ? [fieldLabels[key]] : [])
  emit('approvalDecided', result)
}

function approvalContext(type: 'EVENT' | 'MESSAGE', id: number) {
  if (!Number.isSafeInteger(id) || id <= 0) return
  emit('approvalContext', { type, id })
}

function approvalEventContext(id: number) {
  approvalContext('EVENT', id)
}

function approvalMessageContext(id: number) {
  approvalContext('MESSAGE', id)
}

function checkExpired() {
  for (const approval of approvalModels.value) {
    if (approval.state === 'expired' && !emittedExpired.has(approval.event.payload.approvalId)) {
      emittedExpired.add(approval.event.payload.approvalId)
      emit('expired', approval.event.payload.approvalId)
    }
  }
}

const traceAnswer = computed<string | undefined>(() => {
  let answer = ''
  let hasAnswerEvent = false
  for (const event of events.value) {
    if (event.type === 'text_delta') answer += event.payload.delta
    if (event.type === 'text') {
      answer = event.payload.text
      hasAnswerEvent = true
    }
  }
  return hasAnswerEvent || answer ? answer : undefined
})

const answerText = computed(() => traceAnswer.value ?? props.answer ?? '')

const safeMarkdown = computed(() => {
  if (!answerText.value) return ''
  const html = markdown.render(answerText.value)
  return DOMPurify.sanitize(html, {
    ALLOWED_TAGS: ['p', 'br', 'strong', 'b', 'em', 'i', 'ul', 'ol', 'li', 'code', 'pre', 'h2', 'h3', 'blockquote', 'a', 'hr'],
    ALLOWED_ATTR: ['href', 'title', 'rel'],
    FORBID_TAGS: ['img', 'script', 'style', 'iframe', 'object', 'embed', 'svg', 'math', 'form', 'input', 'button'],
    FORBID_ATTR: ['style', 'src', 'srcset', 'onerror', 'onclick', 'onload'],
    ALLOW_DATA_ATTR: false,
    ALLOWED_URI_REGEXP: /^(?:(?:https?|mailto):)/i,
  })
})

function decorateCitations(html: string, count: number): string {
  if (!html || count === 0 || typeof DOMParser === 'undefined') return html
  const parsed = new DOMParser().parseFromString(`<div>${html}</div>`, 'text/html')
  const root = parsed.body.firstElementChild
  if (!root) return html
  const walker = parsed.createTreeWalker(root, 4 /* NodeFilter.SHOW_TEXT */)
  const textNodes: Text[] = []
  let current = walker.nextNode()
  while (current) {
    textNodes.push(current as Text)
    current = walker.nextNode()
  }
  const citationPattern = /\[(\d{1,3})\]/g
  for (const textNode of textNodes) {
    const parent = textNode.parentElement
    if (!parent || ['CODE', 'PRE', 'A'].includes(parent.tagName)) continue
    const text = textNode.nodeValue ?? ''
    citationPattern.lastIndex = 0
    let match: RegExpExecArray | null
    let lastIndex = 0
    let changed = false
    const fragment = parsed.createDocumentFragment()
    while ((match = citationPattern.exec(text))) {
      const index = Number(match[1])
      if (index < 1 || index > count) continue
      changed = true
      if (match.index > lastIndex) fragment.append(text.slice(lastIndex, match.index))
      const button = parsed.createElement('button')
      button.type = 'button'
      button.className = 'cite-inline'
      button.dataset.sourceIndex = String(index)
      button.setAttribute('aria-label', `查看来源 ${index}`)
      button.textContent = `[${index}]`
      fragment.append(button)
      lastIndex = match.index + match[0].length
    }
    if (!changed) continue
    if (lastIndex < text.length) fragment.append(text.slice(lastIndex))
    textNode.parentNode?.replaceChild(fragment, textNode)
  }
  return root.innerHTML
}

const renderedAnswer = computed(() => decorateCitations(safeMarkdown.value, sourceRefs.value.length))

function plainMarkdown(value: string): string {
  const tokens = markdown.parse(value, {})
  let text = ''
  for (const token of tokens) {
    if (token.type === 'inline' && token.children) {
      for (const child of token.children) {
        if (child.type === 'text' || child.type === 'code_inline') text += child.content
        if (child.type === 'softbreak' || child.type === 'hardbreak') text += '\n'
      }
    }
    if (token.type === 'paragraph_close' || token.type === 'heading_close' || token.type === 'list_item_close') text += '\n'
  }
  return text.replace(/<[^>]*>/g, '').replace(/\n{3,}/g, '\n\n').trim()
}

const copyText = computed(() => {
  const body = plainMarkdown(answerText.value)
  if (!sourceRefs.value.length) return body
  const sources = sourceRefs.value.map((source, index) => `[${index + 1}] ${source.code}`).join('\n')
  return `${body}\n\n来源：\n${sources}`.trim()
})

const canCopy = computed(() => Boolean(copyText.value) && !['FAILED', 'TIMEOUT'].includes(statusForDisplay.value) && !props.disconnected)

async function copyAnswer() {
  if (!canCopy.value) return
  if (!navigator.clipboard?.writeText) {
    copyStatus.value = '复制失败，请手动选择文本'
    return
  }
  try {
    await navigator.clipboard.writeText(copyText.value)
    copyStatus.value = '已复制'
    if (copyTimer) clearTimeout(copyTimer)
    copyTimer = setTimeout(() => {
      copyStatus.value = '复制'
    }, 2000)
  } catch {
    copyStatus.value = '复制失败，请手动选择文本'
  }
}

function openSource(event: MouseEvent) {
  const target = event.target instanceof HTMLElement ? event.target.closest<HTMLElement>('[data-source-index]') : null
  if (!target) return
  const index = Number(target.dataset.sourceIndex)
  const source = sourceRefs.value[index - 1]
  if (source) emit('source', source)
}

function safeStatusText(value: string | undefined): string | undefined {
  const text = value?.trim()
  if (!text || text.length > 120 || /思维链|推理过程|chain\s*of\s*thought|system\s*prompt|api\s*key|密钥|提示词/i.test(text)) {
    return undefined
  }
  return text
}

function statusText(status: string, message?: string): string {
  return (
    safeStatusText(message) ??
    ({
      RUNNING: '正在处理请求',
      WAITING_APPROVAL: '等待你确认',
      PLANNING: '正在规划执行步骤',
      LOOKING_UP: '正在查阅可见数据',
      SUMMARIZING: '正在整理依据',
      EXECUTING: '正在执行工具',
    } as Record<string, string>)[status] ?? '正在处理请求'
  )
}

type SummaryProgress = NonNullable<Extract<Schemas['AgentTraceEvent'], { type: 'status' }>['payload']['progress']>
type SummaryCoverage = NonNullable<Extract<Schemas['AgentTraceEvent'], { type: 'tool_result' }>['payload']['coverage']>
const phaseLabels: Record<SummaryProgress['phase'], string> = {
  READ: '读取',
  MAP: '整理',
  REDUCE: '归并',
  FINAL: '收尾',
}
const coverageLabels: Record<SummaryCoverage['state'], string> = {
  COMPLETE: '覆盖完整',
  PARTIAL: '部分覆盖',
  EMPTY: '没有可处理内容',
}

function count(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
}

function progressLabel(progress: SummaryProgress): string {
  const processed = count(progress.processedCount) ? progress.processedCount : 0
  const read = count(progress.readCount) ? progress.readCount : 0
  const total = count(progress.totalCount) ? progress.totalCount : undefined
  const percent = total !== undefined && total > 0
    ? `（${Math.min(100, Math.round((processed / total) * 100))}%）`
    : ''
  const batches = count(progress.completedBatches) && count(progress.totalBatches)
    ? ` · 批次 ${progress.completedBatches}/${progress.totalBatches}`
    : ''
  return `${phaseLabels[progress.phase]} · 已读取 ${read} · 已处理 ${processed}${total === undefined ? '' : `/${total}`}${percent}${batches}`
}

function coverageLabel(coverage: SummaryCoverage): string {
  const processed = count(coverage.processedCount) ? coverage.processedCount : 0
  const read = count(coverage.readCount) ? coverage.readCount : 0
  const total = count(coverage.totalCount) ? coverage.totalCount : undefined
  const quantity = total === undefined ? `已处理 ${processed}（总量未知）` : `已处理 ${processed}/${total}`
  const reason = safeStatusText(coverage.reason)
  return `${coverageLabels[coverage.state]} · ${quantity} · 已读取 ${read}${reason ? ` · ${reason}` : ''}`
}

const latestProgress = computed<SummaryProgress | undefined>(() => {
  for (const event of [...events.value].reverse()) {
    if (event.type === 'status' && event.payload.progress) return event.payload.progress
  }
  return undefined
})

const latestCoverage = computed<SummaryCoverage | undefined>(() => {
  for (const event of [...events.value].reverse()) {
    if (event.type === 'tool_result' && event.payload.coverage) return event.payload.coverage
  }
  return undefined
})

const progressText = computed(() => latestProgress.value ? progressLabel(latestProgress.value) : '')
const coverageText = computed(() => latestCoverage.value ? coverageLabel(latestCoverage.value) : '')

type TimelineState = 'done' | 'pending' | 'error' | 'muted'
type TimelineEntry = {
  key: string
  seq: number
  title: string
  detail?: string
  state: TimelineState
  approval?: ApprovalModel
}

function stateForTool(status: Schemas['ToolCallStatus'] | undefined): TimelineState {
  if (!status) return 'pending'
  if (status === 'FAILED') return 'error'
  if (status === 'CANCELLED' || status === 'REJECTED') return 'muted'
  if (status === 'EXECUTING' || status === 'PENDING_APPROVAL' || status === 'PROPOSED') return 'pending'
  return 'done'
}

const timelineEntries = computed<TimelineEntry[]>(() => {
  const approvals = new Map(approvalModels.value.map((approval) => [approval.event.seq, approval]))
  const entries: TimelineEntry[] = []
  for (const event of events.value) {
    switch (event.type) {
      case 'run_started':
        entries.push({ key: `${event.seq}-started`, seq: event.seq, title: '已接收问题', detail: '无附加上下文', state: 'done' })
        break
      case 'status':
        entries.push({
          key: `${event.seq}-status`,
          seq: event.seq,
          title: statusText(event.payload.status, event.payload.message),
          detail: event.payload.progress ? progressLabel(event.payload.progress) : undefined,
          state: 'pending',
        })
        break
      case 'tool_call': {
        const tool = toolCalls.value.get(event.payload.toolCallId)
        const detail = truncate(event.payload.argumentsSummary || tool?.argumentsSummary)
        entries.push({
          key: `${event.seq}-tool-call`,
          seq: event.seq,
          title: `调用工具 ${toolLabel(event.payload.toolName)}`,
          detail: detail ? `参数摘要：${detail}` : '执行中…',
            state: stateForTool(resultStatuses.value.get(event.payload.toolCallId) ?? tool?.status),
        })
        break
      }
      case 'tool_result': {
        const result = event.payload.status === 'FAILED'
          ? publicFailure(event.payload.resultSummary, toolFailures) ?? '工具执行失败，请稍后重试。'
          : truncate(event.payload.resultSummary) || toolStatusLabels[event.payload.status]
        const coverage = event.payload.coverage ? coverageLabel(event.payload.coverage) : ''
        entries.push({
          key: `${event.seq}-tool-result`,
          seq: event.seq,
          title: `工具返回 · ${toolLabel(event.payload.toolName)}`,
          detail: [result, coverage].filter(Boolean).join(' · '),
          state: stateForTool(event.payload.status),
        })
        break
      }
      case 'approval_required': {
        const approval = approvals.get(event.seq)
        if (approval) {
          entries.push({
            key: `${event.seq}-approval`,
            seq: event.seq,
            title: `需要你确认：${toolLabel(event.payload.toolName)}`,
            state: approval.state === 'failed' ? 'error' : approval.state === 'pending' ? 'pending' : approval.state === 'expired' ? 'pending' : approval.state === 'rejected' ? 'muted' : 'done',
            approval,
          })
        }
        break
      }
      case 'approval_decided':
        entries.push({
          key: `${event.seq}-approval-decided`,
          seq: event.seq,
          title: event.payload.decision === 'APPROVED' ? '已确认执行' : '已取消执行',
          detail: event.payload.decision === 'APPROVED' ? '确认请求已通过。' : '取消不会产生任何数据。',
          state: event.payload.decision === 'APPROVED' ? 'done' : 'muted',
        })
        break
      case 'error':
        entries.push({
          key: `${event.seq}-error`,
          seq: event.seq,
          title: '步骤失败',
          detail: event === latestError.value
            ? runFailure.value
            : publicFailure(event.payload.message, runFailures) ?? readableError(event.payload.code),
          state: 'error',
        })
        break
      case 'run_finished':
        {
          const duration = durationLabel()
          entries.push({
            key: `${event.seq}-finished`,
            seq: event.seq,
            title:
              event.payload.status === 'SUCCEEDED'
                ? '已完成'
                : event.payload.status === 'CANCELLED'
                  ? '已停止生成'
                  : event.payload.status === 'TIMEOUT'
                    ? '已超时'
                    : '回答未完成',
            detail: event.payload.status === 'SUCCEEDED' && duration ? `总耗时 ${duration}` : undefined,
            state:
              event.payload.status === 'FAILED' || event.payload.status === 'TIMEOUT'
                ? 'error'
                : event.payload.status === 'CANCELLED'
                  ? 'muted'
                  : 'done',
          })
          break
        }
      case 'text_delta':
      case 'text':
        break
    }
  }
  return entries
})

function durationLabel(): string {
  const started = Date.parse(props.detail.run.startedAt)
  const terminal = ['SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMEOUT'].includes(props.detail.run.status)
  const finished = [...events.value].reverse().find((event) => event.type === 'run_finished')
  const endedAt = isValidDate(props.detail.run.endedAt)
    ? Date.parse(props.detail.run.endedAt)
    : finished?.type === 'run_finished' && isValidDate(finished.createdAt)
      ? Date.parse(finished.createdAt)
      : terminal
        ? undefined
        : now.value
  if (endedAt === undefined) return ''
  const ended = endedAt
  if (!Number.isFinite(started) || !Number.isFinite(ended) || ended < started) return ''
  const seconds = (ended - started) / 1000
  return `${seconds < 1 ? '<1' : seconds.toFixed(1)}s`
}

const toolCallCount = computed(() => events.value.filter((event) => event.type === 'tool_call').length)
const timelineSummary = computed(
  () => {
    const duration = durationLabel()
    return `执行过程 · ${timelineEntries.value.length} 条记录 · ${toolCallCount.value} 次工具调用${duration ? ` · ${duration}` : ''}`
  },
)

const canRetry = computed(
  () => !props.readonly && (props.disconnected || statusForDisplay.value === 'FAILED' || statusForDisplay.value === 'TIMEOUT' || statusForDisplay.value === 'CANCELLED'),
)

watch(
  () => props.detail.run.status,
  (status, previous) => {
    if ((status === 'RUNNING' || status === 'WAITING_APPROVAL') && previous !== status) timelineExpanded.value = true
    if (status !== 'RUNNING' && status !== 'WAITING_APPROVAL' && (previous === 'RUNNING' || previous === 'WAITING_APPROVAL')) {
      timelineExpanded.value = false
    }
  },
)

watch(approvalModels, checkExpired)

onMounted(() => {
  checkExpired()
  expirationTimer = setInterval(() => {
    now.value = Date.now()
    checkExpired()
  }, 1000)
})

onBeforeUnmount(() => {
  if (expirationTimer) clearInterval(expirationTimer)
  if (copyTimer) clearTimeout(copyTimer)
})
</script>

<template>
  <article class="agent-answer" :data-run-id="props.detail.run.id" :data-status="statusForDisplay" :class="{ failed: statusForDisplay === 'FAILED' || statusForDisplay === 'TIMEOUT' }">
    <header class="answer-header">
      <span class="agent-orb" aria-hidden="true">✦</span>
      <div class="answer-heading">
        <div class="answer-title-line">
          <strong>AI 助手</strong>
          <span class="status-tag" :data-status="statusForDisplay">{{ statusLabel }}</span>
          <span v-if="props.readonly" class="readonly-tag">只读历史</span>
        </div>
        <time v-if="props.detail.run.startedAt" :datetime="props.detail.run.startedAt">{{ dayjs(props.detail.run.startedAt).format('YYYY-MM-DD HH:mm') }}</time>
      </div>
    </header>

    <div v-if="failureMessage" class="failure-block" role="alert">{{ failureMessage }}</div>

    <section v-if="timelineEntries.length" class="trace" aria-label="执行过程">
      <button
        type="button"
        class="trace-toggle"
        data-action="toggle-trace"
        :aria-expanded="timelineExpanded"
        @click="timelineExpanded = !timelineExpanded"
      >
        <AppIcon name="chevron" class="trace-chevron" :class="{ expanded: timelineExpanded }" />
        <span>{{ timelineSummary }}</span>
      </button>

      <div v-if="timelineExpanded" class="trace-list" role="list">
        <article v-for="item in timelineEntries" :key="item.key" class="trace-item" :data-event-seq="item.seq" role="listitem">
          <span class="trace-marker" :class="item.state" aria-hidden="true">{{ item.state === 'error' ? '!' : item.state === 'pending' ? '…' : item.state === 'muted' ? '–' : '✓' }}</span>
          <div class="trace-content">
            <div class="trace-title">{{ item.title }}</div>
            <div v-if="item.detail" class="trace-detail">{{ item.detail }}</div>

            <section v-if="item.approval" class="approval-card" :data-state="item.approval.state">
              <EditableApproval
                v-if="item.approval.current && item.approval.state === 'pending' && !props.readonly && !props.disconnected"
                :approval-id="item.approval.event.payload.approvalId"
                :token="props.approvalToken"
                :assignees="props.approvalAssignees"
                :event-options="props.approvalEventOptions"
                :source-options="props.approvalSourceOptions"
                @decided="approvalDecided"
                @expired="emit('expired', $event)"
                @refresh="emit('approvalRefresh', item.approval.event.payload.approvalId)"
                @retry="emit('retry')"
                @context="approvalEventContext"
                @source="approvalMessageContext"
              />
              <template v-else>
                <div class="approval-heading">
                  <strong>{{ approvalStateLabel(item.approval) }}</strong>
                  <span class="approval-tool"><code>{{ item.approval.event.payload.toolName }}</code> · {{ toolLabel(item.approval.event.payload.toolName) }}</span>
                </div>
                <dl class="approval-kv">
                  <div>
                    <dt>操作摘要</dt>
                    <dd>{{ approvalSummary(item.approval) }}</dd>
                  </div>
                  <div>
                    <dt>有效期至</dt>
                    <dd>{{ isValidDate(item.approval.event.payload.expiresAt) ? dayjs(item.approval.event.payload.expiresAt).format('YYYY-MM-DD HH:mm') : '—' }}</dd>
                  </div>
                </dl>
                <p v-if="item.approval.state === 'pending'" class="approval-note">确认后才会写入并记录审计；取消不会产生任何数据。</p>
                <p v-else-if="item.approval.state === 'failed'" class="approval-note">未写入任何数据，可重新向 AI 助手发起请求。</p>
                <p v-else-if="item.approval.state === 'expired'" class="approval-note">请重新向 AI 助手发起请求，不会自动重试写入。</p>
              </template>
            </section>
          </div>
        </article>
      </div>
    </section>

    <section v-if="latestProgress || latestCoverage" class="run-summary" aria-label="汇总进度">
      <div v-if="latestProgress" class="summary-line" data-progress>
        <span class="summary-label">进度</span>
        <span>{{ progressText }}</span>
      </div>
      <div v-if="latestCoverage" class="summary-line" data-coverage>
        <span class="summary-label">覆盖</span>
        <span>{{ coverageText }}</span>
      </div>
    </section>

    <section class="answer-body" aria-live="polite" @click="openSource">
      <div v-if="renderedAnswer" class="answer-content" v-html="renderedAnswer" />
      <p v-else-if="statusForDisplay === 'RUNNING'" class="answer-placeholder">正在理解你的问题…</p>
      <span v-if="statusForDisplay === 'RUNNING' && !props.disconnected" class="stream-cursor" aria-hidden="true" />
    </section>

    <small v-if="changedFields.length" role="status">确认时已修改{{ changedFields.join('、') }}</small>
    <section v-if="distinctSources.length" class="sources" aria-label="来源">
      <button type="button" class="trace-toggle" :aria-expanded="sourcesExpanded" @click="sourcesExpanded = !sourcesExpanded">
        <AppIcon name="chevron" class="trace-chevron" :class="{ expanded: sourcesExpanded }" />
        查看来源（{{ distinctSources.length }}）
      </button>
      <template v-if="sourcesExpanded">
        <button v-for="{ ref: source, index } in distinctSources" :key="`${source.type}-${source.id}`" type="button" class="source-chip" :data-source-index="index + 1" :title="`来源 ${source.code}`" @click="emit('source', source)">
          [{{ index + 1 }}] {{ source.code }}
        </button>
      </template>
    </section>

    <footer class="answer-footer">
      <span class="disclaimer" title="内容由 AI 生成，请结合原始消息核对。写入操作须先确认。">AI 生成，请核对原文</span>
      <div class="answer-actions">
        <button v-if="canCopy" type="button" class="copy" data-action="copy" @click="copyAnswer">{{ copyStatus }}</button>
        <button v-if="canRetry" type="button" class="retry" data-action="retry" @click="emit('retry')">{{ statusForDisplay === 'CANCELLED' ? '重新生成' : '重试' }}</button>
      </div>
    </footer>
  </article>
</template>

<style scoped>
.agent-answer {
  position: relative;
  padding: var(--space-12) var(--space-14);
  border: 1px solid var(--color-border-default);
  border-radius: 4px 13px 13px 13px;
  background: var(--color-bg-card);
  box-shadow: var(--shadow-xs);
  color: var(--color-text-primary);
}
.agent-answer.failed {
  border-color: var(--color-status-danger-border);
}
.answer-header,
.answer-title-line,
.answer-footer,
.answer-actions,
.trace-toggle,
.trace-title,
.approval-heading,
.approval-actions,
.sources {
  display: flex;
  align-items: center;
}
.answer-header {
  gap: var(--space-8);
  min-height: 28px;
}
.agent-orb {
  display: inline-grid;
  width: var(--size-avatar-sm);
  height: var(--size-avatar-sm);
  flex: none;
  place-items: center;
  color: var(--color-text-inverse);
  background: linear-gradient(135deg, var(--color-ai-orb-from), var(--color-ai-orb-to));
  border-radius: var(--radius-sm);
  font-size: var(--font-size-16);
}
.answer-heading {
  min-width: 0;
  flex: 1;
}
.answer-title-line {
  flex-wrap: wrap;
  gap: var(--space-6);
  font-size: var(--font-size-13);
}
.answer-title-line time,
.answer-heading time {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  font-variant-numeric: tabular-nums;
}
.status-tag,
.readonly-tag {
  display: inline-flex;
  align-items: center;
  min-height: 21px;
  padding: 0 var(--space-6);
  border-radius: var(--radius-xs);
  color: var(--color-status-primary-fg);
  background: var(--color-status-primary-soft);
  font-size: var(--font-size-11-5);
  font-weight: 500;
}
.status-tag[data-status='WAITING_APPROVAL'],
.status-tag[data-status='TIMEOUT'] {
  color: var(--color-status-warn-base);
  background: var(--color-status-warn-soft);
}
.status-tag[data-status='SUCCEEDED'] {
  color: var(--color-status-ok-base);
  background: var(--color-status-ok-soft);
}
.status-tag[data-status='FAILED'] {
  color: var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
}
.status-tag[data-status='CANCELLED'],
.readonly-tag {
  color: var(--color-status-neutral-base);
  background: var(--color-status-neutral-soft);
}
.failure-block {
  padding: var(--space-8) var(--space-10);
  margin-top: var(--space-10);
  color: var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-13);
  line-height: var(--font-line-height-relaxed);
}
.trace {
  margin-top: var(--space-10);
  border-top: 1px solid var(--color-border-subtle);
}
.trace-toggle {
  width: 100%;
  gap: var(--space-6);
  min-height: 32px;
  padding: var(--space-4) 0;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  text-align: left;
}
.trace-summary-icon {
  color: var(--color-ai-hover);
  font-size: var(--font-size-14);
}
.trace-summary-icon.danger {
  color: var(--color-status-danger-base);
  font-weight: 700;
}
.trace-chevron {
  flex: none;
  width: var(--workspace-chevron);
  height: var(--workspace-chevron);
  font-size: var(--font-size-16);
  transition: transform var(--motion-duration-fast) var(--motion-easing-standard);
}
.trace-chevron.expanded {
  transform: rotate(180deg);
}
.trace-list {
  padding: var(--space-2) 0 var(--space-6) var(--space-2);
}
.trace-item {
  display: grid;
  grid-template-columns: 21px minmax(0, 1fr);
  column-gap: var(--space-8);
  position: relative;
  padding-bottom: var(--space-10);
}
.trace-item:not(:last-child)::after {
  position: absolute;
  top: 21px;
  bottom: 0;
  left: 10px;
  width: 1px;
  content: '';
  background: var(--color-border-default);
}
.trace-marker {
  z-index: 1;
  display: inline-grid;
  width: 21px;
  height: 21px;
  place-items: center;
  color: var(--color-ai-hover);
  background: var(--color-ai-soft);
  border-radius: 50%;
  font-size: var(--font-size-11);
  font-weight: 700;
}
.trace-marker.pending {
  color: var(--color-status-warn-base);
  background: var(--color-status-warn-soft);
}
.trace-marker.error {
  color: var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
}
.trace-marker.muted {
  color: var(--color-status-neutral-base);
  background: var(--color-status-neutral-soft);
}
.trace-content {
  min-width: 0;
  padding-top: 1px;
}
.trace-title {
  min-height: 20px;
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
  font-weight: 600;
}
.trace-detail {
  margin-top: var(--space-2);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-relaxed);
  overflow-wrap: anywhere;
}
.approval-card {
  padding: var(--space-10) var(--space-12);
  margin-top: var(--space-8);
  border: 1px solid var(--color-border-warn);
  border-radius: var(--radius-md);
  background: #fffbf5;
}
.approval-card[data-state='approved'] {
  border-color: var(--color-status-ok-border);
  background: var(--color-status-ok-soft);
}
.approval-card[data-state='rejected'] {
  border-color: var(--color-border-default);
  background: var(--color-bg-subtle);
}
.approval-card[data-state='failed'] {
  border-color: var(--color-status-danger-border);
  background: var(--color-status-danger-soft);
}
.approval-card[data-state='expired'] {
  border-color: var(--color-border-warn);
  background: #fff8ec;
}
.approval-heading {
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-6);
}
.approval-heading strong {
  color: var(--color-status-warn-base);
  font-size: var(--font-size-13-5);
}
.approval-card[data-state='approved'] .approval-heading strong {
  color: var(--color-status-ok-base);
}
.approval-card[data-state='rejected'] .approval-heading strong {
  color: var(--color-status-neutral-base);
}
.approval-card[data-state='failed'] .approval-heading strong {
  color: var(--color-status-danger-base);
}
.approval-tool {
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
.approval-tool code {
  font-family: var(--type-code-font-family);
  font-size: var(--font-size-11-5);
}
.approval-kv {
  display: grid;
  gap: var(--space-4);
  margin: var(--space-8) 0 0;
}
.approval-kv div {
  display: grid;
  grid-template-columns: 72px minmax(0, 1fr);
  gap: var(--space-8);
}
.approval-kv dt {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.approval-kv dd {
  margin: 0;
  color: var(--color-text-primary);
  font-size: var(--font-size-13);
  overflow-wrap: anywhere;
}
.approval-note {
  margin: var(--space-8) 0 0;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-relaxed);
}
.approval-actions {
  justify-content: flex-end;
  gap: var(--space-8);
  margin-top: var(--space-10);
}
.approval-processing {
  margin-top: var(--space-8);
  color: var(--color-status-primary-fg);
  font-size: var(--font-size-12);
}
.run-summary {
  display: grid;
  gap: var(--space-4);
  padding: var(--space-8) var(--space-10);
  margin-top: var(--space-10);
  color: var(--color-text-secondary);
  background: var(--color-bg-subtle);
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-relaxed);
}
.summary-line {
  display: grid;
  grid-template-columns: 38px minmax(0, 1fr);
  gap: var(--space-8);
}
.summary-label {
  color: var(--color-text-tertiary);
}
.answer-body {
  padding-top: var(--space-8);
  font-size: var(--type-answer-font-size);
  line-height: var(--type-answer-line-height);
  overflow-wrap: anywhere;
}
.answer-placeholder {
  margin: 0;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-13);
}
.answer-content {
  color: var(--type-answer-color);
  white-space: normal;
}
.answer-content :deep(p) {
  margin: 0 0 var(--space-8);
  white-space: pre-wrap;
}
.answer-content :deep(p:last-child) {
  margin-bottom: 0;
}
.answer-content :deep(h2),
.answer-content :deep(h3) {
  margin: var(--space-10) 0 var(--space-6);
  font-size: var(--font-size-14);
  line-height: var(--font-line-height-snug);
}
.answer-content :deep(ul),
.answer-content :deep(ol) {
  padding-left: var(--space-20);
  margin: 0 0 var(--space-8);
}
.answer-content :deep(li) {
  margin-bottom: var(--space-4);
}
.answer-content :deep(code) {
  padding: 1px 4px;
  color: var(--color-text-secondary);
  background: var(--color-bg-subtle);
  border-radius: var(--radius-xs);
  font-family: var(--type-code-font-family);
  font-size: var(--font-size-12);
}
.answer-content :deep(pre) {
  padding: var(--space-8) var(--space-10);
  overflow: auto;
  background: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}
.answer-content :deep(pre code) {
  padding: 0;
  background: transparent;
}
.answer-content :deep(a) {
  color: var(--color-text-link);
  text-decoration: underline;
}
.cite-inline,
.source-chip {
  color: var(--color-text-on-primary-soft);
  background: var(--color-bg-cite);
  border: 1px solid var(--color-border-cite);
  border-radius: var(--radius-semantic-cite);
  font-size: var(--font-size-11-5);
}
.cite-inline {
  padding: 0 3px;
  margin: 0 1px;
  line-height: 1.3;
  vertical-align: baseline;
}
.stream-cursor {
  display: inline-block;
  width: 2px;
  height: 1.1em;
  margin-left: 2px;
  vertical-align: text-bottom;
  background: var(--color-brand-primary);
  animation: blink 1s steps(2, start) infinite;
}
@keyframes blink {
  50% { opacity: 0; }
}
.sources {
  flex-wrap: wrap;
  gap: var(--space-6);
  padding-top: var(--space-10);
  margin-top: var(--space-10);
  border-top: 1px solid var(--color-border-subtle);
}
.sources-label {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.source-chip {
  min-height: 24px;
  padding: 0 var(--space-6);
}
.cite-inline:hover,
.source-chip:hover {
  background: var(--color-brand-primary-soft);
}
.answer-footer {
  flex-wrap: wrap;
  gap: var(--space-8);
  justify-content: space-between;
  padding-top: var(--space-10);
  margin-top: var(--space-10);
  border-top: 1px solid var(--color-border-subtle);
}
.disclaimer {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5);
  line-height: var(--font-line-height-relaxed);
}
.answer-actions {
  gap: var(--space-8);
  flex: none;
}
.copy {
  min-height: var(--size-button-sm);
  padding: 0 var(--space-8);
  color: var(--color-text-link);
  font-size: var(--font-size-12-5);
}
.copy:hover {
  text-decoration: underline;
}
.retry {
  flex: none;
  min-height: var(--size-button-sm);
  padding: 0 var(--space-8);
  color: var(--color-text-link);
  font-size: var(--font-size-12-5);
}
.retry:hover {
  text-decoration: underline;
}
.primary,
.secondary {
  min-height: var(--size-button-md);
  padding: 0 var(--space-12);
  border-radius: var(--radius-semantic-button);
  font-size: var(--font-size-13);
}
.primary {
  color: var(--color-brand-on-primary);
  background: var(--color-brand-primary);
}
.primary:hover {
  background: var(--color-brand-primary-hover);
}
.secondary {
  color: var(--color-text-secondary);
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-default);
}
.secondary:hover {
  background: var(--color-bg-hover);
}
button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}
@media (max-width: 767px) {
  .approval-actions {
    align-items: stretch;
  }
  .approval-actions button {
    min-height: var(--size-control-touch);
    flex: 1;
  }
}
</style>
