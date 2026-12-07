<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchProjects } from '@/api/project'
import { usePreferredProject } from '@/composables/usePreferredProject'
import {
  approveKnowledgeRelation,
  compareGraphVersions,
  createGraphVersion,
  createKnowledgeRelation,
  deleteKnowledgeRelation,
  fetchGraphVersions,
  fetchKnowledgeGraph,
  fetchProjectRelations,
  rejectKnowledgeRelation,
  restoreGraphVersion,
  suggestKnowledgeRelations,
} from '@/api/graph'
import { isApiError } from '@/request/error'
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
import GraphImportDialog from './graph/GraphImportDialog.vue'
import ShareResourceDialog from '@/components/share/ShareResourceDialog.vue'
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
  { value: 'tree', label: '树状' },
  { value: 'radial', label: '放射' },
]

const projects = ref<Project[]>([])
const { selectedProjectId, remember, pickDefault } = usePreferredProject()
const graph = ref<KnowledgeGraph | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const layout = ref<LayoutMode>('force')
const selectedNodeId = ref<number | null>(null)
const selectedEdgeId = ref<number | null>(null)
const pendingRelations = ref<KnowledgeRelation[]>([])
const reviewDrawerVisible = ref(false)
const relationDialogVisible = ref(false)
const importDialogVisible = ref(false)
const shareDialogVisible = ref(false)
const relationSubmitting = ref(false)
const suggesting = ref(false)
const canvasWrapper = ref<HTMLElement | null>(null)
const graphCanvasRef = ref<InstanceType<typeof GraphCanvas> | null>(null)
const canvasSize = ref({ width: 900, height: 560 })
const searchKeyword = ref<number | null>(null)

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
const compareFrom = ref<number | null>(null)
const compareTo = ref<number | null>(null)
const comparing = ref(false)
const compareResult = ref<GraphVersionCompare | null>(null)

let resizeObserver: ResizeObserver | null = null

const routeProjectId = computed(() => Number(route.params.id ?? 0))
const isProjectContext = computed(() => routeProjectId.value > 0)
const projectId = computed(() => (isProjectContext.value ? routeProjectId.value : selectedProjectId.value))
const currentProjectName = computed(
  () => projects.value.find((project) => project.id === projectId.value)?.name ?? '当前项目',
)

const nodes = computed<GraphNode[]>(() => graph.value?.nodes ?? [])
const edges = computed<GraphEdge[]>(() => graph.value?.edges ?? [])
const stats = computed(() => graph.value?.stats ?? null)

const { positions, startDrag, dragTo, endDrag } = useGraphLayout(
  nodes,
  edges,
  layout,
  canvasSize,
)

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

const nodeOptions = computed(() =>
  nodes.value.map((node) => ({
    value: node.id,
    label: `${node.title} · ${KNOWLEDGE_TYPE_LABELS[node.knowledgeType] ?? node.knowledgeType}`,
  })),
)

const isEmpty = computed(
  () => !loading.value && !errorMessage.value && nodes.value.length === 0,
)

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

async function loadGraph(): Promise<void> {
  if (!projectId.value) {
    loading.value = false
    return
  }
  loading.value = true
  errorMessage.value = ''
  selectedNodeId.value = null
  selectedEdgeId.value = null
  try {
    graph.value = await fetchKnowledgeGraph(projectId.value)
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
    .edge line { stroke: #c9c9c1; stroke-width: 1.2; }
    .edge.is-selected line { stroke: #141412; stroke-width: 2; }
    .node circle { fill: #ffffff; stroke: #141412; stroke-width: 1.4; }
    .node.is-pending circle { fill: #f1f1ec; stroke: #c9c9c1; stroke-dasharray: 4 3; }
    .node.is-selected circle { fill: #141412; }
    .node-type { font-size: 10px; fill: #5b5b55; text-anchor: middle; }
    .node.is-selected .node-type { fill: #ffffff; }
    .node-label { font-size: 11px; fill: #5b5b55; text-anchor: middle; }
    .node.is-selected .node-label { fill: #141412; font-weight: 600; }
    .edge-label { font-size: 11px; fill: #5b5b55; text-anchor: middle; }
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
    .edge line { stroke: #c9c9c1; stroke-width: 1.2; }
    .node circle { fill: #ffffff; stroke: #141412; stroke-width: 1.4; }
    .node.is-pending circle { fill: #f1f1ec; stroke: #c9c9c1; stroke-dasharray: 4 3; }
    .node.is-selected circle { fill: #141412; }
    .node-type { font-size: 10px; fill: #5b5b55; text-anchor: middle; }
    .node.is-selected .node-type { fill: #ffffff; }
    .node-label { font-size: 11px; fill: #5b5b55; text-anchor: middle; }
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
    width: Math.max(Math.round(rect.width), 320),
    height: Math.max(Math.round(rect.height), 360),
  }
}

watch(projectId, async () => {
  if (!isProjectContext.value) {
    remember(selectedProjectId.value)
  }
  await Promise.all([loadGraph(), loadPendingRelations()])
})

watch(reviewDrawerVisible, (visible) => {
  if (visible) {
    void loadPendingRelations()
  }
})

// ---------------------------------------------------------------- 图谱版本

async function openVersions(): Promise<void> {
  versionDrawerVisible.value = true
  await loadVersions()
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
  const nodeParam = Number(route.query.node ?? 0)
  if (nodeParam > 0 && nodes.value.some((node) => node.id === nodeParam)) {
    selectNode(nodeParam)
  }
  const sourceParam = Number(route.query.source ?? 0)
  if (sourceParam > 0) {
    openCreateDialog(sourceParam)
  }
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
  <section class="graph-page" :class="{ 'is-project': isProjectContext }">
    <header class="page-header">
      <div class="header-text">
        <p class="eyebrow">Knowledge Graph</p>
        <h2 class="page-title">知识图谱</h2>
        <p class="page-desc">
          以已审核知识为节点、以关系为边；AI 推荐关系需审核后进入正式图谱，点击节点查看定义与关联。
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
        <el-button :loading="suggesting" @click="handleSuggest">
          <NavIcon name="spark" :size="15" />
          <span class="button-text">AI 推荐关系</span>
        </el-button>
        <el-button @click="reviewDrawerVisible = true">
          待审核
          <span v-if="pendingRelations.length" class="review-badge">{{ pendingRelations.length }}</span>
        </el-button>
        <el-button @click="openVersions">版本</el-button>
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
        <el-button @click="shareDialogVisible = true">分享</el-button>
      </div>
    </header>

    <div v-if="stats" class="stat-strip">
      <div class="stat-item">
        <span class="stat-value">{{ stats.nodeCount }}</span>
        <span class="stat-label">知识节点</span>
      </div>
      <div class="stat-item">
        <span class="stat-value">{{ stats.edgeCount }}</span>
        <span class="stat-label">已确认关系</span>
      </div>
      <div class="stat-item">
        <span class="stat-value">{{ stats.pendingNodeCount }}</span>
        <span class="stat-label">待审核知识</span>
      </div>
      <div class="stat-item">
        <span class="stat-value">{{ stats.pendingEdgeCount }}</span>
        <span class="stat-label">待审核关系</span>
      </div>
      <div class="stat-item stat-note">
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
    </div>

    <div v-if="!isProjectContext && projects.length === 0" class="state-card">
      <EmptyState title="暂无项目" description="创建项目并审核知识后，即可生成知识图谱" />
    </div>
    <div v-else-if="loading" class="state-card">
      <LoadingSkeleton :rows="6" />
    </div>
    <div v-else-if="errorMessage" class="state-card">
      <ErrorState :message="errorMessage" @retry="loadGraph" />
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
          @select-node="selectNode"
          @select-edge="selectEdge"
          @background-click="clearSelection"
          @drag-node="handleNodeDrag"
          @drag-start="handleDragStart"
          @drag-end="endDrag"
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
        </div>
        <div class="legend">
          <span class="legend-item"><span class="legend-dot is-approved"></span>已审核知识</span>
          <span class="legend-item"><span class="legend-dot is-pending"></span>待审核知识</span>
          <span class="legend-item"><span class="legend-line"></span>关系</span>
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
                {{ selectedNode.reviewStatus === 'APPROVED' ? '已审核' : '待审核' }}
              </span>
            </div>
          </div>
          <dl class="panel-meta">
            <div><dt>关联关系</dt><dd>{{ selectedNode.degree }}</dd></div>
            <div><dt>来源证据</dt><dd>{{ selectedNode.sourceCount }}</dd></div>
            <div><dt>置信度</dt><dd>{{ selectedNode.confidence ?? '—' }}</dd></div>
          </dl>
          <div class="panel-actions">
            <el-button size="small" @click="openKnowledgeDetail(selectedNode.id)">查看知识详情</el-button>
            <el-button size="small" type="primary" plain @click="openCreateDialog(selectedNode.id)">
              以它新建关系
            </el-button>
          </div>
          <div class="panel-section">
            <p class="panel-section-title">直接关联</p>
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
            </button>
          </div>
        </template>

        <template v-else-if="selectedEdge">
          <div class="panel-head">
            <span class="panel-eyebrow">知识关系</span>
            <h3 class="panel-title">{{ relationTypeLabel(selectedEdge.relationType) }}</h3>
            <div class="panel-tags">
              <span class="tag">{{ selectedEdge.sourceType === 'AI_SUGGESTED' ? 'AI 推荐' : '手工创建' }}</span>
              <span class="tag" :class="{ 'is-pending': selectedEdge.reviewStatus !== 'APPROVED' }">
                {{ selectedEdge.reviewStatus === 'APPROVED' ? '已确认' : '待审核' }}
              </span>
            </div>
          </div>
          <div class="relation-flow">
            <span class="flow-node">{{ selectedEdgeSource?.title ?? '—' }}</span>
            <span class="flow-arrow">→</span>
            <span class="flow-node">{{ selectedEdgeTarget?.title ?? '—' }}</span>
          </div>
          <p v-if="selectedEdge.label" class="panel-desc">{{ selectedEdge.label }}</p>
          <dl class="panel-meta">
            <div><dt>关系类型</dt><dd>{{ relationTypeLabel(selectedEdge.relationType) }}</dd></div>
            <div><dt>置信度</dt><dd>{{ selectedEdge.confidence ?? '—' }}</dd></div>
          </dl>
          <div class="panel-actions">
            <el-button size="small" @click="selectNode(selectedEdge.sourceId)">查看起点</el-button>
            <el-button size="small" @click="selectNode(selectedEdge.targetId)">查看终点</el-button>
            <el-button size="small" type="danger" plain @click="removeRelation(selectedEdge)">删除关系</el-button>
          </div>
        </template>

        <template v-else>
          <div class="panel-head">
            <span class="panel-eyebrow">阅读指南</span>
            <h3 class="panel-title">关系网络</h3>
          </div>
          <p class="panel-desc">
            点击节点查看知识详情与直接关联；拖动节点调整位置；滚轮缩放，拖动画布平移。
            虚线节点为待审核知识，虚线边为待审核关系。
          </p>
          <div class="panel-section">
            <p class="panel-section-title">关系类型</p>
            <div class="type-list">
              <span v-for="(label, key) in RELATION_TYPE_LABELS" :key="key" class="type-item">
                <span class="type-key">{{ key }}</span>
                <span class="type-label">{{ label }}</span>
              </span>
            </div>
          </div>
        </template>
      </aside>
    </div>

    <el-drawer v-model="reviewDrawerVisible" title="待审核知识关系" size="420px">
      <p class="drawer-desc">AI 推荐的关系默认待审核，确认后才会进入正式图谱。</p>
      <div v-if="pendingRelations.length === 0" class="drawer-empty">
        <EmptyState title="暂无待审核关系" description="可点击「AI 推荐关系」生成候选关系" />
      </div>
      <div v-for="relation in pendingRelations" :key="relation.id" class="review-card">
        <p class="review-title">{{ relation.sourceTitle }} → {{ relation.targetTitle }}</p>
        <p class="review-meta">
          {{ relationTypeLabel(relation.relationType) }}
          <span v-if="relation.confidence"> · 置信度 {{ relation.confidence }}</span>
        </p>
        <p v-if="relation.description" class="review-desc">{{ relation.description }}</p>
        <p v-if="relation.evidenceText" class="review-evidence">证据：{{ relation.evidenceText }}</p>
        <div class="review-actions">
          <el-button size="small" @click="rejectRelation(relation)">驳回</el-button>
          <el-button size="small" type="primary" @click="approveRelation(relation)">确认</el-button>
        </div>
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
      @imported="loadGraph"
    />
    <ShareResourceDialog
      v-if="projectId > 0"
      v-model:visible="shareDialogVisible"
      resource-type="KNOWLEDGE_GRAPH"
      :resource-id="projectId"
      :resource-title="currentProjectName"
    />

    <el-drawer v-model="versionDrawerVisible" title="知识图谱版本" size="540px">
      <p class="drawer-desc">
        版本快照只包含已审核节点与已确认关系；恢复前会自动备份当前图谱，便于回退。
      </p>
      <div class="version-create">
        <el-input
          v-model="versionNote"
          maxlength="500"
          placeholder="版本说明（修改原因），可留空"
        />
        <el-button type="primary" :loading="creatingVersion" @click="handleCreateVersion">
          创建版本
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
              <p v-if="version.changeNote" class="version-note">{{ version.changeNote }}</p>
            </div>
            <el-button
              size="small"
              :loading="restoringVersionId === version.id"
              @click="handleRestoreVersion(version)"
            >
              恢复
            </el-button>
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
  width: 220px;
}

.node-search {
  width: 100%;
}

.legend {
  position: absolute;
  left: var(--space-3);
  bottom: var(--space-3);
  display: flex;
  gap: var(--space-4);
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
}

.legend-dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  border: 1px solid var(--color-text-primary);
  background-color: var(--color-bg-surface);
}

.legend-dot.is-pending {
  border-color: var(--color-border-strong);
  border-style: dashed;
  background-color: var(--color-bg-subtle);
}

.legend-line {
  width: 16px;
  height: 1px;
  background-color: var(--color-border-strong);
}

.detail-panel {
  width: 320px;
  flex-shrink: 0;
  padding: var(--space-5);
  overflow-y: auto;
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
}
.panel-eyebrow {
  font-family: var(--font-family-mono);
  font-size: 10px;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.panel-title {
  margin: var(--space-1) 0 var(--space-3);
  font-family: var(--font-family-display);
  font-size: var(--font-size-lg);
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
  padding: 1px var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.tag.is-pending {
  border-style: dashed;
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
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-medium);
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--color-text-tertiary);
}

.panel-empty,
.panel-desc {
  margin: 0;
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
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.flow-arrow {
  font-family: var(--font-family-mono);
  color: var(--color-text-tertiary);
}

.type-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.type-item {
  display: flex;
  justify-content: space-between;
  font-size: var(--font-size-xs);
}

.type-key {
  font-family: var(--font-family-mono);
  color: var(--color-text-tertiary);
}

.type-label {
  color: var(--color-text-secondary);
}

.drawer-desc {
  margin: 0 0 var(--space-4);
  font-size: var(--font-size-sm);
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
