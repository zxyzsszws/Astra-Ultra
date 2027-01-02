// @vitest-environment jsdom
import { nextTick } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import type { components } from '../api/generated'
import { approvalApi } from '../api/approval'
import AgentAnswer from './AgentAnswer.vue'

type Schemas = components['schemas']

function detail(
  status: Schemas['AgentRunStatus'] = 'SUCCEEDED',
  traceEvents: Schemas['AgentTraceEvent'][] = [],
  toolCalls: Schemas['AgentToolCall'][] = [],
): Schemas['AgentRunDetail'] {
  return {
    run: {
      id: 11,
      sessionId: 5,
      status,
      skillId: null,
      startedAt: '2026-12-29T10:00:00+08:00',
      endedAt: status === 'RUNNING' || status === 'WAITING_APPROVAL' ? null : '2026-12-29T10:00:06+08:00',
      errorCode: null,
      errorMessage: null,
    },
    traceEvents,
    toolCalls,
  }
}

function started(seq = 1): Schemas['AgentTraceEvent'] {
  return {
    runId: 11,
    seq,
    createdAt: '2026-12-29T10:00:00+08:00',
    type: 'run_started',
    payload: { runId: 11, sessionId: 5 },
  }
}

function approvalDetail(expiresAt: string): Schemas['AgentRunDetail'] {
  return detail(
    'WAITING_APPROVAL',
    [
      started(),
      {
        runId: 11,
        seq: 2,
        createdAt: '2026-12-29T10:00:01+08:00',
        type: 'approval_required',
        payload: {
          approvalId: 91,
          toolCallId: 31,
          toolName: 'create_task',
          summary: '今晚 22:00 前核对复测结果',
          expiresAt,
        },
      },
    ],
    [
      {
        id: 31,
        toolName: 'create_task',
        status: 'PENDING_APPROVAL',
        readOnly: false,
        argumentsSummary: '任务说明：核对复测结果；负责人：张涛',
        resultSummary: '',
        approvalId: 91,
        expiresAt,
        startedAt: null,
        endedAt: null,
      },
    ],
  )
}

describe('AgentAnswer', () => {
  const trace = { runId: 11, createdAt: '2026-12-29T10:00:02+08:00' }
  const unsafe = [
    '', '   ', '未知服务错误', '<b>运行超时</b>', 'Error: at Agent.run(runtime.java:12)',
    'SELECT * FROM messages', '私有推理：消息正文', '超过最大执行步数 Bearer secret',
    '工具重复失败，已停止执行：内部异常', '工具重复失败，已停止执行\napi_key=secret',
    '事件不存在或不可见' + ' '.repeat(240) + 'api_key=secret',
  ]

  it.each([
    '事件不存在或不可见', '必须提供 eventId 或 questionId', '部分消息不存在或不可访问',
  ])('displays the public tool failure as plain text: %s', (resultSummary) => {
    const wrapper = mount(AgentAnswer, { props: { detail: detail('RUNNING', [{
      ...trace, seq: 1, type: 'tool_result',
      payload: { toolCallId: 31, toolName: 'analyze_event', status: 'FAILED', resultSummary },
    }]) } })
    expect(wrapper.get('.trace-detail').text()).toBe(resultSummary)
    expect(wrapper.get('.trace-detail').element.childElementCount).toBe(0)
    wrapper.unmount()
  })

  it.each(unsafe)('rejects untrusted tool and run messages (case %#)', async (message) => {
    const data = detail('FAILED', [
      { ...trace, seq: 1, type: 'tool_result',
        payload: { toolCallId: 31, toolName: 'analyze_event', status: 'FAILED', resultSummary: message } },
      { ...trace, seq: 2, type: 'error', payload: { code: 'INTERNAL_ERROR', message, retryable: false } },
    ])
    data.run.errorMessage = message
    const wrapper = mount(AgentAnswer, { props: { detail: data } })
    await wrapper.get('.trace-toggle').trigger('click')
    expect(wrapper.findAll('.trace-detail').map(node => node.text())).toEqual([
      '工具执行失败，请稍后重试。', '服务暂时不可用，请稍后重试。',
    ])
    expect(wrapper.get('.failure-block').text()).toBe('服务暂时不可用，请稍后重试。')
    wrapper.unmount()
  })

  it.each([
    ['FAILED', '超过最大执行步数'],
    ['FAILED', '工具重复失败，已停止执行'],
    ['TIMEOUT', '运行超时'],
  ] as const)(
    'uses the same public %s reason (%s) in SSE and run-only history', async (status, message) => {
      const data = detail(status, [
        { ...trace, seq: 1, type: 'error', payload: { code: 'INTERNAL_ERROR', message, retryable: false } },
      ])
      const wrapper = mount(AgentAnswer, { props: { detail: data } })
      await wrapper.get('.trace-toggle').trigger('click')
      expect(wrapper.get('.trace-detail').text()).toBe(message)
      expect(wrapper.get('.failure-block').text()).toBe(message)
      const history = detail(status)
      history.run.errorMessage = message
      await wrapper.setProps({ detail: history, readonly: true })
      expect(wrapper.get('.failure-block').text()).toBe(message)
      await wrapper.setProps({ disconnected: true })
      expect(wrapper.get('.failure-block').text()).toBe('连接已中断，回答可能不完整。')
      wrapper.unmount()
    },
  )

  it('bounds raw input before trimming and keeps the timeout fallback', async () => {
    const data = detail('TIMEOUT')
    data.run.errorMessage = '运行超时'.padEnd(240)
    const wrapper = mount(AgentAnswer, { props: { detail: data } })
    expect(wrapper.get('.failure-block').text()).toBe('运行超时')
    await wrapper.setProps({ detail: { ...data, run: { ...data.run, errorMessage: data.run.errorMessage + ' ' } } })
    expect(wrapper.get('.failure-block').text()).toBe('本次回答超时，未完成全部步骤。')
    wrapper.unmount()
  })

  it.each(['SUCCEEDED','FAILED'] as const)('uses a terminal %s trace even when tool rows are stale',async(status)=>{
    const data=approvalDetail('2099-12-29T10:10:00+08:00')
    data.run.status='SUCCEEDED'
    const trace={runId:11,createdAt:'2026-12-29T10:00:03+08:00'}
    data.traceEvents.push(
      {...trace,seq:3,type:'approval_decided',payload:{approvalId:91,decision:'APPROVED',toolStatus:'APPROVED'}},
      {...trace,seq:4,type:'tool_result',payload:{toolCallId:31,toolName:'create_task',status,resultSummary:'处理结束'}},
    )
    const wrapper=mount(AgentAnswer,{props:{detail:data}})
    await wrapper.get('[data-action="toggle-trace"]').trigger('click')
    expect(wrapper.get('.approval-card').text()).toContain(status==='SUCCEEDED'?'执行成功':'执行失败')
    expect(wrapper.find('[data-action="confirm-approval"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('does not report an approval as successful when the run ended without a tool outcome',async()=>{
    const data=approvalDetail('2099-12-29T10:10:00+08:00')
    data.run.status='SUCCEEDED'
    const wrapper=mount(AgentAnswer,{props:{detail:data}})
    await wrapper.get('[data-action="toggle-trace"]').trigger('click')
    expect(wrapper.get('.approval-card').text()).toContain('未收到执行结果')
    expect(wrapper.find('[data-action="confirm-approval"]').exists()).toBe(false)
    wrapper.unmount()
  })
  it('uses the complete text event over deltas and sanitizes Markdown', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } })
    const wrapper = mount(AgentAnswer, {
      props: {
        detail: detail('SUCCEEDED', [
          started(),
          {
            runId: 11,
            seq: 2,
            createdAt: '2026-12-29T10:00:01+08:00',
            type: 'text_delta',
            payload: { delta: '不应显示的增量' },
          },
          {
            runId: 11,
            seq: 3,
            createdAt: '2026-12-29T10:00:02+08:00',
            type: 'text',
            payload: { text: '**完整内容** [1] ![外部图片](https://evil.example/a.png) [危险](javascript:alert(1)) <script>alert(1)</script>' },
          },
          {
            runId: 11,
            seq: 4,
            createdAt: '2026-12-29T10:00:03+08:00',
            type: 'tool_result',
            payload: {
              toolCallId: 31,
              toolName: 'analyze_event',
              status: 'SUCCEEDED',
              resultSummary: '已整理可见事件数据',
              refs: [{ type: 'EVENT', id: 7, code: 'YS-1102' }],
            },
          },
        ]),
      },
    })

    await nextTick()
    expect(wrapper.text()).toContain('完整内容')
    expect(wrapper.text()).not.toContain('不应显示的增量')
    expect(wrapper.find('.answer-content strong').text()).toBe('完整内容')
    expect(wrapper.find('.answer-content img').exists()).toBe(false)
    expect(wrapper.find('.answer-content a[href^="javascript"]').exists()).toBe(false)
    expect(wrapper.find('.cite-inline').exists()).toBe(true)

    await wrapper.find('.cite-inline').trigger('click')
    expect(wrapper.emitted('source')).toEqual([[{ type: 'EVENT', id: 7, code: 'YS-1102' }]])

    await wrapper.get('[data-action="copy"]').trigger('click')
    expect(writeText).toHaveBeenCalledWith(expect.stringContaining('完整内容 [1]'))
    expect(writeText.mock.calls[0][0]).toContain('来源：\n[1] YS-1102')
    expect(writeText.mock.calls[0][0]).not.toContain('<script>')
  })

  it('shows only the latest valid approval and delegates writes to the editable card', async () => {
    const pending = {
      approvalId: 91,
      toolCallId: 31,
      toolName: 'create_task' as const,
      expiresAt: '2099-12-29T10:10:00+08:00',
      missingFields: [],
      proposed: { eventId: 11, text: '核对复测结果', ownerId: null, dueText: null, sourceMessageIds: [803] },
    } satisfies components['schemas']['PendingApproval']
    vi.spyOn(approvalApi, 'pending').mockResolvedValue(pending)
    const wrapper = mount(AgentAnswer, {
      props: { detail: approvalDetail(pending.expiresAt), approvalToken: 'synthetic', approvalAssignees: [] },
      global: { plugins: [createPinia()] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('需要你确认后执行')
    expect(wrapper.text()).toContain('create_task')
    expect(wrapper.find('.editable-approval').exists()).toBe(true)
    expect(wrapper.emitted('decide')).toBeUndefined()
    wrapper.unmount()
  })

  it('renders an expired approval as read-only and notifies the parent once', () => {
    const wrapper = mount(AgentAnswer, { props: { detail: approvalDetail('2020-01-01T00:00:00+08:00') } })

    expect(wrapper.text()).toContain('确认已超时 · 未执行任何操作')
    expect(wrapper.find('[data-action="confirm-approval"]').exists()).toBe(false)
    expect(wrapper.emitted('expired')).toEqual([[91]])
  })

  it('renders a cancelled run approval as completed without offering a write action', async () => {
    const cancelled = approvalDetail('2099-12-29T10:10:00+08:00')
    cancelled.run.status = 'CANCELLED'
    cancelled.run.endedAt = '2026-12-29T10:00:03+08:00'
    const wrapper = mount(AgentAnswer, { props: { detail: cancelled } })
    await wrapper.get('[data-action="toggle-trace"]').trigger('click')

    expect(wrapper.text()).toContain('已取消 · 未写入任何数据')
    expect(wrapper.find('[data-action="confirm-approval"]').exists()).toBe(false)
    expect(wrapper.find('[data-action="reject-approval"]').exists()).toBe(false)
    expect(wrapper.emitted('decide')).toBeUndefined()
  })

  it('keeps historical cards read-only and offers retry for a failed run', async () => {
    const wrapper = mount(AgentAnswer, {
      props: {
        readonly: true,
        detail: detail('FAILED', [
          started(),
          {
            runId: 11,
            seq: 2,
            createdAt: '2026-12-29T10:00:02+08:00',
            type: 'error',
            payload: { code: 'LLM_UPSTREAM_ERROR', message: 'upstream stack trace', retryable: true },
          },
        ]),
      },
    })

    expect(wrapper.text()).toContain('模型服务暂时不可用，请稍后重试。')
    expect(wrapper.text()).not.toContain('upstream stack trace')
    expect(wrapper.text()).toContain('只读历史')
    expect(wrapper.find('[data-action="retry"]').exists()).toBe(false)
  })

  it('uses the final trace timestamp for terminal duration and does not invent one', () => {
    const finished = {
      runId: 11,
      seq: 2,
      createdAt: '2026-12-29T10:00:06+08:00',
      type: 'run_finished',
      payload: { status: 'SUCCEEDED' },
    } satisfies Schemas['AgentTraceEvent']
    const withFinished = detail('SUCCEEDED', [started(), finished])
    withFinished.run.endedAt = null
    expect(mount(AgentAnswer, { props: { detail: withFinished } }).text()).toContain('· 6.0s')

    const withoutFinished = detail('SUCCEEDED', [started()])
    withoutFinished.run.endedAt = null
    expect(mount(AgentAnswer, { props: { detail: withoutFinished } }).text()).not.toContain('耗时')
  })

  it('renders explicit summary progress and coverage without inventing an unknown total', () => {
    const wrapper = mount(AgentAnswer, {
      props: {
        detail: detail('RUNNING', [
          started(),
          {
            ...trace,
            seq: 2,
            type: 'status',
            payload: {
              status: 'RUNNING',
              progress: { toolCallId: 31, phase: 'MAP', readCount: 20, processedCount: 5, totalCount: 20, completedBatches: 1, totalBatches: 4 },
            },
          },
          {
            ...trace,
            seq: 3,
            type: 'tool_result',
            payload: {
              toolCallId: 31,
              toolName: 'query_workbench',
              status: 'SUCCEEDED',
              resultSummary: '已读取可见消息',
              coverage: { scope: 'DATE_RANGE', state: 'PARTIAL', readCount: 20, processedCount: 5, reason: '部分消息不可见' },
            },
          },
        ]),
      },
    })
    expect(wrapper.get('[data-progress]').text()).toContain('25%')
    expect(wrapper.get('[data-progress]').text()).toContain('批次 1/4')
    expect(wrapper.get('[data-coverage]').text()).toContain('部分覆盖')
    expect(wrapper.get('[data-coverage]').text()).toContain('总量未知')
    expect(wrapper.get('[data-coverage]').text()).not.toContain('%')
  })

  it('mounts the editable approval for the active owner and forwards the final decision', async () => {
    const pending = {
      approvalId: 91,
      toolCallId: 31,
      toolName: 'create_task' as const,
      expiresAt: '2099-12-29T10:10:00+08:00',
      missingFields: [],
      proposed: { eventId: 11, text: '核对复测结果', ownerId: null, dueText: null, sourceMessageIds: [803] },
    } satisfies components['schemas']['PendingApproval']
    const result = {
      approvalId: 91,
      toolCallId: 31,
      decision: 'APPROVED' as const,
      toolStatus: 'SUCCEEDED' as const,
      decidedAt: '2026-12-29T10:00:03+08:00',
      expiresAt: pending.expiresAt,
      changedFields: ['text'],
    } satisfies components['schemas']['ApprovalResult']
    const pendingSpy = vi.spyOn(approvalApi, 'pending').mockResolvedValue(pending)
    vi.spyOn(approvalApi, 'confirm').mockResolvedValue(result)
    const wrapper = mount(AgentAnswer, {
      props: {
        detail: approvalDetail(pending.expiresAt),
        approvalToken: 'synthetic',
        approvalAssignees: [],
        approvalEventOptions: [{ id: 11, label: '事件 11' }],
        approvalSourceOptions: [{ id: 803, label: '消息 803' }],
      },
      global: { plugins: [createPinia()] },
    })

    await flushPromises()
    expect(pendingSpy).toHaveBeenCalledWith('synthetic', 91, expect.any(AbortSignal))
    expect(wrapper.find('.editable-approval').exists()).toBe(true)
    expect(wrapper.get('[data-field="eventId"]').element.tagName).toBe('SELECT')
    await wrapper.get('[data-field="text"]').setValue('修改后的说明')
    await wrapper.get('.editable-approval form').trigger('submit')
    await nextTick()
    await flushPromises()
    await wrapper.get('[data-action="confirm-final-approval"]').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('approvalDecided')).toEqual([[result]])
    wrapper.unmount()
  })
})
