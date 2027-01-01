<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { listAdminUsers } from '../api/adminUsers'
import { ApiError } from '../api/client'
import {
  auditActionGroups,
  auditActionLabels,
  auditApi,
  type AuditAction,
  type AuditLogItem,
  type AuditLogPage,
  type AuditSafeDetail,
  type ListAuditLogsQuery,
} from '../api/audit'
import AppIcon from '../components/AppIcon.vue'
import { useAuth } from '../stores/auth'

const PAGE_SIZE_OPTIONS = [20, 50] as const
const DEFAULT_PAGE_SIZE = 20

type AuditFilters = {
  from: string
  to: string
  actor: string
  actionType: AuditAction | ''
  keyword: string
}

type DetailRow = { label: string; value: string }

const auth = useAuth()
const defaults = defaultFilters()
const filters = reactive<AuditFilters>({ ...defaults })
const appliedFilters = ref<AuditFilters>({ ...defaults })
const result = ref<AuditLogPage>()
const page = ref(1)
const pageSize = ref(DEFAULT_PAGE_SIZE)
const loading = ref(false)
const loadError = ref('')
const selected = ref<AuditLogItem | null>(null)
const dialog = ref<HTMLDialogElement>()
let actorId: number | undefined
const notice = ref('')
const noticeKind = ref<'success' | 'error'>('success')
const dateError = computed(() => {
  if (!filters.from || !filters.to) return ''
  return filters.to < filters.from ? '结束日期不能早于开始日期' : ''
})
const activeFilter = computed(() => hasNonDefaultFilter(appliedFilters.value, defaults))
const total = computed(() => result.value?.total ?? 0)
const pageCount = computed(() =>
  Math.max(1, Math.ceil(total.value / (result.value?.pageSize || pageSize.value))),
)
const pageItems = computed<Array<number | 'ellipsis'>>(() => paginationItems(page.value, pageCount.value))
const detailRows = computed<DetailRow[]>(() => {
  const item = selected.value
  if (!item) return []
  const rows: DetailRow[] = [
    { label: '记录编号', value: String(item.id) },
    { label: '发生时间', value: formatDateTime(item.occurredAt) },
    { label: '操作人', value: item.actorName || '系统' },
    { label: '操作类型', value: actionLabel(item.actionType) },
    { label: '目标 / 编号', value: targetText(item) },
    { label: '结果', value: resultLabel(item.result) },
    { label: '摘要', value: item.summary },
  ]
  if (item.requestId) rows.push({ label: '请求 ID', value: item.requestId })
  return rows
})
const safeDetailRows = computed<DetailRow[]>(() => {
  const detail = selected.value?.detail
  if (!detail) return []
  return safeDetailRowsFor(detail)
})

let activeController: AbortController | undefined
let loadSequence = 0
let noticeTimer: ReturnType<typeof setTimeout> | undefined

function pad(value: number): string {
  return String(value).padStart(2, '0')
}

function dateInputValue(date: Date): string {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function defaultFilters(): AuditFilters {
  const today = new Date()
  const from = new Date(today)
  from.setDate(today.getDate() - 6)
  return {
    from: dateInputValue(from),
    to: dateInputValue(today),
    actor: '',
    actionType: '',
    keyword: '',
  }
}

function cloneFilters(value: AuditFilters): AuditFilters {
  return { ...value }
}

function hasNonDefaultFilter(value: AuditFilters, baseline: AuditFilters): boolean {
  return (
    value.from !== baseline.from ||
    value.to !== baseline.to ||
    value.actor.trim() !== '' ||
    value.actionType !== '' ||
    value.keyword.trim() !== ''
  )
}

function toBoundary(value: string, endOfDay: boolean): string {
  const time = endOfDay ? '23:59:59.999' : '00:00:00.000'
  return new Date(`${value}T${time}`).toISOString()
}

function buildQuery(value: AuditFilters, currentPage: number, currentPageSize: number): ListAuditLogsQuery {
  const query: ListAuditLogsQuery = { page: currentPage, pageSize: currentPageSize }
  if (value.from) query.from = toBoundary(value.from, false)
  if (value.to) query.to = toBoundary(value.to, true)
  const keyword = value.keyword.trim()
  if (actorId !== undefined) query.actorId = actorId
  if (value.actionType) query.actionType = value.actionType
  if (keyword) query.q = keyword
  return query
}

function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 403 || error.code === 'FORBIDDEN') return '当前账号无权查看审计日志。'
    if (error.status === 401 || error.code === 'UNAUTHORIZED' || error.code === 'TOKEN_EXPIRED') {
      return '登录状态已过期，请重新登录。'
    }
  }
  return '审计日志加载失败，请稍后重试。'
}

async function loadAuditPage() {
  if (!auth.token) {
    result.value = undefined
    loadError.value = '登录状态已过期，请重新登录。'
    return
  }
  activeController?.abort()
  const controller = new AbortController()
  activeController = controller
  const sequence = ++loadSequence
  loading.value = true
  loadError.value = ''
  result.value = undefined
  try {
    const actor = appliedFilters.value.actor.trim()
    if (actor && actorId === undefined) {
      // 审计接口只接收一个 actorId。姓名不能随关键词拼接进 q。
      const users = await listAdminUsers(auth.token, { q: actor, page: 1, pageSize: 100 }, controller.signal)
      if (controller.signal.aborted) return
      const exact = users.items.find((u) => u.account.toLowerCase() === actor.toLowerCase())
      const matches = users.items.filter(
        (u) => u.name.includes(actor) || u.account.toLowerCase().includes(actor.toLowerCase()),
      )
      if (!exact && (matches.length > 1 || users.total > users.items.length)) {
        loadError.value = '匹配到多个账号，请输入完整账号后查询。'
        return
      }
      const user = exact ?? matches[0]
      if (!user) {
        loadError.value = '未找到该操作人，请检查姓名或账号。'
        return
      }
      actorId = user.id
    }
    const next = await auditApi.listAuditLogs(
      auth.token,
      buildQuery(appliedFilters.value, page.value, pageSize.value),
      controller.signal,
    )
    if (sequence !== loadSequence) return
    result.value = next
    page.value = next.page
    pageSize.value = next.pageSize === 50 ? 50 : 20
  } catch (error) {
    if (controller.signal.aborted || sequence !== loadSequence) return
    loadError.value = errorMessage(error)
  } finally {
    if (sequence === loadSequence) loading.value = false
  }
}

function submitFilters() {
  if (dateError.value) return
  actorId = undefined
  appliedFilters.value = cloneFilters(filters)
  page.value = 1
  void loadAuditPage()
}

function resetFilters() {
  actorId = undefined
  Object.assign(filters, defaults)
  appliedFilters.value = cloneFilters(defaults)
  page.value = 1
  void loadAuditPage()
}

function retry() {
  void loadAuditPage()
}

function goPage(nextPage: number) {
  if (loading.value || nextPage < 1 || nextPage > pageCount.value || nextPage === page.value) return
  page.value = nextPage
  void loadAuditPage()
}

function changePageSize() {
  if (loading.value) return
  page.value = 1
  void loadAuditPage()
}

async function showDetails(item: AuditLogItem) {
  selected.value = item
  await nextTick()
  dialog.value?.showModal?.()
}

function closeDetails() {
  dialog.value?.close?.()
  selected.value = null
}

function actionLabel(action: AuditAction): string {
  return auditActionLabels[action] ?? action
}

function resultLabel(value: AuditLogItem['result']): string {
  if (value === 'SUCCESS') return '成功'
  if (value === 'FAILED') return '失败'
  return '拒绝'
}

function resultTone(value: AuditLogItem['result']): string {
  if (value === 'SUCCESS') return 'ok'
  if (value === 'FAILED') return 'danger'
  return 'warn'
}

const targetLabels: Record<string, string> = {
  USER: '用户',
  CONVERSATION: '会话',
  MESSAGE: '消息',
  EVENT: '事件',
  QUESTION: '问题',
  TASK: '任务',
  PERSONAL_TODO: '个人待办',
  SKILL: 'Skill',
  MODEL_CONFIG: '模型配置',
  AGENT_SESSION: 'AI 会话',
  AGENT_RUN: 'AI 运行',
  AGENT_TOOL_CALL: 'Tool 调用',
}

function targetText(item: AuditLogItem): string {
  const type = item.targetType ? (targetLabels[item.targetType] ?? item.targetType) : ''
  const code = item.targetCode || (item.targetId == null ? '' : String(item.targetId))
  return [type, code].filter(Boolean).join(' · ') || '—'
}

function formatDateTime(value: string): string {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function safeDetailRowsFor(detail: AuditSafeDetail): DetailRow[] {
  const rows: DetailRow[] = []
  if (detail.changedFields?.length) rows.push({ label: '变更字段', value: detail.changedFields.join('、') })
  if (detail.status) rows.push({ label: '结构化状态', value: detail.status })
  if (detail.reasonCode) rows.push({ label: '原因代码', value: detail.reasonCode })
  if (detail.toolName) rows.push({ label: 'Tool 名称', value: detail.toolName })
  if (detail.latencyMs != null) rows.push({ label: '耗时', value: `${detail.latencyMs} ms` })
  if (detail.affectedCount != null) rows.push({ label: '影响数量', value: String(detail.affectedCount) })
  return rows
}

function paginationItems(current: number, count: number): Array<number | 'ellipsis'> {
  if (count <= 7) return Array.from({ length: count }, (_, index) => index + 1)
  if (current <= 4) return [1, 2, 3, 4, 5, 'ellipsis', count]
  if (current >= count - 3) return [1, 'ellipsis', count - 4, count - 3, count - 2, count - 1, count]
  return [1, 'ellipsis', current - 1, current, current + 1, 'ellipsis', count]
}

function showNotice(message: string, kind: 'success' | 'error') {
  if (noticeTimer) clearTimeout(noticeTimer)
  notice.value = message
  noticeKind.value = kind
  noticeTimer = setTimeout(() => {
    notice.value = ''
    noticeTimer = undefined
  }, 2800)
}

async function copyRequestId(value: string) {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(value)
      showNotice('已复制请求 ID', 'success')
      return
    }
    const textarea = document.createElement('textarea')
    textarea.value = value
    textarea.setAttribute('readonly', '')
    textarea.style.position = 'fixed'
    textarea.style.opacity = '0'
    document.body.appendChild(textarea)
    try {
      textarea.select()
      const copied = typeof document.execCommand === 'function' && document.execCommand('copy')
      showNotice(copied ? '已复制请求 ID' : '复制失败，请手动选择', copied ? 'success' : 'error')
    } finally {
      textarea.remove()
    }
  } catch {
    showNotice('复制失败，请手动选择', 'error')
  }
}

onMounted(() => {
  void loadAuditPage()
})

onBeforeUnmount(() => {
  activeController?.abort()
  if (noticeTimer) clearTimeout(noticeTimer)
})
</script>

<template>
  <section class="audit-view" aria-labelledby="audit-title">
    <header class="page-head">
      <div>
        <h1 id="audit-title">审计日志</h1>
        <p>关键操作留痕，可筛选追溯。审计日志只追加，不支持修改或删除。</p>
      </div>
    </header>

    <section class="filter-card" aria-labelledby="filter-title">
      <div class="card-title-row">
        <div>
          <h2 id="filter-title">筛选</h2>
          <p>按服务端记录的时间、操作人与操作类型查询。</p>
        </div>
        <AppIcon name="document" />
      </div>
      <form novalidate @submit.prevent="submitFilters">
        <div class="filter-grid">
          <div class="field date-field">
            <span class="field-label">时间范围</span>
            <div class="date-range">
              <input
                v-model="filters.from"
                data-testid="filter-from"
                type="date"
                aria-label="开始日期"
                :aria-invalid="Boolean(dateError)"
              />
              <span aria-hidden="true">至</span>
              <input
                v-model="filters.to"
                data-testid="filter-to"
                type="date"
                aria-label="结束日期"
                :aria-invalid="Boolean(dateError)"
              />
            </div>
            <small v-if="dateError" class="field-error" role="alert">{{ dateError }}</small>
          </div>
          <label class="field">
            <span class="field-label">操作人</span>
            <input
              v-model="filters.actor"
              data-testid="filter-actor"
              type="search"
              maxlength="100"
              placeholder="姓名或账号"
            />
          </label>
          <label class="field">
            <span class="field-label">操作类型</span>
            <select v-model="filters.actionType" data-testid="filter-action" aria-label="操作类型">
              <option value="">全部类型</option>
              <optgroup v-for="group in auditActionGroups" :key="group.label" :label="group.label">
                <option v-for="action in group.actions" :key="action" :value="action">
                  {{ auditActionLabels[action] ?? action }}
                </option>
              </optgroup>
            </select>
          </label>
          <label class="field">
            <span class="field-label">关键词</span>
            <span class="search-input">
              <AppIcon name="search" />
              <input
                v-model="filters.keyword"
                data-testid="filter-keyword"
                type="search"
                maxlength="100"
                placeholder="摘要、目标编号或请求 ID"
              />
            </span>
          </label>
        </div>
        <div class="filter-actions">
          <button
            class="primary small-button"
            data-testid="filter-submit"
            type="submit"
            :disabled="Boolean(dateError)"
          >
            查询
          </button>
          <button
            class="ghost-button small-button"
            data-testid="filter-reset"
            type="button"
            @click="resetFilters"
          >
            重置
          </button>
        </div>
      </form>
    </section>

    <section class="table-card" aria-labelledby="table-title" :aria-busy="loading">
      <div class="table-heading">
        <div>
          <h2 id="table-title">记录列表</h2>
          <p v-if="result">
            共 {{ total }} 条 · 每页 {{ result.pageSize }} 条 · 第 {{ page }} / {{ pageCount }} 页
          </p>
          <p v-else>只读记录，内容来自服务端审计接口。</p>
        </div>
        <span class="append-only"><AppIcon name="lock" />只读 · 只追加</span>
      </div>

      <div v-if="loading" class="table-state loading-state" role="status" aria-live="polite">
        <span class="sr-only">审计日志加载中</span>
        <div v-for="index in 6" :key="index" class="skeleton-row" aria-hidden="true">
          <i /><i /><i /><i /><i /><i />
        </div>
      </div>
      <div v-else-if="loadError" class="table-state error-state" role="alert">
        <AppIcon name="alert" />
        <strong>{{ loadError }}</strong>
        <button class="secondary" type="button" @click="retry">重试</button>
      </div>
      <div v-else-if="result && result.items.length === 0" class="table-state empty-state">
        <AppIcon name="document" />
        <strong>{{ activeFilter ? '没有符合条件的审计记录' : '暂无审计记录' }}</strong>
        <p>
          {{ activeFilter ? '调整时间范围或筛选条件后重试。' : '系统产生关键操作后，会自动记录在这里。' }}
        </p>
        <button v-if="activeFilter" class="secondary" type="button" @click="resetFilters">重置筛选</button>
      </div>
      <template v-else-if="result">
        <div class="table-wrap" role="region" tabindex="0" aria-label="审计日志表格">
          <table>
            <caption class="sr-only">
              审计日志记录
            </caption>
            <colgroup>
              <col class="col-time" />
              <col class="col-actor" />
              <col class="col-action" />
              <col class="col-target" />
              <col class="col-summary" />
              <col class="col-result" />
              <col class="col-request" />
            </colgroup>
            <thead>
              <tr>
                <th scope="col">时间</th>
                <th scope="col">操作人</th>
                <th scope="col">操作类型</th>
                <th scope="col">目标 / 编号</th>
                <th scope="col">摘要</th>
                <th scope="col">结果</th>
                <th scope="col">请求 ID</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="item in result.items"
                :key="item.id"
                class="audit-row"
                data-testid="audit-row"
                tabindex="0"
                :aria-label="`查看审计记录 ${item.id}`"
                @click="showDetails(item)"
                @keydown.enter.self.prevent="showDetails(item)"
                @keydown.space.self.prevent="showDetails(item)"
              >
                <td class="time-cell">{{ formatDateTime(item.occurredAt) }}</td>
                <td>{{ item.actorName || '系统' }}</td>
                <td :title="item.actionType">{{ actionLabel(item.actionType) }}</td>
                <td class="target-cell" :title="targetText(item)">{{ targetText(item) }}</td>
                <td class="summary-cell" :title="item.summary">{{ item.summary }}</td>
                <td>
                  <span class="result-tag" :class="`tone-${resultTone(item.result)}`">{{
                    resultLabel(item.result)
                  }}</span>
                </td>
                <td class="request-cell">
                  <template v-if="item.requestId">
                    <code :title="item.requestId">{{ item.requestId }}</code>
                    <button
                      class="copy-button"
                      type="button"
                      :aria-label="`复制请求 ID ${item.requestId}`"
                      title="复制请求 ID"
                      @click.stop="copyRequestId(item.requestId)"
                    >
                      <span aria-hidden="true">⧉</span>
                    </button>
                  </template>
                  <span v-else>—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <footer class="pagination" aria-label="审计日志分页">
          <p>共 {{ total }} 条 · 每页 {{ result.pageSize }} 条 · 第 {{ page }} / {{ pageCount }} 页</p>
          <div class="pagination-controls">
            <label class="page-size">
              <span>每页</span>
              <select v-model.number="pageSize" aria-label="每页条数" @change="changePageSize">
                <option v-for="option in PAGE_SIZE_OPTIONS" :key="option" :value="option">
                  {{ option }}
                </option>
              </select>
            </label>
            <button
              class="page-button"
              type="button"
              :disabled="page <= 1 || loading"
              aria-label="上一页"
              @click="goPage(page - 1)"
            >
              ‹
            </button>
            <template v-for="(item, index) in pageItems" :key="`${item}-${index}`">
              <span v-if="item === 'ellipsis'" class="ellipsis" aria-hidden="true">…</span>
              <button
                v-else
                class="page-button"
                :class="{ current: item === page }"
                type="button"
                :aria-current="item === page ? 'page' : undefined"
                :aria-label="`第 ${item} 页`"
                :disabled="loading"
                @click="goPage(item)"
              >
                {{ item }}
              </button>
            </template>
            <button
              class="page-button"
              type="button"
              :disabled="page >= pageCount || loading"
              aria-label="下一页"
              @click="goPage(page + 1)"
            >
              ›
            </button>
          </div>
        </footer>
      </template>
    </section>

    <p class="security-footnote">
      审计记录只追加、不可修改或删除；业务内容仅保存编号与脱敏摘要，不保存完整消息正文、API Key 或提示词原文。
    </p>

    <div v-if="notice" class="notice" :class="`notice-${noticeKind}`" role="status" aria-live="polite">
      {{ notice }}
    </div>

    <dialog
      v-if="selected"
      class="detail-dialog"
      ref="dialog"
      aria-modal="true"
      aria-labelledby="detail-title"
      @cancel.prevent="closeDetails"
      @click.self="closeDetails"
    >
      <header class="dialog-header">
        <div>
          <h2 id="detail-title">审计记录详情</h2>
          <p>此记录仅供查阅。</p>
        </div>
        <button class="icon-button" type="button" aria-label="关闭详情" @click="closeDetails">×</button>
      </header>
      <div class="dialog-body">
        <dl class="detail-list">
          <div v-for="row in detailRows" :key="row.label">
            <dt>{{ row.label }}</dt>
            <dd :class="{ 'detail-code': row.label === '记录编号' || row.label === '请求 ID' }">
              {{ row.value }}
            </dd>
          </div>
        </dl>
        <section v-if="safeDetailRows.length" class="safe-detail" aria-labelledby="safe-detail-title">
          <h3 id="safe-detail-title">结构化详情</h3>
          <dl class="detail-list compact-detail">
            <div v-for="row in safeDetailRows" :key="row.label">
              <dt>{{ row.label }}</dt>
              <dd>{{ row.value }}</dd>
            </div>
          </dl>
        </section>
      </div>
    </dialog>
  </section>
</template>

<style scoped>
.audit-view {
  min-width: 0;
  padding: var(--space-12) 0 var(--space-28);
}
.page-head {
  min-height: var(--layout-page-head-min-height);
  padding: var(--space-2) 0 var(--space-12);
}
.page-head h1 {
  font-size: var(--font-size-20);
  line-height: var(--font-line-height-snug);
}
.page-head p,
.card-title-row p,
.table-heading p {
  margin-top: var(--space-4);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-relaxed);
}
.filter-card,
.table-card {
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-semantic-card);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-xs);
}
.filter-card {
  padding: var(--space-14) var(--space-18) var(--space-16);
}
.card-title-row,
.table-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-12);
}
.card-title-row {
  margin-bottom: var(--space-12);
}
.card-title-row h2,
.table-heading h2 {
  font-size: var(--font-size-15);
  line-height: var(--font-line-height-snug);
}
.card-title-row > svg {
  width: 18px;
  height: 18px;
  color: var(--color-text-tertiary);
}
.filter-grid {
  display: grid;
  grid-template-columns: minmax(220px, 1.4fr) repeat(3, minmax(150px, 1fr));
  gap: var(--space-12);
  align-items: start;
}
.field {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: var(--space-6);
}
.field-label {
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
  font-weight: var(--font-weight-medium);
}
.field input,
.field select,
.date-range input {
  width: 100%;
  min-width: 0;
  height: var(--size-control-md);
  padding: 0 var(--space-10);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-sm);
  background: var(--color-bg-input);
  font-size: var(--font-size-13);
}
.field select {
  padding-right: var(--space-24);
}
.search-input {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: var(--space-6);
  height: var(--size-control-md);
  padding-left: var(--space-10);
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-sm);
  background: var(--color-bg-input);
}
.search-input:focus-within {
  border-color: var(--color-border-focus);
  box-shadow: 0 0 0 var(--size-focus-ring) var(--color-focus-ring);
}
.search-input svg {
  width: 15px;
  height: 15px;
  color: var(--color-text-tertiary);
}
.search-input input {
  height: 100%;
  padding: 0 var(--space-10) 0 0;
  border: 0;
  box-shadow: none;
}
.search-input input:focus {
  box-shadow: none;
}
.date-range {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: center;
  gap: var(--space-6);
}
.date-range > span {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.field-error {
  color: var(--color-status-danger-base);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-relaxed);
}
.filter-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-8);
  margin-top: var(--space-12);
}
.small-button {
  min-height: var(--size-button-sm);
  padding: 0 var(--space-14);
  font-size: var(--font-size-12-5);
}
.ghost-button {
  border: 1px solid transparent;
  color: var(--color-text-secondary);
}
.ghost-button:not(:disabled):hover {
  background: var(--color-bg-hover);
}
.table-card {
  margin-top: var(--space-12);
  overflow: hidden;
}
.table-heading {
  align-items: center;
  padding: var(--space-14) var(--space-18) var(--space-12);
  border-bottom: 1px solid var(--color-border-subtle);
}
.append-only {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
  flex: 0 0 auto;
  padding: 4px 9px;
  border-radius: var(--radius-pill);
  background: var(--tone-muted-bg);
  color: var(--tone-muted-fg);
  font-size: var(--font-size-11-5);
}
.append-only svg {
  width: 14px;
  height: 14px;
}
.table-wrap {
  overflow-x: auto;
}
table {
  width: 100%;
  min-width: 940px;
  border-collapse: collapse;
  table-layout: fixed;
}
.col-time {
  width: 156px;
}
.col-actor {
  width: 110px;
}
.col-action {
  width: 150px;
}
.col-target {
  width: 140px;
}
.col-summary {
  width: auto;
}
.col-result {
  width: 72px;
}
.col-request {
  width: 165px;
}
th,
td {
  padding: 9px 10px;
  border-bottom: 1px solid var(--color-border-subtle);
  text-align: left;
  vertical-align: middle;
}
th {
  position: sticky;
  top: 0;
  z-index: 1;
  background: var(--color-bg-table-head);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-11-5);
  font-weight: var(--font-weight-semibold);
  white-space: nowrap;
}
td {
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
.audit-row {
  cursor: pointer;
}
.audit-row:hover,
.audit-row:focus-visible {
  background: var(--color-bg-hover-row);
  outline: none;
}
.time-cell,
.request-cell code {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-11-5);
  white-space: nowrap;
}
.target-cell,
.summary-cell {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.summary-cell {
  max-width: 320px;
}
.result-tag {
  display: inline-flex;
  min-height: var(--size-tag-height);
  align-items: center;
  padding: 0 8px;
  border-radius: var(--radius-pill);
  font-size: var(--font-size-11-5);
  font-weight: var(--font-weight-medium);
  white-space: nowrap;
}
.tone-ok {
  background: var(--tone-ok-bg);
  color: var(--tone-ok-fg);
}
.tone-danger {
  background: var(--tone-danger-bg);
  color: var(--tone-danger-fg);
}
.tone-warn {
  background: var(--tone-warn-bg);
  color: var(--tone-warn-fg);
}
.request-cell {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}
.request-cell code {
  min-width: 0;
  overflow: hidden;
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
}
.copy-button,
.icon-button {
  flex: 0 0 auto;
  width: 26px;
  height: 26px;
  color: var(--color-text-tertiary);
}
.copy-button:hover,
.icon-button:hover {
  background: var(--color-bg-hover);
  color: var(--color-text-primary);
}
.table-state {
  min-height: 280px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-8);
  padding: var(--space-24);
  text-align: center;
}
.table-state > svg {
  width: 42px;
  height: 42px;
  padding: 10px;
  border-radius: 50%;
  background: var(--color-brand-primary-soft);
  color: var(--color-brand-primary);
}
.table-state strong {
  font-size: var(--font-size-15);
}
.table-state p {
  max-width: 460px;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-13);
  line-height: var(--font-line-height-relaxed);
}
.error-state {
  min-height: 220px;
  background: var(--color-status-danger-soft);
}
.error-state > svg {
  background: var(--color-status-danger-soft);
  color: var(--color-status-danger-base);
}
.loading-state {
  align-items: stretch;
  min-height: 280px;
  padding: 0;
}
.skeleton-row {
  display: grid;
  grid-template-columns: 1.2fr 0.8fr 1fr 1fr 1.6fr 0.5fr 1fr;
  gap: var(--space-10);
  align-items: center;
  min-height: 46px;
  padding: 0 var(--space-12);
  border-bottom: 1px solid var(--color-border-subtle);
}
.skeleton-row i {
  display: block;
  height: 12px;
  border-radius: var(--radius-xs);
  background: var(--color-bg-skeleton);
}
.skeleton-row i:nth-child(5) {
  width: 80%;
}
.pagination {
  display: flex;
  min-height: 52px;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-12);
  padding: 9px var(--space-14);
  border-top: 1px solid var(--color-border-default);
}
.pagination p {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  white-space: nowrap;
}
.pagination-controls {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-4);
}
.page-size {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
  margin-right: var(--space-6);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.page-size select {
  height: var(--size-pagination-button);
  padding: 0 22px 0 7px;
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-sm);
  background: var(--color-bg-input);
  font-size: var(--font-size-12);
}
.page-button {
  min-width: var(--size-pagination-button);
  height: var(--size-pagination-button);
  padding: 0 6px;
  border: 1px solid transparent;
  color: var(--color-text-secondary);
  font-size: var(--font-size-12-5);
}
.page-button:not(:disabled):hover {
  border-color: var(--color-border-default);
  background: var(--color-bg-hover);
}
.page-button.current {
  background: var(--color-brand-primary);
  color: var(--color-brand-on-primary);
  font-weight: var(--font-weight-semibold);
}
.ellipsis {
  min-width: 20px;
  color: var(--color-text-tertiary);
  text-align: center;
}
.security-footnote {
  margin: var(--space-10) 2px 0;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
  line-height: var(--font-line-height-relaxed);
}
.notice {
  position: fixed;
  z-index: var(--z-index-toast);
  right: 50%;
  bottom: 30px;
  max-width: min(560px, 90vw);
  padding: 9px 18px;
  border-radius: var(--radius-pill);
  background: #1d283a;
  color: var(--color-text-inverse);
  box-shadow: var(--shadow-toast);
  font-size: var(--font-size-13);
  transform: translateX(50%);
}
.notice-error {
  background: var(--color-status-danger-solid);
}
.detail-dialog::backdrop {
  background: var(--color-overlay-mask);
}
.detail-dialog {
  padding: 0;
  color: inherit;
  width: min(var(--size-modal-md), 100%);
  max-height: min(86dvh, 760px);
  overflow: hidden;
  border: 1px solid var(--color-border-default);
  border-radius: var(--radius-semantic-modal);
  background: var(--color-bg-card);
  box-shadow: var(--shadow-modal);
}
.dialog-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-12);
  padding: var(--space-14) var(--space-18);
  border-bottom: 1px solid var(--color-border-default);
}
.dialog-header h2 {
  font-size: var(--font-size-16);
}
.dialog-header p {
  margin-top: var(--space-4);
  color: var(--color-text-tertiary);
  font-size: var(--font-size-12);
}
.icon-button {
  font-size: 22px;
  line-height: 1;
}
.dialog-body {
  max-height: calc(min(86dvh, 760px) - 72px);
  overflow-y: auto;
  padding: var(--space-16) var(--space-18);
}
.detail-list {
  display: grid;
  grid-template-columns: minmax(110px, 0.35fr) minmax(0, 1fr);
  margin: 0;
}
.detail-list > div {
  display: contents;
}
.detail-list dt,
.detail-list dd {
  padding: 9px 0;
  border-bottom: 1px solid var(--color-border-subtle);
  font-size: var(--font-size-13);
  line-height: var(--font-line-height-relaxed);
}
.detail-list dt {
  color: var(--color-text-tertiary);
}
.detail-list dd {
  min-width: 0;
  margin: 0;
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
}
.detail-code {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-12) !important;
}
.safe-detail {
  margin-top: var(--space-16);
}
.safe-detail h3 {
  margin-bottom: var(--space-6);
  color: var(--color-text-secondary);
  font-size: var(--font-size-13-5);
}
.compact-detail dt,
.compact-detail dd {
  padding: 6px 0;
  font-size: var(--font-size-12-5);
}
.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  padding: 0;
  border: 0;
  margin: -1px;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
}
@media (max-width: 1340px) {
  table {
    min-width: 660px;
  }
  th,
  td {
    padding-inline: 6px;
    overflow-wrap: anywhere;
  }
  .col-time {
    width: 93px;
  }
  .time-cell {
    white-space: normal;
  }
  .col-actor {
    width: 82px;
  }
  .col-action {
    width: 98px;
  }
  .col-target {
    width: 104px;
  }
  .col-result {
    width: 58px;
  }
  .col-request {
    width: 110px;
  }
  .pagination {
    flex-wrap: wrap;
  }
  .pagination-controls {
    flex-wrap: wrap;
  }
  .filter-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 640px) {
  .audit-view {
    padding-top: var(--space-8);
  }
  .filter-grid {
    grid-template-columns: 1fr;
  }
  .filter-actions {
    justify-content: stretch;
  }
  .filter-actions button {
    flex: 1;
  }
  .table-heading {
    align-items: flex-start;
    flex-direction: column;
  }
  .pagination {
    align-items: flex-start;
    flex-direction: column;
  }
  .pagination-controls {
    width: 100%;
    justify-content: flex-start;
    flex-wrap: wrap;
  }
}
</style>
