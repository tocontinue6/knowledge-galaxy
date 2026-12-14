<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { fetchKnowledgeGraph, fetchKnowledgeRelationDetail } from '@/api/graph'
import { fetchKnowledge, fetchKnowledgeSources } from '@/api/knowledge'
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
import { METHOD_KNOWLEDGE_TYPES, METHOD_RELATION_TYPES } from './graphViews'
import { useGraphLayout, type LayoutMode } from './useGraphLayout'
import { useGraphRouteNode } from './useGraphRouteNode'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

/**
 * 技术方法图谱：2D 关系网络 + 技术演进时间线两个子视图。
 * 网络支持聚类、按类型筛选与局部展开；
 * 时间线只使用来源论文的真实发表年份，无年份的方法单独列出并明确标注。
 */
const props = defineProps<{
  projectId: number
}>()

const emit = defineEmits<{
  (event: 'loaded', graph: KnowledgeGraph): void
  (event: 'loading', value: boolean): void
}>()

type GraphMode = 'network' | 'timeline'
type LinkDirection = 'out' | 'in'

interface GraphLink {
  edge: GraphEdge
  node: GraphNode
  direction: LinkDirection
}

interface TimelinePaper {
  id: number
  title: string
  year: number | null
}

interface TimelineEntry {
  node: GraphNode
  year: number | null
  papers: TimelinePaper[]
}

interface TimelineGroup {
  key: string
  label: string
  entries: TimelineEntry[]
}

interface NodeContext {
  nodes: GraphNode[]
  edges: GraphEdge[]
}

const router = useRouter()
const PROJECT_PAPER_SIZE = 100
const METHOD_TYPE_SET = new Set(METHOD_KNOWLEDGE_TYPES)
const EXPERIMENT_APPLICATION_TYPES = new Set([
  'DATASET',
  'DATA',
  'DATA_SOURCE',
  'DATA_COLLECTION',
  'DATA_PROCESSING',
  'DATA_SPLIT',
  'EXPERIMENT',
  'EXPERIMENT_CONFIG',
  'EXPERIMENT_MODEL',
  'EXPERIMENT_RESULT',
  'METRIC',
])
const PROBLEM_CONCLUSION_TYPES = new Set([
  'RESEARCH_PROBLEM',
  'QUESTION',
  'RESEARCH_GOAL',
  'FINDING',
  'RESEARCH_CONCLUSION',
  'CONTRIBUTION',
  'LIMITATION',
])

const graph = ref<KnowledgeGraph | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const mode = ref<GraphMode>('network')
const layout = ref<LayoutMode>('force')
const keyword = ref('')
const knowledgeTypeFilter = ref('')
const relationTypeFilter = ref<KnowledgeRelationType | ''>('')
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

const nodeContext = ref<NodeContext | null>(null)
const nodeContextLoading = ref(false)
const nodeContextError = ref(false)
const contextCache = new Map<number, NodeContext>()

const timelineEntries = ref<TimelineEntry[]>([])
const timelineLoading = ref(false)
const timelineCache = new Map<number, { year: number | null; papers: TimelinePaper[] }>()

let graphRequest = 0
let nodeDetailRequest = 0
let edgeDetailRequest = 0
let contextRequest = 0
let timelineRequest = 0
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

/** 筛选后的节点集合：实体类型 + 关键词 + 关系类型端点 */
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
  if (relationTypeFilter.value) {
    const allowed = new Set<number>()
    allEdges.value.forEach((edge) => {
      if (edge.relationType === relationTypeFilter.value) {
        allowed.add(edge.sourceId)
        allowed.add(edge.targetId)
      }
    })
    nodes = nodes.filter((node) => allowed.has(node.id))
  }
  return nodes
})

const scopeEdges = computed<GraphEdge[]>(() => {
  const ids = new Set(scopeNodes.value.map((node) => node.id))
  return visibleEdges.value.filter((edge) => {
    if (relationTypeFilter.value && edge.relationType !== relationTypeFilter.value) {
      return false
    }
    return ids.has(edge.sourceId) && ids.has(edge.targetId)
  })
})

/** 一跳/两跳可达节点：用于局部展开与隐藏无关方法 */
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

const legendGroups = computed(() =>
  KNOWLEDGE_TYPE_GROUPS.map((group) => ({
    ...group,
    types: group.types.filter((type) => METHOD_TYPE_SET.has(type)),
  })).filter((group) => group.types.length > 0),
)
const methodRelationKeys = METHOD_RELATION_TYPES

/** 节点详情中的技术关系：来自方法视图内的真实关系 */
const methodLinks = computed<GraphLink[]>(() => {
  const node = selectedNode.value
  if (!node) {
    return []
  }
  const links: GraphLink[] = []
  visibleEdges.value.forEach((edge) => {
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
})

const applicationLinks = computed(() => contextLinksOf(EXPERIMENT_APPLICATION_TYPES))
const problemConclusionLinks = computed(() => contextLinksOf(PROBLEM_CONCLUSION_TYPES))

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

const timelineGroups = computed<TimelineGroup[]>(() => {
  const groups = new Map<number | 'unknown', TimelineEntry[]>()
  timelineEntries.value.forEach((entry) => {
    const key = entry.year ?? 'unknown'
    const bucket = groups.get(key) ?? []
    bucket.push(entry)
    groups.set(key, bucket)
  })
  const sortEntries = (entries: TimelineEntry[]): TimelineEntry[] =>
    [...entries].sort((a, b) => a.node.title.localeCompare(b.node.title, 'zh-Hans-CN'))
  const knownYears = [...groups.keys()]
    .filter((key): key is number => typeof key === 'number')
    .sort((a, b) => a - b)
  const result: TimelineGroup[] = knownYears.map((year) => ({
    key: String(year),
    label: `${year} 年`,
    entries: sortEntries(groups.get(year) ?? []),
  }))
  const unknown = groups.get('unknown')
  if (unknown?.length) {
    result.push({ key: 'unknown', label: '发表年份未知', entries: sortEntries(unknown) })
  }
  return result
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

function contextLinksOf(types: Set<string>): GraphLink[] {
  const context = nodeContext.value
  const center = selectedNode.value
  if (!context || !center) {
    return []
  }
  const nodeMap = new Map(context.nodes.map((node) => [node.id, node]))
  const seen = new Set<string>()
  const links: GraphLink[] = []
  context.edges.forEach((edge) => {
    if (edge.sourceId !== center.id && edge.targetId !== center.id) {
      return
    }
    const otherId = edge.sourceId === center.id ? edge.targetId : edge.sourceId
    if (otherId === center.id) {
      return
    }
    const other = nodeMap.get(otherId)
    if (!other || !types.has(other.knowledgeType)) {
      return
    }
    const key = `${edge.id}-${otherId}`
    if (seen.has(key)) {
      return
    }
    seen.add(key)
    links.push({
      edge,
      node: other,
      direction: edge.sourceId === center.id ? 'out' : 'in',
    })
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
      view: 'method',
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
      errorMessage.value = resolveError(error, '技术方法图谱加载失败，请稍后重试')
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

async function loadNodeContext(id: number): Promise<void> {
  const cached = contextCache.get(id)
  if (cached) {
    nodeContext.value = cached
    nodeContextError.value = false
    return
  }
  const request = ++contextRequest
  nodeContextLoading.value = true
  nodeContextError.value = false
  try {
    const data = await fetchKnowledgeGraph(props.projectId, {
      view: 'overview',
      nodeId: id,
      depth: 1,
    })
    if (request !== contextRequest) {
      return
    }
    const context: NodeContext = { nodes: data.nodes, edges: data.edges }
    contextCache.set(id, context)
    nodeContext.value = context
  } catch {
    if (request === contextRequest) {
      nodeContext.value = null
      nodeContextError.value = true
    }
  } finally {
    if (request === contextRequest) {
      nodeContextLoading.value = false
    }
  }
}

async function loadTimeline(): Promise<void> {
  const nodes = displayNodes.value
  const request = ++timelineRequest
  if (!props.projectId || nodes.length === 0) {
    timelineEntries.value = []
    timelineLoading.value = false
    return
  }
  timelineLoading.value = true
  try {
    const results = await Promise.allSettled(
      nodes.map(async (node): Promise<TimelineEntry> => {
        const cached = timelineCache.get(node.id)
        if (cached) {
          return { node, ...cached }
        }
        const sources = await fetchKnowledgeSources(node.id)
        const paperIds = [
          ...new Set(
            sources
              .map((source) => source.paperId)
              .filter((id): id is number => typeof id === 'number'),
          ),
        ]
        const timelinePapers = paperIds.map((id) => {
          const item = projectPapers.value.find((paper) => paper.paperId === id)
          return {
            id,
            title: item?.title ?? `文献 #${id}`,
            year: item?.publicationYear ?? null,
          }
        })
        const years = timelinePapers
          .map((paper) => paper.year)
          .filter((year): year is number => typeof year === 'number')
        const entry = {
          year: years.length > 0 ? Math.min(...years) : null,
          papers: timelinePapers,
        }
        timelineCache.set(node.id, entry)
        return { node, ...entry }
      }),
    )
    if (request !== timelineRequest) {
      return
    }
    timelineEntries.value = results.map((result, index) =>
      result.status === 'fulfilled'
        ? result.value
        : { node: nodes[index], year: null, papers: [] },
    )
  } finally {
    if (request === timelineRequest) {
      timelineLoading.value = false
    }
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

function handleNodeDrag(id: number, x: number, y: number): void {
  dragTo(id, x, y)
}

function handleDragStart(id: number): void {
  startDrag(id)
}

function focusInNetwork(): void {
  mode.value = 'network'
}

function selectTimelineEntry(entry: TimelineEntry): void {
  selectNode(entry.node.id)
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
  nodeContext.value = null
  nodeContextError.value = false
  if (id === null) {
    return
  }
  void loadNodeContext(id)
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

watch([keyword, knowledgeTypeFilter, relationTypeFilter], () => {
  if (
    selectedNodeId.value !== null &&
    !scopeNodes.value.some((node) => node.id === selectedNodeId.value)
  ) {
    clearSelection()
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

watch(
  () => [mode.value, displayNodes.value.map((node) => node.id).join(',')] as const,
  () => {
    if (mode.value === 'timeline') {
      void loadTimeline()
    }
  },
  { immediate: true },
)

watch(
  () => props.projectId,
  () => {
    contextCache.clear()
    timelineCache.clear()
    timelineEntries.value = []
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
  <div class="method-body">
    <div class="method-main">
      <div v-if="!loading && !errorMessage && allNodes.length" class="method-toolbar">
        <div class="toolbar-summary">
          <span class="toolbar-count">
            {{
              mode === 'timeline'
                ? `${timelineEntries.length} 方法 · 按年份排列`
                : `${displayNodes.length} 方法 · ${displayEdges.length} 关系`
            }}
          </span>
        </div>
        <div class="toolbar-actions">
          <div class="mode-switch">
            <button
              type="button"
              :class="{ 'is-active': mode === 'network' }"
              @click="mode = 'network'"
            >
              关系网络
            </button>
            <button
              type="button"
              :class="{ 'is-active': mode === 'timeline' }"
              @click="mode = 'timeline'"
            >
              演进时间线
            </button>
          </div>
        </div>
      </div>

      <div ref="canvasWrapper" class="canvas-wrapper">
        <div v-if="loading" class="state-card">
          <LoadingSkeleton :rows="6" />
        </div>
        <div v-else-if="errorMessage" class="state-card">
          <ErrorState :message="errorMessage" @retry="loadGraph()" />
        </div>
        <div v-else-if="allNodes.length === 0" class="state-card">
          <EmptyState
            title="暂无技术方法数据"
            description="当前项目没有已抽取的技术方法知识，请先在知识库中审核算法、模型与方法条目"
          />
        </div>
        <template v-else-if="mode === 'network'">
          <div v-if="displayNodes.length === 0" class="state-card">
            <EmptyState
              title="暂无可显示的方法"
              description="当前项目没有可展示的技术方法节点"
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
          <div class="canvas-layout-switch">
            <span class="layout-switch-label">布局</span>
            <div class="layout-switch">
              <button
                type="button"
                :class="{ 'is-active': layout === 'force' }"
                @click="layout = 'force'"
              >
                力导向
              </button>
              <button
                type="button"
                :class="{ 'is-active': layout === 'group' }"
                @click="layout = 'group'"
              >
                按类型聚类
              </button>
            </div>
          </div>
        </template>
        <div v-else class="timeline-panel">
          <div v-if="timelineLoading" class="state-card">
            <LoadingSkeleton :rows="5" />
          </div>
          <div v-else-if="timelineGroups.length === 0" class="state-card">
            <EmptyState
              title="暂无可排列的方法"
              description="当前没有可展示的方法节点"
            />
          </div>
          <div v-else class="timeline">
            <p class="timeline-note">
              年份来自来源论文的发表时间，同一方法取最早年份；没有年份记录的方法单独列出，
              不做时间推断。
            </p>
            <section v-for="group in timelineGroups" :key="group.key" class="timeline-group">
              <div class="timeline-year">
                <span>{{ group.label }}</span>
                <span class="timeline-count">{{ group.entries.length }} 项</span>
              </div>
              <div class="timeline-items">
                <button
                  v-for="entry in group.entries"
                  :key="entry.node.id"
                  type="button"
                  class="timeline-entry"
                  :class="{
                    'is-selected': selectedNodeId === entry.node.id,
                    'is-pending': entry.node.reviewStatus !== 'APPROVED',
                  }"
                  @click="selectTimelineEntry(entry)"
                >
                  <span class="timeline-entry-title">{{ entry.node.title }}</span>
                  <span class="timeline-entry-meta">
                    {{ nodeTypeLabel(entry.node.knowledgeType) }}
                    <template v-if="entry.papers.length">
                      · {{ entry.papers[0].title }}
                      <template v-if="entry.papers.length > 1"> 等 {{ entry.papers.length }} 篇</template>
                    </template>
                    <template v-else> · 来源论文未明确</template>
                  </span>
                </button>
              </div>
            </section>
          </div>
        </div>
      </div>
    </div>

    <aside class="detail-panel">
      <template v-if="selectedNode">
        <div class="panel-head">
          <span class="panel-eyebrow">技术方法</span>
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
          </div>
        </div>
        <div v-loading="nodeDetailLoading" class="panel-content">
          <p class="panel-desc panel-summary">
            {{ nodeDetail?.content || '正在加载方法说明…' }}
          </p>
          <dl class="panel-meta">
            <div><dt>技术关系</dt><dd>{{ methodLinks.length }}</dd></div>
            <div><dt>实验应用</dt><dd>{{ applicationLinks.length }}</dd></div>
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
            <el-button v-if="mode === 'timeline'" size="small" @click="focusInNetwork">
              在网络中定位
            </el-button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">所属论文</p>
            <p v-if="nodePapers.length === 0" class="panel-empty">该方法没有关联来源论文</p>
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
            <p class="panel-section-title">技术关系（{{ methodLinks.length }}）</p>
            <p v-if="methodLinks.length === 0" class="panel-empty">暂无技术关系</p>
            <button
              v-for="link in methodLinks"
              :key="`method-${link.edge.id}-${link.node.id}`"
              type="button"
              class="relation-row"
              @click="selectNode(link.node.id)"
            >
              <span class="relation-type">
                {{ relationLabel(link.edge.relationType) }}
                {{ link.direction === 'out' ? '→' : '←' }}
              </span>
              <span class="relation-title">{{ link.node.title }}</span>
            </button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">实验应用（{{ applicationLinks.length }}）</p>
            <p v-if="nodeContextLoading" class="panel-empty">正在加载跨类型关联…</p>
            <p v-else-if="nodeContextError" class="panel-empty">跨类型关联加载失败</p>
            <p v-else-if="applicationLinks.length === 0" class="panel-empty">
              没有已抽取的实验应用
            </p>
            <button
              v-for="link in applicationLinks"
              :key="`app-${link.edge.id}-${link.node.id}`"
              type="button"
              class="relation-row"
              @click="openKnowledgeDetail(link.node.id)"
            >
              <span class="relation-type">
                {{ nodeTypeLabel(link.node.knowledgeType) }} ·
                {{ relationLabel(link.edge.relationType) }}
              </span>
              <span class="relation-title">{{ link.node.title }}</span>
            </button>
          </div>

          <div class="panel-section">
            <p class="panel-section-title">
              相关问题与结论（{{ problemConclusionLinks.length }}）
            </p>
            <p v-if="nodeContextError" class="panel-empty">跨类型关联加载失败</p>
            <p v-else-if="problemConclusionLinks.length === 0" class="panel-empty">
              没有已抽取的相关问题或结论
            </p>
            <button
              v-for="link in problemConclusionLinks"
              :key="`pc-${link.edge.id}-${link.node.id}`"
              type="button"
              class="relation-row"
              @click="openKnowledgeDetail(link.node.id)"
            >
              <span class="relation-type">
                {{ nodeTypeLabel(link.node.knowledgeType) }} ·
                {{ relationLabel(link.edge.relationType) }}
              </span>
              <span class="relation-title">{{ link.node.title }}</span>
            </button>
          </div>

          <GraphViewsSection :knowledge-id="selectedNode.id" current-view="method" />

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
          <div class="panel-head-title">
            <h3 class="panel-title">技术关系：{{ relationLabel(selectedEdge.relationType) }}</h3>
            <span class="tag" :class="{ 'is-pending': selectedEdge.reviewStatus !== 'APPROVED' }">
              {{ selectedEdge.reviewStatus === 'APPROVED' ? '已确认' : '待审核' }}
            </span>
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
          <h3 class="panel-title">技术方法图谱</h3>
        </div>
        <p class="panel-desc">
          关系网络展示算法、模型与技术模块之间的基于、改进、扩展、结合与替代；
          演进时间线按来源论文发表年份排列方法。点击节点可追踪来源论文、技术关系与实验应用。
        </p>

        <div class="panel-section">
          <p class="panel-section-title">方法类型（颜色）</p>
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
            <span v-for="key in methodRelationKeys" :key="key" class="relation-type-item">
              <span class="relation-key">
                <span class="edge-dot" :style="{ backgroundColor: relationStyleOf(key).color }"></span>
                {{ key }}
              </span>
              <span class="relation-type-label">{{ relationLabel(key) }}</span>
            </span>
          </div>
        </div>

        <div class="panel-section">
          <p class="panel-section-title">时间线口径</p>
          <p class="panel-note">
            年份只来自来源论文的发表时间，同一方法取最早年份；没有年份记录时单列，
            不从名称或上下文推测时间。
          </p>
        </div>
      </template>
    </aside>
  </div>
</template>

<style scoped>
.method-body {
  display: flex;
  flex: 1;
  gap: var(--space-4);
  min-height: 360px;
}

.method-main {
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
  display: flex;
  flex-direction: column;
}

.state-card {
  padding: var(--space-6);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.method-toolbar {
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

.mode-switch {
  display: inline-flex;
  padding: 2px;
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.mode-switch button {
  padding: var(--space-1) var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  white-space: nowrap;
  background: transparent;
  border: none;
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.mode-switch button.is-active {
  color: var(--color-text-primary);
  background-color: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

/* 布局切换浮于画布左下角，与综合探索视图保持一致 */
.canvas-layout-switch {
  position: absolute;
  left: var(--space-3);
  bottom: var(--space-3);
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 3px var(--space-2) 3px var(--space-3);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.canvas-layout-switch .layout-switch-label {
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

.timeline-panel {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}

.timeline {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.timeline-note {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.timeline-group {
  display: grid;
  grid-template-columns: 88px 1fr;
  gap: var(--space-3);
  align-items: start;
}

.timeline-year {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding-top: var(--space-2);
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
}

.timeline-count {
  font-family: var(--font-family-base);
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-regular);
  color: var(--color-text-tertiary);
}

.timeline-items {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-left: var(--space-3);
  border-left: 2px solid var(--color-border);
}

.timeline-entry {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-2) var(--space-3);
  text-align: left;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: border-color var(--duration-base) var(--ease-standard),
    background-color var(--duration-base) var(--ease-standard);
}

.timeline-entry:hover {
  border-color: var(--color-primary-light-3);
  background-color: var(--color-bg-hover);
}

.timeline-entry.is-selected {
  border-color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.timeline-entry.is-pending {
  border-style: dashed;
}

.timeline-entry-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.timeline-entry-meta {
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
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

/* 关系标题与状态标签同一行展示 */
.panel-head-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin: var(--space-1) 0 var(--space-3);
}

.panel-head-title .panel-title {
  margin: 0;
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

@media (max-width: 760px) {
  .detail-panel {
    display: none;
  }
}
</style>
