<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { fetchCrossPaperExplore, fetchKnowledgeGraph } from '@/api/graph'
import { isApiError } from '@/request/error'
import type {
  CrossPaperExploreResult,
  CrossPaperMatch,
  GraphNode,
  KnowledgeRelationType,
} from '@/types/graph'
import { KNOWLEDGE_TYPE_LABELS, RELATION_TYPE_LABELS } from '@/types/graph'

/**
 * 跨图谱探索抽屉：跨论文查询。
 * 所有结果都来自已审核关系与来源证据，不生成语义相似或推测性关联。
 */
const props = defineProps<{
  modelValue: boolean
  projectId: number
  initialKnowledgeId: number | null
}>()

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
  (event: 'select-node', id: number): void
}>()

const route = useRoute()
const router = useRouter()

const NODE_OPTION_LIMIT = 2000

const nodes = ref<GraphNode[]>([])
const nodesLoading = ref(false)

const crossKnowledgeId = ref<number | null>(null)
const crossLoading = ref(false)
const crossError = ref('')
const crossResult = ref<CrossPaperExploreResult | null>(null)

let nodesRequest = 0
let crossRequest = 0

const nodeOptions = computed(() =>
  nodes.value.map((node) => ({
    value: node.id,
    label: `${node.title} · ${knowledgeTypeLabel(node.knowledgeType)}`,
  })),
)

watch(
  () => props.modelValue,
  (visible) => {
    if (!visible) {
      return
    }
    if (props.initialKnowledgeId) {
      crossKnowledgeId.value = props.initialKnowledgeId
    }
    void loadNodes()
    if (crossKnowledgeId.value) {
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
    crossKnowledgeId.value = id
  },
)

watch(
  () => props.projectId,
  () => {
    nodes.value = []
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
    return
  }
  const request = ++nodesRequest
  nodesLoading.value = true
  try {
    const data = await fetchKnowledgeGraph(props.projectId, {
      includePendingRelations: false,
      limit: NODE_OPTION_LIMIT,
    })
    if (request !== nodesRequest) {
      return
    }
    nodes.value = data.nodes
  } catch {
    if (request === nodesRequest) {
      nodes.value = []
    }
  } finally {
    if (request === nodesRequest) {
      nodesLoading.value = false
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

function locateNode(id: number): void {
  emit('select-node', id)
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
    title="跨论文探索"
    size="min(760px, 96%)"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="explore-body">
      <p class="explore-lead">
        从任意知识实体出发，沿已审核关系查看论文与原文证据；跨图谱跳转复用同一实体 ID。
      </p>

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

      <div class="ai-entry">
        <div class="ai-entry-text">
          <p class="ai-entry-title">AI 辅助探索</p>
          <p class="ai-entry-desc">
            可到项目对话中提出自然语言问题。AI 回答应优先使用已审核知识与可追溯证据；
            提出的潜在关联只作为待确认候选，不会直接写入正式图谱。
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

.explore-form {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.form-select {
  flex: 1 1 220px;
  min-width: 180px;
}

.explore-loading {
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
