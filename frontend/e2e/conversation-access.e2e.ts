import { test, expect, type Page } from '@playwright/test'
import type { components } from '../src/api/generated'

type S = components['schemas']
const user = {
  id: 8, name: '林晓宁', account: 'T008', role: 'OPS', departmentId: 2,
  departmentName: '云网运营部', position: '运维人员', status: 'ACTIVE', sharedGroups: [],
} satisfies S['UserProfile']
const names = ['夜班保障组', '日常协调组']
const message = {
  id: 803, code: 'M803', conversationId: 4, senderId: 2, senderName: '周明',
  senderPosition: '值班主管', content: '原消息仅对在群成员可见', sentAt: '2027-01-01T08:15:00+08:00',
} satisfies S['Message']
const rooms = names.map((name, i) => ({
  id: 4 + i, name, code: 'C00' + (4 + i), type: 'GROUP' as const, memberCount: 2,
  canSend: true, hasMention: false, lastMessage: i ? null : {
    id: message.id, code: message.code, senderId: message.senderId, senderName: message.senderName,
    sentAt: message.sentAt, contentPreview: '已撤权的最后一条摘要',
  },
})) satisfies S['ConversationSummary'][]

async function open(page: Page, status: number) {
  const state = { denied: false, posts: 0, reloads: 0, canSend: true as boolean | undefined,
    staleList: false, sending: undefined as Promise<void> | undefined }
  await page.addInitScript(() => sessionStorage.setItem('astra.session.token', 'synthetic'))
  await page.route('**/api/**', async route => {
    const req = route.request()
    const url = new URL(req.url())
    const path = url.pathname.slice(4)
    const ok = (data: unknown) => route.fulfill({ json: { code: 'OK', message: '', requestId: 'test', data } })
    const deny = () => route.fulfill({
      status, json: { code: status === 403 ? 'FORBIDDEN' : 'NOT_FOUND', message: '不可查看', requestId: 'test' },
    })
    if (path === '/auth/me') return ok(user)
    if (path === '/agent/runs/active') return ok(null)
    if (path === '/chat/stream') return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
    if (path === '/conversations') {
      if (state.denied) state.reloads++
      const items = state.denied && !state.staleList ? rooms.slice(1) : rooms
      if (state.denied) state.staleList = false
      const pageSize = Number(url.searchParams.get('pageSize') ?? 20)
      return ok({ items: items.slice(0, pageSize), page: 1, pageSize, total: items.length })
    }
    if (path === '/messages/803') return ok({ conversation: rooms[0], anchor: message, before: [], after: [] })
    if (path === '/conversations/4' || path === '/conversations/5') {
      const first = path.endsWith('4')
      if (first && state.denied) return deny()
      const room = rooms[first ? 0 : 1]
      return ok({ id: room.id, code: room.code, name: room.name, type: room.type, members: [user],
        canSend: first ? state.canSend : true, visibleMessageCount: first ? 1 : 0 })
    }
    if (path.endsWith('/messages')) {
      if (req.method() === 'POST') {
        state.posts++
        await state.sending
        state.denied = true
        return deny()
      }
      return ok({ items: path.includes('/4/') ? [message] : [], hasMore: false, nextBeforeId: null, nextAfterId: null })
    }
    return route.abort()
  })
  await page.goto('/messages?cid=5')
  const editor = page.getByLabel('消息内容', { exact: true })
  await editor.fill('保留另一会话的草稿')
  return { state, editor }
}

for (const status of [403, 404]) {
  for (const trigger of ['send', 'detail']) {
    test('conversation ' + trigger + ' ' + status + ' removes the row, quote and anchor only in that room', async ({ page }) => {
      await page.setViewportSize({ width: status === 403 ? 1440 : 1024, height: 900 })
      const { state, editor } = await open(page, status)
      const list = page.getByRole('region', { name: '会话列表' })
      await page.goto('/messages?messageId=803')
      await expect(list).toContainText('已撤权的最后一条摘要')
      await page.locator('#message-803').hover()
      await page.locator('#message-803 .quote').click()
      await editor.fill('待清除的会话草稿')
      if (trigger === 'send') await editor.press('Control+Enter')
      else {
        await list.getByText(names[1]).click()
        await expect(editor).toHaveValue('保留另一会话的草稿')
        state.denied = true
        state.staleList = true
        await list.getByText(names[0]).click()
      }
      await expect(page.getByRole('alert')).toContainText('无权查看此会话')
      await expect(page.locator('body')).not.toContainText(names[0])
      await expect(list).not.toContainText('已撤权的最后一条摘要')
      await expect(page.locator('.anchor-banner, .quote-bar, #message-803')).toHaveCount(0)
      await expect(editor).toHaveCount(0)
      await expect(list).toContainText('1 个会话')
      expect(state.reloads).toBeGreaterThan(0)
      expect(await page.evaluate(() => JSON.stringify(sessionStorage))).not.toContain('待清除的会话草稿')
      if (process.env.ASTRA_EVIDENCE_DIR && trigger === 'send') {
        await page.screenshot({path: process.env.ASTRA_EVIDENCE_DIR + '/chat-revoked-' + status + '.png'})
      }
      await list.getByText(names[1]).click()
      await expect(editor).toHaveValue('保留另一会话的草稿')
      expect(state.posts).toBe(trigger === 'send' ? 1 : 0)
    })
  }
}
test('missing or false detail canSend keeps history readable without an editor or quotes', async ({ page }) => {
  const { state, editor } = await open(page, 404)
  const list = page.getByRole('region', { name: '会话列表' })
  for (const permission of [undefined, false]) {
    state.canSend = permission
    await list.getByText(names[0]).click()
    await expect(page.getByText(message.content, { exact: true })).toBeVisible()
    await expect(editor).toHaveCount(0)
    await expect(page.locator('.message-actions .quote')).toHaveCount(0)
    await expect(page.locator('.readonly-bar')).toBeVisible()
    await list.getByText(names[1]).click()
    await expect(editor).toHaveValue('保留另一会话的草稿')
  }
  expect(state.posts).toBe(0)
})

test('a late send denial cannot restore the previous row or discard the active room draft', async ({ page }) => {
  const { state, editor } = await open(page, 404)
  const list = page.getByRole('region', { name: '会话列表' })
  await list.getByText(names[0]).click()
  await editor.fill('等待响应的消息')
  let release!: () => void
  state.sending = new Promise(resolve => { release = resolve })
  await editor.press('Control+Enter')
  await expect.poll(() => state.posts).toBe(1)
  await list.getByText(names[1]).click()
  await expect(editor).toHaveValue('保留另一会话的草稿')
  state.staleList = true
  release()
  await expect.poll(() => state.reloads).toBeGreaterThanOrEqual(4)
  await expect(list).not.toContainText(names[0])
  await expect(list).toContainText('1 个会话')
  await expect(editor).toHaveValue('保留另一会话的草稿')
  expect(await page.evaluate(() => JSON.stringify(sessionStorage))).not.toContain('等待响应的消息')
})

test('a temporary delivery failure keeps the draft, quote and summary', async ({ page }) => {
  const { editor } = await open(page, 404)
  await page.route('**/api/conversations/4/messages', route =>
    route.request().method() === 'POST' ? route.abort('connectionreset') : route.fallback())
  await page.getByText(names[0], {exact: true}).click()
  await page.locator('#message-803').hover()
  await page.locator('#message-803 .quote').click()
  await editor.fill('网络中断不删除')
  await editor.press('Control+Enter')
  await expect(page.locator('.composer-error')).toBeVisible()
  await expect(page.locator('.quote-bar')).toContainText(message.content)
  await expect(editor).toHaveValue('网络中断不删除')
  await expect(page.getByRole('region', { name: '会话列表' })).toContainText('已撤权的最后一条摘要')
})
