<script setup lang="ts">
const icons = {
  plus: 'M5 12h14M12 5v14',
  close: 'M6 6l12 12M6 18 18 6',
  pin: 'M8 3h8l-1 7 3 4H6l3-4zM12 14v7',
  split: 'M3 4h18v16H3zM13 4v16',
  collapse: 'M3 4h18v16H3zM15 4v16M8 9l3 3-3 3',
  expand: 'M3 4h18v16H3zM15 4v16M10 9l-3 3 3 3',
  puzzle: 'M3 4h6a3 3 0 1 1 6 0h5v6a3 3 0 1 0 0 6v5h-6a3 3 0 1 0-6 0H3v-6a3 3 0 1 0 0-6Z',
  cpu: 'M5 5h14v14H5ZM9 9h6v6H9ZM9 2v3m6-3v3m-6 14v3m6-3v3M2 9h3m-3 6h3m14-6h3m-3 6h3',
  document: 'M5 3h10l4 4v14H5ZM14 3v5h5M9 12h6m-6 4h6',
  spark:
    'M10 3C10.8 9.1 12.9 11.2 19 12C12.9 12.8 10.8 14.9 10 21C9.2 14.9 7.1 12.8 1 12C7.1 11.2 9.2 9.1 10 3ZM19 1V7M16 4H22M20 17V21M18 19H22',
  work: 'M3 4h7v7H3zM14 4h7v4h-7zM3 15h7v5H3zM14 12h7v8h-7z',
  messages: 'M8 19l-5 3 1-6a9 9 0 1 1 4 3ZM8 10h8M8 14h5',
  directory:
    'M6 3h13a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1ZM3 7h3M3 12h3M3 17h3M10 9a2.5 2.5 0 1 0 5 0 2.5 2.5 0 1 0-5 0M9 17a3.5 3.5 0 0 1 7 0',
  admin: 'M12 2l8 3v6q0 7-8 11-8-4-8-11V5zM8.5 11.5l2.5 2.5 4.5-5',
  review: 'M3 10a9 9 0 1 1 1 7M3 4v6h6M12 7v5l4 2',
  dashboard: 'M3 3v18h18M8 16v-5M13 16V5M18 16V8',
  chevron: 'M6 9l6 6 6-6',
  logout: 'M10 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h5M9 12h12m-5-5 5 5-5 5',
  eye: 'M2 12q10-16 20 0-10 16-20 0ZM9 12a3 3 0 1 0 6 0 3 3 0 1 0-6 0',
  hidden:
    'M3 3l18 18M9 5a10 10 0 0 1 3-.5q6 0 10 7.5a18 18 0 0 1-3 4M15 19a10 10 0 0 1-3 .5Q6 19.5 2 12q1.5-3 4-5M9 10a3 3 0 0 0 4 5',
  alert: 'M3 12a9 9 0 1 0 18 0 9 9 0 1 0-18 0M12 7.5v5M12 16h.01',
  lock: 'M5 10h14v11H5zM8 10V7a4 4 0 0 1 8 0v3M12 14v3',
  search: 'M3 10a7 7 0 1 0 14 0 7 7 0 1 0-14 0M15 15l6 6',
  arrow: 'M5 12h14m-6-6 6 6-6 6',
  reply: 'M9 10H5m0 0 4-4m-4 4 4 4m0-4h5a5 5 0 0 1 5 5v3',
  refresh: 'M20 10a8 8 0 0 0-14-3L3 10m0-6v6h6m-5 4a8 8 0 0 0 14 3l3-3m0 6v-6h-6',
}
defineProps<{ name: keyof typeof icons }>()
</script>

<template>
  <svg
    viewBox="0 0 24 24"
    width="20"
    height="20"
    fill="none"
    stroke="currentColor"
    stroke-width="1.7"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <path :d="icons[name]" />
  </svg>
</template>
