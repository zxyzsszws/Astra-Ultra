import { afterEach, describe, expect, it, vi } from 'vitest'
import { fetchEventSource } from '@microsoft/fetch-event-source'
import { ApiError, onUnauthorized } from '../api/client'
import {
  AgentStreamDataError,
  AgentStreamReconnectError,
  parseAgentEvent,
  streamAgent,
} from './agent'
import type { AgentTraceEvent } from './agent'

vi.mock('@microsoft/fetch-event-source', () => ({ fetchEventSource: vi.fn() }))

const source = vi.mocked(fetchEventSource)
const response = (status = 200) =>
  new Response(null, { status, headers: { 'content-type': 'text/event-stream' } })

const started = (seq = 1, runId = 21): AgentTraceEvent => ({
  runId,
  seq,
  createdAt: '2026-12-29T10:00:00+08:00',
  type: 'run_started',
  payload: { runId, sessionId: 11 },
})

const finished = (seq = 2, runId = 21): AgentTraceEvent => ({
  runId,
  seq,
  createdAt: '2026-12-29T10:00:02+08:00',
  type: 'run_finished',
  payload: { status: 'SUCCEEDED' },
})

afterEach(() => {
  source.mockReset()
  vi.useRealTimers()
})

describe('Agent SSE client', () => {
  it('validates event name, run id, frame id, and rejects malformed data', () => {
    const valid = started()
    expect(
      parseAgentEvent({ event: 'run_started', data: JSON.stringify(valid), id: '1' }, 21),
    ).toEqual(valid)
    expect(() => parseAgentEvent({ event: 'status', data: JSON.stringify(valid), id: '1' }, 21)).toThrow(
      AgentStreamDataError,
    )
    expect(() => parseAgentEvent({ event: 'run_started', data: JSON.stringify(valid), id: '2' }, 21)).toThrow(
      AgentStreamDataError,
    )
    expect(() => parseAgentEvent({ event: 'run_started', data: JSON.stringify(valid), id: '1' }, 99)).toThrow(
      AgentStreamDataError,
    )
    expect(() => parseAgentEvent({ event: 'run_started', data: '{bad json', id: '' }, 21)).toThrow(
      AgentStreamDataError,
    )
  })

  it('authenticates the stream, deduplicates seq, and resolves at run_finished', async () => {
    let options: Parameters<typeof fetchEventSource>[1] | undefined
    source.mockImplementation(async (_url, init) => {
      options = init
      await init.onopen?.(response())
      init.onmessage?.({ event: '', data: '', id: '', retry: undefined })
      init.onmessage?.({ event: 'run_started', data: JSON.stringify(started()), id: '1', retry: undefined })
      init.onmessage?.({ event: 'run_started', data: JSON.stringify(started()), id: '1', retry: undefined })
      init.onmessage?.({ event: 'run_finished', data: JSON.stringify(finished()), id: '2', retry: undefined })
    })
    const events: AgentTraceEvent[] = []

    await streamAgent('jwt-token', 21, 0, (event) => events.push(event), new AbortController().signal)

    expect(options?.headers).toMatchObject({
      Authorization: 'Bearer jwt-token',
      Accept: 'text/event-stream',
    })
    expect(events).toEqual([started(), finished()])
    expect(options?.signal?.aborted).toBe(true)
  })

  it('reconnects with afterSeq and ignores replayed events', async () => {
    vi.useFakeTimers()
    const urls: string[] = []
    let attempt = 0
    source.mockImplementation(async (url, init) => {
      urls.push(String(url))
      await init.onopen?.(response())
      attempt += 1
      if (attempt === 1) {
        init.onmessage?.({ event: 'run_started', data: JSON.stringify(started()), id: '1', retry: undefined })
        return
      }
      init.onmessage?.({ event: 'run_started', data: JSON.stringify(started()), id: '1', retry: undefined })
      init.onmessage?.({ event: 'run_finished', data: JSON.stringify(finished()), id: '2', retry: undefined })
    })
    const events: AgentTraceEvent[] = []
    const pending = streamAgent('jwt-token', 21, 0, (event) => events.push(event), new AbortController().signal)

    await Promise.resolve()
    expect(urls).toEqual(['/api/agent/runs/21/stream?afterSeq=0'])
    await vi.advanceTimersByTimeAsync(999)
    expect(urls).toHaveLength(1)
    await vi.advanceTimersByTimeAsync(1)
    await pending

    expect(urls).toEqual([
      '/api/agent/runs/21/stream?afterSeq=0',
      '/api/agent/runs/21/stream?afterSeq=1',
    ])
    expect(events).toEqual([started(), finished()])
  })

  it('reconnects from the last contiguous seq when a frame gap appears', async () => {
    vi.useFakeTimers()
    const urls: string[] = []
    const status: AgentTraceEvent = {
      runId: 21,
      seq: 2,
      createdAt: '2026-12-29T10:00:01+08:00',
      type: 'status',
      payload: { status: 'RUNNING', message: '继续处理' },
    }
    let attempt = 0
    source.mockImplementation(async (url, init) => {
      urls.push(String(url))
      await init.onopen?.(response())
      attempt += 1
      if (attempt === 1) {
        init.onmessage?.({ event: started().type, data: JSON.stringify(started()), id: '1', retry: undefined })
        init.onmessage?.({ event: finished(3).type, data: JSON.stringify(finished(3)), id: '3', retry: undefined })
        return
      }
      init.onmessage?.({ event: status.type, data: JSON.stringify(status), id: '2', retry: undefined })
      init.onmessage?.({ event: finished(3).type, data: JSON.stringify(finished(3)), id: '3', retry: undefined })
    })
    const events: AgentTraceEvent[] = []
    const pending = streamAgent('jwt-token', 21, 0, (event) => events.push(event), new AbortController().signal)

    await Promise.resolve()
    expect(events).toEqual([started()])
    expect(urls).toEqual(['/api/agent/runs/21/stream?afterSeq=0'])
    await vi.advanceTimersByTimeAsync(999)
    expect(urls).toHaveLength(1)
    await vi.advanceTimersByTimeAsync(1)
    await pending

    expect(urls).toEqual([
      '/api/agent/runs/21/stream?afterSeq=0',
      '/api/agent/runs/21/stream?afterSeq=1',
    ])
    expect(events).toEqual([started(), status, finished(3)])
  })

  it('uses bounded exponential delays for transport failures', async () => {
    vi.useFakeTimers()
    let attempt = 0
    source.mockImplementation(async (_url, init) => {
      attempt += 1
      if (attempt < 3) throw new Error('network failure')
      await init.onopen?.(response())
      init.onmessage?.({ event: 'run_finished', data: JSON.stringify(finished(1)), id: '1', retry: undefined })
    })
    const pending = streamAgent('jwt-token', 21, 0, vi.fn(), new AbortController().signal)

    await Promise.resolve()
    expect(attempt).toBe(1)
    await vi.advanceTimersByTimeAsync(999)
    expect(attempt).toBe(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(attempt).toBe(2)
    await vi.advanceTimersByTimeAsync(1_999)
    expect(attempt).toBe(2)
    await vi.advanceTimersByTimeAsync(1)
    await pending
    expect(attempt).toBe(3)
  })

  it('rejects cross-run or invalid frames and does not reconnect', async () => {
    for (const event of [started(1, 99), { ...started(), payload: { runId: 21, sessionId: 11, secret: 'nope' } }]) {
      source.mockImplementationOnce(async (_url, init) => {
        await init.onopen?.(response())
        init.onmessage?.({ event: event.type, data: JSON.stringify(event), id: '1', retry: undefined })
      })
      await expect(
        streamAgent('jwt-token', 21, 0, vi.fn(), new AbortController().signal),
      ).rejects.toBeInstanceOf(AgentStreamDataError)
      expect(source).toHaveBeenCalledOnce()
      source.mockReset()
    }
  })

  it('terminates on 401/403 without retrying and notifies identity expiry for 401', async () => {
    const expired = vi.fn()
    const unsubscribe = onUnauthorized(expired)
    try {
      source.mockImplementation(async (_url, init) => {
        await init.onopen?.(
          new Response(
            JSON.stringify({ code: 'AUTH_ACCOUNT_DISABLED', message: 'disabled', requestId: 'req-1' }),
            { status: 401, headers: { 'content-type': 'application/json' } },
          ),
        )
      })
      await expect(
        streamAgent('jwt-token', 21, 0, vi.fn(), new AbortController().signal),
      ).rejects.toMatchObject({ status: 401 })
      expect(expired).toHaveBeenCalledWith('jwt-token', 'disabled')
      expect(source).toHaveBeenCalledOnce()

      source.mockReset()
      source.mockImplementation(async (_url, init) => {
        await init.onopen?.(response(403))
      })
      const forbidden = streamAgent('jwt-token', 21, 0, vi.fn(), new AbortController().signal)
      await expect(forbidden).rejects.toMatchObject({ status: 403 })
      await expect(forbidden).rejects.toBeInstanceOf(ApiError)
      expect(source).toHaveBeenCalledOnce()
      expect(expired).toHaveBeenCalledOnce()
    } finally {
      unsubscribe()
    }
  })

  it('resolves on caller abort and does not schedule another connection', async () => {
    vi.useFakeTimers()
    const controller = new AbortController()
    let options: Parameters<typeof fetchEventSource>[1] | undefined
    source.mockImplementation(async (_url, init) => {
      options = init
      await init.onopen?.(response())
    })
    const pending = streamAgent('jwt-token', 21, 0, vi.fn(), controller.signal)

    await Promise.resolve()
    controller.abort()
    await pending
    await vi.advanceTimersByTimeAsync(60_000)

    expect(source).toHaveBeenCalledOnce()
    expect(options?.signal?.aborted).toBe(true)
  })

  it('stops after the finite reconnect budget when the server accepts but sends no frames', async () => {
    vi.useFakeTimers()
    let attempts = 0
    source.mockImplementation(async (_url, init) => {
      attempts += 1
      await init.onopen?.(response())
    })
    const pending = streamAgent('jwt-token', 21, 0, vi.fn(), new AbortController().signal)
    const failure = expect(pending).rejects.toBeInstanceOf(AgentStreamReconnectError)

    await Promise.resolve()
    for (const delay of [1_000, 2_000, 4_000, 8_000, 16_000]) {
      await vi.advanceTimersByTimeAsync(delay)
    }
    await failure
    expect(attempts).toBe(6)
  })

  it('does not reconnect a successful HTTP response with the wrong content type', async () => {
    source.mockImplementation(async (_url, init) => {
      await init.onopen?.(
        new Response('{}', { status: 200, headers: { 'content-type': 'application/json' } }),
      )
    })

    await expect(
      streamAgent('jwt-token', 21, 0, vi.fn(), new AbortController().signal),
    ).rejects.toMatchObject({ status: 200 })
    expect(source).toHaveBeenCalledOnce()
  })
})
