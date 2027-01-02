import { expect } from '@playwright/test'

// Requires the Iter 3 Agent implementation. Only the model endpoint is stubbed.
export async function agent3({ page, sql, snap }) {
  const panel = page.locator('[data-agent-panel]')
  const count = () => Number(sql('SELECT COUNT(*) FROM wb_task')[0][0])
  const before = count()
  const auditStart = Number(sql('SELECT COALESCE(MAX(id),0) FROM audit_log')[0][0])
  await panel.getByLabel('添加上下文').click()
  const dialog = page.getByRole('dialog', { name: '选择上下文' })
  for (const [name, label] of [['事件','E0002'], ['会话','演练小组 1'], ['消息','MA000803']]) {
    await dialog.getByRole('button', { name, exact: true }).click()
    await dialog.locator('.choices button').filter({ hasText: label }).click()
  }
  await dialog.getByText('完成选择').click()
  const editor = panel.getByLabel('向 Agent 提问')
  await editor.fill('联调摘要审批：总结所选群全部消息，再为所选事件创建复测任务。')
  const start = page.waitForResponse(r => /\/agent\/sessions\/\d+\/runs$/.test(r.url()) && r.request().method() === 'POST')
  await editor.press('Enter')
  const response = await start
  expect(response.status()).toBe(200)
  const { runId } = (await response.json()).data
  expect(Number.isSafeInteger(runId)).toBe(true)
  const refs = JSON.parse(sql('SELECT context_refs FROM agent_run WHERE id=' + runId)[0][0])
  expect(refs).toEqual([{ type:'EVENT',id:2 },{ type:'CONVERSATION',id:4 },{ type:'MESSAGE',id:803 }])
  const card = panel.locator('.editable-approval')
  await expect(card).toBeVisible({ timeout: 18000 })
  await expect(panel.locator('[data-coverage]')).toContainText('覆盖完整')
  expect(count()).toBe(before)
  const text = '核对复测结论并回传记录 ' + runId
  await card.locator('[data-field="text"]').fill(text)
  await page.reload()
  await expect(card.locator('[data-field="text"]')).toHaveValue(text)
  await snap('agent-edit')
  await card.locator('[data-action="confirm-approval"]').click()
  expect(count()).toBe(before)
  await expect(panel.getByRole('dialog', { name: '确认执行' })).toContainText(text)
  await snap('agent-final-arguments')
  // The terminal SSE event can unmount the card before the HTTP response arrives.
  const confirm = page.waitForRequest(r => r.method() === 'POST' && /\/approvals\/\d+\/confirm$/.test(r.url()))
  await panel.locator('[data-action="confirm-final-approval"]').click()
  const confirmed = await confirm
  const args = confirmed.postDataJSON().arguments
  expect(args).toMatchObject({ text, eventId: 2, ownerId: 11, sourceMessageIds: [803] })
  await expect.poll(() => sql('SELECT run_status FROM agent_run WHERE id=' + runId)[0][0]).toBe('SUCCEEDED')
  const [approval] = sql(`SELECT a.decision,a.approved_arguments,c.arguments FROM agent_tool_approval a
    JOIN agent_tool_call c ON c.id=a.tool_call_id WHERE c.run_id=${runId}`)
  expect(approval[0]).toBe('APPROVED')
  expect(JSON.parse(approval[1])).toEqual(args)
  expect(JSON.parse(approval[2]).text).not.toBe(text)
  expect(count()).toBe(before + 1)
  expect(sql('SELECT event_id,task_text,owner_id FROM wb_task ORDER BY id DESC LIMIT 1')[0]).toEqual(['2',text,'11'])
  const audit = sql(`SELECT action_type,result,summary,detail FROM audit_log WHERE id>${auditStart} AND actor_id=11`)
  console.log('Agent', runId, 'audit', audit.map(row => row.slice(0,2)))
  for (const action of ['AGENT_TOOL_APPROVED', 'TASK_CREATED', 'AGENT_TOOL_EXECUTED']) {
    expect(audit.filter(row => row[0] === action && row[1] === 'SUCCESS')).toHaveLength(1)
  }
  expect(audit.find(row => row[0] === 'AGENT_TOOL_APPROVED')[2]).toContain('text')
  expect(JSON.stringify(audit)).not.toContain(text)
  expect(JSON.stringify(audit)).not.toContain(JSON.parse(approval[2]).text)
  await expect(panel).toContainText('联调审批流程已结束')
  await expect(panel.locator('.event-cards')).toContainText('专线复测演练 1')
  await expect(panel.locator('[data-coverage]')).toContainText('2/2')
  await snap('agent-result')
}
