<script setup lang="ts">
import { computed } from 'vue'
import type { CorrectionHistoryItem } from '@/types/correction'
import { CORRECTION_FIELD_LABELS } from '@/types/correction'
import { formatDateTime } from '@/utils/format'
import EmptyState from '@/components/common/EmptyState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const props = defineProps<{
  visible: boolean
  title?: string
  /** 空态文案，知识条目改名「编辑历史」后与科研空白等场景区分 */
  emptyText?: string
  loading: boolean
  items: CorrectionHistoryItem[]
}>()

const emit = defineEmits<{ 'update:visible': [value: boolean] }>()

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

function entries(
  snapshot: Record<string, unknown> | null,
): Array<{ label: string; value: string }> {
  if (!snapshot) {
    return []
  }
  return Object.entries(snapshot)
    .filter(([, value]) => value !== null && value !== undefined && value !== '')
    .map(([key, value]) => ({
      label: CORRECTION_FIELD_LABELS[key] ?? key,
      value: String(value),
    }))
}
</script>

<template>
  <el-drawer
    v-model="dialogVisible"
    :title="title || '人工纠错历史'"
    size="480px"
  >
    <LoadingSkeleton v-if="loading" :rows="4" />
    <EmptyState v-else-if="items.length === 0" :title="emptyText || '暂无纠错历史'" />
    <ul v-else class="history-list">
      <li v-for="record in items" :key="record.id" class="history-item">
        <div class="history-head">
          <span class="history-operator">{{ record.operatorName }}</span>
          <span class="history-time">{{ formatDateTime(record.createdAt) }}</span>
        </div>
        <p v-if="record.note" class="history-note">说明：{{ record.note }}</p>
        <div class="history-diff">
          <div class="history-side">
            <span class="history-side-title">修改前</span>
            <p v-for="entry in entries(record.before)" :key="`b-${entry.label}`">
              <span class="history-key">{{ entry.label }}：</span>{{ entry.value }}
            </p>
          </div>
          <div class="history-side">
            <span class="history-side-title">修改后</span>
            <p v-for="entry in entries(record.after)" :key="`a-${entry.label}`">
              <span class="history-key">{{ entry.label }}：</span>{{ entry.value }}
            </p>
          </div>
        </div>
      </li>
    </ul>
  </el-drawer>
</template>

<style scoped>
.history-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.history-item {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  padding: var(--space-3);
}

.history-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.history-operator {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.history-time {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.history-note {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.history-diff {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.history-side {
  padding: var(--space-2);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.history-side-title {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.history-side p {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  word-break: break-word;
  max-height: 120px;
  overflow: auto;
}

.history-key {
  color: var(--color-text-tertiary);
}
</style>
