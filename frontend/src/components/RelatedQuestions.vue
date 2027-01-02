<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { listConversationQuestions, questionLabels } from '../api/workbench'
import { useAuth } from '../stores/auth'
import type { components } from '../api/generated'
const props = defineProps<{ conversationId: number }>()
const auth = useAuth()
const result = ref<components['schemas']['ConversationQuestionPage']>()
const failed = ref(false)
const page = ref(1)
let controller: AbortController | undefined
async function load(next: number) {
  controller?.abort()
  controller = new AbortController()
  const { signal } = controller
  const token = auth.token
  page.value = next
  failed.value = false
  result.value = undefined
  try {
    const data = await listConversationQuestions(
      token,
      props.conversationId,
      { page: next, pageSize: 10 },
      signal,
    )
    if (!signal.aborted && token === auth.token) result.value = data
  } catch {
    if (!signal.aborted && token === auth.token) failed.value = true
  }
}
watch(
  () => props.conversationId,
  () => load(1),
  { immediate: true },
)
onBeforeUnmount(() => controller?.abort())
</script>
<template>
  <section aria-label="相关事项">
    <strong>相关事项</strong>
    <p v-if="failed" role="alert">相关事项加载失败 <button @click="load(page)">重试</button></p>
    <p v-else-if="!result" role="status">正在加载相关事项…</p>
    <p v-else-if="!result.items.length">该会话暂无关联的问题</p>
    <template v-else>
      <RouterLink
        v-for="item in result.items"
        :key="item.id"
        :to="
          item.eventId === null
            ? '/work/question/' + item.id
            : { path: '/work/event/' + item.eventId, query: { questions: String(item.id) } }
        "
      >
        <span :title="item.title">{{ item.title }}</span
        ><small>{{ questionLabels[item.status] }}</small>
      </RouterLink>
      <footer v-if="result.total > result.pageSize">
        <button :disabled="page === 1" @click="load(page - 1)">上一页</button>
        <small>{{ page }} / {{ Math.ceil(result.total / result.pageSize) }}</small>
        <button :disabled="page * result.pageSize >= result.total" @click="load(page + 1)">下一页</button>
      </footer>
    </template>
  </section>
</template>
<style scoped>
section {
  border-top: 1px solid var(--color-border-default);
  padding-block: var(--space-12);
}
strong {
  display: block;
  margin-bottom: var(--space-6);
}
p,
small {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
button,
a:hover {
  color: var(--color-brand-primary);
}
a,
footer {
  display: flex;
  justify-content: space-between;
  gap: var(--space-8);
  align-items: center;
  min-height: 32px;
  font-size: var(--font-size-13);
}
a span {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
small {
  flex: none;
}
</style>
