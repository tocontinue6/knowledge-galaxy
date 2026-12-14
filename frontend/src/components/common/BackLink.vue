<script setup lang="ts">
/**
 * 详情页通用返回入口：胶囊形幽灵按钮，箭头在悬停时轻微左移。
 * 统一各详情页的返回样式，避免一处链接一处普通按钮。
 */
interface Props {
  /** 返回目标名称，如“返回知识列表” */
  label: string
}

defineProps<Props>()

const emit = defineEmits<{
  click: []
}>()
</script>

<template>
  <button type="button" class="back-link" @click="emit('click')">
    <span class="back-arrow" aria-hidden="true">←</span>
    <span class="back-label">{{ label }}</span>
  </button>
</template>

<style scoped>
.back-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 12px 4px 9px;
  font-family: inherit;
  font-size: 12px;
  letter-spacing: 0.02em;
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: transparent;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

.back-link:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-surface);
  border-color: var(--color-primary-light-5);
  box-shadow: var(--shadow-sm);
}

.back-link:focus-visible {
  outline: 2px solid var(--color-primary-light-5);
  outline-offset: 1px;
}

.back-arrow {
  font-size: 13px;
  line-height: 1;
  transition: transform var(--duration-fast) var(--ease-out);
}

.back-link:hover .back-arrow {
  transform: translateX(-2px);
}
</style>
