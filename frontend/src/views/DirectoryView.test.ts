// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { components } from '../api/generated'
import DirectoryView from './DirectoryView.vue'
import { useAuth } from '../stores/auth'
import { directoryApi } from '../api/directory'

vi.mock('../api/directory', () => ({
  directoryApi: {
    listDepartments: vi.fn(),
    listDirectoryUsers: vi.fn(),
    listGroups: vi.fn(),
    getUserProfile: vi.fn(),
    openDirectConversation: vi.fn(),
  },
}))

type Schemas = components['schemas']

const user = {
  id: 1,
  account: 'U001',
  name: '当前用户',
  departmentId: 3,
  departmentName: '协同中心',
  position: '成员',
  role: 'FRONTLINE',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies Schemas['UserProfile']
const member = {
  id: 7,
  account: 'U007',
  name: '林工',
  departmentId: 3,
  departmentName: '协同中心',
  position: '值班主管',
  role: 'OPS',
  status: 'ACTIVE',
  leaderId: 9,
  leaderName: '王主管',
} satisfies Schemas['UserSummary']
const disabled = {
  ...member,
  id: 8,
  account: 'U008',
  name: '停用用户',
  status: 'DISABLED',
} satisfies Schemas['UserSummary']
const departments = [
  { id: 3, name: '协同中心', sortOrder: 1, memberCount: 2 },
  { id: 4, name: '运维部', sortOrder: 2, memberCount: 0 },
] satisfies Schemas['Department'][]
const users = { items: [member, disabled], page: 1, pageSize: 20, total: 2 } satisfies Schemas['UserPage']
const groups = {
  items: [
    {
      id: 4,
      code: 'C004',
      type: 'GROUP',
      name: '服务保障群',
      memberCount: 3,
      lastMessage: null,
      hasMention: false,
    },
  ],
  page: 1,
  pageSize: 20,
  total: 1,
} satisfies Schemas['ConversationPage']

function makeRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/directory', component: { template: '<div />' } },
      { path: '/messages', component: { template: '<div />' } },
    ],
  })
}

async function mountView(path = '/directory') {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = user
  const router = makeRouter()
  await router.push(path)
  const view = mount(DirectoryView, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { view, router }
}

beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(directoryApi.listDepartments).mockResolvedValue(departments)
  vi.mocked(directoryApi.listDirectoryUsers).mockResolvedValue(users)
  vi.mocked(directoryApi.listGroups).mockResolvedValue(groups)
  vi.mocked(directoryApi.openDirectConversation).mockResolvedValue({
    id: 42,
    code: 'C042',
    type: 'DIRECT',
    name: '林工',
    members: [user, member],
    visibleMessageCount: 0,
  })
})

afterEach(() => {
  document.body.innerHTML = ''
})

it('loads the people directory and keeps disabled accounts from starting a chat', async () => {
  const { view } = await mountView()

  expect(directoryApi.listDepartments).toHaveBeenCalledWith('jwt-token', expect.any(AbortSignal))
  expect(directoryApi.listDirectoryUsers).toHaveBeenCalledWith(
    'jwt-token',
    { page: 1, pageSize: 20 },
    expect.any(AbortSignal),
  )
  expect(view.text()).toContain('通讯录')
  expect(view.text()).toContain('林工')
  expect(view.text()).toContain('停用用户')
  expect(view.get('[data-user-id="8"] button[data-action="message"]').attributes('disabled')).toBeDefined()
})

it('opens a direct conversation from the active member row and navigates to messages', async () => {
  const { view, router } = await mountView()

  await view.get('[data-user-id="7"] button[data-action="message"]').trigger('click')
  await flushPromises()
  expect(directoryApi.openDirectConversation).toHaveBeenCalledWith('jwt-token', 7, expect.any(AbortSignal))
  expect(router.currentRoute.value.fullPath).toBe('/messages?cid=42')
})

it('discards responses for earlier searches even when cancellation is ignored', async () => {
  const { view, router } = await mountView()
  let complete!: (data: Schemas['UserPage']) => void
  vi.mocked(directoryApi.listDirectoryUsers).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        complete = resolve
      }),
  )
  await router.replace('/directory?q=earlier')
  await flushPromises()
  vi.mocked(directoryApi.listDirectoryUsers).mockResolvedValueOnce({ ...users, items: [disabled], total: 1 })
  await router.replace('/directory?q=latest')
  await flushPromises()
  complete(users)
  await flushPromises()
  expect(view.find('[data-user-id="7"]').exists()).toBe(false)
  expect(view.get('input[type=search]').element).toHaveProperty('value', 'latest')
  expect(view.get('[data-department="all"]').text()).toContain('2')
})

it('does not navigate for a stale direct request after switching to a different department', async () => {
  const { view, router } = await mountView()
  let finish!: () => void
  vi.mocked(directoryApi.openDirectConversation).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () =>
          resolve({
            id: 42,
            code: 'C042',
            type: 'DIRECT',
            name: '',
            members: [user, member],
            visibleMessageCount: 0,
          })
      }),
  )
  await view.get('[data-user-id="7"] [data-action="message"]').trigger('click')
  await view.get('[data-department="4"]').trigger('click')
  await flushPromises()
  finish()
  await flushPromises()
  expect(router.currentRoute.value.fullPath).toBe('/directory?dept=4')
})

it('loads searchable groups when the groups tab is selected', async () => {
  const { view } = await mountView()

  await view.get('[data-tab="groups"]').trigger('click')
  await flushPromises()
  expect(directoryApi.listGroups).toHaveBeenCalledWith(
    'jwt-token',
    { page: 1, pageSize: 20 },
    expect.any(AbortSignal),
  )
  expect(view.text()).toContain('服务保障群')
  expect(view.get('[data-group-id="4"] a[data-action="open"]').attributes('href')).toBe('/messages?cid=4')
})

it('shows a retryable error instead of an empty success when directory loading fails', async () => {
  vi.mocked(directoryApi.listDirectoryUsers).mockRejectedValueOnce(new Error('offline'))
  const { view } = await mountView()
  expect(view.get('[role="alert"]').text()).toContain('成员列表加载失败')
  await view.get('[role="alert"] button').trigger('click')
  await flushPromises()
  expect(directoryApi.listDirectoryUsers).toHaveBeenCalledTimes(2)
})
