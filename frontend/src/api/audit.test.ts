import { afterEach, expect, it } from 'vitest'
import { apiClient } from './client'
import { listAuditLogs, auditActionGroups, auditActionLabels } from './audit'
import type { components } from './generated'

const original = apiClient.defaults.adapter
afterEach(() => {
  apiClient.defaults.adapter = original
})
const entry = {
  id: 8,
  occurredAt: '2026-12-28T10:00:00+08:00',
  actionType: 'ACCOUNT_ROLE_CHANGED',
  summary: '账号角色变更',
  result: 'SUCCESS',
} satisfies components['schemas']['AuditLogItem']
function respond(row: unknown) {
  apiClient.defaults.adapter = async (config) => {
    expect(config.url).toBe('/admin/audit-logs')
    expect(config.method).toBe('get')
    expect(config.headers.Authorization).toBe('Bearer mock')
    return {
      config,
      status: 200,
      statusText: 'OK',
      headers: {},
      data: {
        code: 'OK',
        message: '',
        requestId: 'mock',
        data: { items: [row], page: 1, pageSize: 20, total: 1 },
      },
    }
  }
}
it('keeps only safe structured values and drops unrecognized top-level and nested fields', async () => {
  respond({
    ...entry,
    internal: 'private',
    detail: {
      changedFields: ['role', 'private text', 'apiKey'],
      toolName: 'restricted content',
      status: 'private text',
      reasonCode: 'private text',
      latencyMs: 56,
      affectedCount: 1,
      raw: { message: 'private' },
    },
  })
  const data = await listAuditLogs('mock', {})
  expect(data.items).toEqual([
    { ...entry, detail: { changedFields: ['role'], latencyMs: 56, affectedCount: 1 } },
  ])
})
it('keeps known tool names and status codes without retaining the full detail', async () => {
  respond({
    ...entry,
    detail: { status: 'DENIED', reasonCode: 'FORBIDDEN', toolName: 'create_question', trace: 'private' },
  })
  expect((await listAuditLogs('mock', {})).items[0].detail).toEqual({
    status: 'DENIED',
    reasonCode: 'FORBIDDEN',
    toolName: 'create_question',
  })
})
it.each([
  { result: 'PENDING' },
  { actionType: 'UNKNOWN' },
  { occurredAt: 'invalid' },
  { actorId: -5 },
  { detail: [] },
  { targetType: 'SECRET' },
])('rejects malformed or non-contract audit data', async (diff) => {
  respond({ ...entry, ...diff })
  await expect(listAuditLogs('mock', {})).rejects.toMatchObject({ status: 500 })
})
it('includes each action exactly once in the filter groups', () => {
  expect(auditActionGroups.flatMap((g) => g.actions).sort()).toEqual(Object.keys(auditActionLabels).sort())
})
