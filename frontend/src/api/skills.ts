import type { components } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type Skill = Schemas['Skill']
export type SkillUpsertRequest = Schemas['SkillUpsertRequest']
export type ToolName = Schemas['ToolName']

export type SkillToolDefinition = {
  name: ToolName
  label: string
  kind: '只读' | '写入 · 需确认'
  description: string
}

/**
 * Iter 3 exposes the six tools from the contract. This is display metadata only;
 * the server remains the source of truth for the whitelist and permissions.
 */
export const skillToolDefinitions: readonly SkillToolDefinition[] = [
  {
    name: 'query_workbench',
    label: '工作台查询',
    kind: '只读',
    description: '查询当前账号可见的事件、问题、任务与消息证据',
  },
  {
    name: 'analyze_event',
    label: '事件分析',
    kind: '只读',
    description: '读取事件进展、问题、任务与消息证据，生成分析',
  },
  {
    name: 'summarize_conversation',
    label: '会话摘要',
    kind: '只读',
    description: '总结指定会话的要点、进展与待办',
  },
  {
    name: 'draft_reply',
    label: '回复草拟',
    kind: '只读',
    description: '基于事件或会话生成回复草稿，不直接发送',
  },
  {
    name: 'create_question',
    label: '创建问题单',
    kind: '写入 · 需确认',
    description: '创建问题单并关联事件与来源消息',
  },
  {
    name: 'create_task',
    label: '创建任务',
    kind: '写入 · 需确认',
    description: '创建任务并关联事件与来源消息',
  },
] as const

const toolNames = new Set<ToolName>(skillToolDefinitions.map((tool) => tool.name))

function isSafeInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isToolName(value: unknown): value is ToolName {
  return isString(value) && toolNames.has(value as ToolName)
}

function isUserBrief(value: unknown): value is Schemas['UserBrief'] {
  return isRecord(value) && isSafeInteger(value.id) && value.id > 0 && isString(value.name)
}

export function isSkill(value: unknown): value is Skill {
  return (
    isRecord(value) &&
    isSafeInteger(value.id) &&
    value.id > 0 &&
    isString(value.name) &&
    isString(value.description) &&
    isString(value.promptTemplate) &&
    Array.isArray(value.allowedTools) &&
    value.allowedTools.every(isToolName) &&
    typeof value.enabled === 'boolean' &&
    (value.createdBy === undefined || value.createdBy === null || isUserBrief(value.createdBy)) &&
    isString(value.createdAt) &&
    isString(value.updatedAt)
  )
}

export function isSkillList(value: unknown): value is Skill[] {
  return Array.isArray(value) && value.every(isSkill)
}

export function listSkills(token: string): Promise<Skill[]> {
  return request<Skill[]>(
    {
      method: 'GET',
      url: '/admin/skills',
      headers: authHeaders(token),
    },
    isSkillList,
  )
}

export function createSkill(token: string, payload: SkillUpsertRequest): Promise<Skill> {
  return request<Skill>(
    {
      method: 'POST',
      url: '/admin/skills',
      headers: authHeaders(token),
      data: payload,
    },
    isSkill,
  )
}

export function updateSkill(
  token: string,
  skillId: number,
  payload: SkillUpsertRequest,
): Promise<Skill> {
  return request<Skill>(
    {
      method: 'PUT',
      url: `/admin/skills/${skillId}`,
      headers: authHeaders(token),
      data: payload,
    },
    isSkill,
  )
}

export function toggleSkill(token: string, skillId: number, enabled: boolean): Promise<Skill> {
  return request<Skill>(
    {
      method: 'PATCH',
      url: `/admin/skills/${skillId}/enabled`,
      headers: authHeaders(token),
      data: { enabled },
    },
    isSkill,
  )
}

export const skillsApi = { listSkills, createSkill, updateSkill, toggleSkill }
