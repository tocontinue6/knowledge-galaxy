<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchTask } from '@/api/task'
import {
  extractReferencePapers,
  fetchActiveReferenceDownloadTask,
  fetchReferenceDownloadTask,
  fetchReferencePapers,
  requestReferenceAnalysis,
  retryReferenceDownloadItem,
  searchReferencePapers,
  startReferenceDownloadBatch,
} from '@/api/referencePaper'
import { isApiError } from '@/request/error'
import { usePolling } from '@/composables/usePolling'
import type { TaskItem } from '@/types/task'
import type {
  ReferenceDownloadTask,
  ReferenceDownloadTaskItem,
  ReferenceImportanceLevel,
  ReferencePaperItem,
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
  confirm: [payload: { referenceIds: number[]; references: ReferencePaperItem[] }]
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

const references = ref<ReferencePaperItem[]>([])
const loading = ref(false)
const listError = ref('')
const extracting = ref(false)
const searching = ref(false)
const startingAnalysis = ref(false)
const analysisTask = ref<TaskItem | null>(null)
const pollError = ref('')
const startingDownload = ref(false)
const downloadTask = ref<ReferenceDownloadTask | null>(null)
const downloadPollError = ref('')
const downloadNotice = ref<Notice | null>(null)
const retryingItemId = ref<number | null>(null)
const searchNotice = ref<Notice | null>(null)
const analysisNotice = ref<Notice | null>(null)
const selectedIds = ref<Set<number>>(new Set())
const confirmedMediumIds = ref<Set<number>>(new Set())

const visibleModel = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const confirmedStorageKey = computed(
  () => `reference-paper-confirmed:${props.projectId}:${props.paperId}`,
)
const taskStorageKey = computed(() => `reference-paper-analysis-task:${props.projectId}:${props.paperId}`)
const downloadTaskStorageKey = computed(
  () => `reference-paper-download-task:${props.projectId}:${props.paperId}`,
)

const analysisActive = computed(() => {
  const status = analysisTask.value?.status
  return status === 'PENDING' || status === 'RUNNING'
})

const downloadActive = computed(() => isActiveDownloadStatus(downloadTask.value?.taskStatus))
const shouldPoll = computed(() => props.visible && analysisActive.value)
const downloadShouldPoll = computed(() => props.visible && downloadActive.value)
const busy = computed(
  () =>
    extracting.value ||
    searching.value ||
    startingAnalysis.value ||
    analysisActive.value ||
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

const analyzedCount = computed(
  () => references.value.filter((item) => item.importanceLevel !== null).length,
)

const recommendedCount = computed(
  () => references.value.filter((item) => isRecommended(item)).length,
)

const pendingMediumCount = computed(
  () =>
    references.value.filter(
      (item) => matchState(item) === 'medium' && !confirmedMediumIds.value.has(item.id),
    ).length,
)

const selectedCount = computed(() => selectedIds.value.size)

const visibleItems = computed(() => [...references.value].sort(compareItems))

const visibleRecommendedCount = computed(
  () => visibleItems.value.filter((item) => isRecommended(item)).length,
)

usePolling(shouldPoll, pollAnalysisTask, 2000)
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
  analysisNotice.value = null
  pollError.value = ''
  analysisTask.value = null
  downloadNotice.value = null
  downloadPollError.value = ''
  downloadTask.value = null
  retryingItemId.value = null
  selectedIds.value = new Set()
  confirmedMediumIds.value = readConfirmedMediumIds()
  await loadReferences(false, true)
  await resumeStoredTask()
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
  analysisNotice.value = null
  pollError.value = ''
  try {
    const result = await extractReferencePapers(props.projectId, props.paperId)
    references.value = Array.isArray(result.references) ? result.references : []
    confirmedMediumIds.value = new Set()
    saveConfirmedMediumIds()
    clearStoredTask()
    clearStoredDownloadTask()
    downloadTask.value = null
    downloadNotice.value = null
    downloadPollError.value = ''
    selectedIds.value = new Set()
    applyDefaultSelection()
    ElMessage.success(
      result.referenceCount > 0
        ? `已提取 ${result.referenceCount} 条参考文献`
        : '参考文献提取完成，但未识别到可用的参考文献',
    )
  } catch (error) {
    ElMessage.error(errorMessage(error, '提取参考文献失败，请稍后重试'))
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
  analysisNotice.value = null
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

async function handleAnalyze(): Promise<void> {
  if (busy.value) {
    return
  }
  if (references.value.length === 0) {
    ElMessage.info('请先提取参考文献')
    return
  }
  startingAnalysis.value = true
  analysisNotice.value = null
  pollError.value = ''
  try {
    const task = await requestReferenceAnalysis(props.projectId, props.paperId)
    analysisTask.value = task
    rememberTask(task.id)
    void pollAnalysisTask()
  } catch (error) {
    const message = errorMessage(error, '发起 AI 重要程度分析失败，请稍后重试')
    analysisNotice.value = { type: 'error', text: message }
    ElMessage.error(message)
  } finally {
    startingAnalysis.value = false
  }
}

async function pollAnalysisTask(): Promise<void> {
  if (!props.visible || !analysisTask.value) {
    return
  }
  const taskId = analysisTask.value.id
  try {
    const task = await fetchTask(taskId)
    if (!analysisTask.value || analysisTask.value.id !== taskId) {
      return
    }
    analysisTask.value = task
    pollError.value = ''
    if (task.status === 'COMPLETED') {
      clearStoredTask()
      analysisTask.value = null
      analysisNotice.value = {
        type: 'success',
        text: `AI 重要程度分析完成，已更新 ${references.value.length} 条引用文献的推荐等级、相关度与理由，并按规则重新计算默认勾选。`,
      }
      await loadReferences(true, true)
      ElMessage.success('AI 重要程度分析完成')
    } else if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      clearStoredTask()
      analysisTask.value = null
      const reason = task.errorMessage || (task.status === 'CANCELLED' ? '任务已取消' : '模型调用失败')
      analysisNotice.value = {
        type: 'error',
        text: `AI 重要程度分析失败：${reason}。已提取的引用文献和匹配结果仍可查看和选择。`,
      }
      await loadReferences(true, false)
      ElMessage.error('AI 重要程度分析失败，仍可查看和选择已提取的引用文献')
    }
  } catch (error) {
    pollError.value = errorMessage(error, '分析任务状态查询失败，请稍后重试')
  }
}

async function resumeStoredTask(): Promise<void> {
  const storedTaskId = readStoredTaskId()
  if (!storedTaskId) {
    return
  }
  try {
    const task = await fetchTask(storedTaskId)
    if (!props.visible) {
      return
    }
    if (task.status === 'PENDING' || task.status === 'RUNNING') {
      analysisTask.value = task
      void pollAnalysisTask()
      return
    }
    clearStoredTask()
    analysisTask.value = null
    if (task.status === 'COMPLETED') {
      analysisNotice.value = {
        type: 'success',
        text: 'AI 重要程度分析已完成，推荐结果已更新。',
      }
      await loadReferences(true, true)
    } else if (task.status === 'FAILED') {
      analysisNotice.value = {
        type: 'error',
        text: `AI 重要程度分析失败：${task.errorMessage || '模型调用失败'}。已提取的引用文献仍可查看和选择。`,
      }
      await loadReferences(true, false)
    }
  } catch {
    clearStoredTask()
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
  emit('confirm', { referenceIds: chosen.map((item) => item.id), references: chosen })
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
  if (!props.visible || !downloadTask.value) {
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
  const importanceDiff = importanceRank(a) - importanceRank(b)
  if (importanceDiff !== 0) {
    return importanceDiff
  }
  const scoreDiff = (b.importanceScore ?? -1) - (a.importanceScore ?? -1)
  if (scoreDiff !== 0) {
    return scoreDiff
  }
  const matchDiff = matchRank(a) - matchRank(b)
  if (matchDiff !== 0) {
    return matchDiff
  }
  const indexDiff = a.referenceIndex - b.referenceIndex
  return indexDiff !== 0 ? indexDiff : a.id - b.id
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

function readStoredTaskId(): number | null {
  if (typeof window === 'undefined') {
    return null
  }
  try {
    const raw = window.localStorage.getItem(taskStorageKey.value)
    if (!raw) {
      return null
    }
    const value = Number(raw)
    return Number.isFinite(value) && value > 0 ? value : null
  } catch {
    return null
  }
}

function rememberTask(taskId: number): void {
  if (typeof window === 'undefined') {
    return
  }
  try {
    window.localStorage.setItem(taskStorageKey.value, String(taskId))
  } catch {
    // 本地存储不可用时忽略
  }
}

function clearStoredTask(): void {
  if (typeof window === 'undefined') {
    return
  }
  try {
    window.localStorage.removeItem(taskStorageKey.value)
  } catch {
    // 本地存储不可用时忽略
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
        <EmptyState
          v-if="references.length === 0"
          title="尚未提取参考文献"
          description="从当前核心论文中提取参考文献，检索真实元数据与摘要，由 AI 判断哪些文献值得获取全文。"
        >
          <el-button
            type="primary"
            :loading="extracting"
            :disabled="busy && !extracting"
            @click="handleExtract"
          >
            开始提取参考文献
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
                type="primary"
                :loading="startingAnalysis || analysisActive"
                :disabled="busy"
                @click="handleAnalyze"
              >
                AI 重要程度分析
              </el-button>
            </div>
          </div>

          <div class="summary-row">
            <span class="summary-chip">
              共 <strong>{{ references.length }}</strong> 条参考文献
            </span>
            <span class="summary-chip">
              已检索 <strong>{{ searchedCount }}/{{ references.length }}</strong>
            </span>
            <span class="summary-chip">
              已分析 <strong>{{ analyzedCount }}/{{ references.length }}</strong>
            </span>
            <span class="summary-chip summary-chip--highlight">
              重点推荐 <strong>{{ recommendedCount }}</strong>
            </span>
            <span v-if="pendingMediumCount > 0" class="summary-chip summary-chip--warn">
              待确认 <strong>{{ pendingMediumCount }}</strong>
            </span>
            <span class="summary-chip">
              已选 <strong>{{ selectedCount }}</strong>
            </span>
          </div>

          <p v-if="searching" class="flow-hint">
            正在检索外部学术数据库，受数据源限流影响可能需要较长时间，请保持弹窗打开并耐心等待。
          </p>
          <p v-else-if="searchedCount === 0" class="flow-hint">
            下一步：点击「学术检索」获取参考文献元数据、摘要、开放获取信息与匹配置信度。
          </p>
          <p v-else-if="analyzedCount === 0" class="flow-hint">
            下一步：点击「AI 重要程度分析」生成推荐等级、相关度与推荐理由。
          </p>
          <p v-if="pendingMediumCount > 0" class="flow-hint flow-hint--warn">
            有 {{ pendingMediumCount }} 篇中置信度匹配待确认，确认匹配后才能纳入选择；默认勾选核心推荐与重要推荐中的高置信度匹配项。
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
            v-if="analysisNotice"
            class="inline-alert"
            :title="analysisNotice.text"
            :type="analysisNotice.type"
            :closable="true"
            show-icon
            @close="analysisNotice = null"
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

          <div v-if="analysisTask" class="progress-panel">
            <div class="progress-head">
              <span class="progress-title">AI 正在分析引用文献重要程度</span>
              <span class="progress-percent">{{ analysisTask.progress }}%</span>
            </div>
            <el-progress
              :percentage="analysisTask.progress"
              :show-text="false"
              :stroke-width="6"
            />
            <p class="progress-desc">
              任务 #{{ analysisTask.id }} 正在后台执行；可继续查看已提取文献，完成后自动刷新推荐结果。
            </p>
            <p v-if="pollError" class="progress-error">{{ pollError }}</p>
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
            <template v-for="(item, index) in visibleItems" :key="item.id">
              <div
                v-if="visibleRecommendedCount > 0 && index === 0"
                class="list-section-head"
              >
                <span class="section-dot section-dot--recommended"></span>
                <span class="section-title">重点推荐</span>
                <span class="section-hint">核心推荐 / 重要推荐置顶，按相关度排序</span>
              </div>
              <div
                v-if="
                  visibleRecommendedCount > 0 &&
                  visibleRecommendedCount < visibleItems.length &&
                  index === visibleRecommendedCount
                "
                class="list-section-head list-section-head--muted"
              >
                <span class="section-dot"></span>
                <span class="section-title">其他文献</span>
                <span class="section-hint">一般参考、未分析或未匹配文献，可按需查看与调整</span>
              </div>

              <article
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
                      <span class="ref-index">[{{ item.referenceIndex }}]</span>
                      <h4 class="ref-title">{{ displayTitle(item) }}</h4>
                    </div>
                    <div class="ref-score">
                      <template v-if="item.importanceLevel">
                        <span class="pill" :class="levelClass(item.importanceLevel)">
                          {{ levelLabel(item.importanceLevel) }}
                        </span>
                        <span v-if="item.importanceScore !== null" class="score-value">
                          相关度 {{ formatScore(item.importanceScore) }}
                        </span>
                      </template>
                      <span v-else class="score-pending">待 AI 分析</span>
                    </div>
                  </div>

                  <p class="ref-meta">
                    <span>{{ authorsText(item.authors) }}</span>
                    <span v-if="item.year">· {{ item.year }}</span>
                    <span v-if="item.journal">· {{ item.journal }}</span>
                    <span v-if="item.doi">· DOI {{ item.doi }}</span>
                  </p>

                  <div class="ref-tags">
                    <span class="pill" :class="matchClass(item)">{{ matchLabel(item) }}</span>
                    <span v-if="sourceLabel(item.matchSource)" class="meta-chip">
                      {{ sourceLabel(item.matchSource) }}
                    </span>
                    <span v-if="item.citationType" class="meta-chip">{{ item.citationType }}</span>
                    <span v-if="item.recommendationConfidence" class="meta-chip">
                      推荐置信度 {{ confidenceLabel(item.recommendationConfidence) }}
                    </span>
                    <span v-if="item.oaStatus" class="meta-chip">OA {{ oaLabel(item.oaStatus) }}</span>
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

                  <p v-if="item.recommendationReason" class="ref-reason">
                    <span class="reason-label">推荐理由</span>
                    {{ item.recommendationReason }}
                  </p>
                  <p v-else class="ref-reason ref-reason--empty">
                    {{
                      matchState(item) === 'unmatched' || matchState(item) === 'failed'
                        ? '尚未完成匹配与 AI 分析，暂无法生成推荐理由。'
                        : '尚未进行 AI 重要程度分析，可先执行 AI 分析或手动勾选。'
                    }}
                  </p>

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

            <EmptyState
              v-if="visibleItems.length === 0"
              title="暂无参考文献"
              description="请先点击「重新提取」提取论文中的参考文献。"
            />
          </div>
        </template>
      </template>
    </div>

    <template #footer>
      <div class="dialog-footer">
        <span class="footer-summary">
          已选择 <strong>{{ selectedCount }}</strong> 篇引用文献
          <span v-if="selectedCount > 0" class="footer-hint">（默认勾选高置信度匹配的核心推荐与重要推荐，可自由调整）</span>
        </span>
        <div class="footer-actions">
          <el-button @click="visibleModel = false">关闭</el-button>
          <el-button
            type="primary"
            :loading="startingDownload"
            :disabled="selectedCount === 0 || busy"
            @click="handleConfirmSelection"
          >
            开始获取全文（{{ selectedCount }}）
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
