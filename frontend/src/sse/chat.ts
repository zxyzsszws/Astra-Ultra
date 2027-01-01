import {
  fetchEventSource,
  type EventSourceMessage,
  type FetchEventSourceInit,
} from '@microsoft/fetch-event-source'
import type { components } from '../api/generated'
import { authHeaders, errorCodeFrom, isRecord, notifyUnauthorized, type ErrorCode } from '../api/client'

type Schemas = components['schemas']
export type ChatEvent = Schemas['ChatEvent']
export type MessageCreatedPayload = Schemas['MessageCreatedPayload']
export type ConversationUpdatedPayload = Schemas['ConversationUpdatedPayload']

export interface ChatStreamHandlers {
  onEvent?: (event: ChatEvent) => void
  onReconnect?: () => void
  onDisconnected?: () => void
  onError?: (error: unknown) => void
  onForbidden?: () => void
}

export interface ChatStreamOptions {
  signal?: AbortSignal
  /** Injected in tests; production uses fetch-event-source. */
  eventSource?: typeof fetchEventSource
  retryDelayMs?: number
  maxRetryDelayMs?: number
}

export interface ChatStreamHandle {
  /** Resolves after cancellation or a terminal authentication/permission failure. */
  done: Promise<void>
  close: () => void
}

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isMessageCreatedPayload(value: unknown): value is MessageCreatedPayload {
  return (
    isRecord(value) &&
    isInteger(value.conversationId) &&
    isInteger(value.messageId) &&
    isInteger(value.senderId) &&
    isString(value.sentAt)
  )
}

function isConversationUpdatedPayload(value: unknown): value is ConversationUpdatedPayload {
  return isRecord(value) && isInteger(value.conversationId) && isString(value.lastMessageAt)
}

/** Parse one event-stream frame. Unsupported events and malformed payloads are ignored. */
export function parseChatEvent(message: Pick<EventSourceMessage, 'event' | 'data'>): ChatEvent | undefined {
  if (!message.event || !message.data) return undefined

  let frame: unknown
  try {
    frame = JSON.parse(message.data) as unknown
  } catch {
    return undefined
  }

  // OpenAPI ChatEvent is the entire JSON data field, not its nested payload.
  if (!isRecord(frame) || frame.type !== message.event) return undefined
  const payload = frame.payload
  if (message.event === 'message.created' && isMessageCreatedPayload(payload)) {
    return { type: 'message.created', payload }
  }
  if (message.event === 'conversation.updated' && isConversationUpdatedPayload(payload)) {
    return { type: 'conversation.updated', payload }
  }
  return undefined
}

class ChatStreamHttpError extends Error {
  constructor(
    readonly status: number,
    readonly code?: ErrorCode,
  ) {
    super(`Chat stream failed with status ${status}`)
    this.name = 'ChatStreamHttpError'
  }
}

function isEventStream(response: Response): boolean {
  const contentType = response.headers.get('content-type')?.toLowerCase() ?? ''
  return contentType.includes('text/event-stream') || contentType === ''
}

/**
 * Opens the authenticated chat notification stream. The stream carries hints only;
 * callers must fetch message history via afterId and deduplicate by message id.
 */
export function startChatStream(
  token: string,
  handlers: ChatStreamHandlers,
  options: ChatStreamOptions = {},
): ChatStreamHandle {
  const source = options.eventSource ?? fetchEventSource
  const initialDelay = Math.max(50, options.retryDelayMs ?? 1_000)
  const maxDelay = Math.max(initialDelay, options.maxRetryDelayMs ?? 30_000)
  let retryCount = 0
  let timer: ReturnType<typeof setTimeout> | undefined
  let controller: AbortController | undefined
  let closed = false
  let everOpened = false
  let resolveDone!: () => void
  const done = new Promise<void>((resolve) => {
    resolveDone = resolve
  })

  const nextDelay = () => {
    const delay = Math.min(maxDelay, initialDelay * 2 ** retryCount)
    retryCount = Math.min(retryCount + 1, 30)
    return delay
  }

  const close = () => {
    if (closed) return
    closed = true
    if (timer !== undefined) clearTimeout(timer)
    controller?.abort()
    if (options.signal) options.signal.removeEventListener('abort', close)
    resolveDone()
  }

  const schedule = () => {
    if (closed || timer !== undefined) return
    timer = setTimeout(() => {
      timer = undefined
      start()
    }, nextDelay())
  }

  // Only the server can restore access. Stop both the library retry and our
  // reconnect timer before notifying the UI. Ignore a late response after logout.
  const terminateIfDenied = (error: unknown) => {
    if (!(error instanceof ChatStreamHttpError) || ![401, 403].includes(error.status)) return false
    if (!closed) {
      close()
      handlers.onError?.(error)
      if (error.status === 401) notifyUnauthorized(token, error.code)
      else handlers.onForbidden?.()
    }
    return true
  }

  const start = () => {
    if (closed) return
    controller = new AbortController()
    let closedByCallback = false
    const init: FetchEventSourceInit = {
      method: 'GET',
      headers: { ...authHeaders(token), Accept: 'text/event-stream' } as Record<string, string>,
      signal: controller.signal,
      openWhenHidden: true,
      async onopen(response) {
        if (closed) return
        if (response.status === 401) {
          const body = await response.json().catch(() => undefined)
          throw new ChatStreamHttpError(401, errorCodeFrom(body))
        }
        if (!response.ok || !isEventStream(response)) throw new ChatStreamHttpError(response.status)
        const reconnect = everOpened
        everOpened = true
        retryCount = 0
        if (reconnect) handlers.onReconnect?.()
      },
      onmessage(message) {
        if (closed) return
        const event = parseChatEvent(message)
        if (event) handlers.onEvent?.(event)
      },
      onclose() {
        closedByCallback = true
        if (!closed) {
          handlers.onDisconnected?.()
          schedule()
        }
      },
      onerror(error) {
        if (terminateIfDenied(error)) throw error
        if (closed) return
        handlers.onError?.(error)
        return nextDelay()
      },
    }

    void source('/api/chat/stream', init)
      .then(() => {
        // fetch-event-source resolves after onclose. The guard prevents a second
        // timer when the onclose callback already scheduled the reconnect.
        if (!closed && !closedByCallback) {
          handlers.onDisconnected?.()
          schedule()
        }
      })
      .catch((error: unknown) => {
        if (!closed && !terminateIfDenied(error)) {
          handlers.onError?.(error)
          schedule()
        }
      })
  }

  if (options.signal?.aborted) {
    close()
  } else {
    options.signal?.addEventListener('abort', close, { once: true })
    start()
  }

  return { done, close }
}
