import { test, expect } from '@playwright/test'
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
const peer = { id: 3, name: '周明' }
const conversation = {
  id: 4,
  code: 'C004',
  name: '高校保障群',
  type: 'GROUP',
  memberCount: 2,
  lastMessage: null,
  hasMention: false,
} satisfies S['ConversationSummary']
const anchor = {
  id: 803,
  code: 'MA000803',
  conversationId: 4,
  senderId: 3,
  senderName: peer.name,
  content: '今晚安排复测，请确认施工窗口。',
  sentAt: at,
} satisfies S['Message']
const item = {
  itemType: 'event',
  itemId: 11,
  code: 'YS-1102',
  title: '高校园区专线复测保障',
  pending: true,
  pendingTags: ['等我答', '我要做'],
  progressSummary: '两条专线已恢复，第三条等待晚间复测。',
  nextStep: '确认施工窗口后安排复测',
  ownerName: user.name,
  evidenceTime: at,
  related: true,
} satisfies S['WorkbenchEventSummary']

for (const width of [1440, 1024]) {
  test(`synthetic workbench evidence, task, bound reply and recovery at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    const errors: string[] = []
    page.on('pageerror', (e) => errors.push(e.message))
    let todo: S['PersonalTodo'] | null = null
    const todoWrites: Array<{ text: string; dueDate: string | null }> = []
    let deleteAttempts = 0
    const keys: string[] = []
    const popupKeys: string[] = []
    let releaseDeniedSend!: () => void
    const deniedSend = new Promise<void>((resolve) => {
      releaseDeniedSend = resolve
    })
    const popupMessages: S['Message'][] = [anchor]
    function posted(id: number, content: string) {
      const message = { ...anchor, id, code: 'MA000' + id, senderId: user.id, senderName: user.name, content }
      popupMessages.push(message)
      return message
    }
    const question: S['Question'] = {
      id: 7,
      eventId: 11,
      eventCode: item.code,
      code: 'Q-007',
      title: '确认施工窗口',
      questionText: '今晚可以复测吗？',
      askedBy: peer,
      askedAt: at,
      assignee: { id: user.id, name: user.name },
      status: 'OPEN',
      kind: '询问',
      topic: '窗口',
      sourceMessageIds: [803],
      replies: [],
    }
    const detail = () =>
      ({
        itemId: 11,
        itemType: 'event',
        eventId: 11,
        code: item.code,
        title: item.title,
        related: true,
        pendingTags: item.pendingTags,
        nextStep: item.nextStep,
        ownerName: user.name,
        progress: { summary: item.progressSummary, evidenceTime: at, messageIds: [803] },
        sources: [{ id: 803, code: anchor.code, conversationId: 4 }],
        questions: [question],
        evidence: [
          {
            id: 21,
            messageId: 803,
            messageCode: anchor.code,
            conversationId: 4,
            conversationName: conversation.name,
            senderId: 3,
            senderName: peer.name,
            sentAt: at,
            summary: '园区侧已完成复测准备',
            stage: '复测',
            kind: '进展',
            useType: 'NORMAL',
          },
        ],
        tasks: [
          {
            id: 31,
            code: 'T-031',
            eventId: 11,
            text: '确认晚间窗口后通知维护组',
            owner: { id: user.id, name: user.name },
            status: 'ASSIGNED',
            dueText: '今晚',
            sourceMessageIds: [803],
            personalTodo: todo,
          },
        ],
      }) satisfies S['WorkbenchDetail']
    await page.route('**/api/**', async (route) => {
      const req = route.request()
      const url = new URL(req.url())
      const path = url.pathname
      const ok = (data: unknown) =>
        route.fulfill({ json: { code: 'OK', message: '成功', data, requestId: 'mock' } })
      const fail = (status: number, code: string) =>
        route.fulfill({ status, json: { code, message: '测试请求失败', requestId: 'mock' } })
      if (path === '/api/auth/login')
        return ok({ user, token: 'synthetic', expiresAt: '2099-01-01T00:00:00Z' })
      expect(req.headers().authorization).toBe('Bearer synthetic')
      if (path === '/api/auth/me') return ok(user)
      if (path === '/api/workbench/events') {
        const items = url.searchParams.get('q') === '无匹配' ? [] : [item]
        return ok({
          items,
          page: 1,
          pageSize: 6,
          total: items.length,
          counts: { mine: items.length, other: 0, all: items.length, pending: items.length },
        } satisfies S['WorkbenchEventPage'])
      }
      if (path === '/api/workbench/items/event/11') return ok(detail())
      if (path === '/api/workbench/items/event/12') return fail(403, 'FORBIDDEN')
      if (path === '/api/conversations')
        return ok({ items: [conversation], page: 1, pageSize: 100, total: 1 })
      if (path === '/api/messages/803')
        return ok({ conversation, anchor, before: [], after: [] } satisfies S['MessageContext'])
      if (path === '/api/conversations/4')
        return ok({ ...conversation, members: [user], visibleMessageCount: 1 })
      if (path === '/api/conversations/4/messages') {
        if (req.method() === 'POST') {
          if (req.postDataJSON().content === '权限变更后不应送达。') {
            expect(req.postDataJSON().replyToMessageId).toBe(803)
            await deniedSend
            return fail(404, 'NOT_FOUND')
          }
          expect(req.postDataJSON()).toEqual({ content: '我已看到通知。', replyToMessageId: 803 })
          return ok({ message: posted(805, '我已看到通知。'), deduplicated: false })
        }
        return ok({ items: popupMessages, hasMore: false, nextBeforeId: null, nextAfterId: null })
      }
      if (path === '/api/chat/stream')
        return route.fulfill({ contentType: 'text/event-stream', body: ': heartbeat\n\n' })
      if (path === '/api/workbench/tasks/31/personal-todo') {
        if (req.method() === 'DELETE') {
          deleteAttempts += 1
          if (deleteAttempts === 1) return fail(503, 'INTERNAL_ERROR')
          todo = null
          return ok(null)
        }
        expect(req.method()).toBe('PUT')
        const body = req.postDataJSON()
        todoWrites.push({ text: body.text, dueDate: body.dueDate })
        if (todoWrites.length === 1) return fail(503, 'INTERNAL_ERROR')
        todo = {
          id: 51,
          userId: user.id,
          taskId: 31,
          createdAt: at,
          updatedAt: at,
          text: body.text,
          dueDate: body.dueDate,
        }
        return ok(todo)
      }
      if (path === '/api/workbench/replies') {
        const body = req.postDataJSON()
        if (body.replyToMessageId === 803) {
          expect(body).toEqual({
            targetConversationId: 4,
            questionId: 7,
            content: '施工窗口已确认。',
            replyToMessageId: 803,
          })
          const key = req.headers()['x-idempotency-key']
          expect(key).toBeTruthy()
          popupKeys.push(key)
          if (popupKeys.length === 1) return fail(503, 'INTERNAL_ERROR')
          return ok({
            message: posted(806, body.content),
            deduplicated: false,
            question: { id: 7, eventId: 11, status: 'REPLIED', code: question.code, title: question.title },
          } satisfies S['WorkbenchReplyResult'])
        }
        expect(body).toMatchObject({
          targetConversationId: 4,
          questionId: 7,
          content: '可以按计划复测。',
          citedMessageIds: [803],
        })
        const key = req.headers()['x-idempotency-key']
        expect(key).toBeTruthy()
        keys.push(key)
        if (keys.length === 1) return fail(503, 'INTERNAL_ERROR')
        question.status = 'REPLIED'
        question.replies = [
          {
            id: 62,
            messageId: 804,
            repliedBy: { id: 8, name: user.name },
            content: body.content,
            createdAt: at,
          },
        ]
        return ok({
          message: posted(804, body.content),
          deduplicated: false,
          question: { id: 7, eventId: 11, status: 'REPLIED', code: question.code, title: question.title },
        } satisfies S['WorkbenchReplyResult'])
      }
      errors.push(path)
      await route.abort()
    })
    async function snap(name: string) {
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
      if (process.env.ASTRA_EVIDENCE_DIR)
        await page.screenshot({
          path: `${process.env.ASTRA_EVIDENCE_DIR}/work-${name}-${width}x900.png`,
          animations: 'disabled',
        })
    }
    await page.goto('/login')
    await page.locator('#account').fill(user.account)
    await page.locator('#password').fill('synthetic')
    await page.locator('#password').press('Enter')
    const row = page.locator('[data-item-id="11"]')
    await expect(row).toBeVisible()
    await snap('list')
    await page.locator('input[type=search]').fill('无匹配')
    await expect(page.getByText(/没有匹配/).first()).toBeVisible()
    await page.locator('input[type=search]').fill('园区')
    await expect(row).toBeVisible()
    await row.press('Enter')
    await expect(page.getByRole('heading', { name: item.title })).toBeVisible()
    await page.getByRole('button', { name: '选择该问题' }).click()
    await expect(page.locator('select[aria-label="关联问题"]')).toHaveValue('7')
    await page.reload()
    await expect(page.locator('select[aria-label="关联问题"]')).toHaveValue('7')
    await expect(page.locator('select[aria-label="回复到"]')).toHaveValue('4')
    await snap('detail')
    await page.getByRole('button', { name: '用 AI 助手分析' }).click()
    const assistant = page.getByRole('dialog', { name: 'AI 助手' })
    await expect(assistant.getByRole('textbox')).toHaveValue('@this 分析当前事件的进展、问题与下一步')
    await expect(assistant.getByRole('button', { name: /移除问题/ })).toContainText(question.title)
    await snap('agent')
    await assistant.getByRole('button', { name: /移除@this/ }).click()
    await expect(assistant.getByRole('textbox')).toHaveValue('分析当前事件的进展、问题与下一步')
    await page.keyboard.press('Escape')
    await expect(assistant).toHaveCount(0)
    await page.locator('button[title="MA000803"]').first().click()
    await expect(page.getByText(anchor.content, { exact: true })).toBeVisible()
    await snap('source')
    await page.getByRole('button', { name: '打开会话' }).click()
    const chat = page.getByRole('dialog', { name: '会话弹窗' })
    await expect(chat.getByText(anchor.content, { exact: true })).toBeVisible()
    const startReply = chat.getByRole('button', { name: '去回复' })
    const composer = chat.getByRole('textbox', { name: '消息内容' })
    await expect(composer).toHaveCount(0)
    await expect(startReply).toBeEnabled()
    await expect(chat.locator('#message-803 .anchor-label')).toHaveText('定位消息')
    await snap('chat-read')
    await expect(page).toHaveURL(/\/work\/event\/11\?/)
    await page.keyboard.press('Escape')
    await expect(chat).toHaveCount(0)
    await expect(page.locator('select[aria-label="关联问题"]')).toHaveValue('7')
    await page.locator('[data-action="add-todo"]').click()
    const todoDialog = page.getByRole('dialog')
    await todoDialog.locator('textarea').fill('20 点前确认施工窗口')
    await todoDialog.locator('input[type="date"]').fill('2026-12-29')
    await page.locator('[data-action="save-todo"]').click()
    await expect(todoDialog).toContainText('保存失败，请稍后重试')
    await expect(todoDialog.locator('textarea')).toHaveValue('20 点前确认施工窗口')
    await page.locator('[data-action="save-todo"]').click()
    await expect(page.locator('[data-action="edit-todo"]')).toBeVisible()
    await expect(page.locator('.todo-due')).toContainText('期限 2026-12-29')
    await snap('todo')
    await page.locator('[data-action="edit-todo"]').click()
    await page.getByRole('dialog').locator('textarea').fill('21 点前确认施工窗口')
    await page.getByRole('dialog').locator('input[type="date"]').fill('2026-12-30')
    await page.getByRole('dialog').locator('[data-action="save-todo"]').click()
    await expect(page.locator('.todo-copy')).toContainText('21 点前确认施工窗口')
    await page.locator('[data-action="edit-todo"]').click()
    const removeDialog = page.getByRole('dialog')
    await removeDialog.locator('[data-action="remove-todo"]').click()
    await expect(removeDialog.getByRole('alert')).toContainText('移除失败，请稍后重试')
    await removeDialog.locator('[data-action="remove-todo"]').click()
    await expect(page.locator('[data-action="add-todo"]')).toBeVisible()
    const editor = page.locator('textarea').first()
    await editor.fill('可以按计划复测。')
    await page.locator('button[aria-label="引用证据"]').click()
    await page.locator('input[type=checkbox]:not([data-action="mine-filter"])').first().check()
    await page.locator('[aria-label="完成引用"]').click()
    await page.locator('button[type=submit]').first().click()
    await expect(editor).toHaveValue('可以按计划复测。')
    await page.locator('[aria-label="重试发送"]').click()
    await expect(page.locator('.question .REPLIED')).toBeVisible()
    expect(keys).toHaveLength(2)
    expect(keys[0]).toBe(keys[1])
    await page.getByRole('button', { name: '查看会话' }).click()
    await expect(chat.locator('#message-804')).toContainText('可以按计划复测。')
    await expect(chat.locator('.mode-bar')).toContainText('问题 Q-007')
    await page.keyboard.press('Escape')
    await expect(chat).toHaveCount(0)

    await page.locator('button[title="MA000803"]').first().click()
    await page.getByRole('button', { name: '打开会话' }).click()
    await expect(startReply).toBeEnabled()
    await startReply.press('Enter')
    await expect(composer).toBeFocused()
    await expect(chat.locator('.mode-bar')).toContainText('普通消息不会改变问题状态')
    await expect(chat.locator('.quote-bar')).toContainText(anchor.content)
    await composer.fill('我已看到通知。')
    await chat.getByRole('button', { name: '返回阅读' }).click()
    await expect(startReply).toBeFocused()
    await expect(composer).toHaveCount(0)
    await startReply.press('Enter')
    await expect(composer).toHaveValue('我已看到通知。')
    await composer.press('Control+Enter')
    await expect(chat.locator('#message-805')).toContainText('我已看到通知。')
    await page.keyboard.press('Escape')
    await expect(chat).toHaveCount(0)

    await page.locator('.question .cite').first().click()
    await page.getByRole('button', { name: '打开会话' }).click()
    await startReply.click()
    await expect(chat.locator('.mode-bar')).toContainText('问题 Q-007')
    await expect(chat.getByRole('button', { name: '提及成员' })).toHaveCount(0)
    await expect(chat.locator('.quote-bar')).toContainText(anchor.content)
    await composer.fill('施工窗口已确认。')
    await snap('chat-reply')
    await composer.press('Control+Enter')
    await expect(chat.getByRole('alert')).toContainText('发送失败')
    await expect(composer).toHaveValue('施工窗口已确认。')
    await snap('chat-retry')
    await chat.getByRole('button', { name: '重试', exact: true }).click()
    await expect(chat.locator('#message-806')).toContainText('施工窗口已确认。')
    await expect(chat.locator('.delivery-notice')).toContainText('已回复 · 待确认')
    await expect(composer).toHaveValue('')
    await snap('chat-answered')
    expect(popupKeys).toEqual([popupKeys[0], popupKeys[0]])
    expect(popupKeys[0]).not.toBe(keys[0])
    expect(popupMessages.map((message) => message.id)).toEqual([803, 804, 805, 806])
    await page.keyboard.press('Escape')
    await expect(chat).toHaveCount(0)
    await page.locator('button[title="MA000803"]').first().click()
    await page.getByRole('button', { name: '打开会话' }).click()
    await startReply.click()
    await expect(composer).toHaveValue('')
    await composer.fill('权限变更后不应送达。')
    await composer.press('Control+Enter')
    try {
      await expect(chat.getByRole('button', { name: '关闭会话窗' })).toBeDisabled()
      await page.keyboard.press('Escape')
      await expect(chat).toBeVisible()
    } finally {
      releaseDeniedSend()
    }
    await expect(chat.getByRole('alert')).toContainText('无权查看该会话')
    await expect(chat.locator('article, textarea, .quote-bar')).toHaveCount(0)
    await expect(chat.getByRole('button')).toHaveCount(1)
    await snap('chat-restricted')
    await page.keyboard.press('Escape')
    await expect(chat).toHaveCount(0)
    await page.getByRole('link', { name: '返回列表' }).click()
    await expect(row).toBeVisible()
    await expect(page.locator('input[type=search]')).toHaveValue('园区')
    await page.goto('/work/event/12')
    await expect(page.getByText('无法查看该事项')).toBeVisible()
    await expect(page.getByText(item.title)).toHaveCount(0)
    expect(todoWrites).toEqual([
      // The first PUT fails, so the explicit retry must repeat the same values.
      { text: '20 点前确认施工窗口', dueDate: '2026-12-29' },
      { text: '20 点前确认施工窗口', dueDate: '2026-12-29' },
      { text: '21 点前确认施工窗口', dueDate: '2026-12-30' },
    ])
    expect(deleteAttempts).toBe(2)
    expect(errors).toEqual([])
  })
}
