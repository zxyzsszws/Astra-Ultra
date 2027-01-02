import {
  fetchEventSource,
  type EventSourceMessage,
  type FetchEventSourceInit,
} from '@microsoft/fetch-event-source'
import { ApiError, authHeaders, errorCodeFrom, notifyUnauthorized, type ErrorCode } from '../api/client'
import {
  readAgentTraceEvent,
  type AgentTraceEvent,
} from '../api/agent'

export type { AgentTraceEvent } from '../api/agent'

const INITIAL_RETRY_DELAY_MS = 1_000
const MAX_RETRY_DELAY_MS = 30_000
const MAX_RETRIES = 5

export class AgentStreamHttpError extends ApiError {
  constructor(
    status: number,
    code?: ErrorCode,
    readonly terminal = false,
  ) {
    super(status, code)
    this.name = 'AgentStreamHttpError'
  }
}

export class AgentStreamDataError extends Error {
  constructor() {
    super('Agent stream returned invalid data')
    this.name = 'AgentStreamDataError'
  }
}

export class AgentStreamReconnectError extends Error {
  constructor() {
    super('Agent stream reconnect limit reached')
    this.name = 'AgentStreamReconnectError'
  }
}

function isSafeNonNegativeInteger(value: number): boolean {
  return Number.isSafeInteger(value) && value >= 0
}

function isEventStream(response: Response): boolean {
  const contentType = response.headers.get('content-type')?.toLowerCase() ?? ''
  return contentType.includes('text/event-stream') || contentType === ''
}

/** Parse and validate one Agent SSE frame without exposing the raw server payload on failure. */
export function parseAgentEvent(
  message: Pick<EventSourceMessage, 'event' | 'data' | 'id'>,
  runId: number,
): AgentTraceEvent {
  if (!message.event || !message.data) throw new AgentStreamDataError()

  let payload: unknown
  try {
    payload = JSON.parse(message.data) as unknown
  } catch {
    throw new AgentStreamDataError()
  }

  const event = readAgentTraceEvent(payload)
  if (!event || event.type !== message.event || event.runId !== runId) {
    throw new AgentStreamDataError()
  }

  if (message.id) {
    const frameSeq = Number(message.id)
    if (!Number.isSafeInteger(frameSeq) || frameSeq !== event.seq) {
      throw new AgentStreamDataError()
    }
  }

  return event
}

function waitForRetry(delayMs: number, signal: AbortSignal): Promise<boolean> {
  if (signal.aborted) return Promise.resolve(false)

  return new Promise((resolve) => {
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', abort)
      resolve(true)
    }, delayMs)
    const abort = () => {
      clearTimeout(timer)
      signal.removeEventListener('abort', abort)
      resolve(false)
    }
    signal.addEventListener('abort', abort, { once: true })
  })
}

function isTerminalHttpStatus(status: number): boolean {
  return status >= 400 && status < 500
}

/**
 * Subscribe to one Agent run. The promise resolves on run_finished or caller abort;
 * malformed/cross-run frames and terminal HTTP failures reject without retrying.
 */
export async function streamAgent(
  token: string,
  runId: number,
  afterSeq: number,
  onEvent: (event: AgentTraceEvent) => void,
  signal: AbortSignal,
): Promise<void> {
  if (!Number.isSafeInteger(runId) || runId <= 0 || !isSafeNonNegativeInteger(afterSeq)) {
    throw new AgentStreamDataError()
  }
  if (signal.aborted) return

  let lastSeq = afterSeq
  let retryCount = 0
  let finished = false
  let currentController: AbortController | undefined

  const abortCurrent = () => {
    currentController?.abort()
  }
  signal.addEventListener('abort', abortCurrent, { once: true })

  try {
    while (!signal.aborted && !finished) {
      const controller = new AbortController()
      currentController = controller
      let opened = false
      let nextDelay = INITIAL_RETRY_DELAY_MS
      const init: FetchEventSourceInit = {
        method: 'GET',
        headers: { ...authHeaders(token), Accept: 'text/event-stream' } as Record<string, string>,
        signal: controller.signal,
        openWhenHidden: true,
        async onopen(response) {
          if (signal.aborted) return
          if (response.status === 401 || response.status === 403) {
            const body = await response.json().catch(() => undefined)
            throw new AgentStreamHttpError(response.status, errorCodeFrom(body))
          }
          if (!response.ok) {
            throw new AgentStreamHttpError(response.status)
          }
          if (!isEventStream(response)) {
            throw new AgentStreamHttpError(response.status, undefined, true)
          }
          opened = true
        },
        onmessage(message) {
          if (signal.aborted || controller.signal.aborted || finished) return
          // fetch-event-source can surface an SSE comment/heartbeat as an empty
          // message. It is not an Agent frame and must not terminate the stream.
          if (!message.event && !message.data) return
          const event = parseAgentEvent(message, runId)
          if (event.seq <= lastSeq) return
          // Only advance after a contiguous frame. Reconnect from the last
          // accepted cursor so a dropped approval/tool event cannot be skipped.
          if (event.seq > lastSeq + 1) {
            controller.abort()
            return
          }

          lastSeq = event.seq
          retryCount = 0
          onEvent(event)
          if (event.type === 'run_finished') {
            finished = true
            controller.abort()
          }
        },
        onerror(error) {
          // Throwing disables fetch-event-source's unbounded internal retry. The
          // bounded retry loop below owns reconnect timing and afterSeq updates.
          throw error
        },
      }

      try {
        await fetchEventSource(
          `/api/agent/runs/${runId}/stream?afterSeq=${lastSeq}`,
          init,
        )
      } catch (error) {
        if (signal.aborted || finished) break
        if (error instanceof AgentStreamDataError) throw error
        if (
          error instanceof AgentStreamHttpError &&
          (error.terminal || isTerminalHttpStatus(error.status))
        ) {
          if (error.status === 401) notifyUnauthorized(token, error.code)
          throw error
        }

        // Transport failures before a successful handshake back off; an EOF
        // after a handshake also consumes a retry when no new seq arrived.
        if (opened) {
          nextDelay = INITIAL_RETRY_DELAY_MS
        } else {
          nextDelay = Math.min(MAX_RETRY_DELAY_MS, INITIAL_RETRY_DELAY_MS * 2 ** retryCount)
        }
      } finally {
        if (currentController === controller) currentController = undefined
      }

      if (signal.aborted || finished) break
      if (retryCount >= MAX_RETRIES) throw new AgentStreamReconnectError()
      retryCount += 1
      if (!(await waitForRetry(nextDelay, signal))) break
    }
  } finally {
    signal.removeEventListener('abort', abortCurrent)
    currentController?.abort()
  }
}
