<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import dayjs from 'dayjs'
import type { components } from '../api/generated'
import { describeRef, type AgentEntry } from '../composables/agentEntry'
import { useAgentSession } from '../composables/useAgentSession'
import AgentAnswer from './AgentAnswer.vue'
import SourceChat from './SourceChat.vue'
import SourceMessageModal from './SourceMessageModal.vue'
import AppIcon from './AppIcon.vue'

type S = components['schemas']
const props = defineProps<{ entry?: AgentEntry; resumeId?: number }>()
const emit = defineEmits<{ close: [sessionId?: number] }>()
const router = useRouter()
const dialog = ref<HTMLDialogElement>()
const confirmation = ref<HTMLDialogElement>()
const deleting = ref<S['AgentSession']>()
const search = ref('')
const history = ref(false)
const input = ref<HTMLTextAreaElement>()
const timeline = ref<HTMLElement>()
const pinned = ref(true)
const source = ref<number>()
const chat = ref<{ id: number; anchorId?: number }>()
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
  deciding,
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
  decide,
  sync,
  loadRun,
  recoverQuestion,
} = useAgentSession(props.entry, props.resumeId)
const filtered = computed(() =>
  sessions.value.filter((s) => s.title.toLocaleLowerCase().includes(search.value.trim().toLocaleLowerCase())),
)
const waiting = computed(() => active.value?.run.status === 'WAITING_APPROVAL')
const prompt = computed(() =>
  waiting.value
    ? '请先处理上方的确认请求'
    : active.value
      ? 'AI 正在回答…'
      : '向 AI 助手提问…（Enter 发送，Shift + Enter 换行）',
)
type Row = { message?: S['AgentMessage']; runId?: number; answer?: string }
const rows = computed(() => {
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
function close() {
  dialog.value?.close()
  emit('close', current.value?.id)
}
async function focus() {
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
  if (window.innerWidth < 1024) history.value = false
  await bottom()
  await focus()
}
function toggleHistory() {
  history.value = !history.value
  if (history.value) void list()
}
function askRemove(session: S['AgentSession']) {
  deleting.value = session
  confirmation.value?.showModal()
}
async function deleteSession() {
  if (!deleting.value) return
  confirmation.value?.close()
  await remove(deleting.value.id)
  deleting.value = undefined
}
function clearChip(index: number) {
  const [chip] = draft.value.chips.splice(index, 1)
  if (chip.type === 'EVENT') draft.value.content = draft.value.content.replace(/^@this(?:\s+|$)/, '')
  void focus()
}
async function submit() {
  if (!ready.value) return
  await send()
  await bottom()
}
function keydown(event: KeyboardEvent) {
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  void submit()
}
function retry(id: number) {
  if (disconnected.value && id === active.value?.run.id) return sync()
  if (!locked.value && recoverQuestion(id)) void submit()
}
function view(ref: S['ToolReference']) {
  if (ref.type === 'MESSAGE') {
    source.value = ref.id
    return
  }
  if (ref.type === 'CONVERSATION') {
    chat.value = { id: ref.id }
    return
  }
  if (ref.type === 'TASK' && !ref.eventId) {
    warning.value = '该任务没有可查看的关联事件。'
    return
  }
  const standalone = ref.type === 'QUESTION' && !ref.eventId
  const path = standalone
    ? '/work/question/' + ref.id
    : '/work/event/' + (ref.type === 'EVENT' ? ref.id : ref.eventId)
  const query =
    ref.type === 'TASK' ? { task: ref.id } : ref.type === 'QUESTION' && !standalone ? { issue: ref.id } : {}
  close()
  void router.push({ path, query })
}
function expire(approvalId: number) {
  if (
    active.value?.traceEvents.some(
      (e) => e.type === 'approval_required' && e.payload.approvalId === approvalId,
    )
  )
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
    const el = input.value
    if (el) {
      el.style.height = 'auto'
      el.style.height = el.scrollHeight + 'px'
    }
  },
  { flush: 'post' },
)
watch(locked, (value) => {
  if (!value && !history.value) void focus()
})
onMounted(async () => {
  dialog.value?.showModal()
  await init()
  await bottom()
  await focus()
})
</script>
<template>
  <dialog ref="dialog" aria-label="AI 助手" class="agent" aria-modal="true" @cancel.prevent="close">
    <header>
      <button aria-label="历史会话" title="历史会话" :aria-pressed="history" @click="toggleHistory">
        <AppIcon name="review" />
      </button>
      <span class="orb"><AppIcon name="spark" /></span>
      <h2>AI 助手</h2>
      <small>{{ current?.title || '新对话' }}</small>
      <button class="new" :disabled="locked" @click="choose()">＋ 新建对话</button>
      <button aria-label="关闭 AI 助手" class="close" @click="close">×</button>
    </header>
    <div class="body">
      <aside v-if="history" aria-label="历史会话">
        <button class="back" @click="history = false">‹ 返回对话</button>
        <input type="search" aria-label="搜索对话标题" v-model="search" placeholder="搜索对话标题" />
        <div class="session" v-for="s in filtered" :key="s.id" :class="{ selected: s.id === current?.id }">
          <button :disabled="locked" @click="choose(s.id)">
            <strong>{{ s.title || '新对话' }}</strong
            ><small>{{ dayjs(s.updatedAt).format('MM-DD HH:mm') }}</small>
          </button>
          <button
            :disabled="locked"
            :aria-label="'删除会话 ' + s.title"
            title="删除会话"
            @click="askRemove(s)"
          >
            ×
          </button>
        </div>
        <p v-if="loadingList" role="status">正在加载会话…</p>
        <p v-else-if="listError" role="alert">
          会话列表加载失败 <button class="link" @click="list()">重试</button>
        </p>
        <p v-else-if="!filtered.length">{{ search ? '没有匹配的对话' : '还没有对话记录' }}</p>
        <button class="link" v-if="moreSessions && !loadingList" @click="list(true)">加载更多会话</button>
      </aside>
      <div class="thread">
        <section ref="timeline" aria-label="对话记录" class="timeline" @scroll="track">
          <button v-if="older" class="link" :disabled="locked" @click="loadOlder">加载更早的对话</button>
          <p v-if="loading" role="status">正在同步会话…</p>
          <div class="empty" v-if="!rows.length && !loading && !retrySession">
            <span class="orb"><AppIcon name="spark" /></span>
            <h1>有什么可以帮你？</h1>
            <p>我会基于你有权限查看的事件与消息作答，并展示用到的工具与来源。</p>
            <ul>
              <li><AppIcon name="work" />在事件详情点击「用 AI 助手分析」，自动带入 @this 事件上下文。</li>
              <li><AppIcon name="messages" />在消息页点击「AI 总结」，带入当前会话。</li>
              <li><AppIcon name="admin" />描述需要创建的问题或任务，确认后才会写入。</li>
            </ul>
          </div>
          <div
            class="turn"
            v-for="row in rows"
            :key="row.runId ? 'run-' + row.runId : 'msg-' + row.message?.id"
          >
            <div class="user" v-if="row.message">
              <div class="chips">
                <small v-for="chip in row.message.contextRefs" :key="chip.type + chip.id">{{
                  describeRef(chip).label
                }}</small>
              </div>
              <p>{{ row.message.content }}</p>
              <small>{{ dayjs(row.message.createdAt).format('HH:mm') }}</small>
            </div>
            <template v-if="row.runId && runs[row.runId]">
              <div v-if="historyErrors.has(row.runId)" role="alert">
                执行记录加载失败
                <button class="link" @click="active?.run.id === row.runId ? sync() : loadRun(row.runId)">
                  重新加载
                </button>
              </div>
              <AgentAnswer
                v-else
                :detail="runs[row.runId]"
                :answer="row.answer"
                :deciding="deciding || stopping || loading"
                :readonly="!!active && active.run.id !== row.runId"
                :disconnected="disconnected && active?.run.id === row.runId"
                @source="view"
                @retry="retry(row.runId)"
                @decide="decide"
                @expired="expire"
              />
            </template>
            <p v-else-if="row.answer" class="plain">{{ row.answer }}</p>
          </div>
          <div v-if="pending && draft.content" class="user">
            <p>{{ draft.content }}</p>
            <small>正在发送…</small>
          </div>
        </section>
        <button class="jump secondary" v-if="!pinned" @click="bottom">↓ 回到底部</button>
        <footer>
          <div
            class="notice"
            role="alert"
            v-if="warning || disconnected || retrySession || (listError && !history)"
          >
            {{ warning || (disconnected ? '连接已中断。' : '会话记录加载失败。') }}
            <button class="link" v-if="disconnected" @click="sync">重新连接</button>
            <button class="link" v-else-if="retrySession" @click="choose(retrySession)">重新加载会话</button>
            <button class="link" v-else-if="listError" @click="list()">重试</button>
            <button v-else aria-label="关闭提示" @click="warning = ''">×</button>
          </div>
          <div class="chips" v-if="draft.chips.length">
            <button
              v-for="(chip, i) in draft.chips"
              :key="chip.type + chip.id"
              :disabled="locked"
              :title="chip.label"
              :aria-label="'移除' + chip.label"
              @click="clearChip(i)"
            >
              <span>{{ chip.label }}</span> ×
            </button>
          </div>
          <div class="editor">
            <textarea
              ref="input"
              aria-label="向 AI 助手提问"
              rows="2"
              :disabled="locked || !!retrySession"
              :placeholder="prompt"
              v-model="draft.content"
              @keydown="keydown"
            ></textarea>
            <button
              v-if="active && !waiting"
              class="secondary stop"
              :disabled="stopping || deciding || loading"
              @click="stop"
            >
              {{ stopping ? '正在停止…' : '停止' }}
            </button>
            <button v-else class="primary" :disabled="!ready" @click="submit">发送</button>
          </div>
          <div class="help">
            <small v-if="count > 500" role="alert">内容过长，请精简到 500 字以内</small>
            <small v-else>{{
              waiting ? '请先处理上方的确认请求' : '回答基于你可查看的范围生成，仅供参考'
            }}</small>
            <small v-if="count >= 400">{{ count }}/500</small><small>Enter 发送 · Shift + Enter 换行</small>
          </div>
        </footer>
      </div>
    </div>
    <dialog ref="confirmation" class="confirm" aria-label="删除会话" @cancel.prevent>
      <h2>删除会话「{{ deleting?.title }}」？</h2>
      <p>删除后不可恢复。</p>
      <button class="secondary" autofocus @click="confirmation?.close()">取消</button>
      <button class="primary danger" @click="deleteSession">删除</button>
    </dialog>
    <SourceMessageModal
      v-if="source"
      :message-id="source"
      @open-conversation="(id, anchorId) => (chat = { id, anchorId })"
      @close="source = undefined"
    />
    <SourceChat v-if="chat" v-bind="chat" @close="chat = undefined" />
  </dialog>
</template>
<style scoped>
dialog {
  color: var(--color-text-primary);
  padding: 0;
  border: none;
  border-radius: var(--radius-semantic-agent-modal);
  box-shadow: var(--shadow-agent);
  overflow: hidden;
}
dialog::backdrop {
  background: var(--color-overlay-mask);
}
.agent[open] {
  display: flex;
  flex-direction: column;
  width: min(var(--size-modal-agent), calc(100vw - 48px));
  height: var(--size-modal-agent-height);
  max-height: calc(100dvh - 32px);
}
header,
.body,
.session,
.chips,
.editor,
.help,
.notice,
li {
  display: flex;
  align-items: center;
  gap: var(--space-8);
}
header {
  height: var(--size-agent-header);
  border-bottom: 1px solid var(--color-border-default);
  padding: 0 16px;
  flex: none;
}
header button {
  min-width: 34px;
  height: 34px;
}
header button:hover,
header [aria-pressed='true'],
.session:hover {
  background: var(--color-bg-hover);
}
header small,
.session strong,
.chips span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
header small {
  max-width: 180px;
}
small,
aside p,
.empty p,
.help {
  color: var(--color-text-tertiary);
}
.new {
  margin-left: auto;
  padding: 0 10px;
  font-size: 13px;
  white-space: nowrap;
}
.close {
  font-size: 24px;
}
.orb {
  display: inline-grid;
  place-items: center;
  background: linear-gradient(130deg, var(--color-ai-orb-from), var(--color-ai-orb-to));
  width: 30px;
  height: 30px;
  border-radius: 9px;
  color: white;
  flex: none;
}
.body {
  min-height: 0;
  align-items: stretch;
  flex: 1;
  gap: 0;
  position: relative;
}
aside {
  width: var(--size-agent-history-pane);
  padding: 12px 10px;
  background: var(--color-bg-footer);
  border-right: 1px solid var(--color-border-default);
  overflow: auto;
  flex: none;
}
aside input {
  width: 100%;
  height: 32px;
  padding: 0 10px;
  margin-bottom: 10px;
  font-size: 13px;
}
aside p {
  padding: 12px 4px;
  font-size: 13px;
}
.session {
  border-radius: 9px;
  gap: 2px;
}
.session.selected {
  background: var(--color-brand-primary-soft);
  color: var(--color-brand-primary);
}
.session button:first-child {
  flex: 1;
  min-width: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  text-align: left;
  padding: 8px;
  gap: 2px;
  font-size: 13px;
}
.session button:last-child {
  width: 28px;
  font-size: 18px;
}
.session button:last-child:hover,
.stop,
[role='alert'] {
  color: var(--color-status-danger-base);
}
.session small {
  font-size: 11px;
}
.thread {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  position: relative;
}
.timeline {
  overflow: auto;
  flex: 1;
  padding: 18px 24px;
  background: #fbfcfe;
  overflow-wrap: anywhere;
}
.empty {
  margin: auto;
  min-height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  max-width: 560px;
  gap: 12px;
  text-align: center;
}
.empty h1 {
  font-size: 22px;
}
.empty p {
  line-height: 1.7;
}
.empty .orb {
  width: 48px;
  height: 48px;
  border-radius: 14px;
}
.empty svg {
  width: 26px;
  height: 26px;
}
ul {
  padding: 0;
  margin: 6px 0 0;
  display: grid;
  gap: 12px;
  text-align: left;
  color: var(--color-text-secondary);
  font-size: 13px;
}
li svg {
  width: 17px !important;
  height: 17px !important;
  color: var(--color-ai-base);
}
.user {
  display: flex;
  align-items: flex-end;
  flex-direction: column;
  gap: 4px;
  margin: 0 0 14px auto;
  max-width: 78%;
}
.user p {
  padding: 9px 13px;
  border-radius: 13px 4px 13px 13px;
  color: white;
  background: linear-gradient(120deg, #2b70e8, #1b63e0);
  white-space: pre-wrap;
}
.user small {
  font-size: 11px;
}
.turn + .turn {
  margin-top: 18px;
}
.plain {
  white-space: pre-wrap;
}
.jump {
  position: absolute;
  right: 16px;
  bottom: 160px;
  box-shadow: var(--shadow-modal);
  border-radius: 18px;
}
footer {
  background: var(--color-bg-card);
  border-top: 1px solid var(--color-border-default);
  padding: 10px 16px;
}
.chips {
  flex-wrap: wrap;
  gap: 6px;
}
.chips button,
.chips small {
  font-size: 12px;
  min-height: 28px;
  border: 1px solid var(--color-ai-border);
  background: var(--color-ai-soft);
  color: var(--color-ai-hover);
  padding: 3px 8px;
  max-width: min(280px, 100%);
  border-radius: 8px;
}
.chips button {
  margin-bottom: 8px;
}
.editor {
  border: 1px solid var(--color-border-default);
  padding: 6px 10px 6px 12px;
  border-radius: 18px;
  align-items: flex-end;
}
.editor:focus-within {
  border-color: var(--color-border-focus);
  box-shadow: 0 0 0 4px var(--color-focus-ring);
}
textarea {
  width: 100%;
  resize: none;
  outline: none;
  border: none;
  font: inherit;
  line-height: 1.6;
  max-height: var(--size-textarea-agent-max);
  min-height: var(--size-textarea-agent-min);
  color: inherit;
  background: transparent;
}
.editor:has(textarea:disabled) {
  background: var(--color-bg-footer);
}
.editor button {
  flex: none;
  min-height: 40px;
  border-radius: 13px;
}
.help {
  margin-top: 6px;
}
.help small:last-child {
  margin-left: auto;
}
.notice {
  justify-content: space-between;
  padding: 6px 8px;
  font-size: 13px;
  margin-bottom: 8px;
  background: var(--color-status-danger-soft);
  border-radius: 8px;
}
.link {
  color: var(--color-brand-primary);
  font-size: 13px;
}
.confirm {
  padding: 22px;
  width: var(--size-modal-xs);
  overflow-wrap: anywhere;
}
.confirm p {
  margin: 10px 0 20px;
}
.danger {
  background: var(--color-status-danger-base);
  margin-left: 10px;
}
.back {
  display: none;
}
@media (max-width: 1023px) {
  aside {
    position: absolute;
    inset: 0;
    width: auto;
    z-index: 1;
    background: var(--color-bg-card);
  }
  .back {
    display: flex;
    margin-bottom: 8px;
  }
}
@media (max-width: 650px) {
  .agent[open] {
    width: calc(100vw - 12px);
    max-width: none;
    height: calc(100dvh - 12px);
  }
  header small,
  .help small:last-child {
    display: none;
  }
  header,
  footer,
  .timeline {
    padding: 10px;
  }
  .empty p {
    font-size: 13px;
  }
  .new {
    padding: 0;
  }
  .editor button {
    padding: 0 10px;
  }
}
</style>
