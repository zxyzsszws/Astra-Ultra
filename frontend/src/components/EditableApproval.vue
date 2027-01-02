<script setup lang="ts">
import { computed, nextTick, ref, toRef, watch } from 'vue'
import type { ApprovalResult, PendingApproval } from '../api/approval'
import type { ContextChip } from '../composables/agentEntry'
import type {
  ApprovalPersonOption,
  ApprovalSelectorOption,
} from '../composables/useEditableApproval'
import { useEditableApproval } from '../composables/useEditableApproval'
import ContextPicker from './ContextPicker.vue'

export type EditableApprovalProps = {
  approvalId: number
  pending?: PendingApproval | null
  token?: string
  readonly?: boolean
  assignees?: ApprovalPersonOption[]
  eventOptions?: ApprovalSelectorOption[]
  sourceOptions?: ApprovalSelectorOption[]
  result?: ApprovalResult | null
  created?: boolean
  resultCode?: string
  resultHref?: string
}

const props = withDefaults(defineProps<EditableApprovalProps>(), {
  pending: undefined,
  token: undefined,
  readonly: false,
  assignees: undefined,
  eventOptions: undefined,
  sourceOptions: undefined,
  result: undefined,
  created: false,
  resultCode: undefined,
  resultHref: undefined,
})

const emit = defineEmits<{
  decided: [result: ApprovalResult]
  approved: [result: ApprovalResult]
  rejected: [result: ApprovalResult]
  created: [result: ApprovalResult]
  expired: [approvalId: number]
  retry: []
  refresh: []
  source: [messageId: number]
  context: [eventId: number]
}>()

const model = useEditableApproval(toRef(props, 'approvalId'), {
  token: toRef(props, 'token'),
  initial: toRef(props, 'pending'),
  readonly: toRef(props, 'readonly'),
  assignees: toRef(props, 'assignees'),
  eventOptions: toRef(props, 'eventOptions'),
  sourceOptions: toRef(props, 'sourceOptions'),
  onExpired: () => emit('expired', props.approvalId),
  onConflict: () => emit('refresh'),
})

const approvalPending = model.pending
const draft = model.draft
const approvalResult = model.result
const loading = model.loading
const submitting = model.submitting
const rejecting = model.rejecting
const error = model.error
const notice = model.notice
const fieldErrors = model.fieldErrors
const peopleLoading = model.peopleLoading
const peopleError = model.peopleError
const people = model.people
const canConfirm = model.canConfirm
const expired = model.expired

const finalDialog = ref<HTMLDialogElement>()
const finalOpen = ref(false)
const finalFocus = ref<HTMLElement>()
const contextPicker = ref<'EVENT' | 'MESSAGE'>()

const toolLabel = computed(() => (approvalPending.value?.toolName === 'create_task' ? '创建任务' : '创建问题单'))
const toolName = computed(() => approvalPending.value?.toolName ?? '写入操作')
const editable = computed(() => model.state.value === 'pending' && !props.readonly)
const displayedState = computed(() => {
  if (props.created && approvalResult.value?.decision === 'APPROVED') return 'created'
  return model.state.value
})
const stateLabel = computed(() => {
  switch (displayedState.value) {
    case 'loading': return '正在读取确认请求…'
    case 'pending': return '需要你确认后执行'
    case 'confirming': return model.rejecting.value ? '正在取消…' : '已确认，正在执行…'
    case 'approved': return '已确认，正在执行…'
    case 'created': return '已确认 · 已创建'
    case 'rejected': return '已取消 · 未写入任何数据'
    case 'expired': return '确认已超时 · 未执行任何操作'
    default: return '确认请求加载失败'
  }
})
const changedFields = computed(() => approvalResult.value?.changedFields ?? [])
const eventOptions = computed(() => props.eventOptions ?? [])
const sourceOptions = computed(() => props.sourceOptions ?? [])
const activePersonKey = computed(() => (toolName.value === 'create_task' ? 'ownerId' : 'assigneeId') as 'ownerId' | 'assigneeId')
const selectedContext = computed<Pick<ContextChip, 'type' | 'id'>[]>(() => {
  if (contextPicker.value === 'EVENT') {
    return draft.value.eventId == null ? [] : [{ type: 'EVENT', id: draft.value.eventId }]
  }
  return draft.value.sourceMessageIds.map((id) => ({ type: 'MESSAGE', id }))
})

function optionLabel(option: ApprovalSelectorOption): string {
  return option.code ? `${option.code} · ${option.label}` : option.label
}

function sourceLabel(id: number): string {
  const option = sourceOptions.value.find((item) => item.id === id)
  return option ? optionLabel(option) : `消息 ${id}`
}

function selectedSource(id: number): boolean {
  return model.draft.value.sourceMessageIds.includes(id)
}

function setText(key: 'title' | 'questionText' | 'text' | 'dueText', event: Event) {
  model.draft.value[key] = (event.target as HTMLInputElement | HTMLTextAreaElement).value
  model.clearError(key)
}

function setNumber(key: 'eventId' | 'assigneeId' | 'ownerId', event: Event) {
  const value = (event.target as HTMLSelectElement | HTMLInputElement).value
  model.draft.value[key] = value ? Number(value) : null
  model.clearError(key)
}

function openContextPicker(type: 'EVENT' | 'MESSAGE') {
  if (!editable.value) return
  contextPicker.value = type
}

function closeContextPicker() {
  contextPicker.value = undefined
}

function selectContext(chip: ContextChip) {
  if (chip.type === 'EVENT') {
    model.draft.value.eventId = chip.id
    model.clearError('eventId')
    emit('context', chip.id)
    closeContextPicker()
  } else if (chip.type === 'MESSAGE' && !model.draft.value.sourceMessageIds.includes(chip.id)) {
    if (model.draft.value.sourceMessageIds.length >= 20) return
    model.draft.value.sourceMessageIds = [...model.draft.value.sourceMessageIds, chip.id]
    model.clearError('sourceMessageIds')
    emit('source', chip.id)
  }
}

function removeContext(chip: ContextChip) {
  if (chip.type === 'EVENT') {
    model.draft.value.eventId = null
    model.clearError('eventId')
  } else if (chip.type === 'MESSAGE') {
    model.draft.value.sourceMessageIds = model.draft.value.sourceMessageIds.filter((id) => id !== chip.id)
    model.clearError('sourceMessageIds')
  }
}

function toggleSource(id: number, event: Event) {
  const checked = (event.target as HTMLInputElement).checked
  const ids = model.draft.value.sourceMessageIds.filter((item) => item !== id)
  if (checked) ids.push(id)
  model.draft.value.sourceMessageIds = ids
  model.clearError('sourceMessageIds')
}

function removeSource(id: number) {
  model.draft.value.sourceMessageIds = model.draft.value.sourceMessageIds.filter((item) => item !== id)
  model.clearError('sourceMessageIds')
}

function selectedPerson(id: number | null): ApprovalPersonOption | undefined {
  return id == null ? undefined : people.value.find((person) => person.id === id)
}

function openFinalConfirmation() {
  if (!model.canConfirm.value) {
    model.validate()
    return
  }
  finalFocus.value = document.activeElement instanceof HTMLElement ? document.activeElement : undefined
  finalOpen.value = true
  void nextTick(() => {
    const dialog = finalDialog.value
    if (!dialog) return
    // `showModal()` throws when a dialog is already open.  The explicit guard
    // also keeps the fallback path from mixing an `open` attribute with a
    // second modal invocation when an enter/click event is delivered twice.
    if (dialog.open) return
    if (typeof dialog.showModal === 'function') dialog.showModal()
    else dialog.setAttribute('open', '')
  })
}

function closeFinalConfirmation() {
  finalDialog.value?.close?.()
  finalOpen.value = false
  if (finalFocus.value?.isConnected) finalFocus.value.focus()
  finalFocus.value = undefined
}

async function confirmFinal() {
  closeFinalConfirmation()
  const value = await model.confirm()
  if (!value) return
  emit('decided', value)
  if (value.decision === 'REJECTED') emit('rejected', value)
  else {
    emit('approved', value)
    if (value.toolStatus === 'SUCCEEDED') emit('created', value)
  }
}

async function rejectApproval() {
  const value = await model.reject()
  if (!value) return
  emit('decided', value)
  emit('rejected', value)
}

async function retry() {
  emit('retry')
  emit('refresh')
  await model.refresh()
}

function contextSelected(event: Event) {
  const value = Number((event.target as HTMLSelectElement).value)
  if (Number.isSafeInteger(value) && value > 0) emit('context', value)
}

watch(
  () => props.result,
  (value) => {
    if (value) model.applyResult(value)
  },
  { immediate: true },
)

defineExpose({
  ...model,
  openFinalConfirmation,
  confirmFinal,
  rejectApproval,
})
</script>

<template>
  <section
    class="editable-approval"
    :data-state="displayedState"
    :data-approval-id="props.approvalId"
    :aria-busy="loading"
    aria-label="写入确认"
  >
    <div v-if="displayedState === 'loading'" class="approval-loading" role="status">正在读取确认请求…</div>
    <div v-else-if="!approvalPending && (error || displayedState === 'expired')" class="approval-error" role="alert">
      <p>{{ error || '确认已超时 · 未执行任何操作' }}</p>
      <button type="button" class="secondary" data-action="retry-approval" @click="retry">重新读取</button>
    </div>
    <template v-else-if="approvalPending">
      <header class="approval-heading">
        <div>
          <span class="approval-kicker" :class="displayedState">
            <span aria-hidden="true">{{ displayedState === 'pending' ? '◷' : displayedState === 'created' ? '✓' : '•' }}</span>
            {{ stateLabel }}
          </span>
          <span class="approval-tag">写入操作</span>
        </div>
        <code>{{ toolName }} · {{ toolLabel }}</code>
      </header>

      <p v-if="error" class="approval-error" role="alert">
        <span>{{ error }}</span>
        <button v-if="!expired && !approvalResult" type="button" class="secondary" data-action="retry-approval" @click="retry">重新读取</button>
      </p>
      <p v-else-if="notice" class="approval-notice" role="status">{{ notice }}</p>

      <form class="approval-form" @submit.prevent="openFinalConfirmation">
        <label v-if="toolName === 'create_question'" class="approval-field">
          <span>问题标题</span>
          <input
            data-field="title"
            :value="draft.title"
            maxlength="60"
            :disabled="!editable"
            @input="setText('title', $event)"
          />
          <small v-if="fieldErrors.title" class="field-error" role="alert">{{ fieldErrors.title }}</small>
          <small v-else>{{ draft.title.length }}/60</small>
        </label>

        <label v-if="toolName === 'create_question'" class="approval-field">
          <span>问题正文</span>
          <textarea
            data-field="questionText"
            rows="3"
            maxlength="500"
            :value="draft.questionText"
            :disabled="!editable"
            @input="setText('questionText', $event)"
          />
          <small v-if="fieldErrors.questionText" class="field-error" role="alert">{{ fieldErrors.questionText }}</small>
          <small v-else>{{ draft.questionText.length }}/500</small>
        </label>

        <label v-if="toolName === 'create_task'" class="approval-field">
          <span>任务说明</span>
          <textarea
            data-field="text"
            rows="3"
            maxlength="500"
            :value="draft.text"
            :disabled="!editable"
            @input="setText('text', $event)"
          />
          <small v-if="fieldErrors.text" class="field-error" role="alert">{{ fieldErrors.text }}</small>
          <small v-else>{{ draft.text.length }}/500</small>
        </label>

        <label class="approval-field">
          <span>目标事件 <em v-if="toolName === 'create_task'">必选</em></span>
          <select
            v-if="eventOptions.length"
            data-field="eventId"
            :value="draft.eventId ?? ''"
            :disabled="!editable"
            @change="setNumber('eventId', $event); contextSelected($event)"
          >
            <option value="">请选择事件</option>
            <option v-for="option in eventOptions" :key="option.id" :value="option.id" :disabled="option.disabled">
              {{ optionLabel(option) }}
            </option>
          </select>
          <button
            v-else
            type="button"
            class="selector-trigger"
            data-action="choose-event"
            :disabled="!editable"
            :aria-label="draft.eventId == null ? '选择事件' : `当前事件 ${draft.eventId}`"
            @click="openContextPicker('EVENT')"
          >{{ draft.eventId == null ? '选择可见事件' : `事件 ${draft.eventId}` }}</button>
          <small v-if="fieldErrors.eventId" class="field-error" role="alert">{{ fieldErrors.eventId }}</small>
        </label>

        <label class="approval-field">
          <span>{{ toolName === 'create_task' ? '负责人' : '处理人' }} <em>可选</em></span>
          <select
            :data-field="activePersonKey"
            :value="draft[activePersonKey] ?? ''"
            :disabled="!editable || peopleLoading"
            @change="setNumber(activePersonKey, $event)"
          >
            <option value="">待认领</option>
            <option
              v-if="draft[activePersonKey] && !selectedPerson(draft[activePersonKey])"
              :value="draft[activePersonKey]"
              disabled
            >
              当前账号不可用
            </option>
            <option v-for="person in people" :key="person.id" :value="person.id" :disabled="person.status === 'DISABLED'">
              {{ person.name }}{{ person.role ? `（${person.role}）` : '' }}
            </option>
          </select>
          <small v-if="peopleLoading">正在校验账号…</small>
          <small v-else-if="peopleError" class="field-error" role="alert">{{ peopleError }} <button type="button" @click="model.loadPeople()">重试加载</button></small>
          <small v-else-if="fieldErrors[activePersonKey]" class="field-error" role="alert">{{ fieldErrors[activePersonKey] }}</small>
        </label>

        <label v-if="toolName === 'create_task'" class="approval-field">
          <span>期限 <em>可选</em></span>
          <input data-field="dueText" type="date" :value="draft.dueText" :disabled="!editable" @input="setText('dueText', $event)" />
          <small v-if="fieldErrors.dueText" class="field-error" role="alert">{{ fieldErrors.dueText }}</small>
        </label>

        <div class="approval-field sources-field">
          <span>来源消息 <em>0～20 条</em></span>
          <div v-if="sourceOptions.length" class="source-options">
            <label v-for="option in sourceOptions" :key="option.id" class="source-option">
              <input
                type="checkbox"
                :checked="selectedSource(option.id)"
                :disabled="!editable || option.disabled"
                @change="toggleSource(option.id, $event)"
              />
              <span>{{ optionLabel(option) }}</span>
            </label>
          </div>
          <button
            v-else
            class="selector-trigger"
            data-action="choose-sources"
            :disabled="!editable"
            aria-label="选择来源消息"
            @click="openContextPicker('MESSAGE')"
          >选择可见来源消息</button>
          <div v-if="draft.sourceMessageIds.length" class="source-chips" aria-label="已选来源消息">
            <button
              v-for="id in draft.sourceMessageIds"
              :key="id"
              type="button"
              class="source-chip"
              :disabled="!editable"
              :data-source-id="id"
              @click="emit('source', id)"
            >
              {{ sourceLabel(id) }}<span v-if="editable" aria-hidden="true" @click.stop="removeSource(id)"> ×</span>
            </button>
          </div>
          <small v-if="fieldErrors.sourceMessageIds" class="field-error" role="alert">{{ fieldErrors.sourceMessageIds }}</small>
        </div>

        <p v-if="displayedState === 'pending'" class="approval-consequence">确认后才会写入并记录审计；取消不会产生任何数据。</p>
        <p v-if="changedFields.length" class="approval-changed">已修改：{{ changedFields.join('、') }}</p>
        <p v-if="approvalResult?.message" class="approval-result-message">{{ approvalResult.message }}</p>
        <p v-if="displayedState === 'created' && props.resultCode" class="approval-created">
          已创建 <code>{{ props.resultCode }}</code>
          <a v-if="props.resultHref" :href="props.resultHref">在工作台查看</a>
        </p>

        <footer v-if="displayedState === 'pending' && !props.readonly" class="approval-actions">
          <button type="button" class="secondary" data-action="reject-approval" :disabled="submitting || rejecting" @click="rejectApproval">
            {{ rejecting ? '正在取消…' : '取消' }}
          </button>
          <button type="submit" class="primary" data-action="confirm-approval" :disabled="!canConfirm">
            确认执行
          </button>
        </footer>
      </form>
    </template>

    <dialog v-if="finalOpen" ref="finalDialog" class="final-confirm" role="dialog" aria-label="确认执行" @cancel.prevent="closeFinalConfirmation">
      <h3>确认最终参数并执行？</h3>
      <p>这会以当前编辑后的内容创建{{ toolLabel }}，并记录审计。提交后不能撤回。</p>
      <dl>
        <template v-if="toolName === 'create_task'"><dt>任务说明</dt><dd>{{ draft.text }}</dd></template>
        <template v-else><dt>问题标题</dt><dd>{{ draft.title }}</dd><dt>问题正文</dt><dd>{{ draft.questionText }}</dd></template>
        <dt>来源消息</dt><dd>{{ draft.sourceMessageIds.length ? draft.sourceMessageIds.map(sourceLabel).join('、') : '未选择' }}</dd>
      </dl>
      <footer>
        <button type="button" class="secondary" data-action="cancel-final-approval" @click="closeFinalConfirmation">返回修改</button>
        <button type="button" class="primary" data-action="confirm-final-approval" @click="confirmFinal">确认并执行</button>
      </footer>
    </dialog>
    <ContextPicker
      v-if="contextPicker"
      :initial-type="contextPicker"
      only
      :selected="selectedContext"
      :limit="contextPicker === 'EVENT' ? 1 : 20"
      @select="selectContext"
      @remove="removeContext"
      @close="closeContextPicker"
    />
  </section>
</template>

<style scoped>
.editable-approval { padding: var(--space-12) var(--space-14); border: 1px solid var(--color-status-warn-border, #f0dcb6); border-radius: var(--radius-lg, 10px); background: var(--color-status-warn-soft, #fffbf5); color: var(--color-text-primary); overflow-wrap: anywhere; }
.editable-approval[data-state='created'] { border-color: var(--color-status-ok-border, #cfe8db); background: var(--color-status-ok-soft, #f1faf5); }
.editable-approval[data-state='rejected'] { border-color: var(--color-border-default); background: var(--color-bg-subtle); }
.editable-approval[data-state='expired'] { background: var(--color-status-warn-soft, #fff8ec); }
.editable-approval[data-state='error'] { border-color: var(--color-status-danger-border, #f1c9c4); background: var(--color-status-danger-soft, #fdf3f2); }
.approval-heading, .approval-heading > div, .approval-actions, .final-confirm footer { display: flex; align-items: center; gap: var(--space-8); }
.approval-heading { justify-content: space-between; gap: var(--space-12); margin-bottom: var(--space-12); }
.approval-heading > div { flex-wrap: wrap; }
.approval-kicker { font-size: var(--font-size-13-5); font-weight: 600; }
.approval-kicker.approved, .approval-kicker.created { color: var(--color-status-ok-base); }
.approval-kicker.rejected { color: var(--color-text-tertiary); }
.approval-kicker.expired { color: var(--color-status-warn-base); }
.approval-kicker.error { color: var(--color-status-danger-base); }
.approval-tag { padding: 3px 7px; border-radius: var(--radius-xs); background: var(--color-status-warn-soft); color: var(--color-status-warn-base); font-size: var(--font-size-11-5); }
.approval-heading code { color: var(--color-text-secondary); font-family: var(--type-code-font-family); font-size: var(--type-code-font-size); }
.approval-form { display: grid; gap: var(--space-10); }
.approval-field { display: grid; grid-template-columns: 74px minmax(0, 1fr); align-items: start; gap: var(--space-6) var(--space-10); font-size: var(--font-size-12-5); }
.approval-field > span { padding-top: 7px; color: var(--color-text-tertiary); }
.approval-field > span em { font-style: normal; font-size: var(--font-size-11); }
.approval-field input, .approval-field select, .approval-field textarea { width: 100%; min-width: 0; padding: 7px 9px; border: 1px solid var(--color-border-strong); border-radius: var(--radius-sm); background: var(--color-bg-input); color: inherit; font: inherit; }
.approval-field .selector-trigger { width: 100%; min-width: 0; padding: 7px 9px; border: 1px solid var(--color-border-strong); border-radius: var(--radius-sm); background: var(--color-bg-input); color: inherit; font: inherit; text-align: left; }
.approval-field textarea { resize: vertical; line-height: 1.5; }
.approval-field input:disabled, .approval-field select:disabled, .approval-field textarea:disabled, .approval-field .selector-trigger:disabled { background: var(--color-bg-subtle); color: var(--color-text-secondary); }
.approval-field small { grid-column: 2; color: var(--color-text-tertiary); font-size: var(--font-size-11-5); }
.field-error, .approval-error { color: var(--color-status-danger-base) !important; }
.source-options { grid-column: 2; display: flex; flex-wrap: wrap; gap: 6px; }
.source-option { display: inline-flex; align-items: center; gap: 5px; padding: 4px 7px; border: 1px solid var(--color-border-cite); border-radius: var(--radius-semantic-cite); background: var(--color-bg-cite); font-size: var(--font-size-11-5); }
.source-option input { width: auto; }
.source-chips { grid-column: 2; display: flex; flex-wrap: wrap; gap: 6px; }
.source-chip { padding: 3px 7px; border: 1px solid var(--color-border-cite); border-radius: var(--radius-semantic-cite); background: var(--color-bg-cite); color: var(--color-text-link); font-size: var(--font-size-11-5); }
.approval-consequence, .approval-notice, .approval-changed, .approval-result-message, .approval-created { margin: 2px 0; color: var(--color-text-tertiary); font-size: var(--font-size-12); }
.approval-created { color: var(--color-status-ok-base); }
.approval-created a { margin-left: var(--space-8); color: var(--color-text-link); }
.approval-actions { justify-content: flex-end; margin-top: var(--space-4); }
.approval-actions button, .final-confirm button { min-height: var(--size-button-md); }
.approval-loading, .approval-error { display: grid; gap: var(--space-8); }
.final-confirm { width: min(440px, calc(100vw - 32px)); border: 0; border-radius: var(--radius-semantic-modal, 12px); padding: var(--space-18); color: var(--color-text-primary); background: var(--color-bg-card); box-shadow: var(--shadow-modal); }
.final-confirm::backdrop { background: var(--color-overlay-mask); }
.final-confirm h3 { margin-bottom: var(--space-8); font-size: var(--font-size-18); }
.final-confirm p { color: var(--color-text-secondary); line-height: 1.6; }
.final-confirm dl { display: grid; grid-template-columns: 74px minmax(0, 1fr); gap: 6px 10px; margin: var(--space-12) 0; font-size: var(--font-size-12-5); }
.final-confirm dt { color: var(--color-text-tertiary); }
.final-confirm dd { margin: 0; white-space: pre-wrap; }
.final-confirm footer { justify-content: flex-end; margin-top: var(--space-16); }
@media (max-width: 560px) { .approval-field { grid-template-columns: 1fr; gap: 4px; } .approval-field > span, .approval-field small, .source-options, .source-chips { grid-column: 1; } .approval-heading { align-items: flex-start; flex-direction: column; } .approval-actions { align-items: stretch; } .approval-actions button { flex: 1; } }
</style>
