import { test, expect } from '@playwright/test'
import type { components } from '../src/api/generated'
type S = components['schemas']
const admin = {
  id: 3,
  name: '林晓宁',
  account: 'SA03',
  role: 'ADMIN',
  status: 'ACTIVE',
  departmentName: '平台管理部',
  departmentId: 1,
  position: '管理员',
  sharedGroups: [],
} satisfies S['UserProfile']
const records = Array.from(
  { length: 23 },
  (_, i) =>
    ({
      id: 100 - i,
      actorId: 3,
      actorName: admin.name,
      occurredAt: new Date(Date.now() - i * 120000).toISOString(),
      actionType: i === 0 ? 'ACCOUNT_ROLE_CHANGED' : i % 3 === 1 ? 'AUTH_LOGIN' : 'ACCESS_DENIED',
      result: i === 0 || i % 3 === 1 ? 'SUCCESS' : 'DENIED',
      summary: i === 0 ? '变更运维账号角色' : i % 3 === 1 ? '平台账号登录成功' : '访问业务接口被拒绝',
      targetType: 'USER',
      targetId: i === 0 ? 7 : 3,
      targetCode: i === 0 ? 'T007' : 'SA03',
      requestId: 'RQ-' + (100 - i),
      detail: {
        changedFields: ['role', 'forbidden-example'],
        private: 'forbidden-example',
        reasonCode: 'forbidden-example',
        affectedCount: 1,
      },
    }) satisfies S['AuditLogItem'],
)
for (const width of [1440, 1024]) {
  test('synthetic audit search, pagination, visibility and recovery at ' + width + 'px', async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.addInitScript(() => sessionStorage.setItem('astra.session.token', 'synthetic'))
    const errors: string[] = []
    const queries: URLSearchParams[] = []
    let denied = false
    let unavailable = true
    let role: S['Role'] = 'ADMIN'
    page.on('pageerror', (error) => errors.push(error.message))
    await page.route('**/api/**', async (route) => {
      const req = route.request()
      const url = new URL(req.url())
      const path = url.pathname
      const query = url.searchParams
      const ok = (data: unknown) =>
        route.fulfill({ json: { code: 'OK', message: '成功', requestId: 'mock', data } })
      const fail = (status: number, code: string) =>
        route.fulfill({ status, json: { code, message: 'forbidden-example', requestId: 'mock' } })
      expect(req.method()).toBe('GET')
      expect(req.headers().authorization).toBe('Bearer synthetic')
      if (path === '/api/auth/me') return ok({ ...admin, role })
      if (role === 'OPS' && path === '/api/conversations') return ok({ items:[], page:1, pageSize:20, total:0 })
      if (role === 'OPS' && path === '/api/chat/stream') return route.fulfill({ contentType:'text/event-stream',body:': heartbeat\n\n' })
      if (role === 'OPS' && path === '/api/agent/runs/active') return ok(null)
      if (path === '/api/admin/users') {
        expect(query.get('q')).toBe('林晓宁')
        return ok({
          page: 1,
          pageSize: 100,
          total: 1,
          items: [{ ...admin, builtin: true }],
          stats: { total: 1, active: 1, disabled: 0, roleCounts: { ADMIN: 1 } },
        } satisfies S['AdminUserList'])
      }
      if (path !== '/api/admin/audit-logs') {
        errors.push(path)
        return route.abort()
      }
      queries.push(query)
      if (denied) return fail(403, 'FORBIDDEN')
      if (unavailable) {
        unavailable = false
        return fail(503, 'INTERNAL_ERROR')
      }
      const size = Number(query.get('pageSize'))
      const current = Number(query.get('page'))
      const matched = records.filter(
        (r) =>
          (!query.has('actionType') || r.actionType === query.get('actionType')) &&
          r.requestId.includes(query.get('q') ?? ''),
      )
      return ok({
        items: matched.slice((current - 1) * size, current * size),
        page: current,
        pageSize: size,
        total: matched.length,
      } satisfies S['AuditLogPage'])
    })
    const filter = (id: string) => page.getByTestId('filter-' + id)
    const rows = page.getByTestId('audit-row')
    const snap = async (name: string) => {
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
      if (process.env.ASTRA_EVIDENCE_DIR)
        await page.screenshot({
          path: process.env.ASTRA_EVIDENCE_DIR + '/audit-' + name + '-' + width + 'x900.png',
          animations: 'disabled',
        })
    }
    // Session restoration and lazy route loading precede the first audit request.
    // Check the injected response before measuring the UI's recovery path.
    const [unavailableResponse] = await Promise.all([
      page.waitForResponse((response) => new URL(response.url()).pathname === '/api/admin/audit-logs'),
      page.goto('/admin/audit'),
    ])
    expect(unavailableResponse.status()).toBe(503)
    await expect(page.getByRole('alert')).toContainText('审计日志加载失败')
    await page.getByRole('button', { name: '重试' }).click()
    await expect(rows).toHaveCount(20)
    expect(
      await page
        .getByRole('region', { name: '审计日志表格' })
        .evaluate((el) => el.scrollWidth <= el.clientWidth),
    ).toBe(true)
    await snap('list')
    await rows.first().press('Enter')
    expect(errors).toEqual([])
    const modal = page.getByRole('dialog', { name: '审计记录详情' })
    await expect(modal).toContainText('role')
    await expect(modal).toContainText('RQ-100')
    await expect(page.locator('body')).not.toContainText('forbidden-example')
    await expect(modal.getByRole('button', { name: '关闭详情' })).toBeFocused()
    await snap('detail')
    await page.keyboard.press('Escape')
    await expect(rows.first()).toBeFocused()
    await page.evaluate(() =>
      Object.defineProperty(navigator, 'clipboard', {
        configurable: true,
        value: { writeText: () => Promise.reject(new Error('permission denied')) },
      }),
    )
    await page.getByRole('button', { name: '复制请求 ID RQ-100' }).press('Enter')
    await expect(page.getByRole('status')).toContainText('复制失败')
    await expect(modal).toHaveCount(0)
    await page.getByRole('button', { name: '下一页' }).click()
    await expect(rows).toHaveCount(3)
    await page.getByLabel('每页条数').selectOption('50')
    await expect(rows).toHaveCount(23)
    expect(queries.at(-1)?.get('page')).toBe('1')
    const before = queries.length
    await filter('from').fill('2026-12-30')
    await filter('to').fill('2026-12-28')
    await expect(filter('submit')).toBeDisabled()
    expect(queries).toHaveLength(before)
    await filter('to').fill('2026-12-30')
    await filter('actor').fill('林晓宁')
    await filter('keyword').fill('RQ-100')
    await filter('action').selectOption('ACCOUNT_ROLE_CHANGED')
    await filter('submit').click()
    await expect(rows).toHaveCount(1)
    const q = queries.at(-1)!
    expect(q.get('actorId')).toBe('3')
    expect(q.get('q')).toBe('RQ-100')
    expect(q.get('actionType')).toBe('ACCOUNT_ROLE_CHANGED')
    expect(Date.parse(q.get('to')!) - Date.parse(q.get('from')!)).toBe(86399999)
    await filter('keyword').fill('no-match')
    await filter('submit').click()
    await expect(page.getByText('没有符合条件的审计记录')).toBeVisible()
    denied = true
    await filter('reset').click()
    await expect(page.getByRole('alert')).toContainText('无权查看')
    await expect(rows).toHaveCount(0)
    await expect(page.locator('body')).not.toContainText('forbidden-example')
    const count = queries.length
    role = 'OPS'
    await page.reload()
    await expect(page).toHaveURL(/\/403\?area=admin$/)
    expect(queries).toHaveLength(count)
    expect(errors).toEqual([])
  })
}
