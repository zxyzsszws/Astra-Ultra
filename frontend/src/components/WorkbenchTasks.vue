<script setup lang="ts">
import { isCalendarDate } from '../utils/calendarDate'
import { computed, nextTick, ref, watch } from 'vue'
import { ApiError } from '../api/client'
import type { components } from '../api/generated'
import { deletePersonalTodo, upsertPersonalTodo } from '../api/todo'
import { useAuth } from '../stores/auth'

type Schemas = components['schemas']
type Task = Schemas['Task']
type SourceMessageRef = Schemas['SourceMessageRef']

const props = defineProps<{
  tasks: Task[]
  sources: SourceMessageRef[]
  eventCode?: string
  targetId?: number
  targetIds?: number[]
}>()

const emit = defineEmits<{
  source: [messageId: number]
  changed: []
}>()

const auth = useAuth()
const mineOnly = ref(false)
watch(
  () => props.targetId,
  (id) => {
    if (id) mineOnly.value = false
  },
)
const dialogTask = ref<Task>()
const dialog = ref<HTMLDialogElement>()
const returnFocus = ref<HTMLElement>()
const notice = ref('')
watch(
  dialogTask,
  async (task) => {
    if (!task) return
    await nextTick()
    dialog.value?.showModal?.()
    await nextTick()
    dialog.value?.querySelector<HTMLTextAreaElement>('textarea')?.focus()
  },
  { flush: 'post' },
)
watch(
  () => props.tasks,
  (tasks) => {
    if (!dialogTask.value) return
    const latest = tasks.find((t) => t.id === dialogTask.value?.id)
    if (!latest || !canEditTodo(latest)) {
      dialogTask.value = undefined
      notice.value = '任务已变更，仅可编辑本人未完成任务的个人待办。'
    }
  },
)
const todoText = ref('')
const dueDate = ref('')
const dialogError = ref('')
const submitting = ref(false)
const removingTaskId = ref<number>()

const statusLabels: Record<Schemas['TaskStatus'], string> = {
  UNCONFIRMED: '待认领',
  ASSIGNED: '已分配',
  COMPLETED: '已完成',
}

const visibleTasks = computed(() =>
  mineOnly.value ? props.tasks.filter((task) => isCurrentOwner(task)) : props.tasks,
)

function isCurrentOwner(task: Task): boolean {
  return task.owner?.id != null && task.owner.id === auth.user?.id
}

function canEditTodo(task: Task): boolean {
  return (
    isCurrentOwner(task) &&
    task.status !== 'COMPLETED' &&
    (!task.personalTodo ||
      (task.personalTodo.userId === auth.user?.id && task.personalTodo.taskId === task.id))
  )
}

function taskSources(task: Task): SourceMessageRef[] {
  return task.sourceMessageIds
    .map((id) => props.sources.find((source) => source.id === id))
    .filter((source): source is SourceMessageRef => source !== undefined)
}

function openTodo(task: Task) {
  if (!canEditTodo(task) || removingTaskId.value !== undefined) return
  const active = document.activeElement
  returnFocus.value = active instanceof HTMLElement ? active : undefined
  notice.value = ''
  const current = task.personalTodo
  dialogTask.value = task
  todoText.value = current?.text ?? task.text
  dueDate.value = current?.dueDate ?? ''
  dialogError.value = ''
  submitting.value = false
}

function closeDialog() {
  if (submitting.value) return
  dialog.value?.close?.()
  dialogTask.value = undefined
  dialogError.value = ''
  restoreFocus()
}

function restoreFocus() {
  const target = returnFocus.value
  returnFocus.value = undefined
  if (target?.isConnected) target.focus()
}

function forbiddenTodoMessage(error: unknown): string {
  if (error instanceof ApiError && error.status === 403) {
    emit('changed')
    return '仅可为负责人是本人且未完成的任务添加个人待办'
  }
  return '保存失败，请稍后重试'
}

async function saveTodo() {
  const task = dialogTask.value
  if (!task || submitting.value) return
  const text = todoText.value.trim()
  if (!text) {
    dialogError.value = '请填写待办事项'
    return
  }
  if (text.length > 80) {
    dialogError.value = '待办事项不能超过 80 字'
    return
  }
  if (dueDate.value && !isCalendarDate(dueDate.value)) {
    dialogError.value = '请输入有效的期限日期'
    return
  }

  submitting.value = true
  dialogError.value = ''
  try {
    await upsertPersonalTodo(auth.token, task.id, {
      text,
      dueDate: dueDate.value || null,
    })
    notice.value = '已保存个人待办'
    emit('changed')
    dialog.value?.close?.()
    dialogTask.value = undefined
    restoreFocus()
  } catch (error) {
    dialogError.value = forbiddenTodoMessage(error)
  } finally {
    submitting.value = false
  }
}

async function removeTodo() {
  const task = dialogTask.value
  if (!task || submitting.value || !task.personalTodo) return
  submitting.value = true
  dialogError.value = ''
  try {
    await deletePersonalTodo(auth.token, task.id)
    notice.value = '已移除个人待办'
    emit('changed')
    dialog.value?.close?.()
    dialogTask.value = undefined
    restoreFocus()
  } catch (error) {
    dialogError.value = forbiddenTodoMessage(error).replace('保存失败', '移除失败')
  } finally {
    submitting.value = false
  }
}

async function removeExistingTodo(task: Task) {
  if (!canEditTodo(task) || !task.personalTodo || removingTaskId.value !== undefined) return
  const active = document.activeElement
  returnFocus.value = active instanceof HTMLElement ? active : undefined
  removingTaskId.value = task.id
  try {
    await deletePersonalTodo(auth.token, task.id)
    notice.value = '已移除个人待办'
    emit('changed')
  } catch (error) {
    dialogTask.value = task
    todoText.value = task.personalTodo.text
    dueDate.value = task.personalTodo.dueDate ?? ''
    dialogError.value = forbiddenTodoMessage(error).replace('保存失败', '移除失败')
  } finally {
    removingTaskId.value = undefined
  }
}
</script>

<template>
  <section class="tasks" aria-label="任务与待办">
    <header class="tasks-header">
      <div>
        <h2>任务与待办</h2>
        <span class="count">{{ props.tasks.length }}</span>
      </div>
      <label class="mine-toggle">
        <input v-model="mineOnly" type="checkbox" data-action="mine-filter" />
        <span>只看我的任务</span>
      </label>
    </header>

    <p v-if="notice" role="status" class="hint">{{ notice }}</p>
    <div v-if="visibleTasks.length" class="task-list">
      <article
        v-for="task in visibleTasks"
        :key="task.id"
        class="task-row"
        :class="{ completed: task.status === 'COMPLETED', matched: targetIds?.includes(task.id) || targetId === task.id }"
        :data-task-id="task.id"
        :aria-current="(targetIds?.includes(task.id) || targetId === task.id) ? 'true' : undefined"
      >
        <div class="task-topline">
          <span class="owner">{{ task.owner?.name ?? '待认领' }}</span>
          <span class="status" :data-status="task.status">{{ statusLabels[task.status] }}</span>
          <code>{{ task.code }}</code>
          <span v-if="task.dueText" class="due">期限 {{ task.dueText }}</span>
          <span class="source-list" aria-label="来源消息">
            <button
              v-for="source in taskSources(task)"
              :key="source.id"
              type="button"
              class="source"
              :data-source-id="source.id"
              :title="source.code"
              @click="emit('source', source.id)"
            >
              {{ source.code }}
            </button>
          </span>
        </div>
        <p class="task-text">{{ task.text }}</p>

        <div
          v-if="
            task.personalTodo &&
            task.personalTodo.userId === auth.user?.id &&
            task.personalTodo.taskId === task.id
          "
          class="personal-todo"
        >
          <span class="todo-label">个人待办</span>
          <span class="todo-copy">{{ task.personalTodo.text }}</span>
          <span v-if="task.personalTodo.dueDate" class="todo-due">期限 {{ task.personalTodo.dueDate }}</span>
          <template v-if="canEditTodo(task)">
            <button type="button" data-action="edit-todo" class="todo-action" @click="openTodo(task)">
              编辑
            </button>
            <button
              type="button"
              data-action="remove-todo"
              class="todo-action danger"
              :disabled="removingTaskId === task.id"
              @click="removeExistingTodo(task)"
            >
              移除
            </button>
          </template>
        </div>
        <button
          v-else-if="canEditTodo(task)"
          type="button"
          class="add-todo"
          data-action="add-todo"
          @click="openTodo(task)"
        >
          加入个人待办
        </button>
      </article>
    </div>
    <div v-else class="task-empty" role="status">
      <template v-if="mineOnly">
        <strong>没有分配给你的任务</strong>
        <button type="button" class="todo-action" @click="mineOnly = false">查看全部任务</button>
      </template>
      <template v-else>
        <strong>暂无任务</strong>
        <span>可在对话中让 AI 助手创建任务（写入前需你确认）。</span>
      </template>
    </div>
  </section>

  <dialog
    ref="dialog"
    v-if="dialogTask"
    class="todo-dialog"
    role="dialog"
    aria-modal="true"
    aria-labelledby="todo-title"
    @cancel.prevent="closeDialog"
  >
    <header>
      <h2 id="todo-title">{{ dialogTask.personalTodo ? '编辑个人待办' : '加入个人待办' }}</h2>
      <button type="button" class="close" aria-label="关闭" :disabled="submitting" @click="closeDialog">
        ×
      </button>
    </header>
    <div class="todo-context">
      <small>关联任务 {{ dialogTask.code }} · 事件 {{ eventCode ?? dialogTask.eventId }}</small>
      <p>{{ dialogTask.text }}</p>
    </div>
    <label class="field">
      <span>事项</span>
      <textarea v-model="todoText" rows="2" maxlength="80" autofocus :disabled="submitting" />
      <small>{{ todoText.length }}/80</small>
    </label>
    <label class="field">
      <span>期限</span>
      <input v-model="dueDate" type="date" :disabled="submitting" />
    </label>
    <p class="hint">个人待办仅你可见，不会改变任务状态或分配。</p>
    <p v-if="dialogError" role="alert" class="dialog-error">{{ dialogError }}</p>
    <footer>
      <button
        v-if="dialogTask.personalTodo"
        type="button"
        class="todo-action danger"
        data-action="remove-todo"
        :disabled="submitting"
        @click="removeTodo"
      >
        {{ submitting ? '处理中…' : '移除待办' }}
      </button>
      <span />
      <button type="button" class="secondary" :disabled="submitting" @click="closeDialog">取消</button>
      <button type="button" class="primary" data-action="save-todo" :disabled="submitting" @click="saveTodo">
        {{ submitting ? '保存中…' : '保存' }}
      </button>
    </footer>
  </dialog>
</template>

<style scoped>
.tasks {
  padding: var(--space-16);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-semantic-card);
  background: var(--color-bg-card);
}
.task-row[aria-current='true'] {
  background: var(--color-brand-primary-soft);
  box-shadow: inset 3px 0 0 var(--color-brand-primary);
  padding-inline: var(--space-12);
}
.tasks-header,
.tasks-header > div,
.mine-toggle,
.task-topline,
.personal-todo,
.todo-dialog header,
.todo-dialog footer {
  display: flex;
  align-items: center;
}
.tasks-header {
  justify-content: space-between;
  gap: var(--space-12);
  margin-bottom: var(--space-12);
}
.tasks-header > div {
  gap: var(--space-8);
}
.tasks-header h2 {
  font-size: var(--font-size-16);
}
.count {
  min-width: 22px;
  padding: 2px 7px;
  color: var(--color-text-tertiary);
  background: var(--color-bg-tag-neutral);
  border-radius: var(--radius-pill);
  font-size: var(--font-size-12);
  text-align: center;
}
.mine-toggle {
  gap: var(--space-6);
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
.task-list {
  display: grid;
  gap: var(--space-10);
}
.task-row {
  padding: var(--space-12);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-lg);
}
.task-row.completed {
  color: var(--color-text-tertiary);
}
.task-topline {
  flex-wrap: wrap;
  gap: var(--space-6) var(--space-8);
  font-size: var(--font-size-12-5);
}
.owner {
  font-weight: 600;
  color: var(--color-text-primary);
}
.completed .owner {
  color: inherit;
}
.status,
.todo-label {
  padding: 3px 7px;
  border-radius: var(--radius-xs);
  color: var(--color-status-info-base);
  background: var(--color-status-info-soft);
  font-size: var(--font-size-11-5);
}
.status[data-status='UNCONFIRMED'] {
  color: var(--color-status-warn-base);
  background: var(--color-status-warn-soft);
}
.status[data-status='COMPLETED'] {
  color: var(--color-status-ok-base);
  background: var(--color-status-ok-soft);
}
code {
  color: var(--type-code-color);
  font-family: var(--type-code-font-family);
  font-size: var(--type-code-font-size);
}
.due,
.todo-due {
  color: var(--color-text-tertiary);
}
.source-list {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
}
.source {
  padding: 2px 6px;
  color: var(--color-text-on-primary-soft);
  background: var(--color-bg-cite);
  border: 1px solid var(--color-border-cite);
  border-radius: var(--radius-semantic-cite);
  font-size: var(--font-size-11-5);
}
.source:hover {
  background: var(--color-brand-primary-soft);
}
.task-text {
  margin-top: var(--space-8);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: var(--font-line-height-relaxed);
}
.personal-todo {
  flex-wrap: wrap;
  gap: var(--space-8);
  margin-top: var(--space-10);
  padding: var(--space-8) var(--space-10);
  background: var(--color-bg-subtle);
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-13);
}
.todo-copy {
  color: var(--color-text-secondary);
}
.todo-due {
  margin-left: auto;
}
.todo-action,
.add-todo {
  color: var(--color-text-link);
  font-size: var(--font-size-12-5);
}
.todo-action:hover,
.add-todo:hover {
  text-decoration: underline;
}
.todo-action.danger {
  color: var(--color-status-danger-base);
}
.add-todo {
  margin-top: var(--space-10);
}
.task-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-8);
  padding: var(--space-24);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-13);
  text-align: center;
}
.task-empty strong {
  color: var(--color-text-primary);
}
.todo-dialog::backdrop {
  background: var(--color-overlay-mask);
}
.todo-dialog {
  width: min(var(--size-modal-sm), calc(100vw - 40px));
  border: 0;
  margin: auto;
  color: var(--color-text-primary);
  padding: var(--space-18);
  border-radius: var(--radius-semantic-modal);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-modal);
}
.todo-dialog header {
  justify-content: space-between;
  margin-bottom: var(--space-14);
}
.todo-dialog h2 {
  font-size: var(--font-size-18);
}
.close {
  width: var(--size-icon-button-modal-min);
  height: var(--size-icon-button-modal-min);
  font-size: var(--font-size-22);
  color: var(--color-text-tertiary);
}
.todo-context {
  padding: var(--space-10);
  margin-bottom: var(--space-14);
  background: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}
.todo-context small,
.hint,
.field small {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.todo-context p {
  margin-top: var(--space-4);
  line-height: var(--font-line-height-relaxed);
}
.field {
  display: grid;
  gap: var(--space-6);
  margin-bottom: var(--space-12);
  font-size: var(--font-size-13);
  font-weight: 600;
}
.field textarea,
.field input {
  width: 100%;
  padding: var(--space-8) var(--space-10);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-sm);
  background: var(--color-bg-input);
}
.field textarea {
  min-height: 70px;
  resize: vertical;
}
.field small {
  justify-self: end;
  font-weight: 400;
}
.hint {
  margin-bottom: var(--space-10);
}
.dialog-error {
  margin-bottom: var(--space-10);
  padding: var(--space-8) var(--space-10);
  color: var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-12-5);
}
.todo-dialog footer {
  justify-content: flex-end;
  gap: var(--space-8);
  margin-top: var(--space-16);
}
.todo-dialog footer > span {
  flex: 1;
}
.secondary,
.primary {
  min-height: var(--size-button-md);
}
@media (max-width: 767px) {
  .todo-due {
    margin-left: 0;
  }
}
</style>
