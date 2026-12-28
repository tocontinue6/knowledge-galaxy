<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjects } from '@/api/project'
import {
  fetchCurrentCorePaper,
  fetchPaper,
  fetchPaperDirectory,
  fetchProjectPapers,
  setCurrentCorePaper,
} from '@/api/paper'
import { fetchMainlineRelatedNodes } from '@/api/referencePaper'
import {
  approvePaperGraphDraft,
  deletePaperGraphDraftEvidence,
  deletePaperGraphDraftNode,
  fetchLatestPaperGraphDraft,
  fetchPaperGraphFormal,
  requestPaperGraphDraft,
  updatePaperGraphDraftEvidence,
  updatePaperGraphDraftNode,
} from '@/api/paperGraph'
import {
  createPaperMainlineEdge,
  createPaperMainlineNode,
  deletePaperMainlineEdge,
  deletePaperMainlineNode,
  fetchPaperMainline,
  requestPaperMainlineGeneration,
  restorePaperMainlineVersion,
  updatePaperMainlineNode,
} from '@/api/paperMainline'
import { isApiError } from '@/request/error'
import { usePreferredProject } from '@/composables/usePreferredProject'
import {
  formatShortcutKeys,
  isEditableTarget,
  matchesShortcut,
  shortcutSettings,
} from '@/composables/useShortcuts'
import type { Paper, PaperDirectoryItem, PaperParseStatus, ProjectPaperItem } from '@/types/paper'
import type { Project } from '@/types/project'
import type {
  PaperGraphDetail,
  PaperGraphEvidenceItem,
  PaperGraphEvidencePayload,
  PaperGraphNodeItem,
  PaperGraphNodeUpdatePayload,
  PaperGraphSemanticRelationItem,
} from '@/types/paperGraph'
import type {
  PaperMainlineDetail,
  PaperMainlineEdgeItem,
  PaperMainlineEdgePayload,
  PaperMainlineEvidenceItem,
  PaperMainlineNodeItem,
  PaperMainlineNodePayload,
  PaperMainlineStage,
  PaperMainlineVersionItem,
} from '@/types/paperMainline'
import type { MainlineRelatedNode } from '@/types/referencePaper'
import {
  PAPER_GRAPH_BOARDS,
  PAPER_GRAPH_SEMANTIC_RELATIONS,
  getPaperGraphBoardByKey,
  getPaperGraphRelation,
  paperGraphBoardKeyFromCode,
  paperGraphKnowledgeTypeLabel,
  paperGraphMethodNatureLabel,
} from '@/utils/paperGraph'
import {
  PAPER_GRAPH_DEFAULT_CHILD_LIMIT,
  buildPaperGraphLayout,
  emptyPaperGraphLayout,
  type PaperGraphLayoutMore,
  type PaperGraphLayoutNode,
} from '@/utils/paperGraphLayout'
import { buildChildGroups } from '@/utils/paperGraphDetail'
import { buildPaperGraphEvidenceReaderTarget } from '@/utils/paperGraphEvidence'
import {
  PAPER_MAINLINE_EDGE_TYPES,
  PAPER_MAINLINE_METHOD_MARKS,
  PAPER_MAINLINE_STAGES,
  paperMainlineEdgeLabel,
  paperMainlineMarkLabel,
  paperMainlineMarkTone,
  paperMainlineStageLabel,
  toPaperGraphEvidence,
} from '@/utils/paperMainline'
import {
  buildPaperMainlineLayout,
  type PaperMainlineLayoutEdge,
  type PaperMainlineLayoutNode,
} from '@/utils/paperMainlineLayout'
import PaperGraphNodePanel from '@/components/papergraph/PaperGraphNodePanel.vue'
import PaperMainlinePanel from '@/components/papergraph/PaperMainlinePanel.vue'
import CrossPaperViewDialog from '@/components/papergraph/CrossPaperViewDialog.vue'
import ReferencePaperDialog from '@/components/reference/ReferencePaperDialog.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const PROJECT_PAGE_SIZE = 100
const PAPER_PAGE_SIZE = 100

const PARSE_STATUS_LABELS: Record<PaperParseStatus, string> = {
  PENDING: '等待解析',
  PROCESSING: '解析中',
  COMPLETED: '已解析',
  FAILED: '解析失败',
}

interface GraphSourceOption {
  value: 'formal' | 'draft'
  label: string
  hint: string
}

interface PanState {
  pointerId: number
  startX: number
  startY: number
  originX: number
  originY: number
  moved: boolean
}

const route = useRoute()
const router = useRouter()
const { selectedProjectId, remember, pickDefault } = usePreferredProject()

interface CorePaperOption {
  paperId: number
  title: string
  parseStatus: PaperParseStatus
}

const projects = ref<Project[]>([])
const papers = ref<ProjectPaperItem[]>([])
const paperDirectory = ref<PaperDirectoryItem[]>([])
const selectedCorePaperId = ref<number | null>(null)
const selectedPaperId = ref<number | null>(null)
const currentCorePaperId = ref<number | null>(null)
const settingCorePaper = ref(false)
const paperDetail = ref<Paper | null>(null)
const referencePaperDialogVisible = ref(false)

const projectsLoading = ref(false)
const papersLoading = ref(false)
const paperDetailLoading = ref(false)
const errorMessage = ref('')
const paperError = ref('')

// 图谱数据：正式图谱优先，没有正式图谱时展示最新草稿；两者并存且草稿待审核时可切换查看
const formalGraph = ref<PaperGraphDetail | null>(null)
const latestDraft = ref<PaperGraphDetail | null>(null)
const displaySource = ref<'formal' | 'draft'>('formal')
const graphLoading = ref(false)
const graphError = ref('')
const reviewingNodeId = ref<number | null>(null)
const savingNodeId = ref<number | null>(null)
const deletingNodeId = ref<number | null>(null)
const approvingDraft = ref(false)
const regenerating = ref(false)
const crossPaperDialogVisible = ref(false)

// 研究主线（独立于层级图谱保存，按需生成）
const mainline = ref<PaperMainlineDetail | null>(null)
const mainlineLoading = ref(false)
const mainlineError = ref('')
const mainlineGenerating = ref(false)
const mainlineStaleDismissed = ref(false)
const mainlineRelatedNodes = ref<MainlineRelatedNode[]>([])
const mainlineRelatedLoading = ref(false)
const mainlineRelatedError = ref('')
const selectedMainlineNodeId = ref<number | null>(null)
const selectedMainlineEdgeId = ref<number | null>(null)
const mainlineSavingNode = ref(false)
const mainlineDeletingNode = ref(false)
const mainlineDeletingEdge = ref(false)
const mainlineNodeDialogVisible = ref(false)
const mainlineNodeDialogMode = ref<'create' | 'edit'>('create')
const mainlineNodeForm = ref({
  id: 0,
  stage: 'PROBLEM' as PaperMainlineStage,
  title: '',
  summary: '',
  content: '',
  methodMark: '',
  methodMarkReason: '',
})
const mainlineEdgeDialogVisible = ref(false)
const mainlineEdgeForm = ref({
  sourceNodeId: undefined as number | undefined,
  targetNodeId: undefined as number | undefined,
  edgeType: 'FLOW',
  label: '',
  description: '',
})

/** 跨论文关联匹配支持的知识类型：研究方法（模型/算法/技术）与理论/核心概念 */
const CROSS_PAPER_KNOWLEDGE_TYPES = new Set([
  'METHOD',
  'EXISTING_METHOD',
  'MODEL',
  'ALGORITHM',
  'DATA_PROCESSING',
  'IMPROVEMENT',
  'THEORY',
  'CONCEPT',
])

// 画布交互状态
const viewMode = ref<'hierarchy' | 'mainline'>('hierarchy')
const graphFullscreen = ref(false)
/** 右侧详情面板显示状态，可通过快捷键 P 切换 */
const detailPanelVisible = ref(true)
const selectedNodeId = ref<number | null>(null)
const expandedIds = ref<Set<number>>(new Set())
const childLimits = ref<Map<number, number>>(new Map())
const stageRef = ref<HTMLDivElement | null>(null)
const detailPanelRef = ref<HTMLElement | null>(null)
const floatingPanelPos = ref<{ left: number; top: number } | null>(null)
/** 常规研究主线视图下详情面板相对初始位置的拖动偏移 */
const panelOffset = ref<{ x: number; y: number } | null>(null)
const panX = ref(0)
const panY = ref(0)
const zoom = ref(1)
const cameraAnimated = ref(false)
const isPanning = ref(false)

let graphRequestSeq = 0
let mainlineRequestSeq = 0
let mainlineRelatedRequestSeq = 0
let pollTimer: number | null = null
let mainlinePollTimer: number | null = null
let mainlinePollAttempts = 0
const MAX_MAINLINE_POLL_ATTEMPTS = 200
let cameraTimer: number | null = null
let panState: PanState | null = null
let panelDragState: {
  pointerId: number
  startX: number
  startY: number
  mode: 'fixed' | 'offset'
  originLeft: number
  originTop: number
  currentLeft: number
  currentTop: number
  originOffsetX: number
  originOffsetY: number
  naturalLeft: number
  naturalTop: number
  currentOffsetX: number
  currentOffsetY: number
} | null = null
let suppressStageClick = false
let hierarchyCamera: { panX: number; panY: number; zoom: number } | null = null
let previousBodyOverflow: string | null = null

const isProjectContext = computed(() => route.name === 'project-graph')

function readPositiveNumber(value: unknown): number {
  const raw = Array.isArray(value) ? value[0] : value
  const parsed = Number(raw ?? 0)
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 0
}

const projectId = computed(() =>
  isProjectContext.value ? readPositiveNumber(route.params.id) : selectedProjectId.value,
)

const selectedPaperItem = computed<ProjectPaperItem | null>(() => {
  const matched = papers.value.find((paper) => paper.paperId === selectedPaperId.value)
  if (matched) {
    return matched
  }
  const entry = findDirectoryPaper(selectedPaperId.value)
  if (!entry) {
    return null
  }
  return {
    linkId: 0,
    paperId: entry.paperId,
    title: entry.title,
    authors: [],
    publicationYear: null,
    journal: null,
    doi: null,
    parseStatus: entry.parseStatus,
    pageCount: null,
    readingStatus: 'UNREAD',
    tags: [],
    isFavorite: false,
    lastReadPage: null,
    addedAt: '',
  }
})

function findDirectoryPaper(paperId: number | null): { paperId: number; title: string; parseStatus: PaperParseStatus } | null {
  if (!paperId) {
    return null
  }
  for (const core of paperDirectory.value) {
    if (core.paperId === paperId) {
      return { paperId: core.paperId, title: core.title, parseStatus: core.parseStatus }
    }
    const ref = core.references.find((item) => item.paperId === paperId)
    if (ref) {
      return { paperId: ref.paperId, title: ref.title, parseStatus: ref.parseStatus }
    }
  }
  return null
}

/** 找到某篇论文归属的核心论文（自身是核心论文时优先返回自身，其次才是其归属的旧核心论文） */
function findCoreIdForPaper(paperId: number | null): number | null {
  if (!paperId) {
    return null
  }
  for (const core of paperDirectory.value) {
    if (core.paperId === paperId) {
      return core.paperId
    }
  }
  for (const core of paperDirectory.value) {
    if (core.references.some((item) => item.paperId === paperId)) {
      return core.paperId
    }
  }
  return null
}

/** 第二级下拉：用户上传的核心论文 / PDF */
const corePaperOptions = computed<CorePaperOption[]>(() => {
  if (paperDirectory.value.length > 0) {
    return paperDirectory.value.map((core) => ({
      paperId: core.paperId,
      title: core.title,
      parseStatus: core.parseStatus,
    }))
  }
  return papers.value.map((paper) => ({
    paperId: paper.paperId,
    title: paper.title,
    parseStatus: paper.parseStatus,
  }))
})

const selectedCorePaper = computed<PaperDirectoryItem | null>(() => {
  if (!selectedCorePaperId.value) {
    return null
  }
  return paperDirectory.value.find((core) => core.paperId === selectedCorePaperId.value) ?? null
})

const selectedCoreReferences = computed(() => selectedCorePaper.value?.references ?? [])

function handleProjectSelectChange(value: number | string | null | undefined): void {
  const nextProjectId = readPositiveNumber(value)
  if (nextProjectId > 0 && nextProjectId !== selectedProjectId.value) {
    selectedProjectId.value = nextProjectId
  }
}

/** 切换核心 PDF 后默认查看该 PDF 本身，第三级下拉再切换本论文或关联文献 */
function handleCorePaperChange(value: number | string | null | undefined): void {
  const nextPaperId = readPositiveNumber(value)
  if (nextPaperId <= 0) {
    selectedCorePaperId.value = null
    selectedPaperId.value = null
    return
  }
  selectedCorePaperId.value = nextPaperId
  if (selectedPaperId.value !== nextPaperId) {
    selectedPaperId.value = nextPaperId
  }
}

/** 将当前查看的任意论文设为当前研究任务的核心论文；旧核心及其关联关系、分析结果全部保留 */
async function handleSetCurrentCore(): Promise<void> {
  const targetProjectId = projectId.value
  const paperId = selectedPaperId.value
  if (!targetProjectId || !paperId || paperId === currentCorePaperId.value || settingCorePaper.value) {
    return
  }
  settingCorePaper.value = true
  try {
    const result = await setCurrentCorePaper(targetProjectId, paperId)
    if (projectId.value !== targetProjectId) {
      return
    }
    currentCorePaperId.value = result.paperId
    referencePaperDialogVisible.value = false
    const directory = await fetchPaperDirectory(targetProjectId).catch(() => paperDirectory.value)
    if (projectId.value !== targetProjectId) {
      return
    }
    paperDirectory.value = directory
    selectedCorePaperId.value = paperId
    if (selectedPaperId.value !== paperId) {
      selectedPaperId.value = paperId
    }
    ElMessage.success(
      '已设为当前核心论文；原有核心论文及其关联分析已保留，可点击「引用论文」重新开展向前追溯和向后追踪',
    )
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '设为当前核心论文失败，请稍后重试'))
  } finally {
    settingCorePaper.value = false
  }
}

const paperMeta = computed(() => {
  const detail = paperDetail.value
  const item = selectedPaperItem.value
  const authors = detail?.authors ?? item?.authors ?? []
  const year = detail?.publicationYear ?? item?.publicationYear ?? null
  const journal = detail?.journal ?? item?.journal ?? null
  const parts: string[] = []
  if (authors.length > 0) {
    parts.push(authors.length > 2 ? `${authors.slice(0, 2).join('、')} 等` : authors.join('、'))
  }
  if (year) {
    parts.push(String(year))
  }
  if (journal) {
    parts.push(journal)
  }
  return parts.join(' · ')
})

const paperInfoItems = computed<Array<{ label: string; value: string }>>(() => {
  const detail = paperDetail.value
  const item = selectedPaperItem.value
  if (!detail && !item) {
    return []
  }
  const authors = detail?.authors?.length ? detail.authors.join('、') : (item?.authors?.join('、') ?? '')
  const year = detail?.publicationYear ?? item?.publicationYear ?? null
  const journal = detail?.journal ?? item?.journal ?? null
  const doi = detail?.doi ?? item?.doi ?? null
  const pageCount = detail?.pageCount ?? item?.pageCount ?? null
  const parseStatus = detail?.parseStatus ?? item?.parseStatus ?? null
  const rows: Array<{ label: string; value: string }> = []
  if (authors) rows.push({ label: '作者', value: authors })
  if (year) rows.push({ label: '年份', value: String(year) })
  if (journal) rows.push({ label: '期刊 / 会议', value: journal })
  if (doi) rows.push({ label: 'DOI', value: doi })
  if (pageCount) rows.push({ label: '页数', value: `${pageCount} 页` })
  if (parseStatus) rows.push({ label: '解析状态', value: PARSE_STATUS_LABELS[parseStatus] })
  return rows
})

const paperAbstract = computed(() => paperDetail.value?.abstractText ?? '')

const showProjectLoading = computed(
  () => !isProjectContext.value && projectsLoading.value && !errorMessage.value,
)
const showNoProjects = computed(
  () =>
    !isProjectContext.value &&
    !projectsLoading.value &&
    !errorMessage.value &&
    projects.value.length === 0,
)
const showNoPapers = computed(
  () => !papersLoading.value && !paperError.value && papers.value.length === 0,
)
const showUnparsedPaper = computed(() => {
  const item = selectedPaperItem.value
  return !papersLoading.value && !paperError.value && item !== null && item.parseStatus !== 'COMPLETED'
})
const showWorkspace = computed(() => {
  const item = selectedPaperItem.value
  return !papersLoading.value && !paperError.value && item !== null && item.parseStatus === 'COMPLETED'
})

watch(showWorkspace, (visible) => {
  if (!visible && graphFullscreen.value) {
    exitGraphFullscreen()
  }
})

// ------------------------------------------------------------------ 图谱数据选择与派生

const currentGraph = computed<PaperGraphDetail | null>(() => {
  if (displaySource.value === 'draft' && latestDraft.value) {
    return latestDraft.value
  }
  return formalGraph.value ?? latestDraft.value
})

const canApproveDraft = computed(() => {
  const graph = currentGraph.value
  return (
    graph !== null &&
    graph.scope === 'DRAFT' &&
    graph.status === 'DRAFT' &&
    graph.draftId !== null
  )
})

const graphEditable = computed(() => canApproveDraft.value)

const pendingReviewCount = computed(() => {
  const graph = currentGraph.value
  if (!graph) {
    return 0
  }
  return (
    graph.nodes.filter((item) => item.needsConfirmation).length +
    graph.relations.filter((item) => item.needsConfirmation).length +
    graph.evidence.filter((item) => item.needsConfirmation).length
  )
})

const sourceOptions = computed<GraphSourceOption[]>(() => {
  const options: GraphSourceOption[] = []
  if (formalGraph.value) {
    options.push({
      value: 'formal',
      label: '正式图谱',
      hint: `修订 ${formalGraph.value.revision ?? 1}`,
    })
  }
  if (latestDraft.value && latestDraft.value.scope === 'DRAFT' && latestDraft.value.status === 'DRAFT') {
    options.push({
      value: 'draft',
      label: '解析草稿',
      hint: latestDraft.value.editedByUser ? '人工编辑 · 待审核' : '待审核',
    })
  }
  return options
})

const graphGenerating = computed(
  () => formalGraph.value === null && latestDraft.value?.status === 'GENERATING',
)
const graphFailed = computed(
  () => formalGraph.value === null && latestDraft.value?.status === 'FAILED',
)
const graphReady = computed(
  () =>
    currentGraph.value !== null &&
    !graphLoading.value &&
    !graphError.value &&
    !graphGenerating.value &&
    !graphFailed.value,
)

const graphSourceLabel = computed(() => {
  const graph = currentGraph.value
  if (!graph) {
    return ''
  }
  if (graph.scope === 'FORMAL') {
    return `正式图谱 · 修订 ${graph.revision ?? 1}`
  }
  if (graph.status === 'GENERATING') {
    return '解析草稿 · 生成中'
  }
  if (graph.status === 'FAILED') {
    return '解析草稿 · 生成失败'
  }
  if (graph.status === 'APPROVED') {
    return '解析草稿 · 已通过审核'
  }
  return graph.editedByUser ? '解析草稿 · 人工编辑' : '解析草稿 · 待审核'
})

const graphNodes = computed<PaperGraphNodeItem[]>(() => currentGraph.value?.nodes ?? [])

const nodeById = computed(() => {
  const map = new Map<number, PaperGraphNodeItem>()
  for (const node of graphNodes.value) {
    map.set(node.id, node)
  }
  return map
})

const childrenByParent = computed(() => {
  const map = new Map<number, PaperGraphNodeItem[]>()
  const sorted = [...graphNodes.value].sort((left, right) => {
    const orderDiff = (left.sortOrder ?? 0) - (right.sortOrder ?? 0)
    return orderDiff !== 0 ? orderDiff : left.id - right.id
  })
  for (const node of sorted) {
    if (node.parentId === null || node.parentId === undefined) {
      continue
    }
    const siblings = map.get(node.parentId) ?? []
    siblings.push(node)
    map.set(node.parentId, siblings)
  }
  return map
})

const layout = computed(() => {
  if (!currentGraph.value) {
    return emptyPaperGraphLayout()
  }
  return buildPaperGraphLayout(graphNodes.value, expandedIds.value, childLimits.value)
})

const graphHasNodes = computed(() => layout.value.nodes.length > 0)

const selectedNode = computed<PaperGraphNodeItem | null>(() =>
  selectedNodeId.value === null ? null : (nodeById.value.get(selectedNodeId.value) ?? null),
)

const detailPanelShown = computed(
  () =>
    detailPanelVisible.value &&
    (!graphFullscreen.value || selectedNode.value !== null || viewMode.value === 'mainline'),
)

const detailPanelToggleTitle = computed(() => {
  const binding = shortcutSettings.bindings['graph.toggleDetailPanel']
  const suffix =
    shortcutSettings.enabled && binding?.enabled ? `（${formatShortcutKeys(binding.keys)}）` : ''
  return detailPanelShown.value ? `收起详情面板${suffix}` : `展开详情面板${suffix}`
})

const detailPanelToggleLabel = computed(() =>
  detailPanelShown.value ? '收起详情面板' : '展开详情面板',
)

function toggleDetailPanel(): void {
  if (detailPanelShown.value) {
    detailPanelVisible.value = false
    return
  }
  detailPanelVisible.value = true
  // 整页模式下若无选中节点，重新展开时选回中心论文，确保面板有内容可显示
  if (graphFullscreen.value && viewMode.value === 'hierarchy' && selectedNode.value === null) {
    const root =
      layout.value.nodes.find((item) => item.node.knowledgeType === 'PAPER') ?? layout.value.nodes[0]
    if (root) {
      selectedNodeId.value = root.node.id
    }
  }
}

// ------------------------------------------------------------------ 研究主线派生数据

const mainlineLayout = computed(() => buildPaperMainlineLayout(mainline.value))

const mainlineNodeById = computed(() => {
  const map = new Map<number, PaperMainlineNodeItem>()
  for (const node of mainline.value?.nodes ?? []) {
    map.set(node.id, node)
  }
  return map
})

const selectedMainlineNode = computed<PaperMainlineNodeItem | null>(() =>
  selectedMainlineNodeId.value === null
    ? null
    : (mainlineNodeById.value.get(selectedMainlineNodeId.value) ?? null),
)

const selectedMainlineEdge = computed<PaperMainlineEdgeItem | null>(() => {
  if (selectedMainlineEdgeId.value === null) {
    return null
  }
  return (mainline.value?.edges ?? []).find((edge) => edge.id === selectedMainlineEdgeId.value) ?? null
})

/**
 * 画布精简连线：默认只保留跨阶段的流程主干连接，隐藏阶段内连线与验证关联；
 * 选中节点后聚焦展示它的全部直接连接，选中连接时仅突出该连接。
 */
const mainlineVisibleEdges = computed<PaperMainlineLayoutEdge[]>(() => {
  const edges = mainlineLayout.value.edges
  if (selectedMainlineEdgeId.value !== null) {
    return edges.filter((edge) => edge.edge.id === selectedMainlineEdgeId.value)
  }
  const nodeId = selectedMainlineNodeId.value
  if (nodeId !== null) {
    return edges.filter(
      (edge) => edge.edge.sourceNodeId === nodeId || edge.edge.targetNodeId === nodeId,
    )
  }
  return edges.filter((edge) => {
    if (edge.edge.edgeType === 'VERIFY') {
      return false
    }
    const source = mainlineNodeById.value.get(edge.edge.sourceNodeId)
    const target = mainlineNodeById.value.get(edge.edge.targetNodeId)
    return Boolean(source && target && source.stage !== target.stage)
  })
})


const mainlineRelatedMap = computed<Record<number, MainlineRelatedNode>>(() => {
  const map: Record<number, MainlineRelatedNode> = {}
  for (const group of mainlineRelatedNodes.value) {
    map[group.nodeId] = group
  }
  return map
})

const selectedMainlineRelatedGroup = computed<MainlineRelatedNode | null>(() => {
  if (selectedMainlineNodeId.value === null) {
    return null
  }
  return mainlineRelatedMap.value[selectedMainlineNodeId.value] ?? null
})

function mainlineNodeRelatedCount(nodeId: number): number {
  return mainlineRelatedMap.value[nodeId]?.papers.length ?? 0
}

function mainlineNodeRelatedPending(nodeId: number): boolean {
  return mainlineRelatedMap.value[nodeId]?.papers.some((paper) => paper.hasPendingConfirm) ?? false
}

const mainlineNodeEvidences = computed<PaperMainlineEvidenceItem[]>(() => {
  const node = selectedMainlineNode.value
  if (!node) {
    return []
  }
  return (mainline.value?.evidence ?? []).filter((item) => item.nodeId === node.id)
})

const mainlineEdgeEvidences = computed<PaperMainlineEvidenceItem[]>(() => {
  const edge = selectedMainlineEdge.value
  if (!edge) {
    return []
  }
  return (mainline.value?.evidence ?? []).filter((item) => item.edgeId === edge.id)
})

const mainlineReady = computed(() => mainline.value?.status === 'READY')
const mainlineEditable = computed(() => mainlineReady.value && !mainlineGenerating.value)
const mainlineBusy = computed(
  () => mainlineGenerating.value || mainline.value?.status === 'GENERATING',
)
const mainlineFailed = computed(
  () => !mainlineBusy.value && mainline.value?.status === 'FAILED',
)
const mainlineStaleVisible = computed(
  () =>
    viewMode.value === 'mainline' &&
    mainlineReady.value &&
    Boolean(mainline.value?.stale) &&
    !mainlineStaleDismissed.value,
)

const canvasWidth = computed(() =>
  viewMode.value === 'mainline' ? mainlineLayout.value.width : layout.value.width,
)
const canvasHeight = computed(() =>
  viewMode.value === 'mainline' ? mainlineLayout.value.height : layout.value.height,
)
const canvasHasContent = computed(() =>
  viewMode.value === 'mainline'
    ? mainlineLayout.value.nodes.length > 0
    : layout.value.nodes.length > 0,
)

const selectedAncestorIds = computed<Set<number>>(() => {
  const ids = new Set<number>()
  let current = selectedNode.value
  while (current) {
    ids.add(current.id)
    current = current.parentId === null ? null : (nodeById.value.get(current.parentId) ?? null)
  }
  return ids
})

const selectedSemanticRelations = computed<PaperGraphSemanticRelationItem[]>(() => {
  const selected = selectedNode.value
  if (!selected) {
    return []
  }
  const list: PaperGraphSemanticRelationItem[] = []
  for (const relation of currentGraph.value?.relations ?? []) {
    if (
      relation.relationKind !== 'SEMANTIC' ||
      (relation.sourceNodeId !== selected.id && relation.targetNodeId !== selected.id)
    ) {
      continue
    }
    const definition = getPaperGraphRelation(relation.relationType)
    const outgoing = relation.sourceNodeId === selected.id
    const otherId = outgoing ? relation.targetNodeId : relation.sourceNodeId
    const other = nodeById.value.get(otherId)
    list.push({
      id: relation.id,
      label: relation.label || definition?.label || relation.relationType,
      description: relation.description || definition?.description || '',
      direction: definition?.directed === false ? 'both' : outgoing ? 'out' : 'in',
      otherId,
      otherTitle: other?.title ?? `节点 #${otherId}`,
      evidenceNature: relation.evidenceNature ?? '',
    })
  }
  return list
})

const relatedNodeIds = computed<Set<number>>(() => {
  const selected = selectedNode.value
  if (!selected) {
    return new Set()
  }
  if (selected.knowledgeType === 'PAPER') {
    return new Set(graphNodes.value.map((node) => node.id))
  }
  const ids = new Set<number>(selectedAncestorIds.value)
  for (const child of childrenByParent.value.get(selected.id) ?? []) {
    ids.add(child.id)
  }
  for (const relation of selectedSemanticRelations.value) {
    ids.add(relation.otherId)
  }
  return ids
})

const activeEdgeIds = computed<Set<string>>(() => {
  const selected = selectedNode.value
  if (!selected) {
    return new Set()
  }
  const ancestors = selectedAncestorIds.value
  const ids = new Set<string>()
  for (const edge of layout.value.edges) {
    if (edge.sourceId === selected.id || edge.targetId === selected.id) {
      ids.add(edge.id)
    } else if (ancestors.has(edge.sourceId) && ancestors.has(edge.targetId)) {
      ids.add(edge.id)
    }
  }
  return ids
})

const selectedChildren = computed<PaperGraphNodeItem[]>(() => {
  const selected = selectedNode.value
  if (!selected) {
    return []
  }
  return childrenByParent.value.get(selected.id) ?? []
})

const selectedChildGroups = computed(() => buildChildGroups(selectedChildren.value))

const selectedNodeEvidences = computed<PaperGraphEvidenceItem[]>(() => {
  const selected = selectedNode.value
  if (!selected) {
    return []
  }
  return (currentGraph.value?.evidence ?? []).filter((item) => item.nodeId === selected.id)
})

const panelEyebrow = computed(() => {
  const selected = selectedNode.value
  if (!selected) {
    return '图谱阅读提示'
  }
  if (selected.knowledgeType === 'PAPER') {
    return '当前论文'
  }
  if (selected.knowledgeType === 'BOARD') {
    return '一级板块'
  }
  return '知识节点'
})

const canExpandSelected = computed(() => {
  const selected = selectedNode.value
  if (!selected) {
    return false
  }
  const children = childrenByParent.value.get(selected.id) ?? []
  if (children.length === 0) {
    return false
  }
  if (!expandedIds.value.has(selected.id)) {
    return true
  }
  const limit = childLimits.value.get(selected.id) ?? PAPER_GRAPH_DEFAULT_CHILD_LIMIT
  return limit < children.length
})

const canCollapseSelected = computed(() => {
  const selected = selectedNode.value
  if (!selected || !expandedIds.value.has(selected.id)) {
    return false
  }
  return (childrenByParent.value.get(selected.id)?.length ?? 0) > 0
})

const zoomPercent = computed(() => Math.round(zoom.value * 100))

const worldStyle = computed(() => ({
  width: `${canvasWidth.value}px`,
  height: `${canvasHeight.value}px`,
  transform: `translate3d(${panX.value}px, ${panY.value}px, 0) scale(${zoom.value})`,
}))

const worldViewBox = computed(
  () => `0 0 ${Math.max(canvasWidth.value, 1)} ${Math.max(canvasHeight.value, 1)}`,
)

// ------------------------------------------------------------------ 展示辅助

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function paperOptionLabel(paper: { title: string; parseStatus: PaperParseStatus }): string {
  if (paper.parseStatus === 'COMPLETED') {
    return paper.title
  }
  return `${paper.title}（${PARSE_STATUS_LABELS[paper.parseStatus]}）`
}

function nodeTypeLabel(node: PaperGraphNodeItem): string {
  if (node.knowledgeType === 'PAPER') {
    return '当前论文'
  }
  if (node.knowledgeType === 'BOARD') {
    return '一级板块'
  }
  return paperGraphKnowledgeTypeLabel(node.knowledgeType)
}

function boardFallbackSummary(node: PaperGraphNodeItem): string {
  const key = paperGraphBoardKeyFromCode(node.board)
  return key ? (getPaperGraphBoardByKey(key)?.summary ?? '') : ''
}

function nodeToneClass(node: PaperGraphNodeItem): string {
  const key = paperGraphBoardKeyFromCode(node.board)
  return key ? `tone-${key}` : ''
}

function nodeClasses(item: PaperGraphLayoutNode): Record<string, boolean> {
  const node = item.node
  const boardKey = paperGraphBoardKeyFromCode(node.board)
  const isPaper = node.knowledgeType === 'PAPER'
  const isBoard = node.knowledgeType === 'BOARD'
  return {
    'is-paper': isPaper,
    'is-board': isBoard,
    'is-knowledge': !isPaper && !isBoard,
    [`depth-${Math.min(item.depth, 3)}`]: true,
    [`tone-${boardKey ?? ''}`]: boardKey !== null,
    'is-selected': selectedNodeId.value === node.id,
    'is-related': relatedNodeIds.value.has(node.id) && selectedNodeId.value !== node.id,
    'is-dimmed': selectedNodeId.value !== null && !relatedNodeIds.value.has(node.id),
    'is-expanded': item.expanded,
    'is-pending': node.needsConfirmation && graphEditable.value,
    'is-ai': node.claimNature === 'AI_ANALYSIS',
  }
}

function nodeStyle(item: PaperGraphLayoutNode): Record<string, string> {
  return {
    width: `${item.width}px`,
    height: `${item.height}px`,
    transform: `translate3d(${item.x - item.width / 2}px, ${item.y - item.height / 2}px, 0)`,
  }
}

function moreStyle(item: PaperGraphLayoutMore): Record<string, string> {
  return {
    width: `${item.width}px`,
    height: `${item.height}px`,
    transform: `translate3d(${item.x - item.width / 2}px, ${item.y - item.height / 2}px, 0)`,
  }
}

function mainlineNodeStyle(item: PaperMainlineLayoutNode): Record<string, string> {
  return {
    width: `${item.width}px`,
    height: `${item.height}px`,
    transform: `translate3d(${item.x - item.width / 2}px, ${item.y - item.height / 2}px, 0)`,
  }
}

function mainlineNodeClasses(item: PaperMainlineLayoutNode): Record<string, boolean> {
  const node = item.node
  return {
    'is-selected': selectedMainlineNodeId.value === node.id,
    'is-verify-target':
      selectedMainlineEdge.value?.edgeType === 'VERIFY' &&
      selectedMainlineEdge.value.targetNodeId === node.id,
    'is-verify-source':
      selectedMainlineEdge.value?.edgeType === 'VERIFY' &&
      selectedMainlineEdge.value.sourceNodeId === node.id,
    'is-pending': node.needsConfirmation,
    [`tone-${node.stage.toLowerCase()}`]: true,
  }
}

function mainlineEdgeLabelStyle(edge: PaperMainlineLayoutEdge): Record<string, string> {
  return {
    left: `${edge.labelX}px`,
    top: `${edge.labelY}px`,
  }
}

function mainlineEdgeLabelText(edge: PaperMainlineLayoutEdge): string {
  if (edge.edge.label) {
    return edge.edge.label
  }
  if (edge.edge.edgeType === 'VERIFY') {
    return '验证关联'
  }
  return ''
}

function mainlineEdgeMarker(edge: PaperMainlineLayoutEdge): string {
  if (edge.edge.edgeType === 'VERIFY') {
    return 'url(#mainline-arrow-verify)'
  }
  return selectedMainlineEdgeId.value === edge.edge.id
    ? 'url(#mainline-arrow-active)'
    : 'url(#mainline-arrow)'
}

function formatVersionTime(value: string | null): string {
  if (!value) {
    return ''
  }
  return value.replace('T', ' ').slice(0, 16)
}

function mainlineVersionOptionLabel(version: PaperMainlineVersionItem): string {
  const statusLabel =
    version.status === 'READY'
      ? '当前生效'
      : version.status === 'ARCHIVED'
        ? '历史版本'
        : version.status === 'GENERATING'
          ? '生成中'
          : '生成失败'
  const edited = version.editedByUser ? ' · 人工编辑' : ''
  const time = formatVersionTime(version.updatedAt ?? version.createdAt)
  return `v${version.versionNo} · ${statusLabel}${edited}${time ? ` · ${time}` : ''}`
}

// ------------------------------------------------------------------ 图谱加载

function clearPollTimer(): void {
  if (pollTimer !== null) {
    window.clearTimeout(pollTimer)
    pollTimer = null
  }
}

/** 图谱草稿尚未生成时的轮询次数上限：约 30 分钟（4 秒一次），覆盖批量上传时图谱任务排队与解析耗时 */
const MAX_EMPTY_POLL_ATTEMPTS = 450
let emptyPollAttempts = 0
/** 手动重新生成后的轮询次数：约 8 分钟，等待新草稿出现 */
let regeneratePollAttempts = 0

function clearCameraTimer(): void {
  if (cameraTimer !== null) {
    window.clearTimeout(cameraTimer)
    cameraTimer = null
  }
}

function graphKey(graph: PaperGraphDetail | null): string {
  if (!graph) {
    return ''
  }
  return [
    graph.scope,
    graph.formalId ?? '',
    graph.draftId ?? '',
    graph.status,
    graph.revision ?? '',
    graph.updatedAt ?? '',
  ].join('|')
}

function resetGraphViewState(graph: PaperGraphDetail | null): void {
  viewMode.value = 'hierarchy'
  hierarchyCamera = null
  if (!graph || graph.nodes.length === 0) {
    expandedIds.value = new Set()
    childLimits.value = new Map()
    selectedNodeId.value = null
    return
  }
  const root =
    graph.nodes.find((node) => node.knowledgeType === 'PAPER') ??
    graph.nodes.find((node) => node.parentId === null) ??
    null
  const parentIdsWithChildren = new Set<number>()
  for (const node of graph.nodes) {
    if (node.parentId !== null && node.parentId !== undefined) {
      parentIdsWithChildren.add(node.parentId)
    }
  }
  const boardIds = graph.nodes
    .filter((node) => node.knowledgeType === 'BOARD' && parentIdsWithChildren.has(node.id))
    .map((node) => node.id)
  expandedIds.value = new Set(boardIds)
  childLimits.value = new Map(boardIds.map((id) => [id, PAPER_GRAPH_DEFAULT_CHILD_LIMIT]))
  selectedNodeId.value = root?.id ?? null
}

function clearGraphData(): void {
  graphRequestSeq += 1
  clearPollTimer()
  clearMainlineData()
  emptyPollAttempts = 0
  regeneratePollAttempts = 0
  formalGraph.value = null
  latestDraft.value = null
  displaySource.value = 'formal'
  graphLoading.value = false
  graphError.value = ''
  resetGraphViewState(null)
}

function scheduleDraftPolling(targetProjectId: number, targetPaperId: number): void {
  clearPollTimer()
  const generating = latestDraft.value?.status === 'GENERATING'
  // 解析完成后图谱任务可能还在排队，尚无草稿时也短时轮询，直到草稿出现或达到上限
  const waitingForDraft = !formalGraph.value && !latestDraft.value
  const waitingForRegenerate = regeneratePollAttempts > 0 && !generating
  if (
    !generating
    && !(waitingForDraft && emptyPollAttempts < MAX_EMPTY_POLL_ATTEMPTS)
    && !waitingForRegenerate
  ) {
    return
  }
  if (waitingForDraft) {
    emptyPollAttempts += 1
  }
  if (waitingForRegenerate) {
    regeneratePollAttempts -= 1
  }
  pollTimer = window.setTimeout(() => {
    if (projectId.value === targetProjectId && selectedPaperId.value === targetPaperId) {
      void loadPaperGraph(targetProjectId, targetPaperId, true)
    }
  }, 4000)
}

async function loadPaperGraph(
  targetProjectId: number,
  targetPaperId: number,
  silent = false,
): Promise<void> {
  clearPollTimer()
  if (targetProjectId <= 0 || targetPaperId <= 0) {
    clearGraphData()
    return
  }
  const seq = ++graphRequestSeq
  const previousKey = graphKey(currentGraph.value)
  if (!silent) {
    graphLoading.value = true
    emptyPollAttempts = 0
    regeneratePollAttempts = 0
  }
  graphError.value = ''
  try {
    const [formal, draft] = await Promise.all([
      fetchPaperGraphFormal(targetProjectId, targetPaperId),
      fetchLatestPaperGraphDraft(targetProjectId, targetPaperId),
    ])
    if (
      seq !== graphRequestSeq ||
      projectId.value !== targetProjectId ||
      selectedPaperId.value !== targetPaperId
    ) {
      return
    }
    formalGraph.value = formal
    latestDraft.value = draft
    if (!formal) {
      displaySource.value = 'draft'
    } else if (displaySource.value === 'draft' && (!draft || draft.status !== 'DRAFT')) {
      displaySource.value = 'formal'
    }
    if (displaySource.value === 'draft' && !latestDraft.value) {
      displaySource.value = 'formal'
    }
    const nextKey = graphKey(currentGraph.value)
    const shouldFit = previousKey !== nextKey
    if (shouldFit) {
      resetGraphViewState(currentGraph.value)
      graphLoading.value = false
    }
    scheduleDraftPolling(targetProjectId, targetPaperId)
    if (shouldFit) {
      await nextTick()
      if (seq === graphRequestSeq) {
        fitGraph()
      }
    }
  } catch (error) {
    if (
      seq !== graphRequestSeq ||
      projectId.value !== targetProjectId ||
      selectedPaperId.value !== targetPaperId
    ) {
      return
    }
    if (!silent) {
      formalGraph.value = null
      latestDraft.value = null
      graphError.value = resolveErrorMessage(error, '论文知识图谱加载失败，请稍后重试')
      resetGraphViewState(null)
    }
  } finally {
    if (seq === graphRequestSeq) {
      graphLoading.value = false
    }
  }
}

function reloadCurrentGraph(): void {
  if (projectId.value > 0 && selectedPaperId.value) {
    void loadPaperGraph(projectId.value, selectedPaperId.value)
  }
}

// ------------------------------------------------------------------ 研究主线：加载、按需生成、编辑与版本

function clearMainlinePoll(): void {
  if (mainlinePollTimer !== null) {
    window.clearTimeout(mainlinePollTimer)
    mainlinePollTimer = null
  }
}

function clearMainlineData(): void {
  mainlineRequestSeq += 1
  clearMainlinePoll()
  mainlinePollAttempts = 0
  mainline.value = null
  mainlineLoading.value = false
  mainlineError.value = ''
  mainlineGenerating.value = false
  mainlineStaleDismissed.value = false
  selectedMainlineNodeId.value = null
  selectedMainlineEdgeId.value = null
  mainlineNodeDialogVisible.value = false
  mainlineEdgeDialogVisible.value = false
  mainlineRelatedRequestSeq += 1
  mainlineRelatedNodes.value = []
  mainlineRelatedLoading.value = false
  mainlineRelatedError.value = ''
}

async function loadMainlineRelatedNodes(targetProjectId: number, targetPaperId: number): Promise<void> {
  if (targetProjectId <= 0 || targetPaperId <= 0) {
    mainlineRelatedNodes.value = []
    return
  }
  const seq = ++mainlineRelatedRequestSeq
  mainlineRelatedLoading.value = true
  mainlineRelatedError.value = ''
  try {
    const groups = await fetchMainlineRelatedNodes(targetProjectId, targetPaperId)
    if (
      seq !== mainlineRelatedRequestSeq ||
      projectId.value !== targetProjectId ||
      selectedPaperId.value !== targetPaperId
    ) {
      return
    }
    mainlineRelatedNodes.value = Array.isArray(groups) ? groups : []
  } catch (error) {
    if (seq !== mainlineRelatedRequestSeq) {
      return
    }
    mainlineRelatedNodes.value = []
    mainlineRelatedError.value = resolveErrorMessage(error, '研究主线关联论文加载失败，请稍后重试')
  } finally {
    if (seq === mainlineRelatedRequestSeq) {
      mainlineRelatedLoading.value = false
    }
  }
}

function openMainlineRelatedEvidence(payload: {
  paperId: number
  page: number | null
  evidenceText: string | null
  relationId: number
}): void {
  if (!payload.paperId || !payload.page || payload.page <= 0) {
    return
  }
  const query: Record<string, string> = {
    page: String(payload.page),
    evidence: String(payload.relationId),
    nature: 'DIRECT',
    sourceKind: 'PARAGRAPH',
    from: 'paper-graph',
  }
  if (projectId.value > 0) {
    query.projectId = String(projectId.value)
  }
  if (route.name === 'knowledge-graph') {
    query.fromGlobal = '1'
  }
  const quote = (payload.evidenceText ?? '').trim().slice(0, 160)
  if (quote) {
    query.quote = quote
  }
  void router.push({
    name: 'literature-read',
    params: { paperId: String(payload.paperId) },
    query,
  })
}

function scheduleMainlinePoll(targetProjectId: number, targetPaperId: number): void {
  clearMainlinePoll()
  if (mainlinePollAttempts >= MAX_MAINLINE_POLL_ATTEMPTS) {
    mainlineError.value = '研究主线生成时间较长，请稍后手动刷新查看结果'
    return
  }
  mainlinePollAttempts += 1
  mainlinePollTimer = window.setTimeout(() => {
    if (projectId.value === targetProjectId && selectedPaperId.value === targetPaperId) {
      void loadPaperMainline(targetProjectId, targetPaperId, true)
    }
  }, 3000)
}

async function loadPaperMainline(
  targetProjectId: number,
  targetPaperId: number,
  silent = false,
): Promise<void> {
  clearMainlinePoll()
  if (targetProjectId <= 0 || targetPaperId <= 0) {
    clearMainlineData()
    return
  }
  const seq = ++mainlineRequestSeq
  if (!silent) {
    mainlineLoading.value = true
  }
  mainlineError.value = ''
  try {
    const detail = await fetchPaperMainline(targetProjectId, targetPaperId)
    if (
      seq !== mainlineRequestSeq ||
      projectId.value !== targetProjectId ||
      selectedPaperId.value !== targetPaperId
    ) {
      return
    }
    const previousMainlineId = mainline.value?.mainlineId ?? null
    const previousStatus = mainline.value?.status ?? null
    mainline.value = detail
    if (detail?.status === 'GENERATING') {
      scheduleMainlinePoll(targetProjectId, targetPaperId)
    } else if (mainlineGenerating.value) {
      const finished =
        detail !== null &&
        (detail.status === 'READY' || detail.status === 'FAILED') &&
        (previousMainlineId === null ||
          detail.mainlineId !== previousMainlineId ||
          previousStatus === 'GENERATING')
      if (finished) {
        mainlineGenerating.value = false
        mainlinePollAttempts = 0
      } else {
        // 任务已提交但新版本尚未写入，继续轮询等待生成结果
        scheduleMainlinePoll(targetProjectId, targetPaperId)
      }
    } else {
      mainlinePollAttempts = 0
    }
    if (previousMainlineId !== (detail?.mainlineId ?? null)) {
      mainlineStaleDismissed.value = false
      selectedMainlineNodeId.value = null
      selectedMainlineEdgeId.value = null
    }
    if (
      selectedMainlineNodeId.value !== null &&
      !(detail?.nodes ?? []).some((node) => node.id === selectedMainlineNodeId.value)
    ) {
      selectedMainlineNodeId.value = null
    }
    if (
      selectedMainlineEdgeId.value !== null &&
      !(detail?.edges ?? []).some((edge) => edge.id === selectedMainlineEdgeId.value)
    ) {
      selectedMainlineEdgeId.value = null
    }
    if (detail?.status === 'READY') {
      void loadMainlineRelatedNodes(targetProjectId, targetPaperId)
    } else {
      mainlineRelatedRequestSeq += 1
      mainlineRelatedNodes.value = []
      mainlineRelatedLoading.value = false
      mainlineRelatedError.value = ''
    }
    if (viewMode.value === 'mainline' && canvasHasContent.value) {
      await nextTick()
      fitGraph()
    }
  } catch (error) {
    if (seq !== mainlineRequestSeq) {
      return
    }
    mainlineGenerating.value = false
    if (!silent) {
      mainlineError.value = resolveErrorMessage(error, '研究主线加载失败，请稍后重试')
    }
  } finally {
    if (seq === mainlineRequestSeq) {
      mainlineLoading.value = false
    }
  }
}

async function handleGenerateMainline(): Promise<void> {
  const targetProjectId = projectId.value
  const targetPaperId = selectedPaperId.value
  if (targetProjectId <= 0 || !targetPaperId || mainlineBusy.value) {
    return
  }
  if (!formalGraph.value) {
    ElMessage.warning('请先审核通过层级图谱生成正式图谱，再生成研究主线')
    return
  }
  mainlineGenerating.value = true
  mainlineStaleDismissed.value = false
  mainlineError.value = ''
  try {
    await requestPaperMainlineGeneration(targetProjectId, targetPaperId)
    ElMessage.success('已提交研究主线生成任务，完成后会自动刷新')
    mainlinePollAttempts = 0
    await loadPaperMainline(targetProjectId, targetPaperId, true)
    if (mainlineGenerating.value) {
      scheduleMainlinePoll(targetProjectId, targetPaperId)
    }
  } catch (error) {
    mainlineGenerating.value = false
    ElMessage.error(resolveErrorMessage(error, '发起研究主线生成失败，请稍后重试'))
  }
}

async function handleRestoreMainlineVersion(versionId: number): Promise<void> {
  const detail = mainline.value
  const targetPaperId = selectedPaperId.value
  if (!detail || !targetPaperId || versionId === detail.mainlineId) {
    return
  }
  const target = detail.versions.find((item) => item.id === versionId)
  if (!target) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `恢复版本 v${target.versionNo} 为当前生效版本？当前版本会保留在历史版本中，不会被删除或覆盖。`,
      '恢复研究主线版本',
      { confirmButtonText: '确认恢复', cancelButtonText: '取消', type: 'info' },
    )
  } catch {
    return
  }
  try {
    const next = await restorePaperMainlineVersion(projectId.value, targetPaperId, versionId)
    mainline.value = next
    mainlineStaleDismissed.value = false
    selectedMainlineNodeId.value = null
    selectedMainlineEdgeId.value = null
    void loadMainlineRelatedNodes(projectId.value, targetPaperId)
    ElMessage.success(`已恢复研究主线版本 v${target.versionNo}`)
    if (viewMode.value === 'mainline' && canvasHasContent.value) {
      await nextTick()
      fitGraph()
    }
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '恢复研究主线版本失败，请稍后重试'))
  }
}

function selectMainlineNode(nodeId: number): void {
  selectedMainlineEdgeId.value = null
  selectedMainlineNodeId.value = nodeId
}

function selectMainlineEdge(edgeId: number): void {
  selectedMainlineEdgeId.value = edgeId
}

function clearMainlineSelection(): void {
  selectedMainlineNodeId.value = null
  selectedMainlineEdgeId.value = null
}

function openCreateMainlineNode(): void {
  mainlineNodeDialogMode.value = 'create'
  mainlineNodeForm.value = {
    id: 0,
    stage: 'PROBLEM',
    title: '',
    summary: '',
    content: '',
    methodMark: '',
    methodMarkReason: '',
  }
  mainlineNodeDialogVisible.value = true
}

function openEditMainlineNode(node: PaperMainlineNodeItem): void {
  mainlineNodeDialogMode.value = 'edit'
  mainlineNodeForm.value = {
    id: node.id,
    stage: node.stage,
    title: node.title,
    summary: node.summary ?? '',
    content: node.content ?? '',
    methodMark: node.methodMark ?? '',
    methodMarkReason: node.methodMarkReason ?? '',
  }
  mainlineNodeDialogVisible.value = true
}

async function submitMainlineNode(): Promise<void> {
  const detail = mainline.value
  const form = mainlineNodeForm.value
  if (!detail || mainlineSavingNode.value) {
    return
  }
  const title = form.title.trim()
  if (!title) {
    ElMessage.warning('请输入节点标题')
    return
  }
  const payload: PaperMainlineNodePayload = {
    stage: form.stage,
    title,
    summary: form.summary.trim() || null,
    content: form.content.trim() || null,
    methodMark: form.stage === 'METHOD' ? form.methodMark || null : null,
    methodMarkReason:
      form.stage === 'METHOD' ? form.methodMarkReason.trim() || null : null,
  }
  mainlineSavingNode.value = true
  const beforeIds = new Set(detail.nodes.map((node) => node.id))
  try {
    let next: PaperMainlineDetail
    if (mainlineNodeDialogMode.value === 'create') {
      next = await createPaperMainlineNode(projectId.value, detail.mainlineId, payload)
    } else {
      next = await updatePaperMainlineNode(projectId.value, detail.mainlineId, form.id, payload)
    }
    mainline.value = next
    mainlineNodeDialogVisible.value = false
    if (mainlineNodeDialogMode.value === 'create') {
      const created = next.nodes.find((node) => !beforeIds.has(node.id))
      if (created) {
        selectedMainlineEdgeId.value = null
        selectedMainlineNodeId.value = created.id
      }
      ElMessage.success('已新增研究主线节点')
    } else {
      ElMessage.success('研究主线节点已保存')
    }
  } catch (error) {
    ElMessage.error(
      resolveErrorMessage(error, '研究主线节点保存失败，请检查连接关系或稍后重试'),
    )
  } finally {
    mainlineSavingNode.value = false
  }
}

async function handleDeleteMainlineNode(nodeId: number): Promise<void> {
  const detail = mainline.value
  if (!detail || mainlineDeletingNode.value) {
    return
  }
  const node = detail.nodes.find((item) => item.id === nodeId)
  if (!node) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `删除节点「${node.title}」将同时删除与其关联的流程连接与证据引用。`,
      '删除研究主线节点',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  mainlineDeletingNode.value = true
  try {
    const next = await deletePaperMainlineNode(projectId.value, detail.mainlineId, nodeId)
    mainline.value = next
    if (selectedMainlineNodeId.value === nodeId) {
      selectedMainlineNodeId.value = null
    }
    selectedMainlineEdgeId.value = null
    ElMessage.success('已删除研究主线节点')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除研究主线节点失败，请稍后重试'))
  } finally {
    mainlineDeletingNode.value = false
  }
}

function openCreateMainlineEdge(): void {
  mainlineEdgeForm.value = {
    sourceNodeId: selectedMainlineNodeId.value ?? undefined,
    targetNodeId: undefined,
    edgeType: 'FLOW',
    label: '',
    description: '',
  }
  mainlineEdgeDialogVisible.value = true
}

async function submitMainlineEdge(): Promise<void> {
  const detail = mainline.value
  const form = mainlineEdgeForm.value
  if (!detail) {
    return
  }
  if (!form.sourceNodeId || !form.targetNodeId) {
    ElMessage.warning('请选择连接的起点节点与终点节点')
    return
  }
  if (form.sourceNodeId === form.targetNodeId) {
    ElMessage.warning('连接起点与终点不能是同一节点')
    return
  }
  const payload: PaperMainlineEdgePayload = {
    sourceNodeId: form.sourceNodeId,
    targetNodeId: form.targetNodeId,
    edgeType: form.edgeType as PaperMainlineEdgePayload['edgeType'],
    label: form.label.trim() || null,
    description: form.description.trim() || null,
  }
  try {
    const next = await createPaperMainlineEdge(projectId.value, detail.mainlineId, payload)
    mainline.value = next
    mainlineEdgeDialogVisible.value = false
    ElMessage.success('已新增流程连接')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '新增流程连接失败，请检查连接关系后重试'))
  }
}

async function handleDeleteMainlineEdge(edgeId: number): Promise<void> {
  const detail = mainline.value
  if (!detail || mainlineDeletingEdge.value) {
    return
  }
  try {
    await ElMessageBox.confirm('删除该流程连接不会删除节点，仅移除两者之间的连接关系。', '删除流程连接', {
      confirmButtonText: '确认删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  mainlineDeletingEdge.value = true
  try {
    const next = await deletePaperMainlineEdge(projectId.value, detail.mainlineId, edgeId)
    mainline.value = next
    if (selectedMainlineEdgeId.value === edgeId) {
      selectedMainlineEdgeId.value = null
    }
    ElMessage.success('已删除流程连接')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除流程连接失败，请稍后重试'))
  } finally {
    mainlineDeletingEdge.value = false
  }
}

function openMainlineEvidenceLocation(evidence: PaperMainlineEvidenceItem): void {
  const paperId = selectedPaperId.value
  if (!paperId) {
    return
  }
  const target = buildPaperGraphEvidenceReaderTarget(
    toPaperGraphEvidence(evidence),
    paperId,
    projectId.value,
    { fromGlobal: route.name === 'knowledge-graph' },
  )
  if (!target) {
    return
  }
  void router.push(target)
}

/** 图谱未生成或生成失败时手动重新发起解析任务 */
async function handleRegenerateGraph(): Promise<void> {
  const targetProjectId = projectId.value
  const targetPaperId = selectedPaperId.value
  if (targetProjectId <= 0 || !targetPaperId || regenerating.value) {
    return
  }
  regenerating.value = true
  try {
    await requestPaperGraphDraft(targetProjectId, targetPaperId)
    ElMessage.success('已提交知识图谱生成任务，完成后会自动刷新')
    emptyPollAttempts = 0
    regeneratePollAttempts = 120
    await loadPaperGraph(targetProjectId, targetPaperId, true)
  } catch (error) {
    ElMessage.error(
      isApiError(error) && error.message ? error.message : '发起知识图谱生成失败，请稍后重试',
    )
  } finally {
    regenerating.value = false
  }
}

function switchSource(source: 'formal' | 'draft'): void {
  if (displaySource.value === source) {
    return
  }
  displaySource.value = source
  resetGraphViewState(currentGraph.value)
  void nextTick(() => fitGraph())
}

async function confirmNode(nodeId: number): Promise<void> {
  const graph = currentGraph.value
  if (!graph || graph.scope !== 'DRAFT' || graph.draftId === null || reviewingNodeId.value !== null) {
    return
  }
  const node = graph.nodes.find((item) => item.id === nodeId)
  if (!node || !node.needsConfirmation) {
    return
  }
  reviewingNodeId.value = nodeId
  try {
    await updatePaperGraphDraftNode(projectId.value, graph.draftId, nodeId, {
      needsConfirmation: false,
    })
    node.needsConfirmation = false
    ElMessage.success('已确认该节点，草稿修改已保存')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '节点确认失败，请稍后重试'))
  } finally {
    reviewingNodeId.value = null
  }
}

function replaceNodeInGraph(graph: PaperGraphDetail, updated: PaperGraphNodeItem): void {
  const index = graph.nodes.findIndex((item) => item.id === updated.id)
  if (index >= 0) {
    graph.nodes.splice(index, 1, updated)
  }
}

function replaceEvidenceInGraph(graph: PaperGraphDetail, updated: PaperGraphEvidenceItem): void {
  const index = graph.evidence.findIndex((item) => item.id === updated.id)
  if (index >= 0) {
    graph.evidence.splice(index, 1, updated)
  }
}

function syncGraphCounts(graph: PaperGraphDetail): void {
  graph.nodeCount = graph.nodes.length
  graph.relationCount = graph.relations.length
  graph.evidenceCount = graph.evidence.length
}

function removeNodesFromGraph(graph: PaperGraphDetail, deletedIds: number[]): void {
  const deletedSet = new Set(deletedIds)
  if (deletedSet.size === 0) {
    return
  }
  const removedRelationIds = new Set<number>()
  for (const relation of graph.relations) {
    if (deletedSet.has(relation.sourceNodeId) || deletedSet.has(relation.targetNodeId)) {
      removedRelationIds.add(relation.id)
    }
  }
  graph.nodes = graph.nodes.filter((node) => !deletedSet.has(node.id))
  graph.relations = graph.relations.filter((relation) => !removedRelationIds.has(relation.id))
  graph.evidence = graph.evidence.filter(
    (evidence) =>
      !(evidence.nodeId !== null && deletedSet.has(evidence.nodeId)) &&
      !(evidence.relationId !== null && removedRelationIds.has(evidence.relationId)),
  )
  for (const id of deletedSet) {
    expandedIds.value.delete(id)
    childLimits.value.delete(id)
  }
  if (selectedNodeId.value !== null && deletedSet.has(selectedNodeId.value)) {
    selectedNodeId.value = null
  }
  syncGraphCounts(graph)
}

async function handleUpdateNode(payload: PaperGraphNodeUpdatePayload): Promise<void> {
  const graph = currentGraph.value
  if (
    !graph ||
    graph.scope !== 'DRAFT' ||
    graph.draftId === null ||
    !selectedNode.value ||
    savingNodeId.value !== null
  ) {
    return
  }
  const nodeId = selectedNode.value.id
  savingNodeId.value = nodeId
  try {
    const updated = await updatePaperGraphDraftNode(projectId.value, graph.draftId, nodeId, payload)
    replaceNodeInGraph(graph, updated)
    ElMessage.success('节点已保存')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '节点保存失败，请稍后重试'))
  } finally {
    savingNodeId.value = null
  }
}

async function handleDeleteNode(nodeId: number): Promise<void> {
  const graph = currentGraph.value
  if (!graph || graph.scope !== 'DRAFT' || graph.draftId === null || deletingNodeId.value !== null) {
    return
  }
  const node = graph.nodes.find((item) => item.id === nodeId)
  if (!node) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `删除节点「${node.title}」将同时删除其子节点、相关语义关联与证据，且不可恢复。`,
      '删除节点',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  deletingNodeId.value = nodeId
  try {
    const deletedIds = await deletePaperGraphDraftNode(projectId.value, graph.draftId, nodeId)
    removeNodesFromGraph(graph, deletedIds)
    ElMessage.success(`已删除 ${deletedIds.length} 个节点`)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '节点删除失败，请稍后重试'))
  } finally {
    deletingNodeId.value = null
  }
}

async function handleUpdateEvidence(
  evidenceId: number,
  payload: PaperGraphEvidencePayload,
): Promise<void> {
  const graph = currentGraph.value
  if (!graph || graph.scope !== 'DRAFT' || graph.draftId === null) {
    return
  }
  try {
    const updated = await updatePaperGraphDraftEvidence(
      projectId.value,
      graph.draftId,
      evidenceId,
      payload,
    )
    replaceEvidenceInGraph(graph, updated)
    ElMessage.success('证据已保存')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '证据保存失败，请稍后重试'))
  }
}

async function handleDeleteEvidence(evidenceId: number): Promise<void> {
  const graph = currentGraph.value
  if (!graph || graph.scope !== 'DRAFT' || graph.draftId === null) {
    return
  }
  try {
    await ElMessageBox.confirm('确定删除该条证据吗？删除后不可恢复。', '删除证据', {
      confirmButtonText: '确认删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await deletePaperGraphDraftEvidence(projectId.value, graph.draftId, evidenceId)
    graph.evidence = graph.evidence.filter((item) => item.id !== evidenceId)
    syncGraphCounts(graph)
    ElMessage.success('已删除证据')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '证据删除失败，请稍后重试'))
  }
}

async function handleApproveDraft(): Promise<void> {
  const graph = currentGraph.value
  if (!graph || !canApproveDraft.value || graph.draftId === null || approvingDraft.value) {
    return
  }
  const pendingCount = pendingReviewCount.value
  const message =
    pendingCount > 0
      ? `当前草稿仍有 ${pendingCount} 项待核对标注。审核通过后将视为已确认，生成正式图谱并清除全部待确认标记，无需再逐项审核。`
      : '审核通过后将生成正式图谱，草稿不会进入检索，正式图谱中不再保留待确认标记。'
  try {
    await ElMessageBox.confirm(message, '整图审核通过', {
      confirmButtonText: '确认通过',
      cancelButtonText: '取消',
      type: pendingCount > 0 ? 'warning' : 'info',
    })
  } catch {
    return
  }
  approvingDraft.value = true
  try {
    const targetProjectId = projectId.value
    const targetPaperId = graph.paperId
    const draftId = graph.draftId
    await approvePaperGraphDraft(targetProjectId, draftId)
    displaySource.value = 'formal'
    ElMessage.success('整图审核通过，已生成正式图谱')
    await loadPaperGraph(targetProjectId, targetPaperId, true)
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '整图审核失败，请检查图谱校验结果后重试'))
  } finally {
    approvingDraft.value = false
  }
}

// ------------------------------------------------------------------ 画布相机与交互

function animateCamera(): void {
  cameraAnimated.value = true
  clearCameraTimer()
  cameraTimer = window.setTimeout(() => {
    cameraAnimated.value = false
    cameraTimer = null
  }, 260)
}

function clampValue(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max)
}

function applyZoom(nextZoom: number, anchorX: number, anchorY: number): void {
  const clamped = clampValue(nextZoom, 0.25, 2.4)
  if (Math.abs(clamped - zoom.value) < 0.0001) {
    return
  }
  const worldX = (anchorX - panX.value) / zoom.value
  const worldY = (anchorY - panY.value) / zoom.value
  zoom.value = clamped
  panX.value = anchorX - worldX * clamped
  panY.value = anchorY - worldY * clamped
}

function fitGraph(): void {
  const stage = stageRef.value
  if (
    !stage ||
    !canvasHasContent.value ||
    canvasWidth.value <= 0 ||
    canvasHeight.value <= 0
  ) {
    return
  }
  const rect = stage.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) {
    return
  }
  const padding = 32
  const availableWidth = Math.max(rect.width - padding * 2, 200)
  const availableHeight = Math.max(rect.height - padding * 2, 200)
  const scale = clampValue(
    Math.min(availableWidth / canvasWidth.value, availableHeight / canvasHeight.value),
    0.25,
    1.12,
  )
  zoom.value = scale
  panX.value = (rect.width - canvasWidth.value * scale) / 2
  panY.value = (rect.height - canvasHeight.value * scale) / 2
  animateCamera()
}

function zoomBy(factor: number): void {
  const stage = stageRef.value
  if (!stage) {
    return
  }
  const rect = stage.getBoundingClientRect()
  applyZoom(zoom.value * factor, rect.width / 2, rect.height / 2)
  animateCamera()
}

function locateRoot(): void {
  const rootItem = layout.value.nodes.find((item) => item.node.id === layout.value.rootId)
  const stage = stageRef.value
  if (!rootItem || !stage) {
    return
  }
  selectedNodeId.value = rootItem.node.id
  const rect = stage.getBoundingClientRect()
  const nextZoom = clampValue(Math.max(zoom.value, 0.9), 0.25, 2.4)
  zoom.value = nextZoom
  panX.value = rect.width / 2 - rootItem.x * nextZoom
  panY.value = rect.height / 2 - rootItem.y * nextZoom
  animateCamera()
}

function toggleGraphFullscreen(): void {
  if (graphFullscreen.value) {
    exitGraphFullscreen()
    return
  }
  previousBodyOverflow = document.body.style.overflow
  document.body.style.overflow = 'hidden'
  floatingPanelPos.value = null
  panelOffset.value = null
  graphFullscreen.value = true
  void nextTick(() => fitGraph())
}

function exitGraphFullscreen(): void {
  if (!graphFullscreen.value) {
    return
  }
  stopPanelDragListeners()
  graphFullscreen.value = false
  floatingPanelPos.value = null
  panelOffset.value = null
  panelDragState = null
  document.body.style.overflow = previousBodyOverflow ?? ''
  previousBodyOverflow = null
  void nextTick(() => fitGraph())
}

const FLOATING_PANEL_MARGIN = 12
const FLOATING_PANEL_DEFAULT_TOP = 104
const FLOATING_PANEL_DEFAULT_RIGHT = 84

/** 全屏悬浮详情窗的位置：默认贴在画布右侧空白处，拖动后使用自由位置 */
const floatingPanelStyle = computed(() => {
  if (!graphFullscreen.value) {
    return undefined
  }
  if (!floatingPanelPos.value) {
    const viewportWidth = document.documentElement.clientWidth
    const width = Math.min(320, Math.max(240, viewportWidth - FLOATING_PANEL_MARGIN * 2))
    return {
      left: `${Math.max(FLOATING_PANEL_MARGIN, viewportWidth - FLOATING_PANEL_DEFAULT_RIGHT - width)}px`,
      top: `${FLOATING_PANEL_DEFAULT_TOP}px`,
      right: 'auto',
    }
  }
  return {
    left: `${floatingPanelPos.value.left}px`,
    top: `${floatingPanelPos.value.top}px`,
    right: 'auto',
  }
})

function clampPanelPosition(
  panel: HTMLElement,
  left: number,
  top: number,
): { left: number; top: number } {
  const maxLeft = Math.max(
    FLOATING_PANEL_MARGIN,
    document.documentElement.clientWidth - panel.offsetWidth - FLOATING_PANEL_MARGIN,
  )
  const maxTop = Math.max(
    FLOATING_PANEL_MARGIN,
    document.documentElement.clientHeight - panel.offsetHeight - FLOATING_PANEL_MARGIN,
  )
  return {
    left: clampValue(left, FLOATING_PANEL_MARGIN, maxLeft),
    top: clampValue(top, FLOATING_PANEL_MARGIN, maxTop),
  }
}

function stopPanelDragListeners(): void {
  window.removeEventListener('pointermove', movePanelDrag)
  window.removeEventListener('pointerup', endPanelDrag)
  window.removeEventListener('pointercancel', endPanelDrag)
}

const panelDraggable = computed(() => graphFullscreen.value || viewMode.value === 'mainline')

const panelDragStyle = computed(() => {
  if (graphFullscreen.value) {
    return floatingPanelStyle.value
  }
  if (!panelOffset.value) {
    return undefined
  }
  return {
    transform: `translate(${panelOffset.value.x}px, ${panelOffset.value.y}px)`,
  }
})

watch(viewMode, () => {
  stopPanelDragListeners()
  panelDragState = null
  panelOffset.value = null
})

function startPanelDrag(event: PointerEvent): void {
  if (!panelDraggable.value || event.button !== 0) {
    return
  }
  if (event.target instanceof Element && event.target.closest('.panel-close')) {
    return
  }
  const panel = detailPanelRef.value
  if (!panel) {
    return
  }
  const rect = panel.getBoundingClientRect()
  const useFixed = graphFullscreen.value
  const originOffsetX = panelOffset.value?.x ?? 0
  const originOffsetY = panelOffset.value?.y ?? 0
  panelDragState = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    mode: useFixed ? 'fixed' : 'offset',
    originLeft: rect.left,
    originTop: rect.top,
    currentLeft: rect.left,
    currentTop: rect.top,
    originOffsetX,
    originOffsetY,
    naturalLeft: rect.left - originOffsetX,
    naturalTop: rect.top - originOffsetY,
    currentOffsetX: originOffsetX,
    currentOffsetY: originOffsetY,
  }
  if (useFixed) {
    floatingPanelPos.value = { left: rect.left, top: rect.top }
    panel.style.left = `${rect.left}px`
    panel.style.top = `${rect.top}px`
    panel.style.right = 'auto'
  }
  // 使用 window 级监听，确保指针移出标题栏后仍持续跟随鼠标
  stopPanelDragListeners()
  window.addEventListener('pointermove', movePanelDrag)
  window.addEventListener('pointerup', endPanelDrag)
  window.addEventListener('pointercancel', endPanelDrag)
  event.preventDefault()
}

function movePanelDrag(event: PointerEvent): void {
  if (!panelDragState || event.pointerId !== panelDragState.pointerId) {
    return
  }
  const panel = detailPanelRef.value
  if (!panel) {
    return
  }
  if (panelDragState.mode === 'fixed') {
    const next = clampPanelPosition(
      panel,
      panelDragState.originLeft + event.clientX - panelDragState.startX,
      panelDragState.originTop + event.clientY - panelDragState.startY,
    )
    panelDragState.currentLeft = next.left
    panelDragState.currentTop = next.top
    // 拖动中直接写入样式，避免每次指针移动触发整页重渲染导致跟手延迟
    panel.style.left = `${next.left}px`
    panel.style.top = `${next.top}px`
    return
  }
  const next = clampPanelPosition(
    panel,
    panelDragState.naturalLeft + panelDragState.originOffsetX + event.clientX - panelDragState.startX,
    panelDragState.naturalTop + panelDragState.originOffsetY + event.clientY - panelDragState.startY,
  )
  const nextOffsetX = next.left - panelDragState.naturalLeft
  const nextOffsetY = next.top - panelDragState.naturalTop
  panelDragState.currentOffsetX = nextOffsetX
  panelDragState.currentOffsetY = nextOffsetY
  panel.style.transform = `translate(${nextOffsetX}px, ${nextOffsetY}px)`
}

function endPanelDrag(event: PointerEvent): void {
  if (!panelDragState || event.pointerId !== panelDragState.pointerId) {
    return
  }
  const state = panelDragState
  panelDragState = null
  stopPanelDragListeners()
  if (state.mode === 'fixed') {
    floatingPanelPos.value = { left: state.currentLeft, top: state.currentTop }
  } else {
    panelOffset.value = { x: state.currentOffsetX, y: state.currentOffsetY }
  }
}

function handleFullscreenKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && graphFullscreen.value) {
    event.preventDefault()
    exitGraphFullscreen()
    return
  }
  if (event.defaultPrevented || event.repeat || isEditableTarget(event.target)) {
    return
  }
  if (matchesShortcut(event, 'graph.toggleDetailPanel') && showWorkspace.value) {
    event.preventDefault()
    toggleDetailPanel()
  }
}

function onStageWheel(event: WheelEvent): void {
  const stage = stageRef.value
  if (!stage) {
    return
  }
  const rect = stage.getBoundingClientRect()
  const pointerX = event.clientX - rect.left
  const pointerY = event.clientY - rect.top
  const factor = Math.exp(-event.deltaY * 0.0012)
  applyZoom(zoom.value * factor, pointerX, pointerY)
  cameraAnimated.value = false
}

function onStagePointerDown(event: PointerEvent): void {
  if (event.button !== 0) {
    return
  }
  if (!(event.target instanceof Element)) {
    return
  }
  if (
    event.target.closest(
      '[data-graph-node], [data-graph-more], [data-graph-control], [data-mainline-node], [data-mainline-edge]',
    )
  ) {
    return
  }
  const stage = stageRef.value
  if (!stage) {
    return
  }
  panState = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    originX: panX.value,
    originY: panY.value,
    moved: false,
  }
  isPanning.value = true
  suppressStageClick = false
  cameraAnimated.value = false
  stage.setPointerCapture(event.pointerId)
}

function onStagePointerMove(event: PointerEvent): void {
  if (!panState || event.pointerId !== panState.pointerId) {
    return
  }
  const deltaX = event.clientX - panState.startX
  const deltaY = event.clientY - panState.startY
  if (Math.hypot(deltaX, deltaY) > 4) {
    panState.moved = true
  }
  if (panState.moved) {
    panX.value = panState.originX + deltaX
    panY.value = panState.originY + deltaY
  }
}

function onStagePointerUp(event: PointerEvent): void {
  if (!panState || event.pointerId !== panState.pointerId) {
    return
  }
  if (panState.moved) {
    suppressStageClick = true
  }
  const stage = stageRef.value
  if (stage && stage.hasPointerCapture(event.pointerId)) {
    stage.releasePointerCapture(event.pointerId)
  }
  panState = null
  isPanning.value = false
}

function onStageClick(event: MouseEvent): void {
  if (suppressStageClick) {
    suppressStageClick = false
    return
  }
  if (!(event.target instanceof Element)) {
    return
  }
  if (
    event.target.closest(
      '[data-graph-node], [data-graph-more], [data-graph-control], [data-mainline-node], [data-mainline-edge]',
    )
  ) {
    return
  }
  if (viewMode.value === 'mainline') {
    clearMainlineSelection()
    return
  }
  clearSelection()
}

function selectNode(nodeId: number): void {
  if (nodeById.value.has(nodeId)) {
    selectedNodeId.value = nodeId
  }
}

function clearSelection(): void {
  selectedNodeId.value = null
}

function toggleNode(nodeId: number): void {
  const next = new Set(expandedIds.value)
  if (next.has(nodeId)) {
    next.delete(nodeId)
  } else {
    next.add(nodeId)
    const children = childrenByParent.value.get(nodeId) ?? []
    if (children.length > 0 && !childLimits.value.has(nodeId)) {
      const limits = new Map(childLimits.value)
      limits.set(nodeId, PAPER_GRAPH_DEFAULT_CHILD_LIMIT)
      childLimits.value = limits
    }
  }
  expandedIds.value = next
}

function showMore(parentId: number): void {
  const children = childrenByParent.value.get(parentId) ?? []
  const limits = new Map(childLimits.value)
  const current = limits.get(parentId) ?? PAPER_GRAPH_DEFAULT_CHILD_LIMIT
  limits.set(parentId, Math.min(children.length, current + PAPER_GRAPH_DEFAULT_CHILD_LIMIT))
  childLimits.value = limits
}

function expandSelectedBranch(): void {
  const selected = selectedNode.value
  if (!selected) {
    return
  }
  const children = childrenByParent.value.get(selected.id) ?? []
  if (children.length === 0) {
    return
  }
  const nextExpanded = new Set(expandedIds.value)
  nextExpanded.add(selected.id)
  expandedIds.value = nextExpanded
  const limits = new Map(childLimits.value)
  limits.set(selected.id, children.length)
  childLimits.value = limits
}

function collapseSelectedBranch(): void {
  const selected = selectedNode.value
  if (!selected || !expandedIds.value.has(selected.id)) {
    return
  }
  const next = new Set(expandedIds.value)
  next.delete(selected.id)
  expandedIds.value = next
}

function revealAndSelect(nodeId: number): void {
  const target = nodeById.value.get(nodeId)
  if (!target) {
    return
  }
  const nextExpanded = new Set(expandedIds.value)
  const nextLimits = new Map(childLimits.value)
  let child: PaperGraphNodeItem = target
  let parent = child.parentId === null ? undefined : nodeById.value.get(child.parentId)
  while (parent) {
    nextExpanded.add(parent.id)
    const siblings = childrenByParent.value.get(parent.id) ?? []
    const index = siblings.findIndex((item) => item.id === child.id)
    if (index >= 0) {
      const currentLimit = nextLimits.get(parent.id) ?? PAPER_GRAPH_DEFAULT_CHILD_LIMIT
      if (index + 1 > currentLimit) {
        nextLimits.set(parent.id, index + 1)
      }
    }
    child = parent
    parent = child.parentId === null ? undefined : nodeById.value.get(child.parentId)
  }
  expandedIds.value = nextExpanded
  childLimits.value = nextLimits
  selectedNodeId.value = nodeId
}

function switchViewMode(mode: 'hierarchy' | 'mainline'): void {
  if (viewMode.value === mode) {
    return
  }
  if (mode === 'mainline') {
    hierarchyCamera = { panX: panX.value, panY: panY.value, zoom: zoom.value }
    viewMode.value = 'mainline'
    selectedMainlineEdgeId.value = null
    if (!mainline.value && !mainlineLoading.value && projectId.value > 0 && selectedPaperId.value) {
      void loadPaperMainline(projectId.value, selectedPaperId.value)
    } else if (mainline.value?.status === 'READY' && projectId.value > 0 && selectedPaperId.value) {
      void loadMainlineRelatedNodes(projectId.value, selectedPaperId.value)
    }
    void nextTick(() => {
      if (viewMode.value === 'mainline' && canvasHasContent.value) {
        fitGraph()
      }
    })
    return
  }
  viewMode.value = 'hierarchy'
  const restored = hierarchyCamera
  hierarchyCamera = null
  void nextTick(() => {
    if (viewMode.value !== 'hierarchy') {
      return
    }
    if (restored) {
      zoom.value = restored.zoom
      panX.value = restored.panX
      panY.value = restored.panY
      animateCamera()
    } else {
      fitGraph()
    }
  })
}

function openEvidenceLocation(evidence: PaperGraphEvidenceItem): void {
  const paperId = selectedPaperId.value
  if (!paperId) {
    return
  }
  const target = buildPaperGraphEvidenceReaderTarget(evidence, paperId, projectId.value, {
    fromGlobal: route.name === 'knowledge-graph',
  })
  if (!target) {
    return
  }
  void router.push(target)
}

/** 当前选中节点是否可查看跨论文关联（仅正式图谱中支持的知识类型） */
function canShowCrossPaperView(node: PaperGraphNodeItem | null): boolean {
  if (!node || currentGraph.value?.scope !== 'FORMAL') {
    return false
  }
  return CROSS_PAPER_KNOWLEDGE_TYPES.has(node.knowledgeType)
}

function openCrossPaperView(): void {
  if (!selectedNode.value || !selectedPaperId.value || !canShowCrossPaperView(selectedNode.value)) {
    return
  }
  crossPaperDialogVisible.value = true
}

/** 弹框中选择「单篇查看」：沿用现有节点证据定位到当前论文阅读器 */
function handleCrossPaperSingleView(): void {
  const evidence = selectedNodeEvidences.value.find(
    (item) => item.pageNumber !== null && item.pageNumber !== undefined,
  )
  if (evidence) {
    openEvidenceLocation(evidence)
    return
  }
  ElMessage.info('当前节点暂无带页码的原文证据，可在右侧详情查看节点说明与证据内容')
}

/** 弹框中确认联合查看：进入独立联合阅读页面 */
function handleCrossPaperConfirm(paperIds: number[]): void {
  const sourcePaperId = selectedPaperId.value
  const nodeId = selectedNodeId.value
  const targetProjectId = projectId.value
  if (!sourcePaperId || !nodeId || !targetProjectId) {
    return
  }
  void router.push({
    name: 'joint-reading',
    query: {
      projectId: String(targetProjectId),
      paperId: String(sourcePaperId),
      nodeId: String(nodeId),
      papers: paperIds.join(','),
      from: isProjectContext.value ? 'project' : 'global',
    },
  })
}

/** 从研究主线方法节点的关联论文进入联合阅读：复用已保存研究关系，不调用 AI */
function openMainlineRelatedJointReading(payload: {
  relatedPaperId: number
  nodeId: number | null
}): void {
  const targetProjectId = projectId.value
  const corePaperId = selectedPaperId.value
  const relatedPaperId = payload.relatedPaperId
  if (!targetProjectId || !corePaperId || !relatedPaperId) {
    return
  }
  const query: Record<string, string> = {
    mode: 'relation',
    projectId: String(targetProjectId),
    paperId: String(corePaperId),
    papers: [corePaperId, relatedPaperId].join(','),
    from: isProjectContext.value ? 'project' : 'global',
  }
  if (payload.nodeId) {
    query.mainlineNodeId = String(payload.nodeId)
  }
  void router.push({ name: 'joint-reading', query })
}

// ------------------------------------------------------------------ 论文与项目加载

async function loadProjects(): Promise<void> {
  projectsLoading.value = true
  errorMessage.value = ''
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: PROJECT_PAGE_SIZE })
    projects.value = result.records
    if (result.records.length === 0) {
      selectedProjectId.value = 0
      return
    }
    const queryProjectId = readPositiveNumber(route.query.projectId)
    if (queryProjectId > 0 && result.records.some((project) => project.id === queryProjectId)) {
      selectedProjectId.value = queryProjectId
      return
    }
    selectedProjectId.value = await pickDefault(result.records)
  } catch (error) {
    projects.value = []
    errorMessage.value = resolveErrorMessage(error, '项目列表加载失败，请稍后重试')
  } finally {
    projectsLoading.value = false
  }
}

async function loadPaperDetail(paperId: number): Promise<void> {
  paperDetailLoading.value = true
  try {
    const detail = await fetchPaper(paperId)
    if (selectedPaperId.value === paperId) {
      paperDetail.value = detail
    }
  } catch {
    if (selectedPaperId.value === paperId) {
      paperDetail.value = null
    }
  } finally {
    if (selectedPaperId.value === paperId) {
      paperDetailLoading.value = false
    }
  }
}

async function loadPapers(targetProjectId: number): Promise<void> {
  papersLoading.value = true
  paperError.value = ''
  try {
    const [result, directory, currentCore] = await Promise.all([
      fetchProjectPapers(targetProjectId, {
        pageNum: 1,
        pageSize: PAPER_PAGE_SIZE,
      }),
      fetchPaperDirectory(targetProjectId).catch(() => [] as PaperDirectoryItem[]),
      fetchCurrentCorePaper(targetProjectId).catch(() => null),
    ])
    if (projectId.value !== targetProjectId) {
      return
    }
    papers.value = result.records
    paperDirectory.value = directory
    currentCorePaperId.value = currentCore?.paperId ?? null
    if (result.records.length === 0) {
      selectedCorePaperId.value = null
      selectedPaperId.value = null
      return
    }
    const queryPaperId = readPositiveNumber(route.query.paperId)
    const matched = result.records.find((paper) => paper.paperId === queryPaperId)
    const completed = result.records.find((paper) => paper.parseStatus === 'COMPLETED')
    const currentCoreExists =
      currentCorePaperId.value !== null
      && (directory.some((core) => core.paperId === currentCorePaperId.value)
        || result.records.some((paper) => paper.paperId === currentCorePaperId.value))
    const nextPaperId = matched?.paperId
      ?? (currentCoreExists ? currentCorePaperId.value : null)
      ?? completed?.paperId
      ?? result.records[0].paperId
    selectedCorePaperId.value = findCoreIdForPaper(nextPaperId) ?? nextPaperId
    if (selectedPaperId.value === nextPaperId) {
      void loadPaperDetail(nextPaperId)
      const item = result.records.find((paper) => paper.paperId === nextPaperId)
      if (item?.parseStatus === 'COMPLETED') {
        void loadPaperGraph(targetProjectId, nextPaperId)
        void loadPaperMainline(targetProjectId, nextPaperId)
      } else {
        clearGraphData()
      }
    } else {
      selectedPaperId.value = nextPaperId
    }
  } catch (error) {
    if (projectId.value !== targetProjectId) {
      return
    }
    papers.value = []
    paperDirectory.value = []
    paperError.value = resolveErrorMessage(error, '项目文献加载失败，请稍后重试')
    currentCorePaperId.value = null
    selectedCorePaperId.value = null
    selectedPaperId.value = null
  } finally {
    if (projectId.value === targetProjectId) {
      papersLoading.value = false
    }
  }
}

function reloadPapers(): void {
  if (projectId.value > 0) {
    void loadPapers(projectId.value)
  }
}

watch(
  projectId,
  (value) => {
    clearGraphData()
    if (value <= 0) {
      papers.value = []
      paperDirectory.value = []
      currentCorePaperId.value = null
      selectedCorePaperId.value = null
      selectedPaperId.value = null
      papersLoading.value = false
      paperError.value = ''
      return
    }
    if (!isProjectContext.value) {
      remember(value)
    }
    void loadPapers(value)
  },
  { immediate: true },
)

watch(selectedPaperId, (value) => {
  paperDetail.value = null
  if (!value) {
    paperDetailLoading.value = false
    clearGraphData()
    return
  }
  const coreId = findCoreIdForPaper(value)
  if (coreId && coreId !== selectedCorePaperId.value) {
    selectedCorePaperId.value = coreId
  }
  void loadPaperDetail(value)
  if (selectedPaperItem.value?.parseStatus === 'COMPLETED') {
    void loadPaperGraph(projectId.value, value)
    void loadPaperMainline(projectId.value, value)
  } else {
    clearGraphData()
  }
})

watch(
  () => route.query.projectId,
  (value) => {
    if (isProjectContext.value) {
      return
    }
    const nextProjectId = readPositiveNumber(value)
    if (
      nextProjectId > 0 &&
      nextProjectId !== selectedProjectId.value &&
      projects.value.some((project) => project.id === nextProjectId)
    ) {
      selectedProjectId.value = nextProjectId
    }
  },
)

watch(
  () => route.query.paperId,
  (value) => {
    const nextPaperId = readPositiveNumber(value)
    if (
      nextPaperId > 0 &&
      nextPaperId !== selectedPaperId.value &&
      (papers.value.some((paper) => paper.paperId === nextPaperId) || findDirectoryPaper(nextPaperId))
    ) {
      selectedCorePaperId.value = findCoreIdForPaper(nextPaperId) ?? nextPaperId
      selectedPaperId.value = nextPaperId
    }
  },
)

onMounted(() => {
  window.addEventListener('keydown', handleFullscreenKeydown)
  if (!isProjectContext.value) {
    void loadProjects()
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleFullscreenKeydown)
  stopPanelDragListeners()
  panelDragState = null
  if (graphFullscreen.value) {
    document.body.style.overflow = previousBodyOverflow ?? ''
    previousBodyOverflow = null
    graphFullscreen.value = false
  }
  clearPollTimer()
  clearMainlinePoll()
  clearCameraTimer()
})
</script>

<template>
  <section class="paper-graph-page">
    <header class="page-header">
      <div class="header-text">
        <p class="eyebrow">Paper Knowledge Graph</p>
        <h2 class="page-title">知识图谱</h2>
        <p class="page-desc">
          以单篇研究论文为中心，按研究背景、研究方法、实验结果、不足与局限四大板块组织知识结构。
        </p>
      </div>
      <div class="paper-picker" aria-label="选择论文">
        <div v-if="!isProjectContext" class="picker-field picker-project">
          <span class="picker-label">项目</span>
          <el-select
            :model-value="selectedProjectId > 0 ? selectedProjectId : undefined"
            class="picker-select"
            placeholder="选择项目"
            filterable
            fit-input-width
            :loading="projectsLoading"
            @change="handleProjectSelectChange"
          >
            <el-option
              v-for="project in projects"
              :key="project.id"
              :value="project.id"
              :label="project.name"
            />
          </el-select>
        </div>
        <div class="picker-field picker-core">
          <span class="picker-label">上传 PDF</span>
          <el-select
            v-model="selectedCorePaperId"
            class="picker-select"
            placeholder="选择用户上传的 PDF"
            filterable
            fit-input-width
            :loading="papersLoading"
            :disabled="corePaperOptions.length === 0"
            @change="handleCorePaperChange"
          >
            <el-option
              v-for="core in corePaperOptions"
              :key="core.paperId"
              :value="core.paperId"
              :label="paperOptionLabel(core)"
            />
          </el-select>
        </div>
        <div class="picker-field picker-target">
          <span class="picker-label">查看对象</span>
          <el-select
            v-model="selectedPaperId"
            class="picker-select"
            placeholder="选择本论文或关联文献"
            filterable
            fit-input-width
            :disabled="!selectedCorePaperId"
          >
            <el-option
              v-if="selectedCorePaperId"
              :value="selectedCorePaperId"
              label="本论文（上传 PDF）"
            />
            <template v-if="selectedCoreReferences.length > 0">
              <el-option
                v-for="ref in selectedCoreReferences"
                :key="ref.paperId"
                :value="ref.paperId"
                :label="paperOptionLabel(ref)"
              />
            </template>
          </el-select>
        </div>
        <el-button
          v-if="selectedPaperId"
          class="picker-action"
          type="primary"
          plain
          @click="referencePaperDialogVisible = true"
        >
          引用论文
        </el-button>
        <el-button
          v-if="selectedPaperId && currentCorePaperId !== selectedPaperId"
          class="picker-action"
          :loading="settingCorePaper"
          @click="handleSetCurrentCore"
        >
          设为当前核心论文
        </el-button>
        <span
          v-else-if="selectedPaperId && currentCorePaperId === selectedPaperId"
          class="core-role-tag"
          title="当前研究任务的核心论文角色单独保存，不改变论文实体身份"
        >
          当前核心论文
        </span>
      </div>
    </header>

    <div v-if="showProjectLoading || papersLoading" class="state-card">
      <LoadingSkeleton :rows="5" />
    </div>
    <div v-else-if="errorMessage" class="state-card">
      <ErrorState :message="errorMessage" @retry="loadProjects" />
    </div>
    <div v-else-if="paperError" class="state-card">
      <ErrorState :message="paperError" @retry="reloadPapers" />
    </div>
    <div v-else-if="showNoProjects" class="state-card">
      <EmptyState
        title="暂无项目"
        description="创建项目并上传文献后，即可按论文查看单篇知识图谱"
      />
    </div>
    <div v-else-if="showNoPapers" class="state-card">
      <EmptyState
        title="本项目暂无文献"
        description="请先在项目文献中上传并解析 PDF，再回到这里查看单篇论文知识图谱"
      />
    </div>
    <div v-else-if="showUnparsedPaper" class="state-card">
      <EmptyState
        title="文献尚未解析完成"
        description="等待文献解析完成后，才能以该论文为中心构建单篇知识图谱"
      />
    </div>

    <div v-else-if="showWorkspace" class="workspace-body">
      <div class="canvas-card" :class="{ 'is-fullscreen': graphFullscreen }">
        <div class="canvas-head">
          <div class="canvas-head-main">
            <div class="view-mode-switch" role="tablist" aria-label="图谱视图">
              <button
                type="button"
                role="tab"
                class="view-mode-btn"
                :class="{ 'is-active': viewMode === 'hierarchy' }"
                :aria-selected="viewMode === 'hierarchy'"
                @click="switchViewMode('hierarchy')"
              >
                层级视图
              </button>
              <button
                type="button"
                role="tab"
                class="view-mode-btn"
                :class="{ 'is-active': viewMode === 'mainline' }"
                :aria-selected="viewMode === 'mainline'"
                @click="switchViewMode('mainline')"
              >
                研究主线视图
              </button>
            </div>
            <span class="canvas-eyebrow">
              {{ viewMode === 'hierarchy' ? '论文知识结构' : '研究问题 → 方法 → 实验 → 结果 → 结论' }}
            </span>
            <span
              v-if="viewMode === 'hierarchy' && currentGraph"
              class="source-tag"
              :class="currentGraph.scope === 'FORMAL' ? 'is-formal' : 'is-draft'"
            >
              {{ graphSourceLabel }}
            </span>
            <span v-if="viewMode === 'mainline' && mainline" class="source-tag is-formal">
              版本 v{{ mainline.versionNo }}
            </span>
          </div>
          <div class="canvas-head-side">
            <template v-if="viewMode === 'mainline'">
              <el-select
                v-if="mainline && mainline.versions.length > 1"
                :model-value="mainline.mainlineId"
                size="small"
                class="mainline-version-select"
                aria-label="研究主线版本"
                @change="handleRestoreMainlineVersion"
              >
                <el-option
                  v-for="version in mainline.versions"
                  :key="version.id"
                  :label="mainlineVersionOptionLabel(version)"
                  :value="version.id"
                  :disabled="version.status === 'GENERATING'"
                />
              </el-select>
              <span v-if="mainlineReady" class="graph-stat">
                {{ mainline?.nodeCount ?? 0 }} 节点 · {{ mainline?.edgeCount ?? 0 }} 连接 · {{ mainline?.evidenceCount ?? 0 }} 证据
              </span>
              <button
                v-if="mainlineEditable"
                type="button"
                class="approve-graph-btn"
                @click="openCreateMainlineNode"
              >
                新增节点
              </button>
              <el-button
                v-if="mainlineEditable"
                size="small"
                type="primary"
                plain
                @click="openCreateMainlineEdge"
              >
                新增连接
              </el-button>
              <el-button
                v-if="mainlineReady && !mainlineBusy"
                size="small"
                type="primary"
                plain
                @click="handleGenerateMainline"
              >
                重新生成
              </el-button>
            </template>
            <template v-else>
            <div
              v-if="sourceOptions.length > 1"
              class="source-switch"
              role="tablist"
              aria-label="图谱来源"
            >
              <button
                v-for="option in sourceOptions"
                :key="option.value"
                type="button"
                role="tab"
                class="source-switch-btn"
                :class="{ 'is-active': displaySource === option.value }"
                :aria-selected="displaySource === option.value"
                @click="switchSource(option.value)"
              >
                {{ option.label }}
                <span class="source-switch-hint">{{ option.hint }}</span>
              </button>
            </div>
            <span v-if="graphReady && currentGraph" class="graph-stat">
              {{ currentGraph.nodeCount }} 节点 · {{ currentGraph.relationCount }} 关系 · {{ currentGraph.evidenceCount }} 证据
            </span>
            <button
              v-if="canApproveDraft"
              type="button"
              class="approve-graph-btn"
              :disabled="approvingDraft"
              @click="handleApproveDraft"
            >
              {{ approvingDraft ? '审核中…' : '审核通过并生成正式图谱' }}
            </button>
            </template>
          </div>
        </div>

        <div class="canvas-body">
          <template v-if="viewMode === 'mainline'">
            <div v-if="mainlineStaleVisible" class="mainline-stale-banner" role="status">
              <span>{{ mainline?.staleReason || '层级图谱已更新，当前研究主线可能不是最新版本。' }}</span>
              <div class="mainline-stale-actions">
                <button
                  type="button"
                  class="stale-btn is-primary"
                  :disabled="mainlineBusy"
                  @click="handleGenerateMainline"
                >
                  {{ mainlineBusy ? '生成中…' : '重新生成' }}
                </button>
                <button
                  type="button"
                  class="stale-btn"
                  @click="mainlineStaleDismissed = true"
                >
                  暂不更新
                </button>
              </div>
            </div>
            <div v-if="mainlineLoading" class="graph-state">
              <LoadingSkeleton :rows="5" />
            </div>
            <div v-else-if="mainlineError && !mainline" class="graph-state">
              <ErrorState :message="mainlineError" @retry="loadPaperMainline(projectId, selectedPaperId ?? 0)" />
            </div>
            <div v-else-if="mainlineBusy" class="graph-state">
              <LoadingSkeleton :rows="4" />
              <p class="graph-state-note">正在生成研究主线，完成后会自动刷新…</p>
            </div>
            <div v-else-if="mainlineFailed" class="graph-state">
              <EmptyState
                title="研究主线生成失败"
                :description="mainline?.errorMessage || '本次生成未产生可用的研究主线，请检查论文正式图谱后重试。'"
              >
                <el-button size="small" @click="loadPaperMainline(projectId, selectedPaperId ?? 0)">
                  重新加载
                </el-button>
                <el-button size="small" type="primary" @click="handleGenerateMainline">
                  重新生成研究主线
                </el-button>
              </EmptyState>
            </div>
            <div v-else-if="!mainline" class="graph-state">
              <EmptyState
                title="尚未生成研究主线"
                :description="formalGraph
                  ? '研究主线独立于层级图谱，仅在你主动点击后生成；将优先读取现有正式图谱内容，必要时补充论文原文。'
                  : '请先审核通过层级图谱并生成正式图谱，再生成研究主线。'"
              >
                <el-button size="small" @click="loadPaperMainline(projectId, selectedPaperId ?? 0)">
                  重新加载
                </el-button>
                <el-button
                  size="small"
                  type="primary"
                  :disabled="!formalGraph"
                  :loading="mainlineGenerating"
                  @click="handleGenerateMainline"
                >
                  生成研究主线
                </el-button>
              </EmptyState>
            </div>
            <div
              v-else
              ref="stageRef"
              class="graph-stage mainline-stage"
              :class="{ 'is-panning': isPanning }"
              @pointerdown="onStagePointerDown"
              @pointermove="onStagePointerMove"
              @pointerup="onStagePointerUp"
              @pointercancel="onStagePointerUp"
              @wheel.prevent="onStageWheel"
              @click="onStageClick"
            >
              <div class="graph-world" :class="{ 'is-animated': cameraAnimated }" :style="worldStyle">
                <div
                  v-for="band in mainlineLayout.bands"
                  :key="`band-${band.stage}`"
                  class="mainline-band"
                  :class="[`tone-${band.stage.toLowerCase()}`, { 'is-empty': band.empty }]"
                  :style="{
                    left: `${band.x}px`,
                    top: `${band.y}px`,
                    width: `${band.width}px`,
                    height: `${band.height}px`,
                  }"
                >
                  <div class="mainline-band-label">
                    <span class="mainline-band-title">
                      <span class="legend-dot" aria-hidden="true"></span>
                      <strong>{{ band.label }}</strong>
                    </span>
                    <small>{{ band.summary }}</small>
                    <span v-if="band.empty" class="mainline-band-empty">论文暂无该阶段内容</span>
                  </div>
                </div>

                <svg
                  class="mainline-edges"
                  :width="mainlineLayout.width"
                  :height="mainlineLayout.height"
                  :viewBox="worldViewBox"
                  aria-hidden="true"
                >
                  <defs>
                    <marker
                      id="mainline-arrow"
                      viewBox="0 0 10 10"
                      refX="8"
                      refY="5"
                      markerWidth="7"
                      markerHeight="7"
                      orient="auto-start-reverse"
                    >
                      <path d="M 0 1 L 9 5 L 0 9 z" class="mainline-arrow-head" />
                    </marker>
                    <marker
                      id="mainline-arrow-active"
                      viewBox="0 0 10 10"
                      refX="8"
                      refY="5"
                      markerWidth="7"
                      markerHeight="7"
                      orient="auto-start-reverse"
                    >
                      <path d="M 0 1 L 9 5 L 0 9 z" class="mainline-arrow-head is-active" />
                    </marker>
                    <marker
                      id="mainline-arrow-verify"
                      viewBox="0 0 10 10"
                      refX="8"
                      refY="5"
                      markerWidth="7"
                      markerHeight="7"
                      orient="auto-start-reverse"
                    >
                      <path d="M 0 1 L 9 5 L 0 9 z" class="mainline-arrow-head is-verify" />
                    </marker>
                  </defs>
                  <g v-for="edge in mainlineVisibleEdges" :key="`mainline-edge-${edge.edge.id}`">
                    <path
                      class="mainline-edge-hit"
                      :d="edge.path"
                      data-mainline-edge
                      @pointerdown.stop
                      @click.stop="selectMainlineEdge(edge.edge.id)"
                    />
                    <path
                      class="mainline-edge"
                      :class="[
                        `is-${edge.kind}`,
                        {
                          'is-active': selectedMainlineEdgeId === edge.edge.id,
                          'is-verify': edge.edge.edgeType === 'VERIFY',
                          'is-pending': edge.edge.needsConfirmation && mainlineEditable,
                        },
                      ]"
                      :d="edge.path"
                      :marker-end="mainlineEdgeMarker(edge)"
                    />
                  </g>
                </svg>

                <template v-for="edge in mainlineVisibleEdges" :key="`mainline-edge-label-${edge.edge.id}`">
                  <button
                    v-if="selectedMainlineEdgeId === edge.edge.id && mainlineEdgeLabelText(edge)"
                    type="button"
                    class="mainline-edge-label"
                    :class="[
                      {
                        'is-active': selectedMainlineEdgeId === edge.edge.id,
                        'is-verify': edge.edge.edgeType === 'VERIFY',
                      },
                    ]"
                    :style="mainlineEdgeLabelStyle(edge)"
                    :title="edge.edge.description || mainlineEdgeLabelText(edge) || paperMainlineEdgeLabel(edge.edge.edgeType)"
                    data-mainline-edge
                    @pointerdown.stop
                    @click.stop="selectMainlineEdge(edge.edge.id)"
                  >
                    {{ mainlineEdgeLabelText(edge) }}
                  </button>
                </template>

                <div
                  v-for="item in mainlineLayout.nodes"
                  :key="`mainline-node-${item.node.id}`"
                  class="mainline-node"
                  :class="mainlineNodeClasses(item)"
                  :style="mainlineNodeStyle(item)"
                  role="button"
                  tabindex="0"
                  :aria-label="`${paperMainlineStageLabel(item.node.stage)}：${item.node.title}`"
                  :title="item.node.title"
                  data-mainline-node
                  @click.stop="selectMainlineNode(item.node.id)"
                  @keydown.enter.prevent="selectMainlineNode(item.node.id)"
                  @keydown.space.prevent="selectMainlineNode(item.node.id)"
                >
                  <div class="mainline-node-head">
                    <span class="mainline-node-stage">{{ paperMainlineStageLabel(item.node.stage) }}</span>
                    <span
                      v-if="item.node.needsConfirmation && mainlineReady"
                      class="mini-badge is-pending"
                    >
                      待确认
                    </span>
                  </div>
                  <span class="mainline-node-title">{{ item.node.title }}</span>
                  <div class="mainline-node-foot">
                    <span
                      v-if="item.node.methodMark"
                      class="mark-badge"
                      :class="paperMainlineMarkTone(item.node.methodMark)"
                    >
                      {{ paperMainlineMarkLabel(item.node.methodMark) }}
                    </span>
                    <span
                      v-if="mainlineNodeRelatedCount(item.node.id) > 0"
                      class="mainline-node-related-badge"
                      :class="{ 'is-pending': mainlineNodeRelatedPending(item.node.id) }"
                      :title="
                        mainlineNodeRelatedPending(item.node.id)
                          ? '存在待确认的研究关系，点击节点在右侧查看关联论文与双方证据'
                          : '点击节点在右侧查看关联论文与双方证据'
                      "
                    >
                      关联 {{ mainlineNodeRelatedCount(item.node.id) }}
                      <template v-if="mainlineNodeRelatedPending(item.node.id)"> · 待确认</template>
                    </span>
                    <span v-if="item.node.summary" class="mainline-node-summary">
                      {{ item.node.summary }}
                    </span>
                  </div>
                </div>
              </div>

              <div class="graph-legend mainline-legend" data-graph-control aria-label="研究主线图例">
                <span v-for="stage in PAPER_MAINLINE_STAGES" :key="stage.stage" class="legend-entry">
                  <span class="legend-dot" :class="`tone-${stage.stage.toLowerCase()}`"></span>{{ stage.label }}
                </span>
                <span class="legend-divider" aria-hidden="true"></span>
                <span class="legend-entry">
                  <span class="legend-line" aria-hidden="true"></span>流程连接
                </span>
                <span class="legend-entry">
                  <span class="legend-line is-verify" aria-hidden="true"></span>验证关联
                </span>
                <span class="legend-entry">
                  <span class="legend-pending" aria-hidden="true"></span>待确认
                </span>
              </div>

              <div class="graph-toolbar" data-graph-control role="toolbar" aria-label="研究主流程图控制">
                <button
                  type="button"
                  class="toolbar-btn"
                  :class="{ 'is-active': graphFullscreen }"
                  :title="graphFullscreen ? '退出整页展示' : '整页展示图谱'"
                  :aria-label="graphFullscreen ? '退出整页展示' : '整页展示图谱'"
                  :aria-pressed="graphFullscreen"
                  @click="toggleGraphFullscreen"
                >
                  <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                    <path
                      d="M9.5 2.5h4v4M6.5 13.5h-4v-4M13.5 2.5L9 7M2.5 13.5L7 9"
                      stroke="currentColor"
                      stroke-width="1.5"
                      stroke-linecap="round"
                      stroke-linejoin="round"
                    />
                  </svg>
                </button>
                <button
                  type="button"
                  class="toolbar-btn"
                  :class="{ 'is-active': detailPanelShown }"
                  :title="detailPanelToggleTitle"
                  :aria-label="detailPanelToggleLabel"
                  :aria-pressed="detailPanelShown"
                  @click="toggleDetailPanel"
                >
                  <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                    <rect x="2" y="2.5" width="12" height="11" rx="2" stroke="currentColor" stroke-width="1.4" />
                    <path d="M9.5 2.5v11" stroke="currentColor" stroke-width="1.4" />
                  </svg>
                </button>
                <span class="toolbar-divider" aria-hidden="true"></span>
                <button
                  type="button"
                  class="toolbar-btn"
                  title="适应画布"
                  aria-label="适应画布"
                  @click="fitGraph"
                >
                  <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                    <path
                      d="M2.5 6V3.5a1 1 0 0 1 1-1H6M10 2.5h2.5a1 1 0 0 1 1 1V6M13.5 10v2.5a1 1 0 0 1-1 1H10M6 13.5H3.5a1 1 0 0 1-1-1V10"
                      stroke="currentColor"
                      stroke-width="1.4"
                      stroke-linecap="round"
                      stroke-linejoin="round"
                    />
                  </svg>
                </button>
                <span class="toolbar-divider" aria-hidden="true"></span>
                <button
                  type="button"
                  class="toolbar-btn"
                  title="放大"
                  aria-label="放大"
                  @click="zoomBy(1.2)"
                >
                  <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                    <path d="M8 3.5v9M3.5 8h9" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
                  </svg>
                </button>
                <span class="zoom-readout" title="当前缩放比例">{{ zoomPercent }}%</span>
                <button
                  type="button"
                  class="toolbar-btn"
                  title="缩小"
                  aria-label="缩小"
                  @click="zoomBy(1 / 1.2)"
                >
                  <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                    <path d="M3.5 8h9" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
                  </svg>
                </button>
              </div>
            </div>
            <div v-if="mainlineError && mainline" class="mainline-inline-error" role="alert">
              {{ mainlineError }}
            </div>
          </template>
          <template v-else>
          <div v-if="graphLoading" class="graph-state">
            <LoadingSkeleton :rows="5" />
          </div>
          <div v-else-if="graphError" class="graph-state">
            <ErrorState :message="graphError" @retry="reloadCurrentGraph" />
          </div>
          <div v-else-if="graphGenerating" class="graph-state">
            <LoadingSkeleton :rows="4" />
            <p class="graph-state-note">正在生成论文知识图谱草稿，请稍候…</p>
          </div>
          <div v-else-if="graphFailed" class="graph-state">
            <EmptyState
              title="知识图谱草稿生成失败"
              description="本次解析未生成可用图谱，可重新生成或稍后重新加载。"
            >
              <el-button size="small" @click="reloadCurrentGraph">重新加载</el-button>
              <el-button
                size="small"
                type="primary"
                :loading="regenerating"
                @click="handleRegenerateGraph"
              >
                重新生成知识图谱
              </el-button>
            </EmptyState>
          </div>
          <div v-else-if="!currentGraph" class="graph-state">
            <EmptyState
              title="尚未生成知识图谱"
              description="该论文尚未生成单篇知识图谱草稿；点击下方按钮按需生成，审核通过后成为正式图谱。"
            >
              <el-button size="small" @click="reloadCurrentGraph">重新加载</el-button>
              <el-button
                size="small"
                type="primary"
                :loading="regenerating"
                @click="handleRegenerateGraph"
              >
                生成知识图谱
              </el-button>
            </EmptyState>
          </div>
          <div v-else-if="!graphHasNodes" class="graph-state">
            <EmptyState
              title="图谱暂无节点"
              description="当前图谱草稿尚未包含可用知识节点，可重新生成或稍后重新加载。"
            >
              <el-button size="small" @click="reloadCurrentGraph">重新加载</el-button>
              <el-button
                size="small"
                type="primary"
                :loading="regenerating"
                @click="handleRegenerateGraph"
              >
                重新生成知识图谱
              </el-button>
            </EmptyState>
          </div>

          <div
            v-else
            ref="stageRef"
            class="graph-stage"
            :class="{ 'is-panning': isPanning }"
            @pointerdown="onStagePointerDown"
            @pointermove="onStagePointerMove"
            @pointerup="onStagePointerUp"
            @pointercancel="onStagePointerUp"
            @wheel.prevent="onStageWheel"
            @click="onStageClick"
          >
            <div class="graph-world" :class="{ 'is-animated': cameraAnimated }" :style="worldStyle">
                <svg
                  class="graph-edges"
                  :width="layout.width"
                  :height="layout.height"
                  :viewBox="worldViewBox"
                  aria-hidden="true"
                >
                <path
                  v-for="edge in layout.edges"
                  :key="edge.id"
                  class="graph-edge"
                  :class="{ 'is-active': activeEdgeIds.has(edge.id) }"
                  :d="edge.path"
                />
              </svg>

              <div
                v-for="item in layout.nodes"
                :key="`node-${item.node.id}`"
                class="graph-node"
                :class="nodeClasses(item)"
                :style="nodeStyle(item)"
                role="button"
                tabindex="0"
                :aria-label="`${nodeTypeLabel(item.node)}：${item.node.title}`"
                :title="item.node.title"
                data-graph-node
                @click.stop="selectNode(item.node.id)"
                @keydown.enter.prevent="selectNode(item.node.id)"
                @keydown.space.prevent="selectNode(item.node.id)"
              >
                <template v-if="item.node.knowledgeType === 'PAPER'">
                  <span class="node-kicker">当前论文</span>
                  <span class="node-title">{{ item.node.title }}</span>
                  <span v-if="paperMeta" class="node-meta">{{ paperMeta }}</span>
                </template>

                <template v-else-if="item.node.knowledgeType === 'BOARD'">
                  <div class="node-head">
                    <span class="node-type">一级板块</span>
                    <span v-if="item.node.needsConfirmation && graphEditable" class="mini-badge is-pending">待确认</span>
                  </div>
                  <span class="node-title">{{ item.node.title }}</span>
                  <div class="node-foot">
                    <span class="node-sub">
                      {{ item.totalChildren > 0 ? `${item.totalChildren} 个知识节点` : '暂无知识节点' }}
                    </span>
                    <button
                      v-if="item.hasChildren"
                      type="button"
                      class="node-toggle"
                      :aria-label="item.expanded ? '折叠分支' : '展开分支'"
                      :aria-expanded="item.expanded"
                      @click.stop="toggleNode(item.node.id)"
                    >
                      <svg
                        class="toggle-icon"
                        :class="{ 'is-open': item.expanded }"
                        viewBox="0 0 16 16"
                        fill="none"
                        aria-hidden="true"
                      >
                        <path
                          d="M4 6l4 4 4-4"
                          stroke="currentColor"
                          stroke-width="1.5"
                          stroke-linecap="round"
                          stroke-linejoin="round"
                        />
                      </svg>
                    </button>
                  </div>
                </template>

                <template v-else>
                  <div class="node-head">
                    <span class="node-type">{{ nodeTypeLabel(item.node) }}</span>
                    <span class="node-badges">
                      <span v-if="item.node.claimNature === 'AI_ANALYSIS'" class="mini-badge is-ai">AI 分析</span>
                      <span v-if="item.node.needsConfirmation && graphEditable" class="mini-badge is-pending">待确认</span>
                    </span>
                  </div>
                  <span class="node-title">{{ item.node.title }}</span>
                  <div class="node-foot">
                    <span class="node-sub">
                      {{
                        item.node.methodNature
                          ? paperGraphMethodNatureLabel(item.node.methodNature)
                          : item.totalChildren > 0
                            ? `${item.totalChildren} 个子节点`
                            : ''
                      }}
                    </span>
                    <button
                      v-if="item.hasChildren"
                      type="button"
                      class="node-toggle"
                      :aria-label="item.expanded ? '折叠分支' : '展开分支'"
                      :aria-expanded="item.expanded"
                      @click.stop="toggleNode(item.node.id)"
                    >
                      <svg
                        class="toggle-icon"
                        :class="{ 'is-open': item.expanded }"
                        viewBox="0 0 16 16"
                        fill="none"
                        aria-hidden="true"
                      >
                        <path
                          d="M4 6l4 4 4-4"
                          stroke="currentColor"
                          stroke-width="1.5"
                          stroke-linecap="round"
                          stroke-linejoin="round"
                        />
                      </svg>
                    </button>
                  </div>
                </template>
              </div>

              <button
                v-for="item in layout.moreItems"
                :key="`more-${item.parentId}`"
                type="button"
                class="graph-more"
                :style="moreStyle(item)"
                data-graph-more
                @click.stop="showMore(item.parentId)"
              >
                显示更多 +{{ item.hiddenCount }}
              </button>
            </div>

            <div class="graph-legend" data-graph-control aria-label="图谱图例">
              <span v-for="board in PAPER_GRAPH_BOARDS" :key="board.key" class="legend-entry">
                <span class="legend-dot" :class="`tone-${board.key}`"></span>{{ board.label }}
              </span>
              <span class="legend-divider" aria-hidden="true"></span>
              <span class="legend-entry">
                <span class="legend-line" aria-hidden="true"></span>层级归属
              </span>
              <span v-if="graphEditable" class="legend-entry">
                <span class="legend-pending" aria-hidden="true"></span>待确认（草稿）
              </span>
              <span class="legend-entry">
                <span class="legend-ai" aria-hidden="true">AI</span>AI 分析
              </span>
            </div>

            <div class="graph-toolbar" data-graph-control role="toolbar" aria-label="图谱画布控制">
              <button
                type="button"
                class="toolbar-btn"
                :class="{ 'is-active': graphFullscreen }"
                :title="graphFullscreen ? '退出整页展示' : '整页展示图谱'"
                :aria-label="graphFullscreen ? '退出整页展示' : '整页展示图谱'"
                :aria-pressed="graphFullscreen"
                @click="toggleGraphFullscreen"
              >
                <svg
                  v-if="!graphFullscreen"
                  class="toolbar-icon"
                  viewBox="0 0 16 16"
                  fill="none"
                  aria-hidden="true"
                >
                  <path
                    d="M9.5 2.5h4v4M6.5 13.5h-4v-4M13.5 2.5L9 7M2.5 13.5L7 9"
                    stroke="currentColor"
                    stroke-width="1.5"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                  />
                </svg>
                <svg
                  v-else
                  class="toolbar-icon"
                  viewBox="0 0 16 16"
                  fill="none"
                  aria-hidden="true"
                >
                  <path
                    d="M13.5 6.5h-4v-4M2.5 9.5h4v4M9.5 6.5l4-4M6.5 9.5l-4 4"
                    stroke="currentColor"
                    stroke-width="1.5"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                  />
                </svg>
              </button>
              <button
                type="button"
                class="toolbar-btn"
                :class="{ 'is-active': detailPanelShown }"
                :title="detailPanelToggleTitle"
                :aria-label="detailPanelToggleLabel"
                :aria-pressed="detailPanelShown"
                @click="toggleDetailPanel"
              >
                <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                  <rect x="2" y="2.5" width="12" height="11" rx="2" stroke="currentColor" stroke-width="1.4" />
                  <path d="M9.5 2.5v11" stroke="currentColor" stroke-width="1.4" />
                </svg>
              </button>
              <span class="toolbar-divider" aria-hidden="true"></span>
              <button
                type="button"
                class="toolbar-btn"
                title="展开当前分支"
                aria-label="展开当前分支"
                :disabled="!canExpandSelected"
                @click="expandSelectedBranch"
              >
                <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                  <path
                    d="M4 7l4 4 4-4M8 11V3"
                    stroke="currentColor"
                    stroke-width="1.5"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                  />
                </svg>
              </button>
              <button
                type="button"
                class="toolbar-btn"
                title="折叠当前分支"
                aria-label="折叠当前分支"
                :disabled="!canCollapseSelected"
                @click="collapseSelectedBranch"
              >
                <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                  <path
                    d="M4 9l4-4 4 4M8 5v8"
                    stroke="currentColor"
                    stroke-width="1.5"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                  />
                </svg>
              </button>
              <span class="toolbar-divider" aria-hidden="true"></span>
              <button
                type="button"
                class="toolbar-btn"
                title="定位到中心论文"
                aria-label="定位到中心论文"
                @click="locateRoot"
              >
                <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                  <circle cx="8" cy="8" r="3" stroke="currentColor" stroke-width="1.4" />
                  <path
                    d="M8 1.5v3M8 11.5v3M1.5 8h3M11.5 8h3"
                    stroke="currentColor"
                    stroke-width="1.4"
                    stroke-linecap="round"
                  />
                </svg>
              </button>
              <span class="toolbar-divider" aria-hidden="true"></span>
              <button
                type="button"
                class="toolbar-btn"
                title="放大"
                aria-label="放大"
                @click="zoomBy(1.2)"
              >
                <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                  <path
                    d="M8 3.5v9M3.5 8h9"
                    stroke="currentColor"
                    stroke-width="1.5"
                    stroke-linecap="round"
                  />
                </svg>
              </button>
              <span class="zoom-readout" title="当前缩放比例">{{ zoomPercent }}%</span>
              <button
                type="button"
                class="toolbar-btn"
                title="缩小"
                aria-label="缩小"
                @click="zoomBy(1 / 1.2)"
              >
                <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                  <path
                    d="M3.5 8h9"
                    stroke="currentColor"
                    stroke-width="1.5"
                    stroke-linecap="round"
                  />
                </svg>
              </button>
              <button
                type="button"
                class="toolbar-btn"
                title="适应画布"
                aria-label="适应画布"
                @click="fitGraph"
              >
                <svg class="toolbar-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                  <path
                    d="M2.5 6V3.5a1 1 0 0 1 1-1H6M10 2.5h2.5a1 1 0 0 1 1 1V6M13.5 10v2.5a1 1 0 0 1-1 1H10M6 13.5H3.5a1 1 0 0 1-1-1V10"
                    stroke="currentColor"
                    stroke-width="1.4"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                  />
                </svg>
              </button>
            </div>
          </div>
          </template>
        </div>
      </div>

      <aside
        v-show="detailPanelShown"
        ref="detailPanelRef"
        class="detail-panel"
        :class="{ 'is-floating': graphFullscreen, 'is-dragged': !graphFullscreen && panelOffset !== null }"
        :style="panelDragStyle"
      >
        <template v-if="viewMode === 'mainline'">
          <div
            class="panel-head mainline-panel-head"
            :class="{ 'is-draggable': panelDraggable }"
            :title="panelDraggable ? '按住拖动窗口' : undefined"
            @pointerdown="startPanelDrag"
          >
            <span class="panel-eyebrow">研究主线</span>
            <span class="panel-drag-hint" aria-hidden="true">⋮⋮ 拖动</span>
          </div>
          <div class="mainline-panel-scroll">
            <PaperMainlinePanel
              :mainline="mainline"
              :selected-node="selectedMainlineNode"
              :selected-edge="selectedMainlineEdge"
              :node-evidences="mainlineNodeEvidences"
              :edge-evidences="mainlineEdgeEvidences"
              :editable="mainlineEditable"
              :saving="mainlineSavingNode"
              :deleting="mainlineDeletingNode || mainlineDeletingEdge"
              :related-group="selectedMainlineRelatedGroup"
              :related-loading="mainlineRelatedLoading"
              :related-error="mainlineRelatedError"
              @locate-related-evidence="openMainlineRelatedEvidence"
              @reload-related="loadMainlineRelatedNodes(projectId, selectedPaperId ?? 0)"
              @open-related-joint-reading="openMainlineRelatedJointReading"
              @locate-evidence="openMainlineEvidenceLocation"
              @edit-node="openEditMainlineNode"
              @delete-node="handleDeleteMainlineNode"
              @delete-edge="handleDeleteMainlineEdge"
              @select-node="selectMainlineNode"
              @clear-edge="selectedMainlineEdgeId = null"
            />
          </div>
        </template>

        <template v-else>
          <div
            class="panel-head"
            :class="{ 'is-draggable': graphFullscreen }"
            :title="graphFullscreen ? '按住拖动悬浮窗' : undefined"
            @pointerdown="startPanelDrag"
          >
            <span class="panel-eyebrow">{{ panelEyebrow }}</span>
            <button
              v-if="graphFullscreen"
              type="button"
              class="panel-close"
              title="关闭详情"
              aria-label="关闭详情"
              @click="clearSelection"
            >
              <svg class="panel-close-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                <path
                  d="M4 4l8 8M12 4l-8 8"
                  stroke="currentColor"
                  stroke-width="1.5"
                  stroke-linecap="round"
                />
              </svg>
            </button>
          </div>

          <div class="panel-body">

          <template v-if="selectedNode && selectedNode.knowledgeType === 'PAPER'">
          <h3 class="panel-title">{{ selectedNode.title }}</h3>
          <p class="panel-desc">当前论文是整张图谱的中心节点，向外连接四个一级板块。</p>
          <p v-if="paperDetailLoading" class="panel-hint">论文详细信息加载中…</p>
          <dl v-if="paperInfoItems.length" class="panel-meta">
            <div v-for="info in paperInfoItems" :key="info.label">
              <dt>{{ info.label }}</dt>
              <dd>{{ info.value }}</dd>
            </div>
          </dl>
          <div v-if="paperAbstract" class="panel-section">
            <p class="panel-section-title">摘要</p>
            <p class="panel-abstract">{{ paperAbstract }}</p>
          </div>
          <div v-if="currentGraph" class="panel-section">
            <p class="panel-section-title">图谱概览</p>
            <ul class="panel-facts">
              <li><span>知识节点</span><strong>{{ currentGraph.nodeCount - 5 > 0 ? currentGraph.nodeCount - 5 : currentGraph.nodeCount }}</strong></li>
              <li><span>语义关联</span><strong>{{ currentGraph.relations.filter((item) => item.relationKind === 'SEMANTIC').length }}</strong></li>
              <li><span>原文证据</span><strong>{{ currentGraph.evidenceCount }}</strong></li>
            </ul>
          </div>
          <div class="panel-section">
            <p class="panel-section-title">阅读提示</p>
            <ul class="tips-list">
              <li>点击节点查看简要介绍、重要关联与原文证据。</li>
              <li>节点右下角箭头可展开或折叠该分支，展开更多可分批显示。</li>
              <li>画布上方可切换层级视图与研究主线视图；研究主线默认未生成，需主动点击「生成研究主线」，已生成结果会直接读取。</li>
              <li>拖拽画布平移，滚轮缩放，右下角工具栏可展开分支、定位与适应画布。</li>
            </ul>
          </div>
        </template>

        <template v-else-if="selectedNode && selectedNode.knowledgeType === 'BOARD'">
          <div class="panel-title-row">
            <h3 class="panel-title" :class="nodeToneClass(selectedNode)">{{ selectedNode.title }}</h3>
            <span class="panel-tag">一级板块</span>
          </div>
          <p class="panel-desc">
            {{ selectedNode.summary || selectedNode.content || boardFallbackSummary(selectedNode) }}
          </p>
          <div v-if="selectedNode.needsConfirmation && graphEditable" class="graph-actions">
            <button
              type="button"
              class="confirm-btn"
              :disabled="reviewingNodeId === selectedNode.id"
              @click="confirmNode(selectedNode.id)"
            >
              {{ reviewingNodeId === selectedNode.id ? '确认中…' : '确认无误' }}
            </button>
          </div>
          <div v-if="selectedChildren.length" class="panel-section">
            <p class="panel-section-title">板块知识（{{ selectedChildren.length }}）</p>
            <div v-for="group in selectedChildGroups" :key="group.key" class="child-group">
              <p class="child-group-title">{{ group.label }}（{{ group.items.length }}）</p>
              <ul class="child-list">
                <li v-for="child in group.items" :key="child.id">
                  <button type="button" class="child-link" @click="revealAndSelect(child.id)">
                    <span class="child-dot" :class="nodeToneClass(child)"></span>
                    <span class="child-title">{{ child.title }}</span>
                    <span v-if="child.needsConfirmation && graphEditable" class="mini-badge is-pending">待确认</span>
                    <span v-else-if="child.claimNature === 'AI_ANALYSIS'" class="mini-badge is-ai">AI</span>
                  </button>
                </li>
              </ul>
            </div>
          </div>
          <p v-else class="panel-hint">该板块下暂无具体知识节点。</p>
          <div v-if="selectedChildren.length" class="panel-section">
            <p class="panel-section-title">分支操作</p>
            <button type="button" class="panel-action" @click="toggleNode(selectedNode.id)">
              {{ expandedIds.has(selectedNode.id) ? '折叠该板块分支' : '展开该板块分支' }}
            </button>
          </div>
        </template>

        <PaperGraphNodePanel
          v-else-if="selectedNode"
          :key="selectedNode.id"
          :node="selectedNode"
          :graph="currentGraph"
          :evidences="selectedNodeEvidences"
          :relations="selectedSemanticRelations"
          :expanded="expandedIds.has(selectedNode.id)"
          :has-children="selectedChildren.length > 0"
          :reviewing="reviewingNodeId === selectedNode.id"
          :editable="graphEditable"
          :saving="savingNodeId === selectedNode.id"
          :deleting="deletingNodeId === selectedNode.id"
          :show-view="canShowCrossPaperView(selectedNode)"
          @select-node="revealAndSelect"
          @toggle-branch="toggleNode"
          @locate-evidence="openEvidenceLocation"
          @confirm-node="confirmNode"
          @update-node="handleUpdateNode"
          @delete-node="handleDeleteNode"
          @update-evidence="handleUpdateEvidence"
          @delete-evidence="handleDeleteEvidence"
          @view-node="openCrossPaperView"
        />

        <template v-else>
          <h3 class="panel-title">图谱阅读提示</h3>
          <p class="panel-desc">
            以论文为中心，按四个一级板块组织研究逻辑；点击画布中的节点查看简要说明、重要关联与原文证据。
          </p>
          <div class="panel-section">
            <p class="panel-section-title">四大板块</p>
            <ul class="board-legends">
              <li v-for="board in PAPER_GRAPH_BOARDS" :key="board.key">
                <span class="board-legend-dot" :class="`tone-${board.key}`"></span>
                <span class="board-legend-text">
                  <strong>{{ board.label }}</strong>
                  <small>{{ board.summary }}</small>
                </span>
              </li>
            </ul>
          </div>
          <div class="panel-section">
            <p class="panel-section-title">语义关联（受控六类）</p>
            <ul class="board-legends">
              <li v-for="relation in PAPER_GRAPH_SEMANTIC_RELATIONS" :key="relation.code">
                <span class="relation-legend-dot" aria-hidden="true"></span>
                <span class="board-legend-text">
                  <strong>{{ relation.label }}</strong>
                  <small>{{ relation.description }}</small>
                </span>
              </li>
            </ul>
          </div>
          <div class="panel-section">
            <p class="panel-section-title">节点状态</p>
            <ul class="tips-list">
              <li>待确认（仅草稿阶段）：虚线边框与“待确认”标记表示建议人工核对，可直接修改或删除，审核通过后自动清除。</li>
              <li>AI 分析：节点或内容为 AI 综合推断，需结合原文证据审阅。</li>
              <li>层级视图仅展示层级归属连线；重要语义关联在节点简要信息中查看。</li>
            </ul>
          </div>
        </template>
        </div>
        </template>
      </aside>
    </div>

    <CrossPaperViewDialog
      v-model:visible="crossPaperDialogVisible"
      :project-id="projectId"
      :paper-id="selectedPaperId ?? 0"
      :node-id="selectedNode?.id ?? 0"
      :node-title="selectedNode?.title ?? ''"
      :knowledge-type="selectedNode?.knowledgeType ?? ''"
      :current-paper-title="paperDetail?.title || selectedPaperItem?.title || ''"
      @single="handleCrossPaperSingleView"
      @confirm="handleCrossPaperConfirm"
    />

    <ReferencePaperDialog
      v-model:visible="referencePaperDialogVisible"
      :project-id="projectId"
      :paper-id="selectedPaperId ?? 0"
      :paper-title="paperDetail?.title || selectedPaperItem?.title || ''"
    />

    <el-dialog
      v-model="mainlineNodeDialogVisible"
      :title="mainlineNodeDialogMode === 'create' ? '新增研究主线节点' : '编辑研究主线节点'"
      width="640px"
      append-to-body
      destroy-on-close
    >
      <div class="mainline-dialog-form">
        <label class="form-field">
          <span class="form-label">所属阶段</span>
          <el-select v-model="mainlineNodeForm.stage" size="default" placeholder="请选择阶段">
            <el-option
              v-for="stage in PAPER_MAINLINE_STAGES"
              :key="stage.stage"
              :label="stage.label"
              :value="stage.stage"
            />
          </el-select>
        </label>
        <label class="form-field">
          <span class="form-label">节点名称</span>
          <el-input v-model="mainlineNodeForm.title" maxlength="120" placeholder="简洁的节点名称" />
        </label>
        <label class="form-field">
          <span class="form-label">内容说明</span>
          <el-input
            v-model="mainlineNodeForm.summary"
            type="textarea"
            :rows="2"
            maxlength="1000"
            placeholder="AI 整理的一句话内容说明"
          />
        </label>
        <label class="form-field">
          <span class="form-label">展开说明</span>
          <el-input
            v-model="mainlineNodeForm.content"
            type="textarea"
            :rows="4"
            maxlength="4000"
            placeholder="节点展开说明（可选）"
          />
        </label>
        <template v-if="mainlineNodeForm.stage === 'METHOD'">
          <label class="form-field">
            <span class="form-label">方法标记</span>
            <el-select v-model="mainlineNodeForm.methodMark" size="default" placeholder="未标记">
              <el-option label="未标记" value="" />
              <el-option
                v-for="mark in PAPER_MAINLINE_METHOD_MARKS"
                :key="mark.code"
                :label="mark.label"
                :value="mark.code"
              />
            </el-select>
          </label>
          <label v-if="mainlineNodeForm.methodMark" class="form-field">
            <span class="form-label">标记依据</span>
            <el-input
              v-model="mainlineNodeForm.methodMarkReason"
              type="textarea"
              :rows="2"
              maxlength="1000"
              placeholder="创新或改进标记需有论文原文依据，证据不足应标记为待确认"
            />
          </label>
        </template>
      </div>
      <template #footer>
        <el-button @click="mainlineNodeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="mainlineSavingNode" @click="submitMainlineNode">
          保存
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="mainlineEdgeDialogVisible"
      title="新增研究主线连接"
      width="620px"
      append-to-body
      destroy-on-close
    >
      <div class="mainline-dialog-form">
        <label class="form-field">
          <span class="form-label">起点节点</span>
          <el-select
            v-model="mainlineEdgeForm.sourceNodeId"
            size="default"
            filterable
            placeholder="请选择起点节点"
          >
            <el-option
              v-for="node in mainline?.nodes ?? []"
              :key="`edge-source-${node.id}`"
              :label="`${paperMainlineStageLabel(node.stage)} · ${node.title}`"
              :value="node.id"
            />
          </el-select>
        </label>
        <label class="form-field">
          <span class="form-label">终点节点</span>
          <el-select
            v-model="mainlineEdgeForm.targetNodeId"
            size="default"
            filterable
            placeholder="请选择终点节点"
          >
            <el-option
              v-for="node in mainline?.nodes ?? []"
              :key="`edge-target-${node.id}`"
              :label="`${paperMainlineStageLabel(node.stage)} · ${node.title}`"
              :value="node.id"
            />
          </el-select>
        </label>
        <label class="form-field">
          <span class="form-label">连接类型</span>
          <el-select v-model="mainlineEdgeForm.edgeType" size="default">
            <el-option
              v-for="edgeType in PAPER_MAINLINE_EDGE_TYPES"
              :key="edgeType.code"
              :label="edgeType.label"
              :value="edgeType.code"
            />
          </el-select>
        </label>
        <p v-if="mainlineEdgeForm.edgeType === 'VERIFY'" class="form-hint">
          验证关联仅允许由「实验结果」节点指向「核心研究方法」节点，并有原文依据。
        </p>
        <label class="form-field">
          <span class="form-label">连接标签（可选）</span>
          <el-input v-model="mainlineEdgeForm.label" maxlength="64" placeholder="例如：流程下一步 / 验证关联" />
        </label>
        <label class="form-field">
          <span class="form-label">连接说明（可选）</span>
          <el-input
            v-model="mainlineEdgeForm.description"
            type="textarea"
            :rows="2"
            maxlength="1000"
            placeholder="说明该连接的依据"
          />
        </label>
      </div>
      <template #footer>
        <el-button @click="mainlineEdgeDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitMainlineEdge">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.paper-graph-page {
  display: flex;
  flex-direction: column;
  height: calc(100vh - var(--layout-header-height) - var(--layout-content-padding) * 2);
  min-height: 560px;
}

.page-header {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: var(--space-3);
  margin-bottom: var(--space-5);
}

.header-text {
  display: flex;
  flex-direction: column;
}

.eyebrow {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.page-title {
  margin: 0 0 var(--space-1);
  font-family: var(--font-family-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.page-desc {
  max-width: 640px;
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.paper-picker {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 10px 12px;
  width: 100%;
  padding: 10px 14px 12px;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.picker-field {
  display: flex;
  flex: 1 1 200px;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}

.picker-project {
  flex: 0.85 1 150px;
}

.picker-core {
  flex: 1.15 1 230px;
}

.picker-target {
  flex: 1.35 1 260px;
}

.picker-label {
  padding-left: 2px;
  font-size: 11px;
  font-weight: 600;
  line-height: 1;
  letter-spacing: 0.08em;
  color: var(--color-text-tertiary);
}

.picker-select {
  width: 100%;
}

.picker-action {
  flex: 0 0 auto;
  height: 32px;
}

.core-role-tag {
  display: inline-flex;
  flex: 0 0 auto;
  align-items: center;
  height: 32px;
  padding: 0 10px;
  font-size: 11px;
  color: var(--color-secondary);
  white-space: nowrap;
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-5);
  border-radius: var(--radius-md);
}

.state-card {
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.workspace-body {
  position: relative;
  display: flex;
  flex: 1;
  gap: var(--space-4);
  min-height: 0;
}

.canvas-card {
  position: relative;
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
}

.canvas-card.is-fullscreen {
  position: fixed;
  inset: 0;
  z-index: 3000;
  width: 100vw;
  height: 100vh;
  min-height: 0;
  border: 0;
  border-radius: 0;
  box-shadow: none;
}

.canvas-card.is-fullscreen .canvas-body {
  flex: 1;
  min-height: 0;
}

.canvas-card.is-fullscreen .graph-stage {
  min-height: 0;
}

.canvas-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.canvas-head-main,
.canvas-head-side {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.canvas-eyebrow {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.source-tag {
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.source-tag.is-formal {
  color: var(--color-success);
  background-color: var(--color-primary-light-9);
  border-color: var(--color-success);
}

.source-tag.is-draft {
  color: var(--color-warning);
  background-color: var(--color-bg-subtle);
  border-color: var(--color-warning);
}

.source-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.source-switch-btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  padding: 4px var(--space-2);
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.source-switch-btn.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.source-switch-btn:hover {
  color: var(--color-primary);
}

.view-mode-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.view-mode-btn {
  padding: 4px var(--space-3);
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);
}

.view-mode-btn:hover {
  color: var(--color-primary);
}

.view-mode-btn.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.source-switch-hint {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.graph-stat {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
}

.approve-graph-btn {
  padding: 5px 12px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-inverse);
  cursor: pointer;
  background-color: var(--color-primary);
  border: 1px solid var(--color-primary);
  border-radius: var(--radius-md);
  transition:
    opacity var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.approve-graph-btn:hover:not(:disabled) {
  background-color: var(--color-primary-hover);
  border-color: var(--color-primary-hover);
}

.approve-graph-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.canvas-body {
  position: relative;
  display: flex;
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.graph-state {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-6);
  overflow-y: auto;
}

.graph-state-note {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  text-align: center;
}

.graph-stage {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow: hidden;
  cursor: grab;
  touch-action: none;
  user-select: none;
  background-color: var(--color-bg-surface);
  background-image: radial-gradient(circle, var(--color-border) 1px, transparent 1px);
  background-size: 24px 24px;
}

.graph-stage.is-panning {
  cursor: grabbing;
}

.graph-world {
  position: absolute;
  top: 0;
  left: 0;
  transform-origin: 0 0;
  will-change: transform;
}

.graph-world.is-animated {
  transition: transform var(--duration-slow) var(--ease-out);
}

.graph-edges {
  position: absolute;
  inset: 0;
  overflow: visible;
  pointer-events: none;
}

.graph-edge {
  fill: none;
  stroke: var(--color-border-strong);
  stroke-width: 1.3;
  vector-effect: non-scaling-stroke;
  transition:
    stroke var(--duration-fast) var(--ease-standard),
    stroke-width var(--duration-fast) var(--ease-standard);
}

.graph-edge.is-active {
  stroke: var(--color-primary);
  stroke-width: 1.8;
}

/* ------------------------------ 研究主线流程图 ------------------------------ */

.mainline-stale-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: 8px 16px;
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-warning);
  background-color: var(--color-bg-subtle);
  border-bottom: 1px solid var(--color-border);
}

.mainline-stale-actions {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: var(--space-2);
}

.stale-btn {
  padding: 3px 10px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.stale-btn.is-primary {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-inverse);
  background-color: var(--color-primary);
  border-color: var(--color-primary);
}

.stale-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.mainline-inline-error {
  padding: 6px 16px;
  font-size: var(--font-size-xs);
  color: var(--color-danger);
  background-color: var(--color-danger-soft);
  border-top: 1px solid var(--color-border);
}

.mainline-version-select {
  width: 230px;
}

.mainline-edges {
  position: absolute;
  inset: 0;
  overflow: visible;
  pointer-events: none;
}

.mainline-edge {
  fill: none;
  stroke: var(--color-border-strong);
  stroke-width: 1.15;
  opacity: 0.85;
  pointer-events: none;
  vector-effect: non-scaling-stroke;
  transition:
    stroke var(--duration-fast) var(--ease-standard),
    stroke-width var(--duration-fast) var(--ease-standard),
    opacity var(--duration-fast) var(--ease-standard);
}

.mainline-edge-hit:hover + .mainline-edge {
  stroke: var(--color-primary);
  stroke-width: 1.6;
  opacity: 1;
}

.mainline-edge.is-active {
  stroke: var(--color-primary);
  stroke-width: 1.8;
  opacity: 1;
}

.mainline-edge.is-verify {
  stroke: var(--color-warning);
  stroke-dasharray: 5 4;
}

.mainline-edge.is-verify.is-active {
  stroke: var(--color-warning);
  stroke-width: 2;
}

.mainline-edge.is-pending {
  stroke: var(--color-ai);
  stroke-dasharray: 5 4;
}

.mainline-edge-hit {
  fill: none;
  stroke: transparent;
  stroke-width: 18;
  pointer-events: stroke;
  cursor: pointer;
}

.mainline-arrow-head {
  fill: var(--color-border-strong);
}

.mainline-arrow-head.is-active {
  fill: var(--color-primary);
}

.mainline-arrow-head.is-verify {
  fill: var(--color-warning);
}

.mainline-edge-label {
  position: absolute;
  z-index: 5;
  padding: 1px 6px;
  font-family: inherit;
  font-size: var(--font-size-2xs);
  line-height: 16px;
  color: var(--color-text-tertiary);
  white-space: nowrap;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
  transform: translate(-50%, -50%);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.mainline-edge-label.is-empty {
  display: none;
}

.mainline-edge-label.is-verify {
  color: var(--color-warning);
  background-color: var(--color-bg-subtle);
  border-color: var(--color-border);
}

.mainline-edge-label:hover,
.mainline-edge-label.is-active {
  color: var(--color-primary);
  border-color: var(--color-primary-light-5);
}

.mainline-band {
  position: absolute;
  box-sizing: border-box;
  display: flex;
  align-items: flex-start;
  pointer-events: none;
}

.mainline-band-label {
  display: flex;
  flex-direction: column;
  gap: 3px;
  width: 118px;
  padding: 10px 12px 0 0;
}

.mainline-band-title {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
}

.mainline-band-title .legend-dot {
  flex: none;
}

.mainline-band-label strong {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  line-height: 1.4;
  color: var(--color-text-secondary);
}

.mainline-band-label small {
  font-size: var(--font-size-2xs);
  line-height: 1.5;
  color: var(--color-text-tertiary);
}

.mainline-band.is-empty .mainline-band-title strong {
  color: var(--color-text-tertiary);
}

.mainline-band-empty {
  margin-top: 2px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.mainline-node {
  position: absolute;
  top: 0;
  left: 0;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: 8px 10px;
  overflow: hidden;
  font-family: inherit;
  text-align: left;
  color: var(--color-text-primary);
  cursor: pointer;
  background-color: var(--board-soft, var(--color-bg-surface));
  border: 1px solid var(--board-border, var(--color-border));
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xs);
  animation: graph-node-in var(--duration-base) var(--ease-out);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

.mainline-node:hover {
  z-index: 2;
  border-color: var(--color-primary-light-3);
  box-shadow: var(--shadow-sm);
}

.mainline-node.is-selected {
  z-index: 3;
  border-color: var(--color-primary);
  box-shadow:
    0 0 0 3px var(--color-primary-soft),
    var(--shadow-md);
}

.mainline-node.is-pending {
  border-color: var(--color-warning);
  border-style: dashed;
}

.mainline-node.is-verify-target,
.mainline-node.is-verify-source {
  border-color: var(--color-warning);
}

.mainline-node-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-1);
  min-height: 14px;
}

.mainline-node-stage {
  overflow: hidden;
  font-size: var(--font-size-2xs);
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
  white-space: nowrap;
  text-overflow: ellipsis;
}

.mainline-node-title {
  display: -webkit-box;
  overflow: hidden;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  line-height: var(--line-height-snug);
  color: var(--color-text-primary);
  word-break: break-word;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.mainline-node-related-badge {
  flex-shrink: 0;
  padding: 1px 6px;
  font-size: var(--font-size-2xs);
  font-weight: 600;
  line-height: 1.4;
  color: var(--color-primary-active);
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-7);
  border-radius: 999px;
}

.mainline-node-related-badge.is-pending {
  color: var(--color-warning);
  background-color: var(--el-color-warning-light-9);
  border-color: var(--color-warning-light-5, var(--color-border-strong));
}

.mainline-node-foot {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
  min-height: 18px;
  margin-top: auto;
}

.mainline-node-summary {
  min-width: 0;
  overflow: hidden;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mark-badge {
  display: inline-flex;
  flex: none;
  align-items: center;
  padding: 0 5px;
  font-size: var(--font-size-2xs);
  font-weight: var(--font-weight-medium);
  line-height: 16px;
  white-space: nowrap;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.mark-badge.is-unconfirmed {
  color: var(--color-warning);
  background-color: var(--color-bg-surface);
  border-color: var(--color-warning);
  border-style: dashed;
}

.legend-line.is-verify {
  border-top-style: dashed;
  border-top-color: var(--color-warning);
}

.tone-problem {
  --board-tone: var(--graph-board-background);
  --board-soft: var(--graph-board-background-soft);
  --board-border: var(--graph-board-background-border);
}

.tone-experiment_design,
.tone-result {
  --board-tone: var(--graph-board-experiment);
  --board-soft: var(--graph-board-experiment-soft);
  --board-border: var(--graph-board-experiment-border);
}

.tone-conclusion {
  --board-tone: var(--graph-board-limitation);
  --board-soft: var(--graph-board-limitation-soft);
  --board-border: var(--graph-board-limitation-border);
}

.mainline-dialog-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.form-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.form-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.form-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-warning);
}

.graph-node {
  position: absolute;
  top: 0;
  left: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: 8px 10px;
  overflow: hidden;
  font-family: inherit;
  text-align: left;
  color: var(--color-text-primary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xs);
  animation: graph-node-in var(--duration-base) var(--ease-out);
  transition:
    transform var(--duration-slow) var(--ease-out),
    opacity var(--duration-base) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);
}

@keyframes graph-node-in {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

.graph-node:hover {
  z-index: 2;
  border-color: var(--color-primary-light-3);
  box-shadow: var(--shadow-sm);
}

.graph-node.is-paper {
  z-index: 2;
  justify-content: center;
  gap: var(--space-2);
  padding: var(--space-4);
  background-color: var(--color-bg-surface);
  border-color: var(--color-primary-light-5);
  border-radius: var(--radius-xl);
  box-shadow: var(--shadow-md);
}

.graph-node.is-paper.is-selected {
  border-color: var(--color-primary);
  box-shadow:
    0 0 0 3px var(--color-primary-soft),
    var(--shadow-md);
}

.graph-node.is-board {
  padding: 9px 12px;
  background-color: var(--board-soft);
  border-color: var(--board-border);
}

.graph-node.is-board.is-selected {
  border-color: var(--board-tone);
  box-shadow:
    0 0 0 3px var(--board-soft),
    var(--shadow-md);
}

.graph-node.is-knowledge {
  background-color: var(--board-soft);
  border-color: var(--board-border);
}

.graph-node.is-knowledge.is-selected {
  border-color: var(--color-primary);
  box-shadow:
    0 0 0 3px var(--color-primary-soft),
    var(--shadow-md);
}

.graph-node.is-pending {
  border-style: dashed;
}

.graph-node.is-knowledge.is-pending {
  border-color: var(--color-warning);
}

.graph-node.is-selected {
  z-index: 3;
}

.graph-node.is-related {
  border-color: var(--color-primary-light-5);
}

.graph-node.is-relation-endpoint {
  border-color: var(--color-primary);
  box-shadow: 0 0 0 2px var(--color-primary-soft);
}

.graph-node.is-dimmed {
  opacity: 0.45;
}

.graph-node.is-dimmed:hover {
  opacity: 0.8;
}

.node-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-1);
  min-height: 14px;
}

.node-type {
  overflow: hidden;
  font-size: var(--font-size-2xs);
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
  white-space: nowrap;
  text-overflow: ellipsis;
}

.graph-node.is-board .node-type {
  color: var(--board-tone);
}

.node-badges {
  display: flex;
  flex: none;
  align-items: center;
  gap: 3px;
}

.mini-badge {
  display: inline-flex;
  flex: none;
  align-items: center;
  padding: 0 5px;
  font-size: var(--font-size-2xs);
  line-height: 16px;
  white-space: nowrap;
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.mini-badge.is-pending {
  color: var(--color-warning);
  background-color: var(--color-bg-surface);
  border-color: var(--color-warning);
}

.mini-badge.is-ai {
  color: var(--color-ai-text);
  background-color: var(--color-ai-soft);
  border-color: var(--color-ai-border);
}

.node-kicker {
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  letter-spacing: 0.12em;
  color: var(--color-primary);
}

.node-title {
  display: -webkit-box;
  overflow: hidden;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  line-height: var(--line-height-snug);
  color: var(--color-text-primary);
  word-break: break-word;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.graph-node.depth-2 .node-title,
.graph-node.depth-3 .node-title {
  font-size: var(--font-size-xs);
}

.graph-node.is-board .node-title {
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-bold);
}

.graph-node.is-paper .node-title {
  font-family: var(--font-family-display);
  font-size: var(--font-size-md);
  font-weight: var(--font-weight-bold);
}

.node-meta {
  overflow: hidden;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-1);
  min-height: 18px;
  margin-top: auto;
}

.node-sub {
  overflow: hidden;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
  text-overflow: ellipsis;
}

.node-toggle {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  padding: 0;
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-pill);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.node-toggle:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-3);
}

.toggle-icon {
  width: 12px;
  height: 12px;
  transition: transform var(--duration-fast) var(--ease-standard);
}

.toggle-icon.is-open {
  transform: rotate(180deg);
}

.graph-more {
  position: absolute;
  top: 0;
  left: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 var(--space-2);
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px dashed var(--color-border-strong);
  border-radius: var(--radius-pill);
  transition:
    transform var(--duration-slow) var(--ease-out),
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.graph-more:hover {
  color: var(--color-primary);
  border-color: var(--color-primary-light-3);
}

.graph-legend {
  position: absolute;
  bottom: var(--space-4);
  left: var(--space-4);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  max-width: calc(100% - 120px);
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-xs);
}

.legend-entry {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  white-space: nowrap;
}

.legend-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  background-color: var(--board-tone);
  border-radius: 50%;
}

.legend-divider {
  width: 1px;
  height: 14px;
  background-color: var(--color-border);
}

.legend-line {
  display: inline-block;
  width: 18px;
  height: 0;
  border-top: 1.5px solid var(--color-border-strong);
}

.legend-line.is-semantic {
  border-top-color: var(--color-primary-light-3);
}

.legend-line.is-undirected {
  border-top-style: dashed;
}

.legend-pending {
  display: inline-block;
  width: 14px;
  height: 10px;
  border: 1px dashed var(--color-warning);
  border-radius: var(--radius-sm);
}

.legend-ai {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 0 4px;
  font-size: var(--font-size-2xs);
  line-height: 16px;
  color: var(--color-ai-text);
  background-color: var(--color-ai-soft);
  border: 1px solid var(--color-ai-border);
  border-radius: var(--radius-pill);
}

.graph-toolbar {
  position: absolute;
  right: var(--space-4);
  bottom: var(--space-4);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  padding: var(--space-1);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
}

.toolbar-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  padding: 0;
  color: var(--color-text-secondary);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.toolbar-btn:hover:not(:disabled) {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.toolbar-btn.is-active {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.toolbar-btn:disabled {
  cursor: not-allowed;
  opacity: 0.35;
}

.toolbar-icon {
  width: 15px;
  height: 15px;
}

.toolbar-divider {
  width: 20px;
  height: 1px;
  margin: 2px 0;
  background-color: var(--color-border);
}

.zoom-readout {
  padding: 1px 0;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.detail-panel {
  display: flex;
  flex: none;
  flex-direction: column;
  gap: var(--space-3);
  width: 330px;
  padding: var(--space-5);
  overflow: hidden;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
}

/* 标题栏固定在面板顶部（始终可拖动），仅内容区滚动 */
.panel-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-3);
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}

/* 整页模式下详情以悬浮窗形式展示在画布右侧空白处，不额外开窗 */
.detail-panel.is-floating {
  position: fixed;
  top: 104px;
  right: 84px;
  z-index: 3001;
  width: 320px;
  max-width: calc(100vw - 24px);
  max-height: calc(100vh - 204px);
  padding: var(--space-4);
  border-color: var(--color-border-strong, var(--color-border));
  box-shadow: var(--shadow-lg);
}

.panel-head {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.detail-panel.is-dragged {
  position: relative;
  z-index: 20;
  box-shadow: var(--shadow-lg);
}

.detail-panel .panel-head.is-draggable {
  cursor: move;
  touch-action: none;
  user-select: none;
}

.mainline-panel-head {
  flex: none;
}

/* 研究主线详情内容独立滚动，避免内容超出面板被裁切 */
.mainline-panel-scroll {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.mainline-panel-scroll :deep(.mainline-panel) {
  flex: none;
}

.panel-drag-hint {
  flex: none;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
  letter-spacing: 0.04em;
}

.mainline-panel-head.is-draggable:hover .panel-drag-hint {
  color: var(--color-primary);
}

.panel-close {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  color: var(--color-text-tertiary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.panel-close:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.panel-close-icon {
  width: 14px;
  height: 14px;
}

.panel-eyebrow {
  font-size: var(--font-size-2xs);
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.panel-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
}

.panel-title {
  margin: 0;
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-snug);
  color: var(--color-text-primary);
  word-break: break-word;
}

.panel-title[class*='tone-'] {
  color: var(--board-tone);
}

.panel-tag {
  flex: none;
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.panel-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.panel-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.panel-badges {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
}

.panel-chip {
  padding: 1px 8px;
  font-size: var(--font-size-2xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.panel-chip.is-ai {
  color: var(--color-ai-text);
  background-color: var(--color-ai-soft);
  border-color: var(--color-ai-border);
}

.graph-actions {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-2);
}

.confirm-btn {
  flex: none;
  padding: 5px 12px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-warning);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-warning);
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.confirm-btn:hover:not(:disabled) {
  background-color: var(--color-bg-subtle);
}

.confirm-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.panel-summary {
  margin: 0;
  padding: var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.panel-content {
  max-height: 220px;
  margin: 0;
  overflow-y: auto;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.panel-meta {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.panel-meta div {
  display: flex;
  gap: var(--space-3);
  font-size: var(--font-size-xs);
}

.panel-meta dt {
  flex: none;
  width: 72px;
  color: var(--color-text-tertiary);
}

.panel-meta dd {
  min-width: 0;
  margin: 0;
  color: var(--color-text-primary);
  word-break: break-word;
}

.panel-section {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.panel-section-title {
  margin: 0;
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.04em;
  color: var(--color-text-tertiary);
}

.panel-abstract {
  max-height: 160px;
  margin: 0;
  overflow-y: auto;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.panel-facts {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.panel-facts li {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-2);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.panel-facts span {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.panel-facts strong {
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.panel-action {
  align-self: flex-start;
  padding: 5px 12px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-md);
  transition:
    color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.panel-action:hover {
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary-light-5);
}

.child-list,
.evidence-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.child-group {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.child-group-title {
  margin: 0;
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.child-link {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: var(--space-2);
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  text-align: left;
  cursor: pointer;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);
}

.child-link:hover {
  background-color: var(--color-bg-hover);
  border-color: var(--color-primary-light-5);
}

.child-dot {
  flex: none;
  width: 7px;
  height: 7px;
  background-color: var(--board-tone);
  border-radius: 50%;
}

.child-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.evidence-item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.evidence-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
}

.evidence-nature {
  padding: 0 6px;
  font-size: var(--font-size-2xs);
  line-height: 16px;
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
  border: 1px solid var(--color-primary-light-7);
  border-radius: var(--radius-pill);
}

.evidence-nature.is-inferred {
  color: var(--color-info);
  background-color: var(--color-bg-subtle);
  border-color: var(--color-border-strong);
}

.evidence-location {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.evidence-text {
  margin: 0;
  padding-left: var(--space-2);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  border-left: 2px solid var(--color-border-strong);
  word-break: break-word;
}

.evidence-reasoning {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.evidence-level {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

.section-list,
.tips-list,
.board-legends {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.tips-list li {
  position: relative;
  padding-left: var(--space-3);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.tips-list li::before {
  position: absolute;
  top: 8px;
  left: 0;
  width: 4px;
  height: 4px;
  content: '';
  background-color: var(--color-primary-light-5);
  border-radius: 50%;
}

.board-legends li {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}

.board-legend-dot {
  flex: none;
  width: 8px;
  height: 8px;
  margin-top: 5px;
  background-color: var(--board-tone);
  border-radius: 50%;
}

.relation-legend-dot {
  flex: none;
  width: 8px;
  height: 8px;
  margin-top: 5px;
  background-color: var(--color-primary-light-3);
  border-radius: 50%;
}

.board-legend-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.board-legend-text strong {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.board-legend-text small {
  font-size: var(--font-size-xs);
  line-height: 1.5;
  color: var(--color-text-tertiary);
}

.tone-background {
  --board-tone: var(--graph-board-background);
  --board-soft: var(--graph-board-background-soft);
  --board-border: var(--graph-board-background-border);
}

.tone-method {
  --board-tone: var(--graph-board-method);
  --board-soft: var(--graph-board-method-soft);
  --board-border: var(--graph-board-method-border);
}

.tone-experiment {
  --board-tone: var(--graph-board-experiment);
  --board-soft: var(--graph-board-experiment-soft);
  --board-border: var(--graph-board-experiment-border);
}

.tone-limitation {
  --board-tone: var(--graph-board-limitation);
  --board-soft: var(--graph-board-limitation-soft);
  --board-border: var(--graph-board-limitation-border);
}

@media (max-width: 1100px) {
  .paper-graph-page {
    height: auto;
    min-height: 0;
  }

  .page-header {
    flex-direction: column;
  }

  .workspace-body {
    flex-direction: column;
  }

  .canvas-card {
    min-height: 560px;
  }

  .canvas-body {
    min-height: 460px;
  }

  .detail-panel {
    width: 100%;
  }

  .graph-legend {
    max-width: calc(100% - 100px);
  }
}

@media (max-width: 760px) {
  .picker-field {
    flex-basis: 100%;
  }

  .picker-action {
    width: 100%;
  }
}
</style>
