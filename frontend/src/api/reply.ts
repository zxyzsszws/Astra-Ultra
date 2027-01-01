import type { AxiosRequestConfig } from 'axios'
import type { components } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type WorkbenchReplyRequest = Schemas['WorkbenchReplyRequest']
export type WorkbenchReplyResult = Schemas['WorkbenchReplyResult']
export type WorkbenchReplyMessage = Schemas['Message']

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isQuestionStatus(value: unknown): value is Schemas['QuestionStatus'] {
  return (
    value === 'UNCLAIMED' ||
    value === 'OPEN' ||
    value === 'REPLIED' ||
    value === 'CONFIRMED' ||
    value === 'RESOLVED' ||
    value === 'REOPENED' ||
    value === 'PARTIAL'
  )
}

function isUserBrief(value: unknown): value is Schemas['UserBrief'] {
  return isRecord(value) && isInteger(value.id) && isString(value.name)
}

function isReplyTo(value: unknown): value is NonNullable<WorkbenchReplyMessage['replyTo']> {
  return (
    isRecord(value) &&
    (value.messageId === undefined || isInteger(value.messageId)) &&
    (value.senderName === undefined || isString(value.senderName)) &&
    (value.contentPreview === undefined || isString(value.contentPreview))
  )
}

function isMessage(value: unknown): value is WorkbenchReplyMessage {
  if (
    !isRecord(value) ||
    !isInteger(value.id) ||
    !isString(value.code) ||
    !isInteger(value.conversationId) ||
    !isInteger(value.senderId) ||
    !isString(value.senderName) ||
    !isString(value.content) ||
    !isString(value.sentAt)
  ) {
    return false
  }

  return (
    (value.senderPosition === undefined || isString(value.senderPosition)) &&
    (value.replyTo === undefined || value.replyTo === null || isReplyTo(value.replyTo)) &&
    (value.mentions === undefined || (Array.isArray(value.mentions) && value.mentions.every(isUserBrief)))
  )
}

function isQuestionRef(value: unknown): value is Schemas['QuestionRef'] {
  return (
    isRecord(value) &&
    isInteger(value.id) &&
    isString(value.code) &&
    isString(value.title) &&
    isQuestionStatus(value.status) &&
    (value.eventId === null || isInteger(value.eventId))
  )
}

export function isWorkbenchReplyResult(value: unknown): value is WorkbenchReplyResult {
  return (
    isRecord(value) &&
    typeof value.deduplicated === 'boolean' &&
    isMessage(value.message) &&
    (value.question === undefined || isQuestionRef(value.question))
  )
}

export function createReplyIdempotencyKey(): string {
  const uuid = globalThis.crypto?.randomUUID?.()
  const suffix = uuid ?? `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`
  return `astra-workbench-reply-${suffix}`
}

export function replyInWorkbench(
  token: string,
  payload: WorkbenchReplyRequest,
  idempotencyKey?: string,
): Promise<WorkbenchReplyResult> {
  const key = idempotencyKey ?? createReplyIdempotencyKey()
  const headers = {
    ...(authHeaders(token) as Record<string, string>),
    'X-Idempotency-Key': key,
  } satisfies AxiosRequestConfig['headers']

  return request<WorkbenchReplyResult>(
    {
      method: 'POST',
      url: '/workbench/replies',
      headers,
      data: payload,
    },
    (value): value is WorkbenchReplyResult =>
      isWorkbenchReplyResult(value) &&
      value.message.conversationId === payload.targetConversationId &&
      (!value.question || value.question.id === payload.questionId),
  )
}
