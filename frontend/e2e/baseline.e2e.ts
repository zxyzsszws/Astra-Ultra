import { expect, test, type Page } from '@playwright/test'
import type { components } from '../src/api/generated'

async function capture(page: Page, label: string) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  const dir = process.env.ASTRA_EVIDENCE_DIR
  if (dir)
    await page.screenshot({
      path: `${dir}/baseline-${label}-${page.viewportSize()?.width}x900.png`,
      animations: 'disabled',
    })
}

for (const width of [1440, 1024]) {
  test(`synthetic login, restored session and isolated role navigation at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    const failures: string[] = []
    page.on('pageerror', (error) => failures.push(error.message))
    let role: components['schemas']['Role'] = 'OPS'
    let restored = 0
    const profile = () =>
      ({
        id: 8,
        account: 'T008',
        name: '林晓宁',
        role,
        status: 'ACTIVE',
        departmentId: 2,
        departmentName: '云网运营部',
        position: role === 'ADMIN' ? '系统管理员' : '运维人员',
        sharedGroups: [],
      }) satisfies components['schemas']['UserProfile']
    await page.route('**/api/**', async (route) => {
      const req = route.request()
      const path = new URL(req.url()).pathname
      const ok = (data: unknown) =>
        route.fulfill({ json: { code: 'OK', message: '成功', requestId: 'e2e', data } })
      if (path === '/api/auth/login' && req.method() === 'POST') {
        return ok({
          user: profile(),
          token: 'synthetic-session',
          expiresAt: '2099-01-01T00:00:00Z',
        } satisfies components['schemas']['LoginResult'])
      }
      expect(req.headers().authorization).toBe('Bearer synthetic-session')
      if (path === '/api/auth/me') {
        restored++
        return ok(profile())
      }
      if (path === '/api/agent/runs/active' && role !== 'ADMIN') return ok(null)
      if (path === '/api/agent/sessions' && role !== 'ADMIN') return ok({ items: [], page: 1, pageSize: 20, total: 0 })
      if (path === '/api/conversations' && role !== 'ADMIN') return ok({ items: [], page: 1, pageSize: 20, total: 0 })
      if (path === '/api/chat/stream' && role !== 'ADMIN') return route.fulfill({ contentType: 'text/event-stream', body: ': connected\n\n' })
      if (path === '/api/auth/logout') return ok(null)
      if (path === '/api/admin/users' && role === 'ADMIN') {
        return ok({
          items: [{ ...profile(), builtin: true }],
          page: 1,
          pageSize: 20,
          total: 1,
          stats: { total: 1, active: 1, disabled: 0, roleCounts: { ADMIN: 1 } },
        } satisfies components['schemas']['AdminUserList'])
      }
      if (path === '/api/workbench/events' && role !== 'ADMIN') {
        return ok({
          items: [],
          page: 1,
          pageSize: 6,
          total: 0,
          counts: { mine: 0, other: 0, all: 0, pending: 0 },
        } satisfies components['schemas']['WorkbenchEventPage'])
      }
      failures.push(path)
      return route.abort()
    })
    await page.goto('/login')
    await expect(page.locator('#account')).toBeFocused()
    await page.reload()
    await expect(page.locator('#account')).toBeFocused()
    await capture(page, 'login')
    async function login() {
      await page.locator('#account').fill('T008')
      await page.keyboard.press('Tab')
      await expect(page.locator('#password')).toBeFocused()
      await page.keyboard.type('synthetic')
      await page.keyboard.press('Enter')
    }
    await login()
    await expect(page).toHaveURL(/\/messages$/)
    const nav = page.getByRole('navigation', { name: '主导航' })
    await expect(nav.getByRole('tab', { name: '消息' })).toHaveAttribute('aria-selected', 'true')
    await nav.getByRole('button', { name: '新建标签页' }).click()
    await expect(page.getByRole('link', { name: /通讯录/ })).toBeVisible()
    await page.getByRole('link', { name: /工作台/ }).click()
    await expect(page).toHaveURL(/\/work$/)
    await page.reload()
    await expect(nav.getByRole('tab', { name: '工作台' })).toHaveAttribute('aria-selected', 'true')
    expect(restored).toBe(1)
    await capture(page, 'ops')
    await page.goto('/admin/users')
    await expect(page).toHaveURL(/\/403\?area=admin$/)
    await expect(nav.getByRole('link', { name: '用户与权限' })).toHaveCount(0)
    await page.getByRole('button', { name: /账号菜单/ }).press('Enter')
    await page.getByRole('menuitem', { name: '退出登录' }).press('Enter')
    await expect(page.locator('#account')).toBeVisible()
    role = 'ADMIN'
    await login()
    await expect(page).toHaveURL(/\/admin\/users$/)
    await page.reload()
    const adminNav = page.getByRole('navigation', { name: '管理功能' })
    await expect(adminNav.getByRole('link', { name: '用户与权限' })).toBeVisible()
    await expect(page.getByRole('button', { name: 'AI 助手' })).toHaveCount(0)
    await expect(adminNav.getByRole('link')).toHaveCount(4)
    await expect(page.getByText('内置账号 · 不可停用')).toBeVisible()
    await capture(page, 'admin')
    await page.goto('/messages')
    await expect(page).toHaveURL(/\/403\?area=business$/)
    await expect(adminNav.getByRole('link', { name: '消息' })).toHaveCount(0)
    expect(failures).toEqual([])
  })
}
