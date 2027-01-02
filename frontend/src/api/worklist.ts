import type { components, operations } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type WorkbenchEventPage = Schemas['WorkbenchEventPage']
export type WorkbenchEventQuery = NonNullable<operations['listWorkbenchEvents']['parameters']['query']>

function isSafeInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

function isNonNegativeInteger(value: unknown): value is number {
  return isSafeInteger(value) && value >= 0
}

function isPositiveInteger(value: unknown): value is number {
  return isSafeInteger(value) && value > 0
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isWorkbenchCounts(value: unknown): value is Schemas['WorkbenchCounts'] {
  return (
    isRecord(value) &&
    isNonNegativeInteger(value.mine) &&
    isNonNegativeInteger(value.other) &&
    isNonNegativeInteger(value.all) &&
    isNonNegativeInteger(value.pending) &&
    value.all === value.mine + value.other
  )
}

function isWorkbenchEventSummary(value: unknown): value is Schemas['WorkbenchEventSummary'] {
  return (
    isRecord(value) &&
    (value.itemType === 'event' || value.itemType === 'question') &&
    isPositiveInteger(value.itemId) &&
    isString(value.code) &&
    isString(value.title) &&
    typeof value.pending === 'boolean' &&
    Array.isArray(value.pendingTags) &&
    value.pendingTags.every(isString) &&
    isString(value.progressSummary) &&
    isString(value.nextStep) &&
    isString(value.ownerName) &&
    (value.evidenceTime === null || isString(value.evidenceTime)) &&
    typeof value.related === 'boolean' &&
    (value.matchedQuestionIds === undefined || ids(value.matchedQuestionIds)) &&
    (value.matchedTaskIds === undefined || ids(value.matchedTaskIds))
  )
}

function ids(value: unknown): value is number[] {
  return Array.isArray(value) && value.every((id) => isPositiveInteger(id))
}

export function isWorkbenchEventPage(value: unknown): value is WorkbenchEventPage {
  return (
    isRecord(value) &&
    isWorkbenchCounts(value.counts) &&
    Array.isArray(value.items) &&
    value.items.every(isWorkbenchEventSummary) &&
    isPositiveInteger(value.page) &&
    isPositiveInteger(value.pageSize) &&
    isNonNegativeInteger(value.total)
  )
}

export function listWorkbenchEvents(
  token: string,
  params?: WorkbenchEventQuery,
  signal?: AbortSignal,
): Promise<WorkbenchEventPage> {
  return request<WorkbenchEventPage>(
    {
      method: 'GET',
      url: '/workbench/events',
      headers: authHeaders(token),
      params,
      signal,
    },
    isWorkbenchEventPage,
  )
}

export const worklistApi = { listWorkbenchEvents }
