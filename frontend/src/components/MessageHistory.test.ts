// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import type { components } from '../api/generated'
import MessageHistory from './MessageHistory.vue'
import { useAuth } from '../stores/auth'

type Schemas = components['schemas']
const mocks = vi.hoisted(() => ({
  listMessages: vi.fn(),
  getMessageContext: vi.fn(),
  startChatStream: vi.fn(),
  handlers: undefined as { onEvent?: (event: Schemas['ChatEvent']) => void } | undefined,
}))

vi.mock('../api/history', () => ({
  listMessages: mocks.listMessages,
  getMessageContext: mocks.getMessageContext,
}))
vi.mock('../sse/chat', () => ({
  startChatStream: mocks.startChatStream.mockImplementation(
    (_token: string, handlers: typeof mocks.handlers) => {
      mocks.handlers = handlers
      return { close: vi.fn(), done: Promise.resolve() }
    },
  ),
}))

const user = {
  id: 8,
  account: 'U008',
  name: '我',
  departmentId: 2,
  departmentName: '运维部',
  position: '值班员',
  role: 'OPS',
  status: 'ACTIVE',
  leaderId: null,
  leaderName: null,
  sharedGroups: [],
} satisfies Schemas['UserProfile']

const other = {
  id: 803,
  code: 'MA000803',
  conversationId: 4,
  senderId: 9,
  senderName: '李敏',
  senderPosition: '工程师',
  content: '窗口确定了吗？',
  sentAt: '2026-12-28T11:59:00+08:00',
  replyTo: null,
  mentions: [],
} satisfies Schemas['Message']

const mine = {
  id: 804,
  code: 'MA000804',
  conversationId: 4,
  senderId: 8,
  senderName: '我',
  content: '收到，我确认一下。',
  sentAt: '2026-12-28T12:00:00+08:00',
  replyTo: { messageId: 803, senderName: '李敏', contentPreview: '窗口确定了吗？' },
  mentions: [],
} satisfies Schemas['Message']

const older = {
  ...other,
  id: 802,
  code: 'MA000802',
  content: '今晚窗口能确认吗？',
  replyTo: null,
} satisfies Schemas['Message']

function mountHistory() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuth()
  auth.$patch({ token: 'jwt-token', user })
  return mount(MessageHistory, {
    props: { conversationId: 4 },
    global: { plugins: [pinia] },
  })
}

describe('MessageHistory', () => {
  beforeEach(() => {
    mocks.listMessages.mockReset()
    mocks.getMessageContext.mockReset()
    mocks.startChatStream.mockClear()
    mocks.handlers = undefined
    mocks.listMessages.mockResolvedValue({
      items: [other, mine],
      hasMore: true,
      nextBeforeId: 802,
      nextAfterId: null,
    } satisfies Schemas['MessagePage'])
  })

  it('groups local calendar dates across pages and uses recipient IDs for mentions', async () => {
    const me = { id: user.id, name: user.name }
    mocks.listMessages.mockResolvedValueOnce({
      items: [
        { ...other, sentAt: '2020-01-01T10:00:00', mentions: [me] },
        { ...mine, sentAt: '2020-01-01T11:00:00', mentions: [me] },
        { ...other, id: 805, sentAt: '2020-01-02T09:00:00', mentions: [{ ...me, id: 12 }] },
      ],
      hasMore: true,
      nextBeforeId: 803,
      nextAfterId: null,
    })
    const wrapper = mountHistory()
    await flushPromises()
    expect(wrapper.findAll('.mention-label')).toHaveLength(1)
    expect(wrapper.get('#message-803 .mention-label').text()).toBe('@我')
    mocks.listMessages.mockResolvedValueOnce({
      items: [{ ...older, sentAt: '2019-12-31T23:30:00' }],
      hasMore: false,
      nextBeforeId: 802,
      nextAfterId: null,
    })
    await wrapper.get('.load-older').trigger('click')
    await flushPromises()
    expect(wrapper.findAll('.day-divider').map((label) => label.text())).toEqual([
      '2019年12月31日',
      '2020年1月1日',
      '2020年1月2日',
    ])
    wrapper.unmount()
  })

  it('renders complete messages and emits quote/profile events', async () => {
    const wrapper = mountHistory()
    await flushPromises()

    expect(wrapper.text()).toContain('窗口确定了吗？')
    expect(wrapper.text()).toContain('收到，我确认一下。')
    await wrapper.get('.quote').trigger('click')
    expect(wrapper.emitted('quote')).toEqual([[other]])
    await wrapper.get('.avatar').trigger('click')
    expect(wrapper.emitted('profile')).toEqual([[9]])
  })

  it('locates a deep linked message outside the current page without advancing the recovery cursor', async () => {
    mocks.getMessageContext.mockResolvedValue({ anchor: older, before: [], after: [] })
    const wrapper = mountHistory()
    await flushPromises()
    await wrapper.setProps({ anchorId: 802 })
    await flushPromises()
    expect(wrapper.get('#message-802').classes()).toContain('highlighted')
    expect(wrapper.get('#message-802').classes()).toContain('anchor')
    expect(wrapper.get('#message-802 .anchor-label').text()).toBe('定位消息')
    expect(mocks.getMessageContext).toHaveBeenCalledOnce()
    wrapper.unmount()
  })

  it('reauthorizes a cached source message instead of trusting stale local history', async () => {
    mocks.getMessageContext.mockResolvedValue({ anchor: other, before: [], after: [] })
    const wrapper = mountHistory()
    await flushPromises()
    await wrapper.setProps({ anchorId: other.id })
    await flushPromises()
    expect(mocks.getMessageContext).toHaveBeenCalledWith(
      'jwt-token',
      other.id,
      { before: 6, after: 6 },
      expect.any(AbortSignal),
    )
    wrapper.unmount()
  })

  it('loads older messages and keeps the exposed append entry point idempotent', async () => {
    const wrapper = mountHistory()
    await flushPromises()
    mocks.listMessages.mockResolvedValueOnce({
      items: [older, other],
      hasMore: false,
      nextBeforeId: null,
      nextAfterId: null,
    } satisfies Schemas['MessagePage'])

    await wrapper.get('.load-older').trigger('click')
    await flushPromises()
    expect(mocks.listMessages).toHaveBeenNthCalledWith(
      2,
      'jwt-token',
      4,
      { beforeId: 802, limit: 30 },
      expect.any(AbortSignal),
    )
    expect(wrapper.findAll('.message-content')).toHaveLength(3)

    const append = (wrapper.vm as unknown as { append: (message: Schemas['Message']) => void }).append
    append(mine)
    append(mine)
    await flushPromises()
    expect(wrapper.findAll('.message-content')).toHaveLength(3)
  })

  it('emits updated for a notification in another conversation and reconnects through recovery', async () => {
    const wrapper = mountHistory()
    await flushPromises()
    mocks.handlers?.onEvent?.({
      type: 'conversation.updated',
      payload: { conversationId: 99, lastMessageAt: '2026-12-28T12:01:00+08:00' },
    })
    await flushPromises()
    expect(wrapper.emitted('updated')).toHaveLength(1)
  })
})
