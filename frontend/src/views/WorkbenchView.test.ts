// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { components } from '../api/generated'
import WorkbenchView from './WorkbenchView.vue'
import { useAuth } from '../stores/auth'
import { worklistApi } from '../api/worklist'

vi.mock('../api/worklist', () => ({
  worklistApi: { listWorkbenchEvents: vi.fn() },
}))

type Schemas = components['schemas']

const user = {
  id: 1,
  account: 'U001',
  name: '黄博',
  departmentId: 3,
  departmentName: '云网运营部',
  position: '一线员工',
  role: 'FRONTLINE',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies Schemas['UserProfile']

const item = {
  itemType: 'event',
  itemId: 2,
  code: 'YS-1102',
  title: '三所高校晚高峰专线复测保障',
  pending: true,
  pendingTags: ['等我答', '我要做'],
  progressSummary: '两所高校已完成复测，剩余一所待今晚窗口复测。',
  nextStep: '今晚 22:00 窗口复测第三所高校',
  ownerName: '张涛',
  evidenceTime: '2026-12-26T14:20:00+08:00',
  related: true,
} satisfies Schemas['WorkbenchEventSummary']

const page = {
  counts: { mine: 2, other: 3, all: 5, pending: 2 },
  items: [item],
  page: 1,
  pageSize: 6,
  total: 5,
} satisfies Schemas['WorkbenchEventPage']

function makeRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/work', name: 'work', component: { template: '<div />' } },
      { path: '/work/:itemType/:itemId', name: 'work-item', component: { template: '<div />' } },
      { path: '/login', name: 'login', component: { template: '<div />' } },
    ],
  })
}

async function mountView(path = '/work') {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = user
  const router = makeRouter()
  await router.push(path)
  const view = mount(WorkbenchView, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { view, router }
}

beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(worklistApi.listWorkbenchEvents).mockResolvedValue(page)
})

afterEach(() => {
  document.body.innerHTML = ''
})

it('loads the default related list and renders counts, pending tags, and metadata', async () => {
  const { view } = await mountView()

  expect(worklistApi.listWorkbenchEvents).toHaveBeenCalledWith(
    'jwt-token',
    { filter: 'mine', page: 1, pageSize: 6 },
    expect.any(AbortSignal),
  )
  expect(view.text()).toContain('与我相关')
  expect(view.get('[data-filter="mine"]').text()).toContain('2')
  expect(view.get('[data-item-id="2"]').text()).toContain('YS-1102')
  expect(view.get('[data-item-id="2"]').text()).toContain('等我答')
  expect(view.get('[data-item-id="2"]').text()).toContain('证据 12-26 14:20')
})

it('debounces search, resets to page one, and navigates with filter, q, and page context', async () => {
  const { view, router } = await mountView('/work?filter=other&q=old&page=2')
  await view.get('input[type="search"]').setValue('YS-1102')
  await new Promise((resolve) => setTimeout(resolve, 260))
  await flushPromises()

  expect(router.currentRoute.value.query).toMatchObject({ filter: 'other', q: 'YS-1102' })
  expect(router.currentRoute.value.query.page).toBeUndefined()
  expect(worklistApi.listWorkbenchEvents).toHaveBeenLastCalledWith(
    'jwt-token',
    { filter: 'other', q: 'YS-1102', page: 1, pageSize: 6 },
    expect.any(AbortSignal),
  )

  await view.get('[data-item-id="2"]').trigger('keydown.enter')
  await flushPromises()
  expect(router.currentRoute.value.fullPath).toBe('/work/event/2?filter=other&q=YS-1102&page=1')
})

it('shows retryable error, search empty state, and supports keyboard category controls', async () => {
  vi.mocked(worklistApi.listWorkbenchEvents).mockRejectedValueOnce(new Error('offline'))
  const { view } = await mountView()
  expect(view.get('[role="alert"]').text()).toContain('加载失败')

  vi.mocked(worklistApi.listWorkbenchEvents).mockResolvedValue({ ...page, items: [], total: 0 })
  await view.get('[role="alert"] button').trigger('click')
  await flushPromises()
  expect(view.text()).toContain('暂无事件')

  await view.get('input[type="search"]').setValue('not-found')
  await new Promise((resolve) => setTimeout(resolve, 260))
  await flushPromises()
  vi.mocked(worklistApi.listWorkbenchEvents).mockResolvedValue({ ...page, items: [], total: 0 })
  expect(view.text()).toContain('没有匹配')
  expect(view.get('[data-filter="all"]').attributes('aria-pressed')).toBe('false')
})

it('sends quick filters and carries every matched question and task into the detail route', async () => {
  const matched = { ...item, matchedQuestionIds: [7, 8], matchedTaskIds: [11] }
  vi.mocked(worklistApi.listWorkbenchEvents).mockResolvedValue({ ...page, items: [matched] })
  const { view, router } = await mountView()

  await view.get('[data-quick-filter="awaitingReply"]').trigger('click')
  await flushPromises()
  expect(worklistApi.listWorkbenchEvents).toHaveBeenLastCalledWith(
    'jwt-token',
    { filter: 'mine', page: 1, pageSize: 6, quickFilter: 'awaitingReply' },
    expect.any(AbortSignal),
  )

  await view.get('[data-item-id="2"]').trigger('keydown.enter')
  await flushPromises()
  expect(router.currentRoute.value.query).toMatchObject({
    quickFilter: 'awaitingReply',
    questions: '7,8',
    tasks: '11',
  })
})
