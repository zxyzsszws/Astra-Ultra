// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { agentApi, type AgentRunDetail, type AnswerItem, type EventOverview } from '../api/agent'
import { useAuth } from '../stores/auth'
import AgentEventCards from './AgentEventCards.vue'

const now = '2027-01-03T09:00:00+08:00'
const ref = { type: 'MESSAGE', id: 802, code: 'MA-802' } as const
const item = (id: number): AnswerItem => ({
  event: { type: 'EVENT', id, code: `YS-${id}` },
  sources: [{ ref, label: '设备群 · 许澄 · 14:33' }],
})
const overview = (id: number): EventOverview => ({
  eventId: id, code: `YS-${id}`, title: `测试事件 ${id}`, ownerName: '周明',
  updatedAt: now, progressSummary: '已复测', nextStep: '复核',
  questionCount: 1, replyCount: 0, taskCount: 0, completedTaskCount: 0, awaitingReply: [],
})
function detail(answerItems?: AnswerItem[]): AgentRunDetail {
  return {
    run: { id: 1, sessionId: 1, status: 'SUCCEEDED', startedAt: now, endedAt: now },
    toolCalls: [],
    traceEvents: [
      {
        type: 'tool_result', runId: 1, seq: 1, createdAt: now,
        payload: {
          status: 'SUCCEEDED', toolCallId: 1, toolName: 'query_workbench', resultSummary: '共七项',
          refs: Array.from({ length: 7 }, (_, i) => item(i + 1).event),
        },
      },
      { type: 'run_finished', runId: 1, seq: 2, createdAt: now, payload: { status: 'SUCCEEDED', answerItems } },
    ],
  }
}

let rendered: VueWrapper | undefined
function open(answerItems?: AnswerItem[]) {
  const pinia = createPinia()
  useAuth(pinia).token = 'synthetic'
  rendered = mount(AgentEventCards, { props: { detail: detail(answerItems) }, global: { plugins: [pinia] } })
  return rendered
}

afterEach(() => {
  rendered?.unmount()
  vi.restoreAllMocks()
})

it('renders the final 7-to-2 selection, ordered independently of the overview response', async () => {
  const load = vi.spyOn(agentApi, 'eventOverviews').mockResolvedValue([overview(1), overview(4), overview(2)])
  const view = open([item(4), item(1)])
  await flushPromises()
  expect(load).toHaveBeenCalledWith('synthetic', [4, 1], expect.any(AbortSignal))
  expect(view.findAll('article .title').map(button => button.text())).toEqual(['测试事件 4', '测试事件 1'])
  expect(view.findAll('article .title').map(button => button.attributes('aria-expanded'))).toEqual(['true', 'false'])
  await view.get('.answer-sources button').trigger('click')
  expect(view.findAll('.answer-sources li')).toHaveLength(1)
  await view.get('.answer-sources li button').trigger('click')
  expect(view.emitted('source')).toEqual([[ref]])
})

it('keeps old and intentionally empty states separate without loading candidate cards', async () => {
  const load = vi.spyOn(agentApi, 'eventOverviews')
  const view = open()
  await flushPromises()
  expect(view.text()).toContain('暂无可用事件选集')
  await view.setProps({ detail: detail([]) })
  expect(view.text()).not.toContain('暂无可用事件选集')
  expect(load).not.toHaveBeenCalled()
})

it('expands the first card after retry and removes sources on permission changes', async () => {
  const load = vi.spyOn(agentApi, 'eventOverviews')
    .mockRejectedValueOnce(new Error('retry'))
    .mockResolvedValueOnce([overview(4)])
    .mockResolvedValueOnce([])
  const view = open([item(4)])
  await flushPromises()
  await view.get('[role="alert"] button').trigger('click')
  await flushPromises()
  expect(view.get('article .title').attributes('aria-expanded')).toBe('true')
  window.dispatchEvent(new Event('focus'))
  await flushPromises()
  expect(load).toHaveBeenCalledTimes(3)
  expect(view.find('article').exists()).toBe(false)
  expect(view.find('.answer-sources').exists()).toBe(false)
  expect(view.text()).toContain('无查看权限')
})

it('batches overviews at twenty IDs and does not replace missing selections', async () => {
  const selected = Array.from({ length: 21 }, (_, i) => item(i + 1))
  const load = vi.spyOn(agentApi, 'eventOverviews')
    .mockResolvedValueOnce([overview(20), overview(1)])
    .mockResolvedValueOnce([overview(21)])
  const view = open(selected)
  await flushPromises()
  expect(load.mock.calls.map(([, ids]) => ids.length)).toEqual([20, 1])
  expect(view.findAll('article .title').map(button => button.text())).toEqual(['测试事件 1', '测试事件 20', '测试事件 21'])
})
