<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  acceptProjectGraphMerge,
  compareProjectGraphVersions,
  dismissProjectGraphUpdateSuggestion,
  fetchProjectGraphPapers,
  fetchProjectGraphSummary,
  fetchProjectGraphVersionGraph,
  fetchProjectGraphVersions,
  publishProjectGraphVersion,
  rejectProjectGraphMerge,
  requestProjectGraphBuild,
  restoreProjectGraphVersion,
  updateProjectGraphNode,
  updateProjectGraphRelation,
} from '@/api/projectGraph'
import { fetchTask } from '@/api/task'
import { isApiError } from '@/request/error'
import type {
  ProjectGraphBuildRequest,
  ProjectGraphMergeCandidate,
  ProjectGraphNode,
  ProjectGraphPaper,
  ProjectGraphRelation,
  ProjectGraphReviewStatus,
  ProjectGraphSummary,
  ProjectGraphVersion,
  ProjectGraphVersionCompare,
  ProjectGraphVersionGraph,
  ProjectGraphVersionStatus,
} from '@/types/projectGraph'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import ErrorState from '@/components/common/ErrorState.vue'

const route = useRoute()
const router = useRouter()
const projectId = computed(() => Number(route.params.id ?? 0))

const loading = ref(true)
const errorMessage = ref('')
const summary = ref<ProjectGraphSummary | null>(null)
const papers = ref<ProjectGraphPaper[]>([])
const versions = ref<ProjectGraphVersion[]>([])
const selectedVersionId = ref<number | null>(null)
const graph = ref<ProjectGraphVersionGraph | null>(null)
const graphLoading = ref(false)
const selectedNodeId = ref<number | null>(null)

const buildVisible = ref(false)
const buildSubmitting = ref(false)
const buildForm = reactive<{
  graphName: string
  researchTopic: string
  description: string
  scopeType: 'ALL' | 'CUSTOM'
  paperIds: number[]
  buildType: 'FULL' | 'INCREMENTAL'
}>({
  graphName: '',
  researchTopic: '',
  description: '',
  scopeType: 'ALL',
  paperIds: [],
  buildType: 'FULL',
})

const buildTaskId = ref<number | null>(null)
const buildProgress = ref(0)
const buildStage = ref('')
const buildError = ref('')
const building = ref(false)
let buildTimer: number | null = null

const compareVisible = ref(false)
const compareFromId = ref<number | null>(null)
const compareToId = ref<number | null>(null)
const compareLoading = ref(false)
const compareResult = ref<ProjectGraphVersionCompare | null>(null)

const VERSION_STATUS_LABELS: Record<ProjectGraphVersionStatus, string> = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
  ARCHIVED: '历史归档',
  FAILED: '构建失败',
}
const REVIEW_LABELS: Record<ProjectGraphReviewStatus, string> = {
  PENDING: '待确认',
  CONFIRMED: '已确认',
  REJECTED: '已拒绝',
}
const RELATION_TYPE_LABELS: Record<string, string> = {
  HIERARCHY: '层级归属',
  SUPPORTS: '支撑',
  USES: '使用',
  VERIFIES: '验证',
  SUPPORTS_CONCLUSION: '支持',
  IMPROVES: '改进',
  COMPARES: '比较',
}
const STAGE_LABELS: Record<string, string> = {
  COLLECTING: '收集单篇正式图谱',
  AGGREGATING: '聚合实体与关系',
  RESOLVING: 'AI 实体消歧',
  RELATING: 'AI 跨论文关系',
  VALIDATING: '校验关系与证据',
  WRITING_GRAPH: '写入图谱版本',
  COMPLETED: '构建完成',
}

const currentVersion = computed(
  () => versions.value.find((item) => item.id === selectedVersionId.value) ?? null,
)
const isDraftSelected = computed(() => graph.value?.status === 'DRAFT')
const selectedNode = computed<ProjectGraphNode | null>(
  () => graph.value?.nodes.find((node) => node.id === selectedNodeId.value) ?? null,
)
const pendingCandidates = computed<ProjectGraphMergeCandidate[]>(
  () => (graph.value?.mergeCandidates ?? []).filter((item) => item.status === 'PENDING'),
)
const eligiblePapers = computed(() => papers.value.filter((paper) => paper.eligible))
const nodeMap = computed(() => {
  const map = new Map<number, ProjectGraphNode>()
  for (const node of graph.value?.nodes ?? []) {
    map.set(node.id, node)
  }
  return map
})
const selectedNodeRelations = computed<ProjectGraphRelation[]>(() => {
  if (!selectedNode.value || !graph.value) {
    return []
  }
  return graph.value.relations.filter(
    (rel) => rel.sourceNodeId === selectedNode.value?.id || rel.targetNodeId === selectedNode.value?.id,
  )
})

const CANVAS_WIDTH = 920
const CANVAS_HEIGHT = 560
const positions = computed<Map<number, { x: number; y: number }>>(() => {
  const map = new Map<number, { x: number; y: number }>()
  const nodes = graph.value?.nodes ?? []
  if (nodes.length === 0) {
    return map
  }
  const cols = Math.ceil(Math.sqrt(nodes.length))
  const rows = Math.ceil(nodes.length / cols)
  const cellW = CANVAS_WIDTH / cols
  const cellH = Math.max(120, CANVAS_HEIGHT / rows)
  nodes.forEach((node, index) => {
    const col = index % cols
    const row = Math.floor(index / cols)
    map.set(node.id, { x: cellW * (col + 0.5), y: cellH * (row + 0.5) })
  })
  return map
})

function messageOf(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

function relationLabel(type: string): string {
  return RELATION_TYPE_LABELS[type] ?? type
}

function nodeTypeLabel(type: string): string {
  return type.replaceAll('_', ' ')
}

function reviewTagType(status: ProjectGraphReviewStatus): 'warning' | 'success' | 'danger' {
  if (status === 'CONFIRMED') {
    return 'success'
  }
  if (status === 'REJECTED') {
    return 'danger'
  }
  return 'warning'
}

function versionStatusLabel(status: string): string {
  return VERSION_STATUS_LABELS[status as ProjectGraphVersionStatus] ?? status
}

function versionTagType(status: ProjectGraphVersionStatus): 'info' | 'success' | 'warning' | 'danger' {
  if (status === 'PUBLISHED') {
    return 'success'
  }
  if (status === 'DRAFT') {
    return 'warning'
  }
  if (status === 'FAILED') {
    return 'danger'
  }
  return 'info'
}

async function loadGraph(versionId: number): Promise<void> {
  graphLoading.value = true
  try {
    graph.value = await fetchProjectGraphVersionGraph(projectId.value, versionId)
    selectedVersionId.value = versionId
    selectedNodeId.value = graph.value.nodes[0]?.id ?? null
  } catch (error) {
    graph.value = null
    ElMessage.error(messageOf(error, '图谱数据加载失败'))
  } finally {
    graphLoading.value = false
  }
}

async function loadAll(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const [summaryData, paperList, versionPage] = await Promise.all([
      fetchProjectGraphSummary(projectId.value),
      fetchProjectGraphPapers(projectId.value),
      fetchProjectGraphVersions(projectId.value, 1, 50),
    ])
    summary.value = summaryData
    papers.value = paperList
    versions.value = versionPage.records
    const preferred =
      summaryData.publishedVersion?.id ??
      summaryData.latestDraftVersion?.id ??
      versionPage.records[0]?.id ??
      null
    if (preferred !== null) {
      await loadGraph(preferred)
    } else {
      selectedVersionId.value = null
      graph.value = null
    }
  } catch (error) {
    errorMessage.value = messageOf(error, '项目图谱加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function goProjectLiterature(): void {
  void router.push({ name: 'project-literature', params: { id: projectId.value } })
}

function goSinglePaperGraph(): void {
  void router.push({ name: 'project-graph', params: { id: projectId.value } })
}

function openBuildDialog(useNewPapers = false): void {
  buildForm.graphName = summary.value?.name ?? '项目知识图谱'
  buildForm.researchTopic = summary.value?.researchTopic ?? ''
  buildForm.description = summary.value?.description ?? ''
  buildForm.scopeType = 'ALL'
  buildForm.paperIds = []
  buildForm.buildType = 'FULL'
  if (useNewPapers && summary.value?.updateSuggestion) {
    const newIds = summary.value.updateSuggestion.newPaperIds.filter((id) =>
      eligiblePapers.value.some((paper) => paper.paperId === id),
    )
    if (newIds.length > 0) {
      buildForm.scopeType = 'CUSTOM'
      buildForm.paperIds = newIds
    }
  }
  buildVisible.value = true
}

async function submitBuild(): Promise<void> {
  if (buildForm.scopeType === 'CUSTOM' && buildForm.paperIds.length === 0) {
    ElMessage.warning('请至少选择一篇可用论文')
    return
  }
  buildSubmitting.value = true
  try {
    const payload: ProjectGraphBuildRequest = {
      graphName: buildForm.graphName.trim() || undefined,
      researchTopic: buildForm.researchTopic.trim() || undefined,
      description: buildForm.description.trim() || undefined,
      scopeType: buildForm.scopeType,
      paperIds: buildForm.scopeType === 'CUSTOM' ? buildForm.paperIds : undefined,
      buildType: buildForm.buildType,
    }
    const result = await requestProjectGraphBuild(projectId.value, payload)
    buildVisible.value = false
    ElMessage.success('已创建项目图谱构建任务，正在后台构建')
    startBuildPolling(result.taskId)
  } catch (error) {
    ElMessage.error(messageOf(error, '创建项目图谱构建任务失败'))
  } finally {
    buildSubmitting.value = false
  }
}

function clearBuildTimer(): void {
  if (buildTimer !== null) {
    window.clearTimeout(buildTimer)
    buildTimer = null
  }
}

function startBuildPolling(taskId: number): void {
  clearBuildTimer()
  building.value = true
  buildTaskId.value = taskId
  buildProgress.value = 0
  buildStage.value = 'PENDING'
  buildError.value = ''
  void pollBuild(taskId)
}

async function pollBuild(taskId: number): Promise<void> {
  try {
    const task = await fetchTask(taskId)
    buildProgress.value = task.progress ?? 0
    buildStage.value = task.currentStage ?? task.status
    if (task.status === 'COMPLETED') {
      building.value = false
      buildTaskId.value = null
      ElMessage.success('项目图谱草稿构建完成，请审核后发布')
      await loadAll()
      return
    }
    if (task.status === 'FAILED' || task.status === 'CANCELLED') {
      building.value = false
      buildError.value = task.errorMessage ?? '项目图谱构建失败'
      ElMessage.error(buildError.value)
      await loadAll()
      return
    }
  } catch {
    // 轮询失败时继续等待下一次
  }
  buildTimer = window.setTimeout(() => {
    void pollBuild(taskId)
  }, 2500)
}

async function updateNodeStatus(node: ProjectGraphNode, reviewStatus: ProjectGraphReviewStatus): Promise<void> {
  if (!graph.value) {
    return
  }
  try {
    await updateProjectGraphNode(projectId.value, graph.value.versionId, node.id, { reviewStatus })
    ElMessage.success(`节点已${REVIEW_LABELS[reviewStatus]}`)
    await loadGraph(graph.value.versionId)
  } catch (error) {
    ElMessage.error(messageOf(error, '更新节点状态失败'))
  }
}

async function editNodeName(node: ProjectGraphNode): Promise<void> {
  if (!graph.value) {
    return
  }
  try {
    const { value } = await ElMessageBox.prompt('请输入新的节点名称', '编辑节点', {
      inputValue: node.name,
      confirmButtonText: '保存',
      cancelButtonText: '取消',
    })
    if (!value || !value.trim()) {
      return
    }
    await updateProjectGraphNode(projectId.value, graph.value.versionId, node.id, { name: value.trim() })
    ElMessage.success('节点已更新')
    await loadGraph(graph.value.versionId)
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      ElMessage.error(messageOf(error, '编辑节点失败'))
    }
  }
}

async function updateRelationStatus(
  relation: ProjectGraphRelation,
  reviewStatus: ProjectGraphReviewStatus,
): Promise<void> {
  if (!graph.value) {
    return
  }
  try {
    await updateProjectGraphRelation(projectId.value, graph.value.versionId, relation.id, { reviewStatus })
    ElMessage.success(`关系已${REVIEW_LABELS[reviewStatus]}`)
    await loadGraph(graph.value.versionId)
  } catch (error) {
    ElMessage.error(messageOf(error, '更新关系状态失败'))
  }
}

async function acceptMerge(candidate: ProjectGraphMergeCandidate): Promise<void> {
  if (!graph.value) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认将「${candidate.sourceNodeName ?? candidate.sourceNodeId}」合并到「${candidate.targetNodeName ?? candidate.targetNodeId}」吗？`,
      '接受实体合并',
      { type: 'warning', confirmButtonText: '合并', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await acceptProjectGraphMerge(projectId.value, graph.value.versionId, candidate.id)
    ElMessage.success('已合并实体')
    await loadGraph(graph.value.versionId)
  } catch (error) {
    ElMessage.error(messageOf(error, '实体合并失败'))
  }
}

async function rejectMerge(candidate: ProjectGraphMergeCandidate): Promise<void> {
  if (!graph.value) {
    return
  }
  try {
    await rejectProjectGraphMerge(projectId.value, graph.value.versionId, candidate.id)
    ElMessage.success('已拒绝合并候选')
    await loadGraph(graph.value.versionId)
  } catch (error) {
    ElMessage.error(messageOf(error, '拒绝合并失败'))
  }
}

async function publishVersion(version: ProjectGraphVersion): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认发布版本 V${version.versionNo} 吗？发布后将成为当前对外查询版本，原发布版本转为历史归档。`,
      '发布项目图谱',
      { type: 'warning', confirmButtonText: '发布', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await publishProjectGraphVersion(projectId.value, version.id)
    ElMessage.success('版本已发布')
    await loadAll()
  } catch (error) {
    ElMessage.error(messageOf(error, '发布失败'))
  }
}

async function publishCurrent(): Promise<void> {
  if (!graph.value || graph.value.status !== 'DRAFT' || !currentVersion.value) {
    return
  }
  await publishVersion(currentVersion.value)
}

async function restoreVersion(version: ProjectGraphVersion): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认将版本 V${version.versionNo} 恢复为当前发布版本吗？当前发布版本将转为历史归档。`,
      '恢复历史版本',
      { type: 'warning', confirmButtonText: '恢复', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await restoreProjectGraphVersion(projectId.value, version.id)
    ElMessage.success('已恢复历史版本')
    await loadAll()
  } catch (error) {
    ElMessage.error(messageOf(error, '恢复失败'))
  }
}

function openCompare(): void {
  const current = selectedVersionId.value ?? versions.value[0]?.id ?? null
  const other = versions.value.find((item) => item.id !== current)?.id ?? current
  compareFromId.value = other
  compareToId.value = current
  compareResult.value = null
  compareVisible.value = true
  void runCompare()
}

async function runCompare(): Promise<void> {
  if (!compareFromId.value || !compareToId.value) {
    return
  }
  compareLoading.value = true
  try {
    compareResult.value = await compareProjectGraphVersions(
      projectId.value,
      compareFromId.value,
      compareToId.value,
    )
  } catch (error) {
    compareResult.value = null
    ElMessage.error(messageOf(error, '版本对比失败'))
  } finally {
    compareLoading.value = false
  }
}

async function dismissSuggestion(): Promise<void> {
  try {
    await dismissProjectGraphUpdateSuggestion(projectId.value)
    ElMessage.success('已暂不处理更新建议')
    await loadAll()
  } catch (error) {
    ElMessage.error(messageOf(error, '操作失败'))
  }
}

function selectVersion(versionId: number): void {
  void loadGraph(versionId)
}

watch(projectId, () => {
  void loadAll()
})

onMounted(() => {
  void loadAll()
})

onBeforeUnmount(() => {
  clearBuildTimer()
})
</script>

<template>
  <section class="project-graph-page">
    <header class="page-header">
      <div class="header-text">
        <p class="page-eyebrow">Project Knowledge Graph</p>
        <h2 class="page-title">项目图谱</h2>
        <p class="page-desc">
          按论文范围聚合单篇正式图谱，经 AI 实体消歧与跨论文关系抽取生成候选版本，审核后发布；新论文只提示更新，不自动重建。
        </p>
      </div>
      <div class="header-actions">
        <el-button @click="goProjectLiterature">返回项目文献</el-button>
        <el-button @click="loadAll">刷新</el-button>
        <el-button data-feature="project-graph.compare" :disabled="versions.length < 2" @click="openCompare">
          版本对比
        </el-button>
        <el-button
          type="primary"
          data-feature="project-graph.build.open"
          :disabled="eligiblePapers.length === 0 || building"
          @click="openBuildDialog(false)"
        >
          生成项目图谱
        </el-button>
      </div>
    </header>

    <div v-if="loading" class="state-card">
      <LoadingSkeleton :rows="5" />
    </div>
    <div v-else-if="errorMessage" class="state-card">
      <ErrorState :message="errorMessage" @retry="loadAll" />
    </div>

    <template v-else>
      <div
        v-if="summary?.updateSuggestion"
        class="update-banner"
        data-feature="project-graph.update.banner"
      >
        <div class="update-text">
          <strong>发现图谱更新建议</strong>
          <span>
            当前发布版本之后新增 {{ summary.updateSuggestion.newPaperIds.length }} 篇可用论文，匹配已有实体
            {{ summary.updateSuggestion.matchedEntityCount }} 个，新增实体
            {{ summary.updateSuggestion.newEntityCount }} 个，涉及关系
            {{ summary.updateSuggestion.newRelationCount }} 条。
          </span>
        </div>
        <div class="update-actions">
          <el-button
            type="primary"
            size="small"
            data-feature="project-graph.update.build"
            @click="openBuildDialog(true)"
          >
            创建新版本
          </el-button>
          <el-button size="small" data-feature="project-graph.update.dismiss" @click="dismissSuggestion">
            暂不处理
          </el-button>
        </div>
      </div>

      <div v-if="building" class="build-progress" data-feature="project-graph.build.progress">
        <div class="build-progress-head">
          <span>正在构建项目图谱（任务 #{{ buildTaskId }}）</span>
          <span>{{ STAGE_LABELS[buildStage] ?? buildStage }}</span>
        </div>
        <el-progress :percentage="buildProgress" :stroke-width="8" />
      </div>

      <div class="summary-grid">
        <div class="summary-card">
          <span class="summary-label">当前发布版本</span>
          <template v-if="summary?.publishedVersion">
            <strong>V{{ summary.publishedVersion.versionNo }}</strong>
            <span class="summary-meta">
              {{ summary.publishedVersion.nodeCount }} 节点 / {{ summary.publishedVersion.relationCount }} 关系 ·
              {{ summary.publishedVersion.sourcePaperCount }} 篇论文
            </span>
          </template>
          <span v-else class="summary-meta">尚未发布</span>
        </div>
        <div class="summary-card">
          <span class="summary-label">最新草稿版本</span>
          <template v-if="summary?.latestDraftVersion">
            <strong>V{{ summary.latestDraftVersion.versionNo }}</strong>
            <span class="summary-meta">{{ VERSION_STATUS_LABELS[summary.latestDraftVersion.status] }}</span>
          </template>
          <span v-else class="summary-meta">暂无草稿</span>
        </div>
        <div class="summary-card">
          <span class="summary-label">可用论文 / 已纳入发布版本</span>
          <strong>{{ eligiblePapers.length }} / {{ papers.filter((p) => p.inPublishedVersion).length }}</strong>
          <span class="summary-meta">共 {{ papers.length }} 篇项目论文</span>
        </div>
      </div>

      <div v-if="versions.length === 0" class="state-card">
        <el-empty description="尚未创建项目图谱">
          <el-button
            type="primary"
            :disabled="eligiblePapers.length === 0"
            data-feature="project-graph.build.empty"
            @click="openBuildDialog(false)"
          >
            生成项目图谱
          </el-button>
          <p v-if="eligiblePapers.length === 0" class="empty-hint">
            请先在「单篇图谱」中为论文生成并审核通过单篇正式图谱
          </p>
          <el-button v-if="eligiblePapers.length === 0" @click="goSinglePaperGraph">
            前往单篇图谱
          </el-button>
        </el-empty>
      </div>

      <template v-else>
        <div class="workspace-grid">
          <el-card shadow="never" class="canvas-card">
            <div class="canvas-head">
              <div class="canvas-head-main">
                <span class="canvas-title">
                  <template v-if="currentVersion">
                    版本 V{{ currentVersion.versionNo }}
                    <el-tag size="small" :type="versionTagType(currentVersion.status)" effect="plain">
                      {{ VERSION_STATUS_LABELS[currentVersion.status] }}
                    </el-tag>
                  </template>
                </span>
                <span v-if="graph" class="canvas-meta">
                  {{ graph.nodes.length }} 节点 / {{ graph.relations.length }} 关系
                </span>
              </div>
              <div class="canvas-actions">
                <el-button
                  v-if="isDraftSelected"
                  type="primary"
                  size="small"
                  data-feature="project-graph.publish"
                  @click="publishCurrent"
                >
                  发布当前草稿
                </el-button>
              </div>
            </div>

            <div v-if="graphLoading" class="canvas-state">
              <LoadingSkeleton :rows="4" />
            </div>
            <div v-else-if="!graph || graph.nodes.length === 0" class="canvas-state">
              <el-empty description="当前版本暂无可展示节点" />
            </div>
            <div v-else class="canvas-wrap">
              <svg
                class="graph-canvas"
                :viewBox="`0 0 ${CANVAS_WIDTH} ${CANVAS_HEIGHT}`"
                role="img"
                aria-label="项目图谱节点与关系"
              >
                <line
                  v-for="relation in graph.relations"
                  :key="relation.id"
                  :x1="positions.get(relation.sourceNodeId)?.x ?? 0"
                  :y1="positions.get(relation.sourceNodeId)?.y ?? 0"
                  :x2="positions.get(relation.targetNodeId)?.x ?? 0"
                  :y2="positions.get(relation.targetNodeId)?.y ?? 0"
                  class="graph-edge"
                  :class="{ 'is-pending': relation.reviewStatus === 'PENDING', 'is-rejected': relation.reviewStatus === 'REJECTED' }"
                />
                <g
                  v-for="node in graph.nodes"
                  :key="node.id"
                  class="graph-node"
                  :class="{ 'is-selected': node.id === selectedNodeId, 'is-rejected': node.reviewStatus === 'REJECTED' }"
                  :transform="`translate(${positions.get(node.id)?.x ?? 0}, ${positions.get(node.id)?.y ?? 0})`"
                  @click="selectedNodeId = node.id"
                >
                  <rect x="-72" y="-26" width="144" height="52" rx="10" />
                  <text text-anchor="middle" y="-2">{{ node.name.length > 12 ? `${node.name.slice(0, 12)}…` : node.name }}</text>
                  <text class="node-type" text-anchor="middle" y="15">{{ nodeTypeLabel(node.nodeType) }}</text>
                </g>
              </svg>
            </div>
          </el-card>

          <el-card shadow="never" class="detail-card">
            <template #header>
              <div class="detail-head">
                <span>节点详情与审核</span>
                <el-tag v-if="selectedNode" size="small" :type="reviewTagType(selectedNode.reviewStatus)" effect="plain">
                  {{ REVIEW_LABELS[selectedNode.reviewStatus] }}
                </el-tag>
              </div>
            </template>
            <div v-if="!selectedNode" class="detail-empty">
              <el-empty description="点击左侧节点查看详情" :image-size="60" />
            </div>
            <div v-else class="detail-body">
              <div class="detail-title-row">
                <strong>{{ selectedNode.name }}</strong>
                <el-button v-if="isDraftSelected" link size="small" @click="editNodeName(selectedNode)">
                  编辑名称
                </el-button>
              </div>
              <p class="detail-meta">
                {{ nodeTypeLabel(selectedNode.nodeType) }}
                <template v-if="selectedNode.confidence !== null">
                  · 置信度 {{ Number(selectedNode.confidence).toFixed(2) }}
                </template>
              </p>
              <p v-if="selectedNode.description" class="detail-desc">{{ selectedNode.description }}</p>
              <div v-if="selectedNode.aliases.length" class="detail-line">
                别名：{{ selectedNode.aliases.join('、') }}
              </div>
              <div class="detail-line">
                来源论文：
                <template v-if="selectedNode.sources.length">
                  {{ selectedNode.sources.map((source) => `#${source.paperId}`).join('、') }}
                </template>
                <template v-else>暂无</template>
              </div>
              <div v-if="isDraftSelected" class="detail-actions">
                <el-button
                  size="small"
                  type="success"
                  plain
                  data-feature="project-graph.node.confirm"
                  @click="updateNodeStatus(selectedNode, 'CONFIRMED')"
                >
                  确认节点
                </el-button>
                <el-button
                  size="small"
                  type="danger"
                  plain
                  data-feature="project-graph.node.reject"
                  @click="updateNodeStatus(selectedNode, 'REJECTED')"
                >
                  拒绝节点
                </el-button>
              </div>

              <div class="relation-block">
                <div class="block-title">关联关系（{{ selectedNodeRelations.length }}）</div>
                <div v-if="selectedNodeRelations.length === 0" class="detail-meta">暂无关联关系</div>
                <div v-for="relation in selectedNodeRelations" :key="relation.id" class="relation-item">
                  <div class="relation-line">
                    <span class="relation-type">{{ relationLabel(relation.relationType) }}</span>
                    <span class="relation-endpoints">
                      {{ nodeMap.get(relation.sourceNodeId)?.name ?? relation.sourceNodeId }} →
                      {{ nodeMap.get(relation.targetNodeId)?.name ?? relation.targetNodeId }}
                    </span>
                    <el-tag size="small" :type="reviewTagType(relation.reviewStatus)" effect="plain">
                      {{ REVIEW_LABELS[relation.reviewStatus] }}
                    </el-tag>
                  </div>
                  <p v-if="relation.description" class="relation-desc">{{ relation.description }}</p>
                  <p v-if="relation.sources.length" class="relation-evidence">
                    证据：{{ relation.sources[0].evidenceText ?? '（无文本）' }}
                  </p>
                  <div v-if="isDraftSelected" class="relation-actions">
                    <el-button
                      size="small"
                      type="success"
                      plain
                      data-feature="project-graph.relation.confirm"
                      @click="updateRelationStatus(relation, 'CONFIRMED')"
                    >
                      确认关系
                    </el-button>
                    <el-button
                      size="small"
                      type="danger"
                      plain
                      data-feature="project-graph.relation.reject"
                      @click="updateRelationStatus(relation, 'REJECTED')"
                    >
                      拒绝关系
                    </el-button>
                  </div>
                </div>
              </div>

              <div v-if="pendingCandidates.length" class="merge-block">
                <div class="block-title">实体合并候选（{{ pendingCandidates.length }}）</div>
                <div v-for="candidate in pendingCandidates" :key="candidate.id" class="merge-item">
                  <div class="merge-line">
                    <span>{{ candidate.sourceNodeName }} ↔ {{ candidate.targetNodeName }}</span>
                    <span class="merge-similarity">相似度 {{ Number(candidate.similarity ?? 0).toFixed(2) }}</span>
                  </div>
                  <p v-if="candidate.reason" class="relation-desc">{{ candidate.reason }}</p>
                  <div class="relation-actions">
                    <el-button
                      size="small"
                      type="primary"
                      plain
                      data-feature="project-graph.merge.accept"
                      @click="acceptMerge(candidate)"
                    >
                      接受合并
                    </el-button>
                    <el-button
                      size="small"
                      plain
                      data-feature="project-graph.merge.reject"
                      @click="rejectMerge(candidate)"
                    >
                      拒绝
                    </el-button>
                  </div>
                </div>
              </div>
            </div>
          </el-card>
        </div>

        <el-card shadow="never" class="versions-card">
          <template #header>
            <div class="detail-head">
              <span>版本管理</span>
              <span class="canvas-meta">共 {{ versions.length }} 个版本</span>
            </div>
          </template>
          <el-table :data="versions" size="small" row-key="id">
            <el-table-column label="版本" width="90">
              <template #default="{ row }">
                <el-button link type="primary" @click="selectVersion(row.id)">V{{ row.versionNo }}</el-button>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="versionTagType(row.status)" effect="plain">
                  {{ versionStatusLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="构建方式" width="90">
              <template #default="{ row }">{{ row.buildType === 'FULL' ? '全量' : '增量' }}</template>
            </el-table-column>
            <el-table-column label="来源论文" width="90">
              <template #default="{ row }">{{ row.sourcePaperCount }}</template>
            </el-table-column>
            <el-table-column label="节点/关系" width="110">
              <template #default="{ row }">{{ row.nodeCount }} / {{ row.relationCount }}</template>
            </el-table-column>
            <el-table-column label="创建时间" min-width="160">
              <template #default="{ row }">{{ row.createdAt?.replace('T', ' ').slice(0, 19) }}</template>
            </el-table-column>
            <el-table-column label="发布时间" min-width="160">
              <template #default="{ row }">
                {{ row.publishedAt ? row.publishedAt.replace('T', ' ').slice(0, 19) : '—' }}
              </template>
            </el-table-column>
            <el-table-column label="操作" width="170">
              <template #default="{ row }">
                <el-button link size="small" @click="selectVersion(row.id)">查看</el-button>
                <el-button
                  v-if="row.status === 'DRAFT'"
                  link
                  type="primary"
                  size="small"
                  @click="publishVersion(row)"
                >
                  发布
                </el-button>
                <el-button
                  v-if="row.status === 'ARCHIVED'"
                  link
                  type="warning"
                  size="small"
                  data-feature="project-graph.restore"
                  @click="restoreVersion(row)"
                >
                  恢复
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </template>
    </template>

    <el-dialog v-model="buildVisible" title="生成项目图谱" width="640px" :close-on-click-modal="false">
      <el-form label-width="96px">
        <el-form-item label="图谱名称">
          <el-input v-model="buildForm.graphName" maxlength="128" placeholder="项目知识图谱" />
        </el-form-item>
        <el-form-item label="研究主题">
          <el-input v-model="buildForm.researchTopic" maxlength="255" placeholder="可选，例如：多视图聚类" />
        </el-form-item>
        <el-form-item label="构建说明">
          <el-input v-model="buildForm.description" type="textarea" :rows="2" maxlength="1000" />
        </el-form-item>
        <el-form-item label="数据范围">
          <el-radio-group v-model="buildForm.scopeType">
            <el-radio value="ALL">全部可用论文（{{ eligiblePapers.length }} 篇）</el-radio>
            <el-radio value="CUSTOM">自定义论文子集</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="buildForm.scopeType === 'CUSTOM'" label="选择论文">
          <el-checkbox-group v-model="buildForm.paperIds" class="paper-checkbox-group">
            <el-checkbox
              v-for="paper in papers"
              :key="paper.paperId"
              :value="paper.paperId"
              :disabled="!paper.eligible"
            >
              {{ paper.title || `论文 #${paper.paperId}` }}
              <span class="paper-status">
                {{ paper.eligible ? `（已有单篇正式图谱${paper.inPublishedVersion ? '，已纳入发布版本' : ''}）` : '（尚无单篇正式图谱）' }}
              </span>
            </el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="构建方式">
          <el-radio-group v-model="buildForm.buildType">
            <el-radio value="FULL">全量构建</el-radio>
            <el-radio value="INCREMENTAL" disabled>增量构建（后续版本开放）</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="buildVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="buildSubmitting"
          data-feature="project-graph.build.submit"
          @click="submitBuild"
        >
          开始构建
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="compareVisible" title="版本对比" width="760px">
      <div class="compare-controls">
        <el-select v-model="compareFromId" placeholder="基准版本" style="width: 180px">
          <el-option v-for="item in versions" :key="item.id" :value="item.id" :label="`V${item.versionNo}`" />
        </el-select>
        <span>对比</span>
        <el-select v-model="compareToId" placeholder="目标版本" style="width: 180px">
          <el-option v-for="item in versions" :key="item.id" :value="item.id" :label="`V${item.versionNo}`" />
        </el-select>
        <el-button type="primary" :loading="compareLoading" @click="runCompare">对比</el-button>
      </div>
      <div v-if="compareResult" class="compare-result">
        <div class="compare-summary">
          新增节点 {{ compareResult.addedNodes.length }}，删除节点 {{ compareResult.removedNodes.length }}，变更节点
          {{ compareResult.changedNodes.length }}；新增关系 {{ compareResult.addedRelations.length }}，删除关系
          {{ compareResult.removedRelations.length }}，变更关系 {{ compareResult.changedRelations.length }}。
        </div>
        <div class="compare-section">
          <div class="block-title">新增节点</div>
          <div v-for="item in compareResult.addedNodes" :key="item.id" class="compare-item">
            + {{ item.name }}（{{ item.nodeType }}）
          </div>
          <div v-if="compareResult.addedNodes.length === 0" class="detail-meta">无</div>
        </div>
        <div class="compare-section">
          <div class="block-title">删除节点</div>
          <div v-for="item in compareResult.removedNodes" :key="item.id" class="compare-item">
            - {{ item.name }}（{{ item.nodeType }}）
          </div>
          <div v-if="compareResult.removedNodes.length === 0" class="detail-meta">无</div>
        </div>
        <div class="compare-section">
          <div class="block-title">新增关系</div>
          <div v-for="item in compareResult.addedRelations" :key="item.id" class="compare-item">
            + {{ item.sourceName }} -[{{ relationLabel(item.relationType) }}]-> {{ item.targetName }}
          </div>
          <div v-if="compareResult.addedRelations.length === 0" class="detail-meta">无</div>
        </div>
      </div>
    </el-dialog>
  </section>
</template>

<style scoped>
.project-graph-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: var(--space-4);
}

.page-eyebrow {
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
  color: var(--color-text-primary);
}

.page-desc {
  margin: 0;
  max-width: 760px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.header-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
}

.state-card {
  padding: var(--space-5);
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.update-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--space-4);
  padding: 12px 16px;
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.update-text {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.update-actions {
  display: flex;
  flex: none;
  gap: var(--space-2);
}

.build-progress {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 16px;
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.build-progress-head {
  display: flex;
  justify-content: space-between;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--space-3);
}

.summary-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 16px;
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.summary-label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.summary-meta {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.empty-hint {
  margin-top: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.workspace-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.7fr) minmax(320px, 1fr);
  gap: var(--space-4);
}

@media (max-width: 1100px) {
  .workspace-grid {
    grid-template-columns: 1fr;
  }
}

.canvas-card,
.detail-card,
.versions-card {
  border-radius: var(--radius-lg);
}

.canvas-head,
.detail-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--space-2);
}

.canvas-head-main {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.canvas-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.canvas-meta {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.canvas-state {
  padding: var(--space-4) 0;
}

.canvas-wrap {
  overflow: auto;
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-md);
  background: var(--color-bg-page);
}

.graph-canvas {
  display: block;
  width: 100%;
  min-width: 640px;
  height: 520px;
}

.graph-edge {
  stroke: var(--color-border-strong);
  stroke-width: 1.5;
}

.graph-edge.is-pending {
  stroke-dasharray: 5 4;
}

.graph-edge.is-rejected {
  opacity: 0.25;
}

.graph-node {
  cursor: pointer;
}

.graph-node rect {
  fill: var(--color-bg-surface);
  stroke: var(--color-border-strong);
  stroke-width: 1.2;
}

.graph-node text {
  font-size: 12px;
  fill: var(--color-text-primary);
}

.graph-node .node-type {
  font-size: 10px;
  fill: var(--color-text-tertiary);
}

.graph-node.is-selected rect {
  stroke: var(--color-accent-primary);
  stroke-width: 2;
}

.graph-node.is-rejected {
  opacity: 0.4;
}

.detail-empty {
  padding: var(--space-3) 0;
}

.detail-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.detail-title-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--space-2);
}

.detail-meta {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.detail-desc {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  line-height: 1.6;
}

.detail-line {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.detail-actions {
  display: flex;
  gap: var(--space-2);
}

.relation-block,
.merge-block {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border-subtle);
}

.block-title {
  font-size: var(--font-size-xs);
  font-weight: 600;
  color: var(--color-text-secondary);
}

.relation-item,
.merge-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 8px 10px;
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-sm);
}

.relation-line,
.merge-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: var(--font-size-xs);
  color: var(--color-text-primary);
}

.relation-type {
  font-weight: 600;
}

.relation-endpoints {
  color: var(--color-text-secondary);
}

.relation-desc,
.relation-evidence {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  line-height: 1.5;
}

.relation-actions {
  display: flex;
  gap: var(--space-2);
}

.merge-similarity {
  color: var(--color-text-tertiary);
}

.paper-checkbox-group {
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-height: 220px;
  overflow-y: auto;
}

.paper-status {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.compare-controls {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.compare-result {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.compare-summary {
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.compare-section {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.compare-item {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}
</style>
