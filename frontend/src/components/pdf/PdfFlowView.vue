<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { PDFDocumentProxy } from 'pdfjs-dist'
import type {
  AnnotationColor,
  PaperAnnotation,
  PdfTextSelection,
  SelectionToolbarAction,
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
  /** 文献 id：划词翻译与保存为知识依赖它 */
  paperId: number
  /** 项目 id：0 表示全局文献，不支持保存为知识 */
  projectId?: number
  annotations?: PaperAnnotation[]
}

const props = withDefaults(defineProps<Props>(), {
  initialPage: 1,
  projectId: 0,
  annotations: () => [],
})

const emit = defineEmits<{
  pageChange: [pageNumber: number]
  selection: [selection: PdfTextSelection]
  selectAnnotation: [annotation: PaperAnnotation]
  action: [action: SelectionToolbarAction]
  highlight: [color: AnnotationColor]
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

const pageCount = computed(() => props.doc.numPages)
const pages = computed(() => Array.from({ length: pageCount.value }, (_, index) => index + 1))
const pageWidth = computed(() => {
  const base = Math.max(containerWidth.value - HORIZONTAL_PADDING * 2, MIN_PAGE_WIDTH)
  return Math.round(base * props.zoom)
})

/** 滚动时按"页面顶部越过容器 1/3 高度"判定当前页 */
function resolveCurrentPage(): number {
  const container = scrollRef.value
  if (!container) {
    return currentPage.value
  }
  const anchor = container.scrollTop + container.clientHeight * 0.33
  let current = 1
  for (const [page, el] of pageEls) {
    if (el.offsetTop <= anchor) {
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
    const next = resolveCurrentPage()
    if (next !== currentPage.value) {
      currentPage.value = next
      emit('pageChange', next)
    }
  })
}

/** 目录跳转：把目标页顶对齐到容器顶部（留一点呼吸空间） */
function scrollToPage(pageNumber: number, smooth = true): void {
  const container = scrollRef.value
  const target = pageEls.get(Math.trunc(pageNumber))
  if (!container || !target) {
    return
  }
  container.scrollTo({
    top: Math.max(target.offsetTop - 28, 0),
    behavior: smooth ? 'smooth' : 'auto',
  })
  currentPage.value = pageNumber
  emit('pageChange', pageNumber)
}

function setPageRef(page: number, instance: unknown): void {
  const el = (instance as { $el?: HTMLElement } | null)?.$el
  if (el) {
    pageEls.set(page, el)
  } else {
    pageEls.delete(page)
  }
}

function handlePageRendered(page: number, height: number): void {
  if (page === 1 && pageWidth.value > 0) {
    aspect.value = height / pageWidth.value
  }
}

function forwardSelection(payload: PdfTextSelection): void {
  emit('selection', payload)
}

function forwardSelectAnnotation(annotation: PaperAnnotation): void {
  emit('selectAnnotation', annotation)
}

function forwardAction(action: SelectionToolbarAction): void {
  emit('action', action)
}

function forwardHighlight(color: AnnotationColor): void {
  emit('highlight', color)
}

function measure(): void {
  const width = scrollRef.value?.clientWidth ?? 0
  if (width !== containerWidth.value) {
    containerWidth.value = width
  }
}

watch(
  () => props.initialPage,
  (value) => {
    if (value > 0) {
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
    pageRefTimer = window.setTimeout(() => scrollToPage(props.initialPage, false), 60)
  },
)

onMounted(async () => {
  measure()
  if (typeof ResizeObserver !== 'undefined' && scrollRef.value) {
    resizeObserver = new ResizeObserver(measure)
    resizeObserver.observe(scrollRef.value)
  }
  await nextTick()
  window.setTimeout(() => scrollToPage(props.initialPage, false), 80)
})

onBeforeUnmount(() => {
  window.clearTimeout(pageRefTimer)
  window.cancelAnimationFrame(scrollFrame)
  resizeObserver?.disconnect()
  resizeObserver = null
  pageEls.clear()
})

defineExpose({ scrollToPage })
</script>

<template>
  <div ref="scrollRef" class="pdf-flow" @scroll.passive="handleScroll">
    <div class="flow-track">
      <PdfFlowPage
        v-for="page in pages"
        :key="`${page}-${pageWidth}`"
        :ref="(el) => setPageRef(page, el)"
        :doc="doc"
        :page-number="page"
        :width="pageWidth"
        :aspect="aspect"
        :paper-id="paperId"
        :project-id="projectId"
        :annotations="annotations"
        @selection="forwardSelection"
        @select-annotation="forwardSelectAnnotation"
        @action="forwardAction"
        @highlight="forwardHighlight"
        @rendered="handlePageRendered"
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
  background-color: #f4f1ea;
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
  color: #a39c8d;
}
</style>
