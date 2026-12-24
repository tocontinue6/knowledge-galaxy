<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { PDFDocumentProxy } from 'pdfjs-dist'
import type {
  AnnotationType,
  NormalizedPoint,
  NormalizedRect,
  PaperAnnotation,
  PdfEvidenceFocus,
  PdfTextSelection,
} from '@/types/annotation'
import PdfFlowPage from './PdfFlowPage.vue'

/**
 * 连续滚动阅读视图：全部页面纵向堆叠，滚动定位当前页；
 * 页面由 PdfFlowPage 懒渲染，缩放或容器宽度变化时整列重排。
 */
interface Props {
  doc: PDFDocumentProxy
  zoom: number
  /** 打开时定位到的物理页序号（1 起） */
  initialPage?: number
  /** 文献 id：划词翻译依赖它 */
  paperId: number
  annotations?: PaperAnnotation[]
  evidenceFocus?: PdfEvidenceFocus | null
  /** 当前批注绘制工具：区域框选 / 墨迹，null 表示普通阅读模式 */
  activeTool?: 'AREA' | 'INK' | null
}

const props = withDefaults(defineProps<Props>(), {
  initialPage: 1,
  annotations: () => [],
  evidenceFocus: null,
  activeTool: null,
})

const emit = defineEmits<{
  pageChange: [pageNumber: number]
  selection: [selection: PdfTextSelection]
  selectAnnotation: [annotation: PaperAnnotation]
  translation: [payload: { sourceText: string; translation: string }]
  ask: []
  create: [type: AnnotationType]
  translateAnnotate: []
  drawArea: [pageNumber: number, rect: NormalizedRect]
  drawInk: [pageNumber: number, points: NormalizedPoint[]]
  annotationFallback: [annotationId: number, status: 'matched' | 'not-found']
  evidenceStatus: [pageNumber: number, status: 'matched' | 'not-found', count: number]
}>()

/** 页面两侧留白：阅读区越窄文本越紧凑，接近 Zotero 的版面观感 */
const HORIZONTAL_PADDING = 56
const MIN_PAGE_WIDTH = 320
/** 默认 A4 比例，第一页渲染完成后用真实比例替换 */
const DEFAULT_ASPECT = 1.414

const scrollRef = ref<HTMLDivElement | null>(null)
const pageEls = new Map<number, HTMLElement>()
const containerWidth = ref(0)
const aspect = ref(DEFAULT_ASPECT)
const currentPage = ref(1)

let resizeObserver: ResizeObserver | null = null
let scrollFrame = 0
let pageRefTimer = 0
/** 初始定位目标页：页面渲染与宽度变化会改变页偏移，需多次校正直到对齐 */
let locateTarget = 0
let locateTimers: number[] = []
/** 程序化滚动（目录跳转/初始定位）期间忽略滚动监听，避免中间页码回写造成来回跳动 */
let programmaticScrolling = false
let programmaticTimer = 0

function lockScrollEvents(durationMs: number): void {
  programmaticScrolling = true
  window.clearTimeout(programmaticTimer)
  programmaticTimer = window.setTimeout(() => {
    programmaticScrolling = false
  }, durationMs)
}

const pageCount = computed(() => props.doc.numPages)
const pages = computed(() => Array.from({ length: pageCount.value }, (_, index) => index + 1))
const pageWidth = computed(() => {
  const base = Math.max(containerWidth.value - HORIZONTAL_PADDING * 2, MIN_PAGE_WIDTH)
  return Math.round(base * props.zoom)
})

/** 相对滚动容器计算页顶位置，避免 offsetParent 不在容器内时偏移 */
function pageOffsetTop(el: HTMLElement, container: HTMLElement): number {
  return el.getBoundingClientRect().top - container.getBoundingClientRect().top + container.scrollTop
}

/** 滚动时按"页面顶部越过容器 1/3 高度"判定当前页 */
function resolveCurrentPage(): number {
  const container = scrollRef.value
  if (!container) {
    return currentPage.value
  }
  const anchor = container.scrollTop + container.clientHeight * 0.33
  // 页面元素按页码升序判断；过滤已卸载的旧节点，避免顺序错乱或零尺寸元素误判
  const entries = Array.from(pageEls.entries())
    .filter(([, el]) => el.isConnected)
    .sort((a, b) => a[0] - b[0])
  if (entries.length === 0) {
    return currentPage.value
  }
  let current = entries[0][0]
  for (const [page, el] of entries) {
    if (pageOffsetTop(el, container) <= anchor) {
      current = page
    } else {
      break
    }
  }
  return current
}

function handleScroll(): void {
  if (scrollFrame) {
    return
  }
  scrollFrame = window.requestAnimationFrame(() => {
    scrollFrame = 0
    // 程序化滚动期间不根据中间位置回写页码，等待滚动落到目标页
    if (programmaticScrolling) {
      return
    }
    // 用户手动滚动后放弃尚未完成的批注定位校正
    clearAnnotationLocate()
    const next = resolveCurrentPage()
    if (next !== currentPage.value) {
      currentPage.value = next
      // 初始定位未完成时不上报，避免把父级目标页码改回第 1 页
      if (locateTarget <= 0) {
        emit('pageChange', next)
      }
    }
  })
}

function clearLocateTimers(): void {
  locateTimers.forEach((timer) => window.clearTimeout(timer))
  locateTimers = []
}

/** 定位到目标页；对齐后结束校正，未对齐则等待下一次校正机会 */
function applyInitialLocate(): void {
  if (locateTarget <= 0) {
    return
  }
  const container = scrollRef.value
  const target = pageEls.get(locateTarget)
  if (!container || !target) {
    return
  }
  lockScrollEvents(150)
  container.scrollTo({
    top: Math.max(pageOffsetTop(target, container) - 28, 0),
    behavior: 'auto',
  })
  currentPage.value = locateTarget
  emit('pageChange', locateTarget)
  if (resolveCurrentPage() === locateTarget) {
    locateTarget = 0
    clearLocateTimers()
  }
}

/** 初始定位：布局稳定前页高会变化，按多个时间点重试直到真正停在目标页 */
function scheduleInitialLocate(page: number): void {
  locateTarget = Math.max(Math.trunc(page), 1)
  clearLocateTimers()
  ;[0, 120, 400, 900, 1600].forEach((delay) => {
    locateTimers.push(
      window.setTimeout(() => {
        applyInitialLocate()
      }, delay),
    )
  })
}

/** 目录跳转：把目标页顶对齐到容器顶部（留一点呼吸空间） */
function scrollToPage(pageNumber: number, smooth = true): void {
  const container = scrollRef.value
  const target = pageEls.get(Math.trunc(pageNumber))
  if (!container || !target) {
    return
  }
  // 用户显式跳页时取消尚未完成的初始定位校正
  locateTarget = 0
  clearLocateTimers()
  clearAnnotationLocate()
  lockScrollEvents(smooth ? 700 : 150)
  container.scrollTo({
    top: Math.max(pageOffsetTop(target, container) - 28, 0),
    behavior: smooth ? 'smooth' : 'auto',
  })
  currentPage.value = pageNumber
  emit('pageChange', pageNumber)
}

/** 批注几何中心的归一化锚点：优先使用矩形坐标，其次墨迹路径包围盒 */
function resolveAnnotationAnchor(annotation: PaperAnnotation): { x: number; y: number } | null {
  const rects = annotation.rects ?? []
  if (rects.length > 0) {
    let minX = Number.POSITIVE_INFINITY
    let maxX = Number.NEGATIVE_INFINITY
    let minY = Number.POSITIVE_INFINITY
    let maxY = Number.NEGATIVE_INFINITY
    for (const rect of rects) {
      const x = Number(rect.x)
      const y = Number(rect.y)
      const width = Number(rect.width)
      const height = Number(rect.height)
      if (!Number.isFinite(x) || !Number.isFinite(y) || !Number.isFinite(width) || !Number.isFinite(height)) {
        continue
      }
      minX = Math.min(minX, x)
      minY = Math.min(minY, y)
      maxX = Math.max(maxX, x + width)
      maxY = Math.max(maxY, y + height)
    }
    if (Number.isFinite(minX) && Number.isFinite(minY)) {
      return { x: (minX + maxX) / 2, y: (minY + maxY) / 2 }
    }
  }
  const rawPaths = annotation.extra?.inkPaths
  if (Array.isArray(rawPaths)) {
    let minX = Number.POSITIVE_INFINITY
    let maxX = Number.NEGATIVE_INFINITY
    let minY = Number.POSITIVE_INFINITY
    let maxY = Number.NEGATIVE_INFINITY
    for (const rawPath of rawPaths) {
      if (!Array.isArray(rawPath)) {
        continue
      }
      for (const point of rawPath) {
        const x = Number((point as { x?: unknown } | null)?.x)
        const y = Number((point as { y?: unknown } | null)?.y)
        if (!Number.isFinite(x) || !Number.isFinite(y)) {
          continue
        }
        minX = Math.min(minX, x)
        minY = Math.min(minY, y)
        maxX = Math.max(maxX, x)
        maxY = Math.max(maxY, y)
      }
    }
    if (Number.isFinite(minX) && Number.isFinite(minY)) {
      return { x: (minX + maxX) / 2, y: (minY + maxY) / 2 }
    }
  }
  return null
}

/** 待定位的批注位置：页面渲染会改变页高，需要在多个时间点按真实页高重新校正 */
let annotationLocatePage = 0
let annotationLocateRatio = 0
let annotationLocateTop = 0
let annotationLocateTimers: number[] = []

function clearAnnotationLocate(): void {
  annotationLocatePage = 0
  annotationLocateTimers.forEach((timer) => window.clearTimeout(timer))
  annotationLocateTimers = []
}

/** 把批注所在垂直位置滚动到视口中间 */
function applyAnnotationLocate(): void {
  if (annotationLocatePage <= 0) {
    return
  }
  const container = scrollRef.value
  const pageEl = pageEls.get(annotationLocatePage)
  if (!container || !pageEl) {
    return
  }
  const height = pageEl.getBoundingClientRect().height
  const maxTop = Math.max(container.scrollHeight - container.clientHeight, 0)
  const top = pageOffsetTop(pageEl, container) + annotationLocateRatio * height - container.clientHeight / 2
  const next = Math.min(Math.max(top, 0), maxTop)
  annotationLocateTop = next
  lockScrollEvents(600)
  container.scrollTo({ top: next, behavior: 'auto' })
  currentPage.value = annotationLocatePage
  emit('pageChange', annotationLocatePage)
}

/** 批注定位：滚动到批注在页内的具体位置（无几何坐标时回退到所在页顶部） */
function scrollToAnnotation(annotation: PaperAnnotation, smooth = true): void {
  const pageNumberValue = Math.trunc(annotation.pageNumber)
  const container = scrollRef.value
  const pageEl = pageEls.get(pageNumberValue)
  const anchor = resolveAnnotationAnchor(annotation)
  if (!container || !pageEl || !anchor) {
    scrollToPage(annotation.pageNumber, smooth)
    return
  }
  // 取消尚未完成的初始定位与上一次批注定位
  locateTarget = 0
  clearLocateTimers()
  clearAnnotationLocate()
  annotationLocatePage = pageNumberValue
  annotationLocateRatio = Math.min(Math.max(anchor.y, 0), 1)
  applyAnnotationLocate()
  // 目标页可能尚未完成渲染导致页高是占位高度，待渲染完成后按真实页高再校正
  ;[120, 400, 900].forEach((delay) => {
    annotationLocateTimers.push(
      window.setTimeout(() => {
        if (annotationLocatePage <= 0) {
          return
        }
        const current = scrollRef.value
        // 用户已手动滚动离开时放弃后续校正，避免把视图拉回
        if (current && Math.abs(current.scrollTop - annotationLocateTop) > 6) {
          clearAnnotationLocate()
          return
        }
        applyAnnotationLocate()
      }, delay),
    )
  })
  annotationLocateTimers.push(
    window.setTimeout(() => {
      if (annotationLocatePage === pageNumberValue) {
        annotationLocatePage = 0
      }
    }, 2000),
  )
}

function setPageRef(page: number, instance: unknown): void {
  const exposed = instance as { rootElement?: HTMLElement | null } | null
  const el = exposed?.rootElement ?? (instance as { $el?: HTMLElement } | null)?.$el
  if (el instanceof HTMLElement) {
    pageEls.set(page, el)
  } else {
    pageEls.delete(page)
  }
}

function handlePageRendered(page: number, height: number): void {
  if (page === 1 && pageWidth.value > 0) {
    aspect.value = height / pageWidth.value
  }
  // 首屏页面渲染会修正页高，按真实高度重新校正初始定位
  applyInitialLocate()
  if (annotationLocatePage === page) {
    applyAnnotationLocate()
  }
}

function forwardSelection(payload: PdfTextSelection): void {
  emit('selection', payload)
}

function forwardSelectAnnotation(annotation: PaperAnnotation): void {
  emit('selectAnnotation', annotation)
}

function forwardTranslation(payload: { sourceText: string; translation: string }): void {
  emit('translation', payload)
}

function forwardAsk(): void {
  emit('ask')
}

function forwardCreate(type: AnnotationType): void {
  emit('create', type)
}

function forwardTranslateAnnotate(): void {
  emit('translateAnnotate')
}

function forwardDrawArea(pageNumber: number, rect: NormalizedRect): void {
  emit('drawArea', pageNumber, rect)
}

function forwardDrawInk(pageNumber: number, points: NormalizedPoint[]): void {
  emit('drawInk', pageNumber, points)
}

function forwardAnnotationFallback(annotationId: number, status: 'matched' | 'not-found'): void {
  emit('annotationFallback', annotationId, status)
}

function forwardEvidenceStatus(
  pageNumber: number,
  status: 'matched' | 'not-found',
  count: number,
): void {
  emit('evidenceStatus', pageNumber, status, count)
}

function measure(): void {
  const width = scrollRef.value?.clientWidth ?? 0
  if (width !== containerWidth.value) {
    containerWidth.value = width
    // 页宽变化会整体重排，重新对齐初始目标页
    if (locateTarget > 0) {
      void nextTick(() => applyInitialLocate())
    }
  }
}

watch(
  () => props.initialPage,
  (value) => {
    if (value > 0) {
      window.clearTimeout(pageRefTimer)
      pageRefTimer = window.setTimeout(() => scrollToPage(value, false), 60)
    }
  },
)

watch(
  () => props.doc,
  async () => {
    pageEls.clear()
    aspect.value = DEFAULT_ASPECT
    currentPage.value = 1
    measure()
    await nextTick()
    scheduleInitialLocate(props.initialPage)
  },
)

onMounted(async () => {
  measure()
  if (typeof ResizeObserver !== 'undefined' && scrollRef.value) {
    resizeObserver = new ResizeObserver(measure)
    resizeObserver.observe(scrollRef.value)
  }
  await nextTick()
  scheduleInitialLocate(props.initialPage)
})

onBeforeUnmount(() => {
  window.clearTimeout(pageRefTimer)
  window.clearTimeout(programmaticTimer)
  window.cancelAnimationFrame(scrollFrame)
  clearLocateTimers()
  clearAnnotationLocate()
  resizeObserver?.disconnect()
  resizeObserver = null
  pageEls.clear()
})

defineExpose({ scrollToPage, scrollToAnnotation })
</script>

<template>
  <div ref="scrollRef" class="pdf-flow" @scroll.passive="handleScroll">
    <div class="flow-track">
      <PdfFlowPage
        v-for="page in pages"
        :key="page"
        :ref="(el) => setPageRef(page, el)"
        :doc="doc"
        :page-number="page"
        :width="pageWidth"
        :aspect="aspect"
        :paper-id="paperId"
        :annotations="annotations"
        :evidence-focus="evidenceFocus"
        :active-tool="activeTool"
        @selection="forwardSelection"
        @select-annotation="forwardSelectAnnotation"
        @translation="forwardTranslation"
        @ask="forwardAsk"
        @create="forwardCreate"
        @translate-annotate="forwardTranslateAnnotate"
        @draw-area="forwardDrawArea"
        @draw-ink="forwardDrawInk"
        @annotation-fallback="forwardAnnotationFallback"
        @rendered="handlePageRendered"
        @evidence-status="forwardEvidenceStatus"
      />
    </div>
    <p class="flow-tail">— 全文完 · 共 {{ pageCount }} 页 —</p>
  </div>
</template>

<style scoped>
.pdf-flow {
  flex: 1;
  min-width: 0;
  height: 100%;
  overflow-y: auto;
  overflow-x: hidden;
  scrollbar-gutter: stable;
  background-color: var(--color-bg-subtle);
}

.flow-track {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 100%;
  padding: var(--space-5) 0 0;
}

.flow-tail {
  padding: 0 0 var(--space-7);
  margin: 0;
  font-family: var(--font-family-mono, monospace);
  font-size: 11px;
  letter-spacing: 0.12em;
  text-align: center;
  color: var(--color-text-tertiary);
}
</style>
