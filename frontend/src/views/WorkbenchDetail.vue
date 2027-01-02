<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import { getWorkbenchItem, questionLabels } from '../api/workbench'
import { ApiError } from '../api/client'
import type { components } from '../api/generated'
import { useAuth } from '../stores/auth'
import { useWorkspace } from '../stores/workspace'
import { dropPrefix } from '../stores/sessionState'
import AppIcon from '../components/AppIcon.vue'
import WorkbenchReply from '../components/WorkbenchReply.vue'
import WorkbenchTasks from '../components/WorkbenchTasks.vue'

type S = components['schemas']
type TabKey = 'questions' | 'tasks' | 'timeline' | 'evidence'
type TimelineRow = {
  id: string
  actor: string
  action: string
  at: string
  content: string
  messageId?: number
  questionId?: number
}

const route = useRoute()
const router = useRouter()
const auth = useAuth()
const workspace = useWorkspace()
const detail = ref<S['WorkbenchDetail']>()
const unavailable = ref(false)
const failed = ref(false)
const loading = ref(false)
const expanded = ref<string[]>([])
const expandedQuestions = ref<number[]>([])
const replyQuestionId = ref<number>()
let returnSource: { id: number; buttonIndex: number } | undefined
const replyPanel = ref<HTMLElement>()
const root = ref<HTMLElement>()
let request: AbortController | undefined
let firstActivation = true

const tabKeys: { key: TabKey; label: string }[] = [
  { key: 'questions', label: '问题单' },
  { key: 'tasks', label: '任务' },
  { key: 'timeline', label: '处理经过' },
  { key: 'evidence', label: '消息证据' },
]

function readQueryString(value: unknown): string {
  return Array.isArray(value) ? (typeof value[0] === 'string' ? value[0] : '') : typeof value === 'string' ? value : ''
}

function parseIds(value: unknown): number[] {
  const raw = readQueryString(value)
  return raw
    .split(',')
    .map((item) => Number(item))
    .filter((item, index, values) => Number.isSafeInteger(item) && item > 0 && values.indexOf(item) === index)
}

function readTab(value: unknown): TabKey {
  const raw = readQueryString(value)
  return tabKeys.some((tab) => tab.key === raw) ? (raw as TabKey) : 'questions'
}

const activeTab = ref<TabKey>(readTab(route.query.tab))
const matchedQuestionIds = computed(() => {
  const ids = parseIds(route.query.questions)
  if (ids.length) return ids
  return parseIds(route.query.issue ?? route.query.questionId).slice(0, 1)
})
const matchedTaskIds = computed(() => {
  const ids = parseIds(route.query.tasks)
  if (ids.length) return ids
  return parseIds(route.query.task ?? route.query.taskId).slice(0, 1)
})
const returnTo = computed(() => {
  const query: Record<string, string> = {}
  for (const key of ['filter', 'quickFilter', 'page', 'q', 'pageSize']) {
    const value = readQueryString(route.query[key])
    if (value) query[key] = value
  }
  return { path: '/work', query }
})
const sources = computed(() => new Map(detail.value?.sources.map((source) => [source.id, source]) ?? []))
const evidenceByMessage = computed(() => new Map(detail.value?.evidence.map((source) => [source.messageId, source]) ?? []))
const orderedEvidence = computed(() => [...(detail.value?.evidence ?? [])]
  .sort((a, b) => Date.parse(b.sentAt) - Date.parse(a.sentAt) || b.id - a.id))
const visibleProgress = computed(
  () => detail.value?.progress.messageIds.filter((id) => sources.value.has(id)) ?? [],
)
function sourceLabel(id: number): string {
  const source = sources.value.get(id)
  const evidence = evidenceByMessage.value.get(id)
  const at = source?.sentAt || evidence?.sentAt
  return [source?.conversationName || evidence?.conversationName, source?.senderName || evidence?.senderName, at && time(at)]
    .filter(Boolean).join(' · ') || '查看相关消息'
}
const timelineRows = computed<TimelineRow[]>(() => {
  const item = detail.value
  if (!item) return []
  const rows: TimelineRow[] = []
  const visibleFacts = new Set(visibleProgress.value)
  for (const question of item.questions) {
    rows.push({ id: `question-${question.id}`, actor: question.askedBy.name, action: '提问', at: question.askedAt, content: question.questionText, questionId: question.id })
    for (const reply of question.replies) {
      rows.push({ id: `reply-${reply.id}`, actor: reply.repliedBy.name, action: '答复', at: reply.createdAt, content: reply.content, messageId: sources.value.has(reply.messageId) ? reply.messageId : undefined, questionId: question.id })
    }
  }
  for (const evidence of item.evidence) {
    if (!visibleFacts.has(evidence.messageId) || evidence.useType === 'CONTEXT_ONLY' ||
      !evidence.summary.trim() || rows.some(row => row.messageId === evidence.messageId)) continue
    rows.push({ id: `evidence-${evidence.id}`, actor: evidence.senderName, action: evidence.stage || evidence.kind || '进展', at: evidence.sentAt, content: evidence.summary, messageId: sources.value.has(evidence.messageId) ? evidence.messageId : undefined })
  }
  return rows.sort((left, right) => Date.parse(left.at) - Date.parse(right.at) || left.id.localeCompare(right.id))
})
const tabKeysWithCount = computed(() => tabKeys.map((tab) => ({
  ...tab,
  count: tab.key === 'questions' ? detail.value?.questions.length ?? 0 : tab.key === 'tasks' ? detail.value?.tasks.length ?? 0 : tab.key === 'timeline' ? timelineRows.value.length : detail.value?.evidence.length ?? 0,
})))

function questionExpanded(id: number): boolean { return expandedQuestions.value.includes(id) }
function setActiveTab(tab: TabKey) {
  activeTab.value = tab
  if (readTab(route.query.tab) !== tab) void router.replace({ query: { ...route.query, tab: tab === 'questions' ? undefined : tab } })
}
function toggleQuestion(id: number) {
  expandedQuestions.value = expandedQuestions.value.includes(id) ? expandedQuestions.value.filter((value) => value !== id) : [...expandedQuestions.value, id]
}
function openQuestionReply(id: number) {
  replyQuestionId.value = id
  void nextTick(focusInlineReply)
}
function closeInlineReply() {
  replyQuestionId.value = undefined
}
function focusInlineReply() {
  const candidate = replyPanel.value as unknown as HTMLElement | HTMLElement[] | undefined
  const panel = Array.isArray(candidate) ? candidate[0] : candidate
  panel?.scrollIntoView?.({ block: 'center' })
  panel?.querySelector<HTMLTextAreaElement>('textarea')?.focus()
}
function toggle(key: string) {
  expanded.value = expanded.value.includes(key) ? expanded.value.filter((value) => value !== key) : [...expanded.value, key]
}
function time(date?: string | null) { return date ? dayjs(date).format('MM-DD HH:mm') : '—' }
function openConversation(_conversationId: number, anchorId: number) {
  const buttons = Array.from(root.value?.querySelectorAll<HTMLElement>(`[data-source-anchor="${anchorId}"]`) ?? [])
  returnSource = { id: anchorId, buttonIndex: Math.max(0, buttons.indexOf(document.activeElement as HTMLElement)) }
  const from = route.fullPath.startsWith('/') ? route.fullPath : `/work/${route.params.itemType}/${route.params.itemId}`
  void router.push({ path: '/messages', query: { messageId: String(anchorId), from } })
}
function showSource(id: number) {
  if (!sources.value.has(id)) return
  openConversation(sources.value.get(id)!.conversationId, id)
}
function applyRouteMatches() {
  if (!detail.value) return
  const available = new Set(detail.value.questions.map((question) => question.id))
  expandedQuestions.value = [...new Set([...expandedQuestions.value, ...matchedQuestionIds.value.filter((id) => available.has(id))])]
  if (!matchedQuestionIds.value.length && !expandedQuestions.value.length && detail.value.questions[0]) {
    expandedQuestions.value = [detail.value.questions[0].id]
  }
  if (matchedQuestionIds.value.length && !readQueryString(route.query.tab)) activeTab.value = 'questions'
  if (matchedTaskIds.value.length && (readQueryString(route.query.tab) === 'tasks' || (!matchedQuestionIds.value.length && !readQueryString(route.query.tab)))) activeTab.value = 'tasks'
}
async function load(refresh = false) {
  request?.abort()
  request = new AbortController()
  const { signal } = request
  const token = auth.token
  const itemType = route.params.itemType
  const itemId = Number(route.params.itemId)
  failed.value = false
  unavailable.value = false
  if (!refresh) {
    expanded.value = []
    expandedQuestions.value = []
    replyQuestionId.value = undefined
    returnSource = undefined
    detail.value = undefined
  }
  if ((itemType !== 'event' && itemType !== 'question') || !Number.isSafeInteger(itemId) || itemId < 1) {
    unavailable.value = true
    loading.value = false
    return
  }
  loading.value = true
  try {
    const data = await getWorkbenchItem(token, { itemType, itemId }, signal)
    if (!signal.aborted && token === auth.token) {
      detail.value = {
        ...data,
        questions: [...data.questions].sort((a, b) => Date.parse(b.askedAt) - Date.parse(a.askedAt) || b.id - a.id).map(question => ({
          ...question,
          replies: [...question.replies].sort((a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt) || a.id - b.id),
        })),
      }
      if (!refresh || !expandedQuestions.value.length) applyRouteMatches()
      if (!data.questions.some(question => question.id === replyQuestionId.value)) replyQuestionId.value = undefined
      workspace.setTitle(`${itemType}:${itemId}`, data.title)
      if (returnSource) {
        const target = returnSource
        returnSource = undefined
        await nextTick()
        if (!signal.aborted && sources.value.has(target.id))
          root.value?.querySelectorAll<HTMLElement>(`[data-source-anchor="${target.id}"]`)[target.buttonIndex]?.focus({ preventScroll: true })
      }
    }
  } catch (error) {
    if (signal.aborted || token !== auth.token) return
    if (error instanceof ApiError && [403, 404].includes(error.status)) {
      unavailable.value = true
      detail.value = undefined
      replyQuestionId.value = undefined
      expandedQuestions.value = []
      returnSource = undefined
      workspace.setTitle(`${itemType}:${itemId}`, '')
      dropPrefix(`${itemType}:${itemId}:`)
    } else failed.value = true
  } finally {
    if (!signal.aborted) loading.value = false
  }
}
const itemKey = computed(() => `${route.params.itemType}/${route.params.itemId}`)
watch(itemKey, () => void load(), { immediate: true })
onActivated(() => {
  if (firstActivation) {
    firstActivation = false
    return
  }
  // A kept-alive page must not reveal a previously authorized snapshot while
  // the current account/object is being rechecked.
  detail.value = undefined
  unavailable.value = false
  failed.value = false
  workspace.setTitle(`${route.params.itemType}:${route.params.itemId}`, '')
  void load(true)
})
watch(() => [route.query.questions, route.query.tasks, route.query.issue, route.query.task, route.query.tab] as const, () => {
  activeTab.value = readTab(route.query.tab)
  applyRouteMatches()
})
watch(() => [detail.value, matchedTaskIds.value] as const, async ([item, taskIds]) => {
  if (!item || item.itemType !== 'event' || !taskIds.length) return
  await nextTick()
  const first = taskIds.find((id) => item.tasks.some((task) => task.id === id))
  if (first) root.value?.querySelector<HTMLElement>(`[data-task-id="${first}"]`)?.scrollIntoView?.({ block: 'center' })
}, { flush: 'post' })
onBeforeUnmount(() => request?.abort())
</script>

<template>
  <div ref="root" class="work-detail" :aria-busy="loading">
    <header class="detail-topline">
      <RouterLink :to="returnTo" class="back"><AppIcon name="arrow" />返回列表</RouterLink>
      <code v-if="detail">{{ detail.code }}</code>
      <span v-for="tag in detail?.pendingTags" :key="tag" class="pending-tag">{{ tag }}</span>
      <time v-if="detail?.updatedAt" class="updated-at">更新于 {{ time(detail.updatedAt) }}</time>
    </header>
    <section v-if="unavailable" class="center-state" role="alert">
      <AppIcon name="lock" class="state-icon" /><h1>无法查看该事项</h1><p>该事项不存在，或你当前无权查看。</p>
      <RouterLink class="primary" :to="returnTo">返回工作台</RouterLink>
    </section>
    <div v-else-if="failed" class="problem" role="alert">{{ detail ? '刷新失败，当前显示上次加载的内容。' : '详情加载失败，请稍后重试。' }} <button class="secondary" type="button" @click="load(!!detail)">重试</button></div>
    <div v-else-if="!detail" class="skeleton" role="status" aria-label="正在加载事项"><i /><i /><i /></div>
    <template v-if="detail">
      <div class="headline"><h1>{{ detail.title }}</h1></div>
      <section class="summary" aria-label="当前进展">
        <p class="lead"><strong>当前进展</strong>{{ detail.progress.summary || '暂无进展摘要' }}</p>
        <p v-if="visibleProgress.length" class="summary-line">
          <button v-for="id in visibleProgress.slice(0, expanded.includes('cites') ? undefined : 1)" :key="id"
            type="button" class="link" :title="sources.get(id)?.code" :data-source-anchor="id" @click="showSource(id)">{{ sourceLabel(id) }}</button>
          <button v-if="visibleProgress.length > 1" type="button" class="link" :aria-expanded="expanded.includes('cites')" @click="toggle('cites')">{{ expanded.includes('cites') ? '收起证据' : '查看相关证据' }}</button>
        </p>
        <p><strong>下一步</strong>{{ detail.nextStep || '待明确' }}</p>
      </section>
      <nav class="detail-tabs" role="tablist" aria-label="事件详情分区">
        <button v-for="tab in tabKeysWithCount" :id="`detail-tab-${tab.key}`" :key="tab.key" type="button" role="tab" :aria-selected="activeTab === tab.key" :aria-controls="`detail-panel-${tab.key}`" @click="setActiveTab(tab.key)">{{ tab.label }} <small>{{ tab.count }}</small></button>
      </nav>
      <section v-if="activeTab === 'questions'" id="detail-panel-questions" class="detail-panel" role="tabpanel" aria-labelledby="detail-tab-questions">
        <p v-if="!detail.questions.length" class="muted">暂无问题记录</p>
        <article v-for="question in detail.questions" :key="question.id" :data-question-id="question.id" class="question">
          <button type="button" class="question-head" :aria-expanded="questionExpanded(question.id)" @click="toggleQuestion(question.id)">
            <AppIcon name="chevron" :class="{ rotated: questionExpanded(question.id) }" />
            <strong>{{ question.title }}</strong>
            <span class="status-text" :data-status="question.status">{{ questionLabels[question.status] }}</span>
          </button>
          <div class="question-meta">
            <span>{{ question.code }}</span><span>{{ question.assignee ? '处理人 ' + question.assignee.name : '待认领' }}</span>
            <span>{{ question.replies.length }} 条答复</span>
          </div>
          <div v-if="questionExpanded(question.id)" class="discussion">
            <div class="discussion-node">
              <span class="node-icon"><AppIcon name="work" /></span>
              <div class="node-body">
                <div class="timeline-meta"><strong>{{ question.askedBy.name }}</strong><span>提问</span><time>{{ time(question.askedAt) }}</time></div>
                <p>{{ question.questionText }}</p>
              </div>
            </div>
            <div v-for="reply in question.replies" :key="reply.id" class="discussion-node">
              <span class="node-icon reply-icon"><AppIcon name="reply" /></span>
              <div class="node-body">
                <div class="timeline-meta"><strong>{{ reply.repliedBy.name }}</strong><span>答复</span>
                  <button v-if="sources.has(reply.messageId)" type="button" class="timeline-time"
                    :data-source-anchor="reply.messageId" @click="showSource(reply.messageId)">{{ time(reply.createdAt) }} · 查看消息</button>
                  <time v-else>{{ time(reply.createdAt) }}</time>
                </div>
                <p>{{ reply.content }}</p>
              </div>
            </div>
            <div v-if="question.sourceMessageIds.some(id => sources.has(id))" class="question-evidence">
              <span class="muted">相关证据</span>
              <button v-for="id in question.sourceMessageIds.filter(id => sources.has(id))" :key="id"
                type="button" class="link" :data-source-anchor="id" @click="showSource(id)">{{ sourceLabel(id) }}</button>
            </div>
            <div class="question-actions">
              <button v-if="replyQuestionId === question.id" type="button" aria-label="关闭就地回复" class="link reply-open" @click="closeInlineReply">收起输入框</button>
              <button v-else type="button" class="link reply-open" @click="openQuestionReply(question.id)"><AppIcon name="reply" />{{ question.replies.length ? '补充答复' : '回复问题' }}</button>
            </div>
            <div v-if="replyQuestionId === question.id" ref="replyPanel" class="inline-reply">
              <WorkbenchReply :key="question.id" compact :detail="detail" :question-id="question.id" @view="openConversation" @sent="load(true)" />
            </div>
          </div>
        </article>
      </section>
      <section v-else-if="activeTab === 'tasks'" id="detail-panel-tasks" class="detail-panel" role="tabpanel" aria-labelledby="detail-tab-tasks"><WorkbenchTasks v-if="detail.itemType === 'event'" :event-code="detail.code" :target-id="matchedTaskIds[0]" :target-ids="matchedTaskIds" :tasks="detail.tasks" :sources="detail.sources" @source="showSource" @changed="load(true)" /><p v-else class="muted">独立问题没有可见任务。</p></section>
      <section v-else-if="activeTab === 'timeline'" id="detail-panel-timeline" class="detail-panel" role="tabpanel" aria-labelledby="detail-tab-timeline"><div class="panel-heading"><h2>处理经过</h2><span>{{ timelineRows.length }} 条记录</span></div><p v-if="!timelineRows.length" class="muted">暂无有依据的处理记录</p><div v-else class="timeline-list"><article v-for="row in timelineRows" :key="row.id" class="timeline-row"><span class="node-icon">·</span><div><div class="timeline-meta"><strong>{{ row.actor }}</strong><span>{{ row.action }}</span><time>{{ time(row.at) }}</time></div><p>{{ row.content }}</p><button v-if="row.messageId" type="button" class="timeline-time" :data-source-anchor="row.messageId" @click="showSource(row.messageId)">查看消息</button></div></article></div></section>
      <section v-else id="detail-panel-evidence" class="detail-panel" role="tabpanel" aria-labelledby="detail-tab-evidence"><div class="panel-heading"><h2>消息证据</h2><span>{{ detail.evidence.length }} 条可见证据</span></div><p v-if="!detail.evidence.length" class="muted">暂无消息证据</p><article v-for="entry in orderedEvidence" :key="entry.id" class="evidence-row"><div class="evidence-meta"><strong>{{ entry.senderName }}</strong><span>{{ entry.conversationName }}</span><span>{{ entry.stage || entry.kind }}</span><time>{{ time(entry.sentAt) }}</time><span v-if="entry.useType === 'CONTEXT_ONLY'" class="readonly-tag">只读背景</span></div><p>{{ entry.summary.trim() || '暂无可用摘要' }}</p><button v-if="sources.has(entry.messageId)" type="button" class="timeline-time" :title="entry.messageCode" :data-source-anchor="entry.messageId" @click="showSource(entry.messageId)">查看消息</button></article></section>
    </template>
  </div>
</template>

<style scoped>
.work-detail { max-width: var(--layout-form-max); min-height: 100%; margin: auto; padding: var(--space-16) var(--layout-page-pad-x-detail) var(--layout-page-pad-bottom); overflow-wrap: anywhere; }
.detail-topline, .headline, .summary-line, .panel-heading, .question-head, .question-meta, .question-actions, .timeline-meta, .evidence-meta { display: flex; align-items: center; gap: var(--space-8); flex-wrap: wrap; }
.detail-topline { min-height: 32px; margin-bottom: var(--space-10); }
.detail-topline .updated-at { margin-left: auto; color: var(--color-text-tertiary); font-size: var(--font-size-12); }
.back, .link, .cite, .timeline-time { min-height: 28px; color: var(--color-text-link); font-size: var(--font-size-13); }
.back svg { width: 15px; transform: rotate(180deg); }
.pending-tag, .current-tag, .readonly-tag { padding: 3px 7px; border-radius: var(--radius-xs); color: var(--color-brand-primary); background: var(--color-brand-primary-soft); font-size: var(--font-size-12); }
.headline { justify-content: space-between; gap: var(--space-12); }
h1 { font-size: var(--workspace-detail-title-size); font-weight: var(--workspace-detail-title-weight); line-height: var(--workspace-detail-title-line); color: var(--workspace-text); }
.summary { margin: var(--space-10) 0 var(--space-14); padding: 0 0 var(--space-12); border-bottom: 1px solid var(--color-border-subtle); }
.summary strong { margin-right: var(--space-10); color: var(--color-brand-primary); }
.summary small, .muted, .question-meta, .plain-time { color: var(--color-text-tertiary); font-size: var(--font-size-12); }
.summary .cite, .evidence-row .cite { min-height: 24px; padding: 2px 7px; border-radius: var(--radius-sm); background: var(--color-bg-card); }
.summary p { margin-top: var(--space-6); line-height: 1.6; }
.lead { font-size: var(--font-size-14); font-weight: 600; }
.ordinary-reply-open { margin-top: var(--space-8); }
.inline-reply { position: relative; margin-top: var(--space-10); }

.inline-reply .workbench-reply { padding-top: var(--space-32); }
.ordinary-reply { margin-bottom: var(--space-14); }
.detail-tabs { display: flex; align-items: stretch; gap: var(--space-4); margin-top: var(--space-18); border-bottom: 1px solid var(--color-border-default); }
.detail-tabs button { min-height: 42px; padding: 0 var(--space-12); color: var(--color-text-secondary); border-bottom: 2px solid transparent; font-size: var(--font-size-13-5); }
.detail-tabs button[aria-selected='true'] { color: var(--color-brand-primary); border-color: var(--color-brand-primary); font-weight: 600; }
.detail-tabs small { color: inherit; font-size: var(--font-size-12); }
.detail-panel { padding-top: var(--space-16); }
.panel-heading { justify-content: space-between; margin-bottom: var(--space-12); }
.panel-heading h2 { font-size: var(--font-size-16); }
.panel-heading span { color: var(--color-text-tertiary); font-size: var(--font-size-12); }
.question { padding: var(--space-12) 0; border-bottom: 1px solid var(--color-border-subtle); }
.question-head { width: 100%; min-height: 32px; padding: 0; color: var(--color-text-primary); text-align: left; }
.question-head svg { width: 14px; color: var(--color-text-tertiary); transition: transform 150ms ease; }
.question-head svg { transform: rotate(-90deg); }
.question-head svg.rotated { transform: none; }
.question-head strong { min-width: 0; flex: 1; font-size: var(--font-size-13-5); }
.question-head code { color: var(--color-text-tertiary); font-size: var(--font-size-12); }
.status-text { font-size: var(--font-size-12); font-weight: 600; }
.status-text[data-status='OPEN'], .status-text[data-status='UNCLAIMED'], .status-text[data-status='REOPENED'], .status-text[data-status='PARTIAL'] { color: var(--color-status-warn-base); }
.status-text[data-status='REPLIED'], .status-text[data-status='CONFIRMED'] { color: var(--color-brand-primary); }
.status-text[data-status='RESOLVED'] { color: var(--color-status-ok-base); }
.question-meta { padding: var(--space-6) 0 0 22px; }
.current-tag { margin-left: auto; }
.discussion { margin-top: var(--space-10); padding-left: 10px; border-left: 1px solid var(--color-border-default); }
.discussion-node { display: flex; gap: var(--space-8); padding: 0 0 var(--space-12) var(--space-8); }
.discussion-node:last-child { padding-bottom: 0; }
.node-icon { display: grid; flex: none; place-items: center; width: 20px; height: 20px; margin-left: -19px; border: 1px solid var(--color-border-default); border-radius: 50%; color: var(--color-brand-primary); background: var(--color-bg-card); font-size: var(--font-size-12); }
.reply-icon { color: var(--color-ai-base); }
.node-body { min-width: 0; flex: 1; }
.node-body > div { display: flex; gap: var(--space-8); color: var(--color-text-tertiary); font-size: var(--font-size-12); }
.node-body strong { color: var(--color-text-primary); }
.node-body p, .timeline-row p, .evidence-row p { margin: var(--space-4) 0; white-space: pre-wrap; line-height: 1.6; }
.question-actions { padding-top: var(--space-8); }
.question-open { margin-left: 22px; }
.timeline-list { display: grid; gap: var(--space-4); padding-left: 10px; border-left: 1px solid var(--color-border-default); }
.timeline-row { display: flex; gap: var(--space-8); padding: var(--space-8) 0 var(--space-12) var(--space-8); }
.timeline-meta { color: var(--color-text-tertiary); font-size: var(--font-size-12); }
.timeline-meta strong { color: var(--color-text-primary); }
.timeline-meta :is(time,.timeline-time) { margin-left: auto; }
.timeline-row > div { flex:1; min-width:0; }
.question-evidence { display:flex; align-items:center; flex-wrap:wrap; gap:var(--space-8); }
.question-actions svg,.node-icon svg { width:var(--workspace-chevron); height:var(--workspace-chevron); }
.evidence-row { padding: var(--space-10) 0; border-bottom: 1px solid var(--color-border-subtle); }
.evidence-meta { color: var(--color-text-tertiary); font-size: var(--font-size-12); }
.evidence-meta strong { color: var(--color-text-primary); }
.evidence-meta time { margin-left: auto; }
.readonly-tag { color: var(--color-text-tertiary); background: var(--color-bg-subtle); }
.problem { display: flex; align-items: center; gap: var(--space-8); padding: var(--space-12); border: 1px solid var(--color-border-default); border-radius: var(--radius-lg); }
.skeleton i { display: block; height: 140px; margin-top: var(--space-18); border-radius: var(--radius-md); background: var(--color-bg-skeleton); }
.skeleton i:first-child { width: 60%; height: 28px; }
.secondary { min-height: var(--size-button-md); padding: 0 var(--space-12); border: 1px solid var(--color-border-default); border-radius: var(--radius-sm); color: var(--color-brand-primary); }
@media (max-width: 767px) {
  .work-detail { padding: var(--space-12); }
  h1 { max-width: 100%; }
  .detail-tabs { overflow-x: auto; }
  .detail-tabs button { white-space: nowrap; }
}
</style>
