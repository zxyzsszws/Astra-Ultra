import type { AxiosAdapter, AxiosResponse } from 'axios'
import { afterEach, describe, expect, it } from 'vitest'
import type { components, operations } from './generated'
import { ApiError, api, apiClient, onUnauthorized, type ListConversationsQuery } from './client'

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
  sharedGroups: [],
} satisfies Schemas['UserProfile']

const loginResult = {
  token: 'jwt-token',
  expiresAt: '2026-12-29T10:00:00+08:00',
  user: profile,
} satisfies Schemas['LoginResult']

const emptyPage = {
  items: [],
  page: 1,
  pageSize: 20,
  total: 0,
} satisfies Schemas['ConversationPage']

const ok = <T>(data: T) => ({
  code: 'OK',
  message: '成功',
  requestId: 'req_test',
  data,
})

const unauthorized = {
  code: 'UNAUTHORIZED',
  message: '未登录',
  requestId: 'req_401',
} satisfies operations['getCurrentUser']['responses'][401]['content']['application/json']

const forbidden = {
  code: 'FORBIDDEN',
  message: '无权限',
  requestId: 'req_403',
} satisfies operations['getConversation']['responses'][403]['content']['application/json']

const conflict = {
  code: 'CONFLICT',
  message: '请求冲突',
  requestId: 'req_409',
} satisfies operations['sendMessage']['responses'][409]['content']['application/json']

function response<T>(config: Parameters<AxiosAdapter>[0], status: number, data: T): AxiosResponse<T> {
  return { config, data, headers: {}, status, statusText: String(status) }
}

describe('REST API client', () => {
  const originalAdapter = apiClient.defaults.adapter

  afterEach(() => {
    apiClient.defaults.adapter = originalAdapter
  })

  it('notifies the current session only for authenticated 401s and releases the handler', async () => {
    const expired: string[] = []
    const stop = onUnauthorized((token) => expired.push(token))
    apiClient.defaults.adapter = async (config) => response(config, 401, unauthorized)
    await expect(api.login({ account: 'U007', password: 'wrong' })).rejects.toMatchObject({ status: 401 })
    await expect(api.conversations('obsolete', {})).rejects.toMatchObject({ status: 401 })
    stop()
    await expect(api.me('later')).rejects.toMatchObject({ status: 401 })
    expect(expired).toEqual(['obsolete'])
  })

  it('returns login data and sends the JSON credentials to same-origin /api', async () => {
    let request: Parameters<AxiosAdapter>[0] | undefined
    apiClient.defaults.adapter = async (config) => {
      request = config
      return response(config, 200, ok(loginResult))
    }

    await expect(api.login({ account: 'U007', password: 'secret' })).resolves.toEqual(loginResult)
    expect(request?.baseURL).toBe('/api')
    expect(request?.url).toBe('/auth/login')
    expect(request?.method).toBe('post')
    expect(request?.data).toBe(JSON.stringify({ account: 'U007', password: 'secret' }))
    expect(request?.timeout).toBeGreaterThan(0)
  })

  it('returns a valid user response and sends a bearer token', async () => {
    let request: Parameters<AxiosAdapter>[0] | undefined
    apiClient.defaults.adapter = async (config) => {
      request = config
      return response(config, 200, ok(profile))
    }

    await expect(api.me('jwt-token')).resolves.toEqual(profile)
    expect(request?.headers.Authorization).toBe('Bearer jwt-token')
  })

  it('normalizes logout with the contract empty response to void', async () => {
    apiClient.defaults.adapter = async (config) => response(config, 200, ok(null))

    await expect(api.logout('jwt-token')).resolves.toBeUndefined()
  })

  it('returns an empty conversation page and forwards query and abort signal', async () => {
    let request: Parameters<AxiosAdapter>[0] | undefined
    const signal = new AbortController().signal
    const query = { filter: 'all', page: 1, pageSize: 20 } satisfies ListConversationsQuery
    apiClient.defaults.adapter = async (config) => {
      request = config
      return response(config, 200, ok(emptyPage))
    }

    await expect(api.conversations('jwt-token', query, signal)).resolves.toEqual(emptyPage)
    expect(request?.url).toBe('/conversations')
    expect(request?.params).toEqual(query)
    expect(request?.signal).toBe(signal)
  })

  it.each([
    [401, unauthorized],
    [403, forbidden],
    [409, conflict],
  ] as const)('normalizes the %i contract error without exposing its response body', async (status, data) => {
    apiClient.defaults.adapter = async (config) => response(config, status, data)

    const failure = api.me('jwt-token')
    await expect(failure).rejects.toMatchObject({ status, code: data.code })
    await expect(failure).rejects.toBeInstanceOf(ApiError)
    await failure.catch((error) => {
      expect(error.message).not.toContain(data.message)
      expect(error.message).not.toContain(data.requestId)
      expect(error.response).toBeUndefined()
    })
  })

  it('rejects an HTML response and malformed successful envelopes', async () => {
    apiClient.defaults.adapter = async (config) => response(config, 200, '<html>login page</html>')
    await expect(api.login({ account: 'U007', password: 'secret' })).rejects.toMatchObject({ status: 500 })

    apiClient.defaults.adapter = async (config) => response(config, 200, { code: 'OK', data: profile })
    await expect(api.me('jwt-token')).rejects.toMatchObject({ status: 500 })
  })

  it.each([401, 403] as const)(
    'keeps an authentication or permission status for a malformed error package (%i)',
    async (status) => {
      apiClient.defaults.adapter = async (config) => response(config, status, '<html>error page</html>')

      await expect(api.me('jwt-token')).rejects.toMatchObject({ status, code: undefined })
    },
  )

  it('rejects invalid login, user and conversation data instead of returning it', async () => {
    apiClient.defaults.adapter = async (config) => response(config, 200, ok({ ...loginResult, token: '' }))
    await expect(api.login({ account: 'U007', password: 'secret' })).rejects.toBeInstanceOf(ApiError)

    apiClient.defaults.adapter = async (config) =>
      response(config, 200, ok({ ...profile, sharedGroups: 'nope' }))
    await expect(api.me('jwt-token')).rejects.toBeInstanceOf(ApiError)

    apiClient.defaults.adapter = async (config) => response(config, 200, ok({ ...emptyPage, items: [{}] }))
    await expect(api.conversations('jwt-token', {})).rejects.toBeInstanceOf(ApiError)
  })
})
