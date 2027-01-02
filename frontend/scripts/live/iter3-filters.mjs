import { expect } from '@playwright/test'
import { suspendMembership } from './iter3-membership.mjs'

// Run before reply on the two-event, disposable run.mjs fixture.
export async function filters({ page, sql, snap }) {
  const token = await page.evaluate(() => sessionStorage.getItem('astra.session.token'))
  if (!token) throw new Error('No authenticated browser session')
  const get = async (path) => {
    const response = await page.request.get('/api/' + path, { headers: { Authorization: 'Bearer ' + token } })
    expect(response.status(), path).toBe(200)
    return (await response.json()).data
  }
  const check = async (action, category, quick, ids, counts) => {
    const response = page.waitForResponse(r => {
      const url = new URL(r.url())
      return url.pathname === '/api/workbench/events' && url.searchParams.get('filter') === category &&
        url.searchParams.get('quickFilter') === quick
    })
    await action()
    const { data } = await (await response).json()
    expect(data.items.map(item => item.itemId).sort()).toEqual(ids)
    expect(data.total).toBe(ids.length)
    expect(data.counts).toEqual(counts)
    await expect(page.locator('.item-row')).toHaveCount(ids.length)
    for (const id of ids) await expect(page.locator('[data-item-id="' + id + '"]')).toBeVisible()
    for (const name of ['mine', 'other', 'all'])
      await expect(page.locator('[data-filter="' + name + '"] strong')).toHaveText(String(counts[name]))
    console.log('list', category, quick, ids, counts)
    return data
  }
  const choose = name => () => page.locator('[data-filter="' + name + '"]').click()
  const toggle = name => () => page.locator('[data-quick-filter="' + name + '"]').click()
  const all = { mine: 1, other: 1, all: 2, pending: 1 }
  const one = { mine: 1, other: 0, all: 1, pending: 1 }
  const overview = () => get('workbench/events/overviews?eventIds=3,2,999')
  const candidates = async (revoked) => {
    for (const [path, visible, restricted] of [
      ['workbench/candidates?type=EVENT', 2, 3], ['workbench/candidates?type=QUESTION', 7, 8],
      ['messages/candidates?pageSize=100', 803, 804], ['conversations?pageSize=100', 4, 5],
    ]) {
      const data = await get(path)
      const ids = data.items.map(item => item.id)
      expect(ids).toContain(visible)
      expect(ids.includes(restricted)).toBe(!revoked)
      expect(data.total).toBe(ids.length)
    }
  }
  expect(sql('SELECT id,assignee_id FROM wb_question_thread ORDER BY id')).toEqual([['7','11'],['8','11']])
  expect(sql('SELECT id,owner_id FROM wb_task ORDER BY id')).toEqual([['31','11'],['32','11']])
  let restore
  try {
    sql('UPDATE wb_question_thread SET assignee_id=12 WHERE id=8; UPDATE wb_task SET owner_id=12 WHERE id=32')
    await check(() => page.goto('/work'), 'mine', null, [2], all)
    await check(choose('other'), 'other', null, [3], all)
    await check(choose('all'), 'all', null, [2,3], all)
    await snap('work-all')
    const tasks = await check(toggle('myTasks'), 'all', 'myTasks', [2], one)
    expect(tasks.items[0].matchedTaskIds).toEqual([31])
    await snap('work-tasks')
    await check(choose('other'), 'other', 'myTasks', [], one)
    await check(choose('all'), 'all', 'myTasks', [2], one)
    sql('UPDATE wb_question_thread SET assignee_id=11 WHERE id=8; UPDATE wb_question_thread SET assignee_id=12 WHERE id=7')
    const questions = await check(toggle('awaitingReply'), 'all', 'awaitingReply', [3], one)
    expect(questions.items[0].matchedQuestionIds).toEqual([8])
    await snap('work-awaiting')
    const cards = await overview()
    expect(cards.map(card => card.eventId)).toEqual([3,2])
    expect(cards[0].awaitingReply.map(question => question.id)).toEqual([8])
    expect(cards[0]).toMatchObject({ questionCount: 1, taskCount: 1, replyCount: 0 })
    await candidates(false)
    await page.getByLabel('添加上下文').click()
    const dialog = page.getByRole('dialog', { name: '选择上下文' })
    for (const [name, text] of [['事件','E0003'],['问题','Q0008'],['会话','演练小组 2'],['消息','MA000804']]) {
      await dialog.getByRole('button', { name, exact: true }).click()
      const choice = dialog.locator('.choices button').filter({ hasText: text })
      await expect(choice).toHaveCount(1)
      await choice.click()
      await expect(choice).toHaveAttribute('aria-pressed', 'true')
      if (name === '问题') await snap('work-candidates')
    }
    await dialog.getByText('完成选择').click()
    await expect(page.locator('.composer-chips button')).toHaveCount(4)
    await snap('work-context')
    // Keep the original membership id and timestamps unchanged during revocation.
    restore = suspendMembership(sql)
    await candidates(true)
    expect((await overview()).map(card => card.eventId)).toEqual([2])
    await check(() => page.goto('/work?filter=all'), 'all', null, [2], one)
    await snap('work-revoked')
    console.log('PASS ordered overviews, restricted subset, four candidate types before/after revocation')
  } finally {
    restore?.()
    sql(`UPDATE wb_question_thread SET assignee_id=11 WHERE id IN (7,8);
      UPDATE wb_task SET owner_id=11 WHERE id=32`)
  }
}
