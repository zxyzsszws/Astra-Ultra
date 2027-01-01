// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import type { components } from '../api/generated'
import SourceMessageModal from './SourceMessageModal.vue'
import { useAuth } from '../stores/auth'
import { ApiError } from '../api/client'

type Schemas = components['schemas']

const mocks = vi.hoisted(() => ({
  getMessageContext: vi.fn(),
  listMessages: vi.fn(),
}))

vi.mock('../api/history', () => ({
  getMessageContext: mocks.getMessageContext,
  listMessages: mocks.listMessages,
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

const older = {
  id: 801,
  code: 'MA000801',
  conversationId: 4,
  senderId: 9,
  senderName: '李敏',
  senderPosition: '工程师',
  content: '今晚窗口能确认吗？',
  sentAt: '2026-12-28T11:58:00+08:00',
  replyTo: null,
  mentions: [],
} satisfies Schemas['Message']

const anchor = {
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

const reply = {
  id: 804,
  code: 'MA000804',
  conversationId: 4,
  senderId: 8,
  senderName: '我',
  senderPosition: '值班员',
  content: '收到，我确认一下。',
  sentAt: '2026-12-28T12:00:00+08:00',
  replyTo: { messageId: 803, senderName: '李敏', contentPreview: '窗口确定了吗？' },
  mentions: [],
} satisfies Schemas['Message']

const context = {
  conversation: {
    id: 4,
    code: 'C004',
    type: 'GROUP',
    name: '高校保障群',
    memberCount: 2,
    lastMessage: null,
    hasMention: false,
  },
  anchor,
  before: [older],
  after: [reply],
} satisfies Schemas['MessageContext']

function mountModal(
  props: Partial<{ messageId: number; conversationId: number; contextOnly: boolean }> = {},
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuth()
  auth.$patch({ token: 'jwt-token', user })
  return mount(SourceMessageModal, {
    props: { messageId: 803, ...props },
    global: { plugins: [pinia] },
  })
}

describe('SourceMessageModal', () => {
  beforeEach(() => {
    mocks.getMessageContext.mockReset().mockResolvedValue(context)
    mocks.listMessages.mockReset().mockResolvedValue({
      items: [],
      hasMore: false,
      nextBeforeId: null,
      nextAfterId: null,
    } satisfies Schemas['MessagePage'])
  })

  it('loads the source context, renders metadata, and highlights the anchor', async () => {
    const wrapper = mountModal({ conversationId: 4, contextOnly: true })
    await flushPromises()

    expect(mocks.getMessageContext).toHaveBeenCalledWith(
      'jwt-token',
      803,
      { before: 6, after: 6 },
      expect.any(AbortSignal),
    )
    expect(wrapper.text()).toContain('消息原文')
    expect(wrapper.text()).toContain('MA000803')
    expect(wrapper.text()).toContain('高校保障群')
    expect(wrapper.text()).toContain('只读背景')
    expect(wrapper.get('#source-message-803').classes()).toContain('anchor')
  })

  it('locates a referenced message and loads older context in front', async () => {
    const wrapper = mountModal()
    await flushPromises()

    await wrapper.get('[data-message-id="804"] .reply-preview').trigger('click')
    expect(wrapper.get('#source-message-803').classes()).toContain('anchor')

    const oldest = { ...older, id: 799, code: 'MA000799', content: '更早的记录。' }
    mocks.listMessages.mockResolvedValueOnce({
      items: [oldest],
      hasMore: false,
      nextBeforeId: null,
      nextAfterId: null,
    } satisfies Schemas['MessagePage'])
    await wrapper.get('[data-action="load-older"]').trigger('click')
    await flushPromises()

    expect(mocks.listMessages).toHaveBeenCalledWith(
      'jwt-token',
      4,
      { beforeId: 801, limit: 12 },
      expect.any(AbortSignal),
    )
    expect(wrapper.text()).toContain('更早的记录。')
    expect(wrapper.get('#source-message-803').classes()).toContain('anchor')
  })

  it('aborts older pages when the source changes and accepts paging on the new anchor', async () => {
    const wrapper = mountModal()
    await flushPromises()
    let finish!: () => void
    mocks.listMessages.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = () => resolve({ items: [{ ...older, id: 782, content: '旧窗口' }], hasMore: false })
        }),
    )
    await wrapper.get('[data-action="load-older"]').trigger('click')
    const signal = mocks.listMessages.mock.calls[0][3] as AbortSignal
    mocks.getMessageContext.mockResolvedValueOnce({ ...context, anchor: reply, after: [] })
    await wrapper.setProps({ messageId: 804 })
    await flushPromises()
    finish()
    await flushPromises()
    expect(signal.aborted).toBe(true)
    expect(wrapper.text()).not.toContain('旧窗口')
    expect(wrapper.get('[data-action="load-older"]').attributes('disabled')).toBeUndefined()
    expect(wrapper.get('#source-message-804').classes()).toContain('anchor')
    wrapper.unmount()
  })

  it.each([403, 404])('clears previously visible content after a %i conversation page', async (status) => {
    const wrapper = mountModal()
    await flushPromises()
    mocks.listMessages.mockRejectedValueOnce(new ApiError(status))
    await wrapper.get('[data-action="load-older"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[role=alert]').text()).toContain('无权查看')
    expect(wrapper.text()).not.toContain(anchor.content)
    expect(wrapper.find('[data-action="open-conversation"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('keeps a newer cached selection when an earlier remote reference arrives late', async () => {
    mocks.getMessageContext.mockResolvedValueOnce({
      ...context,
      before: [{ ...older, replyTo: { messageId: 700 } }],
    })
    const wrapper = mountModal()
    await flushPromises()
    let finish!: () => void
    mocks.getMessageContext.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = () => resolve({ ...context, anchor: { ...older, id: 700, content: '较早引用' } })
        }),
    )
    await wrapper.get('[data-reply-id="700"]').trigger('click')
    await wrapper.get('[data-reply-id="803"]').trigger('click')
    finish()
    await flushPromises()
    expect(wrapper.get('#source-message-803').classes()).toContain('anchor')
    expect(wrapper.text()).not.toContain('较早引用')
    wrapper.unmount()
  })

  it('opens the conversation at the anchor without a question id', async () => {
    const wrapper = mountModal()
    await flushPromises()

    await wrapper.get('[data-action="open-conversation"]').trigger('click')
    expect(wrapper.emitted('openConversation')).toEqual([[4, 803]])
    expect(wrapper.emitted('close')).toHaveLength(1)
  })

  it('shows an actionable failure and retries the context request', async () => {
    mocks.getMessageContext.mockRejectedValueOnce(new Error('network'))
    const wrapper = mountModal()
    await flushPromises()
    expect(wrapper.text()).toContain('无法查看该消息')
    expect(wrapper.text()).toContain('消息加载失败，请稍后重试。')

    await wrapper.get('[data-action="retry"]').trigger('click')
    await flushPromises()
    expect(mocks.getMessageContext).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('窗口确定了吗？')
  })
})
