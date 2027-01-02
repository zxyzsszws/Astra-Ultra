import { defineStore } from 'pinia'
import { ref } from 'vue'
import { readState, writeState } from './sessionState'

export const defaultRatio = 598 / 1440 * 100
export const tabLimit = 10
export const pages = [
  { key: 'work', title: '工作台', icon: 'work', hint: '查看与我相关的事件、问题和任务' },
  { key: 'messages', title: '消息', icon: 'messages', hint: '查看群聊与单聊' },
  { key: 'directory', title: '通讯录', icon: 'directory', hint: '查找同事，进入单聊' },
  { key: 'review', title: '工作回顾', icon: 'review', hint: '规划中' },
  { key: 'dashboard', title: '数据看板', icon: 'dashboard', hint: '规划中' },
] as const
type Tab = { key: string; path: string; title: string }
type Saved = { paths: string[]; ratio: number; collapsed: boolean; mobileAgent: boolean }
const managerOnly = ['review', 'dashboard']
const chat = (): Tab => ({ key: 'messages', path: '/messages', title: '消息' })

export function tabFor(path: string): Tab | undefined {
  const base = path.split(/[?#]/)[0]
  if (base === '/new') return { key: 'new', title: '新标签页', path }
  const page = pages.find(p => '/' + p.key === base)
  if (page) return { key: page.key, title: page.title, path }
  const match = /^\/work\/(event|question)\/(\d+)$/.exec(base)
  if (match && Number.isSafeInteger(+match[2]) && +match[2] > 0) {
    return { key: match[1] + ':' + Number(match[2]), path,
      title: (match[1] === 'event' ? '事件 ' : '问题 ') + Number(match[2]) }
  }
}

// Only persist navigation fields. In particular a title or a copied source URL
// with arbitrary parameters must never become persisted business content.
function safePath(path: string, nested = false) {
  const url = new URL(path, 'https://workspace.invalid')
  const result = new URLSearchParams()
  for (const [key, value] of url.searchParams) {
    if (/^(cid|mid|page|issue|task|messageId|questionId|taskId|questions|tasks|selected|dept|departmentId)$/.test(key)
      && /^\d+(,\d+)*$/.test(value)) result.set(key, value)
    if (['filter', 'quick', 'quickFilter', 'tab', 'type', 'scope'].includes(key)
      && /^[a-zA-Z_-]{1,40}$/.test(value)) result.set(key, value)
    if (key === 'q') result.set(key, value.slice(0, 100))
    if (key === 'from' && !nested && tabFor(value)) result.set(key, safePath(value, true))
  }
  const query = result.toString().replace(/%2C/g, ',')
  return url.pathname + (query ? '?' + query : '')
}

export const useWorkspace = defineStore('workspace', () => {
  const tabs = ref<Tab[]>([chat()])
  const active = ref('messages')
  const ratio = ref(defaultRatio)
  const collapsed = ref(false)
  const mobileAgent = ref(false)
  const notice = ref('')
  const role = ref('')
  const ready = ref(false)
  function permitted(tab: Tab) {
    return role.value !== 'ADMIN' && (role.value === 'MANAGER' || !managerOnly.includes(tab.key))
  }
  function save() {
    if (ready.value) writeState('workspace', {
      paths: tabs.value.map(t => safePath(t.path)), ratio: ratio.value,
      collapsed: collapsed.value, mobileAgent: mobileAgent.value,
    })
  }
  function resize(value: number) {
    ratio.value = Number.isFinite(value) ? Math.min(56, Math.max(32, value)) : defaultRatio
    save()
  }
  function restore(currentRole: string) {
    ready.value = false
    role.value = currentRole
    tabs.value = [chat()]
    active.value = 'messages'
    notice.value = ''
    const snap = readState<Partial<Saved>>('workspace', {})
    resize(typeof snap?.ratio === 'number' ? snap.ratio : defaultRatio)
    collapsed.value = snap?.collapsed === true
    mobileAgent.value = snap?.mobileAgent === true
    if (Array.isArray(snap?.paths)) for (const raw of snap.paths.slice(0, tabLimit)) {
      if (typeof raw !== 'string' || !tabFor(raw)) continue
      const tab = tabFor(safePath(raw))
      if (!tab || !permitted(tab)) continue
      if (tab.key === 'messages') tabs.value[0] = tab
      else if (!tabs.value.some(t => t.key === tab.key) && tabs.value.length < tabLimit) tabs.value.push(tab)
    }
    ready.value = true
  }
  function visit(path: string, reveal = true) {
    const next = tabFor(path)
    if (!next || !permitted(next)) return false
    const current = tabs.value.find(t => t.key === next.key)
    if (current) current.path = path
    else if (active.value === 'new' && tabs.value.some(t => t.key === 'new')) {
      tabs.value.splice(tabs.value.findIndex(t => t.key === 'new'), 1, next)
    } else if (tabs.value.length < tabLimit) tabs.value.push(next)
    else {
      notice.value = '已打开 10 个页面，请先关闭一个标签'
      return false
    }
    if (reveal && active.value !== next.key) {
      collapsed.value = false
      mobileAgent.value = false
    }
    active.value = next.key
    notice.value = ''
    save()
    return true
  }
  function close(key: string) {
    const index = tabs.value.findIndex(t => t.key === key)
    if (index <= 0) return false
    tabs.value.splice(index, 1)
    if (key === active.value) active.value = tabs.value[Math.max(index - 1, 0)].key
    notice.value = ''
    save()
    return true
  }
  function setTitle(key: string, title: string) {
    const tab = tabs.value.find(t => t.key === key)
    if (tab && key.includes(':')) tab.title = title || tabFor(tab.path)!.title
  }
  return { tabs, active, ratio, collapsed, mobileAgent, ready, role, notice, restore, visit, close, save, resize, setTitle }
})
