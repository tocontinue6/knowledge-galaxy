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
import { CONCLUSION_KNOWLEDGE_TYPES, CONCLUSION_RELATION_TYPES } from './graphViews'
import { useGraphLayout, type LayoutMode } from './useGraphLayout'
import { useGraphRouteNode } from './useGraphRouteNode'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

/**
 * 结论证据图谱：研究结论居中，支持/验证证据与反驳/限制证据分侧展示。
 * 结论视图节点 + 跨类型证据节点（方法、数据、概念等）按真实实体 ID 合并，
 * 原文证据来自证据表；AI 推断与待审核内容不做作者结论展示。
 */
const props = defineProps<{
  projectId: number
}>()

const emit = defineEmits<{
  (event: 'loaded', graph: KnowledgeGraph): void
  (event: 'loading', value: boolean): void
}>()

interface EvidenceLink {
  edge: GraphEdge
  node: GraphNode
  direction: 'out' | 'in'
}

const router = useRouter()
const PROJECT_PAPER_SIZE = 100
const CONCLUSION_TYPE_SET = new Set(CONCLUSION_KNOWLEDGE_TYPES)
const CONCLUSION_RELATION_SET = new Set<string>(CONCLUSION_RELATION_TYPES)
const CORE_TYPES = new Set(['FINDING', 'RESEARCH_CONCLUSION', 'HYPOTHESIS'])
const SUPPORT_RELATIONS = new Set([
  'SUPPORTS',
  'VERIFIES',
  'DERIVES',
  'DERIVED_FROM',
  'CAUSES',
])
const OPPOSE_RELATIONS = new Set(['REFUTES', 'CONTRASTS'])
const LIMIT_RELATIONS = new Set(['LIMITS'])

const conclusionGraph = ref<KnowledgeGraph | null>(null)
const overviewGraph = ref<KnowledgeGraph | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const evidenceWarning = ref('')
const layout = ref<LayoutMode>('evidence')
const keyword = ref('')
const knowledgeTypeFilter = ref('')
const paperIdFilter = ref<number | null>(null)
const problemFilterId = ref<number | null>(null)
const conclusionFilterId = ref<number | null>(null)
const showPendingEdges = ref(true)
const hideUnrelated = ref(false)
const expandDepth = ref<1 | 2>(1)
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

let graphRequest = 0
let nodeDetailRequest = 0
let edgeDetailRequest = 0
let resizeObserver: ResizeObserver | null = null
const paperLoading = new Set<number>()

/** 结论视图节点 + 与结论直接相连的跨类型证据节点（同一实体 ID，不复制数据） */
const mergedGraph = computed<{ nodes: GraphNode[]; edges: GraphEdge[] }>(() => {
  const conclusion = conclusionGraph.value
  if (!conclusion) {
    return { nodes: [], edges: [] }
  }
  const conclusionIds = new Set(conclusion.nodes.map((node) => node.id))
  const nodeMap = new Map<number, GraphNode>()
  conclusion.nodes.forEach((node) => nodeMap.set(node.id, node))
  const edgeMap = new Map<number, GraphEdge>()
  conclusion.edges.forEach((edge) => edgeMap.set(edge.id, edge))
  const overview = overviewGraph.value
  if (overview) {
    const overviewNodes = new Map(overview.nodes.map((node) => [node.id, node]))
    overview.edges.forEach((edge) => {
      if (!CONCLUSION_RELATION_SET.has(edge.relationType)) {
        return
      }
      const sourceIn = conclusionIds.has(edge.sourceId)
      const targetIn = conclusionIds.has(edge.targetId)
      if (!sourceIn && !targetIn) {
        return
      }
      if (paperIdFilter.value && edge.paperId && edge.paperId !== paperIdFilter.value) {
        return
      }
      edgeMap.set(edge.id, edge)
      if (!sourceIn) {
        const source = overviewNodes.get(edge.sourceId)
        if (source) {
          nodeMap.set(source.id, source)
        }
      }
      if (!targetIn) {
        const target = overviewNodes.get(edge.targetId)
        if (target) {
          nodeMap.set(target.id, target)
        }
      }
    })
  }
  return { nodes: [...nodeMap.values()], edges: [...edgeMap.values()] }
})

const allNodes = computed(() => mergedGraph.value.nodes)
const allEdges = computed(() => mergedGraph.value.edges)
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

function neighborIdsOf(id: number): Set<number> {
  const allowed = new Set<number>([id])
  allEdges.value.forEach((edge) => {
    if (edge.sourceId === id) {
      allowed.add(edge.targetId)
    }
    if (edge.targetId === id) {
      allowed.add(edge.sourceId)
    }
  })
  return allowed
}

/** 筛选后的节点集合：类型、关键词、研究问题、结论 */
const scopeNodes = computed<GraphNode[]>(() => {
  const term = keyword.value.trim().toLowerCase()
  let nodes = allNodes.value.filter(
    (node) => !knowledgeTypeFilter.value || node.knowledgeType === knowledgeTypeFilter.value,
  )
  if (term) {
    nodes = nodes.filter(
      (node) =>
        node.title.toLowerCase().includes(term) ||
        nodeTypeLabel(node.knowledgeType).toLowerCase().includes(term),
    )
  }
  if (problemFilterId.value !== null) {
    const allowed = neighborIdsOf(problemFilterId.value)
    nodes = nodes.filter((node) => allowed.has(node.id))
  }
  if (conclusionFilterId.value !== null) {
    const allowed = neighborIdsOf(conclusionFilterId.value)
    nodes = nodes.filter((node) => allowed.has(node.id))
  }
  return nodes
})

const scopeEdges = computed<GraphEdge[]>(() => {
  const ids = new Set(scopeNodes.value.map((node) => node.id))
  return visibleEdges.value.filter(
    (edge) => ids.has(edge.sourceId) && ids.has(edge.targetId),
  )
})

const focusNodeIds = computed<number[]>(() => {
  const node = selectedNode.value
  if (!node) {
    return []
  }
  const result = new Set<number>([node.id])
  let frontier = new Set<number>([node.id])
  for (let step = 0; step < expandDepth.value; step += 1) {
    const next = new Set<number>()
    scopeEdges.value.forEach((edge) => {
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
  return scopeEdges.value
    .filter((edge) => allowed.has(edge.sourceId) && allowed.has(edge.targetId))
    .map((edge) => edge.id)
})

const displayNodes = computed<GraphNode[]>(() => {
  if (!hideUnrelated.value || !selectedNode.value) {
    return scopeNodes.value
  }
  const allowed = new Set(focusNodeIds.value)
  return scopeNodes.value.filter((node) => allowed.has(node.id))
})

const displayEdges = computed<GraphEdge[]>(() => {
  if (!hideUnrelated.value || !selectedNode.value) {
    return scopeEdges.value
  }
  const allowed = new Set(focusNodeIds.value)
  return scopeEdges.value.filter(
    (edge) => allowed.has(edge.sourceId) && allowed.has(edge.targetId),
  )
})

const { positions, hiddenLabelIds, layoutRevision, relayout, startDrag, dragTo, endDrag } =
  useGraphLayout(displayNodes, displayEdges, layout, canvasSize)

const coreCountInScope = computed(
  () => displayNodes.value.filter((node) => CORE_TYPES.has(node.knowledgeType)).length,
)
const paperOptions = computed(() =>
  projectPapers.value.map((paper) => ({
    value: paper.paperId,
    label: `${paper.title}${paper.publicationYear ? ` · ${paper.publicationYear}` : ''}`,
  })),
)
const problemOptions = computed(() =>
  allNodes.value
    .filter((node) => node.knowledgeType === 'RESEARCH_PROBLEM')
    .map((node) => ({ value: node.id, label: node.title })),
)
const conclusionOptions = computed(() =>
  allNodes.value
    .filter((node) => CORE_TYPES.has(node.knowledgeType))
    .map((node) => ({
      value: node.id,
      label: `${node.title} · ${nodeTypeLabel(node.knowledgeType)}`,
    })),
)
const nodeOptions = computed(() =>
  allNodes.value.map((node) => ({
    value: node.id,
    label: `${node.title} · ${nodeTypeLabel(node.knowledgeType)}`,
  })),
)
const availableTypeOptions = computed(() => {
  const types = [...new Set(allNodes.value.map((node) => node.knowledgeType))]
  return types
    .sort((a, b) => nodeTypeLabel(a).localeCompare(nodeTypeLabel(b), 'zh-Hans-CN'))
    .map((type) => ({ value: type, label: nodeTypeLabel(type) }))
})

const legendGroups = computed(() =>
  KNOWLEDGE_TYPE_GROUPS.map((group) => ({
    ...group,
    types: group.types.filter((type) => CONCLUSION_TYPE_SET.has(type)),
  })).filter((group) => group.types.length > 0),
)
const conclusionRelationKeys = CONCLUSION_RELATION_TYPES

const supportLinks = computed(() => evidenceLinksOf(SUPPORT_RELATIONS))
const opposeLinks = computed(() => evidenceLinksOf(OPPOSE_RELATIONS))
const limitLinks = computed(() => evidenceLinksOf(LIMIT_RELATIONS))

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
const isAiNode = computed(() => {
  const sourceType = nodeDetail.value?.sourceType
  return sourceType === 'AI_SUGGESTED' || sourceType === 'AI_DRAFT'
})

function nodeTypeLabel(type: string): string {
  return KNOWLEDGE_TYPE_LABELS[type] ?? type
}

function relationLabel(type: string): string {
  return RELATION_TYPE_LABELS[type as KnowledgeRelationType] ?? type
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

function evidenceLinksOf(types: Set<string>): EvidenceLink[] {
  const node = selectedNode.value
  if (!node) {
    return []
  }
  const links: EvidenceLink[] = []
  visibleEdges.value.forEach((edge) => {
    if (!types.has(edge.relationType)) {
      return
    }
    if (edge.sourceId !== node.id && edge.targetId !== node.id) {
      return
    }
    const otherId = edge.sourceId === node.id ? edge.targetId : edge.sourceId
    if (otherId === node.id) {
      return
    }
    const other = allNodes.value.find((item) => item.id === otherId)
    if (other) {
      links.push({
        edge,
        node: other,
        direction: edge.sourceId === node.id ? 'out' : 'in',
      })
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
  evidenceWarning.value = ''
  try {
    const [conclusionResult, overviewResult] = await Promise.allSettled([
      fetchKnowledgeGraph(props.projectId, {
        view: 'conclusion',
        paperId: paperIdFilter.value,
        includePendingRelations: true,
      }),
      fetchKnowledgeGraph(props.projectId, {
        view: 'overview',
        includePendingRelations: true,
      }),
    ])
    if (request !== graphRequest) {
      return
    }
    if (conclusionResult.status === 'rejected') {
      conclusionGraph.value = null
      overviewGraph.value = null
      errorMessage.value = resolveError(
        conclusionResult.reason,
        '结论证据图谱加载失败，请稍后重试',
      )
      return
    }
    conclusionGraph.value = conclusionResult.value
    if (overviewResult.status === 'fulfilled') {
      overviewGraph.value = overviewResult.value
    } else {
      overviewGraph.value = null
      evidenceWarning.value = '跨类型证据加载失败，当前仅显示结论视图内的关系'
    }
    const nodeIds = new Set(conclusionResult.value.nodes.map((node) => node.id))
    if (selectedNodeId.value !== null && !nodeIds.has(selectedNodeId.value)) {
      selectedNodeId.value = null
    }
    if (
      selectedEdgeId.value !== null &&
      !conclusionResult.value.edges.some((edge) => edge.id === selectedEdgeId.value)
    ) {
      selectedEdgeId.value = null
    }
    emit('loaded', conclusionResult.value)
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

function handleProblemChange(value: unknown): void {
  problemFilterId.value = typeof value === 'number' ? value : null
}

function handleConclusionChange(value: unknown): void {
  conclusionFilterId.value = typeof value === 'number' ? value : null
}

function handleNodeDrag(id: number, x: number, y: number): void {
  dragTo(id, x, y)
}

function handleDragStart(id: number): void {
  startDrag(id)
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

watch([keyword, knowledgeTypeFilter, problemFilterId, conclusionFilterId], () => {
  if (
    selectedNodeId.value !== null &&
    !scopeNodes.value.some((node) => node.id === selectedNodeId.value)
  ) {
    clearSelection()
  }
})

watch(paperIdFilter, () => {
  void loadGraph()
})

watch(showPendingEdges, () => {
  if (
    selectedEdgeId.value !== null &&
    !visibleEdges.value.some((edge) => edge.id === selectedEdgeId.value)
  ) {
    selectedEdgeId.value = null
  }
})

watch(
  () => props.projectId,
  () => {
    conclusionGraph.value = null
    overviewGraph.value = null
    paperIdFilter.value = null
    problemFilterId.value = null
    conclusionFilterId.value = null
    clearSelection()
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
  <div class="conclusion-body">
    <div class="conclusion-main">
      <div v-if="!loading && !errorMessage && allNodes.length" class="conclusion-toolbar">
        <div class="toolbar-summary">
          <span class="toolbar-count">
            {{ coreCountInScope }} 结论 · {{ displayEdges.length }} 证据关系
          </span>
        </div>
        <div class="toolbar-actions">
          <el-popover placement="bottom-end" :width="340" trigger="click">
            <template #reference>
              <el-button size="small">筛选</el-button>
            </template>
            <div class="filter-panel">
              <p class="filter-title">结论证据筛选</p>
              <el-select
                :model-value="paperIdFilter"
                class="filter-select"
                placeholder="按论文筛选"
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
                :model-value="problemFilterId"
                class="filter-select"
                placeholder="按研究问题筛选"
                filterable
                clearable
                @change="handleProblemChange"
              >
                <el-option
                  v-for="option in problemOptions"
                  :key="option.value"
                  :value="option.value"
                  :label="option.label"
                />
              </el-select>
              <el-select
                :model-value="conclusionFilterId"
                class="filter-select"
                placeholder="按结论筛选"
                filterable
                clearable
                @change="handleConclusionChange"
              >
                <el-option
                  v-for="option in conclusionOptions"
                  :key="option.value"
                  :value="option.value"
                  :label="option.label"
                />
              </el-select>
              <el-input
                v-model="keyword"
                size="small"
                placeholder="搜索结论或证据"
                clearable
              />
              <el-select
                v-model="knowledgeTypeFilter"
                class="filter-select"
                placeholder="实体类型"
                clearable
              >
                <el-option
                  v-for="option in availableTypeOptions"
                  :key="option.value"
                  :value="option.value"
                  :label="option.label"
                />
              </el-select>
              <el-select
                :model-value="selectedNodeId"
                class="filter-select"
                placeholder="定位节点"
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
                <span class="toolbar-label">布局</span>
                <div class="layout-switch">
                  <button
                    type="button"
                    :class="{ 'is-active': layout === 'evidence' }"
                    @click="layout = 'evidence'"
                  >
                    证据布局
                  </button>
                  <button
                    type="button"
                    :class="{ 'is-active': layout === 'force' }"
                    @click="layout = 'force'"
                  >
                    力导向
                  </button>
                </div>
              </div>
              <div class="filter-row">
                <el-checkbox v-model="hideUnrelated">仅显示关联</el-checkbox>
                <el-checkbox v-model="showPendingEdges">显示待审核关系</el-checkbox>
              </div>
              <div class="filter-legend">
                <span class="legend-item"><span class="legend-line"></span>支持/验证</span>
                <span class="legend-item"><span class="legend-line is-dashed"></span>反驳/冲突</span>
                <span class="legend-item"><span class="legend-line is-dotted"></span>限制</span>
              </div>
            </div>
          </el-popover>
        </div>
      </div>

      <p v-if="evidenceWarning" class="evidence-warning">{{ evidenceWarning }}</p>

      <div ref="canvasWrapper" class="canvas-wrapper">
        <div v-if="loading" class="state-card">
          <LoadingSkeleton :rows="6" />
        </div>
        <div v-else-if="errorMessage" class="state-card">
          <ErrorState :message="errorMessage" @retry="loadGraph()" />
        </div>
        <div v-else-if="allNodes.length === 0" class="state-card">
          <EmptyState
            title="暂无结论证据数据"
            description="当前项目没有已抽取的研究结论或发现，请先在知识库中审核结论与实验证据"
          />
        </div>
        <div v-else-if="displayNodes.length === 0" class="state-card">
          <EmptyState
            title="没有符合筛选条件的结论"
            description="请调整论文、研究问题、结论或关键词筛选"
          />
        </div>
        <GraphCanvas
          v-else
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
          <span class="panel-eyebrow">结论与证据</span>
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
            <span v-if="isAiNode" class="tag is-ai">AI 生成</span>
          </div>
        </div>
        <div v-loading="nodeDetailLoading" class="panel-content">
          <p class="panel-desc panel-summary">
            {{ nodeDetail?.content || '正在加载结论说明…' }}
          </p>
          <dl class="panel-meta">
            <div><dt>支持证据</dt><dd>{{ supportLinks.length }}</dd></div>
            <div><dt>反驳证据</dt><dd>{{ opposeLinks.length }}</dd></div>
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
              {{ hideUnrelated ? '显示全部' : '仅显示关联' }}
            </el-button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">支持证据（{{ supportLinks.length }}）</p>
            <p v-if="supportLinks.length === 0" class="panel-empty">没有已抽取的支持证据</p>
            <button
              v-for="link in supportLinks"
              :key="`support-${link.edge.id}-${link.node.id}`"
              type="button"
              class="relation-row is-support"
              @click="selectNode(link.node.id)"
            >
              <span class="relation-type">
                {{ relationLabel(link.edge.relationType) }}
                {{ link.direction === 'out' ? '→' : '←' }}
                · {{ judgmentLabel(link.edge.judgmentType) }}
                <template v-if="link.edge.reviewStatus !== 'APPROVED'"> · 待审核</template>
              </span>
              <span class="relation-title">
                {{ link.node.title }}
                <span class="type-hint">{{ nodeTypeLabel(link.node.knowledgeType) }}</span>
              </span>
            </button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">反驳与冲突（{{ opposeLinks.length }}）</p>
            <p v-if="opposeLinks.length === 0" class="panel-empty">没有已抽取的反驳证据</p>
            <button
              v-for="link in opposeLinks"
              :key="`oppose-${link.edge.id}-${link.node.id}`"
              type="button"
              class="relation-row is-oppose"
              @click="selectNode(link.node.id)"
            >
              <span class="relation-type">
                {{ relationLabel(link.edge.relationType) }}
                {{ link.direction === 'out' ? '→' : '←' }}
                · {{ judgmentLabel(link.edge.judgmentType) }}
                <template v-if="link.edge.reviewStatus !== 'APPROVED'"> · 待审核</template>
              </span>
              <span class="relation-title">
                {{ link.node.title }}
                <span class="type-hint">{{ nodeTypeLabel(link.node.knowledgeType) }}</span>
              </span>
            </button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">适用条件与限制（{{ limitLinks.length }}）</p>
            <p v-if="limitLinks.length === 0" class="panel-empty">没有已抽取的限制关系</p>
            <button
              v-for="link in limitLinks"
              :key="`limit-${link.edge.id}-${link.node.id}`"
              type="button"
              class="relation-row is-limit"
              @click="selectNode(link.node.id)"
            >
              <span class="relation-type">
                {{ relationLabel(link.edge.relationType) }}
                {{ link.direction === 'out' ? '→' : '←' }}
                · {{ judgmentLabel(link.edge.judgmentType) }}
              </span>
              <span class="relation-title">
                {{ link.node.title }}
                <span class="type-hint">{{ nodeTypeLabel(link.node.knowledgeType) }}</span>
              </span>
            </button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">所属论文</p>
            <p v-if="nodePapers.length === 0" class="panel-empty">该结论没有关联来源论文</p>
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

          <GraphViewsSection :knowledge-id="selectedNode.id" current-view="conclusion" />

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
              <p
                v-if="source.evidenceType || source.mentionType || source.confidence !== null"
                class="source-meta"
              >
                <template v-if="source.evidenceType || source.mentionType">
                  证据类型：{{ source.evidenceType || source.mentionType }}
                </template>
                <template v-if="source.confidence !== null">
                   · 置信度：{{ source.confidence }}
                </template>
              </p>
            </div>
          </div>
        </div>
      </template>

      <template v-else-if="selectedEdge">
        <div class="panel-head">
          <span class="panel-eyebrow">证据关系</span>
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
              {{ allNodes.find((node) => node.id === selectedEdge?.sourceId)?.title ?? '—' }}
            </button>
            <span class="flow-arrow">↓</span>
            <button type="button" class="flow-node" @click="selectNode(selectedEdge.targetId)">
              {{ allNodes.find((node) => node.id === selectedEdge?.targetId)?.title ?? '—' }}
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
          <h3 class="panel-title">结论证据图谱</h3>
        </div>
        <p class="panel-desc">
          研究结论居中，支持与验证证据在左，反驳、冲突与限制在右。点击结论可查看支持证据、
          可能的反驳证据、适用条件与对应论文原文。
        </p>

        <div class="panel-section">
          <p class="panel-section-title">结论与证据类型（颜色）</p>
          <div class="legend-list">
            <span v-for="group in legendGroups" :key="group.group" class="legend-item">
              <span class="legend-dot" :style="{ backgroundColor: group.color }"></span>
              <span>{{ group.group }}</span>
            </span>
          </div>
        </div>

        <div class="panel-section">
          <p class="panel-section-title">关系语义（颜色 + 线型）</p>
          <div class="relation-type-list">
            <span v-for="key in conclusionRelationKeys" :key="key" class="relation-type-item">
              <span class="relation-key">
                <span class="edge-dot" :style="{ backgroundColor: relationStyleOf(key).color }"></span>
                {{ key }}
              </span>
              <span class="relation-type-label">{{ relationLabel(key) }}</span>
            </span>
          </div>
          <p class="panel-note line-note">
            实线=支持/验证/推导，虚线=反驳/冲突，点线=限制；颜色只作辅助，详情中同时显示文字语义。
          </p>
        </div>

        <div class="panel-section">
          <p class="panel-section-title">可信度区分</p>
          <ul class="credibility-list">
            <li>作者明确结论：关系判断显示“原文明确陈述”，并附原文片段与页码。</li>
            <li>实验结果直接发现：节点类型为实验结果或发现，需结合实验条件阅读。</li>
            <li>AI 综合推断：来源显示 AI，关系判断显示“AI 归纳推断”，默认待审核并以虚线标识。</li>
          </ul>
        </div>

        <div class="panel-section">
          <p class="panel-section-title">跨类型证据</p>
          <p class="panel-note">
            方法、数据、概念等节点作为支持或反驳证据一并展示，实体 ID 与知识库一致；
            按论文筛选时，有明确来源论文的证据关系会同步限制到该论文。
          </p>
        </div>
      </template>
    </aside>
  </div>
</template>

<style scoped>
.conclusion-body {
  display: flex;
  flex: 1;
  gap: var(--space-4);
  min-height: 360px;
}

.conclusion-main {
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

.conclusion-toolbar {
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

.evidence-warning {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-warning);
  background-color: var(--color-bg-subtle);
  border: 1px dashed var(--color-warning);
  border-radius: var(--radius-md);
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

.legend-line {
  display: inline-block;
  width: 20px;
  height: 0;
  border-top: 1.5px solid var(--color-text-tertiary);
}

.legend-line.is-dashed {
  border-top-style: dashed;
}

.legend-line.is-dotted {
  border-top-style: dotted;
  border-top-width: 2px;
}

.detail-panel {
  width: 400px;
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

.tag.is-ai {
  color: var(--color-warning);
  border-color: var(--color-warning);
  border-style: dashed;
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

.line-note {
  margin-top: var(--space-2);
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

.relation-row.is-support {
  border-left: 3px solid #7aa39b;
}

.relation-row.is-oppose {
  border-left: 3px dashed #b98a86;
}

.relation-row.is-limit {
  border-left: 3px dotted #9aa3a0;
}

.relation-type {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.relation-title {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.type-hint {
  margin-left: var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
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

.source-meta {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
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

.credibility-list {
  margin: 0;
  padding-left: var(--space-4);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.credibility-list li + li {
  margin-top: var(--space-2);
}

@media (max-width: 760px) {
  .detail-panel {
    display: none;
  }
}
</style>
