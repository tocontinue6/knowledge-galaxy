<script setup lang="ts">
import type { SelectionToolbarAction } from '@/types/annotation'

/** 选中文本后的浮动工具条：AI 动作与高亮批注入口 */
interface Props {
  visible: boolean
  left: number
  top: number
}

defineProps<Props>()

const emit = defineEmits<{
  action: [action: SelectionToolbarAction]
  highlight: []
  close: []
}>()

const ACTIONS: ReadonlyArray<{ label: string; action: SelectionToolbarAction }> = [
  { label: '解释', action: 'EXPLAIN' },
  { label: '总结', action: 'SUMMARIZE' },
  { label: '翻译', action: 'TRANSLATE' },
  { label: '保存为知识', action: 'SAVE' },
]
</script>

<template>
  <div
    v-if="visible"
    class="selection-toolbar"
    :style="{ left: `${left}px`, top: `${top}px` }"
  >
    <el-button
      v-for="item in ACTIONS"
      :key="item.action"
      size="small"
      @click="emit('action', item.action)"
    >
      {{ item.label }}
    </el-button>
    <el-button size="small" @click="emit('highlight')">高亮</el-button>
    <el-button link size="small" class="selection-close" @click="emit('close')">×</el-button>
  </div>
</template>

<style scoped>
.selection-toolbar {
  position: absolute;
  z-index: 3;
  display: flex;
  align-items: center;
  gap: var(--space-1);
  padding: var(--space-1);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-md);
  transform: translate(-50%, -125%);
}

.selection-close {
  padding: 0 var(--space-1);
  font-size: var(--font-size-base);
  line-height: 1;
  color: var(--color-text-tertiary);
}
</style>
