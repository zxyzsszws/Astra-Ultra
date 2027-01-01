import { mkdirSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'

const sleep = (milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds))

/**
 * Live M4 checks (A1–A12) against the real admin API, browser UI and isolated
 * MySQL. Synthetic fixtures are created with SQL only in this disposable DB;
 * every account/role/status mutation used as evidence goes through the UI or
 * the browser's authenticated API. Cleanup restores the three-account base so
 * the second viewport can reuse the same database.
 */
export async function admin({ page, expect, snap, sql, password, baseURL, width }) {
  const evidenceDir = join(process.env.ASTRA_EVIDENCE_DIR, `${width}x900`)
  mkdirSync(evidenceDir, { recursive: true })
  const requests = []
  const apiChecks = []
  const allowed = {
    '/api/admin/users': ['q', 'role', 'status', 'page', 'pageSize'],
    '/api/admin/audit-logs': ['from', 'to', 'actorId', 'actionType', 'q', 'page', 'pageSize'],
  }
  const onRequest = (request) => {
    try {
      const url = new URL(request.url())
      const keys = allowed[url.pathname]
      if (!keys) return
      const params = {}
      for (const key of keys) if (url.searchParams.has(key)) params[key] = url.searchParams.get(key)
      requests.push({ method: request.method(), path: url.pathname, params })
    } catch {
      // Ignore browser-internal or malformed URLs.
    }
  }
  page.on('request', onRequest)

  const browser = page.context().browser()
  const contexts = []
  let bPage
  let extraAdminPage

  function track(label, result, status, code) {
    apiChecks.push({ label, status: result.status, code: result.body?.code ?? null })
    expect(result.status, label + ' HTTP status').toBe(status)
    if (code) expect(result.body?.code, label + ' business code').toBe(code)
    return result
  }

  async function browserFetch(targetPage, path, { method = 'GET', data } = {}) {
    return targetPage.evaluate(
      async ({ path, method, data }) => {
        const token = sessionStorage.getItem('astra.session.token')
        const headers = {}
        if (token) headers.Authorization = 'Bearer ' + token
        if (data !== undefined) headers['Content-Type'] = 'application/json'
        const response = await fetch(path, {
          method,
          headers,
          body: data === undefined ? undefined : JSON.stringify(data),
        })
        let body = null
        try {
          body = await response.json()
        } catch {
          // Keep null for non-JSON responses.
        }
        return { status: response.status, body }
      },
      { path, method, data },
    )
  }

  const userRow = (id) =>
    sql(`SELECT id,account,role,status,is_builtin FROM iam_user WHERE id=${id}`)[0] ?? []
  const accountStatus = (id) => userRow(id)[3]
  const accountRole = (id) => userRow(id)[2]
  const maxAuditId = () => Number(sql('SELECT COALESCE(MAX(id),0) FROM audit_log')[0][0])
  const auditSince = (start) =>
    sql(`SELECT id,action_type,actor_id,target_code,result,request_id
         FROM audit_log WHERE id > ${start} ORDER BY id`)

  async function waitUsersIdle() {
    await expect(page.locator('.users .card')).toHaveAttribute('aria-busy', 'false', {
      timeout: 15_000,
    })
  }
  const search = page.getByLabel('搜索账号')
  const roleSelect = page.getByLabel('按角色筛选')
  const statusSelect = page.getByLabel('按状态筛选')
  const usersFooter = page.locator('.users .card > footer')
  let appliedUsers = { q: '', role: '', status: '' }

  function matchesUsersResponse(response, expected) {
    if (response.request().method() !== 'GET') return false
    const url = new URL(response.url())
    if (url.pathname !== '/api/admin/users') return false
    for (const [key, value] of Object.entries(expected)) {
      if (value === null) {
        if (url.searchParams.has(key)) return false
      } else if (url.searchParams.get(key) !== String(value)) return false
    }
    return true
  }

  async function filterUsers(next) {
    const target = { q: next.q ?? '', role: next.role ?? '', status: next.status ?? '' }
    const qChanged = (await search.inputValue()) !== target.q || appliedUsers.q !== target.q
    const roleChanged = (await roleSelect.inputValue()) !== target.role
    const statusChanged = (await statusSelect.inputValue()) !== target.status
    if (!qChanged && !roleChanged && !statusChanged) {
      await waitUsersIdle()
      return
    }
    const finalWait = page.waitForResponse(
      (response) =>
        matchesUsersResponse(response, {
          q: target.q || null,
          role: target.role || null,
          status: target.status || null,
          page: '1',
        }),
      { timeout: 15_000 },
    )
    if (qChanged) {
      await search.fill(target.q)
      await search.press('Enter')
    }
    if (roleChanged) await roleSelect.selectOption(target.role)
    if (statusChanged) await statusSelect.selectOption(target.status)
    const response = await finalWait
    expect(response.status()).toBe(200)
    appliedUsers = target
    await waitUsersIdle()
  }

  async function changeUsersPage(name, pageNumber) {
    const wait = page.waitForResponse(
      (response) =>
        matchesUsersResponse(response, {
          q: appliedUsers.q || null,
          role: appliedUsers.role || null,
          status: appliedUsers.status || null,
          page: String(pageNumber),
        }),
      { timeout: 15_000 },
    )
    await page.getByRole('button', { name, exact: true }).click()
    const response = await wait
    expect(response.status()).toBe(200)
    await waitUsersIdle()
  }

  const dialog = page.getByRole('dialog')
  const row = (id) => page.locator(`[data-user-id="${id}"]`)

  async function waitRoleCheck() {
    await expect(dialog.getByText('正在核实管理员数量…')).toHaveCount(0, { timeout: 15_000 })
  }

  async function saveRole(id, nextRole) {
    await row(id).getByRole('button', { name: '修改角色', exact: true }).click()
    await expect(dialog).toBeVisible()
    await waitRoleCheck()
    await dialog.locator(`input[type="radio"][value="${nextRole}"]`).check()
    const wait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PATCH' &&
        new URL(response.url()).pathname === `/api/admin/users/${id}/role`,
      { timeout: 15_000 },
    )
    await dialog.getByRole('button', { name: '保存角色', exact: true }).click()
    const response = await wait
    expect(response.status()).toBe(200)
    await expect(dialog).toHaveCount(0, { timeout: 15_000 })
    await waitUsersIdle()
  }

  async function snapPage(targetPage, name) {
    await targetPage.screenshot({
      path: join(evidenceDir, name + '.jpg'),
      type: 'jpeg',
      quality: 80,
      animations: 'disabled',
      mask: [targetPage.locator('input[type=password]')],
    })
    console.log('Screenshot', width, name)
  }

  async function loginAs(targetPage, account, landing) {
    await targetPage.goto('/login')
    await targetPage.locator('#account').fill(account)
    await targetPage.locator('#password').fill(password)
    await targetPage.locator('#password').press('Enter')
    await targetPage.waitForURL(landing)
    await expect(targetPage.getByRole('navigation', { name: '主导航' })).toBeVisible()
  }

  async function loginExpectDisabled(targetPage, account) {
    await targetPage.goto('/login')
    await targetPage.locator('#account').fill(account)
    await targetPage.locator('#password').fill(password)
    const responseWait = targetPage.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        new URL(response.url()).pathname === '/api/auth/login',
    )
    await targetPage.locator('#password').press('Enter')
    const response = await responseWait
    expect(response.status()).toBe(401)
    expect((await response.json()).code).toBe('AUTH_ACCOUNT_DISABLED')
    await expect(targetPage.getByRole('alert')).toContainText('账号已停用')
  }

  async function openContext() {
    const context = await browser.newContext({ baseURL, viewport: { width, height: 900 } })
    contexts.push(context)
    const targetPage = await context.newPage()
    targetPage.setDefaultTimeout(10_000)
    return targetPage
  }

  function waitAuditResponse(predicate = () => true) {
    return page.waitForResponse(
      (response) =>
        response.request().method() === 'GET' &&
        new URL(response.url()).pathname === '/api/admin/audit-logs' &&
        predicate(new URL(response.url()).searchParams),
      { timeout: 15_000 },
    )
  }
  const auditRows = page.getByTestId('audit-row')
  const auditTable = page.locator('.table-card')
  async function waitAuditIdle() {
    await expect(auditTable).toHaveAttribute('aria-busy', 'false', { timeout: 15_000 })
  }
  async function submitAudit() {
    const wait = waitAuditResponse()
    await page.getByTestId('filter-submit').click()
    const response = await wait
    expect(response.status()).toBe(200)
    await waitAuditIdle()
    return response
  }
  async function auditPageSize(size) {
    const wait = waitAuditResponse((params) => params.get('pageSize') === String(size))
    await page.getByLabel('每页条数').selectOption(String(size))
    const response = await wait
    expect(response.status()).toBe(200)
    await waitAuditIdle()
  }
  async function auditGoPage(pageNumber) {
    const wait = waitAuditResponse((params) => params.get('page') === String(pageNumber))
    await page.getByRole('button', { name: pageNumber === 1 ? '上一页' : '下一页', exact: true }).click()
    const response = await wait
    expect(response.status()).toBe(200)
    await waitAuditIdle()
  }
  const localDates = () =>
    page.evaluate(() => {
      const format = (value) => {
        const pad = (part) => String(part).padStart(2, '0')
        return `${value.getFullYear()}-${pad(value.getMonth() + 1)}-${pad(value.getDate())}`
      }
      const today = new Date()
      const from = new Date(today)
      from.setDate(today.getDate() - 6)
      const yesterday = new Date(today)
      yesterday.setDate(today.getDate() - 1)
      const tomorrow = new Date(today)
      tomorrow.setDate(today.getDate() + 1)
      return { today: format(today), defaultFrom: format(from), yesterday: format(yesterday), tomorrow: format(tomorrow) }
    })

  try {
    const startedAuditId = maxAuditId()

    // ----- A7: the non-builtin LIVE013 is the only ACTIVE ADMIN -----
    await page.goto('/admin/users', { waitUntil: 'domcontentloaded' })
    await expect(page.getByRole('heading', { name: '用户与权限' })).toBeVisible()
    await filterUsers({ q: 'LIVE013', role: 'ADMIN', status: 'ACTIVE' })
    await expect(row(13)).toBeVisible()
    const adminList = await browserFetch(page, '/api/admin/users?role=ADMIN&status=ACTIVE&page=1&pageSize=1')
    track('A7 active-admin count', adminList, 200, 'OK')
    expect(adminList.body.data.total).toBe(1)
    expect(adminList.body.data.items).toHaveLength(1)
    expect(adminList.body.data.items[0].id).toBe(13)
    await row(13).getByRole('button', { name: '修改角色', exact: true }).click()
    await expect(dialog).toBeVisible()
    await waitRoleCheck()
    await dialog.locator('input[type="radio"][value="OPS"]').check()
    await expect(dialog.getByRole('alert')).toContainText('至少保留一个系统管理员')
    const lastAdminSave = dialog.getByRole('button', { name: '保存角色', exact: true })
    await expect(lastAdminSave).toBeDisabled()
    await snap('admin-last-admin-protected')
    const selfDemote = await browserFetch(page, '/api/admin/users/13/role', {
      method: 'PATCH',
      data: { role: 'OPS' },
    })
    track('A7 direct self-demote', selfDemote, 409, 'CONFLICT')
    expect(accountRole(13)).toBe('ADMIN')
    expect(accountStatus(13)).toBe('ACTIVE')
    await dialog.getByRole('button', { name: '取消', exact: true }).click()
    await expect(dialog).toHaveCount(0)

    // A7 supplemental fault injection: if the count query fails, keep saving blocked.
    let failedAdminCount = false
    const failCountHandler = async (route) => {
      const url = new URL(route.request().url())
      if (
        !failedAdminCount &&
        url.pathname === '/api/admin/users' &&
        url.searchParams.get('role') === 'ADMIN' &&
        url.searchParams.get('status') === 'ACTIVE' &&
        url.searchParams.get('pageSize') === '1'
      ) {
        failedAdminCount = true
        await route.abort()
        return
      }
      await route.continue()
    }
    await page.route('**/api/admin/users*', failCountHandler)
    await row(13).getByRole('button', { name: '修改角色', exact: true }).click()
    await expect(dialog).toBeVisible()
    await expect(dialog.getByRole('alert')).toContainText('无法核实启用中的管理员数量', {
      timeout: 15_000,
    })
    await expect(dialog.getByRole('button', { name: '保存角色', exact: true })).toBeDisabled()
    await snap('admin-last-admin-check-failed')
    expect(failedAdminCount).toBe(true)
    await dialog.getByRole('button', { name: '取消', exact: true }).click()
    await expect(dialog).toHaveCount(0)
    await page.unroute('**/api/admin/users*', failCountHandler)

    // ----- A3 / A4 / A11: status and role changes with a second live session -----
    bPage = await openContext()
    await loginAs(bPage, 'LIVE012', '**/work')
    const bTokenBefore = await bPage.evaluate(() => sessionStorage.getItem('astra.session.token'))
    expect(bTokenBefore).toBeTruthy()

    await filterUsers({ q: 'LIVE012', role: 'FRONTLINE', status: 'ACTIVE' })
    await expect(row(12)).toBeVisible()
    await row(12).getByRole('button', { name: '停用', exact: true }).click()
    await expect(dialog).toContainText('停用账号「联调一线」？')
    const disableWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PATCH' &&
        new URL(response.url()).pathname === '/api/admin/users/12/status',
    )
    await dialog.getByRole('button', { name: '确认停用', exact: true }).click()
    expect((await disableWait).status()).toBe(200)
    await expect(row(12)).toHaveCount(0, { timeout: 15_000 })
    expect(accountStatus(12)).toBe('DISABLED')

    // B's pre-existing session must now be rejected and cleared by the UI.
    const deniedRestore = bPage.waitForResponse(
      (response) => new URL(response.url()).pathname === '/api/auth/me',
    )
    await bPage.reload({ waitUntil: 'domcontentloaded' })
    const deniedResponse = await deniedRestore
    expect(deniedResponse.status()).toBe(401)
    expect((await deniedResponse.json()).code).toBe('AUTH_ACCOUNT_DISABLED')
    await expect(bPage).toHaveURL(/\/login\?[^#]*reason=disabled/, { timeout: 15_000 })
    await expect(bPage.getByRole('status')).toContainText('账号已停用', { timeout: 15_000 })
    await expect
      .poll(() => bPage.evaluate(() => sessionStorage.getItem('astra.session.token')))
      .toBeNull()
    await snapPage(bPage, 'admin-disabled-session')
    await loginExpectDisabled(bPage, 'LIVE012')
    await snapPage(bPage, 'admin-disabled-login')

    await filterUsers({ q: 'LIVE012', role: 'FRONTLINE', status: 'DISABLED' })
    await expect(row(12)).toContainText('停用')
    const enableWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PATCH' &&
        new URL(response.url()).pathname === '/api/admin/users/12/status',
    )
    await row(12).getByRole('button', { name: '启用', exact: true }).click()
    expect((await enableWait).status()).toBe(200)
    await expect(row(12)).toHaveCount(0, { timeout: 15_000 })
    expect(accountStatus(12)).toBe('ACTIVE')
    await loginAs(bPage, 'LIVE012', '**/work')
    const bTokenAfterEnable = await bPage.evaluate(() => sessionStorage.getItem('astra.session.token'))
    expect(bTokenAfterEnable).toBeTruthy()

    await filterUsers({ q: 'LIVE012', role: 'FRONTLINE', status: 'ACTIVE' })
    await expect(row(12)).toBeVisible()
    await saveRole(12, 'OPS')
    expect(accountRole(12)).toBe('OPS')
    const meAfterOPS = await browserFetch(bPage, '/api/auth/me')
    expect(meAfterOPS.status).toBe(200)
    expect(meAfterOPS.body.data.role).toBe('OPS')

    await filterUsers({ q: 'LIVE012', role: 'OPS', status: 'ACTIVE' })
    await expect(row(12)).toContainText('运维人员')
    await saveRole(12, 'FRONTLINE')
    expect(accountRole(12)).toBe('FRONTLINE')
    const meAfterFrontline = await browserFetch(bPage, '/api/auth/me')
    expect(meAfterFrontline.status).toBe(200)
    expect(meAfterFrontline.body.data.role).toBe('FRONTLINE')
    const bTokenNow = await bPage.evaluate(() => sessionStorage.getItem('astra.session.token'))
    expect(bTokenNow).toBe(bTokenAfterEnable)
    expect(bTokenBefore !== bTokenAfterEnable).toBe(true)

    const changes = sql(`SELECT id,action_type,actor_id,target_code,result,request_id
      FROM audit_log WHERE id > ${startedAuditId} AND actor_id=13 AND target_code='LIVE012'
      ORDER BY id`)
    expect(changes.map((item) => item[1])).toEqual([
      'ACCOUNT_DISABLED',
      'ACCOUNT_ENABLED',
      'ACCOUNT_ROLE_CHANGED',
      'ACCOUNT_ROLE_CHANGED',
    ])
    expect(changes.every((item) => item[4] === 'SUCCESS')).toBe(true)
    expect(changes.every((item) => item[5])).toBe(true)

    await page.goto('/admin/audit', { waitUntil: 'domcontentloaded' })
    await waitAuditIdle()
    const dates = await localDates()
    await page.getByTestId('filter-from').fill(dates.today)
    await page.getByTestId('filter-to').fill(dates.today)
    await page.getByTestId('filter-actor').fill('LIVE013')
    await page.getByTestId('filter-keyword').fill('LIVE012')
    await page.getByTestId('filter-action').selectOption('')
    await submitAudit()
    for (const change of changes) {
      const detailButton = page.getByLabel('查看审计记录 ' + change[0], { exact: true })
      await expect(detailButton).toBeVisible()
      await detailButton.click()
      const detail = page.getByRole('dialog', { name: '审计记录详情' })
      await expect(detail).toContainText('LIVE012')
      await expect(detail).toContainText('联调管理员')
      await expect(detail).toContainText(change[5])
      await detail.getByRole('button', { name: '关闭详情', exact: true }).click()
      await expect(detail).toHaveCount(0)
    }
    await snap('admin-audit-four')

    // ----- A5: a promoted/demoted user keeps the original token -----
    await page.goto('/admin/users', { waitUntil: 'domcontentloaded' })
    await filterUsers({ q: 'LIVE012', role: 'FRONTLINE', status: 'ACTIVE' })
    await expect(row(12)).toBeVisible()
    const bTokenForAdmin = await bPage.evaluate(() => sessionStorage.getItem('astra.session.token'))
    await saveRole(12, 'ADMIN')
    expect(accountRole(12)).toBe('ADMIN')
    const promoted = await browserFetch(bPage, '/api/admin/users?page=1&pageSize=20')
    track('A5 old token after promotion', promoted, 200, 'OK')
    expect(Array.isArray(promoted.body.data.items)).toBe(true)

    await filterUsers({ q: 'LIVE012', role: 'ADMIN', status: 'ACTIVE' })
    await expect(row(12)).toContainText('系统管理员')
    await saveRole(12, 'FRONTLINE')
    expect(accountRole(12)).toBe('FRONTLINE')
    const demoted = await browserFetch(bPage, '/api/admin/users?page=1&pageSize=20')
    track('A5 old token after demotion', demoted, 403, 'FORBIDDEN')
    expect((await bPage.evaluate(() => sessionStorage.getItem('astra.session.token'))) === bTokenForAdmin).toBe(true)

    // ----- A9: non-admin browser route and browser-API write attempts -----
    await bPage.goto('/admin/users', { waitUntil: 'domcontentloaded' })
    await expect(bPage).toHaveURL(/\/403\?area=admin/)
    const deniedUsers = await browserFetch(bPage, '/api/admin/users?page=1&pageSize=20')
    track('A9 business user GET users', deniedUsers, 403, 'FORBIDDEN')
    const deniedAudit = await browserFetch(bPage, '/api/admin/audit-logs?page=1&pageSize=20')
    track('A9 business user GET audit', deniedAudit, 403, 'FORBIDDEN')
    const deniedWrite = await browserFetch(bPage, '/api/admin/users/11/status', {
      method: 'PATCH',
      data: { status: 'DISABLED' },
    })
    track('A9 business user PATCH target', deniedWrite, 403, 'FORBIDDEN')
    expect(accountStatus(11)).toBe('ACTIVE')
    await snapPage(bPage, 'admin-business-denied')
    bPage = undefined

    // ----- Fixtures for A1/A2/A6/A8 (isolated DB only) -----
    sql(`INSERT INTO iam_user(id,account,password_hash,name,department_id,position,role,status,leader_id,is_builtin)
         SELECT 14,'LIVEBUILT',password_hash,'联调内置管理员',1,'平台运维','ADMIN','ACTIVE',NULL,1
         FROM iam_user WHERE id=12;
         INSERT INTO iam_user(id,account,password_hash,name,department_id,position,role,status,leader_id,is_builtin)
         SELECT 15,'LIVEADM2',password_hash,'联调管理员乙',1,'平台运维','ADMIN','ACTIVE',NULL,0
         FROM iam_user WHERE id=12;`)
    const fixtureRows = []
    for (let index = 1; index <= 25; index += 1) {
      const id = 100 + index
      const account = 'LIVEPG' + String(index).padStart(2, '0')
      const name = '分页合成' + String(index).padStart(2, '0')
      const role = ['FRONTLINE', 'OPS', 'MANAGER'][(index - 1) % 3]
      const status = index % 5 === 0 ? 'DISABLED' : 'ACTIVE'
      fixtureRows.push({ id, account, name, role, status })
    }
    sql(
      fixtureRows
        .map(
          (item) =>
            `INSERT INTO iam_user(id,account,password_hash,name,department_id,position,role,status,leader_id,is_builtin)
             SELECT ${item.id},'${item.account}',password_hash,'${item.name}',1,'分页演练岗','${item.role}','${item.status}',NULL,0
             FROM iam_user WHERE id=12;`,
        )
        .join('\n'),
    )
    expect(Number(sql('SELECT COUNT(*) FROM iam_user')[0][0])).toBe(30)

    // ----- A1: list, stats, first screen and refresh against API + DB -----
    const [initialUsersResponse] = await Promise.all([
      page.waitForResponse((response) => matchesUsersResponse(response, { page: '1', pageSize: '20' })),
      page.goto('/admin/users', { waitUntil: 'domcontentloaded' }),
    ])
    expect(initialUsersResponse.status()).toBe(200)
    await waitUsersIdle()
    appliedUsers = { q: '', role: '', status: '' }
    const listResult = await browserFetch(page, '/api/admin/users?page=1&pageSize=20')
    track('A1 list first page', listResult, 200, 'OK')
    const list = listResult.body.data
    expect(list.page).toBe(1)
    expect(list.pageSize).toBe(20)
    expect(list.total).toBe(30)
    const aggregate = sql('SELECT role,status,COUNT(*) FROM iam_user GROUP BY role,status')
    const expectedStats = { total: 0, active: 0, disabled: 0, roleCounts: { FRONTLINE: 0, OPS: 0, MANAGER: 0, ADMIN: 0 } }
    for (const [role, status, count] of aggregate) {
      const value = Number(count)
      expectedStats.total += value
      if (status === 'ACTIVE') expectedStats.active += value
      if (status === 'DISABLED') expectedStats.disabled += value
      expectedStats.roleCounts[role] += value
    }
    expect(list.stats).toEqual(expectedStats)
    const dbPage = sql(
      'SELECT id,account,role,status,is_builtin FROM iam_user ORDER BY id LIMIT 20 OFFSET 0',
    ).map(([id, account, role, status, builtin]) => ({
      id: Number(id),
      account,
      role,
      status,
      builtin: builtin === '1',
    }))
    const apiPage = list.items.map((item) => ({
      id: item.id,
      account: item.account,
      role: item.role,
      status: item.status,
      builtin: item.builtin,
    }))
    expect(apiPage).toEqual(dbPage)
    const domIds = await page
      .locator('[data-user-id]')
      .evaluateAll((nodes) => nodes.map((node) => Number(node.getAttribute('data-user-id'))))
    expect(domIds).toEqual(dbPage.map((item) => item.id))
    await expect(usersFooter).toContainText('1 / 2')
    await snap('admin-users-list')
    const [refreshUsersResponse] = await Promise.all([
      page.waitForResponse((response) => matchesUsersResponse(response, { page: '1', pageSize: '20' })),
      page.reload({ waitUntil: 'domcontentloaded' }),
    ])
    expect(refreshUsersResponse.status()).toBe(200)
    await waitUsersIdle()
    expect(
      await page
        .locator('[data-user-id]')
        .evaluateAll((nodes) => nodes.map((node) => Number(node.getAttribute('data-user-id')))),
    ).toEqual(dbPage.map((item) => item.id))

    // ----- A2: search by account/name/department, combinations, pagination -----
    const pageOne = await browserFetch(page, '/api/admin/users?q=LIVEPG&page=1&pageSize=20')
    track('A2 q page 1', pageOne, 200, 'OK')
    expect(pageOne.body.data.total).toBe(25)
    expect(pageOne.body.data.items.map((item) => item.id)).toEqual(
      fixtureRows.slice(0, 20).map((item) => item.id),
    )
    const pageTwo = await browserFetch(page, '/api/admin/users?q=LIVEPG&page=2&pageSize=20')
    track('A2 q page 2', pageTwo, 200, 'OK')
    expect(pageTwo.body.data.items.map((item) => item.id)).toEqual(
      fixtureRows.slice(20).map((item) => item.id),
    )
    const firstPageIds = pageOne.body.data.items.map((item) => item.id)
    const secondPageIds = pageTwo.body.data.items.map((item) => item.id)
    expect(firstPageIds.filter((id) => secondPageIds.includes(id))).toEqual([])
    expect([...firstPageIds, ...secondPageIds].sort((a, b) => a - b)).toEqual(
      fixtureRows.map((item) => item.id).sort((a, b) => a - b),
    )

    await filterUsers({ q: 'LIVEPG', role: '', status: '' })
    await expect(page.locator('[data-user-id]')).toHaveCount(20)
    await expect(usersFooter).toContainText('1 / 2')
    await changeUsersPage('下一页', 2)
    await expect(page.locator('[data-user-id]')).toHaveCount(5)
    expect(
      await page
        .locator('[data-user-id]')
        .evaluateAll((nodes) => nodes.map((node) => Number(node.getAttribute('data-user-id')))),
    ).toEqual(fixtureRows.slice(20).map((item) => item.id))
    await expect(usersFooter).toContainText('2 / 2')
    await snap('admin-users-page-two')

    // Changing a filter while on page 2 must reset to page 1.
    await filterUsers({ q: 'LIVEPG', role: 'OPS', status: '' })
    await expect(usersFooter).toContainText('1 / 1')
    const opsIds = fixtureRows.filter((item) => item.role === 'OPS').map((item) => item.id)
    expect(
      await page
        .locator('[data-user-id]')
        .evaluateAll((nodes) => nodes.map((node) => Number(node.getAttribute('data-user-id')))),
    ).toEqual(opsIds)
    await filterUsers({ q: 'LIVEPG', role: '', status: 'ACTIVE' })
    const activeIds = fixtureRows.filter((item) => item.status === 'ACTIVE').map((item) => item.id)
    expect(
      await page
        .locator('[data-user-id]')
        .evaluateAll((nodes) => nodes.map((node) => Number(node.getAttribute('data-user-id')))),
    ).toEqual(activeIds)
    const activeCombined = await browserFetch(
      page,
      '/api/admin/users?q=LIVEPG&status=ACTIVE&page=1&pageSize=20',
    )
    track('A2 q+status', activeCombined, 200, 'OK')
    expect(activeCombined.body.data.total).toBe(activeIds.length)

    await filterUsers({ q: '分页合成05', role: '', status: '' })
    await expect(page.locator('[data-user-id="105"]')).toBeVisible()
    await expect(usersFooter).toContainText('1 / 1')
    await expect(page.locator('.users form small')).toContainText('共 1 个账号')

    const departmentTotal = Number(
      sql("SELECT COUNT(*) FROM iam_user WHERE department_id=1")[0][0],
    )
    await filterUsers({ q: '联调测试组', role: '', status: '' })
    await expect(page.locator('.users form small')).toContainText('共 ' + departmentTotal + ' 个账号')
    await expect(page.locator('[data-user-id]')).toHaveCount(20)

    await filterUsers({ q: 'NO_SUCH_USER_XYZ', role: '', status: '' })
    await expect(page.getByText('没有匹配的账号')).toBeVisible()
    const clearWait = page.waitForResponse((response) => matchesUsersResponse(response, { page: '1', pageSize: '20' }))
    await page.getByRole('button', { name: '清空筛选', exact: true }).click()
    expect((await clearWait).status()).toBe(200)
    await waitUsersIdle()
    appliedUsers = { q: '', role: '', status: '' }
    await expect(page.locator('[data-user-id]')).toHaveCount(20)

    // Controlled delay injection: a slow first request must not overwrite the
    // newer role filter result when responses arrive out of order.
    let delayedStarted = false
    const slowUsersHandler = async (route) => {
      const request = route.request()
      const url = new URL(request.url())
      if (
        request.method() === 'GET' &&
        url.pathname === '/api/admin/users' &&
        url.searchParams.get('q') === 'LIVEPG' &&
        !url.searchParams.get('role') &&
        !url.searchParams.get('status')
      ) {
        delayedStarted = true
        try {
          const response = await route.fetch()
          await sleep(800)
          await route.fulfill({ response })
        } catch {
          await route.abort().catch(() => undefined)
        }
        return
      }
      await route.continue()
    }
    await page.route('**/api/admin/users*', slowUsersHandler)
    await search.fill('LIVEPG')
    await search.press('Enter')
    await expect.poll(() => delayedStarted, { timeout: 5_000 }).toBe(true)
    const newerFilter = page.waitForResponse((response) =>
      matchesUsersResponse(response, { q: 'LIVEPG', role: 'OPS', status: null, page: '1' }),
    )
    await roleSelect.selectOption('OPS')
    expect((await newerFilter).status()).toBe(200)
    await waitUsersIdle()
    appliedUsers = { q: 'LIVEPG', role: 'OPS', status: '' }
    await expect
      .poll(() =>
        page
          .locator('[data-user-id]')
          .evaluateAll((nodes) => nodes.map((node) => Number(node.getAttribute('data-user-id')))),
      )
      .toEqual(opsIds)
    await expect(page.locator('[data-user-id] [class="tag"]')).toHaveCount(opsIds.length)
    for (const text of await page.locator('[data-user-id] td:nth-child(5)').allTextContents()) {
      expect(text.trim()).toBe('运维人员')
    }
    await snap('admin-users-quick-switch')
    await page.unroute('**/api/admin/users*', slowUsersHandler)
    await filterUsers({ q: '', role: '', status: '' })

    // ----- A6: builtin and current account protection -----
    await filterUsers({ q: 'LIVEBUILT', role: '', status: '' })
    await expect(row(14)).toContainText('内置账号 · 不可停用')
    await expect(row(14).getByRole('button', { name: '停用', exact: true })).toHaveCount(0)
    await snap('admin-builtin-protected')
    const auditBeforeProtected = maxAuditId()
    expect(accountStatus(14)).toBe('ACTIVE')
    const builtinDisable = await browserFetch(page, '/api/admin/users/14/status', {
      method: 'PATCH',
      data: { status: 'DISABLED' },
    })
    track('A6 builtin disable', builtinDisable, 409, 'CONFLICT')
    expect(accountStatus(14)).toBe('ACTIVE')
    expect(auditSince(auditBeforeProtected)).toEqual([])

    await filterUsers({ q: 'LIVE013', role: '', status: '' })
    await expect(row(13)).toBeVisible()
    const selfButton = row(13).getByRole('button', { name: '停用', exact: true })
    await expect(selfButton).toBeDisabled()
    await expect(selfButton).toHaveAttribute('title', '不能停用当前登录账号')
    const selfDisable = await browserFetch(page, '/api/admin/users/13/status', {
      method: 'PATCH',
      data: { status: 'DISABLED' },
    })
    track('A6 current account disable', selfDisable, 409, 'CONFLICT')
    expect(accountStatus(13)).toBe('ACTIVE')
    expect(accountRole(13)).toBe('ADMIN')
    expect(auditSince(auditBeforeProtected)).toEqual([])
    sql('DELETE FROM iam_user WHERE id=14')
    await filterUsers({ q: '', role: '', status: '' })

    // ----- A8: stale self-demotion dialog with two controllable admins -----
    extraAdminPage = await openContext()
    await loginAs(extraAdminPage, 'LIVEADM2', '**/admin/users')
    const activeAdmins = await browserFetch(page, '/api/admin/users?role=ADMIN&status=ACTIVE&page=1&pageSize=1')
    expect(activeAdmins.body.data.total).toBe(2)
    await filterUsers({ q: 'LIVE013', role: 'ADMIN', status: 'ACTIVE' })
    await row(13).getByRole('button', { name: '修改角色', exact: true }).click()
    await expect(dialog).toBeVisible()
    await waitRoleCheck()
    await dialog.locator('input[type="radio"][value="OPS"]').check()
    const saveConflict = dialog.getByRole('button', { name: '保存角色', exact: true })
    await expect(saveConflict).toBeEnabled()
    const bAdminDemote = await browserFetch(extraAdminPage, '/api/admin/users/15/role', {
      method: 'PATCH',
      data: { role: 'FRONTLINE' },
    })
    track('A8 second admin self-demote', bAdminDemote, 200, 'OK')
    expect(accountRole(15)).toBe('FRONTLINE')
    const conflictWait = page.waitForResponse(
      (response) =>
        response.request().method() === 'PATCH' &&
        new URL(response.url()).pathname === '/api/admin/users/13/role',
    )
    await saveConflict.click()
    expect((await conflictWait).status()).toBe(409)
    await expect(dialog.getByRole('alert')).toContainText('账号状态已变化或受到保护', {
      timeout: 15_000,
    })
    expect(accountRole(13)).toBe('ADMIN')
    await snap('admin-last-admin-conflict')
    const restoreB = await browserFetch(page, '/api/admin/users/15/role', {
      method: 'PATCH',
      data: { role: 'ADMIN' },
    })
    track('A8 restore second admin', restoreB, 200, 'OK')
    expect(accountRole(15)).toBe('ADMIN')
    await dialog.getByRole('button', { name: '取消', exact: true }).click()
    await expect(dialog).toHaveCount(0)
    extraAdminPage = undefined
    sql('DELETE FROM iam_user WHERE id=15')
    await filterUsers({ q: '', role: '', status: '' })

    // ----- More real audit rows through authorized synthetic role changes -----
    let generatedAudits = 0
    for (const item of fixtureRows.slice(0, 22)) {
      const currentRole = accountRole(item.id)
      const nextRole = currentRole === 'FRONTLINE' ? 'OPS' : 'FRONTLINE'
      const result = await browserFetch(page, `/api/admin/users/${item.id}/role`, {
        method: 'PATCH',
        data: { role: nextRole },
      })
      expect(result.status, 'generated audit HTTP').toBe(200)
      generatedAudits += 1
    }
    expect(generatedAudits).toBe(22)

    // ----- A10: audit filters, pagination and page size -----
    const auditCount = Number(sql('SELECT COUNT(*) FROM audit_log')[0][0])
    expect(auditCount).toBeGreaterThan(20)
    const auditGotoWait = waitAuditResponse()
    await page.goto('/admin/audit', { waitUntil: 'domcontentloaded' })
    expect((await auditGotoWait).status()).toBe(200)
    await waitAuditIdle()
    await expect(auditRows).toHaveCount(20)
    const firstAuditLabel = await auditRows.first().getAttribute('aria-label')
    await auditGoPage(2)
    await expect(auditRows.first()).not.toHaveAttribute('aria-label', firstAuditLabel)
    await snap('admin-audit-page-two')
    await page.getByRole('button', { name: '第 1 页', exact: true }).click()
    await waitAuditIdle()
    await expect(auditRows.first()).toHaveAttribute('aria-label', firstAuditLabel)

    await auditPageSize(50)
    await expect(auditRows).toHaveCount(Math.min(50, auditCount))
    await expect(page.getByLabel('每页条数')).toHaveValue('50')
    await auditPageSize(20)
    await expect(auditRows).toHaveCount(20)

    // Today boundary must include the records just written.
    const todayFrom = new Date(`${dates.today}T00:00:00.000`).toISOString()
    const todayTo = new Date(`${dates.today}T23:59:59.999`).toISOString()
    await page.getByTestId('filter-from').fill(dates.today)
    await page.getByTestId('filter-to').fill(dates.today)
    await page.getByTestId('filter-actor').fill('')
    await page.getByTestId('filter-action').selectOption('')
    await page.getByTestId('filter-keyword').fill('')
    const todayResponse = await submitAudit()
    const todayParams = new URL(todayResponse.url()).searchParams
    expect(todayParams.get('from')).toBe(todayFrom)
    expect(todayParams.get('to')).toBe(todayTo)
    expect(Number(todayParams.get('page'))).toBe(1)
    expect(Number(todayParams.get('pageSize'))).toBe(20)

    // Future range must return an empty state.
    await page.getByTestId('filter-from').fill(dates.tomorrow)
    await page.getByTestId('filter-to').fill(dates.tomorrow)
    const futureResponse = await submitAudit()
    expect(new URL(futureResponse.url()).searchParams.get('from')).toBe(
      new Date(`${dates.tomorrow}T00:00:00.000`).toISOString(),
    )
    await expect(page.getByText('没有符合条件的审计记录')).toBeVisible()
    const futureResetWait = waitAuditResponse()
    await page.getByTestId('filter-reset').click()
    expect((await futureResetWait).status()).toBe(200)
    await waitAuditIdle()
    await expect(auditRows).toHaveCount(20)

    // Actor exact account -> actorId, and a missing actor is explained.
    await page.getByTestId('filter-actor').fill('LIVE013')
    const actorResponse = await submitAudit()
    expect(new URL(actorResponse.url()).searchParams.get('actorId')).toBe('13')
    for (const text of await auditRows.allTextContents()) {
      expect(text).toContain('联调管理员')
    }
    await page.getByTestId('filter-actor').fill('NO_SUCH_ACTOR_XYZ')
    await page.getByTestId('filter-submit').click()
    await expect(page.getByRole('alert')).toContainText('未找到该操作人', { timeout: 15_000 })
    const actorResetWait = waitAuditResponse()
    await page.getByTestId('filter-reset').click()
    expect((await actorResetWait).status()).toBe(200)
    await waitAuditIdle()

    // Combined filters: actor + action + keyword.  The same isolated DB is
    // reused for both viewports, so compare against the database total rather
    // than a width-specific row count.
    await page.getByTestId('filter-from').fill(dates.today)
    await page.getByTestId('filter-to').fill(dates.today)
    await page.getByTestId('filter-actor').fill('LIVE013')
    await page.getByTestId('filter-action').selectOption('ACCOUNT_ROLE_CHANGED')
    await page.getByTestId('filter-keyword').fill('LIVE012')
    const combinedResponse = await submitAudit()
    const combinedParams = new URL(combinedResponse.url()).searchParams
    expect(combinedParams.get('actorId')).toBe('13')
    expect(combinedParams.get('actionType')).toBe('ACCOUNT_ROLE_CHANGED')
    expect(combinedParams.get('q')).toBe('LIVE012')
    expect(combinedParams.get('page')).toBe('1')
    const expectedLive012RoleChanges = Number(
      sql(`SELECT COUNT(*) FROM audit_log
           WHERE actor_id=13 AND target_code='LIVE012' AND action_type='ACCOUNT_ROLE_CHANGED'`)[0][0],
    )
    expect(expectedLive012RoleChanges).toBeGreaterThanOrEqual(4)
    await expect(auditRows).toHaveCount(Math.min(20, expectedLive012RoleChanges))
    for (const text of await auditRows.allTextContents()) {
      expect(text).toContain('修改角色')
      expect(text).toContain('LIVE012')
    }
    await auditRows.first().click()
    const detailDialog = page.getByRole('dialog', { name: '审计记录详情' })
    await expect(detailDialog).toContainText('LIVE012')
    await expect(detailDialog).toContainText('请求 ID')
    await snap('admin-audit-detail')
    await detailDialog.getByRole('button', { name: '关闭详情', exact: true }).click()

    // No-match keyword, then reset restores defaults and page 1.
    await page.getByTestId('filter-keyword').fill('NO_MATCH_AUDIT_XYZ')
    await submitAudit()
    await expect(page.getByText('没有符合条件的审计记录')).toBeVisible()
    const resetWait = waitAuditResponse()
    await page.getByTestId('filter-reset').click()
    const resetResponse = await resetWait
    expect(resetResponse.status()).toBe(200)
    await waitAuditIdle()
    const resetParams = new URL(resetResponse.url()).searchParams
    expect(resetParams.get('from')).toBe(new Date(`${dates.defaultFrom}T00:00:00.000`).toISOString())
    expect(resetParams.get('to')).toBe(new Date(`${dates.today}T23:59:59.999`).toISOString())
    expect(resetParams.get('page')).toBe('1')
    expect(resetParams.get('pageSize')).toBe('20')
    expect(resetParams.has('actorId')).toBe(false)
    expect(resetParams.has('actionType')).toBe(false)
    expect(resetParams.has('q')).toBe(false)
    await expect(auditRows).toHaveCount(20)

    // ----- A12: masking in API pages and rendered UI -----
    const marker = 'SYNTHETIC_AUDIT_MARKER_' + Date.now()
    sql(`INSERT INTO chat_message(code,conversation_id,sender_id,content,sent_at,reply_to_message_id)
         VALUES('AUDITMARK${Date.now()}%1000',4,12,'${marker}',now(),NULL)`)
    const allAudits = []
    let auditPage = 1
    for (;;) {
      const pageResult = await browserFetch(
        page,
        `/api/admin/audit-logs?page=${auditPage}&pageSize=100`,
      )
      expect(pageResult.status).toBe(200)
      allAudits.push(...pageResult.body.data.items)
      if (allAudits.length >= pageResult.body.data.total || pageResult.body.data.items.length === 0)
        break
      auditPage += 1
    }
    const serialized = JSON.stringify(allAudits)
    expect(serialized).not.toContain(marker)
    expect(serialized).not.toMatch(/\$2[aby]\$\d{2}\$/)
    expect(serialized).not.toContain('Bearer ')
    expect(serialized).not.toContain('Authorization')
    expect(serialized).not.toContain('password_hash')
    expect(serialized).not.toMatch(/(?:github_pat_|ghp_[A-Za-z0-9]{20,}|sk-[A-Za-z0-9]{16,})/)
    const allowedDetail = new Set([
      'changedFields',
      'status',
      'reasonCode',
      'toolName',
      'latencyMs',
      'affectedCount',
    ])
    for (const item of allAudits) {
      for (const key of Object.keys(item.detail ?? {})) expect(allowedDetail.has(key)).toBe(true)
    }
    const pageText = await page.locator('body').innerText()
    expect(pageText).not.toContain(marker)
    expect(pageText).not.toMatch(/\$2[aby]\$\d{2}\$/)
    expect(pageText).not.toMatch(/Bearer\s+\S+/)
    await snap('admin-audit-final')
  } finally {
    for (const context of contexts.reverse()) await context.close().catch(() => undefined)
    page.removeListener('request', onRequest)
    try {
      sql(`UPDATE iam_user SET status='ACTIVE',role='OPS' WHERE id=11 AND account='LIVE011';
           UPDATE iam_user SET status='ACTIVE',role='FRONTLINE' WHERE id=12 AND account='LIVE012';
           UPDATE iam_user SET status='ACTIVE',role='ADMIN' WHERE id=13 AND account='LIVE013';
           DELETE FROM iam_user WHERE id IN (14,15) OR (id BETWEEN 101 AND 125);`)
    } catch {
      // Keep the original failure; run.mjs also performs a minimal restore.
    }
    writeFileSync(join(evidenceDir, 'admin-requests.json'), JSON.stringify(requests, null, 2))
    writeFileSync(join(evidenceDir, 'admin-api-checks.json'), JSON.stringify(apiChecks, null, 2))
  }
}
