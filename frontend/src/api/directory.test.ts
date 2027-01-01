import type { AxiosAdapter, AxiosResponse } from 'axios'
import { afterEach, describe, expect, it } from 'vitest'
import type { components } from './generated'
import { apiClient } from './client'
import { directoryApi } from './directory'

type Schemas = components['schemas']

const profile = {
  id: 7,
  account: 'U007',
  name: '测试用户',
  departmentId: 3,
  departmentName: '协同中心',
  position: '成员',
  role: 'FRONTLINE',
  status: 'ACTIVE',
  leaderId: null,
  leaderName: null,
  sharedGroups: [{ id: 4, code: 'C004', name: '服务保障群', memberCount: 3 }],
} satisfies Schemas['UserProfile']

const ok = <T>(data: T) => ({
  code: 'OK',
  message: '成功',
  requestId: 'req_directory',
  data,
})

function response<T>(config: Parameters<AxiosAdapter>[0], status: number, data: T): AxiosResponse<T> {
  return { config, data, headers: {}, status, statusText: String(status) }
}

describe('directory REST API', () => {
  const originalAdapter = apiClient.defaults.adapter

  afterEach(() => {
    apiClient.defaults.adapter = originalAdapter
  })

  it('loads departments, users, groups and a profile with bearer auth and typed query params', async () => {
    const requests: Parameters<AxiosAdapter>[0][] = []
    apiClient.defaults.adapter = async (config) => {
      requests.push(config)
      if (config.url === '/directory/departments') {
        return response(config, 200, ok([{ id: 3, name: '协同中心', sortOrder: 1, memberCount: 1 }]))
      }
      if (config.url === '/directory/users') {
        return response(config, 200, ok({ items: [profile], page: 1, pageSize: 20, total: 1 }))
      }
      if (config.url === '/directory/groups') {
        return response(config, 200, ok({ items: [], page: 1, pageSize: 20, total: 0 }))
      }
      return response(config, 200, ok(profile))
    }

    const signal = new AbortController().signal
    await expect(directoryApi.listDepartments('jwt-token', signal)).resolves.toHaveLength(1)
    await expect(
      directoryApi.listDirectoryUsers(
        'jwt-token',
        { q: '成员', departmentId: 3, page: 1, pageSize: 20 },
        signal,
      ),
    ).resolves.toMatchObject({ total: 1 })
    await expect(
      directoryApi.listGroups('jwt-token', { q: '群', page: 1, pageSize: 20 }, signal),
    ).resolves.toMatchObject({ total: 0 })
    await expect(directoryApi.getUserProfile('jwt-token', 7, signal)).resolves.toEqual(profile)

    expect(requests.map((request) => request.url)).toEqual([
      '/directory/departments',
      '/directory/users',
      '/directory/groups',
      '/directory/users/7',
    ])
    expect(requests[0].headers?.Authorization).toBe('Bearer jwt-token')
    expect(requests[1].params).toEqual({ q: '成员', departmentId: 3, page: 1, pageSize: 20 })
    expect(requests[1].signal).toBe(signal)
  })

  it('opens an existing or new direct conversation with the requested user', async () => {
    let request: Parameters<AxiosAdapter>[0] | undefined
    apiClient.defaults.adapter = async (config) => {
      request = config
      return response(
        config,
        200,
        ok({
          id: 42,
          code: 'C042',
          type: 'DIRECT',
          name: '测试用户',
          members: [profile],
          visibleMessageCount: 0,
        } satisfies Schemas['ConversationDetail']),
      )
    }

    await expect(directoryApi.openDirectConversation('jwt-token', 7)).resolves.toMatchObject({ id: 42 })
    expect(request?.url).toBe('/conversations/direct')
    expect(request?.method).toBe('post')
    expect(request?.headers?.Authorization).toBe('Bearer jwt-token')
    expect(request?.data).toBe(JSON.stringify({ userId: 7 }))
  })

  it('rejects malformed directory payloads instead of exposing untyped data', async () => {
    apiClient.defaults.adapter = async (config) =>
      response(config, 200, ok({ items: [{}], page: 1, pageSize: 20, total: 1 }))

    await expect(directoryApi.listDirectoryUsers('jwt-token')).rejects.toMatchObject({ status: 500 })
  })

  it('does not open another member or an unrelated direct conversation', async () => {
    apiClient.defaults.adapter = async (config) =>
      response(
        config,
        200,
        ok(
          config.url?.includes('/directory/users/')
            ? profile
            : {
                id: 42,
                code: 'C042',
                type: 'DIRECT',
                name: '',
                members: [profile],
                visibleMessageCount: 0,
              },
        ),
      )
    await expect(directoryApi.getUserProfile('test', 9)).rejects.toMatchObject({ status: 500 })
    await expect(directoryApi.openDirectConversation('test', 9)).rejects.toMatchObject({ status: 500 })
  })

  it('does not display a direct conversation as a directory group', async () => {
    apiClient.defaults.adapter = async (config) =>
      response(
        config,
        200,
        ok({
          items: [
            {
              id: 42,
              code: 'C042',
              name: '单聊',
              type: 'DIRECT',
              memberCount: 2,
              hasMention: false,
              lastMessage: null,
            },
          ],
          page: 1,
          pageSize: 20,
          total: 1,
        }),
      )
    await expect(directoryApi.listGroups('test')).rejects.toMatchObject({ status: 500 })
  })
})
