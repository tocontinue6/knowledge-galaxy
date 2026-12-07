<script setup lang="ts">
import type { OutlineItem } from '@/types/paper'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

interface Props {
  items: OutlineItem[]
  activePage: number
  loading: boolean
  error: string
}

defineProps<Props>()

const emit = defineEmits<{ select: [pageNumber: number]; retry: [] }>()
</script>

<template>
  <section class="outline-panel">
    <h3 class="outline-title">目录</h3>
    <div class="outline-body">
      <LoadingSkeleton v-if="loading" :rows="5" />
      <ErrorState v-else-if="error" :message="error" @retry="emit('retry')" />
      <EmptyState
        v-else-if="items.length === 0"
        title="暂无目录"
        description="该文献未解析出章节标题，可直接使用页码跳转"
      />
      <ul v-else class="outline-list">
        <li v-for="(item, index) in items" :key="`${item.pageNumber}-${index}`">
          <button
            type="button"
            class="outline-item"
            :class="{ 'is-active': item.pageNumber === activePage }"
            @click="emit('select', item.pageNumber)"
          >
            <span class="outline-item-title">{{ item.title }}</span>
            <span class="outline-item-page">第 {{ item.pageNumber }} 页</span>
          </button>
        </li>
      </ul>
    </div>
  </section>
</template>

<style scoped>
.outline-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}

.outline-title {
  margin: 0;
  padding: var(--space-3) var(--space-4);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
  border-bottom: 1px solid var(--color-border);
}

.outline-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: var(--space-2);
}

.outline-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.outline-item {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-1);
  width: 100%;
  padding: var(--space-2) var(--space-3);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.outline-item:hover {
  background-color: var(--color-bg-hover);
}

.outline-item.is-active {
  background-color: var(--color-primary-soft);
}

.outline-item-title {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.outline-item-page {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
