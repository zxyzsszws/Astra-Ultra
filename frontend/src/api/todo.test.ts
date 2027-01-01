import type { AxiosAdapter, AxiosResponse } from 'axios'
import { afterEach, describe, expect, it } from 'vitest'
import type { components } from './generated'
import { apiClient } from './client'
import { deletePersonalTodo, upsertPersonalTodo } from './todo'

type Schemas = components['schemas']

const todo = {
  id: 91,
  userId: 8,
  taskId: 31,
  text: '今晚确认窗口',
  dueDate: '2026-12-29',
  createdAt: '2026-12-28T12:00:00+08:00',
  updatedAt: '2026-12-28T12:00:00+08:00',
} satisfies Schemas['PersonalTodo']

const ok = <T>(data: T) => ({
  code: 'OK',
  message: '成功',
  requestId: 'req_todo',
  data,
})

function response<T>(config: Parameters<AxiosAdapter>[0], status: number, data: T): AxiosResponse<T> {
  return { config, data, headers: {}, status, statusText: String(status) }
}

describe('personal todo REST API', () => {
  const originalAdapter = apiClient.defaults.adapter

  afterEach(() => {
    apiClient.defaults.adapter = originalAdapter
  })

  it('upserts a todo with bearer auth and the contract payload', async () => {
    let request: Parameters<AxiosAdapter>[0] | undefined
    apiClient.defaults.adapter = async (config) => {
      request = config
      return response(config, 200, ok(todo))
    }

    await expect(
      upsertPersonalTodo('jwt-token', 31, { text: '今晚确认窗口', dueDate: '2026-12-29' }),
    ).resolves.toEqual(todo)

    expect(request?.url).toBe('/workbench/tasks/31/personal-todo')
    expect(request?.method).toBe('put')
    expect(request?.headers?.Authorization).toBe('Bearer jwt-token')
    expect(request?.data).toBe(JSON.stringify({ text: '今晚确认窗口', dueDate: '2026-12-29' }))
  })

  it('deletes a todo with bearer auth and accepts the empty response', async () => {
    let request: Parameters<AxiosAdapter>[0] | undefined
    apiClient.defaults.adapter = async (config) => {
      request = config
      return response(config, 200, ok(null))
    }

    await expect(deletePersonalTodo('jwt-token', 31)).resolves.toBeNull()
    expect(request?.url).toBe('/workbench/tasks/31/personal-todo')
    expect(request?.method).toBe('delete')
    expect(request?.headers?.Authorization).toBe('Bearer jwt-token')
  })

  it('rejects malformed todo responses instead of exposing untyped data', async () => {
    apiClient.defaults.adapter = async (config) => response(config, 200, ok({ ...todo, taskId: '31' }))

    await expect(upsertPersonalTodo('jwt-token', 31, { text: '事项' })).rejects.toMatchObject({ status: 500 })
  })

  it('rejects a todo response with an impossible due date', async () => {
    apiClient.defaults.adapter = async (config) =>
      response(config, 200, ok({ ...todo, dueDate: '2026-02-31' }))

    await expect(upsertPersonalTodo('jwt-token', 31, { text: '事项' })).rejects.toMatchObject({ status: 500 })
  })
})
