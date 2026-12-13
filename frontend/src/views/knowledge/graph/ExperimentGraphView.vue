<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { fetchKnowledgeGraph, fetchKnowledgeRelationDetail } from '@/api/graph'
import { fetchKnowledge } from '@/api/knowledge'
import { fetchPaper, fetchProjectPapers } from '@/api/paper'
import { isApiError } from '@/request/error'
import type { KnowledgeItem, KnowledgeSource } from '@/types/knowledge'
import type {
  GraphEdge,
  GraphNode,
  KnowledgeGraph,
  KnowledgeRelationDetail,
  KnowledgeRelationType,
} from '@/types/graph'
import { KNOWLEDGE_TYPE_LABELS, RELATION_TYPE_LABELS } from '@/types/graph'
import type { Paper, ProjectPaperItem } from '@/types/paper'
import GraphCanvas from './GraphCanvas.vue'
import GraphViewsSection from './GraphViewsSection.vue'
import { KNOWLEDGE_TYPE_GROUPS, relationStyleOf } from './graphVisuals'
import {
  EXPERIMENT_FLOW_STAGES,
  EXPERIMENT_KNOWLEDGE_TYPES,
  EXPERIMENT_RELATION_TYPES,
  experimentStageOf,
} from './graphViews'
import { useGraphLayout, type FlowOrientation, type LayoutMode } from './useGraphLayout'
import { useGraphRouteNode } from './useGraphRouteNode'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

/**
 * 实验过程图谱：以论文实验流程的步骤类型排布 2D 流程图，
 * 支持按论文查看完整流程、上下游步骤与跨论文并列对照。
 * 缺失步骤只做明确标注，不生成占位节点或推测数据。
 */
const props = defineProps<{
  projectId: number
}>()

const emit = defineEmits<{
  (event: 'loaded', graph: KnowledgeGraph): void
  (event: 'loading', value: boolean): void
}>()

interface StepLink {
  edge: GraphEdge
  node: GraphNode
}

interface CompareColumn {
  paperId: number
  title: string
}

interface CompareRow {
  key: string
  label: string
  nodesByPaper: Record<number, GraphNode[]>
}

const router = useRouter()
const PROJECT_PAPER_SIZE = 100
const COMPARE_LIMIT = 4
const EXPERIMENT_TYPE_SET = new Set(EXPERIMENT_KNOWLEDGE_TYPES)

const graph = ref<KnowledgeGraph | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const knowledgeTypeFilter = ref('')
const paperIdFilter = ref<number | null>(null)
const showPendingEdges = ref(true)
const hideUnrelated = ref(false)
const expandDepth = ref<1 | 2>(1)
const orientation = ref<FlowOrientation>('vertical')
const layout = ref<LayoutMode>('flow')
const selectedNodeId = ref<number | null>(null)
const selectedEdgeId = ref<number | null>(null)
const nodeDetail = ref<KnowledgeItem | null>(null)
const nodeDetailLoading = ref(false)
const edgeDetail = ref<KnowledgeRelationDetail | null>(null)
const edgeDetailLoading = ref(false)
const papers = ref<Record<number, Paper>>({})
const projectPapers = ref<ProjectPaperItem[]>([])
const canvasWrapper = ref<HTMLElement | null>(null)
const canvasSize = ref({ width: 900, height: 560 })

const compareVisible = ref(false)
const comparePaperIds = ref<number[]>([])
const compareGraphs = ref<Record<number, GraphNode[]>>({})
const compareLoading = ref(false)
const compareError = ref('')

let graphRequest = 0
let nodeDetailRequest = 0
let edgeDetailRequest = 0
let compareRequest = 0
let suppressFilterWatch = false
let resizeObserver: ResizeObserver | null = null
const paperLoading = new Set<number>()

const allNodes = computed(() => graph.value?.nodes ?? [])
const allEdges = computed(() => graph.value?.edges ?? [])
const visibleEdges = computed(() =>
  showPendingEdges.value
    ? allEdges.value.filter((edge) => edge.reviewStatus !== 'REJECTED')
    : allEdges.value.filter((edge) => edge.reviewStatus === 'APPROVED'),
)
const selectedNode = computed(
  () => allNodes.value.find((node) => node.id === selectedNodeId.value) ?? null,
)
const selectedEdge = computed(
  () => visibleEdges.value.find((edge) => edge.id === selectedEdgeId.value) ?? null,
)

/** 一跳/两跳可达节点：用于上下游聚焦与隐藏无关步骤 */
const focusNodeIds = computed<number[]>(() => {
  const node = selectedNode.value
  if (!node) {
    return []
  }
  const result = new Set<number>([node.id])
  let frontier = new Set<number>([node.id])
  for (let step = 0; step < expandDepth.value; step += 1) {
    const next = new Set<number>()
    visibleEdges.value.forEach((edge) => {
      if (frontier.has(edge.sourceId) && !result.has(edge.targetId)) {
        next.add(edge.targetId)
      }
      if (frontier.has(edge.targetId) && !result.has(edge.sourceId)) {
        next.add(edge.sourceId)
      }
    })
    next.forEach((id) => result.add(id))
    frontier = next
    if (next.size === 0) {
      break
    }
  }
  return [...result]
})

const focusEdgeIds = computed<number[]>(() => {
  if (!selectedNode.value) {
    return []
  }
  const allowed = new Set(focusNodeIds.value)
  return visibleEdges.value
    .filter((edge) => allowed.has(edge.sourceId) && allowed.has(edge.targetId))
    .map((edge) => edge.id)
})

const displayNodes = computed<GraphNode[]>(() => {
  if (!hideUnrelated.value || !selectedNode.value) {
    return allNodes.value
  }
  const allowed = new Set(focusNodeIds.value)
  return allNodes.value.filter((node) => allowed.has(node.id))
})

const displayEdges = computed<GraphEdge[]>(() => {
  if (!hideUnrelated.value || !selectedNode.value) {
    return visibleEdges.value
  }
  const allowed = new Set(focusNodeIds.value)
  return visibleEdges.value.filter(
    (edge) => allowed.has(edge.sourceId) && allowed.has(edge.targetId),
  )
})

const { positions, hiddenLabelIds, layoutRevision, relayout, startDrag, dragTo, endDrag } =
  useGraphLayout(displayNodes, displayEdges, layout, canvasSize, {
    orientation,
    stageOf: experimentStageOf,
  })

const typeOptions = EXPERIMENT_KNOWLEDGE_TYPES.map((type) => ({
  value: type,
  label: KNOWLEDGE_TYPE_LABELS[type] ?? type,
}))
const nodeOptions = computed(() =>
  allNodes.value.map((node) => ({
    value: node.id,
    label: `${node.title} · ${nodeTypeLabel(node.knowledgeType)}`,
  })),
)
const paperOptions = computed(() =>
  projectPapers.value.map((paper) => ({
    value: paper.paperId,
    label: `${paper.title}${paper.publicationYear ? ` · ${paper.publicationYear}` : ''}`,
  })),
)

const legendGroups = computed(() =>
  KNOWLEDGE_TYPE_GROUPS.map((group) => ({
    ...group,
    types: group.types.filter((type) => EXPERIMENT_TYPE_SET.has(type)),
  })).filter((group) => group.types.length > 0),
)
const experimentRelationKeys = EXPERIMENT_RELATION_TYPES

/** 流程完整性：按步骤类型核对当前范围，缺少的步骤明确标注而不是自动补齐 */
const completeness = computed(() =>
  EXPERIMENT_FLOW_STAGES.map((stage) => ({
    key: stage.key,
    label: stage.label,
    types: stage.types,
    count: displayNodes.value.filter((node) => stage.types.includes(node.knowledgeType)).length,
  })),
)
const presentStageCount = computed(
  () => completeness.value.filter((stage) => stage.count > 0).length,
)

const nodeSources = computed<KnowledgeSource[]>(() => nodeDetail.value?.sources ?? [])
const edgeEvidence = computed<KnowledgeSource[]>(() => edgeDetail.value?.evidence ?? [])
const nodePapers = computed(() => {
  const ids = new Set<number>()
  nodeDetail.value?.sources?.forEach((source) => {
    if (source.paperId) {
      ids.add(source.paperId)
    }
  })
  return [...ids].map((id) => ({
    id,
    title: paperTitle(id),
    year: papers.value[id]?.publicationYear ?? null,
  }))
})

const upstreamSteps = computed(() => stepLinksOf('up'))
const downstreamSteps = computed(() => stepLinksOf('down'))

const compareColumns = computed<CompareColumn[]>(() =>
  comparePaperIds.value.map((paperId) => {
    const paper = projectPapers.value.find((item) => item.paperId === paperId)
    return {
      paperId,
      title: paper ? shortPaperTitle(paper.title) : `文献 #${paperId}`,
    }
  }),
)
const compareRows = computed<CompareRow[]>(() =>
  EXPERIMENT_FLOW_STAGES.map((stage) => {
    const nodesByPaper: Record<number, GraphNode[]> = {}
    compareColumns.value.forEach((column) => {
      nodesByPaper[column.paperId] = (compareGraphs.value[column.paperId] ?? []).filter((node) =>
        stage.types.includes(node.knowledgeType),
      )
    })
    return { key: stage.key, label: stage.label, nodesByPaper }
  }),
)

function nodeTypeLabel(type: string): string {
  return KNOWLEDGE_TYPE_LABELS[type] ?? type
}

function relationLabel(type: string): string {
  return RELATION_TYPE_LABELS[type as KnowledgeRelationType] ?? type
}

function stageLabelOf(type: string): string {
  const stage = EXPERIMENT_FLOW_STAGES.find((item) => item.types.includes(type))
  return stage?.label ?? nodeTypeLabel(type)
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

function resolveError(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function shortPaperTitle(title: string): string {
  return title.length > 16 ? `${title.slice(0, 16)}…` : title
}

function nodeById(id: number): GraphNode | null {
  return allNodes.value.find((node) => node.id === id) ?? null
}

function stepLinksOf(direction: 'up' | 'down'): StepLink[] {
  const node = selectedNode.value
  if (!node) {
    return []
  }
  const links: StepLink[] = []
  visibleEdges.value.forEach((edge) => {
    const matched =
      direction === 'up' ? edge.targetId === node.id : edge.sourceId === node.id
    if (!matched) {
      return
    }
    const otherId = direction === 'up' ? edge.sourceId : edge.targetId
    if (otherId === node.id) {
      return
    }
    const other = nodeById(otherId)
    if (other) {
      links.push({ edge, node: other })
    }
  })
  return links
}

async function loadProjectPapers(): Promise<void> {
  if (!props.projectId) {
    projectPapers.value = []
    return
  }
  try {
    const result = await fetchProjectPapers(props.projectId, {
      pageNum: 1,
      pageSize: PROJECT_PAPER_SIZE,
    })
    projectPapers.value = result.records
  } catch {
    projectPapers.value = []
  }
}

async function loadGraph(): Promise<void> {
  if (!props.projectId) {
    loading.value = false
    return
  }
  const request = ++graphRequest
  loading.value = true
  emit('loading', true)
  errorMessage.value = ''
  try {
    const data = await fetchKnowledgeGraph(props.projectId, {
      view: 'experiment',
      knowledgeType: knowledgeTypeFilter.value || undefined,
      paperId: paperIdFilter.value,
      includePendingRelations: true,
    })
    if (request !== graphRequest) {
      return
    }
    graph.value = data
    if (
      selectedNodeId.value !== null &&
      !data.nodes.some((node) => node.id === selectedNodeId.value)
    ) {
      selectedNodeId.value = null
    }
    if (
      selectedEdgeId.value !== null &&
      !data.edges.some((edge) => edge.id === selectedEdgeId.value)
    ) {
      selectedEdgeId.value = null
    }
    emit('loaded', data)
  } catch (error) {
    if (request === graphRequest) {
      graph.value = null
      errorMessage.value = resolveError(error, '实验过程图谱加载失败，请稍后重试')
    }
  } finally {
    if (request === graphRequest) {
      loading.value = false
      emit('loading', false)
    }
  }
}

async function ensurePaper(paperId: number | null | undefined): Promise<void> {
  if (!paperId || papers.value[paperId] || paperLoading.has(paperId)) {
    return
  }
  paperLoading.add(paperId)
  try {
    const paper = await fetchPaper(paperId)
    papers.value = { ...papers.value, [paperId]: paper }
  } catch {
    // 文献元数据加载失败时回退为项目文献标题或文献编号
  } finally {
    paperLoading.delete(paperId)
  }
}

function paperTitle(paperId: number | null | undefined): string {
  if (!paperId) {
    return '未知文献'
  }
  return (
    papers.value[paperId]?.title ??
    projectPapers.value.find((paper) => paper.paperId === paperId)?.title ??
    `文献 #${paperId}`
  )
}

function selectNode(id: number): void {
  selectedNodeId.value = id
  selectedEdgeId.value = null
}

/** 跨图谱跳转：图谱加载完成后自动选中路由中指定的实体 */
useGraphRouteNode(() => allNodes.value, selectNode)

function selectEdge(id: number): void {
  selectedEdgeId.value = id
  selectedNodeId.value = null
}

function clearSelection(): void {
  selectedNodeId.value = null
  selectedEdgeId.value = null
}

function handleNodeSearchChange(value: unknown): void {
  if (typeof value === 'number') {
    selectNode(value)
  } else {
    clearSelection()
  }
}

function handlePaperChange(value: unknown): void {
  paperIdFilter.value = typeof value === 'number' ? value : null
}

function handleNodeDrag(id: number, x: number, y: number): void {
  dragTo(id, x, y)
}

function handleDragStart(id: number): void {
  startDrag(id)
}

function selectStage(types: string[]): void {
  const node = displayNodes.value.find((item) => types.includes(item.knowledgeType))
  if (node) {
    selectNode(node.id)
  }
}

function openPaper(paperId: number): void {
  void router.push({ name: 'literature-detail', params: { paperId } })
}

function openSourcePage(
  paperId: number | null | undefined,
  pageNumber: number | null | undefined,
): void {
  if (!paperId || !pageNumber) {
    return
  }
  void router.push({
    name: 'literature-read',
    params: { paperId },
    query: { page: String(pageNumber) },
  })
}

function openKnowledgeDetail(id: number): void {
  void router.push({ name: 'knowledge-detail', params: { id } })
}

function openCompare(): void {
  if (comparePaperIds.value.length === 0) {
    const preset = paperIdFilter.value
      ? [paperIdFilter.value]
      : projectPapers.value.slice(0, COMPARE_LIMIT).map((paper) => paper.paperId)
    comparePaperIds.value = preset
  }
  compareVisible.value = true
}

async function loadCompareGraphs(): Promise<void> {
  const ids = [...comparePaperIds.value]
  const request = ++compareRequest
  if (!props.projectId || ids.length === 0) {
    compareGraphs.value = {}
    compareLoading.value = false
    compareError.value = ''
    return
  }
  compareLoading.value = true
  compareError.value = ''
  try {
    const results = await Promise.allSettled(
      ids.map(async (paperId) => {
        const data = await fetchKnowledgeGraph(props.projectId, {
          view: 'experiment',
          paperId,
          includePendingRelations: true,
        })
        return [paperId, data.nodes] as const
      }),
    )
    if (request !== compareRequest) {
      return
    }
    const graphs: Record<number, GraphNode[]> = {}
    let failed = 0
    results.forEach((result, index) => {
      if (result.status === 'fulfilled') {
        graphs[result.value[0]] = result.value[1]
      } else {
        graphs[ids[index]] = []
        failed += 1
      }
    })
    compareGraphs.value = graphs
    if (failed > 0) {
      compareError.value = `${failed} 篇论文的实验数据加载失败，已展示其余论文`
    }
  } catch (error) {
    if (request === compareRequest) {
      compareError.value = resolveError(error, '跨论文对比数据加载失败，请稍后重试')
    }
  } finally {
    if (request === compareRequest) {
      compareLoading.value = false
    }
  }
}

/** 从对比表定位到具体步骤：切到对应论文流程后选中节点 */
async function focusCompareNode(paperId: number, nodeId: number): Promise<void> {
  compareVisible.value = false
  suppressFilterWatch = true
  paperIdFilter.value = paperId
  try {
    await loadGraph()
  } finally {
    suppressFilterWatch = false
  }
  selectNode(nodeId)
}

watch(selectedNodeId, async (id) => {
  const request = ++nodeDetailRequest
  nodeDetail.value = null
  if (id === null) {
    return
  }
  nodeDetailLoading.value = true
  try {
    const detail = await fetchKnowledge(id)
    if (request !== nodeDetailRequest) {
      return
    }
    nodeDetail.value = detail
    await Promise.all(detail.sources.map((source) => ensurePaper(source.paperId)))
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

watch(selectedEdge, async (edge) => {
  const request = ++edgeDetailRequest
  edgeDetail.value = null
  if (!edge) {
    return
  }
  if (edge.paperId) {
    void ensurePaper(edge.paperId)
  }
  edgeDetailLoading.value = true
  try {
    const detail = await fetchKnowledgeRelationDetail(edge.id)
    if (request !== edgeDetailRequest) {
      return
    }
    edgeDetail.value = detail
    await Promise.all(detail.evidence.map((item) => ensurePaper(item.paperId)))
  } catch {
    if (request === edgeDetailRequest) {
      edgeDetail.value = null
    }
  } finally {
    if (request === edgeDetailRequest) {
      edgeDetailLoading.value = false
    }
  }
})

watch([knowledgeTypeFilter, paperIdFilter], () => {
  if (!suppressFilterWatch) {
    void loadGraph()
  }
})

watch(showPendingEdges, () => {
  if (
    selectedEdgeId.value !== null &&
    !visibleEdges.value.some((edge) => edge.id === selectedEdgeId.value)
  ) {
    selectedEdgeId.value = null
  }
})

watch(compareVisible, (visible) => {
  if (visible) {
    void loadCompareGraphs()
  }
})

watch(comparePaperIds, () => {
  if (compareVisible.value) {
    void loadCompareGraphs()
  }
})

watch(
  () => props.projectId,
  () => {
    void loadProjectPapers()
    void loadGraph()
  },
  { immediate: true },
)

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

onMounted(async () => {
  await nextTick()
  measureCanvas()
  if (canvasWrapper.value) {
    resizeObserver = new ResizeObserver(measureCanvas)
    resizeObserver.observe(canvasWrapper.value)
  }
})

onUnmounted(() => {
  resizeObserver?.disconnect()
  resizeObserver = null
})
</script>

<template>
  <div class="experiment-body">
    <div class="experiment-main">
      <div v-if="!loading && !errorMessage && allNodes.length" class="experiment-toolbar">
        <div class="toolbar-summary">
          <span class="toolbar-count">
            {{ displayNodes.length }} 步骤 · {{ displayEdges.length }} 关系
          </span>
        </div>
        <div class="toolbar-actions">
          <el-popover placement="bottom-end" :width="320" trigger="click">
            <template #reference>
              <el-button size="small">筛选</el-button>
            </template>
            <div class="filter-panel">
              <p class="filter-title">实验流程筛选</p>
              <el-select
                :model-value="paperIdFilter"
                class="filter-select"
                placeholder="按论文查看完整流程"
                filterable
                clearable
                @change="handlePaperChange"
              >
                <el-option
                  v-for="option in paperOptions"
                  :key="option.value"
                  :value="option.value"
                  :label="option.label"
                />
              </el-select>
              <el-select
                v-model="knowledgeTypeFilter"
                class="filter-select"
                placeholder="步骤类型"
                clearable
              >
                <el-option
                  v-for="option in typeOptions"
                  :key="option.value"
                  :value="option.value"
                  :label="option.label"
                />
              </el-select>
              <el-select
                :model-value="selectedNodeId"
                class="filter-select"
                placeholder="定位步骤"
                filterable
                clearable
                @change="handleNodeSearchChange"
              >
                <el-option
                  v-for="option in nodeOptions"
                  :key="option.value"
                  :value="option.value"
                  :label="option.label"
                />
              </el-select>
              <div class="filter-row">
                <span class="toolbar-label">流程方向</span>
                <div class="layout-switch">
                  <button
                    type="button"
                    :class="{ 'is-active': orientation === 'vertical' }"
                    @click="orientation = 'vertical'"
                  >
                    纵向
                  </button>
                  <button
                    type="button"
                    :class="{ 'is-active': orientation === 'horizontal' }"
                    @click="orientation = 'horizontal'"
                  >
                    横向
                  </button>
                </div>
              </div>
              <div class="filter-row">
                <el-checkbox v-model="hideUnrelated">仅显示上下游</el-checkbox>
                <el-checkbox v-model="showPendingEdges">显示待审核关系</el-checkbox>
              </div>
              <div class="filter-legend">
                <span class="legend-item"><span class="legend-dot"></span>已审核</span>
                <span class="legend-item"><span class="legend-dot is-pending"></span>待审核</span>
                <span class="legend-item"><span class="legend-line"></span>已确认关系</span>
                <span class="legend-item"><span class="legend-line is-pending"></span>待审核关系</span>
              </div>
            </div>
          </el-popover>
          <el-button
            size="small"
            :disabled="projectPapers.length === 0"
            @click="openCompare"
          >
            跨论文对比
          </el-button>
        </div>
      </div>

      <div ref="canvasWrapper" class="canvas-wrapper">
        <div v-if="loading" class="state-card">
          <LoadingSkeleton :rows="6" />
        </div>
        <div v-else-if="errorMessage" class="state-card">
          <ErrorState :message="errorMessage" @retry="loadGraph()" />
        </div>
        <div v-else-if="displayNodes.length === 0" class="state-card">
          <EmptyState
            title="暂无实验流程数据"
            description="当前范围内没有已抽取的实验过程知识，请先在知识库中审核实验步骤，或调整论文与类型筛选"
          />
        </div>
        <GraphCanvas
          v-else
          shape="card"
          :nodes="displayNodes"
          :edges="displayEdges"
          :positions="positions"
          :width="canvasSize.width"
          :height="canvasSize.height"
          :selected-node-id="selectedNodeId"
          :selected-edge-id="selectedEdgeId"
          :focus-node-ids="focusNodeIds"
          :focus-edge-ids="focusEdgeIds"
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
      </div>
    </div>

    <aside class="detail-panel">
      <template v-if="selectedNode">
        <div class="panel-head">
          <span class="panel-eyebrow">实验步骤</span>
          <h3 class="panel-title">{{ selectedNode.title }}</h3>
          <div class="panel-tags">
            <span class="tag">{{ nodeTypeLabel(selectedNode.knowledgeType) }}</span>
            <span class="tag" :class="{ 'is-pending': selectedNode.reviewStatus !== 'APPROVED' }">
              {{
                selectedNode.reviewStatus === 'APPROVED'
                  ? '已审核'
                  : selectedNode.reviewStatus === 'REJECTED'
                    ? '已驳回'
                    : '待审核'
              }}
            </span>
            <span class="tag" :class="{ 'is-published': selectedNode.published }">
              {{ selectedNode.published ? '已发布' : '未发布' }}
            </span>
          </div>
        </div>
        <div v-loading="nodeDetailLoading" class="panel-content">
          <p class="panel-desc panel-summary">
            {{ nodeDetail?.content || '正在加载步骤说明…' }}
          </p>
          <dl class="panel-meta">
            <div><dt>所属环节</dt><dd>{{ stageLabelOf(selectedNode.knowledgeType) }}</dd></div>
            <div><dt>上下游</dt><dd>{{ upstreamSteps.length }} / {{ downstreamSteps.length }}</dd></div>
            <div><dt>来源证据</dt><dd>{{ selectedNode.sourceCount }}</dd></div>
          </dl>
          <div class="panel-actions">
            <el-button size="small" @click="openKnowledgeDetail(selectedNode.id)">
              知识详情
            </el-button>
            <el-button size="small" @click="expandDepth = expandDepth === 1 ? 2 : 1">
              {{ expandDepth === 1 ? '展开两跳' : '收起一跳' }}
            </el-button>
            <el-button
              size="small"
              :type="hideUnrelated ? 'primary' : 'default'"
              plain
              @click="hideUnrelated = !hideUnrelated"
            >
              {{ hideUnrelated ? '显示全部' : '仅显示上下游' }}
            </el-button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">所属论文</p>
            <p v-if="nodePapers.length === 0" class="panel-empty">
              该步骤没有关联来源论文
            </p>
            <button
              v-for="paper in nodePapers"
              :key="paper.id"
              type="button"
              class="relation-row"
              @click="openPaper(paper.id)"
            >
              <span class="relation-type">来源论文</span>
              <span class="relation-title">
                {{ paper.title }}<template v-if="paper.year"> · {{ paper.year }}</template>
              </span>
            </button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">上游步骤（输入，{{ upstreamSteps.length }}）</p>
            <p v-if="upstreamSteps.length === 0" class="panel-empty">
              没有已抽取的上游步骤
            </p>
            <button
              v-for="link in upstreamSteps"
              :key="`up-${link.edge.id}`"
              type="button"
              class="relation-row"
              @click="selectNode(link.node.id)"
            >
              <span class="relation-type">{{ relationLabel(link.edge.relationType) }}</span>
              <span class="relation-title">{{ link.node.title }}</span>
            </button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">下游步骤（输出，{{ downstreamSteps.length }}）</p>
            <p v-if="downstreamSteps.length === 0" class="panel-empty">
              没有已抽取的下游步骤
            </p>
            <button
              v-for="link in downstreamSteps"
              :key="`down-${link.edge.id}`"
              type="button"
              class="relation-row"
              @click="selectNode(link.node.id)"
            >
              <span class="relation-type">{{ relationLabel(link.edge.relationType) }}</span>
              <span class="relation-title">{{ link.node.title }}</span>
            </button>
          </div>

          <GraphViewsSection :knowledge-id="selectedNode.id" current-view="experiment" />

          <div class="panel-section">
            <p class="panel-section-title">原文证据</p>
            <p v-if="nodeSources.length === 0" class="panel-empty">暂无来源证据</p>
            <div v-for="source in nodeSources" :key="source.id" class="source-item">
              <div class="source-head">
                <span class="source-paper">{{ paperTitle(source.paperId) }}</span>
                <span v-if="source.section" class="source-page">{{ source.section }}</span>
                <span v-if="source.pageNumber" class="source-page">
                  第 {{ source.pageNumber }} 页
                </span>
                <el-button
                  v-if="source.pageNumber"
                  link
                  type="primary"
                  size="small"
                  @click="openSourcePage(source.paperId, source.pageNumber)"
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
            </div>
          </div>
        </div>
      </template>

      <template v-else-if="selectedEdge">
        <div class="panel-head">
          <span class="panel-eyebrow">流程关系</span>
          <h3 class="panel-title">{{ relationLabel(selectedEdge.relationType) }}</h3>
          <div class="panel-tags">
            <span class="tag">{{ sourceTypeLabel(selectedEdge.sourceType) }}</span>
            <span class="tag" :class="{ 'is-pending': selectedEdge.reviewStatus !== 'APPROVED' }">
              {{ selectedEdge.reviewStatus === 'APPROVED' ? '已确认' : '待审核' }}
            </span>
            <span class="tag">{{ judgmentLabel(selectedEdge.judgmentType) }}</span>
          </div>
        </div>
        <div class="panel-content">
          <div class="relation-flow">
            <button type="button" class="flow-node" @click="selectNode(selectedEdge.sourceId)">
              {{ nodeById(selectedEdge.sourceId)?.title ?? '—' }}
            </button>
            <span class="flow-arrow">↓</span>
            <button type="button" class="flow-node" @click="selectNode(selectedEdge.targetId)">
              {{ nodeById(selectedEdge.targetId)?.title ?? '—' }}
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
            <div v-loading="edgeDetailLoading">
              <p v-if="edgeEvidence.length === 0 && !selectedEdge.paperId" class="panel-empty">
                该关系没有来源论文
              </p>
              <div v-for="item in edgeEvidence" :key="item.id" class="source-item">
                <div class="source-head">
                  <span class="source-paper">{{ paperTitle(item.paperId) }}</span>
                  <span v-if="item.section" class="source-page">{{ item.section }}</span>
                  <span v-if="item.pageNumber" class="source-page">第 {{ item.pageNumber }} 页</span>
                  <el-button
                    v-if="item.pageNumber"
                    link
                    type="primary"
                    size="small"
                    @click="openSourcePage(item.paperId, item.pageNumber)"
                  >
                    跳转原文
                  </el-button>
                  <el-button
                    v-else-if="item.paperId"
                    link
                    type="primary"
                    size="small"
                    @click="openPaper(item.paperId)"
                  >
                    打开论文
                  </el-button>
                </div>
                <p v-if="item.evidenceText" class="source-evidence">{{ item.evidenceText }}</p>
              </div>
              <div v-if="edgeEvidence.length === 0 && selectedEdge.paperId" class="source-item">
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
                    @click="openSourcePage(selectedEdge.paperId, selectedEdge.evidencePage)"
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
              </div>
            </div>
          </div>
          <div class="panel-actions">
            <el-button size="small" @click="selectNode(selectedEdge.sourceId)">查看起点</el-button>
            <el-button size="small" @click="selectNode(selectedEdge.targetId)">查看终点</el-button>
          </div>
        </div>
      </template>

      <template v-else>
        <div class="panel-head">
          <span class="panel-eyebrow">阅读指南</span>
          <h3 class="panel-title">实验流程</h3>
        </div>
        <p class="panel-desc">
          按数据来源、数据集、预处理、划分、配置、模型、指标与结果的顺序阅读；
          点击步骤查看输入输出、上下游与原文证据。缺失步骤只做标注，不会自动补齐。
        </p>

        <div class="panel-section">
          <p class="panel-section-title">
            流程完整性（{{ presentStageCount }}/{{ completeness.length }}）
          </p>
          <p v-if="allNodes.length === 0" class="panel-empty">当前范围暂无实验步骤</p>
          <div v-else class="stage-list">
            <button
              v-for="stage in completeness"
              :key="stage.key"
              type="button"
              class="stage-row"
              :class="{ 'is-missing': stage.count === 0 }"
              :disabled="stage.count === 0"
              @click="selectStage(stage.types)"
            >
              <span class="stage-name">
                <span class="stage-dot" :class="{ 'is-missing': stage.count === 0 }"></span>
                {{ stage.label }}
              </span>
              <span class="stage-status">
                {{ stage.count > 0 ? `${stage.count} 项` : '未抽取到' }}
              </span>
            </button>
          </div>
          <p class="panel-note stage-note">
            「未抽取到」表示当前范围没有对应的已抽取知识，不代表论文未执行该步骤。
          </p>
        </div>

        <div class="panel-section">
          <p class="panel-section-title">步骤类型（颜色）</p>
          <div class="legend-list">
            <span v-for="group in legendGroups" :key="group.group" class="legend-item">
              <span class="legend-dot" :style="{ backgroundColor: group.color }"></span>
              <span>{{ group.group }}</span>
            </span>
          </div>
        </div>

        <div class="panel-section">
          <p class="panel-section-title">关系类型（箭头=方向）</p>
          <div class="relation-type-list">
            <span v-for="key in experimentRelationKeys" :key="key" class="relation-type-item">
              <span class="relation-key">
                <span class="edge-dot" :style="{ backgroundColor: relationStyleOf(key).color }"></span>
                {{ key }}
              </span>
              <span class="relation-type-label">{{ relationLabel(key) }}</span>
            </span>
          </div>
        </div>

        <div class="panel-section">
          <p class="panel-section-title">跨论文比较</p>
          <p class="panel-note">
            不同论文的数据集、实验条件与指标定义可能不同，只能并列对照，数值不可直接比较；
            请打开节点查看原文上下文。
          </p>
        </div>
      </template>
    </aside>
  </div>

  <el-dialog v-model="compareVisible" title="跨论文实验流程对比" width="860px" top="6vh">
    <div class="compare-toolbar">
      <el-select
        v-model="comparePaperIds"
        class="compare-select"
        multiple
        filterable
        collapse-tags
        :multiple-limit="COMPARE_LIMIT"
        placeholder="选择论文进行并列对照"
      >
        <el-option
          v-for="option in paperOptions"
          :key="option.value"
          :value="option.value"
          :label="option.label"
        />
      </el-select>
      <span class="compare-hint">最多 {{ COMPARE_LIMIT }} 篇</span>
    </div>
    <p class="compare-note">
      下表只列出各论文已抽取到的实验知识。不同数据集、实验条件和指标定义下的结果不能直接比较，
      点击条目可回到对应论文的流程查看原文证据。
    </p>
    <p v-if="compareError" class="compare-error">{{ compareError }}</p>
    <div v-loading="compareLoading" class="compare-body">
      <el-table
        v-if="compareColumns.length"
        :data="compareRows"
        size="small"
        border
        class="compare-table"
      >
        <el-table-column label="对比维度" width="116" fixed>
          <template #default="{ row }">{{ row.label }}</template>
        </el-table-column>
        <el-table-column
          v-for="column in compareColumns"
          :key="column.paperId"
          :label="column.title"
          min-width="190"
        >
          <template #default="{ row }">
            <div v-if="row.nodesByPaper[column.paperId]?.length" class="compare-nodes">
              <button
                v-for="node in row.nodesByPaper[column.paperId]"
                :key="node.id"
                type="button"
                class="compare-node"
                @click="focusCompareNode(column.paperId, node.id)"
              >
                {{ node.title }}
                <span v-if="node.reviewStatus !== 'APPROVED'" class="compare-pending">
                  待审核
                </span>
              </button>
            </div>
            <span v-else class="compare-empty">未抽取到</span>
          </template>
        </el-table-column>
      </el-table>
      <EmptyState
        v-else
        title="请选择论文"
        description="选择 2-4 篇论文后，按实验维度并列查看已抽取知识；系统不会用推测补齐缺失步骤"
      />
    </div>
  </el-dialog>
</template>

<style scoped>
.experiment-body {
  display: flex;
  flex: 1;
  gap: var(--space-4);
  min-height: 360px;
}

.experiment-main {
  display: flex;
  flex-direction: column;
  flex: 1;
  gap: var(--space-2);
  min-width: 0;
  min-height: 0;
}

.canvas-wrapper {
  position: relative;
  flex: 1;
  min-width: 0;
  min-height: 0;
}

.state-card {
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.experiment-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.toolbar-summary {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  min-width: 0;
}

.toolbar-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.toolbar-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-shrink: 0;
}

.filter-panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.filter-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.filter-select {
  width: 100%;
}

.filter-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.filter-legend {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-3);
  padding-top: var(--space-2);
  border-top: 1px dashed var(--color-border);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.toolbar-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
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

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  white-space: nowrap;
}

.legend-dot {
  display: inline-block;
  width: 9px;
  height: 9px;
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
  width: 18px;
  height: 1.5px;
  background-color: var(--color-primary-light-3);
}

.legend-line.is-pending {
  height: 0;
  background: none;
  border-top: 1px dashed var(--color-border-strong);
}

.detail-panel {
  width: 360px;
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

.panel-content {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.panel-summary {
  margin-bottom: var(--space-2);
  white-space: pre-wrap;
}

.panel-meta {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: var(--space-3);
  margin: var(--space-4) 0;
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
  margin-bottom: var(--space-4);
}

.panel-section {
  margin-top: var(--space-4);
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

.panel-note {
  margin: 0;
  padding: var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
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

.source-page {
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

.relation-flow {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  margin: var(--space-2) 0 var(--space-3);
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
  color: var(--color-primary);
  text-decoration: underline;
}

.flow-arrow {
  font-family: var(--font-family-mono);
  color: var(--color-text-tertiary);
}

.legend-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.legend-list .legend-item {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.legend-list .legend-dot {
  width: 11px;
  height: 11px;
}

.stage-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}.stage-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  width: 100%;
  padding: var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  text-align: left;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  cursor: pointer;
}

.stage-row:hover:not(:disabled) {
  background-color: var(--color-bg-hover);
  border-color: var(--color-border);
}

.stage-row:disabled {
  opacity: 1;
  cursor: default;
}

.stage-row.is-missing {
  color: var(--color-text-tertiary);
}

.stage-name {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
}

.stage-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background-color: var(--color-primary);
}

.stage-dot.is-missing {
  background-color: transparent;
  border: 1px dashed var(--color-border-strong);
}

.stage-status {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.stage-note {
  margin-top: var(--space-2);
}

.relation-type-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.relation-type-item {
  display: flex;
  justify-content: space-between;
  font-size: var(--font-size-sm);
}

.relation-key {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-family: var(--font-family-mono);
  color: var(--color-text-tertiary);
}

.relation-type-label {
  color: var(--color-text-secondary);
}

.edge-dot {
  display: inline-block;
  width: 16px;
  height: 3px;
  border-radius: 1px;
}

.compare-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.compare-select {
  flex: 1;
}

.compare-hint {
  flex-shrink: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.compare-note {
  margin: var(--space-3) 0 var(--space-2);
  padding: var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.compare-error {
  margin: 0 0 var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-warning);
}

.compare-body {
  min-height: 200px;
}

.compare-nodes {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.compare-node {
  padding: 0;
  font-family: inherit;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-primary);
  text-align: left;
  background: transparent;
  border: none;
  cursor: pointer;
}

.compare-node:hover {
  color: var(--color-primary);
  text-decoration: underline;
}

.compare-pending {
  margin-left: var(--space-1);
  color: var(--color-text-tertiary);
}

.compare-empty {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

@media (max-width: 760px) {
  .detail-panel {
    display: none;
  }
}
</style>
