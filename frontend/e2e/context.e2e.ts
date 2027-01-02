import { expect, test, type Page } from '@playwright/test'
import type { components } from '../src/api/generated'

type S = components['schemas']
const at = '2027-01-01T14:34:00+08:00'
const user = { id:8, name:'许澄', account:'T008',role:'OPS',departmentId:2,departmentName:'云网运营部',position:'运维人员',status:'ACTIVE',sharedGroups:[] } satisfies S['UserProfile']
const room = { id:4,code:'C004',type:'GROUP',name:'设备保障群',memberCount:5,lastMessage:null,hasMention:false,canSend:true } satisfies S['ConversationSummary']
const anchor = { id:803, code:'M000803',conversationId:4, senderId:3,senderName:'周宁',senderPosition:'一线员工',content:'@许澄 需要更换一只接线盒，今天能确认有备用件吗？',sentAt:at } satisfies S['Message']
const before = { ...anchor,id:802,code:'M000802',senderId:5,senderName:'沈林',content:'三号线接线盒松动，已经停机检查。',sentAt:'2027-01-01T14:20:00+08:00' }
const after = { ...anchor,id:804,code:'M000804',senderId:user.id,senderName:user.name,content:'我已经请仓库对照型号清点库存。',sentAt:'2027-01-01T14:36:00+08:00' }
const members = ['许澄','周宁','沈林','罗青','杜莹'].map((name,i)=>({id:[8,3,5,9,12][i],name,account:'T00'+i,departmentId:2,departmentName:'云网运营部',position:'运维人员',role:'OPS' as const,status:'ACTIVE' as const}))
const session = { id:9, title:'今日跟进', createdAt:at,updatedAt:at } satisfies S['AgentSession']
const primary = {
  eventId:11, code:'YS-1102', title:'三号线接线盒更换',conversationName:room.name,ownerName:user.name,
  progressSummary:'备件编号与现场铭牌一致，现场人员已到位。',nextStep:'15:00 前更换接线盒，交给罗青复测。',
  questionCount:3,replyCount:5,taskCount:3,completedTaskCount:1,updatedAt:at,awaitingReply:[{ id:9,title:'更换后什么时候恢复运行？' }],
} satisfies S['EventOverview']
const secondary = { ...primary,eventId:12, code:'YS-1103',title:'机房夜间巡检',progressSummary:'已完成第一轮巡检。' }
const detail = {
  itemType:'event',itemId:11,eventId:11,code:primary.code,title:primary.title,updatedAt:at,pendingTags:['等我答'],
  progress:{summary:primary.progressSummary,evidenceTime:at,messageIds:[]},nextStep:primary.nextStep,ownerName:primary.ownerName,
  related:true,sources:[{id:803,code:anchor.code,conversationId:4}],tasks:['核对备件编号','更换接线盒','复测运行状态'].map((text,index)=>({
    id:31+index,code:'T00'+(31+index),eventId:11,text,owner:{id:8,name:user.name},status:index===0?'COMPLETED' as const:'ASSIGNED' as const,dueText:'',sourceMessageIds:[803],personalTodo:null,
  })),evidence:[],questions:[7,8,9].map((id,index)=>({
    id,eventId:11,eventCode:primary.code,code:'Q000'+id,title:['今天能确认有备用件吗？','更换前需要谁到场？',primary.awaitingReply[0].title][index],
    questionText:index ? '请确认现场安排。':'需要更换一只接线盒，今天能确认有备用件吗？',askedBy:{id:3,name:'周宁'},askedAt:at,
    assignee:{id:user.id,name:user.name},status:id===9?'OPEN' as const:'REPLIED' as const,kind:'询问',topic:'备件',sourceMessageIds:id===7?[803]:[],
    replies:(id===7 ? ['我已经请仓库对照型号清点库存。','仓库还有一只同型号备件。','备件编号与现场铭牌一致，可以用这只备件。'] : id===8 ? ['需要维护组。','人员已到。'] : []).map((content,i)=>({
      id:id*10+i,messageId:id*100+i,repliedBy:i===1?{id:9,name:'罗青'}:{id:8,name:user.name},content,createdAt:new Date(Date.parse(at)+i*60000).toISOString(),
    })),
  })),
} satisfies S['WorkbenchDetail']
const run = { id:12, sessionId:9, status:'SUCCEEDED', startedAt:at, endedAt:at } satisfies S['AgentRunSummary']
const answer = '备件编号已核对，可以更换。周宁问了恢复时间，建议等复测结果出来后再确认。'
function events(summary:boolean, single:boolean, long:boolean):S['AgentTraceEvent'][] {
  const trace = {runId:12,createdAt:at}
  const refs: S['ToolReference'][] = Array.from({length:7},(_,index)=>({
    type:'EVENT',id:11+index,code:'YS-'+(1102+index),
  }))
  const answerItems = refs.slice(0,single?1:2).map((event,index)=>({
    event,
    sources:[{ref:event,label:index===0?primary.title:secondary.title}],
  }))
  const records: S['AgentTraceEvent'][] = long ? Array.from({length:12},(_,index)=>({
    ...trace,seq:5+index,type:'status',payload:{status:'已核对现场记录 '+(index+1)},
  })) : []
  return [
    {...trace,seq:1,type:'run_started',payload:{runId:12,sessionId:9}},
    {...trace,seq:2,type:'tool_call',payload:{toolCallId:1,toolName:summary?'summarize_conversation':'query_workbench',readOnly:true,argumentsSummary:'所选范围'}},
    {...trace,seq:3,type:'status',payload:summary ? {status:'处理中',progress:{toolCallId:1,phase:'MAP',readCount:10,processedCount:6,completedBatches:1,totalBatches:2}} : {status:'查询事件'}},
    {...trace,seq:4,type:'tool_result',payload:summary
      ? {toolCallId:1,toolName:'summarize_conversation',status:'SUCCEEDED',resultSummary:'部分完成',coverage:{scope:'DATE_RANGE',state:'PARTIAL',readCount:10,processedCount:6,reason:'部分批次未完成'}}
      : {toolCallId:1,toolName:'query_workbench',status:'SUCCEEDED',resultSummary:'查询成功',refs}},
    ...records,
    {...trace,seq:5+records.length,type:'text',payload:{text:long?Array(25).fill(answer).join('\n\n'):answer,messageId:102}},
    {...trace,seq:6+records.length,type:'run_finished',payload:{status:'SUCCEEDED',messageId:102,...(summary?{}:{answerItems})}},
  ]
}
async function setup(page:Page,width:number,single=false) {
  await page.setViewportSize({width,height:900})
  await page.addInitScript(()=>sessionStorage.setItem('astra.session.token','synthetic'))
  const writes:S['CreateAgentRunRequest'][]=[]
  const replyBodies:S['WorkbenchReplyRequest'][]=[]
  const batches:string[]=[]
  let revoked=false
  const errors:string[]=[]
  page.on('pageerror',err=>errors.push(err.message))
  await page.route('**/api/**',async route=>{
    const req=route.request()
    const url=new URL(req.url())
    const path=url.pathname.slice(4)
    const ok=(data:unknown)=>route.fulfill({json:{code:'OK',message:'',requestId:'synthetic',data}})
    if(path==='/auth/me') return ok(user)
    if(path==='/agent/runs/active') return ok(null)
    if(path==='/agent/sessions') return ok(req.method()==='POST'?session:{items:[session],page:1,pageSize:20,total:1})
    if(path==='/agent/sessions/9/runs'){
      writes.push(req.postDataJSON())
      return ok({sessionId:9,runId:12,userMessageId:101})
    }
    if(path==='/agent/sessions/9') return ok({session,runs:[run],nextBeforeMessageId:null,messages:[{id:101,role:'USER',sessionId:9,runId:12,createdAt:at,...writes[0]}]})
    const prompt = writes[0]?.content ?? ''
    const traceEvents=events(prompt.includes('摘要范围'),single,prompt.includes('执行过程回归'))
    if(path==='/agent/runs/12') return ok({run,traceEvents,toolCalls:[]})
    if(path==='/agent/runs/12/stream') return route.fulfill({contentType:'text/event-stream',body:traceEvents.map(e=>'id: '+e.seq+'\nevent: '+e.type+'\ndata: '+JSON.stringify(e)+'\n\n').join('')})
    if(path==='/chat/stream') return route.fulfill({contentType:'text/event-stream',body:': connected\n\n'})
    if(path==='/workbench/events/overviews'){
      batches.push(url.searchParams.get('eventIds') ?? '')
      return ok(revoked?[]:single?[primary]:[primary,secondary])
    }
    if(path==='/workbench/items/event/11') return ok(detail)
    if(path==='/workbench/replies'){
      const body=req.postDataJSON() as S['WorkbenchReplyRequest']
      replyBodies.push(body)
      return ok({
        deduplicated:false,
        message:{...anchor,id:805,code:'M000805',senderId:user.id,senderName:user.name,content:body.content},
        question:body.questionId===9 ? {id:9,code:'Q0009',title:'更换后什么时候恢复运行？',status:'REPLIED',eventId:11} : undefined,
      } satisfies S['WorkbenchReplyResult'])
    }
    if(path==='/messages/803') return ok({conversation:room,anchor,before:[before],after:[after]} satisfies S['MessageContext'])
    if(path==='/conversations/4') return ok({...room,members,visibleMessageCount:3})
    if(path==='/conversations/4/messages') return ok({items:[before,anchor,after],hasMore:false})
    if(path==='/conversations') return ok({items:[{...room,lastMessage:{id:after.id,code:after.code,senderId:user.id,senderName:user.name,contentPreview:after.content,sentAt:after.sentAt}}],page:1,pageSize:10,total:1})
    if(path==='/workbench/candidates'||path==='/messages/candidates'){
      const type=url.searchParams.get('type')??'MESSAGE'
      const p=Number(url.searchParams.get('page'))
      const items=Array.from({length:p===3?1:10},(_,index)=>{
        const id=(p-1)*10+index+1
        return {type,id,code:'C-'+id,label:(url.searchParams.get('q') || '现场核对')+' '+id}
      })
      return ok({page:p,pageSize:10,total:21,items})
    }
    return route.fulfill({status:404,json:{code:'NOT_FOUND',message:'不可用',requestId:'synthetic'}})
  })
  await page.goto('/messages')
  if(width===390) await page.getByRole('button',{name:'Agent',exact:true}).click()
  const panel=page.locator('[data-agent-panel]')
  const editor=panel.getByLabel('向 Agent 提问')
  await expect(editor).toBeEnabled()
  return {panel,editor,writes,replyBodies,batches,errors,revoke:()=>{revoked=true}}
}
async function snap(page:Page,name:string) {
  if(process.env.ASTRA_EVIDENCE_DIR) await page.screenshot({path:process.env.ASTRA_EVIDENCE_DIR+'/'+name+'-'+page.viewportSize()!.width+'.png',animations:'disabled'})
}
for(const width of [1440,1024,390]){
  test('explicit context, trusted cards and access recheck '+width,async({page})=>{
    const {panel,editor,writes,batches,errors,revoke}=await setup(page,width)
    await expect(panel.locator('.history')).toHaveCount(0)
    await expect(panel.locator('.composer-chips')).toHaveCount(0)
    await editor.press('@')
    const dialog=page.getByRole('dialog',{name:'选择上下文'})
    for(const name of ['事件','问题','会话','消息']){
      await dialog.getByRole('button',{name,exact:true}).click()
      if(name==='问题') await dialog.getByLabel('搜索上下文').fill('备件')
      const first=dialog.locator('.choices button').first()
      if(name==='问题') await expect(first).toContainText('备件')
      await first.click()
      await expect(first).toHaveAttribute('aria-pressed','true')
    }
    await snap(page,'context')
    await dialog.getByText('完成选择').click()
    await editor.fill('三号线接线盒的事进展怎么样？')
    await editor.press('Enter')
    const cards=panel.locator('.event-cards article')
    await expect(cards).toHaveCount(2)
    expect(batches[0]).toBe('11,12')
    expect(writes[0].contextRefs).toEqual([{type:'EVENT',id:1},{type:'QUESTION',id:1},{type:'CONVERSATION',id:4},{type:'MESSAGE',id:1}])
    await expect(cards.last().locator('dl')).toHaveCount(0)
    await expect(cards.last()).toContainText(secondary.progressSummary)
    await cards.first().getByText('在右侧打开事件').click()
    await expect(page.getByRole('heading',{name:primary.title})).toBeVisible()
    await expect(panel.locator('.composer-chips button')).toHaveCount(4)
    await snap(page,'04-event')
    if(width===390) await page.getByRole('button',{name:'Agent',exact:true}).click()
    await cards.last().getByRole('button',{name:/机房夜间巡检/}).click()
    await expect(cards.last().locator('dl')).toBeVisible()
    for(let i=0;i<4;i++) await panel.locator('.composer-chips button').first().click()
    await editor.fill('下一项')
    await editor.press('Enter')
    await expect.poll(()=>writes.length).toBe(2)
    expect(writes[1].contextRefs).toEqual([])
    await expect(editor).toBeEnabled()
    revoke()
    await page.reload()
    await expect(panel.getByText(/部分事件不可用/)).toBeVisible()
    await expect(cards).toHaveCount(0)
    expect(batches.length).toBeGreaterThan(1)
    expect(await page.evaluate(()=>JSON.stringify(sessionStorage))).not.toContain(answer)
    expect(errors).toEqual([])
  })
}
test('candidate pagination enforces 20, removal permits replacement, new session clears context',async({page})=>{
  const {panel}=await setup(page,1440)
  await panel.getByLabel('添加上下文').click()
  const dialog=page.getByRole('dialog')
  for(let p=1;p<=2;p++){
    const rows=dialog.locator('.choices button')
    await expect(rows).toHaveCount(10)
    for(const row of await rows.all()) await row.click()
    await dialog.getByText('下一页').click()
  }
  await dialog.locator('.choices button').click()
  await expect(dialog.getByRole('alert')).toContainText('最多选择 20')
  await dialog.getByText('上一页').click()
  await dialog.locator('.choices button').first().click()
  await dialog.getByText('下一页').click()
  await dialog.locator('.choices button').click()
  await dialog.getByText('完成选择').click()
  await expect(panel.locator('.composer-chips button')).toHaveCount(20)
  await panel.getByText('新对话',{exact:true}).click()
  await expect(panel.locator('.composer-chips button')).toHaveCount(0)
})
test('summary asks for a range and a selection, reports incomplete coverage without guessed percentages',async({page})=>{
  const {panel,writes}=await setup(page,1440)
  await panel.getByText('总结群聊消息').click()
  const dialog=page.getByRole('dialog')
  await expect(dialog.getByLabel('摘要范围')).toHaveValue('今天')
  await expect(dialog.locator('option')).toHaveCount(7)
  await expect(dialog.getByText('确认提问')).toBeDisabled()
  expect(writes).toEqual([])
  await dialog.getByText('会话 · 设备保障群').click()
  await dialog.getByText('确认提问').click()
  await expect(panel.locator('[data-coverage]')).toContainText('部分覆盖')
  await expect(panel.locator('[data-progress]')).not.toContainText('%')
  await expect(panel.locator('[data-progress]')).toContainText('批次 1/2')
  expect(writes[0].content).toContain('今天')
  expect(writes[0].contextRefs).toEqual([{type:'CONVERSATION',id:4}])
  await snap(page,'summary')
})

for(const width of [1440,1024,390]){
  test('overview to original message and back to inline reply '+width,async({page})=>{
    const {panel,editor,writes,replyBodies,errors}=await setup(page,width,true)
    await editor.fill('三号线接线盒的事进展怎么样？')
    await editor.press('Enter')
    await panel.getByText('在右侧打开事件').click()
    const first=page.locator('[data-question-id="7"]')
    if((await first.locator('.question-head').getAttribute('aria-expanded'))==='false') await first.locator('.question-head').click()
    await expect(first.locator('.question-head')).toHaveAttribute('aria-expanded','true')
    await expect(first).toContainText('备件编号与现场铭牌一致，可以用这只备件。')
    await expect(page.getByLabel('回复内容')).toHaveCount(0)
    await snap(page,'04-detail')
    await first.locator('[data-source-anchor="803"]').click()
    await expect(page.locator('.anchor').filter({hasText:anchor.content})).toBeVisible()
    const back=page.getByText('返回事件',{exact:true})
    await expect(back).toBeVisible()
    await snap(page,'05-locate')
    await back.click()
    await expect(first.locator('.question-head')).toBeVisible()
    if((await first.locator('.question-head').getAttribute('aria-expanded'))==='true') await first.locator('.question-head').click()
    const last=page.locator('[data-question-id="9"]')
    if((await last.locator('.question-head').getAttribute('aria-expanded'))==='false') await last.locator('.question-head').click()
    await last.locator('.reply-open').click()
    const replyEditor=last.getByLabel('回复内容')
    const replyButton=last.getByRole('button',{name:'发送回复',exact:true})
    await expect(last.locator('select[aria-label="回复到"]')).toHaveValue('')
    await expect(last.getByText('请手动选择回复会话。')).toBeVisible()
    await replyEditor.fill('预计 15:00 前更换，复测通过后再确认恢复时间。')
    await expect(replyButton).toBeDisabled()
    await replyButton.evaluate((element) => (element as HTMLButtonElement).click())
    await replyEditor.press('Control+Enter')
    expect(replyBodies).toEqual([])
    await snap(page,'reply-no-source-before-select')
    await last.locator('select[aria-label="回复到"]').selectOption('4')
    await expect(replyEditor).toHaveValue('预计 15:00 前更换，复测通过后再确认恢复时间。')
    await expect(replyButton).toBeEnabled()
    await replyButton.click()
    await expect.poll(()=>replyBodies.length).toBe(1)
    expect(replyBodies[0]).toEqual({targetConversationId:4,questionId:9,content:'预计 15:00 前更换，复测通过后再确认恢复时间。'})
    await expect(last).toContainText('设备保障群')
    await expect(page.getByRole('tab',{name:/三号线/})).toHaveCount(1)
    await snap(page,'06-reply')
    expect(writes[0].contextRefs).toEqual([])
    await expect(panel.locator('.composer-chips')).toHaveCount(0)
    expect(errors).toEqual([])
  })
}

test('long Agent trace, 828px column and scroll controls at 2000px', async ({page})=>{
  const {panel,editor}=await setup(page,2000)
  await page.getByRole('button',{name:'收起右栏'}).click()
  await editor.fill('执行过程回归')
  await editor.press('Enter')
  const cards = panel.locator('.event-cards article')
  await expect(cards).toHaveCount(2)
  const trace = panel.getByRole('region',{name:'执行过程'})
  const toggle = trace.getByRole('button')
  await expect(toggle).toHaveAttribute('aria-expanded','false')
  await expect(toggle.locator('svg')).toHaveCount(1)
  await toggle.press('Enter')
  const list = trace.getByRole('list')
  await expect(list.locator('time')).toHaveCount(0)
  expect(await list.evaluate(el=>el.scrollHeight>el.clientHeight)).toBe(true)
  expect(Math.round((await panel.locator('.turn').last().boundingBox())!.width)).toBe(828)
  expect(Math.round((await panel.locator('.editor').boundingBox())!.width)).toBe(828)
  await snap(page,'14a-long-trace')
  await toggle.press('Enter')
  await expect(list).toHaveCount(0)
  await panel.locator('.timeline').evaluate(el=>{el.scrollTop=0})
  const bottom = panel.getByRole('button',{name:/回到底部/})
  await expect(bottom).toBeVisible()
  for(const control of [bottom,panel.getByRole('button',{name:'新对话'})]){
    expect(await control.evaluate(el=>{
      const {x,y,width,height}=el.getBoundingClientRect()
      return el.contains(document.elementFromPoint(x+width/2,y+height/2))
    })).toBe(true)
  }
  await snap(page,'45-scroll-controls')
  await bottom.click()
  await expect(bottom).toHaveCount(0)
  await snap(page,'12-selected-events')
})

for (const scenario of [
  { name: 'no source', ids: [], other: 4, permission: true, preselect: false },
  { name: 'different groups', ids: [803, 804], other: 5, permission: true, preselect: false },
  { name: 'read-only source', ids: [803], other: 4, permission: false, preselect: false },
  { name: 'unknown permission', ids: [803], other: 4, permission: undefined, preselect: false },
  { name: 'unresolved source', ids: [803, 805], other: 4, permission: true, preselect: false },
  { name: 'single writable source', ids: [803], other: 4, permission: true, preselect: true },
  { name: 'same group twice', ids: [803, 804], other: 4, permission: true, preselect: true },
]) {
  test('Q0009 reply destination with group 5 listed first: ' + scenario.name, async ({ page }) => {
    const { replyBodies } = await setup(page, 1440)
    const groups = [
      { ...room, id: 5, name: '日常协调群', code: 'C005' },
      { ...room, canSend: scenario.permission },
    ]
    await page.route('**/api/conversations?*', route => route.fulfill({ json: {
      code: 'OK', message: '', requestId: 'synthetic', data: { items: groups, total: 2, page: 1, pageSize: 100 },
    } }))
    await page.route('**/api/workbench/items/event/11', route => route.fulfill({ json: {
      code: 'OK', message: '', requestId: 'synthetic', data: {
        ...detail,
        sources: [...detail.sources, { id: 804, code: after.code, conversationId: scenario.other }],
        questions: [{ ...detail.questions[2], sourceMessageIds: scenario.ids }],
      },
    } }))
    await page.goto('/work/event/11')
    const question = page.locator('[data-question-id="9"]')
    await question.locator('.reply-open').click()
    const target = question.getByLabel('回复到', { exact: true })
    const send = question.getByRole('button', { name: '发送回复', exact: true })
    const editor = question.getByLabel('回复内容')
    await expect(target.locator('option[value="5"]')).toHaveCount(1)
    await expect(target).toHaveValue(scenario.preselect ? '4' : '')
    await editor.fill('复测完成后确认恢复时间')
    if (!scenario.preselect) {
      await expect(send).toBeDisabled()
      await send.evaluate(button => (button as HTMLButtonElement).click())
      await editor.press('Control+Enter')
      await expect(question.getByRole('alert')).toHaveCount(1)
      if (scenario.name === 'different groups') await snap(page, 'reply-cross-group')
      expect(replyBodies).toHaveLength(0)
      await target.selectOption('5')
    }
    await send.click()
    await expect.poll(() => replyBodies).toEqual([{
      questionId: 9, targetConversationId: scenario.preselect ? 4 : 5, content: '复测完成后确认恢复时间',
    }])
  })
}
