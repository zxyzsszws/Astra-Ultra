import { expect } from '@playwright/test'
import { suspendMembership } from './iter3-membership.mjs'

const positive = (value, name) => {
  if (!Number.isSafeInteger(value) || value <= 0) throw new TypeError(`${name} must be positive`)
  return value
}
const literal = (value) => `'${String(value).replaceAll("'", "''")}'`

export async function tabs({ page, sql, snap, ids, width }) {
  expect(width, 'tabs uses the 1440 fixture').toBe(1440)
  const user = positive(ids?.user, 'ids.user')
  const conversation = positive(ids?.conversation, 'ids.conversation')
  const eventId = positive(ids?.event, 'ids.event')
  const messageId = positive(ids?.message, 'ids.message')
  const revokedConversation = 5
  const conversationRow = sql(`SELECT id,code,name FROM chat_conversation WHERE id=${conversation}`)[0]
  const eventRow = sql(`SELECT id,code,title FROM wb_event WHERE id=${eventId}`)[0]
  const messageRow = sql(`SELECT id,code,conversation_id,content FROM chat_message WHERE id=${messageId}`)[0]
  const memberRow = sql(`SELECT conversation_id,user_id FROM chat_conversation_member
    WHERE conversation_id=${conversation} AND user_id=${user}`)[0]
  const revokedRoom = sql(`SELECT id,name FROM chat_conversation WHERE id=${revokedConversation}`)[0]
  const revokedMessage = sql(`SELECT id,content FROM chat_message WHERE conversation_id=${revokedConversation}
    ORDER BY id DESC LIMIT 1`)[0]
  expect(conversationRow?.[0]).toBe(String(conversation))
  expect(eventRow?.[0]).toBe(String(eventId))
  expect(messageRow?.[0]).toBe(String(messageId))
  expect(messageRow?.[2]).toBe(String(conversation))
  expect(memberRow).toEqual([String(conversation), String(user)])
  expect(revokedRoom?.[0]).toBe(String(revokedConversation))
  expect(revokedMessage?.[0]).toBeTruthy()
  const roomName = conversationRow[2]
  const eventTitle = eventRow[2]
  const messageText = messageRow[3]
  const revokedMessageId = Number(revokedMessage[0])
  const revokedText = revokedMessage[1]
  let restore
  try {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/messages', { waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('navigation', { name: '主导航' })).toBeVisible({ timeout: 15_000 })
    const close = page.locator('.tabs .close')
    while (true) {
      const count = await close.count()
      if (!count) break
      await close.last().click()
      await expect(close).toHaveCount(count - 1)
    }
    const messageTab = page.getByRole('tab', { name: '消息', exact: true })
    const primary = page.locator('section[aria-label="会话列表"] .rows > button').filter({ hasText: roomName }).first()
    await expect(primary).toBeVisible({ timeout: 15_000 })
    await primary.click()
    await expect(page.locator(`#message-${messageId}`)).toContainText(messageText, { timeout: 15_000 })

    const agent = page.getByRole('complementary', { name: 'Agent 工作区' })
    const business = page.locator('#business')
    const separator = page.getByRole('separator', { name: '调整双栏宽度' })
    await expect(agent).toBeVisible()
    await expect(business).toBeVisible()
    await expect(separator).toHaveAttribute('aria-valuenow', '42')
    await separator.focus()
    await separator.press('ArrowRight')
    await expect(separator).toHaveAttribute('aria-valuenow', '44')
    await expect(page.getByRole('button', { name: 'AI 助手', exact: true })).toHaveCount(0)
    await snap('tabs-two-column')

    const add = page.getByRole('button', { name: '新建标签页' })
    await add.click()
    await page.getByRole('link', { name: /^工作台/ }).click()
    const workTab = page.getByRole('tab', { name: '工作台', exact: true })
    await expect(workTab).toHaveAttribute('aria-selected', 'true')
    const event = page.locator(`.item-row[data-item-id="${eventId}"]`)
    await expect(event).toBeVisible({ timeout: 15_000 })
    await expect(event).toContainText(eventTitle)
    await event.click()
    await expect(page).toHaveURL(new RegExp(`/work/event/${eventId}(?:\\?|$)`))
    await expect(page.locator('.work-detail')).toHaveAttribute('aria-busy', 'false', { timeout: 15_000 })
    await expect(page.locator('.work-detail .headline h1')).toHaveText(eventTitle)
    await add.click()
    await page.getByRole('link', { name: /^通讯录/ }).click()
    await expect(page.getByRole('tab', { name: '通讯录', exact: true })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByRole('heading', { name: '通讯录' })).toBeVisible({ timeout: 15_000 })
    await expect(page.getByRole('tab')).toHaveCount(4)
    await workTab.click()
    await messageTab.click()
    await expect(messageTab).toHaveAttribute('aria-selected', 'true')
    await snap('tabs-switched')
    await page.reload({ waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('tab')).toHaveCount(4)
    await expect(separator).toHaveAttribute('aria-valuenow', '44')
    await expect(messageTab).toHaveAttribute('aria-selected', 'true')
    await snap('tabs-refresh-restored')

    await page.setViewportSize({ width: 390, height: 900 })
    await expect(agent).toBeHidden()
    await page.getByRole('button', { name: 'Agent', exact: true }).click()
    await expect(agent).toBeVisible()
    await expect(business).toBeHidden()
    await snap('tabs-mobile-agent')
    await page.getByRole('button', { name: '业务', exact: true }).click()
    await expect(agent).toBeHidden()
    await expect(business).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    for (const name of ['消息', '工作台', '通讯录']) {
      const label = page.getByRole('tab', { name, exact: true }).locator('span')
      expect(await label.evaluate(el => el.scrollWidth <= el.clientWidth), name + ' should fit at 390px').toBe(true)
    }
    await snap('tabs-mobile-business')

    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto(`/messages?cid=${revokedConversation}`, { waitUntil: 'domcontentloaded' })
    await expect(page.locator(`#message-${revokedMessageId}`)).toContainText(revokedText, { timeout: 15_000 })
    restore = suspendMembership(sql)
    expect(sql(`SELECT COUNT(*) FROM chat_conversation_member
      WHERE conversation_id=${revokedConversation} AND user_id=${user}`)[0][0]).toBe('0')
    const marker = `live tabs revoked ${Date.now()}-${Math.random().toString(36).slice(2)}`
    const editor = page.getByLabel('消息内容', { exact: true })
    await editor.fill(marker)
    await editor.press('Control+Enter')
    await expect(page.getByText('当前账号无权查看此会话。', { exact: true })).toBeVisible({ timeout: 15_000 })
    await expect(page.getByRole('region', { name: '会话列表' })).not.toContainText(revokedRoom[1])
    await expect(page.locator('#message-' + revokedMessageId)).toHaveCount(0)
    await expect(page.getByLabel('消息内容', { exact: true })).toHaveCount(0)
    expect(sql(`SELECT COUNT(*) FROM chat_message WHERE conversation_id=${revokedConversation}
      AND content=${literal(marker)}`)[0][0]).toBe('0')
    await snap('tabs-membership-revoked')
    await page.reload({ waitUntil: 'domcontentloaded' })
    await expect(page.getByText('当前账号无权查看此会话。', { exact: true })).toBeVisible({ timeout: 15_000 })
    await expect(page.getByRole('region', { name: '会话列表' })).not.toContainText(revokedRoom[1])
    await expect(page.locator('#message-' + revokedMessageId)).toHaveCount(0)
    await expect(page.getByLabel('消息内容', { exact: true })).toHaveCount(0)
    await snap('tabs-membership-revoked-refresh')
  } finally {
    restore?.()
  }
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.goto(`/messages?cid=${revokedConversation}`, { waitUntil: 'domcontentloaded' })
  await expect(page.locator(`#message-${revokedMessageId}`)).toContainText(revokedText, { timeout: 15_000 })
  await snap('tabs-membership-restored')
}
