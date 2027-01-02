// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { listAdminUsers, changeUser } from '../api/adminUsers'
import { useAuth } from '../stores/auth'
import UsersView from './UsersView.vue'
import type { components } from '../api/generated'
vi.mock('../api/adminUsers', () => ({ listAdminUsers: vi.fn(), changeUser: vi.fn() }))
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
} satisfies components['schemas']['UserProfile']
const other = { ...admin, id: 2, account: 'U002', name: '周明', builtin: false }
const page = {
  items: [other],
  page: 1,
  pageSize: 20,
  total: 1,
  stats: { total: 2, active: 1, disabled: 1, roleCounts: { ADMIN: 2 } },
}
const list = vi.mocked(listAdminUsers)
let view: VueWrapper
beforeEach(async () => {
  vi.resetAllMocks()
  list.mockResolvedValue(page)
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'synthetic'
  auth.user = admin
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/', component: UsersView }],
  })
  await router.push('/')
  view = mount(UsersView, { attachTo: document.body, global: { plugins: [pinia, router] } })
  await flushPromises()
})
afterEach(() => {
  view.unmount()
  sessionStorage.clear()
})
it('combines keyword, role and status on the first page and resets an empty filter', async () => {
  await view.get('input[type=search]').setValue('  周明 ')
  await view.get('select[aria-label="按角色筛选"]').setValue('MANAGER')
  list.mockResolvedValueOnce({ ...page, items: [], total: 0 })
  await view.get('select[aria-label="按状态筛选"]').setValue('DISABLED')
  await flushPromises()
  expect(list).toHaveBeenLastCalledWith(
    'synthetic',
    { q: '周明', role: 'MANAGER', status: 'DISABLED', departmentId: undefined, page: 1, pageSize: 20 },
    expect.any(AbortSignal),
  )
  await view.get('.state button').trigger('click')
  await flushPromises()
  expect(list).toHaveBeenLastCalledWith(
    'synthetic',
    { q: undefined, role: undefined, status: undefined, departmentId: undefined, page: 1, pageSize: 20 },
    expect.any(AbortSignal),
  )
  expect(view.get('tbody').text()).toContain('周明')
})

it('enables department filtering only when options are supplied and sends the combined query to the service', async () => {
  const selector = view.get('select[aria-label="按部门筛选"]')
  expect(selector.attributes('disabled')).toBeDefined()
  list.mockResolvedValue({ ...page, departmentOptions: [{ id: 2, name: '传输维护中心' }] })
  await view.get('select[aria-label="按角色筛选"]').setValue('MANAGER')
  await flushPromises()
  expect(selector.attributes('disabled')).toBeUndefined()
  await selector.setValue(2)
  await flushPromises()
  expect(list).toHaveBeenLastCalledWith(
    'synthetic',
    expect.objectContaining({ departmentId: 2, role: 'MANAGER', page: 1 }),
    expect.any(AbortSignal),
  )
  expect(view.get('tbody').text()).toContain('周明')
})

it('blocks removal of the last enabled administrator even if the role distribution says two', async () => {
  await view.findAll('tbody button').find(button => button.text() === '修改角色')!.trigger('click')
  await flushPromises()
  await view.get('input[value="OPS"]').setValue(true)
  expect(list).toHaveBeenLastCalledWith(
    'synthetic',
    { role: 'ADMIN', status: 'ACTIVE', page: 1, pageSize: 1 },
    expect.any(AbortSignal),
  )
  expect(view.get('[role=alert]').text()).toContain('至少保留')
  expect(view.get('dialog .primary').attributes('disabled')).toBeDefined()
  expect(changeUser).not.toHaveBeenCalled()
})
it('fails closed on a failed admin check and permits a deliberate retry', async () => {
  list.mockRejectedValueOnce(new Error('network'))
  await view.findAll('tbody button').find(button => button.text() === '修改角色')!.trigger('click')
  await flushPromises()
  await view.get('input[value="OPS"]').setValue(true)
  expect(view.get('dialog .primary').attributes('disabled')).toBeDefined()
  list.mockResolvedValueOnce({ ...page, total: 2 })
  await view.get('[role=alert] button').trigger('click')
  await flushPromises()
  expect(view.get('dialog .primary').attributes('disabled')).toBeUndefined()
  vi.mocked(changeUser).mockRejectedValueOnce(new Error('network'))
  await view.get('dialog .primary').trigger('click')
  await flushPromises()
  expect(view.get('[role=alert]').text()).toContain('操作未完成')
  expect(view.get<HTMLInputElement>('input[value="OPS"]').element.checked).toBe(true)
})

it('keeps long account values wrapped while exposing the complete sticky operation column', async () => {
  list.mockResolvedValueOnce({
    ...page,
    items: [
      {
        ...other,
        account: 'ACCOUNT-2026-超长账号-值-不会撑爆表格',
        name: '这是一个很长的中文姓名用于验证单元格换行',
        departmentName: '超长部门名称用于验证固定表格布局',
        position: '超长岗位名称用于验证内容不会遮挡操作列',
        builtin: true,
      },
    ],
  })
  await view.get('form').trigger('submit')
  await flushPromises()

  const table = view.get('table')
  const operation = view.get('.operation-cell')
  expect(table.find('caption').text()).toContain('账号列表')
  expect(table.findAll('thead th').every((header) => header.attributes('scope') === 'col')).toBe(true)
  expect(table.find('col.operation-column').exists()).toBe(true)
  expect(operation.text()).toContain('内置账号 · 不可停用')
  expect(operation.find('small').attributes('title')).toBe('内置账号 · 不可停用')
  expect(view.get('.scroll').attributes('tabindex')).toBe('0')
  expect(operation.classes()).toContain('operation-cell')
})

it('keeps the dialog open on a status failure and returns focus after cancel', async () => {
  list.mockResolvedValue({ ...page, items: [{ ...other, role: 'OPS' }] })
  await view.get('form').trigger('submit')
  await flushPromises()
  const opener = view.get('[data-user-id="2"] button').element as HTMLButtonElement
  opener.focus()
  await view.get('[data-user-id="2"] button.danger').trigger('click')
  await flushPromises()
  expect(view.get('dialog .secondary').element).toBe(document.activeElement)

  vi.mocked(changeUser).mockRejectedValueOnce(new Error('network'))
  await view.get('dialog .primary').trigger('click')
  await flushPromises()
  expect(view.get('dialog')).toBeTruthy()
  expect(view.get('[role=alert]').text()).toContain('操作未完成')

  await view.get('dialog .secondary').trigger('click')
  expect(document.activeElement).toBe(opener)
})
