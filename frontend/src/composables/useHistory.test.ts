import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { effectScope, ref } from 'vue'
import { useHistory } from './useHistory'
import {
  getMessageContext,
  listMessages,
  type Message,
  type MessageContext,
  type MessagePage,
} from '../api/history'
import { startChatStream } from '../sse/chat'
import { ApiError } from '../api/client'

vi.mock('../api/history', () => ({ listMessages: vi.fn(), getMessageContext: vi.fn() }))
vi.mock('../sse/chat', () => ({ startChatStream: vi.fn() }))
const row = (id: number) =>
  ({
    id,
    code: 'M' + id,
    conversationId: 4,
    senderId: 7,
    senderName: '值班员',
    content: '进展' + id,
    sentAt: '2026-12-28T10:00:00Z',
  }) satisfies Message
const page = (ids: number[], hasMore = false) =>
  ({ items: ids.map(row), hasMore, nextAfterId: ids[ids.length - 1] ?? null }) satisfies MessagePage
const list = vi.mocked(listMessages)
const stream = vi.mocked(startChatStream)
let scope = effectScope()
beforeEach(() => {
  vi.resetAllMocks()
  scope = effectScope()
  stream.mockReturnValue({ close: vi.fn(), done: Promise.resolve() })
})
afterEach(() => scope.stop())

it('clears cached history and cancels recovery on a permission denial', async () => {
  const denied = vi.fn()
  list.mockResolvedValueOnce(page([11])).mockRejectedValueOnce(new ApiError(403, 'FORBIDDEN'))
  const h = scope.run(() => useHistory(4, { token:'test',onForbidden:denied }))!
  await vi.waitFor(()=>expect(h.messages.value.length).toBe(1))
  await h.loadNewer()
  expect(denied).toHaveBeenCalledOnce()
  expect(h.messages.value).toEqual([])
  expect(stream.mock.results[0].value.close).toHaveBeenCalledOnce()
  expect(h.connected.value).toBe(false)
})

it('terminates the room when history becomes hidden as a 404', async () => {
  const denied = vi.fn()
  list.mockResolvedValueOnce(page([11])).mockRejectedValueOnce(new ApiError(404, 'NOT_FOUND'))
  const h = scope.run(() => useHistory(4, { token: 'test', onForbidden: denied }))!
  await vi.waitFor(() => expect(h.messages.value.length).toBe(1))

  await h.loadNewer()

  expect(denied).toHaveBeenCalledWith('conversation')
  expect(h.messages.value).toEqual([])
  expect(h.connected.value).toBe(false)
})

it('does not skip intervening messages when a send completes before a reconnect', async () => {
  const h = scope.run(() => useHistory(4, { token: 'test', autoStart: false }))!
  list
    .mockResolvedValueOnce(page([1]))
    .mockResolvedValueOnce(page([2, 3], true))
    .mockResolvedValueOnce(page([4]))
  await h.load()
  h.append(row(4))
  await h.loadNewer()
  expect(list.mock.calls.map((call) => call[2]?.afterId)).toEqual([undefined, 1, 3])
  expect(h.messages.value.map((m) => m.id)).toEqual([1, 2, 3, 4])
})

it('backfills every incremental page from the last contiguous cursor after SSE reconnect', async () => {
  list
    .mockResolvedValueOnce(page([1]))
    .mockResolvedValueOnce(page([2, 3], true))
    .mockResolvedValueOnce(page([4]))
  const h = scope.run(() => useHistory(4, { token: 'test' }))!
  await vi.waitFor(() => expect(h.loading.value).toBe(false))

  h.append(row(4))
  stream.mock.calls[0][1].onReconnect?.()
  await vi.waitFor(() => expect(h.messages.value.map((m) => m.id)).toEqual([1, 2, 3, 4]))

  expect(list.mock.calls.map((call) => call[2]?.afterId)).toEqual([undefined, 1, 3])
})

it('recovers the first notification in an empty room, and closes the stream on disposal', async () => {
  const updated = vi.fn()
  list.mockResolvedValueOnce(page([])).mockResolvedValueOnce(page([9]))
  const h = scope.run(() => useHistory(4, { token: 'test', onUpdated: updated }))!
  await vi.waitFor(() => expect(h.loading.value).toBe(false))
  stream.mock.calls[0][1].onEvent?.({
    type: 'message.created',
    payload: { conversationId: 4, messageId: 9, senderId: 2, sentAt: row(9).sentAt },
  })
  await vi.waitFor(() => expect(h.messages.value).toEqual([row(9)]), { timeout: 400 })
  expect(updated).toHaveBeenCalledWith(4)
  scope.stop()
  expect(stream.mock.results[0].value.close).toHaveBeenCalledOnce()
})
it('discards late responses when the session switches and prevents non-advancing loops', async () => {
  const token = ref('previous')
  let resolve!: (page: MessagePage) => void
  list
    .mockReturnValueOnce(
      new Promise((done) => {
        resolve = done
      }),
    )
    .mockResolvedValueOnce(page([5]))
    .mockResolvedValueOnce(page([5], true))
  const h = scope.run(() => useHistory(4, { token }))!
  token.value = 'current'
  await vi.waitFor(() => expect(list).toHaveBeenCalledTimes(2), { timeout: 400 })
  resolve(page([8]))
  await h.loadNewer()
  expect(h.messages.value).toEqual([row(5)])
  expect(list).toHaveBeenCalledTimes(3)
  expect(h.error.value).toContain('同步失败')
})

it('does not locate a cached message after the conversation source has switched', async () => {
  const conversationId = ref(4)
  list.mockResolvedValueOnce(page([1]))
  const h = scope.run(() => useHistory(conversationId, { token: 'test', autoStart: false }))!
  await h.load()

  conversationId.value = 5

  await expect(h.locate(1)).resolves.toBeUndefined()
  expect(getMessageContext).not.toHaveBeenCalled()
})

it('drops a locate response when the token changes before the watcher runs', async () => {
  const token = ref('old-token')
  let resolveContext!: (value: { conversation: MessageContext['conversation']; anchor: Message; before: Message[]; after: Message[] }) => void
  const context = {
    conversation: {
      id: 4,
      code: 'C004',
      type: 'GROUP',
      name: '值班群',
      memberCount: 2,
      lastMessage: null,
      hasMention: false,
    },
    anchor: row(2),
    before: [],
    after: [],
  } satisfies MessageContext
  list.mockResolvedValueOnce(page([1]))
  vi.mocked(getMessageContext).mockReturnValueOnce(new Promise((resolve) => (resolveContext = resolve)))
  const h = scope.run(() => useHistory(4, { token, autoStart: false }))!
  await h.load()

  const locating = h.locate(2)
  token.value = 'new-token'
  resolveContext(context)

  await locating
  expect(h.messages.value.map((message) => message.id)).not.toContain(2)
})

it('keeps loading older pages when the server repeats its before cursor', async () => {
  list
    .mockResolvedValueOnce({ items: [row(10)], hasMore: true, nextBeforeId: 9, nextAfterId: 10 })
    .mockResolvedValueOnce({ items: [row(8), row(9)], hasMore: true, nextBeforeId: 9, nextAfterId: null })
    .mockResolvedValueOnce({ items: [row(7)], hasMore: false, nextBeforeId: null, nextAfterId: null })
  const h = scope.run(() => useHistory(4, { token: 'test', autoStart: false }))!
  await h.load()
  await h.loadOlder()

  expect(h.hasOlder.value).toBe(true)
  await h.loadOlder()
  expect(list.mock.calls.map((call) => call[2])).toEqual([
    { limit: 30 },
    { beforeId: 9, limit: 30 },
    { beforeId: 8, limit: 30 },
  ])
  expect(h.messages.value.map((message) => message.id)).toEqual([7, 8, 9, 10])
})
