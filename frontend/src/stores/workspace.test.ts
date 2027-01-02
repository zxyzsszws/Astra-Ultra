// @vitest-environment jsdom
import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useWorkspace } from './workspace'
import { beginSession, endSession, readState, writeState, dropPrefix, storageRisk } from './sessionState'

beforeEach(() => {
  sessionStorage.clear()
  setActivePinia(createPinia())
  beginSession(8, 'OPS', true)
})
it('keeps a single permanent chat and reuses objects even at the limit', () => {
  const ws = useWorkspace()
  ws.restore('OPS')
  expect(ws.close('messages')).toBe(false)
  for (let id = 1; id <= 9; id++) expect(ws.visit('/work/event/' + id)).toBe(true)
  expect(ws.visit('/directory')).toBe(false)
  expect(ws.visit('/work/event/2?questions=2,7')).toBe(true)
  expect(ws.tabs).toHaveLength(10)
  expect(ws.active).toBe('event:2')
  expect(ws.close('event:2')).toBe(true)
  expect(ws.visit('/work/question/2')).toBe(true)
})
it('recovers only known routes, query state and user input, never business labels or unknown URL data', () => {
  const ws = useWorkspace()
  ws.restore('OPS')
  ws.visit('/new')
  ws.visit('/new')
  expect(ws.tabs).toHaveLength(2)
  ws.visit('/work/event/7?questions=4&content=private')
  ws.setTitle('event:7', 'private title')
  ws.resize(47)
  ws.save()
  expect(JSON.stringify(sessionStorage)).not.toContain('private')
  setActivePinia(createPinia())
  const restored = useWorkspace()
  restored.restore('OPS')
  expect(restored.ratio).toBe(47)
  expect(restored.tabs.find(t => t.key === 'event:7')?.path).toBe('/work/event/7?questions=4')
  expect(restored.visit('/admin/users')).toBe(false)
  expect(restored.visit('/review')).toBe(false)
})
it('preserves per-target drafts and clears old scopes on role, login and logout', () => {
  writeState('event:1:reply', 'first')
  writeState('event:11:reply', 'second')
  dropPrefix('event:1:')
  expect(readState('event:11:reply', '')).toBe('second')
  beginSession(8, 'OPS')
  expect(readState('event:11:reply', '')).toBe('second')
  beginSession(8, 'ADMIN')
  expect(readState('event:11:reply', '')).toBe('')
  beginSession(8, 'OPS')
  expect(readState('event:11:reply', '')).toBe('')
  writeState('chat:2', 'private text')
  beginSession(9, 'FRONTLINE')
  expect(JSON.stringify(sessionStorage)).not.toContain('private text')
  endSession()
  writeState('late', 'response')
  expect(readState('late', null)).toBeNull()
})
it('uses a memory fallback if a browser refuses storage', () => {
  const fail = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('quota') })
  try {
    writeState('chat:2','offline')
    expect(readState('chat:2','')).toBe('offline')
    expect(storageRisk.value).toBe(true)
  } finally { fail.mockRestore() }
})
