<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import ConversationRoom from './ConversationRoom.vue'
import type { components } from '../api/generated'

const props = withDefaults(
  defineProps<{
    id: number
    anchorId?: number
    question?: Pick<components['schemas']['Question'], 'id' | 'code'>
    backQuery?: Record<string, string | number>
  }>(),
  { backQuery: () => ({}) },
)

const emit = defineEmits<{ close: []; answered: [] }>()
const dialog = ref<HTMLDialogElement>()
const closeButton = ref<HTMLButtonElement>()
const room = ref<InstanceType<typeof ConversationRoom>>()
let previousFocus: Element | null = null

function close() {
  if (room.value?.sending) return
  const element = dialog.value
  if (element?.open) {
    try {
      element.close()
    } catch {
      element.removeAttribute('open')
    }
  }
  if (previousFocus instanceof HTMLElement) previousFocus.focus()
  emit('close')
}

function escape(event: KeyboardEvent) {
  if (event.defaultPrevented) return
  event.preventDefault()
  close()
}

function onDialogClick(event: MouseEvent) {
  if (event.target === event.currentTarget) close()
}

onMounted(() => {
  previousFocus = document.activeElement
  const element = dialog.value
  if (element) {
    try {
      if (typeof element.showModal === 'function') element.showModal()
      else element.setAttribute('open', '')
    } catch {
      element.setAttribute('open', '')
    }
  }
  closeButton.value?.focus()
})

onBeforeUnmount(() => {
  dialog.value?.close?.()
})
</script>

<template>
  <dialog
    ref="dialog"
    class="source-chat"
    aria-label="会话弹窗"
    @cancel.prevent="close"
    @keydown.esc.stop="escape"
    @click="onDialogClick"
  >
    <section class="dialog-card" @click.stop>
      <ConversationRoom
        ref="room"
        embedded
        :id="props.id"
        :back-query="props.backQuery"
        :anchor-id="props.anchorId"
        :question="props.question"
        @answered="emit('answered')"
      />
      <footer>
        <button
          ref="closeButton"
          class="secondary"
          aria-label="关闭会话窗"
          :disabled="room?.sending"
          @click="close"
        >
          关闭
        </button>
      </footer>
    </section>
  </dialog>
</template>

<style scoped>
.source-chat {
  width: min(880px, calc(100% - 32px));
  max-height: min(940px, 92dvh);
  padding: 0;
  border: 0;
  border-radius: var(--radius-semantic-modal, 14px);
  background: transparent;
  box-shadow: var(--shadow-modal);
  color: var(--color-text-primary);
  overflow: hidden;
}
.source-chat::backdrop {
  background: var(--color-overlay-mask, rgba(15, 23, 42, 0.42));
}
.dialog-card {
  display: flex;
  flex-direction: column;
  height: min(940px, 92dvh);
  max-height: 92dvh;
  overflow: hidden;
  background: var(--color-bg-card);
}
.dialog-card :deep(.room) {
  min-height: 0;
  flex: 1;
}
footer {
  display: flex;
  justify-content: flex-end;
  flex: none;
  padding: var(--space-10) var(--space-16);
  border-top: 1px solid var(--color-border-default);
  background: var(--color-bg-card);
}
@media (max-width: 767px) {
  .source-chat {
    width: 100%;
    max-width: 100%;
    max-height: 100dvh;
    border-radius: 0;
  }
  .dialog-card {
    height: 100dvh;
    max-height: 100dvh;
  }
}
</style>
