import { randomBytes } from 'node:crypto'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'

const sleep = (milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds))
const sqlLiteral = (value) => `'${String(value).replaceAll("'", "''")}'`

/**
 * M4 second batch: admin/business isolation edges, Skill management and model
 * configuration against the real Spring prod + MySQL + Stub LLM environment.
 * The UI is driven for admin flows.  B2 runtime checks use the business user's
 * browser-authenticated API because the P0 Agent dialog intentionally has no
 * Skill selector (the choice is a server-side/default concern).
 */
export async function m4extra({ page, expect, snap, sql, password, baseURL, width }) {
  const evidenceDir = join(process.env.ASTRA_EVIDENCE_DIR, `${width}x900`)
  mkdirSync(evidenceDir, { recursive: true })
  const browser = page.context().browser()
  const contexts = []
  let bPage
  const apiChecks = []
  const requests = []
  const writeRequests = []
  const modelRequestFlags = []
  const adminPrefix = '/api/admin/'

  const onResponse = (response) => {
    try {
      const path = new URL(response.url()).pathname
      if (path.startsWith(adminPrefix))
        requests.push({
          method: response.request().method(),
          path,
          status: response.status(),
        })
    } catch {
      // Ignore malformed URLs.
    }
  }
  const onRequest = (request) => {
    try {
      const url = new URL(request.url())
      const path = url.pathname
      if (path.startsWith(adminPrefix) && request.method() !== 'GET')
        writeRequests.push(request.method() + ' ' + path)
      if (request.method() === 'PUT' && path === '/api/admin/model-config') {
        const body = request.postDataJSON()
        modelRequestFlags.push({
          kind: 'PUT',
          hasApiKey: Boolean(body.apiKey),
          model: body.model,
          temperature: body.temperature,
        })
      }
      if (request.method() === 'POST' && path === '/api/admin/model-config/test') {
        const body = request.postDataJSON()
        modelRequestFlags.push({
          kind: 'TEST',
          hasApiKey: Boolean(body.apiKey),
          model: body.model,
          baseUrl: body.baseUrl,
        })
      }
    } catch {
      // Ignore non-JSON or unrelated requests.
    }
  }
  page.on('response', onResponse)
  page.on('request', onRequest)

  function track(label, result, status, code) {
    apiChecks.push({ label, status: result.status, code: result.body?.code ?? null })
    expect(result.status, label + ' HTTP status').toBe(status)
    if (code) expect(result.body?.code, label + ' business code').toBe(code)
    return result
  }

  async function browserFetch(
    targetPage,
    path,
    { method = 'GET', data, headers = {}, timeout = 20000 } = {},
  ) {
    return targetPage.evaluate(
      async ({ path, method, data, headers, timeout }) => {
        const token = sessionStorage.getItem('astra.session.token')
        const merged = { ...headers }
        if (token) merged.Authorization = 'Bearer ' + token
        if (data !== undefined) merged['Content-Type'] = 'application/json'
        const controller = new AbortController()
        const timer = setTimeout(() => controller.abort(), timeout)
        try {
          const response = await fetch(path, {
            method,
            headers: merged,
            body: data === undefined ? undefined : JSON.stringify(data),
            signal: controller.signal,
          })
          let body = null
          try {
            body = await response.json()
          } catch {
            // Keep null when the response is not JSON.
          }
          return { status: response.status, body }
        } catch (error) {
          return { status: 0, body: null, error: String(error) }
        } finally {
          clearTimeout(timer)
        }
      },
      { path, method, data, headers, timeout },
    )
  }

  async function openContext() {
    const context = await browser.newContext({ baseURL, viewport: { width, height: 900 } })
    contexts.push(context)
    const targetPage = await context.newPage()
    targetPage.setDefaultTimeout(10_000)
    return targetPage
  }

  async function loginAs(targetPage, account, landing) {
    await targetPage.goto('/login')
    await targetPage.locator('#account').fill(account)
    await targetPage.locator('#password').fill(password)
    await targetPage.locator('#password').press('Enter')
    await targetPage.waitForURL(landing)
    await expect(targetPage.getByRole('navigation', { name: '主导航' })).toBeVisible()
  }

  async function waitRun(targetPage, runId, statuses, timeout = 20000) {
    const deadline = Date.now() + timeout
    let last
    while (Date.now() < deadline) {
      last = await browserFetch(targetPage, `/api/agent/runs/${runId}`)
      if (last.status === 200 && statuses.includes(last.body?.data?.run?.status))
        return last.body.data
      await sleep(250)
    }
    throw new Error(
      'Run ' + runId + ' did not reach ' + statuses.join('/') + ': ' + (last?.body?.data?.run?.status ?? last?.status),
    )
  }

  async function newAgentRun(targetPage, content, skillId) {
    const created = await browserFetch(targetPage, '/api/agent/sessions', {
      method: 'POST',
      data: { title: 'M4 合成联调' },
    })
    expect(created.status, 'create agent session').toBe(200)
    const sessionId = created.body.data.id
    expect(Number.isSafeInteger(sessionId)).toBe(true)
    const run = await browserFetch(targetPage, `/api/agent/sessions/${sessionId}/runs`, {
      method: 'POST',
      data: { content, skillId },
    })
    return { sessionId, result: run }
  }

  const taskCount = () => Number(sql('SELECT COUNT(*) FROM wb_task')[0][0])
  const localDate = (offset) =>
    page.evaluate((days) => {
      const value = new Date()
      value.setDate(value.getDate() + days)
      const pad = (part) => String(part).padStart(2, '0')
      return `${value.getFullYear()}-${pad(value.getMonth() + 1)}-${pad(value.getDate())}`
    }, offset)
  const auditRows = page.getByTestId('audit-row')
  const waitAuditResponse = (predicate = () => true) =>
    page.waitForResponse(
      (response) =>
        response.request().method() === 'GET' &&
        new URL(response.url()).pathname === '/api/admin/audit-logs' &&
        predicate(new URL(response.url()).searchParams),
      { timeout: 15_000 },
    )
  const waitAuditIdle = () =>
    expect(page.locator('.table-card')).toHaveAttribute('aria-busy', 'false', { timeout: 15_000 })

  let skillId
  let skillName
  let skillDescription
  let skillPrompt
  let modelKey1
  let modelKey2

  try {
    // ================= B1: admin cannot use business endpoints =================
    await page.goto('/work', { waitUntil: 'domcontentloaded' })
    await expect(page).toHaveURL(/\/403\?area=business/)
    await page.goto('/messages', { waitUntil: 'domcontentloaded' })
    await expect(page).toHaveURL(/\/403\?area=business/)
    await page.goto('/admin/users', { waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('heading', { name: '用户与权限' })).toBeVisible()

    const messageCountBefore = Number(sql('SELECT COUNT(*) FROM chat_message')[0][0])
    const deniedMarker = 'ADMIN_DENY_' + Date.now()
    const adminDenied = [
      ['B1 admin GET conversations', '/api/conversations?page=1&pageSize=20', {}],
      ['B1 admin GET conversation messages', '/api/conversations/4/messages', {}],
      [
        'B1 admin POST message',
        '/api/conversations/4/messages',
        {
          method: 'POST',
          data: { content: deniedMarker },
          headers: { 'X-Idempotency-Key': 'm4-admin-' + Date.now() },
        },
      ],
      ['B1 admin GET chat stream', '/api/chat/stream', { timeout: 5000 }],
      ['B1 admin GET workbench list', '/api/workbench/events?page=1&pageSize=20', {}],
      ['B1 admin GET workbench item', '/api/workbench/items/event/2', {}],
      ['B1 admin GET agent sessions', '/api/agent/sessions?page=1&pageSize=20', {}],
    ]
    for (const [label, path, options] of adminDenied) {
      const result = await browserFetch(page, path, options)
      track(label, result, 403, 'FORBIDDEN')
    }
    expect(Number(sql('SELECT COUNT(*) FROM chat_message')[0][0])).toBe(messageCountBefore)
    expect(
      Number(sql(`SELECT COUNT(*) FROM chat_message WHERE content=${sqlLiteral(deniedMarker)}`)[0][0]),
    ).toBe(0)

    // Synthetic fixtures for user pagination, duplicate-click and ambiguous actor.
    sql(`INSERT INTO iam_user(id,account,password_hash,name,department_id,position,role,status,leader_id,is_builtin)
         SELECT 401,'LIVEAMB1',password_hash,'重名合成员',1,'合成员','OPS','ACTIVE',NULL,0 FROM iam_user WHERE id=12;
         INSERT INTO iam_user(id,account,password_hash,name,department_id,position,role,status,leader_id,is_builtin)
         SELECT 402,'LIVEAMB2',password_hash,'重名合成员',1,'合成员','FRONTLINE','ACTIVE',NULL,0 FROM iam_user WHERE id=12;`)
    for (let index = 0; index < 40; index += 1) {
      const id = 301 + index
      const account = 'LIVEM4' + String(index + 1).padStart(2, '0')
      const name = '边界合成' + String(index + 1).padStart(2, '0')
      const role = ['FRONTLINE', 'OPS', 'MANAGER'][index % 3]
      const status = index % 5 === 0 ? 'DISABLED' : 'ACTIVE'
      sql(`INSERT INTO iam_user(id,account,password_hash,name,department_id,position,role,status,leader_id,is_builtin)
           SELECT ${id},'${account}',password_hash,'${name}',1,'边界演练岗','${role}','${status}',NULL,0 FROM iam_user WHERE id=12;`)
    }
    expect(Number(sql('SELECT COUNT(*) FROM iam_user')[0][0])).toBe(45)

    const usersResponseWait = (pageNumber) =>
      page.waitForResponse(
        (response) => {
          const url = new URL(response.url())
          return (
            url.pathname === '/api/admin/users' &&
            response.request().method() === 'GET' &&
            url.searchParams.get('page') === String(pageNumber)
          )
        },
        { timeout: 15_000 },
      )
    const [usersFirstResponse] = await Promise.all([
      usersResponseWait(1),
      page.goto('/admin/users', { waitUntil: 'domcontentloaded' }),
    ])
    expect(usersFirstResponse.status()).toBe(200)
    await expect(page.locator('.users .card')).toHaveAttribute('aria-busy', 'false')
    await expect(page.locator('.users .card > footer')).toContainText('1 / 3')
    await expect(page.getByRole('button', { name: '上一页', exact: true })).toBeDisabled()
    const doubleClickWait = usersResponseWait(2)
    await page.getByRole('button', { name: '下一页', exact: true }).dblclick()
    expect((await doubleClickWait).status()).toBe(200)
    await expect(page.locator('.users .card')).toHaveAttribute('aria-busy', 'false')
    await expect(page.locator('.users .card > footer')).toContainText('2 / 3')
    await expect(page.locator('[data-user-id]')).toHaveCount(20)
    const thirdPageWait = usersResponseWait(3)
    await page.getByRole('button', { name: '下一页', exact: true }).click()
    expect((await thirdPageWait).status()).toBe(200)
    await expect(page.locator('.users .card')).toHaveAttribute('aria-busy', 'false')
    await expect(page.locator('.users .card > footer')).toContainText('3 / 3')
    await expect(page.locator('[data-user-id]')).toHaveCount(5)
    await expect(page.getByRole('button', { name: '下一页', exact: true })).toBeDisabled()
    await expect(page.getByRole('button', { name: '上一页', exact: true })).toBeEnabled()
    await snap('m4-users-pagination-boundary')

    // Audit API failure once (fault injection) then real retry.
    let auditFaultUsed = false
    const auditFaultHandler = async (route) => {
      if (!auditFaultUsed) {
        auditFaultUsed = true
        await route.fulfill({
          status: 503,
          contentType: 'application/json',
          body: JSON.stringify({
            code: 'INTERNAL_ERROR',
            message: 'synthetic fault injection',
            requestId: 'synthetic-fault',
          }),
        })
        return
      }
      await route.continue()
    }
    await page.route('**/api/admin/audit-logs*', auditFaultHandler)
    const faultResponseWait = page.waitForResponse(
      (response) => new URL(response.url()).pathname === '/api/admin/audit-logs',
    )
    await page.goto('/admin/audit', { waitUntil: 'domcontentloaded' })
    expect((await faultResponseWait).status()).toBe(503)
    await expect(page.getByRole('alert')).toContainText('审计日志加载失败', { timeout: 15_000 })
    await expect(page.getByRole('button', { name: '重试', exact: true })).toBeVisible()
    const retryAuditWait = waitAuditResponse((params) => params.get('page') === '1')
    await page.getByRole('button', { name: '重试', exact: true }).click()
    expect((await retryAuditWait).status()).toBe(200)
    await waitAuditIdle()
    await expect(auditRows).toHaveCount(20)
    await page.unroute('**/api/admin/audit-logs*', auditFaultHandler)
    expect(auditFaultUsed).toBe(true)

    // Reverse dates: submit disabled and explained, no request sent.
    const today = await localDate(0)
    const yesterday = await localDate(-1)
    const invalidDateRequestsBefore = writeRequests.length
    await page.getByTestId('filter-from').fill(today)
    await page.getByTestId('filter-to').fill(yesterday)
    await expect(page.getByRole('button', { name: '查询', exact: true })).toBeDisabled()
    await expect(page.getByRole('alert')).toContainText('结束日期不能早于开始日期')
    expect(writeRequests.length).toBe(invalidDateRequestsBefore)

    // Ambiguous operator name -> explicit message; exact account resolves.
    await page.getByTestId('filter-from').fill(yesterday)
    await page.getByTestId('filter-to').fill(today)
    await page.getByTestId('filter-actor').fill('重名合成员')
    await page.getByTestId('filter-submit').click()
    await expect(page.getByRole('alert')).toContainText('匹配到多个账号，请输入完整账号后查询。', {
      timeout: 15_000,
    })
    await page.getByTestId('filter-actor').fill('LIVEAMB1')
    const actorResolvedWait = waitAuditResponse((params) => params.get('actorId') === '401')
    await page.getByTestId('filter-submit').click()
    const actorResolved = await actorResolvedWait
    expect(actorResolved.status()).toBe(200)
    await waitAuditIdle()
    await snap('m4-audit-actor-exact')

    // Audit pagination boundaries.
    const resetWait = waitAuditResponse((params) => !params.has('actorId'))
    await page.getByTestId('filter-reset').click()
    expect((await resetWait).status()).toBe(200)
    await waitAuditIdle()
    const auditFull = await browserFetch(page, '/api/admin/audit-logs?page=1&pageSize=20')
    expect(auditFull.status).toBe(200)
    const auditPages = Math.max(1, Math.ceil(auditFull.body.data.total / 20))
    expect(auditPages).toBeGreaterThan(1)
    await expect(page.getByRole('button', { name: '上一页', exact: true })).toBeDisabled()
    const lastPageWait = waitAuditResponse((params) => params.get('page') === String(auditPages))
    await page.getByRole('button', { name: `第 ${auditPages} 页`, exact: true }).click()
    expect((await lastPageWait).status()).toBe(200)
    await waitAuditIdle()
    await expect(page.getByRole('button', { name: '下一页', exact: true })).toBeDisabled()
    const firstPageWait = waitAuditResponse((params) => params.get('page') === '1')
    await page.getByRole('button', { name: '第 1 页', exact: true }).click()
    expect((await firstPageWait).status()).toBe(200)
    await waitAuditIdle()
    await expect(page.getByRole('button', { name: '上一页', exact: true })).toBeDisabled()
    await snap('m4-audit-pagination-boundary')

    // Business user context for B1 read-only contrast + B2/B3 runtime checks.
    bPage = await openContext()
    await loginAs(bPage, 'LIVE012', '**/work')
    const businessList = await browserFetch(bPage, '/api/conversations?page=1&pageSize=20')
    track('B1 business GET conversations', businessList, 200, 'OK')
    for (const [label, path, options] of [
      ['B1 business GET skills admin', '/api/admin/skills', {}],
      ['B1 business GET model admin', '/api/admin/model-config', {}],
      [
        'B1 business POST skill admin',
        '/api/admin/skills',
        {
          method: 'POST',
          data: {
            name: 'denied',
            description: 'denied',
            promptTemplate: 'denied',
            allowedTools: ['analyze_event'],
            enabled: true,
          },
        },
      ],
    ]) {
      const result = await browserFetch(bPage, path, options)
      track(label, result, 403, 'FORBIDDEN')
    }

    // ================= B2: Skill management =================
    // B2/B3 runtime needs a valid local Stub model; B3 later deletes the row to
    // exercise the first-save path, so seed it here as well for safe retries.
    const initialModelKey = randomBytes(18).toString('hex')
    const seededModel = await browserFetch(page, '/api/admin/model-config', {
      method: 'PUT',
      data: {
        baseUrl: 'http://127.0.0.1:18481/v1',
        model: 'astra-live-stub',
        apiKey: initialModelKey,
        temperature: 0.3,
        maxTokens: 2048,
        timeoutSeconds: 50,
      },
    })
    track('B2 ensure Stub model config', seededModel, 200, 'OK')

    await page.goto('/admin/skills', { waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('heading', { name: 'Skill 管理' })).toBeVisible()
    await expect(page.locator('.skill-list[aria-busy="true"]')).toHaveCount(0)
    const skillWritesBefore = writeRequests.length
    await page.locator('[data-action="create-skill"]').click()
    const editor = page.locator('[data-modal="skill-editor"]')
    await expect(editor).toBeVisible()
    await expect(page.locator('#skill-name')).toBeFocused()
    await page.locator('[data-action="save-skill"]').click()
    await expect(page.locator('#skill-name-error')).toContainText('请输入 Skill 名称')
    await expect(page.locator('#skill-description-error')).toContainText('请输入 Skill 说明')
    await expect(page.locator('#skill-prompt-error')).toContainText('请输入系统提示词模板')
    await expect(page.locator('#skill-tools-error')).toContainText('请至少选择 1 个 Tool')
    expect(writeRequests.length).toBe(skillWritesBefore)
    await editor.getByRole('button', { name: '取消', exact: true }).click()
    await expect(editor).toHaveCount(0)

    skillName = '合成技能' + String(Date.now()).slice(-5)
    skillDescription = 'M4 合成技能说明'
    skillPrompt = '仅用于联调：依据可见证据归纳，不编造事实。'
    await page.locator('[data-action="create-skill"]').click()
    await expect(editor).toBeVisible()
    await page.locator('#skill-name').fill(skillName)
    await page.locator('#skill-description').fill(skillDescription)
    await page.locator('#skill-promptTemplate').fill(skillPrompt)
    await editor.locator('input[type="checkbox"][value="analyze_event"]').check()
    await editor.locator('input[type="checkbox"][value="create_task"]').check()
    const createSkillWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        new URL(response.url()).pathname === '/api/admin/skills',
    )
    await editor.locator('[data-action="save-skill"]').click()
    const createSkillResponse = await createSkillWait
    expect(createSkillResponse.status()).toBe(200)
    const createdSkill = (await createSkillResponse.json()).data
    skillId = createdSkill.id
    expect(Number.isSafeInteger(skillId)).toBe(true)
    expect(createdSkill.allowedTools).toEqual(['analyze_event', 'create_task'])
    expect(createdSkill.enabled).toBe(true)
    await expect(editor).toHaveCount(0)
    const card = page.locator(`.skill-card[data-skill-id="${skillId}"]`)
    await expect(card).toContainText(skillName)
    await expect(card).toContainText(skillDescription)
    await expect(card.locator('.status-tag')).toHaveText('启用')
    const skillRows = () =>
      sql(`SELECT name,description,prompt_template,allowed_tools,enabled FROM agent_skill WHERE id=${skillId}`)[0]
    let dbSkill = skillRows()
    expect(dbSkill[0]).toBe(skillName)
    expect(dbSkill[1]).toBe(skillDescription)
    expect(dbSkill[2]).toBe(skillPrompt)
    expect(dbSkill[3]).toContain('analyze_event')
    expect(dbSkill[3]).toContain('create_task')
    expect(dbSkill[4]).toBe('1')
    await snap('m4-skills-created')

    await page.reload({ waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('heading', { name: 'Skill 管理' })).toBeVisible()
    await page.getByTestId('skills-search').fill(skillName)
    await expect(page.locator(`.skill-card[data-skill-id="${skillId}"]`)).toContainText(skillName)
    await page.getByTestId('skills-search').fill('')

    // Cancel edit must not write.
    await page.locator(`.skill-card[data-skill-id="${skillId}"] [data-action="edit-skill"]`).click()
    await expect(editor).toBeVisible()
    const writesBeforeCancel = writeRequests.length
    await page.locator('#skill-description').fill('取消的编辑说明')
    await editor.getByRole('button', { name: '取消', exact: true }).click()
    await expect(editor).toHaveCount(0)
    expect(writeRequests.length).toBe(writesBeforeCancel)
    await expect(page.locator(`.skill-card[data-skill-id="${skillId}"]`)).toContainText(skillDescription)

    // Edit real fields and persist.
    await page.locator(`.skill-card[data-skill-id="${skillId}"] [data-action="edit-skill"]`).click()
    await expect(editor).toBeVisible()
    skillDescription = 'M4 合成技能说明（已编辑）'
    skillPrompt = '仅用于联调：根据可见证据归纳，并标注仍需核对的信息。'
    await page.locator('#skill-description').fill(skillDescription)
    await page.locator('#skill-promptTemplate').fill(skillPrompt)
    const updateSkillWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PUT' &&
        new URL(response.url()).pathname === `/api/admin/skills/${skillId}`,
    )
    await editor.locator('[data-action="save-skill"]').click()
    const updateSkillResponse = await updateSkillWait
    expect(updateSkillResponse.status()).toBe(200)
    await expect(editor).toHaveCount(0)
    await expect(page.locator(`.skill-card[data-skill-id="${skillId}"]`)).toContainText(skillDescription)
    expect(skillRows()[1]).toBe(skillDescription)
    expect(skillRows()[2]).toBe(skillPrompt)

    // Duplicate name is rejected by the server and kept in the editor.
    await page.locator('[data-action="create-skill"]').click()
    await expect(editor).toBeVisible()
    await page.locator('#skill-name').fill(skillName)
    await page.locator('#skill-description').fill('重复名称演练')
    await page.locator('#skill-promptTemplate').fill('重复名称演练模板')
    await editor.locator('input[type="checkbox"][value="analyze_event"]').check()
    const duplicateWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        new URL(response.url()).pathname === '/api/admin/skills',
    )
    await editor.locator('[data-action="save-skill"]').click()
    expect((await duplicateWait).status()).toBe(409)
    await expect(page.getByTestId('editor-server-error')).toContainText('已存在同名 Skill')
    await expect(editor).toHaveCount(1)
    expect(Number(sql(`SELECT COUNT(*) FROM agent_skill WHERE name=${sqlLiteral(skillName)}`)[0][0])).toBe(1)
    await editor.getByRole('button', { name: '取消', exact: true }).click()

    // Runtime positive: allowed write tool still requires the real approval flow.
    const tasksBeforePositive = taskCount()
    const positiveCreate = await newAgentRun(
      bPage,
      '创建专线复测任务，演练 skill 允许的写入工具',
      skillId,
    )
    expect(positiveCreate.result.status, 'positive run create').toBe(200)
    const positiveRunId = positiveCreate.result.body.data.runId
    const positiveDetail = await waitRun(bPage, positiveRunId, ['WAITING_APPROVAL'])
    expect(positiveDetail.run.skillId).toBe(skillId)
    const positiveTool = positiveDetail.toolCalls.find((tool) => tool.toolName === 'create_task')
    expect(positiveTool?.approvalId).toBeTruthy()
    expect(positiveTool.status).toBe('PENDING_APPROVAL')
    expect(taskCount()).toBe(tasksBeforePositive)
    const rejectResult = await browserFetch(
      bPage,
      `/api/agent/approvals/${positiveTool.approvalId}/reject`,
      { method: 'POST' },
    )
    track('B2 reject allowed write tool', rejectResult, 200, 'OK')
    const afterReject = await waitRun(bPage, positiveRunId, ['SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMEOUT'])
    expect(afterReject.run.status).not.toBe('WAITING_APPROVAL')
    expect(taskCount()).toBe(tasksBeforePositive)
    expect(
      sql(`SELECT call_status FROM agent_tool_call WHERE run_id=${positiveRunId} AND tool_name='create_task'`),
    ).toEqual([['REJECTED']])

    // Edit whitelist down to a read-only tool.
    await page.locator(`.skill-card[data-skill-id="${skillId}"] [data-action="edit-skill"]`).click()
    await expect(editor).toBeVisible()
    await editor.locator('input[type="checkbox"][value="create_task"]').uncheck()
    await expect(editor.locator('input[type="checkbox"][value="analyze_event"]')).toBeChecked()
    const whitelistWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PUT' &&
        new URL(response.url()).pathname === `/api/admin/skills/${skillId}`,
    )
    await editor.locator('[data-action="save-skill"]').click()
    expect((await whitelistWait).status()).toBe(200)
    await expect(editor).toHaveCount(0)
    expect(skillRows()[3]).toBe('["analyze_event"]')

    // Runtime negative: stub proposes a write tool that the Skill does not allow.
    const negativeCreate = await newAgentRun(bPage, 'M4越权演练：请创建任务', skillId)
    expect(negativeCreate.result.status, 'negative run create').toBe(200)
    const negativeRunId = negativeCreate.result.body.data.runId
    await waitRun(bPage, negativeRunId, ['SUCCEEDED', 'FAILED', 'TIMEOUT', 'CANCELLED'])
    const negativeCall = sql(
      `SELECT call_status, error_message FROM agent_tool_call
       WHERE run_id=${negativeRunId} AND tool_name='create_task'`,
    )[0]
    expect(negativeCall?.[0]).toBe('FAILED')
    expect(negativeCall?.[1]).toContain('工具不在当前 Skill 允许列表内')
    expect(taskCount()).toBe(tasksBeforePositive)

    // Non-registered tool through admin API is rejected without changing the Skill.
    const invalidSkill = await browserFetch(page, `/api/admin/skills/${skillId}`, {
      method: 'PUT',
      data: {
        name: skillName,
        description: skillDescription,
        promptTemplate: skillPrompt,
        allowedTools: ['analyze_event', 'not_a_registered_tool'],
        enabled: true,
      },
    })
    track('B2 invalid Skill tool', invalidSkill, 400, 'VALIDATION_ERROR')
    expect(skillRows()[3]).toBe('["analyze_event"]')

    // Disable -> runtime rejected -> enable again.
    const toggleCard = page.locator(`.skill-card[data-skill-id="${skillId}"]`)
    await toggleCard.locator('[data-action="toggle-skill"]').click()
    const confirm = page.locator('[data-modal="skill-confirm"]')
    await expect(confirm).toBeVisible()
    await confirm.getByRole('button', { name: '取消', exact: true }).click()
    await expect(confirm).toHaveCount(0)
    expect(skillRows()[4]).toBe('1')
    await toggleCard.locator('[data-action="toggle-skill"]').click()
    await expect(confirm).toBeVisible()
    const disableWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PATCH' &&
        new URL(response.url()).pathname === `/api/admin/skills/${skillId}/enabled`,
    )
    await confirm.locator('[data-action="confirm-disable"]').click()
    expect((await disableWait).status()).toBe(200)
    await expect(confirm).toHaveCount(0)
    await expect(toggleCard.locator('.status-tag')).toHaveText('已停用')
    expect(skillRows()[4]).toBe('0')
    await snap('m4-skills-disabled')
    const disabledCreate = await newAgentRun(bPage, '停用 Skill 演练', skillId)
    track('B2 disabled Skill run', disabledCreate.result, 400, 'VALIDATION_ERROR')

    const enableWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PATCH' &&
        new URL(response.url()).pathname === `/api/admin/skills/${skillId}/enabled`,
    )
    await toggleCard.locator('[data-action="toggle-skill"]').click()
    expect((await enableWait).status()).toBe(200)
    await expect(toggleCard.locator('.status-tag')).toHaveText('启用')
    expect(skillRows()[4]).toBe('1')

    // Missing Skill id through the same business API.
    const missingSession = await browserFetch(bPage, '/api/agent/sessions', {
      method: 'POST',
      data: { title: 'M4 missing skill' },
    })
    expect(missingSession.status).toBe(200)
    const missingRun = await browserFetch(
      bPage,
      `/api/agent/sessions/${missingSession.body.data.id}/runs`,
      { method: 'POST', data: { content: '不存在的 Skill 演练', skillId: 999999 } },
    )
    track('B2 missing Skill run', missingRun, 400, 'VALIDATION_ERROR')
    await snap('m4-skills-final')

    // ================= B3: model configuration =================
    modelKey1 = randomBytes(18).toString('hex')
    modelKey2 = randomBytes(18).toString('hex')
    sql('DELETE FROM agent_model_config')
    const modelPageWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'GET' &&
        new URL(response.url()).pathname === '/api/admin/model-config',
    )
    await page.goto('/admin/model', { waitUntil: 'domcontentloaded' })
    expect((await modelPageWait).status()).toBe(200)
    await expect(page.getByTestId('model-config-form')).toBeVisible()
    await expect(page.getByTestId('unconfigured-notice')).toBeVisible()
    await page.locator('#model-base-url').fill('http://127.0.0.1:18481/v1')
    await page.locator('#model-name').fill('astra-live-stub')
    await page.locator('#model-api-key').fill(modelKey1)
    await page.locator('#model-temperature').fill('0.25')
    await page.locator('#model-max-tokens').fill('1024')
    await page.locator('#model-timeout').fill('45')

    const testBeforeSaveWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        new URL(response.url()).pathname === '/api/admin/model-config/test',
    )
    await page.locator('[data-action="test-model-config"]').click()
    const testBeforeSave = await testBeforeSaveWait
    expect(testBeforeSave.status()).toBe(200)
    expect((await testBeforeSave.json()).data.success).toBe(true)
    await expect(page.getByTestId('connection-result')).toContainText('成功')
    expect(Number(sql('SELECT COUNT(*) FROM agent_model_config')[0][0])).toBe(0)

    const firstSaveWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PUT' &&
        new URL(response.url()).pathname === '/api/admin/model-config',
    )
    await page.locator('[data-action="save-model-config"]').click()
    const saveConfirm = page.getByTestId('save-confirm-dialog')
    await expect(saveConfirm).toBeVisible()
    await saveConfirm.locator('[data-action="confirm-save-model-config"]').click()
    const firstSave = await firstSaveWait
    expect(firstSave.status()).toBe(200)
    const firstConfig = (await firstSave.json()).data
    expect(firstConfig.hasApiKey).toBe(true)
    expect(firstConfig.apiKeyMasked).toBeTruthy()
    expect(JSON.stringify(firstConfig)).not.toContain(modelKey1)
    expect(firstConfig.baseUrl).toBe('http://127.0.0.1:18481/v1')
    expect(firstConfig.model).toBe('astra-live-stub')
    await expect(page.getByTestId('api-key-masked')).toBeVisible()
    await expect(page.getByTestId('api-key-masked')).not.toContainText(modelKey1)
    await expect(page.getByTestId('model-toast')).toContainText('模型配置已保存')
    {
      const row = sql('SELECT api_key_encrypted, updated_by FROM agent_model_config LIMIT 1')[0]
      expect(row[0]).not.toBe(modelKey1)
      expect(row[0]).not.toContain(modelKey1)
    }
    const cipher1 = sql('SELECT api_key_encrypted FROM agent_model_config LIMIT 1')[0][0]
    const mask1 = firstConfig.apiKeyMasked

    // Reload: only the server mask is returned/rendered.
    const reloadModelWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'GET' &&
        new URL(response.url()).pathname === '/api/admin/model-config',
    )
    await page.reload({ waitUntil: 'domcontentloaded' })
    const reloaded = await reloadModelWait
    const reloadedConfig = (await reloaded.json()).data
    expect(JSON.stringify(reloadedConfig)).not.toContain(modelKey1)
    expect(reloadedConfig.hasApiKey).toBe(true)
    expect(reloadedConfig.apiKeyMasked).toBe(mask1)
    await expect(page.locator('#model-temperature')).toHaveValue('0.25')
    await expect(page.getByTestId('api-key-masked')).not.toContainText(modelKey1)
    await snap('m4-model-masked')

    // Cancel/restore must not write.
    const putsBeforeRestore = writeRequests.filter((entry) => entry === 'PUT /api/admin/model-config').length
    await page.locator('#model-temperature').fill('0.33')
    await page.locator('[data-action="restore-model-config"]').click()
    await expect(page.locator('#model-temperature')).toHaveValue('0.25')
    expect(writeRequests.filter((entry) => entry === 'PUT /api/admin/model-config').length).toBe(putsBeforeRestore)
    await page.locator('#model-temperature').fill('0.34')
    await page.locator('[data-action="save-model-config"]').click()
    await expect(saveConfirm).toBeVisible()
    await saveConfirm.locator('[data-action="cancel-save-confirm"]').click()
    await expect(saveConfirm).toHaveCount(0)
    expect(writeRequests.filter((entry) => entry === 'PUT /api/admin/model-config').length).toBe(putsBeforeRestore)
    await page.locator('[data-action="restore-model-config"]').click()
    await expect(page.locator('#model-temperature')).toHaveValue('0.25')

    // Save without an API key: request omits apiKey and stored ciphertext is kept.
    const flagsBeforeNoKey = modelRequestFlags.length
    await page.locator('#model-temperature').fill('0.4')
    const noKeyWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PUT' &&
        new URL(response.url()).pathname === '/api/admin/model-config',
    )
    await page.locator('[data-action="save-model-config"]').click()
    await expect(saveConfirm).toBeVisible()
    await saveConfirm.locator('[data-action="confirm-save-model-config"]').click()
    const noKeyResponse = await noKeyWait
    expect(noKeyResponse.status()).toBe(200)
    const noKeyConfig = (await noKeyResponse.json()).data
    expect(noKeyConfig.hasApiKey).toBe(true)
    expect(noKeyConfig.apiKeyMasked).toBe(mask1)
    expect(noKeyConfig.temperature).toBeCloseTo(0.4, 5)
    const noKeyFlags = modelRequestFlags.slice(flagsBeforeNoKey).filter((item) => item.kind === 'PUT')
    expect(noKeyFlags.at(-1)?.hasApiKey).toBe(false)
    expect(sql('SELECT api_key_encrypted FROM agent_model_config LIMIT 1')[0][0]).toBe(cipher1)
    await expect(page.getByTestId('api-key-masked')).not.toContainText(modelKey1)

    // Client-side invalid input: no request; direct invalid API: 400 VALIDATION_ERROR.
    const putsBeforeInvalid = writeRequests.filter((entry) => entry === 'PUT /api/admin/model-config').length
    await page.locator('#model-name').fill('')
    await page.locator('[data-action="save-model-config"]').click()
    await expect(page.locator('#model-name-error')).toContainText('请输入模型名称')
    await expect(saveConfirm).toHaveCount(0)
    expect(writeRequests.filter((entry) => entry === 'PUT /api/admin/model-config').length).toBe(putsBeforeInvalid)
    await page.locator('#model-name').fill('astra-live-stub')
    const invalidModel = await browserFetch(page, '/api/admin/model-config', {
      method: 'PUT',
      data: {
        baseUrl: 'http://127.0.0.1:18481/v1',
        model: 'astra-live-stub',
        temperature: 5,
        maxTokens: 1024,
        timeoutSeconds: 45,
      },
    })
    track('B3 invalid model temperature', invalidModel, 400, 'VALIDATION_ERROR')
    expect(sql('SELECT api_key_encrypted FROM agent_model_config LIMIT 1')[0][0]).toBe(cipher1)

    // Explicitly replace the key.
    await page.locator('[data-action="change-api-key"]').click()
    await expect(page.locator('#model-api-key')).toBeVisible()
    await page.locator('#model-api-key').fill(modelKey2)
    const replaceWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PUT' &&
        new URL(response.url()).pathname === '/api/admin/model-config',
    )
    await page.locator('[data-action="save-model-config"]').click()
    await expect(saveConfirm).toBeVisible()
    await saveConfirm.locator('[data-action="confirm-save-model-config"]').click()
    const replaceResponse = await replaceWait
    expect(replaceResponse.status()).toBe(200)
    const replacedConfig = (await replaceResponse.json()).data
    expect(replacedConfig.hasApiKey).toBe(true)
    expect(JSON.stringify(replacedConfig)).not.toContain(modelKey2)
    expect(replacedConfig.apiKeyMasked).not.toBe(mask1)
    const replaceFlags = modelRequestFlags.filter((item) => item.kind === 'PUT').at(-1)
    expect(replaceFlags?.hasApiKey).toBe(true)
    const cipher2 = sql('SELECT api_key_encrypted FROM agent_model_config LIMIT 1')[0][0]
    expect(cipher2).not.toBe(cipher1)
    expect(cipher2).not.toBe(modelKey2)
    expect(cipher2).not.toContain(modelKey2)

    // Test connectivity with the stored/replaced key: no apiKey in the request.
    const flagsBeforeTest = modelRequestFlags.length
    const storedTestWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        new URL(response.url()).pathname === '/api/admin/model-config/test',
    )
    await page.locator('[data-action="test-model-config"]').click()
    const storedTest = await storedTestWait
    expect(storedTest.status()).toBe(200)
    expect((await storedTest.json()).data.success).toBe(true)
    const testFlags = modelRequestFlags.slice(flagsBeforeTest).filter((item) => item.kind === 'TEST')
    expect(testFlags.at(-1)?.hasApiKey).toBe(false)
    await expect(page.getByTestId('connection-result')).toContainText('成功')

    // Temporary test parameters must not alter the saved configuration.
    const savedModelBeforeTemp = await browserFetch(page, '/api/admin/model-config')
    await page.locator('#model-name').fill('astra-live-stub-temp')
    const tempTestWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        new URL(response.url()).pathname === '/api/admin/model-config/test',
    )
    await page.locator('[data-action="test-model-config"]').click()
    const tempTest = await tempTestWait
    expect(tempTest.status()).toBe(200)
    expect((await tempTest.json()).data.success).toBe(true)
    const savedModelAfterTemp = await browserFetch(page, '/api/admin/model-config')
    expect(savedModelAfterTemp.body.data.model).toBe('astra-live-stub')
    expect(savedModelAfterTemp.body.data.baseUrl).toBe('http://127.0.0.1:18481/v1')
    expect(savedModelAfterTemp.body.data.apiKeyMasked).toBe(savedModelBeforeTemp.body.data.apiKeyMasked)
    await page.locator('[data-action="restore-model-config"]').click()
    await expect(page.locator('#model-name')).toHaveValue('astra-live-stub')

    // Connection failure with a closed local port; saved config remains unchanged.
    const tempBase = await browserFetch(page, '/api/admin/model-config')
    await page.locator('#model-base-url').fill('http://127.0.0.1:18482/v1')
    await page.locator('#model-timeout').fill('3')
    const failTestWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        new URL(response.url()).pathname === '/api/admin/model-config/test',
    )
    await page.locator('[data-action="test-model-config"]').click()
    const failTest = await failTestWait
    expect(failTest.status()).toBe(200)
    expect((await failTest.json()).data.success).toBe(false)
    await expect(page.getByTestId('connection-result')).toContainText('失败')
    await snap('m4-model-test-failed')
    const savedAfterFail = await browserFetch(page, '/api/admin/model-config')
    expect(savedAfterFail.body.data.baseUrl).toBe('http://127.0.0.1:18481/v1')
    expect(savedAfterFail.body.data.model).toBe('astra-live-stub')
    expect(savedAfterFail.body.data.apiKeyMasked).toBe(tempBase.body.data.apiKeyMasked)
    await page.locator('[data-action="restore-model-config"]').click()
    await expect(page.locator('#model-base-url')).toHaveValue('http://127.0.0.1:18481/v1')

    // No key in audit pages, rendered page, or our local service logs.
    const allAudits = []
    for (let auditPage = 1; ; auditPage += 1) {
      const pageResult = await browserFetch(
        page,
        `/api/admin/audit-logs?page=${auditPage}&pageSize=100`,
      )
      expect(pageResult.status).toBe(200)
      allAudits.push(...pageResult.body.data.items)
      if (allAudits.length >= pageResult.body.data.total || pageResult.body.data.items.length === 0)
        break
    }
    const auditJson = JSON.stringify(allAudits)
    expect(auditJson).not.toContain(modelKey1)
    expect(auditJson).not.toContain(modelKey2)
    const pageText = await page.locator('body').innerText()
    expect(pageText).not.toContain(modelKey1)
    expect(pageText).not.toContain(modelKey2)
    const runRoot = join(process.env.ASTRA_EVIDENCE_DIR, '..')
    for (const name of ['spring.out.log', 'spring.err.log', 'stub.log', 'stub.err.log']) {
      let content = ''
      try {
        content = readFileSync(join(runRoot, name), 'utf8')
      } catch {
        // Optional log.
      }
      expect(content).not.toContain(modelKey1)
      expect(content).not.toContain(modelKey2)
    }

    // Runtime uses the saved model config after B3 (business API with the
    // enabled read-only Skill, so the stub returns plain text).
    const runtimeCreate = await newAgentRun(bPage, '配置生效验证', skillId)
    expect(runtimeCreate.result.status, 'B3 runtime run create').toBe(200)
    const runtimeRunId = runtimeCreate.result.body.data.runId
    const runtimeDetail = await waitRun(bPage, runtimeRunId, ['SUCCEEDED', 'FAILED', 'TIMEOUT'])
    expect(runtimeDetail.run.status).toBe('SUCCEEDED')
    expect(runtimeDetail.run.skillId).toBe(skillId)

    writeFileSync(
      join(evidenceDir, 'm4-requests.json'),
      JSON.stringify({ requests, writeRequests, modelRequestFlags }, null, 2),
    )
    writeFileSync(
      join(evidenceDir, 'm4-api-checks.json'),
      JSON.stringify(
        {
          width,
          skill: { id: skillId, name: skillName, allowedTools: ['analyze_event'], enabled: true },
          model: {
            baseUrl: 'http://127.0.0.1:18481/v1',
            model: 'astra-live-stub',
            maskChanged: mask1 !== replacedConfig.apiKeyMasked,
            keepOnOmit: true,
            noKeyInResponsesAuditPageOrLogs: true,
          },
          checks: apiChecks,
        },
        null,
        2,
      ),
    )
  } finally {
    for (const context of contexts.reverse()) await context.close().catch(() => undefined)
    page.removeListener('response', onResponse)
    page.removeListener('request', onRequest)
    try {
      sql(`DELETE FROM iam_user WHERE id BETWEEN 301 AND 340 OR id IN (401,402);`)
      if (page.url().includes('/admin/model') && skillId) {
        // Keep a valid Stub configuration available for subsequent widths/runs.
      }
    } catch {
      // Keep the original failure.
    }
  }
}
