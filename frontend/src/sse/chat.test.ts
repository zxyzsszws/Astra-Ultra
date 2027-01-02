import { afterEach, describe, expect, it, vi } from 'vitest'
import { fetchEventSource } from '@microsoft/fetch-event-source'
import { parseChatEvent, startChatStream, type ChatEvent } from './chat'
import { onUnauthorized } from '../api/client'

vi.mock('@microsoft/fetch-event-source', () => ({ fetchEventSource: vi.fn() }))

const source = vi.mocked(fetchEventSource)
const response = (status = 200) =>
  new Response(null, { status, headers: { 'content-type': 'text/event-stream' } })

const payload = {
  conversationId: 4,
  messageId: 803,
  senderId: 8,
  sentAt: '2026-11-03T11:19:00+08:00',
}

describe('chat SSE client', () => {
  afterEach(() => {
    source.mockReset()
    vi.useRealTimers()
  })

  it('authenticates the stream and parses supported notification events', async () => {
    let eventOptions: Parameters<typeof fetchEventSource>[1] | undefined
    source.mockImplementation(async (_input, options) => {
      eventOptions = options
      await options.onopen?.(response())
      options.onmessage?.({
        event: 'message.created',
        data: JSON.stringify({ type: 'message.created', payload } satisfies ChatEvent),
        id: '',
        retry: undefined,
      })
    })
    const onEvent = vi.fn()
    const stream = startChatStream('jwt-token', { onEvent })

    await Promise.resolve()
    expect(eventOptions?.headers).toMatchObject({
      Authorization: 'Bearer jwt-token',
      Accept: 'text/event-stream',
    })
    expect(onEvent).toHaveBeenCalledWith({ type: 'message.created', payload })
    stream.close()
  })

  it('shares one authenticated socket across cached message consumers', async () => {
    let eventOptions: Parameters<typeof fetchEventSource>[1] | undefined
    source.mockImplementation(async (_input, options) => {
      eventOptions = options
      await options.onopen?.(response())
    })
    const firstEvent = vi.fn()
    const secondEvent = vi.fn()
    const first = startChatStream('jwt-token', { onEvent: firstEvent }, { sharedKey: 'chat' })
    const second = startChatStream('jwt-token', { onEvent: secondEvent }, { sharedKey: 'chat' })

    await Promise.resolve()
    expect(source).toHaveBeenCalledOnce()
    eventOptions?.onmessage?.({
      event: 'message.created',
      data: JSON.stringify({ type: 'message.created', payload } satisfies ChatEvent),
      id: '',
      retry: undefined,
    })
    expect(firstEvent).toHaveBeenCalledWith({ type: 'message.created', payload })
    expect(secondEvent).toHaveBeenCalledWith({ type: 'message.created', payload })
    first.close()
    second.close()
  })

  it('accepts a complete conversation update and rejects inconsistent or unwrapped data', () => {
    const update = {
      type: 'conversation.updated',
      payload: { conversationId: 4, lastMessageAt: payload.sentAt },
    } satisfies ChatEvent
    expect(parseChatEvent({ event: update.type, data: JSON.stringify(update) })).toEqual(update)
    for (const frame of [
      payload,
      { type: update.type, payload },
      { type: 'message.created', payload: update.payload },
      { type: 'message.created', payload: { ...payload, messageId: 0 } },
      { type: 'message.created', payload: { ...payload, conversationId: Number.MAX_SAFE_INTEGER + 1 } },
    ]) {
      expect(parseChatEvent({ event: 'message.created', data: JSON.stringify(frame) })).toBeUndefined()
    }
  })

  it('ignores malformed and unsupported frames without killing the stream', async () => {
    source.mockImplementation(async (_input, options) => {
      await options.onopen?.(response())
      options.onmessage?.({ event: 'message.created', data: '{bad json', id: '', retry: undefined })
      options.onmessage?.({ event: 'unknown', data: JSON.stringify(payload), id: '', retry: undefined })
    })
    const onEvent = vi.fn()
    const stream = startChatStream('jwt-token', { onEvent })

    await Promise.resolve()
    expect(onEvent).not.toHaveBeenCalled()
    stream.close()
  })

  it('reconnects after a clean close and reports the recovery boundary', async () => {
    vi.useFakeTimers()
    let attempts = 0
    source.mockImplementation(async (_input, options) => {
      attempts += 1
      await options.onopen?.(response())
      if (attempts === 1) options.onclose?.()
    })
    const onReconnect = vi.fn()
    const stream = startChatStream('jwt-token', { onReconnect })

    await vi.advanceTimersByTimeAsync(1)
    expect(attempts).toBe(1)
    await vi.advanceTimersByTimeAsync(1_000)
    expect(attempts).toBe(2)
    expect(onReconnect).toHaveBeenCalledTimes(1)
    stream.close()
  })

  it('preserves the authenticated disabled reason when the stream handshake is rejected', async () => {
    const expired = vi.fn()
    const unsubscribe = onUnauthorized(expired)
    source.mockImplementation(async (_url, options) => {
      await options.onopen?.(
        new Response(
          JSON.stringify({ code: 'AUTH_ACCOUNT_DISABLED', message: 'disabled', requestId: 'test' }),
          { status: 401, headers: { 'content-type': 'application/json' } },
        ),
      )
    })
    try {
      await startChatStream('test-session', {}).done
      expect(expired).toHaveBeenCalledWith('test-session', 'disabled')
      expect(source).toHaveBeenCalledOnce()
    } finally {
      unsubscribe()
    }
  })

  it.each([401, 403])(
    'settles and never reconnects after HTTP %i, including after a disconnect',
    async (status) => {
      vi.useFakeTimers()
      const expired = vi.fn()
      const unsubscribe = onUnauthorized(expired)
      const forbidden = vi.fn()
      const error = vi.fn()
      let attempt = 0
      source.mockImplementation(async (_url, options) => {
        if (++attempt === 1) {
          await options.onopen?.(response())
          options.onclose?.()
          return
        }
        try {
          await options.onopen?.(
            new Response(null, { status, headers: { 'content-type': 'application/json' } }),
          )
        } catch (failure) {
          options.onerror?.(failure)
        }
      })
      const handle = startChatStream('test-session', { onForbidden: forbidden, onError: error })
      const settled = vi.fn()
      void handle.done.then(settled)
      try {
        await vi.advanceTimersByTimeAsync(90_000)
        expect(source).toHaveBeenCalledTimes(2)
        expect(settled).toHaveBeenCalledOnce()
        expect(error).toHaveBeenCalledOnce()
        expect(expired).toHaveBeenCalledTimes(status === 401 ? 1 : 0)
        expect(forbidden).toHaveBeenCalledTimes(status === 403 ? 1 : 0)
        expect(source.mock.calls[1][1].signal?.aborted).toBe(true)
      } finally {
        handle.close()
        unsubscribe()
      }
    },
  )
})
