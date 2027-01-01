import { test, expect } from '@playwright/test'
import type { components } from '../src/api/generated'
type S = components['schemas']
const admin = {
  id: 1,
  name: '林晓宁',
  account: 'SA01',
  role: 'ADMIN',
  status: 'ACTIVE',
  departmentName: '系统管理',
  departmentId: 1,
  position: '管理员',
  sharedGroups: [],
} satisfies S['UserProfile']
for (const width of [1440, 1024]) {
  test('synthetic account protections, search, status and roles at ' + width + 'px', async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.addInitScript(() => sessionStorage.setItem('astra.session.token', 'synthetic'))
    const users: S['AdminUser'][] = [
      { ...admin, builtin: true },
      {
        ...admin,
        id: 2,
        account: 'T002',
        name: '周明',
        role: 'OPS',
        departmentName: '运维部',
        position: '值班主管',
        builtin: false,
      },
      {
        ...admin,
        id: 3,
        account: 'ACCOUNT-2026-超长账号-值-不会撑爆表格',
        name: '这是一个很长的中文姓名用于验证单元格换行',
        departmentName: '超长部门名称用于验证固定表格布局',
        position: '超长岗位名称用于验证内容不会遮挡操作列',
        role: 'FRONTLINE',
        builtin: false,
      },
    ]
    const writes: string[] = []
    const errors: string[] = []
    page.on('pageerror', (e) => errors.push(e.message))
    await page.route('**/api/**', async (route) => {
      const req = route.request()
      const url = new URL(req.url())
      const path = url.pathname
      const ok = (data: unknown) =>
        route.fulfill({ json: { code: 'OK', message: '成功', data, requestId: 'mock' } })
      expect(req.headers().authorization).toBe('Bearer synthetic')
      if (path === '/api/auth/me') return ok(admin)
      if (path === '/api/auth/logout') return ok(null)
      if (path === '/api/admin/users') {
        const q = url.searchParams.get('q') ?? ''
        const role = url.searchParams.get('role')
        const status = url.searchParams.get('status')
        const pageSize = Number(url.searchParams.get('pageSize') ?? 20)
        const items = users.filter(
          (u) => u.name.includes(q) && (!role || u.role === role) && (!status || u.status === status),
        )
        const active = users.filter((u) => u.status === 'ACTIVE').length
        const roleCounts: Record<string, number> = {}
        for (const user of users) roleCounts[user.role] = (roleCounts[user.role] ?? 0) + 1
        return ok({
          page: 1,
          pageSize,
          total: items.length,
          items: items.slice(0, pageSize),
          stats: {
            total: users.length,
            active,
            disabled: users.length - active,
            roleCounts,
          },
        } satisfies S['AdminUserList'])
      }
      if (req.method() === 'PATCH' && /^\/api\/admin\/users\/[12]\/(status|role)$/.test(path)) {
        const [, id, field] = path.match(/users\/(\d+)\/(status|role)/)!
        const body = req.postDataJSON()
        expect(Object.keys(body)).toEqual([field])
        writes.push(id + ':' + body[field])
        const user = users[Number(id) - 1]
        Object.assign(user, body)
        return ok(user)
      }
      errors.push(path)
      return route.abort()
    })
    await page.goto('/admin/users')
    const row = (id: number) => page.locator('[data-user-id="' + id + '"]')
    const act = (id: number, name: string) => row(id).getByRole('button', { name, exact: true })
    const role = (name: string) => page.getByRole('radio', { name: new RegExp('^' + name) })
    await expect(row(1)).toContainText('内置账号 · 不可停用')
    await expect(act(1, '停用')).toHaveCount(0)
    const snap = async (label: string) => {
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
      if (process.env.ASTRA_EVIDENCE_DIR)
        await page.screenshot({
          path: process.env.ASTRA_EVIDENCE_DIR + '/users-' + label + '-' + width + 'x900.png',
          animations: 'disabled',
        })
    }
    const scroll = page.locator('.scroll')
    if (width <= 1024)
      await expect.poll(() => scroll.evaluate((el) => el.scrollWidth > el.clientWidth)).toBe(true)
    const operation = row(1).locator('.operation-cell')
    await expect(operation).toContainText('内置账号 · 不可停用')
    await expect(operation.locator('small')).toHaveAttribute('title', '内置账号 · 不可停用')
    await expect
      .poll(() =>
        operation.evaluate((el) => {
          const wrapper = el.closest('.scroll')
          if (!wrapper) return false
          const cell = el.getBoundingClientRect()
          const viewport = wrapper.getBoundingClientRect()
          return cell.right <= viewport.right + 1 && cell.width >= 180
        }),
      )
      .toBe(true)
    await snap('list')
    await expect(page.locator('.stats strong span')).toHaveCount(4)
    if (width === 1024) {
      await expect(page.getByText(/横向滚动查看更多列/)).toBeVisible()
      const account = row(1).locator('.account-cell')
      const left = (await account.boundingBox())!.x
      const right = (await operation.boundingBox())!.x
      await scroll.evaluate((el) => {
        el.scrollLeft = el.scrollWidth
      })
      expect(await scroll.evaluate((el) => el.scrollLeft)).toBeGreaterThan(0)
      expect((await account.boundingBox())!.x).toBeCloseTo(left, 0)
      expect((await operation.boundingBox())!.x).toBeCloseTo(right, 0)
      await snap('scrolled')
      await scroll.evaluate((el) => {
        el.scrollLeft = 0
      })
    }
    await act(1, '修改角色').click()
    await role('运维人员').check()
    await expect(page.getByText(/至少保留一个系统管理员/)).toBeVisible()
    await expect(page.getByRole('button', { name: '保存角色' })).toBeDisabled()
    await snap('protected')
    await page.getByRole('button', { name: '取消' }).click()
    await expect(act(1, '修改角色')).toBeFocused()
    await page.getByLabel('按角色筛选').selectOption('OPS')
    await expect(row(3)).toHaveCount(0)
    await expect(row(2)).toBeVisible()
    await page.getByLabel('按状态筛选').selectOption('DISABLED')
    await page.getByRole('button', { name: '清空筛选' }).click()
    await expect(row(1)).toBeVisible()
    await expect(page.getByLabel('按角色筛选')).toHaveValue('')
    await expect(page.getByLabel('按状态筛选')).toHaveValue('')
    await page.getByLabel('搜索账号').fill('周明')
    await expect(row(1)).toHaveCount(0)
    await act(2, '停用').click()
    await page.getByRole('button', { name: '取消' }).click()
    expect(writes).toEqual([])
    await act(2, '停用').click()
    await page.getByRole('button', { name: '确认停用' }).click()
    await act(2, '启用').click()
    await expect(act(2, '停用')).toBeEnabled()
    await page.getByLabel('搜索账号').fill('')
    await expect(row(1)).toBeVisible()
    await act(2, '修改角色').click()
    await role('系统管理员').check()
    await page.getByRole('button', { name: '保存角色' }).click()
    await expect(row(2).locator('.tag')).toHaveText('系统管理员')
    await act(1, '修改角色').click()
    await role('运维人员').check()
    await page.getByRole('button', { name: '保存角色' }).click()
    await expect(page).toHaveURL(/\/login\?reason=role$/)
    await expect(page.getByText('角色已变更，请重新登录。')).toBeVisible()
    expect(await page.evaluate(() => sessionStorage.getItem('astra.session.token'))).toBeNull()
    expect(writes).toEqual(['2:DISABLED', '2:ACTIVE', '2:ADMIN', '1:OPS'])
    expect(errors).toEqual([])
  })
}
