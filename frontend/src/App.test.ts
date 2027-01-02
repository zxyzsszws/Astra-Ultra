// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, type Router } from 'vue-router'
import App from './App.vue'
import { api, ApiError, apiClient } from './api/client'
import type { components } from './api/generated'
import { createAppRouter } from './router'
import { sessionKey } from './stores/auth'
import { startChatStream } from './sse/chat'

vi.mock('./components/AgentPanel.vue', () => ({ default: { template: '<div>Agent 工作区</div>' } }))
vi.mock('./sse/chat', () => ({ startChatStream: vi.fn(() => ({ close: vi.fn(), done: Promise.resolve() })) }))

vi.mock('./api/client', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./api/client')>()),
  api: { login: vi.fn(), me: vi.fn(), logout: vi.fn(), conversations: vi.fn() },
}))

const user = {
  id: 8,
  name: '测试用户',
  account: 'U008',
  role: 'OPS',
  departmentId: 2,
  departmentName: '运维部',
  position: '值班员',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies components['schemas']['UserProfile']
const login = { user, token: 'session-a', expiresAt: '2099-01-01T00:00:00Z' }
const empty = {
  page: 1,
  pageSize: 20,
  total: 0,
  items: [],
} satisfies components['schemas']['ConversationPage']
const item = {
  id: 4,
  code: 'C004',
  name: '服务保障群',
  type: 'GROUP',
  memberCount: 3,
  lastMessage: null,
  hasMention: false,
} satisfies components['schemas']['ConversationSummary']
const detail = {
  canSend: true,
  id: 4,
  type: 'GROUP',
  code: 'C004',
  name: item.name,
  members: [user],
  visibleMessageCount: 0,
} satisfies components['schemas']['ConversationDetail']
vi.mock('./components/MessageHistory.vue', () => ({ default: { template: '<div>已载入消息记录</div>' } }))
let view: VueWrapper
let router: Router

async function open(path: string) {
  const pinia = createPinia()
  router = createAppRouter(pinia, createMemoryHistory())
  await router.push(path)
  view = mount(App, { attachTo: document.body, global: { plugins: [pinia, router] } })
  await flushPromises()
}
async function submit() {
  await view.get('#account').setValue(' U008 ')
  await view.get('#password').setValue(' a password ')
  await view.get('form').trigger('submit')
  await flushPromises()
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(startChatStream).mockReturnValue({ close: vi.fn(), done: Promise.resolve() })
  apiClient.defaults.adapter = async (config) => ({
    status: 200,
    statusText: 'OK',
    headers: {},
    config,
    data: { code: 'OK', requestId: 'test', message: '', data: detail },
  })
  vi.mocked(api.login).mockResolvedValue(login)
  vi.mocked(api.me).mockResolvedValue(user)
  vi.mocked(api.conversations).mockResolvedValue(empty)
  vi.mocked(api.logout).mockResolvedValue(undefined)
})
afterEach(() => {
  view?.unmount()
  sessionStorage.clear()
  document.body.innerHTML = ''
})

it('validates without requests and distinguishes bad credentials from an expired session', async () => {
  await open('/login')
  await view.get('form').trigger('submit')
  expect(view.text()).toContain('请输入账号')
  expect(document.activeElement?.id).toBe('account')
  expect(api.login).not.toHaveBeenCalled()
  vi.mocked(api.login).mockRejectedValueOnce(new ApiError(401, 'UNAUTHORIZED'))
  await submit()
  expect(api.login).toHaveBeenCalledWith({ account: 'U008', password: ' a password ' })
  expect(view.get('[role=alert]').text()).toContain('账号或密码错误')
  expect(document.activeElement?.id).toBe('password')
  expect(view.get<HTMLInputElement>('#password').element.value).toBe('')
  expect(router.currentRoute.value.fullPath).toBe('/login')
})

it('blocks repeat submissions, then opens the requested conversation list and signs out', async () => {
  let finish!: (response: typeof login) => void
  vi.mocked(api.login).mockReturnValueOnce(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  vi.mocked(api.conversations).mockResolvedValueOnce({ ...empty, items: [item], total: 1 })
  await open('/messages?cid=4')
  expect(router.currentRoute.value.query.redirect).toBe('/messages?cid=4')
  await submit()
  expect(view.get('button[type=submit]').attributes('disabled')).toBeDefined()
  await view.get('form').trigger('submit')
  expect(api.login).toHaveBeenCalledTimes(1)
  finish(login)
  await flushPromises()
  expect(router.currentRoute.value.fullPath).toBe('/messages?cid=4')
  expect(view.text()).toContain(item.name)
  expect(view.text()).toContain('还没有消息')
  expect(sessionStorage.getItem(sessionKey)).toBe(login.token)
  await view.get('[aria-haspopup=menu]').trigger('click')
  await view.get('[role=menuitem]').trigger('click')
  await flushPromises()
  expect(api.logout).toHaveBeenCalledWith(login.token)
  expect(sessionStorage.getItem(sessionKey)).toBeNull()
  expect(router.currentRoute.value.path).toBe('/login')
  expect(view.text()).not.toContain(item.name)
})

it.each(['//outside.example', '/admin/users', '/login', 'https://outside.example'])(
  'rejects unsafe or inaccessible login redirects: %s',
  async (redirect) => {
    await open('/login?redirect=' + encodeURIComponent(redirect))
    await submit()
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/messages'))
    expect(view.find('[role=tab][aria-label="消息"]').exists()).toBe(true)
  },
)

it('restores a session and isolates admin and business routes before fetching any messages', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api.me).mockResolvedValue({ ...user, role: 'ADMIN' })
  await open('/messages')
  expect(api.me).toHaveBeenCalledWith(login.token)
  expect(api.conversations).not.toHaveBeenCalled()
  expect(router.currentRoute.value.path).toBe('/403')
  expect(view.find('[role=tab][aria-label="消息"]').exists()).toBe(false)
  await router.push('/admin')
  expect(router.currentRoute.value.path).toBe('/admin/users')
  expect(view.text()).toContain('用户与权限')
})

it('keeps business users out of admin and manager-only pages, and handles missing routes', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  await open('/admin/audit')
  expect(router.currentRoute.value.path).toBe('/403')
  expect(view.find('a[href="/admin/users"]').exists()).toBe(false)
  await router.push('/dashboard')
  expect(router.currentRoute.value.path).toBe('/403')
  await router.push('/missing')
  expect(view.text()).toContain('页面不存在')
})

it('keeps the original route during a temporary profile failure and retries', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api.me).mockRejectedValueOnce(new ApiError(503))
  await open('/messages')
  expect(view.text()).toContain('无法获取账号信息')
  expect(api.conversations).not.toHaveBeenCalled()
  await view.get('button').trigger('click')
  await flushPromises()
  expect(api.me).toHaveBeenCalledTimes(2)
  expect(router.currentRoute.value.path).toBe('/messages')
  expect(view.text()).toContain('还没有可访问的会话')
})

it('uses safe labels for legacy direct rows without looking up members or using the last sender', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  const direct = { ...item, type: 'DIRECT', memberCount: 2 } as const
  vi.mocked(api.conversations).mockResolvedValue({
    ...empty, total: 3, items: [
      item,
      { ...direct, id: 5, code: 'C005', name: '  李敏  ' },
      { ...direct, id: 6, code: 'C006', name: '   ', lastMessage: {
        id: 1, code: 'M1', senderId: user.id, senderName: user.name,
        sentAt: '2026-12-30T09:00:00+08:00', contentPreview: '收到',
      } },
    ],
  })
  const requests = vi.spyOn(apiClient, 'request')
  try {
    await open('/messages?cid=4')
    expect(view.findAll('.rows strong').map(row => row.text())).toEqual([item.name, '李敏', '单聊'])
    expect(view.get('.rows').text()).not.toContain('C006')
    expect(requests.mock.calls.map(([config]) => typeof config === 'string' ? config : config.url))
      .toEqual(['/conversations/4'])
  } finally {
    requests.mockRestore()
  }
})

it('never adopts a stored direct name while the list is pending or the room is off-page', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  const room = { ...detail, type: 'DIRECT', name: '旧存储名', members: [user, { ...user, id: 9, name: '周明' }] }
  apiClient.defaults.adapter = async config => ({
    status: 200, statusText: 'OK', headers: {}, config,
    data: { code: 'OK', requestId: 'test', message: '', data: room },
  })
  let finish!: (page: typeof empty) => void
  vi.mocked(api.conversations).mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
  await open('/messages?cid=4')
  expect(view.get('.room header h2').text()).toBe('单聊')
  finish(empty)
  await flushPromises()
  expect(view.get('.room header h2').text()).toBe('单聊')
  expect(view.text()).toContain('已载入消息记录')
})

it('uses the latest direct summary even when a silent refresh clears a visible name', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  const direct = { ...item, type: 'DIRECT', name: '李敏', memberCount: 2 } as const
  const room = { ...detail, type: 'DIRECT', name: '', members: [user, { ...user, id: 9, name: '李敏' }] }
  apiClient.defaults.adapter = async config => ({
    status: 200, statusText: 'OK', headers: {}, config,
    data: { code: 'OK', requestId: 'test', message: '', data: room },
  })
  vi.mocked(api.conversations).mockResolvedValue({ ...empty, total: 1, items: [direct] })
  await open('/messages?cid=4')
  expect(view.get('.room header h2').text()).toBe('李敏')
  vi.mocked(api.conversations).mockResolvedValue({ ...empty, total: 1, items: [{ ...direct, name: '' }] })
  vi.useFakeTimers()
  try {
    view.getComponent({ name: 'ConversationRoom' }).vm.$emit('updated')
    await vi.advanceTimersByTimeAsync(300)
    expect(view.get('.rows strong').text()).toBe('单聊')
    expect(view.get('.room header h2').text()).toBe('单聊')
    expect(view.get('.room header .avatar').text()).toBe('单')
  } finally {
    vi.useRealTimers()
  }
})

it('loads an off-page group link by numeric ID and shows the member list even if the list is empty', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  await open('/messages?cid=4')
  expect(view.text()).toContain('已载入消息记录')
  const actions = view.findAll('.room header button')
  expect(actions.map(button => button.attributes('aria-label'))).toEqual(['会话信息'])
  for (const action of actions) {
    expect(action.attributes('title')).toBe(action.attributes('aria-label'))
    expect(action.text()).toBe('')
    expect(action.find('svg[aria-hidden=true]').exists()).toBe(true)
  }
  await view.get('[aria-label="会话信息"]').trigger('click')
  expect(actions[0].attributes('aria-expanded')).toBe('true')
  expect(view.get('[role=dialog]').text()).toContain(user.name)
  await view.get('[role=dialog]').trigger('keydown', { key: 'Escape' })
  expect(view.find('[role=dialog]').exists()).toBe(false)
  expect(document.activeElement).toBe(actions[0].element)
})

it('keeps members after related questions fail, then links to visible parents and standalone questions', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  await open('/messages?cid=4')
  const question = {
    id: 7,
    code: 'Q7',
    title: '窗口时间确认',
    status: 'OPEN',
    eventId: 11,
    replyMessageIds: [],
  } satisfies components['schemas']['ConversationQuestionPage']['items'][number]
  const data = {
    page: 1,
    pageSize: 10,
    total: 2,
    items: [question, { ...question, id: 8, title: '独立问题', eventId: null }],
  } satisfies components['schemas']['ConversationQuestionPage']
  let fail = true
  apiClient.defaults.adapter = async (config) => {
    expect(config.url).toBe('/workbench/conversations/4/questions')
    expect(config.params).toEqual({ page: 1, pageSize: 10 })
    return {
      config,
      status: fail ? 503 : 200,
      statusText: '',
      headers: {},
      data: { code: fail ? 'INTERNAL_ERROR' : 'OK', requestId: 'test', message: '', data },
    }
  }
  await view.get('[aria-label="会话信息"]').trigger('click')
  await flushPromises()
  const panel = view.get('[role=dialog]')
  expect(panel.text()).toContain(user.name)
  expect(panel.text()).toContain('相关事项加载失败')
  fail = false
  await panel.get('[role=alert] button').trigger('click')
  await flushPromises()
  expect(panel.get('a[href="/work/event/11?questions=7"]').text()).toContain(question.title)
  expect(panel.get('a[href="/work/question/8"]').text()).toContain('独立问题')
})

it('uses server-side mention filtering and trimmed search, and leaves search available with no matches', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  await open('/messages?page=1&filter=at&q=保障')
  expect(api.conversations).toHaveBeenCalledWith(
    login.token,
    { page: 1, pageSize: 20, filter: 'at', q: '保障' },
    expect.any(AbortSignal),
  )
  expect(view.text()).toContain('没有匹配的会话')
  await view.get('input[type=search]').setValue('  移动  ')
  await view.get('form[role=search]').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ filter: 'at', q: '移动' })
})

it('does not restore a disabled account or show messages from the previous session', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api.me).mockResolvedValueOnce({ ...user, status: 'DISABLED' })
  await open('/messages')
  expect(sessionStorage.getItem(sessionKey)).toBeNull()
  expect(view.text()).toContain('账号已停用')
  expect(api.conversations).not.toHaveBeenCalled()
})

it('only shows the disabled login notice for a verified disabled account', async () => {
  vi.mocked(api.login).mockRejectedValueOnce(new ApiError(401, 'AUTH_ACCOUNT_DISABLED'))
  await open('/login')
  await submit()
  expect(view.get('[role=alert]').text()).toContain('账号已停用')
  expect(sessionStorage.getItem(sessionKey)).toBeNull()
})

it('distinguishes a disabled restored session from an expired one', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api.me).mockRejectedValueOnce(new ApiError(401, 'AUTH_ACCOUNT_DISABLED'))
  await open('/messages')
  expect(router.currentRoute.value.fullPath).toBe('/login?reason=disabled')
  expect(sessionStorage.getItem(sessionKey)).toBeNull()
  expect(api.conversations).not.toHaveBeenCalled()
})

it('handles disabled accounts on authenticated requests without leaking the previous conversation', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  apiClient.defaults.adapter = async (config) => ({
    config,
    status: 401,
    statusText: 'Unauthorized',
    headers: {},
    data: { code: 'AUTH_ACCOUNT_DISABLED', message: 'disabled', requestId: 'test' },
  })
  await open('/messages?cid=4')
  expect(router.currentRoute.value.fullPath).toBe('/login?reason=disabled')
  expect(sessionStorage.getItem(sessionKey)).toBeNull()
  expect(view.text()).not.toContain(item.name)
})

it('restores the selected page and keeps its position when selecting a conversation', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api.conversations).mockImplementation(async (_, params) =>
    params.page === 2 ? { ...empty, page: 2, total: 21, items: [item] } : empty,
  )
  await open('/messages?page=2&cid=C004')
  expect(api.conversations).toHaveBeenCalledWith(
    login.token,
    { page: 2, pageSize: 20 },
    expect.any(AbortSignal),
  )
  expect(view.get('h2').text()).toBe(item.name)
  await view.get('.rows button[aria-pressed]').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toMatchObject({ page: '2', cid: '4' })
})

it('does not render a successful login or retain a token for a disabled profile', async () => {
  vi.mocked(api.login).mockResolvedValueOnce({ ...login, user: { ...user, status: 'DISABLED' } })
  await open('/login')
  await submit()
  expect(view.get('[role=alert]').text()).toContain('账号已停用')
  expect(sessionStorage.getItem(sessionKey)).toBeNull()
  expect(api.conversations).not.toHaveBeenCalled()
})

it.each(['me', 'conversations'] as const)('clears a rejected session on %s', async (operation) => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api[operation]).mockRejectedValueOnce(new ApiError(401, 'TOKEN_EXPIRED'))
  await open('/messages')
  expect(sessionStorage.getItem(sessionKey)).toBeNull()
  expect(router.currentRoute.value.fullPath).toBe('/login?reason=expired')
  expect(view.text()).toContain('登录已过期')
})

it('shows a retryable conversation failure without pretending the page is empty', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api.conversations).mockRejectedValueOnce(new ApiError(503))
  await open('/messages')
  expect(view.text()).not.toContain('还没有可访问的会话')
  await view.get('[role=alert] button').trigger('click')
  await flushPromises()
  expect(vi.mocked(api.conversations).mock.calls.filter(([, params]) => params.pageSize === 20)).toHaveLength(
    2,
  )
  expect(view.text()).toContain('还没有可访问的会话')
})

it('rejects mismatched detail responses and never opens the history until retry succeeds', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  const adapter = apiClient.defaults.adapter
  apiClient.defaults.adapter = async (config) => {
    expect(config.url).toBe('/conversations/4')
    expect(config.headers.get('Authorization')).toBe('Bearer ' + login.token)
    return {
      config,
      status: 200,
      statusText: 'OK',
      headers: {},
      data: { code: 'OK', message: '', requestId: 'test', data: { ...detail, id: 5 } },
    }
  }
  await open('/messages?cid=4')
  expect(view.text()).not.toContain('已载入消息记录')
  expect(view.get('[role=alert]').text()).toContain('会话信息加载失败')
  apiClient.defaults.adapter = adapter
  await view.get('[role=alert] button').trigger('click')
  await flushPromises()
  expect(view.text()).toContain('已载入消息记录')
})

it('counts filtered results using server totals even if only one item is loaded', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api.conversations).mockImplementation(async (_, params) => ({
    ...empty,
    items: [item],
    total: params.filter === 'group' ? 32 : 67,
  }))
  await open('/messages?q=保障')
  expect(view.get('[aria-label="会话筛选"]').text()).toContain('群聊32')
  expect(api.conversations).toHaveBeenCalledWith(
    login.token,
    { page: 1, pageSize: 1, filter: 'group', q: '保障' },
    expect.any(AbortSignal),
  )
})

it('subscribes with no active room, then hands off to the room when a first conversation arrives', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  await open('/messages')
  const subscription = vi.mocked(startChatStream).mock.calls[0]
  expect(subscription?.[0]).toBe(login.token)
  const close = vi.mocked(startChatStream).mock.results[0]?.value.close
  vi.mocked(api.conversations).mockResolvedValue({ ...empty, items: [item], total: 1 })
  subscription?.[1]?.onEvent?.({
    type: 'message.created',
    payload: { conversationId: 4, messageId: 1, senderId: 9, sentAt: '2026-12-28T00:00:00Z' },
  })
  await vi.waitFor(() => expect(view.text()).toContain('已载入消息记录'))
  expect(close).toHaveBeenCalledOnce()
})

it('keeps the signed-in identity but stops listening when the empty-list stream is forbidden', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  await open('/messages')
  vi.mocked(startChatStream).mock.calls[0][1].onForbidden?.()
  await flushPromises()
  expect(view.get('[role=alert]').text()).toContain('无权')
  expect(sessionStorage.getItem(sessionKey)).toBe(login.token)
  expect(startChatStream).toHaveBeenCalledOnce()
  expect(vi.mocked(startChatStream).mock.results[0].value.close).toHaveBeenCalledOnce()
})

it('does not start a stream or fetch messages for a forbidden conversation list', async () => {
  sessionStorage.setItem(sessionKey, login.token)
  vi.mocked(api.conversations).mockRejectedValueOnce(new ApiError(403, 'FORBIDDEN'))
  await open('/messages')
  expect(view.get('[role=alert]').text()).toContain('无权')
  expect(startChatStream).not.toHaveBeenCalled()
  expect(sessionStorage.getItem(sessionKey)).toBe(login.token)
})
