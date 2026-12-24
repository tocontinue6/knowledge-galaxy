<script setup lang="ts">
import { computed } from 'vue'

/** 线性图标集：不引入额外依赖，统一 24×24 描边风格 */
type IconName =
  | 'dashboard'
  | 'projects'
  | 'literature'
  | 'knowledge'
  | 'graph'
  | 'insight'
  | 'assistant'
  | 'groups'
  | 'tasks'
  | 'explore'
  | 'notification'
  | 'settings'
  | 'research'
  | 'export'
  | 'share'
  | 'plus'
  | 'spark'
  | 'arrow'
  | 'report'
  | 'import'
  | 'path'
  | 'check'
  | 'clock'
  | 'edit'
  | 'more'
  | 'flag'
  | 'trash'
  | 'workflow'

const props = defineProps<{ name: IconName; size?: number }>()

const PATHS: Record<IconName, string[]> = {
  dashboard: ['M4 4h7v7H4z', 'M13 4h7v4h-7z', 'M13 10h7v10h-7z', 'M4 13h7v7H4z'],
  projects: ['M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z'],
  literature: ['M4 5.5A2.5 2.5 0 0 1 6.5 3H20v16H6.5A2.5 2.5 0 0 0 4 21.5z', 'M8 7h8', 'M8 11h6'],
  knowledge: ['M12 3 3 7l9 4 9-4z', 'M3 12l9 4 9-4', 'M3 17l9 4 9-4'],
  graph: ['M6 5.5a2 2 0 1 0 0.01 0', 'M18 8a2 2 0 1 0 0.01 0', 'M9 18a2 2 0 1 0 0.01 0', 'M7.6 7.2 16.4 9.6', 'M7.4 16.6 17 10', 'M12 16.4l4.6-6.4'],
  insight: ['M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z', 'M12 7v5l3 2'],
  assistant: ['M4 5h16v11H9l-5 4z', 'M8 9h8', 'M8 12h5'],
  groups: ['M9 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6z', 'M3 20a6 6 0 0 1 12 0', 'M16 5.5a3 3 0 0 1 0 5.8', 'M17.5 14.5A5.5 5.5 0 0 1 21 20'],
  tasks: ['M4 4h16v16H4z', 'M8 12l2.5 2.5L16 9'],
  explore: ['M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z', 'M3 12h18', 'M12 3c2.5 2.6 2.5 15.4 0 18', 'M12 3c-2.5 2.6-2.5 15.4 0 18'],
  notification: ['M6 9a6 6 0 1 1 12 0c0 5 2 6 2 6H4s2-1 2-6z', 'M10 20a2 2 0 0 0 4 0'],
  settings: ['M4 7h10', 'M18 7h2', 'M4 17h2', 'M10 17h10', 'M14 5v4', 'M6 15v4'],
  research: ['M9 3h6', 'M10 3v6l-5 8a2 2 0 0 0 1.7 3h10.6a2 2 0 0 0 1.7-3l-5-8V3', 'M7.5 14h9'],
  export: ['M12 3v11', 'M8 10l4 4 4-4', 'M4 17v3h16v-3'],
  share: ['M8 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6z', 'M17 20a3 3 0 1 0 0-6 3 3 0 0 0 0 6z', 'M17 8a3 3 0 1 0 0-6 3 3 0 0 0 0 6z', 'M10.6 9.6l4 2.2', 'M10.6 12.4l4-2.2'],
  plus: ['M12 5v14', 'M5 12h14'],
  spark: ['M12 3v4', 'M12 17v4', 'M3 12h4', 'M17 12h4', 'M6.3 6.3l2.8 2.8', 'M14.9 14.9l2.8 2.8', 'M6.3 17.7l2.8-2.8', 'M14.9 9.1l2.8-2.8'],
  arrow: ['M5 12h14', 'M13 6l6 6-6 6'],
  report: ['M6 3h9l4 4v14H6z', 'M15 3v4h4', 'M9 12h7', 'M9 16h7', 'M9 8h2'],
  import: ['M12 3v11', 'M8 10l4 4 4-4', 'M4 17v4h16v-4'],
  path: ['M6 19a2 2 0 1 0 0-4 2 2 0 0 0 0 4z', 'M18 9a2 2 0 1 0 0-4 2 2 0 0 0 0 4z', 'M8 17c4-2 2-6 8-6'],
  check: ['M5 12.5l4.5 4.5L19 7.5'],
  clock: ['M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z', 'M12 7.5V12l3 2'],
  edit: ['M4 20h4L19 9a2.1 2.1 0 0 0-3-3L5 17z', 'M14.5 5.5l3 3'],
  more: ['M5 12h.01', 'M12 12h.01', 'M19 12h.01'],
  flag: ['M12 4l9 16H3z', 'M12 10v4', 'M12 17h.01'],
  trash: ['M4 7h16', 'M9 7V5h6v2', 'M6 7l1 13h10l1-13', 'M10 11v6', 'M14 11v6'],
  workflow: ['M3 4h7v7H3z', 'M14 13h7v7h-7z', 'M7 11v4a2 2 0 0 0 2 2h5'],
}

const paths = computed(() => PATHS[props.name] ?? [])
const dimension = computed(() => props.size ?? 18)
</script>

<template>
  <svg
    class="nav-icon"
    :width="dimension"
    :height="dimension"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.6"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <path v-for="(d, index) in paths" :key="index" :d="d" />
  </svg>
</template>

<style scoped>
.nav-icon {
  flex-shrink: 0;
  display: block;
}
</style>
