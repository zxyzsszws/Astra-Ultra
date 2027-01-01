import { request, isRecord, isUserSummary, authHeaders } from './client'
import type { components, operations } from './generated'

type Detail = components['schemas']['ConversationDetail']
export function isConversationDetail(value: unknown): value is Detail {
  return (
    isRecord(value) &&
    Number.isSafeInteger(value.id) &&
    (value.type === 'DIRECT' || value.type === 'GROUP') &&
    typeof value.code === 'string' &&
    typeof value.name === 'string' &&
    typeof value.visibleMessageCount === 'number' &&
    Number.isSafeInteger(value.visibleMessageCount) &&
    value.visibleMessageCount >= 0 &&
    Array.isArray(value.members) &&
    value.members.every(isUserSummary)
  )
}
export function conversationDetail(
  token: string,
  id: operations['getConversation']['parameters']['path']['conversationId'],
  signal: AbortSignal,
) {
  return request<Detail>(
    { url: `/conversations/${id}`, headers: authHeaders(token), signal },
    (value): value is Detail => isConversationDetail(value) && value.id === id,
  )
}
