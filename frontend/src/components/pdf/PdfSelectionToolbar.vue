<script setup lang="ts">
import type { AnnotationColor, AnnotationType, SelectionToolbarAction } from '@/types/annotation'
import { ANNOTATION_COLORS } from '@/types/annotation'

/** 选中文本后的浮动工具条：先选颜色直接高亮，再选择批注类型与 AI 动作 */
interface Props {
  visible: boolean
  left: number
  top: number
  /** 选区贴近页面顶部时，把工具条放到选区下方 */
  below?: boolean
}

const props = withDefaults(defineProps<Props>(), { below: false })

const emit = defineEmits<{
  action: [action: SelectionToolbarAction]
  highlight: [color: AnnotationColor]
  create: [type: AnnotationType]
  close: []
}>()

const ACTIONS: ReadonlyArray<{ label: string; action: SelectionToolbarAction }> = [
  { label: '解释', action: 'EXPLAIN' },
  { label: '总结', action: 'SUMMARIZE' },
  { label: '翻译', action: 'TRANSLATE' },
  { label: '存为知识', action: 'SAVE' },
]

/** 选区工具条可直接发起的批注类型（区域框选与墨迹由页面工具进入） */
const CREATE_TYPES: ReadonlyArray<{ label: string; title: string; type: AnnotationType }> = [
  { label: '下划线', title: '创建下划线批注', type: 'UNDERLINE' },
  { label: '文字批注', title: '创建文字批注', type: 'TEXT' },
  { label: '便签', title: '创建便签', type: 'NOTE' },
]

/** 工具条只展示七种彩色标注，墨色/灰色与 Zotero 色保留给批注弹窗的高级选择 */
const SWATCHES = ANNOTATION_COLORS.slice(0, 7)
</script>

<template>
  <div
    v-if="visible"
    class="selection-toolbar"
    :class="{ 'is-below': props.below }"
    :style="{ left: `${left}px`, top: `${top}px` }"
    @mousedown.prevent
  >
    <div class="swatches">
      <button
        v-for="swatch in SWATCHES"
        :key="swatch.value"
        type="button"
        class="swatch"
        :style="{ backgroundColor: swatch.solid }"
        :title="`${swatch.label}高亮`"
        @click.stop="emit('highlight', swatch.value)"
      />
    </div>
    <span class="toolbar-divider"></span>
    <div class="actions">
      <button
        v-for="item in CREATE_TYPES"
        :key="item.type"
        type="button"
        class="action"
        :title="item.title"
        :data-feature="`reader.annotation.${item.type.toLowerCase()}`"
        @click.stop="emit('create', item.type)"
      >
        {{ item.label }}
      </button>
    </div>
    <span class="toolbar-divider"></span>
    <div class="actions">
      <button
        v-for="item in ACTIONS"
        :key="item.action"
        type="button"
        class="action"
        @click.stop="emit('action', item.action)"
      >
        {{ item.label }}
      </button>
    </div>
    <button type="button" class="close" aria-label="关闭" @click.stop="emit('close')">×</button>
  </div>
</template>

<style scoped>
.selection-toolbar {
  position: absolute;
  z-index: 4;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 8px;
  background-color: #fffdfa;
  border: 1px solid rgba(28, 32, 38, 0.1);
  border-radius: 10px;
  box-shadow:
    0 2px 6px rgba(28, 32, 38, 0.1),
    0 16px 32px -16px rgba(28, 32, 38, 0.45);
  transform: translate(-50%, -135%);
}

/* 选区靠近页面顶部时翻转到下方显示 */
.selection-toolbar.is-below {
  transform: translate(-50%, 14px);
}

.swatches {
  display: flex;
  align-items: center;
  gap: 4px;
}

.swatch {
  width: 16px;
  height: 16px;
  padding: 0;
  cursor: pointer;
  border: 1.5px solid rgba(255, 255, 255, 0.9);
  border-radius: 50%;
  box-shadow: 0 0 0 1px rgba(28, 32, 38, 0.08);
  transition:
    transform var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

.swatch:hover {
  box-shadow: 0 0 0 2px rgba(28, 32, 38, 0.22);
  transform: scale(1.16);
}

.toolbar-divider {
  width: 1px;
  height: 16px;
  background-color: rgba(28, 32, 38, 0.12);
}

.actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.action {
  padding: 3px 7px;
  font-family: inherit;
  font-size: 12px;
  color: var(--color-text-secondary);
  white-space: nowrap;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 6px;
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.action:hover {
  color: var(--color-text-primary);
  background-color: rgba(28, 32, 38, 0.06);
}

.close {
  padding: 0 2px;
  font-size: 15px;
  line-height: 1;
  color: rgba(28, 32, 38, 0.35);
  cursor: pointer;
  background: transparent;
  border: none;
}

.close:hover {
  color: rgba(28, 32, 38, 0.7);
}
</style>
