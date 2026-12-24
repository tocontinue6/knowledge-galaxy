<script setup lang="ts">
import { useRoute } from 'vue-router'

const route = useRoute()

const tabs = [
  { path: '/settings/account', label: '账户' },
  { path: '/settings/security', label: '安全' },
  { path: '/settings/ai', label: 'AI 与 API 密钥' },
  { path: '/settings/startup', label: '启动体验' },
  { path: '/settings/shortcuts', label: '快捷键' },
  { path: '/settings/data', label: '数据' },
]
</script>

<template>
  <nav class="settings-nav" aria-label="设置导航">
    <RouterLink
      v-for="tab in tabs"
      :key="tab.path"
      :to="tab.path"
      class="settings-tab"
      :class="{ 'is-active': route.path === tab.path }"
    >
      {{ tab.label }}
    </RouterLink>
  </nav>
</template>

<style scoped>
.settings-nav {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: var(--space-1);
  padding: 4px;
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.settings-tab {
  padding: 6px 14px;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  text-decoration: none;
  border-radius: var(--radius-sm);
  transition: background-color 0.15s ease, color 0.15s ease;
}

.settings-tab:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-surface);
}

.settings-tab.is-active {
  font-weight: var(--font-weight-medium, 600);
  color: var(--color-primary);
  background-color: var(--color-bg-surface);
  box-shadow: 0 1px 2px rgb(0 0 0 / 6%);
}
</style>
