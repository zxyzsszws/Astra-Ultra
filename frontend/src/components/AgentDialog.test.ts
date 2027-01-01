// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { useAuth } from '../stores/auth'
import type { components } from '../api/generated'
import AgentDialog from './AgentDialog.vue'
import { agentApi } from '../api/agent'
import { streamAgent } from '../sse/agent'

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
    remove: vi.fn(),
  },
}))
vi.mock('../sse/agent', () => ({ streamAgent: vi.fn() }))

const at = '2026-12-29T10:00:00Z'
const session = { id: 2, title: '复测进展', createdAt: at, updatedAt: at }
const approval = {
  runId: 9,
  seq: 2,
  createdAt: at,
  type: 'approval_required',
  payload: {
    approvalId: 18,
    toolCallId: 6,
    toolName: 'create_task',
    summary: '安排复测',
    expiresAt: '2099-01-01T00:00:00Z',
  },
} satisfies S['AgentTraceEvent']
const api = vi.mocked(agentApi, true)
const stream = vi.mocked(streamAgent)
let push: (event: S['AgentTraceEvent']) => void

beforeEach(() => {
  vi.resetAllMocks()
  setActivePinia(createPinia())
  useAuth().token = 'synthetic'
  api.createSession.mockResolvedValue(session)
  api.start.mockResolvedValue({ sessionId: 2, runId: 9, userMessageId: 3 })
  stream.mockImplementation(async (_token, _id, _after, onEvent) => {
    push = onEvent
  })
  if (!HTMLDialogElement.prototype.showModal) {
    HTMLDialogElement.prototype.showModal = function () {
      this.setAttribute('open', '')
    }
  }
  if (!HTMLDialogElement.prototype.close) {
    HTMLDialogElement.prototype.close = function () {
      this.removeAttribute('open')
    }
  }
})

afterEach(() => {
  document.body.innerHTML = ''
})

it('hides run stop while a write approval is waiting for the user', async () => {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/work', component: { template: '<div />' } }] })
  await router.push('/work')
  const wrapper = mount(AgentDialog, {
    props: { entry: { content: '创建任务', chips: [] } },
    global: { plugins: [router] },
  })

  await wrapper.get('.editor button').trigger('click')
  await flushPromises()
  push(approval)
  await nextTick()

  expect(wrapper.find('button.stop').exists()).toBe(false)
  expect(wrapper.find('[data-action="confirm-approval"]').exists()).toBe(true)
  expect(wrapper.find('[data-action="reject-approval"]').exists()).toBe(true)
  wrapper.unmount()
})
