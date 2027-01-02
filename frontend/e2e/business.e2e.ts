import { expect, test, type Page, type Route } from '@playwright/test'
import type { components } from '../src/api/generated'

type S = components['schemas']
type ApiSuccess<T> = S['ApiResponseBase'] & { data: T }

const syntheticToken = 'business-e2e-session'
const syntheticPassword = 'business-e2e-password'

const currentUser = {
  id: 8,
  account: 'U008',
  name: '林晓宁',
  role: 'OPS',
  status: 'ACTIVE',
  departmentId: 2,
  departmentName: '云网运营部',
  position: '运维人员',
  sharedGroups: [],
} satisfies S['UserProfile']

const currentSummary = {
  id: currentUser.id,
  account: currentUser.account,
  name: currentUser.name,
  role: currentUser.role,
  status: currentUser.status,
  departmentId: currentUser.departmentId,
  departmentName: currentUser.departmentName,
  position: currentUser.position,
} satisfies S['UserSummary']

const colleagueSummary = {
  id: 2,
  account: 'U002',
  name: '周明',
  role: 'MANAGER',
  status: 'ACTIVE',
  departmentId: 2,
  departmentName: '云网运营部',
  position: '值班主管',
  leaderId: null,
  leaderName: null,
} satisfies S['UserSummary']

const groupRef = {
  id: 4,
  code: 'C004',
  name: '高校保障群',
  memberCount: 2,
} satisfies S['GroupRef']

const colleagueProfile = {
  ...colleagueSummary,
  sharedGroups: [groupRef],
} satisfies S['UserProfile']

const department = {
  id: 2,
  name: '云网运营部',
  sortOrder: 1,
  memberCount: 2,
} satisfies S['Department']

function makeMessage(id: number, sender: S['UserSummary'], content: string, conversationId = 4) {
  return {
    id,
    code: `M${String(id).padStart(4, '0')}`,
    conversationId,
    senderId: sender.id,
    senderName: sender.name,
    senderPosition: sender.position,
    content,
    sentAt: `2026-12-29T10:${String(20 + id).padStart(2, '0')}:00+08:00`,
    mentions: [],
  } satisfies S['Message']
}

const groupSummary = {
  canSend: true,
  id: 4,
  code: 'C004',
  type: 'GROUP',
  name: '高校保障群',
  memberCount: 2,
  lastMessage: {
    id: 3,
    code: 'M0003',
    senderId: colleagueSummary.id,
    senderName: colleagueSummary.name,
    contentPreview: '晚间窗口调整，已同步值班安排。',
    sentAt: '2026-12-29T10:23:00+08:00',
  },
  hasMention: true,
} satisfies S['ConversationSummary']

const directSummary = {
  canSend: true,
  id: 5,
  code: 'C005',
  type: 'DIRECT',
  name: colleagueSummary.name,
  memberCount: 2,
  lastMessage: null,
  hasMention: false,
} satisfies S['ConversationSummary']

const groupDetail = {
  canSend: true,
  id: groupSummary.id,
  code: groupSummary.code,
  type: groupSummary.type,
  name: groupSummary.name,
  members: [currentSummary, colleagueSummary],
  visibleMessageCount: 3,
} satisfies S['ConversationDetail']

const directDetail = {
  canSend: true,
  id: directSummary.id,
  code: directSummary.code,
  type: directSummary.type,
  name: directSummary.name,
  members: [currentSummary, colleagueSummary],
  visibleMessageCount: 0,
} satisfies S['ConversationDetail']

const relatedItems = {
  items: [
    {
      id: 7,
      code: 'Q0007',
      eventId: 11,
      title: '窗口时间确认',
      status: 'OPEN',
      replyMessageIds: [],
    },
  ],
  page: 1,
  pageSize: 10,
  total: 1,
} satisfies S['ConversationQuestionPage']

const workbenchEvents = {
  counts: { mine: 0, other: 0, all: 0, pending: 0 },
  items: [],
  page: 1,
  pageSize: 20,
  total: 0,
} satisfies S['WorkbenchEventPage']

function ok<T>(data: T): ApiSuccess<T> {
  return {
    code: 'OK',
    message: '成功',
    requestId: 'business-e2e',
    data,
  } satisfies ApiSuccess<T>
}

async function fail(route: Route, status: number, code: S['ErrorCode']) {
  await route.fulfill({
    status,
    contentType: 'application/json',
    body: JSON.stringify({ code, message: '合成请求失败', requestId: 'business-e2e-failure' }),
  })
}

function paged<T>(items: T[], pageSize: number) {
  return { items, page: 1, pageSize, total: items.length }
}

async function installBusinessApi(page: Page, direct: S['ConversationSummary'] = directSummary) {
  const conversationRows = [groupSummary, direct]
  const messages: Record<number, S['Message'][]> = {
    4: [
      {
        ...makeMessage(1, colleagueSummary, '大家好，今晚的保障安排已经确认了吗？'),
        mentions: [{ id: currentSummary.id, name: currentSummary.name }],
      },
      makeMessage(2, currentSummary, '已确认人员安排，值班期间请留意告警。'),
      makeMessage(3, colleagueSummary, '晚间窗口调整，已同步值班安排。'),
    ],
    5: [],
  }
  const messageKeys: string[] = []
  const unexpected: string[] = []
  let meRequests = 0
  let relatedRequests = 0
  let sendAttempts = 0

  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname
    const method = request.method()
    const authorized = request.headers().authorization === `Bearer ${syntheticToken}`
    const fulfill = <T>(data: T) => route.fulfill({ json: ok(data) })
    if (!path.startsWith('/api/')) return route.fallback()

    if (path === '/api/auth/login' && method === 'POST') {
      const result = {
        token: syntheticToken,
        expiresAt: '2099-01-01T00:00:00Z',
        user: currentUser,
      } satisfies S['LoginResult']
      return fulfill(result)
    }

    if (!authorized) {
      // The permanent Agent panel is mounted on the login shell too. Its
      // empty-state probes carry no bearer token and must not poison business
      // API assertions before the synthetic login completes.
      if (path.startsWith('/api/agent/')) {
        if (path === '/api/agent/runs/active') return fulfill(null)
        if (path === '/api/agent/sessions') return fulfill({ items: [], page: 1, pageSize: 20, total: 0 })
      }
      unexpected.push(`${method} ${path} missing synthetic authorization`)
      return fail(route, 401, 'UNAUTHORIZED')
    }

    if (path === '/api/agent/runs/active') return fulfill(null)
    if (path === '/api/agent/sessions') return fulfill({ items: [], page: 1, pageSize: 20, total: 0 })
    if (path === '/api/auth/me' && method === 'GET') {
      meRequests += 1
      return fulfill(currentUser)
    }
    if (path === '/api/auth/logout' && method === 'POST') return fulfill(null)

    if (path === '/api/directory/departments' && method === 'GET') {
      return fulfill([department] satisfies S['Department'][])
    }
    if (path === '/api/directory/users' && method === 'GET') {
      const query = (url.searchParams.get('q') ?? '').toLocaleLowerCase()
      const items: S['UserSummary'][] = [currentSummary, colleagueSummary].filter((item) =>
        `${item.name} ${item.account} ${item.departmentName} ${item.position}`
          .toLocaleLowerCase()
          .includes(query),
      )
      const pageSize = Number(url.searchParams.get('pageSize') ?? '20')
      return fulfill(paged(items, pageSize) satisfies S['UserPage'])
    }
    if (path === '/api/directory/users/2' && method === 'GET') return fulfill(colleagueProfile)

    if (path === '/api/conversations/direct' && method === 'POST') {
      const body = request.postDataJSON() as S['DirectConversationRequest']
      if (body.userId !== colleagueSummary.id) {
        unexpected.push(`${method} ${path} unexpected user id`)
        return fail(route, 400, 'BAD_REQUEST')
      }
      return fulfill(directDetail)
    }
    if (path === '/api/conversations' && method === 'GET') {
      const filter = url.searchParams.get('filter')
      const query = (url.searchParams.get('q') ?? '').toLocaleLowerCase()
      const items = conversationRows.filter((row) => {
        if (filter === 'group' && row.type !== 'GROUP') return false
        if (filter === 'dm' && row.type !== 'DIRECT') return false
        if (filter === 'at' && !row.hasMention) return false
        return `${row.name} ${row.code} ${row.lastMessage?.contentPreview ?? ''}`
          .toLocaleLowerCase()
          .includes(query)
      })
      const pageSize = Number(url.searchParams.get('pageSize') ?? '20')
      return fulfill(paged(items.slice(0, pageSize), pageSize) satisfies S['ConversationPage'])
    }
    if (/^\/api\/conversations\/\d+$/.test(path) && method === 'GET') {
      const pathParts = path.split('/')
      const conversationId = Number(pathParts[pathParts.length - 1])
      if (conversationId === 4) return fulfill(groupDetail)
      if (conversationId === 5) return fulfill(directDetail)
      return fail(route, 404, 'NOT_FOUND')
    }
    if (/^\/api\/conversations\/\d+\/messages$/.test(path)) {
      const pathParts = path.split('/')
      const conversationId = Number(pathParts[pathParts.length - 2])
      if (!(conversationId in messages)) return fail(route, 404, 'NOT_FOUND')
      if (method === 'GET') {
        const items = messages[conversationId]
        const last = items[items.length - 1]
        return fulfill({
          items,
          hasMore: false,
          nextBeforeId: items[0]?.id ?? null,
          nextAfterId: last?.id ?? null,
        } satisfies S['MessagePage'])
      }
      if (method === 'POST') {
        const body = request.postDataJSON() as S['SendMessageRequest']
        if ('questionId' in body) unexpected.push(`${method} ${path} sent questionId`)
        if (body.content.startsWith('@周明')) expect(body.mentionedUserIds).toEqual([colleagueSummary.id])
        messageKeys.push(request.headers()['x-idempotency-key'] ?? '')
        sendAttempts += 1
        if (sendAttempts === 1) return fail(route, 503, 'INTERNAL_ERROR')
        const message = makeMessage(
          messages[conversationId].length + 1,
          currentSummary,
          body.content,
          conversationId,
        )
        messages[conversationId].push(message)
        const result = { deduplicated: false, message } satisfies S['SendMessageResult']
        return fulfill(result)
      }
    }
    if (path === '/api/workbench/conversations/4/questions' && method === 'GET') {
      relatedRequests += 1
      if (relatedRequests === 1) return fail(route, 503, 'INTERNAL_ERROR')
      return fulfill(relatedItems)
    }
    if (path === '/api/workbench/events' && method === 'GET') return fulfill(workbenchEvents)
    if (path === '/api/workbench/items/event/11' && method === 'GET') {
      return fulfill({
        itemType: 'event',
        itemId: 11,
        eventId: 11,
        code: 'YS-11',
        title: '园区保障',
        pendingTags: ['等我答'],
        sources: [{ id: 1, code: 'M1', conversationId: 4 }],
        progress: { summary: '确认安排中', messageIds: [1], evidenceTime: null },
        nextStep: '确认施工窗口',
        ownerName: currentUser.name,
        related: true,
        tasks: [],
        evidence: [],
        questions: [
          {
            ...relatedItems.items[0],
            eventCode: 'YS-11',
            questionText: '何时开始保障？',
            askedBy: colleagueSummary,
            askedAt: '2026-12-28T10:00:00Z',
            kind: '询问',
            topic: '保障',
            sourceMessageIds: [1],
            replies: [],
          },
        ],
      } satisfies S['WorkbenchDetail'])
    }
    if (path === '/api/chat/stream' && method === 'GET') {
      return route.fulfill({ status: 200, contentType: 'text/event-stream', body: ': heartbeat\n\n' })
    }

    unexpected.push(`${method} ${path}`)
    return fail(route, 404, 'NOT_FOUND')
  })

  return { messageKeys, unexpected, meRequests: () => meRequests, relatedRequests: () => relatedRequests }
}

async function capture(page: Page, label: string) {
  const directory = (
    globalThis as typeof globalThis & { process?: { env?: Record<string, string | undefined> } }
  ).process?.env?.ASTRA_EVIDENCE_DIR
  if (!directory) return
  const width = page.viewportSize()?.width
  await page.screenshot({
    path: `${directory}/business-${label}-${width}x900.png`,
    animations: 'disabled',
  })
}

for (const width of [1440, 1600, 1024]) {
  test(`named summaries survive selection, reload, search and paging at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.addInitScript(token => sessionStorage.setItem('astra.session.token', token), syntheticToken)
    const api = await installBusinessApi(page)
    const details: string[] = []
    page.on('request', request => {
      const path = new URL(request.url()).pathname
      if (/^\/api\/conversations\/\d+$/.test(path)) details.push(path)
    })
    const rows = [
      groupSummary,
      { ...directSummary, hasMention: true },
      ...Array.from({ length: 17 }, (_, i) => ({
        ...directSummary, id: i + 10, code: 'C0' + (i + 10), name: '成员' + i,
      })),
      { ...directSummary, id: 27, code: 'C027', name: '' },
      { ...directSummary, id: 28, code: 'C028', name: '李敏' },
    ]
    await page.route('**/api/conversations?**', route => {
      const query = new URL(route.request().url()).searchParams
      const current = Number(query.get('page') || 1)
      const size = Number(query.get('pageSize') || 20)
      const filter = query.get('filter')
      const matches = rows.filter(row => row.name.includes(query.get('q') ?? '') &&
        (filter !== 'dm' || row.type === 'DIRECT') && (filter !== 'group' || row.type === 'GROUP') &&
        (filter !== 'at' || row.hasMention))
      return route.fulfill({ json: ok({
        page: current, pageSize: size, total: matches.length,
        items: matches.slice((current - 1) * size, current * size),
      }) })
    })
    await page.route('**/api/conversations/28', route => route.fulfill({
      json: ok({ ...directDetail, id: 28, code: 'C028', name: '李敏', members: [
        currentSummary, { ...colleagueSummary, id: 28, name: '李敏' },
      ] }),
    }))
    await page.route('**/api/conversations/28/messages**', route => route.fulfill({
      json: ok({ items: [], hasMore: false, nextBeforeId: null, nextAfterId: null }),
    }))
    const titles = page.locator('.rows strong')
    const selected = page.locator('.rows [aria-pressed=true] strong')
    const header = page.locator('.room header h2')
    const checkTitle = async (name: string) => {
      await expect(selected).toHaveText(name)
      await expect(header).toHaveText(name)
      await expect(page.locator('.rows')).not.toContainText('单聊 ·')
    }
    await page.goto('/messages')
    await checkTitle(groupSummary.name)
    await expect(titles.nth(1)).toHaveText('周明')
    await expect(titles.last()).toHaveText('单聊')
    expect(details).toEqual(['/api/conversations/4'])
    await titles.nth(1).click()
    await checkTitle('周明')
    await page.reload()
    await checkTitle('周明')
    await page.getByRole('button', { name: '下一页' }).click()
    await checkTitle('李敏')
    await capture(page, 'direct-page')
    await page.getByRole('searchbox', { name: '搜索会话' }).fill('周明')
    await expect(titles).toHaveText(['周明'])
    await checkTitle('周明')
    await page.getByRole('searchbox').fill('')
    await expect(titles).toHaveCount(20)
    await page.locator('.filters button').filter({ hasText: '单聊' }).click()
    await checkTitle('周明')
    await page.locator('.filters button').filter({ hasText: '@我' }).click()
    await expect(titles).toHaveText([groupSummary.name, '周明'])
    await checkTitle(groupSummary.name)
    expect(new Set(details)).toEqual(new Set(['/api/conversations/4', '/api/conversations/5', '/api/conversations/28']))
    expect(api.unexpected).toEqual([])
  })

  test(`composer geometry, keyboard and long member columns at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.addInitScript(token => sessionStorage.setItem('astra.session.token', token), syntheticToken)
    const api = await installBusinessApi(page)
    const members = [...groupDetail.members, ...Array.from({ length: 10 }, (_, i) => ({
      ...colleagueSummary, id: 100 + i, account: 'T' + i,
      name: i ? '张伟' + i : '超长成员姓名测试超过显示范围',
      position: i ? '工程师' : '跨区域网络运行监控与应急保障值班工程师',
    }))]
    await page.route('**/api/conversations/4', route => route.fulfill({ json: ok({ ...groupDetail, members }) }))
    const items = Array.from({ length: 20 }, (_, i) => makeMessage(i + 1, colleagueSummary, '值班安排 ' + i))
    await page.route('**/api/conversations/4/messages**', route => route.request().method() === 'GET'
      ? route.fulfill({ json: ok({ items, hasMore: false, nextBeforeId: 1, nextAfterId: 20 }) })
      : route.fallback())
    await page.goto('/messages?cid=4')
    const editor = page.getByRole('textbox', { name: '消息内容' })
    const last = page.locator('#message-20')
    const gap = () => last.evaluate(row => {
      const composer = document.querySelector('.message-composer')!
      return Math.round(composer.getBoundingClientRect().top - row.getBoundingClientRect().bottom)
    })
    const expectedComposerGap = width >= 1280 ? 22 : 20
    await expect.poll(gap).toBe(expectedComposerGap)
    await expect(page.locator('.composer-row button')).toHaveText(['@', '发送'])
    await expect(editor).toHaveCSS('resize', 'none')
    const actions = page.locator('.room header button')
    await expect(actions).toHaveCount(1)
    const infoButton = actions.first()
    await expect(infoButton).toHaveAccessibleName('会话信息')
    await expect(infoButton).toHaveAttribute('title', '会话信息')
    await expect(infoButton).toHaveText('')
    await infoButton.focus()
    await expect(infoButton).toHaveCSS('outline-style', 'solid')
    expect(await infoButton.evaluate(el => getComputedStyle(el, '::after').content)).toContain('会话信息')
    await infoButton.press('Enter')
    await expect(page.getByRole('dialog', { name: '会话成员与事项' })).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(actions.last()).toBeFocused()
    await editor.fill('@')
    const menu = page.getByRole('listbox', { name: '会话成员' })
    await expect(menu.getByRole('option')).toHaveCount(11)
    const geometry = await menu.evaluate(list => {
      const bounds = list.getBoundingClientRect()
      const input = list.parentElement!.querySelector('textarea')!.getBoundingClientRect()
      const columns = ['.member-avatar', '.member-name', 'small'].map(selector =>
        new Set([...list.querySelectorAll(selector)].map(el => el.getBoundingClientRect().left)).size)
      const long = [...list.children[1].querySelectorAll('.member-name, small')]
      return {
        offset: Math.abs(bounds.left - input.left), gap: input.top - bounds.bottom,
        width: bounds.width, height: bounds.height, columns,
        overflow: list.scrollWidth > list.clientWidth, scrollable: list.scrollHeight > list.clientHeight,
        truncated: long.map(el => el.scrollWidth > el.clientWidth && getComputedStyle(el).textOverflow === 'ellipsis'),
      }
    })
    expect(geometry).toEqual({
      offset: 0, gap: 8, width: 240, height: 260, columns: [1, 1, 1],
      overflow: false, scrollable: true, truncated: [true, true],
    })
    await capture(page, 'columns')
    await editor.press('ArrowUp')
    await expect(menu.getByRole('option').last()).toBeInViewport()
    await editor.press('ArrowDown')
    await editor.press('Tab')
    await expect(editor).toHaveValue('@周明 ')
    await editor.fill('@无人匹配')
    await expect(menu).toHaveText('没有匹配的成员')
    await editor.press('Escape')
    await expect(menu).toHaveCount(0)
    await editor.fill('@周')
    await menu.getByRole('option').click()
    await expect(editor).toHaveValue('@周明 ')
    await last.hover()
    await last.getByRole('button', { name: '引用' }).click()
    await expect(page.locator('.quote-bar')).toBeInViewport()
    await expect.poll(gap).toBe(expectedComposerGap)
    await editor.fill('@周明 ' + '多行输入\n'.repeat(12))
    await expect(editor).toHaveCSS('height', '140px')
    await expect.poll(gap).toBe(expectedComposerGap)
    await editor.press('Control+Enter')
    await expect(page.locator('.composer-error button')).toBeInViewport()
    await expect(page.locator('.quote-bar')).toBeInViewport()
    await expect.poll(gap).toBe(expectedComposerGap)
    await capture(page, 'quote-error')
    await page.getByRole('log').evaluate(box => { box.scrollTop = 0 })
    await expect(page.locator('#message-1')).toBeInViewport()
    expect(api.unexpected).toEqual([])
  })
}

for (const width of [1440, 1024]) {
  test(`formal chat SSE triggers incremental REST recovery before reconnect at ${width}px`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    const api = await installBusinessApi(page)
    const incoming = makeMessage(4, colleagueSummary, '新消息已通过增量接口送达。')
    const frame = {
      type: 'message.created',
      payload: { conversationId: 4, messageId: 4, senderId: incoming.senderId, sentAt: incoming.sentAt },
    } satisfies S['ChatEvent']
    let requests = 0
    const cursors: string[] = []
    await page.route('**/api/chat/stream', async (route) => {
      requests++
      // A second connection cannot supply a fallback recovery signal.
      if (requests > 1) return route.abort()
      await route.fulfill({
        contentType: 'text/event-stream',
        body: ': connected\n\nevent: message.created\ndata: ' + JSON.stringify(frame) + '\n\n',
      })
    })
    await page.route('**/api/conversations/4/messages**', async (route) => {
      const after = new URL(route.request().url()).searchParams.get('afterId')
      if (!after) return route.fallback()
      cursors.push(after)
      const data = {
        items: [incoming],
        hasMore: false,
        nextBeforeId: 4,
        nextAfterId: 4,
      } satisfies S['MessagePage']
      return route.fulfill({ json: ok(data) })
    })
    // The default /messages page also opens a stream. Start directly in the
    // target room so navigation cannot consume the one-shot SSE fixture.
    await page.addInitScript(token => sessionStorage.setItem('astra.session.token', token), syntheticToken)
    await page.goto('/messages?cid=4')
    await expect(page.getByText(incoming.content, { exact: true })).toHaveCount(1)
    expect(cursors).toEqual(['3'])
    expect(api.unexpected).toEqual([])
    await capture(page, 'stream')
  })

  test(`formal chat SSE reconnect backfills pages once and stops on permission loss at ${width}px`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.clock.install()
    const api = await installBusinessApi(page)
    const recovered = [
      makeMessage(4, colleagueSummary, '断线期间收到的第一条消息。'),
      makeMessage(5, colleagueSummary, '断线期间收到的第二条消息。'),
    ]
    const initial = [
      makeMessage(1, colleagueSummary, '大家好，今晚的保障安排已经确认了吗？'),
      makeMessage(2, currentSummary, '已确认人员安排，值班期间请留意告警。'),
      makeMessage(3, colleagueSummary, '晚间窗口调整，已同步值班安排。'),
    ]
    const cursors: string[] = []
    let streamAttempts = 0
    let releasePermissionLoss!: () => void
    const permissionLossGate = new Promise<void>((resolve) => {
      releasePermissionLoss = resolve
    })
    await page.route('**/api/chat/stream', async (route) => {
      streamAttempts += 1
      if (streamAttempts <= 2) {
        return route.fulfill({
          contentType: 'text/event-stream',
          body: ': heartbeat\n\n',
        })
      }
      // Keep the terminal reconnect pending until both recovery pages have
      // rendered. This avoids a fake-clock race where the 403 clears the room
      // before the assertions observe the recovered rows.
      await permissionLossGate
      return fail(route, 403, 'FORBIDDEN')
    })
    await page.route('**/api/conversations/4/messages**', async (route) => {
      if (route.request().method() !== 'GET') return route.fallback()
      const after = new URL(route.request().url()).searchParams.get('afterId')
      if (!after) {
        return route.fulfill({
          json: ok({
            items: initial,
            hasMore: false,
            nextBeforeId: 1,
            nextAfterId: 3,
          } satisfies S['MessagePage']),
        })
      }
      cursors.push(after)
      if (after === '3') {
        return route.fulfill({
          json: ok({
            items: [recovered[0]],
            hasMore: true,
            nextBeforeId: 3,
            nextAfterId: 4,
          } satisfies S['MessagePage']),
        })
      }
      if (after === '4') {
        return route.fulfill({
          json: ok({
            items: [recovered[1]],
            hasMore: false,
            nextBeforeId: 4,
            nextAfterId: 5,
          } satisfies S['MessagePage']),
        })
      }
      api.unexpected.push(`GET /api/conversations/4/messages?afterId=${after}`)
      return fail(route, 409, 'CONFLICT')
    })

    // The default /messages page also opens a stream. Start directly in the
    // target room so navigation cannot consume the one-shot SSE fixture.
    await page.addInitScript(token => sessionStorage.setItem('astra.session.token', token), syntheticToken)
    await page.goto('/messages?cid=4')

    await expect(page.getByText(initial[0].content, { exact: true })).toHaveCount(1)
    await page.clock.runFor(1_000)
    for (const message of recovered) {
      await expect(page.getByText(message.content, { exact: true })).toHaveCount(1)
    }
    expect(cursors).toEqual(['3', '4'])
    expect(api.unexpected).toEqual([])

    releasePermissionLoss()
    await page.clock.runFor(1_000)
    await expect(page.getByRole('alert')).toContainText('当前账号无权查看会话。')
    // The pinned Agent editor remains mounted at narrow and wide widths; the
    // room composer is the permission-gated control that must disappear.
    await expect(page.locator('.message-composer textarea')).toHaveCount(0)
    await expect(page.getByText(recovered[0].content, { exact: true })).toHaveCount(0)
    await expect(page.getByText(recovered[1].content, { exact: true })).toHaveCount(0)
    await page.clock.fastForward(60_000)
    expect(api.unexpected).toEqual([])
    expect(streamAttempts).toBe(3)
  })

  test(`synthetic business flows at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    const pageErrors: string[] = []
    page.on('pageerror', (error) => pageErrors.push(error.message))
    const api = await installBusinessApi(page)

    await page.goto('/login')
    await page.locator('#account').fill(currentUser.account)
    await page.locator('#password').fill(syntheticPassword)
    await page.locator('#password').press('Enter')
    await expect(page).toHaveURL(/\/messages$/)

    await page.reload()
    await expect(page.getByRole('navigation', { name: '主导航' })).toBeVisible()
    expect(api.meRequests()).toBe(1)

    await page.goto('/messages?cid=4')
    await expect(page.getByText('大家好，今晚的保障安排已经确认了吗？', { exact: true })).toBeVisible()

    await expect.poll(() => page.locator('#message-3').evaluate(row => Math.round(
      document.querySelector('.message-composer')!.getBoundingClientRect().top - row.getBoundingClientRect().bottom,
    ))).toBeGreaterThanOrEqual(8)
    await page.getByRole('button', { name: '会话信息' }).click()
    const panel = page.getByRole('dialog', { name: '会话成员与事项' })
    await expect(panel).toContainText('周明')
    await expect(panel.getByRole('alert')).toContainText('相关事项加载失败')
    await panel.getByRole('button', { name: '重试' }).click()
    await expect(panel.getByRole('link', { name: /窗口时间确认/ })).toHaveAttribute(
      'href',
      '/work/event/11?questions=7',
    )
    await capture(page, 'related')
    await panel.getByRole('link', { name: /窗口时间确认/ }).click()
    await expect(page.getByRole('heading', { name: '园区保障' })).toBeVisible()
    await expect(page.locator('[data-question-id="7"] .question-head')).toHaveAttribute('aria-expanded','true')
    await page.goBack()
    await expect(page).toHaveURL(/\/messages\?cid=4$/)

    async function openDirectory() {
      const tab=page.getByRole('tab',{name:'通讯录'})
      if (await tab.count()) await tab.click()
      else {
        await page.getByRole('button',{name:'新建标签页'}).click()
        await page.getByRole('link',{name:/通讯录/}).click()
      }
    }
    const editor = page.getByLabel('消息内容', {exact:true})
    await expect(page.locator('#message-1 .mention-label')).toHaveText('@我')
    await expect(page.locator('.day-divider')).toHaveCount(1)
    const content = '@周明 已复核，请查收。'
    await editor.fill('@周')
    const option = page.getByRole('option', { name: /周明/ })
    await expect(option).toBeVisible()
    await expect(editor).toHaveAttribute('aria-activedescendant', (await option.getAttribute('id'))!)
    await capture(page, 'mention')
    await editor.press('Enter')
    await expect(editor).toHaveValue('@周明 ')
    await editor.press('End')
    await editor.pressSequentially('已复核，请查收。')
    await editor.press('Control+Enter')
    const composerError = page.locator('.composer-error')
    await expect(composerError).toContainText('发送失败')
    await expect(editor).toHaveValue(content)
    if (width === 1024) {
      await openDirectory()
      await expect(page).toHaveURL(/\/directory$/)
      await page.getByRole('tab',{name:'消息',exact:true}).click()
      await expect(editor).toHaveValue(content)
      await editor.press('Control+Enter')
    } else {
      await composerError.getByRole('button', { name: '重试' }).click()
    }
    await expect(page.getByText(content, { exact: true }).last()).toBeVisible()
    expect(api.messageKeys).toHaveLength(2)
    expect(api.messageKeys[0]).toBeTruthy()
    expect(api.messageKeys[0]).toBe(api.messageKeys[1])
    await capture(page, 'retry')

    await openDirectory()
    await expect(page).toHaveURL(/\/directory$/)
    const colleagueRow = page.locator('[data-user-id="2"]')
    await expect(colleagueRow).toContainText('周明')
    await colleagueRow.getByRole('button', { name: '查看资料' }).click()
    const profile = page.getByRole('dialog', { name: '人员资料' })
    await expect(profile).toContainText('周明')
    await expect(profile).toContainText('值班主管')
    await capture(page, 'profile')
    await profile.getByRole('button', { name: '发消息' }).click()
    await expect(page).toHaveURL(/\/messages\?cid=5$/)
    await expect(page.getByLabel('消息内容', {exact:true})).toBeVisible()

    expect(api.relatedRequests()).toBe(2)
    expect(api.unexpected).toEqual([])
    expect(pageErrors).toEqual([])
  })
}

const directCases = [
  { label: 'disabled', name: '', stored: '', members: [currentSummary, { ...colleagueSummary, status: 'DISABLED' }] },
  { label: 'admin', name: '', stored: '', members: [currentSummary, { ...colleagueSummary, role: 'ADMIN' }] },
  { label: 'missing-peer', name: '', stored: '旧存储名', members: [currentSummary] },
  { label: 'multiple-peers', name: '', stored: '旧存储名', members: [
    currentSummary, colleagueSummary, { ...colleagueSummary, id: 3, account: 'U003', name: '张伟' },
  ] },
  { label: 'missing-name', name: '', stored: '旧存储名', members: [currentSummary, { ...colleagueSummary, name: '' }] },
  { label: 'normal', name: colleagueSummary.name, stored: '旧存储名', members: [currentSummary, colleagueSummary] },
  { label: 'empty-reverse', name: currentSummary.name, stored: '', members: [currentSummary, colleagueSummary] },
] satisfies { label: string; name: string; stored: string; members: S['UserSummary'][] }[]

for (const { label, name, stored, members } of directCases) {
  test(`direct title follows the summary before selection, after selection and reload: ${label}`, async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.addInitScript(token => sessionStorage.setItem('astra.session.token', token), syntheticToken)
    const reverse = label === 'empty-reverse'
    const items = reverse ? [] : [makeMessage(1, currentSummary, '会话中保留的历史消息', directSummary.id)]
    const summary = {
      ...directSummary, name, memberCount: members.length,
      lastMessage: reverse ? null : {
        id: 1, code: 'M0001', senderId: currentSummary.id, senderName: currentSummary.name,
        contentPreview: items[0].content, sentAt: items[0].sentAt,
      },
    } satisfies S['ConversationSummary']
    const api = await installBusinessApi(page, summary)
    if (reverse) await page.route('**/api/auth/me', route => route.fulfill({ json: ok(colleagueProfile) }))
    let detailReads = 0
    await page.route('**/api/conversations/5', route => {
      detailReads++
      return route.fulfill({ json: ok({
        ...directDetail, name: stored, members, visibleMessageCount: items.length,
      } satisfies S['ConversationDetail']) })
    })
    await page.route('**/api/conversations/5/messages**', route => route.fulfill({ json: ok({
      items, hasMore: false, nextBeforeId: items[0]?.id ?? null, nextAfterId: items[0]?.id ?? null,
    } satisfies S['MessagePage']) }))
    const expected = name || '单聊'
    const row = page.locator('.rows button').nth(1)
    const title = page.locator('.room header h2')
    await page.goto('/messages?cid=4')
    await expect(title).toHaveText(groupSummary.name)
    await expect(row.locator('strong')).toHaveText(expected)
    expect(detailReads).toBe(0)
    await row.click()
    for (const phase of ['selected', 'reload']) {
      if (phase === 'reload') await page.reload()
      await expect(row).toHaveAttribute('aria-pressed', 'true')
      const log = page.getByRole('log')
      await expect(log).toContainText(reverse ? '还没有消息' : items[0].content)
      await expect(row.locator('strong')).toHaveText(expected)
      await expect(title).toHaveText(expected)
      await expect(title).toHaveAttribute('title', expected)
      await expect(page.locator('.room header small')).toHaveCount(name ? 1 : 0)
      await expect(page.locator('.room header .avatar')).toHaveText(expected.slice(0, 1))
      await capture(page, `direct-${label}-${phase}`)
    }
    expect(detailReads).toBe(2)
    await expect(page.getByRole('button', { name: 'AI 总结' })).toHaveCount(0)
    expect(api.unexpected).toEqual([])
  })
}
