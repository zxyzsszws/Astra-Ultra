import type { AxiosRequestConfig } from 'axios'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { components } from './generated'

const { request } = vi.hoisted(() => ({ request: vi.fn() }))

vi.mock('./client', () => ({
  authHeaders: (token: string) => ({ Authorization: `Bearer ${token}` }),
  isRecord: (value: unknown): value is Record<string, unknown> =>
    typeof value === 'object' && value !== null && !Array.isArray(value),
  request,
}))

import {
  getModelConfig,
  isModelConfigTestResult,
  isModelConfigView,
  modelApi,
  testModelConfig,
  updateModelConfig,
} from './model'

type Schemas = components['schemas']

const config = {
  baseUrl: 'https://models.example.test/v1',
  model: 'unit-model',
  apiKeyMasked: 'sk-****unit',
  hasApiKey: true,
  temperature: 0.3,
  maxTokens: 2048,
  timeoutSeconds: 55,
  updatedAt: '2026-12-29T10:30:00+08:00',
  updatedByName: '测试管理员',
} satisfies Schemas['ModelConfigView']

const result = {
  success: true,
  message: '连接成功',
  latencyMs: 123,
} satisfies Schemas['ModelConfigTestResult']

describe('model REST API', () => {
  afterEach(() => request.mockReset())

  it('loads the redacted configuration with bearer authentication', async () => {
    let configRequest: AxiosRequestConfig | undefined
    request.mockImplementation(async (value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      configRequest = value
      expect(guard(config)).toBe(true)
      return config
    })

    await expect(getModelConfig('jwt-token')).resolves.toEqual(config)
    expect(configRequest).toMatchObject({
      method: 'GET',
      url: '/admin/model-config',
      headers: { Authorization: 'Bearer jwt-token' },
    })
  })

  it('omits an empty API key while preserving a newly supplied key', async () => {
    const requests: AxiosRequestConfig[] = []
    request.mockImplementation(async (value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      requests.push(value)
      expect(guard(config)).toBe(true)
      return config
    })

    await updateModelConfig('jwt-token', {
      baseUrl: config.baseUrl,
      model: config.model,
      apiKey: '',
      temperature: config.temperature,
      maxTokens: config.maxTokens,
      timeoutSeconds: config.timeoutSeconds,
    })
    await updateModelConfig('jwt-token', {
      baseUrl: config.baseUrl,
      model: config.model,
      apiKey: 'unit-key-only',
      temperature: config.temperature,
      maxTokens: config.maxTokens,
      timeoutSeconds: config.timeoutSeconds,
    })

    expect(requests[0].data).toEqual(
      {
        baseUrl: config.baseUrl,
        model: config.model,
        temperature: config.temperature,
        maxTokens: config.maxTokens,
        timeoutSeconds: config.timeoutSeconds,
      },
    )
    expect(requests[1].data).toEqual(
      {
        baseUrl: config.baseUrl,
        model: config.model,
        apiKey: 'unit-key-only',
        temperature: config.temperature,
        maxTokens: config.maxTokens,
        timeoutSeconds: config.timeoutSeconds,
      },
    )
  })

  it('sends only temporary test fields and no body for an empty request', async () => {
    const requests: AxiosRequestConfig[] = []
    request.mockImplementation(async (value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      requests.push(value)
      expect(guard(result)).toBe(true)
      return result
    })

    await testModelConfig('jwt-token')
    await testModelConfig('jwt-token', {
      baseUrl: config.baseUrl,
      model: config.model,
      apiKey: '',
      timeoutSeconds: 55,
    })

    expect(requests[0].data).toBeUndefined()
    expect(requests[1].data).toEqual({ baseUrl: config.baseUrl, model: config.model, timeoutSeconds: 55 })
  })

  it('rejects malformed payloads through runtime guards', () => {
    expect(isModelConfigView({ ...config, apiKeyMasked: 123 })).toBe(false)
    expect(isModelConfigView({ ...config, temperature: 2.1 })).toBe(false)
    expect(isModelConfigTestResult({ success: true, message: 'ok', latencyMs: -1 })).toBe(false)
    expect(modelApi).toEqual({ getModelConfig, updateModelConfig, testModelConfig })
  })
})
