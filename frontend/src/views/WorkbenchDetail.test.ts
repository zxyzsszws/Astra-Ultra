// @vitest-environment jsdom
import { expect, it, vi, beforeEach, afterEach } from 'vitest'
import { createPinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useAuth } from '../stores/auth'
import { getWorkbenchItem } from '../api/workbench'
import { ApiError } from '../api/client'
import type { components } from '../api/generated'
import WorkbenchDetail from './WorkbenchDetail.vue'

vi.mock('../api/workbench', async (orig) => ({
  ...(await orig<typeof import('../api/workbench')>()),
  getWorkbenchItem: vi.fn(),
}))
const get = vi.mocked(getWorkbenchItem)
const row = {
  id: 7,
  code: 'Q7',
  eventId: 11,
  eventCode: 'E11',
  title: '窗口确认',
  questionText: '是否已通知？',
  askedBy: { id: 4, name: '李华' },
  askedAt: '2026-12-28T09:00:00Z',
  status: 'OPEN',
  kind: '业务',
  topic: '通知',
  sourceMessageIds: [8],
  replies: [],
} satisfies components['schemas']['Question']
const item = {
  itemType: 'event',
  itemId: 11,
  eventId: 11,
  code: 'E11',
  title: '机房改造',
  pendingTags: ['我要做'],
  sources: [{ id: 8, code: 'M8', conversationId: 2 }],
  progress: { summary: '勘察完成', evidenceTime: null, messageIds: [8, 999] },
  nextStep: '安排施工',
  ownerName: '李维',
  related: true,
  questions: [row],
  tasks: [],
  evidence: [],
} satisfies components['schemas']['WorkbenchDetail']
let view: VueWrapper
async function open(path = '/work/event/11?issue=7&filter=other&page=2&q=box') {
  const pinia = createPinia()
  useAuth(pinia).token = 'test'
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/work/:itemType/:itemId', component: WorkbenchDetail },
      { path: '/work', component: { template: '<main/>' } },
    ],
  })
  await router.push(path)
  view = mount(WorkbenchDetail, {
    global: {
      plugins: [pinia, router],
      stubs: {
        WorkbenchReply: { props: ['questionId'], template: '<div data-reply>{{questionId}}</div>' },
        WorkbenchTasks: true,
        SourceMessageModal: { props: ['messageId'], template: '<div data-source>{{messageId}}</div>' },
      },
    },
  })
  await flushPromises()
  return router
}
beforeEach(() => {
  get.mockReset().mockResolvedValue(item)
})
afterEach(() => view?.unmount())
it('selects the visible issue, opens only visible sources and preserves search context', async () => {
  const router = await open()
  expect(view.get('[data-reply]').text()).toBe('7')
  expect(view.text()).toContain('勘察完成')
  expect(view.text()).not.toContain('999')
  await view.get('button[title="M8"]').trigger('click')
  expect(view.get('[data-source]').text()).toBe('8')
  await view.get('a').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ filter: 'other', page: '2', q: 'box' })
})
it('does not bind a forged issue parameter or show stale data after permission loss', async () => {
  const router = await open('/work/event/11?issue=999')
  expect(view.get('[data-reply]').text()).toBe('')
  get.mockRejectedValueOnce(new ApiError(403))
  await router.push('/work/event/12')
  await flushPromises()
  expect(view.text()).not.toContain(item.title)
  expect(view.text()).toContain('无法查看')
})
it('renders a standalone question without requiring an event', async () => {
  get.mockResolvedValueOnce({
    ...item,
    itemType: 'question',
    eventId: null,
    itemId: 7,
    questions: [{ ...row, eventId: null, eventCode: null }],
  })
  await open('/work/question/7')
  expect(view.text()).toContain(row.questionText)
  expect(view.get('[data-reply]').text()).toBe('7')
})
it('does not issue requests for unsafe numeric IDs', async () => {
  await open('/work/event/99999999999999999999')
  expect(get).not.toHaveBeenCalled()
  expect(view.text()).toContain('无法查看')
})
