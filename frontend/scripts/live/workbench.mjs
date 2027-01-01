/**
 * Real-browser workbench smoke flow.
 *
 * The caller provides an already authenticated Playwright page and a synchronous
 * SQL helper.  This deliberately drives the UI only; no requests are mocked or
 * intercepted.
 */
export async function workbench({ page, expect, snap, sql, ids }) {
  const requiredIds = ['conversation', 'event', 'question', 'task', 'message', 'user']
  for (const key of requiredIds) {
    const value = ids?.[key]
    expect(Number.isSafeInteger(value) && value > 0, `ids.${key} must be a positive integer`).toBe(true)
  }

  const conversationId = ids.conversation
  const eventId = ids.event
  const questionId = ids.question
  const taskId = ids.task
  const sourceMessageId = ids.message
  const userId = ids.user

  // Resolve display codes from the database instead of assuming seed business
  // numbers.  The codes are also the stable labels used by the detail page.
  const event = sql(`SELECT id, code, title FROM wb_event WHERE id = ${eventId}`)[0]
  const question = sql(
    `SELECT id, code, event_id, source_conversation_id, status FROM wb_question_thread WHERE id = ${questionId}`,
  )[0]
  const sourceMessage = sql(
    `SELECT id, code, conversation_id FROM chat_message WHERE id = ${sourceMessageId}`,
  )[0]
  const task = sql(`SELECT id, event_id, owner_id, status FROM wb_task WHERE id = ${taskId}`)[0]
  const role = sql(`SELECT role FROM iam_user WHERE id = ${userId}`)[0]

  expect(event?.[0], 'ids.event must exist in wb_event').toBe(String(eventId))
  expect(question?.[0], 'ids.question must exist in wb_question_thread').toBe(String(questionId))
  expect(sourceMessage?.[0], 'ids.message must exist in chat_message').toBe(String(sourceMessageId))
  expect(task?.[0], 'ids.task must exist in wb_task').toBe(String(taskId))
  expect(role?.[0], 'ids.user must be an OPS account').toBe('OPS')

  // These relations make the requested end-to-end flow deterministic: the
  // question is reached from this conversation, the chosen message is both a
  // visible question source and normal event evidence, and the task is an
  // unfinished task owned by the logged-in OPS user.
  expect(question?.[2], 'question must belong to ids.event').toBe(String(eventId))
  expect(question?.[3], 'question source conversation must be ids.conversation').toBe(String(conversationId))
  expect(question?.[4], 'question must start in UNCLAIMED or OPEN for a fresh reply').toMatch(
    /^(UNCLAIMED|OPEN)$/,
  )
  expect(sourceMessage?.[2], 'source message must belong to ids.conversation').toBe(String(conversationId))
  expect(
    Number(
      sql(
        `SELECT COUNT(*) FROM wb_question_source_message WHERE question_id = ${questionId} AND message_id = ${sourceMessageId}`,
      )[0][0],
    ),
    'ids.message must be a source message for ids.question',
  ).toBe(1)
  expect(
    Number(
      sql(
        `SELECT COUNT(*) FROM wb_event_evidence WHERE event_id = ${eventId} AND message_id = ${sourceMessageId} AND use_type = 'NORMAL'`,
      )[0][0],
    ),
    'ids.message must be normal event evidence so it can be cited',
  ).toBe(1)
  expect(task?.[1], 'task must belong to ids.event').toBe(String(eventId))
  expect(task?.[2], 'task owner must be ids.user').toBe(String(userId))
  expect(task?.[3], 'task must be unfinished').not.toBe('COMPLETED')
  expect(
    Number(
      sql(
        `SELECT COUNT(*) FROM chat_conversation_member WHERE conversation_id = ${conversationId} AND user_id = ${userId}`,
      )[0][0],
    ),
    'ids.user must be a member of ids.conversation',
  ).toBe(1)

  const initialReplyCount = Number(
    sql(`SELECT COUNT(*) FROM wb_question_reply WHERE question_id = ${questionId}`)[0][0],
  )
  const initialTodoCount = Number(
    sql(`SELECT COUNT(*) FROM wb_personal_todo WHERE user_id = ${userId} AND task_id = ${taskId}`)[0][0],
  )
  expect(initialTodoCount, 'personal todo seed must be empty for this flow').toBe(0)

  await page.goto(`/messages?cid=${conversationId}`)
  const room = page.getByRole('region', { name: '当前会话' })
  await expect(room).toBeVisible()
  await expect(page.getByRole('button', { name: '会话信息' })).toBeVisible()

  await page.getByRole('button', { name: '会话信息' }).click()
  const related = page.getByRole('region', { name: '相关事项' })
  await expect(related).toBeVisible()
  const relatedEventLink = related.locator(`a[href*="/work/event/${eventId}"][href*="issue=${questionId}"]`)
  await expect(
    relatedEventLink,
    'conversation related item must link to the requested event/question',
  ).toHaveCount(1)
  await relatedEventLink.click()
  await expect(page).toHaveURL(new RegExp(`/work/event/${eventId}(?:[?&].*)?$`))
  // The container exists while the detail skeleton is still showing.  Wait for
  // the real heading and the completed load before looking for source buttons.
  const detail = page.locator('.work-detail')
  await expect(detail).toBeVisible()
  const heading = detail.locator('.headline h1')
  await expect(heading).toBeVisible({ timeout: 15_000 })
  await expect(heading).toHaveText(event[2])
  await expect(detail).toHaveAttribute('aria-busy', 'false')

  const messageCode = sourceMessage[1]
  const questionCode = question[1]
  const findSourceButton = () => page.locator('button.cite').filter({ hasText: messageCode })

  // The detail page intentionally collapses long evidence/question sections.
  // Expand whichever section contains the source before clicking it.
  if ((await findSourceButton().count()) === 0) {
    const more = page.getByRole('button', { name: /展开其余 \d+ 条/ })
    for (let index = 0; index < (await more.count()); index += 1) {
      if (await more.nth(index).isVisible()) await more.nth(index).click()
    }
  }
  const sourceButton = findSourceButton().first()
  await expect(
    sourceButton,
    'event detail must expose the requested source-message citation',
  ).toBeVisible({ timeout: 15_000 })
  await sourceButton.click()

  const sourceDialog = page.locator('dialog.source-message-modal')
  await expect(sourceDialog).toBeVisible()
  await expect(sourceDialog.locator(`[data-message-id="${sourceMessageId}"].anchor`)).toBeVisible()
  await snap('workbench-source-message')
  await sourceDialog.getByRole('button', { name: '关闭消息原文' }).click()
  await expect(sourceDialog).toBeHidden()

  // Select the exact question and target conversation rather than relying on
  // the form's default, then cite the located source when it is available.
  const questionSelect = page.getByRole('combobox', { name: '关联问题' })
  const conversationSelect = page.getByRole('combobox', { name: '回复到' })
  await expect(questionSelect).toBeVisible()
  await expect(conversationSelect).toBeEnabled()
  await questionSelect.selectOption(String(questionId))
  await conversationSelect.selectOption(String(conversationId))
  await expect(conversationSelect).toHaveValue(String(conversationId))

  const citeOpen = page.getByRole('button', { name: '引用证据', exact: true })
  await expect(citeOpen).toBeEnabled()
  await citeOpen.click()
  const citeDialog = page.getByRole('dialog', { name: '引用证据' })
  await expect(citeDialog).toBeVisible()
  const sourceCheckbox = citeDialog.locator(`input[type="checkbox"][value="${sourceMessageId}"]`)
  await expect(sourceCheckbox, 'normal source evidence must be available for citation').toHaveCount(1)
  await sourceCheckbox.check()
  await citeDialog.getByRole('button', { name: '完成引用' }).click()

  const replyText = `Workbench live reply ${Date.now()}`
  await page.getByLabel('回复内容').fill(replyText)
  const sendReply = page.getByRole('button', { name: '发送回复', exact: true })
  await expect(sendReply).toBeEnabled()
  await sendReply.click()
  await expect(page.locator('.reply-success')).toContainText('已发送到')
  await expect(page.locator('.reply-success')).toContainText('已回复 · 待确认')

  const questionCard = page
    .locator('article.question')
    .filter({ has: page.locator('code').filter({ hasText: questionCode }) })
  await expect(questionCard).toContainText('已回复 · 待确认')
  await expect(sql(`SELECT status FROM wb_question_thread WHERE id = ${questionId}`)[0][0]).toBe('REPLIED')

  const replyCount = Number(
    sql(`SELECT COUNT(*) FROM wb_question_reply WHERE question_id = ${questionId}`)[0][0],
  )
  expect(replyCount, 'bound reply must create one wb_question_reply row').toBe(initialReplyCount + 1)
  const latestReply = sql(`
    SELECT r.message_id, r.replied_by, m.conversation_id, m.sender_id
    FROM wb_question_reply r
    JOIN chat_message m ON m.id = r.message_id
    WHERE r.question_id = ${questionId}
    ORDER BY r.id DESC
    LIMIT 1
  `)[0]
  expect(latestReply?.[0], 'bound reply must reference a chat message').toBeTruthy()
  expect(latestReply?.[1], 'bound reply actor must be ids.user').toBe(String(userId))
  expect(latestReply?.[2], 'bound reply message must be in ids.conversation').toBe(String(conversationId))
  expect(latestReply?.[3], 'bound reply message sender must be ids.user').toBe(String(userId))
  await snap('workbench-bound-reply')

  const taskRow = page.locator(`[data-task-id="${taskId}"]`)
  await expect(taskRow, 'event detail must expose the requested personal-todo task').toBeVisible()
  const addTodo = taskRow.getByRole('button', { name: '加入个人待办', exact: true })
  await expect(addTodo).toBeVisible()
  await addTodo.click()
  const todoDialog = page.locator('dialog.todo-dialog')
  await expect(todoDialog).toBeVisible()
  const todoText = `Workbench live todo ${Date.now()}`
  await todoDialog.locator('textarea').fill(todoText)
  await todoDialog.getByRole('button', { name: '保存', exact: true }).click()
  await expect(page.getByRole('status').filter({ hasText: '已保存个人待办' })).toBeVisible()
  await expect(taskRow.locator('.personal-todo')).toContainText(todoText)

  const todo = sql(`
    SELECT user_id, task_id, todo_text
    FROM wb_personal_todo
    WHERE user_id = ${userId} AND task_id = ${taskId}
  `)[0]
  expect(todo, 'saved personal todo must be persisted').toEqual([String(userId), String(taskId), todoText])

  await page.reload({ waitUntil: 'domcontentloaded' })
  await expect(page.locator('.work-detail')).toBeVisible()
  await expect(page.locator('.work-detail')).toHaveAttribute('aria-busy', 'false')
  await expect(page.locator('.work-detail .headline h1')).toHaveText(event[2])
  const refreshedTaskRow = page.locator(`[data-task-id="${taskId}"]`)
  await expect(refreshedTaskRow).toBeVisible()
  await expect(refreshedTaskRow.locator('.personal-todo')).toContainText(todoText)
  await refreshedTaskRow.locator('.personal-todo').scrollIntoViewIfNeeded()
  await expect(
    sql(`SELECT todo_text FROM wb_personal_todo WHERE user_id = ${userId} AND task_id = ${taskId}`)[0][0],
  ).toBe(todoText)
  await snap('workbench-todo-after-refresh')
}
