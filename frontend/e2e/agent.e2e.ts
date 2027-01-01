import { test, expect, type Page } from '@playwright/test'
import type { components } from '../src/api/generated'
type S = components['schemas']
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
const at = '2026-12-28T10:20:00+08:00'
const session = { id: 9, title: '园区复测保障', createdAt: at, updatedAt: at } satisfies S['AgentSession']
const run = { id: 12, sessionId: 9, status: 'RUNNING', startedAt: at } satisfies S['AgentRunSummary']
const question = '请创建复测任务'
const text = '已创建 **复测任务**。'
const expiresAt = new Date(Date.now() + 300_000).toISOString()
const trace = { runId: 12, createdAt: at }
const events = [
  { ...trace, seq: 1, type: 'run_started', payload: { runId: 12, sessionId: 9 } },
  { ...trace, seq: 2, type: 'text_delta', payload: { delta: '准备创建' } },
  {
    ...trace,
    seq: 3,
    type: 'tool_call',
    payload: { toolName: 'create_task', toolCallId: 31, readOnly: false, argumentsSummary: '晚间复测' },
  },
  {
    ...trace,
    seq: 4,
    type: 'approval_required',
    payload: {
      approvalId: 81,
      toolCallId: 31,
      toolName: 'create_task',
      summary: '今晚 20 点复测专线',
      expiresAt,
    },
  },
  {
    ...trace,
    seq: 5,
    type: 'approval_decided',
    payload: { approvalId: 81, decision: 'APPROVED', toolStatus: 'APPROVED' },
  },
  {
    ...trace,
    seq: 6,
    type: 'tool_result',
    payload: {
      toolName: 'create_task',
      toolCallId: 31,
      status: 'SUCCEEDED',
      resultSummary: '创建成功',
      refs: [{ type: 'TASK', id: 31, eventId: 11, code: 'T-031' }],
    },
  },
  { ...trace, seq: 7, type: 'text', payload: { text, messageId: 102 } },
  { ...trace, seq: 8, type: 'run_finished', payload: { status: 'SUCCEEDED', messageId: 102 } },
] satisfies S['AgentTraceEvent'][]

const rejectedEvents = [
  ...events.slice(0, 4),
  {
    ...trace,
    seq: 5,
    type: 'approval_decided',
    payload: { approvalId: 81, decision: 'REJECTED', toolStatus: 'REJECTED' },
  },
  {
    ...trace,
    seq: 6,
    type: 'tool_result',
    payload: { toolName: 'create_task', toolCallId: 31, status: 'REJECTED', resultSummary: '用户取消' },
  },
  { ...trace, seq: 7, type: 'text', payload: { text: '已取消本次复测任务创建。', messageId: 102 } },
  { ...trace, seq: 8, type: 'run_finished', payload: { status: 'SUCCEEDED', messageId: 102 } },
] satisfies S['AgentTraceEvent'][]

type Failure = { attempts: number; message: string }

function failedTrace({ attempts, message }: Failure): S['AgentTraceEvent'][] {
  const result: S['AgentTraceEvent'][] = [events[0]]
  for (let i = 0; i < attempts; i++) {
    const tool = { toolCallId: 31 + i, toolName: 'summarize_conversation' } as const
    result.push(
      { ...trace, seq: 2 * i + 2, type: 'tool_call',
        payload: { ...tool, readOnly: true, argumentsSummary: '复测消息' } },
      { ...trace, seq: 2 * i + 3, type: 'tool_result',
        payload: { ...tool, status: 'FAILED', resultSummary: '部分消息不存在或不可访问' } },
    )
  }
  result.push(
    { ...trace, seq: result.length + 1, type: 'error',
      payload: { code: 'INTERNAL_ERROR', message, retryable: false } },
    { ...trace, seq: result.length + 2, type: 'run_finished',
      payload: { status: 'FAILED', errorCode: 'INTERNAL_ERROR' } },
  )
  return result
}

async function setup(page: Page, failure?: Failure) {
  const failureEvents = failure && failedTrace(failure)
  await page.addInitScript(() => sessionStorage.setItem('astra.session.token', 'synthetic'))
  const errors: string[] = []
  const cursors: number[] = []
  const writes: string[] = []
  let created = false
  let complete = false
  let rejected = false
  let deleted = false
  page.on('pageerror', (err) => errors.push(err.message))
  await page.route('**/api/**', async (route) => {
    const req = route.request()
    const url = new URL(req.url())
    const p = url.pathname.slice(4)
    const method = req.method()
    expect(req.headers().authorization).toBe('Bearer synthetic')
    const ok = (data: unknown) =>
      route.fulfill({ json: { code: 'OK', message: '成功', data, requestId: 'synthetic' } })
    if (p === '/auth/me') return ok(user)
    if (p === '/conversations' || p === '/directory/users') return ok({page:1, pageSize:20, total:0, items:[]})
    if (p === '/chat/stream') return route.fulfill({contentType:'text/event-stream', body:': connected\n\n'})
    if (p === '/workbench/events/overviews') return ok([])
    if (p === '/agent/approvals/81' && method === 'GET') {
      if (complete) return route.fulfill({ status:409, json:{code:'APPROVAL_ALREADY_DECIDED',message:'已处理',requestId:'done'} })
      return ok({ approvalId:81, toolCallId:31, toolName:'create_task', expiresAt, missingFields:[],
        proposed:{ eventId:11, text:'晚间复测',ownerId:null,dueText:null,sourceMessageIds:[] } } satisfies S['PendingApproval'])
    }
    if (p === '/workbench/events')
      return ok({
        page: 1,
        pageSize: 6,
        total: 0,
        counts: { mine: 0, other: 0, all: 0, pending: 0 },
        items: [],
      })
    if (p === '/agent/runs/active' && method === 'GET') return ok(null)
    if (p === '/agent/sessions' && method === 'GET') {
      const items = created && !deleted ? [session] : []
      return ok({ items, total: items.length, page: 1, pageSize: 20 })
    }
    if (method !== 'GET') writes.push(p)
    if (p === '/agent/sessions' && method === 'POST') return ok(session)
    if (p === '/agent/sessions/9/runs' && method === 'POST') {
      expect(req.postDataJSON()).toEqual({ content: question, contextRefs: [] })
      created = true
      return ok({ runId: 12, sessionId: 9, userMessageId: 101 })
    }
    if (p === '/agent/sessions/9' && method === 'DELETE') {
      deleted = true
      return ok(null)
    }
    const state = failure ? {
      ...run, status: 'FAILED', errorCode: 'INTERNAL_ERROR', errorMessage: failure.message,
    } satisfies S['AgentRunSummary'] : {
      ...run,
      status: complete ? 'SUCCEEDED' : 'WAITING_APPROVAL',
    } satisfies S['AgentRunSummary']
    if (p === '/agent/sessions/9')
      return ok({
        session,
        nextBeforeMessageId: null,
        messages: [{ id: 101, runId: 12, sessionId: 9, role: 'USER', content: question, createdAt: at }],
        runs: [state],
      } satisfies S['AgentSessionDetail'])
    if (p === '/agent/runs/12')
      return ok({
        run: state,
        traceEvents: failureEvents ?? (rejected ? rejectedEvents : events.slice(0, complete ? 8 : 4)),
        toolCalls: [],
      } satisfies S['AgentRunDetail'])
    if (p === '/agent/runs/12/stream') {
      const after = Number(url.searchParams.get('afterSeq'))
      cursors.push(after)
      // A premature finish must not skip the approval at seq 4. Replay also
      // repeats the last acknowledged text delta to exercise deduplication.
      const chunk = failureEvents ?? (after === 0 ? [events[0], events[1], events[7]] : after === 2 ? events.slice(1, 4) : [])
      const body = chunk
        .map((e) => 'id: ' + e.seq + '\nevent: ' + e.type + '\ndata: ' + JSON.stringify(e) + '\n\n')
        .join('')
      return route.fulfill({ contentType: 'text/event-stream', body: body || ': heartbeat\n\n' })
    }
    if (p === '/agent/approvals/81/reject' && method === 'POST') {
      // The server persisted the rejection, but its response was lost.
      complete = true
      rejected = true
      return route.abort('connectionreset')
    }
    if (p === '/agent/approvals/81/confirm' && method === 'POST') {
      complete = true
      return ok({
        approvalId: 81,
        toolCallId: 31,
        decision: 'APPROVED',
        toolStatus: 'APPROVED',
        decidedAt: at,
        expiresAt,
      } satisfies S['ApprovalResult'])
    }
    errors.push(method + ' ' + p)
    return route.abort()
  })
  return { errors, cursors, writes }
}

for (const failure of [
  { name: 'failure', attempts: 1, message: '超过最大执行步数' },
  { name: 'repeated-failure', attempts: 3, message: '工具重复失败，已停止执行' },
]) {
  test(`public failure survives reload without resubscribing: ${failure.message}`, async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    const { errors, cursors } = await setup(page, failure)
    await page.goto('/work')
    const panel = page.locator('[data-agent-panel]')
    for (const phase of ['live', 'history']) {
      if (phase === 'history') await page.reload()
      if (phase === 'live') {
        const editor = panel.getByLabel('向 Agent 提问')
        await editor.fill(question)
        await editor.press('Enter')
      }
      await expect(panel.locator('[data-status="FAILED"] .failure-block')).toHaveText(failure.message)
      await panel.locator('.trace-toggle[aria-expanded="false"]').click()
      const entries = panel.locator('.trace-item')
      const lastTool = failure.attempts * 2
      await expect(entries).toHaveCount(lastTool + 3)
      await expect(entries.nth(lastTool).locator('.trace-detail')).toHaveText('部分消息不存在或不可访问')
      await expect(entries.nth(lastTool + 1).locator('.trace-detail')).toHaveText(failure.message)
      await expect(entries.getByText('步骤失败', { exact: true })).toHaveCount(1)
      await expect(entries.getByText('回答未完成', { exact: true })).toHaveCount(1)
      await expect(entries.last().locator('.trace-title')).toHaveText('回答未完成')
      if (process.env.ASTRA_EVIDENCE_DIR)
        await page.screenshot({ path: `${process.env.ASTRA_EVIDENCE_DIR}/${failure.name}-${phase}.png`, animations: 'disabled' })
    }
    expect(cursors).toEqual([0])
    expect(errors).toEqual([])
  })
}

for (const width of [1440, 1024]) {
  for (const code of ['AUTH_ACCOUNT_DISABLED', 'TOKEN_EXPIRED', 'FORBIDDEN'] as const) {
    test(`synthetic Agent stream stops on ${code} at ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 900 })
      await page.clock.install()
      const { errors, writes } = await setup(page)
      const attempts: string[] = []
      await page.route('**/api/agent/runs/12/stream**', async (route) => {
        const req = route.request()
        expect(req.headers().authorization).toBe('Bearer synthetic')
        attempts.push(new URL(req.url()).search)
        return route.fulfill({
          status: code === 'FORBIDDEN' ? 403 : 401,
          json: { code, requestId: 'synthetic', message: '拒绝访问' } satisfies S['ApiError'],
        })
      })
      await page.goto('/work')
      const panel = page.locator('[data-agent-panel]')
      const editor = panel.getByLabel('向 Agent 提问')
      await editor.fill(question)
      await editor.press('Enter')
      if (code === 'FORBIDDEN') {
        await expect(panel.getByRole('alert')).toContainText('无权访问')
        await expect(panel.getByText(question, { exact: true })).toHaveCount(0)
        await expect(panel.getByRole('button', { name: '重新连接' })).toHaveCount(0)
        await expect(editor).toHaveValue('')
        await expect(page).toHaveURL(/\/work$/)
      } else {
        const reason = code === 'AUTH_ACCOUNT_DISABLED' ? 'disabled' : 'expired'
        await expect(page).toHaveURL(new RegExp('/login[?]reason=' + reason + '$'))
        await expect(panel).toHaveCount(0)
      }
      expect(await page.evaluate(() => !!sessionStorage.getItem('astra.session.token'))).toBe(
        code === 'FORBIDDEN',
      )
      await page.clock.fastForward(65_000)
      expect(attempts).toEqual(['?afterSeq=0'])
      expect(writes).toEqual(['/agent/sessions', '/agent/sessions/9/runs'])
      expect(errors).toEqual([])
      const dir = process.env.ASTRA_EVIDENCE_DIR
      if (dir)
        await page.screenshot({
          path: dir + '/agent-' + code + '-' + width + 'x900.png',
          animations: 'disabled',
        })
    })
  }

  test(
    'synthetic Agent reconciles a lost rejection response without repeating the write at ' + width + 'px',
    async ({ page }) => {
      await page.setViewportSize({ width, height: 900 })
      const { errors, writes } = await setup(page)
      await page.goto('/work')
      const panel = page.locator('[data-agent-panel]')
      const editor = panel.getByLabel('向 Agent 提问')
      await editor.fill(question)
      await editor.press('Enter')
      const cancel = panel.locator('[data-action="reject-approval"]')
      await expect(cancel).toBeEnabled()
      await expect(panel.getByRole('button', { name: '停止' })).toHaveCount(0)
      await cancel.click()
      await expect(panel.locator('.editable-approval')).toHaveCount(0)
      await expect(panel.locator('.answer-body')).toHaveText('已取消本次复测任务创建。')
      await expect(editor).toBeEnabled()
      await panel.getByRole('button', { name: '历史会话', exact: true }).click()
      await expect(panel.getByLabel('搜索会话')).toBeVisible()
      await panel.getByRole('button', { name: '历史会话', exact: true }).click()
      await expect(panel.locator('.answer-body')).toHaveText('已取消本次复测任务创建。')
      await panel.locator('[data-action="toggle-trace"][aria-expanded="false"]').click()
      await expect(panel.locator('.approval-card')).toHaveAttribute('data-state', 'rejected')
      await expect(panel.getByRole('button', { name: '确认执行' })).toHaveCount(0)
      await expect(cancel).toHaveCount(0)
      expect(writes).toEqual(['/agent/sessions', '/agent/sessions/9/runs', '/agent/approvals/81/reject'])
      expect(errors).toEqual([])
      const dir = process.env.ASTRA_EVIDENCE_DIR
      if (dir)
        await page.screenshot({ path: dir + '/agent-rejected-' + width + 'x900.png', animations: 'disabled' })
    },
  )

  test('synthetic Agent replay, approval, recovery and history at ' + width + 'px', async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    const { errors, cursors, writes } = await setup(page)
    const snap = async (name: string) => {
      const dir = process.env.ASTRA_EVIDENCE_DIR
      if (dir)
        await page.screenshot({
          path: dir + '/agent-' + name + '-' + width + 'x900.png',
          animations: 'disabled',
        })
    }
    await page.goto('/work')
    const panel = page.locator('[data-agent-panel]')
    const editor = panel.getByLabel('向 Agent 提问')
    await expect(editor).toBeEnabled()
    await editor.fill('问'.repeat(501))
    await expect(panel.getByText('内容过长，请精简到 500 字以内')).toBeVisible()
    await expect(panel.getByRole('button', { name: '发送' })).toBeDisabled()
    await editor.fill(question)
    await editor.press('Enter')
    const confirm = panel.locator('[data-action="confirm-approval"]')
    await expect(confirm).toBeEnabled()
    await expect(panel.locator('.answer-body')).toHaveText('准备创建')
    expect(cursors.slice(0, 2)).toEqual([0, 2])
    await expect(panel.getByRole('button', { name: /新对话/ })).toBeDisabled()
    await expect(editor).toBeDisabled()
    await snap('approval')
    await expect(confirm).toBeEnabled()
    await expect.poll(() => cursors).toContain(4)
    expect(writes).toEqual(['/agent/sessions', '/agent/sessions/9/runs'])
    await confirm.click()
    await panel.locator('[data-action="confirm-final-approval"]').click()
    await expect(panel.locator('.answer-body strong')).toHaveText('复测任务')
    await expect(editor).toBeEnabled()
    await expect(panel.getByText(question, { exact: true })).toHaveCount(1)
    await snap('success')
    await panel.locator('[data-action="toggle-trace"][aria-expanded="false"]').click()
    await expect(panel.locator('.approval-card')).toContainText('已确认 · 执行成功')
    await panel.getByRole('button', { name: '历史会话', exact: true }).click()
    await expect(panel.getByLabel('搜索会话')).toBeVisible()
    await snap('history')
    await panel.getByLabel('删除会话 ' + session.title).click()
    await expect(panel.getByText('还没有会话记录')).toBeVisible()
    await expect(panel.getByText(question, { exact: true })).toHaveCount(0)
    expect(writes).toEqual([
      '/agent/sessions',
      '/agent/sessions/9/runs',
      '/agent/approvals/81/confirm',
      '/agent/sessions/9',
    ])
    expect(errors).toEqual([])
  })
}
