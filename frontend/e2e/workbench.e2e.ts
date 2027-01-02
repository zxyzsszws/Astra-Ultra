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
const peer = { id: 3, name: '周明' }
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

for (const width of [1440, 1600, 1024]) {
  test(`synthetic workbench list, detail, replies and personal todo at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    const errors: string[] = []
    page.on('pageerror', (error) => errors.push(error.message))
    let todo: S['PersonalTodo'] | null = null
    const todoWrites: Array<{ text: string; dueDate: string | null }> = []
    let deleteAttempts = 0
    const replyKeys: string[] = []
    const ordinaryMessages: string[] = []
    let replyAttempts = 0
    let questionStatus: S['QuestionStatus'] = 'OPEN'
    const questionReplies: S['QuestionReply'][] = []

    const question = (): S['Question'] => ({
      id: 7,
      eventId: 11,
      eventCode: item.code,
      code: 'Q-007',
      title: '确认施工窗口',
      questionText: '今晚可以复测吗？',
      askedBy: peer,
      askedAt: at,
      assignee: { id: user.id, name: user.name },
      status: questionStatus,
      kind: '询问',
      topic: '窗口',
      sourceMessageIds: [803],
      replies: questionReplies,
    })
    const detail = () =>
      ({
        itemId: 11,
        itemType: 'event',
        eventId: 11,
        code: item.code,
        title: item.title,
        updatedAt: at,
        related: true,
        pendingTags: item.pendingTags,
        nextStep: item.nextStep,
        ownerName: user.name,
        progress: { summary: item.progressSummary, evidenceTime: at, messageIds: [803] },
        sources: [{ id: 803, code: anchor.code, conversationId: 4 }],
        questions: [question()],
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
      if (!path.startsWith('/api/')) return route.continue()
      const ok = (data: unknown) =>
        route.fulfill({ json: { code: 'OK', message: '成功', data, requestId: 'workbench-e2e' } })
      const fail = (status: number, code: string) =>
        route.fulfill({ status, json: { code, message: '测试请求失败', requestId: 'workbench-e2e' } })

      if (path === '/api/auth/login') return ok({ user, token: 'synthetic', expiresAt: '2099-01-01T00:00:00Z' })
      if (path === '/api/auth/me') return ok(user)
      expect(req.headers().authorization).toBe('Bearer synthetic')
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
      if (path === '/api/conversations') return ok({ items: [conversation], page: 1, pageSize: 100, total: 1 })
      if (path === '/api/conversations/4') return ok({ ...conversation, members: [user], visibleMessageCount: 1 })
      if (path === '/api/messages/803') return ok({ conversation, anchor, before: [], after: [] } satisfies S['MessageContext'])
      if (path === '/api/conversations/4/messages') return ok({ items: [anchor], hasMore: false, nextBeforeId: null, nextAfterId: null })
      if (path === '/api/agent/runs/active') return ok(null)
      if (path === '/api/agent/sessions') return ok({ items: [], page: 1, pageSize: 20, total: 0 })
      if (path === '/api/chat/stream') return route.fulfill({ contentType: 'text/event-stream', body: ': heartbeat\n\n' })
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
        const body = req.postDataJSON() as S['WorkbenchReplyRequest']
        expect(body.targetConversationId).toBe(4)
        expect(req.headers()['x-idempotency-key']).toBeTruthy()
        if (body.questionId === 7) {
          expect(body).toMatchObject({ targetConversationId: 4, questionId: 7, content: '可以按计划复测。', citedMessageIds: [803] })
          replyAttempts += 1
          replyKeys.push(req.headers()['x-idempotency-key'] ?? '')
          if (replyAttempts === 1) return fail(503, 'INTERNAL_ERROR')
          questionStatus = 'REPLIED'
          questionReplies.splice(0, questionReplies.length, {
            id: 62,
            messageId: 804,
            repliedBy: { id: user.id, name: user.name },
            content: body.content,
            createdAt: at,
          })
          return ok({
            message: { ...anchor, id: 804, code: 'MA000804', senderId: user.id, senderName: user.name, content: body.content },
            deduplicated: false,
            question: { id: 7, eventId: 11, status: 'REPLIED', code: 'Q-007', title: '确认施工窗口' },
          } satisfies S['WorkbenchReplyResult'])
        }
        expect(body).not.toHaveProperty('questionId')
        ordinaryMessages.push(body.content)
        return ok({
          message: { ...anchor, id: 805, code: 'MA000805', senderId: user.id, senderName: user.name, content: body.content },
          deduplicated: false,
        } satisfies S['WorkbenchReplyResult'])
      }
      errors.push(path)
      return route.abort()
    })

    await page.goto('/login')
    await page.locator('#account').fill(user.account)
    await page.locator('#password').fill('synthetic')
    await Promise.all([
      page.waitForResponse((response) => response.url().endsWith('/api/auth/login') && response.ok()),
      page.locator('#password').press('Enter'),
    ])
    await page.goto('/work')
    const row = page.locator('[data-item-id="11"]')
    await expect(row).toBeVisible()
    const workbenchSearch = page.getByRole('searchbox', { name: '搜索工作台' })
    await workbenchSearch.fill('无匹配')
    await expect(page.getByText(/没有匹配/).first()).toBeVisible()
    await workbenchSearch.fill('园区')
    await expect(row).toBeVisible()
    await row.press('Enter')
    await expect(page.getByRole('heading', { name: item.title })).toBeVisible()
    await page.getByRole('button', { name: '选择该问题' }).click()
    await expect(page.getByRole('button', {name:'关闭就地回复'})).toBeVisible()
    await expect(page.locator('select[aria-label="回复到"]')).toHaveValue('4')
    const editor = page.getByLabel('回复内容')
    await editor.fill('本地草稿应保留。')
    await page.reload()
    await page.locator('[data-question-id="7"]').getByRole('button', { name: '回复问题' }).click()
    await expect(editor).toHaveValue('本地草稿应保留。')
    await editor.fill('')

    await page.locator('button[title="MA000803"]').first().click()
    await expect(page).toHaveURL(/\/messages\?.*messageId=803.*from=/)
    await page.goto('/work/event/11?questions=7&filter=mine&q=%E5%9B%AD%E5%8C%BA&page=1')
    await expect(page.getByRole('heading', { name: item.title })).toBeVisible()

    await page.getByRole('tab', { name: /任务/ }).click()
    await page.locator('[data-action="add-todo"]').click()
    const todoDialog = page.getByRole('dialog')
    await todoDialog.locator('textarea').fill('20 点前确认施工窗口')
    await todoDialog.locator('input[type="date"]').fill('2026-12-29')
    await todoDialog.locator('[data-action="save-todo"]').click()
    await expect(todoDialog).toContainText('保存失败，请稍后重试')
    await expect(todoDialog.locator('textarea')).toHaveValue('20 点前确认施工窗口')
    await todoDialog.locator('[data-action="save-todo"]').click()
    await expect(page.locator('[data-action="edit-todo"]')).toBeVisible()
    await expect(page.locator('.todo-due')).toContainText('期限 2026-12-29')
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

    await page.getByRole('tab', { name: /问题单/ }).click()
    await page.locator('[data-question-id="7"]').getByRole('button', { name: '回复问题' }).click()
    await editor.fill('可以按计划复测。')
    await page.locator('button[aria-label="引用证据"]').click()
    await page.locator('input[type=checkbox]').first().check()
    await page.locator('[aria-label="完成引用"]').click()
    await page.getByRole('button', { name: '发送回复', exact: true }).click()
    await expect(page.getByRole('button', { name: '重试发送' })).toBeVisible()
    await page.getByRole('button', { name: '重试发送' }).click()
    await expect(page.locator('[data-question-id="7"] .status-text[data-status="REPLIED"]')).toBeVisible()
    expect(replyKeys).toHaveLength(2)
    expect(replyKeys[0]).toBe(replyKeys[1])

    await page.getByRole('button', { name: '关闭就地回复' }).click()
    await page.getByRole('button', { name: '发送普通消息' }).click()
    const ordinaryTarget = page.locator('select[aria-label="回复到"]')
    const ordinaryButton = page.getByRole('button', { name: '发送回复', exact: true })
    await expect(ordinaryTarget).toHaveValue('')
    await editor.fill('我已看到通知。')
    await expect(ordinaryButton).toBeDisabled()
    await ordinaryButton.evaluate((element) => (element as HTMLButtonElement).click())
    await editor.press('Control+Enter')
    expect(ordinaryMessages).toEqual([])
    await ordinaryTarget.selectOption('4')
    await editor.fill('我已看到通知。')
    await expect(ordinaryButton).toBeEnabled()
    await ordinaryButton.click()
    await expect(page.locator('.reply-success')).toContainText('已发送到')
    expect(ordinaryMessages).toEqual(['我已看到通知。'])

    await page.getByRole('link', { name: '返回列表' }).click()
    await expect(row).toBeVisible()
    await expect(workbenchSearch).toHaveValue('园区')
    await page.goto('/work/event/12')
    await expect(page.getByText('无法查看该事项')).toBeVisible()
    await expect(page.getByText(item.title)).toHaveCount(0)
    expect(todoWrites).toEqual([
      { text: '20 点前确认施工窗口', dueDate: '2026-12-29' },
      { text: '20 点前确认施工窗口', dueDate: '2026-12-29' },
      { text: '21 点前确认施工窗口', dueDate: '2026-12-30' },
    ])
    expect(deleteAttempts).toBe(2)
    expect(errors).toEqual([])
  })
}
