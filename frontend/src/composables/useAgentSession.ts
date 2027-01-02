import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import { agentApi } from '../api/agent'
import { ApiError, isRecord } from '../api/client'
import { streamAgent } from '../sse/agent'
import { useAuth } from '../stores/auth'
import { dropPrefix, dropState, readState, writeState } from '../stores/sessionState'
import type { components } from '../api/generated'
import { describeRef, type AgentEntry, type ContextChip } from './agentEntry'

type S = components['schemas']
type Run = S['AgentRunDetail']
type Message = S['AgentMessage']
type Session = S['AgentSession']
const live = (run: S['AgentRunSummary']) => run.status === 'RUNNING' || run.status === 'WAITING_APPROVAL'
const empty = (): AgentEntry => ({ content: '', chips: [] })
const isContextType = (value: unknown): value is S['AgentContextRefType'] =>
  value === 'EVENT' || value === 'QUESTION' || value === 'CONVERSATION' || value === 'MESSAGE'
function restoreDraft(value: unknown): AgentEntry {
  if (!isRecord(value)) return empty()
  const content = typeof value.content === 'string' ? value.content.slice(0, 500) : ''
  const chips: ContextChip[] = []
  if (Array.isArray(value.chips)) {
    const seen = new Set<string>()
    for (const candidate of value.chips) {
      if (!isRecord(candidate) || !isContextType(candidate.type) || typeof candidate.id !== 'number' || !Number.isSafeInteger(candidate.id) || candidate.id <= 0) continue
      const key = `${candidate.type}:${candidate.id}`
      if (seen.has(key)) continue
      seen.add(key)
      chips.push(describeRef({ type: candidate.type, id: candidate.id }))
      if (chips.length === 20) break
    }
  }
  return { content, chips }
}
function explain(error: unknown) {
  if (error instanceof ApiError) {
    if ([403, 404].includes(error.status)) return '无权访问该对象，或内容已不存在。'
    if (error.code === 'AGENT_RUN_ACTIVE') return '上一条回答仍在进行中，请重新加载会话。'
    if (error.code === 'APPROVAL_ALREADY_DECIDED') return '该请求已经处理，请查看最新状态。'
    if (error.status === 429 || error.code === 'AGENT_BUSY') return 'AI 助手正忙，请稍后重试。'
  }
  return '请求未完成，请稍后重试。'
}

export function useAgentSession(entry?: AgentEntry, resumeId?: number) {
  const auth = useAuth()
  const token = auth.token
  const staleAuth = () => auth.token !== token
  const lifetime = new AbortController()
  const { signal } = lifetime
  const drafts = new Map<number, AgentEntry>()
  const persistedSessionId = readState<number>('agent:session', 0)
  const draftKey = (id = 0) => 'agent:draft:' + id
  const draft = ref(entry ?? (persistedSessionId ? empty() : restoreDraft(readState<unknown>(draftKey(), null))))
  const current = shallowRef<Session>()
  const sessions = shallowRef<Session[]>([])
  const messages = shallowRef<Message[]>([])
  const runs = ref<Record<number, Run>>({})
  const pending = ref(false)
  const loading = ref(false)
  const older = ref<number | null>(null)
  const stopping = ref(false)
  const disconnected = ref(false)
  const warning = ref('')
  const listError = ref(false)
  const loadingList = ref(false)
  const moreSessions = ref(false)
  const retrySession = ref<number>()
  const historyPage = ref(0)
  const historyErrors = ref(new Set<number>())
  const active = computed(() => Object.values(runs.value).find((r) => live(r.run)))
  const locked = computed(
    () => staleAuth() || !!active.value || pending.value || loading.value || stopping.value,
  )
  const count = computed(() => Array.from(draft.value.content).length)
  const ready = computed(
    () => !staleAuth() && !locked.value && !retrySession.value && !!draft.value.content.trim() && count.value <= 500,
  )
  let stream: AbortController | undefined
  let sessionScope = new AbortController()
  let listRevision = 0
  onScopeDispose(() => {
    lifetime.abort()
    sessionScope.abort()
    stream?.abort()
  })
  function reset() {
    drafts.set(current.value?.id ?? 0, draft.value)
    sessionScope.abort()
    sessionScope = new AbortController()
    stream?.abort()
    current.value = undefined
    messages.value = []
    runs.value = {}
    older.value = null
    retrySession.value = undefined
    historyErrors.value.clear()
    warning.value = ''
    disconnected.value = false
  }
  function discardUnavailable(error: unknown, id = current.value?.id) {
    if (!(error instanceof ApiError) || ![401, 403, 404].includes(error.status)) return false
    // A page requested before access was lost could restore the old title.
    listRevision++
    reset()
    if (id !== undefined) {
      drafts.delete(id)
      sessions.value = sessions.value.filter((session) => session.id !== id)
    }
    draft.value = empty()
    dropState('agent:session')
    dropState(draftKey(id))
    warning.value = explain(error)
    return true
  }
  watch(
    () => auth.token,
    (next) => {
      if (next === token) return
      lifetime.abort()
      reset()
      drafts.clear()
      sessions.value = []
      draft.value = empty()
      dropPrefix('agent:')
      warning.value = '登录状态已变更，请重新打开 AI 助手。'
    },
  )
  function fresh() {
    if (locked.value) return
    reset()
    draft.value = empty()
    dropState('agent:session')
    dropState(draftKey())
  }
  async function list(next = false) {
    if (loadingList.value || staleAuth()) return
    loadingList.value = true
    listError.value = false
    const page = next ? historyPage.value + 1 : 1
    const revision = listRevision
    try {
      const data = await agentApi.sessions(token, page, signal)
      if (signal.aborted || staleAuth() || revision !== listRevision) return
      const items = next ? [...sessions.value, ...data.items] : data.items
      sessions.value = Array.from(new Map(items.map((s) => [s.id, s])).values())
      historyPage.value = page
      moreSessions.value = data.items.length > 0 && page * data.pageSize < data.total
    } catch {
      if (!signal.aborted && !staleAuth() && revision === listRevision) listError.value = true
    } finally {
      loadingList.value = false
    }
  }
  async function remove(id: number) {
    if (locked.value) return
    pending.value = true
    try {
      await agentApi.remove(token, id, signal)
      if (signal.aborted || staleAuth()) return
      if (id === current.value?.id || id === retrySession.value) {
        reset()
        draft.value = empty()
        dropState('agent:session')
      }
      dropState(draftKey(id))
      drafts.delete(id)
      sessions.value = sessions.value.filter((s) => s.id !== id)
      await list()
    } catch (error) {
      if (staleAuth()) return
      warning.value = explain(error)
    } finally {
      pending.value = false
    }
  }
  function recoverQuestion(id: number) {
    const row = messages.value.find((m) => m.role === 'USER' && m.runId === id)
    if (!row) return false
    draft.value = { content: row.content, chips: row.contextRefs?.map(describeRef) ?? [] }
    return true
  }
  async function subscribe(id: number) {
    stream?.abort()
    const controller = (stream = new AbortController())
    const detail = runs.value[id]
    const after = detail.traceEvents[detail.traceEvents.length - 1]?.seq ?? 0
    disconnected.value = false
    try {
      await streamAgent(
        token,
        id,
        after,
        (event) => {
          if (controller.signal.aborted || staleAuth()) {
            controller.abort()
            return
          }
          if (event.runId !== id || event.seq <= (detail.traceEvents[detail.traceEvents.length - 1]?.seq ?? 0))
            return
          detail.traceEvents.push(event)
          if (event.type === 'approval_required') detail.run.status = 'WAITING_APPROVAL'
          if (event.type === 'approval_decided') detail.run.status = 'RUNNING'
          if (event.type === 'run_finished') {
            detail.run.status = event.payload.status
            detail.run.endedAt = event.createdAt
            detail.run.errorCode = event.payload.errorCode
            if (['FAILED', 'TIMEOUT'].includes(detail.run.status)) recoverQuestion(id)
          }
        },
        controller.signal,
      )
    } catch (error) {
      if (controller.signal.aborted || staleAuth()) return
      if (discardUnavailable(error)) return
      disconnected.value = true
      warning.value = '连接已中断，回答可能不完整。请重新连接以同步进度。'
    }
  }
  // 历史记录以服务端的运行快照为准。恢复时只订阅仍活跃的运行。
  async function loadRun(id: number) {
    const scope = sessionScope.signal
    historyErrors.value.delete(id)
    try {
      const data = await agentApi.run(token, id, scope)
      if (scope.aborted || staleAuth()) return
      if (data.run.sessionId !== current.value?.id || data.run.id !== id) throw new ApiError(500)
      runs.value[id] = data
      if (live(data.run)) void subscribe(id)
      else if (stream && !active.value) stream.abort()
    } catch (error) {
      if (scope.aborted || staleAuth()) return
      if (discardUnavailable(error)) return
      historyErrors.value.add(id)
      if (active.value?.run.id === id) disconnected.value = true
    }
  }
  async function select(id: number, append = false) {
    if (locked.value || (append && !older.value)) return
    if (!append) {
      reset()
      draft.value = empty()
    }
    loading.value = true
    const scope = sessionScope.signal
    try {
      const data = await agentApi.session(token, id, append ? (older.value ?? undefined) : undefined, scope)
      if (scope.aborted || staleAuth()) return
      if (data.session.id !== id) throw new ApiError(500)
      current.value = data.session
      if (!append) {
        const stored = readState<unknown>(draftKey(id), null)
        draft.value = drafts.get(id) ?? restoreDraft(stored ?? { chips: data.session.contextRefs })
      }
      writeState('agent:session', id)
      older.value = data.nextBeforeMessageId
      messages.value = Array.from(
        new Map([...data.messages, ...messages.value].map((m) => [m.id, m])).values(),
      )
      const missing = data.runs.filter((run) => !runs.value[run.id])
      for (const run of missing) runs.value[run.id] = { run, traceEvents: [], toolCalls: [] }
      const inProgress = missing.find(live)
      if (inProgress) await loadRun(inProgress.id)
      // 限制回放并发数，不为整页历史同时发起几十个查询。
      const history = missing.filter((run) => !live(run))
      async function replay() {
        while (history.length && !scope.aborted && !staleAuth()) {
          const run = history.shift()
          if (run) await loadRun(run.id)
        }
      }
      if (history.length) void Promise.all([replay(), replay(), replay()])
    } catch (error) {
      if (scope.aborted || staleAuth()) return
      if (discardUnavailable(error, id)) return
      if (!append) retrySession.value = id
      warning.value = '会话记录加载失败，请重试。'
    } finally {
      loading.value = false
    }
  }
  async function init(conflict = false) {
    if (!conflict && entry) return
    if (!conflict && resumeId) return select(resumeId)
    loading.value = true
    let activeRun: S['AgentRunSummary'] | null = null
    try {
      activeRun = await agentApi.active(token, signal)
    } catch (error) {
      if (discardUnavailable(error)) {
        loading.value = false
        return
      }
    }
    if (activeRun && !signal.aborted && !staleAuth()) {
      loading.value = false
      await select(activeRun.sessionId)
      if (!signal.aborted && !staleAuth() && current.value?.id === activeRun.sessionId && !runs.value[activeRun.id]) {
        runs.value[activeRun.id] = { run: activeRun, traceEvents: [], toolCalls: [] }
        await loadRun(activeRun.id)
      }
      loading.value = false
      return
    }
    loading.value = false
    if (signal.aborted || staleAuth()) return
    if (conflict) {
      warning.value = '上一条回答仍在进行中，请重新同步会话。'
      retrySession.value = current.value?.id
    } else if (Number.isSafeInteger(persistedSessionId) && persistedSessionId > 0) await select(persistedSessionId)
  }
  async function send() {
    if (!ready.value) return
    pending.value = true
    warning.value = ''
    const content = draft.value.content.trim()
    const contextRefs = draft.value.chips.map(({ type, id }) => ({ type, id }))
    try {
      const session =
        current.value ??
        (await agentApi.createSession(
          token,
          { title: Array.from(content).slice(0, 20).join(''), contextRefs },
          signal,
        ))
      if (signal.aborted || staleAuth()) return
      if (!current.value) {
        dropState(draftKey())
        writeState(draftKey(session.id), { content, chips: contextRefs })
      }
      current.value = session
      writeState('agent:session', session.id)
      const { runId, userMessageId, sessionId } = await agentApi.start(
        token,
        session.id,
        { content, contextRefs },
        signal,
      )
      if (signal.aborted || staleAuth()) return
      if (sessionId !== session.id) throw new ApiError(500)
      const createdAt = new Date().toISOString()
      messages.value = [
        ...messages.value,
        { id: userMessageId, sessionId, runId, role: 'USER', createdAt, content, contextRefs },
      ]
      runs.value[runId] = {
        run: { id: runId, sessionId, status: 'RUNNING', startedAt: createdAt },
        traceEvents: [],
        toolCalls: [],
      }
      drafts.delete(session.id)
      draft.value = { content:'', chips: draft.value.chips }
      sessions.value = [
        { ...session, updatedAt: createdAt },
        ...sessions.value.filter((s) => s.id !== session.id),
      ]
      void subscribe(runId)
    } catch (error) {
      if (staleAuth()) return
      warning.value = explain(error)
      if (error instanceof ApiError && error.code === 'AGENT_RUN_ACTIVE') {
        pending.value = false
        await init(true)
      } else if (error instanceof ApiError && [401,403,404].includes(error.status)) {
        discardUnavailable(error)
      }
    } finally {
      pending.value = false
    }
  }
  async function sync() {
    if (staleAuth()) return
    const id = active.value?.run.id
    if (!id || loading.value) return
    loading.value = true
    stream?.abort()
    warning.value = ''
    disconnected.value = false
    try {
      await loadRun(id)
    } finally {
      loading.value = false
    }
  }
  async function stop() {
    const run = active.value?.run
    if (!run || stopping.value || loading.value) return
    stopping.value = true
    try {
      const result = await agentApi.cancel(token, run.id, signal)
      if (signal.aborted || staleAuth() || !live(run)) return
      if (result.id !== run.id || result.sessionId !== run.sessionId) throw new ApiError(500)
      if (result.status === 'CANCELLED') {
        stream?.abort()
        runs.value[run.id].run = result
        disconnected.value = false
        warning.value = '已停止生成'
      } else await sync()
    } catch (error) {
      if (!signal.aborted && !staleAuth()) {
        // A failed cancel request has an unknown outcome: the server may have
        // accepted it before the response was lost. Reconcile before leaving
        // the run in the local active state.
        await sync()
        if (!warning.value) warning.value = runs.value[run.id]?.run.status === 'CANCELLED' ? '已停止生成' : explain(error)
      }
    } finally {
      stopping.value = false
    }
  }
  watch(
    draft,
    (value) => {
      if (staleAuth() || signal.aborted) return
      const key = draftKey(current.value?.id)
      if (!current.value && !value.content && !value.chips.length) {
        if (!loading.value) dropState(key)
        return
      }
      writeState(key, {
        content: value.content,
        chips: value.chips.slice(0, 20).map(({ type, id }) => ({ type, id })),
      })
    },
    { deep: true },
  )
  return {
    current,
    draft,
    sessions,
    messages,
    runs,
    active,
    older,
    locked,
    ready,
    count,
    pending,
    loading,
    stopping,
    warning,
    disconnected,
    moreSessions,
    listError,
    loadingList,
    retrySession,
    historyErrors,
    init,
    list,
    select,
    fresh,
    remove,
    send,
    stop,
    sync,
    loadRun,
    recoverQuestion,
  }
}
