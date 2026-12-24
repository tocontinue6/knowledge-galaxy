<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchTask } from '@/api/task'
import {
  analyzeResearchRelations,
  confirmResearchRelation,
  extractReferencePapers,
  fetchActiveReferenceDownloadTask,
  fetchBasicExtraction,
  fetchReferenceDownloadTask,
  fetchReferencePapers,
  fetchResearchRelationPair,
  requestCandidateScreening,
  retryReferenceDownloadItem,
  searchByKnowledgeNodes,
  searchCitingPapers,
  searchReferencePapers,
  startReferenceDownloadBatch,
} from '@/api/referencePaper'
import { isApiError } from '@/request/error'
import { usePolling } from '@/composables/usePolling'
import type { TaskItem } from '@/types/task'
import type {
  BasicExtractionResponse,
  ReferenceConnectionType,
  ReferenceDownloadTask,
  ReferenceDownloadTaskItem,
  ReferenceEvidenceCompleteness,
  ReferenceImportanceLevel,
  ReferenceIncludeBatchResponse,
  ReferencePaperItem,
  ReferenceRecommendationLevel,
  ReferenceRelevanceType,
  ReferenceVerificationStatus,
  ResearchRelationAnalysis,
} from '@/types/referencePaper'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

type MatchState = 'matched' | 'medium' | 'unmatched' | 'failed'
type NoticeType = 'success' | 'warning' | 'error' | 'info'

interface Notice {
  type: NoticeType
  text: string
}

const props = withDefaults(
  defineProps<{
    visible: boolean
    projectId: number
    paperId: number
    paperTitle?: string
  }>(),
  { paperTitle: '' },
)

const emit = defineEmits<{
  'update:visible': [value: boolean]
  'download-finished': []
}>()

const IMPORTANCE_LABELS: Record<ReferenceImportanceLevel, string> = {
  CORE: '核心推荐',
  IMPORTANT: '重要推荐',
  NORMAL: '一般参考',
}

const SOURCE_LABELS: Record<string, string> = {
  CROSSREF: 'Crossref',
  OPENALEX: 'OpenAlex',
  SEMANTIC_SCHOLAR: 'Semantic Scholar',
  UNPAYWALL: 'Unpaywall',
}

const OA_STATUS_LABELS: Record<string, string> = {
  gold: 'Gold',
  green: 'Green',
  hybrid: 'Hybrid',
  bronze: 'Bronze',
  closed: 'Closed',
}

const CONFIDENCE_LABELS: Record<string, string> = {
  HIGH: '高',
  MEDIUM: '中',
  LOW: '低',
}

const DOWNLOAD_STATUS_LABELS: Record<string, string> = {
  PENDING: '待获取',
  DOWNLOADING: '下载中',
  SUCCESS: '已获取全文',
  NO_OPEN_ACCESS: '无公开全文',
  SUBSCRIPTION_REQUIRED: '需要订阅',
  DOWNLOAD_FAILED: '下载失败',
  INVALID_PDF: '文件无效',
  MANUAL_UPLOADED: '已手动上传',
}

const DOWNLOAD_FAILURE_STATUSES = new Set([
  'NO_OPEN_ACCESS',
  'SUBSCRIPTION_REQUIRED',
  'DOWNLOAD_FAILED',
  'INVALID_PDF',
])

const VERSION_TYPE_LABELS: Record<string, string> = {
  PUBLISHER: '出版社正式版',
  REPOSITORY: '仓储版',
  PREPRINT: '预印本',
}

const SOURCE_TYPE_LABELS: Record<string, string> = {
  REFERENCE: '向前追溯 · 参考文献',
  CITING: '向后追踪 · 被引文献',
  MANUAL: '手动导入',
  KNOWLEDGE: '知识节点检索',
}

const CONNECTION_TYPE_LABELS: Record<ReferenceConnectionType, string> = {
  A: 'A · 相同具体知识实体',
  B: 'B · 同一知识体系成员',
  C: 'C · 版本/改进/变体',
  D: 'D · 相同研究问题其他路线',
  NONE: '未发现可靠知识关联',
}

const RECOMMENDATION_LEVEL_LABELS: Record<ReferenceRecommendationLevel, string> = {
  HIGH: '高度相关',
  MEDIUM: '具有明确知识关联',
  SUPPLEMENT: '补充关联',
  NOT_RECOMMENDED: '低相关/不推荐',
}

const EVIDENCE_COMPLETENESS_LABELS: Record<ReferenceEvidenceCompleteness, string> = {
  FULL_TEXT: '全文证据',
  ABSTRACT_ONLY: '仅标题与摘要',
  TITLE_ONLY: '仅标题元数据',
  NONE: '无文本证据',
}

const VERIFICATION_STATUS_LABELS: Record<ReferenceVerificationStatus, string> = {
  CONFIRMED: '已确认',
  PENDING_VERIFY: '待验证',
  NOT_VERIFIED: '未验证',
}

const NODE_TYPE_LABELS: Record<string, string> = {
  METHOD: '研究方法',
  EXISTING_METHOD: '已有方法',
  MODEL: '模型',
  MODEL_MODULE: '模型模块',
  ALGORITHM: '算法',
  ALGORITHM_STEP: '算法步骤',
  MECHANISM: '核心机制',
  DATA_PROCESSING: '数据处理技术',
  DATA_OPERATION: '数据操作',
  IMPROVEMENT: '创新与改进',
  THEORY: '理论',
  CONCEPT: '核心概念',
  PROBLEM: '研究问题',
  MOTIVATION: '研究动机',
}

const YEAR_PRIORITY_LABELS: Record<string, string> = {
  RECENT_3Y: '近 3 年优先',
  RECENT_5Y: '近 5 年',
  OLDER: '5 年以上',
  UNKNOWN: '年份未知',
}

const RELEVANCE_TYPE_LABELS: Record<ReferenceRelevanceType, string> = {
  BOTH: '内容与方法均相关',
  CONTENT: '研究内容相关',
  METHOD: '研究方法相关',
  GENERAL: '一般相关',
}

const BASIC_EXTRACTION_STATUS_LABELS: Record<string, string> = {
  PENDING: '基础提取排队中',
  PROCESSING: '基础提取中',
  COMPLETED: '基础提取完成',
  PARTIAL: '基础提取部分完成',
  FAILED: '基础提取失败',
  DOWNLOAD_FAILED: '全文获取失败',
  PARSE_FAILED: '论文解析失败',
  NOT_STARTED: '尚未提取基础信息',
}

const EXTRACTION_ITEM_STATUS_LABELS: Record<string, string> = {
  EXTRACTED: '已提取（有原文证据）',
  MISSING: '论文未提及',
  UNCONFIRMED: '待确认',
}

const EXTRACTION_SOURCE_LABELS: Record<string, string> = {
  AUTHOR_STATEMENT: '作者陈述',
  MODEL_INFERENCE: '模型归纳',
  NONE: '无',
}

const RELATION_STATUS_LABELS: Record<string, string> = {
  NOT_ANALYZED: '尚未分析',
  RELATION_FOUND: '已识别重要研究关系',
  NO_RELATION: '暂无重要研究关系',
  UNCERTAIN: '无法判断（证据不足）',
  FAILED: '分析失败',
}

const RELATION_CONFIDENCE_LABELS: Record<string, string> = {
  HIGH: '高置信度',
  MEDIUM: '中置信度',
  LOW: '低置信度',
}

const RELATION_EVIDENCE_LABELS: Record<string, string> = {
  SUPPORTED: '双方证据充分',
  INSUFFICIENT: '证据不足 · 待确认',
}

const RELATION_CONFIRM_LABELS: Record<string, string> = {
  PENDING: '待确认',
  CONFIRMED: '已确认',
  REJECTED: '已驳回',
}

interface ListSection {
  key: string
  title: string
  hint: string
  items: ReferencePaperItem[]
}

const references = ref<ReferencePaperItem[]>([])
const loading = ref(false)
const listError = ref('')
const extracting = ref(false)
const searching = ref(false)
const searchingCiting = ref(false)
const searchingKnowledge = ref(false)
const searchingCombined = ref(false)
const unifiedSearchNotice = ref<Notice | null>(null)
const knowledgeNotice = ref<Notice | null>(null)
const citingNotice = ref<Notice | null>(null)
const showLowRelevance = ref(false)
const startingScreening = ref(false)
const screeningTask = ref<TaskItem | null>(null)
const screeningPollError = ref('')
const screeningNotice = ref<Notice | null>(null)
const including = ref(false)
const includeNotice = ref<Notice | null>(null)
const includeResult = ref<ReferenceIncludeBatchResponse | null>(null)
const startingDownload = ref(false)
const downloadTask = ref<ReferenceDownloadTask | null>(null)
const downloadPollError = ref('')
const downloadNotice = ref<Notice | null>(null)
const retryingItemId = ref<number | null>(null)
const expandedExtractionId = ref<number | null>(null)
const extractionCache = ref<
  Record<number, { loading: boolean; error: string; data: BasicExtractionResponse | null }>
>({})
const expandedRelationId = ref<number | null>(null)
const relationCache = ref<
  Record<number, { loading: boolean; error: string; submitting: boolean; data: ResearchRelationAnalysis | null }>
>({})
const searchNotice = ref<Notice | null>(null)
const selectedIds = ref<Set<number>>(new Set())
const confirmedMediumIds = ref<Set<number>>(new Set())

const visibleModel = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const confirmedStorageKey = computed(
  () => `reference-paper-confirmed:${props.projectId}:${props.paperId}`,
)
const screeningTaskStorageKey = computed(
  () => `reference-paper-screening-task:${props.projectId}:${props.paperId}`,
)
const downloadTaskStorageKey = computed(
  () => `reference-paper-download-task:${props.projectId}:${props.paperId}`,
)

const screeningActive = computed(() => {
  const status = screeningTask.value?.status
  return status === 'PENDING' || status === 'RUNNING'
})

const downloadActive = computed(() => isActiveDownloadStatus(downloadTask.value?.taskStatus))
const screeningShouldPoll = computed(() => props.visible && screeningActive.value)
const downloadShouldPoll = computed(() => downloadActive.value)
const busy = computed(
  () =>
    extracting.value ||
    searching.value ||
    searchingCiting.value ||
    searchingKnowledge.value ||
    searchingCombined.value ||
    startingScreening.value ||
    screeningActive.value ||
    including.value ||
    startingDownload.value ||
    downloadActive.value,
)

const downloadProgress = computed(() => {
  const task = downloadTask.value
  if (!task) {
    return 0
  }
  if (task.taskStatus === 'COMPLETED' || task.taskStatus === 'FAILED') {
    return 100
  }
  if (task.totalCount <= 0) {
    return 0
  }
  const finished = task.successCount + task.failedCount
  return Math.min(99, Math.round((finished / task.totalCount) * 100))
})

const downloadProgressStatus = computed<'success' | 'warning' | 'exception' | undefined>(() => {
  const task = downloadTask.value
  if (!task) {
    return undefined
  }
  if (task.taskStatus === 'FAILED') {
    return 'exception'
  }
  if (task.taskStatus === 'COMPLETED') {
    return task.failedCount > 0 ? 'warning' : 'success'
  }
  return undefined
})

const downloadPanelTitle = computed(() => {
  const task = downloadTask.value
  if (!task) {
    return ''
  }
  if (task.taskStatus === 'PENDING') {
    return '等待后台开始下载引用论文全文'
  }
  if (task.taskStatus === 'RUNNING') {
    return '正在后台批量下载引用论文全文'
  }
  if (task.taskStatus === 'FAILED') {
    return '批量下载任务失败'
  }
  return task.failedCount > 0 ? '批量下载完成（存在失败条目）' : '批量下载完成'
})

const failedDownloadItems = computed(() =>
  (downloadTask.value?.items ?? []).filter((item) => DOWNLOAD_FAILURE_STATUSES.has(item.status)),
)

const searchedCount = computed(
  () =>
    references.value.filter(
      (item) => item.matchConfidence !== null || item.matchStatus !== 'UNMATCHED',
    ).length,
)

const pendingMediumCount = computed(
  () =>
    references.value.filter(
      (item) => matchState(item) === 'medium' && !confirmedMediumIds.value.has(item.id),
    ).length,
)

const selectedCount = computed(() => selectedIds.value.size)

const screenedCount = computed(
  () => references.value.filter((item) => item.relevanceType !== null).length,
)

const contentRelatedCount = computed(
  () =>
    references.value.filter(
      (item) => item.relevanceType === 'CONTENT' || item.relevanceType === 'BOTH',
    ).length,
)

const methodRelatedCount = computed(
  () =>
    references.value.filter(
      (item) => item.relevanceType === 'METHOD' || item.relevanceType === 'BOTH',
    ).length,
)

const hasAssociationResults = computed(() =>
  references.value.some(
    (item) =>
      item.connectionType !== null || item.associationScore !== null || item.recommendationLevel !== null,
  ),
)

const highRelevanceCount = computed(
  () =>
    references.value.filter(
      (item) => !isLowRelevance(item) && (item.recommendationLevel === 'HIGH' || (item.associationScore ?? 0) >= 80),
    ).length,
)

const mediumRelevanceCount = computed(
  () =>
    references.value.filter(
      (item) =>
        !isLowRelevance(item) &&
        (item.recommendationLevel === 'MEDIUM' || ((item.associationScore ?? 0) >= 60 && (item.associationScore ?? 0) < 80)),
    ).length,
)

const supplementRelevanceCount = computed(
  () =>
    references.value.filter(
      (item) =>
        !isLowRelevance(item) &&
        (item.recommendationLevel === 'SUPPLEMENT' || ((item.associationScore ?? 0) >= 40 && (item.associationScore ?? 0) < 60)),
    ).length,
)

const lowRelevanceCount = computed(() => references.value.filter((item) => isLowRelevance(item)).length)

const includedCount = computed(
  () => references.value.filter((item) => item.includedStatus === 'INCLUDED').length,
)

const visibleItems = computed(() => [...references.value].sort(compareItems))

const visibleSections = computed<ListSection[]>(() => {
  const all = visibleItems.value
  if (all.length === 0) {
    return []
  }
  if (hasAssociationResults.value) {
    const active = all.filter((item) => !isLowRelevance(item))
    const low = all.filter((item) => isLowRelevance(item))
    const sections: ListSection[] = [
      {
        key: 'A',
        title: 'A · 相同具体知识实体',
        hint: '实际使用相同具体模型、算法、方法、技术或理论（需技术内涵与证据一致）',
        items: active.filter((item) => item.connectionType === 'A'),
      },
      {
        key: 'B',
        title: 'B · 同一知识体系成员',
        hint: '属于同一具体方法/模型体系，但采用不同具体技术实现',
        items: active.filter((item) => item.connectionType === 'B'),
      },
      {
        key: 'C',
        title: 'C · 同一知识体系的版本或变体',
        hint: '存在明确技术继承、改进、扩展或变体设计',
        items: active.filter((item) => item.connectionType === 'C'),
      },
      {
        key: 'D',
        title: 'D · 相同研究问题下的其他技术路线',
        hint: '补充推荐：研究问题相同或高度相关，但技术路线不同',
        items: active.filter((item) => item.connectionType === 'D'),
      },
      {
        key: 'unscored',
        title: '尚未完成知识关联精筛',
        hint: '未纳入 A/B/C/D 明确关联，可执行 AI 精筛或按需查看',
        items: active.filter(
          (item) => !item.connectionType || item.connectionType === 'NONE',
        ),
      },
    ]
    if (showLowRelevance.value && low.length > 0) {
      sections.push({
        key: 'low',
        title: '低相关 / 无可靠知识关联（默认不推荐）',
        hint: '评分低于阈值、证据不足或未发现可靠知识节点关联',
        items: low,
      })
    }
    return sections.filter((section) => section.items.length > 0)
  }
  if (all.some((item) => item.relevanceType !== null)) {
    const content = all.filter(
      (item) => item.relevanceType === 'CONTENT' || item.relevanceType === 'BOTH',
    )
    const method = all.filter((item) => item.relevanceType === 'METHOD')
    const contentIds = new Set([...content, ...method].map((item) => item.id))
    const other = all.filter((item) => !contentIds.has(item.id))
    const sections: ListSection[] = [
      {
        key: 'content',
        title: '研究内容相关',
        hint: '研究问题、对象或场景相关（含内容与方法均相关）',
        items: content,
      },
      {
        key: 'method',
        title: '研究方法相关',
        hint: '方法、模型、算法或技术路线相关',
        items: method,
      },
      {
        key: 'other',
        title: '其他候选',
        hint: '一般背景、未精筛或相关度较低，可按需查看',
        items: other,
      },
    ]
    return sections.filter((section) => section.items.length > 0)
  }
  const recommended = all.filter((item) => isRecommended(item))
  const rest = all.filter((item) => !isRecommended(item))
  const sections: ListSection[] = [
    {
      key: 'recommended',
      title: '重点推荐',
      hint: '核心推荐 / 重要推荐置顶，按相关度排序',
      items: recommended,
    },
    {
      key: 'other',
      title: '其他文献',
      hint: '一般参考、未分析或未匹配文献，可按需查看与调整',
      items: rest,
    },
  ]
  return sections.filter((section) => section.items.length > 0)
})

usePolling(screeningShouldPoll, pollScreeningTask, 2000)
usePolling(downloadShouldPoll, pollDownloadTask, 2000)

watch(
  () => props.visible,
  (visible) => {
    if (visible && props.projectId > 0 && props.paperId > 0) {
      void openDialog()
    }
  },
  { immediate: true },
)

async function openDialog(): Promise<void> {
  loading.value = false
  listError.value = ''
  searchNotice.value = null
  citingNotice.value = null
  knowledgeNotice.value = null
  unifiedSearchNotice.value = null
  screeningNotice.value = null
  showLowRelevance.value = false
  screeningPollError.value = ''
  screeningTask.value = null
  includeNotice.value = null
  includeResult.value = null
  expandedExtractionId.value = null
  extractionCache.value = {}
  expandedRelationId.value = null
  relationCache.value = {}
  downloadNotice.value = null
  downloadPollError.value = ''
  downloadTask.value = null
  retryingItemId.value = null
  selectedIds.value = new Set()
  confirmedMediumIds.value = readConfirmedMediumIds()
  await loadReferences(false, true)
  await resumeStoredScreeningTask()
  await resumeDownloadTask()
}

async function loadReferences(silent = false, applyDefaults = false): Promise<void> {
  if (!props.visible || props.projectId <= 0 || props.paperId <= 0) {
    return
  }
  if (!silent) {
    loading.value = true
  }
  if (!silent) {
    listError.value = ''
  }
  try {
    const rows = await fetchReferencePapers(props.projectId, props.paperId)
    references.value = Array.isArray(rows) ? rows : []
    pruneConfirmedMediumIds()
    pruneSelection()
    if (applyDefaults) {
      applyDefaultSelection()
    }
  } catch (error) {
    const message = errorMessage(error, '引用文献加载失败，请稍后重试')
    if (silent) {
      ElMessage.error(message)
    } else {
      references.value = []
      listError.value = message
    }
  } finally {
    if (!silent) {
      loading.value = false
    }
  }
}

async function performExtraction(): Promise<{ type: NoticeType; message: string }> {
  try {
    const result = await extractReferencePapers(props.projectId, props.paperId)
    references.value = Array.isArray(result.references) ? result.references : []
    confirmedMediumIds.value = new Set()
    saveConfirmedMediumIds()
    clearStoredScreeningTask()
    clearStoredDownloadTask()
    downloadTask.value = null
    downloadNotice.value = null
    downloadPollError.value = ''
    selectedIds.value = new Set()
    applyDefaultSelection()
    return result.referenceCount > 0
      ? { type: 'success', message: `已提取 ${result.referenceCount} 条参考文献` }
      : { type: 'warning', message: '参考文献提取完成，但未识别到可用的参考文献' }
  } catch (error) {
    return { type: 'error', message: errorMessage(error, '提取参考文献失败，请稍后重试') }
  }
}

async function handleExtract(): Promise<void> {
  if (busy.value) {
    return
  }
  if (references.value.length > 0) {
    try {
      await ElMessageBox.confirm(
        '重新提取会替换当前已有的参考文献记录（包括已完成的学术检索与 AI 分析结果），是否继续？',
        '重新提取参考文献',
        {
          type: 'warning',
          confirmButtonText: '重新提取',
          cancelButtonText: '取消',
        },
      )
    } catch {
      return
    }
  }
  extracting.value = true
  searchNotice.value = null
  citingNotice.value = null
  knowledgeNotice.value = null
  unifiedSearchNotice.value = null
  screeningNotice.value = null
  includeNotice.value = null
  try {
    const outcome = await performExtraction()
    if (outcome.type === 'error') {
      ElMessage.error(outcome.message)
    } else if (outcome.type === 'warning') {
      ElMessage.warning(outcome.message)
    } else {
      ElMessage.success(outcome.message)
    }
  } finally {
    extracting.value = false
  }
}

async function handleSearch(): Promise<void> {
  if (busy.value) {
    return
  }
  if (references.value.length === 0) {
    ElMessage.info('请先提取参考文献')
    return
  }
  searching.value = true
  searchNotice.value = null
  unifiedSearchNotice.value = null
  try {
    const result = await searchReferencePapers(props.projectId, props.paperId)
    await loadReferences(true, false)
    const noticeText = `学术检索完成：共 ${result.total} 条，命中 ${result.foundCount} 条，未命中 ${result.noMatchCount} 条，数据源失败 ${result.errorCount} 条。`
    searchNotice.value = {
      type: result.errorCount > 0 ? 'warning' : 'success',
      text:
        result.errorCount > 0
          ? `${noticeText}部分文献的数据源暂时不可用，可稍后点击「重新检索」补全。`
          : noticeText,
    }
    applyDefaultSelection()
    if (result.errorCount > 0) {
      ElMessage.warning('学术检索已完成，但部分数据源暂时不可用')
    } else {
      ElMessage.success('学术检索完成')
    }
  } catch (error) {
    ElMessage.error(errorMessage(error, '学术检索失败，请稍后重试'))
  } finally {
    searching.value = false
  }
}

const CITING_SERVICE_ERROR_STATUSES = new Set([
  'OPENALEX_RATE_LIMIT',
  'OPENALEX_NETWORK_ERROR',
  'OPENALEX_SERVER_ERROR',
  'OPENALEX_UNKNOWN_ERROR',
])
const CITING_FAILURE_MESSAGES: Record<string, string> = {
  OPENALEX_RATE_LIMIT: 'OpenAlex 请求受到限流，请稍后重试',
  OPENALEX_NOT_FOUND: '未找到与当前核心论文可靠匹配的 OpenAlex 记录',
  OPENALEX_NETWORK_ERROR: '暂时无法连接 OpenAlex，请检查网络后重试',
  OPENALEX_SERVER_ERROR: 'OpenAlex 服务暂时不可用，请稍后重试',
  OPENALEX_METADATA_INSUFFICIENT: '论文缺少 DOI 和标题，无法定位 OpenAlex 记录',
  OPENALEX_MATCH_AMBIGUOUS: '找到多个相似论文，无法确认当前论文对应的 OpenAlex 记录',
  OPENALEX_UNKNOWN_ERROR: '定位 OpenAlex 记录失败，请稍后重试',
}

async function handleCitingSearch(): Promise<void> {
  if (busy.value) {
    return
  }
  searchingCiting.value = true
  citingNotice.value = null
  unifiedSearchNotice.value = null
  includeNotice.value = null
  try {
    const result = await searchCitingPapers(props.projectId, props.paperId)
    await loadReferences(true, false)
    const failureStatus = result.status && result.status !== 'SUCCESS' ? result.status : ''
    if (failureStatus) {
      const text = result.message || CITING_FAILURE_MESSAGES[failureStatus] || '向后追踪失败，请稍后重试'
      const isServiceError = CITING_SERVICE_ERROR_STATUSES.has(failureStatus)
      citingNotice.value = { type: isServiceError ? 'error' : 'warning', text }
      if (isServiceError) {
        ElMessage.error(text)
      } else {
        ElMessage.warning(text)
      }
    } else if (result.message) {
      // 兼容旧后端：缺少 status 时按原逻辑展示 message
      citingNotice.value = { type: 'warning', text: result.message }
      ElMessage.warning(result.message)
    } else {
      const text = `向后追踪完成：获取 ${result.totalFetched} 篇被引文献，新增 ${result.createdCount} 篇，更新 ${result.updatedCount} 篇，跳过重复或无效 ${result.skippedCount} 篇。`
      citingNotice.value = { type: 'success', text }
      ElMessage.success('向后追踪完成')
    }
    applyDefaultSelection()
  } catch (error) {
    const message = errorMessage(error, '向后追踪失败，请稍后重试')
    citingNotice.value = { type: 'error', text: message }
    ElMessage.error(message)
  } finally {
    searchingCiting.value = false
  }
}

async function performKnowledgeSearch(): Promise<{ type: NoticeType; message: string; hasWarnings: boolean }> {
  try {
    const result = await searchByKnowledgeNodes(props.projectId, props.paperId)
    await loadReferences(true, false)
    const anchorTitles = result.anchorsUsed
      .slice(0, 4)
      .map((anchor) => anchor.title)
      .join('、')
    const warningText =
      result.warnings && result.warnings.length > 0
        ? `；部分数据源异常：${result.warnings.slice(0, 2).join('；')}`
        : ''
    const text = `${result.message || '知识节点检索完成'}：围绕 ${result.anchorsUsed.length} 个核心知识锚点（${anchorTitles}${result.anchorsUsed.length > 4 ? ' 等' : ''}）执行 ${result.queryCount} 条多路查询，获取 ${result.fetchedCount} 篇，新增 ${result.createdCount} 篇，更新 ${result.updatedCount} 篇，跳过 ${result.skippedCount} 篇${warningText}。`
    applyDefaultSelection()
    const hasWarnings = Boolean(result.warnings && result.warnings.length > 0)
    return { type: hasWarnings ? 'warning' : 'success', message: text, hasWarnings }
  } catch (error) {
    return {
      type: 'error',
      message: errorMessage(error, '基于知识节点检索失败，请确认核心论文正式知识图谱已审核通过'),
      hasWarnings: false,
    }
  }
}

async function handleKnowledgeSearch(): Promise<void> {
  if (busy.value) {
    return
  }
  searchingKnowledge.value = true
  knowledgeNotice.value = null
  unifiedSearchNotice.value = null
  includeNotice.value = null
  try {
    const outcome = await performKnowledgeSearch()
    knowledgeNotice.value = { type: outcome.type, text: outcome.message }
    if (outcome.type === 'error') {
      ElMessage.error(outcome.message)
    } else if (outcome.hasWarnings) {
      ElMessage.warning('知识节点检索完成，但部分数据源暂时不可用')
    } else {
      ElMessage.success('知识节点关联检索完成')
    }
  } finally {
    searchingKnowledge.value = false
  }
}

async function handleUnifiedSearch(): Promise<void> {
  if (busy.value) {
    return
  }
  searchingCombined.value = true
  unifiedSearchNotice.value = null
  searchNotice.value = null
  citingNotice.value = null
  knowledgeNotice.value = null
  screeningNotice.value = null
  includeNotice.value = null
  try {
    const extractOutcome = await performExtraction()
    const knowledgeOutcome = await performKnowledgeSearch()
    const parts: string[] = []
    if (extractOutcome.type === 'error') {
      parts.push(`参考文献提取失败：${extractOutcome.message}`)
    } else {
      parts.push(extractOutcome.message)
    }
    if (knowledgeOutcome.type === 'error') {
      parts.push(`知识节点检索失败：${knowledgeOutcome.message}`)
    } else {
      parts.push(`知识节点检索：${knowledgeOutcome.message}`)
    }
    let type: NoticeType
    if (extractOutcome.type === 'error') {
      type = 'error'
    } else if (knowledgeOutcome.type === 'error' || knowledgeOutcome.hasWarnings || extractOutcome.type === 'warning') {
      type = 'warning'
    } else {
      type = 'success'
    }
    unifiedSearchNotice.value = { type, text: parts.join('；') }
    if (type === 'error') {
      ElMessage.error('检索未完成，请查看提示信息')
    } else if (type === 'warning') {
      ElMessage.warning('检索完成，但存在部分失败或提示')
    } else {
      ElMessage.success('检索完成')
    }
  } finally {
    searchingCombined.value = false
  }
}

async function handleScreening(): Promise<void> {
  if (busy.value) {
    return
  }
  if (references.value.length === 0) {
    ElMessage.info('请先提取参考文献、向后追踪或执行知识节点检索获取候选论文')
    return
  }
  startingScreening.value = true
  screeningNotice.value = null
  screeningPollError.value = ''
  try {
    const task = await requestCandidateScreening(props.projectId, props.paperId)
    screeningTask.value = task
    rememberScreeningTask(task.id)
    void pollScreeningTask()
  } catch (error) {
    const message = errorMessage(error, '发起候选 AI 精筛失败，请稍后重试')
    screeningNotice.value = { type: 'error', text: message }
    ElMessage.error(message)
  } finally {
    startingScreening.value = false
  }
}

async function pollScreeningTask(): Promise<void> {
  if (!props.visible || !screeningTask.value) {
    return
  }
  const taskId = screeningTask.value.id
  try {
    const task = await fetchTask(taskId)
    if (!screeningTask.value || screeningTask.value.id !== taskId) {
      return
    }
    screeningTask.value = task
    screeningPollError.value = ''
    if (task.status === 'COMPLETED') {
      clearStoredScreeningTask()
      screeningTask.value = null
      screeningNotice.value = {
        type: 'success',
        text: '候选 AI 精筛完成，已分别更新研究内容相关性与研究方法相关性，并按结果重新分区展示。',
      }
      await loadReferences(true, false)
      ElMessage.success('候选 AI 精筛完成')
    } else if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      clearStoredScreeningTask()
      screeningTask.value = null
      const reason = task.errorMessage || (task.status === 'CANCELLED' ? '任务已取消' : '模型调用失败')
      screeningNotice.value = {
        type: 'error',
        text: `候选 AI 精筛失败：${reason}。已检索的候选论文与元数据仍可查看和选择。`,
      }
      await loadReferences(true, false)
      ElMessage.error('候选 AI 精筛失败，仍可手动选择候选论文')
    }
  } catch (error) {
    screeningPollError.value = errorMessage(error, '精筛任务状态查询失败，请稍后重试')
  }
}

async function resumeStoredScreeningTask(): Promise<void> {
  const storedTaskId = readStoredScreeningTaskId()
  if (!storedTaskId) {
    return
  }
  try {
    const task = await fetchTask(storedTaskId)
    if (!props.visible) {
      return
    }
    if (task.status === 'PENDING' || task.status === 'RUNNING') {
      screeningTask.value = task
      void pollScreeningTask()
      return
    }
    clearStoredScreeningTask()
    screeningTask.value = null
    if (task.status === 'COMPLETED') {
      screeningNotice.value = { type: 'success', text: '候选 AI 精筛已完成，结果已更新。' }
      await loadReferences(true, false)
    }
  } catch {
    clearStoredScreeningTask()
  }
}

function matchState(item: ReferencePaperItem): MatchState {
  if (item.matchConfidence === 'HIGH' || (!item.matchConfidence && item.matchStatus === 'MATCHED')) {
    return 'matched'
  }
  if (item.matchConfidence === 'MEDIUM' || (!item.matchConfidence && item.matchStatus === 'CANDIDATE')) {
    return 'medium'
  }
  if (item.matchStatus === 'FAILED' || item.matchConfidence === 'LOW') {
    return 'failed'
  }
  return 'unmatched'
}

function isConfirmedMedium(item: ReferencePaperItem): boolean {
  return matchState(item) === 'medium' && confirmedMediumIds.value.has(item.id)
}

function isRecommended(item: ReferencePaperItem): boolean {
  return item.importanceLevel === 'CORE' || item.importanceLevel === 'IMPORTANT'
}

function isActiveDownloadStatus(status: string | null | undefined): boolean {
  return status === 'PENDING' || status === 'RUNNING'
}

function downloadStatusLabel(status: string | null | undefined): string {
  if (!status) {
    return '待获取'
  }
  return DOWNLOAD_STATUS_LABELS[status] ?? status
}

function downloadStatusClass(status: string | null | undefined): string {
  if (status === 'SUCCESS' || status === 'MANUAL_UPLOADED') {
    return 'pill--download-success'
  }
  if (status === 'PENDING' || status === 'DOWNLOADING') {
    return 'pill--download-progress'
  }
  return 'pill--download-failed'
}

function shouldShowDownloadStatus(item: ReferencePaperItem): boolean {
  return item.downloadStatus !== 'PENDING' || downloadActive.value
}

function isDownloadFailure(item: ReferencePaperItem): boolean {
  return DOWNLOAD_FAILURE_STATUSES.has(item.downloadStatus)
}

function versionTypeLabel(versionType: string | null | undefined): string {
  if (!versionType) {
    return '未知版本'
  }
  return VERSION_TYPE_LABELS[versionType] ?? versionType
}

function isSelectable(item: ReferencePaperItem): boolean {
  const state = matchState(item)
  return state === 'matched' || (state === 'medium' && confirmedMediumIds.value.has(item.id))
}

function applyDefaultSelection(): void {
  const next = new Set<number>()
  for (const item of references.value) {
    if (matchState(item) === 'matched' && isRecommended(item)) {
      next.add(item.id)
    }
  }
  selectedIds.value = next
}

function pruneSelection(): void {
  const next = new Set<number>()
  for (const item of references.value) {
    if (selectedIds.value.has(item.id) && isSelectable(item)) {
      next.add(item.id)
    }
  }
  selectedIds.value = next
}

function pruneConfirmedMediumIds(): void {
  const mediumIds = new Set(
    references.value.filter((item) => matchState(item) === 'medium').map((item) => item.id),
  )
  const next = new Set<number>()
  for (const id of confirmedMediumIds.value) {
    if (mediumIds.has(id)) {
      next.add(id)
    }
  }
  if (next.size !== confirmedMediumIds.value.size) {
    confirmedMediumIds.value = next
    saveConfirmedMediumIds()
  }
}

function handleCheckboxChange(item: ReferencePaperItem, value: string | number | boolean): void {
  if (!isSelectable(item)) {
    return
  }
  const next = new Set(selectedIds.value)
  if (Boolean(value)) {
    next.add(item.id)
  } else {
    next.delete(item.id)
  }
  selectedIds.value = next
}

function confirmMedium(item: ReferencePaperItem): void {
  if (matchState(item) !== 'medium') {
    return
  }
  const nextConfirmed = new Set(confirmedMediumIds.value)
  nextConfirmed.add(item.id)
  confirmedMediumIds.value = nextConfirmed
  saveConfirmedMediumIds()
  if (isRecommended(item)) {
    const nextSelected = new Set(selectedIds.value)
    nextSelected.add(item.id)
    selectedIds.value = nextSelected
  }
  ElMessage.success('已确认该候选匹配，可自由调整是否纳入选择')
}

async function handleConfirmSelection(): Promise<void> {
  if (busy.value) {
    return
  }
  const chosen = references.value
    .filter((item) => selectedIds.value.has(item.id) && isSelectable(item))
    .sort(compareItems)
  if (chosen.length === 0) {
    ElMessage.info('请先勾选需要获取全文的引用文献')
    return
  }
  startingDownload.value = true
  downloadNotice.value = null
  downloadPollError.value = ''
  try {
    const task = await startReferenceDownloadBatch(
      props.projectId,
      props.paperId,
      chosen.map((item) => item.id),
    )
    downloadTask.value = task
    rememberDownloadTask(task.id)
    if (isActiveDownloadStatus(task.taskStatus)) {
      ElMessage.success(`已创建后台下载任务，共 ${task.totalCount} 篇，页面关闭后会继续执行`)
      void pollDownloadTask()
    } else {
      await handleDownloadFinished(task)
    }
  } catch (error) {
    const message = errorMessage(error, '发起批量下载失败，请稍后重试')
    downloadNotice.value = { type: 'error', text: message }
    ElMessage.error(message)
  } finally {
    startingDownload.value = false
  }
}

async function pollDownloadTask(): Promise<void> {
  if (!downloadTask.value) {
    return
  }
  const taskId = downloadTask.value.id
  const wasActive = isActiveDownloadStatus(downloadTask.value.taskStatus)
  try {
    const task = await fetchReferenceDownloadTask(props.projectId, props.paperId, taskId)
    if (!downloadTask.value || downloadTask.value.id !== taskId) {
      return
    }
    downloadTask.value = task
    downloadPollError.value = ''
    if (wasActive && !isActiveDownloadStatus(task.taskStatus)) {
      clearStoredDownloadTask()
      await handleDownloadFinished(task)
    }
  } catch (error) {
    downloadPollError.value = errorMessage(error, '下载任务状态查询失败，请稍后重试')
  }
}

async function handleDownloadFinished(task: ReferenceDownloadTask): Promise<void> {
  clearStoredDownloadTask()
  if (task.taskStatus === 'COMPLETED') {
    const text =
      task.failedCount > 0
        ? `批量下载完成：共 ${task.totalCount} 篇，成功 ${task.successCount} 篇，失败 ${task.failedCount} 篇。失败条目可查看原因后单篇重试。`
        : `批量下载完成：共 ${task.totalCount} 篇，全部获取成功。`
    downloadNotice.value = { type: task.failedCount > 0 ? 'warning' : 'success', text }
    if (task.failedCount > 0) {
      ElMessage.warning('批量下载完成，但存在失败条目')
    } else {
      ElMessage.success('批量下载完成')
    }
  } else if (task.taskStatus === 'FAILED') {
    const reason = task.errorMessage || '后台任务执行失败'
    downloadNotice.value = { type: 'error', text: `批量下载任务失败：${reason}。失败条目可单篇重试。` }
    ElMessage.error('批量下载任务失败，可对失败条目单篇重试')
  }
  await loadReferences(true, false)
  emit('download-finished')
}

async function resumeDownloadTask(): Promise<void> {
  const storedTaskId = readStoredDownloadTaskId()
  if (storedTaskId) {
    try {
      const task = await fetchReferenceDownloadTask(props.projectId, props.paperId, storedTaskId)
      if (!props.visible) {
        return
      }
      downloadTask.value = task
      if (isActiveDownloadStatus(task.taskStatus)) {
        void pollDownloadTask()
        return
      }
      await handleDownloadFinished(task)
    } catch {
      clearStoredDownloadTask()
    }
  }
  if (downloadTask.value && isActiveDownloadStatus(downloadTask.value.taskStatus)) {
    return
  }
  try {
    const active = await fetchActiveReferenceDownloadTask(props.projectId, props.paperId)
    if (active && isActiveDownloadStatus(active.taskStatus)) {
      downloadTask.value = active
      rememberDownloadTask(active.id)
      void pollDownloadTask()
    }
  } catch {
    // 查询进行中任务失败不阻塞弹窗打开，用户仍可查看引用文献列表
  }
}

async function retryDownloadItem(item: ReferenceDownloadTaskItem): Promise<void> {
  if (!downloadTask.value || downloadActive.value || retryingItemId.value !== null) {
    return
  }
  const taskId = downloadTask.value.id
  retryingItemId.value = item.id
  downloadNotice.value = null
  downloadPollError.value = ''
  try {
    const task = await retryReferenceDownloadItem(props.projectId, props.paperId, taskId, item.id)
    downloadTask.value = task
    rememberDownloadTask(task.id)
    ElMessage.success('已将该条目重新加入下载队列')
    if (isActiveDownloadStatus(task.taskStatus)) {
      void pollDownloadTask()
    } else {
      await handleDownloadFinished(task)
    }
  } catch (error) {
    const message = errorMessage(error, '重试该条目失败，请稍后重试')
    downloadNotice.value = { type: 'error', text: message }
    ElMessage.error(message)
  } finally {
    retryingItemId.value = null
  }
}

function compareItems(a: ReferencePaperItem, b: ReferencePaperItem): number {
  const associationA = a.associationScore ?? -1
  const associationB = b.associationScore ?? -1
  if (associationA !== associationB) {
    return associationB - associationA
  }
  const levelDiff = recommendationRank(a) - recommendationRank(b)
  if (levelDiff !== 0) {
    return levelDiff
  }
  const screeningA = screeningScore(a)
  const screeningB = screeningScore(b)
  if (screeningA !== screeningB) {
    return screeningB - screeningA
  }
  const importanceDiff = importanceRank(a) - importanceRank(b)
  if (importanceDiff !== 0) {
    return importanceDiff
  }
  const scoreDiff = (b.importanceScore ?? -1) - (a.importanceScore ?? -1)
  if (scoreDiff !== 0) {
    return scoreDiff
  }
  const yearDiff = yearPriorityRank(a.yearPriority) - yearPriorityRank(b.yearPriority)
  if (yearDiff !== 0) {
    return yearDiff
  }
  const matchDiff = matchRank(a) - matchRank(b)
  if (matchDiff !== 0) {
    return matchDiff
  }
  const indexDiff = (a.referenceIndex ?? 0) - (b.referenceIndex ?? 0)
  return indexDiff !== 0 ? indexDiff : a.id - b.id
}

function screeningScore(item: ReferencePaperItem): number {
  if (item.relevanceType === null) {
    return -1
  }
  return Math.max(item.contentRelevance ?? 0, item.methodRelevance ?? 0)
}

function recommendationRank(item: ReferencePaperItem): number {
  const level = item.recommendationLevel
  if (level === 'HIGH') {
    return 0
  }
  if (level === 'MEDIUM') {
    return 1
  }
  if (level === 'SUPPLEMENT') {
    return 2
  }
  if (level === 'NOT_RECOMMENDED') {
    return 3
  }
  return 4
}

function isLowRelevance(item: ReferencePaperItem): boolean {
  if (item.connectionType === 'NONE') {
    return true
  }
  if (item.recommendationLevel === 'NOT_RECOMMENDED') {
    return true
  }
  return item.associationScore !== null && item.associationScore < 40
}

function yearPriorityRank(priority: string | null): number {
  if (priority === 'RECENT_3Y') {
    return 0
  }
  if (priority === 'RECENT_5Y') {
    return 1
  }
  if (priority === 'OLDER') {
    return 2
  }
  return 3
}

function importanceRank(item: ReferencePaperItem): number {
  if (item.importanceLevel === 'CORE') {
    return 0
  }
  if (item.importanceLevel === 'IMPORTANT') {
    return 1
  }
  if (item.importanceLevel === 'NORMAL') {
    return 2
  }
  return 3
}

function matchRank(item: ReferencePaperItem): number {
  const state = matchState(item)
  if (state === 'matched') {
    return 0
  }
  if (state === 'medium') {
    return 1
  }
  if (state === 'unmatched') {
    return 2
  }
  return 3
}

function levelLabel(level: ReferenceImportanceLevel): string {
  return IMPORTANCE_LABELS[level] ?? level
}

function displayIndex(item: ReferencePaperItem): string {
  if (item.referenceIndex && item.referenceIndex > 0) {
    return `[${item.referenceIndex}]`
  }
  if (item.sourceType === 'CITING') {
    return '[被引]'
  }
  if (item.sourceType === 'KNOWLEDGE') {
    return '[知识]'
  }
  return '[候选]'
}

function sourceTypeLabel(sourceType: string | null): string {
  if (!sourceType) {
    return '向前追溯 · 参考文献'
  }
  return SOURCE_TYPE_LABELS[sourceType] ?? sourceType
}

function connectionTypeLabel(type: ReferenceConnectionType | null): string {
  if (!type) {
    return '未判定关联类型'
  }
  return CONNECTION_TYPE_LABELS[type] ?? type
}

function connectionTypeClass(type: ReferenceConnectionType | null): string {
  if (type === 'A') {
    return 'pill--relevance-both'
  }
  if (type === 'B') {
    return 'pill--relevance-method'
  }
  if (type === 'C') {
    return 'pill--download-pending'
  }
  if (type === 'D') {
    return 'pill--relevance-content'
  }
  return 'pill--normal'
}

function recommendationLevelLabel(level: ReferenceRecommendationLevel | null): string {
  if (!level) {
    return '待评估'
  }
  return RECOMMENDATION_LEVEL_LABELS[level] ?? level
}

function recommendationLevelClass(level: ReferenceRecommendationLevel | null): string {
  if (level === 'HIGH') {
    return 'pill--matched'
  }
  if (level === 'MEDIUM') {
    return 'pill--relevance-method'
  }
  if (level === 'SUPPLEMENT') {
    return 'pill--download-pending'
  }
  if (level === 'NOT_RECOMMENDED') {
    return 'pill--download-failed'
  }
  return 'pill--normal'
}

function evidenceCompletenessLabel(value: ReferenceEvidenceCompleteness | null): string {
  if (!value) {
    return ''
  }
  return EVIDENCE_COMPLETENESS_LABELS[value] ?? value
}

function verificationStatusLabel(value: ReferenceVerificationStatus | null): string {
  if (!value) {
    return ''
  }
  return VERIFICATION_STATUS_LABELS[value] ?? value
}

function verificationStatusClass(value: ReferenceVerificationStatus | null): string {
  if (value === 'CONFIRMED') {
    return 'pill--matched'
  }
  if (value === 'PENDING_VERIFY') {
    return 'pill--download-pending'
  }
  return 'pill--normal'
}

function nodeTypeLabel(type: string | null): string {
  if (!type) {
    return ''
  }
  return NODE_TYPE_LABELS[type] ?? type
}

function hasAssociationDetail(item: ReferencePaperItem): boolean {
  return Boolean(
    item.matchedKnowledgeNodeTitle ||
      item.associationReason ||
      item.coreEvidence ||
      item.candidateEvidence,
  )
}

function yearPriorityLabel(priority: string | null): string {
  if (!priority) {
    return ''
  }
  return YEAR_PRIORITY_LABELS[priority] ?? priority
}

function relevanceTypeLabel(type: ReferenceRelevanceType | null): string {
  if (!type) {
    return ''
  }
  return RELEVANCE_TYPE_LABELS[type] ?? type
}

function relevanceClass(type: ReferenceRelevanceType | null): string {
  if (type === 'BOTH') {
    return 'pill--relevance-both'
  }
  if (type === 'CONTENT') {
    return 'pill--relevance-content'
  }
  if (type === 'METHOD') {
    return 'pill--relevance-method'
  }
  return 'pill--normal'
}

function isIncluded(item: ReferencePaperItem): boolean {
  return item.includedStatus === 'INCLUDED'
}

function basicExtractionStatusLabel(status: string | null): string {
  if (!status) {
    return ''
  }
  return BASIC_EXTRACTION_STATUS_LABELS[status] ?? status
}

function basicExtractionStatusClass(status: string | null): string {
  if (status === 'COMPLETED') {
    return 'pill--matched'
  }
  if (status === 'PARTIAL' || status === 'PENDING' || status === 'PROCESSING') {
    return 'pill--download-pending'
  }
  if (status === 'FAILED' || status === 'DOWNLOAD_FAILED' || status === 'PARSE_FAILED') {
    return 'pill--download-failed'
  }
  return 'pill--normal'
}

function extractionItemStatusLabel(status: string | null): string {
  if (!status) {
    return ''
  }
  return EXTRACTION_ITEM_STATUS_LABELS[status] ?? status
}

function extractionItemStatusClass(status: string | null): string {
  if (status === 'EXTRACTED') {
    return 'pill--matched'
  }
  if (status === 'UNCONFIRMED') {
    return 'pill--download-pending'
  }
  return 'pill--normal'
}

function extractionSourceLabel(sourceKind: string | null): string {
  if (!sourceKind) {
    return ''
  }
  return EXTRACTION_SOURCE_LABELS[sourceKind] ?? sourceKind
}

function relationStatusLabel(status: string | null): string {
  if (!status) {
    return ''
  }
  return RELATION_STATUS_LABELS[status] ?? status
}

function relationStatusClass(status: string | null): string {
  if (status === 'RELATION_FOUND') {
    return 'pill--matched'
  }
  if (status === 'FAILED') {
    return 'pill--download-failed'
  }
  if (status === 'UNCERTAIN' || status === 'NOT_ANALYZED') {
    return 'pill--download-pending'
  }
  return 'pill--normal'
}

function relationConfidenceLabel(confidence: string | null): string {
  if (!confidence) {
    return ''
  }
  return RELATION_CONFIDENCE_LABELS[confidence] ?? confidence
}

function relationConfidenceClass(confidence: string | null): string {
  if (confidence === 'HIGH') {
    return 'pill--matched'
  }
  if (confidence === 'MEDIUM') {
    return 'pill--download-pending'
  }
  return 'pill--normal'
}

function relationEvidenceLabel(status: string | null): string {
  if (!status) {
    return ''
  }
  return RELATION_EVIDENCE_LABELS[status] ?? status
}

function relationEvidenceClass(status: string | null): string {
  return status === 'SUPPORTED' ? 'pill--matched' : 'pill--download-pending'
}

function relationConfirmLabel(status: string | null): string {
  if (!status) {
    return ''
  }
  return RELATION_CONFIRM_LABELS[status] ?? status
}

function relationConfirmClass(status: string | null): string {
  if (status === 'CONFIRMED') {
    return 'pill--matched'
  }
  if (status === 'REJECTED') {
    return 'pill--download-failed'
  }
  return 'pill--normal'
}

function setRelationState(
  refId: number,
  patch: Partial<{ loading: boolean; error: string; submitting: boolean; data: ResearchRelationAnalysis | null }>,
): void {
  const current = relationCache.value[refId] ?? { loading: false, error: '', submitting: false, data: null }
  relationCache.value = {
    ...relationCache.value,
    [refId]: { ...current, ...patch },
  }
}

async function loadRelationFor(item: ReferencePaperItem, forceRefresh = false): Promise<void> {
  if (!item.includedPaperId) {
    setRelationState(item.id, { loading: false, error: '论文尚未完成解析归档，暂无法查看研究关系', data: null })
    return
  }
  const current = relationCache.value[item.id]
  if (!forceRefresh && current?.data) {
    return
  }
  setRelationState(item.id, { loading: true, error: '' })
  try {
    const data = await fetchResearchRelationPair(props.projectId, props.paperId, item.includedPaperId)
    setRelationState(item.id, { loading: false, error: '', data })
  } catch (error) {
    setRelationState(item.id, {
      loading: false,
      error: errorMessage(error, '加载重要研究关系失败，请稍后重试'),
    })
  }
}

async function toggleResearchRelation(item: ReferencePaperItem): Promise<void> {
  if (expandedRelationId.value === item.id) {
    expandedRelationId.value = null
    return
  }
  expandedRelationId.value = item.id
  await loadRelationFor(item)
}

async function triggerRelationAnalysis(item: ReferencePaperItem): Promise<void> {
  if (!item.includedPaperId || relationCache.value[item.id]?.submitting) {
    return
  }
  setRelationState(item.id, { submitting: true, error: '' })
  try {
    await analyzeResearchRelations(props.projectId, props.paperId, [item.includedPaperId])
    ElMessage.success('已提交研究关系分析任务，完成后可点击刷新查看结果')
    setRelationState(item.id, { submitting: false })
  } catch (error) {
    const message = errorMessage(error, '发起研究关系分析失败，请稍后重试')
    setRelationState(item.id, { submitting: false, error: message })
    ElMessage.error(message)
  }
}

async function handleConfirmRelation(item: ReferencePaperItem, relationId: number, confirmed: boolean): Promise<void> {
  if (relationCache.value[item.id]?.submitting) {
    return
  }
  setRelationState(item.id, { submitting: true, error: '' })
  try {
    const data = await confirmResearchRelation(props.projectId, relationId, confirmed)
    setRelationState(item.id, { submitting: false, data })
    ElMessage.success(confirmed ? '已确认该研究关系' : '已驳回该研究关系')
  } catch (error) {
    const message = errorMessage(error, '更新研究关系确认状态失败，请稍后重试')
    setRelationState(item.id, { submitting: false, error: message })
    ElMessage.error(message)
  }
}

async function toggleBasicExtraction(item: ReferencePaperItem): Promise<void> {
  if (expandedExtractionId.value === item.id) {
    expandedExtractionId.value = null
    return
  }
  expandedExtractionId.value = item.id
  if (!item.includedPaperId) {
    extractionCache.value = {
      ...extractionCache.value,
      [item.id]: { loading: false, error: '论文尚未完成解析归档，暂无法查看基础提取结果', data: null },
    }
    return
  }
  const cached = extractionCache.value[item.id]
  if (cached && cached.data && !cached.error) {
    return
  }
  extractionCache.value = {
    ...extractionCache.value,
    [item.id]: { loading: true, error: '', data: cached?.data ?? null },
  }
  try {
    const data = await fetchBasicExtraction(props.projectId, item.includedPaperId)
    extractionCache.value = {
      ...extractionCache.value,
      [item.id]: { loading: false, error: '', data },
    }
  } catch (error) {
    extractionCache.value = {
      ...extractionCache.value,
      [item.id]: {
        loading: false,
        error: errorMessage(error, '加载基础研究信息失败，请稍后重试'),
        data: cached?.data ?? null,
      },
    }
  }
}

function levelClass(level: ReferenceImportanceLevel | null): string {
  if (level === 'CORE') {
    return 'pill--core'
  }
  if (level === 'IMPORTANT') {
    return 'pill--important'
  }
  return 'pill--normal'
}

function matchClass(item: ReferencePaperItem): string {
  const state = matchState(item)
  if (state === 'matched') {
    return 'pill--matched'
  }
  if (state === 'medium') {
    return 'pill--medium'
  }
  if (state === 'failed') {
    return 'pill--failed'
  }
  return 'pill--unmatched'
}

function matchLabel(item: ReferencePaperItem): string {
  const state = matchState(item)
  if (state === 'matched') {
    return '已确认匹配'
  }
  if (state === 'medium') {
    return isConfirmedMedium(item) ? '中置信度 · 已确认' : '中置信度 · 待确认'
  }
  if (state === 'failed') {
    return '匹配失败'
  }
  return '未检索'
}

function sourceLabel(source: string | null): string {
  if (!source) {
    return ''
  }
  return SOURCE_LABELS[source] ?? source
}

function oaLabel(status: string): string {
  return OA_STATUS_LABELS[status] ?? status
}

function confidenceLabel(confidence: string | null): string {
  if (!confidence) {
    return '—'
  }
  return CONFIDENCE_LABELS[confidence] ?? confidence
}

function displayTitle(item: ReferencePaperItem): string {
  if (item.title && item.title.trim()) {
    return item.title.trim()
  }
  if (item.referenceText && item.referenceText.trim()) {
    return item.referenceText.trim()
  }
  return '未识别到标题的参考文献'
}

function authorsText(authors: string[] | null): string {
  if (!authors || authors.length === 0) {
    return '作者未提供'
  }
  return authors.join('、')
}

function formatScore(score: number | null): string {
  if (score === null || score === undefined || Number.isNaN(Number(score))) {
    return '—'
  }
  return Number(score).toFixed(1)
}

function errorMessage(error: unknown, fallback: string): string {
  if (isApiError(error) && error.message) {
    return error.message
  }
  if (error instanceof Error && error.message) {
    return error.message
  }
  return fallback
}

function readConfirmedMediumIds(): Set<number> {
  if (typeof window === 'undefined') {
    return new Set()
  }
  try {
    const raw = window.localStorage.getItem(confirmedStorageKey.value)
    if (!raw) {
      return new Set()
    }
    const parsed: unknown = JSON.parse(raw)
    if (!Array.isArray(parsed)) {
      return new Set()
    }
    return new Set(parsed.filter((value): value is number => typeof value === 'number'))
  } catch {
    return new Set()
  }
}

function saveConfirmedMediumIds(): void {
  if (typeof window === 'undefined') {
    return
  }
  try {
    window.localStorage.setItem(
      confirmedStorageKey.value,
      JSON.stringify([...confirmedMediumIds.value]),
    )
  } catch {
    // 本地存储不可用时忽略，确认状态仅保留在当前弹窗会话
  }
}

function readStoredDownloadTaskId(): number | null {
  if (typeof window === 'undefined') {
    return null
  }
  try {
    const raw = window.localStorage.getItem(downloadTaskStorageKey.value)
    if (!raw) {
      return null
    }
    const value = Number(raw)
    return Number.isFinite(value) && value > 0 ? value : null
  } catch {
    return null
  }
}

function rememberDownloadTask(taskId: number): void {
  if (typeof window === 'undefined') {
    return
  }
  try {
    window.localStorage.setItem(downloadTaskStorageKey.value, String(taskId))
  } catch {
    // 本地存储不可用时忽略
  }
}

function clearStoredDownloadTask(): void {
  if (typeof window === 'undefined') {
    return
  }
  try {
    window.localStorage.removeItem(downloadTaskStorageKey.value)
  } catch {
    // 本地存储不可用时忽略
  }
}

function readStoredScreeningTaskId(): number | null {
  if (typeof window === 'undefined') {
    return null
  }
  try {
    const raw = window.localStorage.getItem(screeningTaskStorageKey.value)
    if (!raw) {
      return null
    }
    const value = Number(raw)
    return Number.isFinite(value) && value > 0 ? value : null
  } catch {
    return null
  }
}

function rememberScreeningTask(taskId: number): void {
  if (typeof window === 'undefined') {
    return
  }
  try {
    window.localStorage.setItem(screeningTaskStorageKey.value, String(taskId))
  } catch {
    // 本地存储不可用时忽略
  }
}

function clearStoredScreeningTask(): void {
  if (typeof window === 'undefined') {
    return
  }
  try {
    window.localStorage.removeItem(screeningTaskStorageKey.value)
  } catch {
    // 本地存储不可用时忽略
  }
}

</script>

<template>
  <el-dialog
    v-model="visibleModel"
    class="reference-dialog"
    width="min(1120px, 94vw)"
    top="4vh"
    :close-on-click-modal="false"
    append-to-body
  >
    <template #header>
      <div class="dialog-head">
        <p class="dialog-eyebrow">Reference Papers</p>
        <h3 class="dialog-title">引用论文自动获取</h3>
        <p class="dialog-subtitle">{{ paperTitle || '当前核心论文' }}</p>
      </div>
    </template>

    <div class="dialog-body">
      <ErrorState v-if="listError" :message="listError" @retry="loadReferences(false, true)" />

      <LoadingSkeleton v-else-if="loading" :rows="7" />

      <template v-else>
        <el-alert
          v-if="unifiedSearchNotice"
          class="inline-alert"
          :title="unifiedSearchNotice.text"
          :type="unifiedSearchNotice.type"
          :closable="true"
          show-icon
          @close="unifiedSearchNotice = null"
        />

        <EmptyState
          v-if="references.length === 0"
          title="尚未获取候选论文"
          description="一键检索会先从当前核心论文提取直接参考文献；若正式知识图谱已审核通过，还会围绕核心知识节点执行 A/B/C/D 多路关联检索。"
        >
          <el-button
            type="primary"
            :loading="searchingCombined"
            :disabled="busy && !searchingCombined"
            @click="handleUnifiedSearch"
          >
            开始检索
          </el-button>
        </EmptyState>

        <template v-else>
          <div class="toolbar">
            <div class="toolbar-actions">
              <el-button
                :loading="extracting"
                :disabled="busy && !extracting"
                @click="handleExtract"
              >
                重新提取
              </el-button>
              <el-button
                :loading="searching"
                :disabled="busy && !searching"
                @click="handleSearch"
              >
                {{ searchedCount > 0 ? '重新检索' : '学术检索' }}
              </el-button>
              <el-button
                :loading="searchingCiting"
                :disabled="busy && !searchingCiting"
                @click="handleCitingSearch"
              >
                向后追踪（被引文献）
              </el-button>
              <el-button
                :loading="searchingKnowledge"
                :disabled="busy && !searchingKnowledge"
                @click="handleKnowledgeSearch"
              >
                知识节点检索
              </el-button>
              <el-button
                type="primary"
                :loading="startingScreening || screeningActive"
                :disabled="busy"
                @click="handleScreening"
              >
                AI 精筛（知识关联 A/B/C/D）
              </el-button>
            </div>
          </div>

          <div class="summary-row">
            <span class="summary-chip">
              共 <strong>{{ references.length }}</strong> 篇候选论文
            </span>
            <span class="summary-chip">
              已检索 <strong>{{ searchedCount }}/{{ references.length }}</strong>
            </span>
            <span class="summary-chip">
              已精筛 <strong>{{ screenedCount }}/{{ references.length }}</strong>
            </span>
            <span v-if="hasAssociationResults" class="summary-chip summary-chip--highlight">
              高度相关 <strong>{{ highRelevanceCount }}</strong> · 明确关联
              <strong>{{ mediumRelevanceCount }}</strong> · 补充
              <strong>{{ supplementRelevanceCount }}</strong>
            </span>
            <span v-else class="summary-chip summary-chip--highlight">
              内容相关 <strong>{{ contentRelatedCount }}</strong> · 方法相关
              <strong>{{ methodRelatedCount }}</strong>
            </span>
            <span v-if="hasAssociationResults && lowRelevanceCount > 0" class="summary-chip summary-chip--warn">
              不推荐 <strong>{{ lowRelevanceCount }}</strong>（默认隐藏）
            </span>
            <span class="summary-chip">
              已纳入 <strong>{{ includedCount }}</strong>
            </span>
            <span v-if="pendingMediumCount > 0" class="summary-chip summary-chip--warn">
              待确认 <strong>{{ pendingMediumCount }}</strong>
            </span>
            <span class="summary-chip">
              已选 <strong>{{ selectedCount }}</strong>
            </span>
          </div>

          <p v-if="searchingCombined" class="flow-hint">
            正在执行一键检索：先提取直接参考文献，再围绕正式知识图谱节点执行 A/B/C/D 多路关联检索，受数据源限流影响可能需要较长时间，请保持弹窗打开并耐心等待。
          </p>
          <p v-else-if="searching" class="flow-hint">
            正在检索外部学术数据库，受数据源限流影响可能需要较长时间，请保持弹窗打开并耐心等待。
          </p>
          <p v-else-if="searchingCiting" class="flow-hint">
            正在向后追踪引用核心论文的后续研究，受数据源限流影响可能需要较长时间，请耐心等待。
          </p>
          <p v-else-if="searchingKnowledge" class="flow-hint">
            正在围绕核心论文正式知识节点执行 A/B/C/D 多路检索（相同实体、知识体系、版本变体、相同研究问题），受数据源限流影响可能需要较长时间，请耐心等待。
          </p>
          <p v-else-if="searchedCount === 0" class="flow-hint">
            下一步：点击「学术检索」补全参考文献元数据、「向后追踪」获取被引文献，或点击「知识节点检索」围绕核心论文正式知识图谱节点发现跨论文候选。
          </p>
          <p v-else-if="screenedCount === 0" class="flow-hint">
            下一步：点击「AI 精筛（知识关联 A/B/C/D）」判断候选与核心知识节点的关联类型、技术异同、评分与推荐等级，再勾选确认纳入。
          </p>
          <p v-if="pendingMediumCount > 0" class="flow-hint flow-hint--warn">
            有 {{ pendingMediumCount }} 篇中置信度匹配待确认，确认匹配后才能纳入选择。
          </p>

          <el-alert
            v-if="searchNotice"
            class="inline-alert"
            :title="searchNotice.text"
            :type="searchNotice.type"
            :closable="true"
            show-icon
            @close="searchNotice = null"
          />
          <el-alert
            v-if="citingNotice"
            class="inline-alert"
            :title="citingNotice.text"
            :type="citingNotice.type"
            :closable="true"
            show-icon
            @close="citingNotice = null"
          />
          <el-alert
            v-if="knowledgeNotice"
            class="inline-alert"
            :title="knowledgeNotice.text"
            :type="knowledgeNotice.type"
            :closable="true"
            show-icon
            @close="knowledgeNotice = null"
          />
          <el-alert
            v-if="screeningNotice"
            class="inline-alert"
            :title="screeningNotice.text"
            :type="screeningNotice.type"
            :closable="true"
            show-icon
            @close="screeningNotice = null"
          />
          <el-alert
            v-if="downloadNotice"
            class="inline-alert"
            :title="downloadNotice.text"
            :type="downloadNotice.type"
            :closable="true"
            show-icon
            @close="downloadNotice = null"
          />
          <el-alert
            v-if="includeNotice"
            class="inline-alert"
            :title="includeNotice.text"
            :type="includeNotice.type"
            :closable="true"
            show-icon
            @close="includeNotice = null"
          />
          <div v-if="screeningTask" class="progress-panel">
            <div class="progress-head">
              <span class="progress-title">AI 正在围绕核心知识节点精筛候选论文（A/B/C/D 关联 / 评分 / 推荐等级）</span>
              <span class="progress-percent">{{ screeningTask.progress }}%</span>
            </div>
            <el-progress
              :percentage="screeningTask.progress"
              :show-text="false"
              :stroke-width="6"
            />
            <p class="progress-desc">
              任务 #{{ screeningTask.id }} 正在后台执行；完成后自动刷新 A/B/C/D 关联分区、评分与推荐等级。
            </p>
            <p v-if="screeningPollError" class="progress-error">{{ screeningPollError }}</p>
          </div>

          <div v-if="downloadTask" class="progress-panel">
            <div class="progress-head">
              <span class="progress-title">{{ downloadPanelTitle }}</span>
              <span class="progress-percent">{{ downloadProgress }}%</span>
            </div>
            <el-progress
              :percentage="downloadProgress"
              :show-text="false"
              :stroke-width="6"
              :status="downloadProgressStatus"
            />
            <div class="download-counts">
              <span class="summary-chip">总数 <strong>{{ downloadTask.totalCount }}</strong></span>
              <span class="summary-chip">成功 <strong>{{ downloadTask.successCount }}</strong></span>
              <span
                class="summary-chip"
                :class="{ 'summary-chip--warn': downloadTask.failedCount > 0 }"
              >
                失败 <strong>{{ downloadTask.failedCount }}</strong>
              </span>
              <span class="summary-chip">待处理 <strong>{{ downloadTask.pendingCount }}</strong></span>
            </div>
            <p class="progress-desc">
              <template v-if="downloadActive">
                任务 #{{ downloadTask.id }} 正在后台逐篇执行；页面关闭或刷新后会继续，重新打开弹窗将自动恢复进度。
              </template>
              <template v-else>
                任务 #{{ downloadTask.id }} 已结束；可查看失败原因并对失败条目单篇重试。
              </template>
            </p>
            <p v-if="downloadTask.errorMessage" class="progress-error">
              {{ downloadTask.errorMessage }}
            </p>
            <p v-if="downloadPollError" class="progress-error">{{ downloadPollError }}</p>
            <div v-if="failedDownloadItems.length > 0" class="download-failures">
              <p class="detail-label">失败条目（支持单篇重试）</p>
              <div
                v-for="item in failedDownloadItems"
                :key="item.id"
                class="download-failure-row"
              >
                <div class="download-failure-info">
                  <span class="download-failure-title">
                    [{{ item.referenceIndex ?? '—' }}]
                    {{ item.title || `引用文献 #${item.referencePaperId}` }}
                  </span>
                  <span class="download-failure-reason">
                    {{ downloadStatusLabel(item.status) }}：{{ item.failureReason || '未提供失败原因' }}
                  </span>
                </div>
                <el-button
                  size="small"
                  type="primary"
                  plain
                  :loading="retryingItemId === item.id"
                  :disabled="downloadActive || retryingItemId !== null"
                  @click="retryDownloadItem(item)"
                >
                  重试{{ item.retryCount > 0 ? `（已重试 ${item.retryCount} 次）` : '' }}
                </el-button>
              </div>
            </div>
          </div>

          <div class="reference-list">
            <template v-for="section in visibleSections" :key="section.key">
              <div
                class="list-section-head"
                :class="{ 'list-section-head--muted': section.key === 'other' }"
              >
                <span
                  class="section-dot"
                  :class="{
                    'section-dot--recommended': ['content', 'recommended', 'A', 'B', 'C', 'D'].includes(
                      section.key,
                    ),
                  }"
                ></span>
                <span class="section-title">{{ section.title }}</span>
                <span class="section-hint">{{ section.hint }}（{{ section.items.length }}）</span>
              </div>

              <article
                v-for="item in section.items"
                :key="item.id"
                class="ref-item"
                :class="{
                  'ref-item--selected': selectedIds.has(item.id),
                  'ref-item--muted': !isSelectable(item),
                }"
              >
                <div class="ref-check">
                  <el-checkbox
                    :model-value="selectedIds.has(item.id)"
                    :disabled="!isSelectable(item)"
                    @change="handleCheckboxChange(item, $event)"
                  />
                </div>

                <div class="ref-content">
                  <div class="ref-top">
                    <div class="ref-heading">
                      <span class="ref-index">{{ displayIndex(item) }}</span>
                      <h4 class="ref-title">{{ displayTitle(item) }}</h4>
                    </div>
                    <div class="ref-score">
                      <template v-if="item.associationScore !== null || item.recommendationLevel">
                        <span class="pill" :class="connectionTypeClass(item.connectionType)">
                          {{ connectionTypeLabel(item.connectionType) }}
                        </span>
                        <span class="score-value">
                          关联度 {{ formatScore(item.associationScore) }} ·
                          {{ recommendationLevelLabel(item.recommendationLevel) }}
                        </span>
                      </template>
                      <template v-else-if="item.relevanceType">
                        <span class="pill" :class="relevanceClass(item.relevanceType)">
                          {{ relevanceTypeLabel(item.relevanceType) }}
                        </span>
                        <span class="score-value">
                          内容 {{ formatScore(item.contentRelevance) }} · 方法
                          {{ formatScore(item.methodRelevance) }}
                        </span>
                      </template>
                      <template v-else-if="item.importanceLevel">
                        <span class="pill" :class="levelClass(item.importanceLevel)">
                          {{ levelLabel(item.importanceLevel) }}
                        </span>
                        <span v-if="item.importanceScore !== null" class="score-value">
                          相关度 {{ formatScore(item.importanceScore) }}
                        </span>
                      </template>
                      <span v-else class="score-pending">待 AI 精筛</span>
                    </div>
                  </div>

                  <p class="ref-meta">
                    <span>{{ authorsText(item.authors) }}</span>
                    <span v-if="item.year">· {{ item.year }}</span>
                    <span v-if="item.journal">· {{ item.journal }}</span>
                    <span v-if="item.doi">· DOI {{ item.doi }}</span>
                  </p>

                  <div class="ref-tags">
                    <span class="meta-chip meta-chip--source">
                      {{ sourceTypeLabel(item.sourceType) }}
                    </span>
                    <span class="pill" :class="matchClass(item)">{{ matchLabel(item) }}</span>
                    <span v-if="sourceLabel(item.matchSource)" class="meta-chip">
                      {{ sourceLabel(item.matchSource) }}
                    </span>
                    <span v-if="item.yearPriority" class="meta-chip">
                      {{ yearPriorityLabel(item.yearPriority) }}
                    </span>
                    <span v-if="item.citationType" class="meta-chip">{{ item.citationType }}</span>
                    <span
                      v-if="item.recommendationLevel"
                      class="pill"
                      :class="recommendationLevelClass(item.recommendationLevel)"
                    >
                      {{ recommendationLevelLabel(item.recommendationLevel) }}
                    </span>
                    <span v-if="item.evidenceCompleteness" class="meta-chip">
                      证据：{{ evidenceCompletenessLabel(item.evidenceCompleteness) }}
                    </span>
                    <span
                      v-if="item.verificationStatus"
                      class="pill"
                      :class="verificationStatusClass(item.verificationStatus)"
                    >
                      {{ verificationStatusLabel(item.verificationStatus) }}
                    </span>
                    <span v-if="item.screeningConfidence" class="meta-chip">
                      精筛置信度 {{ confidenceLabel(item.screeningConfidence) }}
                    </span>
                    <span v-else-if="item.recommendationConfidence" class="meta-chip">
                      推荐置信度 {{ confidenceLabel(item.recommendationConfidence) }}
                    </span>
                    <span v-if="item.oaStatus" class="meta-chip">OA {{ oaLabel(item.oaStatus) }}</span>
                    <span
                      v-if="isIncluded(item)"
                      class="pill pill--included"
                    >
                      已纳入项目文献
                    </span>
                    <span
                      v-if="item.basicExtractionStatus"
                      class="pill"
                      :class="basicExtractionStatusClass(item.basicExtractionStatus)"
                    >
                      {{ basicExtractionStatusLabel(item.basicExtractionStatus) }}
                    </span>
                    <span
                      v-if="item.downloadStatus === 'SUCCESS' && item.versionType"
                      class="meta-chip"
                    >
                      版本 {{ versionTypeLabel(item.versionType) }}
                    </span>
                    <span
                      v-if="shouldShowDownloadStatus(item)"
                      class="pill"
                      :class="downloadStatusClass(item.downloadStatus)"
                    >
                      {{ downloadStatusLabel(item.downloadStatus) }}
                    </span>
                  </div>

                  <p v-if="isDownloadFailure(item) && item.failureReason" class="ref-download-failure">
                    {{ downloadStatusLabel(item.downloadStatus) }}：{{ item.failureReason }}
                  </p>

                  <div v-if="hasAssociationDetail(item)" class="association-panel">
                    <p v-if="item.matchedKnowledgeNodeTitle" class="association-node">
                      <span class="reason-label">对应核心知识节点</span>
                      {{ item.matchedKnowledgeNodeTitle }}
                      <span v-if="item.matchedKnowledgeNodeType" class="meta-chip">
                        {{ nodeTypeLabel(item.matchedKnowledgeNodeType) }}
                      </span>
                    </p>
                    <p v-if="item.associationReason" class="ref-reason">
                      <span class="reason-label">AI 推荐理由</span>
                      {{ item.associationReason }}
                    </p>
                    <p v-if="item.coreEvidence" class="association-evidence">
                      <span class="evidence-label">核心论文证据</span>
                      {{ item.coreEvidence }}
                    </p>
                    <p v-if="item.candidateEvidence" class="association-evidence">
                      <span class="evidence-label">候选论文证据</span>
                      {{ item.candidateEvidence }}
                    </p>
                  </div>
                  <p
                    v-else-if="item.screeningReason || item.recommendationReason"
                    class="ref-reason"
                  >
                    <span class="reason-label">推荐理由</span>
                    {{ item.screeningReason || item.recommendationReason }}
                  </p>
                  <p v-else class="ref-reason ref-reason--empty">
                    {{
                      matchState(item) === 'unmatched' || matchState(item) === 'failed'
                        ? '尚未完成匹配与 AI 精筛，暂无法生成推荐理由。'
                        : '尚未进行 AI 精筛，可先执行「AI 精筛」或手动勾选确认纳入。'
                    }}
                  </p>

                  <p v-if="item.basicExtractionError" class="ref-download-failure">
                    {{ basicExtractionStatusLabel(item.basicExtractionStatus) || '基础提取失败' }}：{{
                      item.basicExtractionError
                    }}
                  </p>

                  <div v-if="item.includedPaperId" class="basic-extraction-entry">
                    <el-button size="small" link type="primary" @click="toggleBasicExtraction(item)">
                      {{
                        expandedExtractionId === item.id
                          ? '收起基础提取'
                          : '查看基础提取（证据 / 页码 / 状态）'
                      }}
                    </el-button>
                  </div>

                  <div v-if="expandedExtractionId === item.id" class="basic-extraction-panel">
                    <div v-if="extractionCache[item.id]?.loading" class="basic-extraction-loading">
                      正在加载基础研究信息…
                    </div>
                    <p v-else-if="extractionCache[item.id]?.error" class="basic-extraction-error">
                      {{ extractionCache[item.id]?.error }}
                    </p>
                    <template v-else-if="extractionCache[item.id]?.data">
                      <div class="basic-extraction-head">
                        <span
                          class="pill"
                          :class="basicExtractionStatusClass(extractionCache[item.id]?.data?.status || null)"
                        >
                          {{ basicExtractionStatusLabel(extractionCache[item.id]?.data?.status || null) }}
                        </span>
                        <span v-if="extractionCache[item.id]?.data?.abstractMissing" class="meta-chip">
                          摘要缺失，基于全文提取
                        </span>
                        <span v-if="extractionCache[item.id]?.data?.modelName" class="meta-chip">
                          模型 {{ extractionCache[item.id]?.data?.modelName }}
                        </span>
                        <span v-if="extractionCache[item.id]?.data?.extractedAt" class="meta-chip">
                          {{ extractionCache[item.id]?.data?.extractedAt }}
                        </span>
                      </div>
                      <p
                        v-if="extractionCache[item.id]?.data?.errorMessage"
                        class="basic-extraction-error"
                      >
                        {{ extractionCache[item.id]?.data?.errorMessage }}
                      </p>
                      <div
                        v-if="(extractionCache[item.id]?.data?.items?.length || 0) > 0"
                        class="basic-extraction-items"
                      >
                        <div
                          v-for="field in extractionCache[item.id]?.data?.items || []"
                          :key="field.fieldKey"
                          class="basic-extraction-field"
                        >
                          <div class="basic-extraction-field-head">
                            <strong>{{ field.fieldLabel }}</strong>
                            <span
                              class="pill"
                              :class="extractionItemStatusClass(field.extractionStatus)"
                            >
                              {{ extractionItemStatusLabel(field.extractionStatus) }}
                            </span>
                            <span v-if="field.sourceKind" class="meta-chip">
                              {{ extractionSourceLabel(field.sourceKind) }}
                            </span>
                            <span v-if="field.pageNumber" class="meta-chip">
                              第 {{ field.pageNumber }} 页
                            </span>
                          </div>
                          <p class="basic-extraction-content">{{ field.content || '—' }}</p>
                          <p v-if="field.evidenceText" class="basic-extraction-evidence">
                            原文证据：{{ field.evidenceText }}
                          </p>
                          <p v-if="field.reason" class="basic-extraction-reason">
                            说明：{{ field.reason }}
                          </p>
                        </div>
                      </div>
                      <p v-else class="basic-extraction-empty">
                        尚无提取明细，可能仍在后台提取中。
                      </p>
                    </template>
                  </div>

                  <div v-if="item.includedPaperId" class="basic-extraction-entry">
                    <el-button size="small" link type="primary" @click="toggleResearchRelation(item)">
                      {{
                        expandedRelationId === item.id
                          ? '收起重要研究关系'
                          : '查看重要研究关系（双方证据 / 确认状态）'
                      }}
                    </el-button>
                  </div>

                  <div v-if="expandedRelationId === item.id" class="basic-extraction-panel relation-panel">
                    <div v-if="relationCache[item.id]?.loading" class="basic-extraction-loading">
                      正在加载已保存的研究关系分析…
                    </div>
                    <p v-else-if="relationCache[item.id]?.error" class="basic-extraction-error">
                      {{ relationCache[item.id]?.error }}
                    </p>
                    <template v-else-if="relationCache[item.id]?.data">
                      <div class="basic-extraction-head">
                        <span
                          class="pill"
                          :class="relationStatusClass(relationCache[item.id]?.data?.status || null)"
                        >
                          {{ relationStatusLabel(relationCache[item.id]?.data?.status || null) }}
                        </span>
                        <span
                          v-if="relationCache[item.id]?.data?.stale"
                          class="pill pill--download-failed"
                        >
                          可能过期 · 需重新分析
                        </span>
                        <span
                          v-if="relationCache[item.id]?.data?.relationVersion"
                          class="meta-chip"
                        >
                          第 {{ relationCache[item.id]?.data?.relationVersion }} 版
                        </span>
                        <span v-if="relationCache[item.id]?.data?.modelName" class="meta-chip">
                          模型 {{ relationCache[item.id]?.data?.modelName }}
                        </span>
                        <span v-if="relationCache[item.id]?.data?.analyzedAt" class="meta-chip">
                          {{ relationCache[item.id]?.data?.analyzedAt }}
                        </span>
                        <el-button
                          size="small"
                          link
                          type="primary"
                          @click="loadRelationFor(item, true)"
                        >
                          刷新结果
                        </el-button>
                      </div>

                      <p
                        v-if="relationCache[item.id]?.data?.stale"
                        class="relation-stale-hint"
                      >
                        {{ relationCache[item.id]?.data?.staleReason || '核心论文研究主线或基础提取内容已变化，原结果可能已过期。' }}
                        旧结果会保留，不会静默覆盖。
                      </p>

                      <p
                        v-if="relationCache[item.id]?.data?.status === 'NOT_ANALYZED'"
                        class="relation-empty-hint"
                      >
                        尚未分析重要研究关系。基础信息提取完成后会自动分析；也可以立即手动发起。
                        <el-button
                          size="small"
                          type="primary"
                          plain
                          :loading="relationCache[item.id]?.submitting"
                          @click="triggerRelationAnalysis(item)"
                        >
                          立即分析
                        </el-button>
                      </p>

                      <p
                        v-if="relationCache[item.id]?.data?.status === 'FAILED'"
                        class="basic-extraction-error"
                      >
                        分析失败：{{ relationCache[item.id]?.data?.errorMessage || '模型调用或结构校验失败' }}
                        <el-button
                          size="small"
                          type="primary"
                          plain
                          :loading="relationCache[item.id]?.submitting"
                          @click="triggerRelationAnalysis(item)"
                        >
                          重新分析
                        </el-button>
                      </p>

                      <p
                        v-if="relationCache[item.id]?.data?.summary"
                        class="relation-summary"
                      >
                        {{ relationCache[item.id]?.data?.summary }}
                      </p>

                      <div
                        v-if="(relationCache[item.id]?.data?.relations?.length || 0) > 0"
                        class="basic-extraction-items"
                      >
                        <div
                          v-for="relation in relationCache[item.id]?.data?.relations || []"
                          :key="relation.id"
                          class="basic-extraction-field"
                        >
                          <div class="basic-extraction-field-head">
                            <strong>{{ relation.relationLabel }}</strong>
                            <span
                              class="pill"
                              :class="relationConfidenceClass(relation.confidence)"
                            >
                              {{ relationConfidenceLabel(relation.confidence) }}
                            </span>
                            <span
                              class="pill"
                              :class="relationEvidenceClass(relation.evidenceStatus)"
                            >
                              {{ relationEvidenceLabel(relation.evidenceStatus) }}
                            </span>
                            <span
                              class="pill"
                              :class="relationConfirmClass(relation.confirmStatus)"
                            >
                              用户{{ relationConfirmLabel(relation.confirmStatus) }}
                            </span>
                          </div>

                          <p v-if="relation.coreObject" class="relation-object">
                            <span class="relation-object-label">核心论文侧：</span>{{ relation.coreObject }}
                          </p>
                          <p v-if="relation.relatedObject" class="relation-object">
                            <span class="relation-object-label">关联论文侧：</span>{{ relation.relatedObject }}
                          </p>
                          <p class="basic-extraction-content">{{ relation.explanation || '—' }}</p>

                          <div v-if="relation.coreEvidence" class="relation-evidence-block">
                            <div class="relation-evidence-head">
                              核心论文证据
                              <span v-if="relation.corePage" class="meta-chip">
                                第 {{ relation.corePage }} 页
                              </span>
                            </div>
                            <p class="basic-extraction-evidence">{{ relation.coreEvidence }}</p>
                          </div>
                          <div v-if="relation.relatedEvidence" class="relation-evidence-block">
                            <div class="relation-evidence-head">
                              关联论文证据
                              <span v-if="relation.relatedPage" class="meta-chip">
                                第 {{ relation.relatedPage }} 页
                              </span>
                            </div>
                            <p class="basic-extraction-evidence">{{ relation.relatedEvidence }}</p>
                          </div>

                          <div class="relation-confirm-actions">
                            <el-button
                              v-if="relation.confirmStatus !== 'CONFIRMED'"
                              size="small"
                              type="primary"
                              plain
                              :loading="relationCache[item.id]?.submitting"
                              @click="handleConfirmRelation(item, relation.id, true)"
                            >
                              确认该关系
                            </el-button>
                            <el-button
                              v-if="relation.confirmStatus !== 'REJECTED'"
                              size="small"
                              :loading="relationCache[item.id]?.submitting"
                              @click="handleConfirmRelation(item, relation.id, false)"
                            >
                              驳回
                            </el-button>
                          </div>
                        </div>
                      </div>

                      <div
                        v-if="
                          (relationCache[item.id]?.data?.stale ||
                            relationCache[item.id]?.data?.status !== 'NOT_ANALYZED') &&
                          relationCache[item.id]?.data?.status !== 'FAILED'
                        "
                        class="relation-reanalyze-row"
                      >
                        <el-button
                          size="small"
                          type="primary"
                          plain
                          :loading="relationCache[item.id]?.submitting"
                          @click="triggerRelationAnalysis(item)"
                        >
                          {{ relationCache[item.id]?.data?.stale ? '重新分析（生成新版本）' : '重新分析' }}
                        </el-button>
                        <span class="relation-reanalyze-hint">
                          重新分析会保留历史版本，不会覆盖已有记录
                        </span>
                      </div>
                    </template>
                  </div>

                  <div v-if="matchState(item) === 'medium'" class="confirm-row">
                    <span
                      class="confirm-hint"
                      :class="{ 'confirm-hint--done': isConfirmedMedium(item) }"
                    >
                      {{
                        isConfirmedMedium(item)
                          ? '已确认该候选匹配，可自由调整是否纳入选择。'
                          : '标题相似但部分信息缺失或不一致，需确认匹配后才能纳入选择。'
                      }}
                    </span>
                    <el-button
                      v-if="!isConfirmedMedium(item)"
                      size="small"
                      type="primary"
                      plain
                      @click="confirmMedium(item)"
                    >
                      确认匹配
                    </el-button>
                    <span v-else class="pill pill--matched">已确认匹配</span>
                  </div>
                  <div v-else-if="matchState(item) === 'unmatched'" class="confirm-row">
                    <span class="confirm-hint">尚未学术检索，请先执行「学术检索」确定匹配关系。</span>
                  </div>
                  <div v-else-if="matchState(item) === 'failed'" class="confirm-row">
                    <span class="confirm-hint">无可靠候选，暂不可选择；可稍后重新检索。</span>
                  </div>

                </div>
              </article>
            </template>

            <div v-if="hasAssociationResults && lowRelevanceCount > 0" class="low-relevance-toggle">
              <el-button size="small" link type="primary" @click="showLowRelevance = !showLowRelevance">
                {{
                  showLowRelevance
                    ? `收起低相关 / 无可靠关联候选（${lowRelevanceCount}）`
                    : `查看低相关 / 无可靠关联候选（${lowRelevanceCount}，默认不推荐）`
                }}
              </el-button>
            </div>

            <EmptyState
              v-if="visibleItems.length === 0"
              title="暂无候选论文"
              description="请先点击「重新提取」提取参考文献、「向后追踪」获取被引文献，或点击「知识节点检索」围绕核心论文正式知识图谱节点发现候选论文。"
            />
          </div>
        </template>
      </template>
    </div>

    <template #footer>
      <div class="dialog-footer">
        <span class="footer-summary">
          已选择 <strong>{{ selectedCount }}</strong> 篇候选论文
          <span v-if="selectedCount > 0" class="footer-hint">（将为勾选候选获取并保存 PDF 全文；未勾选候选不会获取）</span>
        </span>
        <div class="footer-actions">
          <el-button @click="visibleModel = false">关闭</el-button>
          <el-button
            :loading="startingDownload"
            :disabled="selectedCount === 0 || busy"
            @click="handleConfirmSelection"
          >
            获取文献（{{ selectedCount }}）
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-head {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding-right: var(--space-6);
}

.dialog-eyebrow {
  margin: 0;
  font-size: 11px;
  font-weight: var(--font-weight-semibold);
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: var(--color-primary);
}

.dialog-title {
  margin: 0;
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-primary);
}

.dialog-subtitle {
  margin: 4px 0 0;
  overflow: hidden;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.dialog-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  max-height: calc(86vh - 170px);
  overflow-y: auto;
  padding-right: 4px;
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.summary-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.summary-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 10px;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: 999px;
}

.summary-chip strong {
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-primary);
}

.summary-chip--highlight {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.summary-chip--highlight strong {
  color: var(--color-primary-active);
}

.summary-chip--warn {
  background-color: var(--el-color-warning-light-9);
  border-color: var(--color-border-strong);
}

.summary-chip--warn strong {
  color: var(--color-warning);
}

.flow-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.flow-hint--warn {
  color: var(--color-warning);
}

.inline-alert {
  border-radius: var(--radius-md);
}

.progress-panel {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: var(--space-3) var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-primary-light-7);
  border-radius: var(--radius-md);
}

.progress-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.progress-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.progress-percent {
  font-size: var(--font-size-xs);
  color: var(--color-primary);
}

.progress-desc {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.progress-error {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-danger);
}

.reference-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.list-section-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 2px 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.list-section-head--muted {
  margin-top: var(--space-2);
  color: var(--color-text-secondary);
}

.section-dot {
  width: 7px;
  height: 7px;
  background-color: var(--color-border-strong);
  border-radius: 50%;
}

.section-dot--recommended {
  background-color: var(--color-primary);
}

.section-title {
  font-weight: var(--font-weight-semibold);
}

.section-hint {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-normal);
  color: var(--color-text-tertiary);
}

.ref-item {
  display: flex;
  gap: var(--space-3);
  padding: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    border-color 0.15s ease,
    background-color 0.15s ease,
    box-shadow 0.15s ease;
}

.ref-item:hover {
  border-color: var(--color-primary-light-5);
  box-shadow: var(--shadow-sm);
}

.ref-item--selected {
  background-color: var(--color-primary-light-9);
  border-color: var(--color-primary-light-5);
}

.ref-item--muted {
  background-color: var(--color-bg-subtle);
}

.ref-check {
  flex: none;
  padding-top: 2px;
}

.ref-content {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
}

.ref-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

.ref-heading {
  display: flex;
  gap: 6px;
  min-width: 0;
}

.ref-index {
  flex: none;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-tertiary);
}

.ref-title {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  line-height: 1.55;
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
}

.ref-score {
  display: flex;
  flex: none;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
}

.score-value {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-secondary);
  white-space: nowrap;
}

.score-pending {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.ref-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-text-tertiary);
}

.ref-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  font-size: 11px;
  font-weight: var(--font-weight-medium);
  line-height: 1.5;
  border: 1px solid transparent;
  border-radius: 999px;
  white-space: nowrap;
}

.pill--core {
  color: var(--color-primary-active);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.pill--important {
  color: var(--color-warning);
  background-color: var(--el-color-warning-light-9);
  border-color: var(--color-border-strong);
}

.pill--normal {
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-color: var(--color-border);
}

.download-counts {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.download-failures {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.download-failure-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.download-failure-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.download-failure-title {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  line-height: 1.55;
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
}

.download-failure-reason {
  font-size: 11px;
  line-height: 1.5;
  color: var(--color-danger);
  overflow-wrap: anywhere;
}

.pill--matched {
  color: var(--color-primary-active);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.pill--medium {
  color: var(--color-warning);
  background-color: var(--el-color-warning-light-9);
  border-color: var(--color-border-strong);
}

.pill--failed {
  color: var(--color-danger);
  background-color: var(--el-color-danger-light-9);
  border-color: var(--color-border-strong);
}

.pill--unmatched {
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-subtle);
  border-color: var(--color-border);
}

.pill--download-success {
  color: var(--color-primary-active);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.pill--download-progress {
  color: var(--color-warning);
  background-color: var(--el-color-warning-light-9);
  border-color: var(--color-border-strong);
}

.pill--download-failed {
  color: var(--color-danger);
  background-color: var(--el-color-danger-light-9);
  border-color: var(--color-border-strong);
}

.pill--included {
  color: var(--color-primary-active);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.pill--relevance-both {
  color: var(--color-primary-active);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-7);
}

.pill--relevance-content {
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border-color: var(--color-border-strong);
}

.pill--relevance-method {
  color: var(--color-warning);
  background-color: var(--el-color-warning-light-9);
  border-color: var(--color-border-strong);
}

.meta-chip--source {
  color: var(--color-text-primary);
  border-color: var(--color-border-strong);
}

.basic-extraction-entry {
  margin-top: 8px;
}

.basic-extraction-panel {
  margin-top: 10px;
  padding: 12px 14px;
  border: 1px solid var(--color-border);
  border-radius: 10px;
  background-color: var(--color-bg-subtle);
}

.basic-extraction-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}

.basic-extraction-loading,
.basic-extraction-empty {
  font-size: 12px;
  color: var(--color-text-tertiary);
}

.basic-extraction-error {
  font-size: 12px;
  color: var(--color-danger);
}

.basic-extraction-items {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.basic-extraction-field {
  padding: 10px 12px;
  border: 1px solid var(--color-border);
  border-radius: 8px;
  background-color: var(--color-bg-card);
}

.basic-extraction-field-head {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  margin-bottom: 6px;
  font-size: 13px;
}

.basic-extraction-content {
  margin: 0 0 4px;
  font-size: 13px;
  color: var(--color-text-primary);
  line-height: 1.6;
  white-space: pre-wrap;
}

.basic-extraction-evidence {
  margin: 0 0 4px;
  padding-left: 8px;
  border-left: 2px solid var(--color-border-strong);
  font-size: 12px;
  color: var(--color-text-secondary);
  line-height: 1.6;
  white-space: pre-wrap;
}

.basic-extraction-reason {
  margin: 0;
  font-size: 12px;
  color: var(--color-warning);
}

.relation-stale-hint {
  margin: 0 0 8px;
  padding: 8px 10px;
  border-radius: 8px;
  background-color: var(--el-color-warning-light-9);
  color: var(--color-warning);
  font-size: 12px;
  line-height: 1.6;
}

.relation-empty-hint {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin: 0 0 8px;
  font-size: 12px;
  color: var(--color-text-secondary);
}

.relation-summary {
  margin: 0 0 10px;
  font-size: 13px;
  color: var(--color-text-primary);
  line-height: 1.6;
}

.relation-object {
  margin: 0 0 4px;
  font-size: 13px;
  color: var(--color-text-primary);
  line-height: 1.6;
}

.relation-object-label {
  font-weight: 600;
  color: var(--color-text-secondary);
}

.relation-evidence-block {
  margin-top: 6px;
}

.relation-evidence-head {
  display: flex;
  gap: 6px;
  align-items: center;
  margin-bottom: 4px;
  font-size: 12px;
  font-weight: 600;
  color: var(--color-text-secondary);
}

.relation-confirm-actions {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}

.relation-reanalyze-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-top: 10px;
}

.relation-reanalyze-hint {
  font-size: 12px;
  color: var(--color-text-tertiary);
}

.ref-download-failure {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-danger);
  overflow-wrap: anywhere;
}

.meta-chip {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  font-size: 11px;
  line-height: 1.5;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.ref-reason {
  margin: 0;
  padding: 8px 12px;
  font-size: var(--font-size-xs);
  line-height: 1.65;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-left: 2px solid var(--color-primary-light-5);
  border-radius: var(--radius-sm);
}

.ref-reason--empty {
  color: var(--color-text-tertiary);
  border-left-color: var(--color-border-strong);
}

.reason-label {
  margin-right: 6px;
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-primary);
}

.association-panel {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-primary-light-7);
  border-radius: var(--radius-md);
}

.association-node {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-primary);
}

.association-panel .ref-reason {
  background-color: transparent;
  border-left: none;
  padding: 0;
}

.association-evidence {
  margin: 0;
  padding: 6px 8px;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
  overflow-wrap: anywhere;
}

.evidence-label {
  margin-right: 6px;
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.low-relevance-toggle {
  display: flex;
  justify-content: center;
  padding: 4px 0;
}

.confirm-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.confirm-hint {
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-warning);
}

.confirm-hint--done {
  color: var(--color-text-tertiary);
}

.detail-label {
  margin: 0;
  font-size: 11px;
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-secondary);
}

.dialog-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.footer-summary {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.footer-summary strong {
  color: var(--color-primary);
}

.footer-hint {
  color: var(--color-text-tertiary);
}

.footer-actions {
  display: flex;
  gap: var(--space-2);
}

@media (max-width: 720px) {
  .ref-top {
    flex-direction: column;
  }

  .ref-score {
    justify-content: flex-start;
  }

  .dialog-footer {
    align-items: stretch;
    flex-direction: column;
  }

  .footer-actions {
    justify-content: flex-end;
  }
}
</style>
