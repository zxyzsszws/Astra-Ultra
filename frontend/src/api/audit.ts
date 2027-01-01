import type { AxiosRequestConfig } from 'axios'
import type { components, operations } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type AuditAction = Schemas['AuditAction']
export type AuditTarget = Schemas['AuditTarget']
export type AuditResult = Schemas['AuditLogItem']['result']
export type ListAuditLogsQuery = NonNullable<operations['listAuditLogs']['parameters']['query']>

/**
 * `detail` is intentionally narrowed at the API boundary. The OpenAPI contract
 * leaves this object extensible, but the admin UI must never render arbitrary
 * detail JSON. These are the only structured values that can cross into the
 * view layer.
 */
export type AuditSafeDetail = Partial<{
  changedFields: string[]
  status: string
  reasonCode: string
  toolName: string
  latencyMs: number
  affectedCount: number
}>

export type AuditLogItem = Omit<Schemas['AuditLogItem'], 'detail'> & {
  detail?: AuditSafeDetail | null
}

export type AuditLogPage = Omit<Schemas['AuditLogPage'], 'items'> & {
  items: AuditLogItem[]
}

const auditActions = [
  'AUTH_LOGIN',
  'AUTH_LOGIN_FAILED',
  'AUTH_LOGOUT',
  'ACCESS_DENIED',
  'ACCOUNT_ENABLED',
  'ACCOUNT_DISABLED',
  'ACCOUNT_ROLE_CHANGED',
  'DIRECT_CREATED',
  'MESSAGE_SENT',
  'WORKBENCH_REPLY_SENT',
  'QUESTION_CREATED',
  'QUESTION_REPLIED',
  'QUESTION_RESOLVED',
  'TASK_CREATED',
  'PERSONAL_TODO_UPSERTED',
  'PERSONAL_TODO_DELETED',
  'SKILL_CREATED',
  'SKILL_UPDATED',
  'SKILL_TOGGLED',
  'MODEL_CONFIG_UPDATED',
  'MODEL_CONFIG_TESTED',
  'AGENT_SESSION_CREATED',
  'AGENT_SESSION_DELETED',
  'AGENT_RUN_STARTED',
  'AGENT_RUN_FINISHED',
  'AGENT_RUN_CANCELLED',
  'AGENT_TOOL_APPROVED',
  'AGENT_TOOL_REJECTED',
  'AGENT_TOOL_EXECUTED',
  'DATA_IMPORT',
] as const satisfies readonly AuditAction[]

const auditTargets = [
  'USER',
  'CONVERSATION',
  'MESSAGE',
  'EVENT',
  'QUESTION',
  'TASK',
  'PERSONAL_TODO',
  'SKILL',
  'MODEL_CONFIG',
  'AGENT_SESSION',
  'AGENT_RUN',
  'AGENT_TOOL_CALL',
] as const satisfies readonly Exclude<AuditTarget, null>[]

const auditActionSet = new Set<string>(auditActions)
const auditTargetSet = new Set<string>(auditTargets)

export type AuditActionGroup = {
  label: string
  actions: readonly AuditAction[]
}

/** Selector groups are presentation metadata; requests still send one enum. */
export const auditActionGroups: readonly AuditActionGroup[] = [
  {
    label: '认证登录',
    actions: ['AUTH_LOGIN', 'AUTH_LOGIN_FAILED', 'AUTH_LOGOUT', 'ACCESS_DENIED'],
  },
  {
    label: '账号与角色',
    actions: ['ACCOUNT_ENABLED', 'ACCOUNT_DISABLED', 'ACCOUNT_ROLE_CHANGED'],
  },
  {
    label: 'Skill 管理',
    actions: ['SKILL_CREATED', 'SKILL_UPDATED', 'SKILL_TOGGLED'],
  },
  {
    label: '模型配置',
    actions: ['MODEL_CONFIG_UPDATED', 'MODEL_CONFIG_TESTED'],
  },
  {
    label: '工作台与消息',
    actions: [
      'DIRECT_CREATED',
      'MESSAGE_SENT',
      'WORKBENCH_REPLY_SENT',
      'QUESTION_CREATED',
      'QUESTION_REPLIED',
      'QUESTION_RESOLVED',
      'TASK_CREATED',
      'PERSONAL_TODO_UPSERTED',
      'PERSONAL_TODO_DELETED',
    ],
  },
  {
    label: 'Agent 与 Tool',
    actions: [
      'AGENT_SESSION_CREATED',
      'AGENT_SESSION_DELETED',
      'AGENT_RUN_STARTED',
      'AGENT_RUN_FINISHED',
      'AGENT_RUN_CANCELLED',
      'AGENT_TOOL_APPROVED',
      'AGENT_TOOL_REJECTED',
      'AGENT_TOOL_EXECUTED',
    ],
  },
  { label: '其他', actions: ['DATA_IMPORT'] },
] as const

export const auditActionLabels: Readonly<Record<AuditAction, string>> = {
  AUTH_LOGIN: '登录成功',
  AUTH_LOGIN_FAILED: '登录失败',
  AUTH_LOGOUT: '退出登录',
  ACCESS_DENIED: '访问被拒绝',
  ACCOUNT_ENABLED: '启用账号',
  ACCOUNT_DISABLED: '停用账号',
  ACCOUNT_ROLE_CHANGED: '修改角色',
  DIRECT_CREATED: '发起单聊',
  MESSAGE_SENT: '发送消息',
  WORKBENCH_REPLY_SENT: '工作台回复',
  QUESTION_CREATED: '创建问题',
  QUESTION_REPLIED: '回复问题',
  QUESTION_RESOLVED: '解决问题',
  TASK_CREATED: '创建任务',
  PERSONAL_TODO_UPSERTED: '保存个人待办',
  PERSONAL_TODO_DELETED: '删除个人待办',
  SKILL_CREATED: '新建 Skill',
  SKILL_UPDATED: '编辑 Skill',
  SKILL_TOGGLED: '启停 Skill',
  MODEL_CONFIG_UPDATED: '修改模型配置',
  MODEL_CONFIG_TESTED: '测试模型配置',
  AGENT_SESSION_CREATED: '创建 AI 会话',
  AGENT_SESSION_DELETED: '删除 AI 会话',
  AGENT_RUN_STARTED: '开始 AI 运行',
  AGENT_RUN_FINISHED: 'AI 回答完成',
  AGENT_RUN_CANCELLED: '取消 AI 运行',
  AGENT_TOOL_APPROVED: '确认写入',
  AGENT_TOOL_REJECTED: '取消写入',
  AGENT_TOOL_EXECUTED: '执行 Tool',
  DATA_IMPORT: '数据导入',
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isSafeInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

function isOptionalString(value: unknown): value is string | null | undefined {
  return value === undefined || value === null || isString(value)
}

function isOptionalInteger(value: unknown): value is number | null | undefined {
  return value === undefined || value === null || (isSafeInteger(value) && value > 0)
}

function isAuditAction(value: unknown): value is AuditAction {
  return isString(value) && auditActionSet.has(value)
}

function isAuditTarget(value: unknown): value is AuditTarget | undefined {
  return value === undefined || value === null || (isString(value) && auditTargetSet.has(value))
}

function isAuditResult(value: unknown): value is AuditResult {
  return value === 'SUCCESS' || value === 'FAILED' || value === 'DENIED'
}

function isDetailStringList(value: unknown): value is string[] {
  return (
    Array.isArray(value) && value.length <= 32 && value.every((item) => isString(item) && item.length <= 80)
  )
}

function isDetailNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0
}

/** The guard accepts the extensible contract object; sanitization happens below. */
function isAuditDetail(value: unknown): value is Record<string, unknown> | null | undefined {
  return value === undefined || value === null || isRecord(value)
}

export function isAuditLogItem(value: unknown): value is Schemas['AuditLogItem'] {
  return (
    isRecord(value) &&
    isSafeInteger(value.id) &&
    value.id > 0 &&
    isString(value.occurredAt) &&
    Number.isFinite(Date.parse(value.occurredAt)) &&
    isAuditAction(value.actionType) &&
    isString(value.summary) &&
    isAuditResult(value.result) &&
    isOptionalInteger(value.actorId) &&
    isOptionalString(value.actorName) &&
    isAuditTarget(value.targetType) &&
    isOptionalInteger(value.targetId) &&
    isOptionalString(value.targetCode) &&
    isOptionalString(value.requestId) &&
    isAuditDetail(value.detail)
  )
}

export function isAuditLogPage(value: unknown): value is Schemas['AuditLogPage'] {
  return (
    isRecord(value) &&
    Array.isArray(value.items) &&
    value.items.every(isAuditLogItem) &&
    isSafeInteger(value.page) &&
    value.page >= 1 &&
    isSafeInteger(value.pageSize) &&
    value.pageSize >= 1 &&
    value.pageSize <= 100 &&
    isSafeInteger(value.total) &&
    value.total >= 0
  )
}

// detail 是开放对象。除了核对键名，还要避免将任意文本当作状态或工具名展示。
const fields = new Set([
  'name',
  'description',
  'enabled',
  'allowedTools',
  'role',
  'status',
  'temperature',
  'maxTokens',
  'model',
  'timeoutSeconds',
  'baseUrl',
])
const tools = new Set<string>([
  'create_task',
  'create_question',
  'summarize_conversation',
  'analyze_event',
  'draft_reply',
] satisfies Schemas['ToolName'][])
const reasons = new Set<string>([
  'BAD_REQUEST',
  'VALIDATION_ERROR',
  'UNAUTHORIZED',
  'TOKEN_EXPIRED',
  'AUTH_ACCOUNT_DISABLED',
  'FORBIDDEN',
  'NOT_FOUND',
  'CONFLICT',
  'APPROVAL_ALREADY_DECIDED',
  'AGENT_RUN_ACTIVE',
  'RATE_LIMITED',
  'AGENT_BUSY',
  'INTERNAL_ERROR',
  'LLM_UPSTREAM_ERROR',
] satisfies Schemas['ErrorCode'][])
const statuses = new Set([
  'ACTIVE',
  'DISABLED',
  'SUCCESS',
  'SUCCEEDED',
  'FAILED',
  'DENIED',
  'APPROVED',
  'REJECTED',
  'CANCELLED',
  'TIMEOUT',
  'RUNNING',
  'WAITING_APPROVAL',
])

function sanitizeAuditDetail(value: unknown): AuditSafeDetail | null {
  if (!isRecord(value)) return null

  const detail: AuditSafeDetail = {}
  if (isDetailStringList(value.changedFields)) {
    const names = value.changedFields.filter((field) => fields.has(field))
    if (names.length) detail.changedFields = names
  }
  if (isString(value.status) && statuses.has(value.status)) detail.status = value.status
  if (isString(value.reasonCode) && reasons.has(value.reasonCode)) detail.reasonCode = value.reasonCode
  if (isString(value.toolName) && tools.has(value.toolName)) detail.toolName = value.toolName
  if (isDetailNumber(value.latencyMs)) detail.latencyMs = value.latencyMs
  if (isDetailNumber(value.affectedCount) && Number.isSafeInteger(value.affectedCount)) {
    detail.affectedCount = value.affectedCount
  }
  return Object.keys(detail).length ? detail : null
}

function sanitizeAuditLogItem(value: Schemas['AuditLogItem']): AuditLogItem {
  const item: AuditLogItem = {
    id: value.id,
    occurredAt: value.occurredAt,
    actionType: value.actionType,
    summary: value.summary,
    result: value.result,
  }
  if (value.actorId !== undefined) item.actorId = value.actorId
  if (value.actorName !== undefined) item.actorName = value.actorName
  if (value.targetType !== undefined) item.targetType = value.targetType
  if (value.targetId !== undefined) item.targetId = value.targetId
  if (value.targetCode !== undefined) item.targetCode = value.targetCode
  if (value.requestId !== undefined) item.requestId = value.requestId
  const detail = sanitizeAuditDetail(value.detail)
  if (detail) item.detail = detail
  return item
}

function sanitizeAuditLogPage(value: Schemas['AuditLogPage']): AuditLogPage {
  return {
    items: value.items.map(sanitizeAuditLogItem),
    page: value.page,
    pageSize: value.pageSize,
    total: value.total,
  }
}

function listConfig(token: string, query: ListAuditLogsQuery, signal?: AbortSignal): AxiosRequestConfig {
  return {
    method: 'GET',
    url: '/admin/audit-logs',
    headers: authHeaders(token),
    params: query,
    signal,
  }
}

export async function listAuditLogs(
  token: string,
  query: ListAuditLogsQuery,
  signal?: AbortSignal,
): Promise<AuditLogPage> {
  const page = await request<Schemas['AuditLogPage']>(listConfig(token, query, signal), isAuditLogPage)
  return sanitizeAuditLogPage(page)
}

export const auditApi = { listAuditLogs }
