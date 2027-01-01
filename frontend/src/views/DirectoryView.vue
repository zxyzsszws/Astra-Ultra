<script setup lang="ts">
import { computed, onActivated, onDeactivated, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import { ApiError } from '../api/client'
import {
  directoryApi,
  type ConversationPage,
  type Department,
  type ListDirectoryUsersQuery,
  type ListGroupsQuery,
  type UserPage,
} from '../api/directory'
import { roleNames, useAuth } from '../stores/auth'
import AppIcon from '../components/AppIcon.vue'
import ProfileCard from '../components/ProfileCard.vue'

type Tab = 'people' | 'groups'

const auth = useAuth()
const route = useRoute()
const router = useRouter()
const departments = ref<Department[]>([])
const users = ref<UserPage>()
const groups = ref<ConversationPage>()
const busy = ref(false)
const failure = ref('')
const sidebarFailure = ref('')
const actionFailure = ref('')
const selectedUserId = ref<number>()
const activeActionId = ref<number>()
const searchInput = ref('')

let departmentRequest: AbortController | undefined
let listRequest: AbortController | undefined
let actionRequest: AbortController | undefined
let searchTimer: ReturnType<typeof setTimeout> | undefined

function queryString(value: unknown) {
  return typeof value === 'string' ? value : ''
}

const tab = computed<Tab>(() => (route.query.tab === 'groups' ? 'groups' : 'people'))
const search = computed(() => queryString(route.query.q))
const page = computed(() => {
  const value = Number(route.query.page)
  return Number.isSafeInteger(value) && value > 0 ? value : 1
})
const selectedDepartmentId = computed<number | undefined>(() => {
  const value = Number(route.query.dept)
  return Number.isSafeInteger(value) && value > 0 ? value : undefined
})
const selectedDepartment = computed(() =>
  selectedDepartmentId.value == null
    ? undefined
    : departments.value.find((department) => department.id === selectedDepartmentId.value),
)
const memberCount = computed(() => departments.value.length
  ? departments.value.reduce((total, department) => total + department.memberCount, 0)
  : !search.value && !selectedDepartmentId.value ? users.value?.total : undefined)
const groupCount = ref<number>()
const pageCount = computed(() => {
  const total = tab.value === 'people' ? users.value?.total : groups.value?.total
  const pageSize = tab.value === 'people' ? users.value?.pageSize : groups.value?.pageSize
  return total != null && pageSize ? Math.max(1, Math.ceil(total / pageSize)) : 1
})

function isExpired(error: unknown) {
  return error instanceof ApiError && error.status === 401
}

async function expireSession() {
  auth.clear()
  await router.replace({ name: 'login', query: { reason: 'expired' } })
}

async function loadDepartments() {
  departmentRequest?.abort()
  departmentRequest = new AbortController()
  const signal = departmentRequest.signal
  const token = auth.token
  if (!token) return
  sidebarFailure.value = ''
  try {
    const result = await directoryApi.listDepartments(token, signal)
    if (signal.aborted || token !== auth.token) return
    departments.value = result
  } catch (error) {
    if (signal.aborted || token !== auth.token) return
    if (isExpired(error)) {
      await expireSession()
      return
    }
    sidebarFailure.value = '部门列表加载失败。'
  }
}

function directoryQuery(): ListDirectoryUsersQuery {
  const query: ListDirectoryUsersQuery = { page: page.value, pageSize: 20 }
  if (search.value) query.q = search.value
  if (selectedDepartmentId.value != null) query.departmentId = selectedDepartmentId.value
  return query
}

function groupsQuery(): ListGroupsQuery {
  const query: ListGroupsQuery = { page: page.value, pageSize: 20 }
  if (search.value) query.q = search.value
  return query
}

async function loadList() {
  actionRequest?.abort()
  activeActionId.value = undefined
  selectedUserId.value = undefined
  listRequest?.abort()
  listRequest = new AbortController()
  const signal = listRequest.signal
  const token = auth.token
  if (!token) return
  busy.value = true
  failure.value = ''
  actionFailure.value = ''
  if (tab.value === 'people') users.value = undefined
  else groups.value = undefined
  try {
    if (tab.value === 'people') {
      const page = await directoryApi.listDirectoryUsers(token, directoryQuery(), signal)
      if (signal.aborted || token !== auth.token) return
      users.value = page
    } else {
      const page = await directoryApi.listGroups(token, groupsQuery(), signal)
      if (signal.aborted || token !== auth.token) return
      groups.value = page
      if (!search.value) groupCount.value = page.total
    }
    if (signal.aborted || token !== auth.token) return
    const result = tab.value === 'people' ? users.value : groups.value
    if (result && result.items.length === 0 && page.value > 1) {
      await router.replace({ path: '/directory', query: { ...route.query, page: undefined } })
    }
  } catch (error) {
    if (signal.aborted || token !== auth.token) return
    if (isExpired(error)) {
      await expireSession()
      return
    }
    failure.value = tab.value === 'people' ? '成员列表加载失败，请稍后重试。' : '群聊列表加载失败，请稍后重试。'
  } finally {
    if (!signal.aborted) busy.value = false
  }
}

watch([tab, search, selectedDepartmentId, page], loadList, { immediate: true })
watch(search, value => {
  clearTimeout(searchTimer)
  searchInput.value = value
})
onMounted(() => {
  searchInput.value = search.value
  void loadDepartments()
})
let cached = false
onDeactivated(() => {
  cached = true
  clearTimeout(searchTimer)
  actionRequest?.abort()
  listRequest?.abort()
  departmentRequest?.abort()
  users.value = undefined
  groups.value = undefined
  departments.value = []
  groupCount.value = undefined
  selectedUserId.value = undefined
})
onActivated(() => {
  if (!cached) return
  cached = false
  void loadDepartments()
  if (searchInput.value.trim() !== search.value) {
    void router.replace({ path: '/directory', query: routeQuery({ q: searchInput.value.trim() || undefined, page: undefined }) })
  } else void loadList()
})
onBeforeUnmount(() => {
  departmentRequest?.abort()
  listRequest?.abort()
  actionRequest?.abort()
  if (searchTimer) clearTimeout(searchTimer)
})

function routeQuery(overrides: Record<string, string | undefined> = {}) {
  return {
    tab: tab.value === 'groups' ? 'groups' : undefined,
    dept: selectedDepartmentId.value == null ? undefined : String(selectedDepartmentId.value),
    q: search.value || undefined,
    page: page.value > 1 ? String(page.value) : undefined,
    ...overrides,
  }
}

function selectDepartment(id?: number) {
  void router.replace({ path: '/directory', query: routeQuery({ tab: undefined, dept: id == null ? undefined : String(id), page: undefined }) })
}

function selectTab(next: Tab) {
  void router.replace({ path: '/directory', query: routeQuery({ tab: next === 'groups' ? 'groups' : undefined, dept: undefined, page: undefined }) })
}

function updateSearch(value: string) {
  searchInput.value = value
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    void router.replace({ path: '/directory', query: routeQuery({ q: value.trim() || undefined, page: undefined }) })
  }, 250)
}

function clearSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchInput.value = ''
  void router.replace({ path: '/directory', query: routeQuery({ q: undefined, page: undefined }) })
}

function turnPage(offset: number) {
  const next = page.value + offset
  if (next < 1 || next > pageCount.value) return
  void router.replace({ path: '/directory', query: routeQuery({ page: next > 1 ? String(next) : undefined }) })
}

function openProfile(id: number) {
  selectedUserId.value = id
}

function formatTime(value: string | undefined) {
  if (!value) return ''
  return dayjs(value).format('MM-DD HH:mm')
}

async function openDirect(userId: number, status: 'ACTIVE' | 'DISABLED') {
  if (status !== 'ACTIVE' || userId === auth.user?.id || activeActionId.value != null) return
  const token = auth.token
  if (!token) {
    actionFailure.value = '登录已过期，请重新登录。'
    return
  }
  actionRequest?.abort()
  actionRequest = new AbortController()
  const signal = actionRequest.signal
  activeActionId.value = userId
  actionFailure.value = ''
  try {
    const conversation = await directoryApi.openDirectConversation(token, userId, signal)
    if (signal.aborted || token !== auth.token) return
    await router.push({ path: '/messages', query: { cid: String(conversation.id) } })
  } catch (error) {
    if (signal.aborted || token !== auth.token) return
    if (isExpired(error)) {
      await expireSession()
      return
    }
    actionFailure.value = '无法打开单聊，请稍后重试。'
  } finally {
    if (!signal.aborted) activeActionId.value = undefined
  }
}

function profileClosed() {
  selectedUserId.value = undefined
}
</script>

<template>
  <section class="directory" :aria-busy="busy">
    <aside class="directory-side" aria-label="通讯录筛选">
      <header class="side-header">
        <h1>通讯录</h1>
        <small v-if="memberCount != null && !sidebarFailure">共 {{ memberCount }} 位成员 · {{ departments.length }} 个部门</small>
      </header>
      <nav class="side-nav" aria-label="部门和群聊">
        <button
          class="side-item"
          :class="{ selected: tab === 'people' && selectedDepartmentId == null }"
          data-department="all"
          @click="selectDepartment()"
        >
          <AppIcon name="directory" /><span>全部成员</span><small v-if="memberCount != null">{{ memberCount }}</small>
        </button>
        <button
          v-for="department in departments"
          :key="department.id"
          class="side-item"
          :class="{ selected: tab === 'people' && selectedDepartmentId === department.id }"
          :data-department="department.id"
          @click="selectDepartment(department.id)"
        >
          <AppIcon name="directory" /><span>{{ department.name }}</span><small>{{ department.memberCount }}</small>
        </button>
        <p v-if="sidebarFailure" class="side-error" role="status">{{ sidebarFailure }} <button type="button" @click="loadDepartments">重试</button></p>
        <div class="side-rule" />
        <button class="side-item" :class="{ selected: tab === 'groups' }" data-tab="groups" @click="selectTab('groups')">
          <AppIcon name="messages" /><span>群聊</span><small v-if="groupCount != null">{{ groupCount }}</small>
        </button>
      </nav>
      <p class="side-note"><AppIcon name="lock" />只显示你所在或可查看的群聊；同事资料仅用于内部协作。</p>
    </aside>

    <main class="directory-main">
      <header class="toolbar">
        <label class="search-field">
          <AppIcon name="search" />
          <input
            :value="searchInput"
            type="search"
            :placeholder="tab === 'people' ? '搜索姓名、账号、部门或岗位' : '搜索群聊名称或编号'"
            maxlength="100"
            aria-label="搜索通讯录"
            @input="updateSearch(($event.target as HTMLInputElement).value)"
          />
          <button v-if="searchInput" aria-label="清空搜索" @click="clearSearch">×</button>
        </label>
        <span v-if="tab === 'people'">{{ selectedDepartment?.name ?? '全部成员' }} · {{ users?.total ?? '—' }} 人</span>
        <span v-else>群聊 · {{ groups?.total ?? '—' }} 个</span>
      </header>

      <div v-if="actionFailure" class="action-error" role="alert">{{ actionFailure }}</div>
      <section v-if="failure" class="center-state" role="alert">
        <AppIcon class="state-icon" name="alert" />
        <h2>{{ failure }}</h2>
        <button class="primary" @click="loadList">重试</button>
      </section>
      <section v-else-if="busy" class="loading-list" role="status" aria-label="正在加载通讯录">
        <div v-for="i in 6" :key="i" class="skeleton-row"><span /><span /><span /></div>
      </section>
      <template v-else-if="tab === 'people'">
        <div v-if="users?.items.length" class="people-table" role="table" aria-label="人员列表">
          <div class="table-head" role="row">
            <span role="columnheader">姓名 / 角色</span><span role="columnheader">岗位</span><span role="columnheader">部门</span><span role="columnheader" class="leader-col">直属主管</span><span role="columnheader">操作</span>
          </div>
          <div
            v-for="entry in users.items"
            :key="entry.id"
            class="person-row"
            :class="{ disabled: entry.status === 'DISABLED' }"
            :data-user-id="entry.id"
            role="row"
          >
            <div class="person-name" role="rowheader">
              <span class="avatar" aria-hidden="true">{{ entry.name.slice(0, 1) }}</span>
              <span><strong>{{ entry.name }}</strong><small class="role-tag">{{ roleNames[entry.role] }}</small><small v-if="entry.status === 'DISABLED'" class="disabled-tag">已停用</small><small v-if="entry.id === auth.user?.id" class="self-tag">当前账号</small></span>
            </div>
            <span role="cell">{{ entry.position || '—' }}</span>
            <span role="cell">{{ entry.departmentName || '—' }}</span>
            <span role="cell" class="leader-col">{{ entry.leaderName || '—' }}</span>
            <div class="person-actions" role="cell">
              <button class="secondary compact" data-action="profile" @click="openProfile(entry.id)"><AppIcon name="eye" />查看资料</button>
              <button
                v-if="entry.id !== auth.user?.id"
                class="soft compact"
                data-action="message"
                :disabled="entry.status === 'DISABLED' || activeActionId != null"
                :title="entry.status === 'DISABLED' ? '账号已停用，无法发起会话' : undefined"
                @click="openDirect(entry.id, entry.status)"
              >
                <span v-if="activeActionId === entry.id" class="spinner" />
                <AppIcon v-else name="messages" />{{ activeActionId === entry.id ? '正在打开…' : '发消息' }}
              </button>
              <span v-else class="self-chip">当前账号</span>
            </div>
          </div>
        </div>
        <div v-else class="empty-state" role="status">
          <AppIcon class="state-icon" name="directory" />
          <h2>{{ selectedDepartment ? '该部门暂无成员' : '没有匹配的成员' }}</h2>
          <p>{{ selectedDepartment ? '—' : '换个关键词，或选择其他部门。' }}</p>
          <button v-if="searchInput" class="secondary" @click="clearSearch">清空搜索</button>
        </div>
      </template>
      <template v-else>
        <div v-if="groups?.items.length" class="group-list">
          <article v-for="entry in groups.items" :key="entry.id" class="group-row" :data-group-id="entry.id">
            <span class="group-avatar">{{ entry.name.slice(0, 1) }}</span>
            <div class="group-copy"><strong>{{ entry.name }}</strong><small>{{ entry.code }} · {{ entry.memberCount }} 位成员 · {{ entry.lastMessage?.contentPreview ?? '暂无可见消息' }}</small></div>
            <time v-if="entry.lastMessage" :datetime="entry.lastMessage.sentAt">{{ formatTime(entry.lastMessage.sentAt) }}</time>
            <RouterLink class="primary compact" data-action="open" :to="{ path: '/messages', query: { cid: String(entry.id) } }"><AppIcon name="messages" />打开会话</RouterLink>
          </article>
        </div>
        <div v-else class="empty-state" role="status">
          <AppIcon class="state-icon" name="messages" />
          <h2>没有匹配的群聊</h2>
          <p>清空搜索关键词后重试。</p>
          <button v-if="searchInput" class="secondary" @click="clearSearch">清空搜索</button>
        </div>
      </template>

      <footer v-if="pageCount > 1" class="pagination">
        <button class="secondary compact" :disabled="page === 1" @click="turnPage(-1)">上一页</button>
        <small>{{ page }} / {{ pageCount }}</small>
        <button class="secondary compact" :disabled="page === pageCount" @click="turnPage(1)">下一页</button>
      </footer>
    </main>

    <ProfileCard v-if="selectedUserId != null" :user-id="selectedUserId" @close="profileClosed" />
  </section>
</template>

<style scoped>
.directory {
  display: grid;
  grid-template-columns: var(--layout-directory-side) minmax(0, 1fr);
  height: 100%;
  min-height: 600px;
  background: var(--color-bg-canvas);
}
.directory-side {
  min-width: 0;
  overflow: auto;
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
.side-header small,
.side-item small,
.side-note,
.side-error {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5);
}
.side-nav {
  padding-top: var(--space-10);
}
.side-item {
  width: 100%;
  min-height: var(--size-control-lg);
  justify-content: flex-start;
  gap: var(--space-8);
  padding: 0 var(--space-8);
  text-align: left;
  font-size: var(--font-size-13);
}
.side-item span {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.side-item small {
  margin-left: auto;
}
.side-item:hover {
  background: var(--color-bg-hover);
}
.side-item.selected {
  color: var(--color-brand-primary);
  background: var(--color-brand-primary-soft);
  font-weight: 600;
}
.side-rule {
  height: 1px;
  margin: var(--space-10) var(--space-6);
  background: var(--color-border-default);
}
.side-note {
  display: flex;
  align-items: flex-start;
  gap: var(--space-6);
  padding: var(--space-16) var(--space-6);
  line-height: var(--font-line-height-loose);
}
.side-note svg {
  width: 14px;
  margin-top: 2px;
}
.side-error {
  margin: var(--space-8) var(--space-6);
  color: var(--color-status-danger-base);
}
.directory-main {
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: auto;
}
.toolbar {
  position: sticky;
  top: 0;
  z-index: 5;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-16);
  min-height: 54px;
  padding: var(--space-10) var(--space-16);
  background: var(--color-bg-canvas);
  border-bottom: 1px solid var(--color-border-default);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.search-field {
  display: flex;
  align-items: center;
  gap: var(--space-8);
  min-width: min(360px, 65%);
  height: var(--size-search-height);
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
  outline: none;
  background: transparent;
}
.search-field input:focus {
  box-shadow: none;
}
.search-field input::-webkit-search-cancel-button {
  display: none;
}
.search-field button {
  width: 22px;
  height: 22px;
  font-size: var(--font-size-18);
  color: var(--color-text-tertiary);
}
.table-head,
.person-row {
  display: grid;
  grid-template-columns: minmax(150px, 1.25fr) minmax(0, .9fr) minmax(0, .9fr) minmax(0, .6fr) 206px;
  gap: var(--space-12);
  align-items: center;
  padding: 0 var(--space-16);
}
.table-head {
  min-height: 36px;
  color: var(--color-text-tertiary);
  background: var(--color-bg-table-head);
  font-size: var(--font-size-11-5);
  font-weight: 600;
}
.person-row {
  min-height: 56px;
  padding-block: var(--space-8);
  overflow-wrap: anywhere;
  border-bottom: 1px solid var(--color-border-subtle);
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
.person-row:hover {
  background: var(--color-bg-hover-row);
}
.person-row.disabled {
  opacity: .68;
}
.person-name,
.person-actions {
  display: flex;
  align-items: center;
  gap: var(--space-8);
  min-width: 0;
}
.person-name > span:last-child {
  min-width: 0;
}
.person-actions {
  flex-wrap: wrap;
}
.person-name strong {
  display: inline-block;
  margin-right: var(--space-6);
  color: var(--color-text-primary);
  font-size: var(--font-size-13-5);
}
.avatar,
.group-avatar {
  display: grid;
  place-items: center;
  width: var(--size-avatar-md);
  height: var(--size-avatar-md);
  flex: none;
  color: var(--color-text-inverse);
  background: var(--color-avatar-blue);
  border-radius: 50%;
}
.role-tag,
.disabled-tag,
.self-tag {
  display: inline-block;
  padding: 1px var(--space-6);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-11);
  white-space: nowrap;
}
.role-tag {
  color: var(--color-text-on-primary-soft);
  background: var(--color-brand-primary-soft);
}
.disabled-tag {
  color: var(--color-status-neutral-base);
  background: var(--color-status-neutral-soft);
}
.self-tag,
.self-chip {
  color: var(--color-text-on-primary-soft);
  background: var(--color-brand-primary-soft);
}
.self-chip {
  padding: 3px var(--space-8);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-11-5);
}
.compact {
  min-height: var(--size-button-sm);
  padding: 0 var(--space-8);
  font-size: var(--font-size-12);
  white-space: nowrap;
}
.soft {
  background: var(--color-brand-primary-soft);
  color: var(--color-text-on-primary-soft);
}
.soft:not(:disabled):hover {
  background: var(--color-brand-primary-soft-hover);
}
.group-list {
  padding: var(--space-6) var(--space-16);
}
.group-row {
  display: flex;
  align-items: center;
  gap: var(--space-12);
  min-height: 64px;
  padding: var(--space-8);
  border-bottom: 1px solid var(--color-border-subtle);
}
.group-avatar {
  border-radius: var(--radius-md);
  background: var(--color-avatar-teal);
}
.group-copy {
  min-width: 0;
  flex: 1;
}
.group-copy strong,
.group-copy small {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.group-copy small,
.group-row time {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.group-row time {
  flex: none;
}
.empty-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: var(--space-8);
  padding: var(--space-32);
  text-align: center;
}
.empty-state h2 {
  font-size: var(--font-size-16);
}
.empty-state p {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-13);
}
.loading-list {
  padding: var(--space-12) var(--space-16);
}
.skeleton-row {
  display: grid;
  grid-template-columns: 38px 1fr 20%;
  gap: var(--space-12);
  height: 56px;
  align-items: center;
  border-bottom: 1px solid var(--color-border-subtle);
}
.skeleton-row span {
  height: 12px;
  border-radius: var(--radius-xs);
  background: var(--color-bg-skeleton);
}
.skeleton-row span:first-child {
  width: 38px;
  height: 38px;
  border-radius: 50%;
}
.center-state {
  flex: 1;
}
.action-error {
  margin: var(--space-10) var(--space-16) 0;
  padding: var(--space-8) var(--space-10);
  color: var(--color-status-danger-base);
  background: var(--color-status-danger-soft);
  border-radius: var(--radius-xs);
  font-size: var(--font-size-12);
}
.pagination {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-12);
  padding: var(--space-12);
  border-top: 1px solid var(--color-border-default);
}
.pagination small {
  color: var(--color-text-tertiary);
}
.spinner {
  display: inline-block;
  width: 12px;
  height: 12px;
  border: 2px solid currentColor;
  border-right-color: transparent;
  border-radius: 50%;
  animation: spin .8s linear infinite;
}
@keyframes spin { to { transform: rotate(1turn); } }
@media (max-width: 1279px) {
  .table-head,
  .person-row {
    grid-template-columns: minmax(140px, 1.5fr) repeat(2, minmax(0, 1fr)) 206px;
    gap: var(--space-8);
  }
  .leader-col { display: none; }
}
@media (min-width: 768px) and (max-width: 1100px) {
  .directory { grid-template-columns: 188px minmax(0, 1fr); }
}
@media (max-width: 767px) {
  .directory {
    display: block;
    min-height: 100%;
  }
  .directory-side {
    display: flex;
    align-items: center;
    gap: var(--space-8);
    overflow-x: auto;
    padding: var(--space-8);
    border-right: 0;
    border-bottom: 1px solid var(--color-border-side);
  }
  .side-header,
  .side-note,
  .side-rule,
  .side-error { display: none; }
  .side-nav { display: flex; gap: var(--space-6); padding: 0; }
  .side-item { width: auto; padding: 0 var(--space-10); white-space: nowrap; }
  .side-item svg { display: none; }
  .toolbar { position: static; }
  .search-field { min-width: 0; flex: 1; }
  .table-head { display: none; }
  .person-row {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    gap: var(--space-4) var(--space-8);
    padding: var(--space-10) var(--space-12);
  }
  .person-name { grid-column: 1; }
  .person-row > :nth-child(2),
  .person-row > :nth-child(3),
  .person-row > :nth-child(4) { grid-column: 1; }
  .person-row > :nth-child(2)::after { content: ' · '; }
  .person-row > :nth-child(2),
  .person-row > :nth-child(3),
  .person-row > :nth-child(4) { display: inline; }
  .person-actions { grid-column: 2; grid-row: 1 / span 4; flex-direction: column; }
}
</style>
