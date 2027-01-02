// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import type { components } from '../api/generated'
import { ApiError } from '../api/client'
import SkillsView from './SkillsView.vue'
import { useAuth } from '../stores/auth'

const apiMocks = vi.hoisted(() => ({
  listSkills: vi.fn(),
  createSkill: vi.fn(),
  updateSkill: vi.fn(),
  toggleSkill: vi.fn(),
}))

vi.mock('../api/skills', () => ({
  createSkill: apiMocks.createSkill,
  skillToolDefinitions: [
    { name: 'query_workbench', label: '工作台查询', kind: '只读', description: '查询工作台' },
    { name: 'analyze_event', label: '事件分析', kind: '只读', description: '分析事件' },
    { name: 'summarize_conversation', label: '会话摘要', kind: '只读', description: '总结会话' },
    { name: 'draft_reply', label: '回复草拟', kind: '只读', description: '草拟回复' },
    { name: 'create_question', label: '创建问题单', kind: '写入 · 需确认', description: '创建问题' },
    { name: 'create_task', label: '创建任务', kind: '写入 · 需确认', description: '创建任务' },
  ],
  skillsApi: {
    listSkills: apiMocks.listSkills,
    createSkill: apiMocks.createSkill,
    updateSkill: apiMocks.updateSkill,
    toggleSkill: apiMocks.toggleSkill,
  },
  toggleSkill: apiMocks.toggleSkill,
  updateSkill: apiMocks.updateSkill,
}))

type Schemas = components['schemas']

const user = {
  id: 1,
  account: 'SA01',
  name: '系统管理员',
  departmentId: 1,
  departmentName: '平台管理组',
  position: '系统管理员',
  role: 'ADMIN',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies Schemas['UserProfile']

const firstSkill = {
  id: 7,
  name: '事件协同',
  description: '帮助梳理事件进展和下一步。',
  promptTemplate: '你是事件协同助理，请基于工具返回内容给出清晰结论。',
  allowedTools: ['analyze_event', 'draft_reply'],
  enabled: true,
  createdBy: { id: 1, name: '系统管理员' },
  createdAt: '2026-12-28T09:00:00+08:00',
  updatedAt: '2026-12-29T10:30:00+08:00',
} satisfies Schemas['Skill']

const secondSkill = {
  ...firstSkill,
  id: 8,
  name: '会议摘要',
  description: '总结会话与待办。',
  allowedTools: ['summarize_conversation'],
  enabled: false,
} satisfies Schemas['Skill']

function mountView() {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = user
  return mount(SkillsView, { global: { plugins: [pinia] }, attachTo: document.body })
}

beforeEach(() => {
  vi.resetAllMocks()
  apiMocks.listSkills.mockResolvedValue([firstSkill, secondSkill])
  apiMocks.createSkill.mockResolvedValue(firstSkill)
  apiMocks.updateSkill.mockResolvedValue(firstSkill)
  apiMocks.toggleSkill.mockImplementation(async (_token: string, id: number, enabled: boolean) => ({
    ...(id === secondSkill.id ? secondSkill : firstSkill),
    enabled,
  }))
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('SkillsView', () => {
  it('loads the contract data, renders status counts, and filters by search text', async () => {
    const view = mountView()
    await flushPromises()

    expect(apiMocks.listSkills).toHaveBeenCalledWith('jwt-token')
    expect(view.get('[data-testid="skill-summary"]').text()).toContain('共 2 个 Skill')
    expect(view.get('[data-testid="skill-summary"]').text()).toContain('已启用 1')
    expect(view.get('[data-skill-id="7"]').text()).toContain('事件协同')

    await view.get('[data-testid="skills-search"]').setValue('会议')
    expect(view.find('[data-skill-id="7"]').exists()).toBe(false)
    expect(view.get('[data-skill-id="8"]').text()).toContain('已停用')
  })

  it('renders all six Agent tools in the Skill editor', async () => {
    const view = mountView()
    await flushPromises()
    await view.get('[data-action="create-skill"]').trigger('click')
    expect(view.findAll('.tool-option')).toHaveLength(6)
    expect(view.text()).toContain('工作台查询')
  })

  it('validates required fields and prevents duplicate save requests', async () => {
    const view = mountView()
    await flushPromises()
    await view.get('[data-action="create-skill"]').trigger('click')
    const dialog = view.get('[data-modal="skill-editor"]')
    await dialog.get('[data-action="save-skill"]').trigger('click')
    expect(dialog.text()).toContain('请输入 Skill 名称')
    expect(dialog.text()).toContain('请至少选择 1 个 Tool')
    expect(apiMocks.createSkill).not.toHaveBeenCalled()

    await dialog.get('#skill-name').setValue('新建技能')
    await dialog.get('#skill-description').setValue('用于协作的技能')
    await dialog.get('#skill-promptTemplate').setValue('请根据工具结果给出结构化结论。')
    await dialog.get('input[type="checkbox"]').setValue(true)

    let resolveSave: (value: Schemas['Skill']) => void = () => undefined
    apiMocks.createSkill.mockReturnValue(
      new Promise<Schemas['Skill']>((resolve) => {
        resolveSave = resolve
      }),
    )
    const save = dialog.get('[data-action="save-skill"]')
    await save.trigger('click')
    await save.trigger('click')
    expect(apiMocks.createSkill).toHaveBeenCalledTimes(1)
    expect(save.attributes('disabled')).toBeDefined()
    resolveSave({ ...firstSkill, id: 9, name: '新建技能' })
    await flushPromises()
    expect(view.text()).toContain('已创建 Skill')
  })

  it('keeps the prompt draft after server validation failure and does not report success', async () => {
    const view = mountView()
    await flushPromises()
    await view.get('[data-action="create-skill"]').trigger('click')
    const dialog = view.get('[data-modal="skill-editor"]')
    await dialog.get('#skill-name').setValue('服务端校验')
    await dialog.get('#skill-description').setValue('保留草稿')
    await dialog.get('#skill-promptTemplate').setValue('保留这段提示词草稿，等待修正后重试。')
    await dialog.get('input[type="checkbox"]').setValue(true)
    apiMocks.createSkill.mockRejectedValueOnce(new ApiError(400, 'BAD_REQUEST'))

    await dialog.get('[data-action="save-skill"]').trigger('click')
    await flushPromises()

    expect(view.get('[data-testid="editor-server-error"]').text()).toContain('保存失败，请检查填写内容')
    expect((view.get('#skill-name').element as HTMLInputElement).value).toBe('服务端校验')
    expect((view.get('#skill-promptTemplate').element as HTMLTextAreaElement).value).toBe('保留这段提示词草稿，等待修正后重试。')
    expect(view.find('.notice').exists()).toBe(false)
    expect(view.find('[data-modal="skill-editor"]').exists()).toBe(true)

    await dialog.get('[data-action="save-skill"]').trigger('click')
    await flushPromises()
    expect(view.text()).toContain('已创建 Skill')
  })

  it('traps editor focus and restores the create trigger after Escape', async () => {
    const view = mountView()
    await flushPromises()
    document.body.appendChild(view.element)

    const create = view.get('[data-action="create-skill"]')
    ;(create.element as HTMLElement).focus()
    await create.trigger('click')
    await flushPromises()

    const editor = view.get('[data-modal="skill-editor"]')
    expect(document.activeElement).toBe(view.get('#skill-name').element)

    const first = editor.get('.close-button')
    const last = editor.get('[data-action="save-skill"]')
    ;(first.element as HTMLElement).focus()
    await first.trigger('keydown', { key: 'Tab', shiftKey: true })
    expect(document.activeElement).toBe(last.element)
    await last.trigger('keydown', { key: 'Tab' })
    expect(document.activeElement).toBe(first.element)
    await first.trigger('keydown', { key: 'Escape' })

    expect(view.find('[data-modal="skill-editor"]').exists()).toBe(false)
    expect(document.activeElement).toBe(create.element)
  })

  it('traps disable confirmation focus and restores the toggle trigger', async () => {
    const view = mountView()
    await flushPromises()
    document.body.appendChild(view.element)

    const toggle = view.get('[data-action="toggle-skill"][data-skill-id="7"]')
    ;(toggle.element as HTMLElement).focus()
    await toggle.trigger('click')
    await flushPromises()

    const dialog = view.get('[data-modal="skill-confirm"]')
    const cancel = dialog.get('button.secondary')
    const confirm = dialog.get('[data-action="confirm-disable"]')
    const first = dialog.get('.close-button')
    expect(document.activeElement).toBe(cancel.element)
    ;(first.element as HTMLElement).focus()
    await first.trigger('keydown', { key: 'Tab', shiftKey: true })
    expect(document.activeElement).toBe(confirm.element)
    await confirm.trigger('keydown', { key: 'Tab' })
    expect(document.activeElement).toBe(first.element)
    await first.trigger('keydown', { key: 'Escape' })

    expect(view.find('[data-modal="skill-confirm"]').exists()).toBe(false)
    expect(document.activeElement).toBe(toggle.element)
  })

  it('uses the returned skill for edit and confirms disable before toggling', async () => {
    const view = mountView()
    await flushPromises()
    await view.get('[data-action="edit-skill"][data-skill-id="7"]').trigger('click')
    const editor = view.get('[data-modal="skill-editor"]')
    await editor.get('#skill-name').setValue('更新后的技能')
    await editor.get('[data-action="save-skill"]').trigger('click')
    await flushPromises()
    expect(apiMocks.updateSkill).toHaveBeenCalledWith(
      'jwt-token',
      7,
      expect.objectContaining({ name: '更新后的技能' }),
    )

    await view.get('[data-action="toggle-skill"][data-skill-id="7"]').trigger('click')
    expect(view.get('[data-modal="skill-confirm"]').text()).toContain('停用 Skill「事件协同」')
    await view.get('[data-action="confirm-disable"]').trigger('click')
    await flushPromises()
    expect(apiMocks.toggleSkill).toHaveBeenCalledWith('jwt-token', 7, false)
    expect(view.find('[data-modal="skill-confirm"]').exists()).toBe(false)
  })

  it('keeps the confirmation open and exposes a server failure', async () => {
    const view = mountView()
    await flushPromises()
    await view.get('[data-action="toggle-skill"][data-skill-id="7"]').trigger('click')
    const confirm = view.get('[data-action="confirm-disable"]')
    let rejectToggle: (reason?: unknown) => void = () => undefined
    apiMocks.toggleSkill.mockReturnValueOnce(
      new Promise((_, reject) => {
        rejectToggle = reject
      }),
    )
    await confirm.trigger('click')
    await confirm.trigger('click')
    expect(apiMocks.toggleSkill).toHaveBeenCalledTimes(1)
    rejectToggle(new Error('offline'))
    await flushPromises()
    expect(view.get('[data-testid="confirm-server-error"]').text()).toContain('状态更新失败')
    expect(view.find('[data-modal="skill-confirm"]').exists()).toBe(true)

    await view.get('[data-action="confirm-disable"]').trigger('click')
    await flushPromises()
    expect(view.find('[data-modal="skill-confirm"]').exists()).toBe(false)
  })

  it('renders a retryable list failure', async () => {
    apiMocks.listSkills.mockRejectedValueOnce(new Error('offline'))
    const view = mountView()
    await flushPromises()
    expect(view.get('[role="alert"]').text()).toContain('Skill 列表加载失败')
    apiMocks.listSkills.mockResolvedValueOnce([firstSkill])
    await view.get('[data-action="retry-skills"]').trigger('click')
    await flushPromises()
    expect(view.get('[data-skill-id="7"]').text()).toContain('事件协同')
  })
})
