// @vitest-environment jsdom
import { createPinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { components } from '../api/generated'
import { ApiError } from '../api/client'
import ModelView from './ModelView.vue'
import { useAuth } from '../stores/auth'

const api = vi.hoisted(() => ({
  getModelConfig: vi.fn(),
  updateModelConfig: vi.fn(),
  testModelConfig: vi.fn(),
}))

vi.mock('../api/model', () => ({ modelApi: api }))

type Schemas = components['schemas']

const user = {
  id: 1,
  account: 'SA001',
  name: '系统管理员',
  departmentId: 1,
  departmentName: '平台管理组',
  position: '管理员',
  role: 'ADMIN',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies Schemas['UserProfile']

const configured = {
  baseUrl: 'https://models.example.test/v1',
  model: 'unit-model',
  apiKeyMasked: 'sk-****unit',
  hasApiKey: true,
  temperature: 0.3,
  maxTokens: 2048,
  timeoutSeconds: 55,
  updatedAt: '2026-12-29T10:30:00+08:00',
  updatedByName: '系统管理员',
} satisfies Schemas['ModelConfigView']

const unconfigured = {
  baseUrl: '',
  model: '',
  apiKeyMasked: '',
  hasApiKey: false,
  temperature: 0.3,
  maxTokens: 2048,
  timeoutSeconds: 55,
  updatedAt: '',
  updatedByName: null,
} satisfies Schemas['ModelConfigView']

function routerForModel() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/model', component: ModelView },
      { path: '/admin/users', component: { template: '<div>users</div>' } },
    ],
  })
}

async function mountView(config: Schemas['ModelConfigView'] = configured) {
  const pinia = createPinia()
  const auth = useAuth(pinia)
  auth.token = 'jwt-token'
  auth.user = user
  const router = routerForModel()
  await router.push('/admin/model')
  await router.isReady()
  api.getModelConfig.mockResolvedValue(config)
  api.updateModelConfig.mockResolvedValue(config)
  const view = mount(
    { template: '<RouterView />' },
    { global: { plugins: [pinia, router] } },
  )
  await flushPromises()
  return { view, router, auth }
}

beforeEach(() => {
  vi.resetAllMocks()
})

afterEach(() => {
  vi.restoreAllMocks()
  document.body.innerHTML = ''
})

describe('ModelView', () => {
  it('does not keep a dirty settings page open after the session is cleared', async () => {
    const { view, router, auth } = await mountView()
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    await view.get('#model-name').setValue('changed-model')
    auth.clear()
    await router.push('/admin/users')
    expect(router.currentRoute.value.path).toBe('/admin/users')
    expect(confirm).not.toHaveBeenCalled()
  })
  it('loads a redacted configuration and exposes stable E2E selectors', async () => {
    const { view } = await mountView()

    expect(api.getModelConfig).toHaveBeenCalledWith('jwt-token')
    expect(view.get('[data-testid="model-status"]').text()).toContain('未测试')
    expect(view.get('[data-testid="api-key-masked"]').text()).toContain('sk-****unit')
    expect(view.find('[data-action="save-model-config"]').exists()).toBe(true)
    expect(view.find('[data-action="test-model-config"]').exists()).toBe(true)
    expect(view.find('[data-action="restore-model-config"]').exists()).toBe(true)
  })

  it('recognizes an unconfigured view even when the server defaults updatedAt', async () => {
    const { view } = await mountView({
      ...unconfigured,
      updatedAt: '2026-12-30T18:00:00+08:00',
    })

    expect(view.find('[data-testid="unconfigured-notice"]').exists()).toBe(true)
    expect(view.get('[data-testid="model-status"]').text()).toContain('未配置')
    expect(view.get('[data-testid="model-meta"]').text()).toContain('尚未配置')
  })

  it('never renders a plaintext key if a response violates the redaction contract', async () => {
    const { view } = await mountView({ ...configured, apiKeyMasked: 'sk-live-unit-secret' })

    const masked = view.get('[data-testid="api-key-masked"]').text()
    expect(masked).not.toContain('sk-live-unit-secret')
    expect(masked).toContain('已配置（已脱敏）')
  })

  it('validates every required field before opening save confirmation', async () => {
    const { view } = await mountView(unconfigured)

    await view.get('[data-testid="model-config-form"]').trigger('submit')

    expect(view.find('[data-testid="save-confirm-dialog"]').exists()).toBe(false)
    expect(view.get('[data-error-for="baseUrl"]').text()).toBe('接口地址需以 http:// 或 https:// 开头')
    expect(view.get('[data-error-for="model"]').text()).toBe('请输入模型名称')
    expect(view.get('[data-error-for="apiKey"]').text()).toBe('请输入 API Key')
    expect(api.updateModelConfig).not.toHaveBeenCalled()
  })

  it('tests the current form without saving and sanitizes an upstream failure message', async () => {
    const { view } = await mountView()
    api.testModelConfig.mockResolvedValueOnce({
      success: false,
      message: 'raw-upstream-exception-with-sensitive-detail',
      latencyMs: null,
    })

    await view.get('[data-action="change-api-key"]').trigger('click')
    await view.get('#model-api-key').setValue('unit-key-only')
    await view.get('[data-action="test-model-config"]').trigger('click')
    await flushPromises()

    expect(api.testModelConfig).toHaveBeenCalledWith('jwt-token', {
      baseUrl: configured.baseUrl,
      model: configured.model,
      timeoutSeconds: configured.timeoutSeconds,
      apiKey: 'unit-key-only',
    })
    expect(view.get('[data-testid="connection-result"]').text()).not.toContain('raw-upstream-exception')
    expect(view.get('[data-testid="connection-result"]').text()).toContain('模型连通性测试失败')
    expect(api.updateModelConfig).not.toHaveBeenCalled()
  })

  it('keeps a temporary key in the draft but never echoes it after a save failure', async () => {
    const { view } = await mountView()
    api.updateModelConfig.mockRejectedValueOnce(new ApiError(500))

    await view.get('[data-action="change-api-key"]').trigger('click')
    await view.get('#model-api-key').setValue('synthetic-key-draft')
    await view.get('[data-testid="model-config-form"]').trigger('submit')
    await view.get('[data-action="confirm-save-model-config"]').trigger('click')
    await flushPromises()

    expect((view.get('#model-api-key').element as HTMLInputElement).value).toBe('synthetic-key-draft')
    expect(view.get('[data-testid="model-save-error-dialog"]').text()).toContain('保存失败')
    expect(view.get('[data-testid="model-save-error-dialog"]').text()).not.toContain('synthetic-key-draft')
    expect(view.get('[data-testid="save-confirm-dialog"]').text()).not.toContain('synthetic-key-draft')
  })

  it('requires confirmation, omits an unchanged key, and clears temporary input after save', async () => {
    const { view } = await mountView()

    await view.get('[data-testid="model-config-form"]').trigger('submit')
    expect(view.get('[data-testid="save-confirm-dialog"]').text()).not.toContain('sk-****unit')
    await view.get('[data-action="confirm-save-model-config"]').trigger('click')
    await flushPromises()

    expect(api.updateModelConfig).toHaveBeenCalledTimes(1)
    expect(api.updateModelConfig.mock.calls[0][1]).toEqual({
      baseUrl: configured.baseUrl,
      model: configured.model,
      temperature: configured.temperature,
      maxTokens: configured.maxTokens,
      timeoutSeconds: configured.timeoutSeconds,
    })
    expect(view.get('[data-testid="model-toast"]').text()).toBe('模型配置已保存')
    expect(view.get('[data-testid="api-key-masked"]').text()).toContain('sk-****unit')
  })

  it('traps confirmation focus, closes on Escape, and restores the save trigger focus', async () => {
    const { view } = await mountView()
    document.body.appendChild(view.element)

    const saveTrigger = view.get('[data-action="save-model-config"]')
    ;(saveTrigger.element as HTMLElement).focus()
    await view.get('[data-testid="model-config-form"]').trigger('submit')
    await flushPromises()

    const dialog = view.get('[data-testid="save-confirm-dialog"]')
    const cancel = dialog.get('[data-action="cancel-save-confirm"]')
    const confirm = dialog.get('[data-action="confirm-save-model-config"]')
    expect(document.activeElement).toBe(cancel.element)

    await cancel.trigger('keydown', { key: 'Tab', shiftKey: true })
    expect(document.activeElement).toBe(confirm.element)
    await confirm.trigger('keydown', { key: 'Tab' })
    expect(document.activeElement).toBe(cancel.element)
    await cancel.trigger('keydown', { key: 'Escape' })

    expect(view.find('[data-testid="save-confirm-dialog"]').exists()).toBe(false)
    expect(document.activeElement).toBe(saveTrigger.element)
  })

  it('prevents duplicate saves and keeps a failed confirmation recoverable', async () => {
    const { view } = await mountView()
    document.body.appendChild(view.element)
    let rejectSave: (reason?: unknown) => void = () => undefined
    api.updateModelConfig.mockReturnValueOnce(
      new Promise((_, reject) => {
        rejectSave = reject
      }),
    )

    await view.get('[data-testid="model-config-form"]').trigger('submit')
    const dialog = view.get('[data-testid="save-confirm-dialog"]')
    const confirm = dialog.get('[data-action="confirm-save-model-config"]')
    await confirm.trigger('click')
    await confirm.trigger('click')

    expect(api.updateModelConfig).toHaveBeenCalledTimes(1)
    expect(confirm.attributes('disabled')).toBeDefined()
    rejectSave(new Error('offline'))
    await flushPromises()

    expect(view.find('[data-testid="save-confirm-dialog"]').exists()).toBe(true)
    expect(view.get('[data-testid="model-save-error-dialog"]').text()).toContain('保存失败')
    expect(view.get('[data-action="confirm-save-model-config"]').attributes('disabled')).toBeUndefined()

    await view.get('[data-action="confirm-save-model-config"]').trigger('click')
    await flushPromises()
    expect(api.updateModelConfig).toHaveBeenCalledTimes(2)
    expect(view.find('[data-testid="save-confirm-dialog"]').exists()).toBe(false)
    expect(view.get('[data-testid="model-toast"]').text()).toBe('模型配置已保存')
  })

  it('does not lose dirty values on a rejected route change', async () => {
    const { view, router } = await mountView()
    vi.spyOn(window, 'confirm').mockReturnValue(false)

    await view.get('#model-name').setValue('changed-model')
    await router.push('/admin/users')

    expect(router.currentRoute.value.path).toBe('/admin/model')
    expect((view.get('#model-name').element as HTMLInputElement).value).toBe('changed-model')
  })
})
