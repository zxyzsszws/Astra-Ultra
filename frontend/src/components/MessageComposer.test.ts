// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import type { components } from '../api/generated'
import MessageComposer from './MessageComposer.vue'
import { useAuth } from '../stores/auth'

const { sendMessage, createIdempotencyKey, replyInWorkbench } = vi.hoisted(() => ({
  sendMessage: vi.fn(),
  replyInWorkbench: vi.fn(),
  createIdempotencyKey: vi.fn(() => 'generated-key'),
}))
vi.mock('../api/send', () => ({
  sendMessage,
  createIdempotencyKey,
}))
vi.mock('../api/reply', () => ({
  replyInWorkbench,
  createReplyIdempotencyKey: () => 'bound-key',
}))

type Schemas = components['schemas']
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
const alice = {
  id: 9,
  account: 'U009',
  name: '李敏',
  departmentId: 2,
  departmentName: '运维部',
  position: '工程师',
  role: 'OPS',
  status: 'ACTIVE',
  leaderId: null,
  leaderName: null,
} satisfies Schemas['UserSummary']
const disabled = { ...alice, id: 10, name: '停用用户', status: 'DISABLED' } satisfies Schemas['UserSummary']
const conversation = {
  id: 4,
  canSend: true,
  code: 'C004',
  type: 'GROUP',
  name: '高校保障群',
  members: [user, alice, disabled],
  visibleMessageCount: 2,
} satisfies Schemas['ConversationDetail']
const quote = {
  id: 801,
  code: 'MA000801',
  conversationId: 4,
  senderId: 9,
  senderName: '李敏',
  senderPosition: '工程师',
  content: '窗口确定了吗？',
  sentAt: '2026-12-28T11:59:00+08:00',
} satisfies Schemas['Message']
const sent = {
  id: 802,
  code: 'MA000802',
  conversationId: 4,
  senderId: 8,
  senderName: '我',
  content: '收到',
  sentAt: '2026-12-28T12:00:00+08:00',
} satisfies Schemas['Message']

function mountComposer(
  props: {
    conversation?: Schemas['ConversationDetail']
    quote?: Schemas['Message'] | null
    embedded?: boolean
    questionId?: number
  } = {},
  messageDrafts = new Map(),
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuth()
  auth.$patch({ token: 'token-a', user })
  return mount(MessageComposer, {
    props: { conversation, quote: null, ...props },
    global: { plugins: [pinia], provide: { messageDrafts } },
  })
}

beforeEach(() => {
  createIdempotencyKey.mockClear()
  sendMessage.mockReset()
  replyInWorkbench.mockReset()
  sendMessage.mockResolvedValue({ message: sent, deduplicated: false })
  sessionStorage.clear()
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('MessageComposer', () => {
  it('opens aligned member columns from the button or by typing and supports keyboard filtering', async () => {
    const bob = { ...alice, id: 11, name: '张伟平', position: '运营分析师' }
    const wrapper = mountComposer({ conversation: { ...conversation, members: [...conversation.members, bob] } })
    const textarea = wrapper.get('textarea')
    expect(wrapper.findAll('.composer-row button').map(button => button.text())).toEqual(['@', '发送'])
    await wrapper.get('[aria-label="提及会话成员"]').trigger('click')
    await flushPromises()
    expect(textarea.element.value).toBe('@')
    expect(wrapper.find('[role=listbox]').exists()).toBe(true)
    await textarea.trigger('keydown', { key: 'Escape' })
    await textarea.setValue('')
    await textarea.setValue('@')
    const menu = wrapper.get('.textarea-wrap > .mention-menu')
    expect(menu.findAll('.member-name').map(node => node.text())).toEqual(['李敏', '张伟平'])
    expect(menu.findAll('.member-avatar')).toHaveLength(2)
    expect(menu.findAll('small')).toHaveLength(2)
    await textarea.trigger('keydown', { key: 'ArrowUp' })
    expect(menu.get('[aria-selected=true]').text()).toContain('张伟平')
    await textarea.trigger('keydown', { key: 'ArrowDown' })
    await textarea.trigger('keydown', { key: 'Tab' })
    expect(textarea.element.value).toBe('@李敏 ')
    await textarea.setValue('@不存在')
    expect(wrapper.get('[role=listbox]').text()).toBe('没有匹配的成员')
    await textarea.trigger('keydown', { key: 'Escape' })
    expect(wrapper.find('[role=listbox]').exists()).toBe(false)
    await textarea.setValue('@张')
    expect(wrapper.findAll('[role=option]')).toHaveLength(1)
    await textarea.trigger('keydown', { key: 'Enter' })
    expect(textarea.element.value).toBe('@张伟平 ')
    await wrapper.get('.send-button').trigger('click')
    expect(sendMessage.mock.calls[0][2]).toEqual({ content: '@张伟平', mentionedUserIds: [11] })
  })

  it('shows the read-only notice without an editable field or send action', async () => {
    const wrapper = mountComposer()
    await wrapper.setProps({ readonly: true })
    expect(wrapper.get('.readonly-bar').text()).toContain('当前为只读状态')
    expect(wrapper.find('textarea, .send-button, .mention-menu').exists()).toBe(false)
  })

  it.each([undefined, false])('requires explicit send permission before exposing the editor (%s)', (canSend) => {
    const wrapper = mountComposer({ conversation: { ...conversation, canSend }, quote })
    expect(wrapper.find('textarea, .send-button, .quote-bar').exists()).toBe(false)
    expect(wrapper.find('.readonly-bar').exists()).toBe(true)
    expect(sendMessage).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('isolates question replies from regular chats and restores failed replies across mode changes', async () => {
    const drafts = new Map()
    const question = { id: 7, code: 'Q-007', title: '确认窗口', status: 'REPLIED', eventId: 11 }
    replyInWorkbench
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ message: sent, question, deduplicated: false })
    const props = { embedded: true, questionId: question.id, quote }
    const popup = mountComposer(props, drafts)
    expect(popup.find('[aria-label="提及成员"]').exists()).toBe(false)
    await popup.get('textarea').setValue('收到')
    await popup.get('.send-button').trigger('click')
    await flushPromises()
    expect(popup.get('[role=alert]').text()).toContain('发送失败')
    popup.unmount()
    for (const other of [{}, { embedded: true }, { ...props, questionId: 8 }]) {
      const editor = mountComposer(other, drafts)
      expect(editor.get('textarea').element.value).toBe('')
      editor.unmount()
    }
    const retry = mountComposer(props, drafts)
    expect(retry.get('textarea').element.value).toBe('收到')
    await retry.get('.send-button').trigger('click')
    await flushPromises()
    const call = [
      'token-a',
      { targetConversationId: 4, questionId: 7, content: '收到', replyToMessageId: quote.id },
      'bound-key',
    ]
    expect(replyInWorkbench.mock.calls).toEqual([call, call])
    expect(sendMessage).not.toHaveBeenCalled()
    expect(retry.emitted('answered')).toEqual([[question]])
    expect(retry.emitted('sent')).toEqual([[sent]])
    expect(retry.get('textarea').element.value).toBe('')
    retry.unmount()
  })

  it('preserves the retry key if a late response arrives after reopening the editor', async () => {
    const drafts = new Map()
    let finish!: () => void
    sendMessage.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = () => resolve({ message: sent, deduplicated: false })
        }),
    )
    const old = mountComposer({}, drafts)
    await old.get('textarea').setValue('在途')
    await old.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    old.unmount()
    const current = mountComposer({}, drafts)
    await flushPromises()
    finish()
    await flushPromises()
    await current.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    expect(sendMessage).toHaveBeenCalledTimes(2)
    expect(createIdempotencyKey).toHaveBeenCalledTimes(1)
  })

  it('refuses a reference from another conversation', async () => {
    const wrapper = mountComposer({ quote: { ...quote, conversationId: 5 } })
    await wrapper.get('textarea').setValue('回复')
    await wrapper.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    expect(sendMessage).not.toHaveBeenCalled()
    expect(wrapper.get('[role=alert]').text()).toContain('不属于当前会话')
  })
  it('reuses a failed attempt after remount, then starts a fresh send for identical text', async () => {
    const drafts = new Map()
    sendMessage.mockRejectedValueOnce(new Error('response lost'))
    const first = mountComposer({}, drafts)
    await first.get('textarea').setValue('确认')
    await first.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    await flushPromises()
    first.unmount()
    const second = mountComposer({}, drafts)
    expect(second.get('textarea').element.value).toBe('确认')
    await second.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    await flushPromises()
    expect(sendMessage).toHaveBeenCalledTimes(2)
    expect(createIdempotencyKey).toHaveBeenCalledTimes(1)
    await second.get('textarea').setValue('确认')
    await second.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    expect(createIdempotencyKey).toHaveBeenCalledTimes(2)
  })

  it('keeps the next conversation intact when the previous response is late', async () => {
    let finish!: () => void
    sendMessage.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = () => resolve({ message: sent, deduplicated: false })
        }),
    )
    const wrapper = mountComposer()
    const input = wrapper.get('textarea')
    await input.setValue('草稿甲')
    await wrapper.setProps({ conversation: { ...conversation, id: 5 } })
    await input.setValue('发给乙')
    await input.trigger('keydown', { key: 'Enter', ctrlKey: true })
    await wrapper.setProps({ conversation })
    finish()
    await flushPromises()
    expect(input.element.value).toBe('草稿甲')
    expect(wrapper.emitted('sent')).toBeUndefined()
    expect(wrapper.emitted('clearQuote')).toBeUndefined()
    await wrapper.setProps({ conversation: { ...conversation, id: 5 } })
    expect(input.element.value).toBe('')
  })

  it.each(['removed', 'disabled'])(
    'does not reattach a %s mention or select it during IME composition',
    async (mode) => {
      const wrapper = mountComposer()
      const input = wrapper.get('textarea')
      await input.setValue('@')
      await input.trigger('keydown', { key: 'Enter', isComposing: true })
      expect(input.element.value).toBe('@')
      await wrapper.get('[role=option]').trigger('click')
      if (mode === 'removed') {
        await input.setValue('')
        await input.setValue('@李敏 好')
      } else {
        await wrapper.setProps({
          conversation: { ...conversation, members: [user, { ...alice, status: 'DISABLED' }] },
        })
      }
      await input.trigger('keydown', { key: 'Enter', ctrlKey: true })
      expect(sendMessage.mock.calls[0][2]).not.toHaveProperty('mentionedUserIds')
    },
  )
  it('offers active members except the current user and sends mentions and a quote', async () => {
    const wrapper = mountComposer({ quote })
    const textarea = wrapper.get('textarea')
    await textarea.setValue('@')
    await textarea.trigger('input')
    expect(wrapper.find('[role=listbox]').exists()).toBe(true)
    expect(wrapper.findAll('[role=option]')).toHaveLength(1)
    expect(wrapper.get('.member-name').text()).toBe('李敏')
    expect(wrapper.get('[role=option] small').text()).toBe('工程师')
    await wrapper.get('[role=option]').trigger('click')
    expect((textarea.element as HTMLTextAreaElement).value).toBe('@李敏 ')

    await textarea.setValue('收到 @李敏 ')
    await textarea.trigger('keydown', { key: 'Enter', ctrlKey: true })
    await flushPromises()
    expect(sendMessage).toHaveBeenCalledWith(
      'token-a',
      4,
      { content: '收到 @李敏', replyToMessageId: 801, mentionedUserIds: [9] },
      'generated-key',
    )
    expect(wrapper.emitted('sent')?.[0]).toEqual([sent])
    expect(wrapper.emitted('clearQuote')).toHaveLength(1)
  })

  it('keeps the draft and reuses its idempotency key when retrying', async () => {
    sendMessage.mockRejectedValueOnce(new Error('network down'))
    const wrapper = mountComposer()
    const textarea = wrapper.get('textarea')
    await textarea.setValue('保留这段内容')
    await textarea.trigger('keydown', { key: 'Enter', metaKey: true })
    await flushPromises()
    expect(wrapper.get('[role=alert]').text()).toContain('发送失败')
    expect((textarea.element as HTMLTextAreaElement).value).toBe('保留这段内容')
    await wrapper.get('[role=alert] button').trigger('click')
    await flushPromises()
    expect(sendMessage).toHaveBeenNthCalledWith(1, 'token-a', 4, { content: '保留这段内容' }, 'generated-key')
    expect(sendMessage).toHaveBeenNthCalledWith(2, 'token-a', 4, { content: '保留这段内容' }, 'generated-key')
  })

  it('keeps separate in-memory drafts for each conversation', async () => {
    const wrapper = mountComposer()
    const textarea = wrapper.get('textarea')
    await textarea.setValue('会话四草稿')
    const other = { ...conversation, id: 5, code: 'C005', name: '另一个群' }
    await wrapper.setProps({ conversation: other })
    expect((textarea.element as HTMLTextAreaElement).value).toBe('')
    await textarea.setValue('会话五草稿')
    await wrapper.setProps({ conversation })
    expect((textarea.element as HTMLTextAreaElement).value).toBe('会话四草稿')
  })
})
