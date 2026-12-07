<script setup lang="ts">
import { ref, watch } from 'vue'

/**
 * 阅读器工具栏：翻页、页码跳转、缩放。
 * 页码一律为 PDF 物理页序号（1 起），不做期刊页码换算。
 */
interface Props {
  pageNumber: number
  pageCount: number
  zoom: number
}

const props = defineProps<Props>()

const emit = defineEmits<{
  prev: []
  next: []
  goto: [pageNumber: number]
  zoomIn: []
  zoomOut: []
  fitWidth: []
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
    <div class="toolbar-group">
      <el-button size="small" :disabled="pageNumber <= 1" @click="emit('prev')">上一页</el-button>
      <div class="page-jump">
        <el-input
          v-model="pageInput"
          class="page-input"
          size="small"
          @keyup.enter="commitGoto"
          @blur="commitGoto"
        />
        <span class="page-total">/ {{ pageCount }} 页</span>
      </div>
      <el-button size="small" :disabled="pageNumber >= pageCount" @click="emit('next')">
        下一页
      </el-button>
    </div>

    <div class="toolbar-group">
      <el-button size="small" @click="emit('zoomOut')">缩小</el-button>
      <span class="zoom-value">{{ Math.round(zoom * 100) }}%</span>
      <el-button size="small" @click="emit('zoomIn')">放大</el-button>
      <el-button size="small" @click="emit('fitWidth')">适应宽度</el-button>
    </div>
  </div>
</template>

<style scoped>
.pdf-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-4);
  background-color: var(--color-bg-surface);
  border-bottom: 1px solid var(--color-border);
}

.toolbar-group {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.page-jump {
  display: flex;
  align-items: center;
  gap: var(--space-1);
}

.page-input {
  width: 56px;
}

.page-input :deep(.el-input__inner) {
  text-align: center;
}

.page-total {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  white-space: nowrap;
}

.zoom-value {
  min-width: 44px;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  text-align: center;
}
</style>
