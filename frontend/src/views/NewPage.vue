<script setup lang="ts">
import { computed } from 'vue'
import { pages, useWorkspace } from '../stores/workspace'
import AppIcon from '../components/AppIcon.vue'

const space = useWorkspace()
const choices = computed(() => space.role === 'MANAGER' ? pages : pages.slice(0, 3))
function existing(key: string) {
  return space.tabs.find(t => t.key === key)
}
</script>
<template>
  <section class="chooser">
    <h1>打开一个页面</h1>
    <p>选择在此标签页中查看的内容。</p>
    <RouterLink v-for="page in choices" :key="page.key" :to="existing(page.key)?.path ?? '/' + page.key">
      <AppIcon :name="page.icon" />
      <span><strong>{{ page.title }}</strong><small>{{ page.hint }}</small></span>
      <span class="action">{{ existing(page.key) ? '切换到已打开的标签' : '在此打开' }}</span>
      <AppIcon name="chevron" />
    </RouterLink>
  </section>
</template>
<style scoped>
.chooser { width: min(76%, 650px); margin: clamp(40px, 11vh, 102px) auto; }
h1 { font-size: clamp(23px, 2vw, 28px); letter-spacing: -0.02em; }
p { color: var(--color-text-secondary); margin: 10px 0 40px; font-size: var(--font-size-16); }
a { padding: 22px 0; min-height: 98px; width:100%; display:grid; grid-template-columns: 24px minmax(0,1fr) auto 18px; gap:16px;
    border-radius: 0; border-bottom: 1px solid var(--color-border-default); color: var(--color-text-on-primary-soft); }
a:hover { background: var(--color-bg-hover-row); }
strong,small { display:block; color:var(--color-text-primary); }
strong { font-size:var(--font-size-18) }
small { margin-top:5px; font-size:var(--font-size-14); color:var(--color-text-secondary) }
a svg:first-child {width:24px;height:24px}
a svg:last-child { transform:rotate(-90deg); width:16px }
@container business (max-width: 620px) {
  .chooser { width:calc(100% - 48px) }
  a {gap:10px;grid-template-columns:24px minmax(0,1fr) auto 14px}
  .action {font-size:var(--font-size-12);white-space:nowrap}
  small{font-size:var(--font-size-12)}
}
@container business (max-width: 420px) {
  .chooser {width:calc(100% - 32px)}
  a {grid-template-columns:22px minmax(0,1fr) 16px;column-gap:12px;row-gap:4px}
  .action {grid-row:2;grid-column:2}
  a svg:last-child {grid-column:3;grid-row:1/3}
}
</style>
