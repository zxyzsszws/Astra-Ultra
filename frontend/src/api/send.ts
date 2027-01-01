import type { components } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type Message = Schemas['Message']
export type SendMessageRequest = Schemas['SendMessageRequest']
export type SendMessageResult = Schemas['SendMessageResult']

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isInteger(value)
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isUserBrief(value: unknown): value is Schemas['UserBrief'] {
  return isRecord(value) && isInteger(value.id) && isString(value.name)
}

function isReplyTo(value: unknown): value is NonNullable<Message['replyTo']> {
  if (!isRecord(value)) return false
  return (
    (value.messageId === undefined || isInteger(value.messageId)) &&
    (value.senderName === undefined || isString(value.senderName)) &&
    (value.contentPreview === undefined || isString(value.contentPreview))
  )
}

export function isMessage(value: unknown): value is Message {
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

  const validPosition = value.senderPosition === undefined || isString(value.senderPosition)
  const validReply = value.replyTo === undefined || value.replyTo === null || isReplyTo(value.replyTo)
  const validMentions =
    value.mentions === undefined || (Array.isArray(value.mentions) && value.mentions.every(isUserBrief))
  return validPosition && validReply && validMentions
}

export function isSendMessageResult(value: unknown): value is SendMessageResult {
  return isRecord(value) && typeof value.deduplicated === 'boolean' && isMessage(value.message)
}

export function createIdempotencyKey(): string {
  const uuid = globalThis.crypto?.randomUUID?.()
  const suffix = uuid ?? `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`
  return `astra-message-${suffix}`
}

export function sendMessage(
  token: string,
  conversationId: number,
  payload: SendMessageRequest,
  idempotencyKey?: string,
): Promise<SendMessageResult> {
  const key = idempotencyKey ?? createIdempotencyKey()

  return request<SendMessageResult>(
    {
      method: 'POST',
      url: `/conversations/${conversationId}/messages`,
      headers: {
        ...(authHeaders(token) as Record<string, unknown>),
        'X-Idempotency-Key': key,
      },
      data: payload,
    },
    (value): value is SendMessageResult =>
      isSendMessageResult(value) && value.message.conversationId === conversationId,
  )
}
