import { expect, test } from '@playwright/test'
import type { components } from '../src/api/generated'

type S = components['schemas']
const at = '2026-12-28T10:20:00+08:00'
const user = {
  id: 8,
  name: '林晓宁',
  account: 'T008',
  role: 'OPS',
  departmentId: 2,
  departmentName: '云网运营部',
  position: '运维人员',
  status: 'ACTIVE',
  sharedGroups: [],
} satisfies S['UserProfile']
const conversation = {
  id: 4,
  code: 'C004',
  name: '高校保障群',
  type: 'GROUP',
  memberCount: 2,
  lastMessage: null,
  hasMention: false,
  canSend: true,
} satisfies S['ConversationSummary']
const source = {
  id: 803,
  code: 'MA000803',
  conversationId: 4,
  senderId: 3,
  senderName: '周明',
  senderPosition: '工程师',
  content: '今晚安排复测，请确认施工窗口。',
  sentAt: at,
} satisfies S['Message']

test('detail tabs, multi-match expansion, source location, ordinary reply and retry', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 })
  const keys: string[] = []
  let replyAttempts = 0
  let questionStatus: S['QuestionStatus'] = 'OPEN'
  const ordinaryMessages: string[] = []
  const question = (id: number, title: string): S['Question'] => ({
    id,
    eventId: 11,
    eventCode: 'YS-1102',
    code: `Q-${String(id).padStart(3, '0')}`,
    title,
    questionText: `${title}？`,
    askedBy: { id: 3, name: '周明' },
    askedAt: at,
    assignee: { id: user.id, name: user.name },
    status: id === 7 ? questionStatus : 'OPEN',
    kind: '询问',
    topic: '窗口',
    sourceMessageIds: [803],
    replies: id === 8 ? [{ id: 81, messageId: 804, repliedBy: { id: 9, name: '刘京文' }, content: '已确认。', createdAt: at }] : [],
  })
  const detail = (): S['WorkbenchDetail'] => ({
    itemType: 'event',
    itemId: 11,
    eventId: 11,
    code: 'YS-1102',
    title: '高校园区专线复测保障',
    updatedAt: at,
    pendingTags: ['等我答'],
    progress: { summary: '两条专线已恢复，第三条等待晚间复测。', evidenceTime: at, messageIds: [803] },
    nextStep: '确认施工窗口后安排复测',
    ownerName: user.name,
    related: true,
    sources: [{ id: 803, code: source.code, conversationId: 4 }],
    questions: [question(7, '确认施工窗口'), question(8, '通知维护组')],
    tasks: [
      { id: 31, code: 'TASK-031', eventId: 11, text: '确认晚间窗口', owner: { id: user.id, name: user.name }, status: 'ASSIGNED', dueText: '今晚', sourceMessageIds: [803], personalTodo: null },
      { id: 32, code: 'TASK-032', eventId: 11, text: '通知维护组', owner: { id: 3, name: '周明' }, status: 'COMPLETED', dueText: '', sourceMessageIds: [803], personalTodo: null },
    ],
    evidence: [{ id: 21, messageId: 803, messageCode: source.code, conversationName: conversation.name, conversationId: 4, senderId: source.senderId, senderName: source.senderName, sentAt: at, summary: '园区侧已完成复测准备', stage: '进展', kind: '进展', useType: 'NORMAL' }],
  })

  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    if (!url.pathname.startsWith('/api/')) return route.continue()
    const ok = (data: unknown) => route.fulfill({ json: { code: 'OK', message: '成功', data, requestId: 'detail-e2e' } })
    const fail = (status: number, code: string) => route.fulfill({ status, json: { code, message: '测试请求失败', requestId: 'detail-e2e' } })
    if (url.pathname === '/api/auth/login') return ok({ user, token: 'detail-token', expiresAt: '2099-01-01T00:00:00Z' })
    if (url.pathname === '/api/auth/me') return ok(user)
    if (url.pathname === '/api/workbench/events') return ok({ items: [{ itemType: 'event', itemId: 11, code: 'YS-1102', title: detail().title, pending: true, pendingTags: ['等我答'], progressSummary: detail().progress.summary, nextStep: detail().nextStep, ownerName: user.name, evidenceTime: at, related: true }], page: 1, pageSize: 6, total: 1, counts: { mine: 1, other: 0, all: 1, pending: 1 } })
    if (url.pathname === '/api/workbench/items/event/11') return ok(detail())
    if (url.pathname === '/api/conversations') return ok({ items: [conversation], page: 1, pageSize: 100, total: 1 })
    if (url.pathname === '/api/conversations/4') return ok(conversation)
    if (url.pathname === '/api/agent/runs/active') return ok(null)
    if (url.pathname === '/api/agent/sessions') return ok({ items: [], page: 1, pageSize: 20, total: 0 })
    if (url.pathname === '/api/messages/803') return ok({ conversation, anchor: source, before: [], after: [] } satisfies S['MessageContext'])
    if (url.pathname === '/api/conversations/4/messages') return ok({ items: [source], hasMore: false, nextBeforeId: null, nextAfterId: null })
    if (url.pathname === '/api/workbench/replies') {
      const body = request.postDataJSON() as S['WorkbenchReplyRequest']
      expect(body).not.toHaveProperty('replyToMessageId')
      expect(body.targetConversationId).toBe(4)
      expect(request.headers()['x-idempotency-key']).toBeTruthy()
      keys.push(request.headers()['x-idempotency-key'] ?? '')
      if (body.questionId === 7) {
        replyAttempts += 1
        if (replyAttempts === 1) return fail(503, 'INTERNAL_ERROR')
        questionStatus = 'REPLIED'
        return ok({ deduplicated: false, message: { ...source, id: 805, code: 'MA000805', senderId: user.id, senderName: user.name, content: body.content, sentAt: at }, question: { id: 7, code: 'Q-007', title: '确认施工窗口', status: questionStatus, eventId: 11 } } satisfies S['WorkbenchReplyResult'])
      }
      expect(body).not.toHaveProperty('questionId')
      ordinaryMessages.push(body.content)
      return ok({ deduplicated: false, message: { ...source, id: 806, code: 'MA000806', senderId: user.id, senderName: user.name, content: body.content, sentAt: at } } satisfies S['WorkbenchReplyResult'])
    }
    if (url.pathname === '/api/chat/stream') return route.fulfill({ contentType: 'text/event-stream', body: ': heartbeat\n\n' })
    errors.push(url.pathname)
    return route.abort()
  })
  const errors: string[] = []

  await page.goto('/login')
  await page.locator('#account').fill(user.account)
  await page.locator('#password').fill('synthetic')
  await Promise.all([
    page.waitForResponse(response => response.url().endsWith('/api/auth/login') && response.ok()),
    page.locator('#password').press('Enter'),
  ])
  await expect(page).not.toHaveURL(/\/login(?:\?|$)/)
  await page.goto('/work/event/11?questions=7,8&tasks=31,32')
  await expect(page.getByRole('tab', { name: /问题单/ })).toBeVisible()
  await expect(page.locator('[data-question-id="7"] .discussion')).toBeVisible()
  await expect(page.locator('[data-question-id="8"] .discussion')).toContainText('已确认。')

  await page.getByRole('tab', { name: /任务/ }).click()
  await expect(page.locator('[data-task-id="31"]')).toHaveAttribute('aria-current', 'true')
  await expect(page.locator('[data-task-id="32"]')).toHaveAttribute('aria-current', 'true')

  await page.getByRole('tab', { name: /问题单/ }).click()
  await page.locator('[data-question-id="7"] .timeline-time').first().click()
  await expect(page).toHaveURL(/\/messages\?.*messageId=803.*from=/)
  await page.goto('/work/event/11?questions=7,8&tasks=31,32')
  await expect(page.getByRole('tab', { name: /问题单/ })).toBeVisible()

  await page.locator('[data-question-id="7"]').getByRole('button', { name: '回复问题' }).click()
  const editor = page.getByRole('textbox', { name: '回复内容' })
  await editor.fill('可以按计划复测。')
  await page.getByRole('button', { name: '发送回复' }).click()
  await expect(page.getByRole('button', { name: '重试发送' })).toBeVisible()
  await page.getByRole('button', { name: '重试发送' }).click()
  await expect(page.locator('.reply-success')).toContainText('已回复 · 待确认')
  expect(keys[0]).toBe(keys[1])

  await page.getByRole('button', { name: '关闭就地回复' }).click()
  await page.getByRole('button', { name: '发送普通消息' }).click()
  const ordinaryTarget = page.locator('select[aria-label="回复到"]')
  const ordinaryButton = page.getByRole('button', { name: '发送回复' })
  await expect(ordinaryTarget).toHaveValue('')
  await editor.fill('这是普通消息。')
  await expect(ordinaryButton).toBeDisabled()
  await ordinaryButton.evaluate((element) => (element as HTMLButtonElement).click())
  await editor.press('Control+Enter')
  expect(ordinaryMessages).toEqual([])
  await ordinaryTarget.selectOption('4')
  await editor.fill('这是普通消息。')
  await expect(ordinaryButton).toBeEnabled()
  await ordinaryButton.click()
  await expect(page.getByText(/已发送到/)).toBeVisible()
  expect(ordinaryMessages).toEqual(['这是普通消息。'])
  expect(errors).toEqual([])
})
