import type { components } from '../api/generated'
type S = components['schemas']
export type ContextChip = S['AgentContextRef'] & { label: string }
export type AgentEntry = { content: string; chips: ContextChip[] }
export function describeRef(ref: S['AgentContextRef']): ContextChip {
  return {
    ...ref,
    label:
      { EVENT: '事件', QUESTION: '问题', CONVERSATION: '会话', MESSAGE: '消息' }[ref.type] +
      ' #' +
      ref.id,
  }
}

export const shortcuts = [
  { key: 'follow', order: 1, enabled: true, icon: 'work', title: '查看跟进事件', prompt: '请列出我正在跟进的事件和最新进展。', required: null },
  { key: 'summary', order: 2, enabled: true, icon: 'messages', title: '总结群聊消息', prompt: '请总结所选消息范围内的要点、进展与待办。', required: 'CONVERSATION' },
  { key: 'awaiting', order: 3, enabled: true, icon: 'document', title: '查询等我回复的问题', prompt: '请查询正在等我回复的问题，列出所属事件及问题。', required: null },
  { key: 'progress', order: 4, enabled: true, icon: 'admin', title: '分析事件进展', prompt: '请分析所选事件的进展、风险与下一步行动。', required: 'EVENT' },
] as const
export type Shortcut = typeof shortcuts[number]
