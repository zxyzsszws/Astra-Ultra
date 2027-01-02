import { test, expect } from '@playwright/test'
import type { components } from '../src/api/generated'

type S = components['schemas']
const profile = {
  id: 8,
  account: 'T008',
  name: '林晓宁',
  role: 'OPS',
  departmentId: 2,
  departmentName: '云网运营部',
  position: '值班员',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies S['UserProfile']
for (const width of [1440, 1024]) {
  for (const code of ['AUTH_ACCOUNT_DISABLED', 'TOKEN_EXPIRED', 'FORBIDDEN'] as const) {
    test(`synthetic stream terminal ${code} at ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 900 })
      await page.clock.install()
      let attempts = 0
      await page.route('**/api/**', async (route) => {
        const path = new URL(route.request().url()).pathname
        const ok = (data: unknown) =>
          route.fulfill({ json: { code: 'OK', message: 'OK', data, requestId: 'mock' } })
        if (path === '/api/auth/login')
          return ok({
            token: 'synthetic-session',
            user: profile,
            expiresAt: '2099-01-01T00:00:00Z',
          } satisfies S['LoginResult'])
        if (path === '/api/agent/runs/active') return ok(null)
        if (path === '/api/agent/sessions') return ok({items:[],page:1,pageSize:20,total:0})
        if (path === '/api/conversations')
          return ok({ items: [], page: 1, pageSize: 20, total: 0 } satisfies S['ConversationPage'])
        if (path === '/api/chat/stream') {
          attempts++
          expect(route.request().headers().authorization).toBe('Bearer synthetic-session')
          expect(new URL(route.request().url()).search).toBe('')
          return route.fulfill({
            status: code === 'FORBIDDEN' ? 403 : 401,
            json: { code, requestId: 'mock', message: '拒绝访问' } satisfies S['ApiError'],
          })
        }
        return route.abort()
      })
      await page.goto('/messages')
      await page.locator('#account').fill(profile.account)
      await page.locator('#password').fill('synthetic')
      await page.locator('#password').press('Enter')
      if (code === 'FORBIDDEN') {
        await expect(page.getByRole('alert')).toContainText('无权查看会话')
        await expect(page).toHaveURL(/\/messages$/)
      } else {
        const reason = code === 'AUTH_ACCOUNT_DISABLED' ? 'disabled' : 'expired'
        await expect(page).toHaveURL(new RegExp('/login[?]reason=' + reason + '$'))
        await expect(
          page.getByText(
            reason === 'disabled' ? '账号已停用，请联系系统管理员。' : '登录已过期，请重新登录。',
          ),
        ).toBeVisible()
      }
      expect(await page.evaluate(() => !!sessionStorage.getItem('astra.session.token'))).toBe(
        code === 'FORBIDDEN',
      )
      await page.clock.fastForward(65000)
      expect(attempts).toBe(1)
      if (process.env.ASTRA_EVIDENCE_DIR)
        await page.screenshot({ path: `${process.env.ASTRA_EVIDENCE_DIR}/access-${code}-${width}x900.png` })
    })
  }
}
