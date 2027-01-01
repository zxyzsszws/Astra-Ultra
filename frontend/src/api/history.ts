import type { AxiosRequestConfig } from 'axios'
import type { components, operations } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']
export type Message = Schemas['Message']
export type MessagePage = Schemas['MessagePage']
export type MessageContext = Schemas['MessageContext']
export type ListMessagesQuery = NonNullable<operations['listMessages']['parameters']['query']>
export type GetMessageContextQuery = NonNullable<operations['getMessageContext']['parameters']['query']>

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isInteger(value)
}

function isPositiveInteger(value: unknown): value is number {
  return isInteger(value) && value > 0
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isUserBrief(value: unknown): value is Schemas['UserBrief'] {
  return isRecord(value) && isPositiveInteger(value.id) && isString(value.name)
}

function isReplyTo(value: unknown): value is NonNullable<Message['replyTo']> {
  return (
    isRecord(value) &&
    (value.messageId === undefined || isPositiveInteger(value.messageId)) &&
    (value.senderName === undefined || isString(value.senderName)) &&
    (value.contentPreview === undefined || isString(value.contentPreview))
  )
}

/** Runtime guard for a complete message returned by the history/context endpoints. */
export function isMessage(value: unknown): value is Message {
  if (
    !isRecord(value) ||
    !isPositiveInteger(value.id) ||
    !isString(value.code) ||
    !isPositiveInteger(value.conversationId) ||
    !isPositiveInteger(value.senderId) ||
    !isString(value.senderName) ||
    !isString(value.content) ||
    !isString(value.sentAt)
  ) {
    return false
  }

  const validPosition = value.senderPosition === undefined || isString(value.senderPosition)
  const validReply = value.replyTo === undefined || value.replyTo === null || isReplyTo(value.replyTo)
  const validMentions =
    value.mentions === undefined ||
    (Array.isArray(value.mentions) && value.mentions.every(isUserBrief))
  return validPosition && validReply && validMentions
}

function isMessagePage(value: unknown, conversationId?: number): value is MessagePage {
  if (!isRecord(value) || !Array.isArray(value.items) || !value.items.every(isMessage)) {
    return false
  }
  if (typeof value.hasMore !== 'boolean') return false

  // The endpoint is scoped by conversation. Fail closed if a proxy or a
  // malformed response mixes rows from another conversation; otherwise a
  // cursor derived from the foreign row can make the next page skip data.
  if (conversationId !== undefined && !value.items.every((item) => item.conversationId === conversationId)) {
    return false
  }

  const validCursor = (cursor: unknown) =>
    cursor === undefined || cursor === null || isPositiveInteger(cursor)
  return validCursor(value.nextBeforeId) && validCursor(value.nextAfterId)
}

function isConversationSummary(value: unknown): value is Schemas['ConversationSummary'] {
  if (
    !isRecord(value) ||
    !isPositiveInteger(value.id) ||
    !isString(value.code) ||
    (value.type !== 'DIRECT' && value.type !== 'GROUP') ||
    !isString(value.name) ||
    !isInteger(value.memberCount) ||
    typeof value.hasMention !== 'boolean'
  ) {
    return false
  }

  if (value.lastMessage !== null && value.lastMessage !== undefined && !isMessageBrief(value.lastMessage)) {
    return false
  }
  return value.lastMessage === null || value.lastMessage === undefined || isMessageBrief(value.lastMessage)
}

function isMessageBrief(value: unknown): value is Schemas['MessageBrief'] {
  return (
    isRecord(value) &&
    isPositiveInteger(value.id) &&
    isString(value.code) &&
    isPositiveInteger(value.senderId) &&
    isString(value.senderName) &&
    isString(value.contentPreview) &&
    isString(value.sentAt)
  )
}

function isMessageContext(value: unknown): value is MessageContext {
  if (
    isRecord(value) &&
    isConversationSummary(value.conversation) &&
    isMessage(value.anchor) &&
    Array.isArray(value.before) &&
    value.before.every(isMessage) &&
    Array.isArray(value.after) &&
    value.after.every(isMessage)
  ) {
    const conversationId = value.anchor.conversationId
    return (
      value.conversation.id === conversationId &&
      value.before.every((message) => message.conversationId === conversationId) &&
      value.after.every((message) => message.conversationId === conversationId)
    )
  }
  return false
}

function getMessagesConfig(
  token: string,
  conversationId: number,
  query: ListMessagesQuery | undefined,
  signal: AbortSignal | undefined,
): AxiosRequestConfig {
  return {
    method: 'GET',
    url: `/conversations/${conversationId}/messages`,
    headers: authHeaders(token),
    params: query,
    signal,
  }
}

/** Fetches the latest page or one cursor page of visible messages. */
export function listMessages(
  token: string,
  conversationId: number,
  query?: ListMessagesQuery,
  signal?: AbortSignal,
): Promise<MessagePage> {
  return request<MessagePage>(
    getMessagesConfig(token, conversationId, query, signal),
    (value): value is MessagePage => isMessagePage(value, conversationId),
  )
}

/** Fetches a visible anchor with bounded context for source-message定位. */
export function getMessageContext(
  token: string,
  messageId: number,
  query?: GetMessageContextQuery,
  signal?: AbortSignal,
): Promise<MessageContext> {
  return request<MessageContext>(
    {
      method: 'GET',
      url: `/messages/${messageId}`,
      headers: authHeaders(token),
      params: query,
      signal,
    },
    isMessageContext,
  )
}
