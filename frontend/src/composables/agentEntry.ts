import { inject, type InjectionKey } from 'vue'
import type { components } from '../api/generated'
type S = components['schemas']
export type ContextChip = S['AgentContextRef'] & { label: string }
export type AgentEntry = { content: string; chips: ContextChip[] }
export const agentKey: InjectionKey<(entry?: AgentEntry) => void> = Symbol('open-agent')
export function useAgentEntry() {
  const open = inject(agentKey, undefined)
  return {
    analyze(item: S['WorkbenchDetail'], question?: S['Question']) {
      if (item.itemType !== 'event') return
      const chips: ContextChip[] = [
        { type: 'EVENT', id: item.itemId, label: '@this 事件 ' + item.code + ' · ' + item.title },
      ]
      if (question && item.questions.some((q) => q.id === question.id))
        chips.push({
          type: 'QUESTION',
          id: question.id,
          label: '问题 ' + question.code + ' · ' + question.title,
        })
      open?.({ content: '@this 分析当前事件的进展、问题与下一步', chips })
    },
    summarize(room: S['ConversationDetail']) {
      open?.({
        content: '总结当前会话的要点、进展与待办',
        chips: [
          {
            type: 'CONVERSATION',
            id: room.id,
            label: '会话 · ' + room.name + (room.type === 'DIRECT' ? '（单聊）' : '（群聊）'),
          },
        ],
      })
    },
  }
}
export function describeRef(ref: S['AgentContextRef']): ContextChip {
  return {
    ...ref,
    label:
      { EVENT: '@this 事件', QUESTION: '问题', CONVERSATION: '会话', MESSAGE: '消息' }[ref.type] +
      ' #' +
      ref.id,
  }
}
