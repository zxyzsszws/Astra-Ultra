import type { AxiosRequestConfig } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'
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

import { approvalApi, isPendingApproval } from './approval'

type S = components['schemas']

const pending = {
  approvalId: 81,
  toolCallId: 31,
  toolName: 'create_task',
  expiresAt: '2027-01-01T10:10:00+08:00',
  missingFields: [],
  proposed: {
    eventId: 11,
    text: '核对复测结果',
    ownerId: 9,
    dueText: '2027-01-02',
    sourceMessageIds: [803, 814],
  },
} satisfies S['PendingApproval']

const result = {
  approvalId: 81,
  toolCallId: 31,
  decision: 'APPROVED',
  toolStatus: 'APPROVED',
  decidedAt: '2027-01-01T10:05:00+08:00',
  expiresAt: pending.expiresAt,
  changedFields: ['text', 'ownerId'],
} satisfies S['ApprovalResult']

function resolveWith<T>(value: T) {
  request.mockImplementationOnce(
    async (_config: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      expect(guard(value)).toBe(true)
      return value
    },
  )
}

beforeEach(() => {
  request.mockReset()
  authHeaders.mockClear()
})

describe('approval REST client', () => {
  it('loads a pending approval with the owner token and signal', async () => {
    const signal = new AbortController().signal
    resolveWith(pending)

    await expect(approvalApi.pending('jwt-token', 81, signal)).resolves.toEqual(pending)
    expect(authHeaders).toHaveBeenCalledWith('jwt-token')
    expect(request).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'GET',
        url: '/agent/approvals/81',
        signal,
      }),
      expect.any(Function),
    )
  })

  it('posts only final tool arguments for confirmation', async () => {
    const signal = new AbortController().signal
    const args = {
      eventId: 11,
      text: '核对复测结果（修订）',
      ownerId: null,
      dueText: null,
      sourceMessageIds: [803],
    } satisfies S['ApprovedTask']
    resolveWith(result)

    await expect(approvalApi.confirm('jwt-token', 81, args, signal)).resolves.toEqual(result)
    expect(request).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'POST',
        url: '/agent/approvals/81/confirm',
        data: { arguments: args },
        signal,
      }),
      expect.any(Function),
    )
  })

  it('keeps the body optional for legacy complete proposals and sends a rejection note when present', async () => {
    resolveWith(result)
    await expect(approvalApi.confirm('jwt-token', 81)).resolves.toEqual(result)
    expect((request.mock.calls[0][0] as AxiosRequestConfig).data).toBeUndefined()

    const rejected = { ...result, decision: 'REJECTED' as const, toolStatus: 'REJECTED' as const }
    resolveWith(rejected)
    await expect(approvalApi.reject('jwt-token', 81, '不再需要', new AbortController().signal)).resolves.toEqual(
      rejected,
    )
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({
        method: 'POST',
        url: '/agent/approvals/81/reject',
        data: { note: '不再需要' },
      }),
      expect.any(Function),
    )
  })

  it('rejects malformed pending forms instead of exposing untyped data', () => {
    expect(isPendingApproval({ ...pending, approvalId: '81' })).toBe(false)
    expect(isPendingApproval({ ...pending, proposed: { ...pending.proposed, sourceMessageIds: [803, 803] } })).toBe(
      false,
    )
    expect(isPendingApproval({ ...pending, missingFields: ['ownerId'] })).toBe(false)
  })
})
