import { afterEach, describe, expect, it, vi } from 'vitest'
import type { AxiosRequestConfig } from 'axios'
import type { components } from './generated'

const { request } = vi.hoisted(() => ({ request: vi.fn() }))

vi.mock('./client', () => ({
  authHeaders: (token: string) => ({ Authorization: `Bearer ${token}` }),
  isRecord: (value: unknown): value is Record<string, unknown> =>
    typeof value === 'object' && value !== null && !Array.isArray(value),
  request,
}))

import { createSkill, isSkill, listSkills, skillToolDefinitions, toggleSkill, updateSkill } from './skills'

type Schemas = components['schemas']

const skill = {
  id: 7,
  name: '事件协同',
  description: '帮助梳理事件进展和下一步。',
  promptTemplate: '你是事件协同助理，请基于工具返回内容给出清晰结论。',
  allowedTools: ['analyze_event', 'draft_reply'],
  enabled: true,
  createdBy: { id: 2, name: '系统管理员' },
  createdAt: '2026-12-28T09:00:00+08:00',
  updatedAt: '2026-12-29T10:30:00+08:00',
} satisfies Schemas['Skill']

describe('skill REST API', () => {
  afterEach(() => request.mockReset())

  it('exposes the six Iter 3 Agent tools, including the read-only workbench query', () => {
    expect(skillToolDefinitions.map((tool) => tool.name)).toEqual([
      'query_workbench',
      'analyze_event',
      'summarize_conversation',
      'draft_reply',
      'create_question',
      'create_task',
    ])
    expect(skillToolDefinitions[0]).toMatchObject({ name: 'query_workbench', kind: '只读' })
  })

  it('lists skills with bearer auth and validates the response shape', async () => {
    let config: AxiosRequestConfig | undefined
    request.mockImplementation(async (value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      config = value
      expect(guard([skill])).toBe(true)
      return [skill]
    })

    await expect(listSkills('jwt-token')).resolves.toEqual([skill])
    expect(config).toMatchObject({
      method: 'GET',
      url: '/admin/skills',
      headers: { Authorization: 'Bearer jwt-token' },
    })
  })

  it('uses the contract payload for create, update, and toggle operations', async () => {
    const configs: AxiosRequestConfig[] = []
    request.mockImplementation(async (value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      configs.push(value)
      expect(guard(skill)).toBe(true)
      return skill
    })
    const payload = {
      name: skill.name,
      description: skill.description,
      promptTemplate: skill.promptTemplate,
      allowedTools: skill.allowedTools,
      enabled: true,
    } satisfies Schemas['SkillUpsertRequest']

    await expect(createSkill('jwt-token', payload)).resolves.toEqual(skill)
    await expect(updateSkill('jwt-token', skill.id, payload)).resolves.toEqual(skill)
    await expect(toggleSkill('jwt-token', skill.id, false)).resolves.toEqual(skill)

    expect(configs).toMatchObject([
      { method: 'POST', url: '/admin/skills', data: payload },
      { method: 'PUT', url: '/admin/skills/7', data: payload },
      { method: 'PATCH', url: '/admin/skills/7/enabled', data: { enabled: false } },
    ])
    for (const config of configs) expect(config.headers).toEqual({ Authorization: 'Bearer jwt-token' })
  })

  it('rejects malformed or unknown-tool responses through the guard', () => {
    expect(isSkill({ ...skill, id: '7' })).toBe(false)
    expect(isSkill({ ...skill, allowedTools: ['unknown_tool'] })).toBe(false)
    expect(isSkill({ ...skill, createdBy: { id: 0, name: '未知' } })).toBe(false)
    expect(isSkill({ ...skill, enabled: 'true' })).toBe(false)
  })
})
