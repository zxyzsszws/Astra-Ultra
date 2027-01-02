import { test, expect } from '@playwright/test'
import type { components } from '../src/api/generated'
type S = components['schemas']
const admin = {
  id: 2,
  name: '平台管理员',
  account: 'SA01',
  role: 'ADMIN',
  departmentId: 1,
  departmentName: '系统管理',
  position: '管理员',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies S['UserProfile']
const at = '2026-12-29T09:00:00+08:00'
for (const width of [1440, 1024]) {
  test('synthetic administrator skills and masked configuration at ' + width + 'px', async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.addInitScript(() => sessionStorage.setItem('astra.session.token', 'synthetic'))
    const errors: string[] = []
    const writes: string[] = []
    page.on('pageerror', (e) => errors.push(e.message))
    let skill: S['Skill'] | undefined
    let skillUpdateFailures = 1
    let modelSaveFailures = 1
    let config: S['ModelConfigView'] = {
      baseUrl: 'https://model.example.test/v1',
      model: 'synthetic-chat',
      apiKeyMasked: 'synthetic-plaintext-key',
      hasApiKey: true,
      temperature: 0.3,
      maxTokens: 2048,
      timeoutSeconds: 55,
      updatedAt: at,
      updatedByName: admin.name,
    }
    await page.route('**/api/**', async (route) => {
      const req = route.request()
      const path = new URL(req.url()).pathname
      const method = req.method()
      const ok = (data: unknown) =>
        route.fulfill({ json: { code: 'OK', message: '成功', data, requestId: 'mock' } })
      const fail = (status: number, code: string, message: string) =>
        route.fulfill({ status, json: { code, message, requestId: 'mock' } })
      expect(req.headers().authorization).toBe('Bearer synthetic')
      if (path === '/api/auth/me') return ok(admin)
      if (method !== 'GET') writes.push(method + ' ' + path)
      if (path === '/api/admin/skills') {
        if (method === 'GET') return ok(skill ? [skill] : [])
        expect(method).toBe('POST')
        const data = req.postDataJSON()
        expect(data.allowedTools).toEqual(['analyze_event'])
        skill = { ...data, createdAt: at, updatedAt: at, id: 6 }
        return ok(skill)
      }
      if (path === '/api/admin/skills/6' && method === 'PUT' && skill) {
        if (skillUpdateFailures > 0) {
          skillUpdateFailures -= 1
          return fail(400, 'BAD_REQUEST', '服务端校验失败')
        }
        expect(req.postDataJSON().allowedTools.sort()).toEqual(['analyze_event', 'query_workbench'])
        skill = { ...skill, ...req.postDataJSON() }
        return ok(skill)
      }
      if (path === '/api/admin/skills/6/enabled' && method === 'PATCH' && skill) {
        skill = { ...skill, enabled: req.postDataJSON().enabled }
        return ok(skill)
      }
      if (path === '/api/admin/model-config/test' && method === 'POST') {
        expect(req.postDataJSON()).not.toHaveProperty('apiKey')
        return ok({ success: true, message: '成功', latencyMs: 143 } satisfies S['ModelConfigTestResult'])
      }
      if (path === '/api/admin/model-config') {
        if (method === 'GET') return ok(config)
        expect(method).toBe('PUT')
        const data = req.postDataJSON()
        expect(data).not.toHaveProperty('apiKey')
        expect(data.model).toBe('synthetic-v2')
        if (modelSaveFailures > 0) {
          modelSaveFailures -= 1
          return fail(400, 'BAD_REQUEST', '服务端校验失败')
        }
        config = { ...config, ...data }
        return ok(config)
      }
      errors.push(method + ' ' + path)
      return route.abort()
    })
    const action = (name: string) => page.locator('[data-action="' + name + '"]')
    async function snap(name: string) {
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
      if (process.env.ASTRA_EVIDENCE_DIR)
        await page.screenshot({
          path: process.env.ASTRA_EVIDENCE_DIR + '/admin-' + name + '-' + width + 'x900.png',
          animations: 'disabled',
        })
    }
    await page.goto('/admin/skills')
    await expect(page.getByRole('navigation', { name: '管理功能' }).getByRole('link')).toHaveCount(4)
    await expect(page.getByRole('button', { name: 'AI 助手' })).toHaveCount(0)
    await action('create-skill').click()
    await expect(page.locator('#skill-name')).toBeFocused()
    await page.locator('#skill-name').fill('园区复测')
    await page.locator('#skill-description').fill('汇总当前事件')
    await page.locator('#skill-promptTemplate').fill('依据可见事件记录归纳复测进展，并列出仍需核对的信息。')
    await page.locator('[value=analyze_event]').check()
    await snap('skill-editor')
    await action('save-skill').click()
    await action('edit-skill').click()
    await expect(page.locator('[data-modal="skill-editor"] input[type=checkbox][value]')).toHaveCount(6)
    await expect(page.locator('[value=query_workbench]')).not.toBeChecked()
    await page.locator('[value=query_workbench]').check()
    await page.locator('#skill-name').fill('园区进展')
    await page.locator('#skill-promptTemplate').fill('编辑失败后仍应保留的提示词草稿。')
    await action('save-skill').click()
    await expect(page.getByTestId('editor-server-error')).toContainText('保存失败')
    await expect(page.locator('#skill-promptTemplate')).toHaveValue('编辑失败后仍应保留的提示词草稿。')
    await expect(page.locator('[data-modal="skill-editor"]')).toHaveCount(1)
    await action('save-skill').click()
    await page.getByRole('button', { name: '停用 园区进展' }).click()
    const skillCancel = page.getByRole('button', { name: '取消', exact: true })
    const skillConfirm = action('confirm-disable')
    await expect(skillCancel).toBeFocused()
    await page.keyboard.press('Tab')
    await expect(skillConfirm).toBeFocused()
    await page.keyboard.press('Escape')
    await expect(page.getByRole('button', { name: '停用 园区进展' })).toBeVisible()
    await page.getByRole('button', { name: '停用 园区进展' }).click()
    await action('confirm-disable').click()
    await expect(page.getByRole('button', { name: '启用 园区进展' })).toBeVisible()
    await snap('skills')
    await page.getByRole('link', { name: '模型配置' }).click()
    await expect(page.getByTestId('api-key-masked')).toBeVisible()
    await expect(page.getByTestId('api-key-masked')).not.toContainText('synthetic-plaintext-key')
    await expect(page.getByTestId('api-key-masked')).toContainText('已配置（已脱敏）')
    await action('change-api-key').click()
    await expect(page.locator('#model-api-key')).toHaveAttribute('type', 'password')
    await action('cancel-api-key').click()
    await page.locator('#model-name').fill('synthetic-v2')
    await action('test-model-config').click()
    await expect(page.getByText(/143\s*ms/).first()).toBeVisible()
    await snap('model')
    await action('save-model-config').click()
    await expect(action('cancel-save-confirm')).toBeFocused()
    await page.keyboard.press('Tab')
    await expect(action('confirm-save-model-config')).toBeFocused()
    await page.keyboard.press('Tab')
    await expect(action('cancel-save-confirm')).toBeFocused()
    await page.keyboard.press('Escape')
    await expect(page.getByTestId('save-confirm-dialog')).toHaveCount(0)
    await expect(action('save-model-config')).toBeFocused()
    expect(writes).toHaveLength(5)
    await action('save-model-config').click()
    await action('confirm-save-model-config').click()
    await expect(page.getByTestId('model-save-error-dialog')).toContainText('保存失败')
    await expect(page.getByTestId('save-confirm-dialog')).toHaveCount(1)
    await action('confirm-save-model-config').click()
    await expect(page.getByText('模型配置已保存', { exact: true })).toBeVisible()
    await page.reload()
    await expect(page.locator('#model-name')).toHaveValue('synthetic-v2')
    expect(writes).toEqual([
      'POST /api/admin/skills',
      'PUT /api/admin/skills/6',
      'PUT /api/admin/skills/6',
      'PATCH /api/admin/skills/6/enabled',
      'POST /api/admin/model-config/test',
      'PUT /api/admin/model-config',
      'PUT /api/admin/model-config',
    ])
    expect(errors).toEqual([])
  })
}
