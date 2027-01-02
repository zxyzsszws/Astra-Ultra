<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, provide, ref, shallowReactive, watch } from 'vue'
import { routeLocationKey, useRouter, type RouteLocationNormalizedLoaded } from 'vue-router'
import { readState, writeState } from '../stores/sessionState'

const props = defineProps<{ path: string; pageKey: string; active: boolean }>()
defineEmits<{ logout: [] }>()
const router = useRouter()
// Each cached page watches its own route, including while another event is open.
const location = computed(() => router.resolve(props.path) as RouteLocationNormalizedLoaded)
const local = {} as RouteLocationNormalizedLoaded
for (const key of Object.keys(location.value) as (keyof RouteLocationNormalizedLoaded)[]) {
  Object.defineProperty(local, key, { enumerable: true, get: () => location.value[key] })
}
provide(routeLocationKey, shallowReactive(local))
const container = ref<HTMLElement>()
const scrollKey = 'scroll:' + props.pageKey
const scrollAreas = ['.item-list', '.directory-main', '.rows'] as const
let lastFocus: HTMLElement | null = null
let observer: MutationObserver | undefined
let timeout: ReturnType<typeof setTimeout>
function stopRestore() {
  observer?.disconnect()
  clearTimeout(timeout)
}
function record(event: Event) {
  const node = event.target
  if (!props.active || !(node instanceof HTMLElement)) return
  const area = scrollAreas.find(selector => node.matches(selector))
  if (node !== container.value && !area) return
  // A cleared permission/loading snapshot can temporarily shrink the scroller.
  if (!node.clientHeight || node.scrollHeight <= node.clientHeight) return
  writeState(area ? scrollKey + ':' + area : scrollKey, node.scrollTop)
}
function rememberFocus(event: FocusEvent) {
  if (event.target instanceof HTMLElement) lastFocus = event.target
}
watch(() => props.active, async active => {
  stopRestore()
  if (!active) return
  await nextTick()
  const pane = container.value
  if (!pane || !props.active) return
  const pending = new Map<string, number>()
  for (const selector of ['', ...scrollAreas]) {
    const offset = readState<number>(selector ? scrollKey + ':' + selector : scrollKey, 0)
    if (Number.isFinite(offset) && offset > 0) pending.set(selector, offset)
  }
  function restore() {
    if (!pane || !props.active) return
    for (const [selector, offset] of pending) {
      const node = selector ? pane.querySelector<HTMLElement>(selector) : pane
      if (!node || node.scrollHeight <= node.clientHeight || pane.querySelector('[aria-busy="true"]')) continue
      node.scrollTop = offset
      pending.delete(selector)
    }
    if (!pending.size) stopRestore()
  }
  if (pending.size) {
    observer = new MutationObserver(restore)
    observer.observe(pane, { childList: true, subtree: true, attributes: true, attributeFilter: ['aria-busy'] })
    timeout = setTimeout(stopRestore, 8000)
    restore()
  }
  if (lastFocus?.isConnected && document.activeElement === document.body) lastFocus.focus({ preventScroll: true })
}, { immediate: true })
onBeforeUnmount(stopRestore)
</script>
<template>
  <section v-show="active" :id="'pane-' + pageKey" ref="container" class="pane"
    role="tabpanel" :aria-labelledby="'tab-' + pageKey" @scroll.capture="record" @focusin="rememberFocus" @wheel.passive="stopRestore" @touchstart.passive="stopRestore">
    <RouterView v-slot="{ Component }" :route="location">
      <KeepAlive>
        <component :is="Component" v-if="active || pageKey === 'messages'" :key="pageKey" @logout="$emit('logout')" />
      </KeepAlive>
    </RouterView>
  </section>
</template>
<style scoped>
.pane { height:100%; min-width:0; min-height:0; overflow:auto; overscroll-behavior:contain }
</style>
