import type { AxiosRequestConfig } from 'axios'
import type { components } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type PendingApproval = Schemas['PendingApproval']
export type ApprovalResult = Schemas['ApprovalResult']
export type ApprovedQuestion = Schemas['ApprovedQuestion']
export type ApprovedTask = Schemas['ApprovedTask']
export type ApprovalArguments = ApprovedQuestion | ApprovedTask
export type ConfirmApprovalRequest = Schemas['ConfirmApprovalRequest']
export type RejectApprovalRequest = Schemas['RejectApprovalRequest']

const missingFields = new Set(['title', 'questionText', 'text', 'eventId', 'sourceMessageIds'])

function isSafeInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

function isPositiveInteger(value: unknown): value is number {
  return isSafeInteger(value) && value > 0
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function hasOnlyKeys(value: Record<string, unknown>, keys: readonly string[]): boolean {
  const allowed = new Set(keys)
  return Object.keys(value).every((key) => allowed.has(key))
}

function isSourceIds(value: unknown): value is number[] {
  return (
    Array.isArray(value) &&
    value.length <= 20 &&
    value.every(isPositiveInteger) &&
    new Set(value).size === value.length
  )
}

function isDateOrNull(value: unknown): value is string | null {
  return value === null || (isString(value) && /^\d{4}-\d{2}-\d{2}$/.test(value))
}

function isProposed(value: unknown): value is PendingApproval['proposed'] {
  if (!isRecord(value) || !hasOnlyKeys(value, [
    'eventId',
    'title',
    'questionText',
    'assigneeId',
    'text',
    'ownerId',
    'dueText',
    'sourceMessageIds',
  ])) {
    return false
  }

  return (
    (value.eventId === undefined || value.eventId === null || isPositiveInteger(value.eventId)) &&
    (value.title === undefined || isString(value.title)) &&
    (value.questionText === undefined || isString(value.questionText)) &&
    (value.assigneeId === undefined || value.assigneeId === null || isPositiveInteger(value.assigneeId)) &&
    (value.text === undefined || isString(value.text)) &&
    (value.ownerId === undefined || value.ownerId === null || isPositiveInteger(value.ownerId)) &&
    (value.dueText === undefined || isDateOrNull(value.dueText)) &&
    (value.sourceMessageIds === undefined || isSourceIds(value.sourceMessageIds))
  )
}

/** Runtime guard for the owner-only, editable pending form. */
export function isPendingApproval(value: unknown): value is PendingApproval {
  if (
    !isRecord(value) ||
    !hasOnlyKeys(value, ['approvalId', 'toolCallId', 'toolName', 'expiresAt', 'proposed', 'missingFields']) ||
    !isPositiveInteger(value.approvalId) ||
    !isPositiveInteger(value.toolCallId) ||
    (value.toolName !== 'create_question' && value.toolName !== 'create_task') ||
    !isString(value.expiresAt) ||
    !Array.isArray(value.missingFields) ||
    !value.missingFields.every((field) => isString(field) && missingFields.has(field)) ||
    !isProposed(value.proposed)
  ) {
    return false
  }

  return new Set(value.missingFields).size === value.missingFields.length
}

function isApprovalDecision(value: unknown): value is Schemas['ApprovalDecision'] {
  return value === 'APPROVED' || value === 'REJECTED'
}

function isToolCallStatus(value: unknown): value is Schemas['ToolCallStatus'] {
  return (
    value === 'PROPOSED' ||
    value === 'PENDING_APPROVAL' ||
    value === 'APPROVED' ||
    value === 'REJECTED' ||
    value === 'EXECUTING' ||
    value === 'SUCCEEDED' ||
    value === 'FAILED' ||
    value === 'CANCELLED'
  )
}

export function isApprovalResult(value: unknown): value is ApprovalResult {
  return (
    isRecord(value) &&
    hasOnlyKeys(value, [
      'approvalId',
      'toolCallId',
      'decision',
      'toolStatus',
      'decidedAt',
      'expiresAt',
      'message',
      'changedFields',
    ]) &&
    isPositiveInteger(value.approvalId) &&
    isPositiveInteger(value.toolCallId) &&
    isApprovalDecision(value.decision) &&
    isToolCallStatus(value.toolStatus) &&
    isString(value.decidedAt) &&
    isString(value.expiresAt) &&
    (value.message === undefined || isString(value.message)) &&
    (value.changedFields === undefined ||
      (Array.isArray(value.changedFields) && value.changedFields.every(isString)))
  )
}

function config(token: string, signal?: AbortSignal): AxiosRequestConfig {
  return { headers: authHeaders(token), signal }
}

export function pending(
  token: string,
  approvalId: number,
  signal?: AbortSignal,
): Promise<PendingApproval> {
  return request<PendingApproval>(
    { ...config(token, signal), method: 'GET', url: `/agent/approvals/${approvalId}` },
    isPendingApproval,
  )
}

export function confirm(
  token: string,
  approvalId: number,
  argumentsValue?: ApprovalArguments | ConfirmApprovalRequest,
  signal?: AbortSignal,
): Promise<ApprovalResult> {
  const data = argumentsValue === undefined
    ? undefined
    : 'arguments' in argumentsValue
      ? argumentsValue
      : { arguments: argumentsValue }
  return request<ApprovalResult>(
    {
      ...config(token, signal),
      method: 'POST',
      url: `/agent/approvals/${approvalId}/confirm`,
      data,
    },
    isApprovalResult,
  )
}

export function reject(
  token: string,
  approvalId: number,
  note?: string | RejectApprovalRequest,
  signal?: AbortSignal,
): Promise<ApprovalResult> {
  const data = note === undefined ? undefined : typeof note === 'string' ? { note } : note
  return request<ApprovalResult>(
    {
      ...config(token, signal),
      method: 'POST',
      url: `/agent/approvals/${approvalId}/reject`,
      data,
    },
    isApprovalResult,
  )
}

export const approvalApi = {
  pending,
  confirm,
  reject,
  get: pending,
  getPendingApproval: pending,
  confirmApproval: confirm,
  rejectApproval: reject,
}

// Named aliases keep the operationId vocabulary available to host components
// without duplicating request/response guards.
export const getPendingApproval = pending
export const confirmApproval = confirm
export const rejectApproval = reject
