import { isCalendarDate } from '../utils/calendarDate'
import type { components } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type PersonalTodo = Schemas['PersonalTodo']
export type PersonalTodoUpsertRequest = Schemas['PersonalTodoUpsertRequest']

function isSafeInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

function isPositiveInteger(value: unknown): value is number {
  return isSafeInteger(value) && value > 0
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

export function isPersonalTodo(value: unknown): value is PersonalTodo {
  return (
    isRecord(value) &&
    isPositiveInteger(value.id) &&
    isPositiveInteger(value.userId) &&
    isPositiveInteger(value.taskId) &&
    isString(value.text) &&
    (value.dueDate === undefined || value.dueDate === null || isCalendarDate(value.dueDate)) &&
    isString(value.createdAt) &&
    isString(value.updatedAt)
  )
}

function isEmptyResponse(value: unknown): value is null {
  return value === null
}

export function upsertPersonalTodo(
  token: string,
  taskId: number,
  payload: PersonalTodoUpsertRequest,
): Promise<PersonalTodo> {
  return request<PersonalTodo>(
    {
      method: 'PUT',
      url: `/workbench/tasks/${taskId}/personal-todo`,
      headers: authHeaders(token),
      data: payload,
    },
    isPersonalTodo,
  )
}

export function deletePersonalTodo(token: string, taskId: number): Promise<null> {
  return request<null>(
    {
      method: 'DELETE',
      url: `/workbench/tasks/${taskId}/personal-todo`,
      headers: authHeaders(token),
    },
    isEmptyResponse,
  )
}

export const todoApi = { upsertPersonalTodo, deletePersonalTodo }
