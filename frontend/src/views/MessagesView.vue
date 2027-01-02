<script setup lang="ts">
import { computed, onBeforeUnmount, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import { api, ApiError, type ConversationPage, type ListConversationsQuery } from '../api/client'
import { getMessageContext } from '../api/history'
import type { components } from '../api/generated'
import { useAuth } from '../stores/auth'
import AppIcon from '../components/AppIcon.vue'
import ConversationRoom from '../components/ConversationRoom.vue'
import { startChatStream } from '../sse/chat'
import { conversationName } from '../utils/conversationName'
import { dropPrefix } from '../stores/sessionState'

const auth = useAuth()
const route = useRoute()
const router = useRouter()
type Filter = NonNullable<ListConversationsQuery['filter']>
const filters = { all: '全部', group: '群聊', dm: '单聊', at: '@我' } satisfies Record<Filter, string>
const emptyLabels = {
  all: '还没有可访问的会话',
  group: '暂无群聊会话',
  dm: '暂无单聊会话',
  at: '暂无 @ 你的会话',
}
const filter = computed<Filter>(() => {
  const value = route.query.filter
  return typeof value === 'string' && Object.prototype.hasOwnProperty.call(filters, value)
    ? (value as Filter)
    : 'all'
})
const q = computed(() => (typeof route.query.q === 'string' ? route.query.q.trim().slice(0, 100) : ''))
const search = ref(q.value)
const counts = ref<Partial<Record<Filter, number>>>({})
const page = computed(() => {
  const value = Number(route.query.page)
  return Number.isSafeInteger(value) && value > 0 ? value : 1
})
function params(key: Filter, term: string) {
  return { ...(key === 'all' ? {} : { filter: key }), ...(term ? { q: term } : {}) }
}
const pageQuery = computed(() => ({
  ...params(filter.value, q.value),
  ...(page.value === 1 ? {} : { page: page.value }),
}))
const anchorMessageId = computed(() => {
  const raw = route.query.messageId ?? route.query.mid
  const value = typeof raw === 'string' && /^[1-9]\d*$/.test(raw) ? Number(raw) : 0
  return value && Number.isSafeInteger(value) ? value : undefined
})
const fromPath = computed(() => {
  const value = typeof route.query.from === 'string' ? route.query.from : ''
  if (!value.startsWith('/')) return undefined
  try {
    const decoded = decodeURIComponent(value)
    if (!decoded.startsWith('/work')) return undefined
    const resolved = router.resolve(decoded)
    return resolved.name === 'missing' || !resolved.matched.length ? undefined : resolved.fullPath
  } catch {
    return undefined
  }
})
const isDetail = computed(() => route.query.cid != null || anchorMessageId.value !== undefined)
const result = ref<ConversationPage>()
const failure = ref('')
const anchorFailure = ref('')
const busy = ref(false)
const selectedId = ref<number>()
const deniedRoom = ref<number>()
// The list may lag a membership change. Only an authorized detail can lift a denial.
const revoked = new Set<number>()
function visiblePage(data: ConversationPage): ConversationPage {
  if (!revoked.size) return data
  const items = data.items.filter(row => !revoked.has(row.id))
  return { ...data, items, total: Math.max(0, data.total - (data.items.length - items.length)) }
}
let disposed = false
const anchorSummary = ref<ConversationPage['items'][number]>()
const anchorConversationId = ref<number>()
const selectedSummary = computed(
  () => result.value?.items.find(row => row.id === selectedId.value) ??
    (anchorConversationId.value === selectedId.value ? anchorSummary.value : undefined),
)
const room = ref<InstanceType<typeof ConversationRoom>>()
function select() {
  if (failure.value || deniedRoom.value) return
  if (anchorMessageId.value !== undefined && route.query.cid == null) {
    selectedId.value = anchorFailure.value ? undefined : anchorConversationId.value
    return
  }
  const cid = route.query.cid
  const numeric = typeof cid === 'string' && /^[1-9]\d*$/.test(cid) ? Number(cid) : 0
  selectedId.value =
    cid == null
      ? result.value?.items[0]?.id
      : numeric && Number.isSafeInteger(numeric)
        ? numeric
        : result.value?.items.find((row) => row.code === cid)?.id
}
watch([() => route.query.cid, anchorMessageId, anchorFailure, anchorConversationId], select)
let request: AbortController | undefined
let debounce: ReturnType<typeof setTimeout> | undefined
function apply(key: Filter) {
  clearTimeout(debounce)
  void router.replace({ path: '/messages', query: params(key, search.value.trim()) })
}
function reset() {
  search.value = ''
  apply('all')
}
function schedule() {
  clearTimeout(debounce)
  debounce = setTimeout(() => apply(filter.value), 250)
}
async function load(silent = false) {
  request?.abort()
  request = new AbortController()
  const { signal } = request
  const token = auth.token
  if (!silent) {
    busy.value = true
    deniedRoom.value = undefined
    failure.value = ''
    result.value = undefined
    counts.value = {}
    anchorFailure.value = ''
    anchorConversationId.value = undefined
    anchorSummary.value = undefined
    select()
  }
  const active = filter.value
  try {
    if (!deniedRoom.value && anchorMessageId.value !== undefined && route.query.cid == null) {
      try {
        const context = await getMessageContext(token, anchorMessageId.value, { before: 0, after: 0 }, signal)
        if (signal.aborted || token !== auth.token) return
        anchorConversationId.value = context.conversation.id
        anchorSummary.value = revoked.has(context.conversation.id) ? undefined : context.conversation
        select()
      } catch (error) {
        if (signal.aborted || token !== auth.token) return
        if (error instanceof ApiError && error.status === 401) {
          auth.clear()
          if (router.currentRoute.value.path === '/messages')
            await router.replace({ name: 'login', query: { reason: 'expired' } })
          return
        }
        if (error instanceof ApiError && [403, 404].includes(error.status)) {
          anchorFailure.value = '无法查看该消息，消息不存在或当前账号无权查看。'
          select()
        } else {
          anchorFailure.value = '消息定位失败，请稍后重试。'
          select()
        }
      }
    }
    const data = await api.conversations(
      token,
      { ...params(active, q.value), page: page.value, pageSize: 20 },
      signal,
    )
    if (signal.aborted || token !== auth.token) return
    if (!data.items.length && page.value > 1) {
      if (router.currentRoute.value.path === '/messages')
        await router.replace({ path: '/messages', query: params(active, q.value) })
      return
    }
    result.value = visiblePage(data)
    if (!silent || !selectedId.value) select()
    counts.value[active] = result.value.total
    // 各分类只取一条，使用服务端 total，当前页无法推断其他筛选项的总数。
    for (const key of Object.keys(filters) as Filter[]) {
      if (key === active) continue
      void api
        .conversations(token, { ...params(key, q.value), page: 1, pageSize: 1 }, signal)
        .then((response) => {
          if (!signal.aborted && auth.token === token) counts.value[key] = visiblePage(response).total
        })
        .catch(() => {
          if (!signal.aborted) delete counts.value[key]
        })
    }
  } catch (error) {
    if (signal.aborted || token !== auth.token) return
    if (anchorMessageId.value !== undefined && route.query.cid == null && !failure.value) {
      if (error instanceof ApiError && [403, 404].includes(error.status)) {
        anchorFailure.value = '无法查看该消息，消息不存在或当前账号无权查看。'
        select()
      }
    }
    if (error instanceof ApiError && error.status === 401) {
      auth.clear()
      if (router.currentRoute.value.path === '/messages')
        await router.replace({ name: 'login', query: { reason: 'expired' } })
    } else if (error instanceof ApiError && error.status === 403) {
      deny()
    } else if (!silent) failure.value = '会话加载失败，请稍后重试。'
  } finally {
    if (!signal.aborted) busy.value = false
  }
}
watch(
  [page, filter, q, anchorMessageId, () => route.query.cid],
  () => {
    clearTimeout(debounce)
    search.value = q.value
    void load()
  },
  { immediate: true },
)
let refreshTimer: ReturnType<typeof setTimeout> | undefined
function deny() {
  request?.abort()
  clearTimeout(refreshTimer)
  clearTimeout(debounce)
  busy.value = false
  failure.value = '当前账号无权查看会话。'
  selectedId.value = undefined
  result.value = undefined
  counts.value = {}
  anchorFailure.value = ''
  anchorConversationId.value = undefined
  anchorSummary.value = undefined
  deniedRoom.value = undefined
  dropPrefix('chat:')
}
function revokeRoom(id: number) {
  if (disposed) return
  dropPrefix('chat:' + id + ':')
  revoked.add(id)
  // Revoke the entire request generation, including anchor lookup and filter totals.
  request?.abort()
  clearTimeout(refreshTimer)
  busy.value = false
  counts.value = {}
  if (result.value) result.value = visiblePage(result.value)
  if (selectedId.value === id || anchorConversationId.value === id) {
    deniedRoom.value = id
    selectedId.value = undefined
    anchorSummary.value = undefined
    anchorConversationId.value = undefined
    anchorFailure.value = ''
  }
  if (!failure.value) void load(true)
}
// A send can finish after its originating composer has been unmounted.
provide('revokeChatRoom', revokeRoom)
function restoreRoom(id: number) {
  if (revoked.delete(id)) refresh()
}
function refresh() {
  clearTimeout(refreshTimer)
  refreshTimer = setTimeout(() => {
    if (!busy.value) void load(true)
  }, 250)
}
// 有会话时由消息流负责订阅。空列表也要能收到第一次被拉入群聊的通知。
watch(
  () => !busy.value && !failure.value && !selectedId.value,
  (empty, _, cleanup) => {
    if (!empty) return
    const subscription = startChatStream(auth.token, {
      onEvent: refresh,
      onReconnect: refresh,
      onForbidden: deny,
    }, { sharedKey: 'chat' })
    cleanup(() => subscription.close())
  },
  { immediate: true },
)
// BusinessShell keeps the pinned messages page mounted with v-show, so Vue's
// activation hooks do not mark a tab re-entry. Revalidate only at a global
// route boundary; the local frozen route watcher handles query changes.
watch(
  () => router.currentRoute.value.path,
  (next, previous) => {
    if (next !== '/messages') {
      clearTimeout(debounce)
      return
    }
    if (previous === '/messages' || !auth.token) return
    void load(true)
    void room.value?.revalidate()
  },
)
function sent(message: components['schemas']['Message']) {
  const rows = result.value?.items
  const index = rows?.findIndex((row) => row.id === message.conversationId) ?? -1
  if (rows && index >= 0) {
    const [item] = rows.splice(index, 1)
    const { id, code, senderId, senderName, sentAt, content } = message
    item.lastMessage = { id, code, senderId, senderName, sentAt, contentPreview: content.slice(0, 100) }
    rows.unshift(item)
  }
  refresh()
}
onBeforeUnmount(() => {
  request?.abort()
  disposed = true
  clearTimeout(debounce)
  clearTimeout(refreshTimer)
})
function turn(offset: number) {
  const next = page.value + offset
  router.replace({
    path: '/messages',
    query: { ...params(filter.value, q.value), ...(next > 1 ? { page: next } : {}) },
  })
}
function timeLabel(value: string) {
  const date = dayjs(value)
  return date.format(date.isSame(dayjs(), 'day') ? 'HH:mm' : 'MM-DD')
}
</script>

<template>
  <div class="messages" :class="{ detail: isDetail }" :aria-busy="busy">
    <section class="list" aria-label="会话列表">
      <header>
        <h1>消息</h1>
        <small v-if="counts.all != null">{{ counts.all }} 个会话</small>
      </header>
      <form role="search" @submit.prevent="apply(filter)">
        <AppIcon name="search" />
        <input
          v-model="search"
          maxlength="100"
          type="search"
          placeholder="搜索会话" title="搜索会话名称、编号或最近消息"
          aria-label="搜索会话"
          @input="schedule"
        />
      </form>
      <div class="filters" role="group" aria-label="会话筛选">
        <button
          v-for="(label, key) in filters"
          :key="key"
          :aria-current="key === filter ? 'true' : undefined"
          @click="apply(key)"
        >
          {{ label }}<small>{{ counts[key] ?? '–' }}</small>
        </button>
      </div>
      <div v-if="failure" role="alert" class="center-state">
        <AppIcon class="state-icon" name="alert" />
        <p>{{ failure }}</p>
        <button class="primary" @click="load()">重试</button>
      </div>
      <div v-else-if="busy" role="status" aria-label="正在加载会话">
        <div v-for="i in 5" :key="i" class="skeleton" />
      </div>
      <div v-else-if="result?.items.length" class="rows">
        <button
          v-for="entry in result.items"
          :key="entry.id"
          :aria-pressed="entry.id === selectedId"
          @click="router.replace({ path: '/messages', query: { ...pageQuery, cid: entry.id } })"
        >
          <span class="picture" :class="{ direct: entry.type === 'DIRECT' }">{{
            conversationName(entry).slice(0, 1)
          }}</span>
          <span class="summary">
            <span>
              <strong :title="conversationName(entry)">{{ conversationName(entry) }}</strong>
              <time v-if="entry.lastMessage" :datetime="entry.lastMessage.sentAt">{{
                timeLabel(entry.lastMessage.sentAt)
              }}</time>
            </span>
            <span>
              <small v-if="entry.lastMessage"
                >{{ entry.lastMessage.senderId === auth.user?.id ? '我：' : ''
                }}{{ entry.lastMessage.contentPreview }}</small
              >
              <small v-else>还没有消息</small>
              <b v-if="entry.hasMention">@我</b>
            </span>
          </span>
        </button>
      </div>
      <div v-else-if="result" class="center-state">
        <AppIcon name="search" class="state-icon" />
        <p>{{ q ? '没有匹配的会话' : emptyLabels[filter] }}</p>
        <button v-if="q || filter !== 'all'" class="secondary" @click="reset">清空筛选</button>
      </div>
      <footer v-if="result && result.total > result.pageSize">
        <button class="secondary" :disabled="page === 1" @click="turn(-1)">上一页</button>
        <small>{{ result.page }} / {{ Math.ceil(result.total / result.pageSize) }}</small>
        <button class="secondary" :disabled="result.page * result.pageSize >= result.total" @click="turn(1)">
          下一页
        </button>
      </footer>
    </section>

    <ConversationRoom
      v-if="selectedId"
      ref="room"
      :id="selectedId"
      :summary="selectedSummary"
      :anchor-id="anchorMessageId"
      :back-query="pageQuery"
      :back-path="fromPath"
      @updated="refresh"
      @forbidden="deny"
      @revoked="revokeRoom"
      @authorized="restoreRoom"
      @sent="sent"
    />
    <section v-else class="center-state">
      <AppIcon name="messages" class="state-icon" />
      <template v-if="deniedRoom">
        <p role="alert">当前账号无权查看此会话。</p>
        <button class="secondary" @click="load()">重试</button>
      </template>
      <p v-else>{{ busy ? '正在加载会话…' : anchorFailure || '选择一个会话查看消息' }}</p>
      <RouterLink v-if="route.query.cid || anchorMessageId" class="secondary" to="/messages">返回会话列表</RouterLink>
    </section>
  </div>
</template>
<style scoped>
.messages {
  height: 100%;
  display: grid;
  grid-template-columns: var(--layout-msg-list-max) minmax(0, 1fr);
}
.list {
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.list {
  background: var(--color-bg-side);
  border-right: 1px solid var(--color-border-default);
}
header,
footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-14);
  gap: var(--space-8);
  border-bottom: 1px solid var(--color-border-default);
}
h1 {
  font-size: var(--font-size-16);
}
h2,
.summary strong,
.summary small {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
small,
time {
  color: var(--color-text-tertiary);
  flex: none;
  font-size: var(--font-size-12);
}
time {
  font-variant-numeric: tabular-nums;
}
.rows {
  flex: 1;
  overflow: auto;
  padding: var(--space-6);
}
.rows button {
  padding: var(--space-8);
  width: 100%;
  min-height: 60px;
  text-align: left;
  gap: var(--space-10);
}
.rows button:hover {
  background: var(--color-bg-hover-row);
}
.rows button[aria-pressed='true'] {
  background: var(--color-bg-selected);
}
.picture {
  background: var(--color-avatar-teal);
  border-radius: var(--radius-md);
  color: var(--color-text-inverse);
  width: var(--size-avatar-md);
  height: var(--size-avatar-md);
  display: grid;
  place-items: center;
  flex: none;
}
.picture.direct {
  border-radius: 50%;
  background: var(--color-avatar-blue);
}
.summary {
  min-width: 0;
  flex: 1;
  font-size: var(--font-size-13-5);
}
.summary > span {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--space-6);
}
.summary small {
  flex: 0 1 auto;
}
.summary b {
  color: var(--color-badge-count-fg);
  background: var(--color-badge-count-bg);
  border-radius: var(--radius-pill);
  padding: 0 var(--space-6);
  font-size: var(--font-size-11);
  white-space: nowrap;
}
footer {
  border-top: 1px solid var(--color-border-default);
  border-bottom: none;
  padding: var(--space-10);
}
footer button {
  padding: 0 var(--space-10);
}

form {
  position: relative;
  margin: var(--space-10);
}
form svg {
  position: absolute;
  left: 9px;
  top: 10px;
  width: 14px;
  height: 14px;
  color: var(--color-text-tertiary);
}
input {
  width: 100%;
  height: 34px;
  padding: 0 var(--space-8) 0 28px;
  font-size: var(--font-size-12);
}
.filters {
  display: flex;
  justify-content: space-between;
  gap: 2px;
  padding: 0 var(--space-8) var(--space-8);
}
.filters button {
  font-size: var(--font-size-12);
  padding: var(--space-6) var(--space-4);
  gap: 3px;
  flex: 1;
  white-space: nowrap;
}
.filters button:hover {
  background: var(--color-bg-hover);
}
.filters [aria-current='true'] {
  background: var(--color-brand-primary);
  color: var(--color-text-inverse);
}
.filters small {
  color: inherit;
  font-size: var(--font-size-11);
  opacity: 0.85;
}
.skeleton {
  margin: var(--space-16);
  height: 40px;
  border-radius: var(--radius-sm);
  background: var(--color-bg-skeleton);
}
@media (max-width: 1279px) {
  .messages {
    grid-template-columns: var(--layout-msg-list-min) minmax(0, 1fr);
  }
}
@media (max-width: 767px) {
  .messages {
    grid-template-columns: 100%;
  }
  .messages.detail .list,
  .messages:not(.detail) > section:not(.list) {
    display: none;
  }
}
</style>
