<script setup lang="ts">
import type { GraphViewDefinition, GraphViewKey } from './graphViews'

defineProps<{
  modelValue: GraphViewKey
  views: GraphViewDefinition[]
}>()

const emit = defineEmits<{
  (event: 'update:modelValue', value: GraphViewKey): void
}>()
</script>

<template>
  <nav class="view-tabs" role="tablist" aria-label="知识图谱视图切换">
    <button
      v-for="view in views"
      :key="view.key"
      type="button"
      role="tab"
      class="view-tab"
      :class="{ 'is-active': view.key === modelValue }"
      :aria-selected="view.key === modelValue"
      @click="emit('update:modelValue', view.key)"
    >
      <span class="view-tab-label">{{ view.label }}</span>
      <span class="view-tab-form">{{ view.visualForm }}</span>
    </button>
  </nav>
</template>

<style scoped>
.view-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
  padding: var(--space-1);
  margin-bottom: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.view-tab {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-2) var(--space-4);
  text-align: left;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.view-tab:hover {
  background-color: var(--color-bg-hover);
}

/* 选中态同时使用底色、描边和字重，不只依赖颜色区分 */
.view-tab.is-active {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.view-tab-label {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.view-tab.is-active .view-tab-label {
  font-weight: var(--font-weight-bold);
  color: var(--color-primary-active);
}

.view-tab-form {
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.08em;
  color: var(--color-text-tertiary);
}

.view-tab.is-active .view-tab-form {
  color: var(--color-primary);
}

@media (max-width: 900px) {
  .view-tab {
    padding: var(--space-2) var(--space-3);
  }

  .view-tab-form {
    display: none;
  }
}
</style>
