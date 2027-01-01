// @vitest-environment jsdom
import { createPinia } from 'pinia'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useAuth } from '../stores/auth'
import { auditApi, type AuditLogPage } from '../api/audit'
import { listAdminUsers } from '../api/adminUsers'
import { ApiError } from '../api/client'
import AuditView from './AuditView.vue'
vi.mock('../api/adminUsers', () => ({ listAdminUsers: vi.fn() }))
const actor = {
  id: 8,
  account: 'SA01',
  name: '林晓宁',
  role: 'ADMIN',
  status: 'ACTIVE',
  departmentName: '平台部',
  departmentId: 1,
  position: '管理员',
  builtin: true,
} as const
const actors = {
  items: [actor],
  stats: { total: 1, active: 1, disabled: 0, roleCounts: { ADMIN: 1 } },
  page: 1,
  pageSize: 20,
  total: 1,
}
const item = {
  id: 3,
  summary: '修改模型配置',
  occurredAt: '2026-12-29T09:00:00Z',
  actionType: 'MODEL_CONFIG_UPDATED',
  result: 'SUCCESS',
} as const
const page: AuditLogPage = { items: [item], page: 1, pageSize: 20, total: 21 }
const list = vi.spyOn(auditApi, 'listAuditLogs')
let view: VueWrapper
const input = (name: string) => view.get('[data-testid="filter-' + name + '"]')
async function submit() {
  await view.get('form').trigger('submit')
  await flushPromises()
}
beforeEach(async () => {
  vi.resetAllMocks()
  const pinia = createPinia()
  useAuth(pinia).token = 'mock'
  list.mockResolvedValue(page)
  vi.mocked(listAdminUsers).mockResolvedValue(actors)
  view = mount(AuditView, { global: { plugins: [pinia] } })
  await flushPromises()
})
afterEach(() => view.unmount())
it('resolves the actor to a numeric id and keeps q independent over pagination', async () => {
  await input('actor').setValue('SA01')
  await input('keyword').setValue('  RQ-19 ')
  await input('action').setValue('MODEL_CONFIG_UPDATED')
  await submit()
  expect(list.mock.calls[1][1]).toMatchObject({
    actorId: 8,
    q: 'RQ-19',
    actionType: 'MODEL_CONFIG_UPDATED',
    page: 1,
    pageSize: 20,
  })
  await input('actor').setValue('另一个人')
  await input('to').setValue('2020-01-01')
  await view.get('[aria-label="下一页"]').trigger('click')
  expect(list.mock.calls[2][1]).toMatchObject({ actorId: 8, q: 'RQ-19', page: 2 })
  expect(listAdminUsers).toHaveBeenCalledTimes(1)
})
it('does not silently query all actors on missing or ambiguous identity', async () => {
  vi.mocked(listAdminUsers)
    .mockResolvedValueOnce({ ...actors, items: [], total: 0 })
    .mockResolvedValueOnce({ ...actors, total: 2, items: [actor, { ...actor, id: 9, account: 'SA02' }] })
  await input('actor').setValue('没有此人')
  await submit()
  expect(list).toHaveBeenCalledTimes(1)
  expect(view.text()).toContain('未找到')
  await input('actor').setValue('林晓宁')
  await submit()
  expect(list).toHaveBeenCalledTimes(1)
  expect(view.text()).toContain('多个')
})
it('uses local inclusive date bounds and blocks reversed dates', async () => {
  await input('from').setValue('2026-12-05')
  await input('to').setValue('2026-12-04')
  await submit()
  expect(list).toHaveBeenCalledTimes(1)
  expect(view.text()).toContain('结束日期不能早于开始日期')
  await input('to').setValue('2026-12-05')
  await submit()
  expect(list.mock.calls[1][1]).toMatchObject({
    from: new Date(2026, 11, 5).toISOString(),
    to: new Date(2026, 11, 5, 23, 59, 59, 999).toISOString(),
  })
})
it('clears results on 403 and ignores superseded responses even when the transport ignores abort', async () => {
  let finish!: (p: AuditLogPage) => void
  list
    .mockReturnValueOnce(
      new Promise((resolve) => {
        finish = resolve
      }),
    )
    .mockRejectedValueOnce(new ApiError(403))
  await submit()
  await input('reset').trigger('click')
  await flushPromises()
  expect(list.mock.calls[1][2]?.aborted).toBe(true)
  finish(page)
  await flushPromises()
  expect(view.text()).toContain('无权')
  expect(view.findAll('[data-testid=audit-row]')).toHaveLength(0)
})
it('prevents a late user lookup from overriding reset', async () => {
  let finish!: (p: typeof actors) => void
  vi.mocked(listAdminUsers).mockReturnValueOnce(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  await input('actor').setValue('SA01')
  await submit()
  await input('reset').trigger('click')
  finish(actors)
  await flushPromises()
  expect(list).toHaveBeenCalledTimes(2)
  expect(list.mock.calls[1][1]).not.toHaveProperty('actorId')
})
