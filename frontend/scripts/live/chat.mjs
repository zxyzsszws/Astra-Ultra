const chatStreamPath = '/api/chat/stream'

function positiveId(value, name) {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value <= 0) {
    throw new TypeError(`${name} must be a positive safe integer`)
  }
  return value
}

function pathname(url) {
  try {
    return new URL(url).pathname
  } catch {
    return url.split('?')[0]
  }
}

function isChatStream(url) {
  return pathname(url) === chatStreamPath
}

function sqlLiteral(value) {
  return `'${String(value).replaceAll("'", "''")}'`
}

function countFrom(rows) {
  const value = rows?.[0]?.[0]
  const count = Number(value)
  if (!Number.isSafeInteger(count)) throw new Error('The SQL count result was not an integer')
  return count
}

/**
 * Live chat checks against a real browser, Spring API, and isolated MySQL.
 * The first successful POST is committed by the server and then its browser
 * response is deliberately reset; the retry is made by the visible composer.
 */
export async function chat({ page, expect, snap, sql, ids, login }) {
  const userId = positiveId(ids?.user, 'ids.user')
  const conversationId = positiveId(ids?.conversation, 'ids.conversation')

  const streamRequests = []
  const streamResponses = []
  const onRequest = (request) => {
    if (isChatStream(request.url())) streamRequests.push(request)
  }
  const onResponse = (response) => {
    if (isChatStream(response.url())) streamResponses.push(response)
  }
  page.on('request', onRequest)
  page.on('response', onResponse)

  let messageRouteInstalled = false
  let messageRoute

  try {
    // The caller starts with a real OPS session. A hard refresh must restore it
    // from the bearer token before any business page is used.
    await page.reload({ waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('button', { name: /账号菜单/ })).toBeVisible({ timeout: 15_000 })
    await snap('chat-refresh-recovered')

    await page.goto(`/messages?cid=${conversationId}`, { waitUntil: 'domcontentloaded' })
    await expect(page).toHaveURL(/\/messages(?:\?|$)/, { timeout: 15_000 })
    await expect(page.locator('[aria-label="当前会话"]')).toBeVisible({ timeout: 15_000 })
    const composer = page.locator('[aria-label="当前会话"] .message-composer')
    const textarea = composer.locator('textarea[aria-label="消息内容"]')
    await expect(textarea).toBeVisible({ timeout: 15_000 })

    const marker = `live chat retry ${Date.now()}-${Math.random().toString(36).slice(2)}`
    const idempotencyKeys = []
    let droppedFirstSuccess = false
    messageRoute = async (route) => {
      const request = route.request()
      if (
        request.method() !== 'POST' ||
        pathname(request.url()) !== `/api/conversations/${conversationId}/messages`
      ) {
        await route.continue()
        return
      }

      idempotencyKeys.push(request.headers()['x-idempotency-key'] ?? '')
      const response = await route.fetch()
      if (!droppedFirstSuccess && response.ok()) {
        droppedFirstSuccess = true
        // The request has reached Spring and the transaction has completed.
        // Reset only the browser response to model a lost successful response.
        await route.abort('connectionreset')
        return
      }
      // For the retry, return the actual Spring response; no API body is
      // fabricated by this script.
      await route.fulfill({ response })
    }
    await page.route('**/api/conversations/*/messages', messageRoute)
    messageRouteInstalled = true

    await textarea.fill(marker)
    await composer.locator('button.send-button').click()
    const composerError = composer.locator('.composer-error[role="alert"]')
    await expect(composerError).toBeVisible({ timeout: 15_000 })
    await expect(composerError).toContainText('发送失败')
    await expect.poll(() => droppedFirstSuccess, { timeout: 15_000 }).toBe(true)
    await snap('chat-response-lost')

    await composerError.getByRole('button', { name: '重试' }).click()
    await expect.poll(() => idempotencyKeys.length, { timeout: 15_000 }).toBe(2)
    expect(idempotencyKeys[0]).not.toBe('')
    expect(idempotencyKeys[1]).toBe(idempotencyKeys[0])
    await expect(
      page.locator('[aria-label="消息历史"] .message-content').filter({ hasText: marker }),
    ).toHaveCount(1, { timeout: 15_000 })

    const messageRows = sql(
      `SELECT COUNT(*) FROM chat_message WHERE conversation_id = ${conversationId}` +
        ` AND sender_id = ${userId} AND content = ${sqlLiteral(marker)}`,
    )
    expect(countFrom(messageRows)).toBe(1)
    await snap('chat-network-retry')

    await page.unroute('**/api/conversations/*/messages', messageRoute)
    messageRouteInstalled = false

    // The stream was opened by the real conversation history. Keep its real
    // 200 response as the baseline before changing only this synthetic user.
    await expect
      .poll(() => streamResponses.some((response) => response.status() === 200), { timeout: 15_000 })
      .toBe(true)

    // Selecting another real row makes useHistory close the old stream and
    // open a new one with the same token. JwtAuthenticationFilter rereads the
    // changed DB role, so the next stream response is a genuine 403.
    const conversationRows = page.locator('section[aria-label="会话列表"] .rows > button')
    await expect.poll(() => conversationRows.count(), { timeout: 15_000 }).toBeGreaterThan(1)
    const nextConversation = await conversationRows.evaluateAll((buttons) =>
      buttons.findIndex((button) => button.getAttribute('aria-pressed') !== 'true'),
    )
    if (nextConversation < 0) {
      throw new Error('Could not find a second conversation to restart SSE')
    }

    const forbiddenStream = page.waitForResponse(
      (response) => isChatStream(response.url()) && response.status() === 403,
      { timeout: 15_000 },
    )
    // Detail is fetched before SSE. Change the role only at the next stream
    // handshake, otherwise detail itself is denied and there is no SSE to test.
    const historyReady = page.waitForResponse(
      (response) =>
        response.request().method() === 'GET' &&
        response.ok() &&
        /^\/api\/conversations\/\d+\/messages$/.test(pathname(response.url())) &&
        pathname(response.url()) !== `/api/conversations/${conversationId}/messages`,
    )
    await page.route(
      '**/api/chat/stream',
      async (route) => {
        await historyReady
        sql(`UPDATE iam_user SET role = 'ADMIN' WHERE id = ${userId}`)
        await route.continue()
      },
      { times: 1 },
    )
    await conversationRows.nth(nextConversation).click()
    const forbiddenResponse = await forbiddenStream
    expect(forbiddenResponse.status()).toBe(403)
    await expect(page.getByRole('alert').first()).toContainText('无权', { timeout: 15_000 })
    await snap('chat-sse-forbidden')

    const streamRequestCountAfter403 = streamRequests.length
    // startChatStream terminates on 401/403; it must not schedule a retry.
    await page.waitForTimeout(4_200)
    expect(streamRequests.length).toBe(streamRequestCountAfter403)

    sql(`UPDATE iam_user SET status = 'DISABLED' WHERE id = ${userId}`)
    const restored = page.waitForResponse((r) => pathname(r.url()) === '/api/auth/me')
    await page.reload({ waitUntil: 'domcontentloaded' })
    const denied = await restored
    expect(denied.status()).toBe(401)
    expect((await denied.json()).code).toBe('AUTH_ACCOUNT_DISABLED')
    await expect(page).toHaveURL(/\/login\?[^#]*reason=disabled/, { timeout: 15_000 })
    await expect(page.getByRole('status')).toContainText('账号已停用', { timeout: 15_000 })
    await expect
      .poll(() => page.evaluate(() => sessionStorage.getItem('astra.session.token')), { timeout: 15_000 })
      .toBeNull()
    await snap('chat-disabled-session')
    await login('LIVE011', true)
    await snap('chat-disabled-login')
  } finally {
    if (messageRouteInstalled && messageRoute) {
      await page.unroute('**/api/conversations/*/messages', messageRoute).catch(() => undefined)
    }

    // Always restore the synthetic account, including after an assertion or
    // navigation failure. No other account is touched by this check.
    sql(`UPDATE iam_user SET role = 'OPS', status = 'ACTIVE' WHERE id = ${userId}`)
    page.removeListener('request', onRequest)
    page.removeListener('response', onResponse)
  }
  await login()
}
