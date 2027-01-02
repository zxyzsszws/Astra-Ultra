<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { api } from '../api/client'
import { agentApi } from '../api/agent'
import { useAuth } from '../stores/auth'
import { conversationName } from '../utils/conversationName'
import type { ContextChip } from '../composables/agentEntry'

type Kind = ContextChip['type']
const props = withDefaults(defineProps<{
  initialType: Kind
  only?: boolean
  selected: Pick<ContextChip, 'type' | 'id'>[]
  limit?: number
  summary?: boolean
  required?: boolean
}>(), { limit: 20 })
const emit = defineEmits<{
  select: [chip: ContextChip]
  remove: [chip: ContextChip]
  close: []
  confirm: [range: string]
}>()
const names = { EVENT: '事件', QUESTION: '问题', CONVERSATION: '会话', MESSAGE: '消息' }
const kinds = Object.keys(names) as Kind[]
const auth = useAuth()
const modal = ref<HTMLDialogElement>()
const kind = ref(props.initialType)
const search = ref('')
const page = ref(1)
const revision = ref(0)
const items = ref<ContextChip[]>([])
const more = ref(false)
const busy = ref(false)
const feedback = ref('')
const failed = ref(false)
const range = ref('今天')
const date = ref('')
const requiredType = computed(() => props.summary && range.value === '指定消息' ? 'MESSAGE' : props.initialType)
const canConfirm = computed(() => !props.required || (
  (!props.summary || range.value !== '指定日期' || !!date.value) &&
  props.selected.some(x => x.type === requiredType.value)
))
function isSelected(chip: ContextChip) {
  return props.selected.some(x => x.id === chip.id && x.type === chip.type)
}
function toggle(chip: ContextChip) {
  feedback.value = ''
  if (isSelected(chip)) emit('remove', chip)
  else if (props.only && props.limit === 1) emit('select', chip)
  else if (props.selected.length >= props.limit) feedback.value = '最多选择 ' + props.limit + ' 个对象，请先移除一个。'
  else emit('select', chip)
}
watch(requiredType, value => { kind.value = value })
watch(kind, () => { search.value = '' })
watch([kind,search], () => { page.value = 1 })
watch([kind, search, page, revision, () => auth.token], ([type, q, p], _, invalidate) => {
  const controller = new AbortController()
  const { signal } = controller
  items.value = []
  busy.value = true
  failed.value = more.value = false
  feedback.value = ''
  const timer = setTimeout(async () => {
    const params = { q: q.trim() || undefined, page: p, pageSize: 10 }
    try {
      if (type === 'CONVERSATION') {
        const result = await api.conversations(auth.token, params, signal)
        if (signal.aborted) return
        items.value = result.items.map(room => ({type, id: room.id, label: '会话 · ' + conversationName(room)}))
        more.value = result.total > p * result.pageSize
      } else {
        const result = type === 'MESSAGE' ? await agentApi.candidates(auth.token, params, signal)
          : await agentApi.workbenchCandidates(auth.token, { ...params, type }, signal)
        if (signal.aborted) return
        items.value = result.items.filter(x => x.type === type).map(x => ({
          type, id: x.id, label: [names[type] + ' ' + x.code, x.conversationName, x.senderName, x.label].filter(Boolean).join(' · '),
        }))
        more.value = result.total > p * result.pageSize
      }
    } catch {
      if (!signal.aborted) failed.value = true
    } finally {
      if (!signal.aborted) busy.value = false
    }
  }, q ? 220 : 0)
  invalidate(() => { clearTimeout(timer); controller.abort() })
}, { immediate: true })
function finish() {
  if (props.required) emit('confirm', range.value === '指定日期' ? date.value : range.value)
  else emit('close')
}
onMounted(() => modal.value?.showModal?.())
</script>

<template>
  <dialog ref="modal" class="object-picker" aria-label="选择上下文" @cancel.prevent="emit('close')">
    <header><strong>选择{{ only ? names[kind] : '上下文' }}</strong><button type="button" aria-label="关闭上下文选择" @click="emit('close')">×</button></header>
    <section v-if="summary">
      <label>摘要范围
        <select v-model="range">
          <option v-for="label in ['今天','昨天','近 7 天','近 30 天','指定日期','指定消息','整个会话']" :key="label">{{ label }}</option>
        </select>
      </label>
      <input v-if="range === '指定日期'" v-model="date" aria-label="摘要日期" type="date" />
    </section>
    <nav v-if="!only" aria-label="引用类型">
      <button v-for="type in kinds" :key="type" type="button" :aria-pressed="kind === type" @click="kind = type">{{ names[type] }}</button>
    </nav>
    <input v-model="search" autofocus type="search" aria-label="搜索上下文" :placeholder="'搜索可见的' + names[kind]" />
    <div class="choices">
      <p v-if="busy" role="status">正在加载…</p>
      <p v-else-if="failed" role="alert">候选加载失败 <button type="button" @click="revision++">重新加载</button></p>
      <p v-else-if="!items.length">没有可见的{{ names[kind] }}</p>
      <button v-for="item in items" :key="item.id" type="button" :aria-pressed="isSelected(item)" @click="toggle(item)">
        <span>{{ item.label }}</span><span aria-hidden="true">{{ isSelected(item) ? '✓' : '＋' }}</span>
      </button>
    </div>
    <div class="pages">
      <button type="button" :disabled="busy || page === 1" @click="page--">上一页</button>
      <span>第 {{ page }} 页</span>
      <button type="button" :disabled="busy || !more" @click="page++">下一页</button>
    </div>
    <p v-if="feedback" role="alert">{{ feedback }}</p>
    <footer><span>已选 {{ selected.length }} / {{ limit }}</span>
      <button type="button" class="primary" :disabled="!canConfirm" @click="finish">{{ required ? '确认提问' : '完成选择' }}</button>
    </footer>
  </dialog>
</template>

<style scoped>
.object-picker { width:min(480px,94vw); max-height:86dvh; border:1px solid var(--color-border-default); border-radius:16px; background:var(--color-bg-card); color:inherit; padding:20px; }
.object-picker[open] { display:flex; flex-direction:column; gap:12px; }
.object-picker::backdrop {background:rgb(15 23 42 / 25%)}
header,nav,footer,section,.pages,.choices>button {display:flex;align-items:center;justify-content:space-between;gap:6px}
section {flex-wrap:wrap}
input,select {min-width:0; padding:8px; border:1px solid var(--color-border-strong);border-radius:8px;background:var(--color-bg-input);font:inherit;color:inherit}
select {margin-left:8px}
button {padding:7px 12px;border-radius:8px}
nav button {flex:1;padding:7px 0}
button[aria-pressed=true],button:not(.primary):not(:disabled):hover {background:var(--color-bg-selected);color:var(--color-brand-primary)}
.choices {overflow:auto;min-height:72px;max-height:40dvh}
.choices>button {text-align:left;width:100%;overflow-wrap:anywhere;padding:11px 10px}
.pages,footer,p {font-size:var(--font-size-13);color:var(--color-text-secondary)}
.pages {justify-content:center;gap:12px}
header strong {font-size:var(--font-size-16)}
header button {font-size:var(--font-size-20)}
</style>
