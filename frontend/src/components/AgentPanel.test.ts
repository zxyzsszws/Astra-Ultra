// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import AgentPanel from './AgentPanel.vue'

const model = vi.hoisted(() => {
  const refLike = <T>(value: T) => ({ __v_isRef: true, value })
  return {
  current: refLike(undefined),
  draft: refLike({ content: '', chips: [] as Array<{ type: 'EVENT' | 'QUESTION' | 'CONVERSATION' | 'MESSAGE'; id: number; label: string }> }),
  sessions: refLike([]),
  messages: refLike([]),
  runs: refLike({}),
  active: refLike(undefined),
  older: refLike(null),
  locked: refLike(false),
  ready: refLike(true),
  count: refLike(0),
  pending: refLike(false),
  loading: refLike(false),
  stopping: refLike(false),
  warning: refLike(''),
  disconnected: refLike(false),
  moreSessions: refLike(false),
  listError: refLike(false),
  loadingList: refLike(false),
  retrySession: refLike(undefined),
  historyErrors: refLike(new Set<number>()),
  init: vi.fn().mockResolvedValue(undefined),
  list: vi.fn().mockResolvedValue(undefined),
  select: vi.fn().mockResolvedValue(undefined),
  fresh: vi.fn(),
  remove: vi.fn().mockResolvedValue(undefined),
  send: vi.fn().mockResolvedValue(undefined),
  stop: vi.fn().mockResolvedValue(undefined),
  sync: vi.fn().mockResolvedValue(undefined),
  loadRun: vi.fn().mockResolvedValue(undefined),
  recoverQuestion: vi.fn().mockReturnValue(true),
  }
})

vi.mock('../composables/useAgentSession', () => ({ useAgentSession: () => model }))
vi.mock('../stores/auth', () => ({ useAuth: () => ({ token: '' }) }))
vi.mock('../api/client', () => ({
  api: { conversations: vi.fn() },
  isConversationPage: () => false,
}))
vi.mock('../api/agent', () => ({
  agentApi: { candidates: vi.fn(), workbenchCandidates: vi.fn() },
  isCandidatePage: () => false,
}))
vi.mock('./AgentAnswer.vue', () => ({ default: { template: '<div data-agent-answer />' } }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))

afterEach(() => {
  vi.clearAllMocks()
  model.draft.value = { content: '', chips: [] }
  model.locked.value = false
  model.ready.value = true
})

describe('AgentPanel', () => {
  it('is prop-free and renders the four Iter 3 shortcuts in the permanent panel', async () => {
    const wrapper = mount(AgentPanel)
    await wrapper.vm.$nextTick()

    expect(wrapper.find('[data-agent-panel]').exists()).toBe(true)
    expect(wrapper.find('dialog').exists()).toBe(false)
    expect(wrapper.findAll('.shortcuts button')).toHaveLength(4)
    expect(model.init).toHaveBeenCalledOnce()
  })

  it('sends read-only templates directly but asks for explicit objects before analysis or summary', async () => {
    const wrapper = mount(AgentPanel)
    const buttons = wrapper.findAll('.shortcuts button')
    expect(buttons.map(b => b.text())).toEqual(['查看跟进事件','总结群聊消息','查询等我回复的问题','分析事件进展'])
    await buttons[0].trigger('click')
    expect(model.send).toHaveBeenCalledOnce()
    await buttons[3].trigger('click')
    expect(wrapper.find('dialog').exists()).toBe(true)
    expect(model.send).toHaveBeenCalledOnce()
    expect(model.draft.value.chips).toEqual([])
    wrapper.unmount()
  })

  it('locks new, context, and composer controls while an active run owns the panel', () => {
    model.locked.value = true
    const wrapper = mount(AgentPanel)
    expect(wrapper.get('.new').attributes('disabled')).toBeDefined()
    expect(wrapper.get('textarea').attributes('disabled')).toBeDefined()
    expect(wrapper.get('.context-trigger').attributes('disabled')).toBeDefined()
    expect(wrapper.findAll('.shortcuts button').every((button) => button.attributes('disabled') !== undefined)).toBe(true)
  })
})
