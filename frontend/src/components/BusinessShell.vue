<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { components } from '../api/generated'
import { defaultRatio, pages, tabFor, useWorkspace } from '../stores/workspace'
import { dropPrefix, dropState, hasPrefix, storageRisk } from '../stores/sessionState'
import AppIcon from './AppIcon.vue'
import AccountMenu from './AccountMenu.vue'
import TabPage from './TabPage.vue'
import '../styles/business.css'
import '../styles/agent-workspace.css'

defineProps<{ user: components['schemas']['UserProfile'] }>()
defineEmits<{ logout: [] }>()
const AgentPanel = defineAsyncComponent(() => import('./AgentPanel.vue').then(m => m.default))
const space = useWorkspace()
const route = useRoute()
const router = useRouter()
const businessRoute = computed(() => !!tabFor(route.fullPath))
const grid = ref<HTMLDivElement>()
const dragging = ref(false)
const draft = ref('')
const lastKey = ref('')
const roleTab = (key: string) => document.getElementById('tab-' + key)
let noticeTimer: ReturnType<typeof setTimeout>
watch(() => space.notice, text => {
  clearTimeout(noticeTimer)
  if (text) noticeTimer = setTimeout(() => { space.notice = '' }, 4000)
}, { immediate: true })
onUnmounted(() => clearTimeout(noticeTimer))

function setMobile(agent: boolean) {
  space.mobileAgent = agent
  space.save()
}
function collapse() {
  space.collapsed = !space.collapsed
  space.save()
}
function drag(e: PointerEvent) {
  if (!dragging.value || !grid.value) return
  const rect = grid.value.getBoundingClientRect()
  space.resize(Math.round((e.clientX - rect.left) * 100 / rect.width))
}
function grab(e: PointerEvent) {
  if (e.button !== 0) return
  dragging.value = true
  ;(e.currentTarget as HTMLElement).setPointerCapture(e.pointerId)
}
function icon(key: string) {
  return pages.find(p => p.key === key)?.icon ?? (key === 'new' ? 'plus' : 'document')
}
async function select(path: string) {
  await router.push(path)
  await nextTick()
  roleTab(space.active)?.focus({ preventScroll: true })
}
async function close(key: string) {
  if (key === 'messages') return
  const current = space.active === key
  const capturedDraft = key.includes(':') && hasPrefix(key + ':reply:')
  if (!space.close(key)) return
  dropState('scroll:' + key)
  dropPrefix('scroll:' + key + ':')
  if (current) await router.replace(space.tabs.find(t => t.key === space.active)!.path)
  if (capturedDraft) {
    draft.value = key
    lastKey.value = key
  }
  await nextTick()
  roleTab(space.active)?.focus({ preventScroll: true })
}
function discard() {
  if (draft.value) dropPrefix(draft.value + ':reply:')
  draft.value = ''
}
async function reopen() {
  const [type, id] = lastKey.value.split(':')
  draft.value = ''
  await select('/work/' + type + '/' + id)
}
function keys(e: KeyboardEvent, index: number) {
  let target = index
  switch (e.key) {
    case 'ArrowRight': target++; break
    case 'ArrowLeft': target--; break
    case 'Home': target = 0; break
    case 'End': target = space.tabs.length - 1; break
    case 'Delete':
      e.preventDefault()
      void close(space.tabs[index].key)
      return
    default: return
  }
  e.preventDefault()
  const count = space.tabs.length
  void select(space.tabs[(count + target) % count].path)
}
watch(() => route.fullPath, (path, previous) => {
  if (previous && previous !== '/' && path !== previous && (businessRoute.value || route.path === '/403')) {
    space.mobileAgent = false
    space.collapsed = false
    space.save()
  }
  if (space.active === draft.value) draft.value = ''
})
</script>

<template>
  <div ref="grid" class="workspace" :class="{ collapsed: space.collapsed, dragging, 'mobile-agent':space.mobileAgent }"
    :style="{ '--agent-ratio': space.ratio + '%' }">
    <nav class="mobile" aria-label="切换工作区域">
      <button :aria-pressed="space.mobileAgent" @click="setMobile(true)">Agent</button>
      <button :aria-pressed="!space.mobileAgent" @click="setMobile(false)">业务</button>
    </nav>
    <aside class="agent" aria-label="Agent 工作区">
      <div class="panel"><AgentPanel /></div>
      <AccountMenu footer :user="user" @logout="$emit('logout')" />
    </aside>
    <div v-if="!space.collapsed" class="separator" role="separator" tabindex="0" aria-orientation="vertical"
      aria-label="调整双栏宽度" aria-controls="business" :aria-valuenow="space.ratio" aria-valuemin="32" aria-valuemax="56"
      title="拖动调整宽度，双击恢复默认" @pointerdown="grab" @pointermove="drag" @lostpointercapture="dragging = false"
      @dblclick="space.resize(defaultRatio)" @keydown.left.prevent="space.resize(space.ratio-2)"
      @keydown.right.prevent="space.resize(space.ratio+2)" @keydown.home.prevent="space.resize(defaultRatio)" />
    <main id="business" class="business">
      <nav class="bar" aria-label="主导航">
        <div class="tabs" role="tablist" aria-label="业务页面" :class="{ crowded:space.tabs.length > 6 }">
          <div v-for="(tab,i) in space.tabs" :key="tab.key" class="tab" :class="{ selected: businessRoute && tab.key === space.active }">
            <button :id="'tab-' + tab.key" role="tab" :aria-controls="'pane-' + tab.key"
              :aria-label="tab.title" :title="tab.title" :aria-selected="businessRoute && tab.key === space.active"
              :tabindex="tab.key === space.active ? 0 : -1" @click="select(tab.path)" @keydown="keys($event, i)">
              <AppIcon :name="icon(tab.key)" /><span>{{ tab.title }}</span>
              <AppIcon v-if="i === 0" name="pin" class="pinned" />
            </button>
            <button v-if="i" class="close" :aria-label="'关闭' + tab.title" :title="'关闭' + tab.title"
              @click="close(tab.key)"><AppIcon name="close" /></button>
          </div>
        </div>
        <button class="new" aria-label="新建标签页" title="新建标签页" @click="select('/new')"><AppIcon name="plus" /></button>
        <div class="layout-actions">
          <button v-if="space.ratio !== defaultRatio" aria-label="恢复默认比例" title="恢复默认比例" @click="space.resize(defaultRatio)"><AppIcon name="split" /></button>
          <button aria-label="收起右栏" title="收起右栏" @click="collapse"><AppIcon name="collapse" /></button>
        </div>
      </nav>
      <div class="panes">
        <TabPage v-for="tab in space.tabs" :key="tab.key" :page-key="tab.key" :path="tab.path"
          :active="businessRoute && tab.key === space.active" @logout="$emit('logout')" />
        <slot v-if="!businessRoute" />
      </div>
    </main>
    <button v-if="space.collapsed" class="expand" title="展开右栏" aria-label="展开右栏" @click="collapse"><AppIcon name="expand" /></button>
    <div v-if="space.notice" role="status" class="notice">{{ space.notice }}</div>
    <div v-else-if="draft" role="status" class="notice">已保留未发送的草稿
      <button @click="reopen">继续编辑</button><button @click="discard">丢弃草稿</button>
      <button aria-label="关闭提示" @click="draft = ''"><AppIcon name="close" /></button>
    </div>
    <div v-else-if="storageRisk" role="status" class="notice">浏览器存储不可用，刷新可能丢失草稿</div>
  </div>
</template>
<style scoped>
.workspace { display:grid; height:100dvh; grid-template-columns:var(--agent-ratio) minmax(0,1fr); grid-template-rows:minmax(0,1fr); overflow:hidden; position:relative; }
.agent,.business { min-width:0; min-height:0; display:grid }
.agent { grid-template-rows:minmax(0,1fr) 56px; background:var(--color-bg-input-subtle); border-right:1px solid var(--color-border-default); }
.business { grid-template-rows:60px minmax(0,1fr); container:business / inline-size }
.panel,.panes { min-height:0; min-width:0; overflow:hidden; }
.panel {container:agent / inline-size}
.separator {position:absolute; z-index:5; width:9px; left:var(--agent-ratio); transform:translateX(-50%); height:100%; cursor:col-resize; touch-action:none}
.separator:before {content:''; display:block; width:2px; height:100%; margin:auto}
.separator:hover:before,.separator:focus-visible:before,.dragging .separator:before {background:var(--color-brand-primary)}
.dragging {user-select:none}
.bar { min-width:0; display:flex; background:var(--color-bg-page); align-items:flex-end; padding:14px 12px 0; border-bottom:1px solid var(--color-border-default);gap:4px }
.tabs { min-width:0; display:flex; align-self:stretch; gap:3px; margin-bottom:-1px }
.tab {flex:0 1 auto; min-width:0; max-width:204px; display:flex; align-items:center; padding-inline:9px; border-radius:10px 10px 0 0; color:var(--color-text-secondary); border:1px solid transparent;}
.tab:hover {background:var(--color-bg-hover)}
.tab.selected {background:var(--color-bg-canvas);border-color:var(--color-border-default);border-bottom-color:var(--color-bg-canvas);color:var(--color-text-primary); font-weight:600}
.tab [role=tab] {min-width:0; flex:1; padding-inline:6px; gap:7px; height:100%; white-space:nowrap; justify-content:flex-start}
.tab [role=tab] span {overflow:hidden; text-overflow:ellipsis}
.tab svg {width:17px;height:17px}
.selected [role=tab] svg:first-child,.tab:first-child svg:first-child {color:var(--color-text-on-primary-soft)}
.tab .pinned,.close svg {width:14px;height:14px}
.close {width:20px;height:22px;flex-shrink:0}
.layout-actions {margin-left:auto;display:flex;gap:3px}
.bar>button,.layout-actions button,.expand {width:36px;height:36px;flex:none;margin-bottom:4px;color:var(--color-text-secondary)}
.bar button:hover,.expand:hover {background:var(--color-bg-selected)}
.bar [role=tab]:hover{background:transparent}
.bar button:focus-visible {outline-offset:-2px}
.notice,.expand {position:absolute;z-index:var(--z-index-dropdown);background:var(--color-bg-canvas);box-shadow:var(--shadow-pop)}
.expand {right:12px;top:50%}
.notice {top:64px;left:50%;transform:translateX(-50%);padding:10px 16px;border:1px solid var(--color-border-default);border-radius:var(--radius-md);max-width:94%;width:max-content;display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.notice button {color:var(--color-text-link); min-height:28px}
.mobile {display:none}
.crowded .tab {padding-inline:2px}
.crowded .tab svg:not(.close svg) {display:none}
.crowded .tab [role=tab] {padding-inline:3px}
@container business (max-width: 700px) {
  .bar {padding-inline:6px;gap:2px}
  .tab {padding-inline:3px}
  .tabs {gap:1px}
  .tab [role=tab] {gap:3px; padding-inline:3px}
  .tab .pinned {display:none}
  .tabs:has(:nth-child(5)) .tab [role=tab] svg {display:none}
  .tabs:has(:nth-child(7)) .tab:not(.selected) .close {display:none}
  .tabs:has(:nth-child(7)) .tab {flex:1 1 0; min-width:0}
}
@container business (max-width: 460px) {
  .tabs:has(> :nth-child(4)) .tab [role=tab] svg {display:none}
  .tabs:has(> :nth-child(4)):not(:has(> :nth-child(5))) {flex:1}
  .tabs:has(> :nth-child(4)):not(:has(> :nth-child(5))) .tab:not(:first-child) {flex:1 1 0}
}
@media(min-width:1024px) {
  .collapsed {grid-template-columns:100%}
  .collapsed .business {display:none}
}
@media(max-width:1023px) {
  .workspace {grid-template-columns:100%;grid-template-rows:44px minmax(0,1fr)}
  .separator,.expand,.layout-actions,.agent,.mobile-agent .business {display:none}
  .mobile {display:flex;justify-content:center;gap:6px;border-bottom:1px solid var(--color-border-default);padding:5px}
  .mobile button {padding-inline:22px;color:var(--color-text-secondary)}
  .mobile [aria-pressed=true] {color:var(--color-text-link);background:var(--color-bg-selected-soft);font-weight:600}
  .mobile-agent .agent {display:grid}
  .business {grid-template-rows:48px minmax(0,1fr)}
  .bar {padding-top:6px}
}
</style>
