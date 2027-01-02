import { authHeaders, request, isRecord } from './client'
import type { components, operations } from './generated'

type S = components['schemas']
type Questions = S['ConversationQuestionPage']
export const questionLabels = {
  UNCLAIMED: '待认领',
  OPEN: '待回复',
  REPLIED: '已回复 · 待确认',
  CONFIRMED: '已确认收到',
  RESOLVED: '已解决',
  REOPENED: '重新处理中',
  PARTIAL: '部分恢复 · 待验证',
} satisfies Record<S['QuestionStatus'], string>

export function listConversationQuestions(
  token: string,
  conversationId: number,
  params: operations['listConversationQuestions']['parameters']['query'],
  signal: AbortSignal,
) {
  return request<Questions>(
    {
      url: `/workbench/conversations/${conversationId}/questions`,
      params,
      signal,
      headers: authHeaders(token),
    },
    (data): data is Questions =>
      isRecord(data) &&
      Number.isSafeInteger(data.page) &&
      Number.isSafeInteger(data.pageSize) &&
      Number.isSafeInteger(data.total) &&
      Array.isArray(data.items) &&
      data.items.every(
        (item) =>
          isRecord(item) &&
          Number.isSafeInteger(item.id) &&
          typeof item.title === 'string' &&
          typeof item.code === 'string' &&
          typeof item.status === 'string' &&
          Object.prototype.hasOwnProperty.call(questionLabels, item.status) &&
          (item.eventId === null || Number.isSafeInteger(item.eventId)) &&
          Array.isArray(item.replyMessageIds) &&
          item.replyMessageIds.every(Number.isSafeInteger),
      ),
  )
}

type Path = operations['getWorkbenchItem']['parameters']['path']
type Detail = S['WorkbenchDetail']
const numberId = (value: unknown) => Number.isSafeInteger(value) && Number(value) > 0
const ids = (value: unknown) => Array.isArray(value) && value.every(numberId)
const brief = (value: unknown) => isRecord(value) && numberId(value.id) && typeof value.name === 'string'
const nullableString = (value: unknown) => value === null || typeof value === 'string'
const status = (value: unknown): value is S['QuestionStatus'] =>
  typeof value === 'string' && Object.prototype.hasOwnProperty.call(questionLabels, value)

function todo(value: unknown): value is S['PersonalTodo'] {
  return (
    isRecord(value) &&
    numberId(value.id) &&
    numberId(value.userId) &&
    numberId(value.taskId) &&
    typeof value.text === 'string' &&
    nullableString(value.dueDate) &&
    typeof value.createdAt === 'string' &&
    typeof value.updatedAt === 'string'
  )
}
function question(value: unknown) {
  return (
    isRecord(value) &&
    numberId(value.id) &&
    typeof value.code === 'string' &&
    (value.eventId === null || numberId(value.eventId)) &&
    (value.eventCode === null || typeof value.eventCode === 'string') &&
    typeof value.title === 'string' &&
    typeof value.questionText === 'string' &&
    brief(value.askedBy) &&
    typeof value.askedAt === 'string' &&
    (value.assignee == null || brief(value.assignee)) &&
    status(value.status) &&
    typeof value.kind === 'string' &&
    typeof value.topic === 'string' &&
    ids(value.sourceMessageIds) &&
    Array.isArray(value.replies) &&
    value.replies.every(
      (reply) =>
        isRecord(reply) &&
        numberId(reply.id) &&
        numberId(reply.messageId) &&
        brief(reply.repliedBy) &&
        typeof reply.content === 'string' &&
        typeof reply.createdAt === 'string',
    )
  )
}
function isDetail(data: unknown, path: Path): data is Detail {
  if (
    !isRecord(data) ||
    data.itemId !== path.itemId ||
    data.itemType !== path.itemType ||
    (data.eventId !== null && !numberId(data.eventId)) ||
    typeof data.code !== 'string' ||
    typeof data.title !== 'string' ||
    (data.state !== undefined && typeof data.state !== 'string') ||
    (data.updatedAt !== undefined && typeof data.updatedAt !== 'string') ||
    typeof data.nextStep !== 'string' ||
    typeof data.ownerName !== 'string' ||
    typeof data.related !== 'boolean' ||
    !Array.isArray(data.pendingTags) ||
    !data.pendingTags.every((tag) => typeof tag === 'string') ||
    !isRecord(data.progress) ||
    typeof data.progress.summary !== 'string' ||
    nullableString(data.progress.evidenceTime) === false ||
    !ids(data.progress.messageIds) ||
    !Array.isArray(data.sources) ||
    !data.sources.every(
      (s) => isRecord(s) && numberId(s.id) && typeof s.code === 'string' && numberId(s.conversationId),
    ) ||
    !Array.isArray(data.questions) ||
    !data.questions.every(question) ||
    !Array.isArray(data.tasks) ||
    !Array.isArray(data.evidence)
  )
    return false
  if (path.itemType === 'question')
    return (
      data.questions.length === 1 &&
      data.questions[0].id === path.itemId &&
      !data.tasks.length &&
      !data.evidence.length
    )
  return (
    data.eventId === path.itemId &&
    data.tasks.every(
      (task) =>
        isRecord(task) &&
        numberId(task.id) &&
        task.eventId === path.itemId &&
        typeof task.code === 'string' &&
        (task.status === 'ASSIGNED' || task.status === 'COMPLETED' || task.status === 'UNCONFIRMED') &&
        typeof task.text === 'string' &&
        typeof task.dueText === 'string' &&
        ids(task.sourceMessageIds) &&
        (task.owner == null || brief(task.owner)) &&
        (task.personalTodo == null || todo(task.personalTodo)),
    ) &&
    data.evidence.every(
      (e) =>
        isRecord(e) &&
        numberId(e.id) &&
        numberId(e.messageId) &&
        numberId(e.conversationId) &&
        numberId(e.senderId) &&
        typeof e.messageCode === 'string' &&
        typeof e.conversationName === 'string' &&
        typeof e.senderName === 'string' &&
        typeof e.sentAt === 'string' &&
        typeof e.summary === 'string' &&
        typeof e.stage === 'string' &&
        typeof e.kind === 'string' &&
        (e.useType === 'NORMAL' || e.useType === 'CONTEXT_ONLY'),
    )
  )
}
export function getWorkbenchItem(token: string, path: Path, signal: AbortSignal) {
  return request<Detail>(
    { url: `/workbench/items/${path.itemType}/${path.itemId}`, headers: authHeaders(token), signal },
    (data): data is Detail => isDetail(data, path),
  )
}
