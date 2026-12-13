<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjects } from '@/api/project'
import { usePreferredProject } from '@/composables/usePreferredProject'
import {
  approveKnowledgeRelation,
  batchReviewKnowledgeRelations,
  compareGraphVersions,
  createGraphVersion,
  createKnowledgeRelation,
  deleteKnowledgeRelation,
  fetchGraphVersions,
  fetchKnowledgeGraph,
  fetchProjectRelations,
  fetchPublishedGraphVersion,
  publishCurrentGraph,
  publishGraphVersion,
  rejectKnowledgeRelation,
  restoreGraphVersion,
  suggestKnowledgeRelations,
} from '@/api/graph'
import { isApiError } from '@/request/error'
import {
  approveKnowledge,
  batchReviewKnowledge,
  confirmKnowledgeDuplicate,
  dismissKnowledgeDuplicate,
  fetchKnowledge,
  fetchKnowledgeDuplicates,
  rejectKnowledge,
  undoKnowledgeDuplicateMerge,
} from '@/api/knowledge'
import { fetchPaper } from '@/api/paper'
import type { KnowledgeDuplicateItem, KnowledgeItem, KnowledgeSource } from '@/types/knowledge'
import { formatDateTime } from '@/utils/format'
import type {
  GraphEdge,
  GraphNode,
  GraphVersion,
  GraphVersionCompare,
  KnowledgeGraph,
  KnowledgeRelation,
  KnowledgeRelationCreatePayload,
  KnowledgeRelationType,
} from '@/types/graph'
import {
  KNOWLEDGE_TYPE_LABELS,
  RELATION_TYPE_LABELS,
} from '@/types/graph'
import type { Project } from '@/types/project'
import GraphCanvas from './graph/GraphCanvas.vue'
import GraphExploreDrawer from './graph/GraphExploreDrawer.vue'
import GraphImportDialog from './graph/GraphImportDialog.vue'
import GraphViewGuide from './graph/GraphViewGuide.vue'
import GraphViewPlaceholder from './graph/GraphViewPlaceholder.vue'
import GraphViewsSection from './graph/GraphViewsSection.vue'
import GraphViewTabs from './graph/GraphViewTabs.vue'
import LiteratureGraphView from './graph/LiteratureGraphView.vue'
import ExperimentGraphView from './graph/ExperimentGraphView.vue'
import MethodGraphView from './graph/MethodGraphView.vue'
import ConclusionGraphView from './graph/ConclusionGraphView.vue'
import {
  DEFAULT_GRAPH_VIEW,
  GRAPH_VIEWS,
  graphViewOf,
  normalizeGraphViewKey,
  type GraphViewKey,
} from './graph/graphViews'
import { useGraphLayout, type LayoutMode } from './graph/useGraphLayout'
import NavIcon from '@/components/layout/NavIcon.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

const route = useRoute()
const router = useRouter()

const PROJECT_PAGE_SIZE = 100
const LAYOUT_OPTIONS: Array<{ value: LayoutMode; label: string }> = [
  { value: 'force', label: '力导向' },
  { value: 'semantic', label: '语义分组' },
  { value: 'tree', label: '树状' },
  { value: 'radial', label: '放射' },
]

const projects = ref<Project[]>([])
const { selectedProjectId, remember, pickDefault } = usePreferredProject()
const graph = ref<KnowledgeGraph | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const layout = ref<LayoutMode>('force')
const activeViewKey = ref<GraphViewKey>(normalizeGraphViewKey(route.query.view))
const selectedNodeId = ref<number | null>(null)
const selectedEdgeId = ref<number | null>(null)
const pendingRelations = ref<KnowledgeRelation[]>([])
const reviewDrawerVisible = ref(false)
const pendingNodeDrawerVisible = ref(false)
const selectedPendingNodeIds = ref<number[]>([])
const selectedPendingRelationIds = ref<number[]>([])
const batchReviewing = ref(false)
const duplicateDrawerVisible = ref(false)
const duplicateTab = ref<'PENDING' | 'MERGED'>('PENDING')
const pendingDuplicates = ref<KnowledgeDuplicateItem[]>([])
const mergedDuplicates = ref<KnowledgeDuplicateItem[]>([])
const duplicatesLoading = ref(false)
const duplicateActionId = ref<number | null>(null)
const relationDialogVisible = ref(false)
const importDialogVisible = ref(false)
const exploreVisible = ref(false)
const exploreTab = ref<'path' | 'cross-paper'>('path')
const exploreNodeId = ref<number | null>(null)
/** 从探索抽屉回显到综合探索画布的关系路径 */
const exploredPath = ref<{ nodeIds: number[]; edgeIds: number[] } | null>(null)
const relationSubmitting = ref(false)
const suggesting = ref(false)
const canvasWrapper = ref<HTMLElement | null>(null)
const graphCanvasRef = ref<InstanceType<typeof GraphCanvas> | null>(null)
const canvasSize = ref({ width: 900, height: 560 })
const searchKeyword = ref<number | null>(null)
const showPendingEdges = ref(true)
const expandNeighbors = ref(false)
const nodeDetail = ref<KnowledgeItem | null>(null)
const nodeDetailLoading = ref(false)
const paperTitles = ref<Record<number, string>>({})
const nodeReviewing = ref(false)
const edgeReviewing = ref(false)
const paperTitleLoading = new Set<number>()

const relationForm = ref<KnowledgeRelationCreatePayload>({
  sourceKnowledgeId: 0,
  targetKnowledgeId: 0,
  relationType: 'RELATED_TO',
  label: '',
  description: '',
})

const versionDrawerVisible = ref(false)
const versions = ref<GraphVersion[]>([])
const versionsLoading = ref(false)
const versionNote = ref('')
const creatingVersion = ref(false)
const restoringVersionId = ref<number | null>(null)
const publishedVersion = ref<GraphVersion | null>(null)
const publishingVersionId = ref<number | null>(null)
const publishingCurrent = ref(false)
const compareFrom = ref<number | null>(null)
const compareTo = ref<number | null>(null)
const comparing = ref(false)
const compareResult = ref<GraphVersionCompare | null>(null)

let resizeObserver: ResizeObserver | null = null

const routeProjectId = computed(() => Number(route.params.id ?? 0))
const isProjectContext = computed(() => routeProjectId.value > 0)
const projectId = computed(() => (isProjectContext.value ? routeProjectId.value : selectedProjectId.value))

const nodes = computed<GraphNode[]>(() => graph.value?.nodes ?? [])
const edges = computed<GraphEdge[]>(() => {
  const all = graph.value?.edges ?? []
  const visible = all.filter((edge) => edge.reviewStatus !== 'REJECTED')
  return showPendingEdges.value
    ? visible
    : visible.filter((edge) => edge.reviewStatus === 'APPROVED')
})
const activeView = computed(() => graphViewOf(activeViewKey.value))
const isOverviewView = computed(() => activeViewKey.value === DEFAULT_GRAPH_VIEW)

/** 专业视图的数据与统计；图谱可视化将在后续步骤接入 */
const viewGraph = ref<KnowledgeGraph | null>(null)
const viewGraphLoading = ref(false)
let viewGraphRequest = 0

/** 综合探索优先使用后端视图统计，旧响应回落到基础统计 */
const overviewViewStats = computed<Record<string, number> | null>(() => {
  const current = graph.value
  if (!current) {
    return null
  }
  if (current.viewStats) {
    return current.viewStats
  }
  return {
    nodeCount: current.stats.nodeCount,
    edgeCount: current.stats.edgeCount,
    pendingNodeCount: current.stats.pendingNodeCount,
    pendingEdgeCount: current.stats.pendingEdgeCount,
  }
})

const activeViewStats = computed<Record<string, number> | null>(() =>
  isOverviewView.value ? overviewViewStats.value : viewGraph.value?.viewStats ?? null,
)

/** 统计项：数值全部来自后端，未加载完成时显示为空而不是写死数字 */
const statItems = computed<Array<{ key: string; label: string; value: number | null }>>(() => {
  if (!projectId.value) {
    return []
  }
  if (isOverviewView.value && !graph.value) {
    return []
  }
  const values = activeViewStats.value
  return activeView.value.stats.map((slot) => ({
    key: slot.key,
    label: slot.label,
    value: values ? (values[slot.key] ?? 0) : null,
  }))
})

const { positions, hiddenLabelIds, layoutRevision, relayout, startDrag, dragTo, endDrag } =
  useGraphLayout(nodes, edges, layout, canvasSize)

const selectedNode = computed<GraphNode | null>(
  () => nodes.value.find((node) => node.id === selectedNodeId.value) ?? null,
)
const selectedEdge = computed<GraphEdge | null>(
  () => edges.value.find((edge) => edge.id === selectedEdgeId.value) ?? null,
)
const selectedEdgeSource = computed<GraphNode | null>(() =>
  selectedEdge.value ? nodes.value.find((node) => node.id === selectedEdge.value?.sourceId) ?? null : null,
)
const selectedEdgeTarget = computed<GraphNode | null>(() =>
  selectedEdge.value ? nodes.value.find((node) => node.id === selectedEdge.value?.targetId) ?? null : null,
)
const relatedEdges = computed<GraphEdge[]>(() => {
  if (!selectedNode.value) {
    return []
  }
  return edges.value.filter(
    (edge) => edge.sourceId === selectedNode.value?.id || edge.targetId === selectedNode.value?.id,
  )
})

const pendingNodes = computed<GraphNode[]>(() =>
  nodes.value.filter((node) => node.reviewStatus === 'PENDING'),
)

function neighborIdsOf(id: number): Set<number> {
  const result = new Set<number>([id])
  edges.value.forEach((edge) => {
    if (edge.sourceId === id) {
      result.add(edge.targetId)
    } else if (edge.targetId === id) {
      result.add(edge.sourceId)
    }
  })
  return result
}

/** 点击节点后高亮直接关联结构；「展开周边」再纳入二跳节点 */
const focusNodeIds = computed<number[]>(() => {
  if (selectedNode.value) {
    const base = neighborIdsOf(selectedNode.value.id)
    if (!expandNeighbors.value) {
      return [...base]
    }
    const expanded = new Set(base)
    base.forEach((id) => neighborIdsOf(id).forEach((neighbor) => expanded.add(neighbor)))
    return [...expanded]
  }
  if (selectedEdge.value) {
    return [selectedEdge.value.sourceId, selectedEdge.value.targetId]
  }
  return []
})

const focusEdgeIds = computed<number[]>(() => {
  if (selectedEdge.value) {
    return [selectedEdge.value.id]
  }
  if (!selectedNode.value) {
    return []
  }
  const active = new Set(focusNodeIds.value)
  return edges.value
    .filter((edge) => active.has(edge.sourceId) && active.has(edge.targetId))
    .map((edge) => edge.id)
})

const nodeOptions = computed(() =>
  nodes.value.map((node) => ({
    value: node.id,
    label: `${node.title} · ${KNOWLEDGE_TYPE_LABELS[node.knowledgeType] ?? node.knowledgeType}`,
  })),
)

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && nodes.value.length === 0,
)

function openExplore(tab: 'path' | 'cross-paper'): void {
  const routeNodeId = Number(route.query.node ?? 0)
  exploreNodeId.value = selectedNodeId.value ?? (routeNodeId > 0 ? routeNodeId : null)
  exploreTab.value = tab
  exploreVisible.value = true
}

/** 探索结果定位：专业视图下先回到综合探索，再由路由节点参数选中实体 */
function handleExploreSelectNode(id: number): void {
  exploreVisible.value = false
  if (isOverviewView.value) {
    selectNode(id)
    return
  }
  activeViewKey.value = DEFAULT_GRAPH_VIEW
  clearSelection()
  void router.replace({ query: { node: String(id) } })
}

/** 路径高亮统一回显在综合探索，专业视图下自动切换过去 */
function handleExploreHighlightPath(payload: { nodeIds: number[]; edgeIds: number[] }): void {
  exploreVisible.value = false
  exploredPath.value = payload
  if (!isOverviewView.value) {
    activeViewKey.value = DEFAULT_GRAPH_VIEW
    clearSelection()
    void router.replace({ query: {} })
  }
}

function clearExploredPath(): void {
  exploredPath.value = null
}

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadProjects(): Promise<void> {
  try {
    const result = await fetchProjects({ pageNum: 1, pageSize: PROJECT_PAGE_SIZE })
    projects.value = result.records
    if (!isProjectContext.value) {
      selectedProjectId.value = await pickDefault(result.records)
    }
  } catch {
    projects.value = []
  }
}

async function loadGraph(preserveSelection = false): Promise<void> {
  if (!projectId.value) {
    loading.value = false
    return
  }
  const keepNodeId = selectedNodeId.value
  const keepEdgeId = selectedEdgeId.value
  loading.value = true
  errorMessage.value = ''
  if (!preserveSelection) {
    selectedNodeId.value = null
    selectedEdgeId.value = null
  }
  try {
    // 审核视图同时拉取待审核边，画布用虚线展示；已驳回边由后端排除
    graph.value = await fetchKnowledgeGraph(projectId.value, { includePendingRelations: true })
    if (preserveSelection) {
      const nodeExists = keepNodeId !== null && nodes.value.some((node) => node.id === keepNodeId)
      const edgeExists = keepEdgeId !== null && edges.value.some((edge) => edge.id === keepEdgeId)
      if (nodeExists) {
        selectedNodeId.value = keepNodeId
        selectedEdgeId.value = null
      } else if (edgeExists) {
        selectedEdgeId.value = keepEdgeId
        selectedNodeId.value = null
      } else {
        selectedNodeId.value = null
        selectedEdgeId.value = null
      }
    }
  } catch (error) {
    graph.value = null
    errorMessage.value = resolveErrorMessage(error, '知识图谱加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function loadPendingRelations(): Promise<void> {
  if (!projectId.value) {
    pendingRelations.value = []
    return
  }
  try {
    pendingRelations.value = await fetchProjectRelations(projectId.value, 'PENDING')
  } catch {
    pendingRelations.value = []
  }
}

/** 专业视图只加载统计与待接入的可视化数据，不替换综合探索画布 */
async function loadViewGraph(): Promise<void> {
  const request = ++viewGraphRequest
  if (!projectId.value || isOverviewView.value) {
    viewGraph.value = null
    viewGraphLoading.value = false
    return
  }
  // 文献/实验/方法/结论视图由组件自行加载数据；保留同一视图已回传的统计，避免父级初始化时清空
  if (
    activeViewKey.value === 'literature' ||
    activeViewKey.value === 'experiment' ||
    activeViewKey.value === 'method' ||
    activeViewKey.value === 'conclusion'
  ) {
    if (viewGraph.value?.view !== activeViewKey.value) {
      viewGraph.value = null
    }
    viewGraphLoading.value = false
    return
  }
  viewGraphLoading.value = true
  try {
    const data = await fetchKnowledgeGraph(projectId.value, { view: activeViewKey.value })
    if (request === viewGraphRequest && !isOverviewView.value) {
      viewGraph.value = data
    }
  } catch {
    if (request === viewGraphRequest) {
      viewGraph.value = null
    }
  } finally {
    if (request === viewGraphRequest) {
      viewGraphLoading.value = false
    }
  }
}

/** 专业视图组件自行加载数据后回传统计，供页头统计项展示 */
function handleViewGraphLoaded(data: KnowledgeGraph): void {
  if (!isOverviewView.value) {
    viewGraph.value = data
  }
}

function handleViewGraphLoading(value: boolean): void {
  if (!isOverviewView.value) {
    viewGraphLoading.value = value
  }
}

function selectNode(id: number): void {
  selectedNodeId.value = id
  selectedEdgeId.value = null
}

function selectEdge(id: number): void {
  selectedEdgeId.value = id
  selectedNodeId.value = null
}

function clearSelection(): void {
  selectedNodeId.value = null
  selectedEdgeId.value = null
}

/** 切换图谱视图只更新当前视图与路由 query，不重新加载应用或整页数据 */
function switchView(key: GraphViewKey): void {
  if (activeViewKey.value === key) {
    return
  }
  activeViewKey.value = key
  clearSelection()
  const restQuery = { ...route.query }
  delete restQuery.node
  delete restQuery.source
  void router.replace({
    query: { ...restQuery, view: key === DEFAULT_GRAPH_VIEW ? undefined : key },
  })
}

async function ensurePaperTitle(paperId: number): Promise<void> {
  if (!paperId || paperTitles.value[paperId] || paperTitleLoading.has(paperId)) {
    return
  }
  paperTitleLoading.add(paperId)
  try {
    const paper = await fetchPaper(paperId)
    paperTitles.value = { ...paperTitles.value, [paperId]: paper.title }
  } catch {
    // 标题加载失败时回退为文献编号，不影响证据跳转
  } finally {
    paperTitleLoading.delete(paperId)
  }
}

function paperTitle(paperId: number | null | undefined): string {
  if (!paperId) {
    return '未知文献'
  }
  return paperTitles.value[paperId] ?? `文献 #${paperId}`
}

let nodeDetailRequest = 0

watch(selectedNodeId, async (id) => {
  const request = ++nodeDetailRequest
  expandNeighbors.value = false
  nodeDetail.value = null
  if (id === null) {
    return
  }
  nodeDetailLoading.value = true
  try {
    const detail = await fetchKnowledge(id)
    if (request !== nodeDetailRequest || selectedNodeId.value !== id) {
      return
    }
    nodeDetail.value = detail
    await Promise.all(detail.sources.map((source) => ensurePaperTitle(source.paperId)))
  } catch {
    if (request === nodeDetailRequest) {
      nodeDetail.value = null
    }
  } finally {
    if (request === nodeDetailRequest) {
      nodeDetailLoading.value = false
    }
  }
})

watch(selectedEdge, (edge) => {
  if (edge?.paperId) {
    void ensurePaperTitle(edge.paperId)
  }
})

watch(showPendingEdges, () => {
  if (selectedEdgeId.value !== null && !edges.value.some((edge) => edge.id === selectedEdgeId.value)) {
    selectedEdgeId.value = null
  }
})

/** 路由 query 是视图状态的唯一来源，外部跳转时同步切换并清理选中项 */
watch(
  () => route.query.view,
  (value) => {
    const key = normalizeGraphViewKey(value)
    if (key === activeViewKey.value) {
      return
    }
    activeViewKey.value = key
    clearSelection()
  },
)

/** 跨图谱跳转回到综合探索时，定位路由中指定的同一实体；同一 query 只应用一次 */
let appliedRouteNodeId = ''
watch(
  [() => route.query.view, () => route.query.node, nodes],
  ([, raw]) => {
    const nodeParam = Number(raw ?? 0)
    if (!isOverviewView.value || nodeParam <= 0) {
      appliedRouteNodeId = ''
      return
    }
    if (appliedRouteNodeId === String(nodeParam)) {
      return
    }
    if (!nodes.value.some((node) => node.id === nodeParam)) {
      return
    }
    appliedRouteNodeId = String(nodeParam)
    selectNode(nodeParam)
  },
  { immediate: true },
)

/** 画布在专业视图中卸载，回到综合探索后重新测量并观察尺寸 */
watch(activeViewKey, async () => {
  void loadViewGraph()
  if (!isOverviewView.value) {
    return
  }
  await nextTick()
  bindCanvasObserver()
})

/** 无法定位页码时回退到来源论文详情 */
function openPaper(paperId: number | null | undefined): void {
  if (!paperId) {
    return
  }
  void router.push({ name: 'literature-detail', params: { paperId } })
}

/** 来源证据跳转阅读器，pageNumber 为 PDF 物理页序号 */
function openSourcePage(source: KnowledgeSource): void {
  if (!source.pageNumber) {
    return
  }
  void router.push({
    name: 'literature-read',
    params: { paperId: source.paperId },
    query: { page: String(source.pageNumber) },
  })
}

function openEdgeSourcePage(): void {
  const edge = selectedEdge.value
  if (!edge?.paperId || !edge.evidencePage) {
    return
  }
  void router.push({
    name: 'literature-read',
    params: { paperId: edge.paperId },
    query: { page: String(edge.evidencePage) },
  })
}

function locateRelation(relation: KnowledgeRelation): void {
  if (!edges.value.some((edge) => edge.id === relation.id)) {
    ElMessage.info('该关系不在当前图谱视图中，可先显示待审核关系')
    return
  }
  reviewDrawerVisible.value = false
  selectEdge(relation.id)
}

async function approveSelectedNode(): Promise<void> {
  const node = selectedNode.value
  if (!node || nodeReviewing.value) {
    return
  }
  nodeReviewing.value = true
  try {
    await approveKnowledge(node.id)
    ElMessage.success('已审核通过')
    await Promise.all([loadGraph(true), loadPendingRelations()])
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '审核失败'))
  } finally {
    nodeReviewing.value = false
  }
}

async function rejectSelectedNode(): Promise<void> {
  const node = selectedNode.value
  if (!node) {
    return
  }
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回原因', '驳回知识节点', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：证据不足或内容重复',
      inputValidator: (text) => (text && text.trim().length > 0 ? true : '驳回原因不能为空'),
    })
    await rejectKnowledge(node.id, value.trim())
    ElMessage.success('已驳回节点')
    await Promise.all([loadGraph(true), loadPendingRelations()])
  } catch (error) {
    if (error instanceof Error && error.message) {
      ElMessage.error(resolveErrorMessage(error, '驳回失败'))
    }
  }
}

async function approveSelectedEdge(): Promise<void> {
  const edge = selectedEdge.value
  if (!edge || edgeReviewing.value) {
    return
  }
  edgeReviewing.value = true
  try {
    await approveKnowledgeRelation(edge.id)
    ElMessage.success('已确认关系')
    await Promise.all([loadGraph(true), loadPendingRelations()])
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '确认失败'))
  } finally {
    edgeReviewing.value = false
  }
}

async function rejectSelectedEdge(): Promise<void> {
  const edge = selectedEdge.value
  if (!edge) {
    return
  }
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回原因', '驳回候选关系', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：两条知识之间不存在直接关系',
      inputValidator: (text) => (text && text.trim().length > 0 ? true : '驳回原因不能为空'),
    })
    await rejectKnowledgeRelation(edge.id, value.trim())
    ElMessage.success('已驳回关系')
    await Promise.all([loadGraph(true), loadPendingRelations()])
  } catch (error) {
    if (error instanceof Error && error.message) {
      ElMessage.error(resolveErrorMessage(error, '驳回失败'))
    }
  }
}

function sourceTypeLabel(type: string | undefined): string {
  if (type === 'AI_SUGGESTED') return 'AI 推荐'
  if (type === 'AI_DRAFT') return 'AI 草稿'
  if (type === 'IMPORTED') return '导入'
  if (type === 'GRAPH_RESTORE') return '版本恢复'
  return '手工创建'
}

function judgmentLabel(type: string | null | undefined): string {
  if (type === 'EXPLICIT') return '原文明确陈述'
  if (type === 'INFERRED') return 'AI 归纳推断'
  return '未标注'
}

// ---------------------------------------------------------------- 批量审核与去重确认

watch(pendingRelations, (relations) => {
  const ids = new Set(relations.map((relation) => relation.id))
  selectedPendingRelationIds.value = selectedPendingRelationIds.value.filter((id) => ids.has(id))
})

function openPendingNodeDrawer(): void {
  selectedPendingNodeIds.value = []
  pendingNodeDrawerVisible.value = true
}

function togglePendingNode(id: number, checked: boolean): void {
  if (checked) {
    if (!selectedPendingNodeIds.value.includes(id)) {
      selectedPendingNodeIds.value = [...selectedPendingNodeIds.value, id]
    }
  } else {
    selectedPendingNodeIds.value = selectedPendingNodeIds.value.filter((item) => item !== id)
  }
}

function toggleAllPendingNodes(checked: boolean): void {
  selectedPendingNodeIds.value = checked ? pendingNodes.value.map((node) => node.id) : []
}

function togglePendingRelation(id: number, checked: boolean): void {
  if (checked) {
    if (!selectedPendingRelationIds.value.includes(id)) {
      selectedPendingRelationIds.value = [...selectedPendingRelationIds.value, id]
    }
  } else {
    selectedPendingRelationIds.value = selectedPendingRelationIds.value.filter((item) => item !== id)
  }
}

function toggleAllPendingRelations(checked: boolean): void {
  selectedPendingRelationIds.value = checked ? pendingRelations.value.map((relation) => relation.id) : []
}

function selectNodeFromDrawer(id: number): void {
  pendingNodeDrawerVisible.value = false
  duplicateDrawerVisible.value = false
  selectNode(id)
}

async function promptRejectNote(title: string): Promise<string | null> {
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回原因', title, {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：证据不足或内容重复',
      inputValidator: (text) => (text && text.trim().length > 0 ? true : '驳回原因不能为空'),
    })
    return value.trim()
  } catch {
    return null
  }
}

async function batchReviewNodes(action: 'APPROVE' | 'REJECT'): Promise<void> {
  if (!projectId.value || selectedPendingNodeIds.value.length === 0 || batchReviewing.value) {
    return
  }
  const note = action === 'REJECT' ? await promptRejectNote('批量驳回知识节点') : null
  if (action === 'REJECT' && note === null) {
    return
  }
  batchReviewing.value = true
  try {
    const result = await batchReviewKnowledge(
      projectId.value,
      selectedPendingNodeIds.value,
      action,
      note,
    )
    ElMessage.success(
      `已处理 ${result.reviewed} 条知识${result.skipped ? `，跳过 ${result.skipped} 条非待审核记录` : ''}`,
    )
    selectedPendingNodeIds.value = []
    await Promise.all([loadGraph(true), loadPendingRelations()])
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '批量审核知识失败'))
  } finally {
    batchReviewing.value = false
  }
}

async function batchReviewRelations(action: 'APPROVE' | 'REJECT'): Promise<void> {
  if (!projectId.value || selectedPendingRelationIds.value.length === 0 || batchReviewing.value) {
    return
  }
  const note = action === 'REJECT' ? await promptRejectNote('批量驳回知识关系') : null
  if (action === 'REJECT' && note === null) {
    return
  }
  batchReviewing.value = true
  try {
    const result = await batchReviewKnowledgeRelations(
      projectId.value,
      selectedPendingRelationIds.value,
      action,
      note,
    )
    ElMessage.success(
      `已处理 ${result.reviewed} 条关系${result.skipped ? `，跳过 ${result.skipped} 条非待审核记录` : ''}`,
    )
    selectedPendingRelationIds.value = []
    await Promise.all([loadGraph(true), loadPendingRelations()])
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '批量审核关系失败'))
  } finally {
    batchReviewing.value = false
  }
}

function openDuplicateDrawer(): void {
  duplicateDrawerVisible.value = true
  duplicateTab.value = 'PENDING'
  void loadDuplicates()
}

async function loadDuplicates(): Promise<void> {
  if (!projectId.value) {
    return
  }
  duplicatesLoading.value = true
  try {
    const [pending, merged] = await Promise.all([
      fetchKnowledgeDuplicates(projectId.value),
      fetchKnowledgeDuplicates(projectId.value, 'MERGED'),
    ])
    pendingDuplicates.value = pending
    mergedDuplicates.value = merged
  } catch (error) {
    pendingDuplicates.value = []
    mergedDuplicates.value = []
    ElMessage.error(resolveErrorMessage(error, '重复知识加载失败'))
  } finally {
    duplicatesLoading.value = false
  }
}

async function mergeDuplicateItem(item: KnowledgeDuplicateItem): Promise<void> {
  if (duplicateActionId.value !== null) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `合并「${item.title}」后，其来源证据会追加到主节点，关系不迁移，可在「已合并」中撤销。确认合并？`,
      '合并重复知识',
      { type: 'warning', confirmButtonText: '合并', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  duplicateActionId.value = item.id
  try {
    await confirmKnowledgeDuplicate(item.id)
    ElMessage.success('已合并到主节点')
    clearSelection()
    await Promise.all([loadGraph(), loadPendingRelations(), loadDuplicates()])
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '合并失败'))
  } finally {
    duplicateActionId.value = null
  }
}

async function dismissDuplicateItem(item: KnowledgeDuplicateItem): Promise<void> {
  if (duplicateActionId.value !== null) {
    return
  }
  duplicateActionId.value = item.id
  try {
    await dismissKnowledgeDuplicate(item.id)
    ElMessage.success('已保留为独立知识')
    clearSelection()
    await Promise.all([loadGraph(), loadDuplicates()])
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '保留独立失败'))
  } finally {
    duplicateActionId.value = null
  }
}

async function undoMergedDuplicate(item: KnowledgeDuplicateItem): Promise<void> {
  if (duplicateActionId.value !== null) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `撤销「${item.title}」的合并后，来源证据与关系会移回该节点并恢复展示。确认撤销？`,
      '撤销合并',
      { type: 'warning', confirmButtonText: '撤销合并', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  duplicateActionId.value = item.id
  try {
    await undoKnowledgeDuplicateMerge(item.id)
    ElMessage.success('已撤销合并')
    await Promise.all([loadGraph(), loadDuplicates()])
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '撤销合并失败'))
  } finally {
    duplicateActionId.value = null
  }
}

function handleSearchSelect(id: number): void {
  selectNode(id)
  searchKeyword.value = null
}

function handleNodeDrag(id: number, x: number, y: number): void {
  dragTo(id, x, y)
}

function handleDragStart(id: number): void {
  startDrag(id)
}

function openCreateDialog(presetSourceId?: number): void {
  const sourceId = presetSourceId ?? selectedNodeId.value ?? nodes.value[0]?.id ?? 0
  const targetId = nodes.value.find((node) => node.id !== sourceId)?.id ?? 0
  relationForm.value = {
    sourceKnowledgeId: sourceId,
    targetKnowledgeId: targetId,
    relationType: 'RELATED_TO',
    label: '',
    description: '',
  }
  relationDialogVisible.value = true
}

async function submitRelation(): Promise<void> {
  if (!projectId.value || relationSubmitting.value) {
    return
  }
  const form = relationForm.value
  if (!form.sourceKnowledgeId || !form.targetKnowledgeId) {
    ElMessage.warning('请选择起始知识与目标知识')
    return
  }
  if (form.sourceKnowledgeId === form.targetKnowledgeId) {
    ElMessage.warning('不能把知识关联到自身')
    return
  }
  relationSubmitting.value = true
  try {
    await createKnowledgeRelation(projectId.value, form)
    ElMessage.success('关系已创建')
    relationDialogVisible.value = false
    await loadGraph()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '关系创建失败'))
  } finally {
    relationSubmitting.value = false
  }
}

async function handleSuggest(): Promise<void> {
  if (!projectId.value || suggesting.value) {
    return
  }
  suggesting.value = true
  try {
    const result = await suggestKnowledgeRelations(projectId.value)
    if (result.createdCount === 0) {
      ElMessage.info('模型没有发现新的候选关系，可先补充并审核更多知识')
    } else {
      ElMessage.success(`已生成 ${result.createdCount} 条候选关系，请审核`)
      reviewDrawerVisible.value = true
    }
    await loadPendingRelations()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '关系推荐失败'))
  } finally {
    suggesting.value = false
  }
}

async function approveRelation(relation: KnowledgeRelation): Promise<void> {
  try {
    await approveKnowledgeRelation(relation.id)
    ElMessage.success('已确认关系')
    await Promise.all([loadGraph(), loadPendingRelations()])
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '确认失败'))
  }
}

async function rejectRelation(relation: KnowledgeRelation): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回原因', '驳回候选关系', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：两条知识之间不存在直接关系',
      inputValidator: (text) => (text && text.trim().length > 0 ? true : '驳回原因不能为空'),
    })
    await rejectKnowledgeRelation(relation.id, value.trim())
    ElMessage.success('已驳回')
    await loadPendingRelations()
  } catch (error) {
    if (error instanceof Error && error.message) {
      ElMessage.error(resolveErrorMessage(error, '驳回失败'))
    }
  }
}

async function removeRelation(edge: GraphEdge): Promise<void> {
  try {
    await ElMessageBox.confirm('确认删除这条知识关系吗？删除后不可恢复。', '删除关系', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
    await deleteKnowledgeRelation(edge.id)
    ElMessage.success('已删除关系')
    selectedEdgeId.value = null
    await loadGraph()
  } catch (error) {
    if (error instanceof Error && error.message) {
      ElMessage.error(resolveErrorMessage(error, '删除失败'))
    }
  }
}

function openKnowledgeDetail(id: number): void {
  void router.push({ name: 'knowledge-detail', params: { id } })
}

function relationTypeLabel(type: KnowledgeRelationType | undefined): string {
  return type ? RELATION_TYPE_LABELS[type] : ''
}

function nodeTitle(id: number): string {
  return nodes.value.find((node) => node.id === id)?.title ?? `#${id}`
}

function downloadFile(filename: string, content: string, mime: string): void {
  const blob = new Blob([content], { type: mime })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}

function exportJson(): void {
  if (!graph.value) {
    return
  }
  downloadFile(`knowledge-graph-${projectId.value}.json`, JSON.stringify(graph.value, null, 2), 'application/json')
}

function exportCsv(): void {
  if (!graph.value) {
    return
  }
  const lines = ['type,id,source,target,label,relationType,status']
  graph.value.edges.forEach((edge) => {
    lines.push(
      ['edge', edge.id, edge.sourceId, edge.targetId, escapeCsv(edge.label ?? ''), edge.relationType, edge.reviewStatus].join(','),
    )
  })
  downloadFile(`knowledge-graph-${projectId.value}.csv`, lines.join('\n'), 'text/csv;charset=utf-8')
}

function escapeCsv(value: string): string {
  return `"${value.replace(/"/g, '""')}"`
}

function exportSvg(): void {
  const svg = graphCanvasRef.value?.getSvgElement()
  if (!svg) {
    return
  }
  const clone = svg.cloneNode(true) as SVGSVGElement
  clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg')
  const style = document.createElementNS('http://www.w3.org/2000/svg', 'style')
  style.textContent = `
    .edge line { stroke: #c9c9c1; stroke-width: 1.5; }
    .edge.is-selected line { stroke: #141412; stroke-width: 2.6; }
    .node circle { fill: #ffffff; stroke: #141412; stroke-width: 1.6; }
    .node.is-pending circle { fill: #f1f1ec; stroke: #c9c9c1; stroke-dasharray: 4 3; }
    .node.is-selected circle { fill: #141412; }
    .node-type { font-size: 12px; fill: #5b5b55; text-anchor: middle; }
    .node.is-selected .node-type { fill: #ffffff; }
    .node-label { font-size: 13px; fill: #5b5b55; text-anchor: middle; }
    .node.is-selected .node-label { fill: #141412; font-weight: 600; }
    .edge-label { font-size: 12px; fill: #5b5b55; text-anchor: middle; }
  `
  clone.insertBefore(style, clone.firstChild)
  const text = new XMLSerializer().serializeToString(clone)
  downloadFile(`knowledge-graph-${projectId.value}.svg`, text, 'image/svg+xml;charset=utf-8')
}

async function exportPng(): Promise<void> {
  const svg = graphCanvasRef.value?.getSvgElement()
  if (!svg) {
    return
  }
  const clone = svg.cloneNode(true) as SVGSVGElement
  clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg')
  const style = document.createElementNS('http://www.w3.org/2000/svg', 'style')
  style.textContent = `
    .edge line { stroke: #c9c9c1; stroke-width: 1.5; }
    .node circle { fill: #ffffff; stroke: #141412; stroke-width: 1.6; }
    .node.is-pending circle { fill: #f1f1ec; stroke: #c9c9c1; stroke-dasharray: 4 3; }
    .node.is-selected circle { fill: #141412; }
    .node-type { font-size: 12px; fill: #5b5b55; text-anchor: middle; }
    .node.is-selected .node-type { fill: #ffffff; }
    .node-label { font-size: 13px; fill: #5b5b55; text-anchor: middle; }
    .node.is-selected .node-label { fill: #141412; }
  `
  clone.insertBefore(style, clone.firstChild)
  const text = new XMLSerializer().serializeToString(clone)
  const image = new Image()
  const url = URL.createObjectURL(new Blob([text], { type: 'image/svg+xml;charset=utf-8' }))
  await new Promise<void>((resolve, reject) => {
    image.onload = () => resolve()
    image.onerror = () => reject(new Error('图片渲染失败'))
    image.src = url
  })
  const canvas = document.createElement('canvas')
  canvas.width = canvasSize.value.width * 2
  canvas.height = canvasSize.value.height * 2
  const context = canvas.getContext('2d')
  if (context) {
    context.fillStyle = '#ffffff'
    context.fillRect(0, 0, canvas.width, canvas.height)
    context.drawImage(image, 0, 0, canvas.width, canvas.height)
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/png'))
    if (blob) {
      const link = document.createElement('a')
      link.href = URL.createObjectURL(blob)
      link.download = `knowledge-graph-${projectId.value}.png`
      link.click()
      URL.revokeObjectURL(link.href)
    }
  }
  URL.revokeObjectURL(url)
}

function handleExportCommand(command: string): void {
  if (command === 'json') {
    exportJson()
  } else if (command === 'csv') {
    exportCsv()
  } else if (command === 'svg') {
    exportSvg()
  } else if (command === 'png') {
    void exportPng()
  }
}

function measureCanvas(): void {
  const wrapper = canvasWrapper.value
  if (!wrapper) {
    return
  }
  const rect = wrapper.getBoundingClientRect()
  canvasSize.value = {
    width: Math.max(Math.round(rect.width), 200),
    height: Math.max(Math.round(rect.height), 240),
  }
}

/** 画布随视图切换挂载/卸载，重新绑定尺寸观察，避免布局使用旧尺寸 */
function bindCanvasObserver(): void {
  resizeObserver?.disconnect()
  resizeObserver = null
  measureCanvas()
  if (canvasWrapper.value) {
    resizeObserver = new ResizeObserver(measureCanvas)
    resizeObserver.observe(canvasWrapper.value)
  }
}

watch(projectId, async () => {
  exploredPath.value = null
  if (!isProjectContext.value) {
    remember(selectedProjectId.value)
  }
  await Promise.all([loadGraph(), loadPendingRelations(), loadPublishedVersion(), loadViewGraph()])
})

watch(reviewDrawerVisible, (visible) => {
  if (visible) {
    void loadPendingRelations()
  }
})

// ---------------------------------------------------------------- 图谱版本

async function openVersions(): Promise<void> {
  versionDrawerVisible.value = true
  await Promise.all([loadVersions(), loadPublishedVersion()])
}

async function loadPublishedVersion(): Promise<void> {
  if (!projectId.value) {
    publishedVersion.value = null
    return
  }
  try {
    publishedVersion.value = await fetchPublishedGraphVersion(projectId.value)
  } catch {
    publishedVersion.value = null
  }
}

async function loadVersions(): Promise<void> {
  if (!projectId.value) {
    return
  }
  versionsLoading.value = true
  try {
    versions.value = await fetchGraphVersions(projectId.value)
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '版本列表加载失败')
  } finally {
    versionsLoading.value = false
  }
}

async function handleCreateVersion(): Promise<void> {
  if (!projectId.value || creatingVersion.value) {
    return
  }
  creatingVersion.value = true
  try {
    const created = await createGraphVersion(projectId.value, versionNote.value.trim() || null)
    versionNote.value = ''
    ElMessage.success(`已创建版本 v${created.versionNo}`)
    await loadVersions()
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '创建版本失败')
  } finally {
    creatingVersion.value = false
  }
}

async function handlePublishVersion(version: GraphVersion): Promise<void> {
  if (!projectId.value || publishingVersionId.value !== null) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `发布 v${version.versionNo} 后，它将替换当前已发布版本；旧版本仍保留为草稿快照。确认发布？`,
      '发布图谱版本',
      { type: 'warning', confirmButtonText: '发布', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  publishingVersionId.value = version.id
  try {
    const published = await publishGraphVersion(projectId.value, version.id)
    ElMessage.success(`已发布 v${published.versionNo}`)
    await Promise.all([loadVersions(), loadPublishedVersion(), loadGraph()])
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '发布版本失败')
  } finally {
    publishingVersionId.value = null
  }
}

async function handlePublishCurrent(): Promise<void> {
  if (!projectId.value || publishingCurrent.value) {
    return
  }
  try {
    await ElMessageBox.confirm(
      '将当前已审核节点与已确认关系生成快照并发布，确认继续？',
      '发布当前图谱',
      { type: 'warning', confirmButtonText: '发布', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  publishingCurrent.value = true
  try {
    const published = await publishCurrentGraph(
      projectId.value,
      versionNote.value.trim() || '发布当前已审核图谱',
    )
    versionNote.value = ''
    ElMessage.success(`已发布 v${published.versionNo}`)
    await Promise.all([loadVersions(), loadPublishedVersion(), loadGraph()])
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '发布当前图谱失败')
  } finally {
    publishingCurrent.value = false
  }
}

async function handleCompare(): Promise<void> {
  if (!projectId.value || !compareFrom.value || !compareTo.value || comparing.value) {
    return
  }
  if (compareFrom.value === compareTo.value) {
    ElMessage.warning('请选择两个不同的版本')
    return
  }
  comparing.value = true
  try {
    compareResult.value = await compareGraphVersions(projectId.value, compareFrom.value, compareTo.value)
  } catch (error) {
    compareResult.value = null
    ElMessage.error(isApiError(error) && error.message ? error.message : '版本对比失败')
  } finally {
    comparing.value = false
  }
}

async function handleRestoreVersion(version: GraphVersion): Promise<void> {
  if (!projectId.value || restoringVersionId.value !== null) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `恢复到 v${version.versionNo} 会覆盖当前图谱，恢复前会自动备份当前版本，确认继续？`,
      '恢复图谱版本',
      { type: 'warning', confirmButtonText: '恢复', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  restoringVersionId.value = version.id
  try {
    const backup = await restoreGraphVersion(projectId.value, version.id)
    ElMessage.success(`已恢复到 v${version.versionNo}，当前状态已备份为 v${backup.versionNo}`)
    await Promise.all([loadGraph(), loadVersions()])
  } catch (error) {
    ElMessage.error(isApiError(error) && error.message ? error.message : '恢复版本失败')
  } finally {
    restoringVersionId.value = null
  }
}

onMounted(async () => {
  await loadProjects()
  await loadGraph()
  await loadPendingRelations()
  await loadPublishedVersion()
  await loadViewGraph()
  const nodeParam = Number(route.query.node ?? 0)
  if (nodeParam > 0 && nodes.value.some((node) => node.id === nodeParam)) {
    selectNode(nodeParam)
  }
  const sourceParam = Number(route.query.source ?? 0)
  if (sourceParam > 0) {
    openCreateDialog(sourceParam)
  }
  await nextTick()
  bindCanvasObserver()
})

onUnmounted(() => {
  resizeObserver?.disconnect()
  resizeObserver = null
})
</script>

<template>
  <section class="graph-page" :class="{ 'is-project': isProjectContext }">
    <header class="page-header">
      <div class="header-text">
        <p class="eyebrow">Knowledge Graph</p>
        <h2 class="page-title">知识图谱</h2>
        <p class="page-desc">
          {{ activeView.description }}
        </p>
      </div>
      <div class="header-actions">
        <el-select
          v-if="!isProjectContext"
          v-model="selectedProjectId"
          class="project-select"
          placeholder="选择项目"
          filterable
        >
          <el-option v-for="project in projects" :key="project.id" :value="project.id" :label="project.name" />
        </el-select>
        <el-button :disabled="!projectId" @click="openExplore('path')">
          <NavIcon name="path" :size="15" />
          <span class="button-text">路径探索</span>
        </el-button>
        <el-button :disabled="!projectId" @click="openExplore('cross-paper')">
          <NavIcon name="explore" :size="15" />
          <span class="button-text">跨论文探索</span>
        </el-button>
        <el-button :loading="suggesting" @click="handleSuggest">
          <NavIcon name="spark" :size="15" />
          <span class="button-text">AI 推荐关系</span>
        </el-button>
        <el-button @click="reviewDrawerVisible = true">
          待审核关系
          <span v-if="pendingRelations.length" class="review-badge">{{ pendingRelations.length }}</span>
        </el-button>
        <el-button @click="openPendingNodeDrawer">
          待审核节点
          <span v-if="pendingNodes.length" class="review-badge">{{ pendingNodes.length }}</span>
        </el-button>
        <el-button @click="openDuplicateDrawer">重复知识</el-button>
        <el-button @click="openVersions">版本</el-button>
        <button
          v-if="publishedVersion"
          type="button"
          class="publish-chip"
          @click="openVersions"
        >
          已发布 v{{ publishedVersion.versionNo }}
        </button>
        <el-button type="primary" :disabled="nodes.length < 2" @click="openCreateDialog()">
          <NavIcon name="plus" :size="15" />
          <span class="button-text">新建关系</span>
        </el-button>
        <el-dropdown trigger="click" @command="handleExportCommand">
          <el-button>
            <NavIcon name="export" :size="15" />
            <span class="button-text">导出</span>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="json">JSON 数据</el-dropdown-item>
              <el-dropdown-item command="csv">CSV 关系表</el-dropdown-item>
              <el-dropdown-item command="svg">SVG 图片</el-dropdown-item>
              <el-dropdown-item command="png">PNG 图片</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button @click="importDialogVisible = true">导入</el-button>
      </div>
    </header>

    <GraphViewTabs
      :model-value="activeViewKey"
      :views="GRAPH_VIEWS"
      @update:model-value="switchView"
    />

    <div v-if="statItems.length" class="stat-strip">
      <div v-for="item in statItems" :key="item.key" class="stat-item">
        <span class="stat-value">{{ item.value ?? '—' }}</span>
        <span class="stat-label">{{ item.label }}</span>
      </div>
      <div v-if="isOverviewView" class="stat-item stat-note">
        <span class="stat-label">布局</span>
        <div class="layout-switch">
          <button
            v-for="option in LAYOUT_OPTIONS"
            :key="option.value"
            type="button"
            :class="{ 'is-active': layout === option.value }"
            @click="layout = option.value"
          >
            {{ option.label }}
          </button>
        </div>
      </div>
      <div v-else-if="viewGraphLoading" class="stat-item stat-note">
        <span class="stat-label">统计加载中</span>
      </div>
    </div>

    <div v-if="!isProjectContext && projects.length === 0" class="state-card">
      <EmptyState title="暂无项目" description="创建项目并审核知识后，即可生成知识图谱" />
    </div>
    <LiteratureGraphView
      v-else-if="activeViewKey === 'literature'"
      :project-id="projectId"
      @loaded="handleViewGraphLoaded"
      @loading="handleViewGraphLoading"
    />
    <ExperimentGraphView
      v-else-if="activeViewKey === 'experiment'"
      :project-id="projectId"
      @loaded="handleViewGraphLoaded"
      @loading="handleViewGraphLoading"
    />
    <MethodGraphView
      v-else-if="activeViewKey === 'method'"
      :project-id="projectId"
      @loaded="handleViewGraphLoaded"
      @loading="handleViewGraphLoading"
    />
    <ConclusionGraphView
      v-else-if="activeViewKey === 'conclusion'"
      :project-id="projectId"
      @loaded="handleViewGraphLoaded"
      @loading="handleViewGraphLoading"
    />
    <div v-else-if="!isOverviewView" class="graph-body">
      <GraphViewPlaceholder
        class="canvas-wrapper"
        :view="activeView"
        :data-ready="viewGraph !== null"
        :node-count="viewGraph?.nodes.length ?? 0"
        :edge-count="viewGraph?.edges.length ?? 0"
        :truncated="viewGraph?.truncated ?? false"
        :loading="viewGraphLoading"
        @switch-overview="switchView(DEFAULT_GRAPH_VIEW)"
      />
      <aside class="detail-panel">
        <GraphViewGuide :view="activeView" />
      </aside>
    </div>
    <div v-else-if="loading" class="state-card">
      <LoadingSkeleton :rows="6" />
    </div>
    <div v-else-if="errorMessage" class="state-card">
      <ErrorState :message="errorMessage" @retry="loadGraph()" />
    </div>
    <div v-else-if="isEmpty" class="state-card">
      <EmptyState
        title="暂无知识节点"
        description="请先在项目知识库中审核通过知识条目，再回到这里构建关系网络"
      />
    </div>
    <div v-else class="graph-body">
      <div ref="canvasWrapper" class="canvas-wrapper">
        <GraphCanvas
          ref="graphCanvasRef"
          :nodes="nodes"
          :edges="edges"
          :positions="positions"
          :width="canvasSize.width"
          :height="canvasSize.height"
          :selected-node-id="selectedNodeId"
          :selected-edge-id="selectedEdgeId"
          :focus-node-ids="focusNodeIds"
          :focus-edge-ids="focusEdgeIds"
          :path-node-ids="exploredPath?.nodeIds ?? []"
          :path-edge-ids="exploredPath?.edgeIds ?? []"
          :hidden-label-ids="hiddenLabelIds"
          :layout-revision="layoutRevision"
          @select-node="selectNode"
          @select-edge="selectEdge"
          @background-click="clearSelection"
          @drag-node="handleNodeDrag"
          @drag-start="handleDragStart"
          @drag-end="endDrag"
          @relayout="relayout"
        />
        <div class="canvas-tools">
          <el-select
            v-model="searchKeyword"
            class="node-search"
            placeholder="定位知识节点"
            filterable
            clearable
            @change="handleSearchSelect"
          >
            <el-option
              v-for="option in nodeOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
          <el-checkbox v-model="showPendingEdges" class="pending-toggle">
            显示待审核关系
          </el-checkbox>
          <el-tag
            v-if="exploredPath"
            closable
            type="success"
            size="small"
            @close="clearExploredPath"
          >
            已高亮路径 · {{ exploredPath.nodeIds.length }} 个节点
          </el-tag>
        </div>
        <div class="legend">
          <span class="legend-item"><span class="legend-dot is-approved"></span>已审核知识</span>
          <span class="legend-item"><span class="legend-dot is-pending"></span>待审核知识</span>
          <span class="legend-item"><span class="legend-line"></span>关系</span>
          <span class="legend-item"><span class="legend-line is-pending"></span>待审核关系</span>
        </div>
      </div>

      <aside class="detail-panel">
        <template v-if="selectedNode">
          <div class="panel-head">
            <span class="panel-eyebrow">知识节点</span>
            <h3 class="panel-title">{{ selectedNode.title }}</h3>
            <div class="panel-tags">
              <span class="tag">{{ KNOWLEDGE_TYPE_LABELS[selectedNode.knowledgeType] ?? selectedNode.knowledgeType }}</span>
              <span class="tag" :class="{ 'is-pending': selectedNode.reviewStatus !== 'APPROVED' }">
                {{ selectedNode.reviewStatus === 'APPROVED' ? '已审核' : selectedNode.reviewStatus === 'REJECTED' ? '已驳回' : '待审核' }}
              </span>
              <span class="tag" :class="{ 'is-published': selectedNode.published }">
                {{ selectedNode.published ? '已发布' : '未发布' }}
              </span>
              <span v-if="nodeDetail?.dedupStatus === 'POSSIBLE_DUP'" class="tag is-warning">疑似重复</span>
              <span v-else-if="nodeDetail?.dedupStatus === 'CONFIRMED_DUP'" class="tag is-warning">确认重复</span>
            </div>
          </div>
          <div v-loading="nodeDetailLoading" class="panel-content">
            <p class="panel-desc panel-summary">
              {{ nodeDetail?.content || '正在加载知识内容…' }}
            </p>
            <dl class="panel-meta">
              <div><dt>关联关系</dt><dd>{{ selectedNode.degree }}</dd></div>
              <div><dt>来源证据</dt><dd>{{ selectedNode.sourceCount }}</dd></div>
              <div><dt>置信度</dt><dd>{{ selectedNode.confidence ?? '—' }}</dd></div>
            </dl>
            <div class="panel-actions">
              <el-button size="small" @click="openKnowledgeDetail(selectedNode.id)">知识详情</el-button>
              <el-button size="small" @click="expandNeighbors = !expandNeighbors">
                {{ expandNeighbors ? '收起周边' : '展开周边' }}
              </el-button>
              <el-button
                v-if="selectedNode.reviewStatus === 'PENDING'"
                size="small"
                type="primary"
                :loading="nodeReviewing"
                @click="approveSelectedNode"
              >
                审核通过
              </el-button>
              <el-button
                v-if="selectedNode.reviewStatus === 'PENDING'"
                size="small"
                @click="rejectSelectedNode"
              >
                驳回
              </el-button>
              <el-button size="small" type="primary" plain @click="openCreateDialog(selectedNode.id)">
                新建关系
              </el-button>
            </div>
            <GraphViewsSection :knowledge-id="selectedNode.id" current-view="overview" />
            <div class="panel-section">
              <p class="panel-section-title">来源论文与原文证据</p>
              <p v-if="!nodeDetail?.sources?.length" class="panel-empty">暂无来源证据</p>
              <div v-for="source in nodeDetail?.sources" :key="source.id" class="source-item">
                <div class="source-head">
                  <span class="source-paper">{{ paperTitle(source.paperId) }}</span>
                  <span v-if="source.pageNumber" class="source-page">第 {{ source.pageNumber }} 页</span>
                  <el-button
                    v-if="source.pageNumber"
                    link
                    type="primary"
                    size="small"
                    @click="openSourcePage(source)"
                  >
                    跳转原文
                  </el-button>
                  <el-button
                    v-else-if="source.paperId"
                    link
                    type="primary"
                    size="small"
                    @click="openPaper(source.paperId)"
                  >
                    打开论文
                  </el-button>
                </div>
                <p v-if="source.evidenceText" class="source-evidence">{{ source.evidenceText }}</p>
                <p v-if="source.chunkId" class="source-chunk">原文块 #{{ source.chunkId }}</p>
              </div>
            </div>
            <div class="panel-section">
              <p class="panel-section-title">直接关联（{{ relatedEdges.length }}）</p>
              <p v-if="relatedEdges.length === 0" class="panel-empty">暂无关联关系</p>
              <button
                v-for="edge in relatedEdges"
                :key="edge.id"
                type="button"
                class="relation-row"
                @click="selectEdge(edge.id)"
              >
                <span class="relation-type">{{ relationTypeLabel(edge.relationType) }}</span>
                <span class="relation-title">
                  {{ edge.sourceId === selectedNode.id ? nodeTitle(edge.targetId) : nodeTitle(edge.sourceId) }}
                </span>
                <span v-if="edge.reviewStatus !== 'APPROVED'" class="relation-pending">待审核</span>
              </button>
            </div>
          </div>
        </template>

        <template v-else-if="selectedEdge">
          <div class="panel-head">
            <span class="panel-eyebrow">知识关系</span>
            <h3 class="panel-title">{{ relationTypeLabel(selectedEdge.relationType) }}</h3>
            <div class="panel-tags">
              <span class="tag">{{ sourceTypeLabel(selectedEdge.sourceType) }}</span>
              <span class="tag" :class="{ 'is-pending': selectedEdge.reviewStatus !== 'APPROVED' }">
                {{ selectedEdge.reviewStatus === 'APPROVED' ? '已确认' : selectedEdge.reviewStatus === 'REJECTED' ? '已驳回' : '待审核' }}
              </span>
              <span class="tag" :class="{ 'is-published': selectedEdge.published }">
                {{ selectedEdge.published ? '已发布' : '未发布' }}
              </span>
              <span class="tag">{{ judgmentLabel(selectedEdge.judgmentType) }}</span>
            </div>
          </div>
          <div class="panel-content">
            <div class="relation-flow">
              <button type="button" class="flow-node" @click="selectNode(selectedEdge.sourceId)">
                {{ selectedEdgeSource?.title ?? '—' }}
              </button>
              <span class="flow-arrow">→</span>
              <button type="button" class="flow-node" @click="selectNode(selectedEdge.targetId)">
                {{ selectedEdgeTarget?.title ?? '—' }}
              </button>
            </div>
            <div class="panel-section">
              <p class="panel-section-title">关系解释</p>
              <p class="panel-desc">
                {{ selectedEdge.description || selectedEdge.label || '暂无关系解释' }}
              </p>
            </div>
            <dl class="panel-meta">
              <div><dt>判断方式</dt><dd>{{ judgmentLabel(selectedEdge.judgmentType) }}</dd></div>
              <div><dt>置信度</dt><dd>{{ selectedEdge.confidence ?? '—' }}</dd></div>
              <div><dt>来源类型</dt><dd>{{ sourceTypeLabel(selectedEdge.sourceType) }}</dd></div>
            </dl>
            <div class="panel-section">
              <p class="panel-section-title">来源论文与原文证据</p>
              <p v-if="!selectedEdge.paperId" class="panel-empty">该关系没有来源论文</p>
              <div v-else class="source-item">
                <div class="source-head">
                  <span class="source-paper">{{ paperTitle(selectedEdge.paperId) }}</span>
                  <span v-if="selectedEdge.evidencePage" class="source-page">
                    第 {{ selectedEdge.evidencePage }} 页
                  </span>
                  <el-button
                    v-if="selectedEdge.evidencePage"
                    link
                    type="primary"
                    size="small"
                    @click="openEdgeSourcePage"
                  >
                    跳转原文
                  </el-button>
                  <el-button
                    v-else
                    link
                    type="primary"
                    size="small"
                    @click="openPaper(selectedEdge.paperId)"
                  >
                    打开论文
                  </el-button>
                </div>
                <p v-if="selectedEdge.evidenceText" class="source-evidence">
                  {{ selectedEdge.evidenceText }}
                </p>
                <p v-if="selectedEdge.evidenceChunkId" class="source-chunk">
                  原文块 #{{ selectedEdge.evidenceChunkId }}
                </p>
              </div>
            </div>
            <div class="panel-actions">
              <el-button
                v-if="selectedEdge.reviewStatus === 'PENDING'"
                size="small"
                type="primary"
                :loading="edgeReviewing"
                @click="approveSelectedEdge"
              >
                审核通过
              </el-button>
              <el-button
                v-if="selectedEdge.reviewStatus === 'PENDING'"
                size="small"
                @click="rejectSelectedEdge"
              >
                驳回
              </el-button>
              <el-button size="small" @click="selectNode(selectedEdge.sourceId)">查看起点</el-button>
              <el-button size="small" @click="selectNode(selectedEdge.targetId)">查看终点</el-button>
              <el-button size="small" type="danger" plain @click="removeRelation(selectedEdge)">
                删除关系
              </el-button>
            </div>
          </div>
        </template>

        <GraphViewGuide v-else :view="activeView" />
      </aside>
    </div>

    <el-drawer v-model="reviewDrawerVisible" title="待审核知识关系" size="440px">
      <p class="drawer-desc">AI 生成的关系默认待审核，确认后才会进入正式图谱。</p>
      <div class="batch-toolbar">
        <el-checkbox
          :model-value="pendingRelations.length > 0 && selectedPendingRelationIds.length === pendingRelations.length"
          @change="toggleAllPendingRelations($event === true)"
        >
          全选
        </el-checkbox>
        <span class="batch-count">已选 {{ selectedPendingRelationIds.length }} 条</span>
        <el-button
          size="small"
          type="primary"
          :disabled="selectedPendingRelationIds.length === 0"
          :loading="batchReviewing"
          @click="batchReviewRelations('APPROVE')"
        >
          批量通过
        </el-button>
        <el-button
          size="small"
          :disabled="selectedPendingRelationIds.length === 0"
          :loading="batchReviewing"
          @click="batchReviewRelations('REJECT')"
        >
          批量驳回
        </el-button>
      </div>
      <div v-if="pendingRelations.length === 0" class="drawer-empty">
        <EmptyState title="暂无待审核关系" description="可点击「AI 推荐关系」生成候选关系" />
      </div>
      <div v-for="relation in pendingRelations" :key="relation.id" class="review-card">
        <div class="review-head">
          <el-checkbox
            :model-value="selectedPendingRelationIds.includes(relation.id)"
            @change="togglePendingRelation(relation.id, $event === true)"
          />
          <p class="review-title">{{ relation.sourceTitle }} → {{ relation.targetTitle }}</p>
        </div>
        <p class="review-meta">
          {{ relationTypeLabel(relation.relationType) }}
          <span v-if="relation.judgmentType"> · {{ judgmentLabel(relation.judgmentType) }}</span>
          <span v-if="relation.evidencePage"> · 第 {{ relation.evidencePage }} 页</span>
          <span v-if="relation.confidence"> · 置信度 {{ relation.confidence }}</span>
        </p>
        <p v-if="relation.description" class="review-desc">{{ relation.description }}</p>
        <p v-if="relation.evidenceText" class="review-evidence">证据：{{ relation.evidenceText }}</p>
        <div class="review-actions">
          <el-button size="small" @click="locateRelation(relation)">定位</el-button>
          <el-button size="small" @click="rejectRelation(relation)">驳回</el-button>
          <el-button size="small" type="primary" @click="approveRelation(relation)">确认</el-button>
        </div>
      </div>
    </el-drawer>

    <el-drawer v-model="pendingNodeDrawerVisible" title="待审核知识节点" size="440px">
      <p class="drawer-desc">新抽取的知识节点默认待审核，通过后可参与关系生成与发布。</p>
      <div class="batch-toolbar">
        <el-checkbox
          :model-value="pendingNodes.length > 0 && selectedPendingNodeIds.length === pendingNodes.length"
          @change="toggleAllPendingNodes($event === true)"
        >
          全选
        </el-checkbox>
        <span class="batch-count">已选 {{ selectedPendingNodeIds.length }} 条</span>
        <el-button
          size="small"
          type="primary"
          :disabled="selectedPendingNodeIds.length === 0"
          :loading="batchReviewing"
          @click="batchReviewNodes('APPROVE')"
        >
          批量通过
        </el-button>
        <el-button
          size="small"
          :disabled="selectedPendingNodeIds.length === 0"
          :loading="batchReviewing"
          @click="batchReviewNodes('REJECT')"
        >
          批量驳回
        </el-button>
      </div>
      <div v-if="pendingNodes.length === 0" class="drawer-empty">
        <EmptyState
          title="暂无待审核节点"
          description="运行图谱草稿任务后，新抽取的知识会进入待审核"
        />
      </div>
      <div v-for="node in pendingNodes" :key="node.id" class="review-card">
        <div class="review-head">
          <el-checkbox
            :model-value="selectedPendingNodeIds.includes(node.id)"
            @change="togglePendingNode(node.id, $event === true)"
          />
          <p class="review-title">{{ node.title }}</p>
        </div>
        <p class="review-meta">
          {{ KNOWLEDGE_TYPE_LABELS[node.knowledgeType] ?? node.knowledgeType }}
          <span> · 关联 {{ node.degree }}</span>
          <span> · 来源证据 {{ node.sourceCount }}</span>
          <span v-if="node.confidence"> · 置信度 {{ node.confidence }}</span>
        </p>
        <div class="review-actions">
          <el-button size="small" @click="selectNodeFromDrawer(node.id)">定位</el-button>
        </div>
      </div>
    </el-drawer>

    <el-drawer v-model="duplicateDrawerVisible" title="重复知识确认" size="520px">
      <p class="drawer-desc">
        AI 只在标题与内容高度相似时标记重复；合并只追加来源证据、不迁移关系，可随时撤销。
      </p>
      <el-tabs v-model="duplicateTab">
        <el-tab-pane label="待确认" name="PENDING" />
        <el-tab-pane label="已合并" name="MERGED" />
      </el-tabs>
      <div v-loading="duplicatesLoading">
        <template v-if="duplicateTab === 'PENDING'">
          <EmptyState
            v-if="!duplicatesLoading && pendingDuplicates.length === 0"
            title="暂无重复候选"
            description="图谱草稿去重后，疑似重复的知识会显示在这里"
          />
          <div v-for="item in pendingDuplicates" :key="item.id" class="review-card">
            <p class="review-title">{{ item.title }}</p>
            <p class="review-meta">
              {{ KNOWLEDGE_TYPE_LABELS[item.knowledgeType] ?? item.knowledgeType }}
              <span> · {{ item.dedupStatus === 'CONFIRMED_DUP' ? '确认重复' : '疑似重复' }}</span>
              <span v-if="item.confidence"> · 置信度 {{ item.confidence }}</span>
            </p>
            <p class="review-desc">
              主节点：{{ item.canonicalTitle || (item.duplicateOfId ? `#${item.duplicateOfId}` : '未知节点') }}
              · 来源 {{ item.sourceCount }} 条
            </p>
            <p v-if="item.content" class="review-evidence">{{ item.content }}</p>
            <div class="review-actions">
              <el-button size="small" @click="selectNodeFromDrawer(item.id)">定位</el-button>
              <el-button
                size="small"
                :loading="duplicateActionId === item.id"
                @click="dismissDuplicateItem(item)"
              >
                保留独立
              </el-button>
              <el-button
                size="small"
                type="primary"
                :loading="duplicateActionId === item.id"
                @click="mergeDuplicateItem(item)"
              >
                合并到主节点
              </el-button>
            </div>
          </div>
        </template>
        <template v-else>
          <EmptyState
            v-if="!duplicatesLoading && mergedDuplicates.length === 0"
            title="暂无已合并知识"
            description="确认合并的重复知识会显示在这里，可撤销"
          />
          <div v-for="item in mergedDuplicates" :key="item.id" class="review-card">
            <p class="review-title">{{ item.title }}</p>
            <p class="review-meta">
              已合并到：{{ item.canonicalTitle || (item.duplicateOfId ? `#${item.duplicateOfId}` : '未知节点') }}
            </p>
            <div class="review-actions">
              <el-button
                size="small"
                :loading="duplicateActionId === item.id"
                @click="undoMergedDuplicate(item)"
              >
                撤销合并
              </el-button>
            </div>
          </div>
        </template>
      </div>
    </el-drawer>

    <el-dialog v-model="relationDialogVisible" title="新建知识关系" width="520px">      <el-form label-position="top">
        <el-form-item label="起始知识">
          <el-select v-model="relationForm.sourceKnowledgeId" filterable class="full-width">
            <el-option
              v-for="option in nodeOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="目标知识">
          <el-select v-model="relationForm.targetKnowledgeId" filterable class="full-width">
            <el-option
              v-for="option in nodeOptions"
              :key="option.value"
              :value="option.value"
              :label="option.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关系类型">
          <el-select v-model="relationForm.relationType" class="full-width">
            <el-option
              v-for="(label, key) in RELATION_TYPE_LABELS"
              :key="key"
              :value="key"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关系标签">
          <el-input v-model="relationForm.label" placeholder="例如：方法扩展、结论冲突" maxlength="255" />
        </el-form-item>
        <el-form-item label="关系说明">
          <el-input
            v-model="relationForm.description"
            type="textarea"
            :rows="3"
            placeholder="说明两条知识之间的关系依据"
            maxlength="1000"
            show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="relationDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="relationSubmitting" @click="submitRelation">创建关系</el-button>
      </template>
    </el-dialog>

    <GraphImportDialog
      v-model:visible="importDialogVisible"
      :project-id="projectId"
      @imported="loadGraph()"
    />

    <GraphExploreDrawer
      v-model="exploreVisible"
      :project-id="projectId"
      :initial-knowledge-id="exploreNodeId"
      :initial-tab="exploreTab"
      @select-node="handleExploreSelectNode"
      @highlight-path="handleExploreHighlightPath"
    />

    <el-drawer v-model="versionDrawerVisible" title="知识图谱版本" size="540px">
      <p class="drawer-desc">
        版本快照只包含已审核节点与已确认关系；发布后的版本即为项目正式图谱，恢复前会自动备份当前图谱。
      </p>
      <div v-if="publishedVersion" class="publish-banner">
        <div>
          <p class="publish-banner-title">当前已发布 v{{ publishedVersion.versionNo }}</p>
          <p class="publish-banner-meta">
            {{ publishedVersion.publisherName || publishedVersion.creatorName }} ·
            {{ formatDateTime(publishedVersion.publishedAt || publishedVersion.createdAt) }}
          </p>
        </div>
        <el-tag type="success" size="small" effect="plain">PUBLISHED</el-tag>
      </div>
      <div v-else class="publish-banner is-empty">
        <p class="publish-banner-title">尚未发布</p>
        <p class="publish-banner-meta">发布后，该版本快照中的节点与关系将成为项目正式图谱</p>
      </div>
      <div class="version-create">
        <el-input
          v-model="versionNote"
          maxlength="500"
          placeholder="版本说明（修改原因），可留空"
        />
        <el-button type="primary" :loading="creatingVersion" @click="handleCreateVersion">
          创建版本
        </el-button>
        <el-button :loading="publishingCurrent" @click="handlePublishCurrent">
          发布当前图谱
        </el-button>
      </div>
      <div class="version-compare">
        <el-select v-model="compareFrom" placeholder="基准版本" class="version-select">
          <el-option
            v-for="version in versions"
            :key="version.id"
            :label="`v${version.versionNo} · ${version.changeNote || '无说明'}`"
            :value="version.id"
          />
        </el-select>
        <el-select v-model="compareTo" placeholder="对比版本" class="version-select">
          <el-option
            v-for="version in versions"
            :key="version.id"
            :label="`v${version.versionNo} · ${version.changeNote || '无说明'}`"
            :value="version.id"
          />
        </el-select>
        <el-button :loading="comparing" :disabled="!compareFrom || !compareTo" @click="handleCompare">
          对比
        </el-button>
      </div>

      <div v-if="compareResult" class="compare-result">
        <p class="compare-title">
          v{{ compareResult.from.versionNo }} → v{{ compareResult.to.versionNo }}
        </p>
        <div class="compare-columns">
          <div>
            <p class="compare-label">新增节点（{{ compareResult.addedNodes.length }}）</p>
            <p v-for="node in compareResult.addedNodes" :key="`add-${node.id}`" class="compare-item">
              + {{ node.title || `#${node.id}` }}
            </p>
          </div>
          <div>
            <p class="compare-label">删除节点（{{ compareResult.removedNodes.length }}）</p>
            <p v-for="node in compareResult.removedNodes" :key="`del-${node.id}`" class="compare-item">
              - {{ node.title || `#${node.id}` }}
            </p>
          </div>
        </div>
        <p class="compare-label">字段变化（{{ compareResult.changedNodes.length }}）</p>
        <p v-for="node in compareResult.changedNodes" :key="`chg-${node.id}`" class="compare-item">
          {{ node.title || `#${node.id}` }}：{{ node.before }} → {{ node.after }}
        </p>
        <p class="compare-label">
          关系变化：新增 {{ compareResult.addedEdges.length }} 条，删除
          {{ compareResult.removedEdges.length }} 条
        </p>
      </div>

      <div v-loading="versionsLoading" class="version-list-wrapper">
        <EmptyState
          v-if="!versionsLoading && versions.length === 0"
          title="暂无版本"
          description="点击上方「创建版本」生成第一个图谱快照"
        />
        <ul v-else class="version-list">
          <li v-for="version in versions" :key="version.id" class="version-item">
            <div class="version-info">
              <p class="version-title">v{{ version.versionNo }}</p>
              <p class="version-meta">
                {{ version.nodeCount }} 节点 · {{ version.edgeCount }} 关系 ·
                {{ version.creatorName }} · {{ formatDateTime(version.createdAt) }}
              </p>
              <p v-if="version.publishStatus === 'PUBLISHED'" class="version-publish-meta">
                由 {{ version.publisherName || '未知用户' }} 发布于
                {{ formatDateTime(version.publishedAt || version.createdAt) }}
              </p>
              <p v-if="version.changeNote" class="version-note">{{ version.changeNote }}</p>
            </div>
            <div class="version-actions">
              <el-tag v-if="version.publishStatus === 'PUBLISHED'" type="success" size="small">
                已发布
              </el-tag>
              <el-tag v-else-if="version.publishedAt" type="info" size="small">曾发布</el-tag>
              <el-button
                v-if="version.publishStatus !== 'PUBLISHED'"
                size="small"
                type="primary"
                plain
                :loading="publishingVersionId === version.id"
                @click="handlePublishVersion(version)"
              >
                发布
              </el-button>
              <el-button
                size="small"
                :loading="restoringVersionId === version.id"
                @click="handleRestoreVersion(version)"
              >
                恢复
              </el-button>
            </div>
          </li>
        </ul>
      </div>
    </el-drawer>
  </section>
</template>

<style scoped>
.graph-page {
  display: flex;
  flex-direction: column;
  height: calc(100vh - var(--layout-header-height) - var(--layout-content-padding) * 2);
  min-height: 560px;
}

.graph-page.is-project {
  height: calc(100vh - var(--layout-header-height) - var(--layout-content-padding) * 2 - 104px);
}

.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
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

.header-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
}

.project-select {
  width: 200px;
}

.publish-chip {
  padding: 5px 10px;
  font-family: inherit;
  font-size: var(--font-size-xs);
  color: var(--color-success);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-success);
  border-radius: var(--radius-pill);
  cursor: pointer;
}

.publish-chip:hover {
  opacity: 0.8;
}

.button-text {
  margin-left: var(--space-1);
}

.review-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  margin-left: var(--space-1);
  padding: 0 5px;
  font-size: 11px;
  color: var(--color-text-inverse);
  background-color: var(--color-text-primary);
  border-radius: var(--radius-pill);
}

.stat-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-7);
  padding: var(--space-3) var(--space-5);
  margin-bottom: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.stat-item {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
}

.stat-value {
  font-family: var(--font-family-display);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.stat-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  letter-spacing: 0.04em;
}

.stat-note {
  gap: var(--space-3);
  margin-left: auto;
}

.layout-switch {
  display: inline-flex;
  padding: 2px;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.layout-switch button {
  padding: var(--space-1) var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.layout-switch button.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.state-card {
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.graph-body {
  display: flex;
  flex: 1;
  gap: var(--space-4);
  min-height: 0;
}

.canvas-wrapper {
  position: relative;
  flex: 1;
  min-width: 0;
  min-height: 0;
}

.canvas-tools {
  position: absolute;
  top: var(--space-3);
  left: var(--space-3);
  width: 260px;
  padding: var(--space-2);
  background-color: color-mix(in srgb, var(--color-bg-surface) 88%, transparent);
  backdrop-filter: blur(6px);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.pending-toggle {
  margin-top: var(--space-2);
  padding: 2px var(--space-2);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.node-search {
  width: 100%;
}

.legend {
  position: absolute;
  left: var(--space-3);
  bottom: var(--space-3);
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-5);
  max-width: calc(100% - var(--space-6));
  padding: var(--space-2) var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-sm);
  white-space: nowrap;
  color: var(--color-text-secondary);
}

.legend-dot {
  display: inline-block;
  width: 11px;
  height: 11px;
  border-radius: 50%;
  border: 1px solid var(--color-primary);
  background-color: var(--color-primary-soft);
}

.legend-dot.is-pending {
  border-color: var(--color-border-strong);
  border-style: dashed;
  background-color: var(--color-bg-subtle);
}

.legend-line {
  width: 20px;
  height: 1.5px;
  background-color: var(--color-primary-light-3);
}

.legend-line.is-pending {
  height: 0;
  background: none;
  border-top: 1px dashed var(--color-border-strong);
}

.detail-panel {
  width: 380px;
  flex-shrink: 0;
  padding: var(--space-6);
  overflow-y: auto;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}
.panel-eyebrow {
  font-family: var(--font-family-mono);
  font-size: 11px;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.panel-title {
  margin: var(--space-1) 0 var(--space-3);
  font-family: var(--font-family-display);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  line-height: var(--line-height-tight);
  color: var(--color-text-primary);
}

.panel-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.tag {
  padding: 2px var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.tag.is-pending {
  border-style: dashed;
}

.tag.is-published {
  color: var(--color-success);
  border-color: var(--color-success);
  background-color: transparent;
}

.tag.is-warning {
  color: var(--color-warning);
  border-color: var(--color-warning);
  background-color: transparent;
}

.panel-content {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.panel-summary {
  margin-bottom: var(--space-2);
  white-space: pre-wrap;
}

.source-item {
  padding: var(--space-3) 0;
  border-top: 1px dashed var(--color-border);
}

.source-item:first-of-type {
  border-top: none;
  padding-top: 0;
}

.source-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.source-paper {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.source-page,
.source-chunk {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.source-evidence {
  margin: var(--space-2) 0 0;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-left: 2px solid var(--color-border-strong);
  border-radius: 0 var(--radius-sm) var(--radius-sm) 0;
  white-space: pre-wrap;
}

.source-chunk {
  margin: var(--space-1) 0 0;
}

.relation-pending {
  font-size: var(--font-size-xs);
  color: var(--color-warning);
}

.panel-meta {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: var(--space-3);
  margin: var(--space-5) 0;
  padding: var(--space-3) 0;
  border-top: 1px solid var(--color-border);
  border-bottom: 1px solid var(--color-border);
}

.panel-meta dt {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.panel-meta dd {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-base);
  color: var(--color-text-primary);
}

.panel-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-5);
}

.panel-section-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.panel-empty,
.panel-desc {
  margin: 0;
  font-size: var(--font-size-base);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.relation-row {
  display: flex;
  flex-direction: column;
  gap: 2px;
  width: 100%;
  padding: var(--space-2);
  margin-bottom: var(--space-1);
  text-align: left;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  cursor: pointer;
}

.relation-row:hover {
  background-color: var(--color-bg-hover);
  border-color: var(--color-border);
}

.relation-type {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.relation-title {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.relation-flow {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  margin: var(--space-4) 0;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.flow-node {
  padding: 0;
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  text-align: left;
  background: transparent;
  border: none;
  cursor: pointer;
}

.flow-node:hover {
  color: var(--color-accent, var(--color-text-primary));
  text-decoration: underline;
}

.flow-arrow {
  font-family: var(--font-family-mono);
  color: var(--color-text-tertiary);
}

.drawer-desc {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.publish-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  margin-bottom: var(--space-3);
  border: 1px solid var(--color-success);
  border-radius: var(--radius-md);
  background-color: var(--color-bg-subtle);
}

.publish-banner.is-empty {
  border-style: dashed;
  border-color: var(--color-border);
}

.publish-banner-title {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.publish-banner-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.drawer-empty {
  padding: var(--space-4) 0;
}

.review-card {
  padding: var(--space-4);
  margin-bottom: var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.batch-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
  padding-bottom: var(--space-2);
  border-bottom: 1px dashed var(--color-border);
}

.batch-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.review-head {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}

.review-head .review-title {
  flex: 1;
}

.review-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.review-meta {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.review-desc,
.review-evidence {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.review-evidence {
  padding: var(--space-2);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-sm);
}

.review-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.full-width {
  width: 100%;
}

@media (max-width: 760px) {
  .detail-panel {
    display: none;
  }
}

@media (max-width: 900px) {
  .page-header {
    flex-direction: column;
  }

  .header-actions {
    justify-content: flex-start;
  }

  .stat-strip {
    gap: var(--space-4);
  }

  .stat-note {
    margin-left: 0;
  }
}
.version-create {
  display: flex;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.version-compare {
  display: flex;
  gap: var(--space-2);
  flex-wrap: wrap;
  margin-bottom: var(--space-3);
}

.version-select {
  flex: 1 1 180px;
}

.compare-result {
  padding: var(--space-3);
  margin-bottom: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.compare-title {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.compare-columns {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
}

.compare-label {
  margin: var(--space-2) 0 var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.compare-item {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  word-break: break-word;
}

.version-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.version-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.version-info {
  min-width: 0;
}

.version-actions {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  flex-shrink: 0;
  gap: var(--space-2);
}

.version-publish-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-success);
}

.version-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.version-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.version-note {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}
</style>
