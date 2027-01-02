import { chromium, expect } from '@playwright/test'
import { spawnSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { mkdirSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'

const { ASTRA_LIVE_PASSWORD: password, MYSQL_PWD, ASTRA_LIVE_ISOLATED, ASTRA_EVIDENCE_DIR } = process.env
if (ASTRA_LIVE_ISOLATED !== '1' || !MYSQL_PWD || !password || !ASTRA_EVIDENCE_DIR)
  throw new Error(
    'Requires disposable astra_live database and local credentials. See live test instructions.',
  )
const baseURL = 'http://127.0.0.1:14173'
const args = process.argv.slice(2)
const width = Number(args.shift())
if (![1440, 1024].includes(width)) throw new Error('Expected viewport width 1440 or 1024')
const i = Number(width === 1024)
const ids = { user: 11, conversation: 4 + i, event: 2 + i, question: 7 + i, task: 31 + i, message: 803 + i }
const dir = join(ASTRA_EVIDENCE_DIR, width + 'x900')
mkdirSync(dir, { recursive: true })

function sql(input) {
  const result = spawnSync(
    'mysql',
    [
      '--no-defaults',
      '--host=127.0.0.1',
      '--port=13316',
      '--user=root',
      '--default-character-set=utf8mb4',
      '--batch',
      '--skip-column-names',
      '--raw',
      'astra_live',
    ],
    { input, encoding: 'utf8' },
  )
  if (result.status !== 0)
    throw new Error(
      'Isolated SQL failed: ' +
        (result.stderr?.match(/ERROR \d+.*?at line \d+/)?.[0] ?? 'check mysql client and connection'),
    )
  return result.stdout
    .trimEnd()
    .split(/\r?\n/)
    .filter(Boolean)
    .map((row) => row.split('\t'))
}

if (sql('SELECT count(*) FROM iam_user')[0][0] === '0') {
  const hash = spawnSync(
    'python',
    ['-c', 'import bcrypt,sys;print(bcrypt.hashpw(sys.stdin.buffer.read(), bcrypt.gensalt()).decode())'],
    { input: password, encoding: 'utf8' },
  ).stdout?.trim()
  if (!/^\$2[aby]\$\d{2}\$[./A-Za-z0-9]{53}$/.test(hash)) throw new Error('bcrypt generation failed')
  sql(`START TRANSACTION;
  INSERT INTO iam_department(id,name) VALUES(1,'联调测试组');
  INSERT INTO iam_user(id,account,password_hash,name,department_id,role) VALUES
    (11,'LIVE011','${hash}','联调运营',1,'OPS'),(12,'LIVE012','${hash}','联调一线',1,'FRONTLINE'),(13,'LIVE013','${hash}','联调管理员',1,'ADMIN');
  ${[0, 1]
    .map(
      (n) => `
  INSERT INTO chat_conversation(id,code,conversation_type,name,created_by,last_message_at) VALUES(${4 + n},'C000${4 + n}','GROUP','演练小组 ${n + 1}',11,now());
  INSERT INTO chat_conversation_member(conversation_id,user_id,joined_at) VALUES(${4 + n},11,now()-interval 1 day),(${4 + n},12,now()-interval 1 day);
  INSERT INTO chat_message(id,code,conversation_id,sender_id,content,sent_at) VALUES(${803 + n},'MA000${803 + n}',${4 + n},12,'请核对合成样本的复测结果。',now());
  INSERT INTO wb_event(id,code,title) VALUES(${2 + n},'E000${2 + n}','专线复测演练 ${n + 1}');
  INSERT INTO wb_event_evidence(event_id,message_id,summary,stage,kind) VALUES(${2 + n},${803 + n},'演练样本','核对','来源消息');
  INSERT INTO wb_question_thread(id,code,event_id,title,question_text,asked_by,asked_at,source_conversation_id,anchor_message_id,assignee_id,status,department_id)
    VALUES(${7 + n},'Q000${7 + n}',${2 + n},'核对复测结果','复测是否完成？',12,now(),${4 + n},${803 + n},11,'OPEN',1);
  INSERT INTO wb_question_source_message(question_id,message_id) VALUES(${7 + n},${803 + n});
  INSERT INTO wb_task(id,code,event_id,task_text,owner_id,status,created_by) VALUES(${31 + n},'T00${31 + n}',${2 + n},'跟进复测演练',11,'ASSIGNED',11);
  INSERT INTO wb_task_source_message(task_id,message_id) VALUES(${31 + n},${803 + n});`,
    )
    .join('\n')}
  COMMIT;`)
}
expect(sql('select id,account from iam_user order by id')).toEqual([
  ['11', 'LIVE011'],
  ['12', 'LIVE012'],
  ['13', 'LIVE013'],
])
const browser = await chromium.launch({ channel: process.env.ASTRA_BROWSER_CHANNEL || 'chrome' })
const page = await browser.newPage({ baseURL, viewport: { width, height: 900 } })
page.setDefaultTimeout(10000)
const records = []
page.on('response', (res) => {
  const path = new URL(res.url()).pathname
  if (path.startsWith('/api/')) records.push([res.request().method(), path, res.status()])
})
async function snap(name) {
  await page.screenshot({
    path: join(dir, name + '.jpg'),
    type: 'jpeg',
    quality: 80,
    animations: 'disabled',
    mask: [page.locator('input[type=password]')],
  })
  console.log('Screenshot', width, name)
}
async function login(account = 'LIVE011', disabled = false) {
  await page.goto('/login')
  await page.locator('#account').fill(account)
  await page.locator('#password').fill(password)
  const response = page.waitForResponse((r) => new URL(r.url()).pathname === '/api/auth/login')
  await page.locator('#password').press('Enter')
  const result = await response
  if (disabled) {
    expect(result.status()).toBe(401)
    expect((await result.json()).code).toBe('AUTH_ACCOUNT_DISABLED')
    await expect(page.getByRole('alert')).toContainText('账号已停用')
    return
  }
  expect(result.status()).toBe(200)
  await page.waitForURL(account === 'LIVE013' ? '**/admin/users' : '**/messages')
  await expect(page.getByRole('navigation', { name: '主导航' })).toBeVisible()
}
async function configure() {
  const auth = await page.request.post('/api/auth/login', { data: { account: 'LIVE013', password } })
  expect(auth.status()).toBe(200)
  const { data } = await auth.json()
  expect(data.user.id).toBe(13)
  const response = await page.request.put('/api/admin/model-config', {
    headers: { Authorization: 'Bearer ' + data.token },
    data: {
      baseUrl: 'http://127.0.0.1:18481/v1',
      model: 'astra-live-stub',
      apiKey: randomBytes(20).toString('hex'),
      temperature: 0.3,
      maxTokens: 2048,
      timeoutSeconds: 50,
    },
  })
  expect(response.status(), 'stub config').toBe(200)
}
try {
  const adminFlows = ['admin', 'm4extra']
  const adminOnly = args.length > 0 && args.every((name) => adminFlows.includes(name))
  await login(adminOnly ? 'LIVE013' : 'LIVE011')
  for (const name of args.length ? args : ['chat', 'workbench', 'agent']) {
    if (!adminOnly && !['chat', 'workbench', 'agent', 'tabs', 'reply', 'filters', 'agent3'].includes(name))
      throw new Error('Run admin or m4extra separately')
    if (name === 'agent' || name === 'agent3') await configure()
    const prefix = ['tabs', 'reply', 'filters', 'agent3'].includes(name) ? 'iter3-' : ''
    const flow = await import('./' + prefix + name + '.mjs')
    try {
      await flow[name]({ page, expect, snap, sql, ids, login, password, baseURL, width })
    } finally {
      if (adminOnly)
        sql(`UPDATE iam_user SET status='ACTIVE',role='OPS' WHERE id=11 AND account='LIVE011';
             UPDATE iam_user SET status='ACTIVE',role='FRONTLINE' WHERE id=12 AND account='LIVE012';
             UPDATE iam_user SET status='ACTIVE',role='ADMIN' WHERE id=13 AND account='LIVE013';
             DELETE FROM iam_user WHERE id IN (14,15) OR (id BETWEEN 101 AND 125)`)
    }
    console.log('PASS', width, name)
  }
} catch (error) {
  await snap('failure')
  console.error(records.slice(-8))
  throw error
} finally {
  writeFileSync(
    join(dir, 'responses-' + (args.join('-') || 'all') + '.json'),
    JSON.stringify(records, null, 2),
  )
  await browser.close()
}
