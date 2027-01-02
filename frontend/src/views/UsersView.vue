<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import type { components } from '../api/generated'
import { ApiError } from '../api/client'
import { listAdminUsers, changeUser } from '../api/adminUsers'
import { roleNames, useAuth } from '../stores/auth'
import AppIcon from '../components/AppIcon.vue'

type S = components['schemas']
type User = S['AdminUser']
type Role = S['Role']
const descriptions: Record<Role, string> = {
  FRONTLINE: '查看与发送所属会话消息，使用工作台与 AI 助手。',
  OPS: '拥有业务权限，侧重处理与答复。',
  MANAGER: '拥有业务权限。工作回顾和数据看板规划中。',
  ADMIN: '仅访问系统管理，无法查看业务消息和工作台。',
}
const auth = useAuth()
const router = useRouter()
const token = auth.token
const result = shallowRef<S['AdminUserList']>()
const search = ref('')
const q = ref('')
const roleFilter = ref<Role | ''>('')
const statusFilter = ref<S['AccountStatus'] | ''>('')
const departmentFilter = ref<number | ''>('')
const departmentOptions = computed(() => result.value?.departmentOptions)
const filtered = computed(() => Boolean(q.value || roleFilter.value || statusFilter.value || departmentFilter.value))
const busy = ref(false)
const error = ref('')
const notice = ref('')
const dialog = ref<HTMLDialogElement>()
const chosen = shallowRef<User>()
const action = ref<'status' | 'role' | 'view'>('role')
const newRole = ref<Role>('FRONTLINE')
const saving = ref(false)
const checking = ref(false)
const lastAdmin = ref(false)
const failure = ref('')
const returnFocus = shallowRef<HTMLElement>()
const stats = computed(() => result.value?.stats)
const pages = computed(() =>
  result.value ? Math.max(1, Math.ceil(result.value.total / result.value.pageSize)) : 1,
)
const page = computed(() => result.value?.page ?? 1)
let request: AbortController | undefined
let check: AbortController | undefined
const lifetime = new AbortController()
let timer: ReturnType<typeof setTimeout> | undefined
const blocked = computed(
  () =>
    saving.value ||
    checking.value ||
    !chosen.value ||
    lastAdmin.value ||
    (action.value === 'role' && newRole.value === chosen.value.role),
)
const saveLabel = computed(() => {
  if (!saving.value) return action.value === 'role' ? '保存角色' : '确认停用'
  if (action.value === 'role') return '保存中…'
  return chosen.value?.status === 'DISABLED' ? '启用中…' : '停用中…'
})
function canDisable(user: User) {
  return !user.builtin && user.id !== auth.user?.id
}
async function load(number = 1) {
  request?.abort()
  const controller = (request = new AbortController())
  busy.value = true
  error.value = ''
  try {
    const data = await listAdminUsers(
      token,
      {
        page: number,
        pageSize: 20,
        q: q.value || undefined,
        departmentId: departmentOptions.value ? departmentFilter.value || undefined : undefined,
        role: roleFilter.value || undefined,
        status: statusFilter.value || undefined,
      },
      controller.signal,
    )
    if (controller.signal.aborted || token !== auth.token) return
    if (!data.departmentOptions) departmentFilter.value = ''
    const lastPage = Math.max(1, Math.ceil(data.total / data.pageSize))
    if (number > lastPage && !data.items.length) {
      await load(lastPage)
      return
    }
    result.value = data
  } catch (e) {
    if (controller.signal.aborted) return
    result.value = undefined
    error.value =
      e instanceof ApiError && e.status === 403 ? '当前账号无权管理用户。' : '账号列表加载失败，请稍后重试。'
  } finally {
    if (!controller.signal.aborted) busy.value = false
  }
}
function submit() {
  clearTimeout(timer)
  q.value = search.value.trim()
  notice.value = ''
  void load()
}
function resetFilters() {
  departmentFilter.value = ''
  roleFilter.value = ''
  statusFilter.value = ''
  search.value = ''
  submit()
}
watch(
  search,
  () => {
    clearTimeout(timer)
    timer = setTimeout(submit, 250)
  },
  { flush: 'sync' },
)
onMounted(() => load())
onBeforeUnmount(() => {
  clearTimeout(timer)
  request?.abort()
  check?.abort()
  lifetime.abort()
})
function close() {
  if (saving.value) return
  check?.abort()
  dialog.value?.close?.()
  chosen.value = undefined
  failure.value = ''
  checking.value = false
  restoreFocus()
}
function restoreFocus() {
  const target = returnFocus.value
  returnFocus.value = undefined
  if (!target?.isConnected) return
  target.focus()
}
async function checkAdmins(user: User) {
  check?.abort()
  if (user.role !== 'ADMIN' || user.status !== 'ACTIVE') return
  const controller = (check = new AbortController())
  checking.value = true
  lastAdmin.value = true
  failure.value = ''
  try {
    // 全量角色统计包括停用账号。按启用状态和角色查询，最终仍由服务端原子校验。
    const active = await listAdminUsers(
      token,
      { role: 'ADMIN', status: 'ACTIVE', page: 1, pageSize: 1 },
      controller.signal,
    )
    if (!controller.signal.aborted) lastAdmin.value = active.total <= 1
  } catch {
    if (!controller.signal.aborted) failure.value = '无法核实启用中的管理员数量，请重试。'
  } finally {
    if (!controller.signal.aborted) checking.value = false
  }
}
async function open(user: User, mode: 'status' | 'role' | 'view') {
  if (saving.value || busy.value || chosen.value) return
  if (mode === 'status' && user.status === 'ACTIVE' && !canDisable(user)) return
  const active = document.activeElement
  returnFocus.value = active instanceof HTMLElement ? active : undefined
  chosen.value = user
  action.value = mode
  newRole.value = user.role
  failure.value = ''
  notice.value = ''
  lastAdmin.value = false
  if (mode === 'status' && user.status === 'DISABLED') {
    await save()
    return
  }
  await nextTick()
  dialog.value?.showModal?.()
  await nextTick()
  dialog.value?.querySelector<HTMLButtonElement>('footer .secondary')?.focus()
  if (mode !== 'view') await checkAdmins(user)
}
async function save() {
  const user = chosen.value
  if (!user || blocked.value || action.value === 'view') return
  if (action.value === 'status' && user.status === 'ACTIVE' && !canDisable(user)) return
  const enabling = action.value === 'status' && user.status === 'DISABLED'
  const payload =
    action.value === 'role'
      ? { role: newRole.value }
      : { status: enabling ? ('ACTIVE' as const) : ('DISABLED' as const) }
  saving.value = true
  failure.value = ''
  try {
    const updated = await changeUser(token, user.id, payload, lifetime.signal)
    if (lifetime.signal.aborted || token !== auth.token) return
    if (user.id === auth.user?.id && updated.role !== 'ADMIN') {
      auth.signOut()
      await router.replace({ name: 'login', query: { reason: 'role' } })
      return
    }
    notice.value =
      action.value === 'role'
        ? '已更新 ' + updated.name + ' 的角色为' + roleNames[updated.role]
        : (enabling ? '已启用 ' : '已停用 ') + updated.name
    dialog.value?.close?.()
    chosen.value = undefined
    restoreFocus()
    await load(page.value)
  } catch (e) {
    const message =
      e instanceof ApiError && e.status === 403
        ? '当前账号无权执行此操作。'
        : e instanceof ApiError && [400, 409].includes(e.status)
          ? '账号状态已变化或受到保护，请刷新后重试。'
          : '操作未完成，请稍后重试。'
    if (enabling) {
      notice.value = message
      chosen.value = undefined
      restoreFocus()
    } else failure.value = message
  } finally {
    saving.value = false
  }
}
</script>
<template>
  <section class="users" aria-labelledby="users-heading">
    <header>
      <h2 id="users-heading">用户与权限</h2>
    </header>
    <div v-if="stats" class="stats" aria-label="全部账号统计">
      <div>
        账号总数<strong>{{ stats.total }}</strong>
      </div>
      <div>
        启用账号<strong>{{ stats.active }}</strong>
      </div>
      <div>
        停用账号<strong>{{ stats.disabled }}</strong>
      </div>
      <div>
        系统管理员<strong>{{ stats.roleCounts.ADMIN ?? 0 }}</strong>
      </div>
    </div>
    <div class="card" :aria-busy="busy">
      <form role="search" @submit.prevent="submit">
        <label
          ><AppIcon name="search" /><input
            v-model="search"
            aria-label="搜索账号"
            type="search"
            maxlength="100"
            placeholder="搜索账号、姓名、部门或岗位"
        /></label>
        <select v-model="departmentFilter" aria-label="按部门筛选" :disabled="!departmentOptions" @change="submit">
          <option value="">{{ departmentOptions ? '全部部门' : '当前服务暂不支持部门筛选' }}</option>
          <option v-for="department in departmentOptions" :key="department.id" :value="department.id">{{ department.name }}</option>
        </select>
        <select v-model="roleFilter" aria-label="按角色筛选" @change="submit">
          <option value="">全部角色</option>
          <option v-for="(label, role) in roleNames" :key="role" :value="role">{{ label }}</option>
        </select>
        <select v-model="statusFilter" aria-label="按状态筛选" @change="submit">
          <option value="">全部状态</option>
          <option value="ACTIVE">已启用</option>
          <option value="DISABLED">已停用</option>
        </select>
        <small v-if="result"
          ><span v-if="result.items.length" class="scroll-hint">横向滚动查看更多列 · </span>共
          {{ result.total }} 个账号</small
        >
      </form>
      <p v-if="notice" role="status" class="notice">{{ notice }}</p>
      <div class="state" v-if="error" role="alert">
        {{ error }} <button class="secondary" type="button" @click="load()">重试</button>
      </div>
      <div v-else-if="busy" class="state" role="status">正在加载账号…</div>
      <div v-else-if="result && !result.items.length" class="state">
        没有匹配的账号 <button v-if="filtered" type="button" @click="resetFilters">清空筛选</button>
      </div>
      <div v-else-if="result" class="scroll" role="region" tabindex="0" aria-label="账号表格">
        <table>
          <caption class="sr-only">
            账号列表
          </caption>
          <colgroup>
            <col class="account-column" />
            <col class="name-column" />
            <col class="department-column" />
            <col class="position-column" />
            <col class="role-column" />
            <col class="leader-column" />
            <col class="status-column" />
            <col class="operation-column" />
          </colgroup>
          <thead>
            <tr>
              <th
                v-for="column in ['账号', '姓名', '部门', '岗位', '角色', '直属主管', '状态', '操作']"
                :key="column"
                scope="col"
                :class="{ 'operation-header': column === '操作' }"
              >
                {{ column }}
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="user in result.items" :key="user.id" :data-user-id="user.id">
              <td class="account-cell">
                <code :title="user.account">{{ user.account }}</code>
              </td>
              <th scope="row" :title="user.name">{{ user.name }}</th>
              <td :title="user.departmentName">{{ user.departmentName }}</td>
              <td :title="user.position">{{ user.position }}</td>
              <td>
                <span class="tag">{{ roleNames[user.role] }}</span>
              </td>
              <td>{{ user.leaderName || '—' }}</td>
              <td>
                <span class="status" :class="{ active: user.status === 'ACTIVE' }">{{
                  user.status === 'ACTIVE' ? '启用' : '停用'
                }}</span>
              </td>
              <td class="operation-cell">
                <div class="operation-actions">
                  <button type="button" :disabled="saving" :aria-label="'查看账号 ' + user.account" @click="open(user, 'view')">查看</button>
                  <button type="button" :disabled="saving" @click="open(user, 'role')">修改角色</button>
                  <small
                    v-if="user.builtin && user.status === 'ACTIVE'"
                    class="operation-note"
                    title="内置账号 · 不可停用"
                  >
                    内置账号 · 不可停用
                  </small>
                  <button
                    v-else-if="user.status === 'ACTIVE'"
                    class="danger"
                    :title="canDisable(user) ? '停用' : '不能停用当前登录账号'"
                    :disabled="saving || !canDisable(user)"
                    type="button"
                    @click="open(user, 'status')"
                  >
                    停用
                  </button>
                  <button v-else type="button" :disabled="saving" @click="open(user, 'status')">
                    {{ saving && chosen?.id === user.id ? '启用中…' : '启用' }}
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <footer v-if="result">
        <small>共 {{ result.total }} 个账号</small>
        <button class="secondary" type="button" :disabled="busy || page === 1" @click="load(page - 1)">
          上一页
        </button>
        <span>{{ page }} / {{ pages }}</span>
        <button class="secondary" type="button" :disabled="busy || page >= pages" @click="load(page + 1)">
          下一页
        </button>
      </footer>
    </div>
    <dialog
      v-if="chosen"
      ref="dialog"
      aria-modal="true"
      aria-labelledby="change-title"
      @cancel.prevent="close"
    >
      <template v-if="action === 'view'">
        <h2 id="change-title">账号详情</h2>
        <p><strong>{{ chosen.name }} · {{ chosen.account }}</strong></p>
        <dl class="account-details">
          <dt>部门与岗位</dt><dd>{{ chosen.departmentName }} · {{ chosen.position }}</dd>
          <dt>角色</dt><dd>{{ roleNames[chosen.role] }}</dd>
          <dt>直属主管</dt><dd>{{ chosen.leaderName || '—' }}</dd>
          <dt>状态</dt><dd>{{ chosen.status === 'ACTIVE' ? '已启用' : '已停用' }}</dd>
        </dl>
        <p v-if="chosen.builtin">内置账号 · 不可停用</p>
      </template>
      <template v-else-if="action === 'status'">
        <h2 id="change-title">停用账号「{{ chosen.name }}」？</h2>
        <p>停用后该账号将立即无法登录和发送消息，历史记录仍按权限保留。此操作会记入审计日志。</p>
      </template>
      <template v-else>
        <h2 id="change-title">修改角色 · {{ chosen.name }}</h2>
        <p>{{ chosen.departmentName }} · {{ chosen.position }} · 当前为{{ roleNames[chosen.role] }}</p>
        <fieldset :disabled="saving">
          <legend>新角色</legend>
          <label v-for="(desc, role) in descriptions" :key="role" :class="{ selected: newRole === role }">
            <input type="radio" name="role" v-model="newRole" :value="role" />
            <span
              >{{ roleNames[role] }}<small>{{ desc }}</small></span
            >
          </label>
        </fieldset>
        <p v-if="chosen.id === auth.user?.id">你正在修改当前登录账号的角色，保存后需要重新登录。</p>
      </template>
      <p v-if="checking" role="status">正在核实管理员数量…</p>
      <p v-else-if="failure" role="alert">
        {{ failure }} <button v-if="lastAdmin" type="button" @click="checkAdmins(chosen)">重试</button>
      </p>
      <p v-else-if="lastAdmin && (action === 'status' || newRole !== 'ADMIN')" role="alert">
        至少保留一个系统管理员账号，无法移除最后一个系统管理员。
      </p>
      <footer>
        <button class="secondary" type="button" autofocus :disabled="saving" @click="close">{{ action === 'view' ? '关闭' : '取消' }}</button>
        <button
          v-if="action !== 'view'"
          class="primary"
          type="button"
          :class="{ disable: action === 'status' }"
          :disabled="blocked"
          @click="save"
        >
          {{ saveLabel }}
        </button>
      </footer>
    </dialog>
  </section>
</template>
<style scoped>
.users {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr);
  padding: 14px 0;
}
.account-details { display:grid;grid-template-columns:auto 1fr;gap:var(--space-8) var(--space-16); }
.account-details dd { margin:0; }
header {
  padding: 0 4px;
}
h2 {
  font-size: 19px;
}
p,
small,
.stats {
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-tertiary);
}
p {
  margin-top: 6px;
}
.stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr) 2.2fr;
  gap: 10px;
}
.stats div,
.card {
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-default);
  border-radius: 14px;
  padding: 16px;
  min-width: 0;
}
.stats strong {
  display: block;
  font-size: 19px;
  color: var(--color-text-primary);
  font-variant-numeric: tabular-nums;
  margin-top: 5px;
}
.stats div:last-child strong {
  font-size: 13px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  line-height: 1.5;
  overflow-wrap: anywhere;
}
.card {
  container-type: inline-size;
}
.scroll-hint {
  display: none;
}
@container (width < 1040px) {
  .scroll-hint {
    display: inline;
  }
  .account-cell,
  thead th:first-child {
    position: sticky;
    left: 0;
    z-index: 1;
    background: var(--color-bg-card);
    border-right: 1px solid var(--color-border-subtle);
  }
  thead th:first-child {
    background: var(--color-bg-footer);
  }
  .operation-cell,
  .operation-header {
    border-left: 1px solid var(--color-border-subtle);
  }
}
form,
footer,
form label,
dialog label {
  display: flex;
  align-items: center;
  gap: 10px;
}
form {
  flex-wrap: wrap;
  margin-bottom: 14px;
}
form small {
  margin-left: auto;
}
form select {
  height: var(--workspace-admin-input-height);
  max-width: 100%;
  padding: 0 var(--workspace-admin-input-inset);
  color: var(--color-text-primary);
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-default);
  border-radius: var(--workspace-admin-input-radius);
  font-size: var(--workspace-admin-input-size);
}
form label {
  background: var(--color-bg-search);
  border: 1px solid transparent;
  border-radius: 9px;
  padding: 0 10px;
  flex: 1 1 240px;
  max-width: 420px;
  color: var(--color-text-tertiary);
}
form label:focus-within {
  border-color: var(--color-border-focus);
}
form input {
  background: transparent;
  min-width: 0;
  flex: 1;
  height: calc(var(--workspace-admin-input-height) - 2px);
  outline: none;
  box-shadow: none;
  border: none;
  font-size: var(--workspace-admin-input-size);
  color: var(--color-text-primary);
}
.scroll {
  max-width: 100%;
  overflow-x: auto;
  overflow-y: hidden;
  overscroll-behavior-inline: contain;
}
.scroll:focus-visible {
  outline: 2px solid var(--color-border-focus);
  outline-offset: 2px;
  border-radius: 8px;
}
table {
  border-collapse: collapse;
  min-width: 1040px;
  width: 100%;
  table-layout: fixed;
  font-size: 13px;
  text-align: left;
}
caption.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}
.account-column {
  width: 100px;
}
.name-column {
  width: 144px;
}
.department-column {
  width: 154px;
}
.position-column {
  width: 150px;
}
.role-column {
  width: 112px;
}
.leader-column {
  width: 100px;
}
.status-column {
  width: 82px;
}
.operation-column {
  width: 198px;
}
th,
td {
  padding: 12px 8px;
  border-bottom: 1px solid var(--color-border-subtle);
  overflow-wrap: anywhere;
  word-break: break-word;
  min-width: 0;
}
thead {
  background: var(--color-bg-footer);
  color: var(--color-text-tertiary);
}
.operation-header,
.operation-cell {
  position: sticky;
  right: 0;
  z-index: 2;
  background: var(--color-bg-card);
  box-shadow: -8px 0 12px -12px rgba(24, 33, 50, 0.42);
}
.operation-header {
  z-index: 3;
  background: var(--color-bg-footer);
}
.operation-cell {
  white-space: normal;
  vertical-align: middle;
}
.operation-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px 10px;
  min-width: 0;
}
.operation-actions button {
  flex: 0 0 auto;
  white-space: nowrap;
}
.operation-note {
  display: block;
  flex: 1 1 100%;
  min-width: 0;
  line-height: 1.4;
  overflow-wrap: anywhere;
}
.account-cell code {
  display: block;
  max-width: 100%;
  white-space: normal;
  overflow-wrap: anywhere;
  word-break: break-word;
}
td button,
.state button,
dialog p button {
  color: var(--color-brand-primary);
  margin-right: 10px;
  font-weight: 500;
}
button.danger,
[role='alert'] {
  color: var(--color-status-danger-base);
}
.tag,
.status {
  display: inline-block;
  padding: 3px 6px;
  border-radius: 6px;
  background: var(--color-bg-footer);
  font-size: 12px;
  white-space: nowrap;
}
.tag,
.notice {
  background: var(--color-brand-primary-soft);
  color: var(--color-brand-primary);
}
.active {
  color: var(--color-status-ok-base);
  background: var(--color-status-ok-soft);
}
.state {
  padding: 60px 0;
  text-align: center;
}
.notice,
[role='alert'] {
  padding: 8px 10px;
  margin: 10px 0;
  border-radius: 8px;
}
[role='alert'] {
  background: var(--color-status-danger-soft);
}
footer {
  justify-content: flex-end;
  margin-top: 16px;
  font-size: 13px;
  flex-wrap: wrap;
}
footer small {
  margin-right: auto;
}
dialog {
  color: inherit;
  width: min(var(--size-modal-sm), 94vw);
  border: none;
  border-radius: 14px;
  padding: 22px;
  box-shadow: var(--shadow-modal);
}
dialog::backdrop {
  background: var(--color-overlay-mask);
}
dialog p {
  font-size: 13px;
  margin-top: 10px;
  overflow-wrap: anywhere;
}
fieldset {
  border: none;
  padding: 0;
  margin: 16px 0;
}
legend {
  font-size: 13px;
  font-weight: 600;
}
dialog label {
  padding: 8px 10px;
  margin-top: 6px;
  border: 1px solid var(--color-border-default);
  border-radius: 9px;
  cursor: pointer;
}
.selected {
  border-color: var(--color-brand-primary);
  background: var(--color-brand-primary-soft);
}
dialog small {
  display: block;
}
.disable {
  background: var(--color-status-danger-base);
}
@media (max-width: 700px) {
  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
