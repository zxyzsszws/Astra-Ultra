// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { components } from '../api/generated'
import ProfileCard from './ProfileCard.vue'
import { useAuth } from '../stores/auth'
import { directoryApi } from '../api/directory'

vi.mock('../api/directory', () => ({
  directoryApi: {
    getUserProfile: vi.fn(),
    openDirectConversation: vi.fn(),
  },
}))

type Schemas = components['schemas']

const currentUser = {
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

const profile = {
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
  sharedGroups: [{ id: 4, code: 'C004', name: '服务保障群', memberCount: 3 }],
} satisfies Schemas['UserProfile']

const direct = {
  id: 42,
  code: 'C042',
  type: 'DIRECT',
  name: '林工',
  members: [currentUser, profile],
  visibleMessageCount: 0,
} satisfies Schemas['ConversationDetail']

function router() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/directory', component: { template: '<div />' } },
      { path: '/messages', component: { template: '<div />' } },
    ],
  })
}

beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(directoryApi.getUserProfile).mockResolvedValue(profile)
  vi.mocked(directoryApi.openDirectConversation).mockResolvedValue(direct)
})

afterEach(() => {
  document.body.innerHTML = ''
})

it('loads a profile, renders shared groups, and opens a group conversation', async () => {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = currentUser
  const route = router()
  await route.push('/directory')
  const view = mount(ProfileCard, { props: { userId: profile.id }, global: { plugins: [pinia, route] } })
  await flushPromises()

  expect(directoryApi.getUserProfile).toHaveBeenCalledWith('jwt-token', profile.id, expect.any(AbortSignal))
  expect(view.text()).toContain('林工')
  expect(view.text()).toContain('值班主管 · 协同中心')
  expect(view.text()).toContain('王主管')
  expect(view.text()).toContain('服务保障群')

  await view.get('.group-link').trigger('click')
  await flushPromises()
  expect(route.currentRoute.value.fullPath).toBe('/messages?cid=4')
  expect(view.emitted('close')).toHaveLength(1)
})

it('opens a direct conversation from an active non-self profile and closes the card', async () => {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = currentUser
  const route = router()
  await route.push('/directory')
  const view = mount(ProfileCard, { props: { userId: profile.id }, global: { plugins: [pinia, route] } })
  await flushPromises()

  await view.get('button[data-action="message"]').trigger('click')
  await flushPromises()
  expect(directoryApi.openDirectConversation).toHaveBeenCalledWith(
    'jwt-token',
    profile.id,
    expect.any(AbortSignal),
  )
  expect(route.currentRoute.value.fullPath).toBe('/messages?cid=42')
  expect(view.emitted('close')).toHaveLength(1)
})

it('restores focus and cancels an in-flight direct action when the profile closes', async () => {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.$patch({ token: 'test', user: currentUser })
  const route = router()
  await route.push('/directory')
  const trigger = document.createElement('button')
  document.body.append(trigger)
  trigger.focus()
  let finish!: () => void
  vi.mocked(directoryApi.openDirectConversation).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () => resolve(direct)
      }),
  )
  const view = mount(ProfileCard, {
    attachTo: document.body,
    props: { userId: profile.id },
    global: { plugins: [pinia, route] },
  })
  await flushPromises()
  expect(document.activeElement).toBe(view.get('.icon-button').element)
  await view.get('[data-action="message"]').trigger('click')
  await view.get('.icon-button').trigger('click')
  finish()
  await flushPromises()
  expect(document.activeElement).toBe(trigger)
  expect(route.currentRoute.value.path).toBe('/directory')
  expect(view.emitted('close')).toHaveLength(1)
  view.unmount()
})

it('does not offer a message action for the current user or a disabled account', async () => {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = currentUser
  const route = router()
  await route.push('/directory')

  vi.mocked(directoryApi.getUserProfile).mockResolvedValueOnce(currentUser)
  const self = mount(ProfileCard, { props: { userId: currentUser.id }, global: { plugins: [pinia, route] } })
  await flushPromises()
  expect(self.find('button[data-action="message"]').exists()).toBe(false)
  vi.mocked(directoryApi.getUserProfile).mockResolvedValueOnce({ ...profile, id: 8, status: 'DISABLED' })
  await self.setProps({ userId: 8 })
  await flushPromises()
  expect(self.find('button[data-action="message"]').exists()).toBe(false)
})
