<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { TextLayer } from 'pdfjs-dist'
import type { PDFDocumentProxy, RenderTask } from 'pdfjs-dist'
import type {
  NormalizedRect,
  PaperAnnotation,
  PdfTextSelection,
  SelectionToolbarAction,
} from '@/types/annotation'
import PdfSelectionToolbar from './PdfSelectionToolbar.vue'

/** 单页渲染：按容器宽度铺满（缩放倍数 1 即适应宽度），并叠加可选中文本层与高亮层 */
interface Props {
  doc: PDFDocumentProxy
  pageNumber: number
  zoom: number
  /** 当前文献的批注，组件内部按当前页过滤渲染 */
  annotations?: PaperAnnotation[]
}

const props = withDefaults(defineProps<Props>(), { annotations: () => [] })

const emit = defineEmits<{
  selection: [selection: PdfTextSelection]
  selectAnnotation: [annotation: PaperAnnotation]
  action: [action: SelectionToolbarAction]
  highlight: []
}>()

/** 可用宽度下限，避免容器过窄时缩放到 0 */
const MIN_VIEWPORT_WIDTH = 240
/** 高清屏最多按 2 倍像素渲染，兼顾清晰度与显存占用 */
const MAX_DEVICE_PIXEL_RATIO = 2
/** 容器宽度变化超过该阈值才重排，避免抖动 */
const RESIZE_THRESHOLD = 8
const RESIZE_DEBOUNCE_MS = 120

const rootRef = ref<HTMLDivElement | null>(null)
const pageRef = ref<HTMLDivElement | null>(null)
const canvasRef = ref<HTMLCanvasElement | null>(null)
const textLayerRef = ref<HTMLDivElement | null>(null)

const rendering = ref(false)
const renderError = ref('')
/** 首屏渲染完成标记：翻页时保留旧画面，只有首次渲染才显示占位遮罩 */
const hasContent = ref(false)

const selectionVisible = ref(false)
const selectionLeft = ref(0)
const selectionTop = ref(0)
/** 本次选中内容：工具条动作触发时向上抛出，避免父组件再从 DOM 反查选区 */
const pendingSelection = ref<PdfTextSelection | null>(null)

/** 当前页批注的高亮矩形，坐标已是归一化值，直接换算成百分比定位 */
const highlightRects = computed(() => {
  const result: Array<{ key: string; annotation: PaperAnnotation; style: Record<string, string> }> = []
  for (const annotation of props.annotations) {
    if (annotation.pageNumber !== props.pageNumber) {
      continue
    }
    annotation.rects.forEach((rect, index) => {
      result.push({
        key: `${annotation.id}-${index}`,
        annotation,
        style: {
          left: `${rect.x * 100}%`,
          top: `${rect.y * 100}%`,
          width: `${rect.width * 100}%`,
          height: `${rect.height * 100}%`,
        },
      })
    })
  }
  return result
})

let renderTask: RenderTask | null = null
/** 渲染令牌：页码或缩放变化时让旧渲染结果自动作废 */
let renderToken = 0
let resizeObserver: ResizeObserver | null = null
let lastWidth = 0
let resizeTimer = 0

/** 判断是否为 pdf.js 主动取消渲染（切换页码时的正常中断） */
function isRenderCancelled(error: unknown): boolean {
  return error instanceof Error && error.name === 'RenderingCancelledException'
}

function cancelRenderTask(): void {
  if (!renderTask) {
    return
  }
  renderTask.cancel()
  renderTask = null
}

function hideSelection(): void {
  selectionVisible.value = false
}

/** 归一化到 0-1，并裁掉超出页面的部分（跨页拖选时会出现负值） */
function clamp01(value: number): number {
  if (value < 0) {
    return 0
  }
  return value > 1 ? 1 : value
}

/**
 * 把 DOM 选区换算成页面内的归一化矩形集合。
 * 只统计落在当前页文本层内的 range，跨页选区超出页面的部分会被裁掉。
 */
function collectRects(selection: Selection): NormalizedRect[] {
  const pageElement = pageRef.value
  if (!pageElement) {
    return []
  }
  const pageRect = pageElement.getBoundingClientRect()
  if (pageRect.width <= 0 || pageRect.height <= 0) {
    return []
  }
  const rects: NormalizedRect[] = []
  for (let index = 0; index < selection.rangeCount; index += 1) {
    const range = selection.getRangeAt(index)
    if (!pageElement.contains(range.commonAncestorContainer)) {
      continue
    }
    for (const clientRect of Array.from(range.getClientRects())) {
      if (clientRect.width <= 1 || clientRect.height <= 1) {
        continue
      }
      const left = clamp01((clientRect.left - pageRect.left) / pageRect.width)
      const top = clamp01((clientRect.top - pageRect.top) / pageRect.height)
      const right = clamp01((clientRect.right - pageRect.left) / pageRect.width)
      const bottom = clamp01((clientRect.bottom - pageRect.top) / pageRect.height)
      const width = Number((right - left).toFixed(5))
      const height = Number((bottom - top).toFixed(5))
      if (width <= 0 || height <= 0) {
        continue
      }
      rects.push({
        x: Number(left.toFixed(5)),
        y: Number(top.toFixed(5)),
        width,
        height,
      })
    }
  }
  return rects
}

/** 渲染当前页：先画布后文本层，任一环节失败都给出可重试提示 */
async function renderPage(): Promise<void> {
  const token = ++renderToken
  cancelRenderTask()
  hideSelection()
  rendering.value = true
  renderError.value = ''

  try {
    const page = await props.doc.getPage(props.pageNumber)
    if (token !== renderToken) {
      return
    }

    const baseViewport = page.getViewport({ scale: 1 })
    const availableWidth = Math.max(
      rootRef.value?.clientWidth ?? baseViewport.width,
      MIN_VIEWPORT_WIDTH,
    )
    const viewport = page.getViewport({ scale: (availableWidth / baseViewport.width) * props.zoom })

    const canvas = canvasRef.value
    const pageElement = pageRef.value
    const textLayerElement = textLayerRef.value
    if (!canvas || !pageElement || !textLayerElement) {
      return
    }

    const ratio = Math.min(window.devicePixelRatio || 1, MAX_DEVICE_PIXEL_RATIO)
    canvas.width = Math.floor(viewport.width * ratio)
    canvas.height = Math.floor(viewport.height * ratio)
    canvas.style.width = `${viewport.width}px`
    canvas.style.height = `${viewport.height}px`
    pageElement.style.width = `${viewport.width}px`
    pageElement.style.height = `${viewport.height}px`

    const context = canvas.getContext('2d')
    if (!context) {
      rendering.value = false
      renderError.value = '当前浏览器无法创建画布，PDF 无法显示'
      return
    }

    renderTask = page.render({
      canvasContext: context,
      viewport,
      transform: ratio === 1 ? undefined : [ratio, 0, 0, ratio, 0, 0],
    })
    await renderTask.promise
    if (token !== renderToken) {
      return
    }

    textLayerElement.innerHTML = ''
    // 文本层的字号由该变量换算，必须与本次渲染的缩放保持一致
    textLayerElement.style.setProperty('--total-scale-factor', String(viewport.scale))
    await new TextLayer({
      textContentSource: page.streamTextContent(),
      container: textLayerElement,
      viewport,
    }).render()
    if (token !== renderToken) {
      return
    }
    rendering.value = false
    hasContent.value = true
  } catch (error) {
    if (isRenderCancelled(error) || token !== renderToken) {
      return
    }
    rendering.value = false
    // 把真实原因暴露出来，避免只显示通用文案导致无法定位
    const detail = error instanceof Error ? error.message : String(error)
    renderError.value = `当前页渲染失败：${detail}`
  }
}

/** 容器宽度变化后重新按适宽渲染 */
function handleResize(): void {
  const width = rootRef.value?.clientWidth ?? 0
  if (!width || Math.abs(width - lastWidth) < RESIZE_THRESHOLD) {
    return
  }
  lastWidth = width
  window.clearTimeout(resizeTimer)
  resizeTimer = window.setTimeout(() => {
    void renderPage()
  }, RESIZE_DEBOUNCE_MS)
}

/** 在页面内按下鼠标视为开始新的选择，先隐藏旧工具条 */
function handleCanvasMouseDown(): void {
  hideSelection()
}

/** 松开鼠标后若存在非空选择，定位浮动工具条并把选区信息抛给父组件 */
function handleMouseUp(): void {
  const root = rootRef.value
  const selection = window.getSelection()
  if (!root || !selection || selection.isCollapsed) {
    hideSelection()
    return
  }
  const text = selection.toString().trim()
  if (!text) {
    hideSelection()
    return
  }
  const rects = collectRects(selection)
  if (rects.length === 0) {
    hideSelection()
    return
  }
  const rect = selection.getRangeAt(0).getBoundingClientRect()
  const rootRect = root.getBoundingClientRect()
  selectionLeft.value = rect.left - rootRect.left + rect.width / 2
  selectionTop.value = rect.top - rootRect.top
  selectionVisible.value = true
  pendingSelection.value = { text, pageNumber: props.pageNumber, rects }
  emit('selection', pendingSelection.value)
}

/** 工具条动作：AI 动作与保存都交给父组件处理，处理前收起工具条 */
function handleToolbarAction(action: SelectionToolbarAction): void {
  emit('action', action)
  hideSelection()
}

function handleHighlight(): void {
  if (!pendingSelection.value) {
    hideSelection()
    return
  }
  emit('highlight')
  hideSelection()
}

function handleSelectAnnotation(annotation: PaperAnnotation): void {
  // 点击高亮时清掉残留选区，避免随后的 mouseup 又弹出工具条
  window.getSelection()?.removeAllRanges()
  hideSelection()
  emit('selectAnnotation', annotation)
}

watch(
  () => [props.doc, props.pageNumber, props.zoom],
  () => {
    void renderPage()
  },
)

onMounted(() => {
  lastWidth = rootRef.value?.clientWidth ?? 0
  if (typeof ResizeObserver !== 'undefined' && rootRef.value) {
    resizeObserver = new ResizeObserver(handleResize)
    resizeObserver.observe(rootRef.value)
  }
  void renderPage()
})

onBeforeUnmount(() => {
  renderToken += 1
  cancelRenderTask()
  resizeObserver?.disconnect()
  resizeObserver = null
  window.clearTimeout(resizeTimer)
})
</script>

<template>
  <div ref="rootRef" class="pdf-canvas" @mouseup="handleMouseUp">
    <div
      ref="pageRef"
      class="pdf-page"
      @mousedown="handleCanvasMouseDown"
    >
      <canvas ref="canvasRef" class="pdf-canvas-layer" />
      <!-- 高亮层位于文本层之上：容器不吃事件，只有高亮矩形可点击 -->
      <div class="pdf-annotation-layer">
        <button
          v-for="item in highlightRects"
          :key="item.key"
          type="button"
          class="pdf-highlight"
          :class="item.annotation.color === 'GRAY' ? 'is-gray' : 'is-ink'"
          :style="item.style"
          :title="item.annotation.comment || item.annotation.quote || '批注'"
          @click="handleSelectAnnotation(item.annotation)"
        />
      </div>
      <div ref="textLayerRef" class="pdf-text-layer" />
      <div v-if="rendering && !hasContent" class="pdf-mask">渲染中…</div>
    </div>

    <div v-if="renderError" class="pdf-render-error">
      <span>{{ renderError }}</span>
      <el-button link type="primary" size="small" @click="renderPage">重试</el-button>
    </div>

    <PdfSelectionToolbar
      :visible="selectionVisible"
      :left="selectionLeft"
      :top="selectionTop"
      @action="handleToolbarAction"
      @highlight="handleHighlight"
      @close="hideSelection"
    />
  </div>
</template>

<style scoped>
.pdf-canvas {
  position: relative;
  width: 100%;
  padding: var(--space-5) 0;
}

.pdf-page {
  position: relative;
  margin: 0 auto;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border-radius: var(--radius-sm);
  box-shadow: var(--shadow-md);
}

.pdf-canvas-layer {
  display: block;
}

/* 高亮层：默认穿透事件，保证文本层仍可正常拖选 */
.pdf-annotation-layer {
  position: absolute;
  inset: 0;
  z-index: 2;
  pointer-events: none;
}

.pdf-highlight {
  position: absolute;
  padding: 0;
  cursor: pointer;
  pointer-events: auto;
  border: none;
  border-radius: var(--radius-sm);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.pdf-highlight.is-ink {
  background-color: color-mix(in srgb, var(--color-text-primary) 16%, transparent);
}

.pdf-highlight.is-gray {
  background-color: color-mix(in srgb, var(--color-text-tertiary) 26%, transparent);
}

.pdf-highlight:hover {
  background-color: color-mix(in srgb, var(--color-text-primary) 28%, transparent);
}

.pdf-text-layer {
  position: absolute;
  inset: 0;
  z-index: 1;
  overflow: clip;
  line-height: 1;
  text-align: initial;
  transform-origin: 0 0;
  --text-scale-factor: calc(var(--total-scale-factor, 1) * var(--min-font-size, 1));
  --min-font-size-inv: calc(1 / var(--min-font-size, 1));
}

/* 文本层由 pdf.js 动态插入 span，必须用 :deep 才能命中 */
.pdf-text-layer :deep(span) {
  position: absolute;
  --font-height: 0;
  font-size: calc(var(--text-scale-factor) * var(--font-height));
  color: transparent;
  white-space: pre;
  cursor: text;
  transform: rotate(var(--rotate, 0deg)) scaleX(var(--scale-x, 1))
    scale(var(--min-font-size-inv));
  transform-origin: 0 0;
  user-select: text;
}

.pdf-text-layer :deep(span::selection) {
  background-color: var(--color-primary-soft);
}

.pdf-mask {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-subtle);
}

.pdf-render-error {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-danger);
}
</style>
