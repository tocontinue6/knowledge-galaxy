<script setup lang="ts">
import { computed } from 'vue'
import type { OutlineItem } from '@/types/paper'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

/**
 * 阅读器目录：按标题层级缩进，滚动阅读时以"当前章节"高亮，
 * 点击任意条目滚动定位到对应页。
 */
interface Props {
  items: OutlineItem[]
  activePage: number
  loading: boolean
  error: string
}

const props = defineProps<Props>()

const emit = defineEmits<{ select: [pageNumber: number]; retry: [] }>()

/** 当前页所属章节：最后一个起始页不晚于当前页的条目 */
const activeIndex = computed(() => {
  let index = -1
  props.items.forEach((item, position) => {
    if (item.pageNumber <= props.activePage) {
      index = position
    }
  })
  return index
})

function levelOf(item: OutlineItem): number {
  return Math.min(Math.max(item.level || 1, 1), 3)
}
</script>

<template>
  <section class="outline-panel">
    <header class="outline-head">
      <span class="outline-title">目录</span>
      <span v-if="items.length" class="outline-count">{{ items.length }}</span>
    </header>
    <div class="outline-body">
      <LoadingSkeleton v-if="loading" :rows="6" />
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
            :class="[`level-${levelOf(item)}`, { 'is-active': index === activeIndex }]"
            :title="item.title"
            @click="emit('select', item.pageNumber)"
          >
            <span class="outline-item-title">{{ item.title }}</span>
            <span class="outline-item-page">{{ item.pageNumber }}</span>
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

.outline-head {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-4) var(--space-2);
}

.outline-title {
  font-family: var(--font-family-mono, monospace);
  font-size: 10px;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.18em;
  color: #99917f;
  text-transform: uppercase;
}

.outline-count {
  font-family: var(--font-family-mono, monospace);
  font-size: 10px;
  color: #b9b3a6;
}

.outline-body {
  flex: 1;
  min-height: 0;
  padding: 0 var(--space-2) var(--space-4);
  overflow: auto;
}

.outline-list {
  position: relative;
  margin: 0;
  padding: 0 0 0 10px;
  list-style: none;
}

/* 目录竖线：贯穿条目左侧，层级缩进都挂在这条线上 */
.outline-list::before {
  content: '';
  position: absolute;
  top: 6px;
  bottom: 6px;
  left: 10px;
  width: 1px;
  background-color: rgba(28, 32, 38, 0.1);
}

.outline-item {
  position: relative;
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
  width: 100%;
  padding: 5px 8px;
  margin-bottom: 1px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: transparent;
  border: none;
  border-radius: 5px;
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.outline-item::before {
  content: '';
  position: absolute;
  top: 50%;
  left: -1px;
  width: 1px;
  height: 0;
  background-color: #2b2a26;
  transition: height var(--duration-fast) var(--ease-standard);
  transform: translateY(-50%);
}

.outline-item:hover {
  background-color: rgba(28, 32, 38, 0.045);
}

.outline-item.is-active {
  background-color: rgba(28, 32, 38, 0.06);
}

.outline-item.is-active::before {
  height: 16px;
}

.outline-item-title {
  line-height: 1.45;
  color: #5f584a;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.outline-item-page {
  flex: none;
  font-family: var(--font-family-mono, monospace);
  font-size: 10px;
  color: #b3ac9d;
}

/* 三级层级：字号、字重与缩进逐级递减，形成明显的目录层次 */
.outline-item.level-1 {
  padding-left: 8px;
}

.outline-item.level-1 .outline-item-title {
  font-size: 13px;
  font-weight: var(--font-weight-medium);
  color: #2b2a26;
}

.outline-item.level-1.is-active .outline-item-title {
  color: #14130f;
}

.outline-item.level-2 {
  padding-left: 20px;
}

.outline-item.level-2 .outline-item-title {
  font-size: 12.5px;
  color: #6b6455;
}

.outline-item.level-3 {
  padding-left: 32px;
}

.outline-item.level-3 .outline-item-title {
  font-size: 12px;
  color: #857d6c;
}
</style>
