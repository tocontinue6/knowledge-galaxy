<script setup lang="ts">
import type { ConversationItem } from '@/types/assistant'

withDefaults(
  defineProps<{
    conversation: ConversationItem
    active?: boolean
    /** 搜索或归档列表中显示所属项目/类型说明 */
    hint?: string
  }>(),
  { active: false, hint: '' },
)

const emit = defineEmits<{
  select: [id: number]
  command: [conversation: ConversationItem, command: string]
}>()

function formatShortTime(value: string | null): string {
  if (!value) {
    return ''
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return ''
  }
  const now = new Date()
  const sameDay =
    date.getFullYear() === now.getFullYear() &&
    date.getMonth() === now.getMonth() &&
    date.getDate() === now.getDate()
  if (sameDay) {
    return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
  }
  return `${date.getMonth() + 1}/${date.getDate()}`
}
</script>

<template>
  <div class="conv-row" :class="{ 'is-active': active }">
    <button
      type="button"
      class="conv-item"
      :title="conversation.title || '未命名对话'"
      @click="emit('select', conversation.id)"
    >
      <svg class="conv-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <path d="M21 15a2 2 0 0 1-2 2H8l-4 4V5a2 2 0 0 1 2-2h13a2 2 0 0 1 2 2z" />
      </svg>
      <span class="conv-title">{{ conversation.title || '未命名对话' }}</span>
      <span v-if="conversation.isFavorite === 1" class="conv-star" title="已收藏">★</span>
      <span v-if="hint" class="conv-hint">{{ hint }}</span>
      <span v-else class="conv-time">{{ formatShortTime(conversation.lastMessageAt ?? conversation.createdAt) }}</span>
    </button>
    <span class="conv-actions" @click.stop>
      <el-dropdown
        trigger="click"
        placement="bottom-end"
        @command="emit('command', conversation, String($event))"
      >
        <button type="button" class="conv-icon-btn conv-more" aria-label="更多对话操作">⋯</button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="rename">重命名</el-dropdown-item>
            <el-dropdown-item command="favorite">
              {{ conversation.isFavorite === 1 ? '取消收藏' : '收藏' }}
            </el-dropdown-item>
            <el-dropdown-item v-if="conversation.projectId === null" command="move">
              移动到项目
            </el-dropdown-item>
            <el-dropdown-item v-if="conversation.projectId !== null" command="remove-project">
              移出项目
            </el-dropdown-item>
            <el-dropdown-item command="archive">
              {{ conversation.archived === 1 ? '取消归档' : '归档' }}
            </el-dropdown-item>
            <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </span>
  </div>
</template>

<style scoped>
.conv-row {
  position: relative;
  display: flex;
  align-items: center;
  border-radius: var(--radius-md);
}

.conv-row:hover,
.conv-row.is-active {
  background-color: var(--color-primary-soft);
}

.conv-item {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding: 7px 10px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
}

.conv-row.is-active .conv-item {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.conv-icon {
  flex: none;
  width: 14px;
  height: 14px;
  color: var(--color-text-tertiary);
}

.conv-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conv-star {
  flex: none;
  font-size: 10px;
  color: var(--color-warning);
}

.conv-time,
.conv-hint {
  flex: none;
  font-size: 10px;
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.conv-actions {
  display: none;
  flex: none;
  padding-right: 4px;
}

.conv-row:hover .conv-actions,
.conv-row:focus-within .conv-actions,
.conv-row.is-active .conv-actions {
  display: inline-flex;
}

.conv-icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  font-size: 14px;
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
}

.conv-icon-btn:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
}
</style>
