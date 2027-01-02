import { expect } from '@playwright/test'

// Only the isolated run.mjs account in group 5. Keep the original membership
// row, including its identity and both timestamps, for the next live flow.
export function suspendMembership(sql) {
  const select = 'SELECT id, joined_at, created_at FROM chat_conversation_member WHERE conversation_id=5 AND user_id=11'
  const rows = sql(select)
  expect(rows).toHaveLength(1)
  const [[id, joined, created]] = rows
  expect(id).toMatch(/^\d+$/)
  for (const date of [joined, created]) expect(date).toMatch(/^[0-9:. -]+$/)
  sql(`DELETE FROM chat_conversation_member WHERE id=${id} AND conversation_id=5 AND user_id=11`)
  return () => {
    sql(`INSERT INTO chat_conversation_member(id,conversation_id,user_id,joined_at,created_at)
         VALUES(${id},5,11,'${joined}','${created}')`)
    expect(sql(select)).toEqual(rows)
  }
}
