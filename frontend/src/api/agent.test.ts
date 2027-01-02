import type { AxiosRequestConfig } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { components } from './generated'

const { request, authHeaders } = vi.hoisted(() => ({
  request: vi.fn(),
  authHeaders: vi.fn((token: string) => ({ Authorization: `Bearer ${token}` })),
}))

vi.mock('./client', () => ({
  request,
  authHeaders,
  isRecord: (value: unknown): value is Record<string, unknown> =>
    typeof value === 'object' && value !== null && !Array.isArray(value),
}))

import {
  agentApi,
  isAgentRunDetail,
  isAgentSessionDetail,
  isAgentSessionPage,
  isAgentTraceEvent,
  isCandidatePage,
  readAgentTraceEvent,
  type AgentTraceEvent,
} from './agent'

type Schemas = components['schemas']

const contextRef = { type: 'EVENT', id: 2 } satisfies Schemas['AgentContextRef']
const session = {
  id: 11,
  title: '事件分析',
  contextRefs: [contextRef],
  createdAt: '2026-12-29T10:00:00+08:00',
  updatedAt: '2026-12-29T10:01:00+08:00',
} satisfies Schemas['AgentSession']
const page = { items: [session], page: 1, pageSize: 20, total: 1 } satisfies Schemas['AgentSessionPage']
const message = {
  id: 91,
  sessionId: 11,
  role: 'USER',
  content: '分析当前事件',
  runId: 21,
  contextRefs: [contextRef],
  createdAt: '2026-12-29T10:02:00+08:00',
} satisfies Schemas['AgentMessage']
const run = {
  id: 21,
  sessionId: 11,
  status: 'SUCCEEDED',
  skillId: null,
  startedAt: '2026-12-29T10:02:00+08:00',
  endedAt: '2026-12-29T10:02:01+08:00',
  errorCode: null,
  errorMessage: null,
} satisfies Schemas['AgentRunSummary']
const finished: AgentTraceEvent = {
  runId: 21,
  seq: 1,
  createdAt: '2026-12-29T10:02:01+08:00',
  type: 'run_finished',
  payload: { status: 'SUCCEEDED' },
}
const detail = {
  run,
  traceEvents: [finished],
  toolCalls: [
    {
      id: 31,
      toolName: 'analyze_event',
      status: 'SUCCEEDED',
      readOnly: true,
      argumentsSummary: 'eventId=2',
      resultSummary: '已完成分析',
      approvalId: null,
      expiresAt: null,
      startedAt: '2026-12-29T10:02:00+08:00',
      endedAt: '2026-12-29T10:02:01+08:00',
    },
  ],
} satisfies Schemas['AgentRunDetail']
const created = { runId: 21, userMessageId: 91, sessionId: 11 } satisfies Schemas['RunCreated']

const selectedEvent = {
  event: { type: 'EVENT', id: 2, code: 'YS-02' },
  sources: [{ ref: { type: 'MESSAGE', id: 803, code: 'MA803', eventId: 2 }, label: '会话 · 14:33' }],
} satisfies Schemas['AnswerItem']

beforeEach(() => {
  request.mockReset()
  authHeaders.mockClear()
})

function resolveWith<T>(value: T) {
  request.mockImplementationOnce(
    async (_config: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      expect(guard(value)).toBe(true)
      return value
    },
  )
}

describe('Agent REST client', () => {
  it.each(['EVENT', 'QUESTION'] as const)('normalizes nullable optional fields on real %s candidates', async type => {
    const item = { type, id: 7, code: 'C7', label: '复测', ...(type === 'QUESTION' ? { eventId: 2 } : {}) }
    const response = { page: 1, pageSize: 10, total: 1, items: [item] }
    resolveWith({ ...response, items: [{
      eventId: null, conversationId: null, conversationName: null, senderName: null, sentAt: null, ...item,
    }] })
    await expect(agentApi.workbenchCandidates('jwt-token', { type })).resolves.toStrictEqual(response)
    expect(isCandidatePage({ ...response, items: [{ ...item, label: null }] })).toBe(false)
    expect(isCandidatePage({ ...response, items: [{ ...item, eventId: -1 }] })).toBe(false)
  })

  it('loads the active run, mixed candidates, and event overviews through the Agent client', async () => {
    const signal = new AbortController().signal
    resolveWith(run)
    await expect(agentApi.active('jwt-token', signal)).resolves.toEqual(run)
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'GET', url: '/agent/runs/active', signal }),
      expect.any(Function),
    )

    const candidates = {
      items: [{ type: 'EVENT', id: 2, code: 'EV-2', label: '付款延迟' }],
      page: 1,
      pageSize: 20,
      total: 1,
    }
    resolveWith(candidates)
    await expect(agentApi.candidates('jwt-token', { q: '付款', page: 1, pageSize: 20 }, signal)).resolves.toEqual(candidates)
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'GET', url: '/messages/candidates', params: { q: '付款', page: 1, pageSize: 20 }, signal }),
      expect.any(Function),
    )
    expect(isCandidatePage(candidates)).toBe(true)

    const overviews = [{
      eventId: 2,
      code: 'EV-2',
      title: '付款延迟',
      ownerName: '李越宁',
      progressSummary: '处理中',
      nextStep: '核对回执',
      updatedAt: '2026-12-29T10:02:00+08:00',
      questionCount: 1,
      replyCount: 2,
      taskCount: 1,
      completedTaskCount: 0,
      awaitingReply: [],
    }]
    resolveWith(overviews)
    await expect(agentApi.eventOverviews('jwt-token', [2], signal)).resolves.toEqual(overviews)
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'GET', url: '/workbench/events/overviews', params: { eventIds: '2' }, signal }),
      expect.any(Function),
    )
  })

  it('accepts the six public tools and summary progress / coverage without private fields', () => {
    expect(isAgentTraceEvent({
      runId: 21,
      seq: 2,
      createdAt: '2026-12-29T10:02:00+08:00',
      type: 'tool_call',
      payload: { toolCallId: 31, toolName: 'query_workbench', readOnly: true, argumentsSummary: 'eventId=2' },
    })).toBe(true)
    expect(isAgentTraceEvent({
      runId: 21,
      seq: 3,
      createdAt: '2026-12-29T10:02:01+08:00',
      type: 'status',
      payload: {
        status: 'RUNNING',
        progress: { toolCallId: 31, phase: 'MAP', readCount: 20, processedCount: 18, completedBatches: 2, totalBatches: 3 },
      },
    })).toBe(true)
    expect(isAgentTraceEvent({
      runId: 21,
      seq: 4,
      createdAt: '2026-12-29T10:02:02+08:00',
      type: 'tool_result',
      payload: {
        toolCallId: 31,
        toolName: 'query_workbench',
        status: 'SUCCEEDED',
        resultSummary: '已读取可见消息',
        coverage: { scope: 'DATE_RANGE', state: 'PARTIAL', readCount: 20, processedCount: 18, reason: '部分消息不可见' },
      },
    })).toBe(true)
    expect(isAgentTraceEvent({
      runId: 21,
      seq: 5,
      createdAt: '2026-12-29T10:02:03+08:00',
      type: 'status',
      payload: { status: 'RUNNING', progress: { toolCallId: 31, phase: 'MAP', readCount: 20, processedCount: 18, secret: true } },
    })).toBe(false)
  })
  it('lists sessions with a page number and forwards the abort signal', async () => {
    const signal = new AbortController().signal
    resolveWith(page)

    await expect(agentApi.sessions('jwt-token', 2, signal)).resolves.toEqual(page)
    expect(authHeaders).toHaveBeenCalledWith('jwt-token')
    expect(request).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'GET',
        url: '/agent/sessions',
        params: { page: 2 },
        signal,
      }),
      expect.any(Function),
    )
  })

  it('supports the OpenAPI page query object and creates a session', async () => {
    const signal = new AbortController().signal
    resolveWith(page)
    await expect(agentApi.sessions('jwt-token', { page: 2, pageSize: 10 }, signal)).resolves.toEqual(page)
    expect((request.mock.calls[0][0] as AxiosRequestConfig).params).toEqual({ page: 2, pageSize: 10 })

    resolveWith(session)
    const body = { title: '事件分析', contextRefs: [contextRef] } satisfies Schemas['CreateAgentSessionRequest']
    await expect(agentApi.createSession('jwt-token', body, signal)).resolves.toEqual(session)
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'POST', url: '/agent/sessions', data: body, signal }),
      expect.any(Function),
    )
  })

  it('fetches a session, deletes it as a normalized void result, and starts a run', async () => {
    const signal = new AbortController().signal
    const sessionDetail = {
      session,
      nextBeforeMessageId: null,
      messages: [message],
      runs: [run],
    } satisfies Schemas['AgentSessionDetail']
    resolveWith(sessionDetail)
    await expect(agentApi.session('jwt-token', 11, 90, signal)).resolves.toEqual(sessionDetail)
    expect((request.mock.calls[0][0] as AxiosRequestConfig).params).toEqual({ beforeMessageId: 90 })

    resolveWith(null)
    await expect(agentApi.remove('jwt-token', 11, signal)).resolves.toBeUndefined()
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'DELETE', url: '/agent/sessions/11', signal }),
      expect.any(Function),
    )

    resolveWith(created)
    const body = { content: '分析当前事件', contextRefs: [contextRef] } satisfies Schemas['CreateAgentRunRequest']
    await expect(agentApi.start('jwt-token', 11, body, signal)).resolves.toEqual(created)
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'POST', url: '/agent/sessions/11/runs', data: body, signal }),
      expect.any(Function),
    )
  })

  it('loads and cancels a run using the correct REST paths', async () => {
    const signal = new AbortController().signal
    resolveWith(detail)
    await expect(agentApi.run('jwt-token', 21, signal)).resolves.toEqual(detail)
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'GET', url: '/agent/runs/21', signal }),
      expect.any(Function),
    )

    resolveWith(run)
    await expect(agentApi.cancel('jwt-token', 21, signal)).resolves.toEqual(run)
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'POST', url: '/agent/runs/21/cancel', signal }),
      expect.any(Function),
    )

  })

  it('rejects malformed pages and trace details at runtime', () => {
    expect(isAgentSessionPage({ ...page, items: [{ ...session, id: '11' }] })).toBe(false)
    expect(
      isAgentRunDetail({
        ...detail,
        traceEvents: [{ ...finished, payload: { status: 'SUCCEEDED', internalReason: 'secret' } }],
      }),
    ).toBe(false)
    expect(
      isAgentRunDetail({
        ...detail,
        traceEvents: [{ ...finished, runId: 99 }],
      }),
    ).toBe(false)
    expect(
      isAgentSessionDetail({
        session,
        nextBeforeMessageId: null,
        messages: [{ ...message, sessionId: 99 }],
        runs: [run],
      }),
    ).toBe(false)
    expect(
      isAgentSessionDetail({
        session,
        nextBeforeMessageId: null,
        messages: [message],
        runs: [{ ...run, sessionId: 99 }],
      }),
    ).toBe(false)
  })

  it('reads old, empty and selected terminal events and drops only an invalid selection', async () => {
    const event = (answerItems: unknown) => ({
      ...finished,
      payload: { status: 'SUCCEEDED', answerItems },
    })
    expect(readAgentTraceEvent(finished)).toEqual(finished)
    expect(readAgentTraceEvent(event([]))).toEqual(event([]))
    expect(readAgentTraceEvent(event([selectedEvent]))).toEqual(event([selectedEvent]))
    expect(readAgentTraceEvent(event(null))).toEqual(finished)
    expect(readAgentTraceEvent(event([{ ...selectedEvent, sources: [] }]))).toEqual(finished)
    expect(readAgentTraceEvent({ ...finished, payload: { status: 'CANCELLED', answerItems: [selectedEvent] } }))
      .toEqual({ ...finished, payload: { status: 'CANCELLED' } })
    for (const items of [[selectedEvent], [], null]) {
      resolveWith({ ...detail, traceEvents: [event(items)] })
      await expect(agentApi.run('jwt-token', 21)).resolves.toMatchObject({
        traceEvents: [items === null ? finished : event(items)],
      })
    }
  })
})
