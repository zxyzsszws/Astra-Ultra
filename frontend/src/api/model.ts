import type { AxiosRequestConfig } from 'axios'
import type { components } from './generated'
import { authHeaders, isRecord, request } from './client'

type Schemas = components['schemas']

export type ModelConfigView = Schemas['ModelConfigView']
export type ModelConfigUpdateRequest = Schemas['ModelConfigUpdateRequest']
export type ModelConfigTestRequest = Schemas['ModelConfigTestRequest']
export type ModelConfigTestResult = Schemas['ModelConfigTestResult']

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isFiniteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value)
}

/** Runtime guard for the redacted model configuration returned by the server. */
export function isModelConfigView(value: unknown): value is ModelConfigView {
  return (
    isRecord(value) &&
    isString(value.baseUrl) &&
    isString(value.model) &&
    isString(value.apiKeyMasked) &&
    typeof value.hasApiKey === 'boolean' &&
    isFiniteNumber(value.temperature) &&
    value.temperature >= 0 &&
    value.temperature <= 2 &&
    isInteger(value.maxTokens) &&
    value.maxTokens >= 1 &&
    value.maxTokens <= 32768 &&
    isInteger(value.timeoutSeconds) &&
    value.timeoutSeconds >= 1 &&
    value.timeoutSeconds <= 600 &&
    isString(value.updatedAt) &&
    (value.updatedByName === undefined || value.updatedByName === null || isString(value.updatedByName))
  )
}

export function isModelConfigTestResult(value: unknown): value is ModelConfigTestResult {
  return (
    isRecord(value) &&
    typeof value.success === 'boolean' &&
    isString(value.message) &&
    (value.latencyMs === undefined || value.latencyMs === null || (isInteger(value.latencyMs) && value.latencyMs >= 0))
  )
}

function config(token: string, signal?: AbortSignal): AxiosRequestConfig {
  return { headers: authHeaders(token), signal }
}

export function getModelConfig(token: string, signal?: AbortSignal): Promise<ModelConfigView> {
  return request<ModelConfigView>(
    { ...config(token, signal), method: 'GET', url: '/admin/model-config' },
    isModelConfigView,
  )
}

/**
 * Builds an update body without ever sending an empty API key. A missing key is
 * the contract's explicit "keep the currently stored key" signal.
 */
function updateBody(payload: ModelConfigUpdateRequest): ModelConfigUpdateRequest {
  const body: ModelConfigUpdateRequest = {
    baseUrl: payload.baseUrl,
    model: payload.model,
    temperature: payload.temperature,
    maxTokens: payload.maxTokens,
    timeoutSeconds: payload.timeoutSeconds,
  }

  if (typeof payload.apiKey === 'string' && payload.apiKey.trim()) body.apiKey = payload.apiKey
  return body
}

export function updateModelConfig(
  token: string,
  payload: ModelConfigUpdateRequest,
  signal?: AbortSignal,
): Promise<ModelConfigView> {
  return request<ModelConfigView>(
    { ...config(token, signal), method: 'PUT', url: '/admin/model-config', data: updateBody(payload) },
    isModelConfigView,
  )
}

function testBody(payload?: ModelConfigTestRequest): ModelConfigTestRequest | undefined {
  if (!payload) return undefined

  const body: ModelConfigTestRequest = {}
  if (payload.baseUrl !== undefined && payload.baseUrl !== '') body.baseUrl = payload.baseUrl
  if (payload.model !== undefined && payload.model !== '') body.model = payload.model
  if (typeof payload.timeoutSeconds === 'number') body.timeoutSeconds = payload.timeoutSeconds
  if (typeof payload.apiKey === 'string' && payload.apiKey.trim()) body.apiKey = payload.apiKey
  return Object.keys(body).length ? body : undefined
}

export function testModelConfig(
  token: string,
  payload?: ModelConfigTestRequest,
  signal?: AbortSignal,
): Promise<ModelConfigTestResult> {
  return request<ModelConfigTestResult>(
    { ...config(token, signal), method: 'POST', url: '/admin/model-config/test', data: testBody(payload) },
    isModelConfigTestResult,
  )
}

export const modelApi = {
  getModelConfig,
  updateModelConfig,
  testModelConfig,
}
