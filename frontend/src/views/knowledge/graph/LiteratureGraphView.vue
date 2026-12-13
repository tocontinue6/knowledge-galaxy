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
import { LITERATURE_KNOWLEDGE_TYPES, LITERATURE_RELATION_TYPES } from './graphViews'
import { useGraphLayout, type LayoutMode } from './useGraphLayout'
import { useGraphRouteNode } from './useGraphRouteNode'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'

/**
 * 文献知识图谱：以论文与研究主题为核心，研究主题/问题作为聚类锚点。
 * 数据来自第三步的视图查询接口；节点与关系详情只展示真实数据与证据。
 */
const props = defineProps<{
  projectId: number
}>()

const emit = defineEmits<{
  (event: 'loaded', graph: KnowledgeGraph): void
  (event: 'loading', value: boolean): void
}>()

const router = useRouter()
const PROJECT_PAPER_SIZE = 100
const LITERATURE_TYPE_SET = new Set(LITERATURE_KNOWLEDGE_TYPES)
const TOPIC_TYPES = new Set(['RESEARCH_TOPIC', 'RESEARCH_PROBLEM', 'RESEARCH_FIELD'])

const graph = ref<KnowledgeGraph | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const knowledgeTypeFilter = ref('')
const paperIdFilter = ref<number | null>(null)
const topicFilterId = ref<number | null>(null)
const showPendingEdges = ref(true)
const hideUnrelated = ref(false)
const expandDepth = ref<1 | 2>(1)
const layout = ref<LayoutMode>('semantic')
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

/** 一跳/两跳可达节点：用于聚焦与隐藏无关节点 */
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
  useGraphLayout(displayNodes, displayEdges, layout, canvasSize)

const typeOptions = LITERATURE_KNOWLEDGE_TYPES.map((type) => ({
  value: type,
  label: KNOWLEDGE_TYPE_LABELS[type] ?? type,
}))
const nodeOptions = computed(() =>
  allNodes.value.map((node) => ({
    value: node.id,
    label: `${node.title} · ${nodeTypeLabel(node.knowledgeType)}`,
  })),
)
const topicOptions = computed(() =>
  allNodes.value.filter((node) => TOPIC_TYPES.has(node.knowledgeType)),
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
    types: group.types.filter((type) => LITERATURE_TYPE_SET.has(type)),
  })).filter((group) => group.types.length > 0),
)
const literatureRelationKeys = LITERATURE_RELATION_TYPES

const relatedNodes = computed(() => {
  const node = selectedNode.value
  if (!node) {
    return []
  }
  const ids = new Set<number>()
  visibleEdges.value.forEach((edge) => {
    if (edge.sourceId === node.id) {
      ids.add(edge.targetId)
    } else if (edge.targetId === node.id) {
      ids.add(edge.sourceId)
    }
  })
  return allNodes.value.filter((item) => ids.has(item.id))
})
const relatedQuestions = computed(() =>
  relatedNodes.value.filter(
    (node) => node.knowledgeType === 'RESEARCH_PROBLEM' || node.knowledgeType === 'QUESTION',
  ),
)
const relatedPapers = computed(() =>
  relatedNodes.value.filter((node) => node.knowledgeType === 'PAPER'),
)
const isTopicNode = computed(() =>
  selectedNode.value ? TOPIC_TYPES.has(selectedNode.value.knowledgeType) : false,
)
const selectedPaperId = computed(
  () => nodeDetail.value?.sources?.find((source) => source.paperId)?.paperId ?? null,
)
const selectedPaper = computed(() => paperOf(selectedPaperId.value))
const nodeSources = computed<KnowledgeSource[]>(() => nodeDetail.value?.sources ?? [])
const edgeEvidence = computed<KnowledgeSource[]>(() => edgeDetail.value?.evidence ?? [])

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
      view: 'literature',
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
    if (
      topicFilterId.value !== null &&
      !data.nodes.some((node) => node.id === topicFilterId.value)
    ) {
      topicFilterId.value = null
    }
    emit('loaded', data)
  } catch (error) {
    if (request === graphRequest) {
      graph.value = null
      errorMessage.value = resolveError(error, '文献知识图谱加载失败，请稍后重试')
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
    // 文献标题加载失败时回退为文献编号，不影响关系证据查看
  } finally {
    paperLoading.delete(paperId)
  }
}

function paperOf(paperId: number | null | undefined): Paper | null {
  return paperId ? papers.value[paperId] ?? null : null
}

function paperTitle(paperId: number | null | undefined): string {
  if (!paperId) {
    return '未知文献'
  }
  return papers.value[paperId]?.title ?? `文献 #${paperId}`
}

function relationTypeFor(nodeId: number): string {
  const node = selectedNode.value
  if (!node) {
    return ''
  }
  const edge = visibleEdges.value.find(
    (item) =>
      (item.sourceId === node.id && item.targetId === nodeId) ||
      (item.targetId === node.id && item.sourceId === nodeId),
  )
  return edge ? relationLabel(edge.relationType) : ''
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

function handleTopicChange(value: unknown): void {
  topicFilterId.value = typeof value === 'number' ? value : null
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

watch(topicFilterId, (id) => {
  if (id === null) {
    hideUnrelated.value = false
    return
  }
  hideUnrelated.value = true
  selectedNodeId.value = id
  selectedEdgeId.value = null
})

watch([knowledgeTypeFilter, paperIdFilter], () => {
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
  <div class="literature-body">
    <div class="literature-main">
      <div v-if="!loading && !errorMessage && allNodes.length" class="literature-toolbar">
        <div class="toolbar-summary">
          <span class="toolbar-count">{{ displayNodes.length }} 节点 · {{ displayEdges.length }} 关系</span>
        </div>
        <div class="toolbar-actions">
          <el-popover placement="bottom-end" :width="300" trigger="click">
            <template #reference>
              <el-button size="small">筛选</el-button>
            </template>
            <div class="filter-panel">
              <p class="filter-title">筛选</p>
              <el-select
                v-model="knowledgeTypeFilter"
                class="filter-select"
                placeholder="实体类型"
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
              <el-select
                :model-value="topicFilterId"
                class="filter-select"
                placeholder="按主题/问题聚焦"
                filterable
                clearable
                @change="handleTopicChange"
              >
                <el-option
                  v-for="node in topicOptions"
                  :key="node.id"
                  :value="node.id"
                  :label="node.title"
                />
              </el-select>
              <div class="filter-row">
                <el-checkbox v-model="hideUnrelated">仅显示关联</el-checkbox>
                <el-checkbox v-model="showPendingEdges">显示待审核关系</el-checkbox>
              </div>
              <div class="filter-row">
                <span class="toolbar-label">布局</span>
                <div class="layout-switch">
                  <button
                    type="button"
                    :class="{ 'is-active': layout === 'semantic' }"
                    @click="layout = 'semantic'"
                  >
                    语义分组
                  </button>
                  <button
                    type="button"
                    :class="{ 'is-active': layout === 'cluster' }"
                    @click="layout = 'cluster'"
                  >
                    主题聚类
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
              <div class="filter-legend">
                <span class="legend-item"><span class="legend-dot"></span>已审核</span>
                <span class="legend-item"><span class="legend-dot is-pending"></span>待审核</span>
                <span class="legend-item"><span class="legend-line"></span>已确认关系</span>
                <span class="legend-item"><span class="legend-line is-pending"></span>待审核关系</span>
              </div>
            </div>
          </el-popover>
          <el-button size="small" @click="hideUnrelated = !hideUnrelated">
            {{ hideUnrelated ? '全部' : '关联' }}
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
          title="暂无文献知识数据"
          description="请先在知识库中审核通过文献知识，或调整实体类型与论文筛选条件"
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
          <span class="panel-eyebrow">知识节点</span>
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
            {{ nodeDetail?.content || '正在加载知识内容…' }}
          </p>
          <dl class="panel-meta">
            <div><dt>关联关系</dt><dd>{{ selectedNode.degree }}</dd></div>
            <div><dt>来源证据</dt><dd>{{ selectedNode.sourceCount }}</dd></div>
            <div><dt>置信度</dt><dd>{{ selectedNode.confidence ?? '—' }}</dd></div>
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

          <div v-if="selectedNode.knowledgeType === 'PAPER'" class="panel-section">
            <p class="panel-section-title">论文信息</p>
            <template v-if="selectedPaper">
              <p class="paper-title">{{ selectedPaper.title }}</p>
              <p class="paper-meta">
                {{ selectedPaper.authors.join('、') || '作者未明确说明' }}
                <span v-if="selectedPaper.publicationYear"> · {{ selectedPaper.publicationYear }}</span>
              </p>
              <p v-if="selectedPaper.journal" class="paper-meta">{{ selectedPaper.journal }}</p>
              <p class="paper-abstract">
                {{ selectedPaper.abstractText || '文献未明确说明摘要' }}
              </p>
              <el-button link type="primary" size="small" @click="openPaper(selectedPaper.id)">
                打开论文
              </el-button>
            </template>
            <p v-else-if="selectedPaperId" class="panel-empty">正在加载文献元数据…</p>
            <p v-else class="panel-empty">该论文节点未关联原文文献</p>
          </div>

          <div v-if="isTopicNode" class="panel-section">
            <p class="panel-section-title">相关研究问题（{{ relatedQuestions.length }}）</p>
            <p v-if="relatedQuestions.length === 0" class="panel-empty">暂无关联研究问题</p>
            <button
              v-for="node in relatedQuestions"
              :key="node.id"
              type="button"
              class="relation-row"
              @click="selectNode(node.id)"
            >
              <span class="relation-type">{{ nodeTypeLabel(node.knowledgeType) }}</span>
              <span class="relation-title">{{ node.title }}</span>
            </button>
            <p class="panel-section-title">相关论文（{{ relatedPapers.length }}）</p>
            <p v-if="relatedPapers.length === 0" class="panel-empty">
              暂无关联论文节点，可在来源论文中查看原文
            </p>
            <button
              v-for="node in relatedPapers"
              :key="node.id"
              type="button"
              class="relation-row"
              @click="selectNode(node.id)"
            >
              <span class="relation-type">论文</span>
              <span class="relation-title">{{ node.title }}</span>
            </button>
          </div>

          <GraphViewsSection :knowledge-id="selectedNode.id" current-view="literature" />

          <div class="panel-section">
            <p class="panel-section-title">来源论文与原文证据</p>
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

          <div class="panel-section">
            <p class="panel-section-title">直接关联（{{ relatedNodes.length }}）</p>
            <p v-if="relatedNodes.length === 0" class="panel-empty">暂无关联关系</p>
            <button
              v-for="node in relatedNodes"
              :key="node.id"
              type="button"
              class="relation-row"
              @click="selectNode(node.id)"
            >
              <span class="relation-type">
                {{ relationTypeFor(node.id) || nodeTypeLabel(node.knowledgeType) }}
              </span>
              <span class="relation-title">{{ node.title }}</span>
            </button>
          </div>
        </div>
      </template>

      <template v-else-if="selectedEdge">
        <div class="panel-head">
          <span class="panel-eyebrow">知识关系</span>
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
            <button
              type="button"
              class="flow-node"
              @click="selectNode(selectedEdge.sourceId)"
            >
              {{ allNodes.find((node) => node.id === selectedEdge?.sourceId)?.title ?? '—' }}
            </button>
            <span class="flow-arrow">→</span>
            <button
              type="button"
              class="flow-node"
              @click="selectNode(selectedEdge.targetId)"
            >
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
              <p
                v-if="edgeEvidence.length === 0 && !selectedEdge.paperId"
                class="panel-empty"
              >
                该关系没有来源论文
              </p>
              <div v-for="item in edgeEvidence" :key="item.id" class="source-item">
                <div class="source-head">
                  <span class="source-paper">{{ paperTitle(item.paperId) }}</span>
                  <span v-if="item.section" class="source-page">{{ item.section }}</span>
                  <span v-if="item.pageNumber" class="source-page">
                    第 {{ item.pageNumber }} 页
                  </span>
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
              <div
                v-if="edgeEvidence.length === 0 && selectedEdge.paperId"
                class="source-item"
              >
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
          <h3 class="panel-title">文献关系网络</h3>
        </div>
        <p class="panel-desc">
          以论文和研究主题为核心，默认按语义分组软聚类，相关节点靠近、不同分组保持间距；
          颜色表示实体类型，箭头表示关系方向。点击节点查看论文、主题与证据；点击关系查看来源论文和原文依据。
        </p>
        <div class="panel-section">
          <p class="panel-section-title">实体类型（颜色）</p>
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
            <span v-for="key in literatureRelationKeys" :key="key" class="relation-type-item">
              <span class="relation-key">
                <span
                  class="edge-dot"
                  :style="{ backgroundColor: relationStyleOf(key).color }"
                ></span>
                {{ key }}
              </span>
              <span class="relation-type-label">
                {{ relationLabel(key) }}<template v-if="relationStyleOf(key).bidirectional"> ⇄</template>
              </span>
            </span>
          </div>
        </div>
        <div class="panel-section">
          <p class="panel-section-title">引用与语义关联</p>
          <p class="panel-note">
            「引用」只表示真实参考文献关系；「相关」仅表示语义关联，两者在颜色和箭头上区分显示。
          </p>
        </div>
      </template>
    </aside>
  </div>
</template>

<style scoped>
.literature-body {
  display: flex;
  flex: 1;
  gap: var(--space-4);
  min-height: 360px;
}

.literature-main {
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

.literature-toolbar {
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

.toolbar-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-bold);
  color: var(--color-text-primary);
  white-space: nowrap;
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

.paper-title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.paper-meta {
  margin: 0 0 var(--space-1);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.paper-abstract {
  margin: var(--space-2) 0;
  font-size: var(--font-size-sm);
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
