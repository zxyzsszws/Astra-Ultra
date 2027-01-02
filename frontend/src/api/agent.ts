import type { components, operations } from './generated'
import { ApiError, authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type AgentSession = Schemas['AgentSession']
export type AgentSessionDetail = Schemas['AgentSessionDetail']
export type AgentSessionPage = Schemas['AgentSessionPage']
export type AgentRunDetail = Schemas['AgentRunDetail']
export type AgentRunSummary = Schemas['AgentRunSummary']
export type ApprovalResult = Schemas['ApprovalResult']
export type CreateAgentSessionRequest = Schemas['CreateAgentSessionRequest']
export type CreateAgentRunRequest = Schemas['CreateAgentRunRequest']
export type RunCreated = Schemas['RunCreated']
export type AgentTraceEvent = Schemas['AgentTraceEvent']
export type AgentSessionPageQuery = NonNullable<
  operations['listAgentSessions']['parameters']['query']
>
export type MessageCandidateQuery = NonNullable<operations['listMessageCandidates']['parameters']['query']>
export type WorkbenchCandidateQuery = operations['listWorkbenchCandidates']['parameters']['query']
export type AgentCandidate = Schemas['CandidateResponse']['data']['items'][number]
export type CandidatePage = {
  page: number
  pageSize: number
  total: number
  items: AgentCandidate[]
}
export type EventOverview = Schemas['EventOverview']
export type AnswerItem = Schemas['AnswerItem']

function isSafeInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

function isPositiveInteger(value: unknown): value is number {
  return isSafeInteger(value) && value > 0
}

function isNonNegativeInteger(value: unknown): value is number {
  return isSafeInteger(value) && value >= 0
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isBoolean(value: unknown): value is boolean {
  return typeof value === 'boolean'
}

function hasOnlyKeys(value: Record<string, unknown>, keys: readonly string[]): boolean {
  const allowed = new Set(keys)
  return Object.keys(value).every((key) => allowed.has(key))
}

function isContextType(value: unknown): value is Schemas['AgentContextRefType'] {
  return value === 'EVENT' || value === 'QUESTION' || value === 'CONVERSATION' || value === 'MESSAGE'
}

function isContextRef(value: unknown): value is Schemas['AgentContextRef'] {
  return (
    isRecord(value) &&
    hasOnlyKeys(value, ['type', 'id']) &&
    isContextType(value.type) &&
    isPositiveInteger(value.id)
  )
}

function isOptionalContextRefs(value: Record<string, unknown>): boolean {
  return value.contextRefs === undefined ||
    (Array.isArray(value.contextRefs) && value.contextRefs.every(isContextRef))
}

export function isAgentSession(value: unknown): value is AgentSession {
  return (
    isRecord(value) &&
    isPositiveInteger(value.id) &&
    isString(value.title) &&
    isOptionalContextRefs(value) &&
    isString(value.createdAt) &&
    isString(value.updatedAt)
  )
}

function isMessageRole(value: unknown): value is Schemas['MessageRole'] {
  return value === 'USER' || value === 'ASSISTANT'
}

function isAgentMessage(value: unknown): value is Schemas['AgentMessage'] {
  return (
    isRecord(value) &&
    isPositiveInteger(value.id) &&
    isPositiveInteger(value.sessionId) &&
    isMessageRole(value.role) &&
    isString(value.content) &&
    (value.runId === undefined || value.runId === null || isPositiveInteger(value.runId)) &&
    (value.contextRefs === undefined ||
      (Array.isArray(value.contextRefs) && value.contextRefs.every(isContextRef))) &&
    isString(value.createdAt)
  )
}

function isAgentRunStatus(value: unknown): value is Schemas['AgentRunStatus'] {
  return (
    value === 'RUNNING' ||
    value === 'WAITING_APPROVAL' ||
    value === 'SUCCEEDED' ||
    value === 'FAILED' ||
    value === 'CANCELLED' ||
    value === 'TIMEOUT'
  )
}

export function isAgentRunSummary(value: unknown): value is AgentRunSummary {
  return (
    isRecord(value) &&
    isPositiveInteger(value.id) &&
    isPositiveInteger(value.sessionId) &&
    isAgentRunStatus(value.status) &&
    (value.skillId === undefined || value.skillId === null || isPositiveInteger(value.skillId)) &&
    isString(value.startedAt) &&
    (value.endedAt === undefined || value.endedAt === null || isString(value.endedAt)) &&
    (value.errorCode === undefined || value.errorCode === null || isString(value.errorCode)) &&
    (value.errorMessage === undefined || value.errorMessage === null || isString(value.errorMessage))
  )
}

function isToolName(value: unknown): value is Schemas['ToolName'] {
  return (
    value === 'query_workbench' ||
    value === 'analyze_event' ||
    value === 'summarize_conversation' ||
    value === 'draft_reply' ||
    value === 'create_question' ||
    value === 'create_task'
  )
}

function isSummaryProgress(value: unknown): value is Schemas['SummaryProgress'] {
  return (
    isRecord(value) &&
    hasOnlyKeys(value, ['toolCallId', 'phase', 'readCount', 'processedCount', 'totalCount', 'completedBatches', 'totalBatches']) &&
    isPositiveInteger(value.toolCallId) &&
    (value.phase === 'READ' || value.phase === 'MAP' || value.phase === 'REDUCE' || value.phase === 'FINAL') &&
    isNonNegativeInteger(value.readCount) &&
    isNonNegativeInteger(value.processedCount) &&
    (value.totalCount === undefined || isNonNegativeInteger(value.totalCount)) &&
    (value.completedBatches === undefined || isNonNegativeInteger(value.completedBatches)) &&
    (value.totalBatches === undefined || isNonNegativeInteger(value.totalBatches))
  )
}

function isSummaryCoverage(value: unknown): value is Schemas['SummaryCoverage'] {
  return (
    isRecord(value) &&
    hasOnlyKeys(value, ['scope', 'fromInclusive', 'toExclusive', 'state', 'readCount', 'processedCount', 'totalCount', 'reason']) &&
    (value.scope === 'DATE_RANGE' || value.scope === 'SELECTED' || value.scope === 'ALL') &&
    (value.fromInclusive === undefined || isString(value.fromInclusive)) &&
    (value.toExclusive === undefined || isString(value.toExclusive)) &&
    (value.state === 'COMPLETE' || value.state === 'PARTIAL' || value.state === 'EMPTY') &&
    isNonNegativeInteger(value.readCount) &&
    isNonNegativeInteger(value.processedCount) &&
    (value.totalCount === undefined || isNonNegativeInteger(value.totalCount)) &&
    (value.reason === undefined || isString(value.reason))
  )
}

function isToolCallStatus(value: unknown): value is Schemas['ToolCallStatus'] {
  return (
    value === 'PROPOSED' ||
    value === 'PENDING_APPROVAL' ||
    value === 'APPROVED' ||
    value === 'REJECTED' ||
    value === 'EXECUTING' ||
    value === 'SUCCEEDED' ||
    value === 'FAILED' ||
    value === 'CANCELLED'
  )
}

function isToolReference(value: unknown): value is Schemas['ToolReference'] {
  return (
    isRecord(value) &&
    hasOnlyKeys(value, ['eventId', 'type', 'id', 'code']) &&
    (value.eventId === undefined || isPositiveInteger(value.eventId)) &&
    (value.type === 'EVENT' ||
      value.type === 'QUESTION' ||
      value.type === 'TASK' ||
      value.type === 'CONVERSATION' ||
      value.type === 'MESSAGE') &&
    isPositiveInteger(value.id) &&
    isString(value.code)
  )
}

function isAgentToolCall(value: unknown): value is Schemas['AgentToolCall'] {
  return (
    isRecord(value) &&
    hasOnlyKeys(value, [
      'id',
      'toolName',
      'status',
      'readOnly',
      'argumentsSummary',
      'resultSummary',
      'approvalId',
      'expiresAt',
      'startedAt',
      'endedAt',
      'changedFields',
    ]) &&
    isPositiveInteger(value.id) &&
    isToolName(value.toolName) &&
    isToolCallStatus(value.status) &&
    isBoolean(value.readOnly) &&
    isString(value.argumentsSummary) &&
    isString(value.resultSummary) &&
    (value.approvalId === null || isPositiveInteger(value.approvalId)) &&
    (value.expiresAt === null || isString(value.expiresAt)) &&
    (value.startedAt === null || isString(value.startedAt)) &&
    (value.endedAt === null || isString(value.endedAt)) &&
    (value.changedFields === undefined || (Array.isArray(value.changedFields) && value.changedFields.every(isString)))
  )
}

type TraceEnvelope = {
  runId: number
  seq: number
  createdAt: string
  type: string
  payload: Record<string, unknown>
}

function isAnswerItem(value: unknown): value is AnswerItem {
  if (!isRecord(value) || !hasOnlyKeys(value, ['event', 'sources'])) return false
  const event = value.event
  if (!isRecord(event) || !hasOnlyKeys(event, ['type', 'id', 'code']) ||
    event.type !== 'EVENT' || !isPositiveInteger(event.id) || !isString(event.code) ||
    !event.code.trim() || !Array.isArray(value.sources) || !value.sources.length) return false
  return value.sources.every(source => isRecord(source) && hasOnlyKeys(source, ['ref', 'label']) &&
    isString(source.label) && Boolean(source.label.trim()) && isToolReference(source.ref) &&
    (source.ref.eventId === undefined || source.ref.eventId === event.id) &&
    (source.ref.type !== 'EVENT' || source.ref.id === event.id))
}

function isTraceEnvelope(value: unknown, type: string): value is TraceEnvelope {
  return (
    isRecord(value) &&
    hasOnlyKeys(value, ['runId', 'seq', 'createdAt', 'type', 'payload']) &&
    isPositiveInteger(value.runId) &&
    isPositiveInteger(value.seq) &&
    isString(value.createdAt) &&
    value.type === type &&
    isRecord(value.payload)
  )
}

function isErrorCode(value: unknown): value is Schemas['ErrorCode'] {
  return (
    value === 'BAD_REQUEST' ||
    value === 'VALIDATION_ERROR' ||
    value === 'UNAUTHORIZED' ||
    value === 'TOKEN_EXPIRED' ||
    value === 'AUTH_ACCOUNT_DISABLED' ||
    value === 'FORBIDDEN' ||
    value === 'NOT_FOUND' ||
    value === 'CONFLICT' ||
    value === 'APPROVAL_ALREADY_DECIDED' ||
    value === 'AGENT_RUN_ACTIVE' ||
    value === 'RATE_LIMITED' ||
    value === 'AGENT_BUSY' ||
    value === 'INTERNAL_ERROR' ||
    value === 'LLM_UPSTREAM_ERROR'
  )
}

function isApprovalDecision(value: unknown): value is Schemas['ApprovalDecision'] {
  return value === 'APPROVED' || value === 'REJECTED'
}

/** Runtime validation for the complete, public Agent trace-event union. */
export function isAgentTraceEvent(value: unknown): value is AgentTraceEvent {
  if (!isRecord(value) || !isString(value.type)) return false

  switch (value.type) {
    case 'run_started': {
      if (!isTraceEnvelope(value, value.type) || !hasOnlyKeys(value.payload, ['runId', 'sessionId'])) {
        return false
      }
      return (
        isPositiveInteger(value.payload.runId) &&
        value.payload.runId === value.runId &&
        isPositiveInteger(value.payload.sessionId)
      )
    }
    case 'status': {
      if (!isTraceEnvelope(value, value.type) || !hasOnlyKeys(value.payload, ['status', 'message', 'progress'])) {
        return false
      }
      return (
        isString(value.payload.status) &&
        (value.payload.message === undefined || isString(value.payload.message)) &&
        (value.payload.progress === undefined || isSummaryProgress(value.payload.progress))
      )
    }
    case 'text_delta': {
      return (
        isTraceEnvelope(value, value.type) &&
        hasOnlyKeys(value.payload, ['delta']) &&
        isString(value.payload.delta)
      )
    }
    case 'text': {
      return (
        isTraceEnvelope(value, value.type) &&
        hasOnlyKeys(value.payload, ['text', 'messageId']) &&
        isString(value.payload.text) &&
        (value.payload.messageId === undefined || isPositiveInteger(value.payload.messageId))
      )
    }
    case 'tool_call': {
      return (
        isTraceEnvelope(value, value.type) &&
        hasOnlyKeys(value.payload, ['toolCallId', 'toolName', 'readOnly', 'argumentsSummary']) &&
        isPositiveInteger(value.payload.toolCallId) &&
        isToolName(value.payload.toolName) &&
        isBoolean(value.payload.readOnly) &&
        isString(value.payload.argumentsSummary)
      )
    }
    case 'tool_result': {
      return (
        isTraceEnvelope(value, value.type) &&
        hasOnlyKeys(value.payload, ['toolCallId', 'toolName', 'status', 'resultSummary', 'refs', 'coverage']) &&
        isPositiveInteger(value.payload.toolCallId) &&
        isToolName(value.payload.toolName) &&
        isToolCallStatus(value.payload.status) &&
        isString(value.payload.resultSummary) &&
        (value.payload.refs === undefined ||
          (Array.isArray(value.payload.refs) && value.payload.refs.every(isToolReference))) &&
        (value.payload.coverage === undefined || isSummaryCoverage(value.payload.coverage))
      )
    }
    case 'approval_required': {
      return (
        isTraceEnvelope(value, value.type) &&
        hasOnlyKeys(value.payload, ['approvalId', 'toolCallId', 'toolName', 'summary', 'expiresAt']) &&
        isPositiveInteger(value.payload.approvalId) &&
        isPositiveInteger(value.payload.toolCallId) &&
        (value.payload.toolName === 'create_question' || value.payload.toolName === 'create_task') &&
        isString(value.payload.summary) &&
        isString(value.payload.expiresAt)
      )
    }
    case 'approval_decided': {
      return (
        isTraceEnvelope(value, value.type) &&
        hasOnlyKeys(value.payload, ['approvalId', 'decision', 'toolStatus']) &&
        isPositiveInteger(value.payload.approvalId) &&
        isApprovalDecision(value.payload.decision) &&
        isToolCallStatus(value.payload.toolStatus)
      )
    }
    case 'error': {
      return (
        isTraceEnvelope(value, value.type) &&
        hasOnlyKeys(value.payload, ['code', 'message', 'retryable']) &&
        isErrorCode(value.payload.code) &&
        isString(value.payload.message) &&
        isBoolean(value.payload.retryable)
      )
    }
    case 'run_finished': {
      return (
        isTraceEnvelope(value, value.type) &&
        hasOnlyKeys(value.payload, ['status', 'messageId', 'errorCode', 'answerItems']) &&
        (value.payload.status === 'SUCCEEDED' ||
          value.payload.status === 'FAILED' ||
          value.payload.status === 'CANCELLED' ||
          value.payload.status === 'TIMEOUT') &&
        (value.payload.messageId === undefined || isPositiveInteger(value.payload.messageId)) &&
        (value.payload.errorCode === undefined || isErrorCode(value.payload.errorCode)) &&
        (value.payload.answerItems === undefined || (
          value.payload.status === 'SUCCEEDED' && Array.isArray(value.payload.answerItems) &&
          value.payload.answerItems.every(isAnswerItem)
        ))
      )
    }
    default:
      return false
  }
}

/** Preserve the terminal frame and its sequence when only the optional selection is invalid. */
export function readAgentTraceEvent(value: unknown): AgentTraceEvent | undefined {
  if (isAgentTraceEvent(value)) return value
  if (!isRecord(value) || value.type !== 'run_finished' || !isRecord(value.payload) ||
    !Object.prototype.hasOwnProperty.call(value.payload, 'answerItems')) return undefined
  const payload = { ...value.payload }
  delete payload.answerItems
  const legacy = { ...value, payload }
  return isAgentTraceEvent(legacy) ? legacy : undefined
}

export function finalAnswerItems(detail: AgentRunDetail): AnswerItem[] | undefined {
  if (detail.run.status !== 'SUCCEEDED') return undefined
  const terminal = detail.traceEvents
    .filter((event): event is Schemas['RunFinishedEvent'] =>
      event.type === 'run_finished' && event.runId === detail.run.id)
    .sort((a, b) => b.seq - a.seq)[0]
  if (terminal?.payload.status !== 'SUCCEEDED' || terminal.payload.answerItems === undefined) return undefined
  const picked = new Map<number, AnswerItem>()
  for (const { event, sources } of terminal.payload.answerItems) {
    const item = picked.get(event.id) ?? { event, sources: [] }
    for (const source of sources) {
      if (!item.sources.some(({ ref }) => ref.type === source.ref.type && ref.id === source.ref.id))
        item.sources.push(source)
    }
    picked.set(event.id, item)
  }
  return [...picked.values()]
}

export function isAgentSessionPage(value: unknown): value is AgentSessionPage {
  return (
    isRecord(value) &&
    Array.isArray(value.items) &&
    value.items.every(isAgentSession) &&
    isPositiveInteger(value.page) &&
    isPositiveInteger(value.pageSize) &&
    isNonNegativeInteger(value.total)
  )
}

function isCandidate(value: unknown): value is AgentCandidate {
  return (
    isRecord(value) &&
    hasOnlyKeys(value, ['type', 'id', 'code', 'label', 'eventId', 'conversationId', 'conversationName', 'senderName', 'sentAt']) &&
    (value.type === 'EVENT' || value.type === 'QUESTION' || value.type === 'MESSAGE') &&
    isPositiveInteger(value.id) &&
    isString(value.code) &&
    isString(value.label) &&
    (value.eventId === undefined || isPositiveInteger(value.eventId)) &&
    (value.conversationId === undefined || isPositiveInteger(value.conversationId)) &&
    (value.conversationName === undefined || isString(value.conversationName)) &&
    (value.senderName === undefined || isString(value.senderName)) &&
    (value.sentAt === undefined || isString(value.sentAt))
  )
}

export function isCandidatePage(value: unknown): value is CandidatePage {
  return (
    isRecord(value) &&
    isPositiveInteger(value.page) &&
    isPositiveInteger(value.pageSize) &&
    isNonNegativeInteger(value.total) &&
    Array.isArray(value.items) &&
    value.items.every(isCandidate)
  )
}

function isEventOverview(value: unknown): value is EventOverview {
  return (
    isRecord(value) &&
    isPositiveInteger(value.eventId) &&
    isString(value.code) &&
    isString(value.title) &&
    (value.conversationName === undefined || isString(value.conversationName)) &&
    isString(value.ownerName) &&
    isString(value.progressSummary) &&
    isString(value.nextStep) &&
    isString(value.updatedAt) &&
    isNonNegativeInteger(value.questionCount) &&
    isNonNegativeInteger(value.replyCount) &&
    isNonNegativeInteger(value.taskCount) &&
    isNonNegativeInteger(value.completedTaskCount) &&
    Array.isArray(value.awaitingReply) &&
    value.awaitingReply.every(
      (item) => isRecord(item) && isPositiveInteger(item.id) && isString(item.title),
    )
  )
}

function isEventOverviewList(value: unknown): value is EventOverview[] {
  return Array.isArray(value) && value.every(isEventOverview)
}

export function isAgentSessionDetail(value: unknown): value is AgentSessionDetail {
  if (!isRecord(value)) return false
  const session = value.session
  if (
    !isAgentSession(session) ||
    (value.nextBeforeMessageId !== null && !isPositiveInteger(value.nextBeforeMessageId)) ||
    !Array.isArray(value.messages) ||
    !Array.isArray(value.runs)
  ) {
    return false
  }

  return (
    value.messages.every(
      (message) => isAgentMessage(message) && message.sessionId === session.id,
    ) &&
    value.runs.every((run) => isAgentRunSummary(run) && run.sessionId === session.id)
  )
}

export function isAgentRunDetail(value: unknown): value is AgentRunDetail {
  if (!isRecord(value)) return false
  const run = value.run
  if (
    !isAgentRunSummary(run) ||
    !Array.isArray(value.traceEvents) ||
    !Array.isArray(value.toolCalls)
  ) {
    return false
  }

  return (
    value.traceEvents.every(
      (event) => isAgentTraceEvent(event) && event.runId === run.id,
    ) && value.toolCalls.every(isAgentToolCall)
  )
}

export function isRunCreated(value: unknown): value is RunCreated {
  return (
    isRecord(value) &&
    isPositiveInteger(value.runId) &&
    isPositiveInteger(value.userMessageId) &&
    isPositiveInteger(value.sessionId)
  )
}

function isEmptyResponse(value: unknown): value is null {
  return value === null
}

export function sessions(
  token: string,
  page: number | AgentSessionPageQuery = 1,
  signal?: AbortSignal,
): Promise<AgentSessionPage> {
  const params = typeof page === 'number' ? { page } : page
  return request<AgentSessionPage>(
    {
      method: 'GET',
      url: '/agent/sessions',
      headers: authHeaders(token),
      params,
      signal,
    },
    isAgentSessionPage,
  )
}

export function createSession(
  token: string,
  body: CreateAgentSessionRequest,
  signal?: AbortSignal,
): Promise<AgentSession> {
  return request<AgentSession>(
    {
      method: 'POST',
      url: '/agent/sessions',
      headers: authHeaders(token),
      data: body,
      signal,
    },
    isAgentSession,
  )
}

export function session(
  token: string,
  id: number,
  beforeMessageId?: number,
  signal?: AbortSignal,
): Promise<AgentSessionDetail> {
  const params = beforeMessageId === undefined ? undefined : { beforeMessageId }
  return request<AgentSessionDetail>(
    {
      method: 'GET',
      url: `/agent/sessions/${id}`,
      headers: authHeaders(token),
      params,
      signal,
    },
    isAgentSessionDetail,
  )
}

export async function remove(token: string, id: number, signal?: AbortSignal): Promise<void> {
  await request<null>(
    {
      method: 'DELETE',
      url: `/agent/sessions/${id}`,
      headers: authHeaders(token),
      signal,
    },
    isEmptyResponse,
  )
}

export function start(
  token: string,
  sessionId: number,
  body: CreateAgentRunRequest,
  signal?: AbortSignal,
): Promise<RunCreated> {
  return request<RunCreated>(
    {
      method: 'POST',
      url: `/agent/sessions/${sessionId}/runs`,
      headers: authHeaders(token),
      data: body,
      signal,
    },
    isRunCreated,
  )
}

export async function run(token: string, id: number, signal?: AbortSignal): Promise<AgentRunDetail> {
  const raw = await request(
    {
      method: 'GET',
      url: `/agent/runs/${id}`,
      headers: authHeaders(token),
      signal,
    },
    isRecord,
  )
  const detail = { ...raw, traceEvents: Array.isArray(raw.traceEvents)
    ? raw.traceEvents.map(readAgentTraceEvent)
    : raw.traceEvents }
  if (!isAgentRunDetail(detail) || detail.run.id !== id) throw new ApiError(500)
  return detail
}

export function cancel(token: string, runId: number, signal?: AbortSignal): Promise<AgentRunSummary> {
  return request<AgentRunSummary>(
    {
      method: 'POST',
      url: `/agent/runs/${runId}/cancel`,
      headers: authHeaders(token),
      signal,
    },
    isAgentRunSummary,
  )
}

export function active(token: string, signal?: AbortSignal): Promise<AgentRunSummary | null> {
  return request<AgentRunSummary | null>(
    {
      method: 'GET',
      url: '/agent/runs/active',
      headers: authHeaders(token),
      signal,
    },
    (value): value is AgentRunSummary | null => value === null || isAgentRunSummary(value),
  )
}

export function candidates(
  token: string,
  params: MessageCandidateQuery,
  signal?: AbortSignal,
): Promise<CandidatePage> {
  return request<CandidatePage>(
    {
      method: 'GET',
      url: '/messages/candidates',
      headers: authHeaders(token),
      params,
      signal,
    },
    isCandidatePage,
  )
}

// Workbench serializes unused optional fields as null. Strip only those
// fields on this response before applying the shared strict candidate guard.
function normalizeWorkbenchPage(value: unknown): value is CandidatePage {
  if (!isRecord(value) || !Array.isArray(value.items)) return false
  for (const item of value.items) {
    if (!isRecord(item) || (item.type !== 'EVENT' && item.type !== 'QUESTION')) return false
    for (const key of ['eventId', 'conversationId', 'conversationName', 'senderName', 'sentAt']) {
      if (item[key] === null) delete item[key]
    }
  }
  return isCandidatePage(value)
}

export function workbenchCandidates(
  token: string,
  params: WorkbenchCandidateQuery,
  signal?: AbortSignal,
): Promise<CandidatePage> {
  return request<CandidatePage>(
    {
      method: 'GET',
      url: '/workbench/candidates',
      headers: authHeaders(token),
      params,
      signal,
    },
    normalizeWorkbenchPage,
  )
}

export function eventOverviews(
  token: string,
  eventIds: number[],
  signal?: AbortSignal,
): Promise<EventOverview[]> {
  return request<EventOverview[]>(
    {
      method: 'GET',
      url: '/workbench/events/overviews',
      headers: authHeaders(token),
      params: { eventIds: eventIds.join(',') },
      signal,
    },
    isEventOverviewList,
  )
}

export const agentApi = {
  sessions,
  createSession,
  session,
  remove,
  start,
  run,
  cancel,
  active,
  candidates,
  workbenchCandidates,
  eventOverviews,
}
