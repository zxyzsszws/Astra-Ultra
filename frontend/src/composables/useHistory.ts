import { onScopeDispose, ref, watch, type Ref } from 'vue'
import {
  getMessageContext,
  listMessages,
  type GetMessageContextQuery,
  type ListMessagesQuery,
  type Message,
} from '../api/history'
import { startChatStream, type ChatEvent, type ChatStreamHandle } from '../sse/chat'
import { ApiError } from '../api/client'

type Source<T> = T | Ref<T> | (() => T)

function readSource<T>(source: Source<T>): T {
  if (typeof source === 'function') return (source as () => T)()
  if (typeof source === 'object' && source !== null && 'value' in source) return source.value as T
  return source as T
}

export interface UseHistoryOptions {
  token: Source<string>
  pageSize?: number
  autoStart?: boolean
  onUpdated?: (conversationId?: number) => void
  onForbidden?: (scope: 'stream' | 'conversation') => void
}

export interface HistoryState {
  messages: Ref<Message[]>
  loading: Ref<boolean>
  loadingOlder: Ref<boolean>
  loadingNewer: Ref<boolean>
  hasOlder: Ref<boolean>
  hasNewer: Ref<boolean>
  connected: Ref<boolean>
  error: Ref<string>
  load: () => Promise<void>
  loadInitial: () => Promise<void>
  loadOlder: () => Promise<void>
  loadNewer: () => Promise<void>
  locate: (messageId: number, query?: GetMessageContextQuery) => Promise<Message | undefined>
  append: (message: Message) => void
  start: () => void
  stop: () => void
}

const defaultPageSize = 30

function validConversationId(value: number): boolean {
  return Number.isSafeInteger(value) && value > 0
}

function sortAndDeduplicate(rows: Message[]): Message[] {
  const byId = new Map<number, Message>()
  for (const row of rows) byId.set(row.id, row)
  return [...byId.values()].sort((left, right) => left.id - right.id)
}

function largestId(rows: Message[]): number | undefined {
  return rows.reduce<number | undefined>((largest, row) => {
    if (largest === undefined || row.id > largest) return row.id
    return largest
  }, undefined)
}

function smallestId(rows: Message[]): number | undefined {
  return rows.reduce<number | undefined>((smallest, row) => {
    if (smallest === undefined || row.id < smallest) return row.id
    return smallest
  }, undefined)
}

/**
 * Cursor-based message history with a notification-only chat SSE subscription.
 * Only contiguous REST pages advance the cursor. A locally appended send or
 * a message opened by reference may be ahead of messages still in flight.
 */
export function useHistory(conversationId: Source<number>, options: UseHistoryOptions): HistoryState {
  const pageSize = Math.min(100, Math.max(1, options.pageSize ?? defaultPageSize))
  const messages = ref<Message[]>([])
  const loading = ref(false)
  const loadingOlder = ref(false)
  const loadingNewer = ref(false)
  const hasOlder = ref(false)
  const hasNewer = ref(false)
  const connected = ref(false)
  const error = ref('')

  let beforeCursor: number | null = null
  let afterCursor = 0
  let activeGeneration = 0
  let requestEpoch = 0
  let requestController: AbortController | undefined
  let olderController: AbortController | undefined
  let newerController: AbortController | undefined
  let locateController: AbortController | undefined
  let stream: ChatStreamHandle | undefined
  let initialized = false
  let pendingRecovery = false
  let newerQueued = false

  function id(): number {
    return readSource(conversationId)
  }

  function token(): string {
    return readSource(options.token)
  }

  function isCurrent(
    generation: number,
    epoch: number,
    currentId: number,
    currentToken: string,
    signal?: AbortSignal,
  ): boolean {
    return (
      generation === activeGeneration &&
      epoch === requestEpoch &&
      id() === currentId &&
      token() === currentToken &&
      !signal?.aborted
    )
  }

  function isCurrentSession(generation: number, currentId: number, currentToken: string): boolean {
    return generation === activeGeneration && id() === currentId && token() === currentToken
  }

  function abortRequests() {
    requestController?.abort()
    olderController?.abort()
    newerController?.abort()
    locateController?.abort()
    requestController = undefined
    olderController = undefined
    newerController = undefined
    locateController = undefined
  }

  function notifyUpdated(conversationIdForEvent?: number) {
    options.onUpdated?.(conversationIdForEvent)
  }

  function merge(rows: Message[]) {
    const currentId = id()
    messages.value = sortAndDeduplicate([
      ...messages.value,
      ...rows.filter((row) => row.conversationId === currentId),
    ])
  }

  function reset() {
    messages.value = []
    beforeCursor = null
    afterCursor = 0
    loading.value = loadingNewer.value = loadingOlder.value = false
    hasOlder.value = false
    hasNewer.value = false
    initialized = false
    pendingRecovery = false
    newerQueued = false
    error.value = ''
  }

  function deny(scope: 'stream' | 'conversation') {
    stop()
    reset()
    error.value = '当前账号无权查看此会话。'
    options.onForbidden?.(scope)
  }

  function failPage(reason: unknown, message: string) {
    if (reason instanceof ApiError && [403, 404].includes(reason.status)) {
      deny('conversation')
    } else error.value = message
  }

  async function loadInitial(): Promise<void> {
    const currentId = id()
    if (!validConversationId(currentId)) return
    const currentToken = token()
    if (!currentToken) return
    requestEpoch += 1
    abortRequests()
    newerQueued = false
    loadingOlder.value = false
    loadingNewer.value = false
    requestController = new AbortController()
    const { signal } = requestController
    const generation = activeGeneration
    const epoch = requestEpoch
    loading.value = true
    error.value = ''
    try {
      const page = await listMessages(currentToken, currentId, { limit: pageSize }, signal)
      if (!isCurrent(generation, epoch, currentId, currentToken, signal)) return
      if (page.items.some((item) => item.conversationId !== currentId)) throw new Error('Unexpected conversation')
      merge(page.items)
      afterCursor = largestId(page.items.filter((row) => row.conversationId === currentId)) ?? 0
      beforeCursor = page.nextBeforeId ?? messages.value[0]?.id ?? null
      hasOlder.value = page.hasMore && beforeCursor !== null
      hasNewer.value = false
      initialized = true
      if (pendingRecovery) {
        pendingRecovery = false
        void loadNewer()
      }
    } catch (reason) {
      if (isCurrent(generation, epoch, currentId, currentToken, signal)) {
        failPage(reason, '消息加载失败，请稍后重试。')
      }
    } finally {
      if (isCurrent(generation, epoch, currentId, currentToken, signal)) loading.value = false
    }
  }

  async function loadOlder(): Promise<void> {
    const currentId = id()
    if (!validConversationId(currentId) || loadingOlder.value || !hasOlder.value) return
    const cursor = beforeCursor ?? messages.value[0]?.id
    if (cursor === undefined) {
      hasOlder.value = false
      return
    }

    const generation = activeGeneration
    const currentToken = token()
    const epoch = requestEpoch
    const controller = new AbortController()
    olderController?.abort()
    olderController = controller
    loadingOlder.value = true
    try {
      const query: ListMessagesQuery = { beforeId: cursor, limit: pageSize }
      const page = await listMessages(currentToken, currentId, query, controller.signal)
      if (!isCurrent(generation, epoch, currentId, currentToken, controller.signal)) return
      if (page.items.some((item) => item.conversationId !== currentId)) {
        throw new Error('Unexpected conversation')
      }
      merge(page.items)
      const first = smallestId(page.items)
      // A stale/repeated nextBeforeId must not close the older-page affordance
      // when the response itself contains rows before the current cursor.
      const reported = page.nextBeforeId ?? null
      const next =
        (reported !== null && reported < cursor ? reported : undefined) ??
        (first !== undefined && first < cursor ? first : undefined) ??
        null
      if (page.hasMore && next === null) throw new Error('Non-advancing older cursor')
      beforeCursor = next
      hasOlder.value = page.hasMore && next !== null
    } catch (reason) {
      if (isCurrent(generation, epoch, currentId, currentToken, controller.signal)) {
        failPage(reason, '更早消息加载失败，请重试。')
      }
    } finally {
      if (olderController === controller) olderController = undefined
      if (isCurrent(generation, epoch, currentId, currentToken, controller.signal)) loadingOlder.value = false
    }
  }

  async function loadNewer(): Promise<void> {
    const currentId = id()
    if (!validConversationId(currentId)) return
    if (loadingNewer.value) {
      newerQueued = true
      return
    }
    if (!initialized) {
      pendingRecovery = true
      return
    }

    const generation = activeGeneration
    const currentToken = token()
    const epoch = requestEpoch
    const controller = new AbortController()
    newerController?.abort()
    newerController = controller
    loadingNewer.value = true
    try {
      let cursor = afterCursor

      let more = true
      while (more) {
        const query: ListMessagesQuery = { afterId: cursor, limit: pageSize }
        const page = await listMessages(currentToken, currentId, query, controller.signal)
        if (!isCurrent(generation, epoch, currentId, currentToken, controller.signal)) return
        if (page.items.some((item) => item.conversationId !== currentId)) throw new Error('Unexpected conversation')
        merge(page.items)
        const last = largestId(page.items)
        const reported = page.nextAfterId ?? null
        // Prefer the server cursor when it advances, but never let a stale
        // cursor move backwards while rows in this page are still unseen.
        const next =
          (reported !== null && reported > cursor ? reported : undefined) ??
          (last !== undefined && last > cursor ? last : undefined) ??
          cursor
        const advanced = next > cursor
        if (page.hasMore && !advanced) throw new Error('Non-advancing message cursor')
        if (advanced) afterCursor = next
        cursor = next
        more = page.hasMore && advanced
        hasNewer.value = more
        if (!advanced) break
      }
      hasNewer.value = false
      error.value = ''
    } catch (reason) {
      if (isCurrent(generation, epoch, currentId, currentToken, controller.signal)) {
        failPage(reason, '新消息同步失败，请稍后重试。')
      }
    } finally {
      if (newerController === controller) newerController = undefined
      if (isCurrent(generation, epoch, currentId, currentToken, controller.signal)) {
        loadingNewer.value = false
        if (newerQueued) {
          newerQueued = false
          void loadNewer()
        }
      }
    }
  }

  async function locate(messageId: number, query?: GetMessageContextQuery): Promise<Message | undefined> {
    const currentId = id()
    const cached = messages.value.find((row) => row.id === messageId)
    if (cached && cached.conversationId !== currentId) return undefined
    if (!validConversationId(currentId) || !Number.isSafeInteger(messageId) || messageId <= 0)
      return undefined
    const generation = activeGeneration
    const currentToken = token()
    const epoch = requestEpoch
    locateController?.abort()
    const controller = new AbortController()
    locateController = controller
    try {
      const context = await getMessageContext(
        currentToken,
        messageId,
        query ?? { before: 6, after: 6 },
        controller.signal,
      )
      if (
        !isCurrent(generation, epoch, currentId, currentToken, controller.signal) ||
        (context.conversation?.id !== undefined && context.conversation.id !== currentId) ||
        context.anchor.conversationId !== currentId ||
        context.anchor.id !== messageId
      )
        return undefined
      merge([...context.before, context.anchor, ...context.after])
      return context.anchor
    } catch {
      if (isCurrent(generation, epoch, currentId, currentToken, controller.signal)) {
        error.value = '原消息当前不可查看。'
      }
      return undefined
    } finally {
      if (locateController === controller) locateController = undefined
    }
  }

  function append(message: Message) {
    if (message.conversationId !== id()) return
    merge([message])
    hasNewer.value = false
  }

  function handleEvent(event: ChatEvent) {
    const changedConversationId = event.payload.conversationId
    // A notification for any conversation may change the list ordering/summary.
    notifyUpdated(changedConversationId)
    if (changedConversationId === id() && event.type === 'message.created') void loadNewer()
  }

  function start() {
    if (stream || !validConversationId(id())) return
    const currentToken = token()
    if (!currentToken) return
    const currentId = id()
    const generation = activeGeneration
    connected.value = true
    stream = startChatStream(currentToken, {
      onForbidden: () => {
        if (isCurrentSession(generation, currentId, currentToken)) deny('stream')
      },
      onEvent: (event) => {
        if (isCurrentSession(generation, currentId, currentToken)) handleEvent(event)
      },
      onDisconnected: () => {
        if (isCurrentSession(generation, currentId, currentToken)) connected.value = false
      },
      onReconnect: () => {
        if (!isCurrentSession(generation, currentId, currentToken)) return
        connected.value = true
        notifyUpdated()
        void loadNewer()
      },
      onError: () => {
        if (isCurrentSession(generation, currentId, currentToken)) connected.value = false
      },
    }, { sharedKey: 'chat' })
  }

  function stop() {
    activeGeneration += 1
    requestEpoch += 1
    abortRequests()
    stream?.close()
    stream = undefined
    connected.value = false
  }

  watch(
    [id, token],
    () => {
      stop()
      reset()
      if (options.autoStart !== false && token()) {
        start()
        void loadInitial()
      }
    },
    { immediate: true },
  )

  onScopeDispose(stop)

  return {
    messages,
    loading,
    loadingOlder,
    loadingNewer,
    hasOlder,
    hasNewer,
    connected,
    error,
    load: loadInitial,
    loadInitial,
    loadOlder,
    loadNewer,
    locate,
    append,
    start,
    stop,
  }
}
