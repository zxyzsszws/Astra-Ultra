import { authHeaders, isRecord, isUserSummary, request } from './client'
import type { components, operations } from './generated'

type S = components['schemas']
type Query = NonNullable<operations['listAdminUsers']['parameters']['query']>
type User = S['AdminUser']
const count = (value: unknown) => Number.isSafeInteger(value) && Number(value) >= 0
function isAdminUser(value: unknown): value is User {
  return isRecord(value) && typeof value.builtin === 'boolean' && isUserSummary(value) && value.id > 0
}
function isPage(value: unknown): value is S['AdminUserList'] {
  if (!isRecord(value) || !Array.isArray(value.items) || !value.items.every(isAdminUser)) return false
  const stats = value.stats
  return (
    count(value.page) &&
    Number(value.page) > 0 &&
    count(value.pageSize) &&
    Number(value.pageSize) > 0 &&
    count(value.total) &&
    isRecord(stats) &&
    count(stats.total) &&
    count(stats.active) &&
    count(stats.disabled) &&
    isRecord(stats.roleCounts) &&
    Object.values(stats.roleCounts).every(count) &&
    (value.departmentOptions === undefined ||
      (Array.isArray(value.departmentOptions) && value.departmentOptions.every(option =>
        isRecord(option) && count(option.id) && Number(option.id) > 0 &&
        typeof option.name === 'string' && option.name.trim().length > 0)))
  )
}
export function listAdminUsers(token: string, params: Query, signal: AbortSignal) {
  return request<S['AdminUserList']>(
    { url: '/admin/users', headers: authHeaders(token), params, signal },
    isPage,
  )
}
type Change = { role: S['Role'] } | { status: S['AccountStatus'] }
export function changeUser(token: string, id: number, data: Change, signal: AbortSignal) {
  const field = 'role' in data ? 'role' : 'status'
  return request<User>(
    { method: 'PATCH', url: `/admin/users/${id}/${field}`, data, headers: authHeaders(token), signal },
    (value): value is User =>
      isAdminUser(value) &&
      value.id === id &&
      ('role' in data ? value.role === data.role : value.status === data.status),
  )
}
