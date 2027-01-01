import { afterEach, expect, it } from 'vitest'
import { apiClient } from './client'
import { getWorkbenchItem } from './workbench'
import type { components } from './generated'
const adapter = apiClient.defaults.adapter
afterEach(() => {
  apiClient.defaults.adapter = adapter
})
const item = {
  itemType: 'event',
  itemId: 11,
  eventId: 11,
  code: 'E11',
  title: '机房改造',
  pendingTags: ['我要做'],
  sources: [{ id: 8, code: 'M8', conversationId: 2 }],
  progress: { summary: '勘察完成', evidenceTime: null, messageIds: [8] },
  nextStep: '安排施工',
  ownerName: '李维',
  related: true,
  questions: [],
  tasks: [],
  evidence: [],
} satisfies components['schemas']['WorkbenchDetail']
function respond(data: unknown) {
  apiClient.defaults.adapter = async (config) => {
    expect(config.url).toBe('/workbench/items/event/11')
    expect(config.headers.Authorization).toBe('Bearer test')
    return {
      config,
      headers: {},
      status: 200,
      statusText: 'OK',
      data: { code: 'OK', requestId: 'test', message: '', data },
    }
  }
}
it('fetches a visible event using its typed path and numeric ID', async () => {
  respond(item)
  await expect(
    getWorkbenchItem('test', { itemType: 'event', itemId: 11 }, new AbortController().signal),
  ).resolves.toEqual(item)
})
it.each([
  { ...item, itemId: 12 },
  { ...item, progress: null },
  { ...item, questions: [{ id: 1 }] },
  { ...item, sources: [{ id: '8' }] },
])('rejects a mismatched or malformed detail', async (data) => {
  respond(data)
  await expect(
    getWorkbenchItem('test', { itemType: 'event', itemId: 11 }, new AbortController().signal),
  ).rejects.toMatchObject({ status: 500 })
})
