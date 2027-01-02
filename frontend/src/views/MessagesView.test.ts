// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { components } from '../api/generated'
import MessagesView from './MessagesView.vue'
import { useAuth } from '../stores/auth'

const mocks = vi.hoisted(() => ({
  conversations: vi.fn(),
  getMessageContext: vi.fn(),
  startChatStream: vi.fn(() => ({ close: vi.fn(), done: Promise.resolve() })),
}))

vi.mock('../api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/client')>()),
  api: { conversations: mocks.conversations },
}))
vi.mock('../api/history', () => ({ getMessageContext: mocks.getMessageContext }))
vi.mock('../sse/chat', () => ({ startChatStream: mocks.startChatStream }))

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

const summary = {
  id: 4,
  code: 'C004',
  type: 'GROUP',
  name: '服务保障群',
  memberCount: 2,
  lastMessage: null,
  hasMention: false,
} satisfies Schemas['ConversationSummary']

const anchor = {
  id: 803,
  code: 'MA000803',
  conversationId: 4,
  senderId: 2,
  senderName: '周明',
  senderPosition: '值班主管',
  content: '请确认窗口。',
  sentAt: '2026-12-28T10:20:00+08:00',
} satisfies Schemas['Message']

function makeRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/messages', component: MessagesView },
      { path: '/work', component: { template: '<div />' } },
      { path: '/work/event/:id', component: { template: '<div />' } },
      { path: '/login', component: { template: '<div />' } },
    ],
  })
}

async function mountView(path: string) {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.$patch({ token: 'jwt-token', user })
  const router = makeRouter()
  await router.push(path)
  const view = mount(MessagesView, {
    global: {
      plugins: [pinia, router],
      stubs: {
        AppIcon: { template: '<span />' },
        ConversationRoom: {
          name: 'ConversationRoom',
          props: ['id', 'summary', 'anchorId', 'backQuery', 'backPath'],
          template: '<div data-room :data-id="id" :data-anchor="anchorId" :data-back="backPath"><span>{{ id }}</span></div>',
        },
      },
    },
  })
  await flushPromises()
  return { view, router }
}

beforeEach(() => {
  vi.resetAllMocks()
  mocks.startChatStream.mockReturnValue({ close: vi.fn(), done: Promise.resolve() })
  mocks.conversations.mockResolvedValue({ page: 1, pageSize: 20, total: 1, items: [summary] })
  mocks.getMessageContext.mockResolvedValue({ conversation: summary, anchor, before: [], after: [] })
})

afterEach(() => {
  document.body.innerHTML = ''
  sessionStorage.clear()
})

it('resolves a message deep link to its conversation and preserves a safe work return path', async () => {
  const from = encodeURIComponent('/work/event/11?questions=7')
  const { view } = await mountView(`/messages?messageId=${anchor.id}&from=${from}`)

  expect(mocks.getMessageContext).toHaveBeenCalledWith(
    'jwt-token',
    anchor.id,
    { before: 0, after: 0 },
    expect.any(AbortSignal),
  )
  const room = view.find('[data-room]')
  expect(room.exists()).toBe(true)
  expect(room.attributes('data-id')).toBe(String(summary.id))
  expect(room.attributes('data-anchor')).toBe(String(anchor.id))
  expect(room.attributes('data-back')).toBe('/work/event/11?questions=7')
})

it('rejects an unsafe source return path while keeping the message deep link usable', async () => {
  const { view } = await mountView(`/messages?messageId=${anchor.id}&from=${encodeURIComponent('/admin/users')}`)

  const room = view.find('[data-room]')
  expect(room.exists()).toBe(true)
  expect(room.attributes('data-back')).toBeUndefined()
})

it('invalidates an in-flight list and its count callbacks when the selected conversation is revoked', async () => {
  let finish!: (data: unknown) => void
  mocks.conversations.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
  const { view } = await mountView('/messages?cid=4')
  const staleSignal = mocks.conversations.mock.calls[0][2] as AbortSignal
  const other = { ...summary, id: 5, name: '授权会话' }
  mocks.conversations.mockResolvedValue({ page: 1, pageSize: 20, total: 1, items: [other] })
  view.getComponent({ name: 'ConversationRoom' }).vm.$emit('revoked', 4)
  await flushPromises()
  finish({ page: 1, pageSize: 20, total: 2, items: [summary, other] })
  await flushPromises()
  expect(staleSignal.aborted).toBe(true)
  expect(view.text()).not.toContain(summary.name)
  expect(view.text()).toContain('1 个会话')
  expect(view.text()).toContain(other.name)
  expect(view.find('[data-room]').exists()).toBe(false)
  view.unmount()
})

it('ignores stale filter counts and never reloads a denied anchor during list revalidation', async () => {
  let finish!: (data: unknown) => void
  const delayed = new Promise(resolve => { finish = resolve })
  mocks.conversations.mockResolvedValueOnce({ page: 1, pageSize: 20, total: 1, items: [summary] })
    .mockReturnValueOnce(delayed)
  const { view } = await mountView('/messages?messageId=803')
  mocks.conversations.mockResolvedValue({ page: 1, pageSize: 20, total: 0, items: [] })
  view.getComponent({ name: 'ConversationRoom' }).vm.$emit('revoked', 4)
  await flushPromises()
  finish({ page: 1, pageSize: 1, total: 99, items: [summary] })
  await flushPromises()
  expect(view.text()).not.toContain('99')
  expect(view.text()).not.toContain(summary.name)
  expect(view.find('[data-room]').exists()).toBe(false)
  expect(mocks.getMessageContext).toHaveBeenCalledTimes(1)
  view.unmount()
})

it('filters a revoked row from a stale recheck without replacing another open conversation', async () => {
  const other = { ...summary, id: 5, name: '授权会话' }
  mocks.conversations.mockResolvedValue({ page: 1, pageSize: 20, total: 2, items: [summary, other] })
  const { view } = await mountView('/messages?cid=5')
  view.getComponent({ name: 'ConversationRoom' }).vm.$emit('revoked', 4)
  await flushPromises()
  expect(view.text()).not.toContain(summary.name)
  expect(view.text()).toContain('1 个会话')
  expect(view.get('[data-room]').attributes('data-id')).toBe('5')
  view.unmount()
})
