import axios, { isAxiosError, type AxiosRequestConfig, type AxiosResponse } from 'axios'
import type { components, operations } from './generated'

type Schemas = components['schemas']

export type ErrorCode = Schemas['ErrorCode']
export type LoginRequest = Schemas['LoginRequest']
export type LoginResult = Schemas['LoginResult']
export type UserProfile = Schemas['UserProfile']
export type ConversationPage = Schemas['ConversationPage']
export type ListConversationsQuery = NonNullable<operations['listConversations']['parameters']['query']>

type ValueGuard<T> = (value: unknown) => value is T

const errorCodes: ReadonlySet<string> = new Set([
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
] satisfies ErrorCode[])

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code?: ErrorCode,
  ) {
    super('API request failed')
    this.name = 'ApiError'
  }
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isNonEmptyString(value: unknown): value is string {
  return isString(value) && value.length > 0
}

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isInteger(value)
}

function isErrorCode(value: unknown): value is ErrorCode {
  return isString(value) && errorCodes.has(value)
}

function isRole(value: unknown): value is Schemas['Role'] {
  return value === 'FRONTLINE' || value === 'OPS' || value === 'MANAGER' || value === 'ADMIN'
}

function isAccountStatus(value: unknown): value is Schemas['AccountStatus'] {
  return value === 'ACTIVE' || value === 'DISABLED'
}

function isGroupRef(value: unknown): value is Schemas['GroupRef'] {
  if (!isRecord(value) || !isInteger(value.id) || !isString(value.code) || !isString(value.name)) {
    return false
  }

  return value.memberCount === undefined || isInteger(value.memberCount)
}

export function isUserSummary(value: unknown): value is Schemas['UserSummary'] {
  if (
    !isRecord(value) ||
    !isInteger(value.id) ||
    !isString(value.account) ||
    !isString(value.name) ||
    !isInteger(value.departmentId) ||
    !isString(value.departmentName) ||
    !isString(value.position) ||
    !isRole(value.role) ||
    !isAccountStatus(value.status)
  ) {
    return false
  }

  const validLeaderId = value.leaderId === undefined || value.leaderId === null || isInteger(value.leaderId)
  const validLeaderName =
    value.leaderName === undefined || value.leaderName === null || isString(value.leaderName)
  return validLeaderId && validLeaderName
}

export function isUserProfile(value: unknown): value is UserProfile {
  if (!isUserSummary(value) || !('sharedGroups' in value)) {
    return false
  }

  const sharedGroups = value.sharedGroups
  return Array.isArray(sharedGroups) && sharedGroups.every(isGroupRef)
}

function isLoginResult(value: unknown): value is LoginResult {
  return (
    isRecord(value) &&
    isNonEmptyString(value.token) &&
    isNonEmptyString(value.expiresAt) &&
    isUserProfile(value.user)
  )
}

function isMessageBrief(value: unknown): value is Schemas['MessageBrief'] {
  return (
    isRecord(value) &&
    isInteger(value.id) &&
    isString(value.code) &&
    isInteger(value.senderId) &&
    isString(value.senderName) &&
    isString(value.contentPreview) &&
    isString(value.sentAt)
  )
}

export function isConversationSummary(value: unknown): value is Schemas['ConversationSummary'] {
  return (
    isRecord(value) &&
    isInteger(value.id) &&
    isString(value.code) &&
    (value.type === 'DIRECT' || value.type === 'GROUP') &&
    isString(value.name) &&
    isInteger(value.memberCount) &&
    (value.lastMessage === null || isMessageBrief(value.lastMessage)) &&
    typeof value.hasMention === 'boolean'
  )
}

export function isConversationPage(value: unknown): value is ConversationPage {
  return (
    isRecord(value) &&
    Array.isArray(value.items) &&
    value.items.every(isConversationSummary) &&
    isInteger(value.page) &&
    value.page >= 1 &&
    isInteger(value.pageSize) &&
    value.pageSize > 0 &&
    isInteger(value.total) &&
    value.total >= 0
  )
}

function isNull(value: unknown): value is null {
  return value === null
}

export function errorCodeFrom(value: unknown): ErrorCode | undefined {
  if (
    !isRecord(value) ||
    !isErrorCode(value.code) ||
    !isString(value.message) ||
    !isString(value.requestId)
  ) {
    return undefined
  }

  return value.code
}

function statusForUnexpectedResponse(status: unknown): number {
  if (status === 401 || status === 403) {
    return status
  }

  return typeof status === 'number' && status >= 500 && status <= 599 ? status : 500
}

function normalizeResponseError(response: { status: unknown; data: unknown }): ApiError {
  const status = typeof response.status === 'number' ? response.status : 0
  const code = status < 200 || status >= 300 ? errorCodeFrom(response.data) : undefined
  return code ? new ApiError(status, code) : new ApiError(statusForUnexpectedResponse(status))
}

function normalizeError(error: unknown): ApiError {
  if (error instanceof ApiError) {
    return error
  }

  const response = isAxiosError(error) ? error.response : undefined

  if (!response) {
    return new ApiError(0)
  }

  return normalizeResponseError({ status: response.status, data: response.data })
}

function hasHtmlContentType(response: AxiosResponse<unknown>): boolean {
  const contentType = response.headers?.['content-type']
  return isString(contentType) && contentType.toLowerCase().includes('text/html')
}

function readSuccessData<T>(response: AxiosResponse<unknown>, guard: ValueGuard<T>): T {
  if (response.status < 200 || response.status >= 300) {
    throw normalizeResponseError(response)
  }

  if (hasHtmlContentType(response)) {
    throw new ApiError(500)
  }

  const value = response.data
  if (
    !isRecord(value) ||
    value.code !== 'OK' ||
    !isString(value.message) ||
    !isString(value.requestId) ||
    !Object.prototype.hasOwnProperty.call(value, 'data') ||
    !guard(value.data)
  ) {
    throw new ApiError(500)
  }

  return value.data
}

type SessionFailure = (token: string, reason: 'expired' | 'disabled') => void
const expiryHandlers = new Set<SessionFailure>()
export function onUnauthorized(handle: SessionFailure) {
  expiryHandlers.add(handle)
  return () => expiryHandlers.delete(handle)
}

export function notifyUnauthorized(token: string, code?: ErrorCode) {
  for (const handle of expiryHandlers)
    handle(token, code === 'AUTH_ACCOUNT_DISABLED' ? 'disabled' : 'expired')
}

export async function request<T>(config: AxiosRequestConfig, guard: ValueGuard<T>): Promise<T> {
  try {
    const response = await apiClient.request<unknown>(config)
    return readSuccessData(response, guard)
  } catch (error) {
    const header = config.headers?.Authorization
    if (
      error instanceof ApiError &&
      error.status === 401 &&
      typeof header === 'string' &&
      header.startsWith('Bearer ')
    ) {
      notifyUnauthorized(header.slice(7), error.code)
    }
    throw error
  }
}

export function authHeaders(token: string): AxiosRequestConfig['headers'] {
  return { Authorization: `Bearer ${token}` }
}

export const apiClient = axios.create({
  baseURL: '/api',
  timeout: 10_000,
  headers: { Accept: 'application/json' },
})

apiClient.interceptors.response.use(
  (response) => response,
  (error) => Promise.reject(normalizeError(error)),
)

export const api = {
  login(credentials: LoginRequest): Promise<LoginResult> {
    return request<LoginResult>({ method: 'POST', url: '/auth/login', data: credentials }, isLoginResult)
  },

  me(token: string): Promise<UserProfile> {
    return request<UserProfile>(
      { method: 'GET', url: '/auth/me', headers: authHeaders(token) },
      isUserProfile,
    )
  },

  async logout(token: string): Promise<void> {
    await request<null>({ method: 'POST', url: '/auth/logout', headers: authHeaders(token) }, isNull)
  },

  conversations(
    token: string,
    query: ListConversationsQuery,
    signal?: AbortSignal,
  ): Promise<ConversationPage> {
    return request<ConversationPage>(
      { method: 'GET', url: '/conversations', headers: authHeaders(token), params: query, signal },
      isConversationPage,
    )
  },
}
