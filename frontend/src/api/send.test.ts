import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { AxiosRequestConfig } from 'axios'
import type { components } from './generated'

const { request, authHeaders } = vi.hoisted(() => ({
  request: vi.fn(),
  authHeaders: vi.fn((token: string) => ({ Authorization: `Bearer ${token}` })),
}))

vi.mock('./client', () => ({
  request,
  authHeaders,
  isRecord: (value: unknown): value is Record<string, unknown> =>
    typeof value === 'object' && value !== null && !Array.isArray(value),
}))

import { sendMessage } from './send'

type Message = components['schemas']['Message']

const message = {
  id: 803,
  code: 'MA000803',
  conversationId: 4,
  senderId: 8,
  senderName: '测试用户',
  senderPosition: '值班员',
  content: '收到',
  sentAt: '2026-12-28T12:00:00+08:00',
  replyTo: null,
  mentions: [],
} satisfies Message

const result = { message, deduplicated: false } satisfies components['schemas']['SendMessageResult']

beforeEach(() => {
  request.mockReset()
  authHeaders.mockClear()
  request.mockImplementation(async (_config: AxiosRequestConfig, guard: (value: unknown) => boolean) => {
    expect(guard(result)).toBe(true)
    return result
  })
})

describe('sendMessage', () => {
  it('posts the formal message payload with auth and an idempotency key', async () => {
    await expect(
      sendMessage('token-a', 4, { content: '收到', replyToMessageId: 801, mentionedUserIds: [9] }, 'idem-a'),
    ).resolves.toEqual(result)

    expect(authHeaders).toHaveBeenCalledWith('token-a')
    expect(request).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'POST',
        url: '/conversations/4/messages',
        data: { content: '收到', replyToMessageId: 801, mentionedUserIds: [9] },
        headers: {
          Authorization: 'Bearer token-a',
          'X-Idempotency-Key': 'idem-a',
        },
      }),
      expect.any(Function),
    )
  })

  it('creates a key when callers do not provide one', async () => {
    await sendMessage('token-a', 4, { content: '再次发送' })

    const config = request.mock.calls[0][0] as AxiosRequestConfig
    const key = (config.headers as Record<string, string>)['X-Idempotency-Key']
    expect(key).toMatch(/^astra-message-/)
    const guard = request.mock.calls[0][1] as (value: unknown) => boolean
    expect(guard({ ...result, message: { ...message, conversationId: 9 } })).toBe(false)
  })
})
