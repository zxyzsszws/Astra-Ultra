import { test, expect } from '@playwright/test'
import type { components } from '../src/api/generated'

type S = components['schemas']
const viewer = {
  id: 7,
  name: '陆青',
  account: 'T007',
  departmentId: 1,
  departmentName: '业务支持部',
  position: '值班员',
  role: 'FRONTLINE',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies S['UserProfile']
const colleague = {
  ...viewer,
  id: 12,
  name: '林昕',
  account: 'T012',
  role: 'OPS',
  position: '运维主管',
  departmentId: 2,
  departmentName: '运维部',
} satisfies S['UserProfile']
const disabled = {
  ...colleague,
  id: 13,
  account: 'T013',
  name: '谢云',
  status: 'DISABLED',
} satisfies S['UserProfile']
const summary = {
  id: 61,
  code: 'C061',
  name: colleague.name,
  type: 'DIRECT',
  memberCount: 2,
  lastMessage: null,
  hasMention: false,
} satisfies S['ConversationSummary']
const direct = {
  canSend: true,
  id: 61,
  code: 'C061',
  name: '',
  type: 'DIRECT',
  members: [viewer, colleague],
  visibleMessageCount: 0,
} satisfies S['ConversationDetail']

for (const width of [1440, 1024]) {
  test(
    'directory search, profile focus and named summary with empty detail name at ' + width + 'px',
    async ({ page }) => {
      await page.setViewportSize({ width, height: 900 })
      await page.addInitScript(() => sessionStorage.setItem('astra.session.token', 'synthetic'))
      const errors: string[] = []
      const writes: number[] = []
      page.on('pageerror', (e) => errors.push(e.message))
      await page.route('**/api/**', async (route) => {
        const request = route.request()
        const { pathname, searchParams } = new URL(request.url())
        const ok = (data: unknown) =>
          route.fulfill({ json: { code: 'OK', message: '成功', requestId: 'test', data } })
        if (!pathname.startsWith('/api/')) return route.fallback()
        if (request.headers().authorization !== 'Bearer synthetic') {
          if (pathname.startsWith('/api/agent/')) {
            if (pathname === '/api/agent/runs/active') return ok(null)
            if (pathname === '/api/agent/sessions') return ok({ items: [], page: 1, pageSize: 20, total: 0 })
          }
        }
        expect(request.headers().authorization).toBe('Bearer synthetic')
        if (pathname === '/api/agent/runs/active') return ok(null)
        if (pathname === '/api/auth/me') return ok(viewer)
        if (pathname === '/api/directory/departments')
          return ok([
            { id: 1, name: '业务支持部', memberCount: 1, sortOrder: 1 },
            { id: 2, name: '运维部', memberCount: 2, sortOrder: 2 },
          ] satisfies S['Department'][])
        if (pathname === '/api/directory/users') {
          const dept = searchParams.get('departmentId')
          const q = searchParams.get('q') ?? ''
          const items = [viewer, colleague, disabled].filter(
            (m) => (!dept || String(m.departmentId) === dept) && m.name.includes(q),
          )
          return ok({ items, total: items.length, page: 1, pageSize: 20 } satisfies S['UserPage'])
        }
        if (pathname === '/api/directory/users/12') return ok(colleague)
        if (pathname === '/api/conversations/direct') {
          expect(request.method()).toBe('POST')
          expect(request.postDataJSON()).toEqual({ userId: 12 })
          writes.push(12)
          if (writes.length === 1)
            return route.fulfill({
              status: 503,
              json: { code: 'INTERNAL_ERROR', requestId: 'test', message: '稍后重试' },
            })
          return ok(direct)
        }
        if (pathname === '/api/conversations') {
          const items = ['at', 'group'].includes(searchParams.get('filter') ?? '') ? [] : [summary]
          return ok({
            items,
            page: 1,
            pageSize: Number(searchParams.get('pageSize')),
            total: items.length,
          } satisfies S['ConversationPage'])
        }
        if (pathname === '/api/conversations/61') return ok(direct)
        if (pathname === '/api/conversations/61/messages')
          return ok({
            items: [],
            hasMore: false,
            nextAfterId: null,
            nextBeforeId: null,
          } satisfies S['MessagePage'])
        if (pathname === '/api/chat/stream')
          return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
        if (pathname === '/api/agent/sessions') return ok({ items: [], page: 1, pageSize: 20, total: 0 })
        errors.push(pathname)
        return route.abort()
      })
      const capture = async (name: string) => {
        const dir = process.env.ASTRA_EVIDENCE_DIR
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
        if (dir)
          await page.screenshot({
            path: dir + '/directory-' + name + '-' + width + 'x900.png',
            animations: 'disabled',
          })
      }
      await page.goto('/directory')
      const row = page.locator('[data-user-id="12"]')
      await expect(page.locator('[data-user-id="13"] [data-action="message"]')).toBeDisabled()
      await page.locator('[data-department="2"]').click()
      await expect(page).toHaveURL((url) => url.searchParams.get('dept') === '2')
      await expect(page.locator('[data-user-id="13"]')).toBeVisible()
      await expect(page.locator('[data-user-id="7"]')).toHaveCount(0)
      // A missing row can also mean the previous list is still loading.
      // Wait for the debounced query before opening a profile on the new list.
      const [filtered] = await Promise.all([
        page.waitForResponse((response) => {
          const url = new URL(response.url())
          return (
            url.pathname === '/api/directory/users' &&
            url.searchParams.get('departmentId') === '2' &&
            url.searchParams.get('q') === '林昕'
          )
        }),
        page.getByLabel('搜索通讯录').fill('林昕'),
      ])
      expect(filtered.status()).toBe(200)
      await expect(page.locator('.directory')).toHaveAttribute('aria-busy', 'false')
      await expect(page.locator('[data-user-id="13"]')).toHaveCount(0)
      await expect(page.locator('[data-department="all"]')).toContainText('3')
      await expect(row).toBeVisible()
      await expect(row.getByRole('button', { name: '发消息' })).toBeInViewport({ ratio: 1 })
      expect(await page.locator('.directory-main').evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(
        true,
      )
      await capture('filtered')
      const trigger = row.getByRole('button', { name: '查看资料' })
      await trigger.focus()
      await trigger.press('Enter')
      const profile = page.getByRole('dialog', { name: '人员资料' })
      await expect(profile.getByLabel('关闭资料卡')).toBeFocused()
      await page.keyboard.press('Escape')
      await expect(trigger).toBeFocused()
      await trigger.click()
      await profile.getByRole('button', { name: '发消息' }).click()
      await expect(profile.getByRole('alert')).toContainText('无法打开单聊')
      await expect(page).toHaveURL(/directory\?/)
      await capture('retry')
      await profile.getByRole('button', { name: '发消息' }).click()
      await expect(page).toHaveURL(/messages\?cid=61$/)
      const room = page.getByRole('region', { name: '当前会话' })
      await expect(room.getByRole('heading', { name: '林昕' })).toBeVisible()
      await expect(page.locator('.rows [aria-pressed="true"] strong')).toHaveText('林昕')
      await expect(room.getByLabel('消息内容')).toBeEnabled()
      await capture('direct')
      await expect(room.getByRole('button', { name: 'AI 总结' })).toHaveCount(0)
      expect(writes).toEqual([12, 12])
      expect(errors).toEqual([])
    },
  )
}
