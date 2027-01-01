import type { components } from '../api/generated'

type Schemas = components['schemas']
type Conversation = Schemas['ConversationSummary'] | Schemas['ConversationDetail']

export function conversationName(room: Conversation): string {
  if (room.type === 'DIRECT') {
    // Only Core's summary carries a viewer-specific name. A detail can
    // still contain a stored name and members when the summary is blank.
    return 'members' in room ? '单聊' : room.name.trim() || '单聊'
  }
  return room.name.trim() || '群聊 · ' + (room.code.trim() || '#' + room.id)
}
