import { expect, test } from '@playwright/test'

for (const width of [1440, 1024]) {
  test(`SPA renders on direct navigation and refresh at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    const errors: string[] = []
    page.on('pageerror', error => errors.push(error.message))
    const response = await page.goto('/login')
    expect(response?.status()).toBe(200)
    await expect(page.locator('#app')).toContainText(/Astra|登录/i)
    await page.reload()
    await expect(page.locator('#app')).toContainText(/Astra|登录/i)
    expect(errors).toEqual([])
  })
}

if (process.env.ASTRA_E2E_URL) {
  test('reverse proxy keeps internal health private and preserves API authentication', async ({ request }) => {
    expect((await request.get('/actuator/health')).status()).toBe(404)
    for (const endpoint of ['/api/auth/me', '/api/chat/stream', '/api/agent/runs/1/stream?afterSeq=0']) {
      const response = await request.get(endpoint, { timeout: 5000 })
      expect(response.status()).toBe(401)
      expect(await response.json()).toMatchObject({ code: 'UNAUTHORIZED', requestId: expect.any(String) })
    }
  })
}
