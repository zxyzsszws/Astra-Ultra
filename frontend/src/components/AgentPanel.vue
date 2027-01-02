<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import dayjs from 'dayjs'
import { useRouter } from 'vue-router'
import type { components } from '../api/generated'
import { describeRef, shortcuts, type Shortcut, type ContextChip } from '../composables/agentEntry'
import { useWorkspace } from '../stores/workspace'
import ContextPicker from './ContextPicker.vue'
import AgentEventCards from './AgentEventCards.vue'
import { useAgentSession } from '../composables/useAgentSession'
import { useAuth } from '../stores/auth'
import AgentAnswer from './AgentAnswer.vue'
import AppIcon from './AppIcon.vue'

type S = components['schemas']

/**
 * The panel is intentionally prop-free.  BusinessShell owns its width and the
 * account footer; this component owns the complete Agent conversation surface.
 */
const router = useRouter()
const input = ref<HTMLTextAreaElement>()
const timeline = ref<HTMLElement>()
const historyOpen = ref(false)
const search = ref('')
const pinned = ref(true)
const contextOpen = ref(false)
const shortcut = ref<Shortcut>()
const options = shortcuts.filter(item => item.enabled).sort((a,b) => a.order - b.order)
const auth = useAuth()

const {
  current,
  draft,
  sessions,
  messages,
  runs,
  active,
  older,
  locked,
  ready,
  count,
  pending,
  loading,
  stopping,
  warning,
  disconnected,
  moreSessions,
  listError,
  loadingList,
  retrySession,
  historyErrors,
  init,
  list,
  select,
  fresh,
  remove,
  send,
  stop,
  sync,
  loadRun,
  recoverQuestion,
} = useAgentSession()

const filtered = computed(() => {
  const query = search.value.trim().toLocaleLowerCase()
  if (!query) return sessions.value
  return sessions.value.filter((session) => session.title.toLocaleLowerCase().includes(query))
})

const waiting = computed(() => active.value?.run.status === 'WAITING_APPROVAL')
const prompt = computed(() => {
  if (waiting.value) return '请先处理上方的确认请求'
  if (active.value) return 'AI 正在回答…'
  return '向 Agent 提问，输入 @ 引用会话或事件'
})

type Row = { message?: S['AgentMessage']; runId?: number; answer?: string }
const rows = computed<Row[]>(() => {
  const result: Row[] = []
  const associated = new Map<number, Row>()
  for (const message of messages.value) {
    const id = message.runId ?? undefined
    let row = id ? associated.get(id) : undefined
    if (!row) {
      row = { runId: id }
      result.push(row)
      if (id) associated.set(id, row)
    }
    if (message.role === 'USER') row.message = message
    else row.answer = message.content
  }
  for (const run of Object.values(runs.value)) {
    if (!associated.has(run.run.id)) result.push({ runId: run.run.id })
  }
  return result
})

async function focusComposer() {
  await nextTick()
  const editor = input.value
  if (!editor || editor.disabled) return
  editor.focus()
  editor.setSelectionRange(editor.value.length, editor.value.length)
}

async function bottom() {
  pinned.value = true
  await nextTick()
  if (timeline.value) timeline.value.scrollTop = timeline.value.scrollHeight
}

function track() {
  const el = timeline.value
  if (el) pinned.value = el.scrollHeight - el.clientHeight - el.scrollTop < 80
}

async function loadOlder() {
  const el = timeline.value
  if (!el || !current.value) return
  const offset = el.scrollHeight - el.scrollTop
  await select(current.value.id, true)
  await nextTick()
  el.scrollTop = el.scrollHeight - offset
}

async function choose(id?: number) {
  if (locked.value) return
  if (id) await select(id)
  else fresh()
  historyOpen.value = false
  await bottom()
  await focusComposer()
}

function toggleHistory() {
  historyOpen.value = !historyOpen.value
  if (historyOpen.value) void list()
}

function clearChip(index: number) {
  draft.value.chips.splice(index, 1)
  void focusComposer()
}

function addContext(chip: ContextChip) {
  if (draft.value.chips.length >= 20 || draft.value.chips.some(x => x.type === chip.type && x.id === chip.id)) return
  draft.value.chips.push(chip)
}
function removeContext(chip: ContextChip) {
  draft.value.chips = draft.value.chips.filter(x => x.type !== chip.type || x.id !== chip.id)
}
function closeContext() {
  contextOpen.value = false
  shortcut.value = undefined
  void focusComposer()
}
function runShortcut(item: Shortcut) {
  if (locked.value) return
  if (item.required) {
    shortcut.value = item
    contextOpen.value = true
    return
  }
  draft.value.content = item.prompt
  void submit()
}
function confirmShortcut(range: string) {
  const item = shortcut.value
  if (!item || locked.value) return
  draft.value.content = item.prompt + (item.key === 'summary' ? ' 摘要范围（北京时间）：' + range + '。' : '')
  closeContext()
  void submit()
}

async function submit() {
  if (!ready.value) return
  await send()
  await bottom()
}

function keydown(event: KeyboardEvent) {
  if (event.key === '@' && !locked.value) {
    event.preventDefault()
    contextOpen.value = true
  }
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  void submit()
}

function retry(id: number) {
  if (disconnected.value && id === active.value?.run.id) return void sync()
  if (!locked.value && recoverQuestion(id)) void submit()
}

function view(ref: S['ToolReference'], tab?: 'tasks' | 'questions', questionId?: number) {
  const workspace = useWorkspace()
  workspace.collapsed = workspace.mobileAgent = false
  workspace.save()
  if (ref.type === 'MESSAGE' || ref.type === 'CONVERSATION') {
    void router.push({ path: '/messages', query: ref.type === 'MESSAGE' ? { messageId: ref.id } : { cid: ref.id } })
    return
  }
  if (ref.type === 'TASK' && !ref.eventId) {
    warning.value = '该任务没有可查看的关联事件。'
    return
  }
  const standalone = ref.type === 'QUESTION' && !ref.eventId
  const path = standalone ? `/work/question/${ref.id}` : `/work/event/${ref.type === 'EVENT' ? ref.id : ref.eventId}`
  const query = ref.type === 'TASK' ? { tasks: ref.id, tab: 'tasks' } : ref.type === 'QUESTION' && !standalone ? { questions: ref.id } : { tab, questions: questionId }
  void router.push({ path, query })
}

function expire(approvalId: number) {
  if (active.value?.traceEvents.some((event) => event.type === 'approval_required' && event.payload.approvalId === approvalId))
    void sync()
}

watch(
  () => [rows.value.length, active.value?.traceEvents.length],
  () => {
    if (pinned.value) void bottom()
  },
)
watch(
  () => draft.value.content,
  () => {
    const editor = input.value
    if (!editor) return
    editor.style.height = 'auto'
    editor.style.height = `${editor.scrollHeight}px`
  },
  { flush: 'post' },
)
onMounted(async () => {
  await init()
  await bottom()
})
</script>

<template>
  <section class="agent-panel" data-agent-panel aria-label="Agent 工作区">
    <header class="agent-header">
      <div class="agent-heading">
        <button type="button" class="history-trigger" aria-label="历史会话" title="历史会话" :aria-expanded="historyOpen" @click="toggleHistory"><AppIcon name="split" /></button>
        <div>
          <strong>Astra</strong><span>/</span><span :title="current?.title">{{ current?.title || 'Agent' }}</span>
        </div>
      </div>
      <div class="agent-actions">
        <button type="button" class="new" :disabled="locked" @click="choose()"><AppIcon name="plus" />新对话</button>
      </div>
    </header>

    <div class="agent-body">
      <aside v-if="historyOpen" class="history" aria-label="历史会话">
        <div class="history-heading">
          <strong>历史会话</strong>
          <button type="button" aria-label="关闭历史会话" @click="historyOpen = false"><AppIcon name="close" /></button>
        </div>
        <label class="search-field">
          <AppIcon name="search" />
          <input v-model="search" type="search" aria-label="搜索会话" placeholder="搜索会话" />
        </label>
        <div class="history-list">
          <div v-for="session in filtered" :key="session.id" class="session-row" :class="{ selected: session.id === current?.id }">
            <button type="button" :disabled="locked" @click="choose(session.id)">
              <strong>{{ session.title || '新对话' }}</strong>
              <small>{{ dayjs(session.updatedAt).format('MM-DD HH:mm') }}</small>
            </button>
            <button type="button" :disabled="locked" :aria-label="`删除会话 ${session.title || '新对话'}`" @click="remove(session.id)">×</button>
          </div>
        </div>
        <p v-if="loadingList" role="status">正在加载会话…</p>
        <p v-else-if="listError" role="alert">会话列表加载失败 <button class="text-action" @click="list()">重试</button></p>
        <p v-else-if="!filtered.length">{{ search ? '没有匹配的会话' : '还没有会话记录' }}</p>
        <button v-if="moreSessions && !loadingList" type="button" class="text-action" @click="list(true)">加载更多会话</button>
      </aside>

      <div class="thread">
        <section ref="timeline" class="timeline" aria-label="Agent 对话记录" @scroll="track">
          <button v-if="older" type="button" class="text-action older" :disabled="locked" @click="loadOlder">加载更早的对话</button>
          <p v-if="loading" class="loading" role="status">正在同步会话…</p>
          <div v-if="!rows.length && !loading && !retrySession" class="welcome">
            <span class="welcome-orb" aria-hidden="true"><AppIcon name="spark" /></span>
            <h1>今天想先处理什么？</h1>
            <p>从工作台和消息中查找进展，或直接提问。</p>
            <div class="shortcuts" aria-label="常用操作">
              <button v-for="shortcut in options" :key="shortcut.title" type="button" :disabled="locked" @click="runShortcut(shortcut)">
                <AppIcon :name="shortcut.icon" />
                <span>{{ shortcut.title }}</span>
                <AppIcon name="arrow" />
              </button>
            </div>
          </div>

          <div v-for="row in rows" :key="row.runId ? `run-${row.runId}` : `msg-${row.message?.id}`" class="turn">
            <div v-if="row.message" class="user-message">
              <div v-if="row.message.contextRefs?.length" class="message-chips">
                <span v-for="chip in row.message.contextRefs" :key="`${chip.type}-${chip.id}`">{{ describeRef(chip).label }}</span>
              </div>
              <p>{{ row.message.content }}</p>
              <small>{{ dayjs(row.message.createdAt).format('HH:mm') }}</small>
            </div>
            <template v-if="row.runId && runs[row.runId]">
              <div v-if="historyErrors.has(row.runId)" class="load-error" role="alert">
                执行记录加载失败
                <button class="text-action" @click="active?.run.id === row.runId ? sync() : loadRun(row.runId!)">重新加载</button>
              </div>
              <AgentAnswer
                v-else
                :detail="runs[row.runId]"
                :answer="row.answer"
                :deciding="stopping || loading"
                :readonly="!!active && active.run.id !== row.runId"
                :disconnected="disconnected && active?.run.id === row.runId"
                @source="view"
                @retry="retry(row.runId)"
                :approval-token="auth.token"
                @approval-decided="sync"
                @approval-refresh="sync"
                @expired="expire"
              />
              <AgentEventCards v-if="!historyErrors.has(row.runId)" :detail="runs[row.runId]" @source="view" @loaded="pinned && bottom()" />
            </template>
            <p v-else-if="row.answer" class="plain-answer">{{ row.answer }}</p>
          </div>
          <div v-if="pending && draft.content" class="user-message pending-message"><p>{{ draft.content }}</p><small>正在发送…</small></div>
        </section>
        <button v-if="!pinned" type="button" class="jump" @click="bottom">↓ 回到底部</button>

        <footer class="composer">
          <div v-if="warning || disconnected || retrySession" class="notice" role="alert">
            {{ warning || (disconnected ? '连接已中断，回答可能不完整。' : '会话记录加载失败。') }}
            <button v-if="disconnected" type="button" class="text-action" @click="sync">重新连接</button>
            <button v-else-if="retrySession" type="button" class="text-action" @click="choose(retrySession)">重新加载</button>
            <button v-else type="button" aria-label="关闭提示" @click="warning = ''">×</button>
          </div>
          <div v-if="draft.chips.length" class="composer-chips" aria-label="已选上下文">
            <button v-for="(chip, index) in draft.chips" :key="`${chip.type}-${chip.id}`" type="button" :disabled="locked" :title="chip.label" @click="clearChip(index)">
              <span>{{ chip.label }}</span><AppIcon name="close" />
            </button>
          </div>
          <div class="editor" :class="{ locked }">
            <textarea ref="input" v-model="draft.content" rows="1" :disabled="locked || !!retrySession" :placeholder="prompt" aria-label="向 Agent 提问" @keydown="keydown" />
            <button type="button" class="context-trigger" :disabled="locked" aria-label="添加上下文" title="添加上下文" :aria-expanded="contextOpen" @click="contextOpen = !contextOpen"><strong>@</strong> 引用上下文</button>
            <button v-if="active && !waiting" type="button" class="secondary stop" :disabled="stopping || loading" @click="stop">{{ stopping ? '正在停止…' : '停止' }}</button>
            <button v-else type="button" class="primary" aria-label="发送" title="发送（Enter），换行（Shift + Enter）" :disabled="!ready" @click="submit"><AppIcon name="arrow" /></button>
          </div>
          <ContextPicker v-if="contextOpen" :initial-type="shortcut?.required ?? 'EVENT'" :only="!!shortcut"
            :summary="shortcut?.key === 'summary'" :required="!!shortcut" :selected="draft.chips"
            @select="addContext" @remove="removeContext" @close="closeContext" @confirm="confirmShortcut" />
          <div class="composer-help">
            <small v-if="count > 500" role="alert">内容过长，请精简到 500 字以内</small>
            <small v-else>{{ waiting ? '请先处理上方的确认请求' : 'Agent 只使用你有权限查看的内容' }}</small>
            <small v-if="count >= 400">{{ count }}/500</small>
            <small>Enter 发送 · Shift + Enter 换行</small>
          </div>
        </footer>
      </div>
    </div>
  </section>
</template>

<style scoped>
.agent-panel { height:100%; min-height:0; min-width:0; display:flex; flex-direction:column; color:var(--color-text-primary); background:var(--color-bg-canvas); }
.agent-header,.agent-body,.agent-heading,.agent-actions,.history-heading,.search-field,.session-row,.composer-chips,.editor,.composer-help,.notice { display:flex; align-items:center; }
.agent-header { height:60px; min-height:60px; padding:0 var(--space-16); gap:var(--space-10); border-bottom:1px solid var(--color-border-default); background:var(--color-bg-page); }
.agent-heading { min-width:0; flex:1; gap:var(--space-8); }
.agent-heading > div { min-width:0; display:grid; gap:2px; }
.agent-heading strong { font-size:var(--font-size-14); font-weight:650; letter-spacing:.01em; }
.agent-heading strong span { color:var(--color-text-tertiary); font-weight:400; }
.agent-heading small { overflow:hidden; color:var(--color-text-tertiary); font-size:var(--font-size-11-5); text-overflow:ellipsis; white-space:nowrap; }
.agent-orb,.welcome-orb { display:inline-grid; flex:none; place-items:center; color:var(--color-text-inverse); background:linear-gradient(135deg,var(--color-ai-orb-from),var(--color-ai-orb-to)); border-radius:var(--radius-sm); }
.agent-orb { width:30px; height:30px; }
.agent-orb svg { width:17px; height:17px; }
.agent-actions { gap:var(--space-4); }
.agent-actions button { min-height:36px; color:var(--color-text-secondary); }
.agent-actions button:hover,.agent-actions button[aria-pressed='true'] { background:var(--color-bg-hover); }
.agent-actions .new { display:flex; align-items:center; gap:var(--space-4); padding:0 var(--space-8); color:var(--color-brand-primary); font-size:var(--font-size-12-5); white-space:nowrap; }
.agent-body { min-height:0; flex:1; align-items:stretch; position:relative; }
.history { z-index:2; width:min(280px,100%); flex:none; padding:var(--space-12); overflow:auto; background:var(--color-bg-card); border-right:1px solid var(--color-border-default); }
.history-heading { justify-content:space-between; min-height:32px; margin-bottom:var(--space-8); }
.history-heading button { width:32px; height:32px; color:var(--color-text-secondary); }
.search-field { gap:var(--space-6); height:34px; padding:0 var(--space-8); margin-bottom:var(--space-10); color:var(--color-text-tertiary); border:1px solid var(--color-border-default); border-radius:var(--radius-sm); }
.search-field input { min-width:0; width:100%; border:0; outline:0; background:transparent; color:inherit; font:inherit; font-size:var(--font-size-13); }
.history-list { display:grid; gap:var(--space-4); }
.session-row { gap:2px; border-radius:var(--radius-sm); }
.session-row.selected { color:var(--color-brand-primary); background:var(--color-brand-primary-soft); }
.session-row > button:first-child { min-width:0; flex:1; display:grid; gap:2px; padding:var(--space-8); text-align:left; }
.session-row strong { overflow:hidden; font-size:var(--font-size-13); text-overflow:ellipsis; white-space:nowrap; }
.session-row small,.history p { color:var(--color-text-tertiary); font-size:var(--font-size-11-5); }
.session-row > button:last-child { width:30px; height:30px; color:var(--color-text-tertiary); font-size:18px; }
.history p { padding:var(--space-8) 0; line-height:1.5; }
.thread { min-width:0; min-height:0; flex:1; display:flex; flex-direction:column; position:relative; }
.timeline { min-height:0; flex:1; overflow:auto; padding:var(--space-16); background:var(--color-bg-canvas); overflow-wrap:anywhere; scroll-padding-block:var(--space-16); }
.loading { color:var(--color-text-tertiary); text-align:center; }
.welcome { min-height:100%; max-width:520px; width:100%; margin:auto; padding:clamp(var(--space-12),8cqh,var(--space-40)) var(--space-12); display:flex; flex-direction:column; align-items:flex-start; justify-content:center; gap:var(--space-10); text-align:left; }
.welcome-orb { width:46px; height:46px; border-radius:14px; }
.welcome-orb svg { width:24px; height:24px; }
.welcome h1 { font-size:clamp(20px,2.1cqw,26px); letter-spacing:-.02em; }
.welcome p { max-width:420px; color:var(--color-text-secondary); font-size:var(--font-size-13); line-height:1.65; }
.shortcuts { width:min(100%,420px); display:grid; gap:var(--space-6); margin-top:var(--space-4); }
.shortcuts button { min-height:44px; display:flex; align-items:center; gap:var(--space-8); padding:0 var(--space-10); color:var(--color-text-secondary); border:1px solid var(--color-border-default); border-radius:var(--radius-sm); background:var(--color-bg-card); text-align:left; transition:background var(--motion-duration-fast) var(--motion-easing-standard),border-color var(--motion-duration-fast) var(--motion-easing-standard); }
.shortcuts button:hover { border-color:var(--color-border-focus); background:var(--color-bg-hover); }
.shortcuts button svg:first-child { color:var(--color-ai-hover); }
.shortcuts button svg:last-child { width:16px; height:16px; margin-left:auto; color:var(--color-text-tertiary); }
.turn + .turn { margin-top:var(--space-16); }
.user-message { max-width:88%; margin:0 0 var(--space-10) auto; display:flex; flex-direction:column; align-items:flex-end; gap:var(--space-4); }
.user-message p { padding:var(--space-8) var(--space-12); color:var(--color-text-inverse); background:linear-gradient(120deg,#2b70e8,#1b63e0); border-radius:13px 4px 13px 13px; white-space:pre-wrap; }
.user-message small { color:var(--color-text-tertiary); font-size:var(--font-size-11); }
.message-chips,.composer-chips { display:flex; flex-wrap:wrap; gap:var(--space-4); }
.message-chips span,.composer-chips button { display:flex; align-items:center; gap:var(--space-4); max-width:100%; min-height:26px; padding:0 var(--space-6); color:var(--color-ai-hover); background:var(--color-ai-soft); border:1px solid var(--color-ai-border); border-radius:var(--radius-xs); font-size:var(--font-size-11-5); }
.message-chips span { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.composer { position:relative; padding:var(--space-10) var(--space-12); border-top:1px solid var(--color-border-default); background:var(--color-bg-card); }
.composer-chips { margin-bottom:var(--space-6); }
.composer-chips button { max-width:min(100%,280px); }
.composer-chips button span { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.composer-chips button svg { width:13px; height:13px; flex:none; }
.editor { align-items:flex-end; gap:var(--space-4); padding:var(--space-4) var(--space-6) var(--space-4) var(--space-10); border:1px solid var(--color-border-default); border-radius:16px; }
.editor:focus-within { border-color:var(--color-border-focus); box-shadow:0 0 0 3px var(--color-focus-ring); }
.editor.locked { background:var(--color-bg-footer); }
.editor textarea { min-width:0; flex:1; min-height:42px; max-height:140px; resize:none; outline:0; border:0; color:inherit; background:transparent; font:inherit; line-height:1.5; }
.context-trigger { width:34px; height:34px; flex:none; color:var(--color-ai-hover); border-radius:var(--radius-sm); font-weight:650; }
.context-trigger:hover { background:var(--color-ai-soft); }
.editor .primary,.editor .secondary { min-height:36px; padding-inline:var(--space-10); border-radius:var(--radius-sm); }
.stop { color:var(--color-status-danger-base); }
.composer-help { min-height:20px; gap:var(--space-8); margin-top:var(--space-4); color:var(--color-text-tertiary); font-size:var(--font-size-11-5); }
.composer-help small:last-child { margin-left:auto; }
.notice { justify-content:space-between; gap:var(--space-8); padding:var(--space-6) var(--space-8); margin-bottom:var(--space-6); color:var(--color-status-danger-base); background:var(--color-status-danger-soft); border-radius:var(--radius-xs); font-size:var(--font-size-12-5); }
.notice > button:last-child { margin-left:auto; }
.text-action { color:var(--color-text-link); font-size:var(--font-size-12-5); }
.jump { position:absolute; right:var(--space-12); bottom:calc(100% + var(--space-8)); padding:var(--space-6) var(--space-10); color:var(--color-text-secondary); background:var(--color-bg-card); border:1px solid var(--color-border-default); border-radius:18px; box-shadow:var(--shadow-pop); }
.plain-answer { white-space:pre-wrap; }
.pending-message { opacity:.75; }
button:focus-visible,input:focus-visible,textarea:focus-visible { outline:2px solid var(--color-border-focus); outline-offset:2px; }
@media (max-width:767px) {
  .agent-header { padding-inline:var(--space-10); }
  .agent-heading small { display:none; }
  .agent-actions .new { padding-inline:var(--space-4); }
  .history { position:absolute; inset:0; width:auto; }
  .timeline { padding:var(--space-10); }
  .composer { padding:var(--space-8); }
  .composer-help small:last-child { display:none; }
}
</style>
