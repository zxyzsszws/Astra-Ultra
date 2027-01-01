<script setup lang="ts">
import { computed, onActivated, onDeactivated, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ApiError } from '../api/client'
import { useRoute, useRouter } from 'vue-router'
import type { components } from '../api/generated'
import { worklistApi, type WorkbenchEventPage, type WorkbenchEventQuery } from '../api/worklist'
import AppIcon from '../components/AppIcon.vue'
import { roleNames, useAuth } from '../stores/auth'

type Schemas = components['schemas']
type Filter = NonNullable<WorkbenchEventQuery['filter']>
type QuickFilter = NonNullable<WorkbenchEventQuery['quickFilter']>

const PAGE_SIZE = 6
const filters: { value: Filter; label: string; icon: 'work' | 'directory' | 'messages' }[] = [
  { value: 'mine', label: '与我相关', icon: 'work' },
  { value: 'other', label: '其他可见', icon: 'directory' },
  { value: 'all', label: '全部', icon: 'messages' },
]
const quickFilters: { value: QuickFilter; label: string }[] = [
  { value: 'awaitingReply', label: '待我回复' },
  { value: 'myTasks', label: '我的任务' },
]

const route = useRoute()
const router = useRouter()
const auth = useAuth()
const currentFilter = ref<Filter>(readFilter(route.query.filter))
const currentQuickFilter = ref<QuickFilter | undefined>(readQuickFilter(route.query.quickFilter))
const searchInput = ref(readQueryString(route.query.q))
const search = ref(searchInput.value.trim())
const page = ref(readPage(route.query.page))
const result = ref<WorkbenchEventPage>()
const loading = ref(false)
const error = ref('')

let controller: AbortController | undefined
let requestVersion = 0
let searchTimer: ReturnType<typeof setTimeout> | undefined

const user = computed(() => auth.user)
const counts = computed(() => result.value?.counts ?? { mine: 0, other: 0, all: 0, pending: 0 })
const items = computed(() => result.value?.items ?? [])
const total = computed(() => result.value?.total ?? 0)
const pageCount = computed(() => Math.max(1, Math.ceil(total.value / (result.value?.pageSize || PAGE_SIZE))))
const pageNumbers = computed(() => {
  const start = Math.max(1, Math.min(page.value - 2, pageCount.value - 4))
  return Array.from({ length: Math.min(pageCount.value, 5) }, (_, index) => start + index)
})

function readQueryString(value: unknown): string {
  if (Array.isArray(value)) return typeof value[0] === 'string' ? value[0] : ''
  return typeof value === 'string' ? value : ''
}

function readFilter(value: unknown): Filter {
  const filter = readQueryString(value)
  return filter === 'other' || filter === 'all' ? filter : 'mine'
}

function readPage(value: unknown): number {
  const pageValue = Number(readQueryString(value))
  return Number.isSafeInteger(pageValue) && pageValue > 0 ? pageValue : 1
}

function readQuickFilter(value: unknown): QuickFilter | undefined {
  const quick = readQueryString(value)
  return quick === 'awaitingReply' || quick === 'myTasks' ? quick : undefined
}

function buildListQuery(includePage = false): Record<string, string | undefined> {
  return {
    filter: currentFilter.value,
    quickFilter: currentQuickFilter.value,
    q: search.value || undefined,
    page: includePage || page.value > 1 ? String(page.value) : undefined,
  }
}

function requestParams(): WorkbenchEventQuery {
  const params: WorkbenchEventQuery = {
    filter: currentFilter.value,
    page: page.value,
    pageSize: PAGE_SIZE,
  }
  if (search.value) params.q = search.value
  if (currentQuickFilter.value) params.quickFilter = currentQuickFilter.value
  return params
}

function isAbort(errorValue: unknown): boolean {
  return errorValue instanceof DOMException && errorValue.name === 'AbortError'
}

async function load() {
  controller?.abort()
  const nextController = new AbortController()
  controller = nextController
  const version = ++requestVersion
  loading.value = true
  error.value = ''

  try {
    const response = await worklistApi.listWorkbenchEvents(auth.token, requestParams(), nextController.signal)
    if (version !== requestVersion) return
    result.value = response
    if (response.page !== page.value) page.value = response.page
  } catch (errorValue) {
    if (version !== requestVersion || isAbort(errorValue)) return
    if (errorValue instanceof ApiError && [403, 404].includes(errorValue.status)) {
      result.value = undefined
      error.value = '内容不可查看'
    } else error.value = '网络异常，请稍后重试。'
  } finally {
    if (version === requestVersion) loading.value = false
  }
}

async function replaceListContext(
  next: { filter?: Filter; quickFilter?: QuickFilter | undefined; query?: string; page?: number },
  includePage = false,
) {
  if (next.filter) currentFilter.value = next.filter
  if (next.quickFilter !== undefined) currentQuickFilter.value = next.quickFilter
  if (next.query !== undefined) {
    search.value = next.query.trim()
    searchInput.value = search.value
  }
  page.value = next.page ?? 1
  await router.replace({ query: buildListQuery(includePage) })
  await load()
}

function scheduleSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    searchTimer = undefined
    void replaceListContext({ query: searchInput.value, page: 1 })
  }, 250)
}

function submitSearch() {
  if (searchTimer) {
    clearTimeout(searchTimer)
    searchTimer = undefined
  }
  void replaceListContext({ query: searchInput.value, page: 1 })
}

function clearSearch() {
  searchInput.value = ''
  submitSearch()
}

function selectFilter(value: Filter) {
  if (currentFilter.value === value && page.value === 1) return
  void replaceListContext({ filter: value, page: 1 })
}

function selectQuickFilter(value: QuickFilter | undefined) {
  if (currentQuickFilter.value === value && page.value === 1) return
  currentQuickFilter.value = value
  void replaceListContext({ page: 1 })
}

function keyboardSelectFilter(event: KeyboardEvent, value: Filter) {
  if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    selectFilter(value)
  }
}

function turnPage(delta: number) {
  const nextPage = Math.min(pageCount.value, Math.max(1, page.value + delta))
  if (nextPage === page.value) return
  void replaceListContext({ page: nextPage }, true)
}

function goToPage(nextPage: number) {
  const safePage = Math.min(pageCount.value, Math.max(1, nextPage))
  if (safePage === page.value) return
  void replaceListContext({ page: safePage }, true)
}

function refresh() {
  void load()
}

function openItem(item: Schemas['WorkbenchEventSummary']) {
  const questions = item.matchedQuestionIds?.filter((id) => Number.isSafeInteger(id) && id > 0)
  const tasks = item.matchedTaskIds?.filter((id) => Number.isSafeInteger(id) && id > 0)
  void router.push({
    path: `/work/${item.itemType}/${item.itemId}`,
    query: {
      filter: currentFilter.value,
      quickFilter: currentQuickFilter.value,
      q: search.value || undefined,
      page: String(page.value),
      questions: questions?.length ? questions.join(',') : undefined,
      tasks: tasks?.length ? tasks.join(',') : undefined,
    },
  })
}

function greeting(): string {
  const hour = new Date().getHours()
  if (hour < 6) return '凌晨好'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
}

function formatEvidenceTime(value: string | null): string {
  if (!value) return '—'
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(value)
  if (match) return `${match[2]}-${match[3]} ${match[4]}:${match[5]}`
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return `${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

watch(
  () => route.fullPath,
  () => {
    if (route.path !== '/work') return
    const nextFilter = readFilter(route.query.filter)
    const nextQuery = readQueryString(route.query.q).trim()
    const nextQuickFilter = readQuickFilter(route.query.quickFilter)
    const nextPage = readPage(route.query.page)
    if (
      nextFilter === currentFilter.value &&
      nextQuickFilter === currentQuickFilter.value &&
      nextQuery === search.value &&
      nextPage === page.value
    ) return
    currentFilter.value = nextFilter
    currentQuickFilter.value = nextQuickFilter
    search.value = nextQuery
    searchInput.value = nextQuery
    page.value = nextPage
    void load()
  },
)

onMounted(() => {
  void load()
})

let cached = false
onDeactivated(() => {
  cached = true
  clearTimeout(searchTimer)
  controller?.abort()
  requestVersion++
  result.value = undefined
})
onActivated(() => {
  if (!cached) return
  cached = false
  if (searchInput.value.trim() !== search.value) submitSearch()
  else void load()
})
onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
  controller?.abort()
  requestVersion += 1
})
</script>

<template>
  <section class="workbench">
    <aside class="workbench-side">
      <header class="side-header">
        <h1>工作台</h1>
        <p>{{ greeting() }}，{{ user?.name ?? '—' }}</p>
        <small>{{ user ? roleNames[user.role] : '—' }} · {{ user?.departmentName ?? '—' }}</small>
      </header>
      <nav class="filter-nav" aria-label="工作台分类">
        <button
          v-for="entry in filters"
          :key="entry.value"
          type="button"
          class="filter-item"
          :class="{ selected: currentFilter === entry.value }"
          :data-filter="entry.value"
          :aria-pressed="currentFilter === entry.value"
          @click="selectFilter(entry.value)"
          @keydown="keyboardSelectFilter($event, entry.value)"
        >
          <AppIcon :name="entry.icon" />
          <span>{{ entry.label }}</span>
          <strong>{{ counts[entry.value] }}</strong>
        </button>
      </nav>
      <div class="quick-nav" role="group" aria-label="工作台快捷筛选">
        <button
          v-for="entry in quickFilters"
          :key="entry.value"
          type="button"
          class="quick-item"
          :class="{ selected: currentQuickFilter === entry.value }"
          :aria-pressed="currentQuickFilter === entry.value"
          :data-quick-filter="entry.value"
          @click="selectQuickFilter(currentQuickFilter === entry.value ? undefined : entry.value)"
        >
          {{ entry.label }}
        </button>
      </div>
      <p class="side-note">统计可见事件和独立问题，每项只计一次。</p>
    </aside>

    <main class="workbench-main">
      <header class="toolbar">
        <form class="search-field" role="search" @submit.prevent="submitSearch">
          <AppIcon name="search" />
          <input
            v-model="searchInput"
            type="search"
            aria-label="搜索工作台"
            placeholder="搜索事件编号、标题、问题或消息…"
            @input="scheduleSearch"
            @keydown.enter.prevent="submitSearch"
          />
          <button v-if="searchInput" type="button" aria-label="清空搜索" @click="clearSearch">×</button>
        </form>
        <button
          type="button"
          class="refresh"
          aria-label="刷新"
          title="刷新"
          :disabled="loading"
          @click="refresh"
        >
          <AppIcon name="refresh" />
        </button>
      </header>

      <div v-if="loading && !result" class="skeleton-list" aria-label="正在加载" role="status">
        <div v-for="index in 4" :key="index" class="skeleton-row"><span /><span /><span /></div>
      </div>
      <div v-else-if="error" class="error-state" role="alert">
        <AppIcon name="alert" class="state-icon" />
        <h2>加载失败</h2>
        <p>{{ error }}</p>
        <button type="button" class="primary" @click="load">重试</button>
      </div>
      <template v-else>
        <div v-if="items.length" class="item-list" :class="{ refreshing: loading }">
          <article
            v-for="item in items"
            :key="`${item.itemType}-${item.itemId}`"
            class="item-row"
            :data-item-id="item.itemId"
            tabindex="0"
            role="link"
            :aria-label="`${item.code} ${item.title}`"
            @click="openItem(item)"
            @keydown.enter.prevent="openItem(item)"
            @keydown.space.prevent="openItem(item)"
          >
            <div class="item-heading">
              <strong>{{ item.title }}</strong>
              <code>{{ item.code }}</code>
              <span v-for="tag in item.pendingTags" :key="tag" class="pending-tag">{{ tag }}</span>
              <span v-if="item.matchedQuestionIds?.length" class="match-count">
                {{ item.matchedQuestionIds.length }} 个待我回复
              </span>
              <span v-if="item.matchedTaskIds?.length" class="match-count">
                {{ item.matchedTaskIds.length }} 个我的任务
              </span>
            </div>
            <p class="progress">{{ item.progressSummary || '—' }}</p>
            <p class="next-step">下一步 · {{ item.nextStep || '待明确' }}</p>
            <div class="item-meta">
              <span>{{ item.ownerName || '待认领' }}</span>
              <small>证据 {{ formatEvidenceTime(item.evidenceTime) }}</small>
            </div>
            <AppIcon class="row-arrow" name="arrow" />
          </article>
        </div>
        <div v-else class="empty-state" role="status">
          <AppIcon name="search" class="state-icon" />
          <h2>{{ search ? `没有匹配「${search}」的结果` : '暂无事件' }}</h2>
          <p>
            {{
              search ? '试试事件编号、问题文本或消息编号，或清空搜索词。' : '当前分类下还没有可查看的事件。'
            }}
          </p>
          <button v-if="search" type="button" class="secondary" @click="clearSearch">清空搜索</button>
        </div>

        <footer class="pagination">
          <small
            >共 {{ total }} 条 · 每页 {{ result?.pageSize ?? PAGE_SIZE }} 条 · 第 {{ page }} /
            {{ pageCount }} 页</small
          >
          <div>
            <button type="button" class="secondary compact" :disabled="page <= 1" @click="turnPage(-1)">
              上一页
            </button>
            <button
              v-for="number in pageNumbers"
              :key="number"
              type="button"
              class="page-button"
              :class="{ current: page === number }"
              :aria-current="page === number ? 'page' : undefined"
              @click="goToPage(number)"
            >
              {{ number }}
            </button>
            <button
              type="button"
              class="secondary compact"
              :disabled="page >= pageCount"
              @click="turnPage(1)"
            >
              下一页
            </button>
          </div>
        </footer>
      </template>
    </main>
  </section>
</template>

<style scoped>
.workbench {
  display: grid;
  grid-template-columns: var(--layout-workbench-side) minmax(0, 1fr);
  min-height: 100%;
  background: var(--color-bg-canvas);
}
.workbench-side {
  min-width: 0;
  padding: var(--space-20) var(--space-12);
  background: var(--color-bg-side);
  border-right: 1px solid var(--color-border-side);
}
.side-header {
  padding: 0 var(--space-6) var(--space-12);
  border-bottom: 1px solid var(--color-border-default);
}
.side-header h1 {
  font-size: var(--font-size-17);
}
.side-header p {
  margin-top: var(--space-10);
  font-size: var(--font-size-13);
}
.side-header small,
.side-note {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5);
}
.filter-nav {
  padding-top: var(--space-10);
}
.filter-item {
  width: 100%;
  min-height: var(--size-control-lg);
  justify-content: flex-start;
  gap: var(--space-8);
  padding: 0 var(--space-8);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13-5);
  text-align: left;
}
.filter-item span {
  min-width: 0;
}
.filter-item strong {
  margin-left: auto;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  font-variant-numeric: tabular-nums;
}
.filter-item:hover {
  background: var(--color-bg-hover);
}
.filter-item.selected {
  color: var(--color-brand-primary);
  background: var(--color-bg-canvas);
  box-shadow: var(--shadow-rail-active);
  font-weight: 600;
}
.filter-item.selected strong {
  color: inherit;
}
.quick-nav {
  display: grid;
  gap: var(--space-4);
  margin-top: var(--space-12);
  padding: var(--space-10) var(--space-6) 0;
  border-top: 1px solid var(--color-border-default);
}
.quick-item {
  min-height: var(--size-control-md);
  padding: 0 var(--space-8);
  color: var(--color-text-secondary);
  border-radius: var(--radius-sm);
  text-align: left;
  font-size: var(--font-size-12-5);
}
.quick-item:hover {
  background: var(--color-bg-hover);
}
.quick-item.selected {
  color: var(--color-brand-primary);
  background: var(--color-brand-primary-soft);
  font-weight: 600;
}
.side-note {
  display: flex;
  padding: var(--space-16) var(--space-6);
  line-height: var(--font-line-height-loose);
}
.workbench-main {
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: auto;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-10);
  min-height: 62px;
  padding: var(--space-10) var(--space-20);
  border-bottom: 1px solid var(--color-border-default);
}
.search-field {
  display: flex;
  align-items: center;
  gap: var(--space-8);
  min-width: 0;
  flex: 1;
  height: var(--size-search-workbench);
  padding: 0 var(--space-10);
  background: var(--color-bg-search);
  border: 1px solid transparent;
  border-radius: var(--radius-semantic-search);
}
.search-field:focus-within {
  background: var(--color-bg-input);
  border-color: var(--color-border-focus);
  box-shadow: 0 0 0 var(--size-focus-ring) var(--color-focus-ring);
}
.search-field input {
  min-width: 0;
  flex: 1;
  border: 0;
  outline: 0;
  background: transparent;
}
.search-field input:focus {
  box-shadow: none;
}
.search-field button {
  width: 24px;
  height: 24px;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-18);
}
.refresh {
  width: var(--size-control-md);
  height: var(--size-control-md);
  color: var(--color-text-tertiary);
}
.refresh:hover:not(:disabled) {
  color: var(--color-brand-primary);
  background: var(--color-bg-hover);
}
.item-list {
  min-width: 0;
}
.item-list.refreshing {
  opacity: 0.65;
}
.item-row {
  position: relative;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(140px, 18%) 18px;
  gap: 4px var(--space-12);
  align-items: center;
  min-height: 128px;
  padding: var(--space-16) var(--space-20);
  border-bottom: 1px solid var(--color-border-subtle);
  cursor: pointer;
}
.item-row:hover {
  background: var(--color-bg-hover-row);
}
.item-row:focus-visible {
  z-index: 1;
  outline: 2px solid var(--color-border-focus);
  outline-offset: -2px;
}
.item-heading {
  display: flex;
  min-width: 0;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-6) var(--space-8);
  grid-column: 1;
}
.item-heading strong {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--font-size-15);
}
.item-heading code {
  color: var(--color-text-tertiary);
  font-family: var(--type-code-font-family);
  font-size: var(--type-code-font-size);
}
.pending-tag {
  padding: 4px 7px;
  color: var(--color-status-primary-fg);
  background: var(--color-status-primary-soft);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-11-5);
  white-space: nowrap;
}
.match-count {
  color: var(--color-text-on-primary-soft);
  background: var(--color-brand-primary-soft);
  border-radius: var(--radius-xs);
  padding: 3px 7px;
  font-size: var(--font-size-11-5);
  white-space: nowrap;
}
.progress {
  grid-column: 1;
  overflow: hidden;
  color: var(--color-text-secondary);
  font-size: var(--font-size-13-5);
  line-height: var(--font-line-height-relaxed);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}
.next-step {
  grid-column: 1;
  overflow: hidden;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-13);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.item-meta {
  grid-column: 2;
  grid-row: 1 / span 3;
  display: flex;
  min-width: 0;
  flex-direction: column;
  align-items: flex-end;
  gap: var(--space-6);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13);
  text-align: right;
}
.item-meta span {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.item-meta small {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  white-space: nowrap;
}
.row-arrow {
  grid-column: 3;
  grid-row: 1 / span 3;
  width: 16px;
  color: var(--color-text-tertiary);
  transform: rotate(0deg);
}
.empty-state,
.error-state {
  display: flex;
  min-height: 340px;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-8);
  padding: var(--space-32);
  text-align: center;
}
.empty-state h2,
.error-state h2 {
  font-size: var(--font-size-16);
}
.empty-state p,
.error-state p {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-13);
}
.state-icon {
  margin-bottom: var(--space-4);
}
.error-state .state-icon {
  color: var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
}
.pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-12);
  padding: var(--space-12) var(--space-16);
  background: var(--color-bg-footer);
  border-top: 1px solid var(--color-border-default);
}
.pagination small {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.pagination > div {
  display: flex;
  align-items: center;
  gap: var(--space-6);
}
.compact {
  min-height: var(--size-button-sm);
  padding: 0 var(--space-8);
  font-size: var(--font-size-12);
}
.page-button {
  width: var(--size-pagination-button);
  height: var(--size-pagination-button);
  color: var(--color-text-secondary);
  border: 1px solid transparent;
  font-size: var(--font-size-12);
}
.page-button:hover {
  background: var(--color-bg-hover);
}
.page-button.current {
  color: var(--color-brand-on-primary);
  background: var(--color-brand-primary);
  border-color: var(--color-brand-primary);
}
.skeleton-list {
  padding: var(--space-12) var(--space-20);
}
.skeleton-row {
  display: grid;
  grid-template-columns: 1fr 18% 18px;
  gap: var(--space-12);
  min-height: 110px;
  align-items: center;
  border-bottom: 1px solid var(--color-border-subtle);
}
.skeleton-row span {
  height: 12px;
  border-radius: var(--radius-xs);
  background: var(--color-bg-skeleton);
}
.skeleton-row span:first-child {
  width: 72%;
}
.skeleton-row span:last-child {
  height: 34px;
}
@media (max-width: 767px) {
  .workbench {
    display: block;
  }
  .workbench-side {
    padding: var(--space-12) var(--space-8);
    border-right: 0;
    border-bottom: 1px solid var(--color-border-side);
  }
  .side-header,
  .side-note {
    display: none;
  }
  .filter-nav {
    display: flex;
    gap: var(--space-6);
    padding: 0;
    overflow-x: auto;
  }
  .quick-nav {
    display: flex;
    margin: 0;
    padding: var(--space-6) 0 0;
    border-top: 0;
    overflow-x: auto;
  }
  .quick-item {
    flex: none;
    white-space: nowrap;
  }
  .filter-item {
    width: auto;
    padding: 0 var(--space-10);
    white-space: nowrap;
  }
  .filter-item svg {
    display: none;
  }
  .toolbar {
    padding: var(--space-10) var(--space-12);
  }
  .item-row {
    grid-template-columns: minmax(0, 1fr) 18px;
    padding: var(--space-14) var(--space-12);
  }
  .item-meta {
    grid-column: 1;
    grid-row: auto;
    align-items: flex-start;
    flex-direction: row;
  }
  .row-arrow {
    grid-column: 2;
    grid-row: 1 / span 4;
  }
  .pagination {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
