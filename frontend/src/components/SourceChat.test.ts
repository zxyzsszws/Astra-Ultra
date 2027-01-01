// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import SourceChat from './SourceChat.vue'

vi.mock('./ConversationRoom.vue', () => ({
  default: {
    props: ['id', 'backQuery', 'anchorId'],
    template: '<div data-testid="conversation-room">{{ id }} / {{ anchorId }}</div>',
  },
}))

describe('SourceChat', () => {
  it('reuses ConversationRoom with an empty back query and anchor', async () => {
    const wrapper = mount(SourceChat, { props: { id: 4, anchorId: 803 } })
    await flushPromises()

    expect(wrapper.get('[data-testid="conversation-room"]').text()).toBe('4 / 803')
    await wrapper.get('button[aria-label="关闭会话窗"]').trigger('click')
    expect(wrapper.emitted('close')).toHaveLength(1)
  })
})
