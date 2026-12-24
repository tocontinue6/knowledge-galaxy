<script setup lang="ts">
import { ref, watch } from 'vue'

/**
 * 阅读器顶部工具条：连续滚动模式下只保留页码定位与缩放。
 * 页码一律为 PDF 物理页序号（1 起），不做期刊页码换算。
 */
interface Props {
  pageNumber: number
  pageCount: number
  zoom: number
  /** 当前批注绘制工具：区域框选 / 墨迹，null 表示未进入绘制模式 */
  activeTool?: 'AREA' | 'INK' | null
}

const props = withDefaults(defineProps<Props>(), { activeTool: null })

const emit = defineEmits<{
  goto: [pageNumber: number]
  zoomIn: []
  zoomOut: []
  fitWidth: []
  toggleTool: [tool: 'AREA' | 'INK']
}>()

const pageInput = ref(String(props.pageNumber))

watch(
  () => props.pageNumber,
  (value) => {
    pageInput.value = String(value)
  },
)

/** 提交跳转：非法输入回退到当前页，越界时收敛到合法范围 */
function commitGoto(): void {
  const target = Number(pageInput.value)
  if (!Number.isFinite(target)) {
    pageInput.value = String(props.pageNumber)
    return
  }
  const fallback = props.pageCount > 0 ? props.pageCount : props.pageNumber
  const clamped = Math.min(Math.max(Math.trunc(target), 1), fallback)
  pageInput.value = String(clamped)
  if (clamped !== props.pageNumber) {
    emit('goto', clamped)
  }
}
</script>

<template>
  <div class="pdf-toolbar">
    <div class="page-jump">
      <span class="page-caption">第</span>
      <el-input
        v-model="pageInput"
        class="page-input"
        size="small"
        @keyup.enter="commitGoto"
        @blur="commitGoto"
      />
      <span class="page-caption">/ {{ pageCount }} 页</span>
    </div>

    <div class="zoom-group">
      <button type="button" class="zoom-button" title="缩小" @click="emit('zoomOut')">−</button>
      <span class="zoom-value">{{ Math.round(zoom * 100) }}%</span>
      <button type="button" class="zoom-button" title="放大" @click="emit('zoomIn')">+</button>
      <button type="button" class="fit-button" @click="emit('fitWidth')">适宽</button>
    </div>

    <div class="draw-group" data-feature="reader.annotation.tools">
      <button
        type="button"
        class="tool-button"
        :class="{ 'is-active': activeTool === 'AREA' }"
        title="在页面上拖拽框选区域"
        @click="emit('toggleTool', 'AREA')"
      >
        区域框选
      </button>
      <button
        type="button"
        class="tool-button"
        :class="{ 'is-active': activeTool === 'INK' }"
        title="在页面上按住拖动绘制墨迹"
        @click="emit('toggleTool', 'INK')"
      >
        墨迹
      </button>
    </div>
  </div>
</template>

<style scoped>
.pdf-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-4);
}

.page-jump {
  display: flex;
  align-items: center;
  gap: 4px;
}

.page-caption {
  font-family: var(--font-family-mono, monospace);
  font-size: 11px;
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.page-input {
  width: 44px;
}

.page-input :deep(.el-input__wrapper) {
  padding: 0 4px;
  background-color: var(--color-bg-surface);
  border-radius: var(--radius-sm);
  box-shadow: 0 0 0 1px var(--color-border) inset;
}

.page-input :deep(.el-input__inner) {
  height: 22px;
  font-family: var(--font-family-mono, monospace);
  font-size: 12px;
  text-align: center;
  color: var(--color-text-primary);
}

.zoom-group {
  display: flex;
  align-items: center;
  gap: 2px;
}

.zoom-button {
  width: 24px;
  height: 24px;
  padding: 0;
  font-size: 15px;
  line-height: 1;
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.zoom-button:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-hover);
}

.zoom-value {
  min-width: 42px;
  font-family: var(--font-family-mono, monospace);
  font-size: 11px;
  color: var(--color-text-secondary);
  text-align: center;
}

.fit-button {
  padding: 3px 8px;
  margin-left: 4px;
  font-family: inherit;
  font-size: 11px;
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.fit-button:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-hover);
}

.draw-group {
  display: flex;
  align-items: center;
  gap: 4px;
}

.tool-button {
  padding: 3px 8px;
  font-family: inherit;
  font-size: 11px;
  color: var(--color-text-secondary);
  white-space: nowrap;
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.tool-button:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-hover);
}

.tool-button.is-active {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}
</style>
