<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, shallowReactive, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { PDFDocumentProxy } from 'pdfjs-dist'
import { downloadPaperPdf } from '@/api/paper'
import { fetchJointReading, requestCrossPaperCompareAnalysis } from '@/api/crossPaper'
import { isApiError } from '@/request/error'
import type { PdfEvidenceFocus } from '@/types/annotation'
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

const loading = ref(true)
const errorMessage = ref('')
const data = ref<JointReadingData | null>(null)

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
  const node = nodeId.value
  if (!project || !paper || !node) {
    loading.value = false
    errorMessage.value = '缺少项目、论文或知识节点参数，请返回图谱重新进入联合阅读'
    return
  }
  loading.value = true
  errorMessage.value = ''
  await destroyAllPdfDocs()
  visiblePaperIds.value = []
  try {
    const queryPaperIds = String(route.query.papers ?? '')
      .split(',')
      .map((item) => Number(item.trim()))
      .filter((item) => Number.isFinite(item) && item > 0)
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
  if (!project || !paper || !node) {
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
  () => [route.query.projectId, route.query.paperId, route.query.nodeId, route.query.papers],
  () => {
    void loadJointReading()
  },
)
</script>

<template>
  <section class="joint-page">
    <header class="joint-topbar">
      <div class="topbar-left">
        <button type="button" class="back-button" title="返回单篇论文图谱" @click="goBackToGraph">
          ← 返回图谱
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
          type="button"
          class="analysis-toggle"
          :class="{ 'is-active': analysisOpen }"
          :disabled="loading || Boolean(errorMessage) || papers.length < 2"
          title="仅基于已定位的原文证据归纳共同点、差异与各论文使用方式"
          @click="toggleAnalysis"
        >
          {{ analysisOpen ? '收起对照分析' : 'AI 对照分析' }}
        </button>
      </div>
    </header>

    <div v-if="loading" class="joint-state">
      <p class="state-title">正在加载联合阅读内容…</p>
      <p class="state-desc">正在获取各论文中当前知识的相关原文证据与 PDF 文件</p>
    </div>

    <div v-else-if="errorMessage" class="joint-state">
      <ErrorState :message="errorMessage" @retry="loadJointReading" />
      <button type="button" class="state-back" @click="goBackToGraph">返回图谱</button>
    </div>

    <div v-else class="joint-body">
      <div class="reader-area">
        <nav class="paper-tabs" aria-label="已选论文切换">
          <button
            v-for="paper in papers"
            :key="paper.paperId"
            type="button"
            class="paper-tab"
            :class="{ 'is-visible': visiblePaperIds.includes(paper.paperId) }"
            :title="paper.title"
            @click="handleTabClick(paper.paperId)"
          >
            <span class="tab-dot"></span>
            <span class="tab-title">{{ paper.title }}</span>
            <span v-if="paper.relevanceScore > 0" class="tab-score">{{ paper.relevanceScore }}</span>
          </button>
          <span v-if="papers.length > 3" class="tabs-hint">
            默认并列展示 3 篇，点击其他标签切换
          </span>
        </nav>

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
                  <span>当前节点的原文证据</span>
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
                    该论文中暂未定位到当前知识的相关原文证据。
                  </p>
                </div>
              </aside>
            </div>
          </section>
        </div>
      </div>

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
  background-color: #f5f6f4;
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
  flex-shrink: 0;
  padding: 5px 12px;
  font-family: inherit;
  font-size: 12px;
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: #fff;
  border: 1px solid var(--color-border);
  border-radius: 999px;
  transition: all 0.15s ease;
}

.back-button:hover {
  color: var(--color-primary);
  border-color: #b9d8c6;
  background-color: #f4faf6;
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
  color: #3d6b52;
  cursor: pointer;
  background-color: #eef6f1;
  border: 1px solid #b9d8c6;
  border-radius: 999px;
  transition: all 0.15s ease;
}

.analysis-toggle:hover:not(:disabled),
.analysis-toggle.is-active {
  color: #fff;
  background-color: #3f8f6b;
  border-color: #3f8f6b;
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
  color: #3d6b52;
  cursor: pointer;
  background-color: #eef6f1;
  border: 1px solid #b9d8c6;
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

.paper-tabs {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  padding: 7px var(--space-4);
  overflow-x: auto;
  background-color: #fbfbf9;
  border-bottom: 1px solid var(--color-border);
}

.paper-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 260px;
  padding: 4px 10px;
  font-family: inherit;
  font-size: 12px;
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: #fff;
  border: 1px solid var(--color-border);
  border-radius: 999px;
  transition: all 0.15s ease;
  flex-shrink: 0;
}

.paper-tab:hover {
  border-color: #b9d8c6;
}

.paper-tab.is-visible {
  color: #2f5d45;
  background-color: #eef6f1;
  border-color: #a9cfb8;
}

.tab-dot {
  width: 6px;
  height: 6px;
  flex-shrink: 0;
  background-color: #c3c8ce;
  border-radius: 50%;
}

.paper-tab.is-visible .tab-dot {
  background-color: #3f8f6b;
}

.tab-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tab-score {
  flex-shrink: 0;
  font-size: 10px;
  color: #6b8a79;
}

.tabs-hint {
  flex-shrink: 0;
  font-size: 11px;
  color: var(--color-text-tertiary);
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
  color: #3d6b52;
  background-color: #e8f3ec;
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
  color: #2f5d45;
  background-color: #eef6f1;
  border-color: #a9cfb8;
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
  background-color: #fbf8ee;
  border-bottom: 1px solid #efe7cf;
}

.strip-page {
  max-width: 55%;
  overflow: hidden;
  color: #6b5a2a;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.strip-status.is-matched {
  color: #2f6b4a;
}

.strip-status.is-fallback {
  color: #a35d09;
}

.strip-status.is-info {
  color: #6b7280;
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
  background-color: #fafaf8;
  text-align: center;
}

.pane-state.is-error {
  color: #b45309;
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
  background-color: #fafaf8;
  border: 1px solid var(--color-border);
  border-radius: 8px;
  transition: all 0.15s ease;
}

.evidence-item:hover {
  border-color: #b9d8c6;
}

.evidence-item.is-active {
  background-color: #f2f9f5;
  border-color: #a9cfb8;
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
  color: #6b5a2a;
}

.evidence-node {
  color: var(--color-text-secondary);
}

.evidence-match {
  color: #3d6b52;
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
  background-color: #fff;
  border-left: 1px solid var(--color-border);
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
  color: #2f5d45;
  border-color: #a9cfb8;
  background-color: #eef6f1;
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
  color: #b45309;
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
  color: #6b5a2a;
  background-color: #fbf8ee;
  border: 1px solid #efe7cf;
  border-radius: 8px;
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
  background-color: #fafaf8;
  border: 1px solid var(--color-border);
  border-radius: 8px;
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
  color: #2f5d45;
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
  background-color: #fafaf8;
  border: 1px solid var(--color-border);
  border-radius: 8px;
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
  color: #3d6b52;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  background-color: #eef6f1;
  border: 1px solid #c9e0d2;
  border-radius: 999px;
}

.ref-chip:hover {
  background-color: #dff0e6;
}

.analysis-empty {
  margin: 12px 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-tertiary);
  text-align: center;
}

@media (max-width: 1180px) {
  .analysis-panel {
    width: 300px;
  }
}
</style>
