import { expect, test, type Page } from '@playwright/test'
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
const at = '2027-01-01T10:00:00+08:00'
const expiresAt = new Date(Date.now() + 600_000).toISOString()
const session = { id: 9, title: '园区复测保障', createdAt: at, updatedAt: at } satisfies S['AgentSession']
const run = { id: 12, sessionId: 9, status: 'RUNNING', startedAt: at } satisfies S['AgentRunSummary']
const question = '请创建复测任务'
const trace = { runId: 12, createdAt: at }

function approvalEvents(decided = false): S['AgentTraceEvent'][] {
  const events: S['AgentTraceEvent'][] = [
    { ...trace, seq: 1, type: 'run_started', payload: { runId: 12, sessionId: 9 } },
    {
      ...trace,
      seq: 2,
      type: 'approval_required',
      payload: {
        approvalId: 81,
        toolCallId: 31,
        toolName: 'create_task',
        summary: '今晚核对复测结果',
        expiresAt,
      },
    },
  ]
  if (decided) {
    events.push(
      { ...trace, seq: 3, type: 'approval_decided', payload: { approvalId: 81, decision: 'APPROVED', toolStatus: 'APPROVED' } },
      {
        ...trace,
        seq: 4,
        type: 'tool_result',
        payload: {
          toolCallId: 31,
          toolName: 'create_task',
          status: 'SUCCEEDED',
          resultSummary: '创建成功',
          refs: [{ type: 'TASK', id: 31, eventId: 11, code: 'TASK-031' }],
        },
      },
      { ...trace, seq: 5, type: 'text', payload: { text: '已创建复测任务。', messageId: 102 } },
      { ...trace, seq: 6, type: 'run_finished', payload: { status: 'SUCCEEDED', messageId: 102 } },
    )
  }
  return events
}

async function setup(page: Page, failPendingDetail = false, mixed = false) {
  await page.addInitScript(() => sessionStorage.setItem('astra.session.token', 'synthetic'))
  let decided = false
  let failNextPendingDetail = failPendingDetail
  let pendingReads = 0
  const writes: { path: string; body?: unknown }[] = []
  const errors: string[] = []
  page.on('pageerror', (error) => errors.push(error.message))

  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.slice(4)
    const method = request.method()
    expect(request.headers().authorization).toBe('Bearer synthetic')
    const ok = (data: unknown) => route.fulfill({ json: { code: 'OK', message: '成功', data, requestId: 'synthetic' } })
    if (path === '/workbench/candidates' || path === '/messages/candidates') {
      const event = path.startsWith('/workbench')
      return ok({ items:[event ? {type:'EVENT',id:11,code:'YS-1102',label:'高校专线保障'} : {type:'MESSAGE',id:803,code:'M0803',label:'今晚核对复测结果'}], total:1, page:1, pageSize:10 })
    }
    if (path === '/auth/me') return ok(user)
    if (path === '/agent/runs/active' && method === 'GET') return ok(null)
    if (path === '/conversations' && method === 'GET') return ok({ items: [], total: 0, page: 1, pageSize: 10 })
    if (path === '/workbench/events') {
      return ok({ page: 1, pageSize: 6, total: 0, counts: { mine: 0, other: 0, all: 0, pending: 0 }, items: [] })
    }
    if (path === '/workbench/events/overviews' && method === 'GET') return ok([])
    if (path === '/chat/stream') return route.fulfill({ contentType: 'text/event-stream', body: ': heartbeat\n\n' })
    if (path === '/agent/sessions' && method === 'GET') {
      return ok({ items: [session], total: 1, page: 1, pageSize: 20 })
    }
    if (path === '/agent/sessions' && method === 'POST') return ok(session)
    if (path === '/agent/sessions/9/runs' && method === 'POST') {
      expect(request.postDataJSON()).toEqual({ content: mixed ? '先总结所选消息，再创建复测任务' : question, contextRefs: mixed ? [{type:'EVENT',id:11},{type:'MESSAGE',id:803}] : [] })
      writes.push({ path, body: request.postDataJSON() })
      return ok({ runId: 12, sessionId: 9, userMessageId: 101 })
    }
    if (path === '/agent/sessions/9' && method === 'GET') {
      return ok({
        session,
        nextBeforeMessageId: null,
        messages: [{ id: 101, runId: 12, sessionId: 9, role: 'USER', content: question, createdAt: at }],
        runs: [{ ...run, status: decided ? 'SUCCEEDED' : 'WAITING_APPROVAL' }],
      } satisfies S['AgentSessionDetail'])
    }
    if (path === '/agent/runs/12' && method === 'GET') {
      return ok({
        run: { ...run, status: decided ? 'SUCCEEDED' : 'WAITING_APPROVAL' },
        traceEvents: approvalEvents(decided),
        toolCalls: [],
      } satisfies S['AgentRunDetail'])
    }
    if (path === '/agent/runs/12/stream') {
      const after = Number(url.searchParams.get('afterSeq'))
      const events = approvalEvents(decided).filter((event) => event.seq > after)
      if (mixed && !after) {
        events.splice(1,0,{...trace,seq:2,type:'tool_result',payload:{toolName:'summarize_conversation',toolCallId:30,status:'SUCCEEDED',resultSummary:'已完成摘要',coverage:{scope:'SELECTED',state:'COMPLETE',totalCount:1,readCount:1,processedCount:1}}})
        events[2].seq=3
      }
      const body = events.map((event) => `id: ${event.seq}\nevent: ${event.type}\ndata: ${JSON.stringify(event)}\n\n`).join('')
      return route.fulfill({ contentType: 'text/event-stream', body: body || ': heartbeat\n\n' })
    }
    if (path === '/directory/users' && method === 'GET') {
      return ok({
        items: [{ ...user }],
        page: 1,
        pageSize: 100,
        total: 1,
      } satisfies S['UserPage'])
    }
    if (path === '/agent/approvals/81' && method === 'GET') {
      pendingReads++
      if (failNextPendingDetail) {
        failNextPendingDetail = false
        return route.fulfill({
          status: 500,
          json: { code: 'INTERNAL_ERROR', message: '服务暂时不可用', requestId: 'synthetic' },
        })
      }
      return ok({
        approvalId: 81,
        toolCallId: 31,
        toolName: 'create_task',
        expiresAt,
        missingFields: [],
        proposed: { eventId: 11, text: '核对复测结果', ownerId: null, dueText: null, sourceMessageIds: [803] },
      } satisfies S['PendingApproval'])
    }
    if (path === '/agent/approvals/81/confirm' && method === 'POST') {
      decided = true
      const body = request.postDataJSON()
      writes.push({ path, body })
      return ok({
        approvalId: 81,
        toolCallId: 31,
        decision: 'APPROVED',
        toolStatus: 'APPROVED',
        decidedAt: at,
        expiresAt,
        changedFields: ['text', 'ownerId'],
      } satisfies S['ApprovalResult'])
    }
    errors.push(`${method} ${path}`)
    return route.abort()
  })
  return { errors, writes, get pendingReads() { return pendingReads } }
}

test('restores an editable task approval, submits final arguments, and distinguishes approval from creation', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 })
  const state = await setup(page, false, true)
  await page.goto('/work')
  const panel = page.getByRole('region', { name: 'Agent 工作区' })
  await panel.getByLabel('添加上下文').click()
  const picker = panel.getByRole('dialog', {name:'选择上下文'})
  await picker.getByText(/高校专线保障/).click()
  await picker.getByRole('button',{name:'消息',exact:true}).click()
  await picker.getByText(/今晚核对复测结果/).click()
  await picker.getByText('完成选择').click()
  await panel.getByLabel('向 Agent 提问').fill('先总结所选消息，再创建复测任务')
  await panel.getByLabel('向 Agent 提问').press('Enter')

  const card = panel.locator('.editable-approval')
  await expect(card).toBeVisible()
  await expect(card).toHaveAttribute('data-state', 'pending')
  await card.locator('[data-field="text"]').fill('修订后的复测任务说明')
  await expect(panel.locator('[data-coverage]')).toContainText('覆盖完整')
  await card.locator('[data-field="ownerId"]').selectOption('8')
  await page.reload()
  await expect(card.locator('[data-field="text"]')).toHaveValue('修订后的复测任务说明')
  await expect(card.locator('[data-field="ownerId"]')).toHaveValue('8')
  expect(state.writes).toHaveLength(1)
  await card.locator('[data-action="confirm-approval"]').click()
  await expect(panel.getByRole('dialog', { name: '确认执行' })).toBeVisible()
  await panel.locator('[data-action="confirm-final-approval"]').click()

  await expect.poll(() => state.writes.find((item) => item.path === '/agent/approvals/81/confirm')?.body).toEqual({
    arguments: {
      eventId: 11,
      text: '修订后的复测任务说明',
      ownerId: 8,
      dueText: null,
      sourceMessageIds: [803],
    },
  })
  // AgentAnswer reconciles immediately after the REST result; the run then
  // folds its trace and renders the durable tool result/text instead of
  // keeping the transient editable card mounted.
  await expect(panel).toContainText('已创建复测任务。')
  await expect(panel).toContainText('确认时已修改任务说明')
  await panel.getByRole('button', { name: '查看来源（1）' }).click()
  await expect(panel.getByRole('button', { name: '[1] TASK-031' })).toBeVisible()
  await expect(panel.locator('[data-action="confirm-final-approval"]')).toHaveCount(0)
  expect(state.pendingReads).toBeGreaterThan(0)
  expect(state.errors).toEqual([])
})

test('shows a pending-detail error and retries the owner-only read without resubmitting', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 })
  const state = await setup(page, true)
  await page.goto('/work')
  const panel = page.getByRole('region', { name: 'Agent 工作区' })
  await panel.getByLabel('向 Agent 提问').fill(question)
  await panel.getByLabel('向 Agent 提问').press('Enter')

  const card = panel.locator('.editable-approval')
  await expect(card).toBeVisible()
  await expect(card).toContainText('请求未完成，请稍后重试。')
  await expect(card.locator('[data-action="retry-approval"]')).toBeVisible()
  await card.locator('[data-action="retry-approval"]').click()
  await expect(card.locator('[data-field="text"]')).toHaveValue('核对复测结果')
  expect(state.pendingReads).toBeGreaterThanOrEqual(2)
  expect(state.writes.filter((item) => item.path.endsWith('/confirm'))).toEqual([])
  expect(state.errors).toEqual([])
})
