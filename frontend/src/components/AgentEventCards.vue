<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import dayjs from 'dayjs'
import { agentApi, finalAnswerItems, type AgentRunDetail, type AnswerItem, type EventOverview } from '../api/agent'
import type { components } from '../api/generated'
import { useAuth } from '../stores/auth'
import AppIcon from './AppIcon.vue'

const props = defineProps<{ detail: AgentRunDetail }>()
const emit = defineEmits<{ source: [ref: components['schemas']['ToolReference'], tab?: 'questions' | 'tasks', questionId?: number]; loaded: [] }>()
const auth = useAuth()
const selected = computed(() => finalAnswerItems(props.detail))
const ids = computed(() => selected.value?.map(item => item.event.id) ?? [])
const legacyEventResult = computed(() => props.detail.run.status === 'SUCCEEDED' &&
  selected.value === undefined && props.detail.traceEvents.some(event =>
    event.type === 'tool_result' && event.payload.status === 'SUCCEEDED' &&
    (event.payload.refs ?? []).some(ref => ref.type === 'EVENT' || ref.eventId !== undefined)))
const cards = ref<EventOverview[]>([])
const open = ref<number[]>([])
const error = ref(false)
const missing = ref(false)
const revision = ref(0)
const sourcesOpen = ref(false)
const selectedSources = computed(() => {
  const visible = new Set(cards.value.map(card => card.eventId))
  const sources = new Map<string, AnswerItem['sources'][number]>()
  for (const item of selected.value ?? []) {
    if (!visible.has(item.event.id)) continue
    for (const source of item.sources) {
      const key = `${source.ref.type}:${source.ref.id}`
      if (!sources.has(key)) sources.set(key, source)
    }
  }
  return [...sources.values()]
})
function refresh() { if (ids.value.length) revision.value++ }
onMounted(() => window.addEventListener('focus', refresh))
onUnmounted(() => window.removeEventListener('focus', refresh))
let initialized = false
watch([() => props.detail.run.id, () => ids.value.join(','), () => auth.token, revision],
  async ([runId,key,token], previous, invalidate) => {
  const controller = new AbortController()
  invalidate(() => controller.abort())
  cards.value = []
  error.value = missing.value = false
  if (previous?.[0] !== runId || previous?.[1] !== key || previous?.[2] !== token) {
    initialized = false
    open.value = []
    sourcesOpen.value = false
  }
  if (!key || !token) return
  const wanted = ids.value
  try {
    const byId = new Map<number, EventOverview>()
    for (let i = 0; i < wanted.length; i += 20) {
      const batch = wanted.slice(i, i + 20)
      const data = await agentApi.eventOverviews(token, batch, controller.signal)
      if (controller.signal.aborted) return
      for (const card of data) if (batch.includes(card.eventId)) byId.set(card.eventId, card)
    }
    cards.value = wanted.flatMap(id => byId.get(id) ?? [])
    missing.value = cards.value.length < wanted.length
    if (!initialized && cards.value.length) {
      open.value = cards.value.slice(0, 1).map(card => card.eventId)
      initialized = true
    } else open.value = open.value.filter(id => byId.has(id))
    emit('loaded')
  } catch {
    if (!controller.signal.aborted) error.value = true
  }
}, { immediate: true })
function toggle(id: number) {
  open.value = open.value.includes(id) ? open.value.filter(value => value !== id) : [...open.value, id]
}
function view(card: EventOverview, tab?: 'tasks' | 'questions', questionId?: number) {
  emit('source', { type:'EVENT', id:card.eventId, code:card.code }, tab, questionId)
}
</script>

<template>
  <section v-if="cards.length || missing || error || legacyEventResult" aria-label="事件概览" class="event-cards">
    <p v-if="legacyEventResult">此回答暂无可用事件选集。</p>
    <small v-if="detail.run.endedAt">回答于 {{ dayjs(detail.run.endedAt).format('YYYY-MM-DD HH:mm') }}</small>
    <div v-if="selectedSources.length" class="answer-sources">
      <button type="button" :aria-expanded="sourcesOpen" @click="sourcesOpen = !sourcesOpen">
        <AppIcon name="chevron" :class="{ 'turned': sourcesOpen }" />查看来源（{{ selectedSources.length }}）
      </button>
      <ul v-if="sourcesOpen">
        <li v-for="source in selectedSources" :key="`${source.ref.type}:${source.ref.id}`">
          <button type="button" @click="emit('source', source.ref)">{{ source.label }}</button>
        </li>
      </ul>
    </div>
    <article v-for="card in cards" :key="card.eventId">
      <header v-if="open.includes(card.eventId)">
        <AppIcon name="work" /><div><strong>工作台事件</strong><small>{{ [card.conversationName, card.code].filter(Boolean).join(' · ') }}</small></div>
      </header>
      <button type="button" class="title" :aria-expanded="open.includes(card.eventId)" @click="toggle(card.eventId)">
        {{ card.title }} <AppIcon name="chevron" :class="{ 'turned': open.includes(card.eventId) }" />
      </button>
      <p v-if="card.progressSummary">{{ card.progressSummary }}</p>
      <template v-if="open.includes(card.eventId)">
        <dl>
          <div><dt>负责人</dt><dd>{{ card.ownerName }}</dd></div>
          <div><dt>问题单</dt><dd><button @click="view(card, 'questions')">{{ card.questionCount }} 个问题 · {{ card.replyCount }} 条答复</button></dd></div>
          <div><dt>任务</dt><dd><button @click="view(card, 'tasks')">{{ card.taskCount }} 项任务 · 已完成 {{ card.completedTaskCount }} 项</button></dd></div>
          <div v-for="q in card.awaitingReply" :key="q.id"><dt>待回应</dt><dd><button @click="view(card, 'questions', q.id)">{{ q.title }}</button></dd></div>
          <div><dt>下一步</dt><dd>{{ card.nextStep || '暂无' }}</dd></div>
        </dl>
        <small>事件更新于 {{ dayjs(card.updatedAt).format('YYYY-MM-DD HH:mm') }}</small>
        <button class="open" type="button" @click="view(card)"><AppIcon name="split" />在右侧打开事件</button>
      </template>
    </article>
    <p v-if="missing">部分事件不可用或已无查看权限。</p>
    <p v-if="error" role="alert">无法加载最新事件概览。<button @click="refresh">重新加载</button></p>
  </section>
</template>

<style scoped>
.event-cards {display:grid;gap:10px;min-width:0;overflow-wrap:anywhere}
article {padding:14px 18px;background:var(--color-bg-card);border:1px solid var(--color-border-default);border-radius:16px;min-width:0}
header,.open,.title {display:flex;align-items:center;gap:10px}
header>svg {width:32px;height:32px;padding:6px;border:1px solid var(--color-border-default);border-radius:50%}
small {display:block;color:var(--color-text-tertiary)}
.title {font-size:var(--font-size-18);font-weight:var(--font-weight-semibold);justify-content:space-between;width:100%;text-align:left}
header+.title {margin-top:12px}
p {margin-top:6px;color:var(--color-text-secondary)}
dl {margin:8px 0 4px}
dl>div {display:grid;grid-template-columns:24% 1fr;border-top:1px solid var(--color-border-default);padding:6px 0;gap:8px}
dt {color:var(--color-text-secondary)}
dd {margin:0;min-width:0}
dd button,p button {color:var(--color-text-link);text-align:left;width:100%}
dd button::after {content:'›';float:right}
.open {background:var(--color-text-primary);color:var(--color-bg-card);justify-content:center;border-radius:24px;padding:9px;width:100%;margin-top:9px}
.open svg {width:16px;height:16px}
.answer-sources button {display:inline-flex;align-items:center;gap:var(--space-4);color:var(--color-text-link);text-align:left}
.answer-sources ul {list-style:none;padding-left:var(--space-20)}
.answer-sources svg,.title svg {width:var(--workspace-chevron);height:var(--workspace-chevron);transform:rotate(-90deg)}
.answer-sources svg.turned,.title svg.turned {transform:none}
</style>
