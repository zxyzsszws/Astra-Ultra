import { ref } from 'vue'

// A browser page owns a single authenticated scope. Do not cache API responses here.
const namespace = 'astra.ui.v3:'
let scope = ''
const memory = new Map<string, string>()
const removals = new Set<(prefix: string) => void>()
export function onScopeRemoved(listener: (prefix: string) => void) {
  removals.add(listener)
  return () => removals.delete(listener)
}
export const storageRisk = ref(false)

function storage<T>(fn: (store: Storage) => T, fallback: T): T {
  try { return fn(window.sessionStorage) } catch {
    storageRisk.value = true
    return fallback
  }
}
export function readToken(key: string) {
  return storage(s => s.getItem(key) ?? '', '')
}
export function saveToken(key: string, token: string) {
  storage(s => token ? s.setItem(key, token) : s.removeItem(key), undefined)
}
function keys() {
  return new Set([...memory.keys(), ...storage(s => Object.keys(s), [] as string[])])
}
function remove(key: string) {
  memory.delete(key)
  storage(s => s.removeItem(key), undefined)
}
export function endSession() {
  scope = ''
  for (const key of keys()) if (key.startsWith(namespace)) remove(key)
  memory.clear()
}
export function beginSession(id: number, role: string, fresh = false) {
  const next = namespace + id + ':' + role + ':'
  if (fresh) endSession()
  for (const key of keys()) if (key.startsWith(namespace) && !key.startsWith(next)) remove(key)
  scope = next
}
export function readState<T>(key: string, fallback: T): T {
  if (!scope) return fallback
  const raw = memory.get(scope + key) ?? storage(s => s.getItem(scope + key), null)
  if (raw == null) return fallback
  try { return JSON.parse(raw) as T } catch { return fallback }
}
export function writeState(key: string, value: unknown) {
  if (!scope) return
  if (value === undefined) return dropState(key)
  const raw = JSON.stringify(value)
  memory.set(scope + key, raw)
  storage(s => s.setItem(scope + key, raw), undefined)
}
export function dropState(key: string) {
  if (scope) remove(scope + key)
}
export function dropPrefix(prefix: string) {
  if (!scope) return
  for (const key of keys()) if (key.startsWith(scope + prefix)) remove(key)
  for (const listener of removals) listener(prefix)
}
export function hasPrefix(prefix: string) {
  return !!scope && [...keys()].some(key => key.startsWith(scope + prefix))
}
