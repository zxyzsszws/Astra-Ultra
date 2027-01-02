// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { ApiError } from '../api/client'
import type { components } from '../api/generated'
import { beginSession, readState, writeState } from '../stores/sessionState'
import { useAuth } from '../stores/auth'
import EditableApproval from './EditableApproval.vue'

const { pending, confirm, reject } = vi.hoisted(() => ({
  pending: vi.fn(),
  confirm: vi.fn(),
  reject: vi.fn(),
}))

vi.mock('../api/approval', () => ({
  approvalApi: { pending, confirm, reject },
}))
vi.mock('../api/directory', () => ({
  directoryApi: { listDirectoryUsers: vi.fn() },
}))

type S = components['schemas']

const at = '2027-01-01T10:00:00+08:00'
const expiresAt = '2099-01-01T10:10:00+08:00'
const activePerson = { id: 9, name: '张涛', status: 'ACTIVE' as const, role: 'OPS' }
const disabledPerson = { id: 10, name: '已停用', status: 'DISABLED' as const, role: 'OPS' }
const events = [{ id: 11, label: 'EV-011 · 复测事件' }]
const sources = [{ id: 803, label: 'MA000803' }, { id: 814, label: 'MA000814' }]

const task = {
  approvalId: 81,
  toolCallId: 31,
  toolName: 'create_task',
  expiresAt,
  missingFields: [],
  proposed: {
    eventId: 11,
    text: '核对复测结果',
    ownerId: 9,
    dueText: '2027-01-02',
    sourceMessageIds: [803, 814],
  },
} satisfies S['PendingApproval']

const question = {
  approvalId: 82,
  toolCallId: 32,
  toolName: 'create_question',
  expiresAt,
  missingFields: ['title', 'questionText'],
  proposed: { eventId: null, sourceMessageIds: [] },
} satisfies S['PendingApproval']

function approved(toolStatus: S['ToolCallStatus'] = 'APPROVED', approvalId = 81): S['ApprovalResult'] {
  return {
    approvalId,
    toolCallId: 31,
    decision: 'APPROVED',
    toolStatus,
    decidedAt: at,
    expiresAt,
    changedFields: ['text'],
  }
}

function mountApproval(value: S['PendingApproval'] = task, extra: Record<string, unknown> = {}) {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = {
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
  }
  return mount(EditableApproval, {
    attachTo: document.body,
    props: {
      approvalId: value.approvalId,
      pending: value,
      assignees: [activePerson, disabledPerson],
      eventOptions: events,
      sourceOptions: sources,
      ...extra,
    },
    global: { plugins: [pinia] },
  })
}

beforeEach(() => {
  vi.resetAllMocks()
  sessionStorage.clear()
  beginSession(8, 'OPS', true)
  pending.mockResolvedValue(task)
  confirm.mockResolvedValue(approved())
  reject.mockResolvedValue({ ...approved(), decision: 'REJECTED', toolStatus: 'REJECTED' })
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('EditableApproval', () => {
  it('restores only changed fields from the user-scoped approval draft', async () => {
    writeState('approval:81', { expiresAt, changes: { text: '已修订的任务说明' } })
    const wrapper = mountApproval()
    await flushPromises()

    expect(wrapper.get('[data-field="text"]').element).toHaveProperty('value', '已修订的任务说明')
    const stored = readState<unknown>('approval:81', null)
    expect(stored).toEqual({ expiresAt, changes: { text: '已修订的任务说明' } })
    expect(JSON.stringify(stored)).not.toContain('核对复测结果')
  })

  it('marks missing required values and requires a final confirmation before posting', async () => {
    const wrapper = mountApproval(question)
    await flushPromises()

    const submit = wrapper.get('[data-action="confirm-approval"]')
    expect(submit.attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('请填写问题标题')

    await wrapper.get('[data-field="title"]').setValue('复测问题')
    await wrapper.get('[data-field="questionText"]').setValue('请核对第三条线路的复测结果')
    expect(submit.attributes('disabled')).toBeUndefined()
    await submit.trigger('click')
    expect(confirm).not.toHaveBeenCalled()
    expect(wrapper.get('[role="dialog"][aria-label="确认执行"]').isVisible()).toBe(true)

    confirm.mockResolvedValueOnce(approved('APPROVED', 82))
    await wrapper.get('[data-action="confirm-final-approval"]').trigger('click')
    await flushPromises()
    expect(confirm).toHaveBeenCalledWith(
      'jwt-token',
      82,
      {
        title: '复测问题',
        questionText: '请核对第三条线路的复测结果',
        eventId: null,
        assigneeId: null,
        sourceMessageIds: [],
      },
      expect.any(AbortSignal),
    )
  })

  it('rejects a disabled assignee locally and never submits it', async () => {
    const value = { ...task, proposed: { ...task.proposed, ownerId: 10 } }
    const wrapper = mountApproval(value)
    await flushPromises()

    expect(wrapper.text()).toContain('请选择在职业务人员')
    expect(wrapper.get('[data-action="confirm-approval"]').attributes('disabled')).toBeDefined()
    expect(confirm).not.toHaveBeenCalled()
  })

  it('uses the shared candidate picker when the host does not provide narrowed options', async () => {
    const wrapper = mountApproval(task, { eventOptions: undefined, sourceOptions: undefined })
    await flushPromises()

    expect(wrapper.find('[data-action="choose-event"]').exists()).toBe(true)
    expect(wrapper.find('[data-action="choose-sources"]').exists()).toBe(true)
    expect(wrapper.find('[data-field="sourceMessageIds-input"]').exists()).toBe(false)

    await wrapper.get('[data-action="choose-sources"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('dialog[aria-label="选择上下文"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('keeps edits after a 400 and refreshes the owner form after a 409', async () => {
    confirm.mockRejectedValueOnce(new ApiError(400, 'VALIDATION_ERROR'))
    const wrapper = mountApproval()
    await flushPromises()
    await wrapper.get('[data-field="text"]').setValue('修订后的说明')
    await wrapper.get('[data-action="confirm-approval"]').trigger('click')
    await wrapper.get('[data-action="confirm-final-approval"]').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('参数不符合要求')
    expect(wrapper.get('[data-field="text"]').element).toHaveProperty('value', '修订后的说明')

    confirm.mockRejectedValueOnce(new ApiError(409, 'CONFLICT'))
    pending.mockResolvedValueOnce({ ...task, proposed: { ...task.proposed, text: '服务端最新说明' } })
    await wrapper.get('[data-action="confirm-approval"]').trigger('click')
    await wrapper.get('[data-action="confirm-final-approval"]').trigger('click')
    await flushPromises()

    expect(pending).toHaveBeenCalledTimes(1)
    expect(wrapper.get('[data-field="text"]').element).toHaveProperty('value', '服务端最新说明')
    expect(wrapper.text()).toContain('确认请求状态已更新')
  })

  it('discards an edited approval when the owner loses access during submission', async () => {
    confirm.mockRejectedValueOnce(new ApiError(403, 'FORBIDDEN'))
    const wrapper = mountApproval()
    await flushPromises()
    await wrapper.get('[data-field="text"]').setValue('不可继续显示的草稿')
    await wrapper.get('[data-action="confirm-approval"]').trigger('click')
    await wrapper.get('[data-action="confirm-final-approval"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-field="text"]').exists()).toBe(false)
    expect(readState('approval:' + task.approvalId, null)).toBeNull()
    expect(wrapper.text()).toContain('不可见')
    wrapper.unmount()
  })

  it('reconciles the run when a submit response is lost instead of retrying blindly', async () => {
    confirm.mockRejectedValueOnce(new ApiError(0))
    const wrapper = mountApproval()
    await flushPromises()
    await wrapper.get('[data-action="confirm-approval"]').trigger('click')
    await wrapper.get('[data-action="confirm-final-approval"]').trigger('click')
    await flushPromises()

    expect(confirm).toHaveBeenCalledTimes(1)
    expect(wrapper.emitted('refresh')).toEqual([[]])
    expect(wrapper.text()).toContain('提交结果未确认，正在同步最新状态。')
  })

  it('shows approved and created as different terminal states and clears the draft', async () => {
    const wrapper = mountApproval()
    await flushPromises()
    await wrapper.get('[data-action="confirm-approval"]').trigger('click')
    await wrapper.get('[data-action="confirm-final-approval"]').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已确认，正在执行')
    expect(wrapper.text()).not.toContain('已确认 · 已创建')
    expect(readState('approval:81', null)).toBeNull()

    wrapper.unmount()
    const created = mountApproval()
    confirm.mockResolvedValueOnce(approved('SUCCEEDED'))
    await flushPromises()
    await created.get('[data-action="confirm-approval"]').trigger('click')
    await created.get('[data-action="confirm-final-approval"]').trigger('click')
    await flushPromises()
    expect(created.text()).toContain('已确认 · 已创建')
  })

  it('rejects without writing and renders an expired request read-only', async () => {
    const wrapper = mountApproval()
    await flushPromises()
    await wrapper.get('[data-action="reject-approval"]').trigger('click')
    await flushPromises()
    expect(reject).toHaveBeenCalledWith('jwt-token', 81, undefined, expect.any(AbortSignal))
    expect(wrapper.text()).toContain('已取消 · 未写入任何数据')
    expect(wrapper.find('[data-action="confirm-approval"]').exists()).toBe(false)

    const expired = mountApproval({ ...task, approvalId: 83, expiresAt: '2020-01-01T00:00:00Z' })
    await flushPromises()
    expect(expired.text()).toContain('确认已超时 · 未执行任何操作')
    expect(expired.find('[data-action="confirm-approval"]').exists()).toBe(false)
  })
})
