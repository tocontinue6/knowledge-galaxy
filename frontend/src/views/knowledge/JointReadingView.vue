<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, shallowReactive, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { PDFDocumentProxy } from 'pdfjs-dist'
import { downloadPaperPdf } from '@/api/paper'
import { fetchJointReading, requestCrossPaperCompareAnalysis } from '@/api/crossPaper'
import { fetchResearchRelationJointReading } from '@/api/referencePaper'
import { isApiError } from '@/request/error'
import type { PdfEvidenceFocus } from '@/types/annotation'
import type {
  ResearchRelationJointReading,
  ResearchRelationJointRelation,
} from '@/types/referencePaper'
import type {
  CompareAnalysisResult,
  CompareEvidenceRef,
  JointReadingData,
  JointReadingEvidenceItem,
  JointReadingPaperItem,
} from '@/types/crossPaper'
import { loadPdfDocument } from '@/utils/pdf'
import PdfFlowView from '@/components/pdf/PdfFlowView.vue'
import ErrorState from '@/components/common/ErrorState.vue'

const route = useRoute()
const router = useRouter()

const MIN_ZOOM = 0.6
const MAX_ZOOM = 2
const ZOOM_STEP = 0.1
const DEFAULT_VISIBLE_PANES = 3

function readPositiveNumber(value: unknown): number | null {
  const raw = Array.isArray(value) ? value[0] : value
  if (raw === null || raw === undefined || raw === '') {
    return null
  }
  const parsed = Number(raw)
  return Number.isFinite(parsed) && parsed > 0 ? Math.trunc(parsed) : null
}

const projectId = computed(() => readPositiveNumber(route.query.projectId))
const sourcePaperId = computed(() => readPositiveNumber(route.query.paperId))
const nodeId = computed(() => readPositiveNumber(route.query.nodeId))
const fromGlobal = computed(() => route.query.from === 'global')
/** 研究关系联合阅读模式：只读取已保存研究关系，不调用 AI 关系分析 */
const relationMode = computed(() => route.query.mode === 'relation')

const loading = ref(true)
const errorMessage = ref('')
const data = ref<JointReadingData | null>(null)
const relationData = ref<ResearchRelationJointReading | null>(null)

const papers = computed<JointReadingPaperItem[]>(() => data.value?.papers ?? [])
const paperMap = computed(() => {
  const map = new Map<number, JointReadingPaperItem>()
  for (const paper of papers.value) {
    map.set(paper.paperId, paper)
  }
  return map
})

const visiblePaperIds = ref<number[]>([])
const activeEvidenceByPaper = reactive<Record<number, JointReadingEvidenceItem | null>>({})
const evidenceDrawerOpen = reactive<Record<number, boolean>>({})
const evidenceStatusByPaper = reactive<Record<number, { kind: 'matched' | 'fallback' | 'info'; text: string } | null>>({})
const pdfDocs = shallowReactive<Record<number, PDFDocumentProxy | null>>({})
const paneLoading = reactive<Record<number, boolean>>({})
const paneError = reactive<Record<number, string>>({})
const zoomByPaper = reactive<Record<number, number>>({})
const pageByPaper = reactive<Record<number, number>>({})
const initialPageByPaper = reactive<Record<number, number>>({})

const analysisOpen = ref(false)
const analysisLoading = ref(false)
const analysisError = ref('')
const analysis = ref<CompareAnalysisResult | null>(null)
const analysisRequested = ref(false)

let destroyed = false

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function paperTitle(paperId: number): string {
  return paperMap.value.get(paperId)?.title || `论文 ${paperId}`
}

function relationConfidenceLabel(confidence: string | null): string {
  if (confidence === 'HIGH') {
    return '高置信度'
  }
  if (confidence === 'MEDIUM') {
    return '中置信度'
  }
  return '低置信度'
}

function relationConfirmLabel(status: string | null): string {
  if (status === 'CONFIRMED') {
    return '已确认'
  }
  if (status === 'REJECTED') {
    return '已驳回'
  }
  return '待确认'
}

/** 将已保存研究关系响应适配为现有联合阅读视图使用的数据结构 */
function adaptRelationReading(result: ResearchRelationJointReading): JointReadingData {
  const primary = result.relations[0] ?? null
  const paperItems = result.papers.map<JointReadingPaperItem>((paper) => {
    const relation =
      paper.role === 'CORE'
        ? primary
        : result.relations.find((item) => item.relatedPaperId === paper.paperId) ?? primary
    return {
      paperId: paper.paperId,
      title: paper.title,
      fileId: paper.fileId,
      fileType: paper.fileType,
      pageCount: paper.pageCount,
      matchType: relation?.relationType ?? null,
      matchTypeLabel: relation?.relationLabel ?? (paper.role === 'CORE' ? '核心论文' : null),
      relevanceScore: 0,
      evidences: paper.evidences.map((item, index) => ({
        evidenceId: item.evidenceId ?? -(index + 1),
        nodeId: item.nodeId,
        nodeTitle: item.nodeTitle,
        nodeKnowledgeType: item.nodeKnowledgeType,
        matchType: item.matchType,
        matchTypeLabel: item.matchTypeLabel,
        evidenceNature: item.evidenceNature,
        sourceKind: item.sourceKind,
        chunkId: item.chunkId,
        pageNumber: item.pageNumber,
        section: item.section,
        evidenceText: item.evidenceText,
        reasoning: item.reasoning,
        needsConfirmation: item.needsConfirmation,
      })),
    }
  })
  return {
    projectId: result.projectId,
    entityId: result.mainlineId ?? 0,
    canonicalName: result.mainlineNodeTitle || primary?.relationLabel || '研究关系联合阅读',
    knowledgeType: 'METHOD',
    entityLevel: 'SPECIFIC',
    definition: null,
    familyName: null,
    nodeId: result.mainlineNodeId ?? 0,
    nodeTitle: result.mainlineNodeTitle || primary?.relationLabel || '研究关系',
    sourcePaperId: result.corePaperId,
    papers: paperItems,
  }
}

/** 在研究关系面板中定位某条关系某一侧的原文证据（核心论文 / 关联论文） */
function focusRelationEvidence(relation: ResearchRelationJointRelation, side: 'core' | 'related'): void {
  const current = relationData.value
  if (!current) {
    return
  }
  const paperId = side === 'core' ? current.corePaperId : relation.relatedPaperId
  const paper = paperMap.value.get(paperId)
  if (!paper) {
    return
  }
  const page = side === 'core' ? relation.corePage : relation.relatedPage
  const text = side === 'core' ? relation.coreEvidence : relation.relatedEvidence
  if ((page === null || page === undefined) && !text?.trim()) {
    return
  }
  const normalized = normalizeForMatch(text)
  let matched = paper.evidences.find((item) => {
    if (page !== null && page !== undefined && item.pageNumber !== page) {
      return false
    }
    if (normalized) {
      const candidate = normalizeForMatch(item.evidenceText)
      return candidate === normalized || candidate.includes(normalized)
    }
    return item.pageNumber === page
  })
  if (!matched && page !== null && page !== undefined) {
    matched = paper.evidences.find(
      (item) => item.pageNumber === page && Boolean(item.evidenceText?.trim()),
    )
  }
  if (!matched) {
    matched = {
      evidenceId: -(relation.id * 2 + (side === 'related' ? 1 : 0)),
      nodeId: relation.coreMainlineNodeId,
      nodeTitle:
        side === 'core'
          ? relation.coreObject || relation.mainlineNodeTitle
          : relation.relatedObject || relation.mainlineNodeTitle,
      nodeKnowledgeType: 'METHOD',
      matchType: relation.relationType,
      matchTypeLabel: relation.relationLabel,
      evidenceNature: 'DIRECT',
      sourceKind: 'RESEARCH_RELATION',
      chunkId: null,
      pageNumber: page ?? null,
      section: null,
      evidenceText: text,
      reasoning: relation.explanation,
      needsConfirmation: false,
    }
  }
  setActiveEvidence(paperId, matched)
}

function normalizeForMatch(text: string | null | undefined): string {
  if (!text) {
    return ''
  }
  return text.toLowerCase().replace(/[\s\p{P}，。；：、“”‘’（）《》【】]+/gu, '')
}

function bestEvidenceOf(paper: JointReadingPaperItem | undefined): JointReadingEvidenceItem | null {
  if (!paper || paper.evidences.length === 0) {
    return null
  }
  const locatable = paper.evidences.find(
    (item) => item.pageNumber !== null && item.pageNumber !== undefined && Boolean(item.evidenceText?.trim()),
  )
  if (locatable) {
    return locatable
  }
  return paper.evidences.find((item) => item.pageNumber !== null && item.pageNumber !== undefined)
    ?? paper.evidences[0]
}

function defaultStatusOf(evidence: JointReadingEvidenceItem | null): {
  kind: 'matched' | 'fallback' | 'info'
  text: string
} | null {
  if (!evidence) {
    return null
  }
  if (evidence.pageNumber === null || evidence.pageNumber === undefined) {
    return { kind: 'info', text: '该证据未记录 PDF 页码，仅展示原文片段' }
  }
  if (!evidence.evidenceText?.trim()) {
    return { kind: 'info', text: `已定位到第 ${evidence.pageNumber} 页，该证据无原文文本，仅页码定位` }
  }
  return { kind: 'info', text: '正在原文中定位…' }
}

async function destroyAllPdfDocs(): Promise<void> {
  const entries = Object.entries(pdfDocs)
  for (const [key, doc] of entries) {
    delete pdfDocs[Number(key)]
    if (doc) {
      try {
        await doc.destroy()
      } catch {
        // 销毁旧的 PDF 文档失败不影响后续加载
      }
    }
  }
}

async function loadPaneDocument(paperId: number): Promise<void> {
  if (destroyed || pdfDocs[paperId]) {
    return
  }
  if (paneLoading[paperId]) {
    return
  }
  const paper = paperMap.value.get(paperId)
  if (!paper) {
    return
  }
  if (!paper.fileId) {
    paneError[paperId] = '该文献未关联可读取的文件'
    return
  }
  if (paper.fileType && paper.fileType.toUpperCase() !== 'PDF') {
    paneError[paperId] = `当前仅支持 PDF 联合阅读（该文献类型：${paper.fileType}）`
    return
  }
  paneLoading[paperId] = true
  paneError[paperId] = ''
  try {
    const buffer = await downloadPaperPdf(paper.fileId)
    const doc = await loadPdfDocument(buffer)
    if (destroyed) {
      await doc.destroy()
      return
    }
    pdfDocs[paperId] = doc
  } catch (error) {
    paneError[paperId] = resolveErrorMessage(error, 'PDF 加载失败，请稍后重试')
  } finally {
    paneLoading[paperId] = false
  }
}

function initPaneState(paperId: number): void {
  const paper = paperMap.value.get(paperId)
  if (!zoomByPaper[paperId]) {
    zoomByPaper[paperId] = 1
  }
  const evidence = bestEvidenceOf(paper)
  const evidencePage = evidence?.pageNumber ?? null
  if (!initialPageByPaper[paperId]) {
    initialPageByPaper[paperId] = evidencePage ?? pageByPaper[paperId] ?? 1
  }
  if (!pageByPaper[paperId]) {
    pageByPaper[paperId] = initialPageByPaper[paperId]
  }
  if (!evidenceDrawerOpen[paperId]) {
    evidenceDrawerOpen[paperId] = false
  }
  activeEvidenceByPaper[paperId] = evidence
  if (evidence) {
    evidenceStatusByPaper[paperId] = defaultStatusOf(evidence)
  }
}

async function openPane(paperId: number): Promise<void> {
  if (visiblePaperIds.value.includes(paperId)) {
    return
  }
  initPaneState(paperId)
  visiblePaperIds.value = [...visiblePaperIds.value, paperId]
  await nextTick()
  void loadPaneDocument(paperId)
}

async function handleTabClick(paperId: number): Promise<void> {
  if (visiblePaperIds.value.includes(paperId)) {
    return
  }
  if (visiblePaperIds.value.length < DEFAULT_VISIBLE_PANES) {
    await openPane(paperId)
    return
  }
  // 默认最多并列 3 篇；切换其余论文时替换最后一个并列栏，保留第一栏的起始论文
  const index = visiblePaperIds.value.length - 1
  const nextVisible = [...visiblePaperIds.value]
  nextVisible[index] = paperId
  visiblePaperIds.value = nextVisible
  initPaneState(paperId)
  // 被替换论文的当前页码已由其 pageChange 持续记录，重新打开时恢复
  const paper = paperMap.value.get(paperId)
  const evidence = activeEvidenceByPaper[paperId] ?? bestEvidenceOf(paper)
  initialPageByPaper[paperId] = pageByPaper[paperId] || evidence?.pageNumber || 1
  await nextTick()
  void loadPaneDocument(paperId)
}

function ensurePaperVisible(paperId: number): void {
  if (!paperMap.value.has(paperId)) {
    return
  }
  if (!visiblePaperIds.value.includes(paperId)) {
    void handleTabClick(paperId)
  } else {
    void loadPaneDocument(paperId)
  }
}

function setActiveEvidence(paperId: number, evidence: JointReadingEvidenceItem): void {
  const paper = paperMap.value.get(paperId)
  if (paper && !visiblePaperIds.value.includes(paperId)) {
    void handleTabClick(paperId)
  }
  activeEvidenceByPaper[paperId] = evidence
  evidenceStatusByPaper[paperId] = defaultStatusOf(evidence)
  if (evidence.pageNumber !== null && evidence.pageNumber !== undefined) {
    initialPageByPaper[paperId] = evidence.pageNumber
    pageByPaper[paperId] = evidence.pageNumber
  }
}

function evidenceFocusFor(paperId: number): PdfEvidenceFocus | null {
  const evidence = activeEvidenceByPaper[paperId]
  if (!evidence || evidence.pageNumber === null || evidence.pageNumber === undefined) {
    return null
  }
  if (!evidence.evidenceText?.trim()) {
    return null
  }
  return {
    pageNumber: evidence.pageNumber,
    text: evidence.evidenceText,
    token: `${paperId}-${evidence.evidenceId}`,
    sourceKind: evidence.sourceKind,
    nature: evidence.evidenceNature,
  }
}

function handlePanePageChange(paperId: number, page: number): void {
  pageByPaper[paperId] = page
}

function handlePaneEvidenceStatus(
  paperId: number,
  page: number,
  status: 'matched' | 'not-found',
  count: number,
): void {
  const evidence = activeEvidenceByPaper[paperId]
  if (!evidence || evidence.pageNumber !== page) {
    return
  }
  if (status === 'matched') {
    evidenceStatusByPaper[paperId] = {
      kind: 'matched',
      text: `已在第 ${page} 页定位并高亮相关原文（${count} 处）`,
    }
  } else {
    evidenceStatusByPaper[paperId] = {
      kind: 'fallback',
      text: `未能精确匹配文本层，已定位到第 ${page} 页，请对照原文证据人工核对（未伪造高亮）`,
    }
  }
}

function statusOf(paperId: number): { kind: 'matched' | 'fallback' | 'info'; text: string } | null {
  if (paneError[paperId]) {
    return {
      kind: 'fallback',
      text: `PDF 无法定位并高亮：${paneError[paperId]}；仅展示原文证据片段`,
    }
  }
  return evidenceStatusByPaper[paperId] ?? defaultStatusOf(activeEvidenceByPaper[paperId])
}

function pageCountOf(paperId: number): number {
  const doc = pdfDocs[paperId]
  if (doc && typeof doc.numPages === 'number') {
    return doc.numPages
  }
  return paperMap.value.get(paperId)?.pageCount ?? 0
}

function zoomIn(paperId: number): void {
  const current = zoomByPaper[paperId] ?? 1
  zoomByPaper[paperId] = Math.min(Number((current + ZOOM_STEP).toFixed(2)), MAX_ZOOM)
}

function zoomOut(paperId: number): void {
  const current = zoomByPaper[paperId] ?? 1
  zoomByPaper[paperId] = Math.max(Number((current - ZOOM_STEP).toFixed(2)), MIN_ZOOM)
}

function resetZoom(paperId: number): void {
  zoomByPaper[paperId] = 1
}

function retryPane(paperId: number): void {
  paneError[paperId] = ''
  delete pdfDocs[paperId]
  void loadPaneDocument(paperId)
}

function toggleEvidenceDrawer(paperId: number): void {
  evidenceDrawerOpen[paperId] = !evidenceDrawerOpen[paperId]
}

async function loadJointReading(): Promise<void> {
  const project = projectId.value
  const paper = sourcePaperId.value
  loading.value = true
  errorMessage.value = ''
  await destroyAllPdfDocs()
  visiblePaperIds.value = []
  data.value = null
  relationData.value = null
  try {
    const queryPaperIds = String(route.query.papers ?? '')
      .split(',')
      .map((item) => Number(item.trim()))
      .filter((item) => Number.isFinite(item) && item > 0)
    if (relationMode.value) {
      if (!project || !paper) {
        errorMessage.value = '缺少项目或核心论文参数，请返回关联入口重新进入联合阅读'
        return
      }
      const relatedIds = queryPaperIds.filter((id) => id !== paper)
      const mainlineNodeFilter = readPositiveNumber(route.query.mainlineNodeId)
      const result = await fetchResearchRelationJointReading(
        project,
        paper,
        relatedIds,
        mainlineNodeFilter ?? undefined,
      )
      if (destroyed) {
        return
      }
      relationData.value = result
      data.value = adaptRelationReading(result)
      const orderedIds = result.papers.map((item) => item.paperId)
      visiblePaperIds.value = orderedIds.slice(0, DEFAULT_VISIBLE_PANES)
      for (const id of visiblePaperIds.value) {
        initPaneState(id)
      }
      await nextTick()
      for (const id of visiblePaperIds.value) {
        void loadPaneDocument(id)
      }
      return
    }
    const node = nodeId.value
    if (!project || !paper || !node) {
      errorMessage.value = '缺少项目、论文或知识节点参数，请返回图谱重新进入联合阅读'
      return
    }
    const selectedIds = queryPaperIds.length > 0 ? queryPaperIds : [paper]
    if (!selectedIds.includes(paper)) {
      selectedIds.unshift(paper)
    }
    const result = await fetchJointReading(project, paper, node, selectedIds)
    if (destroyed) {
      return
    }
    data.value = result
    const orderedIds = selectedIds.filter((id) => result.papers.some((item) => item.paperId === id))
    for (const item of result.papers) {
      if (!orderedIds.includes(item.paperId)) {
        orderedIds.push(item.paperId)
      }
    }
    visiblePaperIds.value = orderedIds.slice(0, DEFAULT_VISIBLE_PANES)
    for (const id of visiblePaperIds.value) {
      initPaneState(id)
    }
    await nextTick()
    for (const id of visiblePaperIds.value) {
      void loadPaneDocument(id)
    }
  } catch (error) {
    errorMessage.value = resolveErrorMessage(error, '联合阅读数据加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

// ------------------------------------------------------------------ AI 对照分析

async function loadAnalysis(): Promise<void> {
  const project = projectId.value
  const paper = sourcePaperId.value
  const node = nodeId.value
  if (relationMode.value || !project || !paper || !node) {
    return
  }
  if (papers.value.length < 2) {
    analysisError.value = '至少选择两篇论文才能生成对照分析'
    return
  }
  analysisLoading.value = true
  analysisError.value = ''
  try {
    const result = await requestCrossPaperCompareAnalysis(project, {
      paperId: paper,
      nodeId: node,
      paperIds: papers.value.map((item) => item.paperId),
    })
    if (destroyed) {
      return
    }
    analysis.value = result
    analysisRequested.value = true
  } catch (error) {
    analysisError.value = resolveErrorMessage(error, '对照分析生成失败，请稍后重试')
  } finally {
    analysisLoading.value = false
  }
}

function toggleAnalysis(): void {
  if (relationMode.value) {
    return
  }
  analysisOpen.value = !analysisOpen.value
  if (analysisOpen.value && !analysisRequested.value && !analysisLoading.value) {
    void loadAnalysis()
  }
}

function focusCompareRef(ref: CompareEvidenceRef): void {
  const paper = paperMap.value.get(ref.paperId)
  ensurePaperVisible(ref.paperId)
  if (!paper) {
    return
  }
  const normalizedQuote = normalizeForMatch(ref.quote)
  let matched = paper.evidences.find((item) => {
    if (ref.pageNumber !== null && ref.pageNumber !== undefined && item.pageNumber !== ref.pageNumber) {
      return false
    }
    return normalizeForMatch(item.evidenceText).includes(normalizedQuote)
  })
  if (!matched && ref.pageNumber !== null && ref.pageNumber !== undefined) {
    matched = paper.evidences.find((item) => item.pageNumber === ref.pageNumber)
  }
  if (matched) {
    setActiveEvidence(ref.paperId, matched)
    return
  }
  // 对照分析引用片段未直接对应到证据条目时，按页码与引用片段生成临时定位
  const fallbackEvidence: JointReadingEvidenceItem = {
    evidenceId: -Date.now(),
    nodeId: null,
    nodeTitle: paper.matchTypeLabel ? `对照分析引用 · ${paper.matchTypeLabel}` : '对照分析引用',
    nodeKnowledgeType: null,
    matchType: paper.matchType,
    matchTypeLabel: paper.matchTypeLabel,
    evidenceNature: 'DIRECT',
    sourceKind: 'COMPARE_REF',
    chunkId: null,
    pageNumber: ref.pageNumber,
    section: null,
    evidenceText: ref.quote,
    reasoning: null,
    needsConfirmation: false,
  }
  setActiveEvidence(ref.paperId, fallbackEvidence)
}

// ------------------------------------------------------------------ 返回与生命周期

function goBackToGraph(): void {
  const project = projectId.value
  const paper = sourcePaperId.value
  if (!project || !paper) {
    void router.push({ name: 'knowledge-graph' })
    return
  }
  if (fromGlobal.value) {
    void router.push({
      name: 'knowledge-graph',
      query: { projectId: String(project), paperId: String(paper) },
    })
    return
  }
  void router.push({
    name: 'project-graph',
    params: { id: String(project) },
    query: { paperId: String(paper) },
  })
}

onMounted(() => {
  void loadJointReading()
})

onBeforeUnmount(() => {
  destroyed = true
  void destroyAllPdfDocs()
})

watch(
  () => [
    route.query.projectId,
    route.query.paperId,
    route.query.nodeId,
    route.query.papers,
    route.query.mode,
    route.query.mainlineNodeId,
  ],
  () => {
    void loadJointReading()
  },
)
</script>

<template>
  <section class="joint-page">
    <header class="joint-topbar">
      <div class="topbar-left">
        <button
          type="button"
          class="back-button"
          title="返回单篇论文图谱"
          aria-label="返回单篇论文图谱"
          @click="goBackToGraph"
        >
          <span class="back-button-icon" aria-hidden="true">
            <svg viewBox="0 0 16 16" fill="none">
              <path
                d="M9.75 3.5 5.25 8l4.5 4.5"
                stroke="currentColor"
                stroke-width="1.6"
                stroke-linecap="round"
                stroke-linejoin="round"
              />
            </svg>
          </span>
          <span class="back-button-text">返回图谱</span>
        </button>
        <div class="title-block">
          <h1 class="joint-title" :title="data?.canonicalName || ''">
            {{ data?.canonicalName || '多篇论文联合阅读' }}
          </h1>
          <p class="joint-meta">
            <span v-if="data?.nodeTitle">当前节点：{{ data.nodeTitle }}</span>
            <span v-if="data?.familyName">所属体系：{{ data.familyName }}</span>
            <span v-if="data?.entityLevel === 'FAMILY'">共同知识体系</span>
            <span v-if="papers.length">{{ papers.length }} 篇论文</span>
          </p>
        </div>
      </div>
      <div class="topbar-actions">
        <button
          v-if="!relationMode"
          type="button"
          class="analysis-toggle"
          :class="{ 'is-active': analysisOpen }"
          :disabled="loading || Boolean(errorMessage) || papers.length < 2"
          title="仅基于已定位的原文证据归纳共同点、差异与各论文使用方式"
          @click="toggleAnalysis"
        >
          {{ analysisOpen ? '收起对照分析' : 'AI 对照分析' }}
        </button>
        <span v-else class="relation-mode-tag">读取已保存研究关系 · 不重新调用 AI</span>
      </div>
    </header>

    <div v-if="loading" class="joint-state">
      <p class="state-title">正在加载联合阅读内容…</p>
      <p class="state-desc">
        {{
          relationMode
            ? '正在读取已保存的研究关系、双方对应内容与原文证据'
            : '正在获取各论文中当前知识的相关原文证据与 PDF 文件'
        }}
      </p>
    </div>

    <div v-else-if="errorMessage" class="joint-state">
      <ErrorState :message="errorMessage" @retry="loadJointReading" />
      <button type="button" class="state-back" @click="goBackToGraph">返回图谱</button>
    </div>

    <div v-else class="joint-body">
      <div class="reader-area">
        <div class="panes" :class="`is-count-${visiblePaperIds.length}`">
          <section v-for="paperId in visiblePaperIds" :key="paperId" class="pdf-pane">
            <header class="pane-header">
              <div class="pane-title-wrap">
                <h2 class="pane-title" :title="paperTitle(paperId)">{{ paperTitle(paperId) }}</h2>
                <p class="pane-sub">
                  <span v-if="paperMap.get(paperId)?.matchTypeLabel" class="pane-tag">
                    {{ paperMap.get(paperId)?.matchTypeLabel }}
                  </span>
                  <span>第 {{ pageByPaper[paperId] || 1 }} / {{ pageCountOf(paperId) || '?' }} 页</span>
                  <span>证据 {{ paperMap.get(paperId)?.evidences.length ?? 0 }} 处</span>
                </p>
              </div>
              <div class="pane-tools">
                <button
                  type="button"
                  class="pane-tool-btn"
                  :class="{ 'is-active': evidenceDrawerOpen[paperId] }"
                  @click="toggleEvidenceDrawer(paperId)"
                >
                  原文证据
                </button>
                <button type="button" class="pane-tool-btn" title="缩小" @click="zoomOut(paperId)">−</button>
                <span class="zoom-value">{{ Math.round((zoomByPaper[paperId] ?? 1) * 100) }}%</span>
                <button type="button" class="pane-tool-btn" title="放大" @click="zoomIn(paperId)">＋</button>
                <button type="button" class="pane-tool-btn" title="恢复默认缩放" @click="resetZoom(paperId)">适配</button>
              </div>
            </header>

            <div v-if="statusOf(paperId)" class="evidence-strip">
              <span v-if="activeEvidenceByPaper[paperId]" class="strip-page">
                第 {{ activeEvidenceByPaper[paperId]?.pageNumber ?? '?' }} 页
                <template v-if="activeEvidenceByPaper[paperId]?.nodeTitle">
                  · {{ activeEvidenceByPaper[paperId]?.nodeTitle }}
                </template>
              </span>
              <span class="strip-status" :class="`is-${statusOf(paperId)?.kind}`">
                {{ statusOf(paperId)?.text }}
              </span>
            </div>

            <div class="pane-body">
              <div v-if="paneLoading[paperId]" class="pane-state">
                <p>正在加载 PDF…</p>
              </div>
              <div v-else-if="paneError[paperId]" class="pane-state is-error">
                <p>{{ paneError[paperId] }}</p>
                <button type="button" class="state-action" @click="retryPane(paperId)">重试</button>
              </div>
              <PdfFlowView
                v-else-if="pdfDocs[paperId]"
                :doc="pdfDocs[paperId]!"
                :paper-id="paperId"
                :project-id="projectId ?? 0"
                :zoom="zoomByPaper[paperId] ?? 1"
                :initial-page="initialPageByPaper[paperId] ?? 1"
                :evidence-focus="evidenceFocusFor(paperId)"
                @page-change="(page: number) => handlePanePageChange(paperId, page)"
                @evidence-status="
                  (page: number, status: 'matched' | 'not-found', count: number) =>
                    handlePaneEvidenceStatus(paperId, page, status, count)
                "
              />
              <div v-else class="pane-state">
                <p>尚未加载 PDF</p>
              </div>

              <aside v-if="evidenceDrawerOpen[paperId]" class="evidence-drawer">
                <div class="drawer-head">
                  <span>{{ relationMode ? '研究关系对应的原文证据' : '当前节点的原文证据' }}</span>
                  <button type="button" class="drawer-close" @click="evidenceDrawerOpen[paperId] = false">
                    关闭
                  </button>
                </div>
                <div class="drawer-body">
                  <button
                    v-for="evidence in paperMap.get(paperId)?.evidences ?? []"
                    :key="evidence.evidenceId"
                    type="button"
                    class="evidence-item"
                    :class="{ 'is-active': activeEvidenceByPaper[paperId]?.evidenceId === evidence.evidenceId }"
                    @click="setActiveEvidence(paperId, evidence)"
                  >
                    <span class="evidence-item-head">
                      <span class="evidence-page">
                        第 {{ evidence.pageNumber ?? '?' }} 页
                      </span>
                      <span v-if="evidence.nodeTitle" class="evidence-node">{{ evidence.nodeTitle }}</span>
                      <span v-if="evidence.matchTypeLabel" class="evidence-match">
                        {{ evidence.matchTypeLabel }}
                      </span>
                    </span>
                    <span class="evidence-text">
                      {{ evidence.evidenceText || '（该证据无原文文本）' }}
                    </span>
                  </button>
                  <p v-if="(paperMap.get(paperId)?.evidences.length ?? 0) === 0" class="drawer-empty">
                    {{
                      relationMode
                        ? '该论文暂无已保存研究关系对应的原文证据。'
                        : '该论文中暂未定位到当前知识的相关原文证据。'
                    }}
                  </p>
                </div>
              </aside>
            </div>
          </section>
        </div>
      </div>

      <aside v-if="relationMode && relationData" class="analysis-panel relation-panel">
        <div class="analysis-head">
          <div>
            <h3>研究关系与双方证据</h3>
            <p>仅读取已保存的研究关系结果；关系说明与双方原文证据对应，待确认关系不代表已确认结论</p>
          </div>
          <div class="analysis-head-actions">
            <span class="relation-count">{{ relationData.relations.length }} 条</span>
          </div>
        </div>
        <div class="analysis-body">
          <article
            v-for="relation in relationData.relations"
            :key="relation.id"
            class="relation-card"
          >
            <div class="relation-card-head">
              <strong>{{ relation.relationLabel }}</strong>
              <span class="relation-badge">{{ relationConfidenceLabel(relation.confidence) }}</span>
              <span
                class="relation-badge"
                :class="relation.confirmStatus === 'CONFIRMED' ? 'is-confirmed' : 'is-pending'"
              >
                {{ relationConfirmLabel(relation.confirmStatus) }}
              </span>
            </div>
            <p v-if="relation.mainlineNodeTitle" class="relation-line">
              <span>方法节点：</span>{{ relation.mainlineNodeTitle }}
            </p>
            <p v-if="relation.coreObject" class="relation-line">
              <span>核心论文侧：</span>{{ relation.coreObject }}
            </p>
            <p v-if="relation.relatedObject" class="relation-line">
              <span>关联论文侧：</span>{{ relation.relatedObject }}
            </p>
            <p class="relation-explanation">{{ relation.explanation || '暂无关系说明。' }}</p>

            <div class="relation-evidence">
              <div class="relation-evidence-head">
                <span>核心论文原文证据</span>
                <span class="relation-page">
                  {{ relation.corePage ? `第 ${relation.corePage} 页` : '未记录页码' }}
                </span>
                <button
                  type="button"
                  class="relation-locate"
                  :disabled="!relation.corePage && !relation.coreEvidence"
                  @click="focusRelationEvidence(relation, 'core')"
                >
                  定位 / 查看
                </button>
              </div>
              <p class="relation-evidence-text">
                {{ relation.coreEvidence || '缺少可展示的原文证据。' }}
              </p>
            </div>

            <div class="relation-evidence">
              <div class="relation-evidence-head">
                <span>关联论文原文证据</span>
                <span class="relation-page">
                  {{ relation.relatedPage ? `第 ${relation.relatedPage} 页` : '未记录页码' }}
                </span>
                <button
                  type="button"
                  class="relation-locate"
                  :disabled="!relation.relatedPage && !relation.relatedEvidence"
                  @click="focusRelationEvidence(relation, 'related')"
                >
                  定位 / 查看
                </button>
              </div>
              <p class="relation-evidence-text">
                {{ relation.relatedEvidence || '缺少可展示的原文证据。' }}
              </p>
            </div>
          </article>
        </div>
      </aside>

      <aside v-if="analysisOpen" class="analysis-panel">
        <div class="analysis-head">
          <div>
            <h3>AI 对照分析</h3>
            <p>仅基于已定位原文证据，不推断论文间继承或因果关系</p>
          </div>
          <div class="analysis-head-actions">
            <button
              type="button"
              class="analysis-refresh"
              :disabled="analysisLoading"
              @click="loadAnalysis"
            >
              {{ analysisLoading ? '生成中…' : '重新生成' }}
            </button>
            <button type="button" class="analysis-close" @click="analysisOpen = false">收起</button>
          </div>
        </div>
        <div class="analysis-body">
          <div v-if="analysisLoading" class="analysis-state">
            <p>正在结合各论文原文证据生成对照分析…</p>
            <p class="analysis-hint">该过程可能需要一些时间，不影响左侧 PDF 阅读</p>
          </div>
          <div v-else-if="analysisError" class="analysis-state is-error">
            <p>{{ analysisError }}</p>
            <button type="button" class="state-action" @click="loadAnalysis">重试</button>
          </div>
          <template v-else-if="analysis">
            <p v-if="analysis.note" class="analysis-note">{{ analysis.note }}</p>

            <section v-if="analysis.papers.length" class="analysis-section">
              <h4>各论文使用方式</h4>
              <article v-for="item in analysis.papers" :key="item.paperId" class="usage-item">
                <button type="button" class="usage-title" @click="ensurePaperVisible(item.paperId)">
                  {{ item.title }}
                </button>
                <p class="usage-text">{{ item.usage }}</p>
              </article>
            </section>

            <section v-if="analysis.commonalities.length" class="analysis-section">
              <h4>共同点</h4>
              <article v-for="(point, index) in analysis.commonalities" :key="`c-${index}`" class="point">
                <p class="point-text">{{ point.text }}</p>
                <div class="point-refs">
                  <button
                    v-for="(ref, refIndex) in point.evidenceRefs"
                    :key="`c-${index}-${refIndex}`"
                    type="button"
                    class="ref-chip"
                    :title="ref.quote"
                    @click="focusCompareRef(ref)"
                  >
                    {{ paperTitle(ref.paperId) }} · 第 {{ ref.pageNumber ?? '?' }} 页
                  </button>
                </div>
              </article>
            </section>

            <section v-if="analysis.differences.length" class="analysis-section">
              <h4>差异点</h4>
              <article v-for="(point, index) in analysis.differences" :key="`d-${index}`" class="point">
                <p class="point-text">{{ point.text }}</p>
                <div class="point-refs">
                  <button
                    v-for="(ref, refIndex) in point.evidenceRefs"
                    :key="`d-${index}-${refIndex}`"
                    type="button"
                    class="ref-chip"
                    :title="ref.quote"
                    @click="focusCompareRef(ref)"
                  >
                    {{ paperTitle(ref.paperId) }} · 第 {{ ref.pageNumber ?? '?' }} 页
                  </button>
                </div>
              </article>
            </section>

            <p
              v-if="!analysis.papers.length && !analysis.commonalities.length && !analysis.differences.length"
              class="analysis-empty"
            >
              暂无可核验到原文证据的对照结论，请直接对照左侧 PDF 原文阅读。
            </p>
          </template>
          <div v-else class="analysis-state">
            <p>点击右上角「重新生成」获取对照分析。</p>
          </div>
        </div>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.joint-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background-color: var(--color-bg-page);
}

.joint-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  flex-shrink: 0;
  padding: 10px var(--space-5);
  background-color: #fff;
  border-bottom: 1px solid var(--color-border);
}

.topbar-left {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  min-width: 0;
}

.back-button {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex-shrink: 0;
  height: 32px;
  padding: 0 13px 0 8px;
  font-family: inherit;
  font-size: 13px;
  font-weight: 500;
  line-height: 1;
  color: var(--color-text-secondary);
  white-space: nowrap;
  cursor: pointer;
  user-select: none;
  background-color: #fff;
  border: 1px solid var(--color-border);
  border-radius: 999px;
  box-shadow: var(--shadow-xs);
  transition:
    color 0.16s ease,
    background-color 0.16s ease,
    border-color 0.16s ease,
    box-shadow 0.16s ease,
    transform 0.12s ease;
}

.back-button-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  color: var(--color-secondary);
  background-color: var(--color-primary-soft);
  border-radius: 50%;
  transition:
    color 0.16s ease,
    background-color 0.16s ease;
}

.back-button-icon svg {
  width: 13px;
  height: 13px;
  transition: transform 0.16s ease;
}

.back-button:hover {
  color: var(--color-secondary);
  background-color: var(--color-bg-surface);
  border-color: var(--color-primary-light-5);
  box-shadow: var(--shadow-sm);
}

.back-button:hover .back-button-icon {
  color: var(--color-secondary);
  background-color: var(--color-primary-soft);
}

.back-button:hover .back-button-icon svg {
  transform: translateX(-1.5px);
}

.back-button:active {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
  box-shadow: none;
  transform: translateY(0.5px);
}

.back-button:focus-visible {
  outline: 2px solid rgba(113, 142, 175, 0.35);
  outline-offset: 2px;
}

.title-block {
  min-width: 0;
}

.joint-title {
  margin: 0;
  overflow: hidden;
  font-size: 16px;
  font-weight: 600;
  line-height: 1.35;
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.joint-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin: 3px 0 0;
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.topbar-actions {
  flex-shrink: 0;
}

.analysis-toggle {
  padding: 6px 14px;
  font-family: inherit;
  font-size: 12px;
  font-weight: 500;
  color: var(--color-ai-text);
  cursor: pointer;
  background-color: var(--color-ai-soft);
  border: 1px solid var(--color-ai-border);
  border-radius: 999px;
  transition: all 0.15s ease;
}

.analysis-toggle:hover:not(:disabled),
.analysis-toggle.is-active {
  color: #ffffff;
  background-color: var(--color-ai);
  border-color: var(--color-ai);
}

.analysis-toggle:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.joint-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  flex: 1;
  gap: var(--space-3);
  padding: var(--space-7);
  color: var(--color-text-secondary);
}

.state-title {
  margin: 0;
  font-size: 15px;
  font-weight: 500;
  color: var(--color-text-primary);
}

.state-desc {
  margin: 0;
  font-size: 12px;
  color: var(--color-text-tertiary);
}

.state-back,
.state-action {
  padding: 5px 14px;
  font-family: inherit;
  font-size: 12px;
  color: var(--color-secondary);
  cursor: pointer;
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-5);
  border-radius: 999px;
}

.joint-body {
  display: flex;
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.reader-area {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
}

.panes {
  display: grid;
  flex: 1;
  min-height: 0;
  gap: 1px;
  background-color: var(--color-border);
}

.panes.is-count-1 {
  grid-template-columns: minmax(0, 1fr);
}

.panes.is-count-2 {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.panes.is-count-3 {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.pdf-pane {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  background-color: #fff;
}

.pane-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  flex-shrink: 0;
  padding: 8px 10px;
  background-color: #fff;
  border-bottom: 1px solid var(--color-border);
}

.pane-title-wrap {
  min-width: 0;
}

.pane-title {
  margin: 0;
  overflow: hidden;
  font-size: 12.5px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--color-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pane-sub {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin: 3px 0 0;
  font-size: 10.5px;
  color: var(--color-text-tertiary);
}

.pane-tag {
  padding: 1px 6px;
  color: var(--color-secondary);
  background-color: var(--color-primary-soft);
  border-radius: 999px;
}

.pane-tools {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.pane-tool-btn {
  padding: 2px 6px;
  font-family: inherit;
  font-size: 11px;
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: #fff;
  border: 1px solid var(--color-border);
  border-radius: 6px;
  white-space: nowrap;
}

.pane-tool-btn:hover,
.pane-tool-btn.is-active {
  color: var(--color-secondary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.zoom-value {
  min-width: 34px;
  font-size: 10.5px;
  text-align: center;
  color: var(--color-text-tertiary);
}

.evidence-strip {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  flex-shrink: 0;
  padding: 5px 10px;
  font-size: 11px;
  background-color: var(--color-finding-soft);
  border-bottom: 1px solid var(--color-warning-border);
}

.strip-page {
  max-width: 55%;
  overflow: hidden;
  color: var(--color-warning);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.strip-status.is-matched {
  color: var(--color-success);
}

.strip-status.is-fallback {
  color: var(--color-warning);
}

.strip-status.is-info {
  color: var(--color-text-tertiary);
}

.pane-body {
  position: relative;
  display: flex;
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.pane-state {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: var(--space-5);
  font-size: 12px;
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-page);
  text-align: center;
}

.pane-state.is-error {
  color: var(--color-danger);
}

.evidence-drawer {
  position: absolute;
  top: 0;
  right: 0;
  bottom: 0;
  z-index: 4;
  display: flex;
  flex-direction: column;
  width: min(320px, 86%);
  background-color: #fff;
  border-left: 1px solid var(--color-border);
  box-shadow: -8px 0 20px rgba(31, 41, 55, 0.08);
}

.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
  padding: 8px 10px;
  font-size: 12px;
  font-weight: 600;
  color: var(--color-text-primary);
  border-bottom: 1px solid var(--color-border);
}

.drawer-close {
  padding: 2px 6px;
  font-family: inherit;
  font-size: 11px;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background: transparent;
  border: none;
}

.drawer-close:hover {
  color: var(--color-text-primary);
}

.drawer-body {
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1;
  padding: 8px;
  overflow-y: auto;
}

.evidence-item {
  display: flex;
  flex-direction: column;
  gap: 5px;
  width: 100%;
  padding: 8px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition: all 0.15s ease;
}

.evidence-item:hover {
  border-color: var(--color-border-strong);
}

.evidence-item.is-active {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary);
}

.evidence-item-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 10.5px;
  color: var(--color-text-tertiary);
}

.evidence-page {
  color: var(--color-warning);
}

.evidence-node {
  color: var(--color-text-secondary);
}

.evidence-match {
  color: var(--color-secondary);
}

.evidence-text {
  font-size: 11.5px;
  line-height: 1.65;
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

.drawer-empty {
  margin: 12px 0;
  font-size: 12px;
  color: var(--color-text-tertiary);
  text-align: center;
}

.analysis-panel {
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  width: 340px;
  min-height: 0;
  background-color: var(--color-ai-soft);
  border-left: 1px solid var(--color-ai-border);
}

.analysis-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  flex-shrink: 0;
  padding: 12px 14px;
  border-bottom: 1px solid var(--color-border);
}

.analysis-head h3 {
  margin: 0 0 3px;
  font-size: 13px;
  font-weight: 600;
  color: var(--color-text-primary);
}

.analysis-head p {
  margin: 0;
  font-size: 10.5px;
  line-height: 1.5;
  color: var(--color-text-tertiary);
}

.analysis-head-actions {
  display: flex;
  gap: 6px;
  flex-shrink: 0;
}

.analysis-refresh,
.analysis-close {
  padding: 3px 8px;
  font-family: inherit;
  font-size: 11px;
  cursor: pointer;
  background-color: #fff;
  border: 1px solid var(--color-border);
  border-radius: 6px;
  color: var(--color-text-secondary);
}

.analysis-refresh:hover:not(:disabled) {
  color: var(--color-ai-text);
  border-color: var(--color-ai-border);
  background-color: var(--color-bg-surface);
}

.analysis-refresh:disabled {
  cursor: wait;
  opacity: 0.6;
}

.analysis-body {
  flex: 1;
  padding: 12px 14px 20px;
  overflow-y: auto;
}

.analysis-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 20px 8px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-secondary);
  text-align: center;
}

.analysis-state.is-error {
  color: var(--color-danger);
}

.analysis-hint {
  margin: 0;
  font-size: 11px;
  color: var(--color-text-tertiary);
}

.analysis-note {
  margin: 0 0 12px;
  padding: 8px 10px;
  font-size: 11.5px;
  line-height: 1.6;
  color: var(--color-warning);
  background-color: var(--color-warning-soft);
  border: 1px solid var(--color-warning-border);
  border-radius: var(--radius-md);
}

.analysis-section {
  margin-bottom: 16px;
}

.analysis-section h4 {
  margin: 0 0 8px;
  font-size: 12px;
  font-weight: 600;
  color: var(--color-text-primary);
}

.usage-item {
  margin-bottom: 10px;
  padding: 8px 10px;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-ai-border);
  border-radius: var(--radius-md);
}

.usage-title {
  display: block;
  width: 100%;
  padding: 0;
  overflow: hidden;
  font-family: inherit;
  font-size: 11.5px;
  font-weight: 500;
  text-align: left;
  color: var(--color-ai-text);
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  background: transparent;
  border: none;
}

.usage-title:hover {
  text-decoration: underline;
}

.usage-text {
  margin: 5px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--color-text-primary);
}

.point {
  margin-bottom: 10px;
  padding: 8px 10px;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-ai-border);
  border-radius: var(--radius-md);
}

.point-text {
  margin: 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--color-text-primary);
}

.point-refs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 7px;
}

.ref-chip {
  max-width: 100%;
  padding: 2px 7px;
  overflow: hidden;
  font-family: inherit;
  font-size: 10.5px;
  color: var(--color-ai-text);
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-ai-border);
  border-radius: 999px;
}

.ref-chip:hover {
  background-color: var(--color-ai-soft);
}

.analysis-empty {
  margin: 12px 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-tertiary);
  text-align: center;
}

.relation-mode-tag {
  display: inline-flex;
  align-items: center;
  padding: 5px 12px;
  font-size: 11px;
  color: var(--color-ai-text);
  white-space: nowrap;
  background-color: var(--color-ai-soft);
  border: 1px solid var(--color-ai-border);
  border-radius: 999px;
}

.relation-panel {
  width: 360px;
}

.relation-count {
  font-size: 11px;
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.relation-card {
  display: flex;
  flex-direction: column;
  gap: 7px;
  margin-bottom: 12px;
  padding: 10px;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: 8px;
}

.relation-card-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--color-text-primary);
}

.relation-badge {
  padding: 1px 6px;
  font-size: 10.5px;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: 999px;
}

.relation-badge.is-confirmed {
  color: var(--color-success);
  background-color: var(--color-success-soft);
  border-color: #bcd9c9;
}

.relation-badge.is-pending {
  color: var(--color-warning);
  background-color: var(--color-warning-soft);
  border-color: var(--color-warning-border);
}

.relation-line {
  margin: 0;
  font-size: 11.5px;
  line-height: 1.55;
  color: var(--color-text-primary);
}

.relation-line span {
  font-weight: 600;
  color: var(--color-text-secondary);
}

.relation-explanation {
  margin: 0;
  font-size: 11.5px;
  line-height: 1.65;
  color: var(--color-text-secondary);
}

.relation-evidence {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 8px;
  background-color: var(--color-bg-page);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.relation-evidence-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  font-weight: 600;
  color: var(--color-text-secondary);
}

.relation-page {
  font-weight: 400;
  color: var(--color-text-tertiary);
}

.relation-locate {
  margin-left: auto;
  padding: 2px 7px;
  font-family: inherit;
  font-size: 10.5px;
  color: var(--color-secondary);
  cursor: pointer;
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-5);
  border-radius: var(--radius-sm);
}

.relation-locate:hover:not(:disabled) {
  color: #ffffff;
  background-color: var(--color-primary);
  border-color: var(--color-primary);
}

.relation-locate:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.relation-evidence-text {
  margin: 0;
  font-size: 11.5px;
  line-height: 1.6;
  color: var(--color-text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

@media (max-width: 1180px) {
  .analysis-panel {
    width: 300px;
  }

  .relation-panel {
    width: 320px;
  }
}
</style>
