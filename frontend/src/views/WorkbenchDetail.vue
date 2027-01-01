<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import { getWorkbenchItem, questionLabels } from '../api/workbench'
import { ApiError } from '../api/client'
import type { components } from '../api/generated'
import { useAuth } from '../stores/auth'
import AppIcon from '../components/AppIcon.vue'
import WorkbenchReply from '../components/WorkbenchReply.vue'
import WorkbenchTasks from '../components/WorkbenchTasks.vue'
import SourceMessageModal from '../components/SourceMessageModal.vue'
import SourceChat from '../components/SourceChat.vue'
import { useAgentEntry } from '../composables/agentEntry'

type S = components['schemas']
const route = useRoute()
const router = useRouter()
const { analyze } = useAgentEntry()
const auth = useAuth()
const detail = shallowRef<S['WorkbenchDetail']>()
const unavailable = ref(false)
const failed = ref(false)
const loading = ref(false)
const expanded = ref<string[]>([])
const sourceId = ref<number>()
const sourceQuestionId = ref<number>()
const chat = ref<{ id: number; anchorId: number; question?: Pick<S['Question'], 'id' | 'code'> }>()
const replyPanel = ref<HTMLElement>()
const root = ref<HTMLElement>()
const targetTask = computed(() => {
  const id = Number(route.query.task)
  return detail.value?.tasks.find((task) => task.id === id)?.id
})
let request: AbortController | undefined
const returnTo = computed(() => {
  const { filter, page, q, pageSize } = route.query
  return { path: '/work', query: { filter, page, q, pageSize } }
})
const selected = computed(() => {
  const item = detail.value
  if (!item) return
  const id = item.itemType === 'question' ? item.itemId : Number(route.query.issue)
  return item.questions.find((q) => q.id === id)
})
const sources = computed(() => new Map(detail.value?.sources.map((s) => [s.id, s])))
const activeSource = computed(() => sources.value.get(sourceId.value ?? 0))
const contextOnly = computed(
  () => new Set(detail.value?.evidence.filter((e) => e.useType === 'CONTEXT_ONLY').map((e) => e.messageId)),
)
const visibleProgress = computed(
  () => detail.value?.progress.messageIds.filter((id) => sources.value.has(id)) ?? [],
)
const progressRows = computed(
  () => detail.value?.evidence.filter((e) => visibleProgress.value.includes(e.messageId)) ?? [],
)
const sections = computed(() => [
  { key: 'progress', label: '事件进展', rows: progressRows.value, limit: 3 },
  { key: 'evidence', label: '消息证据', rows: detail.value?.evidence ?? [], limit: 5 },
])
function toggle(key: string) {
  expanded.value = expanded.value.includes(key)
    ? expanded.value.filter((k) => k !== key)
    : [...expanded.value, key]
}
function showSource(id: number, questionId?: number) {
  if (!sources.value.has(id)) return
  sourceQuestionId.value = questionId
  sourceId.value = id
}
function openChat(id: number, anchorId: number, questionId?: number) {
  const question = detail.value?.questions.find((item) => item.id === questionId)
  if (questionId !== undefined && !question) return
  chat.value = { id, anchorId, question: question ? { id: question.id, code: question.code } : undefined }
}
function time(date?: string | null) {
  return date ? dayjs(date).format('MM-DD HH:mm') : '—'
}
async function choose(issue?: number, focus = false) {
  if (detail.value?.itemType === 'event')
    await router.replace({ query: { ...route.query, issue: issue || undefined } })
  if (focus) {
    await nextTick()
    replyPanel.value?.scrollIntoView?.({ block: 'center' })
    replyPanel.value?.querySelector('textarea')?.focus()
  }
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
    chat.value = undefined
    sourceId.value = undefined
    expanded.value = []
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
    if (!signal.aborted && token === auth.token) detail.value = data
  } catch (error) {
    if (signal.aborted || token !== auth.token) return
    if (error instanceof ApiError && [403, 404].includes(error.status)) {
      unavailable.value = true
      detail.value = undefined
      sourceId.value = undefined
    } else failed.value = true
  } finally {
    if (!signal.aborted) loading.value = false
  }
}
watch(
  () => route.path,
  () => load(),
  { immediate: true },
)
// Agent 在当前事件上创建对象后，原详情可能尚未包含新记录。
watch(
  () => [route.query.task, route.query.issue] as const,
  ([task, issue]) => {
    if (detail.value && !loading.value && ((task && !targetTask.value) || (issue && !selected.value)))
      void load(true)
  },
)
watch(
  [targetTask, selected],
  async ([task, question]) => {
    if (
      question &&
      detail.value &&
      detail.value.questions.indexOf(question) > 1 &&
      !expanded.value.includes('questions')
    )
      expanded.value.push('questions')
    if (!task) return
    await nextTick()
    root.value?.querySelector<HTMLElement>(`[data-task-id="${task}"]`)?.scrollIntoView?.({ block: 'center' })
  },
  { flush: 'post' },
)
onBeforeUnmount(() => request?.abort())
</script>
<template>
  <div class="work-detail" ref="root" :aria-busy="loading">
    <header>
      <RouterLink :to="returnTo" class="back"><AppIcon name="arrow" />返回列表</RouterLink>
      <code v-if="detail">{{ detail.code }}</code>
      <span class="tag" v-for="tag in detail?.pendingTags" :key="tag">{{ tag }}</span>
    </header>
    <section v-if="unavailable" class="center-state" role="alert">
      <AppIcon name="lock" class="state-icon" />
      <h1>无法查看该事项</h1>
      <p>该事项不存在，或你当前无权查看。</p>
      <RouterLink class="primary" :to="returnTo">返回工作台</RouterLink>
    </section>
    <div v-else-if="failed" class="problem" role="alert">
      {{ detail ? '刷新失败，当前显示上次加载的内容。' : '详情加载失败，请稍后重试。' }}
      <button class="secondary" @click="load(!!detail)">重试</button>
    </div>
    <div v-else-if="!detail" class="skeleton" role="status" aria-label="正在加载事项"><i /><i /><i /></div>
    <template v-if="detail">
      <div class="headline">
        <h1>{{ detail.title }}</h1>
        <button v-if="detail.itemType === 'event'" class="agent-entry" @click="analyze(detail, selected)">
          <AppIcon name="spark" />用 AI 助手分析
        </button>
      </div>
      <section class="summary">
        <div class="line">
          <strong>当前进展</strong><small>证据时间 {{ time(detail.progress.evidenceTime) }}</small>
          <button
            v-for="(id, index) in visibleProgress.slice(0, expanded.includes('cites') ? undefined : 4)"
            :key="id"
            class="cite"
            :title="sources.get(id)?.code"
            @click="showSource(id)"
          >
            [{{ index + 1 }}]
          </button>
          <button v-if="visibleProgress.length > 4" class="link" @click="toggle('cites')">
            {{ expanded.includes('cites') ? '收起' : '+' + (visibleProgress.length - 4) }}
          </button>
        </div>
        <p class="lead">{{ detail.progress.summary || '暂无进展摘要' }}</p>
        <p><strong>下一步</strong>{{ detail.nextStep || '待明确' }}</p>
        <p><strong>责任人</strong>{{ detail.ownerName || '待认领' }}</p>
      </section>
      <div ref="replyPanel">
        <WorkbenchReply
          :key="detail.itemType + detail.itemId"
          :detail="detail"
          :question-id="selected?.id"
          @select="choose($event)"
          @view="openChat"
          @sent="load(true)"
        />
      </div>
      <template v-for="section in sections" :key="section.key">
        <template v-if="section.key === 'evidence'">
          <section>
            <h2>
              问题与协作 <small>{{ detail.questions.length }}</small>
            </h2>
            <p class="muted" v-if="!detail.questions.length">暂无问题记录</p>
            <article
              class="question"
              v-for="q in detail.questions.slice(0, expanded.includes('questions') ? undefined : 2)"
              :key="q.id"
              :class="{ mine: q.askedBy.id === auth.user?.id, assigned: q.assignee?.id === auth.user?.id }"
            >
              <div class="line">
                <span class="tag" :class="q.status">{{ questionLabels[q.status] }}</span
                ><strong>{{ q.title }}</strong
                ><code>{{ q.code }}</code
                ><small>{{ time(q.askedAt) }}</small
                ><span class="tag" v-if="selected?.id === q.id">当前关联</span>
              </div>
              <p class="question-text">{{ q.questionText }}</p>
              <div class="line">
                <small
                  >{{ q.askedBy.name }} 提问 · {{ q.assignee ? '处理人 ' + q.assignee.name : '待认领' }} ·
                  答复 {{ q.replies.length }}</small
                >
                <template v-for="id in q.sourceMessageIds" :key="id"
                  ><button v-if="sources.has(id)" class="cite" @click="showSource(id, q.id)">
                    {{ sources.get(id)?.code }}
                  </button></template
                >
                <button v-if="selected?.id !== q.id" class="link" @click="choose(q.id, true)">
                  选择该问题
                </button>
              </div>
              <div
                v-for="reply in q.replies.slice(0, expanded.includes(q.code) ? undefined : 1)"
                :key="reply.id"
                class="reply"
              >
                <small>答复 · {{ reply.repliedBy.name }}　{{ time(reply.createdAt) }}</small>
                <button
                  class="cite"
                  v-if="sources.has(reply.messageId)"
                  @click="showSource(reply.messageId, q.id)"
                >
                  {{ sources.get(reply.messageId)?.code }}
                </button>
                <p>{{ reply.content }}</p>
              </div>
              <button class="link" v-if="q.replies.length > 1" @click="toggle(q.code)">
                {{ expanded.includes(q.code) ? '收起' : '查看全部答复（' + q.replies.length + '）' }}
              </button>
              <p v-if="q.verifySummary">核实结果 · {{ q.verifySummary }}</p>
            </article>
            <button v-if="detail.questions.length > 2" class="link" @click="toggle('questions')">
              {{
                expanded.includes('questions') ? '收起' : '展开其余 ' + (detail.questions.length - 2) + ' 条'
              }}
            </button>
          </section>
          <WorkbenchTasks
            v-if="detail.itemType === 'event'"
            :event-code="detail.code"
            :target-id="targetTask"
            :tasks="detail.tasks"
            :sources="detail.sources"
            @source="showSource"
            @changed="load(true)"
          />
        </template>
        <section v-if="detail.itemType === 'event'">
          <h2>
            {{ section.label }} <small>{{ section.rows.length }}</small>
          </h2>
          <p class="muted" v-if="!section.rows.length">
            {{ section.key === 'progress' ? '暂无进展记录' : '暂无消息证据' }}
          </p>
          <article
            class="evidence"
            v-for="entry in section.rows.slice(0, expanded.includes(section.key) ? undefined : section.limit)"
            :key="entry.id"
          >
            <div class="line">
              <strong>{{ entry.senderName }}</strong
              ><small>{{ entry.conversationName }} · {{ time(entry.sentAt) }}</small>
              <span class="tag" v-if="entry.useType === 'CONTEXT_ONLY'">只读背景</span>
              <button v-if="sources.has(entry.messageId)" class="cite" @click="showSource(entry.messageId)">
                {{ entry.messageCode }}
              </button>
            </div>
            <p>{{ entry.summary }}</p>
          </article>
          <button v-if="section.rows.length > section.limit" class="link" @click="toggle(section.key)">
            {{
              expanded.includes(section.key)
                ? '收起'
                : '展开其余 ' + (section.rows.length - section.limit) + ' 条'
            }}
          </button>
        </section>
      </template>
      <SourceMessageModal
        v-if="activeSource"
        :message-id="activeSource.id"
        :conversation-id="activeSource.conversationId"
        :context-only="contextOnly.has(activeSource.id)"
        @open-conversation="(id, anchorId) => openChat(id, anchorId, sourceQuestionId)"
        @close="sourceId = undefined"
      />
      <SourceChat v-if="chat" v-bind="chat" @answered="load(true)" @close="chat = undefined" />
    </template>
  </div>
</template>
<style scoped>
.work-detail {
  max-width: var(--layout-form-max);
  margin: auto;
  padding: var(--space-16) var(--layout-page-pad-x-detail) var(--layout-page-pad-bottom);
  overflow-wrap: anywhere;
}
.work-detail > section,
.work-detail > div {
  margin-bottom: var(--space-18);
}
header,
.headline,
.line,
.problem {
  display: flex;
  align-items: center;
  gap: var(--space-8);
  flex-wrap: wrap;
}
header {
  min-height: 32px;
  margin-bottom: var(--space-10);
}
.headline {
  justify-content: space-between;
}
h1 {
  font-size: var(--font-size-22);
}
h2 {
  margin-bottom: var(--space-12);
}
small,
code,
.muted {
  font-size: var(--font-size-12);
  color: var(--color-text-tertiary);
}
.link,
.back,
.cite {
  color: var(--color-text-link);
  font-size: var(--font-size-13);
  min-height: 28px;
}
.back svg {
  transform: rotate(180deg);
  width: 15px;
}
.tag,
.cite {
  border-radius: var(--radius-sm);
  background: var(--color-brand-primary-soft);
  color: var(--color-brand-primary);
  padding: 3px 7px;
  font-size: var(--font-size-12);
}
.tag.UNCLAIMED,
.tag.PARTIAL {
  background: var(--color-status-warn-soft);
  color: var(--color-status-warn-base);
}
.tag.RESOLVED {
  background: var(--color-status-ok-soft);
  color: var(--color-status-ok-base);
}
.tag.REOPENED {
  background: var(--color-status-danger-soft);
  color: var(--color-status-danger-base);
}
.cite:hover,
.link:hover,
.back:hover {
  text-decoration: underline;
}
.summary {
  background: var(--color-bg-info-tint);
  border-radius: var(--radius-md);
  padding: var(--space-14) var(--space-16);
}
.summary strong {
  color: var(--color-brand-primary);
  margin-right: var(--space-10);
}
.summary .cite {
  background: var(--color-bg-card);
}
p {
  white-space: pre-wrap;
  line-height: 1.6;
  margin-top: var(--space-6);
}
.lead {
  font-size: var(--font-size-16);
  font-weight: 600;
}
.question,
.problem {
  padding: var(--space-12);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-lg);
  margin-bottom: var(--space-10);
}
.question.assigned {
  border-left: 3px solid var(--color-ai-base);
}
.question.mine {
  border-left: 3px solid var(--color-brand-primary);
}
.question-text {
  background: var(--color-bg-hover);
  padding: var(--space-8);
  border-radius: var(--radius-sm);
  margin-block: var(--space-8);
}
.reply,
.evidence {
  padding-block: var(--space-10);
  border-top: 1px solid var(--color-border-default);
}
.reply {
  margin-top: var(--space-8);
}
.skeleton i {
  display: block;
  background: var(--color-bg-skeleton);
  height: 160px;
  margin-top: var(--space-18);
  border-radius: var(--radius-md);
}
.skeleton i:first-child {
  width: 60%;
  height: 28px;
}
@media (max-width: 767px) {
  .work-detail {
    padding: var(--space-12);
  }
}
</style>
