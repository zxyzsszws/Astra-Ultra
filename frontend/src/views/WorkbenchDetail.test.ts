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

const itemWithMatches = {
  ...item,
  updatedAt: '2026-12-28T12:30:00Z',
  questions: [
    row,
    {
      ...row,
      id: 8,
      code: 'Q8',
      title: '施工窗口',
      questionText: '窗口是否已经确认？',
      askedAt: '2026-12-28T10:00:00Z',
      replies: [
        {
          id: 80,
          messageId: 8,
          repliedBy: { id: 5, name: '周明' },
          content: '已经确认。',
          createdAt: '2026-12-28T11:00:00Z',
        },
      ],
      sourceMessageIds: [8],
    },
  ],
  tasks: [
    {
      id: 31,
      code: 'TASK-31',
      eventId: 11,
      text: '确认施工窗口',
      owner: { id: 4, name: '李华' },
      status: 'ASSIGNED',
      dueText: '2026-12-29',
      sourceMessageIds: [8],
      personalTodo: null,
    },
    {
      id: 32,
      code: 'TASK-32',
      eventId: 11,
      text: '通知维护组',
      owner: { id: 4, name: '李华' },
      status: 'COMPLETED',
      dueText: '',
      sourceMessageIds: [8],
      personalTodo: null,
    },
  ],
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
      { path: '/messages', component: { template: '<main/>' } },
    ],
  })
  await router.push(path)
  view = mount(WorkbenchDetail, {
    global: {
      plugins: [pinia, router],
      stubs: {
        WorkbenchReply: { props: ['questionId'], template: '<div data-reply>{{questionId}}</div>' },
        WorkbenchTasks: {
          props: ['tasks', 'targetId', 'targetIds'],
          template: '<section><article v-for="task in tasks" :key="task.id" :data-task-id="task.id" :aria-current="(targetIds || []).includes(task.id) || targetId === task.id ? \'true\' : undefined" /></section>',
        },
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
  expect(view.get('[data-question-id="7"]').classes()).not.toContain('selected')
  expect(view.text()).not.toContain('发送普通消息')
  expect(view.find('[data-reply]').exists()).toBe(false)
  expect(view.text()).toContain('勘察完成')
  expect(view.text()).not.toContain('999')
  await view.get('button[title="M8"]').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.path).toBe('/messages')
  expect(router.currentRoute.value.query.messageId).toBe('8')
  expect(router.currentRoute.value.query.from).toContain('/work/event/11')
  await router.push('/work/event/11?issue=7&filter=other&page=2&q=box')
  await flushPromises()
  await view.get('a').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ filter: 'other', page: '2', q: 'box' })
})
it('does not bind a forged issue parameter or show stale data after permission loss', async () => {
  const router = await open('/work/event/11?issue=999')
  expect(view.find('[data-reply]').exists()).toBe(false)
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
  expect(view.find('[data-question-id="7"] .discussion').exists()).toBe(true)
})
it('does not issue requests for unsafe numeric IDs', async () => {
  await open('/work/event/99999999999999999999')
  expect(get).not.toHaveBeenCalled()
  expect(view.text()).toContain('无法查看')
})

it('renders all four tabs and locates matched rows without highlighting them', async () => {
  get.mockResolvedValueOnce(itemWithMatches)
  const router = await open('/work/event/11?questions=7,8&tasks=31,32')

  expect(view.findAll('[role="tab"]')).toHaveLength(4)
  expect(view.find('[data-question-id="7"] .discussion').exists()).toBe(true)
  expect(view.get('[data-question-id="8"] .discussion').text()).toContain('已经确认。')

  await view.get('[role="tab"][aria-controls="detail-panel-tasks"]').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query.tab).toBe('tasks')
  expect(view.get('#detail-panel-tasks [data-task-id="31"]').attributes('aria-current')).toBe('true')
  expect(view.get('#detail-panel-tasks [data-task-id="32"]').attributes('aria-current')).toBe('true')
  expect(view.get('#detail-panel-tasks [data-task-id="31"]').classes()).not.toContain('matched')
})

it('defaults the first question open and mounts reply only after its inline action', async () => {
  get.mockResolvedValueOnce(itemWithMatches)
  await open('/work/event/11')

  expect(view.find('[data-question-id="7"] .discussion').exists()).toBe(false)
  expect(view.find('[data-question-id="8"] .discussion').exists()).toBe(true)
  expect(view.find('[data-reply]').exists()).toBe(false)
  await view.get('[data-question-id="8"] .reply-open').trigger('click')
  expect(view.get('[data-reply]').text()).toBe('8')
  await view.get('button[aria-label="关闭就地回复"]').trigger('click')
  expect(view.find('[data-reply]').exists()).toBe(false)
})

it('opens the source message through the ordinary messages route with a return path', async () => {
  get.mockResolvedValueOnce(itemWithMatches)
  const router = await open('/work/event/11?questions=7')
  await view.get('[data-question-id="8"] .question-head').trigger('click')
  await view.get('[data-question-id="8"] .question-evidence [data-source-anchor="8"]').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.path).toBe('/messages')
  expect(router.currentRoute.value.query.messageId).toBe('8')
  expect(router.currentRoute.value.query.from).toContain('/work/event/11')
})
