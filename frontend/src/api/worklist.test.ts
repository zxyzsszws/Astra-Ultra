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

import { listWorkbenchEvents } from './worklist'

type Schemas = components['schemas']

const item = {
  itemType: 'event',
  itemId: 2,
  code: 'YS-1102',
  title: '三所高校晚高峰专线复测保障',
  pending: true,
  pendingTags: ['等我答', '我要做'],
  progressSummary: '两所高校已完成复测，剩余一所待今晚窗口复测。',
  nextStep: '今晚 22:00 窗口复测第三所高校',
  ownerName: '张涛',
  evidenceTime: '2026-12-26T14:20:00+08:00',
  related: true,
} satisfies Schemas['WorkbenchEventSummary']

const page = {
  counts: { mine: 2, other: 3, all: 5, pending: 2 },
  items: [item],
  page: 1,
  pageSize: 6,
  total: 5,
} satisfies Schemas['WorkbenchEventPage']

describe('workbench list REST API', () => {
  afterEach(() => request.mockReset())

  it('requests a filtered page with bearer auth and an abort signal', async () => {
    let config: AxiosRequestConfig | undefined
    const signal = new AbortController().signal
    request.mockImplementation(async (value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      config = value
      expect(guard(page)).toBe(true)
      return page
    })

    await expect(
      listWorkbenchEvents('jwt-token', { filter: 'mine', q: 'YS-1102', page: 1, pageSize: 6 }, signal),
    ).resolves.toEqual(page)

    expect(config).toMatchObject({
      method: 'GET',
      url: '/workbench/events',
      headers: { Authorization: 'Bearer jwt-token' },
      params: { filter: 'mine', q: 'YS-1102', page: 1, pageSize: 6 },
      signal,
    })
  })

  it('rejects a page with malformed counts or item fields', async () => {
    request.mockImplementation(async (_value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      expect(guard({ ...page, counts: { mine: -1, other: 0, all: 0, pending: 0 } })).toBe(false)
      expect(guard({ ...page, items: [{ ...item, itemType: 'unknown' }] })).toBe(false)
      throw new Error('invalid response')
    })

    await expect(listWorkbenchEvents('jwt-token')).rejects.toThrow('invalid response')
  })

  it('rejects malformed matched source IDs instead of exposing forged deep links', async () => {
    request.mockImplementation(async (_value: AxiosRequestConfig, guard: (data: unknown) => boolean) => {
      expect(guard({ ...page, items: [{ ...item, matchedQuestionIds: [0], matchedTaskIds: [1] }] })).toBe(false)
      expect(guard({ ...page, items: [{ ...item, matchedQuestionIds: [1.5] }] })).toBe(false)
      throw new Error('invalid response')
    })

    await expect(listWorkbenchEvents('jwt-token')).rejects.toThrow('invalid response')
  })
})
