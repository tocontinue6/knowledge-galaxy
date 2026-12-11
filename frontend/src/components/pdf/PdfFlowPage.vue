<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { TextLayer } from 'pdfjs-dist'
import { ElMessage } from 'element-plus'
import type { PDFDocumentProxy, RenderTask } from 'pdfjs-dist'
import type {
  AnnotationColor,
  NormalizedRect,
  PaperAnnotation,
  PdfTextSelection,
  SelectionToolbarAction,
} from '@/types/annotation'
import { annotationColorOf } from '@/types/annotation'
import { assistPaperSelection, saveSelectionKnowledge } from '@/api/annotation'
import { isApiError } from '@/request/error'
import PdfSelectionToolbar from './PdfSelectionToolbar.vue'
import PdfTranslatePopover from './PdfTranslatePopover.vue'

/**
 * 连续阅读中的单页：进入视口附近才渲染画布与文本层，页高按实际视口自适应。
 * 高亮矩形按批注颜色渲染，点击后向上抛出批注对象；选中英文后自动划词翻译。
 */
interface Props {
  doc: PDFDocumentProxy
  pageNumber: number
  /** 渲染宽度（像素），由父级按容器宽度与缩放计算 */
  width: number
  /** 未渲染前的占位比例（高 / 宽），用于避免滚动跳动 */
  aspect: number
  /** 文献 id：划词翻译与保存为知识依赖它 */
  paperId: number
  /** 项目 id：从项目文献进入时才能保存为知识，0 表示全局文献 */
  projectId?: number
  annotations?: PaperAnnotation[]
}

const props = withDefaults(defineProps<Props>(), { annotations: () => [], projectId: 0 })

const emit = defineEmits<{
  selection: [selection: PdfTextSelection]
  selectAnnotation: [annotation: PaperAnnotation]
  action: [action: SelectionToolbarAction]
  highlight: [color: AnnotationColor]
  rendered: [pageNumber: number, height: number]
}>()

/** 高清屏最多按 2 倍像素渲染，兼顾清晰度与显存占用 */
const MAX_DEVICE_PIXEL_RATIO = 2
/** 提前一屏渲染下一页，滚动时基本无可感知的加载 */
const PRELOAD_MARGIN = '900px 0px'

const rootRef = ref<HTMLDivElement | null>(null)
const pageRef = ref<HTMLDivElement | null>(null)
const canvasRef = ref<HTMLCanvasElement | null>(null)
const textLayerRef = ref<HTMLDivElement | null>(null)

const rendered = ref(false)
const rendering = ref(false)
const renderError = ref('')

const selectionVisible = ref(false)
const selectionLeft = ref(0)
const selectionTop = ref(0)
/** 选区贴近页面顶部时工具条改到选区下方，避免超出可视区域 */
const selectionBelow = ref(false)
const pendingSelection = ref<PdfTextSelection | null>(null)

/** 浮动工具条尺寸估值，用于左右边界夹紧 */
const TOOLBAR_HALF_WIDTH = 170
const TOOLBAR_HEIGHT = 44
const VIEWPORT_PADDING = 8

const placeholderHeight = computed(() => Math.round(props.width * props.aspect))

/** 划词翻译：停止拖动 300ms 后自动请求；请求序号用于丢弃过期结果 */
const AUTO_TRANSLATE_DELAY = 300
const TRANSLATE_MIN_LENGTH = 2
/** 同一段文本的译文缓存，连续选择同一句时不重复请求 */
const translationCache = new Map<string, string>()

const translateVisible = ref(false)
const translateLeft = ref(0)
const translateTop = ref(0)
const translateState = ref<'loading' | 'success' | 'error'>('loading')
const translation = ref('')
const translateError = ref('')
let translateTimer = 0
let translateSeq = 0
let translateText = ''

/** 选中内容是否为值得翻译的英文（过滤空文本、纯数字与纯中文） */
function isTranslatable(text: string): boolean {
  return text.length >= TRANSLATE_MIN_LENGTH && /[a-zA-Z]/.test(text)
}

/** 当前选区是否落在本页：多页实例只让命中的一页发起翻译 */
function isSelectionInPage(selection: Selection): boolean {
  const page = pageRef.value
  if (!page) {
    return false
  }
  const anchorIn = !!selection.anchorNode && page.contains(selection.anchorNode)
  const focusIn = !!selection.focusNode && page.contains(selection.focusNode)
  return anchorIn || focusIn
}

/** 翻译面板锚点：固定在选区下方，左右夹紧避免超出页面 */
function resolveTranslateAnchor(selection: Selection): { left: number; top: number } | null {
  const root = rootRef.value
  if (!root || selection.rangeCount === 0) {
    return null
  }
  const rect = selection.getRangeAt(0).getBoundingClientRect()
  const rootRect = root.getBoundingClientRect()
  const pageWidth = root.clientWidth || props.width
  const half = 170
  const anchorX = rect.left - rootRect.left + rect.width / 2
  const maxLeft = Math.max(pageWidth - half - VIEWPORT_PADDING, half)
  const left = Math.min(Math.max(anchorX, half + VIEWPORT_PADDING), maxLeft)
  // 工具条也在选区下方时顺延一段距离，两块浮层不重叠
  const top = rect.bottom - rootRect.top + (selectionBelow.value ? 56 : 10)
  return { left, top }
}

function closeTranslate(): void {
  translateSeq += 1
  translateVisible.value = false
  translateState.value = 'loading'
}

/** 请求翻译：序号机制保证新选区结果不会被旧响应覆盖 */
function requestTranslation(text: string, left: number, top: number): void {
  translateText = text
  translateLeft.value = left
  translateTop.value = top
  translateVisible.value = true
  const key = text.replace(/\s+/g, ' ').trim()
  const cached = translationCache.get(key)
  if (cached) {
    translation.value = cached
    translateState.value = 'success'
    return
  }
  const seq = ++translateSeq
  translateState.value = 'loading'
  translation.value = ''
  translateError.value = ''
  void assistPaperSelection(props.paperId, {
    action: 'TRANSLATE',
    selectedText: text,
    pageNumber: props.pageNumber,
  })
    .then((result) => {
      if (seq !== translateSeq) {
        return
      }
      translation.value = result.text
      translateState.value = 'success'
      translationCache.set(key, result.text)
    })
    .catch((error: unknown) => {
      if (seq !== translateSeq) {
        return
      }
      translateState.value = 'error'
      translateError.value =
        isApiError(error) && error.message ? error.message : '翻译失败，请稍后重试'
    })
}

/** 选区变化后延迟触发：拖动过程中不断重置计时器，停止约 300ms 才请求 */
function scheduleAutoTranslate(selection: Selection): void {
  const text = selection.toString().trim()
  if (!isTranslatable(text)) {
    return
  }
  window.clearTimeout(translateTimer)
  translateTimer = window.setTimeout(() => {
    const current = window.getSelection()
    if (!current || current.isCollapsed || !isSelectionInPage(current)) {
      return
    }
    // 定时器期间文本已变化说明用户还在调整选区，交给下一次 selectionchange
    if (current.toString().trim() !== text) {
      return
    }
    const anchor = resolveTranslateAnchor(current)
    if (anchor) {
      requestTranslation(text, anchor.left, anchor.top)
    }
  }, AUTO_TRANSLATE_DELAY)
}

function handleSelectionChange(): void {
  const selection = window.getSelection()
  if (!selection || selection.isCollapsed) {
    window.clearTimeout(translateTimer)
    if (translateVisible.value) {
      closeTranslate()
    }
    return
  }
  if (!isSelectionInPage(selection)) {
    return
  }
  scheduleAutoTranslate(selection)
}

function retryTranslation(): void {
  if (!translateText) {
    return
  }
  requestTranslation(translateText, translateLeft.value, translateTop.value)
}

/** 保存译文为项目知识草稿：需从项目文献进入，复用现有保存接口 */
async function saveTranslationAsKnowledge(): Promise<void> {
  if (translateState.value !== 'success' || !translation.value) {
    return
  }
  if (!props.projectId) {
    ElMessage.warning('请从项目工作台打开文献后再保存为知识')
    return
  }
  try {
    await saveSelectionKnowledge(props.projectId, props.paperId, {
      title: translateText.slice(0, 40),
      content: translation.value,
      pageNumber: props.pageNumber,
      selectedText: translateText,
    })
    ElMessage.success('译文已保存为知识草稿，审核后进入知识库')
  } catch (error) {
    ElMessage.error(
      isApiError(error) && error.message ? error.message : '保存失败，请稍后重试',
    )
  }
}

/** 页内高亮矩形：坐标归一化，颜色取自动批注色板 */
const highlightRects = computed(() => {
  const result: Array<{
    key: string
    annotation: PaperAnnotation
    style: Record<string, string>
  }> = []
  for (const annotation of props.annotations) {
    if (annotation.pageNumber !== props.pageNumber) {
      continue
    }
    const color = annotationColorOf(annotation.color)
    annotation.rects.forEach((rect, index) => {
      result.push({
        key: `${annotation.id}-${index}`,
        annotation,
        style: {
          left: `${rect.x * 100}%`,
          top: `${rect.y * 100}%`,
          width: `${rect.width * 100}%`,
          height: `${rect.height * 100}%`,
          backgroundColor: color.tint,
        },
      })
    })
  }
  return result
})

let renderTask: RenderTask | null = null
let renderToken = 0
let observer: IntersectionObserver | null = null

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

function clamp01(value: number): number {
  if (value < 0) {
    return 0
  }
  return value > 1 ? 1 : value
}

/** 把 DOM 选区换算成本页内的归一化矩形集合，跨页部分按页边界裁掉 */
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
      rects.push({ x: Number(left.toFixed(5)), y: Number(top.toFixed(5)), width, height })
    }
  }
  return rects
}

/** 渲染本页：画布先出，文本层随后；失败时保留可重试提示 */
async function renderPage(): Promise<void> {
  if (rendering.value) {
    return
  }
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
    const viewport = page.getViewport({ scale: props.width / baseViewport.width })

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
      renderError.value = '当前浏览器无法创建画布'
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
    // pdf.js 4.x 的 TextLayer 用 calc(var(--scale-factor) * Npx) 计算字号与容器尺寸，
    // 必须在渲染前写入与本次 viewport 一致的缩放系数，否则文字层盒子会与画布错位
    textLayerElement.style.setProperty('--scale-factor', String(viewport.scale))
    await new TextLayer({
      textContentSource: page.streamTextContent(),
      container: textLayerElement,
      viewport,
    }).render()
    if (token !== renderToken) {
      return
    }
    rendering.value = false
    rendered.value = true
    emit('rendered', props.pageNumber, viewport.height)
  } catch (error) {
    if (isRenderCancelled(error) || token !== renderToken) {
      return
    }
    rendering.value = false
    const detail = error instanceof Error ? error.message : String(error)
    renderError.value = `第 ${props.pageNumber} 页渲染失败：${detail}`
  }
}

/** 宽度变化（缩放/窗口调整）后废弃旧画布重渲染，同时收起依赖旧坐标的浮层 */
function resetAndRender(): void {
  renderToken += 1
  cancelRenderTask()
  rendered.value = false
  rendering.value = false
  renderError.value = ''
  window.clearTimeout(translateTimer)
  closeTranslate()
  if (textLayerRef.value) {
    textLayerRef.value.innerHTML = ''
  }
  void renderPage()
}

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
  const firstRect = selection.getRangeAt(0).getBoundingClientRect()
  const rootRect = root.getBoundingClientRect()
  const pageWidth = root.clientWidth || props.width
  const anchorX = firstRect.left - rootRect.left + firstRect.width / 2
  // 左右夹紧，避免工具条超出页面可视范围
  const maxLeft = Math.max(pageWidth - TOOLBAR_HALF_WIDTH - VIEWPORT_PADDING, TOOLBAR_HALF_WIDTH)
  selectionLeft.value = Math.min(Math.max(anchorX, TOOLBAR_HALF_WIDTH + VIEWPORT_PADDING), maxLeft)
  // 选区离页面顶部太近时翻转到选区下方，避免遮挡选中文字
  selectionBelow.value = firstRect.top - rootRect.top < TOOLBAR_HEIGHT + 12
  selectionTop.value = selectionBelow.value
    ? firstRect.bottom - rootRect.top
    : firstRect.top - rootRect.top
  selectionVisible.value = true
  pendingSelection.value = { text, pageNumber: props.pageNumber, rects }
  emit('selection', pendingSelection.value)
}

/** 点击工具条与翻译面板以外的区域都收起浮层；浮层内部由 mousedown.prevent 保留选区 */
function handleDocumentMouseDown(event: MouseEvent): void {
  const target = event.target
  // 事件目标可能不是 Element（如文本节点、SVG 内部对象），先做类型收窄再判断
  if (target instanceof Element && (target.closest('.selection-toolbar') || target.closest('.translate-popover'))) {
    return
  }
  if (selectionVisible.value) {
    hideSelection()
  }
  if (translateVisible.value) {
    closeTranslate()
  }
}

/** 滚动（阅读区内部滚动也会冒泡到捕获阶段）时收起浮层，避免其悬空 */
function handleScrollHide(): void {
  if (selectionVisible.value) {
    hideSelection()
  }
  if (translateVisible.value) {
    closeTranslate()
  }
}

function handleToolbarAction(action: SelectionToolbarAction): void {
  emit('action', action)
  hideSelection()
}

function handleHighlight(color: AnnotationColor): void {
  if (!pendingSelection.value) {
    hideSelection()
    return
  }
  emit('highlight', color)
  hideSelection()
}

function handleSelectAnnotation(annotation: PaperAnnotation): void {
  window.getSelection()?.removeAllRanges()
  hideSelection()
  emit('selectAnnotation', annotation)
}

watch(
  () => [props.doc, props.width],
  () => {
    if (rendered.value || rendering.value) {
      resetAndRender()
    }
  },
)

onMounted(() => {
  document.addEventListener('mousedown', handleDocumentMouseDown)
  document.addEventListener('scroll', handleScrollHide, true)
  document.addEventListener('selectionchange', handleSelectionChange)
  if (typeof IntersectionObserver !== 'undefined' && rootRef.value) {
    observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting) && !rendered.value) {
          void renderPage()
        }
      },
      { rootMargin: PRELOAD_MARGIN },
    )
    observer.observe(rootRef.value)
  } else {
    void renderPage()
  }
})

onBeforeUnmount(() => {
  renderToken += 1
  cancelRenderTask()
  window.clearTimeout(translateTimer)
  document.removeEventListener('mousedown', handleDocumentMouseDown)
  document.removeEventListener('scroll', handleScrollHide, true)
  document.removeEventListener('selectionchange', handleSelectionChange)
  observer?.disconnect()
  observer = null
})
</script>

<template>
  <div
    ref="rootRef"
    class="flow-page"
    :style="{ width: `${width}px`, minHeight: rendered ? undefined : `${placeholderHeight}px` }"
    @mouseup="handleMouseUp"
  >
    <div ref="pageRef" class="page-surface" @mousedown="hideSelection">
      <canvas ref="canvasRef" class="pdf-canvas-layer" />
      <div class="pdf-annotation-layer">
        <button
          v-for="item in highlightRects"
          :key="item.key"
          type="button"
          class="pdf-highlight"
          :style="item.style"
          :title="item.annotation.comment || item.annotation.quote || '批注'"
          @click="handleSelectAnnotation(item.annotation)"
        />
      </div>
      <div ref="textLayerRef" class="pdf-text-layer" />
      <div v-if="!rendered" class="page-placeholder">
        <span class="page-placeholder-num">{{ pageNumber }}</span>
      </div>
    </div>

    <p v-if="renderError" class="page-error">
      {{ renderError }}
      <el-button link type="primary" size="small" @click="resetAndRender">重试</el-button>
    </p>

    <PdfSelectionToolbar
      :visible="selectionVisible"
      :left="selectionLeft"
      :top="selectionTop"
      :below="selectionBelow"
      @action="handleToolbarAction"
      @highlight="handleHighlight"
      @close="hideSelection"
    />

    <PdfTranslatePopover
      :visible="translateVisible"
      :left="translateLeft"
      :top="translateTop"
      :state="translateState"
      :translation="translation"
      :error="translateError"
      @close="closeTranslate"
      @retry="retryTranslation"
      @save="saveTranslationAsKnowledge"
    />
  </div>
</template>

<style scoped>
.flow-page {
  position: relative;
  margin: 0 auto var(--space-6);
}

.page-surface {
  position: relative;
  margin: 0 auto;
  overflow: hidden;
  background-color: #fff;
  border-radius: 2px;
  box-shadow:
    0 1px 2px rgba(28, 32, 38, 0.06),
    0 12px 32px -18px rgba(28, 32, 38, 0.35);
}

.pdf-canvas-layer {
  display: block;
}

.pdf-annotation-layer {
  position: absolute;
  inset: 0;
  z-index: 1;
  pointer-events: none;
}

.pdf-highlight {
  position: absolute;
  padding: 0;
  cursor: pointer;
  pointer-events: auto;
  border: none;
  border-radius: 1px;
  transition: filter var(--duration-fast) var(--ease-standard);
}

.pdf-highlight:hover {
  filter: saturate(1.4) brightness(0.96);
}

/*
 * 文本层按 pdf.js 4.x 官方约定定位：字号与容器尺寸都由 span 内联的
 * calc(var(--scale-factor) * Npx) 决定，这里只提供绝对定位与透明文字等基础样式，
 * 不再覆盖 font-size / transform，避免文字层与画布错位。
 */
.pdf-text-layer {
  position: absolute;
  inset: 0;
  z-index: 2;
  overflow: clip;
  line-height: 1;
  text-align: initial;
  transform-origin: 0 0;
  text-size-adjust: none;
  forced-color-adjust: none;
}

.pdf-text-layer :deep(span),
.pdf-text-layer :deep(br) {
  position: absolute;
  color: transparent;
  white-space: pre;
  cursor: text;
  transform-origin: 0% 0%;
  user-select: text;
}

/* 原生选区：浅蓝半透明，紧贴每行文字；文字颜色由画布呈现，选中时不变色 */
.pdf-text-layer :deep(span::selection),
.pdf-text-layer :deep(br::selection) {
  color: transparent;
  background: rgba(74, 144, 226, 0.32);
  text-shadow: none;
}

.page-placeholder {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: #fbfaf7;
}

.page-placeholder-num {
  font-family: var(--font-family-mono, monospace);
  font-size: 12px;
  letter-spacing: 0.08em;
  color: #b9b3a6;
}

.page-error {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-danger);
  text-align: center;
}
</style>
