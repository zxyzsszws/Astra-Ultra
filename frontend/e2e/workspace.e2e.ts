import { expect, test, type Page } from '@playwright/test'
import type { components } from '../src/api/generated'

type S = components['schemas']
async function signedIn(page: Page) {
  const profile = {
    id: 8, account: 'T008', name: '林晓宁', role: 'OPS', status: 'ACTIVE',
    departmentId: 2, departmentName: '云网运营部', position: '运维人员', sharedGroups: [],
  } satisfies S['UserProfile']
  let streamCount = 0
  await page.route('**/api/**', async route => {
    const url = new URL(route.request().url())
    const path = url.pathname
    const ok = (data: unknown) => route.fulfill({json:{ code:'OK', message:'', requestId:'e2e', data }})
    if (path === '/api/auth/me') return ok(profile)
    if (path === '/api/auth/logout' || path === '/api/agent/runs/active') return ok(null)
    if (path === '/api/chat/stream') {
      streamCount++
      return route.fulfill({contentType:'text/event-stream', body:': connected\n\n'})
    }
    if (path === '/api/conversations' || path === '/api/agent/sessions') return ok({ page:1, pageSize:20, total:0, items:[] })
    if (path === '/api/workbench/events') return ok({
      page:1,pageSize:6,total:0,items:[],counts:{mine:0,other:0,all:0,pending:0},
    } satisfies S['WorkbenchEventPage'])
    return route.fulfill({status:403,json:{code:'FORBIDDEN',message:'不可查看',requestId:'denied'}})
  })
  await page.goto('/login')
  await page.evaluate(() => sessionStorage.setItem('astra.session.token','synthetic'))
  await page.goto('/messages')
  await expect(page.getByRole('tab',{name:'消息'})).toBeVisible()
  return () => streamCount
}
async function snap(page:Page, label:string) {
  const out = process.env.ASTRA_EVIDENCE_DIR
  if (out) await page.screenshot({path:out + '/' + label + '-' + page.viewportSize()!.width + '.png',animations:'disabled'})
}
for (const width of [1440,1024,390]) {
  test('workspace keyboard, collapse and history ' + width,async ({page})=>{
    await page.setViewportSize({width,height:900})
    const errors:string[] = []
    page.on('pageerror', error => errors.push(error.message))
    await signedIn(page)
    const chat=page.getByRole('tab',{name:'消息'})
    const add=page.getByRole('button',{name:'新建标签页'})
    const agent=page.getByRole('complementary',{name:'Agent 工作区'})
    const separator=page.getByRole('separator',{name:'调整双栏宽度'})
    await expect(page.getByRole('button',{name:'AI 助手',exact:true})).toHaveCount(0)
    await chat.press('Delete')
    await expect(chat).toBeVisible()
    if (width>=1024) {
      await expect(agent).toBeVisible()
      await expect(separator).toHaveAttribute('aria-valuenow',String(598 / 1440 * 100))
      const box=(await separator.boundingBox())!
      await page.mouse.move(box.x+4,box.y+200)
      await page.mouse.down()
      await page.mouse.move(width*.48,230,{steps:4})
      await page.mouse.up()
      await expect(separator).toHaveAttribute('aria-valuenow','48')
      await separator.press('ArrowLeft')
      await expect(separator).toHaveAttribute('aria-valuenow','46')
      await page.reload()
      await expect(separator).toHaveAttribute('aria-valuenow','46')
      await page.getByRole('button',{name:'恢复默认比例'}).click()
      await page.getByRole('button',{name:'收起右栏'}).click()
      await expect(chat).toBeHidden()
      await expect(agent).toBeVisible()
      await page.getByRole('button',{name:'展开右栏'}).click()
    } else {
      await expect(agent).toBeHidden()
      await page.getByRole('button',{name:'Agent',exact:true}).click()
      await expect(agent).toBeVisible()
      await expect(chat).toBeHidden()
      await snap(page,'agent-mobile')
      await page.getByRole('button',{name:'业务',exact:true}).click()
    }
    await add.click()
    await add.click()
    await expect(page.getByRole('tab')).toHaveCount(2)
    await expect(page.getByRole('heading',{name:'打开一个页面'})).toBeVisible()
    await snap(page,'02-new')
    await page.getByRole('link',{name:/工作台/}).click()
    const work=page.getByRole('tab',{name:'工作台'})
    await expect(work).toHaveAttribute('aria-selected','true')
    await expect(page.getByRole('tab')).toHaveCount(2)
    await work.press('ArrowLeft')
    await expect(chat).toBeFocused()
    await page.goBack()
    await expect(work).toHaveAttribute('aria-selected','true')
    await page.goForward()
    await expect(chat).toHaveAttribute('aria-selected','true')
    await chat.press('End')
    await expect(work).toBeFocused()
    await work.press('Delete')
    await expect(chat).toBeFocused()
    await expect(page.getByRole('tab')).toHaveCount(1)
    expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true)
    expect(errors).toEqual([])
  })
}
test('refresh rechecks deep links, refuses page 11 and still allows reuse', async({page})=>{
  await page.setViewportSize({width:1024,height:900})
  await signedIn(page)
  await page.evaluate(()=>{
    const key=Object.keys(sessionStorage).find(k=>k.endsWith(':workspace'))!
    const state=JSON.parse(sessionStorage.getItem(key)!)
    state.paths=['/messages',...Array.from({length:9},(_,i)=>'/work/event/'+(i+1))]
    sessionStorage.setItem(key,JSON.stringify(state))
  })
  await page.goto('/work/event/5?questions=2,4')
  const list=page.getByRole('tablist',{name:'业务页面'})
  await expect(list.getByRole('tab')).toHaveCount(10)
  await expect(page.locator('#business')).toContainText(/无权|不可查看|没有权限|无法查看/)
  await page.getByRole('button',{name:'新建标签页'}).click()
  await expect(page.getByText('已打开 10 个页面，请先关闭一个标签')).toBeVisible()
  await snap(page,'tabs-limit')
  for (const width of [1024,390]) {
    await page.setViewportSize({width,height:900})
    expect(await list.evaluate(el=>el.scrollWidth<=el.clientWidth+1)).toBe(true)
  }
  await list.getByRole('tab',{name:'消息'}).click()
  await expect(page).toHaveURL(/\/messages$/)
  await expect(list.getByRole('tab')).toHaveCount(10)
  await page.setViewportSize({width:1440,height:900})
  await page.getByRole('button',{name:/账号菜单/}).click()
  await page.getByRole('menuitem',{name:'退出登录'}).click()
  await expect(page.locator('#account')).toBeVisible()
  expect(await page.evaluate(()=>Object.keys(sessionStorage).filter(k=>k.startsWith('astra.')))).toEqual([])
})
