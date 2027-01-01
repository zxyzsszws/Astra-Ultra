import { afterEach, expect, it } from 'vitest'
import { apiClient } from './client'
import { listAdminUsers, changeUser } from './adminUsers'
import type { components } from './generated'
const original = apiClient.defaults.adapter
afterEach(() => {
  apiClient.defaults.adapter = original
})
const user = {
  id: 2,
  account: 'U002',
  name: '周明',
  role: 'OPS',
  status: 'ACTIVE',
  departmentId: 3,
  departmentName: '云网运营部',
  position: '值班员',
  builtin: false,
} satisfies components['schemas']['AdminUser']
const stats = { total: 3, active: 2, disabled: 1, roleCounts: { OPS: 2, ADMIN: 1 } }
const page = { items: [user], page: 1, pageSize: 20, total: 1, stats }
const signal = new AbortController().signal
function respond(data: unknown) {
  apiClient.defaults.adapter = async (config) => ({
    status: 200,
    statusText: 'OK',
    headers: {},
    config,
    data: { code: 'OK', message: '', requestId: 'mock', data },
  })
}
it('preserves global statistics when the user list is filtered', async () => {
  respond(page)
  await expect(listAdminUsers('synthetic', { q: '周', page: 1, pageSize: 20 }, signal)).resolves.toEqual(page)
})
it.each([
  { ...page, items: [{ ...user, builtin: 0 }] },
  { ...page, stats: { ...stats, active: -1 } },
  { ...page, stats: { ...stats, roleCounts: { OPS: '2' } } },
])('rejects invalid protection flags and counts', async (data) => {
  respond(data)
  await expect(listAdminUsers('synthetic', {}, signal)).rejects.toMatchObject({ status: 500 })
})
it('rejects an update response for another user or a state that did not change', async () => {
  respond(user)
  await expect(changeUser('synthetic', 3, { role: 'OPS' }, signal)).rejects.toMatchObject({ status: 500 })
  await expect(changeUser('synthetic', 2, { status: 'DISABLED' }, signal)).rejects.toMatchObject({
    status: 500,
  })
})
