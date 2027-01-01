// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { effectScope } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises } from '@vue/test-utils'
import { useAuth } from '../stores/auth'
import { useAgentSession } from './useAgentSession'
import { agentApi } from '../api/agent'
import { ApiError } from '../api/client'
import { streamAgent } from '../sse/agent'
import type { components } from '../api/generated'
type S = components['schemas']
vi.mock('../api/agent', () => ({
  agentApi: {
    sessions: vi.fn(),
    session: vi.fn(),
    createSession: vi.fn(),
    start: vi.fn(),
    run: vi.fn(),
    cancel: vi.fn(),
    decide: vi.fn(),
  },
}))
vi.mock('../sse/agent', () => ({ streamAgent: vi.fn() }))
const at = '2026-12-29T10:00:00Z'
const event = { type: 'EVENT' as const, id: 5, label: '@this 事件 A' }
const initial = { content: '@this 复测进展', chips: [event] }
const session = { id: 2, title: '复测进展', createdAt: at, updatedAt: at }
const run = { id: 9, sessionId: 2, status: 'RUNNING', startedAt: at } satisfies S['AgentRunSummary']
const trace = { runId: 9, createdAt: at }
const approval = {
  ...trace,
  type: 'approval_required',
  seq: 2,
  payload: {
    approvalId: 18,
    toolCallId: 6,
    toolName: 'create_task',
    summary: '安排复测',
    expiresAt: '2099-01-01T00:00:00Z',
  },
} satisfies S['AgentTraceEvent']
let scope = effectScope()
let model: ReturnType<typeof useAgentSession>
let push: (e: S['AgentTraceEvent']) => void
const stream = vi.mocked(streamAgent)
const api = vi.mocked(agentApi, true)
beforeEach(() => {
  vi.resetAllMocks()
  setActivePinia(createPinia())
  useAuth().token = 'synthetic'
  api.createSession.mockResolvedValue(session)
  api.start.mockResolvedValue({ sessionId: 2, runId: 9, userMessageId: 3 })
  stream.mockImplementation(async (_token, _id, _after, send) => {
    push = send
  })
  scope = effectScope()
  model = scope.run(() => useAgentSession(initial))!
})
afterEach(() => {
  scope.stop()
  sessionStorage.clear()
})
it('sends only structured IDs, blocks double submit, keeps one copy of each seq and retries with original context', async () => {
  await Promise.all([model.send(), model.send()])
  expect(api.start).toHaveBeenCalledTimes(1)
  expect(api.start).toHaveBeenCalledWith(
    'synthetic',
    2,
    { content: initial.content, contextRefs: [{ type: 'EVENT', id: 5 }] },
    expect.any(AbortSignal),
  )
  const delta = {
    ...trace,
    type: 'text_delta',
    seq: 1,
    payload: { delta: '开始' },
  } satisfies S['AgentTraceEvent']
  push(delta)
  push(delta)
  push({ ...delta, runId: 10, seq: 2 })
  expect(model.active.value?.traceEvents).toHaveLength(1)
  model.fresh()
  expect(model.current.value?.id).toBe(2)
  push({ ...trace, type: 'run_finished', seq: 3, payload: { status: 'FAILED' } })
  expect(model.draft.value.content).toBe(initial.content)
  expect(model.draft.value.chips[0]).toMatchObject({ type: 'EVENT', id: 5 })
  api.start.mockResolvedValueOnce({ sessionId: 2, runId: 10, userMessageId: 4 })
  await model.send()
  expect(model.messages.value.map((m) => m.runId)).toEqual([9, 10])
  expect(api.createSession).toHaveBeenCalledTimes(1)
})
it('preserves partial output and stops SSE after a server-confirmed cancellation', async () => {
  await model.send()
  push({ ...trace, type: 'text_delta', seq: 1, payload: { delta: '进展' } })
  api.cancel.mockResolvedValue({ ...run, status: 'CANCELLED' })
  await Promise.all([model.stop(), model.stop()])
  expect(api.cancel).toHaveBeenCalledTimes(1)
  expect(stream.mock.calls[0][4].aborted).toBe(true)
  push(approval)
  expect(model.active.value).toBeUndefined()
  expect(model.runs.value[9].traceEvents).toHaveLength(1)
})
it('rejects only the current approval, once, then reconciles the authoritative run', async () => {
  await model.send()
  push(approval)
  api.decide.mockResolvedValue({
    approvalId: 18,
    toolCallId: 6,
    decision: 'REJECTED',
    toolStatus: 'REJECTED',
    decidedAt: at,
    expiresAt: approval.payload.expiresAt,
  })
  api.run.mockResolvedValue({ run: { ...run, status: 'SUCCEEDED' }, traceEvents: [], toolCalls: [] })
  await model.decide(19, true)
  expect(api.decide).not.toHaveBeenCalled()
  await Promise.all([model.decide(18, false), model.decide(18, true)])
  expect(api.decide).toHaveBeenCalledTimes(1)
  expect(api.decide).toHaveBeenCalledWith('synthetic', 18, false, expect.any(AbortSignal))
  expect(model.active.value).toBeUndefined()
})
it('reconciles an unknown approval result before another decision can be sent', async () => {
  await model.send()
  push(approval)
  api.decide.mockRejectedValueOnce(new ApiError(409, 'APPROVAL_ALREADY_DECIDED'))
  api.run.mockResolvedValueOnce({
    run: { ...run, status: 'SUCCEEDED' },
    traceEvents: [
      approval,
      {
        ...trace,
        type: 'approval_decided',
        seq: 3,
        payload: { approvalId: 18, decision: 'APPROVED', toolStatus: 'SUCCEEDED' },
      },
    ],
    toolCalls: [],
  })

  await Promise.all([model.decide(18, true), model.decide(18, false)])

  expect(api.decide).toHaveBeenCalledTimes(1)
  expect(api.run).toHaveBeenCalledWith('synthetic', 9, expect.any(AbortSignal))
  expect(model.active.value).toBeUndefined()
  expect(model.warning.value).toContain('已经处理')
})
it('reconciles an approval transport failure before exposing the card again', async () => {
  await model.send()
  push(approval)
  api.decide.mockRejectedValueOnce(new Error('transport'))
  api.run.mockResolvedValueOnce({
    run: { ...run, status: 'SUCCEEDED' },
    traceEvents: [approval],
    toolCalls: [],
  })

  await model.decide(18, true)

  expect(api.decide).toHaveBeenCalledTimes(1)
  expect(api.run).toHaveBeenCalledWith('synthetic', 9, expect.any(AbortSignal))
  expect(model.active.value).toBeUndefined()
  expect(model.warning.value).toContain('核实执行结果')
})
it('reconciles a forbidden approval decision and removes inaccessible run content', async () => {
  await model.send()
  push(approval)
  api.decide.mockRejectedValueOnce(new ApiError(403, 'FORBIDDEN'))
  api.run.mockRejectedValueOnce(new ApiError(403, 'FORBIDDEN'))

  await model.decide(18, true)

  expect(api.decide).toHaveBeenCalledTimes(1)
  expect(api.run).toHaveBeenCalledWith('synthetic', 9, expect.any(AbortSignal))
  expect(model.active.value).toBeUndefined()
  expect(model.messages.value).toHaveLength(0)
  expect(model.warning.value).toContain('无权')
})
it('never posts expired approval decisions and refreshes instead', async () => {
  await model.send()
  push({ ...approval, payload: { ...approval.payload, expiresAt: '2000-01-01T00:00:00Z' } })
  api.run.mockResolvedValue({ run: { ...run, status: 'TIMEOUT' }, traceEvents: [], toolCalls: [] })
  await model.decide(18, true)
  expect(api.decide).not.toHaveBeenCalled()
  expect(model.runs.value[9].run.status).toBe('TIMEOUT')
})
it('on network loss resumes at the server cursor without restarting the run', async () => {
  stream.mockRejectedValueOnce(new Error('transport'))
  await model.send()
  await flushPromises()
  expect(model.disconnected.value).toBe(true)
  api.run.mockResolvedValue({
    run: { ...run, status: 'WAITING_APPROVAL' },
    traceEvents: [approval],
    toolCalls: [],
  })
  await model.sync()
  expect(stream.mock.calls[1][2]).toBe(2)
  expect(api.start).toHaveBeenCalledTimes(1)
  expect(model.disconnected.value).toBe(false)
})
it('clears the active session and ignores late SSE frames after the auth token changes', async () => {
  await model.send()
  const signal = stream.mock.calls[0][4]
  useAuth().token = 'replacement-token'
  push({ ...trace, type: 'text_delta', seq: 1, payload: { delta: '不应回写' } })
  await flushPromises()

  expect(signal.aborted).toBe(true)
  expect(model.current.value).toBeUndefined()
  expect(model.messages.value).toHaveLength(0)
  expect(model.runs.value).toEqual({})
})
it('reconciles a failed cancellation request from the authoritative run state', async () => {
  await model.send()
  api.cancel.mockRejectedValueOnce(new ApiError(409, 'CONFLICT'))
  api.run.mockResolvedValueOnce({
    run: { ...run, status: 'CANCELLED' },
    traceEvents: [
      {
        ...trace,
        type: 'run_finished',
        seq: 1,
        payload: { status: 'CANCELLED' },
      },
    ],
    toolCalls: [],
  })

  await model.stop()

  expect(api.cancel).toHaveBeenCalledTimes(1)
  expect(api.run).toHaveBeenCalledWith('synthetic', 9, expect.any(AbortSignal))
  expect(model.runs.value[9].run.status).toBe('CANCELLED')
  expect(model.active.value).toBeUndefined()
  expect(model.warning.value).toContain('已停止生成')
})
it('drops inaccessible content on a terminal stream refusal and never auto-retries', async () => {
  stream.mockRejectedValueOnce(new ApiError(403))
  await model.send()
  await flushPromises()
  expect(model.messages.value).toHaveLength(0)
  expect(model.sessions.value).toHaveLength(0)
  expect(model.warning.value).toContain('无权')
  expect(model.disconnected.value).toBe(false)
  expect(stream).toHaveBeenCalledTimes(1)
})
it.each([403, 404])('forgets the thread when older history becomes inaccessible (%s)', async (status) => {
  const detail = {
    session,
    messages: [{ id: 4, sessionId: 2, role: 'USER', content: '追问', createdAt: at }],
    runs: [],
    nextBeforeMessageId: 4,
  } satisfies S['AgentSessionDetail']
  api.session.mockResolvedValue(detail)
  model.sessions.value = [session, { ...session, id: 3, title: '另一会话' }]
  await model.select(2)
  model.draft.value.content = '旧会话草稿'
  const stalePage = { items: [session], page: 1, pageSize: 20, total: 1 }
  let finish!: () => void
  api.sessions.mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () => resolve(stalePage)
      }),
  )
  const listing = model.list()
  api.session.mockRejectedValueOnce(new ApiError(status))
  await model.select(2, true)
  finish()
  await listing
  expect(model.current.value).toBeUndefined()
  expect(model.messages.value).toHaveLength(0)
  expect(model.sessions.value.map((item) => item.id)).toEqual([3])
  expect(model.draft.value.content).toBe('')
  expect(model.older.value).toBeNull()
  expect(model.retrySession.value).toBeUndefined()
  expect(model.warning.value).toContain('无权')
  await model.select(2)
  expect(model.draft.value.content).toBe('')
})
it('restores paged history in order and isolates drafts between sessions', async () => {
  const detail = {
    session,
    messages: [{ id: 4, sessionId: 2, role: 'USER', content: '追问', createdAt: at }],
    runs: [],
    nextBeforeMessageId: 4,
  } satisfies S['AgentSessionDetail']
  api.session.mockResolvedValue(detail)
  await model.select(2)
  model.draft.value.content = 'A 草稿'
  api.session.mockResolvedValueOnce({
    ...detail,
    messages: [{ ...detail.messages[0], id: 3 }],
    nextBeforeMessageId: null,
  })
  await model.select(2, true)
  expect(model.messages.value.map((m) => m.id)).toEqual([3, 4])
  api.session.mockResolvedValueOnce({ ...detail, session: { ...session, id: 3 }, messages: [] })
  await model.select(3)
  expect(model.draft.value.content).toBe('')
  await model.select(2)
  expect(model.draft.value.content).toBe('A 草稿')
})
it('does not submit on a session creation failure or after closing the dialog', async () => {
  api.createSession.mockRejectedValueOnce(new ApiError(503))
  await model.send()
  expect(model.draft.value.content).toBe(initial.content)
  const sending = model.send()
  scope.stop()
  await sending
  expect(api.start).not.toHaveBeenCalled()
})
