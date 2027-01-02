// Only the upstream model is simulated. The UI, streams, approvals and writes use Spring.
export async function agent({ page, expect, snap, sql }) {
  const counts = () =>
    sql('SELECT (SELECT COUNT(*) FROM wb_task),(SELECT COUNT(*) FROM wb_question_thread)')[0].map(Number)
  const status = (id) => sql(`SELECT run_status FROM agent_run WHERE id=${id}`)[0]?.[0]
  const modal = page.locator('[data-agent-panel]')
  const editor = modal.getByLabel('向 Agent 提问')
  const confirm = modal.locator('[data-action="confirm-approval"]')
  const reject = modal.locator('[data-action="reject-approval"]')
  async function submit(prompt) {
    await modal.getByRole('button', { name: /新对话/ }).click()
    await editor.fill(prompt)
    const created = page.waitForResponse(
      (r) => r.request().method() === 'POST' && /\/api\/agent\/sessions\/\d+\/runs$/.test(r.url()),
    )
    await editor.press('Enter')
    const response = await created
    expect(response.ok()).toBe(true)
    const {
      data: { runId },
    } = await response.json()
    expect(Number.isSafeInteger(runId)).toBe(true)
    return runId
  }
  async function post(path, body) {
    return page.evaluate(async ({ path, body }) => {
      const r = await fetch(path, {
        method: 'POST',
        headers: { Authorization: 'Bearer ' + sessionStorage.getItem('astra.session.token'), 'Content-Type': 'application/json' },
        body,
      })
      return r.status
    }, { path, body })
  }
  await page.goto('/work')
  for (const mode of ['confirm', 'reject', 'cancel']) {
    const [tasks, questions] = counts()
    const id = await submit('创建专线复测任务，演练 ' + mode)
    await expect(confirm).toBeEnabled({ timeout: 15000 })
    expect(status(id)).toBe('WAITING_APPROVAL')
    expect(counts()).toEqual([tasks, questions])
    const [approval] = sql(
      `SELECT a.id FROM agent_tool_approval a JOIN agent_tool_call c ON c.id=a.tool_call_id WHERE c.run_id=${id} AND c.tool_name='create_task' AND a.decision IS NULL`,
    )
    expect(approval).toBeDefined()
    if (mode === 'confirm') await snap('agent-pending')
    if (mode === 'cancel') {
      // The waiting card has only confirm/reject. Exercise cancellation via the browser API too.
      expect(await post('/api/agent/runs/' + id + '/cancel')).toBe(200)
    } else {
      const path = '/api/agent/approvals/' + approval[0] + '/' + mode
      const accepted = page.waitForResponse((r) => r.url().endsWith(path) && r.request().method() === 'POST')
      await (mode === 'confirm' ? confirm : reject).click()
      if (mode === 'confirm') await modal.locator('[data-action="confirm-final-approval"]').click()
      const result = await accepted
      expect(result.status()).toBe(200)
      await expect.poll(() => status(id), { timeout: 15000 }).toBe('SUCCEEDED')
      if (mode === 'confirm') {
        expect(counts()).toEqual([tasks + 1, questions])
        expect(await post(path, result.request().postData())).toBe(200)
      }
    }
    await expect.poll(() => status(id)).toBe(mode === 'cancel' ? 'CANCELLED' : 'SUCCEEDED')
    const call = sql(`SELECT call_status FROM agent_tool_call WHERE run_id=${id} AND tool_name='create_task'`)
    expect(call).toEqual([[{ confirm: 'SUCCEEDED', reject: 'REJECTED', cancel: 'CANCELLED' }[mode]]])
    expect(counts()).toEqual([tasks + Number(mode === 'confirm'), questions])
    console.log('Run', id, mode, call[0][0], tasks, '->', counts()[0])
    if (mode !== 'cancel') {
      await expect(editor).toBeEnabled({ timeout: 10000 })
      await expect(confirm).toBeHidden()
      await snap('agent-' + mode)
    }
  }
  await page.reload()
  const before = counts()
  const id = await submit('延时创建专线复测任务')
  await modal.locator('button.stop').click()
  await expect.poll(() => status(id)).toBe('CANCELLED')
  await page.waitForTimeout(4500)
  expect(status(id)).toBe('CANCELLED')
  expect(counts()).toEqual(before)
  await expect(modal).toContainText('已停止')
  await snap('agent-stop')
}
