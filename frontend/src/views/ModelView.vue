<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ApiError } from '../api/client'
import {
  modelApi,
  type ModelConfigTestResult,
  type ModelConfigUpdateRequest,
  type ModelConfigView,
} from '../api/model'
import AppIcon from '../components/AppIcon.vue'
import { useAuth } from '../stores/auth'

type NumberField = number | ''
type FormField = 'baseUrl' | 'model' | 'apiKey' | 'temperature' | 'maxTokens' | 'timeoutSeconds'

interface ModelForm {
  baseUrl: string
  model: string
  apiKeyInput: string
  temperature: NumberField
  maxTokens: NumberField
  timeoutSeconds: NumberField
}

interface SavedSnapshot {
  baseUrl: string
  model: string
  temperature: number
  maxTokens: number
  timeoutSeconds: number
  hasApiKey: boolean
  apiKeyMasked: string
  updatedAt: string
  updatedByName?: string | null
}

interface SafeTestResult {
  success: boolean
  latencyMs: number | null
  message: string
}

const auth = useAuth()
const emit = defineEmits<{ 'dirty-change': [dirty: boolean] }>()

const defaults: SavedSnapshot = {
  baseUrl: '',
  model: '',
  temperature: 0.3,
  maxTokens: 2048,
  timeoutSeconds: 55,
  hasApiKey: false,
  apiKeyMasked: '',
  updatedAt: '',
  updatedByName: null,
}

const form = reactive<ModelForm>({
  baseUrl: defaults.baseUrl,
  model: defaults.model,
  apiKeyInput: '',
  temperature: defaults.temperature,
  maxTokens: defaults.maxTokens,
  timeoutSeconds: defaults.timeoutSeconds,
})

const savedSnapshot = ref<SavedSnapshot>({ ...defaults })
const loaded = ref(false)
const loading = ref(false)
const loadError = ref('')
const hasApiKey = ref(false)
const apiKeyMasked = ref('')
const keyEditing = ref(true)
const showApiKey = ref(false)
const errors = reactive<Record<FormField, string>>({
  baseUrl: '',
  model: '',
  apiKey: '',
  temperature: '',
  maxTokens: '',
  timeoutSeconds: '',
})
const saveError = ref('')
const testResult = ref<SafeTestResult | null>(null)
const testing = ref(false)
const saving = ref(false)
const showSaveConfirm = ref(false)
const toast = ref('')
const baseUrlField = ref<HTMLInputElement | null>(null)
const modelField = ref<HTMLInputElement | null>(null)
const apiKeyField = ref<HTMLInputElement | null>(null)
const temperatureField = ref<HTMLInputElement | null>(null)
const maxTokensField = ref<HTMLInputElement | null>(null)
const timeoutField = ref<HTMLInputElement | null>(null)
const saveConfirmDialog = ref<HTMLElement | null>(null)
const saveConfirmPreviousFocus = ref<HTMLElement>()
let loadSequence = 0
let toastTimer: ReturnType<typeof setTimeout> | undefined

const isBusy = computed(() => loading.value || testing.value || saving.value)
const isDirty = computed(() => {
  if (!loaded.value) return false
  const snapshot = savedSnapshot.value
  return (
    form.baseUrl !== snapshot.baseUrl ||
    form.model !== snapshot.model ||
    form.temperature !== snapshot.temperature ||
    form.maxTokens !== snapshot.maxTokens ||
    form.timeoutSeconds !== snapshot.timeoutSeconds ||
    form.apiKeyInput.length > 0
  )
})

const displayMaskedKey = computed(() => {
  // Only trust a server value that visibly contains a mask. Never render a
  // value that could accidentally be an upstream plain-text key.
  return /^[A-Za-z0-9_-]{0,16}\*{4}[A-Za-z0-9_-]{0,8}$/.test(apiKeyMasked.value)
    ? apiKeyMasked.value
    : '已配置（已脱敏）'
})

const metaText = computed(() => {
  const snapshot = savedSnapshot.value
  if (!snapshot.hasApiKey) return '尚未配置'
  const updated = formatDateTime(snapshot.updatedAt)
  const by = snapshot.updatedByName ? ` · 更新人 ${snapshot.updatedByName}` : ''
  return `最近更新 ${updated}${by}`
})

const status = computed(() => {
  if (loading.value && !loaded.value) return { label: '加载中…', tone: 'muted' }
  if (testing.value) return { label: '测试中…', tone: 'info' }
  if (!hasApiKey.value) return { label: '未配置', tone: 'muted' }
  if (testResult.value?.success) {
    const latency = testResult.value.latencyMs == null ? '' : ` · ${testResult.value.latencyMs} ms`
    return { label: `连接正常${latency}`, tone: 'ok' }
  }
  if (testResult.value && !testResult.value.success) return { label: '连接失败', tone: 'danger' }
  return { label: '未测试', tone: 'muted' }
})

const statusClass = computed(() => `status-${status.value.tone}`)
const resultText = computed(() => {
  const result = testResult.value
  if (!result) return ''
  if (!result.success) return `连接失败：${result.message}`
  const latency = result.latencyMs == null ? '' : ` · 延迟 ${result.latencyMs} ms`
  return `连接成功 · 模型 ${form.model.trim()}${latency}`
})

function formatDateTime(value: string): string {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function clearErrors() {
  for (const field of Object.keys(errors) as FormField[]) errors[field] = ''
}

function clearConnectionResult() {
  testResult.value = null
}

function touchField(field: FormField) {
  errors[field] = ''
  saveError.value = ''
  toast.value = ''
  clearConnectionResult()
}

function safeApiError(error: unknown, fallback: string): string {
  if (!(error instanceof ApiError)) return fallback
  if (error.code === 'FORBIDDEN') return '当前账号无权查看模型配置。'
  if (error.code === 'UNAUTHORIZED' || error.code === 'TOKEN_EXPIRED') return '登录状态已过期，请重新登录。'
  if (error.code === 'VALIDATION_ERROR' || error.code === 'BAD_REQUEST') return '配置参数无效，请检查填写内容。'
  if (error.code === 'LLM_UPSTREAM_ERROR') return '无法连接到模型服务，请检查接口地址、模型名称与 API Key。'
  if (error.status === 0) return '网络异常，请稍后重试。'
  return fallback
}

function safeTestFailure(message: string): string {
  const normalized = message.toLowerCase()
  if (/401|403|unauthor|forbidden|auth|api[ _-]?key|token/.test(normalized)) return '鉴权失败，请检查 API Key。'
  if (/timeout|timed out|超时/.test(normalized)) return '请求超时。'
  if (/connect|network|dns|unreachable|连接|网络/.test(normalized)) return '无法连接到接口地址。'
  return '模型连通性测试失败。'
}

function numberValue(value: NumberField): number | undefined {
  if (value === '' || typeof value !== 'number' || !Number.isFinite(value)) return undefined
  return value
}

interface ValidatedForm {
  baseUrl: string
  model: string
  temperature: number
  maxTokens: number
  timeoutSeconds: number
}

function validate(): ValidatedForm | undefined {
  clearErrors()
  const baseUrl = form.baseUrl.trim()
  let validUrl = false
  try {
    const parsed = new URL(baseUrl)
    validUrl = (parsed.protocol === 'http:' || parsed.protocol === 'https:') && Boolean(parsed.hostname)
  } catch {
    validUrl = false
  }
  if (!validUrl) errors.baseUrl = '接口地址需以 http:// 或 https:// 开头'

  const model = form.model.trim()
  if (!model) errors.model = '请输入模型名称'

  if ((!hasApiKey.value || keyEditing.value) && !form.apiKeyInput.trim()) errors.apiKey = '请输入 API Key'

  const temperature = numberValue(form.temperature)
  if (temperature === undefined || temperature < 0 || temperature > 2)
    errors.temperature = '需在 0 ~ 2 之间'

  const maxTokens = numberValue(form.maxTokens)
  if (maxTokens === undefined || !Number.isInteger(maxTokens) || maxTokens < 1 || maxTokens > 32768)
    errors.maxTokens = '需为 1 ~ 32768 的整数'

  const timeoutSeconds = numberValue(form.timeoutSeconds)
  if (
    timeoutSeconds === undefined ||
    !Number.isInteger(timeoutSeconds) ||
    timeoutSeconds < 1 ||
    timeoutSeconds > 600
  )
    errors.timeoutSeconds = '需在 1 ~ 600 秒之间'

  const firstError = (Object.keys(errors) as FormField[]).find((field) => errors[field])
  if (firstError) {
    void nextTick(() => {
      const fields: Record<FormField, typeof baseUrlField> = {
        baseUrl: baseUrlField,
        model: modelField,
        apiKey: apiKeyField,
        temperature: temperatureField,
        maxTokens: maxTokensField,
        timeoutSeconds: timeoutField,
      }
      fields[firstError].value?.focus()
    })
    return undefined
  }

  return {
    baseUrl,
    model,
    temperature: temperature as number,
    maxTokens: maxTokens as number,
    timeoutSeconds: timeoutSeconds as number,
  }
}

function updatePayload(values: ValidatedForm): ModelConfigUpdateRequest {
  const payload: ModelConfigUpdateRequest = { ...values }
  if (keyEditing.value && form.apiKeyInput.trim()) payload.apiKey = form.apiKeyInput
  return payload
}

function testPayload(values: ValidatedForm) {
  return {
    baseUrl: values.baseUrl,
    model: values.model,
    timeoutSeconds: values.timeoutSeconds,
    ...(keyEditing.value && form.apiKeyInput.trim() ? { apiKey: form.apiKeyInput } : {}),
  }
}

function snapshotFromConfig(config: ModelConfigView): SavedSnapshot {
  return {
    baseUrl: config.baseUrl,
    model: config.model,
    temperature: config.temperature,
    maxTokens: config.maxTokens,
    timeoutSeconds: config.timeoutSeconds,
    hasApiKey: config.hasApiKey,
    // Keep only a server-provided mask in component state. A malformed
    // response must never make a plaintext key available to the template or
    // browser devtools through the saved snapshot.
    apiKeyMasked:
      config.hasApiKey && /^[A-Za-z0-9_-]{0,16}\*{4}[A-Za-z0-9_-]{0,8}$/.test(config.apiKeyMasked)
        ? config.apiKeyMasked
        : '',
    updatedAt: config.updatedAt,
    updatedByName: config.updatedByName,
  }
}

function applySnapshot(snapshot: SavedSnapshot) {
  form.baseUrl = snapshot.baseUrl
  form.model = snapshot.model
  form.apiKeyInput = ''
  form.temperature = snapshot.temperature
  form.maxTokens = snapshot.maxTokens
  form.timeoutSeconds = snapshot.timeoutSeconds
  hasApiKey.value = snapshot.hasApiKey
  apiKeyMasked.value = snapshot.apiKeyMasked
  keyEditing.value = !snapshot.hasApiKey
  showApiKey.value = false
}

function applyConfig(config: ModelConfigView) {
  const snapshot = snapshotFromConfig(config)
  savedSnapshot.value = snapshot
  applySnapshot(snapshot)
}

async function load() {
  if (loading.value) return
  const sequence = ++loadSequence
  loading.value = true
  loadError.value = ''
  try {
    const config = await modelApi.getModelConfig(auth.token)
    if (sequence !== loadSequence) return
    applyConfig(config)
    loaded.value = true
    clearErrors()
    clearConnectionResult()
  } catch (error) {
    if (sequence !== loadSequence) return
    loadError.value = safeApiError(error, '模型配置加载失败，请稍后重试。')
  } finally {
    if (sequence === loadSequence) loading.value = false
  }
}

function showToast(message: string) {
  toast.value = message
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value = ''
    toastTimer = undefined
  }, 2800)
}

function dialogFocusables(shell: HTMLElement): HTMLElement[] {
  return Array.from(
    shell.querySelectorAll<HTMLElement>(
      'button:not(:disabled), input:not(:disabled), textarea:not(:disabled), [tabindex]:not([tabindex="-1"])',
    ),
  ).filter((element) => !element.hasAttribute('hidden') && element.getAttribute('aria-hidden') !== 'true')
}

function focusSaveConfirm() {
  nextTick(() => {
    const shell = saveConfirmDialog.value
    if (!shell) return
    const target = shell.querySelector<HTMLElement>('[data-dialog-autofocus]') ?? dialogFocusables(shell)[0]
    target?.focus()
  })
}

function trapSaveConfirmFocus(event: KeyboardEvent) {
  if (event.key === 'Escape') {
    event.preventDefault()
    closeSaveConfirm()
    return
  }
  if (event.key !== 'Tab') return

  const shell = saveConfirmDialog.value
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

function restoreSaveConfirmFocus() {
  const target = saveConfirmPreviousFocus.value
  saveConfirmPreviousFocus.value = undefined
  nextTick(() => target?.focus())
}

function requestSave() {
  if (isBusy.value || showSaveConfirm.value) return
  if (!validate()) return
  saveConfirmPreviousFocus.value = document.activeElement instanceof HTMLElement ? document.activeElement : undefined
  saveError.value = ''
  showSaveConfirm.value = true
  focusSaveConfirm()
}

function closeSaveConfirm() {
  if (!saving.value) showSaveConfirm.value = false
  if (!saving.value) restoreSaveConfirmFocus()
}

async function save() {
  if (saving.value || testing.value) return
  const values = validate()
  if (!values) {
    showSaveConfirm.value = false
    restoreSaveConfirmFocus()
    return
  }
  saving.value = true
  saveError.value = ''
  try {
    const config = await modelApi.updateModelConfig(auth.token, updatePayload(values))
    applyConfig(config)
    loaded.value = true
    clearErrors()
    clearConnectionResult()
    showSaveConfirm.value = false
    restoreSaveConfirmFocus()
    showToast('模型配置已保存')
  } catch (error) {
    saveError.value = `保存失败：${safeApiError(error, '请稍后重试。')}`
  } finally {
    saving.value = false
  }
}

async function testConnection() {
  if (testing.value || saving.value) return
  const values = validate()
  if (!values) return
  testing.value = true
  testResult.value = null
  saveError.value = ''
  try {
    const result: ModelConfigTestResult = await modelApi.testModelConfig(auth.token, testPayload(values))
    testResult.value = {
      success: result.success,
      latencyMs: result.latencyMs ?? null,
      message: result.success ? '' : safeTestFailure(result.message),
    }
  } catch (error) {
    testResult.value = {
      success: false,
      latencyMs: null,
      message: safeApiError(error, '模型连通性测试失败。'),
    }
  } finally {
    testing.value = false
  }
}

function restore() {
  if (!isDirty.value || isBusy.value) return
  applySnapshot(savedSnapshot.value)
  clearErrors()
  clearConnectionResult()
  saveError.value = ''
  showToast('已恢复上次保存的配置')
}

function beginKeyChange() {
  if (isBusy.value) return
  keyEditing.value = true
  showApiKey.value = false
  void nextTick(() => apiKeyField.value?.focus())
}

function cancelKeyChange() {
  if (isBusy.value) return
  form.apiKeyInput = ''
  keyEditing.value = !hasApiKey.value ? true : false
  showApiKey.value = false
  errors.apiKey = ''
}

function handleBeforeUnload(event: BeforeUnloadEvent) {
  if (!isDirty.value) return
  event.preventDefault()
  event.returnValue = ''
}

onBeforeRouteLeave(() => {
  if (!auth.token || !auth.user) return true
  if (saving.value || testing.value) return false
  if (!isDirty.value) return true
  return window.confirm('放弃未保存的修改？')
})

watch(isDirty, (dirty) => emit('dirty-change', dirty))

onMounted(() => {
  window.addEventListener('beforeunload', handleBeforeUnload)
  void load()
})

onBeforeUnmount(() => {
  loadSequence += 1
  window.removeEventListener('beforeunload', handleBeforeUnload)
  // Never retain a newly entered key after this view leaves the document.
  form.apiKeyInput = ''
  showApiKey.value = false
  if (toastTimer) clearTimeout(toastTimer)
})
</script>

<template>
  <section class="model-view" data-testid="model-view">
    <header class="model-header">
      <div>
        <h1>模型配置</h1>
      </div>
      <p class="model-meta" data-testid="model-meta">{{ metaText }}</p>
    </header>

    <div v-if="loading && !loaded" class="model-content" data-testid="model-loading" aria-busy="true">
      <div v-for="card in 2" :key="card" class="model-card skeleton-card">
        <span class="skeleton-line skeleton-title" />
        <span class="skeleton-line" />
        <span class="skeleton-line skeleton-short" />
      </div>
    </div>

    <div v-else-if="loadError" class="model-error-state" role="alert" data-testid="model-load-error">
      <AppIcon name="alert" class="state-icon" />
      <h2>模型配置加载失败</h2>
      <p>{{ loadError }}</p>
      <button class="primary" type="button" data-action="retry-model-config" @click="load">
        <AppIcon name="refresh" />重试
      </button>
    </div>

    <form v-else class="model-content" data-testid="model-config-form" novalidate @submit.prevent="requestSave">
      <section class="model-card" data-testid="model-service-card">
        <header class="card-header">
          <div class="card-title">
            <span class="card-icon"><AppIcon name="cpu" /></span>
            <div>
              <h2>模型服务</h2>
            </div>
          </div>
          <span class="status-pill" :class="statusClass" data-testid="model-status" role="status">
            <span v-if="testing" class="spinner" aria-hidden="true" />
            <span v-else class="status-dot" aria-hidden="true" />
            {{ status.label }}
          </span>
        </header>

        <div v-if="!hasApiKey" class="info-banner" role="status" data-testid="unconfigured-notice">
          <AppIcon name="alert" />尚未配置模型服务。保存配置后，业务用户才能使用 AI 助手。
        </div>

        <div class="form-grid">
          <div class="field field-wide">
            <label for="model-base-url">接口地址 <code>base_url</code></label>
            <input
              id="model-base-url"
              ref="baseUrlField"
              v-model="form.baseUrl"
              name="base_url"
              type="url"
              inputmode="url"
              maxlength="255"
              autocomplete="url"
              placeholder="https://api.openai.com/v1"
              :aria-invalid="Boolean(errors.baseUrl)"
              :aria-describedby="errors.baseUrl ? 'model-base-url-error' : 'model-base-url-hint'"
              :disabled="isBusy"
              @input="touchField('baseUrl')"
            />
            <small id="model-base-url-hint" class="field-hint">需兼容 OpenAI Chat Completions 协议，以 http:// 或 https:// 开头</small>
            <small v-if="errors.baseUrl" id="model-base-url-error" class="field-error" data-error-for="baseUrl">{{ errors.baseUrl }}</small>
          </div>

          <div class="field field-half">
            <label for="model-name">模型名称 <code>model</code></label>
            <input
              id="model-name"
              ref="modelField"
              v-model="form.model"
              name="model"
              type="text"
              maxlength="100"
              autocomplete="off"
              placeholder="例如 gpt-4o-mini / deepseek-chat"
              :aria-invalid="Boolean(errors.model)"
              :aria-describedby="errors.model ? 'model-name-error' : undefined"
              :disabled="isBusy"
              @input="touchField('model')"
            />
            <small v-if="errors.model" id="model-name-error" class="field-error" data-error-for="model">{{ errors.model }}</small>
          </div>

          <div class="field field-half">
            <label for="model-api-key">API Key <code>api_key</code></label>
            <div v-if="hasApiKey && !keyEditing" class="masked-key" data-testid="api-key-masked">
              <code>{{ displayMaskedKey }}</code>
              <button class="link" type="button" data-action="change-api-key" :disabled="isBusy" @click="beginKeyChange">更换</button>
            </div>
            <div v-else class="secret-input">
              <input
                id="model-api-key"
                ref="apiKeyField"
                v-model="form.apiKeyInput"
                name="api_key"
                :type="showApiKey ? 'text' : 'password'"
                maxlength="500"
                autocomplete="new-password"
                :placeholder="hasApiKey ? '输入新的 API Key' : '输入 API Key'"
                :aria-invalid="Boolean(errors.apiKey)"
                :aria-describedby="errors.apiKey ? 'model-api-key-error' : 'model-api-key-hint'"
                :disabled="isBusy"
                @input="touchField('apiKey')"
              />
              <button
                class="icon-button"
                type="button"
                :aria-label="showApiKey ? '隐藏 API Key' : '显示 API Key'"
                :aria-pressed="showApiKey"
                :disabled="isBusy"
                @click="showApiKey = !showApiKey"
              >
                <AppIcon :name="showApiKey ? 'hidden' : 'eye'" />
              </button>
            </div>
            <button v-if="hasApiKey && keyEditing" class="link cancel-key" type="button" data-action="cancel-api-key" :disabled="isBusy" @click="cancelKeyChange">
              取消更换
            </button>
            <small id="model-api-key-hint" class="field-hint">仅保存在服务端并加密存储，任何接口都不会返回明文。</small>
            <small v-if="errors.apiKey" id="model-api-key-error" class="field-error" data-error-for="apiKey">{{ errors.apiKey }}</small>
          </div>
        </div>

        <div v-if="testResult" class="connection-result" :class="testResult.success ? 'result-ok' : 'result-failed'" role="status" data-testid="connection-result">
          <AppIcon :name="testResult.success ? 'admin' : 'alert'" />
          <div>
            <strong>{{ resultText }}</strong>
            <small v-if="!testResult.success">请检查接口地址、模型名称与 API Key 后重试。</small>
          </div>
        </div>
      </section>

      <section class="model-card" data-testid="generation-card">
        <header class="card-header card-header-simple">
          <div class="card-title">
            <span class="card-icon"><AppIcon name="spark" /></span>
            <div>
              <h2>生成参数</h2>
            </div>
          </div>
        </header>
        <div class="generation-grid">
          <div class="field">
            <label for="model-temperature">采样温度 <code>temperature</code></label>
            <input
              id="model-temperature"
              ref="temperatureField"
              v-model.number="form.temperature"
              name="temperature"
              type="number"
              min="0"
              max="2"
              step="0.1"
              :aria-invalid="Boolean(errors.temperature)"
              :aria-describedby="errors.temperature ? 'model-temperature-error' : 'model-temperature-hint'"
              :disabled="isBusy"
              @input="touchField('temperature')"
            />
            <small id="model-temperature-hint" class="field-hint">0 ~ 2，越低越稳定（默认 0.3）</small>
            <small v-if="errors.temperature" id="model-temperature-error" class="field-error" data-error-for="temperature">{{ errors.temperature }}</small>
          </div>
          <div class="field">
            <label for="model-max-tokens">最大输出 tokens <code>max_tokens</code></label>
            <input
              id="model-max-tokens"
              ref="maxTokensField"
              v-model.number="form.maxTokens"
              name="max_tokens"
              type="number"
              min="1"
              max="32768"
              step="1"
              :aria-invalid="Boolean(errors.maxTokens)"
              :aria-describedby="errors.maxTokens ? 'model-max-tokens-error' : 'model-max-tokens-hint'"
              :disabled="isBusy"
              @input="touchField('maxTokens')"
            />
            <small id="model-max-tokens-hint" class="field-hint">1 ~ 32768（默认 2048）</small>
            <small v-if="errors.maxTokens" id="model-max-tokens-error" class="field-error" data-error-for="maxTokens">{{ errors.maxTokens }}</small>
          </div>
          <div class="field">
            <label for="model-timeout">请求超时（秒） <code>timeout_seconds</code></label>
            <input
              id="model-timeout"
              ref="timeoutField"
              v-model.number="form.timeoutSeconds"
              name="timeout_seconds"
              type="number"
              min="1"
              max="600"
              step="1"
              :aria-invalid="Boolean(errors.timeoutSeconds)"
              :aria-describedby="errors.timeoutSeconds ? 'model-timeout-error' : 'model-timeout-hint'"
              :disabled="isBusy"
              @input="touchField('timeoutSeconds')"
            />
            <small id="model-timeout-hint" class="field-hint">1 ~ 600（默认 55）</small>
            <small v-if="errors.timeoutSeconds" id="model-timeout-error" class="field-error" data-error-for="timeoutSeconds">{{ errors.timeoutSeconds }}</small>
          </div>
        </div>
      </section>

      <div v-if="saveError && !showSaveConfirm" class="save-error" role="alert" data-testid="model-save-error">
        <AppIcon name="alert" />{{ saveError }}
      </div>
      <footer class="model-actions">
        <p>保存后立即生效并记录审计日志；测试连通性只验证当前填写的配置，不会保存。</p>
        <div class="action-buttons">
          <button class="secondary" type="button" data-action="restore-model-config" :disabled="!isDirty || isBusy" @click="restore">恢复上次保存</button>
          <button class="secondary" type="button" data-action="test-model-config" :disabled="isBusy" @click="testConnection">
            <span v-if="testing" class="spinner" />{{ testing ? '测试中…' : '测试连通性' }}
          </button>
          <button class="primary" type="submit" data-action="save-model-config" :disabled="isBusy">
            <span v-if="saving" class="spinner" />{{ saving ? '保存中…' : '保存配置' }}
          </button>
        </div>
      </footer>
    </form>

    <div v-if="toast" class="model-toast" role="status" aria-live="polite" data-testid="model-toast">{{ toast }}</div>

    <div v-if="showSaveConfirm" class="dialog-backdrop" role="presentation" @click.self="closeSaveConfirm">
      <section
        ref="saveConfirmDialog"
        class="confirm-dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="save-confirm-title"
        aria-describedby="save-confirm-copy"
        tabindex="-1"
        data-testid="save-confirm-dialog"
        @keydown="trapSaveConfirmFocus"
      >
        <h2 id="save-confirm-title">确认保存模型配置？</h2>
        <p id="save-confirm-copy">保存后配置将立即在服务端生效并记录审计日志。已保存的 API Key 将保持不变，除非你输入新的 API Key。</p>
        <p v-if="saveError" class="save-error" role="alert" data-testid="model-save-error-dialog">
          <AppIcon name="alert" />{{ saveError }}
        </p>
        <div class="dialog-actions">
          <button class="secondary" type="button" data-dialog-autofocus data-action="cancel-save-confirm" :disabled="saving" @click="closeSaveConfirm">继续编辑</button>
          <button class="primary" type="button" data-action="confirm-save-model-config" :disabled="saving" @click="save">
            <span v-if="saving" class="spinner" aria-hidden="true" />{{ saving ? '保存中…' : '确认保存' }}
          </button>
        </div>
      </section>
    </div>
  </section>
</template>

<style scoped>
.model-view {
  min-height: 100%;
  padding: var(--space-24) var(--space-28) var(--space-32);
  background: var(--color-bg-page);
}
.model-header,
.model-content {
  width: min(100%, var(--layout-form-max));
  margin: 0 auto;
}
.model-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-24);
  margin-bottom: var(--space-18);
}
.model-header h1 {
  font-size: var(--font-size-20);
  line-height: 1.3;
}
.model-content {
  display: grid;
  grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
  gap: var(--space-16);
}
.model-content > :is(.model-actions,.save-error) { grid-column: 1 / -1; }
.model-content .model-card { margin-bottom: 0; }
.model-header p {
  margin-top: var(--space-6);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12-5);
  line-height: var(--font-line-height-loose);
}
.model-meta {
  flex: none;
  margin-top: var(--space-4) !important;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12) !important;
  white-space: nowrap;
}
.model-card {
  margin-bottom: var(--space-14);
  padding: var(--space-18);
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-semantic-admin-card);
  box-shadow: var(--shadow-xs);
}
.card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-16);
  margin-bottom: var(--space-18);
}
.card-title {
  display: flex;
  align-items: flex-start;
  gap: var(--space-10);
  min-width: 0;
}
.card-icon {
  display: grid;
  flex: none;
  place-items: center;
  width: 28px;
  height: 28px;
  color: var(--color-brand-primary);
  background: var(--color-brand-primary-soft);
  border-radius: var(--radius-sm);
}
.card-icon svg {
  width: 16px;
  height: 16px;
}
.card-header h2 {
  font-size: var(--font-size-14);
  line-height: 1.4;
}
.card-header p {
  margin-top: var(--space-4);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-loose);
}
.status-pill {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: var(--space-6);
  min-height: 28px;
  padding: 0 var(--space-10);
  border-radius: var(--radius-pill);
  font-size: var(--font-size-12);
  white-space: nowrap;
}
.status-muted { color: var(--tone-muted-fg); background: var(--tone-muted-bg); }
.status-info { color: var(--tone-info-fg); background: var(--tone-info-bg); }
.status-ok { color: var(--tone-ok-fg); background: var(--tone-ok-bg); }
.status-danger { color: var(--tone-danger-fg); background: var(--tone-danger-bg); }
.status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}
.status-pill .spinner { width: 12px; height: 12px; border-width: 1.5px; }
.info-banner,
.save-error,
.connection-result {
  display: flex;
  align-items: flex-start;
  gap: var(--space-8);
  padding: var(--space-10) var(--space-12);
  border-radius: var(--radius-sm);
  font-size: var(--font-size-12-5);
  line-height: var(--font-line-height-loose);
}
.info-banner {
  margin-bottom: var(--space-18);
  color: var(--tone-info-fg);
  background: var(--tone-info-bg);
  border: 1px solid var(--color-border-subtle);
}
.info-banner svg,
.save-error svg,
.connection-result > svg { width: 16px; height: 16px; margin-top: 2px; }
.form-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: var(--space-16) var(--space-14);
}
.field { min-width: 0; }
.field-wide { grid-column: span 6; }
.field-half { grid-column: span 3; }
.field label {
  display: flex;
  align-items: baseline;
  gap: var(--space-6);
  margin-bottom: var(--space-8);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13);
  font-weight: 500;
}
.field code,
.masked-key code {
  color: var(--color-text-tertiary);
  font-family: var(--font-family-mono);
  font-size: var(--font-size-11-5);
  font-weight: 400;
}
.field input {
  width: 100%;
  min-height: var(--size-control-lg);
  padding: 0 var(--space-12);
}
.field input[aria-invalid='true'] { border-color: var(--color-status-danger-base); }
.field-hint,
.field-error {
  display: block;
  margin-top: var(--space-6);
  font-size: var(--font-size-11-5);
  line-height: 1.45;
}
.field-hint { color: var(--color-text-tertiary); }
.field-error { color: var(--color-status-danger-base); }
.masked-key,
.secret-input {
  position: relative;
  display: flex;
  align-items: center;
  min-height: var(--size-control-lg);
}
.masked-key {
  justify-content: space-between;
  padding: 0 var(--space-12);
  background: var(--color-bg-input-subtle);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-semantic-input);
}
.masked-key code { color: var(--color-text-secondary); letter-spacing: .02em; }
.secret-input input { padding-right: 44px; }
.icon-button {
  position: absolute;
  right: 4px;
  width: 34px;
  height: 34px;
  color: var(--color-text-tertiary);
}
.icon-button:hover { color: var(--color-brand-primary); background: var(--color-bg-hover); }
.icon-button svg { width: 17px; height: 17px; }
.link {
  color: var(--color-brand-primary);
  font-size: var(--font-size-12);
}
.link:not(:disabled):hover { color: var(--color-brand-primary-hover); text-decoration: underline; }
.cancel-key { margin-top: var(--space-6); }
.connection-result {
  align-items: flex-start;
  margin-top: var(--space-18);
}
.connection-result strong,
.connection-result small { display: block; }
.connection-result strong { font-size: var(--font-size-12-5); font-weight: 500; }
.connection-result small { margin-top: var(--space-2); font-size: var(--font-size-11-5); }
.result-ok { color: var(--tone-ok-fg); background: var(--tone-ok-bg); }
.result-failed { color: var(--tone-danger-fg); background: var(--tone-danger-bg); }
.generation-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-16) var(--space-14);
}
.save-error {
  margin-bottom: var(--space-12);
  color: var(--tone-danger-fg);
  background: var(--tone-danger-bg);
  border: 1px solid var(--color-border-danger-soft);
}
.model-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-16);
  padding: var(--space-12) var(--space-14);
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-semantic-admin-card);
  box-shadow: var(--shadow-xs);
}
.model-actions p {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  line-height: 1.5;
}
.action-buttons {
  display: flex;
  flex: none;
  gap: var(--space-8);
}
.action-buttons button { min-height: var(--size-control-lg); white-space: nowrap; }
.model-error-state {
  display: flex;
  min-height: 360px;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: var(--space-8);
  text-align: center;
}
.model-error-state h2 { font-size: var(--font-size-16); }
.model-error-state p { max-width: 420px; color: var(--color-text-tertiary); font-size: var(--font-size-13); }
.skeleton-card { display: grid; gap: var(--space-14); }
.skeleton-line {
  display: block;
  width: 100%;
  height: 38px;
  border-radius: var(--radius-sm);
  background: var(--color-bg-skeleton);
}
.skeleton-title { width: 36%; height: 20px; }
.skeleton-short { width: 55%; }
.model-toast {
  position: fixed;
  right: var(--space-24);
  bottom: var(--space-24);
  z-index: var(--z-index-toast);
  padding: var(--space-10) var(--space-14);
  color: var(--color-text-inverse);
  background: var(--color-bg-toast);
  border-radius: var(--radius-sm);
  box-shadow: var(--shadow-toast);
  font-size: var(--font-size-12-5);
}
.dialog-backdrop {
  position: fixed;
  inset: 0;
  z-index: var(--z-index-confirm);
  display: grid;
  place-items: center;
  padding: var(--space-20);
  background: var(--color-overlay-mask);
}
.confirm-dialog {
  width: min(420px, 100%);
  padding: var(--space-20);
  background: var(--color-bg-card);
  border-radius: var(--radius-semantic-modal);
  box-shadow: var(--shadow-modal);
}
.confirm-dialog h2 { font-size: var(--font-size-16); }
.confirm-dialog p {
  margin-top: var(--space-10);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13);
  line-height: var(--font-line-height-loose);
}
.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-8);
  margin-top: var(--space-20);
}
@media (max-width: 1279px) {
  .model-view { padding: var(--space-20) var(--space-18) var(--space-28); }
  .form-grid { grid-template-columns: repeat(4, minmax(0, 1fr)); }
  .field-wide { grid-column: span 4; }
  .field-half { grid-column: span 2; }
}
@media (max-width: 700px) {
  .model-content { grid-template-columns: minmax(0, 1fr); }
  .model-header { display: block; }
  .model-meta { margin-top: var(--space-8) !important; white-space: normal; }
  .form-grid,
  .generation-grid { grid-template-columns: 1fr; }
  .field-wide,
  .field-half { grid-column: span 1; }
  .model-actions { display: block; }
  .model-actions p { margin-bottom: var(--space-12); }
  .action-buttons { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .action-buttons button:last-child { grid-column: 1 / -1; }
  .action-buttons button { width: 100%; }
}
@media (max-width: 480px) {
  .model-view { padding: var(--space-16) var(--space-12) var(--space-24); }
  .model-card { padding: var(--space-14); }
  .card-header { display: block; }
  .status-pill { margin-top: var(--space-12); }
  .dialog-actions { display: grid; grid-template-columns: 1fr 1fr; }
}
</style>
