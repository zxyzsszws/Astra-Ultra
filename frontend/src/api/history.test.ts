import { afterEach, describe, expect, it, vi } from 'vitest'
import type { AxiosRequestConfig } from 'axios'
import type { components } from './generated'

const { request } = vi.hoisted(() => ({ request: vi.fn() }))

vi.mock('./client', () => ({
  authHeaders: (token: string) => ({ Authorization: `Bearer ${token}` }),
  isRecord: (value: unknown): value is Record<string, unknown> =>
    typeof value === 'object' && value !== null && !Array.isArray(value),
  request,
}))

import { getMessageContext, listMessages } from './history'

type Schemas = components['schemas']

const message = {
  id: 803,
  code: 'MA000803',
  conversationId: 4,
  senderId: 8,
  senderName: '张涛',
  senderPosition: '运维人员',
  content: '已复测两所。',
  sentAt: '2026-11-03T11:19:00+08:00',
  replyTo: null,
  mentions: [],
} satisfies Schemas['Message']

const page = {
  items: [message],
  hasMore: true,
  nextBeforeId: 802,
  nextAfterId: null,
} satisfies Schemas['MessagePage']

const context = {
  conversation: {
    id: 4,
    code: 'C004',
    type: 'GROUP',
    name: '高校保障群',
    memberCount: 2,
    lastMessage: null,
    hasMention: false,
  },
  anchor: message,
  before: [],
  after: [],
} satisfies Schemas['MessageContext']

describe('message history API', () => {
  afterEach(() => request.mockReset())

  it('requests an initial message page with the bearer token and cursor query', async () => {
    let config: AxiosRequestConfig | undefined
    request.mockImplementation(async (value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      config = value
      expect(guard(page)).toBe(true)
      return page
    })

    await expect(listMessages('jwt-token', 4, { limit: 30 })).resolves.toEqual(page)
    expect(config).toMatchObject({
      method: 'GET',
      url: '/conversations/4/messages',
      headers: { Authorization: 'Bearer jwt-token' },
      params: { limit: 30 },
    })
  })

  it('passes an afterId query unchanged for incremental recovery', async () => {
    let config: AxiosRequestConfig | undefined
    request.mockImplementation(async (value: AxiosRequestConfig) => {
      config = value
      return page
    })

    await listMessages('jwt-token', 4, { afterId: 803, limit: 60 })
    expect(config?.params).toEqual({ afterId: 803, limit: 60 })
  })

  it('loads a visible message context for source-message定位', async () => {
    let config: AxiosRequestConfig | undefined
    request.mockImplementation(async (value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      config = value
      expect(guard(context)).toBe(true)
      return context
    })

    await expect(getMessageContext('jwt-token', 803, { before: 6, after: 6 })).resolves.toEqual(context)
    expect(config).toMatchObject({
      method: 'GET',
      url: '/messages/803',
      params: { before: 6, after: 6 },
    })
  })

  it('rejects malformed pages instead of exposing untyped data', async () => {
    request.mockImplementation(async (_value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      expect(guard({ items: [{ id: 1 }], hasMore: false })).toBe(false)
      throw new Error('invalid response')
    })

    await expect(listMessages('jwt-token', 4)).rejects.toThrow('invalid response')
  })

  it('rejects a page containing messages from another conversation', async () => {
    const foreignPage = {
      ...page,
      items: [{ ...message, conversationId: 99 }],
    }
    request.mockImplementation(async (_value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      expect(guard(foreignPage)).toBe(false)
      throw new Error('invalid conversation page')
    })

    await expect(listMessages('jwt-token', 4)).rejects.toThrow('invalid conversation page')
  })

  it('rejects a context whose anchor or surrounding rows cross conversation boundaries', async () => {
    const foreignContext = {
      ...context,
      conversation: { ...context.conversation, id: 99 },
      before: [{ ...message, conversationId: 99 }],
    }
    request.mockImplementation(async (_value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      expect(guard(foreignContext)).toBe(false)
      throw new Error('invalid message context')
    })

    await expect(getMessageContext('jwt-token', 803)).rejects.toThrow('invalid message context')
  })
})
