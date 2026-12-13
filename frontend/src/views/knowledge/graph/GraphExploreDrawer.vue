<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchCrossPaperExplore, fetchGraphPaths, fetchKnowledgeGraph, fetchKnowledgeRelationDetail } from '@/api/graph'
import { fetchPaper } from '@/api/paper'
import { isApiError } from '@/request/error'
import type { KnowledgeSource } from '@/types/knowledge'
import type {
  CrossPaperExploreResult,
  CrossPaperMatch,
  GraphPath,
  GraphPathEdge,
  GraphPathExploreResult,
  GraphNode,
  KnowledgeRelationType,
} from '@/types/graph'
import { KNOWLEDGE_TYPE_LABELS, RELATION_TYPE_LABELS } from '@/types/graph'

/**
 * 跨图谱探索抽屉：关系路径与跨论文查询。
 * 所有结果都来自已审核关系与来源证据，不生成语义相似或推测性关联。
 */
const props = defineProps<{
  modelValue: boolean
  projectId: number
  initialKnowledgeId: number | null
  initialTab?: 'path' | 'cross-paper'
}>()

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
  (event: 'select-node', id: number): void
  (event: 'highlight-path', payload: { nodeIds: number[]; edgeIds: number[] }): void
}>()

const route = useRoute()
const router = useRouter()

const NODE_OPTION_LIMIT = 2000
const DEPTH_OPTIONS = [2, 3, 4, 5]
const PATH_COUNT_OPTIONS = [3, 5, 10]

const activeTab = ref<'path' | 'cross-paper'>('path')
const nodes = ref<GraphNode[]>([])
const nodesLoading = ref(false)
const nodesError = ref('')
const nodesTruncated = ref(false)

const pathSourceId = ref<number | null>(null)
const pathTargetId = ref<number | null>(null)
const maxDepth = ref(4)
const maxPaths = ref(5)
const pathLoading = ref(false)
const pathError = ref('')
const pathResult = ref<GraphPathExploreResult | null>(null)
const expandedRelationId = ref<number | null>(null)
const evidenceByRelation = ref<Record<number, KnowledgeSource[]>>({})
const evidenceLoadingId = ref<number | null>(null)
const evidenceErrorId = ref<number | null>(null)

const crossKnowledgeId = ref<number | null>(null)
const crossLoading = ref(false)
const crossError = ref('')
const crossResult = ref<CrossPaperExploreResult | null>(null)

const paperTitles = ref<Record<number, string>>({})
const paperLoading = new Set<number>()

let nodesRequest = 0
let pathRequest = 0
let crossRequest = 0
let evidenceRequest = 0

const nodeOptions = computed(() =>
  nodes.value.map((node) => ({
    value: node.id,
    label: `${node.title} · ${knowledgeTypeLabel(node.knowledgeType)}`,
  })),
)

const pathNodeMap = computed(() => {
  const map = new Map<number, GraphNode>()
  nodes.value.forEach((node) => map.set(node.id, node))
  pathResult.value?.nodes.forEach((node) => {
    map.set(node.id, {
      id: node.id,
      title: node.title,
      knowledgeType: node.knowledgeType,
      reviewStatus: node.reviewStatus,
      confidence: null,
      sourceCount: 0,
      degree: 0,
    })
  })
  return map
})

watch(
  () => props.modelValue,
  (visible) => {
    if (!visible) {
      return
    }
    activeTab.value = props.initialTab ?? 'path'
    if (props.initialKnowledgeId) {
      pathSourceId.value = props.initialKnowledgeId
      crossKnowledgeId.value = props.initialKnowledgeId
    }
    void loadNodes()
    if (activeTab.value === 'cross-paper' && crossKnowledgeId.value) {
      void runCrossPaper()
    }
  },
)

watch(
  () => props.initialKnowledgeId,
  (id) => {
    if (!props.modelValue || !id) {
      return
    }
    pathSourceId.value = id
    crossKnowledgeId.value = id
  },
)

watch(
  () => props.projectId,
  () => {
    nodes.value = []
    pathResult.value = null
    crossResult.value = null
    if (props.modelValue) {
      void loadNodes()
    }
  },
)

function knowledgeTypeLabel(type: string | null | undefined): string {
  if (!type) {
    return '未知类型'
  }
  return KNOWLEDGE_TYPE_LABELS[type] ?? type
}

function relationLabel(type: KnowledgeRelationType | string | null | undefined): string {
  if (!type) {
    return '未标注关系'
  }
  return RELATION_TYPE_LABELS[type as KnowledgeRelationType] ?? type
}

function judgmentLabel(type: string | null | undefined): string {
  if (type === 'EXPLICIT') return '原文明确陈述'
  if (type === 'INFERRED') return 'AI 归纳推断'
  if (type === 'RESULT') return '实验结果'
  if (type === 'QUOTE') return '原文引用'
  return '未标注判断方式'
}

function reviewStatusLabel(status: string | null | undefined): string {
  if (status === 'APPROVED') return '已审核'
  if (status === 'PENDING') return '待审核'
  if (status === 'REJECTED') return '已驳回'
  return '未标注审核状态'
}

function sourceTypeLabel(type: string | null | undefined): string {
  if (type === 'AI_SUGGESTED') return 'AI 推荐'
  if (type === 'AI_DRAFT') return 'AI 草稿'
  if (type === 'MANUAL') return '手工创建'
  return '未标注来源'
}

function directionLabel(direction: string): string {
  if (direction === 'OUT') return '当前实体 → 关联实体'
  if (direction === 'IN') return '关联实体 → 当前实体'
  return '当前实体自身'
}

function resolveError(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadNodes(): Promise<void> {
  if (!props.projectId) {
    nodesError.value = '请先选择项目'
    return
  }
  const request = ++nodesRequest
  nodesLoading.value = true
  nodesError.value = ''
  try {
    const data = await fetchKnowledgeGraph(props.projectId, {
      includePendingRelations: false,
      limit: NODE_OPTION_LIMIT,
    })
    if (request !== nodesRequest) {
      return
    }
    nodes.value = data.nodes
    nodesTruncated.value = Boolean(data.truncated)
  } catch (error) {
    if (request === nodesRequest) {
      nodes.value = []
      nodesError.value = resolveError(error, '知识实体加载失败，请稍后重试')
    }
  } finally {
    if (request === nodesRequest) {
      nodesLoading.value = false
    }
  }
}

async function runPath(): Promise<void> {
  if (!pathSourceId.value || !pathTargetId.value) {
    ElMessage.warning('请选择起点和终点实体')
    return
  }
  if (pathSourceId.value === pathTargetId.value) {
    ElMessage.warning('起点和终点不能是同一实体')
    return
  }
  if (!props.projectId) {
    pathError.value = '请先选择项目'
    return
  }
  const request = ++pathRequest
  pathLoading.value = true
  pathError.value = ''
  expandedRelationId.value = null
  try {
    const result = await fetchGraphPaths(
      props.projectId,
      pathSourceId.value,
      pathTargetId.value,
      maxDepth.value,
      maxPaths.value,
    )
    if (request === pathRequest) {
      pathResult.value = result
    }
  } catch (error) {
    if (request === pathRequest) {
      pathResult.value = null
      pathError.value = resolveError(error, '关系路径查询失败，请稍后重试')
    }
  } finally {
    if (request === pathRequest) {
      pathLoading.value = false
    }
  }
}

async function runCrossPaper(): Promise<void> {
  if (!crossKnowledgeId.value) {
    ElMessage.warning('请选择要探索的知识实体')
    return
  }
  if (!props.projectId) {
    crossError.value = '请先选择项目'
    return
  }
  const request = ++crossRequest
  crossLoading.value = true
  crossError.value = ''
  try {
    const result = await fetchCrossPaperExplore(props.projectId, crossKnowledgeId.value)
    if (request === crossRequest) {
      crossResult.value = result
    }
  } catch (error) {
    if (request === crossRequest) {
      crossResult.value = null
      crossError.value = resolveError(error, '跨论文查询失败，请稍后重试')
    }
  } finally {
    if (request === crossRequest) {
      crossLoading.value = false
    }
  }
}

async function toggleEdgeEvidence(edge: GraphPathEdge): Promise<void> {
  if (expandedRelationId.value === edge.relationId) {
    expandedRelationId.value = null
    return
  }
  expandedRelationId.value = edge.relationId
  if (evidenceByRelation.value[edge.relationId]) {
    evidenceByRelation.value[edge.relationId].forEach((source) => ensurePaperTitle(source.paperId))
    return
  }
  const request = ++evidenceRequest
  evidenceLoadingId.value = edge.relationId
  evidenceErrorId.value = null
  try {
    const detail = await fetchKnowledgeRelationDetail(edge.relationId)
    if (request !== evidenceRequest) {
      return
    }
    evidenceByRelation.value = {
      ...evidenceByRelation.value,
      [edge.relationId]: detail.evidence,
    }
    detail.evidence.forEach((source) => ensurePaperTitle(source.paperId))
  } catch {
    if (request === evidenceRequest) {
      evidenceErrorId.value = edge.relationId
    }
  } finally {
    if (request === evidenceRequest) {
      evidenceLoadingId.value = null
    }
  }
}

async function ensurePaperTitle(paperId: number | null | undefined): Promise<void> {
  if (!paperId || paperTitles.value[paperId] || paperLoading.has(paperId)) {
    return
  }
  paperLoading.add(paperId)
  try {
    const paper = await fetchPaper(paperId)
    paperTitles.value = { ...paperTitles.value, [paperId]: paper.title }
  } catch {
    // 文献标题加载失败时保留文献编号，不影响证据查看
  } finally {
    paperLoading.delete(paperId)
  }
}

function edgeEvidence(relationId: number): KnowledgeSource[] {
  return evidenceByRelation.value[relationId] ?? []
}

function pathNode(id: number): GraphNode | null {
  return pathNodeMap.value.get(id) ?? null
}

function pathNodeTitle(id: number): string {
  return pathNode(id)?.title ?? `知识 #${id}`
}

function pathNodeType(id: number): string {
  return knowledgeTypeLabel(pathNode(id)?.knowledgeType)
}

function pathDirection(path: GraphPath, index: number): string {
  const edge = path.edges[index]
  const previous = path.nodeIds[index]
  return previous === edge.sourceId ? '→' : '←'
}

function pathEdge(path: GraphPath, index: number): GraphPathEdge | null {
  return path.edges[index] ?? null
}

function locateNode(id: number): void {
  emit('select-node', id)
  emit('update:modelValue', false)
}

/** 把路径回显到综合探索画布，便于沿节点查看论文与证据 */
function highlightPath(path: GraphPath): void {
  emit('highlight-path', {
    nodeIds: [...path.nodeIds],
    edgeIds: path.edges.map((edge) => edge.relationId),
  })
  emit('update:modelValue', false)
}

function openPaper(paperId: number): void {
  emit('update:modelValue', false)
  void router.push({ name: 'literature-detail', params: { paperId } })
}

function openSource(paperId: number, pageNumber: number | null): void {
  emit('update:modelValue', false)
  if (pageNumber) {
    void router.push({
      name: 'literature-read',
      params: { paperId },
      query: { page: String(pageNumber) },
    })
    return
  }
  void router.push({ name: 'literature-detail', params: { paperId } })
}

function openMatchSource(match: CrossPaperMatch): void {
  openSource(match.paperId, match.evidencePage)
}

function paperTitleOf(paperId: number): string {
  return paperTitles.value[paperId] ?? `文献 #${paperId}`
}

function openAssistant(): void {
  emit('update:modelValue', false)
  if (route.path.startsWith('/projects/')) {
    void router.push({ name: 'project-assistant', params: { id: props.projectId } })
    return
  }
  void router.push({ name: 'assistant' })
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    title="跨图谱探索"
    size="min(760px, 96%)"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="explore-body">
      <p class="explore-lead">
        从任意知识实体出发，沿已审核关系查看论文与原文证据；跨图谱跳转复用同一实体 ID。
      </p>

      <el-tabs v-model="activeTab" class="explore-tabs">
        <el-tab-pane label="关系路径" name="path">
          <div class="explore-form">
            <el-select
              v-model="pathSourceId"
              filterable
              clearable
              placeholder="起点实体"
              :loading="nodesLoading"
              class="form-select"
            >
              <el-option
                v-for="option in nodeOptions"
                :key="option.value"
                :value="option.value"
                :label="option.label"
              />
            </el-select>
            <el-select
              v-model="pathTargetId"
              filterable
              clearable
              placeholder="终点实体"
              :loading="nodesLoading"
              class="form-select"
            >
              <el-option
                v-for="option in nodeOptions"
                :key="option.value"
                :value="option.value"
                :label="option.label"
              />
            </el-select>
          </div>
          <div class="explore-form explore-form-compact">
            <el-select v-model="maxDepth" class="form-select-small">
              <el-option v-for="depth in DEPTH_OPTIONS" :key="depth" :value="depth" :label="`最多 ${depth} 跳`" />
            </el-select>
            <el-select v-model="maxPaths" class="form-select-small">
              <el-option v-for="count in PATH_COUNT_OPTIONS" :key="count" :value="count" :label="`最多 ${count} 条`" />
            </el-select>
            <el-button type="primary" :loading="pathLoading" @click="runPath">查询路径</el-button>
          </div>
          <p v-if="nodesError" class="explore-error">{{ nodesError }}</p>
          <p v-else-if="nodesTruncated" class="explore-note">
            知识实体超过选择上限，仅能选择前 {{ NODE_OPTION_LIMIT }} 个实体。
          </p>

          <p v-if="pathError" class="explore-error">{{ pathError }}</p>
          <div v-if="pathLoading" class="explore-loading">正在搜索已审核关系路径…</div>
          <template v-else-if="pathResult">
            <div class="result-summary">
              <span>共 {{ pathResult.paths.length }} 条路径</span>
              <span>最大深度 {{ pathResult.maxDepth }} 跳</span>
              <span v-if="pathResult.truncated" class="summary-warning">
                结果已按深度或数量上限截断
              </span>
            </div>
            <p v-if="pathResult.paths.length === 0" class="explore-empty">
              两个实体之间暂无已审核关系路径。可增加深度或改用跨论文探索。
            </p>

            <section
              v-for="(path, pathIndex) in pathResult.paths"
              :key="`path-${pathIndex}`"
              class="path-card"
            >
              <header class="path-card-head">
                <span class="path-card-title">路径 {{ pathIndex + 1 }}</span>
                <div class="path-card-actions">
                  <span class="path-card-meta">{{ path.depth }} 跳</span>
                  <el-button link type="primary" size="small" @click="highlightPath(path)">
                    在画布中高亮
                  </el-button>
                </div>
              </header>
              <div class="path-steps">
                <template
                  v-for="(nodeId, index) in path.nodeIds"
                  :key="`step-${pathIndex}-${index}-${nodeId}`"
                >
                  <div class="path-node-row">
                    <span class="path-step-index">{{ index + 1 }}</span>
                    <button type="button" class="path-node" @click="locateNode(nodeId)">
                      <span class="path-node-title">{{ pathNodeTitle(nodeId) }}</span>
                      <span class="path-node-type">{{ pathNodeType(nodeId) }}</span>
                    </button>
                  </div>
                  <div v-if="pathEdge(path, index)" class="path-edge-row">
                    <span class="path-edge-arrow">{{ pathDirection(path, index) }}</span>
                    <div class="path-edge-main">
                      <div class="path-edge-head">
                        <span class="path-edge-type">{{ relationLabel(pathEdge(path, index)?.relationType) }}</span>
                        <span class="path-edge-paper">
                          {{ pathEdge(path, index)?.paperTitle || '未关联来源论文' }}
                        </span>
                        <el-button
                          link
                          type="primary"
                          size="small"
                          @click="toggleEdgeEvidence(pathEdge(path, index)!)"
                        >
                          {{ expandedRelationId === pathEdge(path, index)?.relationId ? '收起证据' : '查看证据' }}
                        </el-button>
                      </div>
                      <p class="path-edge-desc">
                        {{ pathEdge(path, index)?.sourceTitle }} → {{ pathEdge(path, index)?.targetTitle }}
                        <span v-if="pathEdge(path, index)?.label"> · {{ pathEdge(path, index)?.label }}</span>
                      </p>
                      <p v-if="pathEdge(path, index)?.description" class="path-edge-desc">
                        {{ pathEdge(path, index)?.description }}
                      </p>
                      <p class="path-edge-meta">
                        {{ judgmentLabel(pathEdge(path, index)?.judgmentType) }} ·
                        {{ sourceTypeLabel(pathEdge(path, index)?.sourceType) }} ·
                        {{ reviewStatusLabel(pathEdge(path, index)?.reviewStatus) }}
                      </p>

                      <div
                        v-if="expandedRelationId === pathEdge(path, index)?.relationId"
                        class="edge-evidence"
                      >
                        <p
                          v-if="evidenceLoadingId === pathEdge(path, index)?.relationId"
                          class="explore-loading"
                        >
                          正在加载关系证据…
                        </p>
                        <p
                          v-else-if="evidenceErrorId === pathEdge(path, index)?.relationId"
                          class="explore-error"
                        >
                          关系证据加载失败，请稍后重试
                        </p>
                        <template v-else>
                          <div
                            v-if="edgeEvidence(pathEdge(path, index)!.relationId).length === 0"
                            class="explore-empty"
                          >
                            <p class="empty-line">
                              该关系未关联原文证据，不能定位到具体原文片段。
                            </p>
                            <el-button
                              v-if="pathEdge(path, index)?.paperId"
                              link
                              type="primary"
                              size="small"
                              @click="openPaper(pathEdge(path, index)!.paperId!)"
                            >
                              打开来源论文
                            </el-button>
                          </div>
                          <article
                            v-for="source in edgeEvidence(pathEdge(path, index)!.relationId)"
                            :key="`${pathEdge(path, index)!.relationId}-${source.id}`"
                            class="evidence-item"
                          >
                            <div class="evidence-head">
                              <span class="evidence-paper">{{ paperTitleOf(source.paperId) }}</span>
                              <span v-if="source.pageNumber" class="evidence-page">第 {{ source.pageNumber }} 页</span>
                              <span class="evidence-status">{{ reviewStatusLabel(source.reviewStatus) }}</span>
                            </div>
                            <p class="evidence-text">
                              {{ source.evidenceText || '该证据未提供原文片段' }}
                            </p>
                            <el-button
                              link
                              type="primary"
                              size="small"
                              @click="openSource(source.paperId, source.pageNumber)"
                            >
                              {{ source.pageNumber ? '跳转原文' : '打开论文' }}
                            </el-button>
                          </article>
                        </template>
                      </div>
                    </div>
                  </div>
                </template>
              </div>
            </section>
          </template>
          <p v-else class="explore-empty">
            选择起点与终点后查询；路径只经过已审核关系，最多展示 {{ maxPaths }} 条。
          </p>
        </el-tab-pane>

        <el-tab-pane label="跨论文" name="cross-paper">
          <div class="explore-form">
            <el-select
              v-model="crossKnowledgeId"
              filterable
              clearable
              placeholder="选择知识实体"
              :loading="nodesLoading"
              class="form-select"
            >
              <el-option
                v-for="option in nodeOptions"
                :key="option.value"
                :value="option.value"
                :label="option.label"
              />
            </el-select>
            <el-button type="primary" :loading="crossLoading" @click="runCrossPaper">查询论文</el-button>
          </div>

          <p v-if="crossError" class="explore-error">{{ crossError }}</p>
          <div v-if="crossLoading" class="explore-loading">正在按明确关系汇总论文…</div>
          <template v-else-if="crossResult">
            <div class="cross-head">
              <div>
                <p class="cross-title">{{ crossResult.title }}</p>
                <p class="cross-type">{{ knowledgeTypeLabel(crossResult.knowledgeType) }}</p>
              </div>
            </div>
            <el-alert
              :title="crossResult.scopeNote"
              type="info"
              :closable="false"
              show-icon
              class="scope-alert"
            />

            <section
              v-for="group in crossResult.groups"
              :key="group.key"
              class="cross-group"
            >
              <header class="cross-group-head">
                <h4 class="cross-group-title">{{ group.label }}</h4>
                <span class="cross-group-count">{{ group.papers.length }} 篇</span>
              </header>
              <p class="cross-group-desc">{{ group.description }}</p>
              <p v-if="group.papers.length === 0" class="explore-empty">暂无可追溯的论文</p>
              <article
                v-for="paper in group.papers"
                :key="`${group.key}-${paper.paperId}`"
                class="paper-card"
              >
                <header class="paper-head">
                  <button type="button" class="paper-title" @click="openPaper(paper.paperId)">
                    {{ paper.title }}
                  </button>
                  <span v-if="paper.publicationYear" class="paper-year">{{ paper.publicationYear }}</span>
                </header>
                <div
                  v-for="(match, matchIndex) in paper.matches"
                  :key="`${paper.paperId}-${matchIndex}`"
                  class="match-row"
                >
                  <div class="match-head">
                    <span class="match-type">{{ knowledgeTypeLabel(match.knowledgeType) }}</span>
                    <button type="button" class="match-knowledge" @click="locateNode(match.knowledgeId)">
                      {{ match.knowledgeTitle }}
                    </button>
                    <span v-if="match.relationType" class="match-relation">
                      {{ relationLabel(match.relationType) }} · {{ directionLabel(match.relationDirection) }}
                    </span>
                    <span class="match-judgment">{{ judgmentLabel(match.judgmentType) }}</span>
                    <span class="match-status">{{ reviewStatusLabel(match.reviewStatus) }}</span>
                  </div>
                  <p class="match-evidence">
                    {{ match.evidenceText || '该记录未附原文片段' }}
                  </p>
                  <div class="match-actions">
                    <span v-if="match.evidencePage" class="evidence-page">第 {{ match.evidencePage }} 页</span>
                    <el-button link type="primary" size="small" @click="openMatchSource(match)">
                      {{ match.evidencePage ? '查看原文' : '打开论文' }}
                    </el-button>
                  </div>
                </div>
              </article>
            </section>
          </template>
          <p v-else class="explore-empty">
            选择一个实体后查询：按“同一实体、相关方法、相似问题、不同结论、相同数据集”分组展示论文。
          </p>
        </el-tab-pane>
      </el-tabs>

      <div class="ai-entry">
        <div class="ai-entry-text">
          <p class="ai-entry-title">AI 辅助探索</p>
          <p class="ai-entry-desc">
            可到项目对话中提出自然语言问题。AI 回答应优先使用已审核知识与可追溯证据；
            提出的潜在关联只作为待确认候选，不会直接写入已发布图谱。
          </p>
        </div>
        <el-button @click="openAssistant">打开 AI 助手</el-button>
      </div>
    </div>
  </el-drawer>
</template>

<style scoped>
.explore-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.explore-lead {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.explore-tabs {
  min-height: 320px;
}

.explore-form {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.explore-form-compact {
  align-items: center;
}

.form-select {
  flex: 1 1 220px;
  min-width: 180px;
}

.form-select-small {
  width: 130px;
}

.explore-loading,
.explore-note {
  margin: var(--space-2) 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.explore-error {
  margin: var(--space-2) 0;
  font-size: var(--font-size-sm);
  color: var(--color-danger);
}

.explore-empty {
  margin: var(--space-2) 0;
  padding: var(--space-3);
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.explore-empty .empty-line {
  margin: 0 0 var(--space-1);
}

.result-summary {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  margin: var(--space-2) 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.summary-warning {
  color: var(--color-warning);
}

.path-card {
  margin-bottom: var(--space-3);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.path-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-2);
}

.path-card-title {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.path-card-meta {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.path-card-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.path-steps {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.path-node-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.path-step-index {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-elevated);
  border: 1px solid var(--color-border);
  border-radius: 50%;
  flex-shrink: 0;
}

.path-node {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-1) var(--space-2);
  text-align: left;
  background-color: var(--color-bg-elevated);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.path-node:hover {
  border-color: var(--color-primary);
}

.path-node-title {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.path-node-type {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.path-edge-row {
  display: flex;
  gap: var(--space-2);
  margin-left: 28px;
  padding: var(--space-1) 0;
}

.path-edge-arrow {
  width: 14px;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
  text-align: center;
  flex-shrink: 0;
}

.path-edge-main {
  flex: 1;
  min-width: 0;
}

.path-edge-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.path-edge-type {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.path-edge-paper {
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.path-edge-desc,
.path-edge-meta {
  margin: 2px 0 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.edge-evidence {
  margin-top: var(--space-2);
  padding: var(--space-2);
  background-color: var(--color-bg-elevated);
  border: 1px dashed var(--color-border);
  border-radius: var(--radius-sm);
}

.evidence-item {
  padding: var(--space-1) 0;
}

.evidence-item + .evidence-item {
  border-top: 1px solid var(--color-border);
}

.evidence-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.evidence-paper {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.evidence-status {
  color: var(--color-text-tertiary);
}

.evidence-text {
  margin: var(--space-1) 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.cross-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-2);
}

.cross-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.cross-type {
  margin: 2px 0 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.scope-alert {
  margin-bottom: var(--space-3);
}

.cross-group {
  margin-bottom: var(--space-4);
}

.cross-group-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.cross-group-title {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.cross-group-count {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.cross-group-desc {
  margin: 2px 0 var(--space-2);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-tertiary);
}

.paper-card {
  margin-bottom: var(--space-2);
  padding: var(--space-2);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
}

.paper-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
  margin-bottom: var(--space-1);
}

.paper-title {
  padding: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-primary);
  text-align: left;
  background: transparent;
  border: none;
  cursor: pointer;
}

.paper-title:hover {
  text-decoration: underline;
}

.paper-year {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.match-row {
  padding: var(--space-1) 0;
}

.match-row + .match-row {
  border-top: 1px dashed var(--color-border);
}

.match-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.match-type {
  padding: 1px var(--space-1);
  color: var(--color-text-secondary);
  background-color: var(--color-bg-elevated);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-pill);
}

.match-knowledge {
  padding: 0;
  font-size: var(--font-size-xs);
  color: var(--color-primary);
  background: transparent;
  border: none;
  cursor: pointer;
}

.match-knowledge:hover {
  text-decoration: underline;
}

.match-judgment,
.match-status {
  color: var(--color-text-tertiary);
}

.match-evidence {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}

.match-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: 2px;
}

.evidence-page {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.ai-entry {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.ai-entry-text {
  flex: 1 1 320px;
}

.ai-entry-title {
  margin: 0 0 4px;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.ai-entry-desc {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
}
</style>
