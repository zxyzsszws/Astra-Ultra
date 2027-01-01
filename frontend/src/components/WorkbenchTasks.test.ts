// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import type { components } from '../api/generated'
import WorkbenchTasks from './WorkbenchTasks.vue'
import { useAuth } from '../stores/auth'

const { upsertPersonalTodo, deletePersonalTodo } = vi.hoisted(() => ({
  upsertPersonalTodo: vi.fn(),
  deletePersonalTodo: vi.fn(),
}))
vi.mock('../api/todo', () => ({ upsertPersonalTodo, deletePersonalTodo }))

type Schemas = components['schemas']

const user = {
  id: 8,
  account: 'U008',
  name: '当前用户',
  departmentId: 2,
  departmentName: '运维部',
  position: '值班员',
  role: 'OPS',
  status: 'ACTIVE',
  leaderId: null,
  leaderName: null,
  sharedGroups: [],
} satisfies Schemas['UserProfile']

const other = { id: 9, name: '李敏' } satisfies Schemas['UserBrief']

const task = {
  id: 31,
  code: 'TASK-031',
  eventId: 11,
  text: '确认复测窗口',
  owner: user,
  status: 'ASSIGNED',
  dueText: '2026-12-29',
  completedAt: null,
  sourceMessageIds: [101],
  personalTodo: null,
} satisfies Schemas['Task']

const completed = {
  ...task,
  id: 32,
  code: 'TASK-032',
  owner: other,
  status: 'COMPLETED',
  text: '已完成事项',
  sourceMessageIds: [],
} satisfies Schemas['Task']

const existingTodo = {
  id: 91,
  userId: 8,
  taskId: 31,
  text: '今晚确认复测窗口',
  dueDate: '2026-12-29',
  createdAt: '2026-12-28T12:00:00+08:00',
  updatedAt: '2026-12-28T12:00:00+08:00',
} satisfies Schemas['PersonalTodo']

const source = { id: 101, code: 'MA000101', conversationId: 4 } satisfies Schemas['SourceMessageRef']

function mountTasks(tasks: Schemas['Task'][] = [task, completed]) {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = user
  return mount(WorkbenchTasks, {
    attachTo: document.body,
    props: { tasks, sources: [source] },
    global: { plugins: [pinia] },
  })
}

beforeEach(() => {
  vi.resetAllMocks()
  upsertPersonalTodo.mockResolvedValue(existingTodo)
  deletePersonalTodo.mockResolvedValue(null)
  sessionStorage.clear()
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('WorkbenchTasks', () => {
  it('never displays a different user’s private todo, even with a malformed server response', () => {
    const wrapper = mountTasks([{ ...task, personalTodo: { ...existingTodo, userId: 9 } }])
    expect(wrapper.text()).not.toContain(existingTodo.text)
    expect(wrapper.find('[data-action=edit-todo]').exists()).toBe(false)
  })
  it('renders task status, owner, due date and visible source references', () => {
    const wrapper = mountTasks()

    expect(wrapper.get('[aria-label="任务与待办"]').text()).toContain('任务与待办')
    expect(wrapper.text()).toContain('已分配')
    expect(wrapper.text()).toContain('当前用户')
    expect(wrapper.text()).toContain('期限 2026-12-29')
    expect(wrapper.get('[data-source-id="101"]').text()).toBe('MA000101')
    expect(wrapper.findAll('[data-task-id]')).toHaveLength(2)
  })

  it('emits the selected source message id', async () => {
    const wrapper = mountTasks([task])

    await wrapper.get('[data-source-id="101"]').trigger('click')

    expect(wrapper.emitted('source')).toEqual([[101]])
  })

  it('only offers todo actions to the current owner for an unfinished task', async () => {
    const wrapper = mountTasks()

    expect(wrapper.get('[data-task-id="31"]').text()).toContain('加入个人待办')
    expect(wrapper.get('[data-task-id="32"]').find('button').exists()).toBe(false)

    await wrapper.get('[data-task-id="31"] button[data-action="add-todo"]').trigger('click')
    expect(wrapper.get('[role="dialog"]').text()).toContain('加入个人待办')
  })

  it('saves and removes a personal todo, then asks the parent to refresh', async () => {
    const wrapper = mountTasks([{ ...task, personalTodo: existingTodo }])

    await wrapper.get('[data-task-id="31"] button[data-action="edit-todo"]').trigger('click')
    await wrapper.get('[role="dialog"] textarea').setValue('改后的待办')
    await wrapper.get('[role="dialog"] input[type="date"]').setValue('2026-12-30')
    await wrapper.get('[role="dialog"] button[data-action="save-todo"]').trigger('click')
    await flushPromises()

    expect(upsertPersonalTodo).toHaveBeenCalledWith('jwt-token', 31, {
      text: '改后的待办',
      dueDate: '2026-12-30',
    })
    expect(wrapper.emitted('changed')).toHaveLength(1)
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)

    await wrapper.get('[data-task-id="31"] button[data-action="edit-todo"]').trigger('click')
    await wrapper.get('[role="dialog"] button[data-action="remove-todo"]').trigger('click')
    await flushPromises()

    expect(deletePersonalTodo).toHaveBeenCalledWith('jwt-token', 31)
    expect(wrapper.emitted('changed')).toHaveLength(2)
  })

  it('keeps an edit draft after a failed save and allows retry', async () => {
    const wrapper = mountTasks([{ ...task, personalTodo: existingTodo }])
    vi.mocked(upsertPersonalTodo).mockRejectedValueOnce(new Error('network'))

    const edit = wrapper.get('[data-action="edit-todo"]')
    const editElement = edit.element as HTMLButtonElement
    editElement.focus()
    await edit.trigger('click')
    await wrapper.get('[role="dialog"] textarea').setValue('改后的待办事项')
    await wrapper.get('[role="dialog"] input[type="date"]').setValue('2026-12-30')
    await wrapper.get('[role="dialog"] button[data-action="save-todo"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toContain('保存失败')
    expect(wrapper.get('[role="dialog"] textarea').element).toHaveProperty('value', '改后的待办事项')
    expect(wrapper.get('[role="dialog"] input[type="date"]').element).toHaveProperty('value', '2026-12-30')
    expect(wrapper.get('[role="dialog"] textarea').element).toBe(document.activeElement)

    await wrapper.get('[role="dialog"] button[data-action="save-todo"]').trigger('click')
    await flushPromises()
    expect(upsertPersonalTodo).toHaveBeenCalledTimes(2)
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)
    expect(document.activeElement).toBe(editElement)
  })

  it('rejects an impossible deadline before calling the API and restores edit values after cancel', async () => {
    const wrapper = mountTasks([{ ...task, personalTodo: existingTodo }])
    const edit = wrapper.get('[data-action="edit-todo"]')
    await edit.trigger('click')
    const viewModel = wrapper.vm as unknown as { dueDate: string }
    viewModel.dueDate = '2026-02-31'
    await wrapper.get('[role="dialog"] button[data-action="save-todo"]').trigger('click')

    expect(wrapper.get('[role="alert"]').text()).toContain('有效的期限日期')
    expect(upsertPersonalTodo).not.toHaveBeenCalled()
    await wrapper.get('[role="dialog"] button.secondary').trigger('click')
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)

    await edit.trigger('click')
    expect(wrapper.get('[role="dialog"] textarea').element).toHaveProperty('value', existingTodo.text)
    expect(wrapper.get('[role="dialog"] input[type="date"]').element).toHaveProperty(
      'value',
      existingTodo.dueDate,
    )
  })

  it('validates todo text before calling the API', async () => {
    const wrapper = mountTasks([task])

    await wrapper.get('[data-task-id="31"] button[data-action="add-todo"]').trigger('click')
    await wrapper.get('[role="dialog"] textarea').setValue('')
    await wrapper.get('[role="dialog"] button[data-action="save-todo"]').trigger('click')

    expect(wrapper.get('[role="alert"]').text()).toContain('请填写待办事项')
    expect(upsertPersonalTodo).not.toHaveBeenCalled()
  })

  it('can filter to the current owner without requesting another list', async () => {
    const wrapper = mountTasks()

    await wrapper.get('input[data-action="mine-filter"]').setValue(true)

    expect(wrapper.findAll('[data-task-id]')).toHaveLength(1)
    expect(wrapper.text()).not.toContain('TASK-032')
  })
})
