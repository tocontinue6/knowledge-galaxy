<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { TextLayer } from 'pdfjs-dist'
import type { PDFDocumentProxy, RenderTask } from 'pdfjs-dist'
import type {
  AnnotationType,
  NormalizedPoint,
  NormalizedRect,
  PaperAnnotation,
  PdfEvidenceFocus,
  PdfTextSelection,
} from '@/types/annotation'
import { ANNOTATION_TYPE_LABELS, annotationColorOf, annotationTintAlpha } from '@/types/annotation'
import { assistPaperSelection } from '@/api/annotation'
import { isApiError } from '@/request/error'
import PdfSelectionPanel from './PdfSelectionPanel.vue'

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
  /** 文献 id：划词翻译依赖它 */
  paperId: number
  annotations?: PaperAnnotation[]
  /** 图谱证据定位：仅在文本层真实匹配到摘录时高亮 */
  evidenceFocus?: PdfEvidenceFocus | null
  /** 当前批注绘制工具：区域框选 / 墨迹，null 表示普通阅读模式 */
  activeTool?: 'AREA' | 'INK' | null
}

const props = withDefaults(defineProps<Props>(), {
  annotations: () => [],
  evidenceFocus: null,
  activeTool: null,
})

const emit = defineEmits<{
  selection: [selection: PdfTextSelection]
  selectAnnotation: [annotation: PaperAnnotation]
  /** 划词翻译完成：携带原文与译文，供批注保存时一并落库 */
  translation: [payload: { sourceText: string; translation: string }]
  ask: []
  create: [type: AnnotationType]
  /** 将当前选区译文保存为批注 */
  translateAnnotate: []
  drawArea: [pageNumber: number, rect: NormalizedRect]
  drawInk: [pageNumber: number, points: NormalizedPoint[]]
  annotationFallback: [annotationId: number, status: 'matched' | 'not-found']
  rendered: [pageNumber: number, height: number]
  evidenceStatus: [pageNumber: number, status: 'matched' | 'not-found', count: number]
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
const evidenceRects = ref<NormalizedRect[]>([])
/** 当前页 PDF 点尺寸（未缩放），用于批注锚点记录与降级换算 */
const pageSize = ref<{ width: number; height: number }>({ width: 0, height: 0 })
/** 坐标缺失时按原文锚点在文本层匹配出的降级矩形：annotationId -> rects */
const fallbackRects = ref<Record<number, NormalizedRect[]>>({})

/** 区域框选/墨迹绘制状态 */
const drawing = ref(false)
const draftArea = ref<NormalizedRect | null>(null)
const draftInk = ref<NormalizedPoint[]>([])
let drawStart: NormalizedPoint | null = null
const draftInkPoints = computed(() =>
  draftInk.value
    .map((point) => `${(point.x * 100).toFixed(3)},${(point.y * 100).toFixed(3)}`)
    .join(' '),
)

const pendingSelection = ref<PdfTextSelection | null>(null)

/** 选区悬浮面板尺寸估值：左右夹紧与上下翻转均按此计算 */
const PANEL_WIDTH = 360
const PANEL_HALF_WIDTH = PANEL_WIDTH / 2
const PANEL_TOOLBAR_HEIGHT = 44
/** 译文头部 + 工具条 + 内边距的估算高度，用于换算译文区可用高度 */
const PANEL_CHROME_HEIGHT = 96
const TRANSLATE_BODY_MAX = 220
const TRANSLATE_BODY_MIN = 80
const PANEL_GAP = 10
const VIEWPORT_PADDING = 8

const placeholderHeight = computed(() => Math.round(props.width * props.aspect))

/** 划词翻译：停止拖动 300ms 后自动请求；请求序号用于丢弃过期结果 */
const AUTO_TRANSLATE_DELAY = 300
const TRANSLATE_MIN_LENGTH = 2
/** 同一段文本的译文缓存，连续选择同一句时不重复请求 */
const translationCache = new Map<string, string>()

const panelVisible = ref(false)
const panelLeft = ref(0)
const panelTop = ref(0)
const panelPlacement = ref<'above' | 'below'>('above')
const panelBodyMaxHeight = ref(TRANSLATE_BODY_MAX)
/** 锚定选区的 Range 副本：滚动后据此重算位置，不依赖会被浏览器改动的实时选区 */
let panelRange: Range | null = null
const translateVisible = ref(false)
const translateState = ref<'loading' | 'success' | 'error'>('loading')
const translation = ref('')
const translateError = ref('')
let translateTimer = 0
let translateSeq = 0
let translateText = ''
/** 滚动重排的帧句柄，避免每个滚动事件都强制同步布局 */
let scrollFrame = 0
/** 阅读区滚动容器，用于判定面板的可视边界 */
let viewportEl: HTMLElement | null = null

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

interface PanelAnchor {
  left: number
  top: number
  placement: 'above' | 'below'
  bodyMaxHeight: number
}

/**
 * 选区悬浮面板锚点：优先贴在选区上方（译文在上、批注操作在下），
 * 上方空间不足时翻到选区下方，并按可视区剩余空间压缩译文区高度。
 */
function resolvePanelAnchor(range: Range): PanelAnchor | null {
  const root = rootRef.value
  if (!root) {
    return null
  }
  const rect = range.getBoundingClientRect()
  // 文本层重渲染后 Range 失效会返回全零矩形，此时不给出锚点
  if (rect.width === 0 && rect.height === 0) {
    return null
  }
  const rootRect = root.getBoundingClientRect()
  const pageWidth = root.clientWidth || props.width
  const anchorX = rect.left - rootRect.left + rect.width / 2
  const maxLeft = Math.max(pageWidth - PANEL_HALF_WIDTH - VIEWPORT_PADDING, PANEL_HALF_WIDTH)
  const left = Math.min(Math.max(anchorX, PANEL_HALF_WIDTH + VIEWPORT_PADDING), maxLeft)

  const viewportRect = (viewportEl ?? root).getBoundingClientRect()
  const spaceAbove = rect.top - viewportRect.top - PANEL_GAP
  const spaceBelow = viewportRect.bottom - rect.bottom - PANEL_GAP
  const estimatedHeight = translateVisible.value
    ? PANEL_CHROME_HEIGHT + TRANSLATE_BODY_MAX
    : PANEL_TOOLBAR_HEIGHT + 16
  const placement: 'above' | 'below' =
    spaceAbove >= estimatedHeight || spaceAbove >= spaceBelow ? 'above' : 'below'
  const available = Math.max(
    placement === 'above' ? spaceAbove : spaceBelow,
    TRANSLATE_BODY_MIN + PANEL_CHROME_HEIGHT,
  )
  const bodyMaxHeight = Math.min(
    TRANSLATE_BODY_MAX,
    Math.max(TRANSLATE_BODY_MIN, available - PANEL_CHROME_HEIGHT),
  )
  const top =
    placement === 'above'
      ? rect.top - rootRect.top - PANEL_GAP
      : rect.bottom - rootRect.top + PANEL_GAP
  return { left, top, placement, bodyMaxHeight }
}

/** 向上查找可滚动的阅读区容器，作为悬浮面板的可见边界 */
function resolveViewportEl(): HTMLElement | null {
  let el = rootRef.value?.parentElement ?? null
  while (el) {
    const overflowY = window.getComputedStyle(el).overflowY
    if (overflowY === 'auto' || overflowY === 'scroll') {
      return el
    }
    el = el.parentElement
  }
  return null
}

/** 依据锚定 Range 重算面板位置：返回 false 表示选区已失效 */
function refreshPanelAnchor(): boolean {
  if (!panelRange) {
    return false
  }
  const anchor = resolvePanelAnchor(panelRange)
  if (!anchor) {
    return false
  }
  panelLeft.value = anchor.left
  panelTop.value = anchor.top
  panelPlacement.value = anchor.placement
  panelBodyMaxHeight.value = anchor.bodyMaxHeight
  return true
}

/** 锚定选区是否仍有可见部分：完全滚出可视区才收起面板 */
function isRangeVisible(): boolean {
  const anchorEl = viewportEl ?? rootRef.value
  if (!panelRange || !anchorEl) {
    return false
  }
  const rect = panelRange.getBoundingClientRect()
  const viewportRect = anchorEl.getBoundingClientRect()
  return rect.bottom > viewportRect.top && rect.top < viewportRect.bottom
}

/** 收起选区悬浮面板，同时丢弃进行中的翻译响应 */
function closePanel(): void {
  translateSeq += 1
  translateVisible.value = false
  translateState.value = 'loading'
  translateError.value = ''
  panelVisible.value = false
  panelRange = null
  panelPlacement.value = 'above'
  panelBodyMaxHeight.value = TRANSLATE_BODY_MAX
}

/** 请求翻译：序号机制保证新选区结果不会被旧响应覆盖 */
function requestTranslation(text: string, range: Range | null): void {
  translateText = text
  if (range) {
    panelRange = range
  }
  translateVisible.value = true
  refreshPanelAnchor()
  const key = text.replace(/\s+/g, ' ').trim()
  const cached = translationCache.get(key)
  if (cached) {
    translation.value = cached
    translateState.value = 'success'
    emit('translation', { sourceText: text, translation: cached })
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
      emit('translation', { sourceText: text, translation: result.text })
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
    const range = current.getRangeAt(0).cloneRange()
    if (resolvePanelAnchor(range)) {
      requestTranslation(text, range)
    }
  }, AUTO_TRANSLATE_DELAY)
}

function handleSelectionChange(): void {
  if (props.activeTool) {
    return
  }
  const selection = window.getSelection()
  if (!selection || selection.isCollapsed) {
    window.clearTimeout(translateTimer)
    if (panelVisible.value) {
      closePanel()
    }
    return
  }
  if (!isSelectionInPage(selection)) {
    return
  }
  scheduleAutoTranslate(selection)
}

function retryTranslation(): void {
  if (!translateText || !panelRange) {
    return
  }
  requestTranslation(translateText, panelRange)
}

/** 页内批注几何：按类型渲染高亮/下划线/文字批注/区域框选；便签无页内几何，墨迹单独用 SVG 渲染 */
const highlightGroups = computed(() => {
  const groups: Array<{
    key: string
    opacity: number
    items: Array<{
      key: string
      annotation: PaperAnnotation
      style: Record<string, string>
      kind: string
      isFallback: boolean
    }>
  }> = []
  for (const annotation of props.annotations) {
    if (annotation.pageNumber !== props.pageNumber) {
      continue
    }
    const type: AnnotationType = annotation.annotationType ?? 'HIGHLIGHT'
    if (type === 'NOTE' || type === 'INK') {
      continue
    }
    const ownRects = annotation.rects && annotation.rects.length > 0 ? annotation.rects : []
    // 坐标缺失时使用文本锚点降级匹配结果，仍无结果则不渲染（由侧栏提示定位失效）
    const rects = ownRects.length > 0 ? ownRects : (fallbackRects.value[annotation.id] ?? [])
    if (rects.length === 0) {
      continue
    }
    const isFallback = ownRects.length === 0
    const color = annotationColorOf(annotation.color)
    const items: Array<{
      key: string
      annotation: PaperAnnotation
      style: Record<string, string>
      kind: string
      isFallback: boolean
    }> = []
    rects.forEach((rect, index) => {
      const style: Record<string, string> = {
        left: `${rect.x * 100}%`,
        top: `${rect.y * 100}%`,
        width: `${rect.width * 100}%`,
        height: `${rect.height * 100}%`,
      }
      if (type === 'UNDERLINE') {
        style.backgroundColor = 'transparent'
        style.borderBottom = `2px solid ${color.solid}`
      } else if (type === 'AREA') {
        style.backgroundColor = color.tint
        style.boxShadow = `inset 0 0 0 1.5px ${color.solid}`
      } else {
        style.backgroundColor = color.solid
      }
      items.push({
        key: `${annotation.id}-${index}`,
        annotation,
        style,
        kind: type === 'TEXT' ? 'highlight' : type.toLowerCase(),
        isFallback,
      })
    })
    // 高亮类批注统一按批注整体设置透明度，同一批注的重叠矩形不会叠加变深
    const layered = type !== 'UNDERLINE' && type !== 'AREA'
    groups.push({
      key: `annotation-${annotation.id}`,
      opacity: layered ? annotationTintAlpha(annotation.color) : 1,
      items,
    })
  }
  return groups
})

/** 页内批注编号角标：与侧栏标注编号一致，取每条批注首个文本矩形的左上角定位 */
const annotationBadges = computed(() => {
  const result: Array<{
    key: string
    annotation: PaperAnnotation
    number: number
    style: Record<string, string>
  }> = []
  props.annotations.forEach((annotation, index) => {
    if (annotation.pageNumber !== props.pageNumber) {
      return
    }
    const type: AnnotationType = annotation.annotationType ?? 'HIGHLIGHT'
    if (type === 'NOTE' || type === 'INK') {
      return
    }
    const ownRects = annotation.rects && annotation.rects.length > 0 ? annotation.rects : []
    const rects = ownRects.length > 0 ? ownRects : (fallbackRects.value[annotation.id] ?? [])
    if (rects.length === 0) {
      return
    }
    const first = [...rects].sort((a, b) => a.y - b.y || a.x - b.x)[0]
    result.push({
      key: `badge-${annotation.id}`,
      annotation,
      number: index + 1,
      style: {
        left: `${first.x * 100}%`,
        top: `${first.y * 100}%`,
        backgroundColor: annotationColorOf(annotation.color).solid,
      },
    })
  })
  return result
})

/** 墨迹批注：extra.inkPaths 为归一化点序列，转成 viewBox 0-100 的 SVG 折线 */
const inkPaths = computed(() => {
  const result: Array<{
    key: string
    annotation: PaperAnnotation
    lines: string[]
    color: string
  }> = []
  for (const annotation of props.annotations) {
    if (annotation.pageNumber !== props.pageNumber) {
      continue
    }
    if ((annotation.annotationType ?? 'HIGHLIGHT') !== 'INK') {
      continue
    }
    const rawPaths = annotation.extra?.inkPaths
    if (!Array.isArray(rawPaths)) {
      continue
    }
    const lines: string[] = []
    for (const rawPath of rawPaths) {
      if (!Array.isArray(rawPath) || rawPath.length < 2) {
        continue
      }
      const points = rawPath
        .map((point) => {
          const x = Number(point?.x ?? 0)
          const y = Number(point?.y ?? 0)
          return `${(x * 100).toFixed(3)},${(y * 100).toFixed(3)}`
        })
        .join(' ')
      if (points) {
        lines.push(points)
      }
    }
    if (lines.length === 0) {
      continue
    }
    result.push({
      key: `ink-${annotation.id}`,
      annotation,
      lines,
      color: annotationColorOf(annotation.color).solid,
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
  closePanel()
}

function clamp01(value: number): number {
  if (value < 0) {
    return 0
  }
  return value > 1 ? 1 : value
}

interface RawRectBox {
  left: number
  top: number
  right: number
  bottom: number
}

/**
 * 合并同一行内相邻的碎片矩形：pdf.js 文本层按 span 切分，
 * 选区稍长时 getClientRects 会返回数百个碎矩形，触发后端数量上限并导致高亮渲染碎片化。
 */
function mergeLineBoxes(boxes: RawRectBox[]): RawRectBox[] {
  const sorted = [...boxes].sort((a, b) => a.top - b.top || a.left - b.left)
  const merged: RawRectBox[] = []
  for (const box of sorted) {
    const height = box.bottom - box.top
    const target = merged.find((item) => {
      const itemHeight = item.bottom - item.top
      const overlap = Math.min(box.bottom, item.bottom) - Math.max(box.top, item.top)
      if (overlap < Math.min(height, itemHeight) * 0.5) {
        return false
      }
      const gap = Math.max(box.left - item.right, item.left - box.right)
      return gap <= Math.max(height, itemHeight) * 1.2
    })
    if (target) {
      target.left = Math.min(target.left, box.left)
      target.top = Math.min(target.top, box.top)
      target.right = Math.max(target.right, box.right)
      target.bottom = Math.max(target.bottom, box.bottom)
    } else {
      merged.push({ ...box })
    }
  }
  return merged
}

function toNormalizedRects(boxes: RawRectBox[], pageRect: DOMRect): NormalizedRect[] {
  const rects: NormalizedRect[] = []
  for (const box of mergeLineBoxes(boxes)) {
    const left = clamp01(box.left / pageRect.width)
    const top = clamp01(box.top / pageRect.height)
    const right = clamp01(box.right / pageRect.width)
    const bottom = clamp01(box.bottom / pageRect.height)
    const width = Number((right - left).toFixed(5))
    const height = Number((bottom - top).toFixed(5))
    if (width <= 0 || height <= 0) {
      continue
    }
    rects.push({ x: Number(left.toFixed(5)), y: Number(top.toFixed(5)), width, height })
  }
  return rects
}

/** 矩形集合转页内相对像素坐标，便于按行合并 */
function collectClientBoxes(range: Range, pageRect: DOMRect): RawRectBox[] {
  const boxes: RawRectBox[] = []
  for (const clientRect of Array.from(range.getClientRects())) {
    if (clientRect.width <= 1 || clientRect.height <= 1) {
      continue
    }
    boxes.push({
      left: clientRect.left - pageRect.left,
      top: clientRect.top - pageRect.top,
      right: clientRect.right - pageRect.left,
      bottom: clientRect.bottom - pageRect.top,
    })
  }
  return boxes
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
  const boxes: RawRectBox[] = []
  for (let index = 0; index < selection.rangeCount; index += 1) {
    const range = selection.getRangeAt(index)
    if (!pageElement.contains(range.commonAncestorContainer)) {
      continue
    }
    boxes.push(...collectClientBoxes(range, pageRect))
  }
  return toNormalizedRects(boxes, pageRect)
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
    pageSize.value = { width: baseViewport.width, height: baseViewport.height }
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
    applyEvidenceHighlight()
    applyAnnotationFallback()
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
  evidenceRects.value = []
  window.clearTimeout(translateTimer)
  closePanel()
  if (textLayerRef.value) {
    textLayerRef.value.innerHTML = ''
  }
  void renderPage()
}

function handleMouseUp(event: MouseEvent): void {
  if (props.activeTool) {
    return
  }
  // 点击悬浮面板内部（译文、按钮）不应重新计算选区
  if (event.target instanceof Element && event.target.closest('.selection-panel')) {
    return
  }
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
  const range = selection.getRangeAt(0)
  panelRange = range.cloneRange()
  // 新选区先隐藏旧译文，待延迟翻译命中后由译文区撑开并重新校准位置
  translateVisible.value = false
  translateSeq += 1
  translateState.value = 'loading'
  translateError.value = ''
  panelVisible.value = true
  if (!refreshPanelAnchor()) {
    hideSelection()
    return
  }
  const anchor = collectSelectionAnchor(selection)
  pendingSelection.value = {
    text,
    pageNumber: props.pageNumber,
    rects,
    prefixText: anchor.prefixText,
    suffixText: anchor.suffixText,
    pageWidth: pageSize.value.width || undefined,
    pageHeight: pageSize.value.height || undefined,
  }
  emit('selection', pendingSelection.value)
}

/** 提取选区前后文锚点：仅取选区起止所在文本节点的相邻字符，供坐标失效时降级匹配 */
function collectSelectionAnchor(selection: Selection): {
  prefixText?: string
  suffixText?: string
} {
  if (selection.rangeCount === 0) {
    return {}
  }
  const range = selection.getRangeAt(0)
  let prefixText = ''
  let suffixText = ''
  if (range.startContainer.nodeType === Node.TEXT_NODE) {
    const data = (range.startContainer as Text).data
    prefixText = data.slice(Math.max(0, range.startOffset - 40), range.startOffset)
  }
  if (range.endContainer.nodeType === Node.TEXT_NODE) {
    const data = (range.endContainer as Text).data
    suffixText = data.slice(range.endOffset, range.endOffset + 40)
  }
  return {
    prefixText: prefixText || undefined,
    suffixText: suffixText || undefined,
  }
}

/** 页面事件转归一化点坐标（相对页面表面，0-1） */
function toNormalizedPoint(event: MouseEvent): NormalizedPoint | null {
  const pageElement = pageRef.value
  if (!pageElement) {
    return null
  }
  const rect = pageElement.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) {
    return null
  }
  return {
    x: clamp01((event.clientX - rect.left) / rect.width),
    y: clamp01((event.clientY - rect.top) / rect.height),
  }
}

function handleSurfaceMouseDown(event: MouseEvent): void {
  hideSelection()
  if (!props.activeTool || !rendered.value) {
    return
  }
  const point = toNormalizedPoint(event)
  if (!point) {
    return
  }
  event.preventDefault()
  window.getSelection()?.removeAllRanges()
  drawing.value = true
  drawStart = point
  if (props.activeTool === 'AREA') {
    draftArea.value = { x: point.x, y: point.y, width: 0, height: 0 }
  } else {
    draftInk.value = [point]
  }
  window.addEventListener('mousemove', handleDrawMove)
  window.addEventListener('mouseup', handleDrawEnd)
}

function handleDrawMove(event: MouseEvent): void {
  if (!drawing.value) {
    return
  }
  const point = toNormalizedPoint(event)
  if (!point) {
    return
  }
  if (props.activeTool === 'AREA' && drawStart) {
    draftArea.value = {
      x: Math.min(drawStart.x, point.x),
      y: Math.min(drawStart.y, point.y),
      width: Math.abs(point.x - drawStart.x),
      height: Math.abs(point.y - drawStart.y),
    }
  } else if (props.activeTool === 'INK') {
    const last = draftInk.value[draftInk.value.length - 1]
    if (!last || Math.hypot(point.x - last.x, point.y - last.y) > 0.002) {
      draftInk.value = [...draftInk.value, point]
    }
  }
}

function handleDrawEnd(): void {
  if (!drawing.value) {
    return
  }
  drawing.value = false
  window.removeEventListener('mousemove', handleDrawMove)
  window.removeEventListener('mouseup', handleDrawEnd)
  if (props.activeTool === 'AREA' && draftArea.value) {
    const area = draftArea.value
    draftArea.value = null
    drawStart = null
    if (area.width > 0.01 && area.height > 0.01) {
      emit('drawArea', props.pageNumber, area)
    }
    return
  }
  if (props.activeTool === 'INK') {
    const points = draftInk.value
    draftInk.value = []
    drawStart = null
    if (points.length >= 2) {
      emit('drawInk', props.pageNumber, points)
    }
  }
}

function resetDraft(): void {
  drawing.value = false
  draftArea.value = null
  draftInk.value = []
  drawStart = null
  window.removeEventListener('mousemove', handleDrawMove)
  window.removeEventListener('mouseup', handleDrawEnd)
}

/**
 * 坐标缺失批注的降级定位：在文本层按原文锚点匹配，匹配到则生成淡色矩形，
 * 匹配不到则上报 not-found 由阅读器提示定位失效，绝不伪造位置。
 */
function applyAnnotationFallback(): void {
  const pageElement = pageRef.value
  const layer = textLayerRef.value
  if (!rendered.value || !pageElement || !layer) {
    return
  }
  const candidates = props.annotations.filter((annotation) => {
    if (annotation.pageNumber !== props.pageNumber) {
      return false
    }
    const type = annotation.annotationType ?? 'HIGHLIGHT'
    if (type === 'NOTE' || type === 'INK') {
      return false
    }
    if (annotation.rects && annotation.rects.length > 0) {
      return false
    }
    return Boolean(annotation.quote)
  })
  if (candidates.length === 0) {
    fallbackRects.value = {}
    return
  }
  const index = buildEvidenceTextIndex(layer)
  const next: Record<number, NormalizedRect[]> = {}
  for (const annotation of candidates) {
    const needle = normalizeEvidenceText(annotation.quote ?? '')
    if (!needle) {
      emit('annotationFallback', annotation.id, 'not-found')
      continue
    }
    const matchIndex = index.text.indexOf(needle)
    if (matchIndex < 0) {
      emit('annotationFallback', annotation.id, 'not-found')
      continue
    }
    const start = index.chars[matchIndex]
    const end = index.chars[matchIndex + needle.length - 1]
    const range = document.createRange()
    range.setStart(start.node, start.offset)
    range.setEnd(end.node, end.offset + end.length)
    const rects = normalizedRectsFromRange(range, pageElement)
    if (rects.length === 0) {
      emit('annotationFallback', annotation.id, 'not-found')
      continue
    }
    next[annotation.id] = rects
    emit('annotationFallback', annotation.id, 'matched')
  }
  fallbackRects.value = next
}

/** 判断鼠标是否落在阅读区滚动条上：点滚动条拖动不算点击空白处 */
function isScrollbarHit(element: HTMLElement, event: MouseEvent): boolean {
  const rect = element.getBoundingClientRect()
  const scrollbarX = element.offsetWidth - element.clientWidth
  if (scrollbarX > 0 && event.clientX >= rect.right - scrollbarX) {
    return true
  }
  const scrollbarY = element.offsetHeight - element.clientHeight
  return scrollbarY > 0 && event.clientY >= rect.bottom - scrollbarY
}

/** 点击悬浮面板以外的区域都收起面板；面板内部由 mousedown.prevent 保留选区 */
function handleDocumentMouseDown(event: MouseEvent): void {
  const target = event.target
  // 事件目标可能不是 Element（如文本节点、SVG 内部对象），先做类型收窄再判断
  if (target instanceof Element && target.closest('.selection-panel')) {
    return
  }
  // 拖动阅读区滚动条会先触发 mousedown，这里保留浮层，交给滚动逻辑跟随重定位
  if (viewportEl && isScrollbarHit(viewportEl, event)) {
    return
  }
  if (panelVisible.value) {
    closePanel()
  }
}

/** 阅读区滚动时面板跟随选区重定位，选区完全滚出可视区才收起 */
function handleScrollHide(): void {
  if (!panelVisible.value || scrollFrame) {
    return
  }
  scrollFrame = window.requestAnimationFrame(() => {
    scrollFrame = 0
    if (!panelVisible.value) {
      return
    }
    if (!refreshPanelAnchor() || !isRangeVisible()) {
      closePanel()
    }
  })
}

/** 批注类型按钮：高亮 / 下划线 / 文字批注 / 便签，由阅读器打开对应类型弹窗 */
function handleCreate(type: AnnotationType): void {
  if (!pendingSelection.value) {
    hideSelection()
    return
  }
  emit('create', type)
  hideSelection()
}

/** 提问按钮：交给阅读器打开 AI 弹框，方便针对选中内容继续提问 */
function handleAsk(): void {
  emit('ask')
  hideSelection()
}

/** 将译文添加为标注：交给阅读器打开批注弹窗并带入译文 */
function handleTranslateAnnotate(): void {
  if (!pendingSelection.value) {
    hideSelection()
    return
  }
  emit('translateAnnotate')
  hideSelection()
}

/** 批注悬停提示：优先批注内容，其次原文，最后类型名 */
function annotationTitle(annotation: PaperAnnotation): string {
  if (annotation.comment) {
    return annotation.comment
  }
  if (annotation.quote) {
    return annotation.quote
  }
  return ANNOTATION_TYPE_LABELS[annotation.annotationType ?? 'HIGHLIGHT'] ?? '批注'
}

function handleSelectAnnotation(annotation: PaperAnnotation): void {
  window.getSelection()?.removeAllRanges()
  hideSelection()
  emit('selectAnnotation', annotation)
}

interface EvidenceTextChar {
  node: Text
  offset: number
  length: number
}

const EVIDENCE_IGNORABLE_CHAR = /[\s\u00ad\u200b-\u200d\u2060\ufeff]/u
const EVIDENCE_SKIPPED_PUNCTUATION = /[-'"`’‘‛′“”″‟„‐‑‒–—―−﹣－]/u

/**
 * 证据与 PDF 文本统一规范化：
 * - NFKC 合并连字（如 ﬁ → fi）和全角字符
 * - 小写化，避免句首或连字符后大小写差异
 * - 去除空白、零宽字符、软连字符、引号/撇号及各类连字符，还原 PDF 换行或分栏断词
 */
function normalizeEvidenceChar(char: string): string {
  let output = ''
  for (const normalizedChar of char.normalize('NFKC').toLowerCase()) {
    if (
      EVIDENCE_IGNORABLE_CHAR.test(normalizedChar) ||
      EVIDENCE_SKIPPED_PUNCTUATION.test(normalizedChar)
    ) {
      continue
    }
    output += normalizedChar
  }
  return output
}

function normalizeEvidenceText(input: string): string {
  let output = ''
  for (const char of input) {
    output += normalizeEvidenceChar(char)
  }
  return output
}

function buildEvidenceTextIndex(layer: HTMLElement): { text: string; chars: EvidenceTextChar[] } {
  const walker = document.createTreeWalker(layer, NodeFilter.SHOW_TEXT)
  let text = ''
  const chars: EvidenceTextChar[] = []
  let current = walker.nextNode()
  while (current) {
    if (current.nodeType === Node.TEXT_NODE) {
      const node = current as Text
      const raw = node.data
      let index = 0
      while (index < raw.length) {
        const code = raw.codePointAt(index) ?? 0
        const char = String.fromCodePoint(code)
        const length = char.length
        const normalized = normalizeEvidenceChar(char)
        for (let unit = 0; unit < normalized.length; unit += 1) {
          text += normalized.charAt(unit)
          chars.push({ node, offset: index, length })
        }
        index += length
      }
    }
    current = walker.nextNode()
  }
  return { text, chars }
}

function normalizedRectsFromRange(range: Range, pageElement: HTMLElement): NormalizedRect[] {
  const pageRect = pageElement.getBoundingClientRect()
  if (pageRect.width <= 0 || pageRect.height <= 0) {
    return []
  }
  return toNormalizedRects(collectClientBoxes(range, pageRect), pageRect)
}

/**
 * 仅在文本层中按「去空白后的原文」真实匹配到证据摘录时生成高亮。
 * 匹配不到时清空高亮并上报 not-found，由阅读器明确提示人工核对，绝不伪造区域。
 */
function applyEvidenceHighlight(): void {
  const focus = props.evidenceFocus
  if (!focus || focus.pageNumber !== props.pageNumber) {
    evidenceRects.value = []
    return
  }
  const pageElement = pageRef.value
  const layer = textLayerRef.value
  if (!rendered.value || !pageElement || !layer) {
    return
  }
  const needle = normalizeEvidenceText(focus.text)
  if (!needle) {
    evidenceRects.value = []
    emit('evidenceStatus', props.pageNumber, 'not-found', 0)
    return
  }
  const index = buildEvidenceTextIndex(layer)
  const matchIndex = index.text.indexOf(needle)
  if (matchIndex < 0) {
    evidenceRects.value = []
    emit('evidenceStatus', props.pageNumber, 'not-found', 0)
    return
  }
  const start = index.chars[matchIndex]
  const end = index.chars[matchIndex + needle.length - 1]
  const range = document.createRange()
  range.setStart(start.node, start.offset)
  range.setEnd(end.node, end.offset + end.length)
  const rects = normalizedRectsFromRange(range, pageElement)
  evidenceRects.value = rects
  emit('evidenceStatus', props.pageNumber, rects.length > 0 ? 'matched' : 'not-found', rects.length)
  if (rects.length > 0) {
    void nextTick(() => {
      const firstHighlight = rootRef.value?.querySelector('.pdf-evidence-highlight')
      if (firstHighlight instanceof HTMLElement) {
        firstHighlight.scrollIntoView({ block: 'center', behavior: 'smooth' })
      }
    })
  }
}

function evidenceRectStyle(rect: NormalizedRect): Record<string, string> {
  return {
    left: `${rect.x * 100}%`,
    top: `${rect.y * 100}%`,
    width: `${rect.width * 100}%`,
    height: `${rect.height * 100}%`,
  }
}

watch(
  () => [props.doc, props.width],
  () => {
    if (rendered.value || rendering.value) {
      resetAndRender()
    }
  },
)

watch(
  () => props.evidenceFocus?.token ?? '',
  () => {
    if (!props.evidenceFocus || props.evidenceFocus.pageNumber !== props.pageNumber) {
      evidenceRects.value = []
      return
    }
    if (rendered.value) {
      void nextTick(() => applyEvidenceHighlight())
    }
  },
)

watch(
  () => props.activeTool,
  () => {
    resetDraft()
    hideSelection()
    window.getSelection()?.removeAllRanges()
  },
)

watch(
  () => props.annotations,
  () => {
    if (rendered.value) {
      void nextTick(() => applyAnnotationFallback())
    }
  },
)

onMounted(() => {
  viewportEl = resolveViewportEl()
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
  resetDraft()
  window.clearTimeout(translateTimer)
  if (scrollFrame) {
    window.cancelAnimationFrame(scrollFrame)
    scrollFrame = 0
  }
  viewportEl = null
  document.removeEventListener('mousedown', handleDocumentMouseDown)
  document.removeEventListener('scroll', handleScrollHide, true)
  document.removeEventListener('selectionchange', handleSelectionChange)
  observer?.disconnect()
  observer = null
})

defineExpose({ rootElement: rootRef })
</script>

<template>
  <div
    ref="rootRef"
    class="flow-page"
    :style="{ width: `${width}px`, minHeight: rendered ? undefined : `${placeholderHeight}px` }"
    @mouseup="handleMouseUp"
  >
    <div
      ref="pageRef"
      class="page-surface"
      :class="{ 'is-drawing': !!activeTool }"
      @mousedown="handleSurfaceMouseDown"
    >
      <canvas ref="canvasRef" class="pdf-canvas-layer" />
      <div class="pdf-annotation-layer">
        <div
          v-for="group in highlightGroups"
          :key="group.key"
          class="pdf-annotation-group"
          :style="{ opacity: group.opacity }"
        >
          <button
            v-for="item in group.items"
            :key="item.key"
            type="button"
            class="pdf-highlight"
            :class="[`is-${item.kind}`, { 'is-fallback': item.isFallback }]"
            :style="item.style"
            :title="annotationTitle(item.annotation)"
            @click="handleSelectAnnotation(item.annotation)"
          />
        </div>
        <button
          v-for="badge in annotationBadges"
          :key="badge.key"
          type="button"
          class="pdf-annotation-badge"
          :style="badge.style"
          :title="annotationTitle(badge.annotation)"
          @click="handleSelectAnnotation(badge.annotation)"
        >
          {{ badge.number }}
        </button>
      </div>
      <svg
        v-if="inkPaths.length"
        class="pdf-ink-layer"
        viewBox="0 0 100 100"
        preserveAspectRatio="none"
        aria-hidden="true"
      >
        <template v-for="item in inkPaths" :key="item.key">
          <polyline
            v-for="(line, index) in item.lines"
            :key="`${item.key}-${index}`"
            :points="line"
            fill="none"
            :stroke="item.color"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
            vector-effect="non-scaling-stroke"
            class="pdf-ink-stroke"
            @click="handleSelectAnnotation(item.annotation)"
          />
        </template>
      </svg>
      <div v-if="draftArea" class="pdf-draft-area" :style="evidenceRectStyle(draftArea)" />
      <svg
        v-if="draftInk.length > 1"
        class="pdf-ink-layer is-draft"
        viewBox="0 0 100 100"
        preserveAspectRatio="none"
        aria-hidden="true"
      >
        <polyline
          :points="draftInkPoints"
          fill="none"
          stroke="#f0b429"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
          vector-effect="non-scaling-stroke"
        />
      </svg>
      <div ref="textLayerRef" class="pdf-text-layer" />
      <div v-if="evidenceRects.length" class="pdf-evidence-layer" aria-hidden="true">
        <div
          v-for="(rect, index) in evidenceRects"
          :key="`evidence-${index}`"
          class="pdf-evidence-highlight"
          :style="evidenceRectStyle(rect)"
        />
      </div>
      <div v-if="!rendered" class="page-placeholder">
        <span class="page-placeholder-num">{{ pageNumber }}</span>
      </div>
    </div>

    <p v-if="renderError" class="page-error">
      {{ renderError }}
      <el-button link type="primary" size="small" @click="resetAndRender">重试</el-button>
    </p>

    <PdfSelectionPanel
      :visible="panelVisible"
      :left="panelLeft"
      :top="panelTop"
      :placement="panelPlacement"
      :body-max-height="panelBodyMaxHeight"
      :translate-visible="translateVisible"
      :state="translateState"
      :translation="translation"
      :error="translateError"
      @close="hideSelection"
      @retry="retryTranslation"
      @create="handleCreate"
      @ask="handleAsk"
      @annotate="handleTranslateAnnotate"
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
  background-color: var(--color-bg-surface);
  border-radius: 4px;
  box-shadow:
    0 1px 2px rgba(41, 53, 72, 0.06),
    0 12px 32px -18px rgba(41, 53, 72, 0.28);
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

.pdf-annotation-group {
  position: absolute;
  inset: 0;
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

.pdf-annotation-badge {
  position: absolute;
  z-index: 2;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 17px;
  height: 17px;
  padding: 0 4px;
  font-size: 10px;
  font-weight: 600;
  line-height: 1;
  color: #fff;
  cursor: pointer;
  pointer-events: auto;
  border: 1.5px solid #fff;
  border-radius: 999px;
  box-shadow: 0 1px 4px rgba(28, 32, 38, 0.35);
  transform: translate(-50%, -50%);
}

/* 下划线不填充底色，仅保留底部描边 */
.pdf-highlight.is-underline {
  border-radius: 0;
}

/* 文本锚点降级定位：虚线描边提示非精确坐标 */
.pdf-highlight.is-fallback {
  outline: 1px dashed rgba(240, 180, 41, 0.85);
  outline-offset: 1px;
}

.page-surface.is-drawing {
  cursor: crosshair;
  user-select: none;
}

/* 绘制状态下文本层保持绘制光标，避免悬停到文字上变回文本光标 */
.page-surface.is-drawing .pdf-text-layer :deep(span),
.page-surface.is-drawing .pdf-text-layer :deep(br) {
  cursor: crosshair;
}

.pdf-draft-area {
  position: absolute;
  z-index: 3;
  pointer-events: none;
  background-color: rgba(240, 180, 41, 0.18);
  border: 1.5px dashed #f0b429;
}

/* svg 属于替换元素，仅 inset: 0 不会撑满容器，必须显式指定宽高，否则墨迹坐标与页面错位 */
.pdf-ink-layer {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  z-index: 1;
  overflow: visible;
  pointer-events: none;
}

.pdf-ink-stroke {
  pointer-events: stroke;
  cursor: pointer;
}

/*
 * 文本层按 pdf.js 4.x 官方约定定位：字号与容器尺寸都由 span 内联的
 * calc(var(--scale-factor) * Npx) 决定，这里只提供绝对定位与透明文字等基础样式，
 * 不再覆盖 font-size / transform，避免文字层与画布错位。
 */
.pdf-evidence-layer {
  position: absolute;
  inset: 0;
  z-index: 3;
  pointer-events: none;
  /* 统一在图层维度设置透明度，重叠矩形不会二次叠加变深 */
  opacity: 0.34;
}

.pdf-evidence-highlight {
  position: absolute;
  background-color: rgb(250, 204, 21);
  border-radius: 2px;
}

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
  background: rgba(113, 142, 175, 0.3);
  text-shadow: none;
}

.page-placeholder {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: var(--color-bg-page);
}

.page-placeholder-num {
  font-family: var(--font-family-mono, monospace);
  font-size: 12px;
  letter-spacing: 0.08em;
  color: var(--color-text-tertiary);
}

.page-error {
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-danger);
  text-align: center;
}
</style>
