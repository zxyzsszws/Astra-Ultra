<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ApiError } from '../api/client'
import {
  createSkill,
  skillToolDefinitions,
  skillsApi,
  toggleSkill,
  updateSkill,
  type Skill,
  type SkillUpsertRequest,
  type ToolName,
} from '../api/skills'
import AppIcon from '../components/AppIcon.vue'
import { useAuth } from '../stores/auth'

type EditorField = 'name' | 'description' | 'promptTemplate' | 'allowedTools'
type DialogKind = 'editor' | 'confirm'
type DialogMode = 'create' | 'edit'

type EditorForm = {
  name: string
  description: string
  promptTemplate: string
  allowedTools: ToolName[]
  enabled: boolean
}

type EditorErrors = Partial<Record<EditorField, string>>

const auth = useAuth()
const skills = ref<Skill[]>([])
const search = ref('')
const loading = ref(false)
const loadError = ref('')
const editorOpen = ref(false)
const editorMode = ref<DialogMode>('create')
const editorSkillId = ref<number>()
const editorDialog = ref<HTMLElement>()
const confirmDialog = ref<HTMLElement>()
const editorServerError = ref('')
const confirmSkill = ref<Skill>()
const confirmError = ref('')
const submitting = ref(false)
const confirmBusy = ref(false)
const toggleBusyId = ref<number>()
const notice = ref('')
const noticeKind = ref<'success' | 'error'>('success')
const previousFocus = ref<HTMLElement>()

const form = reactive<EditorForm>(emptyForm())
const errors = reactive<EditorErrors>({})
let noticeTimer: ReturnType<typeof setTimeout> | undefined

const editorTitle = computed(() => (editorMode.value === 'create' ? '新建 Skill' : '编辑 Skill'))
const enabledCount = computed(() => skills.value.filter((skill) => skill.enabled).length)
const disabledCount = computed(() => skills.value.length - enabledCount.value)
const normalizedSearch = computed(() => search.value.trim().toLocaleLowerCase())
const filteredSkills = computed(() => {
  const keyword = normalizedSearch.value
  if (!keyword) return skills.value

  return skills.value.filter((skill) => {
    const haystack = [skill.name, skill.description, ...skill.allowedTools].join(' ').toLocaleLowerCase()
    return haystack.includes(keyword)
  })
})

function emptyForm(): EditorForm {
  return {
    name: '',
    description: '',
    promptTemplate: '',
    allowedTools: [],
    enabled: true,
  }
}

function resetErrors() {
  for (const key of Object.keys(errors) as EditorField[]) delete errors[key]
}

function resetForm(value?: Skill) {
  const next = value
    ? {
        name: value.name,
        description: value.description,
        promptTemplate: value.promptTemplate,
        allowedTools: [...value.allowedTools],
        enabled: value.enabled,
      }
    : emptyForm()
  Object.assign(form, next)
  resetErrors()
  editorServerError.value = ''
}

function errorMessage(error: unknown, action: 'load' | 'save' | 'toggle'): string {
  if (error instanceof ApiError) {
    if (error.status === 403) return '无权管理 Skill。'
    if (error.status === 409 && action === 'save') return '已存在同名 Skill，请更换名称。'
    if (error.status === 400 && action === 'save') return '保存失败，请检查填写内容。'
  }
  if (action === 'load') return 'Skill 列表加载失败，请稍后重试。'
  if (action === 'toggle') return '状态更新失败，请稍后重试。'
  return '保存失败，请稍后重试。'
}

async function loadSkills() {
  loading.value = true
  loadError.value = ''
  try {
    skills.value = await skillsApi.listSkills(auth.token)
  } catch (error) {
    loadError.value = errorMessage(error, 'load')
  } finally {
    loading.value = false
  }
}

function showNotice(message: string, kind: 'success' | 'error' = 'success') {
  if (noticeTimer) clearTimeout(noticeTimer)
  notice.value = message
  noticeKind.value = kind
  noticeTimer = setTimeout(() => {
    notice.value = ''
    noticeTimer = undefined
  }, 2800)
}

function rememberFocus() {
  previousFocus.value = document.activeElement instanceof HTMLElement ? document.activeElement : undefined
}

function restoreFocus() {
  const target = previousFocus.value
  previousFocus.value = undefined
  nextTick(() => target?.focus())
}

function dialogFocusables(shell: HTMLElement): HTMLElement[] {
  return Array.from(
    shell.querySelectorAll<HTMLElement>(
      'button:not(:disabled), input:not(:disabled), textarea:not(:disabled), [tabindex]:not([tabindex="-1"])',
    ),
  ).filter((element) => !element.hasAttribute('hidden') && element.getAttribute('aria-hidden') !== 'true')
}

function focusDialog(kind: DialogKind) {
  nextTick(() => {
    const shell = kind === 'editor' ? editorDialog.value : confirmDialog.value
    if (!shell) return
    const target = shell.querySelector<HTMLElement>('[data-dialog-autofocus]') ?? dialogFocusables(shell)[0]
    target?.focus()
  })
}

function trapDialogFocus(event: KeyboardEvent, kind: DialogKind) {
  if (event.key === 'Escape') {
    event.preventDefault()
    if (kind === 'editor') closeEditor()
    else closeConfirm()
    return
  }
  if (event.key !== 'Tab') return

  const shell = kind === 'editor' ? editorDialog.value : confirmDialog.value
  if (!shell) return
  const focusables = dialogFocusables(shell)
  if (!focusables.length) {
    event.preventDefault()
    shell.focus()
    return
  }
  const first = focusables[0]
  const last = focusables[focusables.length - 1]
  if (event.shiftKey && document.activeElement === first) {
    event.preventDefault()
    last.focus()
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault()
    first.focus()
  }
}

function openCreate() {
  if (submitting.value) return
  rememberFocus()
  editorMode.value = 'create'
  editorSkillId.value = undefined
  resetForm()
  editorOpen.value = true
  focusDialog('editor')
}

function openEdit(skill: Skill) {
  if (submitting.value || toggleBusyId.value !== undefined) return
  rememberFocus()
  editorMode.value = 'edit'
  editorSkillId.value = skill.id
  resetForm(skill)
  editorOpen.value = true
  focusDialog('editor')
}

function closeEditor() {
  if (submitting.value) return
  editorOpen.value = false
  editorServerError.value = ''
  resetErrors()
  restoreFocus()
}

function openDisableConfirm(skill: Skill) {
  if (toggleBusyId.value !== undefined || confirmBusy.value) return
  rememberFocus()
  confirmSkill.value = skill
  confirmError.value = ''
  focusDialog('confirm')
}

function closeConfirm() {
  if (confirmBusy.value) return
  confirmSkill.value = undefined
  confirmError.value = ''
  restoreFocus()
}

function validateField(field: EditorField) {
  delete errors[field]
  if (field === 'name') {
    const value = form.name.trim()
    if (!value) errors.name = '请输入 Skill 名称'
    else if (value.length < 2) errors.name = '名称至少 2 个字'
    else if (value.length > 20) errors.name = '名称不能超过 20 个字'
  } else if (field === 'description') {
    const value = form.description.trim()
    if (!value) errors.description = '请输入 Skill 说明'
    else if (value.length > 100) errors.description = '说明不能超过 100 个字'
  } else if (field === 'promptTemplate') {
    if (!form.promptTemplate.trim()) errors.promptTemplate = '请输入系统提示词模板'
    else if (form.promptTemplate.length > 4000) errors.promptTemplate = '模板不能超过 4000 个字'
  } else if (!form.allowedTools.length) {
    errors.allowedTools = '请至少选择 1 个 Tool'
  }
}

function validateEditor(): boolean {
  resetErrors()
  validateField('name')
  validateField('description')
  validateField('promptTemplate')
  validateField('allowedTools')
  const firstError = (['name', 'description', 'promptTemplate', 'allowedTools'] as EditorField[]).find(
    (field) => errors[field],
  )
  if (firstError) {
    nextTick(() => document.getElementById(`skill-${firstError}`)?.focus())
    return false
  }
  return true
}

function replaceSkill(skill: Skill) {
  const index = skills.value.findIndex((item) => item.id === skill.id)
  if (index < 0) skills.value = [skill, ...skills.value]
  else skills.value.splice(index, 1, skill)
}

function payloadFromForm(): SkillUpsertRequest {
  return {
    name: form.name.trim(),
    description: form.description.trim(),
    promptTemplate: form.promptTemplate.trim(),
    allowedTools: [...form.allowedTools],
    enabled: form.enabled,
  }
}

async function saveEditor() {
  if (submitting.value || !validateEditor()) return
  submitting.value = true
  editorServerError.value = ''
  const payload = payloadFromForm()
  try {
    const saved =
      editorMode.value === 'create'
        ? await createSkill(auth.token, payload)
        : await updateSkill(auth.token, editorSkillId.value as number, payload)
    replaceSkill(saved)
    const message = editorMode.value === 'create' ? '已创建 Skill' : '已保存 Skill'
    submitting.value = false
    closeEditor()
    showNotice(message)
  } catch (error) {
    editorServerError.value = errorMessage(error, 'save')
  } finally {
    submitting.value = false
  }
}

async function enableSkill(skill: Skill) {
  if (toggleBusyId.value !== undefined || confirmBusy.value) return
  toggleBusyId.value = skill.id
  try {
    const updated = await toggleSkill(auth.token, skill.id, true)
    replaceSkill(updated)
    showNotice(`已启用 ${updated.name}`)
  } catch (error) {
    showNotice(errorMessage(error, 'toggle'), 'error')
  } finally {
    toggleBusyId.value = undefined
  }
}

async function confirmDisable() {
  const skill = confirmSkill.value
  if (!skill || confirmBusy.value || toggleBusyId.value !== undefined) return
  confirmBusy.value = true
  confirmError.value = ''
  try {
    const updated = await toggleSkill(auth.token, skill.id, false)
    replaceSkill(updated)
    confirmBusy.value = false
    closeConfirm()
    showNotice(`已停用 ${updated.name}`)
  } catch (error) {
    confirmError.value = errorMessage(error, 'toggle')
  } finally {
    confirmBusy.value = false
  }
}

function toggle(skill: Skill) {
  if (skill.enabled) openDisableConfirm(skill)
  else void enableSkill(skill)
}

function formatUpdatedAt(value: string): string {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '更新时间未知'
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  const hours = String(date.getHours()).padStart(2, '0')
  const minutes = String(date.getMinutes()).padStart(2, '0')
  return `${month}-${day} ${hours}:${minutes}`
}

onMounted(() => void loadSkills())

onBeforeUnmount(() => {
  if (noticeTimer) clearTimeout(noticeTimer)
})
</script>

<template>
  <section class="skills-view" aria-labelledby="skills-heading">
    <header class="page-head">
      <div>
        <h1 id="skills-heading">Skill 管理</h1>
        <p>维护 AI 助手的预设技能：名称、说明、系统提示词模板与可用 Tool 白名单。停用的 Skill 不会被 AI 助手调用。</p>
        <p class="meta" data-testid="skill-summary">
          共 <strong>{{ skills.length }}</strong> 个 Skill · 已启用 <strong>{{ enabledCount }}</strong> · 已停用
          <strong>{{ disabledCount }}</strong>
        </p>
      </div>
      <button type="button" class="primary create-button" data-action="create-skill" @click="openCreate">
        <span aria-hidden="true">＋</span>
        新建 Skill
      </button>
    </header>

    <p v-if="notice" class="notice" :class="noticeKind" :role="noticeKind === 'error' ? 'alert' : 'status'">
      {{ notice }}
    </p>

    <section class="list-card" aria-label="Skill 列表">
      <div class="list-toolbar">
        <label class="search-field">
          <AppIcon name="search" aria-hidden="true" />
          <span class="sr-only">搜索 Skill</span>
          <input v-model="search" type="search" placeholder="搜索名称、说明或 Tool" data-testid="skills-search" />
        </label>
        <span class="list-count">显示 {{ filteredSkills.length }} / {{ skills.length }} 个 Skill</span>
      </div>

      <div v-if="loading" class="skill-list" aria-busy="true" aria-label="正在加载 Skill">
        <article v-for="index in 2" :key="index" class="skill-card skeleton-card" aria-hidden="true">
          <span class="skeleton-line wide" />
          <span class="skeleton-line medium" />
          <span class="skeleton-line narrow" />
        </article>
      </div>

      <div v-else-if="loadError" class="state-card" role="alert">
        <AppIcon name="alert" aria-hidden="true" />
        <strong>Skill 列表加载失败</strong>
        <p>{{ loadError }}</p>
        <button type="button" class="secondary" data-action="retry-skills" @click="loadSkills">
          <AppIcon name="refresh" aria-hidden="true" />
          重试
        </button>
      </div>

      <div v-else-if="!skills.length" class="state-card" role="status">
        <AppIcon name="puzzle" aria-hidden="true" />
        <strong>还没有 Skill</strong>
        <p>新建一个 Skill，指定提示词模板与可用 Tool，业务用户即可在 AI 助手中使用。</p>
        <button type="button" class="primary" data-action="empty-create-skill" @click="openCreate">新建 Skill</button>
      </div>

      <div v-else-if="!filteredSkills.length" class="state-card" role="status">
        <AppIcon name="search" aria-hidden="true" />
        <strong>没有匹配的 Skill</strong>
        <p>没有找到包含「{{ search.trim() }}」的 Skill，请调整关键词后重试。</p>
        <button type="button" class="secondary" data-action="clear-skill-search" @click="search = ''">清空搜索</button>
      </div>

      <div v-else class="skill-list">
        <article
          v-for="skill in filteredSkills"
          :key="skill.id"
          class="skill-card"
          :class="{ disabled: !skill.enabled }"
          :data-skill-id="skill.id"
        >
          <header class="skill-card-head">
            <div class="skill-title-line">
              <h2 :title="skill.name">{{ skill.name }}</h2>
              <span class="status-tag" :class="skill.enabled ? 'enabled' : 'disabled'">
                {{ skill.enabled ? '启用' : '已停用' }}
              </span>
            </div>
            <span class="updated-meta">更新于 {{ formatUpdatedAt(skill.updatedAt) }} · {{ skill.createdBy?.name ?? '系统' }}</span>
          </header>

          <p class="skill-description" :title="skill.description">{{ skill.description || '暂无说明' }}</p>

          <div v-if="skill.allowedTools.length" class="tools-row">
            <span class="tools-label">可用 Tool</span>
            <ul>
              <li v-for="tool in skill.allowedTools" :key="tool" class="tool-chip" :title="tool">
                {{ tool }}
              </li>
            </ul>
          </div>

          <footer class="skill-card-actions">
            <button
              type="button"
              class="ghost-button"
              data-action="edit-skill"
              :data-skill-id="skill.id"
              :disabled="submitting || toggleBusyId !== undefined || confirmBusy"
              @click="openEdit(skill)"
            >
              编辑
            </button>
            <button
              type="button"
              :class="skill.enabled ? 'ghost-button danger-button' : 'soft-button'"
              data-action="toggle-skill"
              :data-skill-id="skill.id"
              :disabled="toggleBusyId === skill.id || confirmBusy"
              :aria-label="skill.enabled ? `停用 ${skill.name}` : `启用 ${skill.name}`"
              @click="toggle(skill)"
            >
              <span v-if="toggleBusyId === skill.id" class="spinner" aria-hidden="true" />
              {{ toggleBusyId === skill.id ? (skill.enabled ? '停用中…' : '启用中…') : skill.enabled ? '停用' : '启用' }}
            </button>
          </footer>
        </article>
      </div>

      <p class="list-footnote">Skill 只决定 AI 可使用的 Tool 范围与提示词模板，不改变服务端权限校验；业务用户始终只能访问自己有权查看的数据。</p>
    </section>
  </section>

  <div v-if="editorOpen" class="modal-layer" data-modal="skill-editor" @click.self="closeEditor">
    <section
      ref="editorDialog"
      class="dialog-card editor-dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="skill-editor-title"
      tabindex="-1"
      @keydown="trapDialogFocus($event, 'editor')"
    >
      <header class="dialog-head">
        <h2 id="skill-editor-title">{{ editorTitle }}</h2>
        <button type="button" class="close-button" aria-label="关闭" :disabled="submitting" @click="closeEditor">×</button>
      </header>

      <form novalidate @submit.prevent="saveEditor">
        <div class="dialog-body">
          <p v-if="editorServerError" class="server-error" role="alert" data-testid="editor-server-error">
            {{ editorServerError }}
          </p>

          <label class="field" :class="{ invalid: errors.name }">
            <span>名称 <b>*</b><em>{{ form.name.length }}/20</em></span>
            <input
              id="skill-name"
              v-model="form.name"
              data-field="name"
              data-dialog-autofocus
              type="text"
              maxlength="20"
              autocomplete="off"
              :aria-invalid="Boolean(errors.name)"
              :aria-describedby="errors.name ? 'skill-name-error' : undefined"
              @blur="validateField('name')"
            />
            <small v-if="errors.name" id="skill-name-error" class="field-error">{{ errors.name }}</small>
          </label>

          <label class="field" :class="{ invalid: errors.description }">
            <span>说明 <b>*</b><em>{{ form.description.length }}/100</em></span>
            <textarea
              id="skill-description"
              v-model="form.description"
              data-field="description"
              rows="2"
              maxlength="100"
              :aria-invalid="Boolean(errors.description)"
              :aria-describedby="errors.description ? 'skill-description-error' : undefined"
              @blur="validateField('description')"
            />
            <small v-if="errors.description" id="skill-description-error" class="field-error">{{ errors.description }}</small>
          </label>

          <label class="field" :class="{ invalid: errors.promptTemplate }">
            <span>系统提示词模板 <b>*</b><em>{{ form.promptTemplate.length }}/4000</em></span>
            <textarea
              id="skill-promptTemplate"
              v-model="form.promptTemplate"
              data-field="promptTemplate"
              rows="8"
              maxlength="4000"
              placeholder="定义该 Skill 的角色、任务与输出要求，例如：你是事件协同助理，请依据工具返回的内容……"
              :aria-invalid="Boolean(errors.promptTemplate)"
              :aria-describedby="errors.promptTemplate ? 'skill-prompt-error' : 'skill-prompt-hint'"
              @blur="validateField('promptTemplate')"
            />
            <small id="skill-prompt-hint" class="field-hint">模板只描述通用规则与输出要求，不要写入具体用户数据或密钥；模型是否可调用工具由下方白名单决定。</small>
            <small v-if="errors.promptTemplate" id="skill-prompt-error" class="field-error">{{ errors.promptTemplate }}</small>
          </label>

          <fieldset class="tool-fieldset" :class="{ invalid: errors.allowedTools }" :aria-describedby="errors.allowedTools ? 'skill-tools-error' : undefined">
            <legend>允许使用的 Tool <b>*</b></legend>
            <div class="tool-options">
              <label v-for="tool in skillToolDefinitions" :key="tool.name" class="tool-option">
                <input v-model="form.allowedTools" type="checkbox" :value="tool.name" />
                <span class="tool-option-copy">
                  <span class="tool-option-title"><strong>{{ tool.label }}</strong><code>{{ tool.name }}</code><small :class="tool.kind.startsWith('写入') ? 'warn' : 'info'">{{ tool.kind }}</small></span>
                  <span class="tool-option-description">{{ tool.description }}</span>
                </span>
              </label>
            </div>
            <small v-if="errors.allowedTools" id="skill-tools-error" class="field-error">{{ errors.allowedTools }}</small>
          </fieldset>

          <label class="switch-field">
            <input v-model="form.enabled" type="checkbox" role="switch" />
            <span>
              <strong>启用状态</strong>
              <small>启用后业务用户可在 AI 助手中使用此 Skill</small>
            </span>
          </label>
          <p class="write-tool-hint">写入类 Tool 执行前始终由用户确认，Skill 不能跳过确认。</p>
        </div>

        <footer class="dialog-footer">
          <button type="button" class="secondary" data-dialog-autofocus :disabled="submitting" @click="closeEditor">取消</button>
          <button type="submit" class="primary" data-action="save-skill" :disabled="submitting">
            <span v-if="submitting" class="spinner" aria-hidden="true" />
            {{ submitting ? '保存中…' : '保存' }}
          </button>
        </footer>
      </form>
    </section>
  </div>

  <div v-if="confirmSkill" class="modal-layer" data-modal="skill-confirm" @click.self="closeConfirm">
    <section
      ref="confirmDialog"
      class="dialog-card confirm-dialog"
      role="dialog"
      aria-modal="true"
      aria-labelledby="skill-confirm-title"
      tabindex="-1"
      @keydown="trapDialogFocus($event, 'confirm')"
    >
      <header class="dialog-head">
        <h2 id="skill-confirm-title">停用 Skill「{{ confirmSkill.name }}」？</h2>
        <button type="button" class="close-button" aria-label="关闭" :disabled="confirmBusy" @click="closeConfirm">×</button>
      </header>
      <p class="confirm-copy">停用后，AI 助手将不再调用此 Skill，直到重新启用。</p>
      <p v-if="confirmError" class="server-error" role="alert" data-testid="confirm-server-error">{{ confirmError }}</p>
      <footer class="dialog-footer">
        <button type="button" class="secondary" data-dialog-autofocus :disabled="confirmBusy" @click="closeConfirm">取消</button>
        <button type="button" class="danger-button-solid" data-action="confirm-disable" :disabled="confirmBusy" @click="confirmDisable">
          <span v-if="confirmBusy" class="spinner" aria-hidden="true" />
          {{ confirmBusy ? '停用中…' : '确认停用' }}
        </button>
      </footer>
    </section>
  </div>
</template>

<style scoped>
.skills-view {
  max-width: var(--layout-form-max);
  padding: 0;
}
.page-head,
.skill-card-head,
.list-toolbar,
.skill-card-actions,
.dialog-head,
.dialog-footer,
.switch-field,
.tool-option-title {
  display: flex;
  align-items: center;
}
.page-head {
  justify-content: space-between;
  gap: var(--space-16);
  margin-bottom: var(--space-12);
}
.page-head h1 {
  font-size: var(--font-size-19);
  line-height: var(--font-line-height-tight);
}
.page-head p {
  max-width: 760px;
  margin-top: var(--space-6);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12-5);
  line-height: var(--font-line-height-relaxed);
}
.page-head .meta {
  color: var(--color-text-secondary);
}
.meta strong {
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-primary);
}
.create-button {
  flex: 0 0 auto;
  gap: var(--space-6);
}
.notice,
.server-error {
  margin-bottom: var(--space-12);
  padding: var(--space-8) var(--space-10);
  border: 1px solid var(--color-status-ok-border);
  border-radius: var(--radius-xs);
  background: var(--color-status-ok-soft);
  color: var(--color-status-ok-base);
  font-size: var(--font-size-12-5);
  line-height: var(--font-line-height-normal);
}
.notice.error,
.server-error {
  border-color: var(--color-status-danger-border);
  background: var(--color-status-danger-soft);
  color: var(--color-status-danger-base);
}
.list-card {
  padding: var(--layout-admin-card-pad);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-semantic-admin-card);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-xs);
}
.list-toolbar {
  justify-content: space-between;
  gap: var(--space-12);
  padding-bottom: var(--space-14);
  border-bottom: 1px solid var(--color-border-subtle);
}
.search-field {
  display: flex;
  align-items: center;
  width: min(420px, 100%);
  height: var(--size-search-height-lg);
  gap: var(--space-8);
  padding: 0 var(--space-10);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-semantic-search);
  background: var(--color-bg-input);
  color: var(--color-text-tertiary);
}
.search-field:focus-within {
  border-color: var(--color-border-focus);
  box-shadow: 0 0 0 var(--size-focus-ring) var(--color-focus-ring);
}
.search-field svg {
  width: 15px;
  height: 15px;
}
.search-field input {
  min-width: 0;
  flex: 1;
  height: 100%;
  border: 0;
  outline: 0;
  box-shadow: none;
  background: transparent;
}
.list-count,
.updated-meta,
.list-footnote,
.field-hint,
.switch-field small,
.tool-option-description {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-relaxed);
}
.skill-list {
  display: grid;
  gap: var(--space-12);
  padding-top: var(--space-12);
}
.skill-card {
  padding: var(--space-16) var(--space-18);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-semantic-admin-card);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-xs);
  transition: background-color var(--motion-duration-fast), border-color var(--motion-duration-fast);
}
.skill-card.disabled {
  border-color: var(--color-border-subtle);
  background: var(--color-bg-input-subtle);
}
.skill-card.disabled h2,
.skill-card.disabled .skill-description {
  color: var(--color-text-tertiary);
}
.skill-card-head {
  justify-content: space-between;
  align-items: flex-start;
  gap: var(--space-12);
}
.skill-title-line {
  display: flex;
  min-width: 0;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-8);
}
.skill-title-line h2 {
  max-width: 100%;
  overflow: hidden;
  color: var(--color-text-primary);
  font-size: var(--font-size-15);
  font-weight: var(--font-weight-semibold);
  line-height: var(--font-line-height-snug);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.status-tag,
.tool-option-title small {
  display: inline-flex;
  align-items: center;
  min-height: var(--size-tag-height);
  padding: 0 var(--space-8);
  border-radius: var(--radius-pill);
  font-size: var(--font-size-11-5);
  line-height: 1;
  white-space: nowrap;
}
.status-tag.enabled {
  background: var(--tone-ok-bg);
  color: var(--tone-ok-fg);
}
.status-tag.disabled {
  background: var(--tone-muted-bg);
  color: var(--tone-muted-fg);
}
.updated-meta {
  flex: 0 0 auto;
  text-align: right;
  white-space: nowrap;
}
.skill-description {
  display: -webkit-box;
  overflow: hidden;
  margin-top: var(--space-10);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13);
  line-height: var(--font-line-height-relaxed);
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.tools-row {
  display: flex;
  align-items: flex-start;
  gap: var(--space-10);
  margin-top: var(--space-12);
}
.tools-label {
  flex: 0 0 auto;
  padding-top: 3px;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5);
}
.tools-row ul {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-6);
  margin: 0;
  padding: 0;
  list-style: none;
}
.tool-chip {
  padding: 2px var(--space-8);
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-xs);
  background: var(--color-bg-subtle);
  color: var(--color-text-secondary);
  font-family: var(--font-family-mono);
  font-size: var(--font-size-11-5);
  line-height: 1.35;
}
.skill-card-actions {
  justify-content: flex-end;
  gap: var(--space-8);
  margin-top: var(--space-12);
  padding-top: var(--space-10);
  border-top: 1px dashed var(--color-border-default);
}
.ghost-button,
.soft-button,
.danger-button-solid {
  min-height: var(--size-button-sm);
  padding: 0 var(--space-10);
  border-radius: var(--radius-semantic-button-sm);
  font-size: var(--font-size-12);
}
.ghost-button {
  color: var(--color-text-link);
}
.ghost-button:not(:disabled):hover {
  background: var(--color-brand-primary-soft);
}
.danger-button {
  color: var(--color-status-danger-base);
}
.danger-button:not(:disabled):hover {
  background: var(--color-status-danger-soft);
}
.soft-button {
  background: var(--color-brand-primary-soft);
  color: var(--color-brand-primary);
}
.soft-button:not(:disabled):hover {
  background: var(--color-brand-primary-soft-hover);
}
.danger-button-solid {
  background: var(--color-status-danger-solid);
  color: var(--color-text-inverse);
  box-shadow: var(--shadow-button-danger);
}
.danger-button-solid:not(:disabled):hover {
  background: var(--color-status-danger-solid-hover);
}
.list-footnote {
  margin-top: var(--space-10);
}
.state-card {
  display: flex;
  min-height: 210px;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: var(--space-8);
  padding: var(--space-24);
  color: var(--color-text-tertiary);
  text-align: center;
}
.state-card svg {
  width: var(--size-empty-icon);
  height: var(--size-empty-icon);
  padding: var(--space-12);
  border-radius: 50%;
  background: var(--color-brand-primary-soft);
  color: var(--color-brand-primary);
}
.state-card strong {
  color: var(--color-text-primary);
  font-size: var(--font-size-14);
}
.state-card p {
  max-width: 470px;
  font-size: var(--font-size-13);
  line-height: var(--font-line-height-loose);
}
.state-card .secondary,
.state-card .primary {
  margin-top: var(--space-4);
}
.skeleton-card {
  min-height: 164px;
}
.skeleton-line {
  display: block;
  height: 13px;
  margin-bottom: var(--space-12);
  border-radius: var(--radius-pill);
  background: var(--color-bg-skeleton);
}
.skeleton-line.wide { width: 42%; height: 18px; }
.skeleton-line.medium { width: 76%; }
.skeleton-line.narrow { width: 30%; margin-bottom: 0; }
.modal-layer {
  position: fixed;
  z-index: var(--z-index-modal);
  inset: 0;
  display: grid;
  place-items: center;
  padding: var(--space-20);
  background: var(--color-overlay-mask);
}
.dialog-card {
  width: min(var(--size-modal-md), 100%);
  max-height: min(90dvh, 860px);
  overflow: hidden;
  border: 0;
  border-radius: var(--radius-semantic-modal);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-modal);
  color: var(--color-text-primary);
}
.confirm-dialog {
  width: min(var(--size-modal-xs), 100%);
  padding: var(--space-18);
}
.dialog-head {
  justify-content: space-between;
  gap: var(--space-12);
  padding: var(--space-18) var(--space-18) var(--space-14);
  border-bottom: 1px solid var(--color-border-subtle);
}
.dialog-head h2 {
  font-size: var(--font-size-18);
  line-height: var(--font-line-height-snug);
}
.close-button {
  width: var(--size-icon-button-modal-min);
  height: var(--size-icon-button-modal-min);
  flex: 0 0 auto;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-22);
}
.close-button:not(:disabled):hover {
  background: var(--color-bg-hover);
}
.dialog-body {
  max-height: calc(min(90dvh, 860px) - 142px);
  overflow-y: auto;
  padding: var(--space-16) var(--space-18);
}
.field {
  display: grid;
  gap: var(--space-6);
  margin-bottom: var(--space-14);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13);
  font-weight: var(--font-weight-semibold);
}
.field > span,
.tool-fieldset legend {
  display: flex;
  align-items: baseline;
  gap: var(--space-4);
}
.field b,
.tool-fieldset b {
  color: var(--color-status-danger-base);
  font-weight: var(--font-weight-semibold);
}
.field em {
  margin-left: auto;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5);
  font-style: normal;
  font-weight: var(--font-weight-regular);
}
.field input,
.field textarea {
  width: 100%;
  padding: var(--space-8) var(--space-10);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-semantic-input);
  background: var(--color-bg-input);
  font-size: var(--font-size-13);
  line-height: var(--font-line-height-relaxed);
}
.field input {
  height: var(--size-input-height);
}
.field textarea {
  min-height: 70px;
  resize: vertical;
}
.field textarea#skill-promptTemplate {
  min-height: 168px;
  font-family: var(--font-family-sans);
}
.field.invalid input,
.field.invalid textarea,
.tool-fieldset.invalid {
  border-color: var(--color-status-danger-base);
}
.field-error {
  color: var(--color-status-danger-base);
  font-size: var(--font-size-12);
  font-weight: var(--font-weight-regular);
}
.field-hint {
  font-weight: var(--font-weight-regular);
}
.tool-fieldset {
  min-width: 0;
  margin: 0 0 var(--space-14);
  padding: 0;
  border: 0;
  color: var(--color-text-secondary);
  font-size: var(--font-size-13);
  font-weight: var(--font-weight-semibold);
}
.tool-fieldset legend {
  margin-bottom: var(--space-8);
}
.tool-options {
  display: grid;
  gap: var(--space-6);
}
.tool-option {
  display: flex;
  align-items: flex-start;
  gap: var(--space-10);
  padding: var(--space-8) var(--space-10);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-sm);
  background: var(--color-bg-subtle);
  cursor: pointer;
}
.tool-option:has(input:checked) {
  border-color: var(--color-brand-primary);
  background: var(--color-brand-primary-soft);
}
.tool-option input,
.switch-field input {
  width: 16px;
  height: 16px;
  flex: 0 0 auto;
  margin-top: 2px;
  accent-color: var(--color-brand-primary);
}
.tool-option-copy {
  min-width: 0;
  flex: 1;
}
.tool-option-title {
  flex-wrap: wrap;
  gap: var(--space-6);
  color: var(--color-text-primary);
  font-size: var(--font-size-13);
}
.tool-option-title code {
  color: var(--color-text-secondary);
  font-family: var(--font-family-mono);
  font-size: var(--font-size-12);
  font-weight: var(--font-weight-regular);
}
.tool-option-title small {
  min-height: 20px;
  padding: 0 var(--space-6);
  font-weight: var(--font-weight-medium);
}
.tool-option-title small.info {
  background: var(--tone-info-bg);
  color: var(--tone-info-fg);
}
.tool-option-title small.warn {
  background: var(--tone-warn-bg);
  color: var(--tone-warn-fg);
}
.tool-option-description {
  display: block;
  margin-top: 3px;
}
.switch-field {
  align-items: flex-start;
  gap: var(--space-10);
  margin-bottom: var(--space-8);
  cursor: pointer;
}
.switch-field span {
  display: grid;
  gap: 2px;
}
.switch-field strong {
  font-size: var(--font-size-13);
}
.write-tool-hint {
  margin: 0;
  padding: var(--space-8) var(--space-10);
  border-radius: var(--radius-xs);
  background: var(--color-bg-warn-tint);
  color: var(--color-status-warn-base);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-relaxed);
}
.dialog-footer {
  justify-content: flex-end;
  gap: var(--space-8);
  padding: var(--space-12) var(--space-18) var(--space-16);
  border-top: 1px solid var(--color-border-subtle);
}
.confirm-dialog .dialog-head {
  padding: 0 0 var(--space-14);
}
.confirm-copy {
  padding: var(--space-14) 0 var(--space-4);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13);
  line-height: var(--font-line-height-relaxed);
}
.confirm-dialog .dialog-footer {
  padding: var(--space-14) 0 0;
}
.spinner {
  display: inline-block;
  width: 14px;
  height: 14px;
  border: 2px solid currentColor;
  border-right-color: transparent;
  border-radius: 50%;
  animation: spin 700ms linear infinite;
}
.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  clip-path: inset(50%);
}
@keyframes spin {
  to { transform: rotate(360deg); }
}
@media (max-width: 768px) {
  .page-head,
  .list-toolbar,
  .skill-card-head {
    align-items: stretch;
    flex-direction: column;
  }
  .create-button {
    align-self: flex-start;
  }
  .search-field {
    width: 100%;
  }
  .updated-meta {
    text-align: left;
  }
}
@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
  .skill-card {
    transition: none;
  }
}
</style>
