<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { PDFDocumentProxy } from 'pdfjs-dist'
import { downloadPaperPdf, fetchPaper, fetchPaperOutline, updateProjectPaper } from '@/api/paper'
import { fetchReferenceReaderContext } from '@/api/referencePaper'
import type { ReferenceReaderContext } from '@/types/referencePaper'
import {
  createPaperAnnotation,
  deletePaperAnnotation,
  fetchPaperAnnotations,
  updatePaperAnnotation,
} from '@/api/annotation'
import type { OutlineItem, Paper, ProjectPaperUpdatePayload } from '@/types/paper'
import type {
  AnnotationColor,
  AnnotationExtra,
  AnnotationSource,
  AnnotationType,
  NormalizedPoint,
  NormalizedRect,
  PaperAnnotation,
  PdfEvidenceFocus,
  PdfTextSelection,
} from '@/types/annotation'
import { ANNOTATION_PALETTE, ANNOTATION_TYPE_LABELS, annotationColorOf } from '@/types/annotation'
import { isApiError } from '@/request/error'
import {
  formatShortcutKeys,
  isEditableTarget,
  matchesShortcut,
  shortcutSettings,
} from '@/composables/useShortcuts'
import { loadPdfDocument } from '@/utils/pdf'
import { useAssistantStore } from '@/stores/assistant'
import ErrorState from '@/components/common/ErrorState.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import PdfFlowView from '@/components/pdf/PdfFlowView.vue'
import PdfOutlinePanel from '@/components/pdf/PdfOutlinePanel.vue'
import PdfToolbar from '@/components/pdf/PdfToolbar.vue'
import DocxReaderPanel from '@/components/docx/DocxReaderPanel.vue'

/** 缩放步长与上下限，1 表示铺满可用宽度（适应宽度） */
const ZOOM_STEP = 0.1
const MIN_ZOOM = 0.5
const MAX_ZOOM = 3
/** 滚动换页写阅读进度的防抖时长 */
const PROGRESS_SAVE_DELAY = 600

const route = useRoute()
const router = useRouter()

const paperId = computed(() => Number(route.params.paperId ?? 0))
/** 项目文献页进入时携带的项目 id，用于回写本项目内的阅读状态与进度 */
const projectId = computed(() => {
  const raw = route.query.projectId
  const value = Array.isArray(raw) ? raw[0] : raw
  return Number(value ?? 0) || 0
})
/** 进入时的阅读状态，仅用于判断是否需要从「未读」置为「阅读中」 */
const initialReadingStatus = computed(() =>
  typeof route.query.readingStatus === 'string' ? route.query.readingStatus : '',
)
/** 从摘要证据跳转进入时的目标页，页码为 PDF 物理页序号 */
const initialPage = computed(() => {
  const raw = route.query.page
  const value = Number(Array.isArray(raw) ? raw[0] : raw)
  return Number.isFinite(value) && value > 0 ? Math.trunc(value) : 1
})
/** DOCX 引用跳转目标段落序号（1 起） */
const initialParagraph = computed(() => {
  const raw = route.query.paragraph
  const value = Number(Array.isArray(raw) ? raw[0] : raw)
  return Number.isFinite(value) && value > 0 ? Math.trunc(value) : 0
})

function queryText(raw: unknown): string {
  const value = Array.isArray(raw) ? raw[0] : raw
  return typeof value === 'string' ? value : ''
}

/** 图谱证据定位请求：页码、摘录、证据性质与待确认标记来自路由 query */
const evidenceQuoteText = computed(() => queryText(route.query.quote).trim())
const evidencePending = computed(() => queryText(route.query.pending) === '1')
const evidenceNature = computed(() => queryText(route.query.nature) || 'DIRECT')
const evidenceSourceKind = computed(() => queryText(route.query.sourceKind) || 'PARAGRAPH')
/** 从单篇论文图谱证据跳转进入时，返回按钮回到对应图谱与论文 */
const fromPaperGraph = computed(() => queryText(route.query.from) === 'paper-graph')
const fromGlobalGraph = computed(() => queryText(route.query.fromGlobal) === '1')
/** 从科研助手引用进入时，返回按钮回到原科研助手会话 */
const fromAssistant = computed(() => queryText(route.query.from) === 'assistant')
const assistantConversationId = computed(() => {
  const value = Number(queryText(route.query.conversationId))
  return Number.isFinite(value) && value > 0 ? Math.trunc(value) : 0
})
/** 从知识库知识详情定位原文进入时，返回按钮回到原知识详情 */
const fromKnowledge = computed(() => queryText(route.query.from) === 'knowledge')
const sourceKnowledgeId = computed(() => {
  const value = Number(queryText(route.query.knowledgeId))
  return Number.isFinite(value) && value > 0 ? Math.trunc(value) : 0
})
const backLabel = computed(() => {
  if (fromKnowledge.value) {
    return '返回知识详情'
  }
  if (fromAssistant.value) {
    return '返回科研助手'
  }
  return fromPaperGraph.value ? '返回图谱' : '返回文献列表'
})
const hasEvidenceRequest = computed(() =>
  Boolean(
    queryText(route.query.evidence) ||
      evidenceQuoteText.value ||
      evidencePending.value ||
      queryText(route.query.nature) ||
      queryText(route.query.sourceKind),
  ),
)
const evidenceToken = computed(
  () =>
    `${queryText(route.query.evidence)}:${initialPage.value}:${evidenceQuoteText.value}:${evidencePending.value ? 'pending' : 'active'}`,
)
const evidenceFocus = computed<PdfEvidenceFocus | null>(() => {
  if (!hasEvidenceRequest.value || evidencePending.value || !evidenceQuoteText.value) {
    return null
  }
  return {
    pageNumber: initialPage.value,
    text: evidenceQuoteText.value,
    token: evidenceToken.value,
    sourceKind: evidenceSourceKind.value,
    nature: evidenceNature.value,
  }
})
const evidenceStatus = ref<'idle' | 'matched' | 'not-found'>('idle')
const evidenceBannerDismissed = ref(false)

watch(evidenceToken, () => {
  evidenceStatus.value = 'idle'
  evidenceBannerDismissed.value = false
})

function handleEvidenceStatus(
  page: number,
  status: 'matched' | 'not-found',
): void {
  if (page !== initialPage.value) {
    return
  }
  evidenceStatus.value = status
}

const evidenceBanner = computed<{
  tone: 'info' | 'success' | 'warning'
  text: string
} | null>(() => {
  if (!hasEvidenceRequest.value || evidenceBannerDismissed.value) {
    return null
  }
  const pageLabel = `第 ${initialPage.value} 页`
  if (evidencePending.value) {
    return {
      tone: 'warning',
      text: `该证据仍标记为待确认，已定位到${pageLabel}，未自动生成高亮，请人工核对。`,
    }
  }
  if (!evidenceQuoteText.value) {
    return {
      tone: 'info',
      text: `已定位到${pageLabel}；该证据未提供可匹配原文摘录，未生成高亮。`,
    }
  }
  if (pdfSkipped.value) {
    return {
      tone: 'warning',
      text: `已定位到${pageLabel}；当前文献未提供可渲染 PDF，无法生成原文高亮。`,
    }
  }
  if (evidenceStatus.value === 'matched') {
    return evidenceNature.value === 'INFERRED'
      ? {
          tone: 'info',
          text: `已定位到${pageLabel}并高亮支撑原文；该证据为推理证据，推理依据请结合图谱详情核对。`,
        }
      : {
          tone: 'success',
          text: `已定位到${pageLabel}并高亮原文证据。`,
        }
  }
  if (evidenceStatus.value === 'not-found') {
    return {
      tone: 'warning',
      text: `已定位到${pageLabel}，但未能在 PDF 文本层精确匹配证据原文，未生成高亮，请人工核对。`,
    }
  }
  return {
    tone: 'info',
    text: pdfLoading.value
      ? `正在加载 PDF 并定位到${pageLabel}…`
      : `正在定位到${pageLabel}并匹配证据原文…`,
  }
})

const paper = shallowRef<Paper | null>(null)
const paperLoading = ref(true)
const paperError = ref('')

const outline = ref<OutlineItem[]>([])
const outlineLoading = ref(false)
const outlineError = ref('')

const pdfDoc = shallowRef<PDFDocumentProxy | null>(null)
const pdfLoading = ref(false)
const pdfError = ref('')
/** Mock 数据源不提供真实 PDF 二进制时置为 true，跳过渲染但保留目录与跳页能力 */
const pdfSkipped = ref(false)

const pageNumber = ref(1)
const zoom = ref(1)

/** 连续滚动视图句柄：目录、页码跳转与批注定位都通过它滚动定位 */
interface PdfFlowHandle {
  scrollToPage: (pageNumber: number, smooth?: boolean) => void
  scrollToAnnotation: (annotation: PaperAnnotation, smooth?: boolean) => void
}

const flowRef = ref<PdfFlowHandle | null>(null)

/** 批注：一次加载该文献下当前用户的全部批注，页内过滤交由阅读视图处理 */
const annotations = ref<PaperAnnotation[]>([])
const annotationsLoading = ref(false)
const annotationsError = ref('')
const activeAnnotationId = ref<number | null>(null)
/** 批注侧栏筛选：来源（全部/本地/Zotero）与类型（全部/六类），在已加载数据上本地过滤 */
const annotationSourceFilter = ref<'ALL' | AnnotationSource>('ALL')
const annotationTypeFilter = ref<'ALL' | AnnotationType>('ALL')
const filteredAnnotations = computed(() => {
  return annotations.value.filter((item) => {
    if (
      annotationSourceFilter.value !== 'ALL' &&
      (item.source ?? 'LOCAL') !== annotationSourceFilter.value
    ) {
      return false
    }
    if (
      annotationTypeFilter.value !== 'ALL' &&
      annotationTypeOf(item) !== annotationTypeFilter.value
    ) {
      return false
    }
    return true
  })
})
const ANNOTATION_SOURCE_OPTIONS: ReadonlyArray<{ value: 'ALL' | AnnotationSource; label: string }> = [
  { value: 'ALL', label: '全部来源' },
  { value: 'LOCAL', label: '本地创建' },
  { value: 'ZOTERO', label: 'Zotero 导入' },
]
const ANNOTATION_TYPE_OPTIONS: ReadonlyArray<{ value: 'ALL' | AnnotationType; label: string }> = [
  { value: 'ALL', label: '全部类型' },
  { value: 'HIGHLIGHT', label: '高亮' },
  { value: 'UNDERLINE', label: '下划线' },
  { value: 'AREA', label: '区域' },
  { value: 'INK', label: '墨迹' },
]

/** 当前选中文本，AI 面板与批注弹窗共用 */
const selection = ref<PdfTextSelection | null>(null)
const selectedText = computed(() => selection.value?.text ?? '')
/** 当前选区对应的中文译文，保存批注时一并写入 extra.translation */
const selectionTranslation = ref('')

const annotationDialogVisible = ref(false)
const annotationSubmitting = ref(false)
const deletingAnnotationId = ref<number | null>(null)
/** 侧栏内联编辑：当前正在编辑的批注 id 与表单，避免编辑时弹出遮罩弹窗 */
const inlineEditId = ref<number | null>(null)
const inlineEditForm = reactive({
  comment: '',
  tagsInput: '',
  color: '#f0b429',
})
/** 双击展开详情的批注 id 集合：默认折叠为紧凑卡片 */
const expandedAnnotationIds = ref<Set<number>>(new Set())
/** 打开弹窗时锁定选区：弹窗期间浏览器选区会被清空，坐标不能丢 */
const pendingSelection = ref<PdfTextSelection | null>(null)
/** 墨迹绘制结果：仅 INK 类型提交时作为 extra.inkPaths 保存 */
const pendingInkPaths = ref<NormalizedPoint[][] | null>(null)
/** 打开弹窗时锁定的译文：保存批注时写入 extra.translation */
const pendingTranslation = ref('')
/** 当前批注绘制工具：区域框选 / 墨迹，null 表示普通阅读 */
const activeTool = ref<'AREA' | 'INK' | null>(null)
/** 文本锚点降级定位失败的批注 ID 集合，用于侧栏提示「定位已失效」 */
const fallbackFailedIds = ref<Set<number>>(new Set())
const annotationForm = reactive<{
  comment: string
  color: AnnotationColor
  type: AnnotationType
  tagsInput: string
}>({
  comment: '',
  color: '#f0b429',
  type: 'HIGHLIGHT',
  tagsInput: '',
})

/** 标签输入：支持中文/英文逗号与分号分隔，去空去重并限制 20 个 */
function parseTagsInput(input: string): string[] {
  const result: string[] = []
  const seen = new Set<string>()
  for (const raw of input.split(/[,，;；]/)) {
    const tag = raw.trim()
    if (!tag || seen.has(tag)) {
      continue
    }
    seen.add(tag)
    result.push(tag)
    if (result.length >= 20) {
      break
    }
  }
  return result
}

/** 批注类型标签：历史文字批注统一按高亮展示，缺失类型也回落高亮 */
function annotationTypeOf(annotation: PaperAnnotation): AnnotationType {
  const type = annotation.annotationType ?? 'HIGHLIGHT'
  return type === 'TEXT' ? 'HIGHLIGHT' : type
}

/** 批注来源是否为本地创建（Zotero 导入的批注只读） */
function isLocalAnnotation(annotation: PaperAnnotation): boolean {
  return (annotation.source ?? 'LOCAL') === 'LOCAL'
}

/** 批注同步状态展示文案：仅对外部来源或非 LOCAL_ONLY 状态展示 */
function annotationSyncLabel(annotation: PaperAnnotation): string {
  if (isLocalAnnotation(annotation)) {
    return ''
  }
  switch (annotation.syncStatus) {
    case 'SYNCED':
      return '已同步'
    case 'REMOTE_DELETED':
      return '远端已删除'
    case 'SYNC_FAILED':
      return '同步失败'
    case 'CONFLICT':
      return '待处理冲突'
    default:
      return ''
  }
}

/** 引用论文在当前项目中的引用上下文与摘要，仅引用论文文件有数据 */
const referenceContext = ref<ReferenceReaderContext | null>(null)
const hasReferenceContext = computed(
  () =>
    Boolean(referenceContext.value?.citationContexts?.length) ||
    Boolean(referenceContext.value?.abstractText?.trim()),
)

/** 目录默认展开，让正文占满阅读区 */
const outlineVisible = ref(true)
/** 左侧面板：目录、标注与引用上下文共用同一位置，通过标题页签切换 */
const sideTab = ref<'OUTLINE' | 'ANNOTATIONS' | 'REFERENCE'>('OUTLINE')

const assistant = useAssistantStore()

/** 把当前阅读上下文同步到统一 AI 助手 store，抽屉与主窗口共用 */
function readerAssistantContext() {
  return {
    projectId: projectId.value || null,
    paperId: paperId.value,
    paperTitle: paper.value?.title ?? '',
    pageNumber: pageNumber.value,
    selectionText: selectedText.value,
    selectionPageFrom: pageNumber.value,
    selectionPageTo: pageNumber.value,
  }
}

function syncAssistantContext(): void {
  if (!paperId.value) {
    return
  }
  assistant.updateReaderContext(readerAssistantContext())
}

watch(
  [paperId, () => paper.value?.title, pageNumber, selectedText, projectId],
  syncAssistantContext,
  { immediate: true },
)

/** 顶栏「目录」按钮与快捷键共用：展开时回到目录页签，收起时保持上次页签 */
function toggleOutlinePanel(): void {
  if (!outlineVisible.value) {
    sideTab.value = 'OUTLINE'
  }
  outlineVisible.value = !outlineVisible.value
}

/** 顶栏按钮提示同步展示当前快捷键，总开关或单条开关关闭时只显示动作名 */
const outlineToggleTitle = computed(() => {
  const binding = shortcutSettings.bindings['reader.toggleOutline']
  return shortcutSettings.enabled && binding.enabled
    ? `打开/关闭目录（${formatShortcutKeys(binding.keys)}）`
    : '打开/关闭目录'
})

const assistantToggleTitle = computed(() => {
  const binding = shortcutSettings.bindings['reader.toggleAssistant']
  return shortcutSettings.enabled && binding.enabled
    ? `打开/关闭 AI 助手（${formatShortcutKeys(binding.keys)}）`
    : '打开/关闭 AI 助手'
})

/** 总页数优先取 PDF 实际页数，未渲染时回落到文献契约中的 pageCount */
const pageCount = computed(() => pdfDoc.value?.numPages || paper.value?.pageCount || 0)
const unparsed = computed(() => !!paper.value && paper.value.parseStatus !== 'COMPLETED')
const metaLine = computed(() => {
  const item = paper.value
  if (!item) {
    return ''
  }
  const parts: string[] = []
  if (item.authors.length > 0) {
    parts.push(item.authors.join('、'))
  }
  if (item.journal) {
    parts.push(item.journal)
  }
  if (item.publicationYear) {
    parts.push(String(item.publicationYear))
  }
  return parts.join(' · ')
})

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

let progressTimer = 0

/** 阅读进度与阅读状态属辅助信息，写入失败静默忽略，不打断阅读 */
async function syncReadingProgress(patch: ProjectPaperUpdatePayload): Promise<void> {
  if (!projectId.value) {
    return
  }
  try {
    await updateProjectPaper(projectId.value, paperId.value, patch)
  } catch {
    // 静默忽略：进度回写失败不影响阅读
  }
}

/** 首次打开未读文献时置为阅读中；已读或阅读中不覆盖 */
async function markReadingIfUnread(): Promise<void> {
  if (initialReadingStatus.value !== 'UNREAD') {
    return
  }
  await syncReadingProgress({ readingStatus: 'READING' })
}

/** 滚动换页写进度做防抖，避免连续滚动产生大量请求 */
function scheduleProgressSave(): void {
  if (!projectId.value) {
    return
  }
  window.clearTimeout(progressTimer)
  progressTimer = window.setTimeout(() => {
    void syncReadingProgress({ lastReadPage: pageNumber.value })
  }, PROGRESS_SAVE_DELAY)
}

const savingProgress = ref(false)

/** 手动记录进度：把当前页码写入项目内阅读进度，仪表盘据此展示上次阅读位置与完成度 */
async function recordReadingProgress(): Promise<void> {
  if (!projectId.value) {
    ElMessage.warning('请从项目文献列表进入阅读器后再记录阅读进度')
    return
  }
  savingProgress.value = true
  try {
    await updateProjectPaper(projectId.value, paperId.value, {
      readingStatus: 'READING',
      lastReadPage: pageNumber.value,
    })
    ElMessage.success(`已记录阅读进度：第 ${pageNumber.value} 页`)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '记录阅读进度失败，请稍后重试'))
  } finally {
    savingProgress.value = false
  }
}

/** 目录加载失败单独提示，不阻塞 PDF 阅读 */
async function loadOutline(): Promise<void> {
  outlineLoading.value = true
  outlineError.value = ''
  try {
    outline.value = await fetchPaperOutline(paperId.value)
  } catch (error) {
    outline.value = []
    outlineError.value = resolveErrorMessage(error, '目录加载失败，请稍后重试')
  } finally {
    outlineLoading.value = false
  }
}

/** 引用论文阅读时载入引用上下文与摘要；存在数据时自动展开并切到「引用」页签 */
async function loadReferenceContext(): Promise<void> {
  referenceContext.value = null
  if (!projectId.value || !paperId.value) {
    return
  }
  try {
    const result = await fetchReferenceReaderContext(projectId.value, paperId.value)
    referenceContext.value = result
    if (
      result &&
      (result.citationContexts.length > 0 || Boolean(result.abstractText && result.abstractText.trim()))
    ) {
      sideTab.value = 'REFERENCE'
      outlineVisible.value = true
    }
  } catch {
    // 引用上下文属于辅助信息，加载失败不阻塞正常阅读
    referenceContext.value = null
  }
}

/** 批注加载失败只影响左侧标注页签，不影响 PDF 阅读 */
async function loadAnnotations(): Promise<void> {
  if (!paperId.value) {
    return
  }
  annotationsLoading.value = true
  annotationsError.value = ''
  try {
    annotations.value = await fetchPaperAnnotations(paperId.value)
    fallbackFailedIds.value = new Set()
  } catch (error) {
    annotations.value = []
    annotationsError.value = resolveErrorMessage(error, '批注加载失败，请稍后重试')
  } finally {
    annotationsLoading.value = false
  }
}

/** 选区变化：更新当前选中文本；文本变化时丢弃旧译文 */
function handleSelection(next: PdfTextSelection): void {
  if (next.text !== selection.value?.text) {
    selectionTranslation.value = ''
  }
  selection.value = next
}

/** 划词翻译完成：仅当译文对应当前选区时缓存，供批注保存一并写入 */
function handleSelectionTranslation(payload: { sourceText: string; translation: string }): void {
  if (selection.value && payload.sourceText.trim() === selection.value.text.trim()) {
    selectionTranslation.value = payload.translation
  }
}

/** 选区面板「提问」或顶栏 AI 按钮：打开统一 AI 助手抽屉并携带当前论文与选区 */
function handleAsk(): void {
  assistant.openReaderDrawer(readerAssistantContext())
}

/** 选区面板批注类型按钮：打开高亮 / 下划线 / 文字批注 / 便签的创建弹窗 */
function handleCreateAnnotation(type: AnnotationType): void {
  openCreateAnnotation(type, '#f0b429')
}

/** 选区面板「添加为标注」：将当前译文随高亮批注一并保存 */
function handleTranslateAnnotate(): void {
  if (!selection.value || !selectionTranslation.value.trim()) {
    ElMessage.warning('译文尚未生成，请稍后重试')
    return
  }
  openCreateAnnotation('HIGHLIGHT', '#f0b429')
}

function openCreateAnnotation(type: AnnotationType, color: AnnotationColor): void {
  const current = selection.value
  if (!current) {
    return
  }
  pendingSelection.value = current
  pendingInkPaths.value = null
  pendingTranslation.value = selectionTranslation.value
  annotationForm.comment = ''
  annotationForm.color = color
  annotationForm.type = type
  annotationForm.tagsInput = ''
  annotationDialogVisible.value = true
}

/** 顶部工具条切换绘制模式：区域框选 / 墨迹，再次点击取消 */
function toggleAnnotationTool(tool: 'AREA' | 'INK'): void {
  activeTool.value = activeTool.value === tool ? null : tool
  if (activeTool.value) {
    window.getSelection()?.removeAllRanges()
  }
}

/** 页面完成区域框选：锁定该区域并打开批注弹窗 */
function handleDrawArea(pageNumber: number, rect: NormalizedRect): void {
  activeTool.value = null
  pendingSelection.value = { text: '', pageNumber, rects: [rect] }
  pendingInkPaths.value = null
  pendingTranslation.value = ''
  annotationForm.comment = ''
  annotationForm.color = '#f0b429'
  annotationForm.type = 'AREA'
  annotationForm.tagsInput = ''
  annotationDialogVisible.value = true
}

/** 页面完成墨迹绘制：保存归一化路径并打开批注弹窗 */
function handleDrawInk(pageNumber: number, points: NormalizedPoint[]): void {
  activeTool.value = null
  pendingSelection.value = { text: '', pageNumber, rects: [] }
  pendingInkPaths.value = [points]
  pendingTranslation.value = ''
  annotationForm.comment = ''
  annotationForm.color = '#f0b429'
  annotationForm.type = 'INK'
  annotationForm.tagsInput = ''
  annotationDialogVisible.value = true
}

/** 文本锚点降级定位结果：失败则在侧栏提示定位已失效 */
function handleAnnotationFallback(annotationId: number, status: 'matched' | 'not-found'): void {
  const next = new Set(fallbackFailedIds.value)
  if (status === 'not-found') {
    next.add(annotationId)
  } else {
    next.delete(annotationId)
  }
  fallbackFailedIds.value = next
}

/** 批注编号：按当前加载顺序生成，与正文页内批注编号保持一致 */
function annotationNumberOf(annotationId: number): number {
  return annotations.value.findIndex((item) => item.id === annotationId) + 1
}

/** 双击批注卡片展开/收起完整内容 */
function isAnnotationExpanded(annotationId: number): boolean {
  return expandedAnnotationIds.value.has(annotationId)
}

function toggleAnnotationExpanded(annotationId: number): void {
  const next = new Set(expandedAnnotationIds.value)
  if (next.has(annotationId)) {
    next.delete(annotationId)
  } else {
    next.add(annotationId)
  }
  expandedAnnotationIds.value = next
}

/** 编辑批注：在侧栏卡片内直接编辑，只允许修改评论、颜色与标签 */
function openEditAnnotation(annotation: PaperAnnotation): void {
  if (!isLocalAnnotation(annotation)) {
    return
  }
  inlineEditId.value = annotation.id
  inlineEditForm.comment = annotation.comment ?? ''
  inlineEditForm.tagsInput = (annotation.tags ?? []).join('，')
  inlineEditForm.color = annotationColorOf(annotation.color).value
  if (!expandedAnnotationIds.value.has(annotation.id)) {
    const next = new Set(expandedAnnotationIds.value)
    next.add(annotation.id)
    expandedAnnotationIds.value = next
  }
}

function cancelInlineEdit(): void {
  inlineEditId.value = null
}

async function saveInlineEdit(): Promise<void> {
  const annotationId = inlineEditId.value
  if (annotationId === null || annotationSubmitting.value) {
    return
  }
  annotationSubmitting.value = true
  const tags = parseTagsInput(inlineEditForm.tagsInput)
  try {
    const updated = await updatePaperAnnotation(annotationId, {
      comment: inlineEditForm.comment.trim() || null,
      color: inlineEditForm.color,
      tags,
    })
    const index = annotations.value.findIndex((item) => item.id === annotationId)
    if (index >= 0) {
      annotations.value[index] = updated
    }
    inlineEditId.value = null
    ElMessage.success('批注已更新')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '批注保存失败，请稍后重试'))
  } finally {
    annotationSubmitting.value = false
  }
}

async function submitAnnotation(): Promise<void> {
  const current = pendingSelection.value
  if (!current || annotationSubmitting.value) {
    return
  }
  annotationSubmitting.value = true
  const tags = parseTagsInput(annotationForm.tagsInput)
  try {
    const extra: AnnotationExtra = {}
    if (annotationForm.type === 'INK' && pendingInkPaths.value) {
      extra.inkPaths = pendingInkPaths.value
    }
    if (pendingTranslation.value) {
      extra.translation = pendingTranslation.value
    }
    const hasExtra = Object.keys(extra).length > 0
    await createPaperAnnotation(paperId.value, {
      pageNumber: current.pageNumber,
      quote: current.text || null,
      comment: annotationForm.comment.trim() || null,
      color: annotationForm.color,
      annotationType: annotationForm.type,
      rects: current.rects,
      tags: tags.length ? tags : undefined,
      extra: hasExtra ? extra : undefined,
      prefixText: current.prefixText ?? null,
      suffixText: current.suffixText ?? null,
      pageWidth: current.pageWidth ?? null,
      pageHeight: current.pageHeight ?? null,
    })
    ElMessage.success('批注已添加')
    annotationDialogVisible.value = false
    pendingSelection.value = null
    pendingInkPaths.value = null
    pendingTranslation.value = ''
    await loadAnnotations()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '批注保存失败，请稍后重试'))
  } finally {
    annotationSubmitting.value = false
  }
}

/** 点击批注列表项：滚动到批注所在页内的具体位置，并在左侧面板切到标注页签 */
function focusAnnotation(annotation: PaperAnnotation): void {
  activeAnnotationId.value = annotation.id
  sideTab.value = 'ANNOTATIONS'
  outlineVisible.value = true
  flowRef.value?.scrollToAnnotation(annotation)
}

/** 点击页内批注：仅高亮选中并切到标注页签，不滚动（批注已在视野内） */
function selectPageAnnotation(annotation: PaperAnnotation): void {
  activeAnnotationId.value = annotation.id
  sideTab.value = 'ANNOTATIONS'
  outlineVisible.value = true
}

async function removeAnnotation(annotation: PaperAnnotation): Promise<void> {
  try {
    await ElMessageBox.confirm('删除后该批注将不再显示，确认删除？', '删除批注', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  deletingAnnotationId.value = annotation.id
  try {
    await deletePaperAnnotation(annotation.id)
    ElMessage.success('批注已删除')
    if (activeAnnotationId.value === annotation.id) {
      activeAnnotationId.value = null
    }
    await loadAnnotations()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  } finally {
    deletingAnnotationId.value = null
  }
}

async function destroyPdf(): Promise<void> {
  const doc = pdfDoc.value
  pdfDoc.value = null
  if (doc) {
    // 通过 loadingTask 销毁可同时释放页面资源与 worker，避免内存泄漏
    await doc.loadingTask.destroy()
  }
}

/** 加载 PDF 二进制：空缓冲区说明数据源未提供文件流，降级为提示 */
async function loadPdf(fileId: number): Promise<void> {
  await destroyPdf()
  pdfError.value = ''
  pdfSkipped.value = false
  pdfLoading.value = true
  try {
    const buffer = await downloadPaperPdf(fileId)
    if (buffer.byteLength === 0) {
      pdfSkipped.value = true
      return
    }
    pdfDoc.value = await loadPdfDocument(buffer)
  } catch (error) {
    pdfError.value = resolveErrorMessage(error, 'PDF 文件加载失败，请稍后重试')
  } finally {
    pdfLoading.value = false
  }
}

async function loadPaper(): Promise<void> {
  paperLoading.value = true
  paperError.value = ''
  paper.value = null
  outline.value = []
  annotations.value = []
  annotationsError.value = ''
  referenceContext.value = null
  activeAnnotationId.value = null
  selection.value = null
  pageNumber.value = 1
  zoom.value = 1
  await destroyPdf()

  try {
    const result = await fetchPaper(paperId.value)
    paper.value = result
    // 元数据到手先渲染框架，PDF 二进制在中间区域单独展示加载态
    paperLoading.value = false
    void loadReferenceContext()
    if (result.parseStatus !== 'COMPLETED') {
      return
    }
    // DOCX 走段落阅读器，不加载 PDF 二进制与目录
    if (result.fileType === 'DOCX') {
      void markReadingIfUnread()
      return
    }
    pageNumber.value = Math.min(Math.max(initialPage.value, 1), result.pageCount ?? initialPage.value)
    void markReadingIfUnread()
    void loadOutline()
    void loadAnnotations()
    await loadPdf(result.fileId)
  } catch (error) {
    paperError.value = resolveErrorMessage(error, '文献加载失败，请稍后重试')
  } finally {
    paperLoading.value = false
  }
}

/** 页码统一为 PDF 物理页序号（1 起），越界自动收敛；目录与批注定位共用 */
function goToPage(target: number): void {
  if (pageCount.value <= 0) {
    return
  }
  const next = Math.min(Math.max(Math.trunc(target), 1), pageCount.value)
  pageNumber.value = next
  flowRef.value?.scrollToPage(next)
  scheduleProgressSave()
}

/** 滚动换页：更新当前页号并记录阅读进度，目录高亮跟着切换 */
function handlePageChange(next: number): void {
  if (next === pageNumber.value) {
    return
  }
  pageNumber.value = next
  scheduleProgressSave()
}

function zoomIn(): void {
  zoom.value = Math.min(Number((zoom.value + ZOOM_STEP).toFixed(2)), MAX_ZOOM)
}

function zoomOut(): void {
  zoom.value = Math.max(Number((zoom.value - ZOOM_STEP).toFixed(2)), MIN_ZOOM)
}

function fitWidth(): void {
  zoom.value = 1
}

/** 从科研助手进入时返回原会话；从知识库进入时返回知识详情；从图谱证据进入时返回图谱；否则返回项目文献或全局文献列表 */
function backToLiterature(): void {
  if (fromKnowledge.value) {
    if (sourceKnowledgeId.value > 0) {
      void router.push({
        name: 'knowledge-detail',
        params: { id: String(sourceKnowledgeId.value) },
        query: projectId.value > 0 ? { projectId: String(projectId.value) } : {},
      })
    } else if (projectId.value > 0) {
      void router.push({ name: 'project-knowledge', params: { id: String(projectId.value) } })
    } else {
      void router.push({ name: 'knowledge' })
    }
    return
  }
  if (fromAssistant.value) {
    if (assistantConversationId.value > 0) {
      void router.push({
        name: 'assistant-conversation',
        params: { conversationId: String(assistantConversationId.value) },
      })
    } else {
      void router.push({ name: 'assistant' })
    }
    return
  }
  if (fromPaperGraph.value) {
    const project = projectId.value
    const paper = paperId.value
    if (project > 0 && paper > 0) {
      if (fromGlobalGraph.value) {
        void router.push({
          name: 'knowledge-graph',
          query: { projectId: String(project), paperId: String(paper) },
        })
      } else {
        void router.push({
          name: 'project-graph',
          params: { id: String(project) },
          query: { paperId: String(paper) },
        })
      }
      return
    }
    if (project > 0) {
      void router.push({ name: 'project-graph', params: { id: String(project) } })
    } else {
      void router.push({ name: 'knowledge-graph' })
    }
    return
  }
  if (projectId.value) {
    void router.push(`/projects/${projectId.value}/literature`)
    return
  }
  void router.push({ name: 'literature' })
}

/** 滚动换页后旧选区已失效，清空避免 AI 面板继续展示上一页文本 */
watch(pageNumber, () => {
  selection.value = null
})

/** 阅读页快捷键：总开关关闭、正文未就绪、弹窗中或在编辑文本时不响应 */
function handleReaderShortcut(event: KeyboardEvent): void {
  if (event.defaultPrevented || event.repeat || isEditableTarget(event.target)) {
    return
  }
  if (!paper.value || annotationDialogVisible.value) {
    return
  }
  // AI 助手快捷键由全局 AssistantHost 统一监听，这里只处理阅读器目录快捷键
  if (matchesShortcut(event, 'reader.toggleOutline')) {
    event.preventDefault()
    toggleOutlinePanel()
  }
}

onMounted(() => {
  window.addEventListener('keydown', handleReaderShortcut)
  void loadPaper()
})

onBeforeUnmount(() => {
  window.clearTimeout(progressTimer)
  window.removeEventListener('keydown', handleReaderShortcut)
  void destroyPdf()
})
</script>

<template>
  <DocxReaderPanel
    v-if="paper && paper.fileType === 'DOCX'"
    :paper="paper"
    :project-id="projectId"
    :initial-paragraph="initialParagraph"
  />
  <section v-else class="reader-page">
    <div v-if="paperLoading" class="reader-state">
      <LoadingSkeleton :rows="8" />
    </div>

    <div v-else-if="paperError" class="reader-state">
      <ErrorState :message="paperError" @retry="loadPaper" />
      <el-button class="state-back" size="small" @click="backToLiterature">{{ backLabel }}</el-button>
    </div>

    <div v-else-if="unparsed" class="reader-state">
      <EmptyState
        title="文献尚未解析完成"
        description="请等待解析结束后再进入阅读器"
      />
      <el-button class="state-back" size="small" @click="backToLiterature">{{ backLabel }}</el-button>
    </div>

    <template v-else-if="paper">
      <header class="reader-topbar">
        <div class="topbar-identity">
          <button type="button" class="back-button" :title="backLabel" @click="backToLiterature">
            ←
          </button>
          <div class="title-block">
            <h2 class="reader-title" :title="paper.title">{{ paper.title }}</h2>
            <p v-if="metaLine" class="reader-meta">{{ metaLine }}</p>
          </div>
        </div>

        <div class="topbar-actions">
          <PdfToolbar
            :page-number="pageNumber"
            :page-count="pageCount"
            :zoom="zoom"
            :active-tool="activeTool"
            @goto="goToPage"
            @zoom-in="zoomIn"
            @zoom-out="zoomOut"
            @fit-width="fitWidth"
            @toggle-tool="toggleAnnotationTool"
          />
          <span class="topbar-divider"></span>
          <button
            type="button"
            class="panel-toggle"
            title="记录当前页码为阅读进度"
            :disabled="savingProgress"
            @click="recordReadingProgress"
          >
            {{ savingProgress ? '记录中…' : '记录进度' }}
          </button>
          <button
            type="button"
            class="panel-toggle"
            :class="{ 'is-active': outlineVisible }"
            :title="outlineToggleTitle"
            @click="toggleOutlinePanel"
          >
            目录
          </button>
          <button
            type="button"
            class="panel-toggle"
            :class="{
              'is-active': assistant.mode !== 'closed' && assistant.context.paperId === paperId,
            }"
            :title="assistantToggleTitle"
            @click="handleAsk"
          >
            AI
          </button>
        </div>
      </header>

      <div
        v-if="evidenceBanner"
        class="reader-evidence-banner"
        :class="`is-${evidenceBanner.tone}`"
        role="status"
      >
        <span class="evidence-banner-text">{{ evidenceBanner.text }}</span>
        <button
          type="button"
          class="evidence-banner-close"
          aria-label="关闭证据定位提示"
          @click="evidenceBannerDismissed = true"
        >
          ×
        </button>
      </div>

      <div class="reader-stage">
        <transition name="outline-slide">
          <aside v-if="outlineVisible" class="reader-outline">
            <header class="side-head">
              <div class="side-tabs">
                <button
                  type="button"
                  class="side-tab"
                  :class="{ 'is-active': sideTab === 'OUTLINE' }"
                  @click="sideTab = 'OUTLINE'"
                >
                  目录<span v-if="outline.length" class="side-tab-count">{{ outline.length }}</span>
                </button>
                <button
                  type="button"
                  class="side-tab"
                  :class="{ 'is-active': sideTab === 'ANNOTATIONS' }"
                  @click="sideTab = 'ANNOTATIONS'"
                >
                  标注<span v-if="annotations.length" class="side-tab-count">{{ annotations.length }}</span>
                </button>
                <button
                  v-if="hasReferenceContext"
                  type="button"
                  class="side-tab side-tab--reference"
                  :class="{ 'is-active': sideTab === 'REFERENCE' }"
                  title="查看引用上下文与摘要"
                  @click="sideTab = 'REFERENCE'"
                >
                  引用<span
                    v-if="referenceContext?.citationContexts.length"
                    class="side-tab-count"
                  >{{ referenceContext.citationContexts.length }}</span>
                </button>
              </div>
            </header>

            <div
              v-if="hasReferenceContext"
              v-show="sideTab === 'REFERENCE'"
              class="side-body side-reference-context"
            >
              <section
                v-if="referenceContext?.citationContexts.length"
                class="ref-context-section"
              >
                <div class="ref-context-heading">
                  <span class="ref-context-badge">引用上下文</span>
                  <span class="ref-context-source">来自核心论文的引用位置</span>
                </div>
                <blockquote
                  v-for="(context, contextIndex) in referenceContext.citationContexts"
                  :key="contextIndex"
                  class="ref-context-quote"
                >
                  {{ context }}
                </blockquote>
              </section>
              <section
                v-if="referenceContext?.abstractText"
                class="ref-context-section ref-abstract-section"
              >
                <div class="ref-context-heading">
                  <span class="ref-context-badge is-abstract">摘要</span>
                </div>
                <p class="ref-abstract-text">{{ referenceContext.abstractText }}</p>
              </section>
            </div>

            <div v-show="sideTab === 'OUTLINE'" class="side-body">
              <PdfOutlinePanel
                :items="outline"
                :active-page="pageNumber"
                :loading="outlineLoading"
                :error="outlineError"
                @select="goToPage"
                @retry="loadOutline"
              />
            </div>

            <div v-show="sideTab === 'ANNOTATIONS'" class="side-body side-annotations">
              <div class="annotation-filters" data-feature="reader.annotation.filter">
                <el-select
                  :model-value="annotationSourceFilter"
                  class="annotation-filter-select"
                  size="small"
                  @update:model-value="annotationSourceFilter = $event"
                >
                  <el-option
                    v-for="option in ANNOTATION_SOURCE_OPTIONS"
                    :key="option.value"
                    :value="option.value"
                    :label="option.label"
                  />
                </el-select>
                <el-select
                  :model-value="annotationTypeFilter"
                  class="annotation-filter-select"
                  size="small"
                  @update:model-value="annotationTypeFilter = $event"
                >
                  <el-option
                    v-for="option in ANNOTATION_TYPE_OPTIONS"
                    :key="option.value"
                    :value="option.value"
                    :label="option.label"
                  />
                </el-select>
              </div>
              <LoadingSkeleton v-if="annotationsLoading" :rows="4" />
              <ErrorState
                v-else-if="annotationsError"
                :message="annotationsError"
                @retry="loadAnnotations"
              />
              <EmptyState
                v-else-if="annotations.length === 0"
                title="暂无标注"
                description="选中正文后可创建高亮、下划线、文字批注或便签"
              />
              <EmptyState
                v-else-if="filteredAnnotations.length === 0"
                title="没有符合条件的标注"
                description="调整来源或类型筛选查看其他标注"
              />
              <ul v-else class="annotation-list">
                <li
                  v-for="item in filteredAnnotations"
                  :key="item.id"
                  class="annotation-item"
                  :class="{
                    'is-active': activeAnnotationId === item.id,
                    'is-expanded': isAnnotationExpanded(item.id),
                  }"
                  title="双击展开或收起完整内容"
                  @click="focusAnnotation(item)"
                  @dblclick.stop="toggleAnnotationExpanded(item.id)"
                >
                  <div class="annotation-meta">
                    <span class="annotation-color">
                      <span
                        class="annotation-number"
                        :style="{ backgroundColor: annotationColorOf(item.color).solid }"
                      >
                        {{ annotationNumberOf(item.id) }}
                      </span>
                      <span
                        class="color-dot"
                        :style="{ backgroundColor: annotationColorOf(item.color).solid }"
                      ></span>
                      {{ annotationColorOf(item.color).label }}
                    </span>
                    <span class="annotation-badges">
                      <span class="annotation-type-badge">{{
                        ANNOTATION_TYPE_LABELS[annotationTypeOf(item)]
                      }}</span>
                      <span v-if="!isLocalAnnotation(item)" class="annotation-source-badge">
                        Zotero 导入
                      </span>
                      <span v-if="annotationSyncLabel(item)" class="annotation-sync-badge">
                        {{ annotationSyncLabel(item) }}
                      </span>
                      <span
                        v-if="fallbackFailedIds.has(item.id)"
                        class="annotation-sync-badge is-warn"
                      >
                        定位已失效
                      </span>
                      <span class="annotation-page">第 {{ item.pageNumber }} 页</span>
                    </span>
                  </div>
                  <div
                    v-if="item.quote"
                    class="annotation-block annotation-quote-block"
                    :style="{ borderLeftColor: annotationColorOf(item.color).solid }"
                  >
                    <span class="annotation-block-label">原文</span>
                    <p class="annotation-quote" :title="item.quote">{{ item.quote }}</p>
                  </div>
                  <div v-if="item.extra?.translation" class="annotation-block annotation-translate-block">
                    <span class="annotation-block-label is-translate">译文</span>
                    <p class="annotation-translate">{{ item.extra.translation }}</p>
                  </div>
                  <div
                    v-if="item.comment && inlineEditId !== item.id"
                    class="annotation-block annotation-note-block"
                  >
                    <span class="annotation-block-label is-note">批注</span>
                    <p class="annotation-comment">{{ item.comment }}</p>
                  </div>
                  <div v-if="item.tags?.length && inlineEditId !== item.id" class="annotation-tags">
                    <span v-for="tag in item.tags" :key="tag" class="annotation-tag">{{ tag }}</span>
                  </div>
                  <div
                    v-if="inlineEditId === item.id"
                    class="annotation-inline-editor"
                    @click.stop
                    @dblclick.stop
                  >
                    <p class="inline-label">批注内容</p>
                    <el-input
                      v-model="inlineEditForm.comment"
                      type="textarea"
                      :rows="3"
                      maxlength="2000"
                      show-word-limit
                      placeholder="记录你的想法，可留空"
                    />
                    <p class="inline-label">标签（可选，多个用逗号分隔）</p>
                    <el-input
                      v-model="inlineEditForm.tagsInput"
                      maxlength="200"
                      placeholder="例如：方法，实验"
                    />
                    <p class="inline-label">颜色</p>
                    <div class="color-palette inline-palette">
                      <button
                        v-for="color in ANNOTATION_PALETTE"
                        :key="color.value"
                        type="button"
                        class="palette-swatch"
                        :class="{ 'is-selected': inlineEditForm.color === color.value }"
                        :style="{ backgroundColor: color.tint, borderColor: color.solid }"
                        :title="color.label"
                        @click="inlineEditForm.color = color.value"
                      >
                        <span class="palette-dot" :style="{ backgroundColor: color.solid }"></span>
                      </button>
                    </div>
                    <div class="inline-actions">
                      <el-button size="small" @click.stop="cancelInlineEdit">取消</el-button>
                      <el-button
                        size="small"
                        type="primary"
                        :loading="annotationSubmitting"
                        @click.stop="saveInlineEdit"
                      >
                        保存
                      </el-button>
                    </div>
                  </div>
                  <div v-if="inlineEditId !== item.id" class="annotation-actions">
                    <span v-if="!isLocalAnnotation(item)" class="annotation-readonly">只读</span>
                    <template v-else>
                      <el-button
                        link
                        type="primary"
                        size="small"
                        @click.stop="openEditAnnotation(item)"
                      >
                        编辑
                      </el-button>
                      <el-button
                        link
                        type="danger"
                        size="small"
                        :loading="deletingAnnotationId === item.id"
                        @click.stop="removeAnnotation(item)"
                      >
                        删除
                      </el-button>
                    </template>
                  </div>
                </li>
              </ul>
            </div>
          </aside>
        </transition>

        <div class="reader-main">
          <PdfFlowView
            v-if="pdfDoc"
            ref="flowRef"
            :doc="pdfDoc"
            :zoom="zoom"
            :initial-page="initialPage"
            :paper-id="paperId"
            :annotations="annotations"
            :evidence-focus="evidenceFocus"
            :active-tool="activeTool"
            @page-change="handlePageChange"
            @selection="handleSelection"
            @translation="handleSelectionTranslation"
            @ask="handleAsk"
            @select-annotation="selectPageAnnotation"
            @create="handleCreateAnnotation"
            @translate-annotate="handleTranslateAnnotate"
            @draw-area="handleDrawArea"
            @draw-ink="handleDrawInk"
            @annotation-fallback="handleAnnotationFallback"
            @evidence-status="handleEvidenceStatus"
          />
          <div v-else-if="pdfLoading" class="canvas-placeholder">
            <LoadingSkeleton :rows="6" />
          </div>
          <div v-else-if="pdfError" class="canvas-placeholder">
            <p class="placeholder-title">PDF 加载失败</p>
            <p class="placeholder-desc">{{ pdfError }}</p>
            <div class="placeholder-actions">
              <el-button size="small" type="primary" plain @click="loadPdf(paper.fileId)">
                重新加载
              </el-button>
              <el-button size="small" @click="backToLiterature">{{ backLabel }}</el-button>
            </div>
          </div>
          <div v-else-if="pdfSkipped" class="canvas-placeholder">
            <p class="placeholder-title">已跳过 PDF 渲染</p>
            <p class="placeholder-desc">
              当前数据源未提供 PDF 文件流（Mock 数据不含二进制），目录与页码跳转仍可使用。
            </p>
          </div>
          <div v-else class="canvas-placeholder">
            <EmptyState title="没有可显示的页面" description="该文献暂无可渲染的 PDF 内容" />
          </div>
        </div>

      </div>

      <el-dialog
        v-model="annotationDialogVisible"
        :title="`添加${ANNOTATION_TYPE_LABELS[annotationForm.type]}`"
        width="480px"
        append-to-body
      >
        <div class="annotation-dialog">
          <p class="dialog-label">批注类型</p>
          <p class="dialog-type">{{ ANNOTATION_TYPE_LABELS[annotationForm.type] }}</p>
          <p
            v-if="annotationForm.type === 'AREA' || annotationForm.type === 'INK'"
            class="dialog-hint"
          >
            {{
              annotationForm.type === 'AREA'
                ? '已在页面上框选区域，可补充批注内容后保存'
                : '已完成墨迹绘制，可补充批注内容后保存'
            }}
          </p>
          <template v-if="pendingSelection?.text">
            <p class="dialog-label">选中文本</p>
            <p class="dialog-quote">{{ pendingSelection?.text }}</p>
          </template>
          <template v-if="pendingTranslation">
            <p class="dialog-label">译文（将随批注一并保存）</p>
            <p class="dialog-quote dialog-translate">{{ pendingTranslation }}</p>
          </template>
          <p class="dialog-label">批注内容</p>
          <el-input
            v-model="annotationForm.comment"
            type="textarea"
            :rows="3"
            maxlength="2000"
            show-word-limit
            placeholder="记录你的想法，可留空仅做标记"
          />
          <p class="dialog-label">标签（可选，多个用逗号分隔）</p>
          <el-input
            v-model="annotationForm.tagsInput"
            maxlength="200"
            placeholder="例如：方法，实验"
          />
          <p class="dialog-label">颜色</p>
          <div class="color-palette">
            <button
              v-for="color in ANNOTATION_PALETTE"
              :key="color.value"
              type="button"
              class="palette-swatch"
              :class="{ 'is-selected': annotationForm.color === color.value }"
              :style="{ backgroundColor: color.tint, borderColor: color.solid }"
              :title="color.label"
              @click="annotationForm.color = color.value"
            >
              <span class="palette-dot" :style="{ backgroundColor: color.solid }"></span>
            </button>
          </div>
        </div>
        <template #footer>
          <el-button size="small" @click="annotationDialogVisible = false">取消</el-button>
          <el-button
            size="small"
            type="primary"
            :loading="annotationSubmitting"
            @click="submitAnnotation"
          >
            保存批注
          </el-button>
        </template>
      </el-dialog>
    </template>
  </section>
</template>

<style scoped>
/* 阅读器整体：浅灰蓝底 + 细分割线，保持长时间阅读的清爽与舒适 */
.reader-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background-color: var(--color-bg-page);
}

.reader-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-7) var(--space-6);
}

.state-back {
  align-self: center;
}

.reader-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  flex: none;
  height: 54px;
  padding: 0 var(--space-4);
  background-color: var(--color-bg-surface);
  border-bottom: 1px solid var(--color-border);
}

.reader-evidence-banner {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: 7px var(--space-4);
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-info);
  background-color: var(--color-info-soft);
  border-bottom: 1px solid rgba(99, 132, 167, 0.2);
}

.reader-evidence-banner.is-success {
  color: var(--color-success);
  background-color: var(--color-success-soft);
  border-bottom-color: rgba(86, 132, 109, 0.2);
}

.reader-evidence-banner.is-warning {
  color: var(--color-warning);
  background-color: var(--color-warning-soft);
  border-bottom-color: rgba(168, 137, 93, 0.24);
}

.evidence-banner-text {
  min-width: 0;
  word-break: break-word;
}

.evidence-banner-close {
  flex: none;
  padding: 0 4px;
  font-family: inherit;
  font-size: var(--font-size-base);
  line-height: 1;
  color: inherit;
  cursor: pointer;
  background: none;
  border: none;
  opacity: 0.65;
}

.evidence-banner-close:hover {
  opacity: 1;
}

.topbar-identity {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-width: 0;
}

.back-button {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  font-size: 15px;
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--color-border);
  border-radius: 50%;
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.back-button:hover {
  color: var(--color-primary);
  background-color: var(--color-bg-hover);
}

.title-block {
  min-width: 0;
  line-height: 1.3;
}

.reader-title {
  margin: 0;
  overflow: hidden;
  font-family: var(--font-family-display);
  font-size: 14px;
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.reader-meta {
  margin: 1px 0 0;
  overflow: hidden;
  font-size: 11px;
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.topbar-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: var(--space-3);
}

.topbar-divider {
  width: 1px;
  height: 18px;
  background-color: var(--color-border);
}

.panel-toggle {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 10px;
  font-family: inherit;
  font-size: 12px;
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.panel-toggle:hover {
  color: var(--color-text-primary);
  background-color: var(--color-bg-hover);
}

.panel-toggle:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.panel-toggle.is-active {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.reader-stage {
  position: relative;
  display: flex;
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.reader-outline {
  display: flex;
  flex: none;
  flex-direction: column;
  width: 236px;
  overflow: hidden;
  background-color: var(--color-bg-sidebar);
  border-right: 1px solid var(--color-border);
}

/* 左侧面板标题页签：目录与标注共用同一内容区，通过页签切换 */
.side-head {
  flex: none;
  padding: var(--space-2) var(--space-3) var(--space-1);
  border-bottom: 1px solid var(--color-border-subtle);
}

.side-tabs {
  display: flex;
  gap: 2px;
  padding: 2px;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.side-tab {
  display: inline-flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  gap: 5px;
  padding: 5px 10px;
  font-family: inherit;
  font-size: 12px;
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.side-tab.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.side-tab-count {
  font-family: var(--font-family-mono, monospace);
  font-size: 9px;
  color: var(--color-text-tertiary);
}

.side-body {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.side-annotations {
  padding: var(--space-2);
  overflow: auto;
}

.side-tab--reference.is-active {
  color: var(--color-warning);
}

.side-reference-context {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 12px;
  overflow: auto;
}

.ref-context-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ref-context-heading {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.ref-context-badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--color-warning);
  background-color: var(--color-finding-soft);
  border-radius: 999px;
}

.ref-context-badge.is-abstract {
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
}

.ref-context-source {
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.ref-context-quote {
  position: relative;
  margin: 0;
  padding: 10px 12px 10px 14px;
  font-size: 13px;
  line-height: 1.75;
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
  background: var(--color-finding-soft);
  border-left: 3px solid var(--color-finding);
  border-radius: 0 var(--radius-md) var(--radius-md) 0;
}

.ref-abstract-section {
  padding-top: 2px;
}

.ref-abstract-text {
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--color-text-secondary);
  overflow-wrap: anywhere;
}

.reader-main {
  display: flex;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

.reader-drawer {
  position: fixed;
  z-index: 30;
  display: flex;
  flex-direction: column;
  width: 380px;
  max-width: calc(100vw - 24px);
  height: min(78vh, 820px);
  max-height: calc(100vh - 24px);
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-modal);
  box-shadow: var(--shadow-lg);
}

.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  flex: none;
  padding: var(--space-2) var(--space-3);
  cursor: grab;
  user-select: none;
  border-bottom: 1px solid var(--color-border-subtle);
}

.drawer-head.is-dragging {
  cursor: grabbing;
}

/* 拖动把手：细横条提示可按住标题栏移动浮窗 */
.drawer-grip {
  width: 32px;
  height: 4px;
  background-color: var(--color-border-strong);
  border-radius: 999px;
}

.drawer-close {
  padding: 0 4px;
  font-size: 18px;
  line-height: 1;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
}

.drawer-close:hover {
  color: var(--color-text-primary);
}

.drawer-ai {
  flex: 1;
  min-height: 0;
  overflow: auto;
}

.annotation-filters {
  display: flex;
  gap: 6px;
  margin-bottom: var(--space-2);
}

.annotation-filter-select {
  flex: 1;
  min-width: 0;
}

.annotation-filter-select :deep(.el-select__wrapper) {
  min-height: 28px;
  padding: 0 8px;
  font-size: 12px;
  border-radius: var(--radius-md);
  box-shadow: 0 0 0 1px var(--color-border) inset;
}

.annotation-filter-select :deep(.el-select__selected-item) {
  color: var(--color-text-primary);
}

.annotation-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.annotation-item {
  padding: var(--space-2) var(--space-3);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.annotation-item:hover {
  border-color: var(--color-border-strong);
}

.annotation-item.is-active {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.annotation-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.annotation-color {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex: none;
}

.annotation-number {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 4px;
  font-size: 10px;
  font-weight: 600;
  line-height: 1;
  color: #fff;
  border-radius: 999px;
}

.annotation-badges {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
}

.annotation-type-badge,
.annotation-source-badge,
.annotation-sync-badge {
  padding: 1px 6px;
  font-size: 10px;
  line-height: 1.4;
  white-space: nowrap;
  border-radius: 999px;
}

.annotation-type-badge {
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
}

.annotation-source-badge {
  color: var(--color-warning);
  background-color: var(--color-warning-soft);
}

.annotation-sync-badge {
  color: var(--color-info);
  background-color: var(--color-info-soft);
}

.annotation-sync-badge.is-warn {
  color: var(--color-danger);
  background-color: var(--color-danger-soft);
}

.annotation-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: var(--space-1);
}

.annotation-tag {
  padding: 1px 6px;
  font-size: 10px;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}

.annotation-readonly {
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.color-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

/* 原文与批注分区展示：原文降级为灰色短引用，批注作为阅读重点放大 */
.annotation-block {
  padding: 6px 8px 6px 10px;
  margin-top: 6px;
  border-left: 3px solid transparent;
  border-radius: 0 6px 6px 0;
}

.annotation-note-block {
  background-color: var(--color-primary-light-9);
  border-left-color: var(--color-primary);
}

.annotation-translate-block {
  background-color: var(--color-bg-subtle);
  border-left-color: var(--color-data);
}

.annotation-block-label {
  display: inline-block;
  margin-bottom: 2px;
  font-size: 10px;
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.08em;
  color: var(--color-text-tertiary);
}

.annotation-block-label.is-note {
  color: var(--color-primary);
}

.annotation-block-label.is-translate {
  color: var(--color-text-secondary);
}

.annotation-quote,
.annotation-comment,
.annotation-translate {
  margin: 0;
  overflow-wrap: anywhere;
}

.annotation-translate {
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-secondary);
}

/* 默认紧凑展示：原文、译文、批注均最多两行，双击卡片展开完整内容 */
.annotation-item:not(.is-expanded) .annotation-quote,
.annotation-item:not(.is-expanded) .annotation-translate,
.annotation-item:not(.is-expanded) .annotation-comment {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.annotation-item.is-expanded .annotation-quote,
.annotation-item.is-expanded .annotation-translate,
.annotation-item.is-expanded .annotation-comment {
  display: block;
  overflow: visible;
  -webkit-line-clamp: unset;
}

/* 原文只保留少量引用：灰色小字，最多两行，完整内容见悬停提示 */
.annotation-quote {
  font-size: 12px;
  line-height: 1.55;
  color: var(--color-text-tertiary);
}

/* 批注是用户自己的内容：字号更大、颜色更深，形成阅读重点 */
.annotation-comment {
  font-size: 15px;
  font-weight: var(--font-weight-medium);
  line-height: 1.65;
  color: var(--color-secondary);
}

.annotation-inline-editor {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: var(--space-2);
  margin-top: var(--space-2);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.inline-label {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.inline-palette {
  gap: 5px;
}

.inline-palette .palette-swatch {
  width: 24px;
  height: 24px;
}

.inline-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: 2px;
}

.annotation-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-1);
  margin-top: var(--space-1);
}

.canvas-placeholder {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  padding: var(--space-9) var(--space-6);
  text-align: center;
}

.placeholder-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
}

.placeholder-desc {
  margin: 0;
  max-width: 420px;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.placeholder-actions {
  display: flex;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.annotation-dialog {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.dialog-label {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.dialog-type {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.dialog-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.dialog-quote {
  margin: 0;
  max-height: 120px;
  padding: var(--space-2) var(--space-3);
  overflow: auto;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.dialog-translate {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.color-palette {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.palette-swatch {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  cursor: pointer;
  border: 1.5px solid transparent;
  border-radius: 50%;
  transition:
    transform var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

.palette-swatch:hover {
  transform: scale(1.08);
}

.palette-swatch.is-selected {
  box-shadow: 0 0 0 2px #fff, 0 0 0 3.5px rgba(113, 142, 175, 0.65);
}

.palette-dot {
  width: 12px;
  height: 12px;
  border-radius: 50%;
}

/* 目录与抽屉滑入动画 */
.outline-slide-enter-active,
.outline-slide-leave-active {
  transition: width var(--duration-fast) var(--ease-standard), opacity var(--duration-fast) var(--ease-standard);
}

.outline-slide-enter-from,
.outline-slide-leave-to {
  width: 0;
  opacity: 0;
}

.drawer-slide-enter-active,
.drawer-slide-leave-active {
  transition: transform var(--duration-base) var(--ease-standard), opacity var(--duration-base) var(--ease-standard);
}

.drawer-slide-enter-from,
.drawer-slide-leave-to {
  opacity: 0;
  transform: translateX(24px);
}

@media (max-width: 1180px) {
  .reader-meta {
    display: none;
  }

  .reader-outline {
    width: 200px;
  }
}

@media (max-width: 960px) {
  .reader-outline {
    position: absolute;
    top: 0;
    bottom: 0;
    left: 0;
    z-index: 4;
    box-shadow: 18px 0 40px -28px rgba(28, 32, 38, 0.55);
  }

  .topbar-actions {
    gap: var(--space-2);
  }
}
</style>
