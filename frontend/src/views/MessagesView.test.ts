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
