import { computed, onMounted, onScopeDispose, ref, unref, watch, type MaybeRef } from 'vue'
import { approvalApi, type ApprovalArguments, type ApprovalResult, type PendingApproval } from '../api/approval'
import { ApiError } from '../api/client'
import { directoryApi } from '../api/directory'
import { dropState, readState, writeState } from '../stores/sessionState'
import { useAuth } from '../stores/auth'

export type ApprovalSelectorOption = {
  id: number
  label: string
  code?: string
  disabled?: boolean
}

export type ApprovalPersonOption = {
  id: number
  name: string
  status?: 'ACTIVE' | 'DISABLED'
  role?: string
}

export type EditableApprovalDraft = {
  title: string
  questionText: string
  text: string
  eventId: number | null
  assigneeId: number | null
  ownerId: number | null
  dueText: string
  sourceMessageIds: number[]
}

export type ApprovalDraftPatch = Partial<EditableApprovalDraft>

type StoredDraft = {
  expiresAt: string
  changes: ApprovalDraftPatch
}

type ApprovalOptions = {
  token?: MaybeRef<string | undefined>
  initial?: MaybeRef<PendingApproval | null | undefined>
  readonly?: MaybeRef<boolean>
  eventOptions?: MaybeRef<ApprovalSelectorOption[] | undefined>
  sourceOptions?: MaybeRef<ApprovalSelectorOption[] | undefined>
  assignees?: MaybeRef<ApprovalPersonOption[] | undefined>
  loadAssignees?: boolean
  autoLoad?: boolean
  now?: () => number
  onExpired?: () => void
  onConflict?: () => void
}

const patchKeys: readonly (keyof EditableApprovalDraft)[] = [
  'title',
  'questionText',
  'text',
  'eventId',
  'assigneeId',
  'ownerId',
  'dueText',
  'sourceMessageIds',
]

const emptyDraft = (): EditableApprovalDraft => ({
  title: '',
  questionText: '',
  text: '',
  eventId: null,
  assigneeId: null,
  ownerId: null,
  dueText: '',
  sourceMessageIds: [],
})

function uniqueIds(value: readonly number[]): number[] {
  return [...new Set(value.filter((id) => Number.isSafeInteger(id) && id > 0))]
}

function normalizedDate(value: string | null | undefined): string | null {
  const text = value?.trim() ?? ''
  return text || null
}

function normalizedText(value: string | undefined): string {
  return value?.trim() ?? ''
}

function sameIds(left: readonly number[], right: readonly number[]): boolean {
  const a = uniqueIds(left).sort((x, y) => x - y)
  const b = uniqueIds(right).sort((x, y) => x - y)
  return a.length === b.length && a.every((id, index) => id === b[index])
}

function baseDraftFor(pending: PendingApproval): EditableApprovalDraft {
  const proposed = pending.proposed
  return {
    title: proposed.title ?? '',
    questionText: proposed.questionText ?? '',
    text: proposed.text ?? '',
    eventId: proposed.eventId ?? null,
    assigneeId: proposed.assigneeId ?? null,
    ownerId: proposed.ownerId ?? null,
    dueText: proposed.dueText ?? '',
    sourceMessageIds: uniqueIds(proposed.sourceMessageIds ?? []),
  }
}

function copyDraft(value: EditableApprovalDraft): EditableApprovalDraft {
  return { ...value, sourceMessageIds: [...value.sourceMessageIds] }
}

function mergePatch(base: EditableApprovalDraft, patch: ApprovalDraftPatch): EditableApprovalDraft {
  const merged = copyDraft(base)
  for (const key of patchKeys) {
    if (!(key in patch)) continue
    const value = patch[key]
    if (key === 'sourceMessageIds') {
      merged.sourceMessageIds = Array.isArray(value) ? uniqueIds(value) : merged.sourceMessageIds
    } else if (key === 'dueText') {
      merged.dueText = typeof value === 'string' ? value : merged.dueText
    } else if (key === 'title' || key === 'questionText' || key === 'text') {
      if (typeof value === 'string') merged[key] = value
    } else if (key === 'eventId' || key === 'assigneeId' || key === 'ownerId') {
      if (value === null || (typeof value === 'number' && Number.isSafeInteger(value))) merged[key] = value
    }
  }
  return merged
}

function patchFrom(base: EditableApprovalDraft, draft: EditableApprovalDraft): ApprovalDraftPatch {
  const changes: ApprovalDraftPatch = {}
  const stringKeys: readonly (keyof EditableApprovalDraft)[] = ['title', 'questionText', 'text']
  for (const key of stringKeys) {
    if (normalizedText(base[key] as string) !== normalizedText(draft[key] as string)) changes[key] = draft[key] as never
  }
  for (const key of ['eventId', 'assigneeId', 'ownerId'] as const) {
    if ((base[key] ?? null) !== (draft[key] ?? null)) changes[key] = draft[key]
  }
  if (normalizedDate(base.dueText) !== normalizedDate(draft.dueText)) changes.dueText = draft.dueText
  if (!sameIds(base.sourceMessageIds, draft.sourceMessageIds)) {
    changes.sourceMessageIds = uniqueIds(draft.sourceMessageIds)
  }
  return changes
}

function isStoredDraft(value: unknown): value is StoredDraft {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return false
  const candidate = value as Record<string, unknown>
  if (typeof candidate.expiresAt !== 'string' || typeof candidate.changes !== 'object' || candidate.changes === null) {
    return false
  }
  const changes = candidate.changes as Record<string, unknown>
  if (Array.isArray(changes)) return false
  return Object.keys(changes).every((key) => {
    if (!patchKeys.includes(key as keyof EditableApprovalDraft)) return false
    const item = changes[key]
    if (key === 'sourceMessageIds') return Array.isArray(item) && item.every((id) => Number.isSafeInteger(id) && id > 0)
    if (['eventId', 'assigneeId', 'ownerId'].includes(key)) {
      return item === null || (typeof item === 'number' && Number.isSafeInteger(item) && item > 0)
    }
    return typeof item === 'string'
  })
}

function calendarDate(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const date = new Date(`${value}T00:00:00Z`)
  return date.toISOString().slice(0, 10) === value
}

function apiErrorMessage(error: unknown): string {
  if (!(error instanceof ApiError)) return '请求未完成，请稍后重试。'
  if (error.status === 401) return '登录状态已失效，请重新登录。'
  if (error.status === 403 || error.status === 404) return '该确认请求不可见或已失效。'
  if (error.status === 409 || error.code === 'APPROVAL_ALREADY_DECIDED') return '确认请求状态已更新，请重新核对。'
  if (error.status === 400 || error.code === 'VALIDATION_ERROR' || error.code === 'BAD_REQUEST') {
    return '参数不符合要求，请修正标红字段后重试。'
  }
  return '请求未完成，请稍后重试。'
}

// A lost response can follow a server-side decision.  Reconcile the run for
// transport/server failures instead of enabling a second blind write.  Client
// validation and ordinary permission/not-found responses are definitive and
// stay local to the card.
function hasUnknownSubmitOutcome(error: unknown): boolean {
  if (!(error instanceof ApiError)) return true
  return error.status === 0 || error.status >= 500
}

function fieldName(key: string): string {
  const labels: Record<string, string> = {
    title: '问题标题',
    questionText: '问题正文',
    text: '任务说明',
    eventId: '事件',
    assigneeId: '处理人',
    ownerId: '负责人',
    dueText: '期限',
    sourceMessageIds: '来源消息',
  }
  return labels[key] ?? '此项'
}

export function useEditableApproval(
  approvalId: MaybeRef<number | undefined>,
  options: ApprovalOptions = {},
) {
  const auth = useAuth()
  const token = computed(() => unref(options.token) ?? auth.token)
  const pending = ref<PendingApproval>()
  const draft = ref<EditableApprovalDraft>(emptyDraft())
  const result = ref<ApprovalResult>()
  const loading = ref(false)
  const submitting = ref(false)
  const rejecting = ref(false)
  const error = ref('')
  const notice = ref('')
  const fieldErrors = ref<Record<string, string>>({})
  const expired = ref(false)
  const people = ref<ApprovalPersonOption[]>([])
  const peopleLoading = ref(false)
  const peopleError = ref('')
  const now = options.now ?? (() => Date.now())
  let controller: AbortController | undefined
  const lifetime = new AbortController()
  let revision = 0
  let suppressPersistence = false
  let expirationTimer: ReturnType<typeof setInterval> | undefined

  const id = computed(() => unref(approvalId))
  const draftKey = computed(() => (id.value === undefined ? '' : `approval:${id.value}`))
  const currentEventOptions = computed(() => (options.eventOptions ? unref(options.eventOptions) ?? [] : []))
  const currentSourceOptions = computed(() => (options.sourceOptions ? unref(options.sourceOptions) ?? [] : []))
  const currentPeople = computed(() =>
    unref(options.assignees) ?? people.value,
  )
  const readOnly = computed(() => Boolean(options.readonly && unref(options.readonly)))

  function dropDraft() {
    if (!draftKey.value) return
    try {
      dropState(draftKey.value)
    } catch {
      // sessionState intentionally falls back to memory; storage failures should not
      // make an approval card unusable.
    }
  }

  function purgeDenied(reason: unknown) {
    if (!(reason instanceof ApiError) || ![401,403,404].includes(reason.status)) return false
    pending.value = undefined
    draft.value = emptyDraft()
    dropDraft()
    notice.value = ''
    error.value = apiErrorMessage(reason)
    return true
  }

  function storedDraft(): StoredDraft | undefined {
    if (!draftKey.value) return undefined
    try {
      const value = readState<unknown>(draftKey.value, null)
      return isStoredDraft(value) ? value : undefined
    } catch {
      return undefined
    }
  }

  function persistDraft() {
    if (suppressPersistence || !pending.value || !draftKey.value || expired.value || result.value) return
    const changes = patchFrom(baseDraftFor(pending.value), draft.value)
    if (!Object.keys(changes).length) {
      dropDraft()
      return
    }
    try {
      writeState(draftKey.value, { expiresAt: pending.value.expiresAt, changes })
    } catch {
      // The store exposes a memory fallback and a storage-risk banner. Keep the
      // current draft in memory if persistence is unavailable.
    }
  }

  function requiredErrors(value: PendingApproval, current: EditableApprovalDraft): Record<string, string> {
    const errors: Record<string, string> = {}
    if (value.toolName === 'create_question') {
      if (!current.title.trim()) errors.title = '请填写问题标题'
      if (!current.questionText.trim()) errors.questionText = '请填写问题正文'
    } else {
      if (!current.text.trim()) errors.text = '请填写任务说明'
      if (current.eventId == null) errors.eventId = '请选择关联事件'
    }
    return errors
  }

  function selectorError(key: 'eventId' | 'sourceMessageIds', current: EditableApprovalDraft): string | undefined {
    const choices = key === 'eventId' ? currentEventOptions.value : currentSourceOptions.value
    if (!choices.length) return undefined
    if (key === 'eventId') {
      if (current.eventId == null) return undefined
      const selected = choices.find((option) => option.id === current.eventId)
      return selected && !selected.disabled ? undefined : '该事件不可见或已失效，请重新选择'
    }
    const invalid = current.sourceMessageIds.some((id) => !choices.some((option) => option.id === id && !option.disabled))
    return invalid ? '部分来源消息不可见或已失效，请重新选择' : undefined
  }

  function activePersonError(key: 'assigneeId' | 'ownerId', current: EditableApprovalDraft): string | undefined {
    const selected = current[key]
    if (selected == null) return undefined
    if (peopleLoading.value) return '正在校验负责人账号…'
    if (peopleError.value) return peopleError.value
    const candidate = currentPeople.value.find((person) => person.id === selected)
    return candidate && candidate.status !== 'DISABLED' ? undefined : '请选择在职业务人员'
  }

  function validate(): boolean {
    const current = draft.value
    const errors = requiredErrors(pending.value!, current)
    if (pending.value?.toolName === 'create_question') {
      const title = current.title.trim()
      const questionText = current.questionText.trim()
      if (title && title.length > 60) errors.title = '问题标题不能超过 60 字'
      if (questionText && questionText.length > 500) errors.questionText = '问题正文不能超过 500 字'
    } else if (current.text.trim().length > 500) {
      errors.text = '任务说明不能超过 500 字'
    }
    if (current.eventId != null && (!Number.isSafeInteger(current.eventId) || current.eventId <= 0)) {
      errors.eventId = '请选择有效的事件'
    }
    if (pending.value?.toolName === 'create_task' && current.eventId == null) errors.eventId = '请选择关联事件'
    if (current.dueText.trim() && !calendarDate(current.dueText.trim())) errors.dueText = '请输入有效的期限日期'
    if (current.sourceMessageIds.length > 20) errors.sourceMessageIds = '来源消息最多选择 20 条'
    if (new Set(current.sourceMessageIds).size !== current.sourceMessageIds.length) {
      errors.sourceMessageIds = '来源消息不能重复'
    }
    if (current.sourceMessageIds.some((sourceId) => !Number.isSafeInteger(sourceId) || sourceId <= 0)) {
      errors.sourceMessageIds = '来源消息编号无效'
    }
    const eventError = selectorError('eventId', current)
    if (eventError) errors.eventId = eventError
    const sourceError = selectorError('sourceMessageIds', current)
    if (sourceError) errors.sourceMessageIds = sourceError
    if (pending.value?.toolName === 'create_question') {
      const assigneeError = activePersonError('assigneeId', current)
      if (assigneeError) errors.assigneeId = assigneeError
    } else {
      const ownerError = activePersonError('ownerId', current)
      if (ownerError) errors.ownerId = ownerError
    }
    fieldErrors.value = errors
    return Object.keys(errors).length === 0
  }

  const valid = computed(() => {
    if (!pending.value || expired.value || result.value || readOnly.value || peopleLoading.value) return false
    const current = draft.value
    const errors = requiredErrors(pending.value, current)
    if (pending.value.toolName === 'create_question') {
      if (current.title.trim().length > 60 || current.questionText.trim().length > 500) return false
    } else if (current.text.trim().length > 500 || current.eventId == null) return false
    if (current.dueText.trim() && !calendarDate(current.dueText.trim())) return false
    if (current.sourceMessageIds.length > 20 || new Set(current.sourceMessageIds).size !== current.sourceMessageIds.length) return false
    if (selectorError('eventId', current) || selectorError('sourceMessageIds', current)) return false
    if (pending.value.toolName === 'create_question' ? activePersonError('assigneeId', current) : activePersonError('ownerId', current)) return false
    return Object.keys(errors).length === 0
  })

  const canConfirm = computed(
    () => Boolean(pending.value && !loading.value && !submitting.value && !rejecting.value && valid.value),
  )

  const state = computed<'loading' | 'pending' | 'confirming' | 'approved' | 'created' | 'rejected' | 'expired' | 'error'>(() => {
    if (loading.value && !pending.value) return 'loading'
    if (expired.value) return 'expired'
    if (result.value?.decision === 'REJECTED') return 'rejected'
    if (result.value?.decision === 'APPROVED' && result.value.toolStatus === 'SUCCEEDED') return 'created'
    if (result.value?.decision === 'APPROVED') return 'approved'
    if (submitting.value || rejecting.value) return 'confirming'
    if (error.value && !pending.value) return 'error'
    return 'pending'
  })

  function hydrate(value: PendingApproval, useStored = true) {
    pending.value = value
    expired.value = Date.parse(value.expiresAt) <= now()
    result.value = undefined
    error.value = ''
    notice.value = ''
    const base = baseDraftFor(value)
    let next = base
    const saved = useStored ? storedDraft() : undefined
    if (saved && saved.expiresAt === value.expiresAt && Date.parse(saved.expiresAt) > now()) {
      next = mergePatch(base, saved.changes)
    } else if (saved) {
      dropDraft()
    }
    suppressPersistence = true
    draft.value = next
    suppressPersistence = false
    fieldErrors.value = requiredErrors(value, next)
    // Also surface selector/account failures immediately for a restored proposal;
    // the confirm button must be disabled before the user clicks it.
    const initialSelectorError = selectorError('eventId', next) ?? selectorError('sourceMessageIds', next)
    const initialPersonError = value.toolName === 'create_question'
      ? activePersonError('assigneeId', next)
      : activePersonError('ownerId', next)
    if (initialSelectorError) fieldErrors.value[value.toolName === 'create_task' ? 'eventId' : 'sourceMessageIds'] = initialSelectorError
    if (initialPersonError) fieldErrors.value[value.toolName === 'create_question' ? 'assigneeId' : 'ownerId'] = initialPersonError
    if (expired.value) {
      dropDraft()
      options.onExpired?.()
    }
  }

  async function load(force = false, useStored = true): Promise<PendingApproval | undefined> {
    const approvalId = id.value
    if (!approvalId) return undefined
    const initial = options.initial === undefined ? undefined : unref(options.initial)
    if (!force && initial !== undefined) {
      if (initial) hydrate(initial, useStored)
      return initial ?? undefined
    }
    controller?.abort()
    const localController = new AbortController()
    controller = localController
    const currentRevision = ++revision
    loading.value = true
    error.value = ''
    try {
      const value = await approvalApi.pending(token.value, approvalId, localController.signal)
      if (localController.signal.aborted || currentRevision !== revision || id.value !== approvalId) return undefined
      hydrate(value, useStored)
      return value
    } catch (reason) {
      if (localController.signal.aborted || currentRevision !== revision) return undefined
      pending.value = undefined
      if (purgeDenied(reason)) return undefined
      if (reason instanceof ApiError && (reason.status === 409 || reason.code === 'APPROVAL_ALREADY_DECIDED')) {
        expired.value = true
        dropDraft()
      }
      error.value = apiErrorMessage(reason)
      return undefined
    } finally {
      if (currentRevision === revision) loading.value = false
    }
  }

  async function loadPeople() {
    if (unref(options.assignees) !== undefined || options.loadAssignees === false || !token.value || peopleLoading.value) return
    peopleLoading.value = true
    peopleError.value = ''
    try {
      const ownerToken = token.value
      const choices = new Map<number, ApprovalPersonOption>()
      for (let index = 1; ; index++) {
        const page = await directoryApi.listDirectoryUsers(ownerToken, { page:index, pageSize:100 }, lifetime.signal)
        if (lifetime.signal.aborted || ownerToken !== token.value) return
        for (const person of page.items) {
          if (person.status === 'ACTIVE' && person.role !== 'ADMIN')
            choices.set(person.id, { id:person.id, name:person.name, role:person.role, status:person.status })
        }
        if (!page.items.length || page.page !== index || index * page.pageSize >= page.total) break
      }
      people.value = Array.from(choices.values())
    } catch (reason) {
      if (!(reason instanceof ApiError && reason.status === 401)) peopleError.value = '负责人列表加载失败，请重试'
    } finally {
      peopleLoading.value = false
      if (pending.value && !result.value && !expired.value) validate()
    }
  }

  function argumentsFor(value: EditableApprovalDraft = draft.value): ApprovalArguments | undefined {
    if (!pending.value) return undefined
    const sourceMessageIds = uniqueIds(value.sourceMessageIds)
    if (pending.value.toolName === 'create_question') {
      return {
        title: value.title.trim(),
        questionText: value.questionText.trim(),
        eventId: value.eventId,
        assigneeId: value.assigneeId,
        sourceMessageIds,
      }
    }
    if (value.eventId == null) return undefined
    return {
      eventId: value.eventId,
      text: value.text.trim(),
      ownerId: value.ownerId,
      dueText: normalizedDate(value.dueText),
      sourceMessageIds,
    }
  }

  async function confirm(): Promise<ApprovalResult | undefined> {
    if (!pending.value || !canConfirm.value || !id.value || !validate()) return undefined
    const approvalId = id.value
    const argumentsValue = argumentsFor()
    if (!argumentsValue) return undefined
    submitting.value = true
    error.value = ''
    notice.value = ''
    try {
      const value = await approvalApi.confirm(token.value, approvalId, argumentsValue, controller?.signal ?? lifetime.signal)
      if (value.approvalId !== approvalId) throw new ApiError(500)
      result.value = value
      dropDraft()
      return value
    } catch (reason) {
      if (purgeDenied(reason)) return undefined
      if (reason instanceof ApiError && (reason.status === 409 || reason.code === 'APPROVAL_ALREADY_DECIDED')) {
        options.onConflict?.()
        notice.value = '审批状态已更新，正在读取最新请求。'
        await load(true, false)
      } else if (hasUnknownSubmitOutcome(reason)) {
        options.onConflict?.()
        error.value = ''
        notice.value = '提交结果未确认，正在同步最新状态。'
        return undefined
      }
      error.value = apiErrorMessage(reason)
      return undefined
    } finally {
      submitting.value = false
    }
  }

  async function reject(note?: string): Promise<ApprovalResult | undefined> {
    if (!pending.value || readOnly.value || submitting.value || rejecting.value || !id.value || expired.value) return undefined
    const approvalId = id.value
    rejecting.value = true
    error.value = ''
    notice.value = ''
    try {
      const value = await approvalApi.reject(token.value, approvalId, note, controller?.signal ?? lifetime.signal)
      if (value.approvalId !== approvalId) throw new ApiError(500)
      result.value = value
      dropDraft()
      return value
    } catch (reason) {
      if (purgeDenied(reason)) return undefined
      if (reason instanceof ApiError && (reason.status === 409 || reason.code === 'APPROVAL_ALREADY_DECIDED')) {
        options.onConflict?.()
        notice.value = '审批状态已更新，正在读取最新请求。'
        await load(true, false)
      } else if (hasUnknownSubmitOutcome(reason)) {
        options.onConflict?.()
        error.value = ''
        notice.value = '提交结果未确认，正在同步最新状态。'
        return undefined
      }
      error.value = apiErrorMessage(reason)
      return undefined
    } finally {
      rejecting.value = false
    }
  }

  function clearError(field?: string) {
    if (!field) {
      fieldErrors.value = {}
      return
    }
    if (!(field in fieldErrors.value)) return
    const next = { ...fieldErrors.value }
    delete next[field]
    fieldErrors.value = next
  }

  function checkExpiry() {
    if (!pending.value || expired.value || result.value || !Number.isFinite(Date.parse(pending.value.expiresAt))) return
    if (Date.parse(pending.value.expiresAt) <= now()) {
      expired.value = true
      dropDraft()
      options.onExpired?.()
    }
  }

  function applyResult(value: ApprovalResult) {
    if (pending.value && value.approvalId !== pending.value.approvalId) return
    result.value = value
    expired.value = false
    dropDraft()
  }

  watch(draft, persistDraft, { deep: true, flush: 'sync' })
  watch([currentEventOptions, currentSourceOptions, currentPeople], () => {
    if (pending.value && !result.value && !expired.value) validate()
  }, { deep: true })
  watch(
    () => id.value,
    (next, previous) => {
      if (next === previous || next === undefined) return
      pending.value = undefined
      result.value = undefined
      expired.value = false
      fieldErrors.value = {}
      void load()
    },
  )
  onMounted(() => {
    if (options.autoLoad !== false) void load()
    void loadPeople()
    expirationTimer = setInterval(checkExpiry, 1_000)
  })
  onScopeDispose(() => {
    lifetime.abort()
    controller?.abort()
    if (expirationTimer) clearInterval(expirationTimer)
  })

  return {
    pending,
    draft,
    result,
    loading,
    submitting,
    rejecting,
    error,
    notice,
    fieldErrors,
    expired,
    people: currentPeople,
    peopleLoading,
    peopleError,
    state,
    valid,
    canConfirm,
    draftKey,
    load,
    refresh: () => load(true, false),
    loadPeople,
    validate,
    argumentsFor,
    confirm,
    reject,
    clearError,
    checkExpiry,
    applyResult,
    fieldLabel: fieldName,
  }
}

export type EditableApprovalModel = ReturnType<typeof useEditableApproval>
export type ApprovalDraft = EditableApprovalDraft
export const useApproval = useEditableApproval
