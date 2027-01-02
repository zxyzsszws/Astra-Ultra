// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import type { components } from '../api/generated'
import { useAuth } from '../stores/auth'
import { beginSession, endSession } from '../stores/sessionState'
import WorkbenchReply from './WorkbenchReply.vue'
import { conversationDetail } from '../api/conversation'

vi.mock('../api/conversation', () => ({ conversationDetail: vi.fn() }))

const { conversations, replyInWorkbench, createReplyIdempotencyKey } = vi.hoisted(() => ({
  createReplyIdempotencyKey: vi.fn(() => 'reply-key-test'),
  conversations: vi.fn(),
  replyInWorkbench: vi.fn(),
}))

vi.mock('../api/client', async (original) => {
  const actual = await original<typeof import('../api/client')>()
  return { ...actual, api: { ...actual.api, conversations } }
})
vi.mock('../api/reply', () => ({
  createReplyIdempotencyKey,
  replyInWorkbench,
}))

type Schemas = components['schemas']

const user = {
  id: 8,
  account: 'U008',
  name: '测试用户',
  departmentId: 3,
  departmentName: '协同中心',
  position: '值班员',
  role: 'OPS',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies Schemas['UserProfile']

const conversation = {
  id: 4,
  code: 'C004',
  type: 'GROUP',
  name: '高校保障群',
  memberCount: 12,
  lastMessage: null,
  hasMention: false,
  canSend: true,
} satisfies Schemas['ConversationSummary']

const direct = {
  ...conversation,
  id: 5,
  code: 'C005',
  type: 'DIRECT',
  name: '李敏',
  memberCount: 2,
} satisfies Schemas['ConversationSummary']

const question = {
  id: 20,
  code: 'Q-101',
  eventId: 2,
  eventCode: 'YS-1102',
  title: '剩余高校复测进度',
  questionText: '剩余两所高校的复测窗口是否确定？',
  askedBy: { id: 9, name: '李敏' },
  askedAt: '2026-12-24T10:12:00+08:00',
  assignee: { id: 8, name: '测试用户' },
  status: 'OPEN',
  kind: '咨询',
  topic: '复测',
  sourceMessageIds: [803],
  replies: [],
} satisfies Schemas['Question']

const detail = {
  itemType: 'event',
  itemId: 2,
  eventId: 2,
  code: 'YS-1102',
  title: '三所高校晚高峰专线复测保障',
  pendingTags: ['等我答'],
  sources: [{ id: 803, code: 'MA000803', conversationId: 4 }],
  progress: { summary: '两所高校已完成复测。', evidenceTime: null, messageIds: [803] },
  nextStep: '今晚复测第三所高校。',
  ownerName: '测试用户',
  related: true,
  questions: [question],
  tasks: [],
  evidence: [
    {
      id: 1,
      messageId: 803,
      messageCode: 'MA000803',
      conversationName: '高校保障群',
      conversationId: 4,
      senderId: 8,
      senderName: '测试用户',
      sentAt: '2026-12-26T14:20:00+08:00',
      summary: '已复测两所高校。',
      stage: '进展',
      kind: '进展',
      useType: 'NORMAL',
    },
  ],
} satisfies Schemas['WorkbenchDetail']

const result = {
  deduplicated: false,
  message: {
    id: 804,
    code: 'MA000804',
    conversationId: 4,
    senderId: 8,
    senderName: '测试用户',
    content: '今晚可以复测。',
    sentAt: '2026-12-28T12:01:00+08:00',
  },
  question: { id: 20, code: 'Q-101', title: question.title, status: 'REPLIED', eventId: 2 },
} satisfies Schemas['WorkbenchReplyResult']

let view: VueWrapper

async function open(
  options: { questionId?: number; compact?: boolean; useMockConversationPages?: boolean; detail?: Schemas['WorkbenchDetail'] } = {},
  replyDrafts = new Map(),
) {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = user
  if (!options.useMockConversationPages) {
    conversations.mockResolvedValue({ items: [conversation, direct], page: 1, pageSize: 100, total: 2 })
  }
  replyInWorkbench.mockResolvedValue(result)
  view = mount(WorkbenchReply, {
    props: { detail: options.detail ?? detail, ...options },
    global: { plugins: [pinia], provide: { replyDrafts } },
  })
  await flushPromises()
  return view
}

beforeEach(() => {
  createReplyIdempotencyKey.mockClear()
  conversations.mockReset()
  replyInWorkbench.mockReset()
  vi.mocked(conversationDetail).mockReset()
})

afterEach(() => view?.unmount())

describe('WorkbenchReply', () => {
  it('resolves the selected unnamed direct recipient before enabling either keyboard or button delivery', async () => {
    conversations.mockResolvedValue({
      items: [conversation, { ...direct, name: '' }],
      total: 2,
      pageSize: 100,
      page: 1,
    })
    vi.mocked(conversationDetail)
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({
        id: 5,
        type: 'DIRECT',
        code: 'C005',
        name: '',
        members: [user, { ...user, id: 9, account: 'U009', name: '李敏' } as Schemas['UserSummary']],
        visibleMessageCount: 0,
        canSend: true,
      })
    await open({ useMockConversationPages: true })
    expect(conversationDetail).not.toHaveBeenCalled()
    await view.get('select[aria-label="回复到"]').setValue('5')
    await flushPromises()
    await view.get('textarea').setValue('今晚复测')
    expect(view.get('[type=submit]').attributes('disabled')).toBeDefined()
    await view.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    expect(replyInWorkbench).not.toHaveBeenCalled()
    await view.get('.reply-warning button').trigger('click')
    await flushPromises()
    expect(conversationDetail).toHaveBeenLastCalledWith('jwt-token', 5, expect.any(AbortSignal))
    expect(view.get('.reply-footer').text()).toContain('发送到「李敏」')
    expect(view.get('[type=submit]').attributes('disabled')).toBeUndefined()
  })
  it('retries across remounts and resets the key on explicit cancellation', async () => {
    const drafts = new Map()
    await open({ questionId: 20 }, drafts)
    replyInWorkbench.mockRejectedValueOnce(new Error()).mockRejectedValueOnce(new Error())
    await view.get('textarea').setValue('保留正文')
    await view.get('button[type=submit]').trigger('click')
    await flushPromises()
    view.unmount()
    await open({ questionId: 20 }, drafts)
    await view.get('button[type=submit]').trigger('click')
    await flushPromises()
    expect(replyInWorkbench).toHaveBeenCalledTimes(2)
    expect(createReplyIdempotencyKey).toHaveBeenCalledTimes(1)
    await view.get('.ghost').trigger('click')
    await view.get('textarea').setValue('保留正文')
    await view.get('button[type=submit]').trigger('click')
    await flushPromises()
    expect(createReplyIdempotencyKey).toHaveBeenCalledTimes(2)
    expect(view.get('.reply-success').text()).toContain('已发送到')
  })

  it('limits evidence to five and drops revoked citations after a detail refresh', async () => {
    await open({ questionId: 20 })
    const evidence = Array.from({ length: 6 }, (_, index) => ({
      ...detail.evidence[0],
      messageId: 803 + index,
      id: 1 + index,
    }))
    await view.setProps({ detail: { ...detail, evidence } })
    await view.get('[aria-label="引用证据"]').trigger('click')
    const boxes = view.findAll('input[type=checkbox]')
    for (const box of boxes.slice(0, 5)) await box.setValue(true)
    expect(boxes[5].attributes('disabled')).toBeDefined()
    await boxes[2].setValue(false)
    expect(boxes[5].attributes('disabled')).toBeUndefined()
    await view.get('[aria-label="完成引用"]').trigger('click')
    await view.setProps({ detail: { ...detail, evidence: [evidence[1]] } })
    expect(view.findAll('.citation-chip')).toHaveLength(1)
    await view.get('textarea').setValue('更新')
    await view.get('button[type=submit]').trigger('click')
    expect(replyInWorkbench.mock.calls[0][1].citedMessageIds).toEqual([804])
  })

  it('does not clear an unrelated draft or announce success there after changing questions', async () => {
    await open()
    await view.get('textarea').setValue('普通消息')
    await view.setProps({ questionId: 20 })
    await view.get('textarea').setValue('问题回复')
    let finish!: () => void
    replyInWorkbench.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = () => resolve(result)
        }),
    )
    await view.get('button[type=submit]').trigger('click')
    expect(view.get('.ghost').attributes('disabled')).toBeDefined()
    await view.setProps({ questionId: undefined })
    finish()
    await flushPromises()
    expect(view.get('textarea').element.value).toBe('普通消息')
    expect(view.find('.reply-success').exists()).toBe(false)
    await view.setProps({ questionId: 20 })
    expect(view.get('textarea').element.value).toBe('')
  })
  it('loads conversations, selects the question source conversation, and exposes evidence candidates', async () => {
    await open({ questionId: 20 })

    expect(conversations).toHaveBeenCalledWith(
      'jwt-token',
      { filter: 'all', page: 1, pageSize: 100 },
      expect.any(AbortSignal),
    )
    expect((view.get('select[aria-label="回复到"]').element as HTMLSelectElement).value).toBe('4')
    expect(view.get('select[aria-label="关联问题"]').element).toHaveProperty('value', '20')
    await view.get('button[aria-label="引用证据"]').trigger('click')
    expect(view.text()).toContain('MA000803')
    expect(view.text()).toContain('将关联问题 Q-101')
  })

  it('deduplicates multiple source messages from the same conversation before preselecting it', async () => {
    const sameConversationDetail = {
      ...detail,
      sources: [
        ...detail.sources,
        { id: 804, code: 'MA000804', conversationId: 4 },
      ],
      questions: [{ ...question, sourceMessageIds: [803, 804] }],
    } satisfies Schemas['WorkbenchDetail']

    await open({ questionId: 20, detail: sameConversationDetail })

    expect((view.get('select[aria-label="回复到"]').element as HTMLSelectElement).value).toBe('4')
  })

  it.each([
    {
      name: 'without a source',
      detail: { ...detail, questions: [{ ...question, sourceMessageIds: [] }] },
    },
    {
      name: 'with an unmapped source field',
      detail: { ...detail, sources: [{ id: 803, code: 'MA000803' } as Schemas['SourceMessageRef'] & { conversationId?: number }] },
    },
    {
      name: 'with sources from different conversations',
      detail: {
        ...detail,
        sources: [
          { id: 803, code: 'MA000803', conversationId: 4 },
          { id: 804, code: 'MA000804', conversationId: 5 },
        ],
        questions: [{ ...question, sourceMessageIds: [803, 804] }],
      },
    },
  ])('keeps the target empty and blocks both send paths when the source is $name', async ({ detail: ambiguousDetail }) => {
    conversations.mockResolvedValue({
      items: [{ ...direct, id: 5 }, conversation],
      total: 2,
      pageSize: 100,
      page: 1,
    })
    await open({ questionId: 20, detail: ambiguousDetail })

    expect((view.get('select[aria-label="回复到"]').element as HTMLSelectElement).value).toBe('')
    expect(view.text()).toContain('请手动选择')
    await view.get('textarea').setValue('来源不明确时不得发送')
    await view.get('[type="submit"]').trigger('click')
    await view.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    await flushPromises()

    expect(replyInWorkbench).not.toHaveBeenCalled()
  })

  it('does not borrow an unrelated writable conversation when the unique source is read-only', async () => {
    const readOnlySource = { ...conversation, id: 4, canSend: false }
    const writableUnrelated = { ...direct, id: 5, canSend: true }
    conversations.mockResolvedValue({ items: [readOnlySource, writableUnrelated], total: 2, pageSize: 100, page: 1 })

    await open({ questionId: 20, detail, useMockConversationPages: true })

    expect((view.get('select[aria-label="回复到"]').element as HTMLSelectElement).value).toBe('')
    expect(view.text()).toContain('手动选择')
    await view.get('textarea').setValue('只读来源不得自动改投')
    await view.get('[type="submit"]').trigger('click')
    expect(replyInWorkbench).not.toHaveBeenCalled()
  })

  it('uses the manually selected target for an ambiguous question', async () => {
    const crossConversationDetail = {
      ...detail,
      sources: [
        { id: 803, code: 'MA000803', conversationId: 4 },
        { id: 804, code: 'MA000804', conversationId: 5 },
      ],
      questions: [{ ...question, sourceMessageIds: [803, 804] }],
    } satisfies Schemas['WorkbenchDetail']
    conversations.mockResolvedValue({ items: [{ ...direct, id: 5 }, conversation], total: 2, pageSize: 100, page: 1 })

    await open({ questionId: 20, detail: crossConversationDetail })
    await view.get('select[aria-label="回复到"]').setValue('5')
    await view.get('textarea').setValue('手选目标后发送')
    await view.get('[type="submit"]').trigger('click')
    await flushPromises()

    expect(replyInWorkbench).toHaveBeenCalledWith(
      'jwt-token',
      { targetConversationId: 5, questionId: 20, content: '手选目标后发送' },
      'reply-key-test',
    )
  })

  it('keeps a no-source draft body when the user chooses a target manually', async () => {
    const noSourceDetail = { ...detail, questions: [{ ...question, sourceMessageIds: [] }] }
    conversations.mockResolvedValue({ items: [{ ...direct, id: 5 }, conversation], total: 2, pageSize: 100, page: 1 })

    await open({ questionId: 20, detail: noSourceDetail })
    await view.get('textarea').setValue('先写好再选择会话')
    await view.get('select[aria-label="回复到"]').setValue('5')

    expect((view.get('textarea').element as HTMLTextAreaElement).value).toBe('先写好再选择会话')
    await view.get('[type="submit"]').trigger('click')
    await flushPromises()

    expect(replyInWorkbench).toHaveBeenCalledWith(
      'jwt-token',
      { targetConversationId: 5, questionId: 20, content: '先写好再选择会话' },
      'reply-key-test',
    )
  })

  it('restores the compact reply target and its draft only while the target is writable', async () => {
    beginSession(user.id, user.role, true)
    try {
      await open({ questionId: 20, compact: true })
      await view.get('select[aria-label="回复到"]').setValue('5')
      await view.get('textarea').setValue('发送给手选会话的草稿')
      view.unmount()
      await open({ questionId: 20, compact: true })
      expect(view.get('select[aria-label="回复到"]').element).toHaveProperty('value', '5')
      expect(view.get('textarea').element).toHaveProperty('value', '发送给手选会话的草稿')
      view.unmount()
      conversations.mockResolvedValue({ items: [conversation], page: 1, pageSize: 100, total: 1 })
      await open({ questionId: 20, compact: true, useMockConversationPages: true })
      expect(view.get('select[aria-label="回复到"]').element).toHaveProperty('value', '')
      expect(view.get('textarea').element).toHaveProperty('value', '')
      expect(view.get('button[type=submit]').attributes('disabled')).toBeDefined()
    } finally {
      endSession()
    }
  })

  it('keeps ordinary event messages unbound and omits questionId after manual selection', async () => {
    conversations.mockResolvedValue({ items: [{ ...direct, id: 5 }, conversation], total: 2, pageSize: 100, page: 1 })
    await open({ detail })

    expect((view.get('select[aria-label="回复到"]').element as HTMLSelectElement).value).toBe('')
    await view.get('textarea').setValue('普通消息')
    await view.get('[type="submit"]').trigger('click')
    await view.get('textarea').trigger('keydown', { key: 'Enter', ctrlKey: true })
    expect(replyInWorkbench).not.toHaveBeenCalled()

    await view.get('select[aria-label="回复到"]').setValue('5')
    await view.get('textarea').setValue('普通消息')
    await view.get('[type="submit"]').trigger('click')
    await flushPromises()

    expect(replyInWorkbench).toHaveBeenCalledWith(
      'jwt-token',
      { targetConversationId: 5, content: '普通消息' },
      'reply-key-test',
    )
  })

  it('clears selected citations when the manually selected target changes', async () => {
    const evidenceInOtherConversation = {
      ...detail.evidence[0],
      id: 2,
      messageId: 804,
      messageCode: 'MA000804',
      conversationId: 5,
      conversationName: direct.name,
    }
    const detailWithTwoConversations = { ...detail, evidence: [...detail.evidence, evidenceInOtherConversation] }
    conversations.mockResolvedValue({ items: [conversation, direct], total: 2, pageSize: 100, page: 1 })
    await open({ questionId: 20, detail: detailWithTwoConversations })
    await view.get('[aria-label="引用证据"]').trigger('click')
    await view.findAll('input[type="checkbox"]')[0].setValue(true)
    await view.get('[aria-label="完成引用"]').trigger('click')
    expect(view.findAll('.citation-chip')).toHaveLength(1)

    await view.get('select[aria-label="回复到"]').setValue('5')

    expect(view.findAll('.citation-chip')).toHaveLength(0)
  })

  it('continues formal conversation pagination beyond the first 100 results', async () => {
    const largeList = Array.from({ length: 101 }, (_, index) =>
      index === 0
        ? conversation
        : { ...conversation, id: 1000 + index, code: `C${1000 + index}`, name: `群聊 ${index}` },
    )
    conversations.mockImplementation((_token, query) => {
      const page = Number((query as { page?: number }).page ?? 1)
      return Promise.resolve({
        items: page === 1 ? largeList.slice(0, 100) : largeList.slice(100),
        page,
        pageSize: 100,
        total: largeList.length,
      })
    })

    await open({ questionId: 20, useMockConversationPages: true })

    expect(conversations.mock.calls.map((call) => (call[1] as { page?: number }).page)).toEqual([1, 2])
    expect(view.findAll('select[aria-label="回复到"] option')).toHaveLength(102)
    expect((view.get('select[aria-label="回复到"]').element as HTMLSelectElement).value).toBe('4')
  })

  it.each(['duplicate', 'empty'] as const)('stops pagination on an abnormal %s page', async (mode) => {
    conversations.mockImplementation((_token, query) => {
      const page = Number((query as { page?: number }).page ?? 1)
      return Promise.resolve({
        items: page === 1 ? [conversation] : mode === 'duplicate' ? [conversation] : [],
        page,
        pageSize: 100,
        total: 250,
      })
    })

    await open({ questionId: 20, useMockConversationPages: true })

    expect(conversations.mock.calls.map((call) => (call[1] as { page?: number }).page)).toEqual([1, 2])
  })

  it('sends selected evidence, emits the result, and clears the draft after success', async () => {
    await open({ questionId: 20 })
    await view.get('textarea').setValue('今晚可以复测。')
    await view.get('button[aria-label="引用证据"]').trigger('click')
    await view.get('input[type="checkbox"]').setValue(true)
    await view.get('button[aria-label="完成引用"]').trigger('click')
    await view.get('button[type="submit"]').trigger('click')
    await flushPromises()

    expect(replyInWorkbench).toHaveBeenCalledWith(
      'jwt-token',
      {
        targetConversationId: 4,
        questionId: 20,
        content: '今晚可以复测。',
        citedMessageIds: [803],
      },
      'reply-key-test',
    )
    expect(view.emitted('sent')?.[0]).toEqual([result])
    expect((view.get('textarea').element as HTMLTextAreaElement).value).toBe('')
  })

  it('keeps the same idempotency key and draft for a failed retry', async () => {
    await open({ questionId: 20 })
    replyInWorkbench.mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce(result)
    await view.get('textarea').setValue('稍后复测。')
    await view.get('button[type="submit"]').trigger('click')
    await flushPromises()
    expect(view.get('[role="alert"]').text()).toContain('未能发送')
    await view.get('button[aria-label="重试发送"]').trigger('click')
    await flushPromises()
    expect(replyInWorkbench).toHaveBeenNthCalledWith(
      1,
      'jwt-token',
      expect.objectContaining({ content: '稍后复测。' }),
      'reply-key-test',
    )
    expect(replyInWorkbench).toHaveBeenNthCalledWith(
      2,
      'jwt-token',
      expect.objectContaining({ content: '稍后复测。' }),
      'reply-key-test',
    )
  })

  it('preserves separate drafts when switching target conversations', async () => {
    await open({ questionId: 20 })
    await view.get('textarea').setValue('发群里的草稿')
    await view.get('select[aria-label="回复到"]').setValue('5')
    await view.get('textarea').setValue('发给李敏的草稿')
    await view.get('select[aria-label="回复到"]').setValue('4')
    expect((view.get('textarea').element as HTMLTextAreaElement).value).toBe('发群里的草稿')
    await view.get('select[aria-label="回复到"]').setValue('5')
    expect((view.get('textarea').element as HTMLTextAreaElement).value).toBe('发给李敏的草稿')
  })

  it('removes incompatible evidence and explains the cleanup when the target changes', async () => {
    await open({ questionId: 20 })
    await view.get('button[aria-label="引用证据"]').trigger('click')
    await view.get('input[type="checkbox"]').setValue(true)
    await view.get('button[aria-label="完成引用"]').trigger('click')
    expect(view.text()).toContain('MA000803')

    await view.get('select[aria-label="回复到"]').setValue('5')
    expect(view.text()).toContain('已移除 1 条不属于目标会话的引用证据')
    expect(view.text()).not.toContain('MA000803 测试用户：已复测两所高校。')
  })
})
