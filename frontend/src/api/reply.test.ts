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

import { replyInWorkbench } from './reply'

type Schemas = components['schemas']

const message = {
  id: 804,
  code: 'MA000804',
  conversationId: 4,
  senderId: 8,
  senderName: '测试用户',
  senderPosition: '值班员',
  content: '今晚可以复测。',
  sentAt: '2026-12-28T12:01:00+08:00',
  replyTo: null,
  mentions: [],
} satisfies Schemas['Message']

const result = {
  message,
  deduplicated: false,
  question: { id: 20, code: 'Q-101', title: '剩余高校复测进度', status: 'REPLIED', eventId: 2 },
} satisfies Schemas['WorkbenchReplyResult']

beforeEach(() => {
  request.mockReset()
  authHeaders.mockClear()
  request.mockImplementation(async (_config: AxiosRequestConfig, guard: (value: unknown) => boolean) => {
    expect(guard(result)).toBe(true)
    return result
  })
})

describe('replyInWorkbench', () => {
  it('posts the formal workbench reply payload with auth and the supplied idempotency key', async () => {
    const payload = {
      targetConversationId: 4,
      questionId: 20,
      content: '今晚可以复测。',
      citedMessageIds: [803],
    } satisfies Schemas['WorkbenchReplyRequest']

    await expect(replyInWorkbench('token-a', payload, 'reply-key-a')).resolves.toEqual(result)

    expect(authHeaders).toHaveBeenCalledWith('token-a')
    expect(request).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'POST',
        url: '/workbench/replies',
        data: payload,
        headers: {
          Authorization: 'Bearer token-a',
          'X-Idempotency-Key': 'reply-key-a',
        },
      }),
      expect.any(Function),
    )
  })

  it('creates a key when callers omit one and rejects malformed results through the guard', async () => {
    await replyInWorkbench('token-a', { targetConversationId: 4, questionId: 20, content: '再次发送' })

    const config = request.mock.calls[0][0] as AxiosRequestConfig
    expect((config.headers as Record<string, string>)['X-Idempotency-Key']).toMatch(/^astra-workbench-reply-/)

    const guard = request.mock.calls[0][1] as (value: unknown) => boolean
    expect(guard({ ...result, message: { ...message, conversationId: 9 } })).toBe(false)
    expect(guard({ ...result, question: { ...result.question, id: 19 } })).toBe(false)
    expect(guard({ ...result, message: { ...message, id: '804' } })).toBe(false)
    expect(guard({ ...result, question: { ...result.question, status: 'UNKNOWN' } })).toBe(false)
  })
})
